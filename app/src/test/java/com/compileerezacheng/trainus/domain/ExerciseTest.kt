package com.compileerezacheng.trainus.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ExerciseTest {
    private val legs = setOf(MuscleGroup.LEGS)

    @Test
    fun rejectsBlankId() {
        assertThrows(IllegalArgumentException::class.java) { Exercise("", "Agachamento", legs) }
    }

    @Test
    fun rejectsBlankName() {
        assertThrows(IllegalArgumentException::class.java) { Exercise("squat", " ", legs) }
    }

    @Test
    fun rejectsExercisesWithoutMuscleGroups() {
        assertThrows(IllegalArgumentException::class.java) {
            Exercise("squat", "Agachamento", emptySet())
        }
    }

    @Test
    fun acceptsMultipleMuscleGroups() {
        val groups = setOf(MuscleGroup.CHEST, MuscleGroup.TRICEPS)
        val pushUp = Exercise("push-up", "Flex�es", groups)

        assertEquals(groups, pushUp.muscleGroups)
    }
}
