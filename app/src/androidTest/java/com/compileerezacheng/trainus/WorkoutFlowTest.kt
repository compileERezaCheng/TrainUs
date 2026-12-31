package com.compileerezacheng.trainus

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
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
            compose.onNodeWithText("Iniciar treino").performClick()
            pickExercise("bench-press")
            waitForText("Treino em curso")
            compose.onNodeWithText("Concluir treino").assertIsNotEnabled()
            compose.onNodeWithText("Ainda sem registos").assertExists()

            compose.onNodeWithTag("repetitions-increase").performClick()
            compose.onNodeWithTag("weight-increase").performClick()
            assertFieldValue("repetitions", "1")
            assertFieldValue("weight", "2,5")
            enterSet("0", "-1")
            compose.onNodeWithText("Introduz um número inteiro maior que zero.").assertExists()
            compose.onNodeWithText("Introduz uma carga válida igual ou superior a 0 kg.").assertExists()
            enterSet("8", "42,5")
            waitForSaved("42,5 kg × 8")
            waitForSaved("Registar série 2")
            assertFieldValue("repetitions", "8")
            assertFieldValue("weight", "42,5")
            enterSet("10", "47,5")
            waitForSaved("47,5 kg × 10")

            // Correct the second set, then add one by mistake and delete it.
            compose.onNodeWithText("47,5 kg × 10").performClick()
            waitForText("Guardar série 2")
            enterSet("10", "45")
            waitForSaved("45 kg × 10")
            compose.onNodeWithText("47,5 kg × 10").assertDoesNotExist()
            enterSet("1", "99")
            waitForSaved("99 kg × 1")
            compose.onNodeWithText("99 kg × 1").performClick()
            compose.onNodeWithTag("workouts").performScrollToNode(hasTestTag("delete-set"))
            compose.onNodeWithTag("delete-set").performClick()
            waitForSaved("Registar série 3")
            compose.onNodeWithText("99 kg × 1").assertDoesNotExist()

            compose.onNodeWithTag("workouts").performScrollToNode(hasTestTag("add-exercise"))
            compose.onNodeWithTag("add-exercise").performClick()
            pickExercise("squat")
            waitForSaved("Registar série 1")
            assertFieldValue("repetitions", "")
            assertFieldValue("weight", "")
            enterSet("8", "80")
            waitForSaved("80 kg × 8")
            compose.onNodeWithTag("workout-exercise-bench-press").performClick()
            waitForSaved("Registar série 3")
            assertFieldValue("weight", "45")
        }

        openWorkoutScreen().use {
            waitForSaved("80 kg × 8")
            compose.onNodeWithTag("workout-exercise-bench-press").performClick()
            waitForSaved("42,5 kg × 8")
            waitForSaved("45 kg × 10")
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

            // The next workout suggests the values from the last one.
            compose.onNodeWithTag("tab-TRAINING").performClick()
            waitForStartWorkout()
            compose.onNodeWithText("Iniciar treino").performClick()
            waitForText("Recentes")
            pickExercise("bench-press")
            waitForSaved("Última vez: 42,5 kg × 8 · 40 kg × 11")
            assertFieldValue("repetitions", "8")
            assertFieldValue("weight", "42,5")
        }
    }

    @Test
    fun findsExercisesByFilterAndByNameWithoutAccents() {
        openWorkoutScreen().use {
            waitForStartWorkout()
            compose.onNodeWithText("Iniciar treino").performClick()
            compose.onNodeWithTag("exercise-filters").performScrollToNode(hasTestTag("exercise-filter-machines"))
            compose.onNodeWithTag("exercise-filter-machines").performClick()
            compose.onNodeWithTag("exercise-picker").performScrollToNode(hasTestTag("exercise-option-leg-curl"))
            compose.onNodeWithTag("exercise-search").performTextReplacement("triceps CORDA")
            compose.waitUntil(5_000) {
                compose.onAllNodes(hasTestTag("exercise-option-leg-curl")).fetchSemanticsNodes().isEmpty()
            }
            compose.onNodeWithTag("exercise-option-rope-pushdown").assertExists()
            compose.onNodeWithTag("exercise-option-single-arm-rope-pushdown").assertExists()
            compose.onNodeWithTag("exercise-option-overhead-rope-extension").performClick()
            waitForText("Como estão as roldanas desta máquina?")
            compose.onNodeWithText("Não sei, contar o peso todo").performClick()
            waitForSaved("Registar série 1")
            enterSet("10", "20")
            waitForSaved("20 kg × 10")
            compose.onNodeWithText("Roldanas: conta o peso todo").assertExists()
        }
    }

    @Test
    fun asksForThePulleysOnceAndRecordsTheRealLoad() {
        val repository = LocalWorkoutRepository(context, databaseName)
        val userId = "local-profile"
        fun activeSets() = runBlocking { repository.getActiveWorkout(userId)!!.sets.map { it.weightKg to it.pulleyRatio } }
        fun historySets() = runBlocking {
            repository.getWorkoutHistory(userId).single().sets.map { it.weightKg to it.pulleyRatio }
        }
        openWorkoutScreen().use { scenario ->
            waitForStartWorkout()
            compose.onNodeWithText("Pronto para treinar?").assertExists()
            compose.onNodeWithText("Escolhe um exercício e regista a primeira série.").assertExists()
            compose.onNodeWithTag("last-workout").assertDoesNotExist()
            compose.onNodeWithText("Iniciar treino").performClick()
            pickExercise("cable-pushdown")
            waitForText("Como estão as roldanas desta máquina?")
            compose.onNodeWithTag("save-set").assertDoesNotExist()
            compose.onNodeWithTag("pulley-2").performClick()
            waitForSaved("Registar série 1")

            // The answer is kept while the exercise still has no sets.
            scenario.recreate()
            scenario.onActivity(::showWorkoutScreen)
            waitForSaved("Registar série 1")
            enterSet("10", "40")
            waitForSaved("40 kg × 10")
            compose.onNodeWithText("Roldanas: peso ÷ 2 = 20 kg reais").assertExists()
            compose.onNodeWithText("20 kg reais · Editar").assertExists()
            assertEquals(listOf(20.0 to 2), activeSets())

            // Changing the answer keeps the plates and what was typed, and corrects the real load.
            compose.onNodeWithTag("weight").performTextReplacement("50")
            openPulleyQuestion()
            compose.onNodeWithTag("pulley-dismiss").performClick()
            waitForSaved("Roldanas: peso ÷ 2 = 25 kg reais")
            openPulleyQuestion()
            compose.onNodeWithTag("pulley-2").assertIsSelected()
            compose.onNodeWithTag("pulley-4").performClick()
            waitForText("Tens 1 série com outra divisão. O peso das placas não muda, só a carga real.")
            compose.onNodeWithTag("pulley-dismiss").performClick()
            waitForSaved("Roldanas: peso ÷ 2 = 25 kg reais")
            assertEquals(listOf(20.0 to 2), activeSets())
            openPulleyQuestion()
            compose.onNodeWithTag("pulley-4").performClick()
            compose.onNodeWithText("Enganei-me: corrigir também 1 série").performClick()
            waitForSaved("Roldanas: peso ÷ 4 = 12,5 kg reais")
            assertFieldValue("weight", "50")
            compose.onNodeWithText("10 kg reais · Editar").assertExists()
            assertEquals(listOf(10.0 to 4), activeSets())

            compose.onNodeWithText("40 kg × 10").performClick()
            waitForText("Guardar série 1")
            assertFieldValue("weight", "40")
            compose.onNodeWithTag("change-pulley").assertDoesNotExist()
            enterSet("9", "42")
            waitForSaved("42 kg × 9")
            assertEquals(listOf(10.5 to 4), activeSets())
            compose.onNodeWithText("Concluir treino").performClick()
            waitForStartWorkout()

            // The start page sums up the last workout and starts a recent exercise without asking again.
            compose.onNodeWithTag("last-workout").assertExists()
            compose.onNodeWithTag("start-page").performScrollToNode(hasTestTag("exercise-option-cable-pushdown"))
            optionIn("start-page", "cable-pushdown").performClick()
            waitForSaved("Última vez: 42 kg × 9")
            compose.onNodeWithTag("pulley-question").assertDoesNotExist()
            compose.onNodeWithText("Roldanas: peso ÷ 4 = 10,5 kg reais").assertExists()

            compose.onNodeWithTag("tab-HISTORY").performClick()
            waitForText("Treino 1")
            compose.onNodeWithText("Treino 1").performClick()
            waitForText("Série 1 · 9 repetições · 42 kg · 10,5 kg reais")
            compose.onNodeWithTag("edit-exercise-cable-pushdown").performClick()
            assertFieldValue("edit-weight-0", "42")
            compose.onNodeWithTag("edit-weight-0").performTextReplacement("60")
            scenario.recreate()
            scenario.onActivity(::showWorkoutScreen)
            waitForText("Adicionar série")
            assertFieldValue("edit-weight-0", "60")
            compose.onNodeWithText("Adicionar série").performClick()
            compose.onNodeWithTag("edit-weight-1").performTextReplacement("20")
            compose.onNodeWithTag("edit-repetitions-1").performTextReplacement("5")
            compose.onNodeWithTag("save-workout").performClick()
            waitForText("Série 2 · 5 repetições · 20 kg · 5 kg reais")
            assertEquals(listOf(15.0 to 4, 5.0 to 4), historySets())

            // An exercise without a cable keeps the typed weight and drops the pulleys.
            compose.onNodeWithTag("edit-exercise-cable-pushdown").performClick()
            compose.onNodeWithText("Trocar exercício").performClick()
            pickExercise("bench-press")
            compose.onNodeWithTag("save-workout").performClick()
            waitForText("Série 1 · 9 repetições · 60 kg")
            assertEquals(listOf(60.0 to null, 5.0 to 4), historySets())
        }
    }

    @Test
    fun changingTheExerciseInHistoryUsesTheRatioOfTheNewExercise() {
        val userId = "local-profile"
        val pushdown = Exercise("cable-pushdown", "Tríceps na polia com barra", setOf(MuscleGroup.TRICEPS))
        val curl = Exercise("cable-curl", "Curl na polia", setOf(MuscleGroup.BICEPS))
        val repository = LocalWorkoutRepository(context, databaseName)
        runBlocking {
            for (set in listOf(ExerciseSet(curl, 8, 10.0, pulleyRatio = 2), ExerciseSet(pushdown, 8, 10.0, pulleyRatio = 4))) {
                val workout = repository.startOrResumeWorkout(User(userId, "Perfil local"))
                repository.recordSet(userId, workout.id, set)
                repository.completeWorkout(userId, workout.id)
            }
        }
        fun changeExercise(id: String) {
            compose.onNodeWithTag("change-exercise-0").performClick()
            pickExercise(id)
        }
        openWorkoutScreen().use {
            waitForStartWorkout()
            compose.onNodeWithTag("tab-HISTORY").performClick()
            waitForText("Treino 2")
            compose.onNodeWithText("Treino 2").performClick()
            compose.onNodeWithTag("edit-exercise-cable-pushdown").performClick()
            // Never used, so it must be answered, then back to the original, then one with its own answer in history.
            changeExercise("face-pull")
            compose.onNodeWithTag("pulley-dismiss").assertDoesNotExist()
            compose.onNodeWithTag("save-workout").performClick()
            waitForText("Indica as roldanas antes de guardar.")
            compose.onNodeWithTag("history-editor").performScrollToNode(hasTestTag("pulley-unknown"))
            compose.onNodeWithTag("pulley-unknown").performClick()
            waitForText("Roldanas: conta o peso todo")
            compose.onNodeWithText("Indica as roldanas antes de guardar.").assertDoesNotExist()
            compose.onNodeWithTag("edit-set-0").performClick()
            waitForText("Série 1 · 8 repetições · 40 kg")
            compose.onNodeWithTag("edit-set-0").performClick()
            changeExercise("cable-pushdown")
            compose.onNodeWithTag("edit-set-0").performClick()
            waitForText("Série 1 · 8 repetições · 40 kg · 10 kg reais")
            compose.onNodeWithTag("edit-set-0").performClick()
            changeExercise("cable-curl")
            // A new set belongs to the exercise being edited, not to the one just chosen above.
            compose.onNodeWithText("Adicionar série").performClick()
            compose.onNodeWithTag("edit-weight-1").performTextReplacement("20")
            compose.onNodeWithTag("edit-repetitions-1").performTextReplacement("5")
            compose.onNodeWithTag("save-workout").performClick()
            waitForText("Série 1 · 8 repetições · 40 kg · 20 kg reais")
        }
        assertEquals(
            listOf(Triple("cable-curl", 20.0, 2), Triple("cable-pushdown", 5.0, 4)),
            runBlocking { repository.getWorkoutHistory(userId).first().sets }
                .map { Triple(it.exercise.id, it.weightKg, it.pulleyRatio) },
        )
    }

    @Test
    fun aNewRatioForTheNextSetsLeavesTheLoggedOnesAlone() {
        val repository = LocalWorkoutRepository(context, databaseName)
        fun activeSets() = runBlocking {
            repository.getActiveWorkout("local-profile")!!.sets.map { it.weightKg to it.pulleyRatio }
        }
        openWorkoutScreen().use { scenario ->
            waitForStartWorkout()
            compose.onNodeWithText("Iniciar treino").performClick()
            pickExercise("cable-curl")
            waitForText("Como estão as roldanas desta máquina?")
            compose.onNodeWithTag("pulley-2").performClick()
            waitForSaved("Registar série 1")
            enterSet("10", "40")
            waitForSaved("Registar série 2")
            openPulleyQuestion()
            compose.onNodeWithTag("pulley-4").performClick()
            waitForText("Corrigir as séries já registadas?")
            scenario.recreate()
            scenario.onActivity(::showWorkoutScreen)
            waitForText("Mudei de máquina: só as próximas")
            compose.onNodeWithTag("pulley-next").performClick()
            waitForSaved("Roldanas: peso ÷ 4 = 10 kg reais")
            assertEquals(listOf(20.0 to 2), activeSets())

            scenario.recreate()
            scenario.onActivity(::showWorkoutScreen)
            waitForSaved("Roldanas: peso ÷ 4 = 10 kg reais")
            enterSet("10", "40")
            waitForSaved("Registar série 3")
            assertEquals(listOf(20.0 to 2, 10.0 to 4), activeSets())
            compose.onNodeWithText("Roldanas: peso ÷ 4 = 10 kg reais").assertExists()

            // Corrected in storage but recreated before the question closed: there is nothing left to ask.
            openPulleyQuestion()
            compose.onNodeWithTag("pulley-2").performClick()
            waitForText("Corrigir as séries já registadas?")
            runBlocking {
                val active = repository.getActiveWorkout("local-profile")!!
                repository.updateActiveSets("local-profile", active.id, active.sets.map { it.withPulleyRatio(2) })
            }
            scenario.recreate()
            scenario.onActivity(::showWorkoutScreen)
            waitForSaved("Roldanas: peso ÷ 2 = 20 kg reais")
            compose.onNodeWithTag("pulley-correction").assertDoesNotExist()

            // The workout ends while its page is saved in another tab: the next one follows the history again.
            openPulleyQuestion()
            compose.onNodeWithTag("pulley-4").performClick()
            compose.onNodeWithTag("pulley-next").performClick()
            waitForSaved("Roldanas: peso ÷ 4 = 10 kg reais")
            compose.onNodeWithTag("tab-HISTORY").performClick()
            runBlocking { repository.completeWorkout("local-profile", repository.getActiveWorkout("local-profile")!!.id) }
            scenario.recreate()
            scenario.onActivity(::showWorkoutScreen)
            waitForText("Treino 1")
            compose.onNodeWithTag("tab-TRAINING").performClick()
            waitForStartWorkout()
            compose.onNodeWithText("Iniciar treino").performClick()
            pickExercise("cable-curl")
            waitForSaved("Roldanas: peso ÷ 2 = 20 kg reais")
        }
    }

    @Test
    fun givesOldSetsARatioOnlyWhenAsked() {
        val userId = "local-profile"
        val curl = Exercise("cable-curl", "Curl na polia", setOf(MuscleGroup.BICEPS))
        val pushdown = Exercise("cable-pushdown", "Tríceps na polia com barra", setOf(MuscleGroup.TRICEPS))
        val old = listOf(ExerciseSet(curl, 8, 40.0), ExerciseSet(curl, 6, 30.0), ExerciseSet(pushdown, 8, 20.0))
        val repository = LocalWorkoutRepository(context, databaseName)
        runBlocking {
            val workout = repository.startOrResumeWorkout(User(userId, "Perfil local"))
            repository.updateActiveSets(userId, workout.id, old)
            repository.completeWorkout(userId, workout.id)
        }
        fun savedSets() = runBlocking { repository.getWorkoutHistory(userId).single().sets }
        openWorkoutScreen().use { scenario ->
            waitForStartWorkout()
            compose.onNodeWithTag("tab-HISTORY").performClick()
            waitForText("Treino 1")
            compose.onNodeWithText("Treino 1").performClick()
            compose.onNodeWithTag("edit-exercise-cable-curl").performClick()
            compose.onNodeWithText("Roldanas: por indicar, conta o peso todo").assertExists()
            compose.onNodeWithTag("edit-repetitions-0").performTextReplacement("9")
            compose.onNodeWithTag("save-workout").performClick()
            waitForText("Série 1 · 9 repetições · 40 kg")
            assertEquals(listOf(old[0].copy(repetitions = 9), old[1], old[2]), savedSets())

            compose.onNodeWithTag("edit-exercise-cable-curl").performClick()
            compose.onNodeWithTag("change-pulley").performClick()
            compose.onNodeWithTag("pulley-2").performClick()
            waitForText("Roldanas: peso ÷ 2 = 20 kg reais")
            scenario.recreate()
            scenario.onActivity(::showWorkoutScreen)
            waitForText("Roldanas: peso ÷ 2 = 20 kg reais")
            assertFieldValue("edit-weight-0", "40")
            compose.onNodeWithTag("save-workout").performClick()
            waitForText("Série 2 · 6 repetições · 30 kg · 15 kg reais")
            assertEquals(listOf(20.0 to 2, 15.0 to 2, 20.0 to null), savedSets().map { it.weightKg to it.pulleyRatio })

            // The answer covers the other sets of that exercise even if the row that asked goes back.
            compose.onNodeWithTag("edit-exercise-cable-curl").performClick()
            compose.onNodeWithTag("change-exercise-0").performClick()
            pickExercise("cable-pushdown")
            compose.onNodeWithTag("pulley-4").performClick()
            waitForText("Roldanas: peso ÷ 4 = 10 kg reais")
            compose.onNodeWithTag("change-exercise-0").performClick()
            pickExercise("cable-curl")
            waitForText("Roldanas: peso ÷ 2 = 20 kg reais")
            compose.onNodeWithTag("save-workout").performClick()
            waitForText("Série 1 · 8 repetições · 20 kg · 5 kg reais")
            assertEquals(listOf(20.0 to 2, 15.0 to 2, 5.0 to 4), savedSets().map { it.weightKg to it.pulleyRatio })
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
        repository.recordSet(user.id, first.id, firstSet)
        repository.updateActiveSets(user.id, first.id, listOf(firstSet, secondSet))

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

    private fun openWorkoutScreen() =
        ActivityScenario.launch(ComponentActivity::class.java).onActivity(::showWorkoutScreen)

    private fun showWorkoutScreen(activity: ComponentActivity) {
        val repository = LocalWorkoutRepository(context, databaseName)
        activity.setContent {
            TrainUsTheme { WorkoutScreen(repository) }
        }
    }

    private fun openPulleyQuestion() {
        compose.onNodeWithTag("workouts").performScrollToNode(hasTestTag("change-pulley"))
        compose.onNodeWithTag("change-pulley").performClick()
        waitForText("Como estão as roldanas desta máquina?")
    }

    private fun pickExercise(id: String) {
        val option = "exercise-option-$id"
        compose.onNodeWithTag("exercise-picker").performScrollToNode(hasTestTag(option))
        optionIn("exercise-picker", id).performClick()
    }

    // The start page behind the picker can show the same exercise.
    private fun optionIn(list: String, id: String) =
        compose.onNode(hasTestTag("exercise-option-$id") and hasAnyAncestor(hasTestTag(list)))

    private fun enterSet(repetitions: String, weight: String) {
        compose.onNodeWithTag("workouts").performScrollToNode(hasTestTag("repetitions"))
        compose.onNodeWithTag("repetitions").performTextReplacement(repetitions)
        compose.onNodeWithTag("weight").performTextReplacement(weight)
        compose.onNodeWithTag("workouts").performScrollToNode(hasTestTag("save-set"))
        compose.onNodeWithTag("save-set").performClick()
    }

    // The form is enabled again only after the save and its follow-up changes are done.
    private fun waitForSaved(text: String) {
        waitForText(text)
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodes(hasTestTag("save-set") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitForText(text: String) {
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitForStartWorkout() {
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodes(hasText("Iniciar treino") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun assertFieldValue(tag: String, expected: String) {
        val value = compose.onNodeWithTag(tag).fetchSemanticsNode()
            .config[SemanticsProperties.EditableText].text
        assertEquals(expected, value)
    }
}
