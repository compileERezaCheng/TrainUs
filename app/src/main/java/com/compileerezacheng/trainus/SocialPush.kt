package com.compileerezacheng.trainus

import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.exceptions.ClearCredentialException
import com.compileerezacheng.trainus.data.LoginVerification
import com.compileerezacheng.trainus.data.VerifiedLogin
import com.compileerezacheng.trainus.data.awaitResult
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal object SocialPush {
    private val enabled = BuildConfig.SOCIAL_PUSH_ENABLED && !BuildConfig.FIREBASE_USE_EMULATORS
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var syncJob: Job? = null
    private var signingOut = false

    fun sync(context: Context, fid: String? = null) {
        if (!enabled) return
        val app = context.applicationContext
        scope.launch {
            if (signingOut) return@launch
            val auth = FirebaseAuth.getInstance()
            val uid = auth.currentUser?.uid?.takeIf { VerifiedLogin.isFor(app, it) } ?: return@launch
            syncJob?.cancel()
            syncJob = launch register@ {
                try {
                    val settings = NotificationCenter.preferences(app, uid)
                    if ((!settings.friendRequests && !settings.groupMessages) || !NotificationCenter.notificationsAllowed(app)) {
                        removeBinding(app, uid)
                        return@register
                    }
                    if (fid == null) {
                        FirebaseMessaging.getInstance().register().awaitResult()
                        return@register
                    }
                    if (auth.currentUser?.uid != uid) return@register
                    val file = installationFile(app)
                    val id = file.takeIf { it.isFile }?.readText()
                        ?: UUID.randomUUID().toString().replace("-", "").also(file::writeText)
                    val db = FirebaseFirestore.getInstance()
                    db.runTransaction { transaction ->
                        val slots = slots(uid).map { transaction.get(it) }
                        val slot = slots.firstOrNull { it.getString("installationId") == id }
                            ?: slots.firstOrNull { !it.exists() }
                            ?: error("No notification device slot is available.")
                        transaction.set(slot.reference, mapOf(
                            "uid" to uid,
                            "fid" to fid,
                            "friendRequests" to settings.friendRequests,
                            "groupMessages" to settings.groupMessages,
                            "installationId" to id,
                        ))
                    }.awaitResult()
                    removeLegacyBinding(id)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    Log.w("SocialPush", "Could not synchronize the installation: ${failure.javaClass.simpleName}")
                }
            }
        }
    }

    /** Returns false if the user is already being signed out. */
    fun signOut(context: Context): Boolean {
        if (signingOut) return false
        val auth = FirebaseAuth.getInstance()
        if (BuildConfig.GOOGLE_WEB_CLIENT_ID.isNotEmpty()) forgetGoogleAccount(context)
        signingOut = true
        syncJob?.cancel()
        scope.launch {
            try {
                auth.currentUser?.let { user ->
                    if (enabled && VerifiedLogin.isFor(context, user.uid)) {
                        beforeSignOut("remove the installation", 3_000) { removeBinding(context, user.uid) }
                    }
                    // Last, because nothing else can access Firestore after this.
                    beforeSignOut("end the session", 2_000) { LoginVerification().revoke(user) }
                }
            } finally {
                auth.signOut()
                signingOut = false
            }
        }
        return true
    }

    /** Signing out must also work without a connection, so a failure or a slow reply does not stop it. */
    private suspend fun beforeSignOut(task: String, timeout: Long, action: suspend () -> Unit) {
        try {
            withTimeoutOrNull(timeout) { action() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Log.w("SocialPush", "Could not $task: ${failure.javaClass.simpleName}")
        }
    }

    private fun forgetGoogleAccount(context: Context) {
        scope.launch {
            try {
                CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
            } catch (_: ClearCredentialException) {
                // Devices without Google Play services have nothing to clear.
            }
        }
    }

    private suspend fun removeBinding(context: Context, uid: String) {
        val id = installationFile(context).takeIf { it.isFile }?.readText() ?: return
        FirebaseFirestore.getInstance().runTransaction { transaction ->
            val own = slots(uid).map { transaction.get(it) }.filter { it.getString("installationId") == id }
            own.forEach { transaction.delete(it.reference) }
        }.awaitResult()
        removeLegacyBinding(id)
    }

    private suspend fun removeLegacyBinding(id: String) {
        try {
            binding(id).delete().awaitResult()
        } catch (failure: com.google.firebase.firestore.FirebaseFirestoreException) {
            if (failure.code != com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED) throw failure
        }
    }

    private fun installationFile(context: Context) = context.noBackupFilesDir.resolve("push-installation")

    private fun slots(uid: String) = (0..4).map { binding("$uid:$it") }

    private fun binding(id: String) = FirebaseFirestore.getInstance().collection("pushDevices").document(id)
}

internal class TrainUsMessagingService : FirebaseMessagingService() {
    override fun onRegistered(installationId: String) = SocialPush.sync(this, installationId)

    override fun onMessageReceived(message: RemoteMessage) {
        if (BuildConfig.SOCIAL_PUSH_ENABLED && !BuildConfig.FIREBASE_USE_EMULATORS) {
            NotificationCenter.showSocialPush(this, message.data)
        }
    }
}
