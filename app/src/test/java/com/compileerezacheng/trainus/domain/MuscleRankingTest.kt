package com.compileerezacheng.trainus.domain

import com.compileerezacheng.trainus.domain.fake.FakeWorkoutRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class MuscleRankingTest {
    private val user = User("ana", "Ana")
    private val benchPress = Exercise(
        id = "bench-press",
        name = "Supino",
        muscleGroups = setOf(MuscleGroup.TRICEPS, MuscleGroup.CHEST),
        primaryMuscleGroup = MuscleGroup.CHEST,
    )
    private val benchSet = ExerciseSet(benchPress, repetitions = 8, weightKg = 40.0)

    @Test
    fun awardsOnePointPerCompletedSetToItsPrimaryMuscle() {
        val workout = WorkoutSession.start(user).recordSet(benchSet).recordSet(benchSet)

        val points = calculateMuscleRanking(user, listOf(workout.complete())).associate {
            it.muscleGroup to it.points
        }

        assertEquals(2, points[MuscleGroup.CHEST])
        assertEquals(0, points[MuscleGroup.TRICEPS])
    }

    @Test
    fun ignoresWorkoutsFromOtherUsers() {
        val otherWorkout = WorkoutSession.start(User("rui", "Rui")).recordSet(benchSet).complete()

        assertEquals(0, calculateMuscleRanking(user, listOf(otherWorkout)).sumOf { it.points })
    }

    @Test
    fun onlyAwardsPointsAfterCompletionAndCountsRetriesOnce() = runBlocking {
        val repository = FakeWorkoutRepository()
        val workout = repository.startOrResumeWorkout(user)
        repository.recordSet(user.id, workout.id, benchSet)
        assertEquals(0, calculateMuscleRanking(user, repository.getWorkoutHistory(user.id)).sumOf { it.points })

        repository.completeWorkout(user.id, workout.id)
        val retried = repository.completeWorkout(user.id, workout.id)
        val history = repository.getWorkoutHistory(user.id)

        assertEquals(1, calculateMuscleRanking(user, history).sumOf { it.points })
        assertEquals(1, calculateMuscleRanking(user, history + retried).sumOf { it.points })
    }
}
