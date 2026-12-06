package com.compileerezacheng.trainus

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.compileerezacheng.trainus.data.FirebaseSocialRepository
import com.compileerezacheng.trainus.data.SocialListState
import com.compileerezacheng.trainus.data.LocalWorkoutRepository
import com.compileerezacheng.trainus.data.awaitResult
import com.compileerezacheng.trainus.domain.AccountProfile
import com.compileerezacheng.trainus.domain.User
import com.compileerezacheng.trainus.ui.auth.AuthScreen
import com.compileerezacheng.trainus.ui.body.BodyFigure
import com.compileerezacheng.trainus.ui.body.BodyScreen
import com.compileerezacheng.trainus.ui.groups.GroupsHomeScreen
import com.compileerezacheng.trainus.ui.profile.ProfileScreen
import com.compileerezacheng.trainus.ui.theme.TrainUsTheme
import com.google.firebase.firestore.FirebaseFirestore
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppScreensThemeTest {
    @get:Rule(order = 0) internal val locale = PortugueseUiTestRule()
    @get:Rule val compose = createEmptyComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val databaseName = "screens-${UUID.randomUUID()}.db"
    private val workouts by lazy { LocalWorkoutRepository(context, databaseName) }
    private val social by lazy { FirebaseSocialRepository(context) }

    @After
    fun deleteDatabase() {
        context.deleteDatabase(databaseName)
    }

    @Test
    fun authenticationProfileGroupsAndBodyRenderInLightAndDarkThemes() {
        val firestore = FirebaseFirestore.getInstance()
        runBlocking { firestore.disableNetwork().awaitResult() }
        try {
            checkScreensInBothThemes()
        } finally {
            runBlocking { firestore.enableNetwork().awaitResult() }
        }
    }

    private fun checkScreensInBothThemes() {
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            listOf(false, true).forEach { dark ->
                scenario.onActivity { activity ->
                    activity.setContent { TrainUsTheme(darkTheme = dark, dynamicColor = false) { AuthScreen { _, _ -> } } }
                }
                compose.waitForIdle()
                compose.onNodeWithTag("auth-submit").performScrollTo().assertIsDisplayed()
                compose.onNodeWithTag("auth-email").performScrollTo().assertIsDisplayed()

                scenario.onActivity { activity ->
                    activity.setContent {
                        TrainUsTheme(darkTheme = dark, dynamicColor = false) {
                            ProfileScreen(AccountProfile("theme-$dark", "Treinador", null), social)
                        }
                    }
                }
                compose.waitForIdle()
                compose.onNodeWithText("UID da conta").assertIsDisplayed()
                compose.onNodeWithText("Copiar UID").assertIsDisplayed()
                compose.onNodeWithTag("profile-settings").assertIsDisplayed()

                scenario.onActivity { activity ->
                    activity.setContent {
                        TrainUsTheme(darkTheme = dark, dynamicColor = false) {
                            GroupsHomeScreen(
                                AccountProfile("theme-$dark", "Treinador", null), social, workouts,
                                SocialListState(loading = true), onRetryGroups = {}, onOpenGroup = {},
                            )
                        }
                    }
                }
                compose.waitForIdle()
                compose.onNodeWithText("Grupos").assertIsDisplayed()
                compose.waitUntil(5_000) {
                    compose.onAllNodes(hasTestTag("groups-loading")).fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithTag("groups-loading").assertIsDisplayed()

                scenario.onActivity { activity ->
                    activity.setContent {
                        TrainUsTheme(darkTheme = dark, dynamicColor = false) {
                            BodyScreen(User("theme-$dark", "Treinador"), workouts, BodyFigure.MALE)
                        }
                    }
                }
                compose.waitForIdle()
                compose.waitUntil(5_000) {
                    compose.onAllNodes(hasTestTag("body-art-MALE-FRONT")).fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithTag("body-art-MALE-FRONT")
                    .performTouchInput { click(Offset(width * .50f, height * .38f)) }
                compose.onNodeWithText("Abdominais").assertIsDisplayed()
                compose.onNodeWithText("Sem registo").assertIsDisplayed()
            }
        }
    }
}
