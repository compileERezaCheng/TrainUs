package com.compileerezacheng.trainus

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.hasTestTag
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.compileerezacheng.trainus.data.LocalWorkoutRepository
import com.compileerezacheng.trainus.domain.Exercise
import com.compileerezacheng.trainus.domain.ExerciseSet
import com.compileerezacheng.trainus.domain.MuscleGroup
import com.compileerezacheng.trainus.domain.User
import com.compileerezacheng.trainus.ui.body.BodyScreen
import com.compileerezacheng.trainus.ui.theme.TrainUsTheme
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BodyFigureProgressTest {
    @get:Rule(order = 0) internal val locale = PortugueseUiTestRule()
    @get:Rule val compose = createEmptyComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val databaseName = "body-${UUID.randomUUID()}.db"
    private val repository by lazy { LocalWorkoutRepository(context, databaseName) }

    @After
    fun cleanUp() {
        context.deleteDatabase(databaseName)
    }

    @Test
    fun figureLabelsShowAndRefreshWeightAndRankWithoutOverlap() = runBlocking {
        val user = User("body-test-${UUID.randomUUID()}", "Treinador")
        val bench = Exercise("bench-press", "Supino", setOf(MuscleGroup.CHEST))
        val set = ExerciseSet(bench, 8, 120.0)
        val workout = repository.startOrResumeWorkout(user)
        repository.recordSet(user.id, workout.id, set)
        val completed = repository.completeWorkout(user.id, workout.id)

        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    TrainUsTheme(darkTheme = false, dynamicColor = false) {
                        BodyScreen(user, repository, context)
                    }
                }
            }
            waitForLabel("body-label-CHEST", "120 kg")
            val frontTags = listOf("SHOULDERS", "BICEPS", "CHEST", "ABS", "QUADRICEPS")
            val backTags = listOf("UPPER_BACK", "LATS", "LOWER_BACK", "TRICEPS", "HAMSTRINGS", "CALVES", "GLUTES", "TRAPS")
            compose.onNodeWithTag("body-art-MALE-FRONT").assertExists()
            compose.onNodeWithTag("body-label-FOREARMS").assertExists()
            backTags.forEach { compose.onNodeWithTag("body-label-$it").assertDoesNotExist() }
            val bounds = frontTags.map { tag ->
                compose.onNodeWithTag("body-label-$tag").fetchSemanticsNode().boundsInRoot
            }
            for (left in bounds.indices) for (right in left + 1 until bounds.size) {
                val a = bounds[left]
                val b = bounds[right]
                assertFalse(a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom)
            }
            val initialDescription = compose.onNodeWithTag("body-label-CHEST")
                .fetchSemanticsNode().config[SemanticsProperties.ContentDescription].joinToString()
            assertTrue(initialDescription.contains("Diamante"))
            compose.onNodeWithTag("rank-guide").performClick()
            compose.onNodeWithText("40–79 pontos").assertExists()
            compose.onNodeWithText("Fechar").performClick()

            compose.onNodeWithText("Feminina").performClick()
            compose.onNodeWithTag("body-art-FEMALE-FRONT").assertExists()
            compose.onNodeWithTag("body-label-CHEST").assertTextContains("120 kg", substring = true)
            compose.onNodeWithTag("body-side-BACK").performClick()
            compose.onNodeWithTag("body-art-FEMALE-BACK").assertExists()
            compose.onNodeWithTag("body-label-FOREARMS").assertExists()
            backTags.forEach { compose.onNodeWithTag("body-label-$it").assertExists() }
            frontTags.forEach { compose.onNodeWithTag("body-label-$it").assertDoesNotExist() }
            compose.onNodeWithText("Masculina").performClick()
            compose.onNodeWithTag("body-art-MALE-BACK").assertExists()
        }

        repository.updateCompletedWorkout(user.id, completed.id, listOf(set.copy(weightKg = 0.0)))
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    TrainUsTheme(darkTheme = true, dynamicColor = false) {
                        BodyScreen(user, repository, context)
                    }
                }
            }
            compose.waitUntil(5_000) {
                compose.onAllNodes(hasTestTag("body-side-FRONT"), useUnmergedTree = true)
                    .fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("body-side-FRONT", useUnmergedTree = true).performClick()
            waitForLabel("body-label-CHEST", "0 kg")
            compose.onNodeWithTag("body-rank-CHEST", useUnmergedTree = true).assertExists()
            val description = compose.onNodeWithTag("body-label-CHEST")
                .fetchSemanticsNode().config[SemanticsProperties.ContentDescription].joinToString()
            assertTrue(description.contains("Bronze"))
        }
    }

    private fun waitForLabel(tag: String, text: String) {
        compose.waitUntil(timeoutMillis = 5_000) {
            runCatching {
                compose.onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsProperties.Text]
                    .joinToString().contains(text)
            }.getOrDefault(false)
        }
    }
}
