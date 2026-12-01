package com.compileerezacheng.trainus.ui.groups

import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.compileerezacheng.trainus.R
import com.compileerezacheng.trainus.data.FirebaseSocialRepository
import com.compileerezacheng.trainus.data.SocialListState
import com.compileerezacheng.trainus.data.LocalWorkoutRepository
import com.compileerezacheng.trainus.domain.AccountProfile
import com.compileerezacheng.trainus.domain.GroupInviteCode
import com.compileerezacheng.trainus.domain.GroupMember
import com.compileerezacheng.trainus.domain.GroupMessage
import com.compileerezacheng.trainus.domain.GroupSummary
import com.compileerezacheng.trainus.domain.chatRetentionCutoff
import com.compileerezacheng.trainus.domain.defaultChatRetentionDays
import com.compileerezacheng.trainus.ui.components.ProfileAvatar
import com.compileerezacheng.trainus.ui.currentAppLocale
import com.compileerezacheng.trainus.ui.firebaseError
import com.compileerezacheng.trainus.ui.profile.ProfileHeaderActions
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

@Composable
internal fun GroupsHomeScreen(
    profile: AccountProfile,
    social: FirebaseSocialRepository,
    workouts: LocalWorkoutRepository,
    onOpenInvite: (String) -> Unit = {},
    onOpenOwnProfile: () -> Unit = {},
    incomingRequests: Int = 0,
    onOpenNotifications: () -> Unit = {},
    onProgressChanged: () -> Unit = {},
    onOpenGroup: (String) -> Unit,
) {
    var groupRetry by remember(profile.uid) { mutableStateOf(0) }
    val groupState by remember(profile.uid, groupRetry, social) {
        social.observeGroups(profile.uid)
    }.collectAsState(initial = SocialListState(loading = true))
    val groups = groupState.items
    var localTrainings by remember(profile.uid) { mutableStateOf(false) }
    var createDialog by remember { mutableStateOf(false) }
    var groupName by rememberSaveable { mutableStateOf("") }
    var inviteDialog by rememberSaveable { mutableStateOf(false) }
    var inviteCode by rememberSaveable { mutableStateOf("") }
    var invalidCode by rememberSaveable { mutableStateOf(false) }
    var pending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var importDismissed by rememberSaveable(profile.uid) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    LaunchedEffect(profile.uid) {
        localTrainings = runCatching { workouts.hasLegacyWorkouts() }.getOrDefault(false)
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.app_name), Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
            ProfileHeaderActions(profile, social, incomingRequests, onOpenNotifications, onOpenOwnProfile)
        }
        Text(stringResource(R.string.groups_title), style = MaterialTheme.typography.headlineSmall)
        if (groupState.loading) {
            CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).testTag("groups-loading"))
            return@Column
        }
        Text(stringResource(R.string.group_limit, groups.size), style = MaterialTheme.typography.bodyMedium)

        if (groupState.unavailable) {
            Card {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.groups_offline), color = MaterialTheme.colorScheme.error)
                    OutlinedButton(onClick = { groupRetry++ }) { Text(stringResource(R.string.retry)) }
                }
            }
        }

        if (localTrainings && !importDismissed) {
            Card {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.import_legacy_title), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.import_legacy_body))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = !pending, onClick = {
                            pending = true
                            error = null
                            scope.launch {
                                try {
                                    val result = workouts.importLegacyWorkouts(profile.uid)
                                    onProgressChanged()
                                    localTrainings = false
                                    info = if (result.targetUserId == profile.uid) {
                                        context.getString(R.string.import_complete, result.importedWorkoutCount)
                                    } else context.getString(R.string.import_already_used)
                                } catch (failure: Exception) {
                                    error = failure.localizedMessage ?: context.getString(R.string.import_failed)
                                } finally {
                                    pending = false
                                }
                            }
                        }) { Text(stringResource(R.string.import_legacy_action)) }
                        TextButton(onClick = { importDismissed = true }) { Text(stringResource(R.string.later)) }
                    }
                }
            }
        }

        if (!groupState.unavailable && groups.isEmpty()) {
            Text(stringResource(R.string.no_groups_help), textAlign = TextAlign.Start)
        }
        if (groups.isNotEmpty()) {
            Text(stringResource(R.string.your_groups), style = MaterialTheme.typography.titleLarge)
            groups.forEach { group ->
                key(group.id) {
                    OutlinedButton(
                        onClick = { onOpenGroup(group.id) },
                        modifier = Modifier.fillMaxWidth().testTag("group-${group.id}"),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            GroupAvatar(group, social, size = 32.dp)
                            Text(group.name)
                        }
                    }
                }
            }
        }
        if (!createDialog) error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        info?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        if (groups.size >= 3) Text(stringResource(R.string.group_limit_reached))
        Button(enabled = !groupState.unavailable && !pending && groups.size < 3, onClick = { groupName = ""; error = null; createDialog = true }) {
            Text(stringResource(R.string.create_group))
        }
        OutlinedButton(onClick = { inviteCode = ""; invalidCode = false; inviteDialog = true }) {
            Icon(painterResource(R.drawable.ic_link), contentDescription = null, modifier = Modifier.padding(end = 8.dp))
            Text(stringResource(R.string.open_invite_code))
        }
    }

    if (inviteDialog) {
        AlertDialog(
            onDismissRequest = { inviteDialog = false },
            title = { Text(stringResource(R.string.open_invite_code)) },
            text = {
                OutlinedTextField(
                    value = inviteCode,
                    onValueChange = { inviteCode = it.uppercase(java.util.Locale.ROOT); invalidCode = false },
                    label = { Text(stringResource(R.string.invite_code_label)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    isError = invalidCode,
                    supportingText = if (invalidCode) { { Text(stringResource(R.string.invite_code_invalid)) } } else null,
                )
            },
            confirmButton = {
                TextButton(enabled = inviteCode.isNotBlank(), onClick = {
                    val token = GroupInviteCode.parse(inviteCode)
                    if (token == null) invalidCode = true
                    else { inviteDialog = false; onOpenInvite(token) }
                }) { Text(stringResource(R.string.open_invite_code)) }
            },
            dismissButton = { TextButton(onClick = { inviteDialog = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    if (createDialog) {
        AlertDialog(
            onDismissRequest = { if (!pending) createDialog = false },
            title = { Text(stringResource(R.string.create_group)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = groupName,
                        onValueChange = { groupName = it; error = null },
                        label = { Text(stringResource(R.string.group_name)) },
                        modifier = Modifier.testTag("new-group-name"),
                        singleLine = true,
                    )
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(enabled = !pending && groupName.trim().length in 1..60, onClick = {
                    pending = true
                    scope.launch {
                        try {
                            social.createGroup(groupName.trim(), ZoneId.systemDefault().id)
                            createDialog = false
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            error = context.firebaseError(failure, R.string.group_create_failed)
                        } finally {
                            pending = false
                        }
                    }
                }) { Text(stringResource(R.string.create)) }
            },
            dismissButton = { TextButton(enabled = !pending, onClick = { createDialog = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
internal fun GroupChat(
    group: GroupSummary,
    uid: String,
    social: FirebaseSocialRepository,
    members: List<GroupMember>,
    modifier: Modifier = Modifier,
    onOpenProfile: (String) -> Unit = {},
) {
    val retentionDays by remember(social, uid) { social.observeChatRetentionDays() }
        .collectAsState(defaultChatRetentionDays)
    var cutoff by remember(retentionDays) { mutableStateOf(chatRetentionCutoff(retentionDays)) }
    val latest by remember(group.id, social, cutoff) { social.observeMessages(group.id, cutoff) }
        .collectAsState(SocialListState(loading = true))
    val membersByUid = remember(members) { members.associateBy { it.uid } }
    var messages by remember(group.id) { mutableStateOf(emptyList<GroupMessage>()) }
    var draft by rememberSaveable(group.id) { mutableStateOf("") }
    var draftId by rememberSaveable(group.id) { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var paging by remember { mutableStateOf(false) }
    var noMoreMessages by remember(group.id, retentionDays) { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val zone = remember(group.timeZone) { runCatching { ZoneId.of(group.timeZone) }.getOrDefault(ZoneId.of("Europe/Lisbon")) }
    var today by remember(group.id, zone) { mutableStateOf(LocalDate.now(zone)) }

    LaunchedEffect(retentionDays) {
        while (true) {
            val now = Instant.now()
            cutoff = chatRetentionCutoff(retentionDays, now)
            val midnight = now.atZone(ZoneOffset.UTC).toLocalDate().plusDays(1)
                .atStartOfDay(ZoneOffset.UTC).toInstant()
            delay(Duration.between(now, midnight).toMillis().coerceAtLeast(1))
        }
    }
    val chatOnline = !latest.loading && !latest.unavailable
    LaunchedEffect(group.id, social, cutoff, chatOnline) {
        if (!chatOnline) return@LaunchedEffect
        while (true) {
            try {
                social.deleteExpiredMessages(group.id, cutoff)
                break
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w("GroupChat", "Could not delete expired messages", failure)
                delay(15 * 60 * 1000L)
            }
        }
    }
    LaunchedEffect(latest.items, cutoff) {
        messages = (messages + latest.items).filter { it.createdAtMillis >= cutoff }.distinctBy { it.id }
            .sortedWith(compareByDescending<GroupMessage> { it.createdAtMillis }.thenByDescending { it.id })
    }
    LaunchedEffect(zone) {
        while (true) {
            val current = ZonedDateTime.now(zone)
            val midnight = current.toLocalDate().plusDays(1).atStartOfDay(zone)
            delay(Duration.between(current, midnight).toMillis().coerceAtLeast(1_000))
            today = LocalDate.now(zone)
        }
    }
    val visibleMessages = messages.filter { it.createdAtMillis >= cutoff }
    LaunchedEffect(listState, visibleMessages.size, cutoff) {
        snapshotFlow {
            val info = listState.layoutInfo
            info.visibleItemsInfo.maxOfOrNull { it.index } to info.totalItemsCount
        }.collect { (lastVisible, total) ->
            val oldest = visibleMessages.lastOrNull()
            if (oldest != null && lastVisible != null && total > 0 && lastVisible >= total - 2 && !paging && !noMoreMessages) {
                paging = true
                try {
                    val older = social.loadOlderMessages(group.id, oldest.id, cutoff)
                    if (older.isEmpty()) noMoreMessages = true
                    else messages = (messages + older).distinctBy { it.id }
                        .sortedWith(compareByDescending<GroupMessage> { it.createdAtMillis }.thenByDescending { it.id })
                } catch (failure: Exception) {
                    if (failure is CancellationException) throw failure
                    error = context.firebaseError(failure, R.string.messages_load_failed)
                } finally {
                    paging = false
                }
            }
        }
    }

    Column(modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (latest.loading) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.testTag("chat-loading"))
            }
        } else LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth().testTag("group-chat"),
            state = listState,
            reverseLayout = true,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (visibleMessages.isEmpty() && !latest.unavailable) {
                item { Text(stringResource(R.string.empty_chat)) }
            }
            groupMessagesByLocalDate(visibleMessages, zone)
                .forEach { (date, dayMessages) ->
                    items(dayMessages, key = { it.id }) { message ->
                        val member = membersByUid[message.authorUid]
                        MessageRow(message, uid, zone) {
                            ProfileAvatar(
                                message.authorNick, member?.photoPath, member?.photoGeneration, social, size = 24.dp,
                                modifier = Modifier.clickable { onOpenProfile(message.authorUid) },
                            )
                        }
                    }
                    item(key = "day-$date") {
                        GroupChatDayHeader(date, today)
                    }
                }
            if (paging) item(key = "loading-older-messages") {
                CircularProgressIndicator()
            }
        }
        if (latest.unavailable) {
            Text(stringResource(R.string.chat_load_failed), color = MaterialTheme.colorScheme.error)
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = draft,
                onValueChange = { value ->
                    if (value != draft) { draftId = null; failed = false; error = null }
                    draft = value
                },
                label = { Text(stringResource(R.string.message_input)) },
                modifier = Modifier.weight(1f).testTag("message-input"),
                enabled = !pending,
                maxLines = 4,
            )
            IconButton(
                enabled = !pending && !latest.loading && !latest.unavailable && draft.isNotBlank(),
                modifier = Modifier.testTag("send-message"),
                onClick = {
                    val id = draftId ?: UUID.randomUUID().toString().also { draftId = it }
                    pending = true
                    error = null
                    scope.launch {
                        try {
                            social.sendMessage(group.id, id, draft)
                            draft = ""
                            draftId = null
                            failed = false
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            failed = true
                            error = context.firebaseError(failure, R.string.message_send_failed)
                        } finally {
                            pending = false
                        }
                    }
                },
            ) {
                Icon(
                    painterResource(R.drawable.ic_send),
                    contentDescription = stringResource(if (failed) R.string.retry_send else R.string.send_message),
                )
            }
        }
    }
}

internal fun groupMessagesByLocalDate(messages: List<GroupMessage>, zone: ZoneId) =
    messages.groupBy { Instant.ofEpochMilli(it.createdAtMillis).atZone(zone).toLocalDate() }

@Composable
internal fun GroupChatDayHeader(date: LocalDate, today: LocalDate) {
    Text(
        if (date == today) stringResource(R.string.today) else date.format(DateTimeFormatter.ofPattern("d MMM yyyy", currentAppLocale())),
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.labelLarge,
    )
}

@Composable
internal fun MessageRow(message: GroupMessage, uid: String, zone: ZoneId, avatar: @Composable () -> Unit) {
    val locale = currentAppLocale()
    val clock = remember(locale) { DateTimeFormatter.ofPattern("HH:mm", locale) }
    val time = Instant.ofEpochMilli(message.createdAtMillis).atZone(zone).format(clock)
    val mine = message.authorUid == uid
    val colors = MaterialTheme.colorScheme
    val messageStyle = MaterialTheme.typography.bodyMedium
    val timeStyle = MaterialTheme.typography.labelSmall
    val textMeasurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth().testTag("message-row-${message.id}")) {
        val bubbleWidth = maxWidth * .8f
        val horizontalPadding = 12.dp
        val timeSpacing = 8.dp
        val inlineWidth = with(LocalDensity.current) { (bubbleWidth - horizontalPadding * 2 - timeSpacing).toPx() }
        val inlineTime = !message.text.contains('\n') &&
            textMeasurer.measure(message.text, style = messageStyle, softWrap = false, maxLines = 1).size.width +
            textMeasurer.measure(time, style = timeStyle, softWrap = false, maxLines = 1).size.width <= inlineWidth
        Row(
            Modifier.align(if (mine) Alignment.CenterEnd else Alignment.CenterStart),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            if (!mine) Box(Modifier.testTag("message-avatar-${message.id}")) { avatar() }
            Card(
                modifier = Modifier.widthIn(max = bubbleWidth).testTag("message-bubble-${message.id}"),
                shape = RoundedCornerShape(
                    topStart = if (mine) 16.dp else 5.dp,
                    topEnd = if (mine) 5.dp else 16.dp,
                    bottomEnd = 16.dp,
                    bottomStart = 16.dp,
                ),
                colors = CardDefaults.cardColors(
                    containerColor = if (mine) colors.primaryContainer else colors.surfaceContainerHigh,
                    contentColor = if (mine) colors.onPrimaryContainer else colors.onSurface,
                ),
            ) {
                Column(
                    Modifier.width(IntrinsicSize.Max).padding(horizontal = horizontalPadding, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    if (!mine) {
                        Text(
                            message.authorNick, color = colors.primary, style = MaterialTheme.typography.labelMedium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val timeTag = Modifier.testTag("message-time-${message.id}")
                    val textTag = Modifier.testTag("message-text-${message.id}")
                    if (inlineTime) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(message.text, textTag.alignByBaseline(), style = messageStyle, maxLines = 1)
                            Spacer(Modifier.width(timeSpacing))
                            Text(time, timeTag.alignByBaseline(), style = timeStyle, maxLines = 1)
                        }
                    } else {
                        Text(message.text, textTag, style = messageStyle)
                        Text(time, timeTag.align(Alignment.End), style = timeStyle)
                    }
                }
            }
        }
    }
}
