package me.avinas.tempo.ui.onboarding

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.material.icons.rounded.Check
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.avinas.tempo.R
import me.avinas.tempo.ui.design.CardShapes
import me.avinas.tempo.ui.design.TempoShapes
import me.avinas.tempo.ui.design.TempoType
import me.avinas.tempo.ui.design.formatCount
import me.avinas.tempo.ui.theme.Tempo
import me.avinas.tempo.ui.theme.rememberReducedMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

private const val LoopMillis = 5600L

/** A little overshoot for things that land (cards, the +1). */
private val LandEasing = CubicBezierEasing(0.34f, 1.45f, 0.64f, 1f)
private val TravelEasing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)

/** 0..1 inside [start]..[end] of a loop phase, through [easing]. */
private fun window(phase: Float, start: Float, end: Float, easing: androidx.compose.animation.core.Easing = EmphasizedDecelerate): Float =
    easing.transform(((phase - start) / (end - start)).coerceIn(0f, 1f))

private val litEdge = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.02f)))

/**
 * How tracking works, as a 5.6 s story that repeats:
 * a now-playing notification lands (small overshoot) with its equalizer bouncing; a pulse with a
 * short tail runs down to Tempo; the Tempo card catches it (a 2.5% swell and an accent flash on
 * its edge), the count rolls up a digit, "+1" pops and floats off, and today's bar grows; then the
 * notification lifts away. The count keeps climbing each loop. Reduced motion holds the frame
 * just after the catch.
 */
@Composable
fun NowPlayingScene(modifier: Modifier = Modifier) {
    val c = Tempo.colors
    val reducedMotion = rememberReducedMotion()
    var elapsed by remember { mutableLongStateOf(if (reducedMotion) (LoopMillis * 0.62f).toLong() else 0L) }
    LaunchedEffect(reducedMotion) {
        if (reducedMotion) return@LaunchedEffect
        val start = withFrameMillis { it }
        while (true) withFrameMillis { elapsed = it - start }
    }
    val loop = (elapsed / LoopMillis).toInt()
    val phase = (elapsed % LoopMillis) / LoopMillis.toFloat()
    val time = elapsed / 1000f

    val land = window(phase, 0.02f, 0.16f, LandEasing)
    val show = window(phase, 0.02f, 0.10f)
    val leave = if (reducedMotion) 0f else window(phase, 0.86f, 0.97f, EmphasizedAccelerate)
    val pulse = window(phase, 0.18f, 0.40f, TravelEasing)
    val logged = phase >= 0.41f
    val catch = if (phase in 0.40f..0.54f) sin(((phase - 0.40f) / 0.14f) * PI).toFloat() else 0f
    val pop = window(phase, 0.42f, 0.54f, LandEasing)
    val drift = window(phase, 0.68f, 0.84f)
    val grow = window(phase, 0.42f, 0.62f, LandEasing)
    val count = 23 + loop + if (logged) 1 else 0
    val sceneLabel = stringResource(R.string.onb_scene_a11y)
    val density = LocalDensity.current
    val dropPx = with(density) { 22.dp.toPx() }

    Column(
        modifier.widthIn(max = 360.dp).fillMaxWidth().clearAndSetSemantics { contentDescription = sceneLabel },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // The notification your music app already shows.
        Row(
            Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    alpha = show * (1f - leave)
                    translationY = -dropPx * (1f - land) - dropPx * 0.6f * leave
                    val s = 0.96f + 0.04f * land
                    scaleX = s
                    scaleY = s
                }
                .clip(CardShapes.card)
                .background(c.surface2)
                .border(1.dp, litEdge, CardShapes.card)
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(52.dp).clip(TempoShapes.sm).background(Brush.linearGradient(listOf(c.accent, c.accentDeep))),
                contentAlignment = Alignment.Center,
            ) {
                Equalizer(time = if (reducedMotion) 0.4f else time, color = c.onAccent)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.onb_scene_now_playing), style = TempoType.caption, color = c.textTertiary, maxLines = 1)
                Text("Midnight Drive", style = TempoType.bodyStrong, color = c.textPrimary, maxLines = 1)
                Text("The Lumens", style = TempoType.body, color = c.textSecondary, maxLines = 1)
            }
            Icon(Icons.Rounded.Pause, null, tint = c.textSecondary, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(4.dp))
        }

        // The hand-off: a dashed line and a pulse with a short tail.
        Box(Modifier.height(56.dp).width(24.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val x = size.width / 2
                val top = 4.dp.toPx()
                val span = size.height - 8.dp.toPx()
                drawLine(
                    c.hairlineStrong,
                    Offset(x, top),
                    Offset(x, top + span),
                    strokeWidth = 1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())),
                )
                if (pulse in 0.001f..0.999f) {
                    for (i in 3 downTo 1) {
                        val p = (pulse - i * 0.06f).coerceAtLeast(0f)
                        drawCircle(c.accent.copy(alpha = 0.12f * (4 - i)), radius = (4 - i * 0.6f).dp.toPx(), center = Offset(x, top + span * p))
                    }
                    drawCircle(c.accent.copy(alpha = 0.25f), radius = 9.dp.toPx(), center = Offset(x, top + span * pulse))
                    drawCircle(c.accent, radius = 4.dp.toPx(), center = Offset(x, top + span * pulse))
                }
            }
        }

        // Tempo's side: today's count and the week's bars.
        Box(contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer { alpha = 0.5f + 0.5f * catch }
                    .drawBehind {
                        drawRoundRect(
                            Brush.radialGradient(listOf(c.accent.copy(alpha = 0.18f), Color.Transparent), center = Offset(size.width / 2, 0f), radius = size.width * 0.6f),
                            cornerRadius = CornerRadius(22.dp.toPx()),
                        )
                    },
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        val s = 1f + 0.025f * catch
                        scaleX = s
                        scaleY = s
                    }
                    .clip(CardShapes.card)
                    .background(Brush.verticalGradient(listOf(c.surface2, c.surface1)))
                    .border(1.dp, litEdge, CardShapes.card)
                    .border(1.dp, c.accent.copy(alpha = 0.6f * catch), CardShapes.card)
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.GraphicEq, null, tint = c.accent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.onb_scene_today), style = TempoType.caption, color = c.textTertiary)
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.Bottom) {
                        AnimatedContent(
                            targetState = count,
                            transitionSpec = {
                                (slideInVertically(tween(360, easing = EmphasizedDecelerate)) { it } + fadeIn(tween(220))) togetherWith
                                    (slideOutVertically(tween(240, easing = EmphasizedAccelerate)) { -it } + fadeOut(tween(160))) using SizeTransform(clip = true)
                            },
                            label = "sceneCount",
                        ) { n ->
                            Text(formatCount(n), style = TempoType.ledgerValue.copy(fontSize = 34.sp, lineHeight = 38.sp), color = c.textPrimary)
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.onb_scene_plays), style = TempoType.body, color = c.textSecondary, modifier = Modifier.padding(bottom = 5.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "+1",
                            style = TempoType.captionNum.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                            color = c.onAccent,
                            modifier = Modifier
                                .padding(bottom = 7.dp)
                                .graphicsLayer {
                                    alpha = if (logged) 1f - drift else 0f
                                    val s = 0.4f + 0.6f * pop
                                    scaleX = s
                                    scaleY = s
                                    translationY = -drift * 10.dp.toPx()
                                }
                                .clip(CircleShape)
                                .background(c.accent)
                                .padding(horizontal = 7.dp, vertical = 1.dp),
                        )
                    }
                }
                WeekBars(todayFill = min(1f, 0.40f + 0.05f * loop + if (logged) 0.10f * grow else 0f))
            }
        }
    }
}

/** Stretches a background layer to the size of the sibling it sits behind. */
private fun Modifier.matchParentSize(): Modifier = this.then(Modifier.fillMaxWidth().height(88.dp))

/** Three bars bouncing on offset sines: the universal "this is playing" mark. */
@Composable
private fun Equalizer(time: Float, color: Color) {
    Canvas(Modifier.size(22.dp)) {
        val w = size.width / 5
        for (i in 0 until 3) {
            val h = size.height * (0.35f + 0.55f * ((sin(time * 7.5f + i * 1.9f) + 1f) / 2f))
            drawRoundRect(color, topLeft = Offset(w * (i * 2), size.height - h), size = Size(w, h), cornerRadius = CornerRadius(w / 2))
        }
    }
}

@Composable
private fun WeekBars(todayFill: Float) {
    val c = Tempo.colors
    val heights = listOf(0.55f, 0.32f, 0.7f, 0.46f, 0.82f, 0.38f)
    Row(Modifier.height(56.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.Bottom) {
        heights.forEach { h -> Bar(h, c.surface3) }
        Bar(todayFill, c.accent)
    }
}

@Composable
private fun Bar(fraction: Float, color: Color) {
    Box(Modifier.width(8.dp).fillMaxHeight(), contentAlignment = Alignment.BottomCenter) {
        Box(Modifier.fillMaxWidth().fillMaxHeight(fraction.coerceIn(0.08f, 1f)).clip(CircleShape).background(color))
    }
}

/**
 * The finish line: a record turning slowly under a soft accent glow, with a check on its label.
 * It settles in (scale from 88%, emphasized decelerate) while turning, and the check springs onto
 * the label once it lands. The grooves catch a fixed highlight so the spin reads even though
 * the disc is round. Reduced motion shows it still.
 */
@Composable
fun RecordScene(modifier: Modifier = Modifier, size: Dp = 200.dp) {
    val c = Tempo.colors
    val reducedMotion = rememberReducedMotion()
    val settle = remember { Animatable(if (reducedMotion) 1f else 0f) }
    val check = remember { Animatable(if (reducedMotion) 1f else 0f) }
    LaunchedEffect(reducedMotion) {
        if (reducedMotion) return@LaunchedEffect
        launch { settle.animateTo(1f, tween(620, delayMillis = 120, easing = EmphasizedDecelerate)) }
        delay(520)
        check.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow))
    }
    val turn = if (reducedMotion) {
        0f
    } else {
        rememberInfiniteTransition(label = "record").animateFloat(
            0f,
            360f,
            infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Restart),
            label = "recordTurn",
        ).value
    }
    Box(modifier.size(size + 40.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = settle.value }) {
            drawCircle(Brush.radialGradient(listOf(c.accent.copy(alpha = 0.22f), Color.Transparent)), radius = this.size.minDimension / 2)
        }
        Box(
            Modifier.size(size).graphicsLayer {
                alpha = settle.value
                val s = 0.88f + 0.12f * settle.value
                scaleX = s
                scaleY = s
            },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize().graphicsLayer { rotationZ = turn }) {
                val r = this.size.minDimension / 2
                drawCircle(c.sunken, radius = r)
                drawCircle(c.hairlineStrong, radius = r, style = Stroke(1.dp.toPx()))
                var gr = r * 0.92f
                while (gr > r * 0.40f) {
                    drawCircle(c.hairline, radius = gr, style = Stroke(0.8.dp.toPx()))
                    gr -= r * 0.055f
                }
                drawCircle(c.accent, radius = r * 0.32f)
                drawCircle(c.onAccent.copy(alpha = 0.35f), radius = r * 0.03f, center = Offset(center.x + r * 0.2f, center.y - r * 0.12f))
            }
            Canvas(Modifier.fillMaxSize()) {
                val r = this.size.minDimension / 2
                val ringRadius = r * 0.66f
                for ((start, sweep) in listOf(200f to 60f, 20f to 60f)) {
                    drawArc(
                        Brush.sweepGradient(
                            0f to Color.Transparent,
                            (start + sweep / 2f) / 360f to Color.White.copy(alpha = 0.07f),
                            (start + sweep) / 360f to Color.Transparent,
                            1f to Color.Transparent,
                        ),
                        startAngle = start,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = Offset(center.x - ringRadius, center.y - ringRadius),
                        size = Size(ringRadius * 2, ringRadius * 2),
                        style = Stroke(r * 0.5f),
                    )
                }
                drawCircle(c.sunken, radius = r * 0.33f, style = Stroke(1.dp.toPx()))
            }
            Icon(
                Icons.Rounded.Check,
                null,
                tint = c.onAccent,
                modifier = Modifier.size(size * 0.2f).graphicsLayer {
                    alpha = check.value.coerceIn(0f, 1f)
                    scaleX = check.value
                    scaleY = check.value
                },
            )
        }
    }
}
