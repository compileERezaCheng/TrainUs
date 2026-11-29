package com.compileerezacheng.trainus

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.compileerezacheng.trainus.data.LocalWorkoutRepository
import com.compileerezacheng.trainus.domain.Exercise
import com.compileerezacheng.trainus.domain.ExerciseSet
import com.compileerezacheng.trainus.domain.MuscleGroup
import com.compileerezacheng.trainus.domain.User
import com.compileerezacheng.trainus.ui.theme.TrainUsTheme
import com.compileerezacheng.trainus.ui.workout.WorkoutScreen
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkoutFlowTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val databaseName = "workout-test-${UUID.randomUUID()}.db"

    @After
    fun deleteTestDatabase() {
        context.deleteDatabase(databaseName)
    }

    @Test
    fun recordsSetsAndReopensTheActiveWorkoutAndHistory() {
        openWorkoutScreen().use {
            waitForText("Iniciar treino")
            compose.onNodeWithText("Iniciar treino").performClick()
            waitForText("Treino em curso")
            compose.onNodeWithText("Concluir treino").assertIsNotEnabled()

            chooseExercise("Supino")
            enterSet("0", "-1")
            compose.onNodeWithText("Introduz um n�mero inteiro maior que zero.").assertExists()
            compose.onNodeWithText("Introduz uma carga v�lida igual ou superior a 0 kg.").assertExists()
            enterSet("8", "42,5")
            waitForText("Supino � 8 repeti��es � 42,5 kg")
        }

        openWorkoutScreen().use {
            waitForText("Supino � 8 repeti��es � 42,5 kg")
            chooseExercise("Remada")
            enterSet("10", "12.75")
            waitForText("Remada � 10 repeti��es � 12,75 kg")
            enterSet("12", "0")
            waitForText("Remada � 12 repeti��es � 0 kg")
            compose.onNodeWithTag("workouts").performScrollToNode(hasText("Concluir treino"))
            compose.onNodeWithText("Concluir treino").performClick()
            waitForText("Iniciar treino")
        }

        openWorkoutScreen().use {
            waitForText("Treino 1")
            compose.onNodeWithText("Treino 1").performClick()
            compose.onNodeWithText("Supino � 8 repeti��es � 42,5 kg").assertExists()
            compose.onNodeWithText("Remada � 10 repeti��es � 12,75 kg").assertExists()
            compose.onNodeWithText("Remada � 12 repeti��es � 0 kg").assertExists()
            compose.onNodeWithTag("workouts").performScrollToNode(hasText("Peito � 1 ponto"))
            compose.onNodeWithText("Peito � 1 ponto").assertExists()
            compose.onNodeWithTag("workouts").performScrollToNode(hasText("Costas � 2 pontos"))
            compose.onNodeWithText("Costas � 2 pontos").assertExists()
        }
    }

    @Test
    fun completionIsAtomicAndIdempotentAcrossRepositoryInstances() = runBlocking {
        val user = User("ana", "Ana")
        val other = User("rui", "Rui")
        val firstSet = ExerciseSet(Exercise("squat", "Agachamento", setOf(MuscleGroup.LEGS)), 8, 0.0)
        val secondSet = firstSet.copy(repetitions = 12, weightKg = 42.5)
        val repository = LocalWorkoutRepository(context, databaseName)
        val first = repository.startOrResumeWorkout(user)

        assertThrows(IllegalStateException::class.java) {
            runBlocking { repository.completeWorkout(user.id, first.id) }
        }
        assertEquals(first.id, repository.getActiveWorkout(user.id)?.id)
        repository.recordSet(user.id, first.id, firstSet)
        repository.recordSet(user.id, first.id, secondSet)

        val reopened = LocalWorkoutRepository(context, databaseName)
        assertNull(reopened.getActiveWorkout(other.id))
        val resumed = reopened.startOrResumeWorkout(user)
        assertEquals(first.id, resumed.id)
        assertEquals(listOf(firstSet, secondSet), resumed.sets)
        val completed = reopened.completeWorkout(user.id, first.id)
        assertNull(reopened.getActiveWorkout(user.id))

        val next = reopened.startOrResumeWorkout(user)
        assertEquals(completed, repository.completeWorkout(user.id, first.id))
        assertEquals(next.id, repository.getActiveWorkout(user.id)?.id)
        repository.recordSet(user.id, next.id, firstSet)
        val latest = repository.completeWorkout(user.id, next.id)
        assertEquals(listOf(latest, completed), reopened.getWorkoutHistory(user.id))
        assertTrue(reopened.getWorkoutHistory(other.id).isEmpty())
    }

    private fun openWorkoutScreen() = ActivityScenario.launch(ComponentActivity::class.java).onActivity {
        val repository = LocalWorkoutRepository(context, databaseName)
        it.setContent {
            TrainUsTheme { WorkoutScreen(repository) }
        }
    }

    private fun chooseExercise(name: String) {
        compose.onNodeWithText("Escolher exerc�cio").performClick()
        compose.onNodeWithText(name).performClick()
    }

    private fun enterSet(repetitions: String, weight: String) {
        compose.onNodeWithTag("repetitions").performTextReplacement(repetitions)
        compose.onNodeWithTag("weight").performTextReplacement(weight)
        compose.onNodeWithText("Adicionar s�rie").performClick()
    }

    private fun waitForText(text: String) {
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
