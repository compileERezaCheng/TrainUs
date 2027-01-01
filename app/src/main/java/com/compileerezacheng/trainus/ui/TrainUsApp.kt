package com.compileerezacheng.trainus.ui

import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.compileerezacheng.trainus.R
import com.compileerezacheng.trainus.AppNotificationRoute
import com.compileerezacheng.trainus.NotificationCenter
import com.compileerezacheng.trainus.NotificationPreferences
import com.compileerezacheng.trainus.SocialPush
import com.compileerezacheng.trainus.data.FirebaseSocialRepository
import com.compileerezacheng.trainus.data.ProfileLoadState
import com.compileerezacheng.trainus.data.LocalWorkoutRepository
import com.compileerezacheng.trainus.data.SocialListState
import com.compileerezacheng.trainus.data.saveDisplayName
import com.compileerezacheng.trainus.domain.AccountProfile
import com.compileerezacheng.trainus.domain.SharedBodyProfile
import com.compileerezacheng.trainus.domain.MuscleGroup
import com.compileerezacheng.trainus.domain.MuscleRank
import com.compileerezacheng.trainus.domain.User
import com.compileerezacheng.trainus.domain.calculateMuscleRanking
import com.compileerezacheng.trainus.domain.isValidNick
import com.compileerezacheng.trainus.data.LoginVerification
import com.compileerezacheng.trainus.data.VerifiedLogin
import com.compileerezacheng.trainus.ui.auth.AuthScreen
import com.compileerezacheng.trainus.ui.auth.LoginCodeScreen
import com.compileerezacheng.trainus.ui.body.BodyScreen
import com.compileerezacheng.trainus.ui.body.readBodyFigure
import com.compileerezacheng.trainus.ui.body.isBodyFigurePending
import com.compileerezacheng.trainus.ui.body.markBodyFigurePublished
import com.compileerezacheng.trainus.ui.body.BodyFigure
import com.compileerezacheng.trainus.ui.body.BodyFigurePicker
import com.compileerezacheng.trainus.domain.mergeRanks
import com.compileerezacheng.trainus.ui.body.saveBodyFigure
import com.compileerezacheng.trainus.ui.components.SignOutConfirmation
import com.compileerezacheng.trainus.ui.groups.GroupDetailScreen
import com.compileerezacheng.trainus.ui.groups.GroupInviteDialog
import com.compileerezacheng.trainus.ui.groups.GroupsHomeScreen
import com.compileerezacheng.trainus.ui.profile.EditProfileScreen
import com.compileerezacheng.trainus.ui.profile.FriendsScreen
import com.compileerezacheng.trainus.ui.profile.NotificationsScreen
import com.compileerezacheng.trainus.ui.profile.OtherProfileScreen
import com.compileerezacheng.trainus.ui.profile.ProfileScreen
import com.compileerezacheng.trainus.ui.profile.ProfileSettingsScreen
import com.compileerezacheng.trainus.ui.workout.WorkoutPage
import com.compileerezacheng.trainus.ui.workout.WorkoutScreen
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun TrainUsApp(
    repository: LocalWorkoutRepository,
    blackTheme: Boolean = false,
    onBlackThemeChange: (Boolean) -> Unit = {},
    notificationRoute: AppNotificationRoute? = null,
    onNotificationRouteHandled: () -> Unit = {},
) {
    val context = LocalContext.current
    val social = remember(context) { FirebaseSocialRepository(context.applicationContext) }
    val auth = remember { FirebaseAuth.getInstance() }
    var currentUser by remember { mutableStateOf(auth.currentUser) }
    var signupDraftUid by rememberSaveable { mutableStateOf<String?>(null) }
    var signupDraftNick by rememberSaveable { mutableStateOf<String?>(null) }
    var googleMismatch by rememberSaveable { mutableStateOf(false) }
    var sessionEnded by rememberSaveable { mutableStateOf(false) }
    // A new sign-in needs the code. A session that was open before the update can go back to its local workouts.
    var confirmingLogin by rememberSaveable { mutableStateOf(false) }
    val account = currentUser
    LaunchedEffect(account?.uid) { NotificationCenter.activateAccount(context, account?.uid) }
    LaunchedEffect(notificationRoute, account?.uid) {
        if (account != null && notificationRoute != null && notificationRoute.uid != account.uid) {
            onNotificationRouteHandled()
        }
    }
    if (account == null) {
        AuthScreen(googleMismatch, sessionEnded) { user, nick ->
            VerifiedLogin.signedOut(context)
            googleMismatch = false
            sessionEnded = false
            confirmingLogin = true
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
        val verification = remember { LoginVerification() }
        var verified by remember(account.uid) { mutableStateOf(VerifiedLogin.isFor(context, account.uid)) }
        fun updateVerified(value: Boolean) {
            VerifiedLogin.save(context, account.uid.takeIf { value })
            verified = value
        }
        val mayWait = remember(account.uid) { VerifiedLogin.mayWait(context, account.uid) }
        val needsCode = !verified && (confirmingLogin || !mayWait)
        val loginState = rememberSaveableStateHolder()
        // The workouts on this device are kept, as in any other sign-out.
        fun endSession() {
            if (SocialPush.signOut(context)) sessionEnded = true
        }
        var accessDenied by remember(account.uid) { mutableStateOf(false) }
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        // Checks again when the app is reopened, or when Firestore refuses a read while it is open.
        LaunchedEffect(account.uid, needsCode, accessDenied) {
            if (needsCode) return@LaunchedEffect
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                try {
                    val current = verification.isVerified(account) || verification.confirmGoogle(account)
                    if (!current && verification.hasEnded(account)) endSession()
                    else if (current != verified) updateVerified(current)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    Log.w("TrainUsApp", "Could not check the session: ${failure.javaClass.simpleName}")
                }
            }
        }
        if (needsCode) {
            // Keeps the requested code, and an unsaved set, when the user moves between the two screens.
            loginState.SaveableStateProvider(account.uid) {
                LoginCodeScreen(
                    account, verification,
                    onVerified = {
                        updateVerified(true)
                        confirmingLogin = false
                    },
                    onGoogleMismatch = {
                        googleMismatch = true
                        SocialPush.signOut(context)
                    },
                    onSessionEnded = ::endSession,
                    onSkip = if (mayWait) ({ confirmingLogin = false }) else null,
                )
            }
            return
        }
        if (!verified) {
            loginState.SaveableStateProvider("${account.uid}-workouts") {
                LocalWorkoutsShell(
                    account, repository, notificationRoute, onNotificationRouteHandled,
                    onConfirm = { confirmingLogin = true },
                )
            }
            return
        }
        // Google fills in the person's name, which is not a nickname they chose for TrainUs.
        val googleName = remember(account.uid) {
            account.providerData.firstOrNull { it.providerId == GoogleAuthProvider.PROVIDER_ID }?.displayName
        }
        var nickChosen by remember(account.uid) { mutableStateOf(account.displayName != googleName) }
        var authNick by remember(account.uid) { mutableStateOf(account.displayName?.takeIf(String::isNotBlank)) }
        var profileState by remember(account.uid) { mutableStateOf<ProfileLoadState>(ProfileLoadState.Loading) }
        var retryProfile by remember(account.uid) { mutableStateOf(0) }
        LaunchedEffect(account.uid, retryProfile) {
            try {
                social.observeProfile(account.uid).collect {
                    profileState = it
                    accessDenied = (it as? ProfileLoadState.Unavailable)?.accessDenied == true
                }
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
        val validAuthNick = authNick?.takeIf { nickChosen && isValidNick(it) }
        val fallbackNick = if (state is ProfileLoadState.Unavailable) authNick else validAuthNick
        val profile = storedProfile ?: fallbackNick?.let { AccountProfile(account.uid, it, photoPath = null) }
        LaunchedEffect(account.uid, state == ProfileLoadState.Missing, authNick) {
            val name = validAuthNick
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
                profileReady = state is ProfileLoadState.Ready,
                blackTheme = blackTheme,
                onBlackThemeChange = onBlackThemeChange,
                notificationRoute = notificationRoute,
                onNotificationRouteHandled = onNotificationRouteHandled,
            )
            state == ProfileLoadState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            state == ProfileLoadState.Missing -> ProfileSetupScreen(
                account = account,
                initialNick = (signupDraftNick?.takeIf { signupDraftUid == account.uid } ?: authNick?.takeIf { nickChosen }).orEmpty(),
                onSaved = { nick ->
                    authNick = nick
                    nickChosen = true
                    signupDraftUid = null
                    signupDraftNick = null
                },
            )
            state is ProfileLoadState.Unavailable -> ProfileUnavailableScreen(state.accessDenied) { retryProfile++ }
        }
    }
}

@Composable
private fun ProfileUnavailableScreen(accessDenied: Boolean, onRetry: () -> Unit) {
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(if (accessDenied) R.string.profile_access_denied else R.string.profile_unavailable),
            color = MaterialTheme.colorScheme.error,
        )
        androidx.compose.material3.Button(onClick = onRetry) { Text(stringResource(R.string.retry)) }
        SignOutConfirmation { ask -> TextButton(onClick = ask) { Text(stringResource(R.string.sign_out)) } }
    }
}

@Composable
private fun ProfileSetupScreen(account: FirebaseUser, initialNick: String, onSaved: (String) -> Unit) {
    val context = LocalContext.current
    var nick by rememberSaveable(account.uid) { mutableStateOf(initialNick) }
    var error by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf(false) }
    val asksForFigure = remember(account.uid) { context.readBodyFigure(account.uid) == null }
    var figure by rememberSaveable(account.uid) { mutableStateOf<BodyFigure?>(null) }
    val saveError = stringResource(R.string.profile_save_failed)
    val invalidNick = nick.isNotEmpty() && !isValidNick(nick)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.profile_setup_title), style = MaterialTheme.typography.headlineSmall)
        androidx.compose.material3.OutlinedTextField(
            value = nick,
            onValueChange = { nick = it; error = null },
            label = { Text(stringResource(R.string.nick)) },
            modifier = Modifier.testTag("setup-nick"),
            enabled = !pending,
            isError = invalidNick,
            supportingText = if (invalidNick) ({ Text(stringResource(R.string.nick_format)) }) else null,
            singleLine = true,
        )
        if (asksForFigure) {
            BodyFigurePicker(R.string.body_figure_question, figure, enabled = !pending) { figure = it }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        androidx.compose.material3.Button(
            enabled = !pending && isValidNick(nick) && (!asksForFigure || figure != null),
            onClick = {
                pending = true
                scope.launch {
                    try {
                        val name = nick
                        figure?.let { context.saveBodyFigure(account.uid, it) }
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
        SignOutConfirmation { ask -> TextButton(onClick = ask) { Text(stringResource(R.string.sign_out)) } }
    }
}

private enum class AppDestination(val label: Int, val icon: Int) {
    GROUPS(R.string.tab_groups, R.drawable.ic_groups),
    TRAINING(R.string.tab_workout, R.drawable.ic_workout),
    HISTORY(R.string.tab_history, R.drawable.ic_history),
    BODY(R.string.tab_body, R.drawable.ic_body),
    FRIENDS(R.string.tab_friends, R.drawable.ic_friends),
}

/** What an unverified session can use: the workouts of its own account, which exist only on this device. */
@Composable
private fun LocalWorkoutsShell(
    account: FirebaseUser,
    repository: LocalWorkoutRepository,
    notificationRoute: AppNotificationRoute?,
    onNotificationRouteHandled: () -> Unit,
    onConfirm: () -> Unit,
) {
    var destination by rememberSaveable(account.uid) { mutableStateOf(AppDestination.TRAINING) }
    val stateHolder = rememberSaveableStateHolder()
    val user = remember(account.uid) { User(account.uid, account.displayName?.ifBlank { null } ?: account.uid) }
    val context = LocalContext.current
    LaunchedEffect(notificationRoute) {
        if (notificationRoute?.destination == NotificationCenter.TRAINING) {
            destination = AppDestination.TRAINING
            onNotificationRouteHandled()
        }
    }
    Scaffold(
        topBar = {
            Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
                Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(stringResource(R.string.login_pending), style = MaterialTheme.typography.bodyMedium)
                    Row {
                        TextButton(onClick = onConfirm, modifier = Modifier.testTag("login-pending-confirm")) {
                            Text(stringResource(R.string.login_code_title))
                        }
                        SignOutConfirmation { ask -> TextButton(onClick = ask) { Text(stringResource(R.string.sign_out)) } }
                    }
                }
            }
        },
        bottomBar = {
            NavigationBar {
                listOf(AppDestination.TRAINING, AppDestination.HISTORY, AppDestination.BODY).forEach { tab ->
                    NavigationBarItem(
                        selected = destination == tab,
                        onClick = { destination = tab },
                        icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                        label = { Text(stringResource(tab.label)) },
                        modifier = Modifier.testTag("nav-${tab.name}"),
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            stateHolder.SaveableStateProvider("${account.uid}-${destination.name}") {
                when (destination) {
                    AppDestination.HISTORY -> WorkoutScreen(repository, user, WorkoutPage.HISTORY, Modifier.fillMaxSize())
                    AppDestination.BODY -> BodyScreen(
                        user, repository, context.readBodyFigure(account.uid) ?: BodyFigure.MALE,
                    )
                    else -> WorkoutScreen(repository, user, WorkoutPage.TRAINING, Modifier.fillMaxSize())
                }
            }
        }
    }
}

private enum class OwnProfilePage { PROFILE, EDIT, SETTINGS }

@Composable
private fun AppShell(
    profile: AccountProfile,
    repository: LocalWorkoutRepository,
    social: FirebaseSocialRepository,
    profileReady: Boolean,
    blackTheme: Boolean,
    onBlackThemeChange: (Boolean) -> Unit,
    notificationRoute: AppNotificationRoute?,
    onNotificationRouteHandled: () -> Unit,
) {
    var destination by rememberSaveable(profile.uid) { mutableStateOf(AppDestination.GROUPS) }
    var selectedGroupId by rememberSaveable(profile.uid) { mutableStateOf<String?>(null) }
    var pendingInvite by rememberSaveable(profile.uid) { mutableStateOf<String?>(null) }
    var viewingProfile by rememberSaveable(profile.uid) { mutableStateOf<String?>(null) }
    var viewingNotifications by rememberSaveable(profile.uid) { mutableStateOf(false) }
    var profilePage by rememberSaveable(profile.uid) { mutableStateOf(OwnProfilePage.PROFILE) }
    val stateHolder = rememberSaveableStateHolder()
    val user = remember(profile.uid, profile.nick) { User(profile.uid, profile.nick) }
    val context = LocalContext.current
    var notificationPreferences by remember(profile.uid) {
        mutableStateOf(NotificationCenter.preferences(context, profile.uid))
    }
    LaunchedEffect(profile.uid, notificationPreferences) { SocialPush.sync(context) }
    var groupRetry by remember(profile.uid) { mutableStateOf(0) }
    val groupState by remember(profile.uid, groupRetry, social) {
        social.observeGroups(profile.uid)
    }.collectAsState(SocialListState(loading = true))
    val retentionDays by remember(social) { social.observeChatRetentionDays() }.collectAsState(7)
    var knownIncomingRequestIds by remember(profile.uid) { mutableStateOf<Set<String>?>(null) }
    var localFigure by remember(profile.uid) { mutableStateOf(context.readBodyFigure(profile.uid)) }
    var figurePending by remember(profile.uid) { mutableStateOf(context.isBodyFigurePending(profile.uid)) }
    val syncedBody by remember(profile.uid, social) { social.observeBodyProfile(profile.uid) }.collectAsState(null)
    val figure = localFigure.takeIf { figurePending }
        ?: BodyFigure.entries.firstOrNull { it.name == syncedBody?.figure }
        ?: localFigure
        ?: BodyFigure.MALE
    var rankRevision by remember(profile.uid) { mutableStateOf(0) }
    var friendRetry by remember(profile.uid) { mutableStateOf(0) }
    var ranks by remember(profile.uid) { mutableStateOf<Map<MuscleGroup, MuscleRank>?>(null) }
    var loadedRanks by remember(profile.uid) { mutableStateOf(false) }
    val friendships by remember(profile.uid, social, friendRetry) { social.observeFriendships(profile.uid) }
        .collectAsState(SocialListState(loading = true))
    val incomingRequests = friendships.items.count { !it.accepted && it.toUid == profile.uid }
    LaunchedEffect(profile.uid, friendships) {
        if (friendships.unavailable) {
            knownIncomingRequestIds = null
        } else if (!friendships.loading) {
            val incoming = friendships.items.filter { !it.accepted && it.toUid == profile.uid }
            val ids = incoming.mapTo(mutableSetOf()) { it.id }
            val known = knownIncomingRequestIds
            if (known == null) {
                knownIncomingRequestIds = ids
            } else {
                incoming.filter { it.id !in known }.forEach {
                    NotificationCenter.showFriendRequest(context, profile.uid, it.id)
                }
                knownIncomingRequestIds = known + ids
            }
        }
    }
    val authorizedGroupIds = if (groupState.loading || groupState.unavailable) emptyList()
        else groupState.items.map { it.id }
    LaunchedEffect(profile.uid, authorizedGroupIds, retentionDays, notificationPreferences.groupMessages) {
        authorizedGroupIds.forEach { groupId ->
            launch {
                var knownMessageIds: Set<String>? = null
                social.observeMessages(groupId, com.compileerezacheng.trainus.domain.chatRetentionCutoff(retentionDays))
                    .collect { messages ->
                        if (messages.unavailable) {
                            knownMessageIds = null
                        } else if (!messages.loading) {
                            val ids = messages.items.mapTo(mutableSetOf()) { it.id }
                            val known = knownMessageIds
                            if (known == null) {
                                knownMessageIds = ids
                            } else {
                                val groupName = groupState.items.firstOrNull { it.id == groupId }?.name.orEmpty()
                                messages.items.filter { it.id !in known && it.authorUid != profile.uid }
                                    .forEach { NotificationCenter.showGroupMessage(context, profile.uid, groupId, groupName, it.id) }
                                knownMessageIds = known + ids
                            }
                        }
                    }
            }
        }
    }
    LaunchedEffect(profile.uid, notificationRoute) {
        val route = notificationRoute?.takeIf { it.uid == profile.uid } ?: return@LaunchedEffect
        when (route.destination) {
            NotificationCenter.FRIEND_REQUESTS -> {
                viewingProfile = null
                viewingNotifications = true
                onNotificationRouteHandled()
            }
            NotificationCenter.GROUP -> {
                val membership = withTimeoutOrNull(10_000) {
                    social.observeGroups(profile.uid).first { groups ->
                        !groups.loading && !groups.unavailable && groups.items.any { it.id == route.groupId }
                    }
                }
                if (membership != null && FirebaseAuth.getInstance().currentUser?.uid == profile.uid) {
                    viewingProfile = null
                    viewingNotifications = false
                    destination = AppDestination.GROUPS
                    selectedGroupId = route.groupId
                }
                onNotificationRouteHandled()
            }
            NotificationCenter.TRAINING -> {
                viewingProfile = null
                viewingNotifications = false
                destination = AppDestination.TRAINING
                selectedGroupId = null
                onNotificationRouteHandled()
            }
        }
    }
    val ownBody = SharedBodyProfile(figure.name, mergeRanks(syncedBody?.ranks.orEmpty(), ranks.orEmpty()))

    LaunchedEffect(profile.uid, profileReady, profile.nick, profile.photoGeneration, friendRetry) {
        if (profileReady) {
            try {
                social.syncProfileDirectory(profile.uid)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w("TrainUsApp", "Could not synchronize the user directory", failure)
            }
        }
    }

    LaunchedEffect(repository, profile.uid, rankRevision) {
        try {
            val history = repository.getWorkoutHistory(profile.uid)
            ranks = if (history.isEmpty()) null else calculateMuscleRanking(user, history)
                .filter { it.rank != MuscleRank.NONE }
                .associate { it.muscleGroup to it.rank }
            loadedRanks = true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Log.w("TrainUsApp", "Could not read the user's body ranks", failure)
        }
    }
    var publishRetry by remember(profile.uid) { mutableStateOf(0) }
    LaunchedEffect(profile.uid, profileReady, loadedRanks, localFigure, figurePending, ranks, publishRetry) {
        if (profileReady && loadedRanks) {
            try {
                val sent = localFigure
                social.publishBodyProfile(profile.uid, sent?.name.takeIf { figurePending }, ranks, sent?.name)
                if (figurePending && localFigure == sent) {
                    context.markBodyFigurePublished(profile.uid)
                    figurePending = false
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w("TrainUsApp", "Could not share the user's body ranks", failure)
                delay(30_000)
                publishRetry++
            }
        }
    }
    fun updateNotificationPreferences(value: NotificationPreferences) {
        NotificationCenter.savePreferences(context, profile.uid, value)
        notificationPreferences = value
    }
    fun openProfile(uid: String) {
        profilePage = OwnProfilePage.PROFILE
        viewingProfile = uid
    }
    fun openNotifications() {
        if (friendships.unavailable) friendRetry++
        viewingNotifications = true
    }
    BackHandler(enabled = viewingProfile != null && profilePage == OwnProfilePage.PROFILE) { viewingProfile = null }
    BackHandler(enabled = viewingNotifications && viewingProfile == null) { viewingNotifications = false }

    Scaffold(
        bottomBar = {
            NavigationBar {
                AppDestination.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = destination == tab,
                        onClick = {
                            destination = tab
                            profilePage = OwnProfilePage.PROFILE
                            viewingProfile = null
                            viewingNotifications = false
                        },
                        icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                        label = { Text(stringResource(tab.label)) },
                        modifier = Modifier.testTag("nav-${tab.name}"),
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            val viewedUid = viewingProfile
            if (viewedUid != null) {
                stateHolder.SaveableStateProvider("${profile.uid}-profile-$viewedUid") {
                    if (viewedUid != profile.uid) {
                        OtherProfileScreen(viewedUid, profile, ownBody, social, friendships) { viewingProfile = null }
                    } else {
                        when (profilePage) {
                            OwnProfilePage.PROFILE -> ProfileScreen(
                                profile, social,
                                onEdit = { profilePage = OwnProfilePage.EDIT },
                                onBack = { viewingProfile = null },
                                onSettings = { profilePage = OwnProfilePage.SETTINGS },
                            )
                            OwnProfilePage.EDIT -> EditProfileScreen(profile, social) {
                                profilePage = OwnProfilePage.PROFILE
                            }
                            OwnProfilePage.SETTINGS -> ProfileSettingsScreen(
                                profile.uid, social, figure,
                                notificationPreferences = notificationPreferences,
                                onNotificationPreferencesChange = ::updateNotificationPreferences,
                                onFigureChange = {
                                    context.saveBodyFigure(profile.uid, it)
                                    localFigure = it
                                    figurePending = true
                                },
                                blackTheme = blackTheme,
                                onBlackThemeChange = onBlackThemeChange,
                                onBack = { profilePage = OwnProfilePage.PROFILE },
                            )
                        }
                    }
                }
            } else if (viewingNotifications) {
                stateHolder.SaveableStateProvider("${profile.uid}-notifications") {
                    NotificationsScreen(
                        profile.uid, social, friendships, ::openProfile,
                        onRetry = { friendRetry++ },
                        onBack = { viewingNotifications = false },
                    )
                }
            } else {
                stateHolder.SaveableStateProvider("${profile.uid}-${destination.name}") {
                    when (destination) {
                        AppDestination.GROUPS -> {
                            val groupId = selectedGroupId
                            if (groupId == null) {
                                GroupsHomeScreen(
                                    profile, social, repository, groupState,
                                    onRetryGroups = { groupRetry++ },
                                    onOpenInvite = { pendingInvite = it },
                                    onOpenOwnProfile = { openProfile(profile.uid) },
                                    incomingRequests = incomingRequests,
                                    onOpenNotifications = ::openNotifications,
                                    onProgressChanged = { rankRevision++ },
                                    onOpenGroup = { selectedGroupId = it },
                                )
                            } else {
                                GroupDetailScreen(
                                    groupId, profile, social, onOpenProfile = ::openProfile,
                                    incomingRequests = incomingRequests,
                                    onOpenNotifications = ::openNotifications,
                                    onActiveChatChanged = { NotificationCenter.activeChatGroupId = it },
                                    onBack = { selectedGroupId = null },
                                )
                            }
                        }
                        AppDestination.TRAINING -> WorkoutScreen(
                            repository = repository,
                            user = user,
                            page = WorkoutPage.TRAINING,
                            modifier = Modifier.fillMaxSize(),
                            onProgressChanged = { rankRevision++ },
                        )
                        AppDestination.HISTORY -> WorkoutScreen(
                            repository = repository,
                            user = user,
                            page = WorkoutPage.HISTORY,
                            modifier = Modifier.fillMaxSize(),
                            onProgressChanged = { rankRevision++ },
                        )
                        AppDestination.BODY -> BodyScreen(user, repository, figure)
                        AppDestination.FRIENDS -> FriendsScreen(profile.uid, social, friendships, ::openProfile)
                    }
                }
            }
        }
    }
    pendingInvite?.let { token ->
        key(token) {
            GroupInviteDialog(
                token, social,
                onJoin = { groupId ->
                    selectedGroupId = groupId
                    destination = AppDestination.GROUPS
                    pendingInvite = null
                },
                onClose = { pendingInvite = null },
            )
        }
    }
}
