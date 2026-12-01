package com.compileerezacheng.trainus.ui.profile

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.compileerezacheng.trainus.R
import com.compileerezacheng.trainus.data.FirebaseSocialRepository
import com.compileerezacheng.trainus.data.ProfileLoadState
import com.compileerezacheng.trainus.data.SocialListState
import com.compileerezacheng.trainus.domain.AccountProfile
import com.compileerezacheng.trainus.domain.Friendship
import com.compileerezacheng.trainus.domain.SharedBodyProfile
import com.compileerezacheng.trainus.ui.body.BodySide
import com.compileerezacheng.trainus.ui.body.RankedBodyMini
import com.compileerezacheng.trainus.ui.components.BackButton
import com.compileerezacheng.trainus.ui.components.ProfileAvatar
import com.compileerezacheng.trainus.ui.firebaseError
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun ProfileHeaderActions(
    profile: AccountProfile,
    repository: FirebaseSocialRepository,
    incomingRequests: Int,
    onNotifications: () -> Unit,
    onProfile: () -> Unit,
) {
    val label = stringResource(R.string.profile_title)
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onNotifications, modifier = Modifier.testTag("nav-NOTIFICATIONS")) {
            BadgedBox(badge = {
                if (incomingRequests > 0) Badge { Text(if (incomingRequests > 99) "99+" else incomingRequests.toString()) }
            }) {
                Icon(painterResource(R.drawable.ic_inbox), contentDescription = stringResource(R.string.notifications))
            }
        }
        IconButton(onClick = onProfile, modifier = Modifier.testTag("nav-PROFILE").semantics { contentDescription = label }) {
            ProfileAvatar(profile.nick, profile.photoPath, profile.photoGeneration, repository, size = 34.dp)
        }
    }
}

@Composable
internal fun FriendsScreen(
    ownUid: String,
    social: FirebaseSocialRepository,
    friendships: SocialListState<Friendship>,
    onOpenProfile: (String) -> Unit,
) {
    var searching by rememberSaveable(ownUid) { mutableStateOf(false) }
    if (searching) {
        UserSearchScreen(social, onOpenProfile) { searching = false }
        return
    }

    val accepted = friendships.items.filter { it.accepted }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.tab_friends), Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
            IconButton(onClick = { searching = true }, modifier = Modifier.testTag("friend-search")) {
                Icon(painterResource(R.drawable.ic_search), contentDescription = stringResource(R.string.search_users))
            }
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
        ) {
            when {
                friendships.loading -> item { CircularProgressIndicator() }
                friendships.unavailable -> item { Text(stringResource(R.string.friends_unavailable)) }
                accepted.isEmpty() -> item { Text(stringResource(R.string.friends_empty)) }
            }
            items(accepted, key = { it.id }) { FriendRow(it, ownUid, social, onOpenProfile) }
        }
    }
}

@Composable
internal fun NotificationsScreen(
    ownUid: String,
    social: FirebaseSocialRepository,
    friendships: SocialListState<Friendship>,
    onOpenProfile: (String) -> Unit,
    onRetry: () -> Unit,
    onBack: () -> Unit,
) {
    val pending = friendships.items.filterNot { it.accepted }
    val incoming = pending.filter { it.toUid == ownUid }
    val outgoing = pending.filter { it.fromUid == ownUid }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BackButton(R.string.back, onBack)
            Text(stringResource(R.string.notifications), style = MaterialTheme.typography.headlineSmall)
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().testTag("friend-notifications"),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
        ) {
            when {
                friendships.loading -> item { CircularProgressIndicator() }
                friendships.unavailable -> item {
                    Column {
                        Text(stringResource(R.string.notifications_unavailable))
                        TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
                    }
                }
                pending.isEmpty() -> item { Text(stringResource(R.string.notifications_empty)) }
            }
            if (incoming.isNotEmpty()) item {
                Text(stringResource(R.string.friend_requests), style = MaterialTheme.typography.titleMedium)
            }
            items(incoming, key = { it.id }) { FriendRow(it, ownUid, social, onOpenProfile) }
            if (outgoing.isNotEmpty()) item {
                Text(stringResource(R.string.friend_requests_sent), style = MaterialTheme.typography.titleMedium)
            }
            items(outgoing, key = { it.id }) { FriendRow(it, ownUid, social, onOpenProfile) }
        }
    }
}

@Composable
private fun UserSearchScreen(
    social: FirebaseSocialRepository,
    onOpenProfile: (String) -> Unit,
    onBack: () -> Unit,
) {
    var input by rememberSaveable { mutableStateOf("") }
    val term = input.trim()
    var profiles by remember(term) { mutableStateOf<List<AccountProfile>?>(null) }
    var error by remember(term) { mutableStateOf<String?>(null) }
    var retry by remember(term) { mutableStateOf(0) }
    val focus = LocalFocusManager.current
    val context = LocalContext.current
    BackHandler(onBack = onBack)
    LaunchedEffect(social, term, retry) {
        if (term.isEmpty()) return@LaunchedEffect
        delay(300)
        try {
            profiles = social.searchProfiles(term)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = context.friendServiceError(failure, R.string.user_search_failed)
        }
    }
    Column(
        Modifier.fillMaxSize().imePadding().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BackButton(R.string.back, onBack)
            Text(stringResource(R.string.search_users), style = MaterialTheme.typography.headlineSmall)
        }
        OutlinedTextField(
            value = input,
            onValueChange = { input = it.take(128) },
            label = { Text(stringResource(R.string.search_users_hint)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("friend-search-query"),
        )
        val results = profiles
        val errorMessage = error
        when {
            term.isEmpty() -> Unit
            errorMessage != null -> {
                Text(errorMessage, color = MaterialTheme.colorScheme.error)
                TextButton(onClick = {
                    error = null
                    retry++
                }) { Text(stringResource(R.string.retry)) }
            }
            results == null -> CircularProgressIndicator()
            results.isEmpty() -> Text(stringResource(R.string.user_search_empty))
            else -> LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(results, key = { it.uid }) { profile ->
                    Card(
                        onClick = {
                            focus.clearFocus()
                            onOpenProfile(profile.uid)
                        },
                        modifier = Modifier.fillMaxWidth().testTag("friend-search-result-${profile.uid}"),
                    ) {
                        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            ProfileAvatar(profile.nick, profile.photoPath, profile.photoGeneration, social, size = 36.dp)
                            Text(profile.nick, style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FriendRow(
    friendship: Friendship,
    ownUid: String,
    social: FirebaseSocialRepository,
    onOpenProfile: (String) -> Unit,
) {
    val uid = friendship.otherUid(ownUid)
    val state by remember(uid, social, friendship.accepted) { social.observeMemberProfile(uid) }
        .collectAsState(ProfileLoadState.Loading)
    val profile = (state as? ProfileLoadState.Ready)?.profile
    Card(onClick = { onOpenProfile(uid) }, enabled = profile != null, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (profile != null) {
                    ProfileAvatar(profile.nick, profile.photoPath, profile.photoGeneration, social, size = 36.dp)
                }
                Text(profile?.nick ?: stringResource(R.string.profile_unavailable), Modifier.weight(1f))
            }
            if (!friendship.accepted) {
                FriendActions(ownUid, friendship, social)
            }
        }
    }
}

@Composable
internal fun OtherProfileScreen(
    uid: String,
    own: AccountProfile,
    ownBody: SharedBodyProfile,
    social: FirebaseSocialRepository,
    friendships: SocialListState<Friendship>,
    onBack: () -> Unit,
) {
    val friendship = friendships.items.firstOrNull { it.otherUid(own.uid) == uid }
    val isFriend = friendship?.accepted == true
    val state by remember(uid, social, isFriend) { social.observeMemberProfile(uid) }.collectAsState(ProfileLoadState.Loading)
    var comparing by rememberSaveable(uid) { mutableStateOf(false) }
    val profile = (state as? ProfileLoadState.Ready)?.profile
    val canSeeBody = profile?.bodyPublic == true || isFriend
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var sending by remember(uid) { mutableStateOf(false) }
    var addError by remember(uid) { mutableStateOf<String?>(null) }
    LaunchedEffect(canSeeBody) { if (!canSeeBody) comparing = false }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BackButton(R.string.back, onBack)
            Text(stringResource(R.string.profile_title), Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
            if (friendship == null) {
                IconButton(
                    enabled = profile != null && !sending && !friendships.loading,
                    modifier = Modifier.testTag("add-friend"),
                    onClick = {
                        sending = true
                        addError = null
                        scope.launch {
                            try {
                                social.requestFriend(uid)
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                addError = context.friendServiceError(failure, R.string.friend_action_failed)
                            } finally {
                                sending = false
                            }
                        }
                    },
                ) {
                    Icon(painterResource(R.drawable.ic_add_friend), contentDescription = stringResource(R.string.add_friend))
                }
            }
        }
        when {
            state == ProfileLoadState.Loading -> CircularProgressIndicator()
            profile == null -> Text(stringResource(R.string.profile_unavailable))
            else -> {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    ProfileAvatar(profile.nick, profile.photoPath, profile.photoGeneration, social, size = 68.dp)
                    Text(profile.nick, style = MaterialTheme.typography.titleLarge)
                }
                friendship?.let { FriendActions(own.uid, it, social) }
                addError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (canSeeBody) {
                    val body by remember(uid, social) { social.observeBodyProfile(uid, requireServer = true) }
                        .collectAsState(null)
                    val target = body
                    if (target != null) {
                        Card(onClick = { comparing = true }, modifier = Modifier.fillMaxWidth().testTag("compare-bodies")) {
                            RankedBodyMini(target, BodySide.FRONT, Modifier.fillMaxWidth().height(192.dp))
                            Text(
                                stringResource(R.string.compare_bodies), color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 10.dp),
                            )
                        }
                        if (comparing) BodyComparisonDialog(own.nick, ownBody, profile.nick, target) { comparing = false }
                    }
                } else if (!friendships.loading) {
                    Text(stringResource(R.string.body_visibility_friends), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun FriendActions(ownUid: String, friendship: Friendship, social: FirebaseSocialRepository) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var pending by remember(friendship.id) { mutableStateOf(false) }
    var error by remember(friendship.id) { mutableStateOf<String?>(null) }
    fun submit(action: suspend () -> Unit) {
        if (pending) return
        pending = true
        error = null
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = context.friendServiceError(failure, R.string.friend_action_failed)
            } finally {
                pending = false
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        when {
            friendship.accepted -> OutlinedButton(enabled = !pending, onClick = { submit { social.removeFriend(friendship.id) } }) {
                Text(stringResource(R.string.remove_friend))
            }
            friendship.toUid == ownUid -> {
                Button(enabled = !pending, onClick = { submit { social.acceptFriend(friendship.id) } }) {
                    Text(stringResource(R.string.accept))
                }
                TextButton(enabled = !pending, onClick = { submit { social.removeFriend(friendship.id) } }) {
                    Text(stringResource(R.string.decline_friend))
                }
            }
            else -> TextButton(enabled = !pending, onClick = { submit { social.removeFriend(friendship.id) } }) {
                Text(stringResource(R.string.cancel_friend_request))
            }
        }
    }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
}

private fun Context.friendServiceError(failure: Exception, fallback: Int): String =
    if ((failure as? FirebaseFirestoreException)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
        getString(R.string.friends_server_permission)
    } else firebaseError(failure, fallback)

@Composable
private fun BodyComparisonDialog(
    ownName: String,
    own: SharedBodyProfile,
    otherName: String,
    other: SharedBodyProfile,
    onClose: () -> Unit,
) {
    var side by rememberSaveable { mutableStateOf(BodySide.FRONT) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.compare_bodies)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    BodySide.entries.forEachIndexed { index, option ->
                        SegmentedButton(
                            selected = side == option,
                            shape = SegmentedButtonDefaults.itemShape(index, BodySide.entries.size),
                            onClick = { side = option },
                        ) { Text(stringResource(option.label)) }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(ownName to own, otherName to other).forEach { (name, body) ->
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            RankedBodyMini(body, side, Modifier.fillMaxWidth().height(215.dp))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.close)) } },
    )
}
