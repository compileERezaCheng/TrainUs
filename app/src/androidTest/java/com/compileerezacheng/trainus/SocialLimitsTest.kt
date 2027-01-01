package com.compileerezacheng.trainus

import android.Manifest
import android.os.Build
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.compileerezacheng.trainus.data.FirebaseSocialRepository
import com.compileerezacheng.trainus.data.SocialOperationException
import com.compileerezacheng.trainus.data.awaitResult
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SocialLimitsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val suffix = UUID.randomUUID().toString().take(8)
    private val apps = mutableListOf<FirebaseApp>()

    @Test
    fun rolesMessagesAndFriendRequestsFollowTheServerRules() {
        check(BuildConfig.FIREBASE_USE_EMULATORS) { "This test requires the Firebase emulators." }
        if (Build.VERSION.SDK_INT >= 37) {
            InstrumentationRegistry.getInstrumentation().uiAutomation
                .grantRuntimePermission(context.packageName, Manifest.permission.ACCESS_LOCAL_NETWORK)
        }
        try {
            runBlocking {
                withTimeout(60_000) {
                    val (ownerUid, owner) = account("Dona")
                    val (adminUid, admin) = account("Admin")
                    val (memberUid, member) = account("Membro")

                    owner.createGroup("Grupo$suffix", "Europe/Lisbon")
                    val groupId = owner.observeGroups(ownerUid).first { it.items.isNotEmpty() }.items.single().id
                    val code = checkNotNull(owner.groupInviteCode(groupId))
                    admin.joinGroupInviteCode(code)
                    member.joinGroupInviteCode(code)

                    owner.promoteGroupMember(groupId, adminUid)
                    owner.promoteGroupMember(groupId, memberUid)
                    assertError(R.string.group_owner_required) { admin.demoteGroupAdmin(groupId, memberUid) }
                    assertError(R.string.group_owner_required) { admin.removeGroupMember(groupId, memberUid) }
                    owner.demoteGroupAdmin(groupId, memberUid)
                    assertError(R.string.group_owner_required) { admin.promoteGroupMember(groupId, memberUid) }

                    val start = SystemClock.elapsedRealtime()
                    repeat(3) { owner.sendMessage(groupId, UUID.randomUUID().toString(), "Mensagem $it") }
                    assertTrue(SystemClock.elapsedRealtime() - start >= 4_000)

                    admin.removeGroupMember(groupId, memberUid)
                    owner.removeGroupMember(groupId, adminUid)

                    owner.requestFriend(memberUid)
                    owner.removeFriend("$ownerUid:$memberUid")
                    val limit = assertError(R.string.friend_request_wait) { owner.requestFriend(memberUid) }
                    assertEquals(60L, limit.arguments.single())
                    member.requestFriend(ownerUid)
                }
            }
        } finally {
            apps.forEach(FirebaseApp::delete)
        }
    }

    private suspend fun account(nick: String): Pair<String, FirebaseSocialRepository> {
        val app = FirebaseApp.initializeApp(context, FirebaseApp.getInstance().options, "$nick-$suffix").also(apps::add)
        val auth = FirebaseAuth.getInstance(app).apply { useEmulator("10.0.2.2", 9099) }
        val db = FirebaseFirestore.getInstance(app).apply { useEmulator("10.0.2.2", 8080) }
        val user = checkNotNull(
            auth.createUserWithEmailAndPassword("$nick-$suffix@example.test", "secret123").awaitResult().user,
        )
        user.verifySession(auth)
        return user.uid to FirebaseSocialRepository(context, db, auth).also { it.createProfile("$nick$suffix") }
    }

    private suspend fun assertError(message: Int, action: suspend () -> Unit): SocialOperationException {
        val failure = runCatching { action() }.exceptionOrNull()
        assertEquals(message, (failure as? SocialOperationException)?.messageRes)
        return failure as SocialOperationException
    }
}
