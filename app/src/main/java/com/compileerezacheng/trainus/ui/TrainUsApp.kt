package com.compileerezacheng.trainus.ui

import android.util.Log
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.compileerezacheng.trainus.R
import com.compileerezacheng.trainus.data.FirebaseSocialRepository
import com.compileerezacheng.trainus.data.ProfileLoadState
import com.compileerezacheng.trainus.data.LocalWorkoutRepository
import com.compileerezacheng.trainus.data.saveDisplayName
import com.compileerezacheng.trainus.domain.AccountProfile
import com.compileerezacheng.trainus.domain.User
import com.compileerezacheng.trainus.ui.auth.AuthScreen
import com.compileerezacheng.trainus.ui.body.BodyScreen
import com.compileerezacheng.trainus.ui.groups.GroupDetailScreen
import com.compileerezacheng.trainus.ui.groups.GroupInviteDialog
import com.compileerezacheng.trainus.ui.groups.GroupsHomeScreen
import com.compileerezacheng.trainus.ui.profile.EditProfileScreen
import com.compileerezacheng.trainus.ui.profile.ProfileScreen
import com.compileerezacheng.trainus.ui.workout.WorkoutPage
import com.compileerezacheng.trainus.ui.workout.WorkoutScreen
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

@Composable
internal fun TrainUsApp(
    repository: LocalWorkoutRepository,
    inviteToken: String? = null,
    onInviteHandled: () -> Unit = {},
) {
    val context = LocalContext.current
    val social = remember(context) { FirebaseSocialRepository(context.applicationContext) }
    val auth = remember { FirebaseAuth.getInstance() }
    var currentUser by remember { mutableStateOf(auth.currentUser) }
    var signupDraftUid by rememberSaveable { mutableStateOf<String?>(null) }
    var signupDraftNick by rememberSaveable { mutableStateOf<String?>(null) }
    val account = currentUser
    if (account == null) {
        AuthScreen { user, nick ->
            signupDraftUid = user.uid.takeIf { nick != null }
            signupDraftNick = nick
            currentUser = user
        }
    } else {
        DisposableEffect(auth) {
            val listener = FirebaseAuth.AuthStateListener {
                if (it.currentUser?.uid != signupDraftUid) {
                    signupDraftUid = null
                    signupDraftNick = null
                }
                currentUser = it.currentUser
            }
            auth.addAuthStateListener(listener)
            onDispose { auth.removeAuthStateListener(listener) }
        }
        var authNick by remember(account.uid) { mutableStateOf(account.displayName?.takeIf(String::isNotBlank)) }
        var profileState by remember(account.uid) { mutableStateOf<ProfileLoadState>(ProfileLoadState.Loading) }
        var retryProfile by remember(account.uid) { mutableStateOf(0) }
        LaunchedEffect(account.uid, retryProfile) {
            try {
                social.observeProfile(account.uid).collect { profileState = it }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                profileState = ProfileLoadState.Unavailable(null)
            }
        }
        val state = profileState
        val storedProfile = when (state) {
            is ProfileLoadState.Ready -> state.profile
            is ProfileLoadState.Unavailable -> state.cachedProfile
            else -> null
        }
        val profile = storedProfile ?: authNick?.let { AccountProfile(account.uid, it, photoPath = null) }
        LaunchedEffect(account.uid, state == ProfileLoadState.Missing, authNick) {
            val name = authNick
            if (state == ProfileLoadState.Missing && name != null) {
                try {
                    social.createProfile(name)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    Log.w("TrainUsApp", "Could not synchronize the account's profile to Firestore", failure)
                }
            }
        }
        when {
            profile != null -> AppShell(
                profile = profile,
                repository = repository,
                social = social,
                incomingInviteToken = inviteToken,
                onInviteHandled = onInviteHandled,
            )
            state == ProfileLoadState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            state == ProfileLoadState.Missing -> ProfileSetupScreen(
                account = account,
                initialNick = signupDraftNick?.takeIf { signupDraftUid == account.uid }.orEmpty(),
                onSaved = { nick ->
                    authNick = nick
                    signupDraftUid = null
                    signupDraftNick = null
                },
            )
            state is ProfileLoadState.Unavailable -> ProfileUnavailableScreen(
                state.accessDenied, onRetry = { retryProfile++ }, onSignOut = auth::signOut,
            )
        }
    }
}

@Composable
private fun ProfileUnavailableScreen(accessDenied: Boolean, onRetry: () -> Unit, onSignOut: () -> Unit) {
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(if (accessDenied) R.string.profile_access_denied else R.string.profile_unavailable),
            color = MaterialTheme.colorScheme.error,
        )
        androidx.compose.material3.Button(onClick = onRetry) { Text(stringResource(R.string.retry)) }
        androidx.compose.material3.TextButton(onClick = onSignOut) { Text(stringResource(R.string.sign_out)) }
    }
}

@Composable
private fun ProfileSetupScreen(account: FirebaseUser, initialNick: String, onSaved: (String) -> Unit) {
    var nick by rememberSaveable(account.uid) { mutableStateOf(initialNick) }
    var error by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf(false) }
    val saveError = stringResource(R.string.profile_save_failed)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.profile_setup_title), style = MaterialTheme.typography.headlineSmall)
        androidx.compose.material3.OutlinedTextField(
            value = nick,
            onValueChange = { nick = it; error = null },
            label = { Text(stringResource(R.string.nick)) },
            enabled = !pending,
            singleLine = true,
        )
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        androidx.compose.material3.Button(
            enabled = !pending && nick.trim().length in 1..40,
            onClick = {
                pending = true
                scope.launch {
                    try {
                        val name = nick.trim()
                        account.saveDisplayName(name)
                        onSaved(name)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        error = saveError
                    } finally {
                        pending = false
                    }
                }
            },
        ) { Text(stringResource(R.string.save)) }
        androidx.compose.material3.TextButton(onClick = { FirebaseAuth.getInstance().signOut() }) {
            Text(stringResource(R.string.sign_out))
        }
    }
}

private enum class AppDestination(val label: Int, val icon: Int) {
    GROUPS(R.string.tab_groups, R.drawable.ic_groups),
    TRAINING(R.string.tab_workout, R.drawable.ic_workout),
    HISTORY(R.string.tab_history, R.drawable.ic_history),
    BODY(R.string.tab_body, R.drawable.ic_body),
    PROFILE(R.string.tab_profile, R.drawable.ic_profile),
}

@Composable
private fun AppShell(
    profile: AccountProfile,
    repository: LocalWorkoutRepository,
    social: FirebaseSocialRepository,
    incomingInviteToken: String?,
    onInviteHandled: () -> Unit,
) {
    var destination by rememberSaveable(profile.uid) { mutableStateOf(AppDestination.GROUPS) }
    var selectedGroupId by rememberSaveable(profile.uid) { mutableStateOf<String?>(null) }
    var pastedInviteToken by rememberSaveable(profile.uid) { mutableStateOf<String?>(null) }
    var editingProfile by rememberSaveable(profile.uid) { mutableStateOf(false) }
    val stateHolder = rememberSaveableStateHolder()
    val user = remember(profile.uid, profile.nick) { User(profile.uid, profile.nick) }
    val context = LocalContext.current

    Scaffold(
        bottomBar = {
            NavigationBar {
                AppDestination.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = destination == tab,
                        onClick = {
                            destination = tab
                            if (tab == AppDestination.PROFILE) editingProfile = false
                        },
                        icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                        label = { Text(stringResource(tab.label)) },
                        modifier = Modifier.testTag("nav-${tab.name}"),
                    )
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Text(
                stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp).semantics { heading() },
            )
            Box(Modifier.weight(1f)) {
                stateHolder.SaveableStateProvider("${profile.uid}-${destination.name}") {
                    when (destination) {
                        AppDestination.GROUPS -> {
                            val groupId = selectedGroupId
                            if (groupId == null) {
                                GroupsHomeScreen(
                                    profile, social, repository,
                                    onOpenInvite = { pastedInviteToken = it },
                                    onOpenGroup = { selectedGroupId = it },
                                )
                            } else {
                                GroupDetailScreen(groupId, profile.uid, social, onBack = { selectedGroupId = null })
                            }
                        }
                        AppDestination.TRAINING -> WorkoutScreen(
                            repository = repository,
                            user = user,
                            page = WorkoutPage.TRAINING,
                            modifier = Modifier.fillMaxSize(),
                        )
                        AppDestination.HISTORY -> WorkoutScreen(
                            repository = repository,
                            user = user,
                            page = WorkoutPage.HISTORY,
                            modifier = Modifier.fillMaxSize(),
                        )
                        AppDestination.BODY -> BodyScreen(user, repository, context)
                        AppDestination.PROFILE -> if (editingProfile) {
                            EditProfileScreen(profile, social) {
                                editingProfile = false
                            }
                        } else {
                            ProfileScreen(profile, social) { editingProfile = true }
                        }
                    }
                }
            }
        }
    }
    (incomingInviteToken ?: pastedInviteToken)?.let { token ->
        fun closeInvite() {
            pastedInviteToken = null
            if (incomingInviteToken != null) onInviteHandled()
        }
        key(token) {
            GroupInviteDialog(
                token, social,
                onJoin = { groupId ->
                    selectedGroupId = groupId
                    destination = AppDestination.GROUPS
                    closeInvite()
                },
                onClose = ::closeInvite,
            )
        }
    }
}
