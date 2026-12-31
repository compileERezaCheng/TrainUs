package com.compileerezacheng.trainus.domain.repository

import com.compileerezacheng.trainus.domain.CompletedWorkout
import com.compileerezacheng.trainus.domain.ExerciseSet
import com.compileerezacheng.trainus.domain.User
import com.compileerezacheng.trainus.domain.WorkoutSession

/** Stores workouts per user and applies each update atomically. */
interface WorkoutRepository {
    suspend fun getActiveWorkout(userId: String): WorkoutSession?

    /** Returns the user's active workout or creates one if needed. */
    suspend fun startOrResumeWorkout(user: User): WorkoutSession

    /** @throws IllegalStateException if the specified workout is no longer active for the user or never was. */
    suspend fun recordSet(userId: String, workoutId: String, exerciseSet: ExerciseSet): WorkoutSession

    /**
     * Replaces the active workout's sets, which may leave it empty.
     *
     * @throws IllegalStateException if the specified workout is no longer active for the user or never was.
     */
    suspend fun updateActiveSets(userId: String, workoutId: String, sets: List<ExerciseSet>): WorkoutSession

    /**
     * Moves the workout to history. Repeating completion for the same user and workout returns
     * the existing record.
     *
     * @throws IllegalStateException if the workout is empty or unavailable for the user.
     */
    suspend fun completeWorkout(userId: String, workoutId: String): CompletedWorkout

    /** Returns completed workouts with the most recently completed first. */
    suspend fun getWorkoutHistory(userId: String): List<CompletedWorkout>

    /** Replaces a completed workout's sets without changing its ID or history position. */
    suspend fun updateCompletedWorkout(
        userId: String,
        workoutId: String,
        sets: List<ExerciseSet>,
    ): CompletedWorkout
}
