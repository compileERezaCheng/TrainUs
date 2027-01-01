package com.compileerezacheng.trainus.ui.auth

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.DateUtils
import android.util.Log
import android.util.Patterns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.compileerezacheng.trainus.BuildConfig
import com.compileerezacheng.trainus.R
import com.compileerezacheng.trainus.ui.AppLanguagePicker
import com.compileerezacheng.trainus.ui.currentAppLocale
import com.compileerezacheng.trainus.data.SignInLimiter
import com.compileerezacheng.trainus.data.awaitResult
import com.compileerezacheng.trainus.data.saveDisplayName
import com.compileerezacheng.trainus.domain.isValidNick
import com.compileerezacheng.trainus.ui.body.BodyFigure
import com.compileerezacheng.trainus.ui.body.BodyFigurePicker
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

@Composable
internal fun AuthScreen(googleMismatch: Boolean = false, onAuthenticated: (FirebaseUser, String?) -> Unit) {
    var creatingAccount by rememberSaveable { mutableStateOf(!googleMismatch) }
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember(creatingAccount) { mutableStateOf(false) }
    var nick by rememberSaveable { mutableStateOf("") }
    var figure by rememberSaveable { mutableStateOf<BodyFigure?>(null) }
    var pending by remember { mutableStateOf(false) }
    val googleMismatchError = stringResource(R.string.auth_google_mismatch)
    var errorMessage by remember { mutableStateOf(googleMismatchError.takeIf { googleMismatch }) }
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

    fun attempt(action: suspend () -> Unit) {
        pending = true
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
                pending = false
            }
        }
    }

    fun authenticate() {
        if (!Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()) {
            errorMessage = invalidEmail
            return
        }
        attempt {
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

    fun signInWithGoogle() = attempt {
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
        attempt {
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

    var permittedAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val requestLocalNetwork = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        pending = false
        if (granted) permittedAction?.invoke() else errorMessage = permissionDenied
    }
    fun withLocalNetwork(action: () -> Unit) {
        if (usesLocalFirebase && Build.VERSION.SDK_INT >= 37 &&
            context.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED
        ) {
            pending = true
            errorMessage = null
            permittedAction = action
            requestLocalNetwork.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
        } else {
            action()
        }
    }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            stringResource(if (creatingAccount) R.string.create_account else R.string.sign_in),
            style = MaterialTheme.typography.headlineMedium,
        )
        Text(stringResource(R.string.auth_intro), style = MaterialTheme.typography.bodyLarge)
        if (creatingAccount) {
            val invalidNick = nick.isNotEmpty() && !isValidNick(nick)
            OutlinedTextField(
                value = nick,
                onValueChange = { nick = it; errorMessage = null },
                label = { Text(stringResource(R.string.nick)) },
                modifier = Modifier.fillMaxWidth().testTag("auth-nick"),
                enabled = !pending,
                isError = invalidNick,
                supportingText = if (invalidNick) ({ Text(stringResource(R.string.nick_format)) }) else null,
                singleLine = true,
            )
        }
        OutlinedTextField(
            value = email,
            onValueChange = { email = it; errorMessage = null; notice = null },
            label = { Text(stringResource(R.string.email)) },
            modifier = Modifier.fillMaxWidth().testTag("auth-email"),
            enabled = !pending,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            singleLine = true,
        )
        OutlinedTextField(
            value = password,
            onValueChange = { password = it; errorMessage = null },
            label = { Text(stringResource(R.string.password)) },
            modifier = Modifier.fillMaxWidth().testTag("auth-password"),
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
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            singleLine = true,
        )
        if (creatingAccount) {
            BodyFigurePicker(R.string.body_figure_question, figure, enabled = !pending) { figure = it }
        }
        errorMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (!creatingAccount && lockedSeconds > 0) {
            Text(
                stringResource(R.string.auth_locked, DateUtils.formatElapsedTime(lockedSeconds.toLong())),
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("auth-lockout"),
            )
        }
        notice?.let { Text(it) }
        Button(
            enabled = !pending && email.isNotBlank() && if (creatingAccount) {
                password.length >= 8 && isValidNick(nick) && figure != null
            } else {
                password.isNotEmpty() && lockedSeconds == 0
            },
            modifier = Modifier.fillMaxWidth().testTag("auth-submit"),
            onClick = { withLocalNetwork(::authenticate) },
        ) {
            Text(stringResource(if (creatingAccount) R.string.create_account else R.string.sign_in))
        }
        if (!creatingAccount) {
            TextButton(
                enabled = !pending,
                modifier = Modifier.fillMaxWidth().testTag("auth-forgot-password"),
                onClick = { withLocalNetwork(::resetPassword) },
            ) { Text(stringResource(R.string.forgot_password)) }
        }
        if (BuildConfig.GOOGLE_WEB_CLIENT_ID.isNotEmpty()) {
            OutlinedButton(
                enabled = !pending,
                modifier = Modifier.fillMaxWidth().testTag("auth-google"),
                onClick = { withLocalNetwork { signInWithGoogle() } },
            ) { Text(stringResource(R.string.auth_google)) }
        }
        OutlinedButton(
            enabled = !pending,
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                creatingAccount = !creatingAccount
                errorMessage = null
                notice = null
            },
        ) {
            Text(stringResource(if (creatingAccount) R.string.go_to_sign_in else R.string.go_to_create_account))
        }
        AppLanguagePicker(enabled = !pending)
    }
}
