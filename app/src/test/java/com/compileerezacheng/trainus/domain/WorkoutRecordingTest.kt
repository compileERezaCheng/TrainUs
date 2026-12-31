package com.compileerezacheng.trainus.domain

import com.compileerezacheng.trainus.domain.fake.FakeWorkoutRepository
import com.compileerezacheng.trainus.domain.repository.WorkoutRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkoutRecordingTest {
    private val repository: WorkoutRepository = FakeWorkoutRepository()
    private val user = User("ana", "Ana")
    private val exercise = Exercise("squat", "Agachamento", setOf(MuscleGroup.LEGS))
    private val exerciseSet = ExerciseSet(exercise, repetitions = 8, weightKg = 40.0)

    @Test
    fun startsAndUpdatesTheActiveWorkout() = runBlocking {
        assertNull(repository.getActiveWorkout(user.id))
        val activeWorkout = repository.startOrResumeWorkout(user)
        val updated = repository.recordSet(user.id, activeWorkout.id, exerciseSet)

        assertEquals(activeWorkout.id, updated.id)
        assertEquals(listOf(exerciseSet), repository.getActiveWorkout(user.id)?.sets)
    }

    @Test
    fun keepsActiveWorkoutsSeparateByUser() = runBlocking {
        val otherUser = User("rui", "Rui")
        val workout = repository.startOrResumeWorkout(user)
        repository.recordSet(user.id, workout.id, exerciseSet)
        assertNull(repository.getActiveWorkout(otherUser.id))

        repository.startOrResumeWorkout(otherUser)

        assertEquals(listOf(exerciseSet), repository.getActiveWorkout(user.id)?.sets)
        assertTrue(checkNotNull(repository.getActiveWorkout(otherUser.id)).sets.isEmpty())
    }

    @Test
    fun resumesTheActiveWorkoutWithItsRecordedSets() = runBlocking {
        val workout = repository.startOrResumeWorkout(user)
        repository.recordSet(user.id, workout.id, exerciseSet)

        val resumed = repository.startOrResumeWorkout(user)

        assertEquals(workout.id, resumed.id)
        assertEquals(listOf(exerciseSet), resumed.sets)
    }

    @Test
    fun rejectsRecordingWithoutTheMatchingActiveWorkout() = runBlocking {
        val workout = repository.startOrResumeWorkout(user)
        val otherUser = User("rui", "Rui")
        val otherWorkout = repository.startOrResumeWorkout(otherUser)

        val wrongWorkout = runCatching { repository.recordSet(user.id, otherWorkout.id, exerciseSet) }
        val noWorkout = runCatching { repository.recordSet("eva", workout.id, exerciseSet) }

        assertTrue(wrongWorkout.exceptionOrNull() is IllegalStateException)
        assertTrue(noWorkout.exceptionOrNull() is IllegalStateException)
        assertEquals(emptyList<ExerciseSet>(), repository.getActiveWorkout(user.id)?.sets)
        assertEquals(emptyList<ExerciseSet>(), repository.getActiveWorkout(otherUser.id)?.sets)
    }

    @Test
    fun replacesTheActiveSetsOnlyForTheMatchingWorkout() = runBlocking {
        val workout = repository.startOrResumeWorkout(user)
        repository.recordSet(user.id, workout.id, exerciseSet)
        val edited = exerciseSet.copy(weightKg = 12.5)

        assertEquals(listOf(edited), repository.updateActiveSets(user.id, workout.id, listOf(edited)).sets)
        assertTrue(runCatching { repository.updateActiveSets("rui", workout.id, emptyList()) }
            .exceptionOrNull() is IllegalStateException)
        assertEquals(listOf(edited), repository.getActiveWorkout(user.id)?.sets)
        assertTrue(repository.updateActiveSets(user.id, workout.id, emptyList()).sets.isEmpty())
    }

    @Test
    fun keepsTheEmptyWorkoutActiveWhenCompletionFails() = runBlocking {
        val workout = repository.startOrResumeWorkout(user)

        val result = runCatching { repository.completeWorkout(user.id, workout.id) }

        assertTrue(result.exceptionOrNull() is IllegalStateException)
        assertEquals(workout.id, repository.getActiveWorkout(user.id)?.id)
        assertTrue(repository.getWorkoutHistory(user.id).isEmpty())
    }

    @Test
    fun completesWorkoutsIntoTheUsersHistoryInReverseCompletionOrder() = runBlocking {
        val first = repository.startOrResumeWorkout(user)
        repository.recordSet(user.id, first.id, exerciseSet)
        val firstCompleted = repository.completeWorkout(user.id, first.id)
        assertNull(repository.getActiveWorkout(user.id))
        assertEquals(listOf(exerciseSet), firstCompleted.sets)

        val second = repository.startOrResumeWorkout(user)
        repository.recordSet(user.id, second.id, exerciseSet)
        val secondCompleted = repository.completeWorkout(user.id, second.id)

        assertNotEquals(first.id, second.id)
        assertEquals(first.id, firstCompleted.id)
        assertEquals(listOf(secondCompleted, firstCompleted), repository.getWorkoutHistory(user.id))
        assertTrue(repository.getWorkoutHistory("rui").isEmpty())
    }

    @Test
    fun completingAnAlreadyCompletedWorkoutKeepsTheNewWorkoutActive() = runBlocking {
        val workout = repository.startOrResumeWorkout(user)
        repository.recordSet(user.id, workout.id, exerciseSet)
        val completed = repository.completeWorkout(user.id, workout.id)
        val next = repository.startOrResumeWorkout(user)

        val repeated = repository.completeWorkout(user.id, workout.id)
        val staleRecord = runCatching { repository.recordSet(user.id, workout.id, exerciseSet) }

        assertEquals(completed, repeated)
        assertEquals(listOf(completed), repository.getWorkoutHistory(user.id))
        assertTrue(staleRecord.exceptionOrNull() is IllegalStateException)
        assertEquals(next.id, repository.getActiveWorkout(user.id)?.id)
        assertEquals(emptyList<ExerciseSet>(), repository.getActiveWorkout(user.id)?.sets)
    }

    @Test
    fun editingCompletedWorkoutPreservesItsIdAndHistoryPositionAndRecalculatesRanks() = runBlocking {
        val set = exerciseSet.copy(weightKg = 20.0)
        val workout = repository.startOrResumeWorkout(user)
        repository.recordSet(user.id, workout.id, set)
        repository.recordSet(user.id, workout.id, set)
        repository.recordSet(user.id, workout.id, set)
        val completed = repository.completeWorkout(user.id, workout.id)
        val replacement = set.copy(weightKg = 10.0)

        val edited = repository.updateCompletedWorkout(user.id, completed.id, listOf(replacement, replacement))
        val quadriceps = calculateMuscleRanking(user, repository.getWorkoutHistory(user.id))
            .first { it.muscleGroup == MuscleGroup.QUADRICEPS }

        assertEquals(completed.id, edited.id)
        assertEquals(completed.completedAtMillis, edited.completedAtMillis)
        assertEquals(listOf(edited), repository.getWorkoutHistory(user.id))
        assertEquals(33, quadriceps.points)
        assertEquals(MuscleRank.BRONZE, quadriceps.rank)
        assertEquals(10.0, quadriceps.maxWeightKg!!, 0.0)
        assertEquals(2, quadriceps.series)
        assertEquals(16L, quadriceps.repetitions)
    }

    @Test
    fun completedWorkoutCanOnlyBeEditedByItsOwnerAndCannotBeEmptied() = runBlocking {
        val workout = repository.startOrResumeWorkout(user)
        repository.recordSet(user.id, workout.id, exerciseSet)
        repository.completeWorkout(user.id, workout.id)

        assertTrue(runCatching { repository.updateCompletedWorkout("rui", workout.id, listOf(exerciseSet)) }
            .exceptionOrNull() is IllegalStateException)
        assertTrue(runCatching { repository.updateCompletedWorkout(user.id, workout.id, emptyList()) }
            .exceptionOrNull() is IllegalArgumentException)
        assertEquals(listOf(exerciseSet), repository.getWorkoutHistory(user.id).single().sets)
    }
}
