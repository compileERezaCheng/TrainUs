package com.compileerezacheng.trainus

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.semantics.SemanticsProperties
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
    @get:Rule(order = 0) internal val locale = PortugueseUiTestRule()
    @get:Rule val compose = createEmptyComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val databaseName = "workout-test-${UUID.randomUUID()}.db"

    @After
    fun deleteTestDatabase() {
        context.deleteDatabase(databaseName)
    }

    @Test
    fun recordsSetsResumesCompletesAndKeepsHistoryAndRanking() {
        openWorkoutScreen().use {
            waitForStartWorkout()
            compose.onNodeWithContentDescription("Iniciar treino").performClick()
            waitForText("Treino em curso")
            compose.onNodeWithText("Concluir treino").assertIsNotEnabled()

            chooseExercise("Supino")
            compose.onNodeWithTag("active-exercise-image", useUnmergedTree = true).assertExists()
            compose.onNodeWithTag("repetitions-increase").performClick()
            compose.onNodeWithTag("weight-increase").performClick()
            assertFieldValue("repetitions", "1")
            assertFieldValue("weight", "2,5")
            enterSet("0", "-1")
            compose.onNodeWithText("Introduz um número inteiro maior que zero.").assertExists()
            compose.onNodeWithText("Introduz uma carga válida igual ou superior a 0 kg.").assertExists()
            compose.onNodeWithTag("repetitions").assertTextContains("0")
            compose.onNodeWithTag("weight").assertTextContains("-1")
            enterSet("8", "42,5")
            waitForText("Supino: 8 repetições · 42,5 kg")
            assertFieldValue("repetitions", "8")
            assertFieldValue("weight", "42,5")
            chooseExercise("Supino")
            assertFieldValue("repetitions", "8")
            assertFieldValue("weight", "42,5")
            enterSet("10", "45")
            waitForText("Supino: 10 repetições · 45 kg")
            assertFieldValue("repetitions", "10")
            assertFieldValue("weight", "45")
            chooseExercise("Agachamento")
            assertFieldValue("repetitions", "")
            assertFieldValue("weight", "")
            enterSet("8", "80")
            waitForText("Agachamento: 8 repetições · 80 kg")
        }

        openWorkoutScreen().use {
            waitForText("Supino: 8 repetições · 42,5 kg")
            waitForText("Supino: 10 repetições · 45 kg")
            waitForText("Agachamento: 8 repetições · 80 kg")
            compose.onNodeWithText("Concluir treino").performClick()
            waitForStartWorkout()

            compose.onNodeWithTag("tab-HISTORY").performClick()
            waitForText("Treino 1")
            compose.onNodeWithText("Treino 1").performClick()
            compose.onNodeWithTag("history").performScrollToNode(hasTestTag("history-exercise-bench-press"))
            compose.onNodeWithText("2 séries").assertExists()
            compose.onNodeWithText("Série 1 · 8 repetições · 42,5 kg").assertExists()
            compose.onNodeWithText("Série 2 · 10 repetições · 45 kg").assertExists()
            compose.onNodeWithTag("history").performScrollToNode(hasTestTag("history-exercise-squat"))
            compose.onNodeWithText("Série 1 · 8 repetições · 80 kg").assertExists()
            compose.onNodeWithTag("history").performScrollToNode(hasTestTag("edit-exercise-bench-press"))
            compose.onNodeWithTag("edit-exercise-bench-press").performClick()
            assertFieldValue("edit-weight-0", "42,5")
            assertFieldValue("edit-repetitions-0", "8")
            compose.onNodeWithTag("edit-weight-1").assertDoesNotExist()
            compose.onNodeWithTag("history-editor").performScrollToNode(hasTestTag("edit-set-1"))
            compose.onNodeWithTag("edit-set-1").performClick()
            compose.onNodeWithTag("edit-weight-0").assertDoesNotExist()
            compose.onNodeWithTag("edit-weight-1").performTextReplacement("40")
            compose.onNodeWithTag("edit-repetitions-1").performTextReplacement("11")
            compose.onNodeWithTag("save-workout").performClick()
            waitForText("Série 2 · 11 repetições · 40 kg")
            compose.onNodeWithText("Série 1 · 8 repetições · 42,5 kg").assertExists()
        }

        openWorkoutScreen().use {
            waitForStartWorkout()
            compose.onNodeWithTag("tab-HISTORY").performClick()
            waitForText("Treino 1")
            compose.onNodeWithText("Treino 1").performClick()
            compose.onNodeWithTag("history").performScrollToNode(hasTestTag("history-exercise-squat"))
            compose.onNodeWithText("Série 1 · 8 repetições · 80 kg").assertExists()

            compose.onNodeWithTag("tab-RANKING").performClick()
            waitForText("Peito: 100 pontos")
            compose.onNodeWithText("Quadríceps: 168 pontos").assertExists()
            compose.onNodeWithText("Tríceps: 0 pontos").assertExists()
        }
    }

    @Test
    fun recordsAnExerciseFromTheMachineFilter() {
        openWorkoutScreen().use {
            waitForStartWorkout()
            compose.onNodeWithContentDescription("Iniciar treino").performClick()
            waitForText("Treino em curso")
            compose.onNodeWithTag("exercise").performClick()
            compose.onNodeWithTag("exercise-filter-machines").performClick()
            val option = "exercise-option-leg-curl"
            compose.onNodeWithTag("exercise-picker").performScrollToNode(hasTestTag(option))
            compose.onNodeWithTag(option).performClick()
            enterSet("10", "20")
            waitForText("Flexão de pernas na máquina: 10 repetições · 20 kg")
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
        compose.onNodeWithTag("workouts").performScrollToNode(hasTestTag("exercise"))
        compose.onNodeWithTag("exercise").performClick()
        val id = when (name) {
            "Supino" -> "bench-press"
            "Agachamento" -> "squat"
            else -> error("Unmapped test exercise: $name")
        }
        val option = "exercise-option-$id"
        compose.onNodeWithTag("exercise-picker").performScrollToNode(hasTestTag(option))
        compose.onNodeWithTag(option).performClick()
    }

    private fun enterSet(repetitions: String, weight: String) {
        compose.onNodeWithTag("workouts").performScrollToNode(hasTestTag("repetitions"))
        compose.onNodeWithTag("repetitions").performTextReplacement(repetitions)
        compose.onNodeWithTag("weight").performTextReplacement(weight)
        compose.onNodeWithTag("workouts").performScrollToNode(hasText("Adicionar série"))
        compose.onNodeWithText("Adicionar série").performClick()
    }

    private fun waitForText(text: String) {
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitForStartWorkout() {
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodes(hasContentDescription("Iniciar treino")).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun assertFieldValue(tag: String, expected: String) {
        val value = compose.onNodeWithTag(tag).fetchSemanticsNode()
            .config[SemanticsProperties.EditableText].text
        assertEquals(expected, value)
    }
}
