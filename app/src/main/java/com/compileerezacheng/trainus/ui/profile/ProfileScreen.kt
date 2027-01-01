package com.compileerezacheng.trainus.ui.profile

import android.Manifest
import android.app.TimePickerDialog
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.text.format.DateFormat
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.compileerezacheng.trainus.NotificationPreferences
import com.compileerezacheng.trainus.R
import com.compileerezacheng.trainus.data.FirebaseSocialRepository
import com.compileerezacheng.trainus.data.ProfileLoadState
import com.compileerezacheng.trainus.domain.AccountProfile
import com.compileerezacheng.trainus.domain.isValidNick
import com.compileerezacheng.trainus.ui.AppLanguagePicker
import com.compileerezacheng.trainus.ui.body.BodyFigure
import com.compileerezacheng.trainus.ui.body.BodyFigurePicker
import com.compileerezacheng.trainus.ui.components.BackButton
import com.compileerezacheng.trainus.ui.components.ProfileAvatar
import com.compileerezacheng.trainus.ui.components.SignOutConfirmation
import com.compileerezacheng.trainus.ui.firebaseError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun ProfileScreen(
    profile: AccountProfile,
    repository: FirebaseSocialRepository,
    onEdit: () -> Unit = {},
    onBack: (() -> Unit)? = null,
    onSettings: () -> Unit = {},
) {
    val clipboard = LocalClipboardManager.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) BackButton(R.string.back, onBack)
            Text(stringResource(R.string.profile_title), Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
            IconButton(onClick = onSettings, modifier = Modifier.testTag("profile-settings")) {
                Icon(painterResource(R.drawable.ic_settings), contentDescription = stringResource(R.string.profile_settings))
            }
        }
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
    }
}

@Composable
internal fun ProfileSettingsScreen(
    uid: String,
    social: FirebaseSocialRepository,
    figure: BodyFigure,
    notificationPreferences: NotificationPreferences,
    onNotificationPreferencesChange: (NotificationPreferences) -> Unit,
    onFigureChange: (BodyFigure) -> Unit,
    blackTheme: Boolean,
    onBlackThemeChange: (Boolean) -> Unit,
    onBack: () -> Unit,
) {
    val state by remember(uid, social) { social.observeDirectoryProfile(uid) }.collectAsState(ProfileLoadState.Loading)
    val publicBody = (state as? ProfileLoadState.Ready)?.profile?.bodyPublic == true
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pending by remember(uid) { mutableStateOf(false) }
    var error by remember(uid) { mutableStateOf<String?>(null) }
    val publicLabel = stringResource(R.string.public_profile)
    var pendingNotificationOption by remember(uid) { mutableStateOf<NotificationOption?>(null) }
    var notificationPermissionDenied by remember(uid) { mutableStateOf(false) }

    fun applyNotificationOption(option: NotificationOption, enabled: Boolean) {
        val updated = when (option) {
            NotificationOption.FRIENDS -> notificationPreferences.copy(friendRequests = enabled)
            NotificationOption.GROUPS -> notificationPreferences.copy(groupMessages = enabled)
            NotificationOption.REMINDER -> notificationPreferences.copy(workoutReminder = enabled)
        }
        onNotificationPreferencesChange(updated)
    }

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        pendingNotificationOption?.let { option ->
            if (granted) {
                notificationPermissionDenied = false
                applyNotificationOption(option, true)
            } else {
                notificationPermissionDenied = true
            }
        }
        pendingNotificationOption = null
    }

    fun setNotificationOption(option: NotificationOption, enabled: Boolean) {
        if (!enabled) {
            applyNotificationOption(option, false)
        } else if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingNotificationOption = option
            notificationPermissionDenied = false
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            applyNotificationOption(option, true)
        }
    }

    BackHandler { if (!pending) onBack() }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BackButton(R.string.back_to_profile, onBack, enabled = !pending)
            Text(stringResource(R.string.profile_settings), style = MaterialTheme.typography.headlineSmall)
        }
        BodyFigurePicker(R.string.body_figure_setting, figure, onSelect = onFigureChange)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.black_theme), Modifier.weight(1f))
            Switch(checked = blackTheme, onCheckedChange = onBlackThemeChange)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(publicLabel)
                Text(
                    stringResource(if (publicBody) R.string.body_visibility_public else R.string.body_visibility_friends),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Switch(
                checked = publicBody,
                enabled = !pending && (state is ProfileLoadState.Ready || state == ProfileLoadState.Missing),
                modifier = Modifier.testTag("public-profile").semantics { contentDescription = publicLabel },
                onCheckedChange = { value ->
                    pending = true
                    error = null
                    scope.launch {
                        try {
                            social.setBodyPublic(value)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            error = context.firebaseError(failure, R.string.profile_save_failed)
                        } finally {
                            pending = false
                        }
                    }
                },
            )
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Text(stringResource(R.string.notification_settings_title), style = MaterialTheme.typography.titleLarge)
        NotificationToggleRow(
            R.string.notification_friend_requests, "notification-friend-requests",
            notificationPreferences.friendRequests,
        ) { setNotificationOption(NotificationOption.FRIENDS, it) }
        NotificationToggleRow(
            R.string.notification_group_messages, "notification-group-messages",
            notificationPreferences.groupMessages,
        ) { setNotificationOption(NotificationOption.GROUPS, it) }
        NotificationToggleRow(
            R.string.notification_workout_reminder, "notification-workout-reminder",
            notificationPreferences.workoutReminder,
        ) { setNotificationOption(NotificationOption.REMINDER, it) }
        OutlinedButton(
            enabled = notificationPreferences.workoutReminder,
            modifier = Modifier.testTag("notification-reminder-time"),
            onClick = {
                TimePickerDialog(
                    context,
                    { _, hour, minute ->
                        onNotificationPreferencesChange(notificationPreferences.copy(hour = hour, minute = minute))
                    },
                    notificationPreferences.hour,
                    notificationPreferences.minute,
                    DateFormat.is24HourFormat(context),
                ).show()
            },
        ) {
            Text(stringResource(R.string.notification_reminder_time))
            Text("  %02d:%02d".format(notificationPreferences.hour, notificationPreferences.minute))
        }
        if (notificationPermissionDenied) {
            Text(
                stringResource(R.string.notification_permission_denied),
                color = MaterialTheme.colorScheme.error,
            )
        }
        AppLanguagePicker()
        SignOutConfirmation { ask ->
            OutlinedButton(enabled = !pending, onClick = ask) { Text(stringResource(R.string.sign_out)) }
        }
    }
}

private enum class NotificationOption { FRIENDS, GROUPS, REMINDER }

@Composable
private fun NotificationToggleRow(
    label: Int,
    tag: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val labelText = stringResource(label)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(labelText, Modifier.weight(1f).padding(end = 12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(tag).semantics { contentDescription = labelText },
        )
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
    val canSaveNick = nick == profile.nick || isValidNick(nick)
    val invalidNick = nick.isNotEmpty() && !canSaveNick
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
            isError = invalidNick,
            supportingText = if (invalidNick) ({ Text(stringResource(R.string.nick_format)) }) else null,
            singleLine = true,
        )
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(
            enabled = !pending && canSaveNick,
            onClick = {
                pending = true
                error = null
                scope.launch {
                    try {
                        repository.updateProfile(nick, photo)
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
