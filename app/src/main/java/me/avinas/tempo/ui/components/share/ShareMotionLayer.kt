package me.avinas.tempo.ui.components.share

import android.content.res.AssetManager
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Constraints
import coil3.BitmapImage
import coil3.imageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.allowHardware
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.avinas.tempo.ui.components.ShareTheme
import kotlin.math.roundToInt

/**
 * Compose side of the motion themes: the scene layer, the clock it reads and the
 * palette cache.
 *
 * The scenes themselves are fragment shaders (see [MotionShaderRenderer]); this
 * file only decides *when* to draw them and *what* they are drawn with.
 */

/**
 * A position on a scene's clock, in seconds.
 *
 * A reader rather than a value: [ShareMotionLayer] calls [seconds]
 * inside its draw block, so a ticking clock invalidates *that node's draw* and
 * nothing else. Passing the timestamp as a parameter would recompose the card —
 * and with it every row of the share sheet — sixty times a second, which is what
 * made the old preview stutter.
 */
fun interface MotionTime {
    fun seconds(): Float

    companion object {
        /** A frozen scene, for the still capture and for cards with no motion. */
        val Still: MotionTime = MotionTime { 0f }

        /**
         * A frozen scene at the story's first frame.
         *
         * Used for the carousel's off-centre cards. They are already composed so
         * they are ready the moment they land, and freezing them at [Still] made
         * them jump phase at settle: t=0 is a shader's blank intro, while the
         * clock a card starts animating from is [MOTION_START_SECONDS]. Freezing
         * at the same time the animation begins makes the handoff invisible.
         */
        val Opening: MotionTime = MotionTime { MOTION_START_SECONDS }
    }
}

/**
 * How much of the card's on-screen size a scene is shaded at.
 *
 * The share sheet sets this to the carousel card's layout scale, so a scene is
 * shaded at the pixels it actually occupies instead of always at 1080x1920. The
 * default is full resolution for any other host.
 */
val LocalMotionResolutionScale = staticCompositionLocalOf { 1f }

/**
 * Sheet-scoped holder for one shared UI-thread [MotionShaderRenderer].
 *
 * Keeps compiled [android.graphics.RuntimeShader] programs and the glyph atlas
 * alive across carousel swipes instead of recompiling them on the UI thread
 * every time a motion page enters the viewport.
 */
internal class MotionRendererPool(private val assets: AssetManager) {
    private var cached: Any? = null

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun renderer(): MotionShaderRenderer =
        (cached as? MotionShaderRenderer)
            ?: MotionShaderRenderer(assets).also { cached = it }
}

internal val LocalMotionRendererPool = staticCompositionLocalOf<MotionRendererPool?> { null }

/**
 * The preview clock: one continuous, unquantised timestamp that advances with
 * the display.
 *
 * The previous clock snapped to 30 fps through a `Long` state, so even on a
 * 120 Hz screen the preview stepped three times per refresh and read as a
 * slideshow. This advances at whatever rate the display draws.
 */
@Composable
fun rememberMotionTime(animate: Boolean, key: Any? = Unit): MotionTime {
    // The preview opens on the same scene time as the file's first frame.
    val clock = remember(key) { mutableFloatStateOf(MOTION_START_SECONDS) }
    LaunchedEffect(animate, key) {
        if (!animate) return@LaunchedEffect
        val start = withFrameNanos { it }
        while (true) {
            clock.floatValue = MOTION_START_SECONDS + (withFrameNanos { it } - start) / 1_000_000_000f
        }
    }
    return remember(clock) { MotionTime { clock.floatValue } }
}

/**
 * Cover art for the palette, loaded once and cached.
 *
 * The motion palettes are derived from the *artwork of the #1 item*, as the user
 * asked, and a palette extraction cannot run on every recomposition: it needs
 * the bitmap, and the bitmap arrives asynchronously from Coil. This loads the
 * covers once, extracts their palettes off the main thread, and returns a map
 * the card reads through [paletteFor].
 */
@Composable
fun rememberArtworkPalettes(urls: List<String?>): Map<String, ArtworkPalette> {
    val context = LocalContext.current
    val palettes = remember { mutableStateMapOf<String, ArtworkPalette>() }
    // Keyed on nothing: the set is the record of what has been *completed* (or
    // is in flight), so a new list identity must not forget it. Keyed on the
    // list it re-decoded the #1 cover on every reorder and never retried a URL
    // that had failed.
    val requested = remember { mutableSetOf<String>() }
    LaunchedEffect(urls) {
        val fresh = urls.filterNotNull().distinct().filter { it !in requested }
        if (fresh.isEmpty()) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            for (url in fresh) {
                requested.add(url)
                val bitmap =
                    runCatching {
                        val request =
                            ImageRequest
                                .Builder(context)
                                .data(url)
                                .size(32)
                                .allowHardware(false)
                                // One-off tiny software decode: avoid polluting Coil's memory cache.
                                .memoryCachePolicy(CachePolicy.DISABLED)
                                .build()
                        (context.imageLoader.execute(request).image as? BitmapImage)?.bitmap
                    }.getOrNull()
                val palette = bitmap?.let { runCatching { ArtworkPalette.from(it) }.getOrNull() }
                if (palette == null) {
                    // A cover that never loaded must be retried when the list
                    // comes back; leaving it in `requested` made one network
                    // hiccup permanent for the life of the sheet.
                    requested.remove(url)
                    continue
                }
                withContext(Dispatchers.Main.immediate) { palettes[url] = palette }
                // Only the first ranked cover colours the card. Loading the
                // rest was a 96 px decode per cover (up to ten) whose palettes
                // were never read.
                return@withContext
            }
        }
    }
    return palettes
}

/** The first cover in rank order that has a palette — the card's colour source. */
fun Map<String, ArtworkPalette>.firstFor(urls: List<String?>): ArtworkPalette? =
    urls.asSequence().filterNotNull().firstNotNullOfOrNull { this[it] }

/** The palette a card uses for its motion theme; see [MotionPalette.of]. */
fun paletteFor(
    theme: ShareTheme,
    artwork: ArtworkPalette? = null,
): MotionPalette = MotionPalette.of(theme.palette, artwork)

/**
 * Draws [motion] over the whole area — one shaded rectangle per frame.
 *
 * [time] is read here, in draw, so the clock advances without recomposing
 * anything. The shader is compiled once and kept for the life of the layer.
 */
@Composable
fun ShareMotionLayer(
    motion: ShareMotion,
    palette: MotionPalette,
    time: MotionTime,
    modifier: Modifier = Modifier,
) {
    if (MotionShaders.isSupported) {
        ShadedLayer(motion, palette, time, modifier)
    } else {
        // Below Android 13 there is no AGSL: the card keeps its palette but
        // stands still rather than paying for a software rasteriser.
        Box(modifier.background(Brush.verticalGradient(listOf(palette.background, palette.deep))))
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun ShadedLayer(
    motion: ShareMotion,
    palette: MotionPalette,
    time: MotionTime,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val pool = LocalMotionRendererPool.current
    val renderer = remember(pool, context) { pool?.renderer() ?: MotionShaderRenderer(context.assets) }
    val displayScale = LocalMotionResolutionScale.current
    val fallbackBrush =
        remember(palette.background, palette.deep) {
            Brush.verticalGradient(listOf(palette.background, palette.deep))
        }
    // Soft fields are shaded into a smaller offscreen layer and upscaled in the
    // compositor, cutting fragment work by ~2.8-4x. Crisp pattern scenes stay
    // on the default canvas (the carousel's outer graphicsLayer already scales
    // them to screen pixels without an extra offscreen FBO).
    val offscreenScale = motion.offscreenRenderScale(displayScale)
    Canvas(modifier.sceneResolution(offscreenScale)) {
        val seconds = time.seconds()
        // A shader this driver rejects must cost the card its detail, not the
        // sheet: the draw is probed once and the palette fill covers it.
        val drawn =
            runCatching {
                var ok = false
                drawIntoCanvas { canvas ->
                    ok = renderer.draw(canvas.nativeCanvas, motion, palette, seconds, size.width.roundToInt(), size.height.roundToInt())
                }
                ok
            }.getOrDefault(false)
        if (!drawn) {
            drawRect(fallbackBrush)
        }
    }
}

/**
 * Resolution scale for scenes that benefit from an offscreen downscale pass.
 *
 * Ray-marched fields and fluid filigree lose nothing at half resolution — they
 * are soft gradients either way — so rendering them into a smaller offscreen
 * layer and letting the compositor bilinear-upscale cuts GPU fragment work by
 * 2.8-4x. Crisp pattern scenes return 1f so they avoid an extra FBO allocation.
 */
private fun ShareMotion.offscreenRenderScale(displayScale: Float): Float {
    val base =
        when (this) {
            ShareMotion.GRADIENT_WAVES, ShareMotion.LIQUID_ETHER -> 0.5f
            ShareMotion.SHAPE_WAVES -> 0.6f
            ShareMotion.GRADIENT_ASCII, ShareMotion.PIXEL_BLAST,
            ShareMotion.VERTICAL_BARS, ShareMotion.DITHERING -> return 1f
        }
    return (base * displayScale).coerceIn(0.35f, 1f)
}

/**
 * Lays the content out at [scale] of its slot, renders into an offscreen layer
 * of that reduced size, and paints it back at full size through filtered GPU
 * compositing.
 */
private fun Modifier.sceneResolution(scale: Float): Modifier =
    if (scale >= 1f) {
        this
    } else {
        sceneDownscale(scale)
    }

private fun Modifier.sceneDownscale(scale: Float): Modifier =
    layout { measurable, constraints ->
        if (!constraints.hasBoundedWidth || !constraints.hasBoundedHeight) {
            val placeable = measurable.measure(constraints)
            return@layout layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        }
        val width = (constraints.maxWidth * scale).roundToInt().coerceAtLeast(1)
        val height = (constraints.maxHeight * scale).roundToInt().coerceAtLeast(1)
        val placeable = measurable.measure(Constraints.fixed(width, height))
        layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(0, 0) }
    }.graphicsLayer {
        scaleX = 1f / scale
        scaleY = 1f / scale
        transformOrigin = TransformOrigin(0f, 0f)
        // Offscreen forces HWUI to rasterize the shader at the reduced width x height
        // FBO and bilinearly upscale it; CompositingStrategy.Auto would push the
        // scale matrix onto the framebuffer and shade every full-res pixel anyway.
        compositingStrategy = CompositingStrategy.Offscreen
    }
