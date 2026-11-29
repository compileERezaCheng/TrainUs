package com.compileerezacheng.trainus.domain

data class ExerciseSet(
    val exercise: Exercise,
    val repetitions: Int,
    val weightKg: Double,
) {
    init {
        require(repetitions > 0) { "Repetitions must be greater than zero" }
        require(weightKg.isFinite() && weightKg >= 0.0) { "Weight must be finite and non-negative" }
    }
}
