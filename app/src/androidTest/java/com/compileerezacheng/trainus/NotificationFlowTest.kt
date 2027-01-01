package com.compileerezacheng.trainus

import android.Manifest
import android.os.Build
import android.os.SystemClock
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.core.app.NotificationManagerCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.compileerezacheng.trainus.data.FirebaseSocialRepository
import com.compileerezacheng.trainus.data.VerifiedLogin
import com.compileerezacheng.trainus.data.awaitResult
import com.compileerezacheng.trainus.data.saveDisplayName
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreSettings
import java.util.Calendar
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

@RunWith(AndroidJUnit4::class)
// Check the initial denied state before a test grants permission to the runner process.
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class NotificationFlowTest {
    @get:Rule(order = 0) internal val locale = PortugueseUiTestRule()
    @get:Rule val compose = createEmptyComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val auth = FirebaseAuth.getInstance()

    @Test
    fun twoAccountsReceiveAndOpenFriendAndGroupAlertsThenSwitchSessions() {
        check(BuildConfig.FIREBASE_USE_EMULATORS) { "This test requires the Firebase emulators." }
        grantTestPermissions()
        auth.signOut()
        val suffix = UUID.randomUUID().toString().take(8)
        val aEmail = "notify-a-$suffix@example.test"
        val bEmail = "notify-b-$suffix@example.test"
        val password = "secret123"
        val name = "Avisos$suffix"
        val secondName = "Segundo$suffix"
        val socialA = FirebaseSocialRepository(context)
        var scenario: ActivityScenario<MainActivity>? = null
        var secondary: FirebaseApp? = null
        var secondAuth: FirebaseAuth? = null
        try {
            val aUid = withTestTimeout {
                val account = checkNotNull(auth.createUserWithEmailAndPassword(aEmail, password).awaitResult().user)
                account.saveDisplayName(name)
                account.verifySession(auth)
                socialA.createProfile(name)
                account.uid
            }
            NotificationCenter.savePreferences(context, aUid, NotificationPreferences(friendRequests = true, groupMessages = true))
            scenario = ActivityScenario.launch(MainActivity::class.java)
            waitForText("Grupos")
            withTestTimeout {
                withTimeout(15_000) {
                    socialA.observeFriendships(aUid).first { !it.loading && !it.unavailable }
                }
            }
            // The app only alerts for requests that arrive after it has shown the first list.
            compose.waitForIdle()
            SystemClock.sleep(1_000)
            compose.waitForIdle()

            val options = FirebaseOptions.Builder()
                .setApplicationId(BuildConfig.FIREBASE_APP_ID)
                .setApiKey(BuildConfig.FIREBASE_API_KEY)
                .setProjectId(BuildConfig.FIREBASE_PROJECT_ID)
                .build()
            secondary = checkNotNull(FirebaseApp.initializeApp(context, options, "notification-test-$suffix"))
            secondAuth = FirebaseAuth.getInstance(secondary!!).apply { useEmulator("10.0.2.2", 9099) }
            val secondDb = FirebaseFirestore.getInstance(secondary!!).apply {
                firestoreSettings = FirebaseFirestoreSettings.Builder().setPersistenceEnabled(false).build()
                useEmulator("10.0.2.2", 8080)
            }
            val socialB = FirebaseSocialRepository(context, secondDb, secondAuth!!)
            val bUid = withTestTimeout {
                val account = checkNotNull(secondAuth!!.createUserWithEmailAndPassword(bEmail, password).awaitResult().user)
                account.saveDisplayName(secondName)
                account.verifySession(secondAuth)
                socialB.createProfile(secondName)
                account.uid
            }

            withTestTimeout { socialB.requestFriend(aUid) }
            val friend = waitForNotification(context.getString(R.string.notification_friend_title))
            assertEquals(
                context.getString(R.string.notification_private_text),
                friend.notification.publicVersion.extras.getCharSequence(android.app.Notification.EXTRA_TEXT).toString(),
            )
            checkNotNull(friend.notification.contentIntent).send()
            waitForTag("friend-notifications")

            withTestTimeout {
                socialB.createGroup("Grupo$suffix", "Europe/Lisbon")
                val group = withTimeout(15_000) {
                    socialB.observeGroups(bUid).first { it.items.isNotEmpty() }.items.first()
                }
                val invite = checkNotNull(socialB.groupInviteCode(group.id))
                socialA.joinGroupInviteCode(invite)
                withTimeout(15_000) {
                    socialA.observeGroups(aUid).first { state -> state.items.any { it.id == group.id } }
                }
                compose.waitForIdle()
                SystemClock.sleep(1_000)
                socialB.sendMessage(group.id, UUID.randomUUID().toString(), "Mensagem de refer\u00EAncia")
                SystemClock.sleep(1_500)
                socialB.sendMessage(group.id, UUID.randomUUID().toString(), "Mensagem privada de teste")
                val message = waitForNotification(context.getString(R.string.notification_group_title))
                assertTrue(message.notification.extras.getCharSequence(android.app.Notification.EXTRA_TEXT).toString().contains(group.name))
                assertEquals(
                    context.getString(R.string.notification_private_text),
                    message.notification.publicVersion.extras.getCharSequence(android.app.Notification.EXTRA_TEXT).toString(),
                )
                checkNotNull(message.notification.contentIntent).send()
                waitForTag("group-open-details")
                compose.waitUntil(10_000) { NotificationCenter.activeChatGroupId == group.id }

                val notificationsBefore = groupNotificationCount()
                socialB.sendMessage(group.id, UUID.randomUUID().toString(), "Outra mensagem privada")
                SystemClock.sleep(1_500)
                assertEquals(notificationsBefore, groupNotificationCount())
            }

            auth.signOut()
            waitForTag("auth-submit")
            compose.onNodeWithText("J\u00E1 tenho conta").performScrollTo().performClick()
            compose.onNodeWithTag("auth-email").performTextReplacement(bEmail)
            compose.onNodeWithTag("auth-password").performTextReplacement(password)
            compose.onNodeWithTag("auth-submit").performClick()
            waitForTag("login-code")
            runBlocking { checkNotNull(auth.currentUser).verifySession() }
            scenario.recreate()
            waitForText("Grupos")
            compose.onNodeWithTag("group-open-details").assertDoesNotExist()
            compose.waitUntil(5_000) { NotificationCenter.activeChatGroupId == null }
        } finally {
            scenario?.close()
            auth.signOut()
            NotificationCenter.activateAccount(context, null)
            NotificationManagerCompat.from(context).cancelAll()
            secondAuth?.signOut()
            secondary?.delete()
        }
    }

    @Test
    fun deniedNotificationPermissionDoesNotPostAndReminderCanBeReplacedOrCancelled() {
        if (Build.VERSION.SDK_INT < 33) return
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.uiAutomation.revokeRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        val uid = "notification-permission-" + UUID.randomUUID()
        NotificationCenter.appInForeground = true
        NotificationCenter.savePreferences(context, uid, NotificationPreferences(friendRequests = true))
        NotificationCenter.showFriendRequest(context, uid, "denied-test-event")
        assertFalse(NotificationManagerCompat.from(context).activeNotifications.any {
            it.notification.extras.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString() ==
                context.getString(R.string.notification_friend_title)
        })

        val selected = Calendar.getInstance().apply { add(Calendar.MINUTE, 10) }
        NotificationCenter.activateAccount(context, uid)
        NotificationCenter.savePreferences(
            context, uid,
            NotificationPreferences(workoutReminder = true, hour = selected.get(Calendar.HOUR_OF_DAY), minute = selected.get(Calendar.MINUTE)),
        )
        assertTrue(NotificationCenter.hasScheduledReminder(context, uid))
        selected.add(Calendar.MINUTE, 5)
        NotificationCenter.savePreferences(
            context, uid,
            NotificationPreferences(workoutReminder = true, hour = selected.get(Calendar.HOUR_OF_DAY), minute = selected.get(Calendar.MINUTE)),
        )
        assertTrue(NotificationCenter.hasScheduledReminder(context, uid))
        NotificationCenter.savePreferences(context, uid, NotificationPreferences())
        assertFalse(NotificationCenter.hasScheduledReminder(context, uid))
        NotificationCenter.activateAccount(context, null)
        NotificationCenter.appInForeground = false
    }

    @Test
    fun simulatedBackgroundPushChecksAccountPreferencesAndForeground() {
        check(BuildConfig.FIREBASE_USE_EMULATORS) { "This test requires the Firebase emulators." }
        grantTestPermissions()
        auth.signOut()
        val notifications = NotificationManagerCompat.from(context)
        notifications.cancelAll()
        try {
            val email = "push-${UUID.randomUUID()}@example.test"
            val uid = withTestTimeout {
                checkNotNull(auth.createUserWithEmailAndPassword(email, "secret123").awaitResult().user).uid
            }
            val payload = mapOf(
                "uid" to uid,
                "destination" to NotificationCenter.GROUP,
                "eventId" to UUID.randomUUID().toString(),
                "groupId" to UUID.randomUUID().toString(),
            )
            NotificationCenter.appInForeground = false
            NotificationCenter.showSocialPush(context, payload)
            assertEquals(0, groupNotificationCount())
            NotificationCenter.savePreferences(context, uid, NotificationPreferences(groupMessages = true))
            NotificationCenter.showSocialPush(context, payload + ("uid" to "previous-account"))
            assertEquals(0, groupNotificationCount())
            NotificationCenter.appInForeground = true
            NotificationCenter.showSocialPush(context, payload)
            assertEquals(0, groupNotificationCount())
            NotificationCenter.appInForeground = false
            NotificationCenter.showSocialPush(context, payload)
            assertEquals(0, groupNotificationCount())
            VerifiedLogin.save(context, uid)
            NotificationCenter.showSocialPush(context, payload)
            val notice = waitForNotification(context.getString(R.string.notification_group_title))
            assertEquals(
                context.getString(R.string.notification_private_text),
                notice.notification.extras.getCharSequence(android.app.Notification.EXTRA_TEXT).toString(),
            )
            NotificationCenter.showSocialPush(context, payload)
            assertEquals(1, groupNotificationCount())
        } finally {
            NotificationCenter.appInForeground = false
            VerifiedLogin.save(context, null)
            auth.signOut()
            notifications.cancelAll()
        }
    }

    private fun <T> withTestTimeout(block: suspend CoroutineScope.() -> T): T =
        runBlocking { withTimeout(40_000, block) }

    private fun grantTestPermissions() {
        val ui = InstrumentationRegistry.getInstrumentation().uiAutomation
        if (Build.VERSION.SDK_INT >= 33) ui.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        if (Build.VERSION.SDK_INT >= 37) ui.grantRuntimePermission(context.packageName, Manifest.permission.ACCESS_LOCAL_NETWORK)
    }

    private fun waitForNotification(title: String): android.service.notification.StatusBarNotification {
        var found: android.service.notification.StatusBarNotification? = null
        compose.waitUntil(15_000) {
            found = NotificationManagerCompat.from(context).activeNotifications.firstOrNull {
                it.notification.extras.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString() == title
            }
            found != null
        }
        return checkNotNull(found)
    }

    private fun groupNotificationCount() =
        NotificationManagerCompat.from(context).activeNotifications.count {
            it.notification.extras.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString() ==
                context.getString(R.string.notification_group_title)
        }


    private fun waitForText(text: String) {
        compose.waitUntil(15_000) {
            compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitForTag(tag: String) {
        compose.waitUntil(15_000) {
            compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
