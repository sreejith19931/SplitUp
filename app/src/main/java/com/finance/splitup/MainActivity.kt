package com.finance.splitup

import android.os.Build
import android.os.Bundle
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.tasks.await
import com.finance.splitup.ui.navigation.*
import com.finance.splitup.ui.screens.*
import com.finance.splitup.ui.theme.SplitUpTheme
import com.finance.splitup.viewmodel.FinanceViewModel
import com.finance.splitup.data.UiMessage
import com.finance.splitup.ui.theme.SplitUpType

/** Prefs keys for the lock-screen attempt counter (gap #2). */
private const val KEY_PIN_ATTEMPTS = "security_pin_attempts"
private const val KEY_PIN_LOCKOUT_UNTIL = "security_pin_lockout_until"

class MainActivity : FragmentActivity() {
    private val currentIntentState = mutableStateOf<android.content.Intent?>(null)

    companion object {
        var isExternalActionInProgress: Boolean = false
    }

    private fun applySecureFlag(enabled: Boolean) {
        if (enabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Gap #4: keep balances and names out of screenshots and the Recents
        // thumbnail while the optional app lock is on. With the lock off,
        // screenshots are allowed (see the privacy policy). Read the pref here
        // so the flag is already set for the first frame, then keep it in sync
        // with the setting inside Compose.
        val lockEnabledAtStart = try {
            com.finance.splitup.data.EncryptedPrefs
                .getPreferences(this, "splitup_prefs")
                .getBoolean("biometrics_enabled", false)
        } catch (_: Exception) {
            false
        }
        applySecureFlag(lockEnabledAtStart)
        currentIntentState.value = intent
        enableEdgeToEdge()
        val skipHandoff = savedInstanceState != null || com.finance.splitup.ui.components.LaunchHandoffTarget.handoffShown
        com.finance.splitup.ui.components.LaunchHandoffTarget.skipHandoff = skipHandoff
        if (skipHandoff) com.finance.splitup.ui.components.LaunchHandoffTarget.handoffShown = true
        com.finance.splitup.ui.components.LaunchHandoffTarget.splashDismissed = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Remove the system splash as soon as the app's first frame is ready.
            // The Compose overlay behind it draws the same mark at the same
            // position, so the swap is invisible and the hand-off starts at once.
            splashScreen.setOnExitAnimationListener { provider ->
                provider.remove()
                com.finance.splitup.ui.components.LaunchHandoffTarget.splashDismissed = true
            }
        }
        var contentLaidOut = false
        window.decorView.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (!contentLaidOut) return false
                window.decorView.viewTreeObserver.removeOnPreDrawListener(this)
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                    com.finance.splitup.ui.components.LaunchHandoffTarget.splashDismissed = true
                }
                return true
            }
        })
        setContent {
            Box(modifier = Modifier.fillMaxSize().onGloballyPositioned { contentLaidOut = true }) {
            val viewModel: FinanceViewModel = viewModel()
            val authViewModel: com.finance.splitup.viewmodel.AuthViewModel = viewModel()
            val authState by authViewModel.authState.collectAsState()
            val context = LocalContext.current
            // Screenshot/Recents protection follows the optional app lock.
            LaunchedEffect(viewModel.isBiometricLockEnabled) {
                applySecureFlag(viewModel.isBiometricLockEnabled)
            }
            val prefs = remember { com.finance.splitup.data.EncryptedPrefs.getPreferences(context, "splitup_prefs") }
            // Gap #21: a merge that had to choose between two edits says so.
            LaunchedEffect(Unit) {
                com.finance.splitup.data.CloudSyncManager.mergeNotices.collect { message ->
                    UiMessage.showLong(message)
                }
            }
            val currentUserId = when (val state = authState) {
                is com.finance.splitup.viewmodel.AuthState.Authenticated -> state.user.uid
                is com.finance.splitup.viewmodel.AuthState.EmailVerificationPending -> state.user.email ?: "pending"
                is com.finance.splitup.viewmodel.AuthState.LocalDemo -> "local_demo"
                else -> "guest"
            }
            var hasCompletedOnboarding by remember(currentUserId) {
                mutableStateOf(prefs.getBoolean("has_completed_onboarding_$currentUserId", false))
            }
            var isCheckingCloudOnboarding by remember(currentUserId) {
                mutableStateOf(currentUserId != "guest" && currentUserId != "local_demo" && !hasCompletedOnboarding)
            }

            LaunchedEffect(currentUserId) {
                if (currentUserId != "guest" && currentUserId != "local_demo" && !hasCompletedOnboarding) {
                    isCheckingCloudOnboarding = true
                    // Retry: right after a manual sign-in on a fresh install the
                    // first Firestore read can race token acquisition (a pm clear
                    // wipes the cached credential too), and silently swallowing
                    // that failure used to dump EXISTING users into the
                    // destructive onboarding flow. Exponential backoff up to ~22s
                    // covers even cold Play-Services token fetches; a SUCCESSFUL
                    // read with exists=false is definitive (real new account) and
                    // stops retrying immediately.
                    //
                    // M4: ANY existing users/{uid} doc means already onboarded (legacy
                    // docs may lack the flags; OnboardingGate writes them back best-effort).
                    // A failed read is NOT proof of a new account.
                    var checkDone = false
                    var existingUser = false
                    for (attempt in 0 until 5) {
                        try {
                            com.finance.splitup.data.AppLog.d("MainActivity", "Onboarding check attempt ${attempt + 1} uid=$currentUserId")
                            existingUser = com.finance.splitup.data.OnboardingGate.checkExistingUser(currentUserId)
                            com.finance.splitup.data.AppLog.d("MainActivity", "Onboarding check exists=$existingUser")
                            checkDone = true
                            break
                        } catch (e: Exception) {
                            com.finance.splitup.data.AppLog.w("MainActivity", "Onboarding check attempt ${attempt + 1} failed", e)
                            kotlinx.coroutines.delay(1500L * (1 shl attempt))
                        }
                    }
                    if (existingUser) {
                        prefs.edit()
                            .putBoolean("has_completed_onboarding_$currentUserId", true)
                            .putBoolean("has_completed_onboarding", true)
                            .apply()
                        hasCompletedOnboarding = true
                    }
                    // Guest-to-account transfer: the new account has no cloud doc yet, but the
                    // local DB already holds the guest's data — skip re-onboarding.
                    if (checkDone && !hasCompletedOnboarding) {
                        val transferredGuestData = try {
                            viewModel.hasLocalData()
                        } catch (_: Exception) {
                            false
                        }
                        if (transferredGuestData) {
                            prefs.edit()
                                .putBoolean("has_completed_onboarding_$currentUserId", true)
                                .putBoolean("has_completed_onboarding", true)
                                .apply()
                            hasCompletedOnboarding = true
                        }
                    }
                    com.finance.splitup.data.AppLog.d("MainActivity", "Onboarding check finished checkDone=$checkDone existingUser=$existingUser hasCompletedOnboarding=$hasCompletedOnboarding")
                    isCheckingCloudOnboarding = false

                    // M4: offline / failed read must not force an existing user through
                    // onboarding. Let the app run without persisting the skip, and keep
                    // re-checking in the background: if the account turns out to be a
                    // real new one (exists=false), onboarding appears once reachable.
                    if (!checkDone && !prefs.getBoolean("has_completed_onboarding_$currentUserId", false)) {
                        hasCompletedOnboarding = true
                        while (true) {
                            kotlinx.coroutines.delay(30_000L)
                            if (prefs.getBoolean("has_completed_onboarding_$currentUserId", false)) break
                            val exists = try {
                                com.finance.splitup.data.OnboardingGate.checkExistingUser(currentUserId)
                            } catch (_: Exception) {
                                null
                            }
                            if (exists == true) {
                                prefs.edit()
                                    .putBoolean("has_completed_onboarding_$currentUserId", true)
                                    .putBoolean("has_completed_onboarding", true)
                                    .apply()
                                hasCompletedOnboarding = true
                                break
                            }
                            if (exists == false) {
                                val hasLocal = try {
                                    viewModel.hasLocalData()
                                } catch (_: Exception) {
                                    false
                                }
                                if (hasLocal) {
                                    prefs.edit()
                                        .putBoolean("has_completed_onboarding_$currentUserId", true)
                                        .putBoolean("has_completed_onboarding", true)
                                        .apply()
                                    hasCompletedOnboarding = true
                                } else {
                                    hasCompletedOnboarding = false
                                }
                                break
                            }
                        }
                    }
                } else {
                    isCheckingCloudOnboarding = false
                }
            }

            var hadAuthenticatedSession by remember { mutableStateOf(false) }
            // Track the previous auth state so a guest (LocalDemo) who signs up / signs in
            // can have their local data transferred instead of wiped by the uid-change
            // guard inside CloudSyncManager.
            var previousAuthState by remember { mutableStateOf<com.finance.splitup.viewmodel.AuthState?>(null) }
            // Gap #7: obey a sign-out marker set on another phone.
            LaunchedEffect(authState) {
                val previous = previousAuthState
                if (previous is com.finance.splitup.viewmodel.AuthState.LocalDemo &&
                    authState !is com.finance.splitup.viewmodel.AuthState.LocalDemo
                ) {
                    try {
                        com.finance.splitup.data.SyncPrefs.setGuestTransferPending(
                            com.finance.splitup.data.SyncPrefs.get(context), true
                        )
                    } catch (_: Exception) {}
                }
                previousAuthState = authState
                when (authState) {
                    is com.finance.splitup.viewmodel.AuthState.Authenticated -> {
                        hadAuthenticatedSession = true
                        // Keep Firestore work off the first frames: start it
                        // after the launch reveal and hand-off are done.
                        launch {
                            // M11: the launch hand-off only exists inside SplitUpApp.
                            // When the onboarding check or onboarding form is shown
                            // instead, skip it and release every awaitLaunchReady()
                            // waiter so startup work is not parked behind those screens.
                            if (isCheckingCloudOnboarding || !hasCompletedOnboarding) {
                                com.finance.splitup.ui.components.LaunchHandoffTarget.handoffShown = true
                            } else {
                                com.finance.splitup.ui.components.awaitLaunchReady()
                            }
                            // A sign-in can happen mid-session (guest → account, or
                            // after sign-out) where SplitUpApp was already composed
                            // and its launch effect will not run again. Start the
                            // new account's sync/listeners here so cloud data loads.
                            viewModel.startDeferredLaunchWork()
                            viewModel.checkRemoteSignOutOnce()
                            com.finance.splitup.data.SplitUpMessagingService.uploadTokenToFirestore()
                        }
                    }
                    is com.finance.splitup.viewmodel.AuthState.Unauthenticated -> {
                        // M11: AuthScreen is an early-return screen; do not replay the
                        // launch animation over the dashboard if the user signs in later.
                        com.finance.splitup.ui.components.LaunchHandoffTarget.handoffShown = true
                        // Only wipe local data for a real sign-out (an authenticated session that
                        // ended in this process). At cold start with no Firebase user this must NOT
                        // run, otherwise a returning guest's local data is destroyed on every app
                        // update before the guest session is restored.
                        if (hadAuthenticatedSession) {
                            viewModel.clearLocalDataOnSignOut()
                        }
                    }
                    is com.finance.splitup.viewmodel.AuthState.EmailVerificationPending -> {
                        com.finance.splitup.ui.components.LaunchHandoffTarget.handoffShown = true
                    }
                    else -> {
                        com.finance.splitup.ui.components.LaunchHandoffTarget.handoffShown = true
                    }
                }
            }

            SplitUpTheme(themeMode = viewModel.themeMode) {
                when (val state = authState) {
                    is com.finance.splitup.viewmodel.AuthState.LocalDemo,
                    is com.finance.splitup.viewmodel.AuthState.Authenticated -> {
                        if (isCheckingCloudOnboarding) {
                            Surface(
                                modifier = Modifier.fillMaxSize(),
                                color = MaterialTheme.colorScheme.background
                            ) {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator()
                                }
                            }
                        } else if (!hasCompletedOnboarding) {
                            OnboardingSetupScreen(
                                viewModel = viewModel,
                                onSetupComplete = {
                                    prefs.edit().putBoolean("has_completed_onboarding_$currentUserId", true).apply()
                                    hasCompletedOnboarding = true
                                }
                            )
                        } else {
                            SplitUpApp(viewModel = viewModel, authViewModel = authViewModel, currentIntent = currentIntentState.value)
                        }
                    }
                    is com.finance.splitup.viewmodel.AuthState.EmailVerificationPending -> {
                        EmailVerificationScreen(
                            authViewModel = authViewModel,
                            userEmail = state.user.email ?: "",
                            onResend = { authViewModel.resendEmailVerification() },
                            onCheckStatus = { authViewModel.checkEmailVerificationStatus() },
                            onSignOut = {
                                authViewModel.signOut {
                                    viewModel.clearLocalDataOnSignOut()
                                }
                            },
                            message = authViewModel.verificationMessage,
                            isResending = authViewModel.isResendingEmail
                        )
                    }
                    else -> {
                        AuthScreen(authViewModel = authViewModel, onLoginSuccess = {})
                    }
                }
            }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        currentIntentState.value = intent
    }
}

@Composable
fun SplitUpApp(
    viewModel: FinanceViewModel = viewModel(),
    authViewModel: com.finance.splitup.viewmodel.AuthViewModel = viewModel(),
    currentIntent: android.content.Intent? = null
) {
    // R22: never restore the unlocked flag across process death.
    var isAppUnlocked by remember {
        mutableStateOf(com.finance.splitup.data.AppLockPolicy.unlockedAfterFreshProcess(viewModel.isBiometricLockEnabled))
    }
    val backStack = rememberNavBackStack(DashboardRoute)
    val currentRoute = backStack.lastOrNull()
    // Finding #50: Security settings needs to know a guest never signed in.
    val authState by authViewModel.authState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    var launchHandoffDone by rememberSaveable { mutableStateOf(false) }
    val inviteSignInFirst = androidx.compose.ui.res.stringResource(com.finance.splitup.R.string.invite_sign_in_first)
    val inviteExpiredText = androidx.compose.ui.res.stringResource(com.finance.splitup.R.string.invite_preview_expired)
    // The error dialog has its own title: a dead link is not a preview, and
    // "Join ?" (an empty group name) told the reader nothing.
    val inviteTitleText = androidx.compose.ui.res.stringResource(com.finance.splitup.R.string.invite_expired_title)
    val inviteOkText = androidx.compose.ui.res.stringResource(com.finance.splitup.R.string.invite_preview_ok)
    val inviteOpenBlocked = androidx.compose.ui.res.stringResource(com.finance.splitup.R.string.invite_open_blocked)
    val inviteConnectionText = androidx.compose.ui.res.stringResource(com.finance.splitup.R.string.invite_needs_connection)

            // Invite links: the preview opens only for a signed-in person. A
            // signed-out person is asked to sign in first, and the invite is
            // opened again as soon as the account is ready.
            var pendingInvite by remember { mutableStateOf<Pair<String, String>?>(null) }
            var invitePreview by remember { mutableStateOf<com.finance.splitup.data.InvitePreview?>(null) }
            var inviteToken by remember { mutableStateOf<String?>(null) }
            var inviteFailed by remember { mutableStateOf(false) }
            // L2: a friend link never adds anyone silently; it asks first.
            var pendingFriendLink by remember { mutableStateOf<Pair<String, String>?>(null) }

            LaunchedEffect(authState, pendingInvite) {
                val pending = pendingInvite ?: return@LaunchedEffect
                if (authState is com.finance.splitup.viewmodel.AuthState.Authenticated) {
                    pendingInvite = null
                    viewModel.openInvite(pending.first, pending.second) { result ->
                        val preview = result.preview
                        if (preview != null) {
                            invitePreview = preview
                            inviteToken = pending.second
                        } else if (result.failure == com.finance.splitup.data.InviteFailure.Permission) {
                            com.finance.splitup.data.UiMessage.showLong(inviteOpenBlocked)
                        } else if (result.failure == com.finance.splitup.data.InviteFailure.Network) {
                            com.finance.splitup.data.UiMessage.showLong(inviteConnectionText)
                        } else {
                            inviteFailed = true
                        }
                    }
                }
            }

            invitePreview?.let { preview ->
                com.finance.splitup.ui.components.InvitePreviewDialog(
                    preview = preview,
                    onJoin = {
                        val token = inviteToken
                        invitePreview = null
                        if (token != null) {
                            viewModel.requestToJoin(preview, token) { _, message ->
                                com.finance.splitup.data.UiMessage.showLong(message)
                            }
                        }
                    },
                    onDismiss = { invitePreview = null }
                )
            }

            if (inviteFailed) {
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = { inviteFailed = false },
                    title = { androidx.compose.material3.Text(inviteTitleText) },
                    text = { androidx.compose.material3.Text(inviteExpiredText) },
                    confirmButton = {
                        androidx.compose.material3.TextButton(onClick = { inviteFailed = false }) {
                            androidx.compose.material3.Text(inviteOkText)
                        }
                    }
                )
            }

            // L2: confirm a friend deep link before anything is stored.
            pendingFriendLink?.let { (name, email) ->
                val friendLinkTitle = androidx.compose.ui.res.stringResource(com.finance.splitup.R.string.friend_link_title)
                val friendLinkBody = androidx.compose.ui.res.stringResource(
                    com.finance.splitup.R.string.friend_link_body, name, email
                )
                val friendLinkAdd = androidx.compose.ui.res.stringResource(com.finance.splitup.R.string.friend_link_add)
                val friendLinkCancel = androidx.compose.ui.res.stringResource(com.finance.splitup.R.string.friend_link_cancel)
                val friendLinkAdded = androidx.compose.ui.res.stringResource(com.finance.splitup.R.string.friend_link_added, name)
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = { pendingFriendLink = null },
                    title = { androidx.compose.material3.Text(friendLinkTitle) },
                    text = { androidx.compose.material3.Text(friendLinkBody) },
                    confirmButton = {
                        androidx.compose.material3.TextButton(onClick = {
                            pendingFriendLink = null
                            viewModel.addRecentFriend(name, email)
                            backStack.add(FindFriendsRoute)
                            com.finance.splitup.data.UiMessage.show(friendLinkAdded)
                        }) {
                            androidx.compose.material3.Text(friendLinkAdd)
                        }
                    },
                    dismissButton = {
                        androidx.compose.material3.TextButton(onClick = { pendingFriendLink = null }) {
                            androidx.compose.material3.Text(friendLinkCancel)
                        }
                    }
                )
            }

    LaunchedEffect(Unit) {
        // Keep WorkManager, OneSignal and Firestore listeners off the first frames.
        com.finance.splitup.ui.components.awaitLaunchReady()
        // M11: never run startup work behind the lock screen. Wait until unlocked.
        if (viewModel.isBiometricLockEnabled && !isAppUnlocked) {
            androidx.compose.runtime.snapshotFlow { viewModel.isBiometricLockEnabled && !isAppUnlocked }
                .first { locked -> !locked }
        }
        viewModel.startDeferredLaunchWork()
        val constraints = androidx.work.Constraints.Builder()
            .setRequiredNetworkType(androidx.work.NetworkType.NOT_REQUIRED)
            .build()
        val recurringWork = androidx.work.PeriodicWorkRequestBuilder<com.finance.splitup.data.RecurringExpenseWorker>(1, java.util.concurrent.TimeUnit.DAYS)
            .setConstraints(constraints)
            .build()
        androidx.work.WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "SplitUpRecurringExpenseWork",
            androidx.work.ExistingPeriodicWorkPolicy.KEEP,
            recurringWork
        )

        // Catch-up check when the app opens: if the daily job was skipped by an
        // aggressive OEM task killer (MIUI), the user still gets today's
        // due-date reminders. Reminders are deduped per item per day in prefs.
        val startupRecurringCheck = androidx.work.OneTimeWorkRequestBuilder<com.finance.splitup.data.RecurringExpenseWorker>()
            .setConstraints(constraints)
            .build()
        androidx.work.WorkManager.getInstance(context).enqueueUniqueWork(
            "SplitUpRecurringExpenseStartupCheck",
            androidx.work.ExistingWorkPolicy.KEEP,
            startupRecurringCheck
        )

        val syncConstraints = androidx.work.Constraints.Builder()
            .setRequiredNetworkType(androidx.work.NetworkType.CONNECTED)
            .build()
        val syncWork = androidx.work.PeriodicWorkRequestBuilder<com.finance.splitup.data.CloudSyncWorker>(15, java.util.concurrent.TimeUnit.MINUTES)
            .setConstraints(syncConstraints)
            .setBackoffCriteria(androidx.work.BackoffPolicy.EXPONENTIAL, 30, java.util.concurrent.TimeUnit.SECONDS)
            .build()
        androidx.work.WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "SplitUpCloudSyncWork",
            androidx.work.ExistingPeriodicWorkPolicy.KEEP,
            syncWork
        )

        com.finance.splitup.data.CloudSyncManager.startListeningForIncomingNotifications(context)

        // The payment detector may have stored detections while the process was
        // dead; a persistent ViewModel instance needs a refresh to see them.
        viewModel.refreshPendingPayments()

        val currentUser = try { com.google.firebase.auth.FirebaseAuth.getInstance().currentUser } catch (_: Exception) { null }
        if (currentUser != null) {
            try {
                com.onesignal.OneSignal.login(currentUser.uid)
                currentUser.email?.let { email ->
                    if (email.isNotBlank()) {
                        com.onesignal.OneSignal.User.addEmail(email)
                    }
                }
            } catch (e: Exception) {
                com.finance.splitup.data.AppLog.e("MainActivity", "Failed initializing OneSignal user identity", e)
            }
        }
    }

    // M11: a deep link (including addRecentFriend) must not run behind the lock
    // overlay. The intent is left untouched while locked; unlocking flips
    // isAppUnlocked and restarts this effect, which then handles it.
    LaunchedEffect(currentIntent, isAppUnlocked) {
        if (viewModel.isBiometricLockEnabled && !isAppUnlocked) return@LaunchedEffect
        val activity = context as? FragmentActivity
        val intent = currentIntent ?: activity?.intent ?: return@LaunchedEffect
        val data = intent.data
        // Read these before the deep-link block clears the intent extras.
        val targetScreen = intent.getStringExtra("extra_target_screen")
        val targetGroupId = intent.getStringExtra("extra_group_id")
        val targetCategory = intent.getStringExtra("extra_category")

        if (data != null && (data.scheme == "splitup" || ((data.scheme == "https" || data.scheme == "http") && (data.host == "splitupfin.vercel.app" || data.host == "splitup.finance" || data.host == "splitup.app")))) {
            val path = data.path ?: ""
            // Profile links (/user?id=<token>&email=...) are NOT group links:
            // the query param "id" there is a user token, and treating it as a
            // group id fired a bogus "group does not exist" toast and pushed a
            // nonexistent GroupDetail route.
            val isUserProfilePath = path.startsWith("/user")
            val groupId = if (isUserProfilePath) {
                null
            } else {
                data.getQueryParameter("id")
                    ?: data.getQueryParameter("groupId")
                    ?: if (path.startsWith("/group") || path.startsWith("/invite") || path.startsWith("/join")) data.lastPathSegment else null
            }
            val userEmail = data.getQueryParameter("email")
            val userName = data.getQueryParameter("name") ?: userEmail?.substringBefore("@") ?: ""
            // Consume the deep link immediately: on activity recreation
            // (rotation, process restore) LaunchedEffect re-runs with the same
            // intent and would otherwise re-join and re-notify.
            intent.data = null
            intent.replaceExtras(android.os.Bundle())

            val token = data.getQueryParameter("token")
            if (!groupId.isNullOrBlank() && !token.isNullOrBlank()) {
                // The token is the invite. A signed-out person must sign in or
                // sign up first; the pending invite opens after that.
                if (authState is com.finance.splitup.viewmodel.AuthState.Authenticated) {
                    viewModel.openInvite(groupId, token) { result ->
                        val preview = result.preview
                        if (preview != null) {
                            invitePreview = preview
                            inviteToken = token
                        } else if (result.failure == com.finance.splitup.data.InviteFailure.Permission) {
                            com.finance.splitup.data.UiMessage.showLong(inviteOpenBlocked)
                        } else if (result.failure == com.finance.splitup.data.InviteFailure.Network) {
                            com.finance.splitup.data.UiMessage.showLong(inviteConnectionText)
                        } else {
                            inviteFailed = true
                        }
                    }
                } else {
                    pendingInvite = groupId to token
                    com.finance.splitup.data.UiMessage.showLong(inviteSignInFirst)
                }
                return@LaunchedEffect
            }

            if (!groupId.isNullOrBlank() && groupId != "invite" && groupId != "group" && groupId != "user" && groupId != "join") {
                viewModel.joinGroupViaInvite(
                    groupId = groupId,
                    onJoined = {
                        backStack.add(GroupDetailRoute(groupId))
                    },
                    onError = { message ->
                        // Surface the real cause (e.g. "Sign in first") instead of
                        // letting the generic "group no longer exists" screen mask it.
                        com.finance.splitup.data.UiMessage.showLong(message)
                        backStack.add(GroupDetailRoute(groupId))
                    }
                )
                return@LaunchedEffect
            } else if (!userEmail.isNullOrBlank()) {
                // L2: any app can launch splitup://user?email=…&name=…, so this
                // link is untrusted input: only a signed-in account may use it,
                // the email must look like a real address, and the user confirms
                // it in a dialog before it is added.
                if (authState is com.finance.splitup.viewmodel.AuthState.Authenticated &&
                    com.finance.splitup.data.LinkValidation.isValidFriendEmail(userEmail)
                ) {
                    val cleanEmail = userEmail.trim()
                    val cleanName = com.finance.splitup.data.LinkValidation.friendDisplayName(userName, cleanEmail)
                    pendingFriendLink = cleanName to cleanEmail
                }
                return@LaunchedEffect
            }
        }

        if (intent.getBooleanExtra(com.finance.splitup.data.PaymentNotificationListenerService.EXTRA_REVIEW_DETECTED_TRANSACTION, false)) {
            val amount = intent.getDoubleExtra(com.finance.splitup.data.PaymentNotificationListenerService.EXTRA_DETECTED_AMOUNT, 0.0)
            val title = intent.getStringExtra(com.finance.splitup.data.PaymentNotificationListenerService.EXTRA_DETECTED_TITLE)
            val isIncome = intent.getBooleanExtra(com.finance.splitup.data.PaymentNotificationListenerService.EXTRA_DETECTED_IS_INCOME, false)
            val category = intent.getStringExtra(com.finance.splitup.data.PaymentNotificationListenerService.EXTRA_DETECTED_CATEGORY)
            val currency = intent.getStringExtra(com.finance.splitup.data.PaymentNotificationListenerService.EXTRA_DETECTED_CURRENCY)

            intent.removeExtra(com.finance.splitup.data.PaymentNotificationListenerService.EXTRA_REVIEW_DETECTED_TRANSACTION)

            backStack.add(
                AddExpenseRoute(
                    initialAmount = if (amount > 0) amount else null,
                    initialTitle = title,
                    initialCategory = category,
                    initialIsIncome = isIncome,
                    initialCurrency = currency
                )
            )
            return@LaunchedEffect
        }

        if (!targetScreen.isNullOrBlank()) {
            intent.removeExtra("extra_target_screen")
            when (targetScreen) {
                "group_detail" -> {
                    val gId = targetGroupId
                    if (!gId.isNullOrBlank()) {
                        backStack.add(GroupDetailRoute(gId))
                    } else {
                        backStack.clear()
                        backStack.add(DashboardRoute)
                        backStack.add(GroupsRoute)
                    }
                }
                "groups" -> {
                    backStack.clear()
                    backStack.add(DashboardRoute)
                    backStack.add(GroupsRoute)
                }
                "personal_expenses" -> {
                    val cat = targetCategory
                    backStack.clear()
                    backStack.add(DashboardRoute)
                    backStack.add(PersonalExpensesRoute(initialCategory = cat))
                }
                "settings" -> {
                    backStack.clear()
                    backStack.add(DashboardRoute)
                    backStack.add(SettingsRoute)
                }
                "edit_profile" -> {
                    backStack.clear()
                    backStack.add(DashboardRoute)
                    backStack.add(SettingsRoute)
                    backStack.add(EditProfileRoute)
                }
                "find_friends" -> {
                    backStack.clear()
                    backStack.add(DashboardRoute)
                    backStack.add(GroupsRoute)
                    backStack.add(FindFriendsRoute)
                }
                "dashboard" -> {
                    backStack.clear()
                    backStack.add(DashboardRoute)
                }
                "payment_review" -> {
                    // Payment-detection notification tap (including the collapsed
                    // group summary, which carries no per-item extras).
                    backStack.add(PaymentReviewRoute)
                }
            }
        }
    }

    var lastBackgroundTimestamp by remember { mutableLongStateOf(0L) }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel.isBiometricLockEnabled, viewModel.biometricLockTimeoutMins) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP && viewModel.isBiometricLockEnabled) {
                val activity = context as? FragmentActivity
                if (activity?.isChangingConfigurations != true) {
                    // ALWAYS record when the app actually stopped, even when the
                    // stop was caused by an external action (payment portal). The
                    // ON_START elapsed check below measures against this stamp; if
                    // it stayed at a PREVIOUS backgrounding, returning from a
                    // 10-second PayPal trip could lock the app because an older
                    // backgrounding was already past the timeout.
                    lastBackgroundTimestamp = System.currentTimeMillis()
                    // Only the timeout==0 instant re-lock is waived for external
                    // actions — a quick portal roundtrip must not throw the lock
                    // screen in the user's face while they confirm a payment.
                    if (viewModel.biometricLockTimeoutMins == 0 && !MainActivity.isExternalActionInProgress) {
                        isAppUnlocked = false
                    }
                }
                MainActivity.isExternalActionInProgress = false
            } else if (event == androidx.lifecycle.Lifecycle.Event.ON_START && viewModel.isBiometricLockEnabled) {
                if (viewModel.biometricLockTimeoutMins > 0 && lastBackgroundTimestamp > 0L) {
                    val elapsedMins = (System.currentTimeMillis() - lastBackgroundTimestamp) / 60000L
                    if (elapsedMins >= viewModel.biometricLockTimeoutMins) {
                        isAppUnlocked = false
                    }
                }
            } else if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                // M5: re-check "Sign out other devices" whenever the app comes back
                // to the foreground, not only when the account first signed in.
                viewModel.checkRemoteSignOutNow()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // M5: also re-check periodically while the screen is visible, so an open
    // phone obeys a remote sign-out without needing a background/foreground trip.
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L)
            if (lifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
                viewModel.checkRemoteSignOutNow()
            }
        }
    }

    if (viewModel.isBiometricLockEnabled && !isAppUnlocked) {
        // M11: the lock screen is an early-return screen; skip the launch hand-off
        // and release awaitLaunchReady() waiters (while startup work itself waits
        // for isAppUnlocked above).
        LaunchedEffect(Unit) {
            com.finance.splitup.ui.components.LaunchHandoffTarget.handoffShown = true
        }
        BiometricLockOverlay(onUnlocked = { isAppUnlocked = true })
        return
    }

    // Standard sequential back handling for nested routes
    BackHandler(enabled = currentRoute !is DashboardRoute) {
        if (backStack.size > 1) {
            backStack.removeAt(backStack.size - 1)
        } else {
            backStack.clear()
            backStack.add(DashboardRoute)
        }
    }

    // Observe budget warnings & snackbar messages
    val warningMessage = viewModel.budgetWarningMessage
    LaunchedEffect(warningMessage) {
        warningMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBudgetWarning()
        }
    }

    // Render app-wide UiMessage broadcasts (replacing Toasts) as snackbars.
    LaunchedEffect(Unit) {
        com.finance.splitup.data.UiMessage.messages.collect { msg ->
            snackbarHostState.showSnackbar(msg, duration = androidx.compose.material3.SnackbarDuration.Short)
        }
    }

    val isTopLevelRoute = currentRoute is DashboardRoute ||
            currentRoute is PersonalExpensesRoute ||
            currentRoute is GroupsRoute ||
            currentRoute is SettingsRoute

    val navItemColors = NavigationSuiteDefaults.itemColors(
        navigationBarItemColors = NavigationBarItemDefaults.colors(
            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
            selectedIconColor = MaterialTheme.colorScheme.primary,
            selectedTextColor = MaterialTheme.colorScheme.primary,
            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
        ),
        navigationRailItemColors = NavigationRailItemDefaults.colors(
            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
            selectedIconColor = MaterialTheme.colorScheme.primary,
            selectedTextColor = MaterialTheme.colorScheme.primary,
            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
        )
    )

    val navLayoutType = if (isTopLevelRoute) {
        NavigationSuiteScaffoldDefaults.calculateFromAdaptiveInfo(currentWindowAdaptiveInfo())
    } else {
        NavigationSuiteType.None
    }

    var showDemoTour by remember { mutableStateOf(false) }
    var currentTourStep by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        val prefs = com.finance.splitup.data.EncryptedPrefs.getPreferences(context, "splitup_prefs")
        val seenTour = prefs.getBoolean("has_seen_demo_tour", false)
        val savedStep = prefs.getInt("demo_tour_step", 0)
        if (!seenTour) {
            currentTourStep = savedStep
            showDemoTour = true
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        NavigationSuiteScaffold(
        layoutType = navLayoutType,
        navigationSuiteItems = {
            if (isTopLevelRoute) {
                item(
                    icon = { Icon(Icons.Rounded.Home, contentDescription = stringResource(R.string.nav_dashboard)) },
                    label = { NavLabel(stringResource(R.string.nav_dashboard)) },
                    selected = currentRoute is DashboardRoute,
                    onClick = {
                        if (currentRoute !is DashboardRoute) {
                            backStack.clear()
                            backStack.add(DashboardRoute)
                        }
                    },
                    colors = navItemColors
                )
                item(
                    icon = { Icon(Icons.Rounded.Person, contentDescription = stringResource(R.string.nav_personal)) },
                    label = { NavLabel(stringResource(R.string.nav_personal)) },
                    selected = currentRoute is PersonalExpensesRoute,
                    onClick = {
                        if (currentRoute !is PersonalExpensesRoute) {
                            backStack.clear()
                            backStack.add(PersonalExpensesRoute(initialCategory = null))
                        }
                    },
                    colors = navItemColors
                )
                item(
                    icon = { Icon(Icons.Rounded.Groups, contentDescription = stringResource(R.string.nav_groups)) },
                    label = { NavLabel(stringResource(R.string.nav_groups)) },
                    selected = currentRoute is GroupsRoute,
                    onClick = {
                        if (currentRoute !is GroupsRoute) {
                            backStack.clear()
                            backStack.add(GroupsRoute)
                        }
                    },
                    colors = navItemColors
                )
                item(
                    icon = { Icon(Icons.Rounded.Settings, contentDescription = stringResource(R.string.nav_settings)) },
                    label = { NavLabel(stringResource(R.string.nav_settings)) },
                    selected = currentRoute is SettingsRoute,
                    onClick = {
                        if (currentRoute !is SettingsRoute) {
                            backStack.clear()
                            backStack.add(SettingsRoute)
                        }
                    },
                    colors = navItemColors
                )
            }
        },
        navigationSuiteColors = NavigationSuiteDefaults.colors(
            navigationBarContainerColor = MaterialTheme.colorScheme.surface,
            navigationRailContainerColor = MaterialTheme.colorScheme.surface
        ),
        modifier = Modifier.fillMaxSize()
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(snackbarHostState) }
        ) { innerPadding ->
        NavDisplay(
            backStack = backStack,
            modifier = Modifier.padding(innerPadding),
            transitionSpec = {
                val isNavigatingToNotifications = targetState.key == NotificationsRoute || targetState.key is NotificationsRoute
                if (isNavigatingToNotifications) {
                    slideInVertically(
                        initialOffsetY = { fullHeight -> fullHeight },
                        animationSpec = tween(350)
                    ) + fadeIn(animationSpec = tween(300)) togetherWith
                    slideOutVertically(
                        targetOffsetY = { fullHeight -> -fullHeight / 4 },
                        animationSpec = tween(350)
                    ) + fadeOut(animationSpec = tween(300))
                } else if (isTopLevelTabTransition(initialState.key, targetState.key)) {
                    // Bottom-nav tab switches should feel like tabs (fade-through),
                    // not like drilling into a detail page.
                    fadeIn(animationSpec = tween(220, delayMillis = 70)) + scaleIn(
                        initialScale = 0.94f,
                        animationSpec = tween(220, delayMillis = 70)
                    ) togetherWith fadeOut(animationSpec = tween(90))
                } else {
                    slideInHorizontally(
                        initialOffsetX = { fullWidth -> fullWidth },
                        animationSpec = tween(300)
                    ) + fadeIn(animationSpec = tween(300)) togetherWith
                    slideOutHorizontally(
                        targetOffsetX = { fullWidth -> -fullWidth / 3 },
                        animationSpec = tween(300)
                    ) + fadeOut(animationSpec = tween(300))
                }
            },
            popTransitionSpec = {
                val isPoppingFromNotifications = initialState.key == NotificationsRoute || initialState.key is NotificationsRoute
                if (isPoppingFromNotifications) {
                    slideInVertically(
                        initialOffsetY = { fullHeight -> -fullHeight / 4 },
                        animationSpec = tween(350)
                    ) + fadeIn(animationSpec = tween(300)) togetherWith
                    slideOutVertically(
                        targetOffsetY = { fullHeight -> fullHeight },
                        animationSpec = tween(350)
                    ) + fadeOut(animationSpec = tween(300))
                } else if (isTopLevelTabTransition(initialState.key, targetState.key)) {
                    fadeIn(animationSpec = tween(220, delayMillis = 70)) + scaleIn(
                        initialScale = 0.94f,
                        animationSpec = tween(220, delayMillis = 70)
                    ) togetherWith fadeOut(animationSpec = tween(90))
                } else {
                    slideInHorizontally(
                        initialOffsetX = { fullWidth -> -fullWidth / 3 },
                        animationSpec = tween(300)
                    ) + fadeIn(animationSpec = tween(300)) togetherWith
                    slideOutHorizontally(
                        targetOffsetX = { fullWidth -> fullWidth },
                        animationSpec = tween(300)
                    ) + fadeOut(animationSpec = tween(300))
                }
            },
            predictivePopTransitionSpec = {
                val isPoppingFromNotifications = initialState.key == NotificationsRoute || initialState.key is NotificationsRoute
                if (isPoppingFromNotifications) {
                    slideInVertically(
                        initialOffsetY = { fullHeight -> -fullHeight / 4 },
                        animationSpec = tween(350)
                    ) + fadeIn(animationSpec = tween(300)) togetherWith
                    slideOutVertically(
                        targetOffsetY = { fullHeight -> fullHeight },
                        animationSpec = tween(350)
                    ) + fadeOut(animationSpec = tween(300))
                } else if (isTopLevelTabTransition(initialState.key, targetState.key)) {
                    fadeIn(animationSpec = tween(220, delayMillis = 70)) + scaleIn(
                        initialScale = 0.94f,
                        animationSpec = tween(220, delayMillis = 70)
                    ) togetherWith fadeOut(animationSpec = tween(90))
                } else {
                    slideInHorizontally(
                        initialOffsetX = { fullWidth -> -fullWidth / 3 },
                        animationSpec = tween(300)
                    ) + fadeIn(animationSpec = tween(300)) togetherWith
                    slideOutHorizontally(
                        targetOffsetX = { fullWidth -> fullWidth },
                        animationSpec = tween(300)
                    ) + fadeOut(animationSpec = tween(300))
                }
            },
            entryProvider = { key ->
                when (key) {
                    is DashboardRoute -> NavEntry(key) {
                        DashboardScreen(
                            viewModel = viewModel,
                            onNavigateToAddExpense = { isIncome ->
                                backStack.add(AddExpenseRoute(initialIsIncome = isIncome))
                            },
                            onNavigateToEditExpense = { expId ->
                                backStack.add(AddExpenseRoute(expId))
                            },
                            onNavigateToPersonalExpenses = { cat ->
                                backStack.clear()
                                backStack.add(DashboardRoute)
                                backStack.add(PersonalExpensesRoute(initialCategory = cat))
                            },
                            onNavigateToGroups = {
                                backStack.clear()
                                backStack.add(DashboardRoute)
                                backStack.add(GroupsRoute)
                            },
                            onNavigateToGroupDetail = { gId, tab ->
                                backStack.add(GroupDetailRoute(gId, initialTab = tab))
                            },
                            onNavigateToCreateGroup = {
                                backStack.add(CreateGroupRoute)
                            },
                            onNavigateToGlobalSearch = {
                                backStack.add(GlobalSearchRoute)
                            },
                            onNavigateToAddGroupExpense = { gId ->
                                backStack.add(AddGroupExpenseRoute(gId))
                            },
                            onNavigateToScanner = {
                                viewModel.targetGroupIdForReceipt = null
                                backStack.add(ReceiptScannerRoute)
                            },
                            onNavigateToInsights = {
                                backStack.add(InsightsRoute)
                            },
                            onNavigateToSubscriptions = {
                                backStack.add(SubscriptionsRoute)
                            },
                            onNavigateToNotifications = {
                                backStack.add(NotificationsRoute)
                            },
                            onNavigateToPaymentReview = {
                                backStack.add(PaymentReviewRoute)
                            },
                            onNavigateToBudgets = {
                                backStack.add(BudgetRoute)
                            }
                        )
                    }
                    is PersonalExpensesRoute -> NavEntry(key) {
                        PersonalExpensesScreen(
                            viewModel = viewModel,
                            initialCategory = key.initialCategory,
                            onNavigateToAddExpense = { expId, isIncome ->
                                backStack.add(AddExpenseRoute(expenseId = expId, initialIsIncome = isIncome))
                            },
                            onNavigateToEditInvestment = { invId ->
                                if (invId == null) {
                                    backStack.add(AddExpenseRoute(initialCategory = "INVESTMENT"))
                                } else {
                                    backStack.add(AddExpenseRoute(investmentId = invId))
                                }
                            },
                            onNavigateToEditExpense = { expId ->
                                backStack.add(AddExpenseRoute(expId))
                            },
                            onNavigateToGlobalSearch = {
                                backStack.add(GlobalSearchRoute)
                            },
                            onNavigateToSubscriptions = {
                                backStack.add(SubscriptionsRoute)
                            },
                            onNavigateToGroups = {
                                backStack.clear()
                                backStack.add(DashboardRoute)
                                backStack.add(GroupsRoute)
                            }
                        )
                    }
                    is GroupsRoute -> NavEntry(key) {
                        GroupsScreen(
                            viewModel = viewModel,
                            onNavigateToGroupDetail = { groupId ->
                                backStack.add(GroupDetailRoute(groupId))
                            },
                            onNavigateToCreateGroup = {
                                backStack.add(CreateGroupRoute)
                            },
                            onNavigateToAddExpense = { groupId ->
                                backStack.add(AddGroupExpenseRoute(groupId))
                            },
                            onNavigateToGlobalSearch = {
                                backStack.add(GlobalSearchRoute)
                            },
                            onNavigateToFindFriends = {
                                backStack.add(FindFriendsRoute)
                            },
                            onNavigateToSettings = {
                                backStack.clear()
                                backStack.add(DashboardRoute)
                                backStack.add(SettingsRoute)
                            }
                        )
                    }
                    is GroupDetailRoute -> NavEntry(key) {
                        GroupDetailScreen(
                            groupId = key.groupId,
                            viewModel = viewModel,
                            initialTab = key.initialTab,
                            onBack = {
                                if (backStack.size > 1) {
                                    backStack.remove(key)
                                } else {
                                    backStack.clear()
                                    backStack.add(DashboardRoute)
                                }
                            },
                            onNavigateToAddExpense = { gId ->
                                backStack.add(AddGroupExpenseRoute(gId))
                            },
                            onNavigateToEditGroupExpense = { gId, expId ->
                                backStack.add(AddGroupExpenseRoute(gId, expId))
                            },
                            onNavigateToReceiptScan = { gId ->
                                viewModel.targetGroupIdForReceipt = gId
                                backStack.add(ReceiptScannerRoute)
                            }
                        )
                    }
                    is AddGroupExpenseRoute -> NavEntry(key) {
                        AddGroupExpenseScreen(
                            groupId = key.groupId,
                            expenseId = key.expenseId,
                            viewModel = viewModel,
                            onBack = {
                                if (backStack.size > 1) {
                                    backStack.remove(key)
                                } else {
                                    backStack.clear()
                                    backStack.add(DashboardRoute)
                                }
                            },
                            onNavigateToScanner = {
                                viewModel.targetGroupIdForReceipt = key.groupId
                                backStack.add(ReceiptScannerRoute)
                            }
                        )
                    }
                    is CreateGroupRoute -> NavEntry(key) {
                        CreateGroupScreen(
                            viewModel = viewModel,
                            onBack = {
                                if (backStack.size > 1) {
                                    backStack.remove(key)
                                } else {
                                    backStack.clear()
                                    backStack.add(DashboardRoute)
                                }
                            },
                            onGroupCreated = { groupId ->
                                backStack.remove(key)
                                backStack.add(GroupDetailRoute(groupId))
                            }
                        )
                    }
                    is FindFriendsRoute -> NavEntry(key) {
                        FindFriendsScreen(
                            viewModel = viewModel,
                            onSignIn = {
                                backStack.clear()
                                backStack.add(DashboardRoute)
                                authViewModel.exitGuestMode()
                            },
                            onBack = {
                                if (backStack.size > 1) {
                                    backStack.remove(key)
                                } else {
                                    backStack.clear()
                                    backStack.add(DashboardRoute)
                                }
                            }
                        )
                    }
                    is GlobalSearchRoute -> NavEntry(key) {
                        GlobalSearchScreen(
                            viewModel = viewModel,
                            onBack = {
                                if (backStack.size > 1) {
                                    backStack.remove(key)
                                } else {
                                    backStack.clear()
                                    backStack.add(DashboardRoute)
                                }
                            },
                            onNavigateToEditExpense = { expId ->
                                backStack.add(AddExpenseRoute(expId))
                            },
                            onNavigateToGroupDetail = { gId ->
                                backStack.add(GroupDetailRoute(gId))
                            }
                        )
                    }
                    is ReceiptScannerRoute -> NavEntry(key) {
                        ReceiptScannerScreen(
                            viewModel = viewModel,
                            onBack = {
                                if (backStack.size > 1) {
                                    backStack.remove(key)
                                } else {
                                    backStack.clear()
                                    backStack.add(DashboardRoute)
                                }
                            },
                            onReceiptExtracted = {
                                backStack.add(ReceiptExtractionRoute)
                            }
                        )
                    }
                    is ReceiptExtractionRoute -> NavEntry(key) {
                        ReceiptExtractionScreen(
                            viewModel = viewModel,
                            onBack = {
                                if (backStack.size > 1) {
                                    backStack.remove(ReceiptExtractionRoute)
                                } else {
                                    backStack.clear()
                                    backStack.add(DashboardRoute)
                                }
                            },
                            onProceedToAllocate = {
                                backStack.add(ReceiptAllocationRoute)
                            }
                        )
                    }
                    is ReceiptAllocationRoute -> NavEntry(key) {
                        ReceiptAllocationScreen(
                            viewModel = viewModel,
                            onBack = {
                                if (backStack.size > 1) {
                                    backStack.remove(ReceiptAllocationRoute)
                                } else {
                                    backStack.clear()
                                    backStack.add(DashboardRoute)
                                }
                            },
                            onExpenseAdded = {
                                backStack.clear()
                                backStack.add(DashboardRoute)
                                backStack.add(GroupsRoute)
                            }
                        )
                    }
                    is SettingsRoute -> NavEntry(key) {
                        SettingsScreen(
                            viewModel = viewModel,
                            authViewModel = authViewModel,
                            onNavigateToEditProfile = { backStack.add(EditProfileRoute) },
                            onNavigateToSubscriptions = { backStack.add(SubscriptionsRoute) },
                            onNavigateToInsights = { backStack.add(InsightsRoute) },
                            onNavigateToAbout = { backStack.add(AboutRoute) },
                            onNavigateToSecurity = { backStack.add(SecuritySettingsRoute) },
                            onNavigateToDataManagement = { backStack.add(DataManagementRoute) },
                            onNavigateToBugReport = { backStack.add(BugReportRoute) },
                            onNavigateToDashboard = {
                                backStack.clear()
                                backStack.add(DashboardRoute)
                            },
                            onSignIn = {
                                backStack.clear()
                                backStack.add(DashboardRoute)
                                authViewModel.exitGuestMode()
                            }
                        )
                    }
                    is SecuritySettingsRoute -> NavEntry(key) {
                        SecuritySettingsScreen(
                            viewModel = viewModel,
                            isGuest = authState is com.finance.splitup.viewmodel.AuthState.LocalDemo,
                            onBack = {
                                if (backStack.size > 1) {
                                    backStack.remove(key)
                                } else {
                                    backStack.clear()
                                    backStack.add(DashboardRoute)
                                    backStack.add(SettingsRoute)
                                }
                            }
                        )
                    }
                    is DataManagementRoute -> NavEntry(key) {
                        DataManagementScreen(
                            viewModel = viewModel,
                            authViewModel = authViewModel,
                            onBack = {
                                if (backStack.size > 1) {
                                    backStack.remove(key)
                                } else {
                                    backStack.clear()
                                    backStack.add(DashboardRoute)
                                    backStack.add(SettingsRoute)
                                }
                            }
                        )
                    }
                    is AboutRoute -> NavEntry(key) {
                        AboutScreen(
                            onBack = {
                                if (backStack.size > 1) {
                                    backStack.remove(key)
                                } else {
                                    backStack.clear()
                                    backStack.add(DashboardRoute)
                                    backStack.add(SettingsRoute)
                                }
                            },
                            onStartDemoTour = {
                                val prefs = com.finance.splitup.data.EncryptedPrefs.getPreferences(context, "splitup_prefs")
                                prefs.edit().remove("has_seen_demo_tour").remove("demo_tour_step").apply()
                                currentTourStep = 0
                                showDemoTour = true
                                backStack.clear()
                                backStack.add(DashboardRoute)
                            }
                        )
                    }
                    is BugReportRoute -> NavEntry(key) {
                        BugReportScreen(
                            viewModel = viewModel,
                            onBack = {
                                if (backStack.size > 1) {
                                    backStack.remove(key)
                                } else {
                                    backStack.clear()
                                    backStack.add(DashboardRoute)
                                    backStack.add(SettingsRoute)
                                }
                            }
                        )
                    }
                    is SubscriptionsRoute -> NavEntry(key) {
                        SubscriptionsScreen(
                            viewModel = viewModel,
                            onBack = {
                                if (backStack.size > 1) {
                                    backStack.remove(key)
                                } else {
                                    backStack.clear()
                                    backStack.add(DashboardRoute)
                                    backStack.add(SettingsRoute)
                                }
                            }
                        )
                    }
                    is NotificationsRoute -> NavEntry(key) {
                        NotificationsScreen(
                            viewModel = viewModel,
                            onBack = {
                                if (backStack.size > 1) {
                                    backStack.remove(key)
                                } else {
                                    backStack.clear()
                                    backStack.add(DashboardRoute)
                                }
                            },
                            onNavigateToGroupDetail = { gId, tab ->
                                backStack.add(GroupDetailRoute(gId, initialTab = tab))
                            },
                            onNavigateToSubscriptions = {
                                backStack.add(SubscriptionsRoute)
                            },
                            onNavigateToInsights = {
                                backStack.add(InsightsRoute)
                            },
                            onNavigateToBudgets = {
                                backStack.add(BudgetRoute)
                            },
                            onNavigateToPersonalExpenses = { cat ->
                                backStack.add(PersonalExpensesRoute(initialCategory = cat))
                            }
                        )
                    }
                    is BudgetRoute -> NavEntry(key) {
                        BudgetScreen(
                            viewModel = viewModel,
                            onBack = {
                                if (backStack.size > 1) {
                                    backStack.remove(key)
                                } else {
                                    backStack.clear()
                                    backStack.add(DashboardRoute)
                                }
                            }
                        )
                    }
                    is InsightsRoute -> NavEntry(key) {
                        InsightsScreen(
                            viewModel = viewModel,
                            onBack = {
                                if (backStack.size > 1) {
                                    backStack.remove(key)
                                } else {
                                    backStack.clear()
                                    backStack.add(DashboardRoute)
                                    backStack.add(SettingsRoute)
                                }
                            }
                        )
                    }
                    is EditProfileRoute -> NavEntry(key) {
                        EditProfileScreen(
                            viewModel = viewModel,
                            authViewModel = authViewModel,
                            onBack = {
                                if (backStack.size > 1) {
                                    backStack.remove(key)
                                } else {
                                    backStack.clear()
                                    backStack.add(DashboardRoute)
                                    backStack.add(SettingsRoute)
                                }
                            }
                        )
                    }
                    is com.finance.splitup.ui.navigation.PaymentReviewRoute -> NavEntry(key) {
                        com.finance.splitup.ui.screens.PaymentReviewScreen(
                            viewModel = viewModel,
                            onBack = {
                                if (backStack.size > 1) {
                                    backStack.remove(key)
                                } else {
                                    backStack.clear()
                                    backStack.add(DashboardRoute)
                                }
                            },
                            onAddPayment = { payment ->
                                // Keep the detection in the inbox while the form is
                                // open — it is removed only after the expense is
                                // saved, so abandoning the form keeps it reviewable.
                                backStack.add(
                                    AddExpenseRoute(
                                        initialAmount = payment.amount,
                                        initialTitle = payment.title,
                                        initialCategory = payment.category,
                                        initialIsIncome = payment.isIncome,
                                        initialCurrency = payment.currency,
                                        pendingPaymentId = payment.id
                                    )
                                )
                            }
                        )
                    }
                    is AddExpenseRoute -> NavEntry(key) {
                        AddExpenseScreen(
                            expenseId = key.expenseId,
                            initialAmount = key.initialAmount,
                            initialTitle = key.initialTitle,
                            initialCategory = key.initialCategory,
                            initialIsIncome = key.initialIsIncome,
                            initialCurrency = key.initialCurrency,
                            pendingPaymentId = key.pendingPaymentId,
                            viewModel = viewModel,
                            onBack = {
                                if (backStack.size > 1) {
                                    backStack.remove(key)
                                } else {
                                    backStack.clear()
                                    backStack.add(DashboardRoute)
                                }
                            },
                            onNavigateToScanner = {
                                viewModel.targetGroupIdForReceipt = null
                                backStack.add(ReceiptScannerRoute)
                            }
                        )
                    }
                    else -> NavEntry(key) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(stringResource(R.string.nav_unknown_screen))
                        }
                    }
                }
            }
        )
      }
    }

    val onTourBack: () -> Unit = {
        val prefs = com.finance.splitup.data.EncryptedPrefs.getPreferences(context, "splitup_prefs")
        when (currentTourStep) {
            1 -> {
                currentTourStep = 0
                prefs.edit().putInt("demo_tour_step", 0).apply()
            }
            2 -> {
                currentTourStep = 1
                prefs.edit().putInt("demo_tour_step", 1).apply()
                backStack.clear()
                backStack.add(DashboardRoute)
            }
            3 -> {
                currentTourStep = 2
                prefs.edit().putInt("demo_tour_step", 2).apply()
                backStack.clear()
                backStack.add(DashboardRoute)
                backStack.add(PersonalExpensesRoute(null))
            }
            4 -> {
                currentTourStep = 3
                prefs.edit().putInt("demo_tour_step", 3).apply()
                backStack.clear()
                backStack.add(DashboardRoute)
                backStack.add(GroupsRoute)
            }
        }
    }

    val onTourSkip: () -> Unit = {
        val prefs = com.finance.splitup.data.EncryptedPrefs.getPreferences(context, "splitup_prefs")
        prefs.edit().putBoolean("has_seen_demo_tour", true).remove("demo_tour_step").apply()
        showDemoTour = false
        backStack.clear()
        backStack.add(DashboardRoute)
    }

    // The tour owns the system back button: on step 0 back dismisses the tour,
    // otherwise it rewinds one step instead of popping the nav stack out from
    // under the spotlight.
    BackHandler(enabled = showDemoTour) {
        if (currentTourStep > 0) onTourBack() else onTourSkip()
    }

    if (showDemoTour) {
        com.finance.splitup.ui.components.DemoTourOverlay(
            currentStep = currentTourStep,
            totalSteps = 5,
            onNext = {
                val prefs = com.finance.splitup.data.EncryptedPrefs.getPreferences(context, "splitup_prefs")
                when (currentTourStep) {
                    0 -> {
                        currentTourStep = 1
                        prefs.edit().putInt("demo_tour_step", 1).apply()
                    }
                    1 -> {
                        currentTourStep = 2
                        prefs.edit().putInt("demo_tour_step", 2).apply()
                        backStack.clear()
                        backStack.add(DashboardRoute)
                        backStack.add(PersonalExpensesRoute(null))
                    }
                    2 -> {
                        currentTourStep = 3
                        prefs.edit().putInt("demo_tour_step", 3).apply()
                        backStack.clear()
                        backStack.add(DashboardRoute)
                        backStack.add(GroupsRoute)
                    }
                    3 -> {
                        currentTourStep = 4
                        prefs.edit().putInt("demo_tour_step", 4).apply()
                        backStack.clear()
                        backStack.add(DashboardRoute)
                        backStack.add(SettingsRoute)
                    }
                    4 -> {
                        prefs.edit().putBoolean("has_seen_demo_tour", true).remove("demo_tour_step").apply()
                        showDemoTour = false
                        backStack.clear()
                        backStack.add(DashboardRoute)
                    }
                }
            },
            onBack = onTourBack,
            onSkip = onTourSkip
        )
    }
    // M11: never replay the hand-off after an early-return screen (lock,
    // onboarding, auth) released its waiters by setting handoffShown = true.
    if (!launchHandoffDone && !com.finance.splitup.ui.components.LaunchHandoffTarget.skipHandoff &&
        !com.finance.splitup.ui.components.LaunchHandoffTarget.handoffShown
    ) {
        com.finance.splitup.ui.components.LaunchHandoffOverlay(
            onFinished = {
                com.finance.splitup.ui.components.LaunchHandoffTarget.handoffShown = true
                launchHandoffDone = true
            }
        )
    }
}
}

/**
 * True when both the current and target destinations are bottom-navigation
 * tabs, so the switch uses a fade-through instead of a push-style slide.
 */
private fun isTopLevelTabTransition(from: Any, to: Any): Boolean {
    val topLevel = setOf<Any>(DashboardRoute, PersonalExpensesRoute(), GroupsRoute, SettingsRoute)
    return from in topLevel && to in topLevel
}

@Composable
fun BiometricLockOverlay(onUnlocked: () -> Unit) {
    val context = LocalContext.current
    // Lint: read strings through LocalResources rather than querying the
    // captured LocalContext inside non-composable callbacks.
    val composeResources = androidx.compose.ui.platform.LocalResources.current
    val resetScope = rememberCoroutineScope()
    var isPinMode by remember { mutableStateOf(false) }

    fun promptBiometrics() {
        val activity = context as? FragmentActivity
        if (activity == null) {
            // No host activity: never skip the lock, fall back to the PIN pad.
            isPinMode = true
            return
        }

        val executor = ContextCompat.getMainExecutor(activity)
        val biometricManager = BiometricManager.from(activity)
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL

        if (biometricManager.canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS) {
            val promptInfo = BiometricPrompt.PromptInfo.Builder()
                .setTitle(composeResources.getString(R.string.lock_title))
                .setSubtitle(composeResources.getString(R.string.lock_prompt_subtitle))
                .setAllowedAuthenticators(authenticators)
                .build()

            val biometricPrompt = BiometricPrompt(
                activity,
                executor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        super.onAuthenticationSucceeded(result)
                        onUnlocked()
                    }
                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        super.onAuthenticationError(errorCode, errString)
                        isPinMode = true
                    }
                    override fun onAuthenticationFailed() {
                        super.onAuthenticationFailed()
                        isPinMode = true
                    }
                }
            )
            biometricPrompt.authenticate(promptInfo)
        } else {
            isPinMode = true
        }
    }

    val biometricManager = BiometricManager.from(context)
    val canUseBiometrics = biometricManager.canAuthenticate(
        BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
    ) == BiometricManager.BIOMETRIC_SUCCESS

    LaunchedEffect(Unit) {
        if (canUseBiometrics) {
            promptBiometrics()
        } else {
            isPinMode = true
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(90.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = stringResource(R.string.lock_cd_lock),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(44.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(24.dp))
            Text(
                text = stringResource(R.string.lock_title),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = if (canUseBiometrics) stringResource(R.string.lock_subtitle_biometric) else stringResource(R.string.lock_subtitle_pin),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(32.dp))
            var pinInput by remember { mutableStateOf("") }
            var pinError by remember { mutableStateOf<String?>(null) }
            val prefs = com.finance.splitup.data.EncryptedPrefs.getPreferences(context, "splitup_prefs")
            // Gap #2: attempts and the lockout window survive rotation and a
            // restart, so the 5-try limit cannot be reset by relaunching.
            var wrongAttempts by remember { mutableIntStateOf(prefs.getInt(KEY_PIN_ATTEMPTS, 0)) }
            var lockoutUntil by remember { mutableLongStateOf(prefs.getLong(KEY_PIN_LOCKOUT_UNTIL, 0L)) }
            var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
            val isLockedOut = lockoutUntil > nowMs
            var showResetDialog by remember { mutableStateOf(false) }
            // Gap #1: there is no built-in PIN. When nothing is stored, only
            // biometrics or the reset path can unlock.
            val savedPin = prefs.getString("security_pin_hash", null)
                ?: prefs.getString("security_pin", null)

            LaunchedEffect(lockoutUntil) {
                if (lockoutUntil > 0L) {
                    while (System.currentTimeMillis() < lockoutUntil) {
                        nowMs = System.currentTimeMillis()
                        delay(500)
                    }
                    nowMs = System.currentTimeMillis()
                    lockoutUntil = 0L
                    wrongAttempts = 0
                    prefs.edit().putInt(KEY_PIN_ATTEMPTS, 0)
                        .putLong(KEY_PIN_LOCKOUT_UNTIL, 0L).apply()
                    pinError = null
                    pinInput = ""
                }
            }

            if (isPinMode) {
                OutlinedTextField(
                    value = pinInput,
                    enabled = !isLockedOut,
                    onValueChange = {
                        if (it.length <= 4 && it.all { char -> char.isDigit() } && !isLockedOut) {
                            pinInput = it
                            if (com.finance.splitup.data.PinSecurity.verify(it, savedPin)) {
                                // Transparently upgrade legacy (unsalted) PIN storage
                                // to the salted PBKDF2 format after a successful match.
                                if (com.finance.splitup.data.PinSecurity.needsUpgrade(savedPin)) {
                                    com.finance.splitup.data.PinSecurity.hash(it)?.let { upgraded ->
                                        prefs.edit().putString("security_pin_hash", upgraded).apply()
                                    }
                                }
                                wrongAttempts = 0
                                prefs.edit().putInt(KEY_PIN_ATTEMPTS, 0)
                                    .putLong(KEY_PIN_LOCKOUT_UNTIL, 0L).apply()
                                onUnlocked()
                            } else if (it.length == 4) {
                                wrongAttempts += 1
                                val wait = com.finance.splitup.data.PinSecurity.lockoutSeconds(wrongAttempts)
                                prefs.edit().putInt(KEY_PIN_ATTEMPTS, wrongAttempts).apply()
                                if (wait > 0L) {
                                    lockoutUntil = System.currentTimeMillis() + wait * 1000L
                                    nowMs = System.currentTimeMillis()
                                    prefs.edit().putLong(KEY_PIN_LOCKOUT_UNTIL, lockoutUntil).apply()
                                    pinError = if (wait < 60L) {
                                        composeResources.getString(R.string.lock_too_many_seconds, wait.toInt())
                                    } else {
                                        composeResources.getString(R.string.lock_too_many_minutes, (wait / 60L).toInt())
                                    }
                                } else {
                                    pinError = composeResources.getString(R.string.lock_incorrect_pin)
                                }
                            } else {
                                pinError = null
                            }
                        }
                    },
                    label = { Text(stringResource(R.string.lock_enter_pin_label)) },
                    isError = pinError != null,
                    supportingText = { pinError?.let { Text(it, color = MaterialTheme.colorScheme.error) } },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
                Spacer(modifier = Modifier.height(12.dp))
                if (canUseBiometrics) {
                    TextButton(onClick = { isPinMode = false; promptBiometrics() }) {
                        Text(stringResource(R.string.lock_use_biometrics))
                    }
                }
            } else {
                if (!canUseBiometrics) {
                    TextButton(onClick = { isPinMode = true }) {
                        Text(stringResource(R.string.lock_enter_pin))
                    }
                }
                if (canUseBiometrics) Button(
                    onClick = { promptBiometrics() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(Icons.Rounded.Fingerprint, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.lock_unlock_biometrics), style = SplitUpType.CardTitle)
                }
                if (canUseBiometrics) Spacer(modifier = Modifier.height(12.dp))
                if (canUseBiometrics) OutlinedButton(
                    onClick = { isPinMode = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(Icons.Rounded.Pin, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.lock_enter_pin_fallback), fontSize = 14.sp)
                }
            }

            if (savedPin.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    stringResource(R.string.lock_no_pin_set),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }

            // Gap #3: a forgotten PIN must not lock the owner out for good.
            // This wipes the local copy only; cloud data comes back on sign-in.
            Spacer(modifier = Modifier.height(20.dp))
            TextButton(onClick = { showResetDialog = true }) {
                Text(stringResource(R.string.lock_forgot_pin), color = MaterialTheme.colorScheme.error)
            }

            if (showResetDialog) {
                AlertDialog(
                    onDismissRequest = { showResetDialog = false },
                    title = { Text(stringResource(R.string.lock_reset_title)) },
                    text = {
                        Text(stringResource(R.string.lock_reset_body))
                    },
                    confirmButton = {
                        Button(onClick = {
                            showResetDialog = false
                            resetScope.launch {
                                try {
                                    com.finance.splitup.data.db.AppDatabase.getDatabase(context)
                                        .financeDao().clearAllLocalData()
                                } catch (_: Exception) { }
                                try { prefs.edit().clear().apply() } catch (_: Exception) { }
                                try {
                                    com.finance.splitup.data.EncryptedPrefs
                                        .getPreferences(context, com.finance.splitup.data.SyncPrefs.FILE).edit().clear().apply()
                                } catch (_: Exception) { }
                                try { com.google.firebase.auth.FirebaseAuth.getInstance().signOut() } catch (_: Exception) { }
                                onUnlocked()
                            }
                        }) { Text(stringResource(R.string.lock_reset_confirm)) }
                    },
                    dismissButton = {
                        TextButton(onClick = { showResetDialog = false }) { Text(stringResource(R.string.lock_reset_cancel)) }
                    }
                )
            }
        }
    }
}


/**
 * A bottom-bar label. The bar has a fixed height, so at a very large text
 * setting the label wrapped and the second line was cut ("Dashboa / rd").
 * The scale is capped and the label stays on one line.
 */
@Composable
private fun NavLabel(text: String) {
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(density.density, fontScale = density.fontScale.coerceAtMost(1.2f))
    ) {
        Text(
            text = text,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
