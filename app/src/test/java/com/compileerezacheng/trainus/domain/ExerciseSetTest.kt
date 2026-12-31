package com.compileerezacheng.trainus.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class ExerciseSetTest {
    private val squat = Exercise("squat", "Agachamento", setOf(MuscleGroup.LEGS))

    @Test
    fun acceptsZeroExternalWeight() {
        val exerciseSet = ExerciseSet(squat, repetitions = 10, weightKg = 0.0)

        assertEquals(0.0, exerciseSet.weightKg, 0.0)
    }

    @Test
    fun keepsFractionalWeightAndRepetitions() {
        val exerciseSet = ExerciseSet(squat, repetitions = 8, weightKg = 22.5)

        assertEquals(8, exerciseSet.repetitions)
        assertEquals(22.5, exerciseSet.weightKg, 0.0)
    }

    @Test
    fun rejectsNonPositiveRepetitions() {
        for (repetitions in listOf(0, -1)) {
            assertThrows(IllegalArgumentException::class.java) {
                ExerciseSet(squat, repetitions, weightKg = 10.0)
            }
        }
    }

    @Test
    fun rejectsNegativeOrNonFiniteWeight() {
        for (weight in listOf(-0.5, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            assertThrows(IllegalArgumentException::class.java) {
                ExerciseSet(squat, repetitions = 8, weightKg = weight)
            }
        }
    }

    @Test
    fun changingThePulleysKeepsTheStackWeight() {
        val unknown = ExerciseSet(squat, repetitions = 8, weightKg = 42.5)
        assertEquals(42.5, unknown.stackKg, 0.0)

        val halved = unknown.withPulleyRatio(2)
        assertEquals(21.25, halved.weightKg, 0.0)
        assertEquals(42.5, halved.stackKg, 0.0)

        val quartered = halved.withPulleyRatio(4)
        assertEquals(10.625, quartered.weightKg, 0.0)
        assertEquals(42.5, quartered.stackKg, 0.0)
        assertEquals(ExerciseSet(squat, 8, 42.5, pulleyRatio = 1), quartered.withPulleyRatio(1))
    }

    @Test
    fun rejectsUnknownPulleyRatios() {
        for (ratio in listOf(-1, 0, 3)) {
            assertThrows(IllegalArgumentException::class.java) {
                ExerciseSet(squat, repetitions = 8, weightKg = 10.0, pulleyRatio = ratio)
            }
        }
    }

    @Test
    fun findsOnlyTheSetsWhoseLoadANewRatioWouldChange() {
        val halved = ExerciseSet(squat, 8, 10.0, pulleyRatio = 2)
        val unknown = ExerciseSet(squat, 8, 10.0)
        val other = ExerciseSet(Exercise("row", "Remada", setOf(MuscleGroup.BACK)), 8, 10.0, pulleyRatio = 4)

        assertEquals(listOf(halved), setsWithOtherRatio(listOf(halved, unknown, other), "squat", 1))
        assertEquals(listOf(unknown), setsWithOtherRatio(listOf(halved, unknown, other), "squat", 2))
    }

    @Test
    fun findsTheLatestPulleyRatioOfTheExercise() {
        val row = Exercise("row", "Remada", setOf(MuscleGroup.BACK))
        val sets = listOf(
            ExerciseSet(squat, 8, 10.0, pulleyRatio = 4),
            ExerciseSet(squat, 8, 10.0, pulleyRatio = 2),
            ExerciseSet(squat, 8, 10.0),
            ExerciseSet(row, 8, 10.0, pulleyRatio = 1),
        )

        assertEquals(2, lastPulleyRatio(sets, "squat"))
        assertNull(lastPulleyRatio(sets, "curl"))
        assertNull(lastPulleyRatio(sets.filter { it.pulleyRatio == null }, "squat"))
    }
}
