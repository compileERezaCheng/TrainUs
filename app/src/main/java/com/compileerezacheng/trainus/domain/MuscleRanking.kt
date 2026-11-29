package com.compileerezacheng.trainus.domain

fun calculateMuscleRanking(user: User, history: List<CompletedWorkout>): List<MuscleRankingEntry> {
    val pointsByMuscle = history.asSequence()
        .filter { it.userId == user.id }
        .distinctBy { it.id }
        .flatMap { it.sets.asSequence() }
        .groupingBy { it.exercise.primaryMuscleGroup }
        .eachCount()

    return MuscleGroup.entries.map { group ->
        MuscleRankingEntry(user, group, pointsByMuscle[group] ?: 0)
    }
}
