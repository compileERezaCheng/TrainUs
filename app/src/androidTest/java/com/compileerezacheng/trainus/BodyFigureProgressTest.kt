package com.compileerezacheng.trainus

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.compileerezacheng.trainus.data.LocalWorkoutRepository
import com.compileerezacheng.trainus.domain.Exercise
import com.compileerezacheng.trainus.domain.ExerciseSet
import com.compileerezacheng.trainus.domain.MuscleGroup
import com.compileerezacheng.trainus.domain.User
import com.compileerezacheng.trainus.ui.body.BodyFigure
import com.compileerezacheng.trainus.ui.body.BodyScreen
import com.compileerezacheng.trainus.ui.theme.TrainUsTheme
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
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
    fun tappingMusclesChangesDetailsAndRankColorsFitWithoutScrolling() = runBlocking {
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
                        Box(Modifier.size(320.dp, 260.dp)) {
                            BodyScreen(user, repository, BodyFigure.FEMALE)
                        }
                    }
                }
            }
            waitForArt("body-art-FEMALE-FRONT")
            val art = compose.onNodeWithTag("body-art-FEMALE-FRONT").assertIsDisplayed()
            val details = compose.onNodeWithTag("body-muscle-details").assertIsDisplayed()
            assertTrue(art.fetchSemanticsNode().boundsInRoot.right < details.fetchSemanticsNode().boundsInRoot.left)
            compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
                .assertCountEquals(0)
            compose.onNodeWithTag("body-label-CHEST").assertDoesNotExist()
            compose.onNodeWithText("Peito").assertIsDisplayed()
            compose.onNodeWithText("Diamante").assertIsDisplayed()
            compose.onNodeWithText("Peso máximo: 120 kg").assertIsDisplayed()
            val pixels = art.captureToImage().toPixelMap()
            val chest = pixels[(pixels.width * .42f).toInt(), (pixels.height * .27f).toInt()]
            assertTrue(chest.blue - chest.red > .18f)

            art.performTouchInput { click(Offset(width * .50f, height * .38f)) }
            compose.onNodeWithText("Abdominais").assertIsDisplayed()
            compose.onNodeWithText("Sem registo").assertIsDisplayed()
            compose.onNodeWithTag("rank-guide").performClick()
            compose.onNodeWithText("40–79 pontos").assertExists()
            compose.onNodeWithText("Fechar").performClick()

            compose.onNodeWithTag("body-side-BACK").performClick()
            compose.onNodeWithTag("body-art-FEMALE-BACK")
                .performTouchInput { click(Offset(width * .42f, height * .48f)) }
            compose.onNodeWithText("Glúteos").assertIsDisplayed()
        }

        repository.updateCompletedWorkout(user.id, completed.id, listOf(set.copy(weightKg = 0.0)))
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    TrainUsTheme(darkTheme = true, dynamicColor = false) {
                        BodyScreen(user, repository, BodyFigure.FEMALE)
                    }
                }
            }
            waitForArt("body-art-FEMALE-BACK")
            compose.onNodeWithTag("body-side-FRONT").performClick()
            compose.onNodeWithText("Peito").assertIsDisplayed()
            compose.onNodeWithText("Bronze").assertIsDisplayed()
            compose.onNodeWithText("Peso máximo: 0 kg").assertIsDisplayed()
            val pixels = compose.onNodeWithTag("body-art-FEMALE-FRONT").captureToImage().toPixelMap()
            val chest = pixels[(pixels.width * .42f).toInt(), (pixels.height * .27f).toInt()]
            assertTrue(chest.red - chest.blue > .10f)
        }
    }

    private fun waitForArt(tag: String) {
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
