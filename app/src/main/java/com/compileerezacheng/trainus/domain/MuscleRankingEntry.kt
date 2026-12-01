package com.compileerezacheng.trainus.domain

data class MuscleRankingEntry(
    val user: User,
    val muscleGroup: MuscleGroup,
    val points: Int,
    val maxWeightKg: Double?,
    val series: Int,
    val rank: MuscleRank,
    val repetitions: Long = 0L,
) {
    val pointsToNextRank: Int?
        get() = rank.nextMinimum?.minus(points)
}

enum class MuscleRank(val minimumPoints: Int, val nextMinimum: Int?) {
    NONE(0, 1),
    BRONZE(1, 40),
    SILVER(40, 80),
    GOLD(80, 130),
    PLATINUM(130, 200),
    DIAMOND(200, null);

    companion object {
        fun forProgress(points: Int, series: Int): MuscleRank =
            if (series == 0) NONE else entries.last { it != NONE && points >= it.minimumPoints }
    }
}
