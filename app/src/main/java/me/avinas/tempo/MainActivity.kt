package me.avinas.tempo

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.*
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import me.avinas.tempo.data.analytics.OnboardingAction
import me.avinas.tempo.ui.components.LocalHideStreaks
import me.avinas.tempo.ui.navigation.AppNavigation
import me.avinas.tempo.ui.navigation.StreakVisibilityViewModel
import me.avinas.tempo.ui.onboarding.BatteryOptimizationScreen
import me.avinas.tempo.ui.onboarding.HowItWorksScreen
import me.avinas.tempo.ui.onboarding.OnboardingStep
import me.avinas.tempo.ui.onboarding.OnboardingViewModel
import me.avinas.tempo.ui.onboarding.PrivacyExplainerScreen
import me.avinas.tempo.ui.onboarding.WelcomeScreen
import me.avinas.tempo.ui.onboarding.isBatteryOptimizationDisabled
import me.avinas.tempo.ui.permissions.PermissionScreen
import me.avinas.tempo.ui.permissions.isNotificationListenerEnabled
import me.avinas.tempo.ui.theme.TempoTheme
import me.avinas.tempo.utils.OemBackgroundHelper
import me.avinas.tempo.worker.LastFmSyncWorker
import me.avinas.tempo.worker.ListenBrainzSyncWorker
import me.avinas.tempo.worker.ServiceHealthWorker

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            me.avinas.tempo.worker.SpotlightUnlockWorker.checkNow(this)
        }
    }

    @javax.inject.Inject
    lateinit var walkthroughController: me.avinas.tempo.ui.components.WalkthroughController

    @javax.inject.Inject
    lateinit var analyticsDailyReporter: me.avinas.tempo.data.analytics.AnalyticsDailyReporter
    
    private val navigationTrigger = mutableStateOf<String?>(null)

    private companion object {
        private const val FOREGROUND_REFRESH_COOLDOWN_MS = 10 * 60 * 1000L

        @Volatile
        private var lastForegroundRefreshAt = 0L
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        checkNavigationIntent(intent)

        setContent {
            TempoTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    // Streak display is one app-wide switch. Providing it here means a screen, a
                    // dialog or a share canvas never has to load preferences just to know whether
                    // streaks belong on it — see LocalHideStreaks.
                    val streakVisibility: StreakVisibilityViewModel = hiltViewModel()
                    val hideStreaks by streakVisibility.hideStreaks.collectAsStateWithLifecycle()
                    CompositionLocalProvider(LocalHideStreaks provides hideStreaks) {
                        TempoApp(
                            walkthroughController = walkthroughController,
                            onSetupComplete = {
                                // Schedule the health worker after setup is complete
                                ServiceHealthWorker.schedule(this)
                            },
                            onRequestPostNotifications = { requestPostNotificationsIfNeeded() },
                            navigationTrigger = navigationTrigger.value,
                            onNavigationTriggerConsumed = { navigationTrigger.value = null }
                        )
                    }
                }
            }
        }
    }

    private fun requestPostNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
    
    /**
     * Records that the user brought Tempo's UI to the foreground today.
     *
     * `onResume` and not `onCreate`. The tracking service is a foreground service,
     * so this process outlives the activity for hours or days — `onCreate` therefore fires once
     * per *process*, not once per app open. A user who reopens Tempo from Recents the next
     * morning, with the process still alive, would never reach `onCreate` and would be missing
     * from that day's active users. That is an undercount in the one figure this exists to
     * produce, and it would have looked like a plausible dip rather than a bug.
     *
     * Repeated calls are free: after the first of the day, the reporter is one atomic
     * comparison. Fire-and-forget, so a reporting write never sits in front of drawing a frame.
     */
    override fun onResume() {
        super.onResume()
        // Recover plays missed while an aggressive OEM had this process killed. Last.fm is the
        // only surviving record of them - the listener cannot report what it never saw. The work
        // decides for itself whether a gap exists: one request when there is one, nothing when
        // there is not, and no wakeup either way because the app is already awake.
        // The periodic health check only bounds the dead window to 30 minutes; while the user is
        // in the app that wait is pointless. Same check, run once now: it rebinds a listener the
        // OEM killed, or does nothing at all when the heartbeat is healthy.
        me.avinas.tempo.service.MusicTrackingService.ensureForegroundIfRunning()
        ServiceHealthWorker.enqueueCheckNow(this)
        LastFmSyncWorker.enqueueCatchUp(this)
        ListenBrainzSyncWorker.enqueueCatchUp(this)

        val now = System.currentTimeMillis()
        if (now - lastForegroundRefreshAt >= FOREGROUND_REFRESH_COOLDOWN_MS) {
            lastForegroundRefreshAt = now
            me.avinas.tempo.worker.EnrichmentWorker.enqueueBackgroundPending(this)
            me.avinas.tempo.worker.GamificationWorker.enqueueImmediateRefresh(this)
            me.avinas.tempo.worker.SpotlightUnlockWorker.checkNow(this)
        }
        lifecycleScope.launch {
            analyticsDailyReporter.markUiOpened()
            analyticsDailyReporter.reportPresenceIfDue()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        checkNavigationIntent(intent)
    }
    
    private fun checkNavigationIntent(intent: Intent?) {
        if (intent?.hasExtra("navigate_to") == true) {
            val dest = intent.getStringExtra("navigate_to")
            if (dest != null) {
                if (dest == "spotlight") {
                    val timeRange = intent.getStringExtra("time_range")
                    intent.removeExtra("time_range")
                    navigationTrigger.value = if (!timeRange.isNullOrBlank()) "spotlight:$timeRange" else "spotlight"
                } else {
                    navigationTrigger.value = dest
                }
                intent.removeExtra("navigate_to")
            }
        }
    }
}

private fun previousStepFor(step: OnboardingStep, context: Context): OnboardingStep? =
    when (step) {
        OnboardingStep.WELCOME, OnboardingStep.COMPLETED -> null
        OnboardingStep.HOW_IT_WORKS -> OnboardingStep.WELCOME
        OnboardingStep.PRIVACY -> OnboardingStep.HOW_IT_WORKS
        OnboardingStep.PERMISSION -> OnboardingStep.PRIVACY
        OnboardingStep.BATTERY ->
            if (!isNotificationListenerEnabled(context)) {
                OnboardingStep.PERMISSION
            } else {
                OnboardingStep.PRIVACY
            }
        OnboardingStep.RESTORE ->
            when {
                !isBatteryOptimizationDisabled(context) -> OnboardingStep.BATTERY
                !isNotificationListenerEnabled(context) -> OnboardingStep.PERMISSION
                else -> OnboardingStep.PRIVACY
            }
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TempoApp(
    walkthroughController: me.avinas.tempo.ui.components.WalkthroughController,
    onSetupComplete: () -> Unit,
    onRequestPostNotifications: () -> Unit = {},
    navigationTrigger: String? = null,
    onNavigationTriggerConsumed: () -> Unit = {},
    viewModel: OnboardingViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val currentStep = uiState.currentStep

    LaunchedEffect(uiState.isOnboardingCompleted) {
        if (uiState.isOnboardingCompleted) {
            onSetupComplete()
        }
    }

    LaunchedEffect(uiState.isLoading, currentStep) {
        if (!uiState.isLoading && currentStep == OnboardingStep.COMPLETED) {
            onRequestPostNotifications()
        }
    }

    // Show nothing while loading to prevent welcome screen flash
    if (uiState.isLoading) {
        return
    }

    // Unified system Back handler for onboarding steps 2..5 (RESTORE owns its own
    // BackHandler so it can lock navigation during active imports/restores).
    BackHandler(
        enabled =
            currentStep != OnboardingStep.WELCOME &&
                currentStep != OnboardingStep.COMPLETED &&
                currentStep != OnboardingStep.RESTORE,
    ) {
        previousStepFor(currentStep, context)?.let { target ->
            viewModel.goToStep(target, OnboardingAction.BACK)
        }
    }

    // Xiaomi guidance popup state
    val isXiaomiDevice = remember { OemBackgroundHelper.isXiaomiDevice() }
    var showXiaomiGuidance by remember { mutableStateOf(false) }
    var xiaomiGuidanceDismissed by remember { mutableStateOf(false) }
    var localNavigationTrigger by remember { mutableStateOf<String?>(null) }
    // ponytail: one drift language app-wide — 8% width (~30px) + fade, enter
    // slower than exit; full-width pager slide fought every screen's entrance.
    val reducedMotion = me.avinas.tempo.ui.theme.rememberReducedMotion()

    // Show Xiaomi guidance popup after onboarding completes for first-time Xiaomi users
    LaunchedEffect(uiState.isOnboardingCompleted, uiState.xiaomiGuidanceShown) {
        if (uiState.isOnboardingCompleted && isXiaomiDevice && !uiState.xiaomiGuidanceShown && !xiaomiGuidanceDismissed) {
            showXiaomiGuidance = true
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = currentStep,
            transitionSpec = {
                if (reducedMotion) {
                    fadeIn(animationSpec = tween(200)) togetherWith fadeOut(animationSpec = tween(180))
                } else if (targetState == OnboardingStep.COMPLETED || initialState == OnboardingStep.COMPLETED) {
                    fadeIn(animationSpec = tween(320, easing = FastOutSlowInEasing)) togetherWith fadeOut(animationSpec = tween(220, easing = FastOutSlowInEasing))
                } else if (targetState.ordinal > initialState.ordinal) {
                    (slideInHorizontally(animationSpec = tween(280, easing = FastOutSlowInEasing)) { (it * 0.08f).toInt() } + fadeIn(animationSpec = tween(280, easing = FastOutSlowInEasing))) togetherWith
                        (slideOutHorizontally(animationSpec = tween(220, easing = FastOutSlowInEasing)) { -(it * 0.08f).toInt() } + fadeOut(animationSpec = tween(180)))
                } else {
                    (slideInHorizontally(animationSpec = tween(280, easing = FastOutSlowInEasing)) { -(it * 0.08f).toInt() } + fadeIn(animationSpec = tween(280, easing = FastOutSlowInEasing))) togetherWith
                        (slideOutHorizontally(animationSpec = tween(220, easing = FastOutSlowInEasing)) { (it * 0.08f).toInt() } + fadeOut(animationSpec = tween(180)))
                }
            },
            label = "onboarding_step_transition"
        ) { step ->
            when (step) {
                OnboardingStep.WELCOME -> {
                    WelcomeScreen(
                        onGetStarted = { viewModel.goToStep(OnboardingStep.HOW_IT_WORKS, OnboardingAction.NEXT) },
                        onSkip = {
                            // Skip educational intro directly to permissions, never bypass tracking
                            viewModel.goToStep(OnboardingStep.PERMISSION, OnboardingAction.SKIP)
                        }
                    )
                }
                OnboardingStep.HOW_IT_WORKS -> {
                    HowItWorksScreen(
                        onNext = { viewModel.goToStep(OnboardingStep.PRIVACY, OnboardingAction.NEXT) },
                        onBack = {
                            previousStepFor(OnboardingStep.HOW_IT_WORKS, context)?.let {
                                viewModel.goToStep(it, OnboardingAction.BACK)
                            }
                        },
                        onSkip = {
                            viewModel.goToStep(OnboardingStep.PERMISSION, OnboardingAction.SKIP)
                        }
                    )
                }
                OnboardingStep.PRIVACY -> {
                    PrivacyExplainerScreen(
                        onNext = { viewModel.goToStep(OnboardingStep.PERMISSION, OnboardingAction.NEXT) },
                        onBack = {
                            previousStepFor(OnboardingStep.PRIVACY, context)?.let {
                                viewModel.goToStep(it, OnboardingAction.BACK)
                            }
                        },
                        onSkip = {
                            viewModel.goToStep(OnboardingStep.PERMISSION, OnboardingAction.SKIP)
                        }
                    )
                }
                OnboardingStep.PERMISSION -> {
                    PermissionScreen(
                        onPermissionGranted = {
                            viewModel.goToStep(OnboardingStep.BATTERY, OnboardingAction.NEXT)
                        },
                        onBack = {
                            previousStepFor(OnboardingStep.PERMISSION, context)?.let {
                                viewModel.goToStep(it, OnboardingAction.BACK)
                            }
                        },
                        onSkip = {
                            viewModel.goToStep(OnboardingStep.BATTERY, OnboardingAction.SKIP)
                        }
                    )
                }
                OnboardingStep.BATTERY -> {
                    BatteryOptimizationScreen(
                        onOptimize = {
                            viewModel.goToStep(OnboardingStep.RESTORE, OnboardingAction.NEXT)
                        },
                        onSkip = {
                            viewModel.goToStep(OnboardingStep.RESTORE, OnboardingAction.SKIP)
                        },
                        onBack = {
                            previousStepFor(OnboardingStep.BATTERY, context)?.let {
                                viewModel.goToStep(it, OnboardingAction.BACK)
                            }
                        }
                    )
                }
                OnboardingStep.RESTORE -> {
                    me.avinas.tempo.ui.onboarding.RestoreScreen(
                        onFinish = {
                            viewModel.finishOnboarding()
                            onSetupComplete()
                        },
                        onBack = {
                            previousStepFor(OnboardingStep.RESTORE, context)?.let {
                                viewModel.goToStep(it, OnboardingAction.BACK)
                            }
                        }
                    )
                }
                OnboardingStep.COMPLETED -> {
                    AppNavigation(
                        walkthroughController = walkthroughController,
                        onResetToOnboarding = {
                            viewModel.resetToOnboarding()
                        },
                        navigationTrigger = localNavigationTrigger ?: navigationTrigger,
                        onNavigationTriggerConsumed = {
                            if (localNavigationTrigger != null) {
                                localNavigationTrigger = null
                            } else {
                                onNavigationTriggerConsumed()
                            }
                        }
                    )
                    // Clear local trigger after passing it
                    LaunchedEffect(localNavigationTrigger) {
                        if (localNavigationTrigger != null) {
                            localNavigationTrigger = null
                        }
                    }
                }
            }
        }

        // Xiaomi first-time guidance popup
        if (showXiaomiGuidance) {
            me.avinas.tempo.ui.components.XiaomiGuidancePopup(
                onDismiss = {
                    showXiaomiGuidance = false
                    xiaomiGuidanceDismissed = true
                    viewModel.markXiaomiGuidanceShown()
                },
                onConfigure = {
                    showXiaomiGuidance = false
                    xiaomiGuidanceDismissed = true
                    viewModel.markXiaomiGuidanceShown()
                    localNavigationTrigger = "background_protection"
                }
            )
        }
    }
}
