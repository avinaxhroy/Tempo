package me.avinas.tempo.ui.home

import me.avinas.tempo.ui.theme.*
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import kotlinx.coroutines.launch
import me.avinas.tempo.ui.components.AmbientStudioAtmosphere
import me.avinas.tempo.ui.components.DeepOceanBackground
import me.avinas.tempo.ui.components.GlassCard
import me.avinas.tempo.ui.components.GlassCardVariant
import me.avinas.tempo.ui.components.LocalFrostedBackdrop
import me.avinas.tempo.ui.components.TimePeriodSelector
import androidx.compose.material.icons.rounded.Palette
import me.avinas.tempo.ui.components.frostedBackdropSource
import me.avinas.tempo.ui.components.rememberFrostedBackdropState
import me.avinas.tempo.ui.stats.StatsShareDialog
import me.avinas.tempo.ui.stats.StatsTab
import me.avinas.tempo.ui.home.components.*
import me.avinas.tempo.data.stats.InsightType
import me.avinas.tempo.data.stats.TimeRange
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.layout.onGloballyPositioned
import me.avinas.tempo.ui.components.LevelUpOverlay
import androidx.compose.ui.res.stringResource
import me.avinas.tempo.R
import me.avinas.tempo.utils.InAppReviewResult
import me.avinas.tempo.utils.ReviewUtils

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel = hiltViewModel(),
    analyticsDisclosureViewModel: AnalyticsDisclosureViewModel = hiltViewModel(),
    onNavigateToStats: () -> Unit,
    onNavigateToHistory: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onNavigateToTrack: (Long) -> Unit,
    onNavigateToArtist: (String) -> Unit,
    onNavigateToSpotlight: (TimeRange?, Boolean) -> Unit,
    onNavigateToSupportedApps: () -> Unit,
    onNavigateToProfile: () -> Unit = {},
    onNavigateToTodaysOverview: () -> Unit = {},
    onNavigateToPatterns: () -> Unit = {},
) {
    val uiState by viewModel.uiState.collectAsState()
    val flags by viewModel.flagsState.collectAsState()
    val analyticsDisclosure by analyticsDisclosureViewModel.uiState.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                viewModel.onResume()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var isLaunchingReview by remember { mutableStateOf(false) }
    var showShareNudgeDialog by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val lazyListState = rememberLazyListState()

    // Streak insight cards are dropped for someone who asked not to see streaks, and the
    // section header goes with them when they were the only thing left in it.
    val hideStreaks = me.avinas.tempo.ui.components.LocalHideStreaks.current
    val insights = remember(uiState.insights, hideStreaks) {
        if (hideStreaks) uiState.insights.filterNot { it.type == InsightType.STREAK } else uiState.insights
    }
    
    // Gamification state
    val gamificationRepo = viewModel.gamificationRepository
    val userLevel by gamificationRepo.observeUserLevel().collectAsState(initial = null)
    
    // Level-up detection
    var lastKnownLevel by remember { mutableStateOf(-1) }
    var showLevelUp by remember { mutableStateOf(false) }
    var levelUpLevel by remember { mutableStateOf(0) }
    var levelUpTitle by remember { mutableStateOf("") }
    
    LaunchedEffect(userLevel?.currentLevel) {
        val currentLevel = userLevel?.currentLevel ?: 0
        if (lastKnownLevel >= 0 && currentLevel > lastKnownLevel) {
            levelUpLevel = currentLevel
            levelUpTitle = userLevel?.title ?: ""
            showLevelUp = true
        }
        if (currentLevel > 0) lastKnownLevel = currentLevel
    }
    Box(modifier = Modifier.fillMaxSize()) {
        val appearanceViewModel: me.avinas.tempo.ui.navigation.AppearanceViewModel = hiltViewModel()
        val appearance by appearanceViewModel.appearance.collectAsState()
        val accentArtUrl = uiState.topArtist?.imageUrl ?: uiState.topTrack?.albumArtUrl
        LaunchedEffect(accentArtUrl, appearance.accent) {
            if (appearance.accent == me.avinas.tempo.ui.theme.AccentChoice.FROM_MUSIC && accentArtUrl != null) {
                appearanceViewModel.publishMusicAccent(me.avinas.tempo.ui.design.extractArtworkAccent(context, accentArtUrl))
            }
        }
        val contentBottomPadding = me.avinas.tempo.ui.design.rememberContentBottomPadding()
        val walkthroughController = me.avinas.tempo.ui.components.LocalWalkthroughController.current
        LaunchedEffect(uiState.hasData) {
            if (uiState.hasData) {
                walkthroughController.checkAndTrigger(me.avinas.tempo.ui.components.WalkthroughStep.HOME_SPOTLIGHT)
            }
        }
        val directStoryTimeRange = remember {
            me.avinas.tempo.ui.spotlight.SpotlightPeriodFormatter.getDirectStoryTimeRange()
        }
        val notice: (@Composable () -> Unit)? = when {
            // One notice at a time: a failed refresh beats the share nudge.
            uiState.error != null && uiState.hasData && !flags.isLoading -> {
                {
                    me.avinas.tempo.ui.design.Notice(
                        text = stringResource(R.string.home_refresh_error),
                        icon = Icons.Rounded.Refresh,
                        tone = me.avinas.tempo.ui.design.NoticeTone.Negative,
                        actionLabel = stringResource(R.string.home_retry),
                        onAction = { scope.launch { viewModel.refresh() } },
                    )
                }
            }
            flags.showShareNudge && flags.shareNudgeArtists.isNotEmpty() -> {
                {
                    val nudgeRange = flags.shareNudgeTimeRange ?: TimeRange.THIS_WEEK
                    me.avinas.tempo.ui.design.Notice(
                        text = stringResource(
                            if (nudgeRange == TimeRange.THIS_MONTH) R.string.share_nudge_caption_monthly
                            else R.string.share_nudge_caption_weekly
                        ),
                        icon = Icons.Rounded.Share,
                        actionLabel = stringResource(R.string.home_share_nudge_cta),
                        onAction = { showShareNudgeDialog = true },
                        onDismiss = viewModel::onShareNudgeDismissed,
                    )
                }
            }
            else -> null
        }

        me.avinas.tempo.ui.design.AuroraBackground()
        PullToRefreshBox(
            isRefreshing = flags.isRefreshing,
            onRefresh = { scope.launch { viewModel.refresh() } },
            modifier = Modifier.fillMaxSize()
        ) {
            HomeContent(
                state = uiState,
                insights = insights,
                isLoading = flags.isLoading,
                level = userLevel?.takeIf { uiState.isGamificationEnabled }?.let { HomeLevel(it.currentLevel, it.levelProgress) },
                storyAvailable = directStoryTimeRange != null,
                storyViewed = flags.spotlightStoryViewed,
                contentBottomPadding = contentBottomPadding,
                listState = lazyListState,
                notice = notice,
                onPeriodSelected = viewModel::onTimeRangeSelected,
                onOpenProfile = onNavigateToProfile,
                onOpenStats = onNavigateToStats,
                onOpenSpotlight = { ring ->
                    walkthroughController.dismiss()
                    viewModel.onSpotlightViewed()
                    onNavigateToSpotlight(directStoryTimeRange, ring)
                },
                onOpenTrack = onNavigateToTrack,
                onOpenArtist = onNavigateToArtist,
                onOpenToday = onNavigateToTodaysOverview,
                onOpenPatterns = onNavigateToPatterns,
                onOpenSupportedApps = onNavigateToSupportedApps,
                onRetry = { scope.launch { viewModel.refresh() } },
                spotlightModifier = Modifier.onGloballyPositioned { coordinates ->
                    walkthroughController.registerTarget(me.avinas.tempo.ui.components.WalkthroughStep.HOME_SPOTLIGHT, coordinates)
                },
            )
        }

        // Single-modal priority queue: at most one dialog/overlay appears at any time.
        val reminderType = flags.reminderType
        val holdRatePopupInFlight = flags.showRateAppPopup && isLaunchingReview
        when {
            analyticsDisclosure.shouldShow && !holdRatePopupInFlight -> {
                AnalyticsDisclosureDialog(
                    viewModel = analyticsDisclosureViewModel,
                )
            }

            showShareNudgeDialog && flags.shareNudgeArtists.isNotEmpty() && !holdRatePopupInFlight -> {
                val nudgeRange = flags.shareNudgeTimeRange ?: TimeRange.THIS_WEEK
                StatsShareDialog(
                    tab = StatsTab.TOP_ARTISTS,
                    timeRange = nudgeRange,
                    items = flags.shareNudgeArtists,
                    overview = flags.shareNudgeOverview,
                    nudgeCaption = stringResource(
                        if (nudgeRange == TimeRange.THIS_MONTH) R.string.share_nudge_caption_monthly
                        else R.string.share_nudge_caption_weekly
                    ),
                    onDismiss = {
                        showShareNudgeDialog = false
                        viewModel.onShareNudgeDismissed()
                    },
                    onShared = {
                        showShareNudgeDialog = false
                        viewModel.onShareNudgeShared()
                    }
                )
            }

            uiState.isGamificationEnabled && showLevelUp && !holdRatePopupInFlight -> {
                LevelUpOverlay(
                    newLevel = levelUpLevel,
                    title = levelUpTitle,
                    onDismiss = { showLevelUp = false }
                )
            }

            flags.showSpotlightReminder && reminderType != null && !holdRatePopupInFlight -> {
                me.avinas.tempo.ui.components.SpotlightReminderPopup(
                    type = reminderType,
                    timeRange = flags.reminderTimeRange,
                    onDismiss = viewModel::dismissSpotlightReminder,
                    onViewStory = {
                        viewModel.onSpotlightReminderViewed()
                        onNavigateToSpotlight(flags.reminderTimeRange, false)
                    },
                    preview = flags.reminderPreview
                )
            }

            flags.showRateAppPopup -> {
                LaunchedEffect(Unit) {
                    viewModel.onRateAppPopupDisplayed()
                }
                RateAppPopup(
                    onDismiss = viewModel::onRateAppDismissed,
                    onRate = {
                        if (isLaunchingReview) return@RateAppPopup
                        val activity = ReviewUtils.run { context.findActivity() }
                        if (activity == null) {
                            if (ReviewUtils.openPlayStoreListing(context)) {
                                viewModel.onRateAppFlowHandled()
                            } else {
                                android.widget.Toast.makeText(
                                    context,
                                    R.string.settings_play_store_unavailable,
                                    android.widget.Toast.LENGTH_SHORT
                                ).show()
                                viewModel.onRateAppUnavailable()
                            }
                            return@RateAppPopup
                        }
                        if (!ReviewUtils.isActivityActive(activity)) {
                            return@RateAppPopup
                        }
                        // Set the guard BEFORE launching the coroutine so a rapid second tap
                        // is blocked even if the coroutine hasn't begun executing yet.
                        isLaunchingReview = true
                        scope.launch {
                            try {
                                when (
                                    ReviewUtils.launchInAppReviewFlow(
                                        activity = activity,
                                        onFlowDispatched = viewModel::onRateAppFlowDispatched,
                                    )
                                ) {
                                    InAppReviewResult.COMPLETED -> {
                                        viewModel.onRateAppFlowHandled()
                                    }
                                    InAppReviewResult.FALLBACK_TO_STORE -> {
                                        if (ReviewUtils.isActivityActive(activity)) {
                                            if (ReviewUtils.openPlayStoreListing(activity)) {
                                                viewModel.onRateAppFlowHandled()
                                            } else {
                                                android.widget.Toast.makeText(
                                                    context,
                                                    R.string.settings_play_store_unavailable,
                                                    android.widget.Toast.LENGTH_SHORT
                                                ).show()
                                                viewModel.onRateAppUnavailable()
                                            }
                                        }
                                    }
                                    InAppReviewResult.ABORTED_INACTIVE -> {
                                        // Host Activity moved to background or is finishing; keep
                                        // eligibility intact without launching Store from background.
                                    }
                                }
                            } finally {
                                isLaunchingReview = false
                            }
                        }
                    },
                    isSubmitting = isLaunchingReview
                )
            }
        }
    }
}
