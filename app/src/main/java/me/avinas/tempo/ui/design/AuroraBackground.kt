package me.avinas.tempo.ui.design

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.delay
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import me.avinas.tempo.ui.components.CachedAsyncImage
import me.avinas.tempo.ui.theme.BackgroundMotion
import me.avinas.tempo.ui.theme.BackgroundStyle
import me.avinas.tempo.ui.theme.Tempo
import me.avinas.tempo.ui.theme.TempoColors
import me.avinas.tempo.ui.theme.rememberReducedMotion
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * The screen atmosphere behind every tab: a few very soft glows in the accent and the base
 * hue, drifting over ~50 s. Follows Appearance → Background (Aurora / Gradient / Solid / Photo)
 * and Motion, and stands still when the system asks for reduced motion.
 *
 * Redraws at most ~15 times a second.
 */
@Composable
fun AuroraBackground(
    modifier: Modifier = Modifier,
    emphasis: Color? = null,
) {
    val c = Tempo.colors
    val appearance = Tempo.appearance
    val reducedMotion = rememberReducedMotion()
    val style = appearance.background
    val amplitude = when {
        reducedMotion || style != BackgroundStyle.AURORA -> 0f
        else -> appearance.motion.amplitude
    }
    var phase by remember { mutableFloatStateOf(0.15f) }
    if (amplitude > 0f) {
        val periodNanos = if (appearance.motion == BackgroundMotion.SUBTLE) 100e9 else 50e9
        LaunchedEffect(periodNanos) {
            var start = -1L
            while (true) {
                withFrameNanos { now ->
                    if (start < 0) start = now - (phase * periodNanos).toLong()
                    phase = (((now - start) % periodNanos.toLong()) / periodNanos).toFloat()
                }
                // ~15 updates a second; the drift is far too slow for the steps to show.
                delay(66)
            }
        }
    }

    Box(modifier.fillMaxSize()) {
        if (style == BackgroundStyle.PHOTO && !appearance.photoUri.isNullOrBlank()) {
            CachedAsyncImage(
                imageUrl = appearance.photoUri,
                contentDescription = null,
                modifier = Modifier.fillMaxSize().blur(48.dp),
                contentScale = ContentScale.Crop,
            )
            Canvas(Modifier.fillMaxSize()) { drawRect(c.bg.copy(alpha = PhotoScrimAlpha)) }
            return@Box
        }
        val glow = emphasis ?: c.accent
        val baseTint = lerp(c.surface3, glow, 0.25f)
        Canvas(Modifier.fillMaxSize()) {
            if (style == BackgroundStyle.SOLID) {
                // Flat, so sticky bars painted in `bg` sit on it without a seam.
                drawRect(c.bg)
                return@Canvas
            }
            if (style == BackgroundStyle.GRADIENT) {
                drawRect(gradientBackdrop(c))
                return@Canvas
            }
            drawRect(Brush.verticalGradient(listOf(c.surface1, c.bg, c.sunken)))
            val a = (phase * 2f * PI).toFloat()
            val drift = size.minDimension * 0.08f * amplitude
            val orbs = listOf(
                Triple(Offset(size.width * 0.85f + cos(a) * drift, size.height * 0.10f + sin(a) * drift), glow.copy(alpha = 0.16f), 0.55f),
                Triple(Offset(size.width * 0.10f + sin(a * 1.3f) * drift, size.height * 0.42f + cos(a) * drift), baseTint.copy(alpha = 0.30f), 0.50f),
                Triple(Offset(size.width * 0.80f + cos(a * 0.7f) * drift, size.height * 0.86f + sin(a * 1.1f) * drift), glow.copy(alpha = 0.08f), 0.45f),
            )
            orbs.forEach { (center, color, radius) ->
                drawRect(Brush.radialGradient(listOf(color, Color.Transparent), center = center, radius = size.maxDimension * radius))
            }
        }
    }
}

/** Gradient background: a lit top in the base tinted toward the accent, settling into the page. */
internal fun gradientBackdrop(c: TempoColors): Brush =
    Brush.verticalGradient(0f to lerp(c.surface3, c.accent, 0.14f), 0.55f to c.bg, 1f to c.sunken)

/**
 * The dim over a photo background. Blur (Android 12+) evens the picture out; without it a bright
 * photo needs a heavier dim to keep tertiary text on the page readable.
 */
internal val PhotoScrimAlpha: Float = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 0.84f else 0.90f
