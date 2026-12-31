package com.compileerezacheng.trainus.domain.fake

import com.compileerezacheng.trainus.domain.CompletedWorkout
import com.compileerezacheng.trainus.domain.ExerciseSet
import com.compileerezacheng.trainus.domain.User
import com.compileerezacheng.trainus.domain.WorkoutSession
import com.compileerezacheng.trainus.domain.repository.WorkoutRepository

class FakeWorkoutRepository : WorkoutRepository {
    private val lock = Any()
    private val activeWorkouts = mutableMapOf<String, WorkoutSession>()
    private val history = mutableMapOf<String, LinkedHashMap<String, CompletedWorkout>>()

    override suspend fun getActiveWorkout(userId: String): WorkoutSession? = synchronized(lock) {
        activeWorkouts[userId]
    }

    override suspend fun startOrResumeWorkout(user: User): WorkoutSession = synchronized(lock) {
        activeWorkouts.getOrPut(user.id) { WorkoutSession.start(user) }
    }

    override suspend fun recordSet(
        userId: String,
        workoutId: String,
        exerciseSet: ExerciseSet,
    ): WorkoutSession = synchronized(lock) {
        val updated = requireActiveWorkout(userId, workoutId).recordSet(exerciseSet)
        activeWorkouts[userId] = updated
        updated
    }

    override suspend fun updateActiveSets(
        userId: String,
        workoutId: String,
        sets: List<ExerciseSet>,
    ): WorkoutSession = synchronized(lock) {
        requireActiveWorkout(userId, workoutId).withSets(sets).also { activeWorkouts[userId] = it }
    }

    override suspend fun completeWorkout(userId: String, workoutId: String): CompletedWorkout =
        synchronized(lock) {
            history[userId]?.get(workoutId)?.let { return@synchronized it }

            val completed = requireActiveWorkout(userId, workoutId).complete()
            history.getOrPut(userId) { linkedMapOf() }[workoutId] = completed
            activeWorkouts.remove(userId)
            completed
        }

    override suspend fun getWorkoutHistory(userId: String): List<CompletedWorkout> = synchronized(lock) {
        history[userId]?.values?.toList()?.asReversed().orEmpty()
    }

    override suspend fun updateCompletedWorkout(
        userId: String,
        workoutId: String,
        sets: List<ExerciseSet>,
    ): CompletedWorkout = synchronized(lock) {
        require(sets.isNotEmpty())
        val workouts = history[userId] ?: error("No completed workout owned by this user")
        val existing = workouts[workoutId] ?: error("No completed workout owned by this user")
        existing.copy(sets = sets).also { workouts[workoutId] = it }
    }

    private fun requireActiveWorkout(userId: String, workoutId: String): WorkoutSession {
        val workout = activeWorkouts[userId]
        check(workout != null && workout.id == workoutId) { "No matching active workout" }
        return workout
    }
}
