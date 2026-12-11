package me.avinas.tempo.ui.onboarding

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.avinas.tempo.R
import me.avinas.tempo.ui.design.AuroraBackground
import me.avinas.tempo.ui.design.GhostButton
import me.avinas.tempo.ui.design.TempoShapes
import me.avinas.tempo.ui.design.TempoSpace
import me.avinas.tempo.ui.design.TempoType
import me.avinas.tempo.ui.design.readingColumn
import me.avinas.tempo.ui.theme.Tempo
import me.avinas.tempo.ui.theme.rememberReducedMotion

// The onboarding kit: one page frame for the three numbered steps after Welcome, and one motion
// language for the whole flow.
//
// Motion: the chrome (Aurora, top bar, action bar) stays put while the page's blocks leave and
// arrive in the direction of travel, led by the stage, 55ms apart, on Material's emphasized
// curves. Things you touch use springs. Reduced motion turns all of it into a plain crossfade.

/** Number of steps after Welcome: how it works, setup, your history. */
const val OnboardingStepCount = 3

internal val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
internal val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

/** The step transition's scope, so a page's blocks can animate their own enter and exit. */
val LocalOnboardingScope: ProvidableCompositionLocal<AnimatedVisibilityScope?> = compositionLocalOf { null }

/** True while moving forward through the flow; pages enter from the right, or the left going back. */
val LocalOnboardingForward: ProvidableCompositionLocal<Boolean> = compositionLocalOf { true }

/** Provides the step transition's scope and direction to the page inside it. */
@Composable
fun OnboardingStepHost(scope: AnimatedVisibilityScope, forward: Boolean, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalOnboardingScope provides scope, LocalOnboardingForward provides forward, content = content)
}

/**
 * One onboarding step: a top bar with back and the progress line, then a [stage] (the visual that
 * shows the step instead of describing it), a centred headline with one serif word, one sentence,
 * a little [content], and an action bar pinned above the system bar with the step's one primary
 * action and an optional quiet way out. Inside the flow the host draws the Aurora once, so it
 * never restarts between steps; on its own (tests, previews) the page draws its own.
 */
@Composable
fun OnboardingPage(
    step: Int,
    headline: AnnotatedString,
    primaryLabel: String,
    onPrimary: () -> Unit,
    modifier: Modifier = Modifier,
    lead: String? = null,
    onBack: (() -> Unit)? = null,
    backEnabled: Boolean = true,
    primaryEnabled: Boolean = true,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
    stage: (@Composable () -> Unit)? = null,
    scrollState: ScrollState = rememberScrollState(),
    overlay: @Composable BoxScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val c = Tempo.colors
    val margin = TempoSpace.screenMargin()
    val standalone = LocalOnboardingScope.current == null
    Box(modifier.fillMaxSize().then(if (standalone) Modifier.background(c.bg) else Modifier)) {
        if (standalone) AuroraBackground()
        Column(Modifier.fillMaxSize()) {
            Chrome { OnboardingBar(step = step, onBack = onBack, backEnabled = backEnabled) }
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(Modifier.readingColumn(margin), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (stage != null) {
                        Spacer(Modifier.height(8.dp))
                        Reveal(0) { stage() }
                        Spacer(Modifier.height(28.dp))
                    }
                    Reveal(1) {
                        Text(
                            headline,
                            style = TempoType.headline,
                            color = c.textPrimary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().semantics { heading() },
                        )
                    }
                    if (lead != null) {
                        Reveal(2) {
                            AnimatedContent(
                                targetState = lead,
                                transitionSpec = {
                                    (fadeIn(tween(260, delayMillis = 80)) + slideInVertically(tween(320, delayMillis = 80, easing = EmphasizedDecelerate)) { it / 4 }) togetherWith
                                        fadeOut(tween(120))
                                },
                                label = "onbLead",
                            ) { text ->
                                Text(
                                    text,
                                    style = TempoType.body.copy(fontSize = 16.sp, lineHeight = 23.sp),
                                    color = c.textSecondary,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp, start = 12.dp, end = 12.dp),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                    content()
                    Spacer(Modifier.height(16.dp))
                }
            }
            Chrome {
                OnboardingActionBar(
                    primaryLabel = primaryLabel,
                    onPrimary = onPrimary,
                    primaryEnabled = primaryEnabled,
                    secondaryLabel = secondaryLabel,
                    onSecondary = onSecondary,
                    showEdge = { scrollState.canScrollForward },
                )
            }
        }
        overlay()
    }
}

/**
 * Chrome that is the same on every step. On a step change the outgoing copy disappears at once
 * and the incoming copy is already in place, so the bar and button read as one object that stays.
 */
@Composable
private fun Chrome(content: @Composable () -> Unit) {
    val scope = LocalOnboardingScope.current
    if (scope == null || rememberReducedMotion()) {
        content()
        return
    }
    val leaving = scope.transition.targetState == EnterExitState.PostExit
    Box(Modifier.graphicsLayer { alpha = if (leaving) 0f else 1f }) { content() }
}

/**
 * Back on the left, then the progress line: one segment per step. On arrival the current segment
 * fills from the left (or the next one drains, going back) and the step number rolls. TalkBack
 * reads it as one "Step 2 of 3".
 */
@Composable
private fun OnboardingBar(step: Int, onBack: (() -> Unit)?, backEnabled: Boolean) {
    val c = Tempo.colors
    val reducedMotion = rememberReducedMotion()
    val forward = LocalOnboardingForward.current
    val arriving = LocalOnboardingScope.current?.let { remember { it.transition.currentState == EnterExitState.PreEnter } } ?: false
    val backLabel = stringResource(R.string.onboarding_back)
    val progressLabel = stringResource(R.string.onboarding_step_progress, step, OnboardingStepCount)
    Row(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .height(56.dp)
            .padding(start = 4.dp, end = TempoSpace.screenMargin()),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            val alpha by animateFloatAsState(if (backEnabled) 1f else 0.4f, tween(200), label = "onbBack")
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .graphicsLayer { this.alpha = alpha }
                    .clickable(enabled = backEnabled, role = Role.Button, onClick = onBack)
                    .semantics { contentDescription = backLabel },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, tint = c.textPrimary, modifier = Modifier.size(22.dp))
            }
        } else {
            Spacer(Modifier.width(48.dp))
        }
        Spacer(Modifier.width(12.dp))
        Row(
            Modifier
                .weight(1f)
                .clearAndSetSemantics { contentDescription = progressLabel },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (index in 1..OnboardingStepCount) {
                    val target = if (index <= step) 1f else 0f
                    val start = when {
                        reducedMotion || !arriving -> target
                        forward -> if (index < step) 1f else 0f
                        else -> if (index <= step + 1) 1f else 0f
                    }
                    val fill = remember { Animatable(start) }
                    LaunchedEffect(target) { fill.animateTo(target, tween(560, delayMillis = 140, easing = EmphasizedDecelerate)) }
                    Box(
                        Modifier
                            .weight(1f)
                            .height(3.dp)
                            .clip(CircleShape)
                            .background(c.surface3)
                            .drawBehind {
                                drawRoundRect(c.accent, size = Size(size.width * fill.value, size.height), cornerRadius = CornerRadius(size.height / 2))
                            },
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            val stepText: @Composable () -> Unit = { Text("$step / $OnboardingStepCount", style = TempoType.captionNum, color = c.textTertiary) }
            if (arriving && !reducedMotion) {
                val roll = remember { Animatable(0f) }
                LaunchedEffect(Unit) { roll.animateTo(1f, tween(380, delayMillis = 160, easing = EmphasizedDecelerate)) }
                val shift = with(LocalDensity.current) { 10.dp.toPx() }
                Box(Modifier.graphicsLayer { alpha = roll.value; translationY = (1f - roll.value) * shift * if (forward) 1f else -1f }) { stepText() }
            } else {
                stepText()
            }
        }
    }
}

/** The pinned bottom of every step. A hairline shows only while content continues under it. */
@Composable
fun OnboardingActionBar(
    primaryLabel: String,
    onPrimary: () -> Unit,
    modifier: Modifier = Modifier,
    primaryEnabled: Boolean = true,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
    showEdge: () -> Boolean = { false },
) {
    val c = Tempo.colors
    val margin = TempoSpace.screenMargin()
    val edge by animateFloatAsState(if (showEdge()) 1f else 0f, tween(180), label = "onbEdge")
    Column(modifier.fillMaxWidth().navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(1.dp).graphicsLayer { alpha = edge }.background(c.hairline))
        Column(
            Modifier.readingColumn(margin).padding(top = 12.dp, bottom = if (secondaryLabel != null) 4.dp else 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            OnboardingButton(primaryLabel, onPrimary, Modifier.fillMaxWidth(), enabled = primaryEnabled)
            if (secondaryLabel != null && onSecondary != null) {
                Spacer(Modifier.height(4.dp))
                AnimatedContent(
                    targetState = secondaryLabel,
                    transitionSpec = { fadeIn(tween(220, delayMillis = 60)) togetherWith fadeOut(tween(120)) },
                    label = "onbSecondary",
                ) { label -> GhostButton(label, onSecondary, Modifier.height(48.dp), color = c.textSecondary) }
            }
        }
    }
}

/**
 * The flow's primary button: dips to 96% under the finger and springs back with a light haptic.
 * When its label changes in place (Setup moving to the next switch) the new words roll up.
 */
@Composable
fun OnboardingButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val c = Tempo.colors
    val haptic = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val reducedMotion = rememberReducedMotion()
    val scale by animateFloatAsState(
        if (pressed && !reducedMotion) 0.96f else 1f,
        if (pressed) tween(90) else spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
        label = "onbPress",
    )
    val fill by animateColorAsState(if (enabled) c.accent else c.surface3, tween(220), label = "onbFill")
    Box(
        modifier
            .height(52.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(TempoShapes.full)
            .background(fill)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = text,
            transitionSpec = {
                (slideInVertically(tween(320, easing = EmphasizedDecelerate)) { it } + fadeIn(tween(200))) togetherWith
                    (slideOutVertically(tween(180, easing = EmphasizedAccelerate)) { -it } + fadeOut(tween(140))) using SizeTransform(clip = true)
            },
            label = "onbButtonLabel",
        ) { label ->
            Text(
                label,
                style = TempoType.bodyStrong.copy(fontWeight = FontWeight.SemiBold),
                color = if (enabled) c.onAccent else c.textTertiary,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
        }
    }
}

/**
 * Step marker for a checklist row: the number in a ring that breathes while it is the current
 * step, a check that springs in once it is done, and a warning ring when it was skipped but matters.
 */
enum class MarkerState { Waiting, Current, Done, Missed }

@Composable
fun StepMarker(number: Int, state: MarkerState, modifier: Modifier = Modifier) {
    val c = Tempo.colors
    val reducedMotion = rememberReducedMotion()
    val ring by animateColorAsState(
        when (state) {
            MarkerState.Waiting -> c.hairlineStrong
            MarkerState.Current -> c.accent
            MarkerState.Done -> c.positive
            MarkerState.Missed -> c.warning
        },
        tween(320),
        label = "markerRing",
    )
    Box(modifier.size(28.dp), contentAlignment = Alignment.Center) {
        if (state == MarkerState.Current && !reducedMotion) {
            val breath by rememberInfiniteTransition(label = "markerBreath").animateFloat(
                0f,
                1f,
                infiniteRepeatable(tween(1600, easing = FastOutSlowInEasing), RepeatMode.Restart),
                label = "markerBreathValue",
            )
            Box(
                Modifier
                    .size(28.dp)
                    .graphicsLayer {
                        val s = 1f + 0.45f * breath
                        scaleX = s
                        scaleY = s
                        alpha = 0.45f * (1f - breath)
                    }
                    .border(1.5.dp, c.accent, CircleShape),
            )
        }
        Box(Modifier.size(28.dp).clip(CircleShape).border(1.5.dp, ring, CircleShape), contentAlignment = Alignment.Center) {
            AnimatedContent(
                targetState = state == MarkerState.Done,
                transitionSpec = {
                    (scaleIn(spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMediumLow), initialScale = 0.3f) + fadeIn(tween(120))) togetherWith
                        (scaleOut(tween(120), targetScale = 0.6f) + fadeOut(tween(100)))
                },
                label = "markerContent",
            ) { done ->
                if (done) {
                    Icon(Icons.Rounded.Check, null, tint = c.positive, modifier = Modifier.size(16.dp))
                } else {
                    Text(
                        "$number",
                        style = TempoType.captionNum.copy(fontWeight = FontWeight.SemiBold),
                        color = if (state == MarkerState.Current) c.textPrimary else c.textSecondary,
                    )
                }
            }
        }
    }
}

/**
 * One block of a page. Inside the flow it slides in from the side you're travelling towards
 * (32dp, 480ms emphasized decelerate, 55ms after the block before it, starting once the old page
 * has gone) and slips out the other way (16dp, 160ms accelerate) when you leave. On a page's first appearance without a transition
 * (app start, tests) it fades up 6dp instead. Reduced motion shows it as is.
 */
@OptIn(ExperimentalAnimationApi::class)
@Composable
fun Reveal(order: Int, content: @Composable () -> Unit) {
    if (rememberReducedMotion()) {
        Box { content() }
        return
    }
    val scope = LocalOnboardingScope.current
    val forward = LocalOnboardingForward.current
    val density = LocalDensity.current
    val shift = with(density) { 32.dp.roundToPx() }
    val delay = 150 + order * 55
    val arriving = scope?.let { remember { it.transition.currentState == EnterExitState.PreEnter } } ?: false
    val fallback = remember { Animatable(if (arriving) 1f else 0f) }
    LaunchedEffect(Unit) { if (!arriving) fallback.animateTo(1f, tween(420, delayMillis = delay, easing = EmphasizedDecelerate)) }
    val rise = with(density) { 6.dp.toPx() }
    val base = Modifier.graphicsLayer { alpha = fallback.value; translationY = (1f - fallback.value) * rise }
    if (scope == null) {
        Box(base) { content() }
        return
    }
    with(scope) {
        Box(
            base.animateEnterExit(
                enter = if (arriving) {
                    slideInHorizontally(tween(480, delayMillis = delay, easing = EmphasizedDecelerate)) { if (forward) shift else -shift } +
                        fadeIn(tween(320, delayMillis = delay))
                } else {
                    EnterTransition.None
                },
                exit = slideOutHorizontally(tween(160, easing = EmphasizedAccelerate)) { if (forward) -shift / 2 else shift / 2 } +
                    fadeOut(tween(120)),
            ),
        ) { content() }
    }
}

/** A short fact as a capsule: line icon and a few words. Used in a centred [FactPills] row. */
@Composable
fun FactPill(icon: ImageVector, text: String, modifier: Modifier = Modifier) {
    val c = Tempo.colors
    Row(
        modifier
            .height(36.dp)
            .clip(CircleShape)
            .background(c.surface1)
            .border(1.dp, c.hairline, CircleShape)
            .padding(start = 12.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = c.textSecondary, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = TempoType.caption.copy(fontSize = 13.sp), color = c.textPrimary, maxLines = 1)
    }
}

/**
 * Centred, wrapping row of [FactPill]s. Each pill pops in on its own beat (30ms apart, small
 * spring), a micro cascade that follows the headline.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FactPills(items: List<Pair<ImageVector, String>>, modifier: Modifier = Modifier) {
    val reducedMotion = rememberReducedMotion()
    FlowRow(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items.forEachIndexed { index, (icon, text) ->
            val pop = remember { Animatable(if (reducedMotion) 1f else 0f) }
            LaunchedEffect(Unit) {
                if (!reducedMotion) {
                    kotlinx.coroutines.delay(320L + index * 30L)
                    pop.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow))
                }
            }
            FactPill(
                icon,
                text,
                Modifier.graphicsLayer {
                    alpha = pop.value.coerceIn(0f, 1f)
                    val s = 0.85f + 0.15f * pop.value
                    scaleX = s
                    scaleY = s
                },
            )
        }
    }
}
