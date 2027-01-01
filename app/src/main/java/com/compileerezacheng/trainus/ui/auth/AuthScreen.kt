package com.compileerezacheng.trainus.ui.auth

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.DateUtils
import android.util.Log
import android.util.Patterns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.compileerezacheng.trainus.BuildConfig
import com.compileerezacheng.trainus.R
import com.compileerezacheng.trainus.ui.AppLanguagePicker
import com.compileerezacheng.trainus.ui.body.BodyFigureCards
import com.compileerezacheng.trainus.ui.currentAppLocale
import com.compileerezacheng.trainus.data.SignInLimiter
import com.compileerezacheng.trainus.data.awaitResult
import com.compileerezacheng.trainus.data.saveDisplayName
import com.compileerezacheng.trainus.domain.isValidNick
import com.compileerezacheng.trainus.ui.body.BodyFigure
import com.compileerezacheng.trainus.ui.body.saveBodyFigure
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private enum class AuthAction { SUBMIT, GOOGLE, RESET }

@Composable
internal fun AuthScreen(
    googleMismatch: Boolean = false,
    sessionEnded: Boolean = false,
    onAuthenticated: (FirebaseUser, String?) -> Unit,
) {
    var creatingAccount by rememberSaveable { mutableStateOf(false) }
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember(creatingAccount) { mutableStateOf(false) }
    var nick by rememberSaveable { mutableStateOf("") }
    var figure by rememberSaveable { mutableStateOf<BodyFigure?>(null) }
    var running by remember { mutableStateOf<AuthAction?>(null) }
    val pending = running != null
    val googleMismatchError = stringResource(R.string.auth_google_mismatch)
    val sessionEndedError = stringResource(R.string.login_session_invalid)
    var errorMessage by remember {
        mutableStateOf(if (googleMismatch) googleMismatchError else sessionEndedError.takeIf { sessionEnded })
    }
    var notice by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val auth = remember { FirebaseAuth.getInstance() }
    val context = LocalContext.current
    val limiter = remember { SignInLimiter(context) }
    var lockedUntil by remember(email) { mutableStateOf(limiter.lockedUntil(email)) }
    val lockedSeconds = secondsUntil(lockedUntil)
    val usesLocalFirebase = BuildConfig.FIREBASE_USE_EMULATORS
    val networkError = stringResource(
        if (usesLocalFirebase) R.string.auth_local_network_error else R.string.auth_network_error,
    )
    val permissionDenied = stringResource(R.string.auth_local_network_permission_denied)
    val authError = stringResource(R.string.auth_error)
    val createAccountError = stringResource(R.string.auth_create_failed)
    val tooManyRequests = stringResource(R.string.auth_too_many_requests)
    val resetSent = stringResource(R.string.password_reset_sent)
    val noGoogleAccount = stringResource(R.string.auth_no_google_account)
    val invalidCredentials = stringResource(R.string.auth_invalid_credentials)
    val invalidEmail = stringResource(R.string.auth_invalid_email)
    val language = currentAppLocale().toLanguageTag()

    fun attempt(kind: AuthAction, action: suspend () -> Unit) {
        running = kind
        errorMessage = null
        notice = null
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: FirebaseNetworkException) {
                errorMessage = networkError
            } catch (_: FirebaseTooManyRequestsException) {
                errorMessage = tooManyRequests
            } catch (_: Exception) {
                errorMessage = authError
            } finally {
                running = null
            }
        }
    }

    fun authenticate() {
        if (!Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()) {
            errorMessage = invalidEmail
            return
        }
        attempt(AuthAction.SUBMIT) {
            try {
                val account = if (creatingAccount) {
                    auth.createUserWithEmailAndPassword(email.trim(), password).awaitResult().user
                } else {
                    auth.signInWithEmailAndPassword(email.trim(), password).awaitResult().user
                        .also { limiter.reset(email) }
                } ?: error(authError)
                val signupNick = nick.takeIf { creatingAccount }
                try {
                    if (signupNick != null) {
                        context.saveBodyFigure(account.uid, checkNotNull(figure))
                        account.saveDisplayName(signupNick)
                    }
                } finally {
                    onAuthenticated(account, signupNick)
                }
            } catch (failure: FirebaseAuthException) {
                if (creatingAccount) {
                    // One message for every rejection, so it does not show that the email already has an account.
                    errorMessage = createAccountError
                } else if (failure is FirebaseAuthInvalidCredentialsException || failure is FirebaseAuthInvalidUserException) {
                    limiter.recordFailure(email)
                    lockedUntil = limiter.lockedUntil(email)
                    errorMessage = invalidCredentials
                } else {
                    throw failure
                }
            }
        }
    }

    fun signInWithGoogle() = attempt(AuthAction.GOOGLE) {
        try {
            val credential = context.requestGoogleCredential()
            onAuthenticated(checkNotNull(auth.signInWithCredential(credential).awaitResult().user), null)
        } catch (failure: GetCredentialCancellationException) {
            // Google also reports a missing SHA-1 or client ID as a cancellation.
            Log.w("AuthScreen", "Google sign-in was cancelled: ${failure.message}")
        } catch (_: NoCredentialException) {
            errorMessage = noGoogleAccount
        } catch (_: FirebaseAuthUserCollisionException) {
            errorMessage = googleMismatchError
        }
    }

    fun resetPassword() {
        if (!Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()) {
            errorMessage = invalidEmail
            return
        }
        attempt(AuthAction.RESET) {
            auth.setLanguageCode(language)
            try {
                auth.sendPasswordResetEmail(email.trim()).awaitResult()
            } catch (_: FirebaseAuthException) {
                // The confirmation is the same whether or not the account exists.
            } catch (_: FirebaseTooManyRequestsException) {
                // Firebase can also apply this limit only to existing accounts.
            }
            notice = resetSent
        }
    }

    fun run(action: AuthAction) = when (action) {
        AuthAction.SUBMIT -> authenticate()
        AuthAction.GOOGLE -> signInWithGoogle()
        AuthAction.RESET -> resetPassword()
    }

    var permittedAction by remember { mutableStateOf<AuthAction?>(null) }
    val requestLocalNetwork = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        running = null
        if (granted) permittedAction?.let(::run) else errorMessage = permissionDenied
    }
    fun withLocalNetwork(action: AuthAction) {
        if (usesLocalFirebase && Build.VERSION.SDK_INT >= 37 &&
            context.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED
        ) {
            running = action
            errorMessage = null
            permittedAction = action
            requestLocalNetwork.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
        } else {
            run(action)
        }
    }

    val canSubmit = !pending && email.isNotBlank() && if (creatingAccount) {
        password.length >= 8 && isValidNick(nick) && figure != null
    } else {
        password.isNotEmpty() && lockedSeconds == 0
    }
    val fieldShape = RoundedCornerShape(16.dp)
    val fieldColors = MaterialTheme.colorScheme.surfaceContainer.let { container ->
        TextFieldDefaults.colors(
            focusedContainerColor = container,
            unfocusedContainerColor = container,
            disabledContainerColor = container,
            errorContainerColor = container,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
            errorIndicatorColor = Color.Transparent,
        )
    }

    AuthPage(key(creatingAccount) { rememberScrollState() }) {
        Box(Modifier.align(Alignment.End)) { AppLanguagePicker(enabled = !pending, compact = true) }
        if (creatingAccount) {
            AuthHeader(stringResource(R.string.create_account), small = true)
            val invalidNick = nick.isNotEmpty() && !isValidNick(nick)
            TextField(
                value = nick,
                onValueChange = { nick = it; errorMessage = null },
                label = { Text(stringResource(R.string.nick)) },
                modifier = Modifier.fillMaxWidth().testTag("auth-nick"),
                enabled = !pending,
                isError = invalidNick,
                supportingText = if (invalidNick) ({ Text(stringResource(R.string.nick_format)) }) else null,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                singleLine = true,
                shape = fieldShape,
                colors = fieldColors,
            )
        } else {
            AuthHeader(stringResource(R.string.auth_welcome_back), AnnotatedString(stringResource(R.string.auth_intro)))
        }
        TextField(
            value = email,
            onValueChange = { email = it; errorMessage = null; notice = null },
            label = { Text(stringResource(R.string.email)) },
            modifier = Modifier.fillMaxWidth().testTag("auth-email").semantics {
                contentType = ContentType.EmailAddress + if (creatingAccount) ContentType.NewUsername else ContentType.Username
            },
            enabled = !pending,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
            singleLine = true,
            shape = fieldShape,
            colors = fieldColors,
        )
        TextField(
            value = password,
            onValueChange = { password = it; errorMessage = null },
            label = { Text(stringResource(R.string.password)) },
            modifier = Modifier.fillMaxWidth().testTag("auth-password").semantics {
                contentType = if (creatingAccount) ContentType.NewPassword else ContentType.Password
            },
            enabled = !pending,
            supportingText = if (creatingAccount) ({ Text(stringResource(R.string.password_length)) }) else null,
            visualTransformation = if (passwordVisible && !pending) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(
                    onClick = { passwordVisible = !passwordVisible },
                    modifier = Modifier.testTag("auth-password-visibility"),
                    enabled = !pending,
                ) {
                    Icon(
                        painterResource(if (passwordVisible) R.drawable.ic_visibility_off else R.drawable.ic_visibility),
                        contentDescription = stringResource(if (passwordVisible) R.string.hide_password else R.string.show_password),
                    )
                }
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                defaultKeyboardAction(ImeAction.Done)
                if (canSubmit) withLocalNetwork(AuthAction.SUBMIT)
            }),
            singleLine = true,
            shape = fieldShape,
            colors = fieldColors,
        )
        if (creatingAccount) {
            Text(stringResource(R.string.body_figure_question), style = MaterialTheme.typography.bodyMedium)
            BodyFigureCards(figure, enabled = !pending) { figure = it }
        } else {
            TextButton(
                enabled = !pending,
                modifier = Modifier.align(Alignment.End).testTag("auth-forgot-password"),
                onClick = { withLocalNetwork(AuthAction.RESET) },
            ) {
                if (running == AuthAction.RESET) {
                    ButtonProgress()
                    Spacer(Modifier.width(8.dp))
                }
                Text(stringResource(R.string.forgot_password), textAlign = TextAlign.End)
            }
        }
        errorMessage?.let { AuthMessage(it) }
        if (!creatingAccount && lockedSeconds > 0) {
            // Announced once a minute instead of every second.
            val spokenSeconds = (lockedSeconds + 59) / 60 * 60L
            AuthMessage(
                stringResource(R.string.auth_locked, DateUtils.formatElapsedTime(lockedSeconds.toLong())),
                Modifier.testTag("auth-lockout"),
                spoken = stringResource(R.string.auth_locked, DateUtils.formatElapsedTime(spokenSeconds)),
            )
        }
        notice?.let { AuthMessage(it, color = MaterialTheme.colorScheme.onBackground) }
        AuthButton(
            stringResource(if (creatingAccount) R.string.create_account else R.string.sign_in), "auth-submit",
            enabled = canSubmit, loading = running == AuthAction.SUBMIT,
        ) { withLocalNetwork(AuthAction.SUBMIT) }
        if (BuildConfig.GOOGLE_WEB_CLIENT_ID.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HorizontalDivider(Modifier.weight(1f))
                Text(
                    stringResource(R.string.auth_or),
                    Modifier.padding(horizontal = 12.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
                HorizontalDivider(Modifier.weight(1f))
            }
            OutlinedButton(
                enabled = !pending,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("auth-google"),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onBackground),
                onClick = { withLocalNetwork(AuthAction.GOOGLE) },
            ) {
                if (running == AuthAction.GOOGLE) ButtonProgress()
                else Image(painterResource(R.drawable.ic_google), contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                AuthButtonText(stringResource(R.string.auth_google))
            }
        }
        Spacer(Modifier.weight(1f))
        TextButton(
            enabled = !pending,
            modifier = Modifier.align(Alignment.CenterHorizontally).testTag("auth-toggle"),
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
            onClick = {
                creatingAccount = !creatingAccount
                errorMessage = null
                notice = null
            },
        ) {
            val question = stringResource(if (creatingAccount) R.string.auth_have_account else R.string.auth_no_account)
            val action = stringResource(if (creatingAccount) R.string.sign_in else R.string.create_account)
            val actionStyle = SpanStyle(
                color = if (pending) Color.Unspecified else MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
            )
            Text(
                buildAnnotatedString {
                    append("$question ")
                    withStyle(actionStyle) { append(action) }
                },
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
            )
        }
    }
}
