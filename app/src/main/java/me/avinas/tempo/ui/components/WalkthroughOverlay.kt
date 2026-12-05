package me.avinas.tempo.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import me.avinas.tempo.R
import me.avinas.tempo.data.local.dao.UserPreferencesDao
import me.avinas.tempo.data.local.entities.UserPreferences
import me.avinas.tempo.ui.theme.TempoPrimary
import me.avinas.tempo.ui.theme.rememberReducedMotion
import javax.inject.Inject
import javax.inject.Singleton

enum class WalkthroughStep {
    NONE,
    HOME_SPOTLIGHT,      // "Tap here to view your daily music story"
    STATS_SORT,          // "Tap here to change how your stats are sorted"
    STATS_ITEM_CLICK,    // "Tap an item to see more details"
    HISTORY_FILTER       // "Long press to filter specific content"
}

// CompositionLocal to allow screens to register targets
val LocalWalkthroughController = staticCompositionLocalOf<WalkthroughController> {
    error("No WalkthroughController provided")
}

@Singleton
class WalkthroughController @Inject constructor(
    private val userPreferencesDao: UserPreferencesDao
) {
    private val _currentStep = MutableStateFlow(WalkthroughStep.NONE)
    val currentStep: StateFlow<WalkthroughStep> = _currentStep.asStateFlow()

    private val _targetRect = MutableStateFlow<Rect?>(null)
    val targetRect: StateFlow<Rect?> = _targetRect.asStateFlow()

    // Cache preferences to avoid constant DB reads
    private var cachedPrefs: UserPreferences? = null

    // Register a target's position. Called by onGloballyPositioned.
    // Screens call this constantly when composed, so we only update if needed.
    fun registerTarget(step: WalkthroughStep, coordinates: LayoutCoordinates) {
        if (_currentStep.value == step) {
            val position = coordinates.positionInRoot()
            val size = coordinates.size
            _targetRect.value = Rect(
                offset = position,
                size = Size(size.width.toFloat(), size.height.toFloat())
            )
        }
    }

    private val mutex = kotlinx.coroutines.sync.Mutex()

    // Attempt to start a tutorial. Checks internal conditions.
    suspend fun checkAndTrigger(step: WalkthroughStep) {
        mutex.withLock {
            // Don't interrupt existing
            if (_currentStep.value != WalkthroughStep.NONE) return@withLock
            
            if (cachedPrefs == null) {
                cachedPrefs = userPreferencesDao.getSync() ?: UserPreferences()
            }
            
            val shouldShow = when (step) {
                WalkthroughStep.HOME_SPOTLIGHT -> !(cachedPrefs?.hasSeenSpotlightTutorial ?: false)
                WalkthroughStep.STATS_SORT -> !(cachedPrefs?.hasSeenStatsSortTutorial ?: false)
                WalkthroughStep.STATS_ITEM_CLICK -> {
                    // Dependency: Only show Item Click if Sort is done (optional logic, keeping simple for now)
                    !(cachedPrefs?.hasSeenStatsItemClickTutorial ?: false)
                }
                WalkthroughStep.HISTORY_FILTER -> !(cachedPrefs?.hasSeenHistoryCoachMark ?: false)
                WalkthroughStep.NONE -> false
            }

            if (shouldShow) {
                _currentStep.value = step
            }
        }
    }
    // Scope for background tasks (fire-and-forget UI updates)
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main + kotlinx.coroutines.SupervisorJob())

    // Non-suspend helper for UI callbacks
    fun dismiss() {
        scope.launch {
            dismissCurrent()
        }
    }

    // Dismiss logic.
    // If 'completed' is true, we mark it as seen in DB.
    // If 'completed' is false (skipped), we ALSO mark it as seen (per "Dismiss forever" rule).
    suspend fun dismissCurrent() {
        val finishingStep = _currentStep.value
        if (finishingStep == WalkthroughStep.NONE) return

        // Persist dismissal state so the walkthrough step never re-prompts
        val current = userPreferencesDao.getSync() ?: UserPreferences()
        val updated = when (finishingStep) {
            WalkthroughStep.HOME_SPOTLIGHT -> current.copy(hasSeenSpotlightTutorial = true)
            WalkthroughStep.STATS_SORT -> current.copy(hasSeenStatsSortTutorial = true)
            WalkthroughStep.STATS_ITEM_CLICK -> current.copy(hasSeenStatsItemClickTutorial = true)
            WalkthroughStep.HISTORY_FILTER -> current.copy(hasSeenHistoryCoachMark = true)
            WalkthroughStep.NONE -> current
        }
        userPreferencesDao.upsert(updated)
        cachedPrefs = updated
        
        // Reset state
        _currentStep.value = WalkthroughStep.NONE
        _targetRect.value = null
    }
}

@Composable
fun WalkthroughOverlay(
    controller: WalkthroughController,
    content: @Composable () -> Unit
) {
    val currentStep by controller.currentStep.collectAsState()
    val targetRect by controller.targetRect.collectAsState()
    val scope = rememberCoroutineScope()
    
    // Provide the controller to children
    CompositionLocalProvider(LocalWalkthroughController provides controller) {
        Box(modifier = Modifier.fillMaxSize()) {
            content()
            
            // The Overlay
            if (currentStep != WalkthroughStep.NONE && targetRect != null) {
                SpotlightLayer(
                    rect = targetRect!!,
                    step = currentStep,
                    onBackgroundClick = {
                        // User tapped outside -> Dismiss forever (Skip)
                        // Using Launch here because onBackgroundClick is a callback
                        scope.launch { 
                            controller.dismissCurrent()
                        }
                    }
                )
            }
        }
    }
}

@Composable
fun SpotlightLayer(
    rect: Rect,
    step: WalkthroughStep,
    onBackgroundClick: () -> Unit
) {
    BackHandler(enabled = true) { onBackgroundClick() }

    val density = LocalDensity.current
    val reducedMotion = rememberReducedMotion()

    val transition = updateTransition(targetState = true, label = "SpotlightEntry")
    val alpha by transition.animateFloat(
        transitionSpec = { if (reducedMotion) snap() else tween(220) },
        label = "alpha"
    ) { if (it) 1f else 0f }

    val pulseAlpha: Float = if (reducedMotion) {
        0.7f
    } else {
        val infiniteTransition = rememberInfiniteTransition(label = "Pulse")
        val animated by infiniteTransition.animateFloat(
            initialValue = 0.45f,
            targetValue = 0.90f,
            animationSpec = infiniteRepeatable(
                animation = tween(1500, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "PulseAlpha"
        )
        animated
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(999f) // Top of everything
    ) {
        // 1. The Dark Background (With Hole)
        val bgColor = Color.Black.copy(alpha = 0.8f * alpha)
        val interactionSource = remember { MutableInteractionSource() }

        // Top
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(with(density) { rect.top.toDp().coerceAtLeast(0.dp) })
                .background(bgColor)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onBackgroundClick
                )
        )

        // Bottom
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = with(density) { rect.bottom.toDp().coerceAtLeast(0.dp) })
                .fillMaxHeight()
                .background(bgColor)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onBackgroundClick
                )
        )

        // Left
        Box(
            modifier = Modifier
                .width(with(density) { rect.left.toDp().coerceAtLeast(0.dp) })
                .height(with(density) { rect.height.toDp().coerceAtLeast(0.dp) })
                .offset { IntOffset(0, rect.top.toInt()) }
                .background(bgColor)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onBackgroundClick
                )
        )

        // Right
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = with(density) { rect.right.toDp().coerceAtLeast(0.dp) })
                .height(with(density) { rect.height.toDp().coerceAtLeast(0.dp) })
                .offset { IntOffset(0, rect.top.toInt()) }
                .background(bgColor)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onBackgroundClick
                )
        )

        // 2. Rounded highlight frame hugging the target card (passes touches through)
        Canvas(modifier = Modifier.fillMaxSize()) {
            val padPx = 6.dp.toPx()
            val cornerPx = 24.dp.toPx()
            drawRoundRect(
                color = TempoPrimary,
                topLeft = Offset(rect.left - padPx, rect.top - padPx),
                size = Size(rect.width + padPx * 2, rect.height + padPx * 2),
                cornerRadius = CornerRadius(cornerPx, cornerPx),
                style = Stroke(width = 2.5.dp.toPx()),
                alpha = pulseAlpha * alpha
            )
        }

        // 3. Instruction Text clamped safely within viewport bounds
        val isTopHalf = rect.center.y < (this.constraints.maxHeight / 2)
        val minTopPx = with(density) { 48.dp.toPx() }
        val maxBottomPx = (this.constraints.maxHeight - with(density) { 140.dp.toPx() }).coerceAtLeast(minTopPx)
        val rawOffsetY = if (isTopHalf) {
            rect.bottom + with(density) { 24.dp.toPx() }
        } else {
            rect.top - with(density) { 110.dp.toPx() }
        }
        val clampedOffsetY = rawOffsetY.coerceIn(minTopPx, maxBottomPx)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(0, clampedOffsetY.toInt()) }
                .padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = getInstructionText(step),
                style = MaterialTheme.typography.titleLarge,
                color = Color.White,
                textAlign = TextAlign.Center,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 8.dp)
            )
            Text(
                text = getSubInstructionText(step),
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.78f),
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
fun getInstructionText(step: WalkthroughStep): String = when (step) {
    WalkthroughStep.HOME_SPOTLIGHT -> stringResource(R.string.walkthrough_spotlight_title)
    WalkthroughStep.STATS_SORT -> stringResource(R.string.walkthrough_stats_sort_title)
    WalkthroughStep.STATS_ITEM_CLICK -> stringResource(R.string.walkthrough_stats_item_title)
    WalkthroughStep.HISTORY_FILTER -> stringResource(R.string.walkthrough_history_filter_title)
    WalkthroughStep.NONE -> ""
}

@Composable
fun getSubInstructionText(step: WalkthroughStep): String = when (step) {
    WalkthroughStep.HOME_SPOTLIGHT -> stringResource(R.string.walkthrough_spotlight_subtitle)
    WalkthroughStep.STATS_SORT -> stringResource(R.string.walkthrough_stats_sort_subtitle)
    WalkthroughStep.STATS_ITEM_CLICK -> stringResource(R.string.walkthrough_stats_item_subtitle)
    WalkthroughStep.HISTORY_FILTER -> stringResource(R.string.walkthrough_history_filter_subtitle)
    WalkthroughStep.NONE -> ""
}
