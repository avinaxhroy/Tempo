package me.avinas.tempo.ui.spotlight

import android.util.Log
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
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
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.material.icons.filled.PlayArrow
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import me.avinas.tempo.ui.components.ShareBackdropStyle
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
                    if (!isPaused && !isHoldPaused && !isSharing) audioController.resume()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(isPaused, isHoldPaused, isSharing, isLifecyclePaused) {
        if (isPaused || isHoldPaused || isSharing || isLifecyclePaused) {
            audioController.pause()
        } else {
            audioController.resume()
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
    var activeDragY by remember { mutableFloatStateOf(0f) }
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
        }
        // Final Conclusion slide stays open calmly until explicitly closed, replayed, or shared.
    }
    val replayStory: () -> Unit = {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        isPaused = false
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
        pagerState.isScrollInProgress,
        isPaused,
        isHoldPaused,
        isSharing,
        isLifecyclePaused,
        isDraggingToDismiss,
        timerRestartToken,
    ) {
        if (!isPaused && !isHoldPaused && !isSharing && !isLifecyclePaused && !isDraggingToDismiss && !pagerState.isScrollInProgress) {
            if (timerPageIndex.intValue != pagerState.currentPage || lastHandledRestartToken != timerRestartToken) {
                currentProgress.floatValue = 0f
                timerPageIndex.intValue = pagerState.currentPage
                lastHandledRestartToken = timerRestartToken
            }
            if (pagerState.currentPage < frozenPages.size - 1) {
                runStorySlideTimer(currentProgress)
                coroutineScope.launch {
                    pagerState.animateScrollToPage(pagerState.currentPage + 1)
                }
            } else {
                currentProgress.floatValue = 1f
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

    val displayedDragY = if (isDraggingToDismiss) activeDragY else dragOffsetY.value
    val dismissFraction = (displayedDragY / dismissThresholdPx).coerceIn(0f, 1f)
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
            isPaused = isPaused,
            onTogglePause = { isPaused = !isPaused },
            isMotionPaused = isPaused || isHoldPaused || isSharing || isLifecyclePaused,
            shellModifier = Modifier
                .graphicsLayer {
                    val offset = if (isDraggingToDismiss) activeDragY else dragOffsetY.value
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
                    liveRegion = LiveRegionMode.Polite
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
                            }
                            try {
                                tryAwaitRelease()
                            } finally {
                                holdJob.cancel()
                                if (pausedHere) {
                                    isHoldPaused = false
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
                            activeDragY = dragOffsetY.value
                            isDraggingToDismiss = true
                            crossedDismissThreshold = false
                        },
                        onVerticalDrag = { change, dragAmount ->
                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                            val next = (activeDragY + dragAmount).coerceAtLeast(0f)
                            if (!crossedDismissThreshold && next >= dismissThresholdPx) {
                                crossedDismissThreshold = true
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            } else if (crossedDismissThreshold && next < dismissThresholdPx) {
                                crossedDismissThreshold = false
                            }
                            activeDragY = next
                        },
                        onDragEnd = {
                            val vy = velocityTracker.calculateVelocity().y
                            val endY = activeDragY
                            val shouldDismiss = endY >= dismissThresholdPx ||
                                (vy >= DISMISS_VELOCITY_THRESHOLD_PX_S && endY > dismissThresholdPx * 0.35f)
                            coroutineScope.launch {
                                dragOffsetY.snapTo(endY)
                                isDraggingToDismiss = false
                                if (shouldDismiss) {
                                    dragOffsetY.animateTo(
                                        targetValue = dismissExitY,
                                        animationSpec = tween(190, easing = FastOutSlowInEasing),
                                    )
                                    onClose()
                                } else {
                                    dragOffsetY.animateTo(0f)
                                }
                            }
                        },
                        onDragCancel = {
                            val endY = activeDragY
                            coroutineScope.launch {
                                dragOffsetY.snapTo(endY)
                                isDraggingToDismiss = false
                                dragOffsetY.animateTo(0f)
                            }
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
    isPaused: Boolean = false,
    onTogglePause: (() -> Unit)? = null,
    isMotionPaused: Boolean = isPaused || isHoldPaused || isSharing,
) {
    val reducedMotion = rememberReducedMotion()
    val currentPage = storyPages.getOrNull(pagerState.currentPage)
    val isLastSlide = pagerState.currentPage == storyPages.lastIndex

    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    // Dim top/bottom controls lightly during hold-to-pause so artwork stays clear without losing navigation cues
    val hudAlpha by animateFloatAsState(
        targetValue = if (isHoldPaused && !isDraggingToDismiss) 0.48f else 1f,
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 160),
        label = "hudAlpha",
    )

    BoxWithConstraints(modifier = shellModifier.fillMaxSize()) {
        val isCompactViewport = maxHeight < 640.dp || maxWidth < 340.dp
        val chromeMaxWidth = if (maxWidth >= 600.dp) 680.dp else maxWidth
        val playerFrame = remember(statusTop, navBottom, isCompactViewport) {
            StoryCardFrame(
                top = statusTop + if (isCompactViewport) 72.dp else 80.dp,
                bottom = navBottom + if (isCompactViewport) 94.dp else 112.dp,
            )
        }
        val actionBottomPad = if (isCompactViewport) 30.dp else 44.dp
        val actionButtonHeight = if (isCompactViewport) 44.dp else 50.dp
        val watermarkBottomPad = if (isCompactViewport) 8.dp else 14.dp
        // 1. Visible Content (Background + Pager + Watermark)
        CompositionLocalProvider(LocalStoryMotionPaused provides isMotionPaused) {
            SpotlightStoryBackground(
                primaryColor = storyColors.primary,
                secondaryColor = storyColors.secondary,
                tertiaryColor = storyColors.tertiary,
                paused = isMotionPaused,
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxSize(),
                        userScrollEnabled = true,
                    ) { pageIndex ->
                        val page = storyPages[pageIndex]
                        val isPageActive =
                            pageIndex == pagerState.currentPage || pageIndex == pagerState.targetPage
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
                                LocalStoryPageActive provides isPageActive,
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
        }

        // 2. Gesture Overlay (Tap left/right, Hold-to-pause, Vertical drag-to-dismiss)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(gestureOverlayModifier),
        )

        // 3. Discreet Paused Pill (shows on hold-to-pause or explicit Pause toggle)
        AnimatedVisibility(
            visible = (isHoldPaused || isPaused) && !isDraggingToDismiss,
            enter = if (reducedMotion) androidx.compose.animation.EnterTransition.None else fadeIn(tween(140)),
            exit = if (reducedMotion) androidx.compose.animation.ExitTransition.None else fadeOut(tween(160)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 34.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .background(Color.Black.copy(alpha = 0.68f), RoundedCornerShape(50))
                    .border(1.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(50))
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Pause,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(13.dp),
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = stringResource(R.string.spotlight_paused),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                )
            }
        }

        // 4. Top Chrome (Progress Segments + Inline Now Playing + Controls)
        Column(
            modifier = Modifier
                .widthIn(max = chromeMaxWidth)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(top = if (isCompactViewport) 4.dp else 8.dp, start = 14.dp, end = 14.dp)
                .align(Alignment.TopCenter),
        ) {
            StoryProgressRow(
                pageCount = storyPages.size,
                currentPage = pagerState.currentPage,
                progress = currentProgress,
                onSelectPage = onSelectPage,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { alpha = hudAlpha },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                // Interactive Now Playing track credit (borderless inline text + animated equalizer bars; tap toggles mute)
                val trackLabel = currentPage?.previewTrackLabel
                if (!trackLabel.isNullOrBlank() && !currentPage.previewUrl.isNullOrBlank()) {
                    val pillDesc = stringResource(R.string.story_mute_toggle_cd, trackLabel)
                    val trackShadow = Shadow(
                        color = Color.Black.copy(alpha = 0.55f),
                        offset = Offset(0f, 1.5f),
                        blurRadius = 6f,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .weight(1f)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Button,
                                onClickLabel = pillDesc,
                                onClick = onToggleMute,
                            )
                            .padding(vertical = 6.dp, horizontal = 2.dp)
                            .semantics { contentDescription = pillDesc },
                    ) {
                        if (isMuted) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.VolumeOff,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.68f),
                                modifier = Modifier.size(14.dp),
                            )
                        } else {
                            StoryAudioEqualizerBars(
                                active = !isMotionPaused && !reducedMotion,
                                modifier = Modifier.size(width = 14.dp, height = 13.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = trackLabel,
                            style = MaterialTheme.typography.labelSmall.copy(shadow = trackShadow),
                            fontWeight = FontWeight.Medium,
                            color = Color.White.copy(alpha = if (isMuted) 0.72f else 0.96f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                } else {
                    Spacer(modifier = Modifier.weight(1f))
                }

                // Controls row: Pause/Play + Mute + Close
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (onTogglePause != null) {
                        StoryChromeIconButton(
                            onClick = onTogglePause,
                            contentDescription = stringResource(
                                if (isPaused) R.string.story_play_cd else R.string.story_pause_cd
                            ),
                            icon = if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                            iconSize = 18.dp,
                        )
                    }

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
                        contentDescription = stringResource(R.string.story_close_cd),
                        icon = Icons.Default.Close,
                        iconSize = 20.dp,
                    )
                }
            }
        }

        // 5. Bottom Actions (Stable centered layout: Replay + Ivory Share CTA on last slide)
        Row(
            modifier = Modifier
                .widthIn(max = chromeMaxWidth.coerceAtMost(460.dp))
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = actionBottomPad, start = 20.dp, end = 20.dp)
                .graphicsLayer { alpha = hudAlpha },
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isLastSlide) {
                OutlinedButton(
                    onClick = onReplay,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(0.6.dp, Color.White.copy(alpha = 0.18f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = Color.White.copy(alpha = 0.11f),
                        contentColor = Color.White,
                    ),
                    contentPadding = PaddingValues(horizontal = if (isCompactViewport) 14.dp else 18.dp, vertical = 0.dp),
                    modifier = Modifier.height(actionButtonHeight),
                ) {
                    Icon(Icons.Default.Replay, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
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
                contentPadding = PaddingValues(horizontal = if (isCompactViewport) 18.dp else 26.dp, vertical = 0.dp),
                modifier = Modifier
                    .height(actionButtonHeight)
                    .then(if (isLastSlide) Modifier.weight(1f, fill = false) else Modifier),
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
private fun StoryAudioEqualizerBars(
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    val isAnimated = active && !me.avinas.tempo.ui.components.LocalInCaptureContext.current && !LocalStoryStaticPreview.current
    val (b1, b2, b3) = if (isAnimated) {
        val transition = rememberInfiniteTransition(label = "eq")
        val v1 by transition.animateFloat(
            initialValue = 0.3f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(420), RepeatMode.Reverse),
            label = "eq1",
        )
        val v2 by transition.animateFloat(
            initialValue = 0.9f,
            targetValue = 0.25f,
            animationSpec = infiniteRepeatable(tween(520), RepeatMode.Reverse),
            label = "eq2",
        )
        val v3 by transition.animateFloat(
            initialValue = 0.45f,
            targetValue = 0.95f,
            animationSpec = infiniteRepeatable(tween(360), RepeatMode.Reverse),
            label = "eq3",
        )
        Triple(v1, v2, v3)
    } else {
        Triple(0.5f, 0.85f, 0.6f)
    }

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.Bottom,
    ) {
        listOf(b1, b2, b3).forEach { fraction ->
            Box(
                modifier = Modifier
                    .width(2.5.dp)
                    .height((12f * fraction).dp.coerceAtLeast(3.dp))
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.92f)),
            )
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
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.9f else 1f,
        animationSpec = tween(durationMillis = 90),
        label = "chromeBtnScale",
    )
    Box(
        modifier = Modifier
            .size(width = 42.dp, height = 40.dp)
            .clickable(
                interactionSource = interactionSource,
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
                .size(34.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clip(CircleShape)
                .background(Color.White.copy(alpha = if (isPressed) 0.22f else 0.11f), CircleShape)
                .border(0.6.dp, Color.White.copy(alpha = 0.16f), CircleShape),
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
internal fun StorySharePage(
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
            val cornerScale = if (ink.cardShape == RoundedCornerShape(0.dp)) 0.15f else 1f
            val isBusyBackdrop = ink.overScene ||
                page.card.background != null ||
                ink.backdrop in setOf(
                    ShareBackdropStyle.DITHER_FIELD,
                    ShareBackdropStyle.ASCII_ARTWORK,
                    ShareBackdropStyle.FLUTED_GLASS,
                    ShareBackdropStyle.SUN_WASH,
                )
            val backdropRef = if (page.card.motion != null) {
                palettes.scene.background
            } else {
                ink.gradient.getOrNull(ink.gradient.size / 2) ?: ink.gradient.lastOrNull()
                    ?: if (ink.isDark) Color(0xFF141822) else Color(0xFFF2EDE4)
            }
            val cardInk =
                if (ink.isDark) {
                    StoryInk(
                        ink = ink.textPrimary,
                        surface = ink.surface,
                        border = ink.divider,
                        isDark = true,
                        backdropReference = backdropRef,
                        overScene = isBusyBackdrop,
                        headlineWeight = ink.headlineWeight,
                        cornerRadiusScale = cornerScale,
                        useMonoMeta = ink.monoMeta,
                    )
                } else {
                    StoryInk(
                        ink = ink.textStrong,
                        surface = Color.White.copy(alpha = if (isBusyBackdrop) 0.84f else 0.72f),
                        border = ink.divider,
                        isDark = false,
                        paperReference = ink.gradient.lastOrNull() ?: Color(0xFFF2EDE4),
                        backdropReference = backdropRef,
                        overScene = isBusyBackdrop,
                        headlineWeight = ink.headlineWeight,
                        cornerRadiusScale = cornerScale,
                        useMonoMeta = ink.monoMeta,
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
                    .semantics {
                        contentDescription = segmentLabel
                        selected = index == currentPage
                    },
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
