package me.avinas.tempo.ui.spotlight

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.EaseInOutSine
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import me.avinas.tempo.ui.components.LocalInCaptureContext
import me.avinas.tempo.ui.theme.TempoDarkBackground
import me.avinas.tempo.ui.theme.rememberReducedMotion

@Composable
fun SpotlightStoryBackground(
    primaryColor: Color,
    secondaryColor: Color,
    tertiaryColor: Color,
    modifier: Modifier = Modifier,
    paused: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val staticVisuals = rememberReducedMotion() || LocalInCaptureContext.current || LocalStoryStaticPreview.current
    val motionPaused = staticVisuals || paused || LocalStoryMotionPaused.current

    val animatedPrimary: Color
    val animatedSecondary: Color
    val animatedTertiary: Color
    val driftPX: Float
    val driftPY: Float
    val driftSX: Float
    val driftSY: Float
    val driftTX: Float

    val density = LocalDensity.current
    val rangePX = with(density) { 42.dp.toPx() }
    val rangePY = with(density) { 30.dp.toPx() }
    val rangeSX = with(density) { 48.dp.toPx() }
    val rangeSY = with(density) { 32.dp.toPx() }
    val rangeTX = with(density) { 28.dp.toPx() }

    var heldPX by remember { mutableFloatStateOf(0f) }
    var heldPY by remember { mutableFloatStateOf(0f) }
    var heldSX by remember { mutableFloatStateOf(0f) }
    var heldSY by remember { mutableFloatStateOf(0f) }
    var heldTX by remember { mutableFloatStateOf(0f) }

    if (staticVisuals) {
        animatedPrimary = primaryColor
        animatedSecondary = secondaryColor
        animatedTertiary = tertiaryColor
        driftPX = 0f
        driftPY = 0f
        driftSX = 0f
        driftSY = 0f
        driftTX = 0f
    } else {
        animatedPrimary = animateColorAsState(
            targetValue = primaryColor,
            animationSpec = tween(durationMillis = 800),
            label = "primaryColor",
        ).value
        animatedSecondary = animateColorAsState(
            targetValue = secondaryColor,
            animationSpec = tween(durationMillis = 800),
            label = "secondaryColor",
        ).value
        animatedTertiary = animateColorAsState(
            targetValue = tertiaryColor,
            animationSpec = tween(durationMillis = 800),
            label = "tertiaryColor",
        ).value

        if (motionPaused) {
            driftPX = heldPX
            driftPY = heldPY
            driftSX = heldSX
            driftSY = heldSY
            driftTX = heldTX
        } else {
            val infiniteTransition = rememberInfiniteTransition(label = "SpotlightBg")
            driftPX = infiniteTransition.animateFloat(
                initialValue = -rangePX,
                targetValue = rangePX,
                animationSpec = infiniteRepeatable(
                    animation = tween(8000, easing = EaseInOutSine),
                    repeatMode = RepeatMode.Reverse,
                ),
                label = "DriftPX",
            ).value
            driftPY = infiniteTransition.animateFloat(
                initialValue = -rangePY,
                targetValue = rangePY,
                animationSpec = infiniteRepeatable(
                    animation = tween(11000, easing = EaseInOutSine),
                    repeatMode = RepeatMode.Reverse,
                ),
                label = "DriftPY",
            ).value
            driftSX = infiniteTransition.animateFloat(
                initialValue = rangeSX,
                targetValue = -rangeSX,
                animationSpec = infiniteRepeatable(
                    animation = tween(13000, easing = EaseInOutSine),
                    repeatMode = RepeatMode.Reverse,
                ),
                label = "DriftSX",
            ).value
            driftSY = infiniteTransition.animateFloat(
                initialValue = rangeSY,
                targetValue = -rangeSY,
                animationSpec = infiniteRepeatable(
                    animation = tween(9000, easing = EaseInOutSine),
                    repeatMode = RepeatMode.Reverse,
                ),
                label = "DriftSY",
            ).value
            driftTX = infiniteTransition.animateFloat(
                initialValue = -rangeTX,
                targetValue = rangeTX,
                animationSpec = infiniteRepeatable(
                    animation = tween(10500, easing = EaseInOutSine),
                    repeatMode = RepeatMode.Reverse,
                ),
                label = "DriftTX",
            ).value
            heldPX = driftPX
            heldPY = driftPY
            heldSX = driftSX
            heldSY = driftSY
            heldTX = driftTX
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(TempoDarkBackground)
            .drawWithCache {
                val width = size.width
                val height = size.height

                val primaryRadius = width * 0.9f
                val primaryBrush = Brush.radialGradient(
                    colors = listOf(animatedPrimary.copy(alpha = 0.34f), Color.Transparent),
                    center = Offset.Zero,
                    radius = primaryRadius,
                )

                val secondaryRadius = width * 0.95f
                val secondaryBrush = Brush.radialGradient(
                    colors = listOf(animatedSecondary.copy(alpha = 0.24f), Color.Transparent),
                    center = Offset.Zero,
                    radius = secondaryRadius,
                )

                val tertiaryRadius = width * 0.7f
                val tertiaryBrush = Brush.radialGradient(
                    colors = listOf(animatedTertiary.copy(alpha = 0.18f), Color.Transparent),
                    center = Offset.Zero,
                    radius = tertiaryRadius,
                )

                val vignetteBrush = Brush.verticalGradient(
                    0.0f to TempoDarkBackground.copy(alpha = 0.36f),
                    0.22f to Color.Transparent,
                    0.78f to Color.Transparent,
                    1.0f to TempoDarkBackground.copy(alpha = 0.34f),
                )

                onDrawBehind {
                    withTransform({ translate(left = width * 0.12f + driftPX, top = height * 0.10f + driftPY) }) {
                        drawCircle(brush = primaryBrush, center = Offset.Zero, radius = primaryRadius)
                    }
                    withTransform({ translate(left = width * 0.92f + driftSX, top = height * 0.88f + driftSY) }) {
                        drawCircle(brush = secondaryBrush, center = Offset.Zero, radius = secondaryRadius)
                    }
                    withTransform({ translate(left = width * 0.32f + driftTX, top = height * 0.44f) }) {
                        drawCircle(brush = tertiaryBrush, center = Offset.Zero, radius = tertiaryRadius)
                    }
                    drawRect(brush = vignetteBrush)
                }
            },
    ) {
        content()
    }
}
