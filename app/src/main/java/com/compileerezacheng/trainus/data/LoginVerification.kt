package com.compileerezacheng.trainus.data

import android.content.Context
import com.compileerezacheng.trainus.BuildConfig
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

/** Remembers which account has a verified session, so that it also opens without a connection. */
internal object VerifiedLogin {
    fun isFor(context: Context, uid: String) = preferences(context).getString("customUid", null) == uid

    fun save(context: Context, uid: String?) = preferences(context).edit().putString("customUid", uid).apply()

    /**
     * Only the session that was open when this version first ran may use its local workouts before being verified.
     * Later sign-ins always need the code, even after a restart.
     */
    fun keepOpenSession(context: Context, uid: String?) {
        val preferences = preferences(context)
        // A legacy verification only grants access to the workouts stored on this device.
        if (!preferences.contains("openSession") || (uid != null && preferences.getString("uid", null) == uid)) {
            preferences.edit().remove("uid").putString("openSession", uid.orEmpty()).apply()
        }
    }

    fun mayWait(context: Context, uid: String) = preferences(context).getString("openSession", null) == uid

    fun signedOut(context: Context) = preferences(context).edit().remove("uid").remove("customUid").putString("openSession", "").apply()

    private fun preferences(context: Context) =
        context.getSharedPreferences("verified-login", Context.MODE_PRIVATE)
}

internal data class LoginReply(
    val verified: Boolean = false,
    val customToken: String? = null,
    val error: String? = null,
    val sentTo: String? = null,
    val attemptsLeft: Int = 0,
    val retryAfter: Int = 0,
)

internal fun parseLoginReply(text: String): LoginReply = try {
    val json = JSONObject(text)
    val ok = json.getBoolean("ok")
    if (ok && json.optBoolean("verified")) {
        val token = json.opt("customToken") as? String
        if (token.isNullOrBlank()) LoginReply(error = "internal") else LoginReply(customToken = token)
    } else LoginReply(
        error = if (ok) null else json.getString("error"),
        sentTo = json.optString("sentTo").ifEmpty { null },
        attemptsLeft = json.optInt("attemptsLeft"),
        retryAfter = json.optInt("retryAfter"),
    )
} catch (_: JSONException) {
    LoginReply(error = "internal")
}

internal fun loginSessionId(provider: String?, claim: Any?): String? =
    (claim as? String)?.takeIf { provider == "custom" && it.matches(Regex("[a-f0-9]{32}")) }

/** Client of functions/apps-script-auth, which verifies each sign-in. */
internal class LoginVerification(private val db: FirebaseFirestore = FirebaseFirestore.getInstance()) {
    private suspend fun session(user: FirebaseUser): DocumentReference? {
        val token = user.getIdToken(false).awaitResult()
        return loginSessionId(token.signInProvider, token.claims["trainusSession"])
            ?.let { db.document("mfaSessions/${user.uid}/sessions/$it") }
    }

    /** Throws if the server does not answer, for example without a connection. */
    suspend fun isVerified(user: FirebaseUser): Boolean = session(user)?.let { isActive(it) } == true

    /** Whether the user had a verified session that was deleted or is more than 90 days old. */
    suspend fun hasEnded(user: FirebaseUser): Boolean = session(user)?.let { !isActive(it) } == true

    private suspend fun isActive(session: DocumentReference): Boolean = try {
        session.get(Source.SERVER).awaitResult().exists()
    } catch (failure: FirebaseFirestoreException) {
        // The rules refuse to read an expired session.
        if (failure.code != FirebaseFirestoreException.Code.PERMISSION_DENIED) throw failure
        false
    }

    /** Ends only the session of this device. */
    suspend fun revoke(user: FirebaseUser) {
        session(user)?.delete()?.awaitResult()
    }

    /** Google sign-ins need no code, so they can be confirmed without asking the user. */
    suspend fun confirmGoogle(user: FirebaseUser): Boolean =
        user.getIdToken(false).awaitResult().signInProvider == GoogleAuthProvider.PROVIDER_ID && send(user).verified

    suspend fun send(user: FirebaseUser): LoginReply = request(user, JSONObject().put("action", "send"))

    suspend fun verify(user: FirebaseUser, code: String): LoginReply =
        request(user, JSONObject().put("action", "verify").put("code", code))

    private suspend fun request(user: FirebaseUser, body: JSONObject): LoginReply {
        if (BuildConfig.MFA_URL.isEmpty()) return LoginReply(error = "internal")
        body.put("idToken", user.getIdToken(false).awaitResult().token)
        val reply = withContext(Dispatchers.IO) {
            // Apps Script answers with a redirect, which HttpURLConnection follows with a GET.
            val connection = URL(BuildConfig.MFA_URL).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 15_000
                connection.readTimeout = 60_000
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "text/plain")
                connection.outputStream.use { it.write(body.toString().toByteArray()) }
                val stream = if (connection.responseCode < 400) connection.inputStream else connection.errorStream
                parseLoginReply(stream?.bufferedReader()?.use { it.readText() }.orEmpty())
            } finally {
                connection.disconnect()
            }
        }
        val customToken = reply.customToken ?: return reply
        val auth = FirebaseAuth.getInstance()
        if (auth.currentUser?.uid != user.uid) return LoginReply(error = "invalid-token")
        val sessionUser = auth.signInWithCustomToken(customToken).awaitResult().user
        if (sessionUser == null || sessionUser.uid != user.uid) {
            auth.signOut()
            return LoginReply(error = "invalid-token")
        }
        return if (isVerified(sessionUser) && auth.currentUser?.uid == user.uid) LoginReply(verified = true)
        else LoginReply(error = "invalid-token")
    }
}
