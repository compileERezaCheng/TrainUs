package com.compileerezacheng.trainus

import com.compileerezacheng.trainus.data.awaitResult
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private const val DOCUMENTS = "projects/demo-trainus/databases/(default)/documents"

/** The Auth emulator accepts a JSON payload in place of a signed custom token. */
internal suspend fun FirebaseUser.verifySession(
    auth: FirebaseAuth = FirebaseAuth.getInstance(),
    verifiedAt: Instant = Instant.now(),
) {
    check(BuildConfig.FIREBASE_USE_EMULATORS && auth.currentUser?.uid == uid)
    val session = UUID.randomUUID().toString().replace("-", "")
    val timestamp = JSONObject().put("timestampValue", verifiedAt.toString())
    adminWrite("mfaSessions/$uid/sessions/$session", JSONObject().put("verifiedAt", timestamp))
    val token = JSONObject().put("uid", uid).put("claims", JSONObject().put("trainusSession", session))
    auth.signInWithCustomToken(token.toString()).awaitResult()
}

/** Sets the email that apps-script-auth keeps for the account after its first verified sign-in. */
internal suspend fun setVerifiedEmail(uid: String, email: String) =
    adminWrite("mfaSessions/$uid", JSONObject().put("email", JSONObject().put("stringValue", email)))

private suspend fun adminWrite(path: String, fields: JSONObject) = withContext(Dispatchers.IO) {
    val write = JSONObject().put("update", JSONObject().put("name", "$DOCUMENTS/$path").put("fields", fields))
    val connection = URL("http://10.0.2.2:8080/v1/$DOCUMENTS:commit").openConnection() as HttpURLConnection
    connection.doOutput = true
    connection.setRequestProperty("Authorization", "Bearer owner")
    connection.setRequestProperty("Content-Type", "application/json")
    connection.outputStream.use { it.write(JSONObject().put("writes", JSONArray().put(write)).toString().toByteArray()) }
    check(connection.responseCode == 200) { "The Firestore emulator refused the write (${connection.responseCode})." }
}
