package com.compileerezacheng.trainus.ui.auth

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.compileerezacheng.trainus.R
import com.compileerezacheng.trainus.data.LoginReply
import com.compileerezacheng.trainus.data.LoginVerification
import com.compileerezacheng.trainus.ui.components.SignOutConfirmation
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

/** The cursor is always at the end, so six pasted digits replace whatever was there. */
internal fun nextLoginCode(current: String, input: String): String {
    val digits = input.filter { it in '0'..'9' }
    val added = digits.drop(current.length)
    return if (added.length >= 6) added.take(6) else digits.take(6)
}

private enum class CodeAction { CHECK, SEND, CONFIRM }

/** Verifies the session after signing in. Google accounts pass without a code. */
@Composable
internal fun LoginCodeScreen(
    account: FirebaseUser,
    verification: LoginVerification,
    onVerified: () -> Unit,
    onGoogleMismatch: () -> Unit,
    onSessionEnded: () -> Unit,
    onSkip: (() -> Unit)?,
) {
    var codeRequested by rememberSaveable(account.uid) { mutableStateOf(false) }
    var sentTo by rememberSaveable(account.uid) { mutableStateOf<String?>(null) }
    var retryAt by rememberSaveable(account.uid) { mutableStateOf(0L) }
    var code by rememberSaveable(account.uid) { mutableStateOf("") }
    var running by remember { mutableStateOf<CodeAction?>(CodeAction.CHECK) }
    val pending = running != null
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
            // Signing out would also take away the local workouts of a session that can skip the code.
            reply.error == "invalid-token" && onSkip == null -> onSessionEnded()
            reply.error == null -> {
                codeRequested = true
                sentTo = reply.sentTo
                code = ""
            }
            // An earlier code may still be on its way.
            reply.error == "too-soon" -> codeRequested = true
        }
    }

    suspend fun attempt(kind: CodeAction, action: suspend () -> Unit) {
        running = kind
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
            running = null
        }
    }

    suspend fun requestCode(kind: CodeAction) = attempt(kind) {
        if (verification.isVerified(account)) onVerified() else handle(verification.send(account))
    }

    LaunchedEffect(account.uid) {
        if (!codeRequested) requestCode(CodeAction.CHECK)
        else attempt(CodeAction.CHECK) { if (verification.isVerified(account)) onVerified() }
    }

    val canConfirm = !pending && code.length == 6
    fun confirm() {
        scope.launch { attempt(CodeAction.CONFIRM) { handle(verification.verify(account, code)) } }
    }

    AuthPage {
        Spacer(Modifier.height(28.dp))
        if (codeRequested) {
            val email = sentTo
            val text = email?.let { stringResource(R.string.login_code_sent, it) } ?: stringResource(R.string.login_code_help)
            val emailStyle = SpanStyle(color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.Bold)
            AuthHeader(
                stringResource(R.string.login_code_check_email),
                buildAnnotatedString {
                    append(text)
                    if (email != null) text.indexOf(email).let { addStyle(emailStyle, it, it + email.length) }
                },
            )
            LoginCodeField(
                code, enabled = !pending,
                onCodeChange = { code = it; error = null },
                onDone = { if (canConfirm) confirm() },
            )
        } else {
            AuthHeader(stringResource(R.string.login_code_title))
        }
        error?.let { AuthMessage(it, Modifier.testTag("login-code-error")) }
        val countdown = if (wait == 0) "" else " (${DateUtils.formatElapsedTime(wait.toLong())})"
        if (codeRequested) {
            AuthButton(
                stringResource(R.string.login_code_confirm), "login-code-submit",
                enabled = canConfirm, loading = running == CodeAction.CONFIRM, onClick = ::confirm,
            )
            TextButton(
                enabled = !pending && wait == 0,
                modifier = Modifier.align(Alignment.CenterHorizontally).testTag("login-code-resend"),
                onClick = { scope.launch { requestCode(CodeAction.SEND) } },
            ) {
                if (running == CodeAction.SEND) {
                    ButtonProgress()
                    Spacer(Modifier.width(8.dp))
                }
                Text(stringResource(R.string.login_code_resend) + countdown)
            }
        } else if (running == CodeAction.CHECK) {
            CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
        } else {
            AuthButton(
                stringResource(R.string.retry) + countdown, "login-code-resend",
                enabled = !pending && wait == 0, loading = running == CodeAction.SEND,
            ) { scope.launch { requestCode(CodeAction.SEND) } }
        }
        Spacer(Modifier.weight(1f))
        if (onSkip != null) {
            TextButton(
                onClick = onSkip,
                enabled = !pending,
                modifier = Modifier.align(Alignment.CenterHorizontally).testTag("login-code-skip"),
            ) { Text(stringResource(R.string.login_code_skip), fontWeight = FontWeight.Bold) }
        }
        SignOutConfirmation { ask ->
            TextButton(
                onClick = ask,
                enabled = !pending,
                modifier = Modifier.align(Alignment.CenterHorizontally),
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
            ) { Text(stringResource(R.string.sign_out)) }
        }
    }
}

/** Six boxes drawn over a single text field, whose own text, cursor and handles are transparent. */
@Composable
private fun LoginCodeField(code: String, enabled: Boolean, onCodeChange: (String) -> Unit, onDone: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val label = stringResource(R.string.login_code)
    val shape = RoundedCornerShape(14.dp)
    CompositionLocalProvider(LocalTextSelectionColors provides TextSelectionColors(Color.Transparent, Color.Transparent)) {
        BasicTextField(
            value = TextFieldValue(code, TextRange(code.length)),
            onValueChange = { if (it.text != code) onCodeChange(nextLoginCode(code, it.text)) },
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("login-code")
                .semantics { contentType = ContentType("emailOTPCode") },
            enabled = enabled,
            textStyle = TextStyle(color = Color.Transparent),
            cursorBrush = SolidColor(Color.Transparent),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                defaultKeyboardAction(ImeAction.Done)
                onDone()
            }),
            singleLine = true,
            interactionSource = interactions,
        ) { innerTextField ->
            Box {
                Row(Modifier.clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(6) { index ->
                        val current = focused && index == code.length.coerceAtMost(5)
                        Box(
                            Modifier.weight(1f).heightIn(min = 60.dp)
                                .background(MaterialTheme.colorScheme.surfaceContainer, shape)
                                .then(if (current) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape) else Modifier),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                code.getOrNull(index)?.toString().orEmpty(),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
                // The label that screen readers use for the field.
                Box(Modifier.matchParentSize().semantics { text = AnnotatedString(label) }, Alignment.CenterStart) {
                    innerTextField()
                }
            }
        }
    }
}
