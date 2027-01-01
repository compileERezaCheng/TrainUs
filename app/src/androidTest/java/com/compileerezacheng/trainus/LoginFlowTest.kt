package com.compileerezacheng.trainus

import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.core.app.NotificationManagerCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.compileerezacheng.trainus.data.LocalWorkoutRepository
import com.compileerezacheng.trainus.data.LoginReply
import com.compileerezacheng.trainus.data.LoginVerification
import com.compileerezacheng.trainus.data.VerifiedLogin
import com.compileerezacheng.trainus.data.awaitResult
import com.compileerezacheng.trainus.data.decodeAvatar
import com.compileerezacheng.trainus.data.parseLoginReply
import com.compileerezacheng.trainus.data.saveDisplayName
import com.compileerezacheng.trainus.domain.Exercise
import com.compileerezacheng.trainus.domain.ExerciseSet
import com.compileerezacheng.trainus.domain.MuscleGroup
import com.compileerezacheng.trainus.domain.User
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FirebaseFirestore
import java.io.ByteArrayOutputStream
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Needs the Firebase emulators and npm run start:mfa. */
@RunWith(AndroidJUnit4::class)
class LoginFlowTest {
    @get:Rule(order = 0) internal val locale = PortugueseUiTestRule()
    @get:Rule val compose = createEmptyComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val auth = FirebaseAuth.getInstance()
    private val suffix = UUID.randomUUID().toString().take(8)

    @Before
    fun signedOut() {
        check(BuildConfig.FIREBASE_USE_EMULATORS) { "This test requires the Firebase emulators." }
        val ui = InstrumentationRegistry.getInstrumentation().uiAutomation
        if (Build.VERSION.SDK_INT >= 37) ui.grantRuntimePermission(context.packageName, Manifest.permission.ACCESS_LOCAL_NETWORK)
        auth.signOut()
        NotificationCenter.activateAccount(context, null)
    }

    @After
    fun signOut() = auth.signOut()

    @Test
    fun repeatedWrongPasswordsPauseSignInAndMessagesDoNotRevealAccounts() {
        val email = "lock-$suffix@example.test"
        runBlocking { auth.createUserWithEmailAndPassword(email, "secret123").awaitResult() }
        auth.signOut()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            waitForTag("auth-submit")
            compose.onNodeWithTag("auth-nick").assertDoesNotExist()
            compose.onNodeWithTag("auth-toggle").performScrollTo().performClick()
            compose.onNodeWithTag("auth-nick").performTextInput("Nick$suffix")
            compose.onNodeWithTag("auth-email").performTextInput(email)
            compose.onNodeWithTag("auth-password").performTextInput("1234567")
            compose.onNodeWithTag("body-figure-option-MALE").performScrollTo().performClick()
            compose.onNodeWithTag("auth-submit").assertIsNotEnabled()
            compose.onNodeWithTag("auth-password").performTextReplacement("12345678")
            compose.onNodeWithTag("auth-submit").performScrollTo().performClick()
            waitForText(context.getString(R.string.auth_create_failed))

            compose.onNodeWithTag("auth-toggle").performScrollTo().performClick()
            for (missing in listOf(email, "nobody-$suffix@example.test")) {
                compose.onNodeWithTag("auth-email").performScrollTo().performTextReplacement(missing)
                compose.onNodeWithTag("auth-forgot-password").performScrollTo().performClick()
                waitForText(context.getString(R.string.password_reset_sent))
            }
            compose.onNodeWithTag("auth-email").performScrollTo().performTextReplacement(email)
            repeat(3) {
                compose.onNodeWithTag("auth-submit").performScrollTo().assertIsEnabled().performClick()
                waitForText(context.getString(R.string.auth_invalid_credentials))
                compose.onNodeWithTag("auth-password").performScrollTo().performTextReplacement("wrong-$it")
            }
            waitForTag("auth-lockout")
            compose.onNodeWithTag("auth-submit").assertIsNotEnabled()
            scenario.recreate()
            waitForTag("auth-lockout")
            compose.onNodeWithTag("auth-email").performScrollTo().performTextReplacement("other-$suffix@example.test")
            compose.onNodeWithTag("auth-lockout").assertDoesNotExist()
        }
    }

    @Test
    fun passwordSignInCannotReuseAnotherSessionsConfirmation() = runBlocking {
        val email = "parallel-$suffix@example.test"
        val user = checkNotNull(auth.createUserWithEmailAndPassword(email, "secret123").awaitResult().user)
        val verification = LoginVerification()
        assertFalse(verification.isVerified(user))
        user.verifySession()
        assertTrue(verification.isVerified(checkNotNull(auth.currentUser)))
        val other = checkNotNull(auth.signInWithEmailAndPassword(email, "secret123").awaitResult().user)
        assertEquals(user.uid, other.uid)
        assertFalse(verification.isVerified(other))
    }

    @Test
    fun newGoogleAccountCompletesItsProfileWithoutACode() {
        // The Auth emulator accepts unsigned Google tokens.
        val email = "google-$suffix@example.test"
        val uid = runBlocking {
            checkNotNull(auth.signInWithCredential(googleCredential(email, "Madalena")).awaitResult().user).uid
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            waitForTag("setup-nick")
            compose.onNodeWithTag("login-code").assertDoesNotExist()
            assertTrue(VerifiedLogin.isFor(context, uid))
            val token = runBlocking { checkNotNull(auth.currentUser).getIdToken(false).awaitResult() }
            assertEquals("custom", token.signInProvider)
            assertTrue((token.claims["trainusSession"] as String).matches(Regex("[a-f0-9]{32}")))
            compose.onNodeWithTag("setup-nick").performTextInput("G$suffix")
            compose.onNodeWithText("Guardar").assertIsNotEnabled()
            compose.onNodeWithTag("body-figure-option-FEMALE").performClick()
            compose.onNodeWithText("Guardar").performClick()
            waitForText("Grupos")
            assertEquals("G$suffix", auth.currentUser?.displayName)
        }
    }

    @Test
    fun googleAccountWithAnotherEmailIsSentBackToThePassword() {
        runBlocking {
            val credential = googleCredential("intruder-$suffix@example.test", "Outra")
            val user = checkNotNull(auth.signInWithCredential(credential).awaitResult().user)
            setVerifiedEmail(user.uid, "owner-$suffix@example.test")
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            waitForText(context.getString(R.string.auth_google_mismatch))
            assertNull(auth.currentUser)
            compose.onNodeWithTag("auth-forgot-password").assertExists()
        }
    }

    @Test
    fun onlySessionsOpenBeforeTheUpdateUseTheirWorkoutsWithoutTheCode() {
        val firestore = FirebaseFirestore.getInstance()
        val workouts = LocalWorkoutRepository(context)
        val uid = runBlocking {
            val user = checkNotNull(
                auth.createUserWithEmailAndPassword("old-$suffix@example.test", "secret123").awaitResult().user,
            )
            val workout = workouts.startOrResumeWorkout(User(user.uid, "Antiga"))
            val bench = Exercise("bench-press", "Supino", setOf(MuscleGroup.CHEST))
            workouts.recordSet(user.uid, workout.id, ExerciseSet(bench, 8, 40.0))
            workouts.completeWorkout(user.uid, workout.id)
            firestore.disableNetwork().awaitResult()
            user.uid
        }
        // The previous version did not have these preferences.
        context.getSharedPreferences("verified-login", Context.MODE_PRIVATE).edit().clear().commit()
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                // The session was open before the update, and there is no connection.
                waitForTag("login-pending-confirm")
                compose.onNodeWithTag("nav-GROUPS").assertDoesNotExist()
                compose.onNodeWithTag("nav-FRIENDS").assertDoesNotExist()
                waitForText("Iniciar treino")
                compose.onNodeWithTag("nav-HISTORY").performClick()
                waitForText("Treino 1")
                scenario.recreate()
                waitForText("Treino 1")
            }
            ActivityScenario.launch(MainActivity::class.java).use {
                waitForTag("login-pending-confirm")
                compose.onNodeWithTag("nav-HISTORY").performClick()
                waitForText("Treino 1")

                runBlocking { firestore.enableNetwork().awaitResult() }
                compose.onNodeWithTag("login-pending-confirm").performClick()
                waitForTag("login-code")
                compose.onNodeWithTag("login-code-skip").performClick()
                waitForText("Treino 1")
                assertFalse(VerifiedLogin.isFor(context, uid))
                compose.onNodeWithText("Terminar sessão").performClick()
                compose.onNodeWithText("Cancelar").performClick()
                assertEquals(uid, auth.currentUser?.uid)
                compose.onNodeWithText("Terminar sessão").performClick()
                compose.onNodeWithTag("confirm-sign-out").performClick()

                // Knowing the password is not enough to see them again.
                waitForTag("auth-submit")
                compose.onNodeWithTag("auth-email").performScrollTo().performTextInput("old-$suffix@example.test")
                compose.onNodeWithTag("auth-password").performScrollTo().performTextInput("secret123")
                compose.onNodeWithTag("auth-submit").performScrollTo().performClick()
                waitForTag("login-code-resend")
                assertOnlyTheCodeScreen()
            }
            // A new launch, without the saved state of the previous one, still needs the code.
            ActivityScenario.launch(MainActivity::class.java).use {
                waitForTag("login-code-resend")
                assertOnlyTheCodeScreen()
                assertEquals(uid, auth.currentUser?.uid)
                assertEquals(1, runBlocking { workouts.getWorkoutHistory(uid) }.size)
            }
        } finally {
            runBlocking { firestore.enableNetwork().awaitResult() }
        }
    }

    @Test
    fun signingOutClearsTheAccountButKeepsItsWorkouts() {
        val ui = InstrumentationRegistry.getInstrumentation().uiAutomation
        if (Build.VERSION.SDK_INT >= 33) ui.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        val nick = "Saida$suffix"
        val workouts = LocalWorkoutRepository(context)
        val uid = runBlocking {
            val user = checkNotNull(
                auth.createUserWithEmailAndPassword("out-$suffix@example.test", "secret123").awaitResult().user,
            )
            user.saveDisplayName(nick)
            user.verifySession()
            val workout = workouts.startOrResumeWorkout(User(user.uid, nick))
            val bench = Exercise("bench-press", "Supino", setOf(MuscleGroup.CHEST))
            workouts.recordSet(user.uid, workout.id, ExerciseSet(bench, 8, 40.0))
            workouts.completeWorkout(user.uid, workout.id)
            user.uid
        }
        val cache = context.getSharedPreferences("profile-cache", Context.MODE_PRIVATE)
        val notifications = NotificationManagerCompat.from(context)
        ActivityScenario.launch(MainActivity::class.java).use {
            waitForText("Grupos")
            compose.waitUntil(15_000) { cache.contains("$uid.nick") }
            NotificationCenter.showWorkoutReminder(context, uid)
            compose.waitUntil(5_000) { notifications.activeNotifications.isNotEmpty() }
            assertTrue(VerifiedLogin.isFor(context, uid))
            SocialPush.signOut(context)
            waitForTag("auth-submit")
            compose.waitUntil(5_000) { notifications.activeNotifications.isEmpty() }
            assertFalse(cache.contains("$uid.nick"))
            assertFalse(VerifiedLogin.isFor(context, uid))
            assertEquals(1, runBlocking { workouts.getWorkoutHistory(uid) }.size)
        }
    }

    @Test
    fun anExpiredSessionGoesBackToSignInAndKeepsTheActiveWorkout() {
        val workouts = LocalWorkoutRepository(context)
        val uid = accountWithActiveWorkout(workouts, Instant.now() - Duration.ofDays(91))
        ActivityScenario.launch(MainActivity::class.java).use {
            waitForText(context.getString(R.string.login_session_invalid))
            assertNull(auth.currentUser)
            assertFalse(VerifiedLogin.isFor(context, uid))
            assertEquals(1, runBlocking { workouts.getActiveWorkout(uid) }?.sets?.size)
        }
    }

    @Test
    fun withoutAConnectionTheSessionStaysOpenAndSigningOutStillWorks() {
        val firestore = FirebaseFirestore.getInstance()
        val workouts = LocalWorkoutRepository(context)
        val uid = accountWithActiveWorkout(workouts, Instant.now())
        runBlocking { firestore.disableNetwork().awaitResult() }
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                waitForText("Grupos")
                assertTrue(VerifiedLogin.isFor(context, uid))
                SocialPush.signOut(context)
                waitForTag("auth-submit")
                compose.onNodeWithText(context.getString(R.string.login_session_invalid)).assertDoesNotExist()
                assertEquals(1, runBlocking { workouts.getActiveWorkout(uid) }?.sets?.size)
            }
        } finally {
            runBlocking { firestore.enableNetwork().awaitResult() }
        }
    }

    @Test
    fun aDeletedSessionCountsAsEnded() = runBlocking {
        val verification = LoginVerification()
        val user = checkNotNull(
            auth.createUserWithEmailAndPassword("revoke-$suffix@example.test", "secret123").awaitResult().user,
        )
        user.verifySession()
        val current = checkNotNull(auth.currentUser)
        assertFalse(verification.hasEnded(current))
        verification.revoke(current)
        assertTrue(verification.hasEnded(current))
    }

    /** Opens as a session that this device had already confirmed. */
    private fun accountWithActiveWorkout(workouts: LocalWorkoutRepository, verifiedAt: Instant): String = runBlocking {
        val user = checkNotNull(
            auth.createUserWithEmailAndPassword("active-$suffix@example.test", "secret123").awaitResult().user,
        )
        user.saveDisplayName("Ativo$suffix")
        user.verifySession(verifiedAt = verifiedAt)
        VerifiedLogin.save(context, user.uid)
        val workout = workouts.startOrResumeWorkout(User(user.uid, "Ativo$suffix"))
        val bench = Exercise("bench-press", "Supino", setOf(MuscleGroup.CHEST))
        workouts.recordSet(user.uid, workout.id, ExerciseSet(bench, 8, 40.0))
        user.uid
    }

    @Test
    fun avatarsWithAnotherFormatOrTooManyPixelsAreNotDecoded() {
        assertNotNull(decodeAvatar(image(256, 200, Bitmap.CompressFormat.JPEG)))
        assertNull(decodeAvatar(image(257, 200, Bitmap.CompressFormat.JPEG)))
        assertNull(decodeAvatar(image(4000, 4000, Bitmap.CompressFormat.PNG)))
        assertNull(decodeAvatar(image(64, 64, Bitmap.CompressFormat.PNG)))
        assertNull(decodeAvatar("not an image".toByteArray()))
        assertNull(decodeAvatar(byteArrayOf()))
    }

    @Test
    fun loginRepliesThatAreNotJsonCountAsServiceErrors() {
        assertEquals(LoginReply(error = "internal"), parseLoginReply("<html>"))
        assertEquals(LoginReply(error = "internal"), parseLoginReply(""))
        assertEquals(LoginReply(error = "internal"), parseLoginReply("""{"ok":true,"verified":true}"""))
        assertEquals(LoginReply(error = "internal"), parseLoginReply("""{"ok":true,"verified":true,"customToken":null}"""))
        assertEquals(LoginReply(customToken = "exchange"), parseLoginReply("""{"ok":true,"verified":true,"customToken":"exchange"}"""))
        assertEquals(
            LoginReply(error = "wrong-code", attemptsLeft = 2),
            parseLoginReply("""{"ok":false,"error":"wrong-code","attemptsLeft":2}"""),
        )
    }

    private fun assertOnlyTheCodeScreen() {
        compose.onNodeWithTag("login-code-skip").assertDoesNotExist()
        compose.onNodeWithTag("nav-HISTORY").assertDoesNotExist()
    }

    private fun googleCredential(email: String, name: String) = GoogleAuthProvider.getCredential(
        """{"sub":"$suffix-$email","email":"$email","email_verified":true,"name":"$name"}""", null,
    )

    private fun image(width: Int, height: Int, format: Bitmap.CompressFormat): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        return ByteArrayOutputStream().also { bitmap.compress(format, 80, it); bitmap.recycle() }.toByteArray()
    }

    private fun waitForText(text: String) = compose.waitUntil(20_000) {
        compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun waitForTag(tag: String) = compose.waitUntil(20_000) {
        compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
    }
}
