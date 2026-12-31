package com.compileerezacheng.trainus.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.core.database.sqlite.transaction
import com.compileerezacheng.trainus.domain.CompletedWorkout
import com.compileerezacheng.trainus.domain.Exercise
import com.compileerezacheng.trainus.domain.ExerciseSet
import com.compileerezacheng.trainus.domain.MuscleGroup
import com.compileerezacheng.trainus.domain.User
import com.compileerezacheng.trainus.domain.WorkoutSession
import com.compileerezacheng.trainus.domain.repository.WorkoutRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Stores the active session and completed workouts in the app's private database. */
internal class LocalWorkoutRepository(
    context: Context,
    private val databaseName: String = "workouts.db",
) : WorkoutRepository {
    private val appContext = context.applicationContext

    override suspend fun getActiveWorkout(userId: String): WorkoutSession? = database {
        findActiveWorkout(userId)
    }

    override suspend fun startOrResumeWorkout(user: User): WorkoutSession = database {
        transaction {
            findActiveWorkout(user.id) ?: WorkoutSession.start(user).also { workout ->
                execSQL(
                    "INSERT INTO workouts (id, user_id, recorded_sets) VALUES (?, ?, '[]')",
                    arrayOf(workout.id, user.id),
                )
            }
        }
    }

    override suspend fun recordSet(
        userId: String,
        workoutId: String,
        exerciseSet: ExerciseSet,
    ): WorkoutSession = changeActiveWorkout(userId, workoutId) { it.recordSet(exerciseSet) }

    override suspend fun updateActiveSets(
        userId: String,
        workoutId: String,
        sets: List<ExerciseSet>,
    ): WorkoutSession = changeActiveWorkout(userId, workoutId) { it.withSets(sets) }

    private suspend fun changeActiveWorkout(
        userId: String,
        workoutId: String,
        change: (WorkoutSession) -> WorkoutSession,
    ): WorkoutSession = database {
        transaction {
            val updated = change(requireActiveWorkout(userId, workoutId))
            execSQL(
                "UPDATE workouts SET recorded_sets = ? WHERE id = ? AND user_id = ?",
                arrayOf(encodeSets(updated.sets), workoutId, userId),
            )
            updated
        }
    }

    override suspend fun completeWorkout(userId: String, workoutId: String): CompletedWorkout =
        database {
            transaction {
                val existing = readCompletedWorkouts(userId, "id = ?", workoutId).singleOrNull()
                if (existing != null) return@transaction existing

                val completed = requireActiveWorkout(userId, workoutId).complete()
                val completedAt = System.currentTimeMillis()
                execSQL(
                    """
                    UPDATE workouts
                    SET completion_order = (
                        SELECT COALESCE(MAX(completion_order), 0) + 1 FROM workouts WHERE user_id = ?
                    ), completed_at = ?
                    WHERE id = ? AND user_id = ?
                    """.trimIndent(),
                    arrayOf<Any>(userId, completedAt, workoutId, userId),
                )
                completed.copy(completedAtMillis = completedAt)
            }
        }

    override suspend fun getWorkoutHistory(userId: String): List<CompletedWorkout> = database {
        readCompletedWorkouts(userId, "1 = 1")
    }

    override suspend fun updateCompletedWorkout(
        userId: String,
        workoutId: String,
        sets: List<ExerciseSet>,
    ): CompletedWorkout = database {
        require(sets.isNotEmpty()) { "A workout must keep at least one set" }
        transaction {
            val existing = checkNotNull(readCompletedWorkouts(userId, "id = ?", workoutId).singleOrNull()) {
                "No completed workout owned by this user"
            }
            execSQL(
                "UPDATE workouts SET recorded_sets = ? WHERE id = ? AND user_id = ? AND completion_order IS NOT NULL",
                arrayOf(encodeSets(sets), workoutId, userId),
            )
            existing.copy(sets = sets)
        }
    }

    suspend fun hasLegacyWorkouts(): Boolean = database {
        val alreadyImported = rawQuery(
            "SELECT 1 FROM legacy_imports WHERE source_user_id = ?",
            arrayOf(LEGACY_USER_ID),
        ).use { it.moveToFirst() }
        !alreadyImported && rawQuery(
            "SELECT 1 FROM workouts WHERE user_id = ? LIMIT 1",
            arrayOf(LEGACY_USER_ID),
        ).use { it.moveToFirst() }
    }

    suspend fun importLegacyWorkouts(targetUserId: String): LegacyImportResult = database {
        require(targetUserId.isNotBlank() && targetUserId != LEGACY_USER_ID)
        transaction {
            val existingTarget: String? = rawQuery(
                "SELECT target_user_id FROM legacy_imports WHERE source_user_id = ?",
                arrayOf(LEGACY_USER_ID),
            ).use { if (it.moveToFirst()) it.getString(0) else null }
            if (existingTarget != null) return@transaction LegacyImportResult(0, existingTarget)

            val targetHasActive = rawQuery(
                "SELECT 1 FROM workouts WHERE user_id = ? AND completion_order IS NULL LIMIT 1",
                arrayOf(targetUserId),
            ).use { it.moveToFirst() }
            val targetOrderFloor: Long = rawQuery(
                "SELECT COALESCE(MIN(completion_order), 0) FROM workouts WHERE user_id = ? AND completion_order IS NOT NULL",
                arrayOf(targetUserId),
            ).use { it.moveToFirst(); it.getLong(0) }
            val source = rawQuery(
                "SELECT id, recorded_sets, completion_order, completed_at FROM workouts WHERE user_id = ? ORDER BY completion_order",
                arrayOf(LEGACY_USER_ID),
            ).use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        add(
                            LegacyWorkout(
                                id = cursor.getString(0),
                                encodedSets = cursor.getString(1),
                                completionOrder = if (cursor.isNull(2)) null else cursor.getLong(2),
                                completedAtMillis = if (cursor.isNull(3)) null else cursor.getLong(3),
                            ),
                        )
                    }
                }
            }
            check(!targetHasActive || source.none { it.completionOrder == null }) {
                "Finish the local active workout before importing it into this account"
            }
            val completedCount = source.count { it.completionOrder != null }
            val firstImportedOrder = targetOrderFloor - completedCount
            var completedIndex = 0
            var importedCount = 0
            source.forEach { workout ->
                val order = workout.completionOrder?.let { firstImportedOrder + completedIndex++ }
                val alreadyInTarget = rawQuery(
                    "SELECT 1 FROM workouts WHERE id = ? AND user_id = ?",
                    arrayOf(workout.id, targetUserId),
                ).use { it.moveToFirst() }
                if (!alreadyInTarget) {
                    execSQL(
                        "INSERT INTO workouts (id, user_id, recorded_sets, completion_order, completed_at) VALUES (?, ?, ?, ?, ?)",
                        arrayOf<Any?>(workout.id, targetUserId, workout.encodedSets, order, workout.completedAtMillis),
                    )
                    importedCount++
                }
            }
            execSQL(
                "INSERT INTO legacy_imports (source_user_id, target_user_id, imported_at) VALUES (?, ?, ?)",
                arrayOf<Any>(LEGACY_USER_ID, targetUserId, System.currentTimeMillis()),
            )
            LegacyImportResult(importedCount, targetUserId)
        }
    }

    private fun SQLiteDatabase.findActiveWorkout(userId: String): WorkoutSession? =
        readWorkouts(userId, "completion_order IS NULL").singleOrNull()

    private fun SQLiteDatabase.requireActiveWorkout(userId: String, workoutId: String): WorkoutSession =
        checkNotNull(
            readWorkouts(userId, "completion_order IS NULL AND id = ?", workoutId).singleOrNull()
        ) { "No matching active workout" }

    private fun SQLiteDatabase.readWorkouts(
        userId: String,
        condition: String,
        vararg arguments: String,
    ): List<WorkoutSession> = rawQuery(
        "SELECT id, recorded_sets FROM workouts WHERE user_id = ? AND $condition ORDER BY completion_order DESC",
        arrayOf(userId, *arguments),
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                add(WorkoutSession(cursor.getString(0), userId, decodeSets(cursor.getString(1))))
            }
        }
    }

    private fun SQLiteDatabase.readCompletedWorkouts(
        userId: String,
        condition: String,
        vararg arguments: String,
    ): List<CompletedWorkout> = rawQuery(
        "SELECT id, recorded_sets, completed_at FROM workouts WHERE user_id = ? AND completion_order IS NOT NULL AND $condition ORDER BY completion_order DESC",
        arrayOf(userId, *arguments),
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                add(
                    CompletedWorkout(
                        id = cursor.getString(0),
                        userId = userId,
                        sets = decodeSets(cursor.getString(1)),
                        completedAtMillis = if (cursor.isNull(2)) null else cursor.getLong(2),
                    ),
                )
            }
        }
    }

    private suspend fun <T> database(action: SQLiteDatabase.() -> T): T =
        withContext(Dispatchers.IO) {
            synchronized(databaseLock) {
                val helper = WorkoutDatabase(appContext, databaseName)
                try {
                    helper.writableDatabase.action()
                } finally {
                    helper.close()
                }
            }
        }

    private companion object {
        val databaseLock = Any()
        const val LEGACY_USER_ID = "local-profile"
    }
}

data class LegacyImportResult(val importedWorkoutCount: Int, val targetUserId: String)

private data class LegacyWorkout(
    val id: String,
    val encodedSets: String,
    val completionOrder: Long?,
    val completedAtMillis: Long?,
)

private class WorkoutDatabase(context: Context, name: String) :
    SQLiteOpenHelper(context, name, null, 3) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE workouts (
                id TEXT NOT NULL,
                user_id TEXT NOT NULL,
                recorded_sets TEXT NOT NULL,
                completion_order INTEGER,
                completed_at INTEGER,
                PRIMARY KEY (user_id, id)
            )
            """.trimIndent()
        )
        createWorkoutIndexes(db)
        createLegacyImports(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE workouts ADD COLUMN completed_at INTEGER")
            createLegacyImports(db)
        }
        if (oldVersion < 3) {
            db.execSQL(
                """CREATE TABLE workouts_v3 (
                    id TEXT NOT NULL,
                    user_id TEXT NOT NULL,
                    recorded_sets TEXT NOT NULL,
                    completion_order INTEGER,
                    completed_at INTEGER,
                    PRIMARY KEY (user_id, id)
                )""".trimIndent(),
            )
            db.execSQL(
                """INSERT INTO workouts_v3 (id, user_id, recorded_sets, completion_order, completed_at)
                    SELECT id, user_id, recorded_sets, completion_order, completed_at FROM workouts""".trimIndent(),
            )
            db.execSQL("DROP TABLE workouts")
            db.execSQL("ALTER TABLE workouts_v3 RENAME TO workouts")
            createWorkoutIndexes(db)
        }
    }

    private fun createWorkoutIndexes(db: SQLiteDatabase) {
        db.execSQL("CREATE UNIQUE INDEX workout_order ON workouts (user_id, completion_order)")
        db.execSQL("CREATE UNIQUE INDEX active_workout ON workouts (user_id) WHERE completion_order IS NULL")
    }

    private fun createLegacyImports(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE legacy_imports (
                source_user_id TEXT PRIMARY KEY NOT NULL,
                target_user_id TEXT UNIQUE NOT NULL,
                imported_at INTEGER NOT NULL
            )""".trimIndent(),
        )
    }
}

private fun encodeSets(sets: List<ExerciseSet>): String =
    JSONArray(sets.map { set ->
        JSONObject()
            .put("exerciseId", set.exercise.id)
            .put("exerciseName", set.exercise.name)
            .put("muscles", JSONArray(set.exercise.muscleGroups.map { it.name }))
            .put("primaryMuscle", set.exercise.primaryMuscleGroup.name)
            .put("repetitions", set.repetitions)
            .put("weightKg", set.weightKg)
            .putOpt("pulleyRatio", set.pulleyRatio)
    }).toString()

private fun decodeSets(value: String): List<ExerciseSet> {
    val sets = JSONArray(value)
    return List(sets.length()) { index ->
        val set = sets.getJSONObject(index)
        val muscles = set.getJSONArray("muscles")
        val muscleGroups = List(muscles.length()) { MuscleGroup.valueOf(muscles.getString(it)) }.toSet()
        ExerciseSet(
            exercise = Exercise(
                id = set.getString("exerciseId"),
                name = set.getString("exerciseName"),
                muscleGroups = muscleGroups,
                primaryMuscleGroup = MuscleGroup.valueOf(set.optString("primaryMuscle", muscleGroups.first().name)),
            ),
            repetitions = set.getInt("repetitions"),
            weightKg = set.getDouble("weightKg"),
            pulleyRatio = if (set.has("pulleyRatio")) set.getInt("pulleyRatio") else null,
        )
    }
}
