package com.compileerezacheng.trainus.ui

import com.compileerezacheng.trainus.R
import com.compileerezacheng.trainus.domain.MuscleGroup
import com.compileerezacheng.trainus.domain.MuscleRankingEntry

// Keep a general region visible only if older records still contribute points to it.
internal fun MuscleRankingEntry.isDisplayed(): Boolean =
    series > 0 || (muscleGroup != MuscleGroup.BACK && muscleGroup != MuscleGroup.LEGS)

internal fun muscleName(group: MuscleGroup): Int = when (group) {
    MuscleGroup.BICEPS -> R.string.muscle_biceps
    MuscleGroup.TRICEPS -> R.string.muscle_triceps
    MuscleGroup.CHEST -> R.string.muscle_chest
    MuscleGroup.BACK -> R.string.muscle_back
    MuscleGroup.SHOULDERS -> R.string.muscle_shoulders
    MuscleGroup.LEGS -> R.string.muscle_legs
    MuscleGroup.ABS -> R.string.muscle_abs
    MuscleGroup.UPPER_BACK -> R.string.muscle_upper_back
    MuscleGroup.LATS -> R.string.muscle_lats
    MuscleGroup.LOWER_BACK -> R.string.muscle_lower_back
    MuscleGroup.QUADRICEPS -> R.string.muscle_quadriceps
    MuscleGroup.HAMSTRINGS -> R.string.muscle_hamstrings
    MuscleGroup.CALVES -> R.string.muscle_calves
    MuscleGroup.FOREARMS -> R.string.muscle_forearms
    MuscleGroup.GLUTES -> R.string.muscle_glutes
    MuscleGroup.TRAPS -> R.string.muscle_traps
}
