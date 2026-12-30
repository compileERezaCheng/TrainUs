package com.compileerezacheng.trainus.domain

import kotlin.math.floor
import kotlin.math.log2

fun calculateMuscleRanking(user: User, history: List<CompletedWorkout>): List<MuscleRankingEntry> {
    val setsByMuscle = history.asSequence()
        .filter { it.userId == user.id }
        .distinctBy { it.id }
        .flatMap { it.sets.asSequence() }
        .groupBy { it.exercise.rankingMuscle }

    return MuscleGroup.entries.map { group ->
        val sets = setsByMuscle[group].orEmpty()
        val maxWeight = sets.maxOfOrNull { it.weightKg }
        val repetitions = sets.sumOf { it.repetitions.toLong() }
        val points = if (sets.isEmpty()) 0 else floor(
            2 * checkNotNull(maxWeight) + 10 * log2(1.0 + repetitions / 10.0),
        ).toInt()
        MuscleRankingEntry(
            user = user,
            muscleGroup = group,
            points = points,
            maxWeightKg = maxWeight,
            series = sets.size,
            rank = MuscleRank.forProgress(points, sets.size),
            repetitions = repetitions,
        )
    }.sortedWith(compareByDescending<MuscleRankingEntry> { it.points }.thenBy { it.muscleGroup.ordinal })
}

// Keep older recordings readable and refine only exercises whose identity is known.
private val Exercise.rankingMuscle: MuscleGroup
    get() = when (primaryMuscleGroup) {
        MuscleGroup.BACK -> when (id) {
            "row" -> MuscleGroup.UPPER_BACK
            "lat-pulldown" -> MuscleGroup.LATS
            "lumbar-extension" -> MuscleGroup.LOWER_BACK
            else -> primaryMuscleGroup
        }
        MuscleGroup.LEGS -> when (id) {
            "squat", "leg-press", "leg-extension" -> MuscleGroup.QUADRICEPS
            "leg-curl", "romanian-deadlift" -> MuscleGroup.HAMSTRINGS
            "calf-raise" -> MuscleGroup.CALVES
            "hip-thrust" -> MuscleGroup.GLUTES
            else -> primaryMuscleGroup
        }
        else -> primaryMuscleGroup
    }

// Each device only knows its own history, so a shared rank never goes down.
fun mergeRanks(shared: Map<MuscleGroup, MuscleRank>, local: Map<MuscleGroup, MuscleRank>) =
    (shared.keys + local.keys).associateWith { muscle ->
        maxOf(shared[muscle] ?: MuscleRank.NONE, local[muscle] ?: MuscleRank.NONE)
    }
