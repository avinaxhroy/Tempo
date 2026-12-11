package me.avinas.tempo.ui.design

import android.content.Context
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.palette.graphics.Palette
import coil3.BitmapImage
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.avinas.tempo.ui.theme.Tempo
import me.avinas.tempo.ui.theme.rememberReducedMotion
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Three colours taken from an image and normalised for a dark UI: the picture itself is never
 * shown as a background, only these. [glow] is the brightest, [deep] the darkest.
 */
@Immutable
data class ArtPalette(val glow: Color, val mid: Color, val deep: Color)

/**
 * Pins a colour into a lightness / saturation band. Neon covers calm down, grey or muddy covers
 * get some colour back, and every result sits well under white text.
 */
fun normalizeForBackdrop(color: Color, lightness: ClosedFloatingPointRange<Float>, saturation: ClosedFloatingPointRange<Float>): Color {
    val (h, s, l) = rgbToHsl(color.red, color.green, color.blue)
    // Near-greys have no reliable hue: keep them grey-ish instead of inventing a colour.
    val sat = if (s < 0.08f) s.coerceAtMost(saturation.endInclusive * 0.3f) else s.coerceIn(saturation)
    return hslToColor(h, sat, l.coerceIn(lightness))
}

/** Picks distinct swatches and normalises them. Pure: unit-tested without Android. */
fun buildArtPalette(swatches: List<Color>, fallback: Color): ArtPalette {
    val unique = swatches.fold(mutableListOf<Color>()) { acc, c ->
        if (acc.none { hueDistance(it, c) < 18f && abs(lum(it) - lum(c)) < 0.12f }) acc += c
        acc
    }
    val base = unique.getOrNull(0) ?: fallback
    val second = unique.getOrNull(1) ?: shiftHue(base, 28f)
    val third = unique.getOrNull(2) ?: shiftHue(base, -32f)
    // Soft, low-chroma tones: the photo tints the page, it doesn't shout over a dark UI.
    return ArtPalette(
        glow = normalizeForBackdrop(base, 0.34f..0.44f, 0.18f..0.40f),
        mid = normalizeForBackdrop(second, 0.24f..0.32f, 0.16f..0.36f),
        deep = normalizeForBackdrop(third, 0.12f..0.18f, 0.14f..0.30f),
    )
}

private val paletteCache = LruCache<String, ArtPalette>(96)

/** Loads a small copy of [url], extracts and normalises its palette. Cached per URL. */
suspend fun extractArtPalette(context: Context, url: String, fallback: Color): ArtPalette? {
    paletteCache.get(url)?.let { return it }
    val request = ImageRequest.Builder(context).data(url).allowHardware(false).size(96).build()
    val result = context.imageLoader.execute(request) as? SuccessResult ?: return null
    val bitmap = (result.image as? BitmapImage)?.bitmap ?: return null
    val palette = withContext(Dispatchers.Default) {
        val p = Palette.from(bitmap).maximumColorCount(16).generate()
        // Dominant and muted swatches first: they are the photo's real mood; vibrant ones last.
        val ordered = listOfNotNull(p.dominantSwatch, p.mutedSwatch, p.darkMutedSwatch, p.lightMutedSwatch, p.darkVibrantSwatch, p.vibrantSwatch)
            .map { Color(it.rgb) }
        buildArtPalette(ordered, fallback)
    }
    paletteCache.put(url, palette)
    return palette
}

/** The palette for [url], or null until it is ready (or when there is no image). */
@Composable
fun rememberArtPalette(url: String?): ArtPalette? {
    val context = LocalContext.current
    val accent = Tempo.colors.accent
    val palette by produceState(initialValue = url?.let { paletteCache.get(it) }, url) {
        value = if (url.isNullOrBlank()) null else runCatching { extractArtPalette(context, url, accent) }.getOrNull()
    }
    return palette
}

/**
 * A background built from an image's normalised colours: soft glows on the base colour, then a
 * darkening veil so text stays readable. Without an image it uses the accent. [intensity] scales
 * the glows (cards use less than a full-screen atmosphere). [drift] moves the glows slowly.
 */
@Composable
fun ArtBackdrop(
    imageUrl: String?,
    modifier: Modifier = Modifier,
    intensity: Float = 1f,
    drift: Boolean = false,
    fullScreen: Boolean = false,
) {
    val c = Tempo.colors
    val palette = rememberArtPalette(imageUrl) ?: buildArtPalette(listOf(c.accent), c.accent)
    val glow by animateColorAsState(palette.glow, tween(500), label = "glow")
    val mid by animateColorAsState(palette.mid, tween(500), label = "mid")
    val deep by animateColorAsState(palette.deep, tween(500), label = "deep")
    val reduced = rememberReducedMotion()
    val phase = if (drift && !reduced) {
        rememberInfiniteTransition(label = "backdrop").animateFloat(0f, 1f, infiniteRepeatable(tween(26_000, easing = LinearEasing), RepeatMode.Reverse), label = "phase").value
    } else {
        0.5f
    }
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        if (fullScreen) {
            // Colour pools sized to the width, so a tall screen gets distinct glows, not a sheet.
            drawRect(c.bg)
            drawRect(Brush.verticalGradient(0f to deep.copy(alpha = 0.95f * intensity), 0.55f to deep.copy(alpha = 0.35f * intensity), 1f to Color.Transparent, endY = h * 0.9f))
            drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = 0.60f * intensity), Color.Transparent), center = Offset(w * (0.80f + 0.10f * phase), h * 0.06f), radius = w * 0.95f), radius = w * 0.95f, center = Offset(w * (0.80f + 0.10f * phase), h * 0.06f))
            drawCircle(Brush.radialGradient(listOf(mid.copy(alpha = 0.55f * intensity), Color.Transparent), center = Offset(w * (0.05f - 0.05f * phase), h * 0.30f), radius = w * 0.85f), radius = w * 0.85f, center = Offset(w * (0.05f - 0.05f * phase), h * 0.30f))
            drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = 0.22f * intensity), Color.Transparent), center = Offset(w * 0.6f, h * 0.62f), radius = w * 0.8f), radius = w * 0.8f, center = Offset(w * 0.6f, h * 0.62f))
            drawRect(Brush.verticalGradient(0f to c.bg.copy(alpha = 0.05f), 0.35f to c.bg.copy(alpha = 0.35f), 1f to c.bg.copy(alpha = 0.75f)))
        } else {
            val big = max(w, h)
            drawRect(Brush.verticalGradient(listOf(deep.copy(alpha = 0.9f * intensity).compositeOverBg(c.bg), c.bg)))
            drawRect(Brush.radialGradient(listOf(glow.copy(alpha = 0.75f * intensity), Color.Transparent), center = Offset(w * (0.78f + 0.08f * phase), 0f), radius = big * 0.9f))
            drawRect(Brush.radialGradient(listOf(mid.copy(alpha = 0.70f * intensity), Color.Transparent), center = Offset(w * (0.12f - 0.06f * phase), h), radius = big * 0.8f))
            drawRect(Brush.verticalGradient(listOf(c.bg.copy(alpha = 0.25f), c.bg.copy(alpha = 0.55f))))
        }
    }
}

private fun Color.compositeOverBg(bg: Color): Color {
    val a = alpha
    return Color(red * a + bg.red * (1 - a), green * a + bg.green * (1 - a), blue * a + bg.blue * (1 - a))
}

// Plain HSL so the palette logic can run in JVM unit tests.

internal fun rgbToHsl(r: Float, g: Float, b: Float): Triple<Float, Float, Float> {
    val mx = max(r, max(g, b))
    val mn = min(r, min(g, b))
    val l = (mx + mn) / 2f
    if (mx == mn) return Triple(0f, 0f, l)
    val d = mx - mn
    val s = if (l > 0.5f) d / (2f - mx - mn) else d / (mx + mn)
    val h = when (mx) {
        r -> ((g - b) / d + if (g < b) 6f else 0f)
        g -> ((b - r) / d + 2f)
        else -> ((r - g) / d + 4f)
    } * 60f
    return Triple(h, s, l)
}

internal fun hslToColor(h: Float, s: Float, l: Float): Color {
    val c = (1f - abs(2f * l - 1f)) * s
    val hp = ((h % 360f) + 360f) % 360f / 60f
    val x = c * (1f - abs(hp % 2f - 1f))
    val (r1, g1, b1) = when {
        hp < 1f -> Triple(c, x, 0f)
        hp < 2f -> Triple(x, c, 0f)
        hp < 3f -> Triple(0f, c, x)
        hp < 4f -> Triple(0f, x, c)
        hp < 5f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    val m = l - c / 2f
    return Color((r1 + m).coerceIn(0f, 1f), (g1 + m).coerceIn(0f, 1f), (b1 + m).coerceIn(0f, 1f))
}

private fun hueDistance(a: Color, b: Color): Float {
    val ha = rgbToHsl(a.red, a.green, a.blue).first
    val hb = rgbToHsl(b.red, b.green, b.blue).first
    val d = abs(ha - hb) % 360f
    return min(d, 360f - d)
}

private fun lum(c: Color) = rgbToHsl(c.red, c.green, c.blue).third

private fun shiftHue(c: Color, by: Float): Color {
    val (h, s, l) = rgbToHsl(c.red, c.green, c.blue)
    return hslToColor(h + by, s, l)
}
