package com.compileerezacheng.trainus.domain

import com.compileerezacheng.trainus.domain.fake.FakeWorkoutRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MuscleRankingTest {
    private val user = User("ana", "Ana")
    private val benchPress = Exercise(
        id = "bench-press",
        name = "Supino",
        muscleGroups = setOf(MuscleGroup.TRICEPS, MuscleGroup.CHEST),
        primaryMuscleGroup = MuscleGroup.CHEST,
    )
    private val benchSet = ExerciseSet(benchPress, repetitions = 8, weightKg = 40.0)

    @Test
    fun calculatesWeightAndRepetitionPointsForThePrimaryMuscle() {
        val workout = WorkoutSession.start(user).recordSet(benchSet).recordSet(benchSet)

        val ranking = calculateMuscleRanking(user, listOf(workout.complete())).associateBy {
            it.muscleGroup
        }

        assertEquals(93, ranking.getValue(MuscleGroup.CHEST).points)
        assertEquals(16L, ranking.getValue(MuscleGroup.CHEST).repetitions)
        assertEquals(MuscleRank.GOLD, ranking.getValue(MuscleGroup.CHEST).rank)
        assertEquals(40.0, ranking.getValue(MuscleGroup.CHEST).maxWeightKg!!, 0.0)
        assertEquals(2, ranking.getValue(MuscleGroup.CHEST).series)
        assertEquals(0, ranking.getValue(MuscleGroup.TRICEPS).points)
        assertNull(ranking.getValue(MuscleGroup.TRICEPS).maxWeightKg)
        assertEquals(MuscleRank.NONE, ranking.getValue(MuscleGroup.TRICEPS).rank)
    }

    @Test
    fun includesEveryMuscleSortedByPointsWithStableTies() {
        val squat = Exercise("squat", "Agachamento", setOf(MuscleGroup.LEGS))
        val workout = WorkoutSession.start(user)
            .recordSet(benchSet)
            .recordSet(benchSet)
            .recordSet(ExerciseSet(squat, repetitions = 8, weightKg = 0.0))
            .complete()

        val ranking = calculateMuscleRanking(user, listOf(workout))

        val scored = listOf(MuscleGroup.CHEST, MuscleGroup.QUADRICEPS)
        assertEquals(scored + MuscleGroup.entries.filterNot { it in scored }, ranking.map { it.muscleGroup })
        assertEquals(listOf(93, 8), ranking.take(2).map { it.points })
        assertEquals(MuscleGroup.entries.size - 2, ranking.count { it.points == 0 })
    }

    @Test
    fun awardsSilverAtSixtyPointsAndKeepsZeroLoadSets() {
        val set = benchSet.copy(repetitions = 10, weightKg = 20.0)
        val workout = WorkoutSession.start(user).recordSet(set).recordSet(set).recordSet(set).complete()
        val chest = calculateMuscleRanking(user, listOf(workout)).first { it.muscleGroup == MuscleGroup.CHEST }

        assertEquals(60, chest.points)
        assertEquals(MuscleRank.SILVER, chest.rank)
        assertEquals(3, chest.series)

        val zeroLoad = workout.copy(sets = listOf(set.copy(weightKg = 0.0)))
        val zeroChest = calculateMuscleRanking(user, listOf(zeroLoad)).first { it.muscleGroup == MuscleGroup.CHEST }
        assertEquals(0.0, zeroChest.maxWeightKg!!, 0.0)
        assertEquals(10, zeroChest.points)
        assertEquals(MuscleRank.BRONZE, zeroChest.rank)
    }

    @Test
    fun threeSetsOfTenScoreMoreThanThreeSinglesAtTheSameLoad() {
        fun score(reps: Int): Int {
            val set = benchSet.copy(repetitions = reps, weightKg = 20.0)
            val workout = WorkoutSession.start(user).recordSet(set).recordSet(set).recordSet(set).complete()
            return calculateMuscleRanking(user, listOf(workout)).single { it.muscleGroup == MuscleGroup.CHEST }.points
        }

        assertEquals(43, score(1))
        assertEquals(60, score(10))
    }

    @Test
    fun rankThresholdsAreCentralized() {
        assertEquals(MuscleRank.NONE, MuscleRank.forProgress(0, 0))
        assertEquals(MuscleRank.BRONZE, MuscleRank.forProgress(39, 1))
        assertEquals(MuscleRank.SILVER, MuscleRank.forProgress(40, 1))
        assertEquals(MuscleRank.GOLD, MuscleRank.forProgress(80, 1))
        assertEquals(MuscleRank.PLATINUM, MuscleRank.forProgress(130, 1))
        assertEquals(MuscleRank.DIAMOND, MuscleRank.forProgress(200, 1))
    }

    @Test
    fun ignoresWorkoutsFromOtherUsers() {
        val otherWorkout = WorkoutSession.start(User("rui", "Rui")).recordSet(benchSet).complete()

        assertEquals(0, calculateMuscleRanking(user, listOf(otherWorkout)).sumOf { it.points })
    }

    @Test
    fun onlyAwardsPointsAfterCompletionAndCountsRetriesOnce() = runBlocking {
        val repository = FakeWorkoutRepository()
        val workout = repository.startOrResumeWorkout(user)
        repository.recordSet(user.id, workout.id, benchSet)
        assertEquals(0, calculateMuscleRanking(user, repository.getWorkoutHistory(user.id)).sumOf { it.points })

        repository.completeWorkout(user.id, workout.id)
        val retried = repository.completeWorkout(user.id, workout.id)
        val history = repository.getWorkoutHistory(user.id)

        assertEquals(88, calculateMuscleRanking(user, history).sumOf { it.points })
        assertEquals(88, calculateMuscleRanking(user, history + retried).sumOf { it.points })
    }
}
