package com.compileerezacheng.trainus.domain

data class CompletedWorkout(
    val id: String,
    val userId: String,
    val sets: List<ExerciseSet>,
) {
    init {
        check(sets.isNotEmpty()) { "A workout must have at least one set to be completed" }
    }
}
