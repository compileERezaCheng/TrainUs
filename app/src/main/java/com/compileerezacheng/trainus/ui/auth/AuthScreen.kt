package com.compileerezacheng.trainus.ui.auth

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.compileerezacheng.trainus.BuildConfig
import com.compileerezacheng.trainus.R
import com.compileerezacheng.trainus.ui.AppLanguagePicker
import com.compileerezacheng.trainus.data.awaitResult
import com.compileerezacheng.trainus.data.saveDisplayName
import com.compileerezacheng.trainus.domain.isValidNick
import com.compileerezacheng.trainus.ui.body.BodyFigure
import com.compileerezacheng.trainus.ui.body.BodyFigurePicker
import com.compileerezacheng.trainus.ui.body.saveBodyFigure
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun AuthScreen(onAuthenticated: (FirebaseUser, String?) -> Unit) {
    var creatingAccount by rememberSaveable { mutableStateOf(true) }
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var nick by rememberSaveable { mutableStateOf("") }
    var figure by rememberSaveable { mutableStateOf<BodyFigure?>(null) }
    var pending by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val auth = remember { FirebaseAuth.getInstance() }
    val context = LocalContext.current
    val usesLocalFirebase = BuildConfig.FIREBASE_USE_EMULATORS
    val networkError = stringResource(
        if (usesLocalFirebase) R.string.auth_local_network_error else R.string.auth_network_error,
    )
    val permissionDenied = stringResource(R.string.auth_local_network_permission_denied)
    val authError = stringResource(R.string.auth_error)
    val existingAccountError = stringResource(R.string.auth_email_already_registered)
    val invalidCredentials = stringResource(R.string.auth_invalid_credentials)
    val invalidEmail = stringResource(R.string.auth_invalid_email)

    fun authenticate() {
        if (creatingAccount && !isValidNick(nick)) {
            pending = false
            return
        }
        pending = true
        errorMessage = null
        scope.launch {
            try {
                val account = if (creatingAccount) {
                    auth.createUserWithEmailAndPassword(email.trim(), password).awaitResult().user
                } else {
                    auth.signInWithEmailAndPassword(email.trim(), password).awaitResult().user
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
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: FirebaseAuthUserCollisionException) {
                errorMessage = existingAccountError
            } catch (_: FirebaseNetworkException) {
                errorMessage = networkError
            } catch (_: FirebaseAuthInvalidCredentialsException) {
                errorMessage = if (creatingAccount) invalidEmail else invalidCredentials
            } catch (_: FirebaseAuthInvalidUserException) {
                errorMessage = invalidCredentials
            } catch (_: Exception) {
                errorMessage = authError
            } finally {
                pending = false
            }
        }
    }

    val requestLocalNetwork = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            authenticate()
        } else {
            pending = false
            errorMessage = permissionDenied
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
            onValueChange = { email = it; errorMessage = null },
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
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            singleLine = true,
        )
        if (creatingAccount) {
            BodyFigurePicker(R.string.body_figure_question, figure, enabled = !pending) { figure = it }
        }
        errorMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(
            enabled = !pending && email.isNotBlank() && password.length >= 6 &&
                (!creatingAccount || (isValidNick(nick) && figure != null)),
            modifier = Modifier.fillMaxWidth().testTag("auth-submit"),
            onClick = {
                if (usesLocalFirebase && Build.VERSION.SDK_INT >= 37 &&
                    context.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED
                ) {
                    pending = true
                    errorMessage = null
                    requestLocalNetwork.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
                } else {
                    authenticate()
                }
            },
        ) {
            Text(stringResource(if (creatingAccount) R.string.create_account else R.string.sign_in))
        }
        OutlinedButton(
            enabled = !pending,
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                creatingAccount = !creatingAccount
                errorMessage = null
            },
        ) {
            Text(stringResource(if (creatingAccount) R.string.go_to_sign_in else R.string.go_to_create_account))
        }
        AppLanguagePicker(enabled = !pending)
    }
}
