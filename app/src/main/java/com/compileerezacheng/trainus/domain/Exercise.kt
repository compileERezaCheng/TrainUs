package com.compileerezacheng.trainus.domain

data class Exercise(
    val id: String,
    val name: String,
    val muscleGroups: Set<MuscleGroup>,
    val primaryMuscleGroup: MuscleGroup = requireNotNull(muscleGroups.firstOrNull()) {
        "Exercise must target at least one muscle group"
    },
) {
    init {
        require(id.isNotBlank()) { "Exercise ID must not be blank" }
        require(name.isNotBlank()) { "Exercise name must not be blank" }
        require(primaryMuscleGroup in muscleGroups) { "Primary muscle group must be one of the exercise's muscle groups" }
    }
}
