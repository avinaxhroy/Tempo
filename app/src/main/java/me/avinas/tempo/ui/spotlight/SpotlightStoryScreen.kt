package me.avinas.tempo.ui.spotlight

import android.util.Log
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.avinas.tempo.R
import me.avinas.tempo.ui.components.asShareArt
import me.avinas.tempo.ui.components.share.ShareCardBrandingInset
import me.avinas.tempo.ui.components.share.ShareCardSheet
import me.avinas.tempo.ui.components.share.ShareCardSurface
import me.avinas.tempo.ui.components.share.ShareItemCount
import me.avinas.tempo.ui.components.share.ShareItemCountDeck
import me.avinas.tempo.ui.components.share.SharePage
import me.avinas.tempo.ui.components.share.ShareStorySafeTop
import me.avinas.tempo.ui.components.share.rememberShareCardPalettes
import me.avinas.tempo.ui.theme.rememberReducedMotion
import kotlin.math.absoluteValue

internal const val STORY_PAGE_DURATION_MS = 15_000L
private const val STORY_PAGE_DURATION_NS = STORY_PAGE_DURATION_MS * 1_000_000L
private const val HOLD_PAUSE_THRESHOLD_MS = 130L
private const val DISMISS_VELOCITY_THRESHOLD_PX_S = 1400f

/**
 * Advances [progress] from its current fraction to `1f` using real monotonic frame time
 * rather than `Animatable.animateTo`.
 */
internal suspend fun runStorySlideTimer(
    progress: MutableFloatState,
    durationNs: Long = STORY_PAGE_DURATION_NS,
) {
    if (progress.floatValue >= 1f) return
    val elapsedBeforeNs = (progress.floatValue.coerceAtLeast(0f) * durationNs).toLong()
    val startNanos = withFrameNanos { it }
    while (progress.floatValue < 1f) {
        val frameNanos = withFrameNanos { it }
        val elapsedNs = elapsedBeforeNs + (frameNanos - startNanos).coerceAtLeast(0L)
        progress.floatValue = (elapsedNs.toFloat() / durationNs).coerceIn(0f, 1f)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SpotlightStoryScreen(
    storyPages: List<SpotlightStoryPage>,
    onClose: () -> Unit,
) {
    // Freeze the page list for the whole playback session so live scrobbles cannot shift indices mid-story.
    val frozenPages = remember { storyPages }
    if (frozenPages.isEmpty()) {
        LaunchedEffect(Unit) { onClose() }
        return
    }

    val pagerState = rememberPagerState(pageCount = { frozenPages.size })
    val coroutineScope = rememberCoroutineScope()
    val currentProgress = remember { mutableFloatStateOf(0f) }
    var isPaused by remember { mutableStateOf(false) }
    var isHoldPaused by remember { mutableStateOf(false) }
    var isSharing by remember { mutableStateOf(false) }
    var conclusionItemCount by remember { mutableStateOf(ShareItemCount.TOP_5) }

    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val audioController = remember { SpotlightAudioController(context = context, scope = coroutineScope) }
    val isMuted by audioController.isMuted.collectAsState()
    val hasAnyAudio = remember(frozenPages) { frozenPages.any { !it.previewUrl.isNullOrBlank() } }

    DisposableEffect(Unit) {
        onDispose { audioController.release() }
    }

    var isLifecyclePaused by remember { mutableStateOf(false) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, audioController) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    isLifecyclePaused = true
                    audioController.pause()
                }
                Lifecycle.Event.ON_RESUME -> {
                    isLifecyclePaused = false
                    if (!isHoldPaused) audioController.resume()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Preload the first preview track immediately
    LaunchedEffect(Unit) {
        val firstAudioPage = frozenPages.firstOrNull { !it.previewUrl.isNullOrBlank() }
        firstAudioPage?.previewUrl?.let { preloadUrl ->
            Log.d("SpotlightStoryScreen", "Preloading audio: $preloadUrl")
            audioController.prepare(preloadUrl)
        }
    }

    LaunchedEffect(pagerState.currentPage) {
        val page = frozenPages.getOrNull(pagerState.currentPage)
        val previewUrl = page?.previewUrl

        if (!previewUrl.isNullOrBlank()) {
            if (page is SpotlightStoryPage.TopTrackSetup) {
                audioController.playSetup(previewUrl)
            } else {
                audioController.playHighlight(previewUrl)
            }
            if (isHoldPaused || isLifecyclePaused) {
                audioController.pause()
            }
        } else {
            audioController.fadeOutAndStop()
        }

        val nextAudioUrl = frozenPages
            .drop(pagerState.currentPage + 1)
            .firstOrNull { !it.previewUrl.isNullOrBlank() && it.previewUrl != previewUrl }
            ?.previewUrl
        if (nextAudioUrl != null) {
            audioController.preloadNext(nextAudioUrl)
        }

        val nextPage = frozenPages.getOrNull(pagerState.currentPage + 1)
        val nextArtUrls = storyPageImageUrls(nextPage)
        if (nextArtUrls.isNotEmpty()) {
            val imageLoader = SingletonImageLoader.get(context)
            nextArtUrls.forEach { url ->
                imageLoader.enqueue(
                    ImageRequest.Builder(context)
                        .data(url)
                        .memoryCachePolicy(CachePolicy.ENABLED)
                        .diskCachePolicy(CachePolicy.ENABLED)
                        .build()
                )
            }
        }
    }

    val currentPage = frozenPages.getOrNull(pagerState.currentPage)
    val storyColors = spotlightStoryColors(currentPage)

    val timerPageIndex = remember { mutableIntStateOf(-1) }
    var timerRestartToken by remember { mutableIntStateOf(0) }
    var lastHandledRestartToken by remember { mutableIntStateOf(0) }

    val density = LocalDensity.current
    val dragOffsetY = remember { Animatable(0f) }
    var isDraggingToDismiss by remember { mutableStateOf(false) }
    val dismissThresholdPx = with(density) { 120.dp.toPx() }
    val dismissExitY = with(density) { 900.dp.toPx() }
    var crossedDismissThreshold by remember { mutableStateOf(false) }

    val goToSlide: (Int) -> Unit = { target ->
        val clamped = target.coerceIn(0, frozenPages.lastIndex)
        if (clamped != pagerState.currentPage) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            coroutineScope.launch {
                pagerState.animateScrollToPage(clamped)
            }
        } else {
            currentProgress.floatValue = 0f
            timerRestartToken += 1
        }
    }
    val goToPreviousSlide: () -> Unit = {
        if (pagerState.currentPage > 0) {
            goToSlide(pagerState.currentPage - 1)
        } else {
            currentProgress.floatValue = 0f
            timerRestartToken += 1
        }
    }
    val goToNextSlide: () -> Unit = {
        if (pagerState.currentPage < frozenPages.size - 1) {
            goToSlide(pagerState.currentPage + 1)
        } else {
            onClose()
        }
    }
    val replayStory: () -> Unit = {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        currentProgress.floatValue = 0f
        timerRestartToken += 1
        coroutineScope.launch {
            pagerState.animateScrollToPage(0)
        }
    }

    // Track viewed pages so re-visits skip entrance choreography
    val seenPages = remember { SnapshotStateMap<String, Boolean>() }
    var lastViewedIndex by remember { mutableIntStateOf(0) }
    LaunchedEffect(pagerState.currentPage) {
        if (pagerState.currentPage != lastViewedIndex) {
            frozenPages.getOrNull(lastViewedIndex)?.let { seenPages[it.id] = true }
            lastViewedIndex = pagerState.currentPage
        }
    }

    LaunchedEffect(
        pagerState.currentPage,
        isPaused,
        isHoldPaused,
        isSharing,
        isLifecyclePaused,
        isDraggingToDismiss,
        timerRestartToken,
    ) {
        if (!isPaused && !isHoldPaused && !isSharing && !isLifecyclePaused && !isDraggingToDismiss) {
            if (timerPageIndex.intValue != pagerState.currentPage || lastHandledRestartToken != timerRestartToken) {
                currentProgress.floatValue = 0f
                timerPageIndex.intValue = pagerState.currentPage
                lastHandledRestartToken = timerRestartToken
            }
            runStorySlideTimer(currentProgress)
            if (pagerState.currentPage < frozenPages.size - 1) {
                coroutineScope.launch {
                    pagerState.animateScrollToPage(pagerState.currentPage + 1)
                }
            } else {
                onClose()
            }
        }
    }

    val slideProgressLabel = stringResource(
        R.string.spotlight_story_slide_progress,
        pagerState.currentPage + 1,
        frozenPages.size,
    )
    val actionNextLabel = stringResource(R.string.spotlight_story_action_next)
    val actionPreviousLabel = stringResource(R.string.spotlight_story_action_previous)
    val actionPauseResumeLabel = stringResource(
        if (isPaused || isHoldPaused) R.string.spotlight_story_action_resume else R.string.spotlight_story_action_pause
    )

    val dismissFraction = (dragOffsetY.value / dismissThresholdPx).coerceIn(0f, 1f)
    val backdropScrimAlpha = 1f - 0.55f * dismissFraction

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = backdropScrimAlpha)),
    ) {
        SpotlightStoryPlayerChrome(
            storyPages = frozenPages,
            pagerState = pagerState,
            seenPages = seenPages,
            currentProgress = { currentProgress.floatValue },
            storyColors = storyColors,
            isHoldPaused = isHoldPaused,
            isDraggingToDismiss = isDraggingToDismiss,
            isSharing = isSharing,
            isMuted = isMuted,
            showMuteButton = hasAnyAudio,
            conclusionItemCount = conclusionItemCount.count,
            onToggleMute = { audioController.toggleMute() },
            onClose = onClose,
            onShare = { if (!isSharing) isSharing = true },
            onReplay = replayStory,
            onSelectPage = goToSlide,
            shellModifier = Modifier
                .graphicsLayer {
                    val offset = dragOffsetY.value
                    translationY = offset
                    if (offset > 0f) {
                        val fraction = (offset / dismissThresholdPx).coerceIn(0f, 1f)
                        val scale = 1f - 0.08f * fraction
                        scaleX = scale
                        scaleY = scale
                        clip = true
                        shape = RoundedCornerShape(28.dp * fraction)
                    }
                },
            gestureOverlayModifier = Modifier
                .semantics {
                    contentDescription = slideProgressLabel
                    customActions = listOf(
                        CustomAccessibilityAction(actionNextLabel) {
                            goToNextSlide()
                            true
                        },
                        CustomAccessibilityAction(actionPreviousLabel) {
                            goToPreviousSlide()
                            true
                        },
                        CustomAccessibilityAction(actionPauseResumeLabel) {
                            isPaused = !isPaused
                            true
                        },
                    )
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onPress = {
                            var pausedHere = false
                            val holdJob: Job = coroutineScope.launch {
                                delay(HOLD_PAUSE_THRESHOLD_MS)
                                pausedHere = true
                                isHoldPaused = true
                                audioController.pause()
                            }
                            try {
                                tryAwaitRelease()
                            } finally {
                                holdJob.cancel()
                                if (pausedHere) {
                                    isHoldPaused = false
                                    if (!isLifecyclePaused) audioController.resume()
                                }
                            }
                        },
                        onTap = { offset ->
                            val width = size.width
                            if (offset.x < width * 0.3f) {
                                goToPreviousSlide()
                            } else {
                                goToNextSlide()
                            }
                        },
                    )
                }
                .pointerInput(Unit) {
                    val velocityTracker = VelocityTracker()
                    detectVerticalDragGestures(
                        onDragStart = {
                            velocityTracker.resetTracking()
                            isDraggingToDismiss = true
                            crossedDismissThreshold = false
                        },
                        onVerticalDrag = { change, dragAmount ->
                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                            val next = (dragOffsetY.value + dragAmount).coerceAtLeast(0f)
                            if (!crossedDismissThreshold && next >= dismissThresholdPx) {
                                crossedDismissThreshold = true
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            } else if (crossedDismissThreshold && next < dismissThresholdPx) {
                                crossedDismissThreshold = false
                            }
                            coroutineScope.launch { dragOffsetY.snapTo(next) }
                        },
                        onDragEnd = {
                            val vy = velocityTracker.calculateVelocity().y
                            val shouldDismiss = dragOffsetY.value >= dismissThresholdPx ||
                                (vy >= DISMISS_VELOCITY_THRESHOLD_PX_S && dragOffsetY.value > dismissThresholdPx * 0.35f)
                            isDraggingToDismiss = false
                            if (shouldDismiss) {
                                coroutineScope.launch {
                                    dragOffsetY.animateTo(
                                        targetValue = dismissExitY,
                                        animationSpec = tween(190, easing = FastOutSlowInEasing),
                                    )
                                    onClose()
                                }
                            } else {
                                coroutineScope.launch { dragOffsetY.animateTo(0f) }
                            }
                        },
                        onDragCancel = {
                            isDraggingToDismiss = false
                            coroutineScope.launch { dragOffsetY.animateTo(0f) }
                        },
                    )
                },
        )
    }

    if (isSharing && currentPage != null) {
        val storyChoices = rememberStoryShareChoices(storyColors)
        val storyChoice = rememberStoryShareChoice(storyColors)
        ShareCardSheet(
            onDismiss = { isSharing = false },
            title = stringResource(R.string.spotlight_share_title),
            artworkUrls = storyShareArtwork(currentPage),
            choices = storyChoices,
            initial = storyChoice,
            controls =
                if (currentPage is SpotlightStoryPage.Conclusion) {
                    { enabled ->
                        ShareItemCountDeck(
                            count = conclusionItemCount,
                            onCountChange = { conclusionItemCount = it },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                            label = stringResource(R.string.spotlight_conclusion_items_label),
                            enabled = enabled,
                        )
                    }
                } else {
                    null
                },
        ) { page ->
            StorySharePage(
                storyPage = currentPage,
                colors = storyColors,
                conclusionItemCount = conclusionItemCount.count,
                page = page,
            )
        }
    }
}

/**
 * Stateless visual player shell separating the background, pager, safe insets, and HUD chrome
 * from ExoPlayer lifecycle so it can also be screenshot-tested cleanly.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SpotlightStoryPlayerChrome(
    storyPages: List<SpotlightStoryPage>,
    pagerState: PagerState,
    seenPages: SnapshotStateMap<String, Boolean>?,
    currentProgress: () -> Float,
    storyColors: SpotlightStoryColors,
    isHoldPaused: Boolean,
    isDraggingToDismiss: Boolean,
    isSharing: Boolean,
    isMuted: Boolean,
    showMuteButton: Boolean,
    conclusionItemCount: Int,
    onToggleMute: () -> Unit,
    onClose: () -> Unit,
    onShare: () -> Unit,
    onReplay: () -> Unit,
    onSelectPage: (Int) -> Unit,
    shellModifier: Modifier = Modifier,
    gestureOverlayModifier: Modifier = Modifier,
) {
    val reducedMotion = rememberReducedMotion()
    val currentPage = storyPages.getOrNull(pagerState.currentPage)
    val isLastSlide = pagerState.currentPage == storyPages.lastIndex

    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    // Fade out chrome cleanly during hold-to-pause so the user can inspect art unobstructed
    val hudAlpha by animateFloatAsState(
        targetValue = if (isHoldPaused && !isDraggingToDismiss) 0f else 1f,
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 160),
        label = "hudAlpha",
    )

    BoxWithConstraints(modifier = shellModifier.fillMaxSize()) {
        val isCompactViewport = maxHeight < 640.dp || maxWidth < 340.dp
        val chromeMaxWidth = if (maxWidth >= 560.dp) 540.dp else maxWidth
        val playerFrame = remember(statusTop, navBottom, isCompactViewport) {
            StoryCardFrame(
                top = statusTop + if (isCompactViewport) 76.dp else 92.dp,
                bottom = navBottom + if (isCompactViewport) 88.dp else 112.dp,
            )
        }
        val actionBottomPad = if (isCompactViewport) 30.dp else 44.dp
        val actionButtonHeight = if (isCompactViewport) 44.dp else 50.dp
        val watermarkBottomPad = if (isCompactViewport) 8.dp else 14.dp
        // 1. Visible Content (Background + Pager + Watermark)
        SpotlightStoryBackground(
            primaryColor = storyColors.primary,
            secondaryColor = storyColors.secondary,
            tertiaryColor = storyColors.tertiary,
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    userScrollEnabled = true,
                ) { pageIndex ->
                    val page = storyPages[pageIndex]
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                if (!reducedMotion) {
                                    val pageOffset = (
                                        (pagerState.currentPage - pageIndex) +
                                            pagerState.currentPageOffsetFraction
                                        ).absoluteValue.coerceIn(0f, 1f)
                                    val s = 1f - (0.03f * pageOffset)
                                    scaleX = s
                                    scaleY = s
                                    alpha = 1f - (0.18f * pageOffset)
                                }
                            },
                    ) {
                        CompositionLocalProvider(
                            LocalStorySeenPages provides seenPages,
                            LocalStoryPageId provides page.id,
                            LocalStoryCardFrame provides playerFrame,
                            LocalStorySlideColors provides spotlightStoryColors(page),
                        ) {
                            SpotlightStoryPageContent(
                                page = page,
                                showWatermark = false,
                                conclusionItemCount = conclusionItemCount,
                            )
                        }
                    }
                }

                StoryWatermark(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = watermarkBottomPad)
                        .graphicsLayer { alpha = hudAlpha },
                )
            }
        }

        // 2. Gesture Overlay (Tap left/right, Hold-to-pause, Vertical drag-to-dismiss)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(gestureOverlayModifier),
        )

        // 3. Discreet Top Hold-Paused Pill (leaves center hero completely clear)
        AnimatedVisibility(
            visible = isHoldPaused && !isDraggingToDismiss,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(180)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 26.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .background(Color.Black.copy(alpha = 0.58f), RoundedCornerShape(50))
                    .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(50))
                    .padding(horizontal = 14.dp, vertical = 7.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Pause,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.spotlight_paused),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                )
            }
        }

        // 4. Top Chrome (Progress Segments + Now Playing Pill + Controls)
        Column(
            modifier = Modifier
                .widthIn(max = chromeMaxWidth)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(top = if (isCompactViewport) 6.dp else 10.dp, start = 16.dp, end = 16.dp)
                .align(Alignment.TopCenter)
                .graphicsLayer { alpha = hudAlpha },
        ) {
            StoryProgressRow(
                pageCount = storyPages.size,
                currentPage = pagerState.currentPage,
                progress = currentProgress,
                onSelectPage = onSelectPage,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                // Now Playing Audio Pill
                val trackLabel = currentPage?.previewTrackLabel
                if (!trackLabel.isNullOrBlank() && !currentPage.previewUrl.isNullOrBlank()) {
                    val pillDesc = stringResource(R.string.story_audio_preview_cd, trackLabel)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .widthIn(max = 220.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.32f))
                            .border(0.8.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(50))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .semantics { contentDescription = pillDesc },
                    ) {
                        Icon(
                            imageVector = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.Default.GraphicEq,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = if (isMuted) 0.55f else 0.9f),
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = trackLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = Color.White.copy(alpha = if (isMuted) 0.6f else 0.92f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.width(1.dp))
                }

                // Controls (48.dp minimum accessible touch targets around 38.dp visual circles)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (showMuteButton) {
                        StoryChromeIconButton(
                            onClick = onToggleMute,
                            contentDescription = stringResource(
                                if (isMuted) R.string.spotlight_story_unmute else R.string.spotlight_story_mute
                            ),
                            icon = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                            iconSize = 18.dp,
                        )
                    }

                    StoryChromeIconButton(
                        onClick = onClose,
                        contentDescription = stringResource(R.string.spotlight_recap_close),
                        icon = Icons.Default.Close,
                        iconSize = 20.dp,
                    )
                }
            }
        }

        // 5. Bottom Actions (Solid Ivory Share CTA + Dark Matte Replay on final slide)
        Row(
            modifier = Modifier
                .widthIn(max = chromeMaxWidth)
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = actionBottomPad, start = 20.dp, end = 20.dp)
                .graphicsLayer { alpha = hudAlpha },
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isLastSlide) {
                OutlinedButton(
                    onClick = onReplay,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = Color(0xFF14161D).copy(alpha = 0.72f),
                        contentColor = Color.White,
                    ),
                    contentPadding = PaddingValues(horizontal = if (isCompactViewport) 12.dp else 16.dp, vertical = 0.dp),
                    modifier = Modifier.height(actionButtonHeight),
                ) {
                    Icon(Icons.Default.Replay, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = stringResource(R.string.story_replay),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            Button(
                onClick = onShare,
                enabled = !isSharing,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFFFAF7F2),
                    contentColor = Color(0xFF161412),
                ),
                shape = RoundedCornerShape(50),
                contentPadding = PaddingValues(horizontal = if (isCompactViewport) 16.dp else 24.dp, vertical = 0.dp),
                modifier = Modifier.height(actionButtonHeight),
            ) {
                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(if (isCompactViewport) 6.dp else 10.dp))
                Text(
                    text = stringResource(R.string.spotlight_share_your_story),
                    style = if (isCompactViewport) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun StoryChromeIconButton(
    onClick: () -> Unit,
    contentDescription: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconSize: androidx.compose.ui.unit.Dp,
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClickLabel = contentDescription,
                onClick = onClick,
            )
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .background(Color.Black.copy(alpha = 0.34f), CircleShape)
                .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

private fun storyShareArtwork(page: SpotlightStoryPage?): List<String?> =
    listOfNotNull(
        when (page) {
            is SpotlightStoryPage.TopArtist -> page.topArtistImageUrl
            is SpotlightStoryPage.TopTrackSetup -> page.topSongImageUrl
            is SpotlightStoryPage.TopSongs -> page.topSongImageUrl
            is SpotlightStoryPage.TopAlbum -> page.albumArtUrl
            is SpotlightStoryPage.BingeSession -> page.artistImageUrl
            is SpotlightStoryPage.Conclusion ->
                page.topSongs.firstOrNull()?.imageUrl ?: page.topArtists.firstOrNull()?.imageUrl
            else -> null
        }?.takeIf { it.isNotBlank() }
    )

internal fun storyPageImageUrls(page: SpotlightStoryPage?): List<String> = when (page) {
    is SpotlightStoryPage.TopArtist ->
        listOfNotNull(page.topArtistImageUrl) + page.topArtists.mapNotNull { it.imageUrl }
    is SpotlightStoryPage.TopTrackSetup -> listOfNotNull(page.topSongImageUrl)
    is SpotlightStoryPage.TopSongs ->
        listOfNotNull(page.topSongImageUrl) + page.topSongs.mapNotNull { it.imageUrl }
    is SpotlightStoryPage.TopAlbum -> listOfNotNull(page.albumArtUrl)
    is SpotlightStoryPage.BingeSession -> listOfNotNull(page.artistImageUrl)
    is SpotlightStoryPage.Conclusion ->
        page.topArtists.mapNotNull { it.imageUrl } + page.topSongs.mapNotNull { it.imageUrl }
    else -> emptyList()
}.filter { it.isNotBlank() }.distinct()

@Composable
private fun StorySharePage(
    storyPage: SpotlightStoryPage,
    colors: SpotlightStoryColors,
    conclusionItemCount: Int,
    page: SharePage,
) {
    val frame = remember { StoryCardFrame(top = ShareStorySafeTop, bottom = 56.dp) }
    CompositionLocalProvider(
        LocalStoryCardFrame provides frame,
        LocalStorySlideColors provides colors,
        LocalStoryStaticPreview provides true,
    ) {
        if (page.choice is StoryShareChoice) {
            SpotlightStoryBackground(
                primaryColor = colors.primary,
                secondaryColor = colors.secondary,
                tertiaryColor = colors.tertiary,
            ) {
                SpotlightStoryPageContent(
                    page = storyPage,
                    showWatermark = true,
                    conclusionItemCount = conclusionItemCount,
                )
            }
        } else {
            val palettes = rememberShareCardPalettes(page.card)
            val ink = palettes.ink
            val cardInk =
                if (ink.isDark) {
                    StoryInk.Dark
                } else {
                    StoryInk(
                        ink = ink.textStrong,
                        surface = ink.surface,
                        border = ink.divider,
                        isDark = false,
                    )
                }
            ShareCardSurface(
                card = page.card,
                modifier = Modifier.fillMaxSize(),
                art = storyShareArtwork(storyPage).firstOrNull().asShareArt(),
                brandingBottomPadding = ShareCardBrandingInset,
            ) {
                CompositionLocalProvider(LocalStoryInk provides cardInk) {
                    SpotlightStoryPageContent(
                        page = storyPage,
                        showWatermark = false,
                        conclusionItemCount = conclusionItemCount,
                    )
                }
            }
        }
    }
}

/**
 * Sleek 3dp story progress segments with generous touch targets to jump directly to any slide.
 */
@Composable
private fun StoryProgressRow(
    pageCount: Int,
    currentPage: Int,
    progress: () -> Float,
    onSelectPage: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        repeat(pageCount) { index ->
            val trackAlpha = when {
                index < currentPage -> 0.55f
                index == currentPage -> 0.30f
                else -> 0.18f
            }
            val segmentLabel = stringResource(R.string.story_segment_cd, index + 1, pageCount)

            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(16.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        role = Role.Tab,
                        onClickLabel = segmentLabel,
                        onClick = { onSelectPage(index) },
                    )
                    .semantics { contentDescription = segmentLabel },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = trackAlpha))
                        .drawBehind {
                            val fill = when {
                                index < currentPage -> 1f
                                index == currentPage -> progress()
                                else -> 0f
                            }
                            if (fill > 0f) {
                                drawRoundRect(
                                    color = Color.White,
                                    size = Size(size.width * fill.coerceIn(0f, 1f), size.height),
                                    cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
                                )
                            }
                        },
                )
            }
        }
    }
}
