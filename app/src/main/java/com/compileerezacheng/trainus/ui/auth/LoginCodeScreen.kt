package com.compileerezacheng.trainus.ui.auth

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.compileerezacheng.trainus.R
import com.compileerezacheng.trainus.data.LoginReply
import com.compileerezacheng.trainus.data.LoginVerification
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestoreException
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Seconds left until [until], in the clock of System.currentTimeMillis(). */
@Composable
internal fun secondsUntil(until: Long): Int {
    fun left() = ((until - System.currentTimeMillis() + 999) / 1000).coerceAtLeast(0).toInt()
    val seconds by produceState(left(), until) {
        value = left()
        while (value > 0) {
            delay(500)
            value = left()
        }
    }
    return seconds
}

/** Verifies the session after signing in. Google accounts pass without a code. */
@Composable
internal fun LoginCodeScreen(
    account: FirebaseUser,
    verification: LoginVerification,
    onVerified: () -> Unit,
    onGoogleMismatch: () -> Unit,
    onSkip: (() -> Unit)?,
    onSignOut: () -> Unit,
) {
    var codeRequested by rememberSaveable(account.uid) { mutableStateOf(false) }
    var sentTo by rememberSaveable(account.uid) { mutableStateOf<String?>(null) }
    var retryAt by rememberSaveable(account.uid) { mutableStateOf(0L) }
    var code by rememberSaveable(account.uid) { mutableStateOf("") }
    var pending by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val wait = secondsUntil(retryAt)
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current

    fun handle(reply: LoginReply) {
        if (reply.retryAfter > 0) retryAt = System.currentTimeMillis() + reply.retryAfter * 1000L
        if (reply.error in listOf("locked", "expired")) code = ""
        error = when (reply.error) {
            null -> null
            "wrong-code" -> resources.getQuantityString(
                R.plurals.login_code_wrong, reply.attemptsLeft, reply.attemptsLeft,
            )
            "locked" -> resources.getString(R.string.login_code_locked)
            "expired" -> resources.getString(R.string.login_code_expired)
            "too-soon" -> resources.getString(R.string.login_code_too_soon)
            "quota" -> resources.getString(
                if (reply.retryAfter > 0) R.string.login_code_hourly_limit else R.string.login_code_daily_limit,
            )
            "invalid-token" -> resources.getString(R.string.login_session_invalid)
            else -> resources.getString(R.string.login_code_service_error)
        }
        when {
            reply.verified -> onVerified()
            reply.error == "google-mismatch" -> onGoogleMismatch()
            reply.error == null -> {
                codeRequested = true
                sentTo = reply.sentTo
                code = ""
            }
            // An earlier code may still be on its way.
            reply.error == "too-soon" -> codeRequested = true
        }
    }

    suspend fun attempt(action: suspend () -> Unit) {
        pending = true
        error = null
        try {
            action()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            val offline = failure is IOException || failure is FirebaseNetworkException ||
                (failure as? FirebaseFirestoreException)?.code == FirebaseFirestoreException.Code.UNAVAILABLE
            error = resources.getString(if (offline) R.string.auth_network_error else R.string.login_code_service_error)
        } finally {
            pending = false
        }
    }

    suspend fun requestCode() = attempt {
        if (verification.isVerified(account)) onVerified() else handle(verification.send(account))
    }

    LaunchedEffect(account.uid) {
        if (!codeRequested) requestCode()
        else attempt { if (verification.isVerified(account)) onVerified() }
    }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.login_code_title), style = MaterialTheme.typography.headlineMedium)
        if (codeRequested) {
            Text(
                sentTo?.let { stringResource(R.string.login_code_sent, it) }
                    ?: stringResource(R.string.login_code_help),
                style = MaterialTheme.typography.bodyLarge,
            )
            OutlinedTextField(
                value = code,
                onValueChange = { value -> code = value.filter { it in '0'..'9' }.take(6); error = null },
                label = { Text(stringResource(R.string.login_code)) },
                modifier = Modifier.fillMaxWidth().testTag("login-code"),
                enabled = !pending,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                singleLine = true,
            )
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("login-code-error")) }
        if (codeRequested) {
            Button(
                enabled = !pending && code.length == 6,
                modifier = Modifier.fillMaxWidth().testTag("login-code-submit"),
                onClick = { scope.launch { attempt { handle(verification.verify(account, code)) } } },
            ) { Text(stringResource(R.string.login_code_confirm)) }
        } else if (pending) {
            CircularProgressIndicator()
        }
        if (codeRequested || !pending) {
            OutlinedButton(
                enabled = !pending && wait == 0,
                modifier = Modifier.fillMaxWidth().testTag("login-code-resend"),
                onClick = { scope.launch { requestCode() } },
            ) {
                val label = stringResource(if (codeRequested) R.string.login_code_resend else R.string.retry)
                Text(if (wait == 0) label else "$label (${DateUtils.formatElapsedTime(wait.toLong())})")
            }
        }
        if (onSkip != null) {
            TextButton(onClick = onSkip, enabled = !pending, modifier = Modifier.fillMaxWidth().testTag("login-code-skip")) {
                Text(stringResource(R.string.login_code_skip))
            }
        }
        TextButton(onClick = onSignOut, enabled = !pending, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.sign_out))
        }
    }
}
