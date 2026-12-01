package com.compileerezacheng.trainus.ui.profile

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.compileerezacheng.trainus.R
import com.compileerezacheng.trainus.data.FirebaseSocialRepository
import com.compileerezacheng.trainus.domain.AccountProfile
import com.compileerezacheng.trainus.ui.AppLanguagePicker
import com.compileerezacheng.trainus.ui.components.BackButton
import com.compileerezacheng.trainus.ui.components.ProfileAvatar
import com.compileerezacheng.trainus.ui.firebaseError
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun ProfileScreen(
    profile: AccountProfile,
    repository: FirebaseSocialRepository,
    onEdit: () -> Unit = {},
) {
    val clipboard = LocalClipboardManager.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(stringResource(R.string.profile_title), style = MaterialTheme.typography.headlineSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            ProfileAvatar(profile.nick, profile.photoPath, profile.photoGeneration, repository, size = 76.dp)
            Text(profile.nick, style = MaterialTheme.typography.titleLarge)
        }
        Button(onClick = onEdit) { Text(stringResource(R.string.edit_profile)) }
        Text(stringResource(R.string.account_uid), style = MaterialTheme.typography.titleMedium)
        Text(profile.uid, style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onClick = { clipboard.setText(AnnotatedString(profile.uid)) }) {
            Text(stringResource(R.string.copy_uid))
        }
        AppLanguagePicker()
        OutlinedButton(onClick = { FirebaseAuth.getInstance().signOut() }) {
            Text(stringResource(R.string.sign_out))
        }
    }
}

@Composable
internal fun EditProfileScreen(
    profile: AccountProfile,
    repository: FirebaseSocialRepository,
    onBack: () -> Unit,
) {
    var nick by rememberSaveable(profile.uid) { mutableStateOf(profile.nick) }
    var photo by rememberSaveable(profile.uid) { mutableStateOf<Uri?>(null) }
    var pending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            photo = uri
            error = null
        }
    }
    BackHandler { if (!pending) onBack() }

    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BackButton(R.string.back_to_profile, onBack, enabled = !pending)
            Text(stringResource(R.string.edit_profile), style = MaterialTheme.typography.headlineSmall)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            ProfileAvatar(profile.nick, profile.photoPath, profile.photoGeneration, repository, size = 76.dp, preview = photo)
            OutlinedButton(
                enabled = !pending,
                onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            ) { Text(stringResource(R.string.choose_profile_photo)) }
        }
        OutlinedTextField(
            value = nick,
            onValueChange = { nick = it; error = null },
            label = { Text(stringResource(R.string.nick)) },
            modifier = Modifier.fillMaxWidth(),
            enabled = !pending,
            singleLine = true,
        )
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(
            enabled = !pending && nick.trim().length in 1..40,
            onClick = {
                pending = true
                error = null
                scope.launch {
                    try {
                        repository.updateProfile(nick.trim(), photo)
                        onBack()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        error = context.firebaseError(failure, R.string.profile_save_failed)
                    } finally {
                        pending = false
                    }
                }
            },
        ) { Text(stringResource(R.string.save)) }
    }
}
