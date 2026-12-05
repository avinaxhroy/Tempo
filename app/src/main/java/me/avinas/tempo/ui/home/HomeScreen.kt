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
import me.avinas.tempo.ui.components.DeepOceanBackground
import me.avinas.tempo.ui.components.GlassCard
import me.avinas.tempo.ui.components.GlassCardVariant
import me.avinas.tempo.ui.components.TimePeriodSelector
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
    onNavigateToTodaysOverview: () -> Unit = {}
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
    val showBottomFilter = !(uiState.isNewUser && !uiState.hasData)
    val periodLoadingAlpha by animateFloatAsState(
        targetValue = if (flags.isLoading && uiState.hasData) 0.65f else 1f,
        animationSpec = tween(durationMillis = 180),
        label = "period_loading_alpha"
    )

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
    DeepOceanBackground {
        Box(modifier = Modifier.fillMaxSize()) {
            PullToRefreshBox(
                isRefreshing = flags.isRefreshing,
                onRefresh = {
                    scope.launch {
                        viewModel.refresh()
                    }
                },
                modifier = Modifier.fillMaxSize()
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    LazyColumn(
                        state = lazyListState,
                        contentPadding = PaddingValues(bottom = if (showBottomFilter) 140.dp else 84.dp),
                        modifier = Modifier
                            .fillMaxHeight()
                            .widthIn(max = 640.dp)
                            .fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        item(key = "header") {
                            VibeHeader(
                                energy = uiState.audioFeatures?.averageEnergy ?: 0.5f,
                                valence = uiState.audioFeatures?.averageValence ?: 0.5f,
                                userName = uiState.userName ?: stringResource(R.string.home_user_default),
                                profileImagePath = uiState.profileImagePath,
                                isNewUser = uiState.isNewUser,
                                userLevel = userLevel?.currentLevel,
                                levelProgress = userLevel?.levelProgress ?: 0f,
                                levelTitle = userLevel?.title,
                                isGamificationEnabled = uiState.isGamificationEnabled,
                                onLevelClick = onNavigateToProfile,
                                onSettingsClick = onNavigateToSettings
                            )
                        }

                        if (flags.isLoading && uiState.hasData) {
                            item(key = "period_loading") {
                                LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp)
                                        .height(2.dp)
                                        .clip(RoundedCornerShape(1.dp)),
                                    color = HomeAccentMuted,
                                    trackColor = GlassBorderSoft
                                )
                            }
                        }

                        if (flags.showShareNudge && flags.shareNudgeArtists.isNotEmpty()) {
                            item(key = "share_nudge") {
                                val nudgeRange = flags.shareNudgeTimeRange ?: TimeRange.THIS_WEEK
                                val caption = stringResource(
                                    if (nudgeRange == TimeRange.THIS_MONTH) R.string.share_nudge_caption_monthly
                                    else R.string.share_nudge_caption_weekly
                                )
                                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                                    HomeShareNudgeBanner(
                                        caption = caption,
                                        onPreviewShare = { showShareNudgeDialog = true },
                                        onDismiss = viewModel::onShareNudgeDismissed
                                    )
                                }
                            }
                        }

                        if (uiState.error != null && !uiState.hasData && !flags.isLoading) {
                            item(key = "error") {
                                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                                    HomeErrorCard(
                                        onRetry = {
                                            scope.launch {
                                                viewModel.refresh()
                                            }
                                        }
                                    )
                                }
                            }
                        } else if (flags.isLoading && !uiState.hasData) {
                            item(key = "loading") {
                                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                                    HomeLoadingSkeleton()
                                }
                            }
                        } else if (uiState.hasData) {
                            if (uiState.error != null && !flags.isLoading) {
                                item(key = "refresh_error") {
                                    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                                        HomeRefreshErrorStrip(
                                            onRetry = {
                                                scope.launch {
                                                    viewModel.refresh()
                                                }
                                            }
                                        )
                                    }
                                }
                            }

                            item(key = "hero") {
                                val timeString = remember(uiState.listeningOverview?.totalListeningTimeMs) {
                                    val totalMs = uiState.listeningOverview?.totalListeningTimeMs ?: 0
                                    val totalMinutes = totalMs / 1000 / 60
                                    val hours = totalMinutes / 60
                                    val minutes = totalMinutes % 60
                                    when {
                                        hours == 0L -> "${minutes}m"
                                        minutes == 0L -> "${hours}h"
                                        else -> "${hours}h ${minutes}m"
                                    }
                                }

                                val trendData = remember(uiState.dailyListening) {
                                    uiState.dailyListening.map { it.totalTimeMs.toFloat() / 1000 / 60 }
                                }

                                val dailyLabels = uiState.chartLabels

                                val periodLabel = when (uiState.selectedTimeRange) {
                                    TimeRange.TODAY -> stringResource(R.string.period_today)
                                    TimeRange.THIS_WEEK -> stringResource(R.string.period_this_week)
                                    TimeRange.THIS_MONTH -> stringResource(R.string.period_this_month)
                                    TimeRange.THIS_YEAR -> stringResource(R.string.period_this_year)
                                    TimeRange.ALL_TIME -> stringResource(R.string.period_all_time)
                                }

                                Column(
                                    modifier = Modifier
                                        .padding(horizontal = 16.dp)
                                        .graphicsLayer { alpha = periodLoadingAlpha }
                                ) {
                                    HeroCard(
                                        userName = uiState.userName ?: stringResource(R.string.home_user_default),
                                        listeningTime = timeString,
                                        periodLabel = periodLabel,
                                        timeChangePercent = uiState.periodComparison?.timeChangePercent ?: 0.0,
                                        trendData = trendData,
                                        selectedRange = uiState.selectedTimeRange,
                                        dailyLabels = dailyLabels,
                                        dailyAvgMinutes = uiState.dailyAvgMinutes,
                                        activeDays = uiState.activeDaysCount,
                                        totalDays = uiState.totalDaysCount,
                                        peakDayMinutes = uiState.peakDayMinutes
                                    )
                                }
                            }

                            if (uiState.topArtist != null || uiState.topTrack != null) {
                                item(key = "quickstats") {
                                    Column(
                                        modifier = Modifier
                                            .padding(horizontal = 16.dp)
                                            .graphicsLayer { alpha = periodLoadingAlpha }
                                    ) {
                                        QuickStatsRow(
                                            topArtistName = uiState.topArtist?.artist,
                                            topArtistImage = uiState.topArtist?.imageUrl,
                                            topTrackName = uiState.topTrack?.title,
                                            topTrackImage = uiState.topTrack?.albumArtUrl,
                                            topArtistPlayCount = uiState.topArtist?.playCount,
                                            topTrackArtist = uiState.topTrack?.artist,
                                            topTrackPlayCount = uiState.topTrack?.playCount,
                                            onArtistClick = {
                                                val artist = uiState.topArtist
                                                if (artist != null) {
                                                    val id = artist.artistId
                                                    if (id != null && id > 0) {
                                                        onNavigateToArtist("id:$id")
                                                    } else {
                                                        onNavigateToArtist(artist.artist)
                                                    }
                                                }
                                            },
                                            onTrackClick = {
                                                uiState.topTrack?.trackId?.let { trackId ->
                                                    onNavigateToTrack(trackId)
                                                }
                                            }
                                        )
                                    }
                                }
                            }

                            item(key = "spotlight") {
                                val walkthroughController = me.avinas.tempo.ui.components.LocalWalkthroughController.current
                                LaunchedEffect(uiState.hasData) {
                                    if (uiState.hasData) {
                                        walkthroughController.checkAndTrigger(me.avinas.tempo.ui.components.WalkthroughStep.HOME_SPOTLIGHT)
                                    }
                                }

                                val directStoryTimeRange = remember {
                                    me.avinas.tempo.ui.spotlight.SpotlightPeriodFormatter.getDirectStoryTimeRange()
                                }

                                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                                    SpotlightStoryCard(
                                        onClick = {
                                            walkthroughController.dismiss()
                                            viewModel.onSpotlightViewed()
                                            if (directStoryTimeRange != null) {
                                                onNavigateToSpotlight(directStoryTimeRange, false)
                                            } else {
                                                onNavigateToSpotlight(null, false)
                                            }
                                        },
                                        onRingClick = {
                                            walkthroughController.dismiss()
                                            viewModel.onSpotlightViewed()
                                            if (directStoryTimeRange != null) {
                                                onNavigateToSpotlight(directStoryTimeRange, true)
                                            } else {
                                                onNavigateToSpotlight(null, true)
                                            }
                                        },
                                        albumArtUrl = uiState.spotlightTopTrack?.albumArtUrl,
                                        storyAvailable = directStoryTimeRange != null,
                                        storyViewed = flags.spotlightStoryViewed,
                                        modifier = Modifier.onGloballyPositioned { coordinates ->
                                            walkthroughController.registerTarget(
                                                me.avinas.tempo.ui.components.WalkthroughStep.HOME_SPOTLIGHT,
                                                coordinates
                                            )
                                        }
                                    )
                                }
                            }
                        } else {
                            item(key = "empty") {
                                me.avinas.tempo.ui.components.EmptyState(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp),
                                    timeRange = if (uiState.isNewUser) null else uiState.selectedTimeRange,
                                    onCheckSupportedApps = onNavigateToSupportedApps,
                                    onViewAllTime = if (!uiState.isNewUser && uiState.selectedTimeRange != TimeRange.ALL_TIME) {
                                        { viewModel.onTimeRangeSelected(TimeRange.ALL_TIME) }
                                    } else {
                                        null
                                    }
                                )
                            }
                        }

                        if (uiState.todayOverview?.totalPlayCount?.let { it > 0 } == true) {
                            item(key = "todays_listen") {
                                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                                    TodaysListenWidget(
                                        todayOverview = uiState.todayOverview,
                                        topTrack = uiState.todayTopTrack,
                                        topArtist = uiState.todayTopArtist,
                                        hourlyDistribution = uiState.todayHourlyDistribution,
                                        periodComparison = uiState.todayPeriodComparison,
                                        onTrackClick = {
                                            uiState.todayTopTrack?.trackId?.let { trackId ->
                                                onNavigateToTrack(trackId)
                                            }
                                        },
                                        onArtistClick = {
                                            val artist = uiState.todayTopArtist
                                            if (artist != null) {
                                                val id = artist.artistId
                                                if (id != null && id > 0) {
                                                    onNavigateToArtist("id:$id")
                                                } else {
                                                    onNavigateToArtist(artist.artist)
                                                }
                                            }
                                        },
                                        onMoreInsightsClick = onNavigateToTodaysOverview,
                                        onOpenOverview = onNavigateToTodaysOverview
                                    )
                                }
                            }
                        }

                        if (insights.isNotEmpty()) {
                            item(key = "insights_header") {
                                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                                    Text(
                                        text = stringResource(R.string.home_your_signal),
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontFamily = DisplayFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = (-0.2).sp
                                        ),
                                        color = TextPrimary
                                    )
                                }
                            }

                            item(key = "insights_feed") {
                                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                                    InsightFeed(
                                        insights = insights,
                                        onNavigateToArtist = onNavigateToArtist
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Floating Time Period Filter tucked cleanly 12dp above the grounded bottom bar
            if (showBottomFilter) {
                TimePeriodSelector(
                    selectedRange = uiState.selectedTimeRange,
                    onRangeSelected = viewModel::onTimeRangeSelected,
                    availableRanges = listOf(
                        TimeRange.THIS_WEEK,
                        TimeRange.THIS_MONTH,
                        TimeRange.THIS_YEAR,
                        TimeRange.ALL_TIME
                    ),
                    itemHeight = 48.dp,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .widthIn(max = 560.dp)
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(bottom = 72.dp)
                        .padding(horizontal = 24.dp)
                )
            }
        }

        // Single-modal priority queue: at most one dialog/overlay appears at any time.
        val reminderType = flags.reminderType
        when {
            analyticsDisclosure.shouldShow -> {
                AnalyticsDisclosureDialog(
                    viewModel = analyticsDisclosureViewModel,
                )
            }

            showShareNudgeDialog && flags.shareNudgeArtists.isNotEmpty() -> {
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

            uiState.isGamificationEnabled && showLevelUp -> {
                LevelUpOverlay(
                    newLevel = levelUpLevel,
                    title = levelUpTitle,
                    onDismiss = { showLevelUp = false }
                )
            }

            flags.showSpotlightReminder && reminderType != null -> {
                me.avinas.tempo.ui.components.SpotlightReminderPopup(
                    type = reminderType,
                    timeRange = flags.reminderTimeRange,
                    onDismiss = viewModel::dismissSpotlightReminder,
                    onViewStory = {
                        onNavigateToSpotlight(flags.reminderTimeRange, false)
                        viewModel.dismissSpotlightReminder()
                    },
                    preview = flags.reminderPreview
                )
            }

            flags.showRateAppPopup -> {
                RateAppPopup(
                    onDismiss = viewModel::onRateAppDismissed,
                    onRate = {
                        if (isLaunchingReview) return@RateAppPopup
                        val activity = ReviewUtils.run { context.findActivity() }
                        if (activity == null) {
                            ReviewUtils.openPlayStoreListing(context)
                            viewModel.onRateAppFlowHandled()
                            return@RateAppPopup
                        }
                        // Set the guard BEFORE launching the coroutine so a rapid second tap
                        // is blocked even if the coroutine hasn't begun executing yet.
                        isLaunchingReview = true
                        scope.launch {
                            val launchedInAppReview = ReviewUtils.launchInAppReview(activity)
                            if (!launchedInAppReview) {
                                ReviewUtils.openPlayStoreListing(context)
                            }
                            viewModel.onRateAppFlowHandled()
                            isLaunchingReview = false
                        }
                    },
                    isSubmitting = isLaunchingReview
                )
            }
        }
    }
}

@Composable
private fun HomeShareNudgeBanner(
    caption: String,
    onPreviewShare: () -> Unit,
    onDismiss: () -> Unit,
) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        variant = GlassCardVariant.QuietGlass,
        borderColor = GlassBorderSoft,
        borderWidth = 0.8.dp,
        shape = RoundedCornerShape(20.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Share,
                    contentDescription = null,
                    tint = HomeAccentMuted,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = caption,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(
                        text = stringResource(R.string.home_share_nudge_dismiss),
                        style = MaterialTheme.typography.labelLarge,
                        color = TextSecondary
                    )
                }
                Button(
                    onClick = onPreviewShare,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = TempoPrimary,
                        contentColor = TextOnAccent
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(
                        text = stringResource(R.string.home_share_nudge_cta),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeRefreshErrorStrip(
    onRetry: () -> Unit,
) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        variant = GlassCardVariant.Obsidian,
        borderColor = TempoError.copy(alpha = 0.28f),
        borderWidth = 0.8.dp,
        shape = RoundedCornerShape(16.dp),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.home_refresh_error),
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = onRetry,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Text(
                    text = stringResource(R.string.home_retry),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
            }
        }
    }
}

@Composable
private fun HomeErrorCard(
    onRetry: () -> Unit,
) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        variant = GlassCardVariant.Obsidian,
        borderColor = TempoError.copy(alpha = 0.3f),
        borderWidth = 1.dp,
        shape = RoundedCornerShape(22.dp),
        contentPadding = PaddingValues(24.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.home_error_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                textAlign = TextAlign.Center
            )
            Text(
                text = stringResource(R.string.home_error_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = onRetry,
                colors = ButtonDefaults.buttonColors(
                    containerColor = TextPrimary,
                    contentColor = TextOnAccent
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.home_retry),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun HomeLoadingSkeleton() {
    val reducedMotion = rememberReducedMotion()
    val pulseAlpha = if (reducedMotion) {
        0.55f
    } else {
        val transition = rememberInfiniteTransition(label = "home_skeleton_pulse")
        val animated by transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 0.70f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 900),
                repeatMode = RepeatMode.Reverse
            ),
            label = "skeleton_alpha"
        )
        animated
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        GlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .height(260.dp)
                .graphicsLayer { alpha = pulseAlpha },
            variant = GlassCardVariant.Obsidian,
            shape = RoundedCornerShape(24.dp),
            contentPadding = PaddingValues(18.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    modifier = Modifier
                        .width(88.dp)
                        .height(12.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(GlassFrostStrong)
                )
                Box(
                    modifier = Modifier
                        .width(160.dp)
                        .height(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(GlassFrostStrong)
                )
                Spacer(modifier = Modifier.height(16.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(110.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(GlassFrostSoft)
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { alpha = pulseAlpha },
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            repeat(2) {
                GlassCard(
                    modifier = Modifier
                        .weight(1f)
                        .height(152.dp),
                    variant = GlassCardVariant.QuietGlass,
                    shape = RoundedCornerShape(20.dp),
                    contentPadding = PaddingValues(14.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(62.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(GlassFrostStrong)
                        )
                        Box(
                            modifier = Modifier
                                .width(84.dp)
                                .height(14.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(GlassFrostStrong)
                        )
                    }
                }
            }
        }
    }
}

