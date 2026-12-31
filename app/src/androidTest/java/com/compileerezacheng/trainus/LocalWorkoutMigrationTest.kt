package com.compileerezacheng.trainus

import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.compileerezacheng.trainus.data.LocalWorkoutRepository
import com.compileerezacheng.trainus.domain.Exercise
import com.compileerezacheng.trainus.domain.ExerciseSet
import com.compileerezacheng.trainus.domain.MuscleGroup
import com.compileerezacheng.trainus.domain.User
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class LocalWorkoutMigrationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val databaseName = "migration-${UUID.randomUUID()}.db"

    @After
    fun deleteDatabase() {
        context.deleteDatabase(databaseName)
    }

    @Test
    fun storesThePulleyRatioOnlyWhenItIsKnown() = runBlocking {
        val exercise = Exercise("cable-curl", "Curl na polia", setOf(MuscleGroup.BICEPS))
        val sets = listOf(ExerciseSet(exercise, 8, 20.0), ExerciseSet(exercise, 8, 10.0, pulleyRatio = 2))
        val repository = LocalWorkoutRepository(context, databaseName)
        val workout = repository.startOrResumeWorkout(User("ana", "Ana"))
        repository.updateActiveSets("ana", workout.id, sets)

        assertEquals(sets, LocalWorkoutRepository(context, databaseName).getActiveWorkout("ana")?.sets)
        val stored = SQLiteDatabase.openDatabase(
            context.getDatabasePath(databaseName).path, null, SQLiteDatabase.OPEN_READONLY,
        ).use { db ->
            db.rawQuery("SELECT recorded_sets FROM workouts", null).use { it.moveToFirst(); JSONArray(it.getString(0)) }
        }
        assertFalse(stored.getJSONObject(0).has("pulleyRatio"))
        assertEquals(2, stored.getJSONObject(1).getInt("pulleyRatio"))
    }

    @Test
    fun upgradesV1DatabaseAndImportsLocalWorkoutsOnceWithoutMovingTheSource() = runBlocking {
        val exercise = Exercise("squat", "Agachamento", setOf(MuscleGroup.LEGS))
        val recordedSet = ExerciseSet(exercise, repetitions = 8, weightKg = 40.0)
        val encoded = JSONArray().put(
            JSONObject()
                .put("exerciseId", "squat")
                .put("exerciseName", "Agachamento")
                .put("muscles", JSONArray(listOf("LEGS")))
                .put("primaryMuscle", "LEGS")
                .put("repetitions", 8)
                .put("weightKg", 40.0),
        ).toString()
        val db = SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(databaseName), null)
        db.execSQL(
            "CREATE TABLE workouts (id TEXT PRIMARY KEY NOT NULL, user_id TEXT NOT NULL, recorded_sets TEXT NOT NULL, completion_order INTEGER)",
        )
        db.execSQL("CREATE UNIQUE INDEX workout_order ON workouts (user_id, completion_order)")
        db.execSQL("CREATE UNIQUE INDEX active_workout ON workouts (user_id) WHERE completion_order IS NULL")
        db.execSQL(
            "INSERT INTO workouts (id, user_id, recorded_sets, completion_order) VALUES (?, ?, ?, ?)",
            arrayOf<Any>("old-completed-id", "local-profile", encoded, 1),
        )
        db.execSQL(
            "INSERT INTO workouts (id, user_id, recorded_sets, completion_order) VALUES (?, ?, ?, ?)",
            arrayOf<Any>("old-newer-id", "local-profile", encoded, 2),
        )
        db.execSQL(
            "INSERT INTO workouts (id, user_id, recorded_sets) VALUES (?, ?, ?)",
            arrayOf("old-active-id", "local-profile", encoded),
        )
        db.version = 1
        db.close()

        val repository = LocalWorkoutRepository(context, databaseName)
        val original = repository.getWorkoutHistory("local-profile").last()
        assertEquals("old-completed-id", original.id)
        assertEquals(listOf(recordedSet), original.sets)
        val legacyHistory = repository.getWorkoutHistory("local-profile")
        assertEquals(listOf("old-newer-id", "old-completed-id"), legacyHistory.map { it.id })
        assertTrue(repository.hasLegacyWorkouts())

        val currentUser = User("firebase-account-uid", "Treinador")
        val currentSet = recordedSet.copy(weightKg = 80.0)
        val firstCurrent = repository.startOrResumeWorkout(currentUser)
        repository.recordSet(currentUser.id, firstCurrent.id, currentSet)
        repository.completeWorkout(currentUser.id, firstCurrent.id)
        val secondCurrent = repository.startOrResumeWorkout(currentUser)
        repository.recordSet(currentUser.id, secondCurrent.id, currentSet.copy(weightKg = 90.0))
        repository.completeWorkout(currentUser.id, secondCurrent.id)
        val currentHistory = repository.getWorkoutHistory(currentUser.id)

        val imported = repository.importLegacyWorkouts("firebase-account-uid")
        assertEquals(3, imported.importedWorkoutCount)
        assertEquals("firebase-account-uid", imported.targetUserId)
        val accountHistory = repository.getWorkoutHistory("firebase-account-uid")
        assertEquals(
            currentHistory.map { it.id } + listOf("old-newer-id", "old-completed-id"),
            accountHistory.map { it.id },
        )
        val accountCopy = accountHistory.last()
        assertEquals(original.id, accountCopy.id)
        assertEquals(original.sets, accountCopy.sets)
        assertEquals(original.completedAtMillis, accountCopy.completedAtMillis)
        assertEquals("old-active-id", repository.getActiveWorkout("firebase-account-uid")?.id)
        assertNull(accountHistory[2].completedAtMillis)
        assertEquals(legacyHistory, repository.getWorkoutHistory("local-profile"))
        assertEquals("old-active-id", repository.getActiveWorkout("local-profile")?.id)
        repository.updateCompletedWorkout("firebase-account-uid", original.id, listOf(recordedSet.copy(weightKg = 45.0)))
        assertEquals(legacyHistory, repository.getWorkoutHistory("local-profile"))
        assertFalse(repository.hasLegacyWorkouts())

        val retried = repository.importLegacyWorkouts("firebase-account-uid")
        assertEquals(0, retried.importedWorkoutCount)
        assertEquals(accountHistory.size, repository.getWorkoutHistory("firebase-account-uid").size)
    }
}
