package com.compileerezacheng.trainus.domain

import java.util.UUID

class WorkoutSession internal constructor(
    val id: String,
    val userId: String,
    val sets: List<ExerciseSet>,
) {
    fun recordSet(exerciseSet: ExerciseSet): WorkoutSession =
        WorkoutSession(id, userId, sets + exerciseSet)

    fun withSets(sets: List<ExerciseSet>): WorkoutSession = WorkoutSession(id, userId, sets)

    fun complete(completedAtMillis: Long? = null): CompletedWorkout =
        CompletedWorkout(id, userId, sets, completedAtMillis)

    companion object {
        fun start(user: User): WorkoutSession =
            WorkoutSession(UUID.randomUUID().toString(), user.id, emptyList())
    }
}
