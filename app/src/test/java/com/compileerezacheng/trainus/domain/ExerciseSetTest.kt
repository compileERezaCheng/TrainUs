package com.compileerezacheng.trainus.domain

import org.junit.Assert.assertEquals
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
}
