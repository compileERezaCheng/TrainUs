package com.compileerezacheng.trainus.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkoutSessionTest {
    private val user = User("ana", "Ana")
    private val squat = Exercise("squat", "Agachamento", setOf(MuscleGroup.LEGS))
    private val pushUp = Exercise("push-up", "Flex�es", setOf(MuscleGroup.CHEST, MuscleGroup.TRICEPS))

    @Test
    fun startsWithoutSetsForTheUser() {
        val workout = WorkoutSession.start(user)

        assertEquals(user.id, workout.userId)
        assertTrue(workout.sets.isEmpty())
    }

    @Test
    fun recordsSetsInOrderIncludingRepeatedSets() {
        val first = ExerciseSet(squat, repetitions = 8, weightKg = 40.0)
        val second = ExerciseSet(pushUp, repetitions = 12, weightKg = 0.0)

        val workout = WorkoutSession.start(user).recordSet(first).recordSet(second).recordSet(first)

        assertEquals(listOf(first, second, first), workout.sets)
    }

    @Test
    fun recordingKeepsThePreviousSessionState() {
        val workout = WorkoutSession.start(user)

        val updated = workout.recordSet(ExerciseSet(squat, repetitions = 8, weightKg = 40.0))

        assertTrue(workout.sets.isEmpty())
        assertEquals(workout.id, updated.id)
        assertEquals(user.id, updated.userId)
        assertEquals(1, updated.sets.size)
    }

    @Test
    fun rejectsCompletingAnEmptyWorkout() {
        val workout = WorkoutSession.start(user)

        assertThrows(IllegalStateException::class.java) { workout.complete() }
    }
}
