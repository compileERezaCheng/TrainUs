package com.compileerezacheng.trainus

import android.Manifest
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.compileerezacheng.trainus.domain.GroupInviteCode
import com.compileerezacheng.trainus.data.LocalWorkoutRepository
import com.compileerezacheng.trainus.data.FirebaseSocialRepository
import com.compileerezacheng.trainus.data.awaitResult
import com.compileerezacheng.trainus.data.saveDisplayName
import com.compileerezacheng.trainus.domain.Exercise
import com.compileerezacheng.trainus.domain.ExerciseSet
import com.compileerezacheng.trainus.domain.MuscleGroup
import com.compileerezacheng.trainus.domain.User
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FirebaseAppFlowTest {
    @get:Rule(order = 0) internal val locale = PortugueseUiTestRule()
    @get:Rule val compose = createEmptyComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val auth = FirebaseAuth.getInstance()
    private var createdUid: String? = null

    @Test
    fun accountLoginAndOfflineWorkoutResumeStayOnTheActiveUid() {
        check(BuildConfig.FIREBASE_USE_EMULATORS) { "This test requires the Firebase emulators." }
        if (Build.VERSION.SDK_INT >= 37) {
            InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(
                context.packageName,
                Manifest.permission.ACCESS_LOCAL_NETWORK,
            )
        }
        auth.signOut()
        val nick = "Treinadora${UUID.randomUUID().toString().take(6)}"
        val email = "trainus-${UUID.randomUUID()}@example.test"
        val password = "secret123"
        val firestore = FirebaseFirestore.getInstance()
        var scenario: ActivityScenario<MainActivity>? = null
        var networkDisabled = false
        try {
            scenario = ActivityScenario.launch(MainActivity::class.java)
            waitForTag("auth-submit")
            compose.onNodeWithTag("auth-toggle").performScrollTo().performClick()
            compose.onNodeWithTag("auth-nick").performTextInput("$nick teste")
            compose.onNodeWithTag("auth-email").performTextInput(email)
            compose.onNodeWithTag("auth-password").performTextInput(password)
            closeSoftKeyboard()
            compose.onNodeWithTag("auth-submit").assertIsNotEnabled()
            compose.onNodeWithTag("body-figure-option-FEMALE").performScrollTo().performClick()
            compose.onNodeWithTag("auth-submit").assertIsNotEnabled()
            compose.onNodeWithTag("auth-nick").performScrollTo().performTextReplacement(nick)
            compose.onNodeWithTag("auth-submit").performScrollTo().performClick()
            waitForTag("login-code")
            compose.onNodeWithTag("nav-GROUPS").assertDoesNotExist()
            compose.onNodeWithTag("login-code-submit").assertIsNotEnabled()
            compose.onNodeWithTag("login-code-resend").assertIsNotEnabled()
            compose.onNodeWithTag("login-code").performTextInput("000000")
            compose.onNodeWithTag("login-code-submit").performClick()
            waitForText("Código errado. Tens mais 2 tentativas.")
            restoreVerifiedSession(scenario)
            waitForText("Grupos")
            compose.onNodeWithTag("nav-NOTIFICATIONS").performClick()
            waitForText("Notificações")
            compose.onNodeWithContentDescription("Voltar").performClick()
            compose.onNodeWithTag("nav-BODY").performClick()
            waitForTag("body-art-FEMALE-FRONT")
            compose.onNodeWithTag("nav-GROUPS").performClick()
            compose.onNodeWithTag("nav-PROFILE").performClick()
            waitForText(nick)
            compose.onNodeWithTag("profile-settings").performClick()
            compose.onNodeWithTag("body-figure-option-FEMALE").assertIsSelected()
            compose.onNodeWithTag("body-figure-option-MALE").performScrollTo().performClick()
            compose.onNodeWithText("Terminar sessão").performScrollTo().performClick()
            compose.onNodeWithTag("confirm-sign-out").performClick()
            waitForTag("auth-submit")
            compose.onNodeWithTag("body-figure-option-FEMALE").assertDoesNotExist()
            compose.onNodeWithTag("auth-email").performTextReplacement(email)
            compose.onNodeWithTag("auth-password").performTextReplacement(password)
            compose.onNodeWithTag("auth-submit").performClick()
            waitForText(context.getString(R.string.login_code_too_soon))
            restoreVerifiedSession(scenario)
            waitForText("Grupos")
            scenario.onActivity { createdUid = auth.currentUser?.uid }
            val uid = checkNotNull(createdUid)
            compose.onNodeWithTag("nav-BODY").performClick()
            waitForTag("body-art-MALE-FRONT")
            compose.onNodeWithTag("nav-GROUPS").performClick()
            compose.onNodeWithTag("nav-PROFILE").performClick()
            waitForText(nick)

            val user = User(uid, nick)
            val workouts = LocalWorkoutRepository(context)
            val bench = Exercise("bench-press", "Supino", setOf(MuscleGroup.CHEST))
            runBlocking {
                val old = workouts.startOrResumeWorkout(user)
                workouts.recordSet(uid, old.id, ExerciseSet(bench, 8, 40.0))
                workouts.completeWorkout(uid, old.id)
                val active = workouts.startOrResumeWorkout(user)
                workouts.recordSet(uid, active.id, ExerciseSet(bench, 8, 45.0))
            }

            scenario.close()
            scenario = null
            networkDisabled = true
            runBlocking { firestore.disableNetwork().awaitResult() }
            scenario = ActivityScenario.launch(MainActivity::class.java)
            waitForTag("groups-loading")
            compose.onNodeWithText(context.getString(R.string.groups_offline)).assertDoesNotExist()
            waitForText("Grupos")
            waitForText("Não foi possível carregar os grupos. Os treinos guardados continuam disponíveis.")
            compose.onNodeWithTag("nav-TRAINING").performClick()
            waitForText("Treino em curso")
            compose.onNodeWithTag("repetitions").performTextReplacement("10")
            compose.onNodeWithTag("weight").performTextReplacement("55")
            compose.onNodeWithTag("workouts").performScrollToNode(hasTestTag("save-set"))
            compose.onNodeWithTag("save-set").performClick()
            waitForText("55 kg × 10")

            runBlocking {
                val history = workouts.getWorkoutHistory(uid)
                val active = checkNotNull(workouts.getActiveWorkout(uid))
                assertEquals(1, history.size)
                assertEquals(uid, history.single().userId)
                assertEquals(uid, active.userId)
                assertEquals(listOf(45.0, 55.0), active.sets.map { it.weightKg })
                assertNull(workouts.getActiveWorkout("another-account"))
                assertEquals(0, workouts.getWorkoutHistory("another-account").size)
            }
        } finally {
            scenario?.close()
            if (networkDisabled) runBlocking { firestore.enableNetwork().awaitResult() }
            auth.signOut()
            createdUid?.let { uid ->
                val database = SQLiteDatabase.openDatabase(
                    context.getDatabasePath("workouts.db").path,
                    null,
                    SQLiteDatabase.OPEN_READWRITE,
                )
                try {
                    database.delete("workouts", "user_id = ?", arrayOf(uid))
                } finally {
                    database.close()
                }
                context.getSharedPreferences("profile-cache", 0).edit()
                    .remove("$uid.nick").remove("$uid.photoPath").remove("$uid.photoGeneration").apply()
                context.deleteSharedPreferences("body-$uid")
            }
        }
    }

    @Test
    fun sparkProfilePhotoAndGroupDetailsWorkWithoutFunctionsOrStorage() {
        check(BuildConfig.FIREBASE_USE_EMULATORS) { "This test requires the Firebase emulators." }
        if (Build.VERSION.SDK_INT >= 37) {
            InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(
                context.packageName,
                Manifest.permission.ACCESS_LOCAL_NETWORK,
            )
        }
        auth.signOut()
        val filename = File.createTempFile("trainus-avatar-", ".png", context.cacheDir)
        val bitmap = Bitmap.createBitmap(320, 320, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(android.graphics.Color.BLUE)
            filename.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            bitmap.recycle()
        }
        val social = FirebaseSocialRepository(context)
        val avatar = Uri.fromFile(filename)
        try {
            val uid = runBlocking {
                val account = checkNotNull(
                    auth.createUserWithEmailAndPassword("spark-${UUID.randomUUID()}@example.test", "local-test-123")
                        .awaitResult().user,
                )
                account.saveDisplayName("PerfilSpark")
                account.verifySession()
                social.updateProfile("NomeAtualizado", avatar)
                assertTrue(social.readProfilePhoto("avatars/${account.uid}").isNotEmpty())
                account.uid
            }
            ActivityScenario.launch(MainActivity::class.java).use {
                waitForText("Ainda não pertences a nenhum grupo. Cria um grupo ou aceita um convite para começar.")
                compose.onNodeWithText("Criar grupo").performClick()
                compose.onNodeWithTag("new-group-name").performTextInput("Grupo Spark")
                compose.onNodeWithText("Criar").performClick()
                val group = runBlocking {
                    withTimeout(15_000) { social.observeGroups(uid).first { it.items.size == 1 } }.items.single()
                }
                waitForTag("group-${group.id}")
                compose.onNodeWithTag("group-${group.id}").performClick()
                waitForTag("group-open-details")
                compose.onNodeWithTag("group-open-details").performClick()
                waitForText("NomeAtualizado")
                waitForText("Dono")
                compose.onNodeWithTag("edit-group").performClick()
                compose.onNodeWithTag("edit-group-name").performTextReplacement("Grupo editado")
                compose.onNodeWithText("Guardar").performClick()
                waitForText("Grupo editado")
                waitForText("Membros")
                runBlocking {
                    social.updateGroup(group.id, "Grupo com fotografia", avatar)
                    assertTrue(social.readProfilePhoto("groups/${group.id}/assets/avatar").isNotEmpty())
                    val token = checkNotNull(social.groupInviteCode(group.id))
                    assertEquals(GroupInviteCode.length, token.length)
        assertEquals(token, social.currentGroupInviteCode(group.id))
                    assertEquals("Grupo com fotografia", social.previewGroupInviteCode(token))
                }
                waitForText("Grupo com fotografia")
                compose.onNodeWithText("Sair do grupo").performClick()
                compose.onNodeWithTag("confirm-leave-group").performClick()
                waitForText("Pertences a 0 de 3 grupos.")
            }
        } finally {
            filename.delete()
            auth.signOut()
        }
    }

    private fun restoreVerifiedSession(scenario: ActivityScenario<MainActivity>) {
        runBlocking { checkNotNull(auth.currentUser).verifySession() }
        scenario.recreate()
    }

    private fun waitForText(text: String) {
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitForTag(tag: String) {
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.onAllNodes(androidx.compose.ui.test.hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
