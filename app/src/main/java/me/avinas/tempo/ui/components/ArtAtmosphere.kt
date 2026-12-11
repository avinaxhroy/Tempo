package me.avinas.tempo.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import coil3.BitmapImage
import coil3.imageLoader
import coil3.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.avinas.tempo.ui.theme.TempoDarkBackground
import me.avinas.tempo.ui.theme.rememberReducedMotion
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Full-screen blurred backdrop layer rendered from track artwork.
 *
 * Precomputes a smooth 3-pass separable box blur on a 96x96 bitmap off the UI
 * thread, then composites artwork crossfade, adaptive tone conditioning, dusk
 * scrim, hero tint bloom, vignette, and 1-LSB aperiodic IGN dither in a single
 * AGSL RuntimeShader pass (API 33+) with Skia Bayer dithering disabled.
 */

private const val ARRIVAL_ZOOM = 0.05f
private const val ARRIVAL_DURATION_MS = 1100
private const val DISSOLVE_DURATION_MS = 450

private const val ART_ATMOSPHERE_AGSL = """
uniform shader uBaseArt;
uniform shader uOverlayArt;
uniform float2 uSize;
uniform float2 uBaseSize;
uniform float2 uOverlaySize;
uniform float uBaseAlpha;
uniform float uOverlayAlpha;
uniform float uOverlayZoom;
uniform float uRoomAlpha;
uniform float3 uTint;
uniform float3 uBgColor;

float2 artSampleCoord(float2 imgSize, float extraZoom, float2 fragCoord) {
    float scale = max(uSize.x / max(imgSize.x, 1.0), uSize.y / max(imgSize.y, 1.0)) * 1.25 * (1.0 + extraZoom);
    float2 dstSize = imgSize * scale;
    float2 dstOffset = (uSize - dstSize) * 0.5;
    return clamp((fragCoord - dstOffset) / max(scale, 0.0001), float2(0.5), max(imgSize - float2(0.5), float2(0.5)));
}

half4 main(float2 fragCoord) {
    if (uRoomAlpha <= 0.001 || (uBaseAlpha <= 0.001 && uOverlayAlpha <= 0.001)) {
        return half4(0.0);
    }

    float3 artCol;
    if (uBaseAlpha > 0.001 && uOverlayAlpha > 0.001) {
        float3 baseCol = uBaseArt.eval(artSampleCoord(uBaseSize, 0.0, fragCoord)).rgb;
        float3 overCol = uOverlayArt.eval(artSampleCoord(uOverlaySize, uOverlayZoom, fragCoord)).rgb;
        artCol = mix(baseCol, overCol, clamp(uOverlayAlpha, 0.0, 1.0));
    } else if (uOverlayAlpha > 0.001) {
        artCol = uOverlayArt.eval(artSampleCoord(uOverlaySize, uOverlayZoom, fragCoord)).rgb;
    } else {
        artCol = uBaseArt.eval(artSampleCoord(uBaseSize, 0.0, fragCoord)).rgb;
    }

    // Color richness and adaptive tone conditioning so dark covers still radiate
    // mood while bright covers keep foreground typography crisp.
    float artLuma = dot(artCol, float3(0.2126, 0.7152, 0.0722));
    artCol = max(mix(float3(artLuma), artCol, 1.18), float3(0.0));
    float darkBoost = mix(1.0, 1.45, smoothstep(0.35, 0.08, artLuma));
    float brightCap = artLuma > 0.68 ? (0.68 / max(artLuma, 0.001)) : 1.0;
    artCol = clamp(artCol * darkBoost * brightCap, 0.0, 1.0);

    // Balanced vertical dusk scrim toward background anchor
    float yNorm = clamp(fragCoord.y / max(uSize.y, 1.0), 0.0, 1.0);
    float scrimAlpha;
    if (yNorm < 0.26) {
        scrimAlpha = mix(0.56, 0.36, yNorm / 0.26);
    } else if (yNorm < 0.60) {
        scrimAlpha = mix(0.36, 0.66, (yNorm - 0.26) / 0.34);
    } else {
        scrimAlpha = mix(0.66, 0.88, (yNorm - 0.60) / 0.40);
    }
    float3 col = mix(artCol, uBgColor, scrimAlpha);

    // Dominant-tint hero bloom
    float maxDim = max(uSize.x, uSize.y);
    float2 bloomCenter = float2(uSize.x * 0.5, uSize.y * 0.28);
    float bloomDist = clamp(length(fragCoord - bloomCenter) / max(maxDim * 0.82, 1.0), 0.0, 1.0);
    float bloomAlpha = 0.15 * (1.0 - bloomDist) * (1.0 - bloomDist);
    col = mix(col, uTint, bloomAlpha);

    // Gentle edge vignette
    float2 vigCenter = float2(uSize.x * 0.5, uSize.y * 0.45);
    float vigDist = length(fragCoord - vigCenter) / max(maxDim * 0.90, 1.0);
    float vigAlpha = smoothstep(0.25, 1.0, vigDist) * 0.36;
    col = mix(col, uBgColor, vigAlpha);

    // 1-LSB aperiodic Interleaved Gradient Noise (no 2px checkerboard aliasing)
    float ign = fract(52.9829189 * fract(dot(fragCoord, float2(0.06711056, 0.00583715))));
    col = clamp(col + (ign - 0.5) / 255.0, 0.0, 1.0);

    return half4(half3(col * uRoomAlpha), half(uRoomAlpha));
}
"""

@Composable
fun LegacyArtAtmosphereLayer(
    artUrl: String?,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val reducedMotion = rememberReducedMotion()

    // Keep previous artwork visible during decoding to avoid blank frames
    var base by remember { mutableStateOf<Bitmap?>(null) }
    var overlay by remember { mutableStateOf<Bitmap?>(null) }
    val reveal = remember { Animatable(1f) }

    LaunchedEffect(artUrl) {
        if (artUrl.isNullOrBlank()) {
            if (overlay == null && base == null) return@LaunchedEffect
            overlay = overlay ?: base
            base = null
            reveal.animateTo(
                0f,
                tween(if (reducedMotion) 0 else DISSOLVE_DURATION_MS, easing = FastOutLinearInEasing),
            )
            overlay = null
            reveal.snapTo(1f)
            return@LaunchedEffect
        }
        val result = context.imageLoader.execute(
            ImageRequest.Builder(context)
                .data(artUrl)
                .size(96, 96)
                .build(),
        )
        val bitmap = (result.image as? BitmapImage)?.bitmap ?: return@LaunchedEffect
        val software = if (bitmap.config == Bitmap.Config.HARDWARE) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            bitmap
        }
        val washed = withContext(Dispatchers.Default) {
            gaussianWash(software)
        }
        // Crossfade to new artwork or update current transition in flight
        if (overlay != null && base == null) {
            overlay = washed
        } else {
            base = overlay ?: base
            overlay = washed
            reveal.snapTo(0f)
        }
        if (reducedMotion) {
            reveal.snapTo(1f)
        } else {
            reveal.animateTo(1f, tween(ARRIVAL_DURATION_MS, easing = FastOutSlowInEasing))
        }
        base = null
    }

    val shaderRenderer = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { AgslAtmosphereRenderer() }.getOrNull()
        } else {
            null
        }
    }
    val fallbackCache = remember { FallbackAtmosphereCache() }
    val baseImageBitmap = remember(base, shaderRenderer) {
        if (shaderRenderer == null) base?.asImageBitmap() else null
    }
    val overlayImageBitmap = remember(overlay, shaderRenderer) {
        if (shaderRenderer == null) overlay?.asImageBitmap() else null
    }
    val saturationFilter = remember {
        ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(1.18f) })
    }

    Box(modifier = modifier.fillMaxSize().clipToBounds()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas
            val hasArt = base != null || overlay != null
            if (!hasArt) return@Canvas

            val progress = reveal.value.coerceIn(0f, 1f)
            val roomAlpha = if (base == null) progress else 1f
            val extraZoom = ARRIVAL_ZOOM * (1f - progress)

            if (shaderRenderer != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                shaderRenderer.draw(
                    drawScope = this,
                    base = base,
                    overlay = overlay,
                    baseAlpha = if (base != null) 1f else 0f,
                    overlayAlpha = if (overlay != null) progress else 0f,
                    overlayZoom = extraZoom,
                    roomAlpha = roomAlpha,
                    tint = tint,
                )
            } else {
                baseImageBitmap?.let { art ->
                    drawWashedArt(art, saturationFilter, alpha = 1f, extraZoom = 0f)
                }
                overlayImageBitmap?.let { art ->
                    drawWashedArt(art, saturationFilter, alpha = progress, extraZoom = extraZoom)
                }
                fallbackCache.drawOverlays(
                    drawScope = this,
                    roomAlpha = roomAlpha,
                    tint = tint,
                )
            }
        }
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class AgslAtmosphereRenderer {
    private val runtimeShader = RuntimeShader(ART_ATMOSPHERE_AGSL)
    private val paint = Paint().apply {
        isDither = false
        isAntiAlias = false
        flags = flags and Paint.DITHER_FLAG.inv()
        shader = runtimeShader
    }
    private val fallbackBitmap: Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).apply {
        setPixel(0, 0, TempoDarkBackground.toArgb())
    }
    private val fallbackShader: BitmapShader = createLinearClampShader(fallbackBitmap)

    private var lastBaseBitmap: Bitmap? = null
    private var baseShader: BitmapShader = fallbackShader
    private var lastOverlayBitmap: Bitmap? = null
    private var overlayShader: BitmapShader = fallbackShader
    private var shadersBound = false

    fun draw(
        drawScope: DrawScope,
        base: Bitmap?,
        overlay: Bitmap?,
        baseAlpha: Float,
        overlayAlpha: Float,
        overlayZoom: Float,
        roomAlpha: Float,
        tint: Color,
    ) {
        if (base !== lastBaseBitmap || !shadersBound) {
            lastBaseBitmap = base
            baseShader = if (base != null) createLinearClampShader(base) else fallbackShader
            runtimeShader.setInputShader("uBaseArt", baseShader)
        }
        if (overlay !== lastOverlayBitmap || !shadersBound) {
            lastOverlayBitmap = overlay
            overlayShader = if (overlay != null) createLinearClampShader(overlay) else fallbackShader
            runtimeShader.setInputShader("uOverlayArt", overlayShader)
        }
        shadersBound = true

        val w = drawScope.size.width
        val h = drawScope.size.height
        val baseBmp = base ?: fallbackBitmap
        val overBmp = overlay ?: fallbackBitmap

        runtimeShader.setFloatUniform("uSize", w, h)
        runtimeShader.setFloatUniform("uBaseSize", baseBmp.width.toFloat(), baseBmp.height.toFloat())
        runtimeShader.setFloatUniform("uOverlaySize", overBmp.width.toFloat(), overBmp.height.toFloat())
        runtimeShader.setFloatUniform("uBaseAlpha", baseAlpha)
        runtimeShader.setFloatUniform("uOverlayAlpha", overlayAlpha)
        runtimeShader.setFloatUniform("uOverlayZoom", overlayZoom)
        runtimeShader.setFloatUniform("uRoomAlpha", roomAlpha)
        runtimeShader.setFloatUniform("uTint", tint.red, tint.green, tint.blue)
        runtimeShader.setFloatUniform(
            "uBgColor",
            TempoDarkBackground.red,
            TempoDarkBackground.green,
            TempoDarkBackground.blue,
        )

        drawScope.drawIntoCanvas { canvas ->
            canvas.nativeCanvas.drawRect(0f, 0f, w, h, paint)
        }
    }

    private fun createLinearClampShader(bitmap: Bitmap): BitmapShader =
        BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
        }
}

private class FallbackAtmosphereCache {
    private var lastW = -1f
    private var lastH = -1f
    private var lastTint: Color = Color.Unspecified

    private val scrimPaint = noDitherPaint()
    private val tintPaint = noDitherPaint()
    private val vignettePaint = noDitherPaint()

    fun drawOverlays(
        drawScope: DrawScope,
        roomAlpha: Float,
        tint: Color,
    ) {
        val w = drawScope.size.width
        val h = drawScope.size.height
        val maxDim = max(w, h).coerceAtLeast(1f)
        val sizeChanged = w != lastW || h != lastH

        if (sizeChanged) {
            scrimPaint.shader = android.graphics.LinearGradient(
                0f,
                0f,
                0f,
                h,
                intArrayOf(
                    TempoDarkBackground.copy(alpha = 0.56f).toArgb(),
                    TempoDarkBackground.copy(alpha = 0.36f).toArgb(),
                    TempoDarkBackground.copy(alpha = 0.66f).toArgb(),
                    TempoDarkBackground.copy(alpha = 0.88f).toArgb(),
                ),
                floatArrayOf(0f, 0.26f, 0.60f, 1f),
                Shader.TileMode.CLAMP,
            )
            vignettePaint.shader = android.graphics.RadialGradient(
                w * 0.5f,
                h * 0.45f,
                maxDim * 0.90f,
                intArrayOf(
                    0x00000000,
                    TempoDarkBackground.copy(alpha = 0.36f).toArgb(),
                ),
                floatArrayOf(0.25f, 1f),
                Shader.TileMode.CLAMP,
            )
            lastW = w
            lastH = h
        }

        if (sizeChanged || tint != lastTint) {
            tintPaint.shader = android.graphics.RadialGradient(
                w * 0.5f,
                h * 0.28f,
                maxDim * 0.82f,
                intArrayOf(
                    tint.copy(alpha = 0.15f).toArgb(),
                    0x00000000,
                ),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP,
            )
            lastTint = tint
        }

        val alphaByte = (roomAlpha * 255f).roundToInt().coerceIn(0, 255)
        scrimPaint.alpha = alphaByte
        tintPaint.alpha = alphaByte
        vignettePaint.alpha = alphaByte

        drawScope.drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            native.drawRect(0f, 0f, w, h, scrimPaint)
            native.drawRect(0f, 0f, w, h, tintPaint)
            native.drawRect(0f, 0f, w, h, vignettePaint)
        }
    }

    private fun noDitherPaint(): Paint = Paint().apply {
        isDither = false
        isAntiAlias = true
        flags = flags and Paint.DITHER_FLAG.inv()
    }
}

private fun DrawScope.drawWashedArt(
    image: ImageBitmap,
    saturationFilter: ColorFilter?,
    alpha: Float,
    extraZoom: Float,
) {
    val w = size.width
    val h = size.height
    val scale = max(w / image.width, h / image.height) * 1.25f * (1f + extraZoom)
    val dstW = image.width * scale
    val dstH = image.height * scale
    drawImage(
        image = image,
        srcOffset = IntOffset.Zero,
        srcSize = IntSize(image.width, image.height),
        dstOffset = IntOffset(
            ((w - dstW) / 2f).roundToInt(),
            ((h - dstH) / 2f).roundToInt(),
        ),
        dstSize = IntSize(dstW.roundToInt(), dstH.roundToInt()),
        alpha = alpha,
        colorFilter = saturationFilter,
    )
}

/**
 * Approximates a Gaussian blur using three passes of a separable box blur.
 */
private fun gaussianWash(source: Bitmap): Bitmap {
    val w = source.width
    val h = source.height
    val pixels = IntArray(w * h)
    source.getPixels(pixels, 0, w, 0, 0, w, h)
    val radius = max(3, min(w, h) / 6)
    repeat(3) {
        boxBlurHorizontal(pixels, w, h, radius)
        boxBlurVertical(pixels, w, h, radius)
    }
    return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
}

private fun boxBlurHorizontal(p: IntArray, w: Int, h: Int, r: Int) {
    val out = IntArray(p.size)
    val window = 2 * r + 1
    for (y in 0 until h) {
        val row = y * w
        var sr = 0
        var sg = 0
        var sb = 0
        for (i in -r..r) {
            val px = p[row + i.coerceIn(0, w - 1)]
            sr += (px shr 16) and 0xFF
            sg += (px shr 8) and 0xFF
            sb += px and 0xFF
        }
        for (x in 0 until w) {
            out[row + x] =
                (0xFF shl 24) or ((sr / window) shl 16) or ((sg / window) shl 8) or (sb / window)
            val add = p[row + (x + r + 1).coerceAtMost(w - 1)]
            val sub = p[row + (x - r).coerceAtLeast(0)]
            sr += ((add shr 16) and 0xFF) - ((sub shr 16) and 0xFF)
            sg += ((add shr 8) and 0xFF) - ((sub shr 8) and 0xFF)
            sb += (add and 0xFF) - (sub and 0xFF)
        }
    }
    System.arraycopy(out, 0, p, 0, p.size)
}

private fun boxBlurVertical(p: IntArray, w: Int, h: Int, r: Int) {
    val out = IntArray(p.size)
    val window = 2 * r + 1
    for (x in 0 until w) {
        var sr = 0
        var sg = 0
        var sb = 0
        for (i in -r..r) {
            val px = p[i.coerceIn(0, h - 1) * w + x]
            sr += (px shr 16) and 0xFF
            sg += (px shr 8) and 0xFF
            sb += px and 0xFF
        }
        for (y in 0 until h) {
            out[y * w + x] =
                (0xFF shl 24) or ((sr / window) shl 16) or ((sg / window) shl 8) or (sb / window)
            val add = p[(y + r + 1).coerceAtMost(h - 1) * w + x]
            val sub = p[(y - r).coerceAtLeast(0) * w + x]
            sr += ((add shr 16) and 0xFF) - ((sub shr 16) and 0xFF)
            sg += ((add shr 8) and 0xFF) - ((sub shr 8) and 0xFF)
            sb += (add and 0xFF) - (sub and 0xFF)
        }
    }
    System.arraycopy(out, 0, p, 0, p.size)
}


/**
 * Background of the song, album and artist screens: colours taken from the artwork, normalised
 * to soft tones and drawn as glows (DESIGN.md §0). The cover itself is never stretched behind
 * the page, which is what made it look pixelated.
 */
@Composable
fun ArtAtmosphereLayer(
    artUrl: String?,
    @Suppress("UNUSED_PARAMETER") tint: Color,
    modifier: Modifier = Modifier,
) {
    me.avinas.tempo.ui.design.ArtBackdrop(artUrl, modifier.fillMaxSize(), intensity = 1f, drift = true, fullScreen = true)
}
