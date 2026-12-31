package com.compileerezacheng.trainus.domain

/** How many times lighter the handle feels than the plates selected on the machine. */
val PULLEY_RATIOS = listOf(1, 2, 4)

/** [weightKg] is the real load. [pulleyRatio] is null if the user never said how the pulleys are set up. */
data class ExerciseSet(
    val exercise: Exercise,
    val repetitions: Int,
    val weightKg: Double,
    val pulleyRatio: Int? = null,
) {
    init {
        require(repetitions > 0) { "Repetitions must be greater than zero" }
        require(weightKg.isFinite() && weightKg >= 0.0) { "Weight must be finite and non-negative" }
        require(pulleyRatio == null || pulleyRatio in PULLEY_RATIOS) { "Unknown pulley ratio" }
    }

    /** The weight selected on the machine. */
    val stackKg: Double get() = weightKg * (pulleyRatio ?: 1)

    fun withPulleyRatio(ratio: Int): ExerciseSet = copy(weightKg = stackKg / ratio, pulleyRatio = ratio)
}

/** The latest answer for this exercise, or null if the user was never asked. */
fun lastPulleyRatio(sets: List<ExerciseSet>, exerciseId: String): Int? =
    sets.lastOrNull { it.exercise.id == exerciseId && it.pulleyRatio != null }?.pulleyRatio

/** Sets of this exercise whose real load would change with this ratio. */
fun setsWithOtherRatio(sets: List<ExerciseSet>, exerciseId: String, ratio: Int): List<ExerciseSet> =
    sets.filter { it.exercise.id == exerciseId && (it.pulleyRatio ?: 1) != ratio }
