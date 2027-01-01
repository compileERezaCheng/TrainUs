package com.compileerezacheng.trainus.ui.groups

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.compileerezacheng.trainus.R
import com.compileerezacheng.trainus.data.FirebaseSocialRepository
import com.compileerezacheng.trainus.data.GroupLoadState
import com.compileerezacheng.trainus.data.SocialListState
import com.compileerezacheng.trainus.domain.AccountProfile
import com.compileerezacheng.trainus.domain.GroupMember
import com.compileerezacheng.trainus.domain.GroupSummary
import com.compileerezacheng.trainus.ui.components.BackButton
import com.compileerezacheng.trainus.ui.components.ProfileAvatar
import com.compileerezacheng.trainus.ui.firebaseError
import com.compileerezacheng.trainus.ui.profile.ProfileHeaderActions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private enum class GroupPage { CHAT, DETAILS, EDIT }

private enum class MemberAction(val label: Int, val prompt: Int) {
    PROMOTE(R.string.group_make_admin, R.string.group_promote_confirmation),
    DEMOTE(R.string.group_demote_admin, R.string.group_demote_confirmation),
    REMOVE(R.string.group_remove_member, R.string.group_remove_confirmation),
}

@Composable
internal fun GroupDetailScreen(
    groupId: String,
    profile: AccountProfile,
    social: FirebaseSocialRepository,
    onOpenProfile: (String) -> Unit,
    incomingRequests: Int,
    onOpenNotifications: () -> Unit,
    onActiveChatChanged: (String?) -> Unit = {},
    onBack: () -> Unit,
) {
    val uid = profile.uid
    val group by remember(groupId, social) { social.observeGroup(groupId) }.collectAsState(GroupLoadState.Loading)
    var page by rememberSaveable(groupId) { mutableStateOf(GroupPage.CHAT) }
    var leaving by remember(groupId) { mutableStateOf(false) }
    var leaveError by remember(groupId) { mutableStateOf<String?>(null) }
    val stateHolder = rememberSaveableStateHolder()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    DisposableEffect(groupId, page) {
        onActiveChatChanged(groupId.takeIf { page == GroupPage.CHAT })
        onDispose { onActiveChatChanged(null) }
    }

    fun leaveGroup() {
        leaving = true
        leaveError = null
        scope.launch {
            try {
                social.leaveGroup(groupId)
                onBack()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                leaveError = context.firebaseError(failure, R.string.leave_failed)
            } finally {
                leaving = false
            }
        }
    }

    fun goBack() {
        when (page) {
            GroupPage.CHAT -> onBack()
            GroupPage.DETAILS -> page = GroupPage.CHAT
            GroupPage.EDIT -> {
                stateHolder.removeState(GroupPage.EDIT.name)
                page = GroupPage.DETAILS
            }
        }
    }
    BackHandler { if (!leaving) goBack() }

    val current = (group as? GroupLoadState.Ready)?.group
    if (current == null) {
        Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                BackButton(R.string.back_to_groups, onBack, enabled = !leaving)
                ProfileHeaderActions(profile, social, incomingRequests, onOpenNotifications) { onOpenProfile(uid) }
            }
            if (group == GroupLoadState.Unavailable && !leaving) {
                Text(stringResource(R.string.group_unavailable), color = MaterialTheme.colorScheme.error)
            } else {
                CircularProgressIndicator()
            }
        }
        return
    }
    val members by remember(groupId, social) { social.observeMembers(groupId) }
        .collectAsState(SocialListState(loading = true))
    val visiblePage = if (page == GroupPage.EDIT && !current.isAdmin(uid)) GroupPage.DETAILS else page
    stateHolder.SaveableStateProvider(visiblePage.name) {
        when (visiblePage) {
            GroupPage.CHAT -> Column(Modifier.fillMaxSize().imePadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BackButton(R.string.back_to_groups, ::goBack)
                    Row(
                        Modifier.weight(1f).testTag("group-open-details")
                            .clickable(onClickLabel = stringResource(R.string.group_details)) { page = GroupPage.DETAILS }
                            .padding(6.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GroupAvatar(current, social)
                        Text(
                            current.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    ProfileHeaderActions(profile, social, incomingRequests, onOpenNotifications) { onOpenProfile(uid) }
                }
                GroupChat(current, uid, social, members.items, Modifier.weight(1f), onOpenProfile)
            }
            GroupPage.DETAILS -> GroupInformation(
                current, profile, social, members, leaving, leaveError, ::goBack, ::leaveGroup, onOpenProfile,
                incomingRequests, onOpenNotifications,
            ) { page = GroupPage.EDIT }
            GroupPage.EDIT -> EditGroupScreen(current, social, ::goBack)
        }
    }
}

@Composable
internal fun GroupAvatar(group: GroupSummary, social: FirebaseSocialRepository, size: Dp = 42.dp, preview: Uri? = null) {
    ProfileAvatar(
        group.name, group.photoPath, group.photoGeneration, social,
        size = size, fallbackIcon = R.drawable.ic_groups, preview = preview,
    )
}

@Composable
private fun GroupInformation(
    group: GroupSummary,
    profile: AccountProfile,
    social: FirebaseSocialRepository,
    members: SocialListState<GroupMember>,
    leaving: Boolean,
    leaveError: String?,
    onBack: () -> Unit,
    onLeave: () -> Unit,
    onOpenProfile: (String) -> Unit,
    incomingRequests: Int,
    onOpenNotifications: () -> Unit,
    onEdit: () -> Unit,
) {
    val uid = profile.uid
    val isAdmin = group.isAdmin(uid)
    var code by remember(group.id) { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf(true) }
    var codeRetry by remember { mutableStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var copied by remember { mutableStateOf(false) }
    var memberAction by remember { mutableStateOf<Pair<GroupMember, MemberAction>?>(null) }
    var memberPending by remember { mutableStateOf(false) }
    var memberError by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(group.id, isAdmin, codeRetry) {
        pending = true
        error = null
        try {
            code = if (isAdmin) social.currentGroupInviteCode(group.id) else null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = context.firebaseError(failure, R.string.invitation_failed)
        } finally {
            pending = false
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            BackButton(R.string.back_to_chat, onBack, enabled = !leaving)
            ProfileHeaderActions(profile, social, incomingRequests, onOpenNotifications) { onOpenProfile(uid) }
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GroupAvatar(group, social, size = 64.dp)
            Text(group.name, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
            if (isAdmin) {
                TextButton(onClick = onEdit, enabled = !leaving, modifier = Modifier.testTag("edit-group")) {
                    Icon(painterResource(R.drawable.ic_edit), contentDescription = null, modifier = Modifier.padding(end = 6.dp))
                    Text(stringResource(R.string.edit_group))
                }
            }
        }
        Text(stringResource(R.string.group_timezone, group.timeZone), style = MaterialTheme.typography.bodySmall)
        if (isAdmin) {
            Text(stringResource(R.string.invite_code_label), style = MaterialTheme.typography.titleMedium)
            if (pending) CircularProgressIndicator()
            else if (error != null) {
                Text(checkNotNull(error), color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = { codeRetry++ }) { Text(stringResource(R.string.retry)) }
            } else if (code == null) {
                OutlinedButton(onClick = {
                    pending = true
                    scope.launch {
                        try {
                            code = social.groupInviteCode(group.id)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            error = context.firebaseError(failure, R.string.invitation_failed)
                        } finally {
                            pending = false
                        }
                    }
                }) { Text(stringResource(R.string.generate_invite_code)) }
            }
        }
        code?.takeIf { isAdmin && !pending && error == null }?.let { value ->
            Text(value, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.testTag("group-invite-code"))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { clipboard.setText(AnnotatedString(value)); copied = true }) {
                    Text(stringResource(R.string.copy_invite_code))
                }
                TextButton(onClick = {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, value)
                    context.startActivity(Intent.createChooser(send, context.getString(R.string.share_invite_code)))
                }) { Text(stringResource(R.string.share_invite_code)) }
            }
            TextButton(onClick = {
                pending = true
                scope.launch {
                    try {
                        social.revokeGroupInviteCode(group.id)
                        code = null
                        copied = false
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        error = context.firebaseError(failure, R.string.invitation_failed)
                    } finally {
                        pending = false
                    }
                }
            }) { Text(stringResource(R.string.revoke_invite_code)) }
        }
        if (copied) Text(stringResource(R.string.invite_code_copied))

        Text(stringResource(R.string.members), style = MaterialTheme.typography.titleLarge)
        if (members.loading) CircularProgressIndicator()
        if (members.unavailable) {
            Text(stringResource(R.string.members_load_failed), color = MaterialTheme.colorScheme.error)
        }
        members.items.forEach { member ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier.weight(1f).clickable { onOpenProfile(member.uid) }.testTag("group-member-${member.uid}"),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ProfileAvatar(member.nick, member.photoPath, member.photoGeneration, social)
                    Column {
                        Text(member.nick, style = MaterialTheme.typography.titleMedium)
                        when {
                            member.uid == group.ownerUid -> Text(stringResource(R.string.group_owner))
                            group.isAdmin(member.uid) -> Text(stringResource(R.string.group_responsible))
                        }
                    }
                }
                if (group.canRemove(uid, member.uid)) {
                    MemberActions(
                        member,
                        actions = listOfNotNull(
                            (if (group.isAdmin(member.uid)) MemberAction.DEMOTE else MemberAction.PROMOTE)
                                .takeIf { uid == group.ownerUid },
                            MemberAction.REMOVE,
                        ),
                        enabled = !memberPending && !leaving,
                        onSelect = { memberAction = member to it },
                    )
                }
            }
        }

        (memberError ?: error ?: leaveError)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        var confirmLeave by remember { mutableStateOf(false) }
        OutlinedButton(enabled = !leaving && !memberPending, onClick = { confirmLeave = true }) {
            Text(stringResource(R.string.leave_group))
        }
        if (confirmLeave) {
            AlertDialog(
                onDismissRequest = { confirmLeave = false },
                title = { Text(stringResource(R.string.leave_group)) },
                text = {
                    Text(stringResource(
                        if (group.memberCount == 1) R.string.leave_group_confirm_last else R.string.leave_group_confirm,
                    ))
                },
                confirmButton = {
                    TextButton(onClick = { confirmLeave = false; onLeave() }, modifier = Modifier.testTag("confirm-leave-group")) {
                        Text(stringResource(R.string.leave_group))
                    }
                },
                dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text(stringResource(R.string.cancel)) } },
            )
        }
    }

    memberAction?.takeIf { isAdmin }?.let { (member, action) ->
        AlertDialog(
            onDismissRequest = { if (!memberPending) memberAction = null },
            title = { Text(stringResource(action.label)) },
            text = { Text(stringResource(action.prompt, member.nick)) },
            confirmButton = {
                TextButton(enabled = !memberPending, onClick = {
                    memberPending = true
                    memberError = null
                    scope.launch {
                        try {
                            when (action) {
                                MemberAction.PROMOTE -> social.promoteGroupMember(group.id, member.uid)
                                MemberAction.DEMOTE -> social.demoteGroupAdmin(group.id, member.uid)
                                MemberAction.REMOVE -> social.removeGroupMember(group.id, member.uid)
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            memberError = context.firebaseError(failure, R.string.group_member_action_failed)
                        } finally {
                            memberPending = false
                            memberAction = null
                        }
                    }
                }) { Text(stringResource(action.label)) }
            },
            dismissButton = {
                TextButton(enabled = !memberPending, onClick = { memberAction = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun MemberActions(
    member: GroupMember,
    actions: List<MemberAction>,
    enabled: Boolean,
    onSelect: (MemberAction) -> Unit,
) {
    var expanded by remember(member.uid) { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }, enabled = enabled) {
            Icon(painterResource(R.drawable.ic_settings), stringResource(R.string.group_manage_member, member.nick))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for (action in actions) {
                DropdownMenuItem(text = { Text(stringResource(action.label)) }, onClick = {
                    expanded = false
                    onSelect(action)
                })
            }
        }
    }
}

@Composable
private fun EditGroupScreen(group: GroupSummary, social: FirebaseSocialRepository, onBack: () -> Unit) {
    var name by rememberSaveable(group.id) { mutableStateOf(group.name) }
    var photo by rememberSaveable(group.id) { mutableStateOf<Uri?>(null) }
    var pending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) { photo = uri; error = null }
    }
    BackHandler { if (!pending) onBack() }

    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BackButton(R.string.back_to_group_details, onBack, enabled = !pending)
            Text(stringResource(R.string.edit_group), style = MaterialTheme.typography.headlineSmall)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GroupAvatar(group, social, 64.dp, preview = photo)
            OutlinedButton(
                enabled = !pending,
                onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            ) { Text(stringResource(R.string.choose_group_photo)) }
        }
        OutlinedTextField(
            value = name, onValueChange = { name = it; error = null }, enabled = !pending,
            label = { Text(stringResource(R.string.group_name)) }, singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("edit-group-name"),
        )
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !pending && name.trim().length in 1..60, onClick = {
                pending = true
                error = null
                scope.launch {
                    try {
                        social.updateGroup(group.id, name.trim(), photo)
                        onBack()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        error = context.firebaseError(failure, R.string.group_save_failed)
                    } finally {
                        pending = false
                    }
                }
            }) { Text(stringResource(R.string.save)) }
        }
    }
}

@Composable
internal fun GroupInviteDialog(token: String, social: FirebaseSocialRepository, onJoin: (String) -> Unit, onClose: () -> Unit) {
    var name by remember(token) { mutableStateOf<String?>(null) }
    var pending by remember(token) { mutableStateOf(true) }
    var error by remember(token) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    LaunchedEffect(token) {
        try {
            name = social.previewGroupInviteCode(token)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = context.firebaseError(failure, R.string.invitation_failed)
        } finally {
            pending = false
        }
    }
    AlertDialog(
        onDismissRequest = { if (!pending) onClose() },
        title = { Text(stringResource(R.string.join_group)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                name?.let { Text(stringResource(R.string.join_named_group, it)) }
                if (pending) CircularProgressIndicator()
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = name != null && !pending, onClick = {
                pending = true
                error = null
                scope.launch {
                    try {
                        onJoin(social.joinGroupInviteCode(token))
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        error = context.firebaseError(failure, R.string.invitation_failed)
                    } finally {
                        pending = false
                    }
                }
            }) { Text(stringResource(R.string.accept)) }
        },
        dismissButton = { TextButton(enabled = !pending, onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}
