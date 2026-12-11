package me.avinas.tempo.ui.components

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.util.LongSparseArray
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import me.avinas.tempo.ui.theme.HomeAccentMuted
import me.avinas.tempo.ui.theme.TempoPrimary

/**
 * Holds a recorded [GraphicsLayer] of the scrolling background content so
 * sibling G1 frosted glass surfaces can sample and blur it in real time on
 * Android 12+ (API 31+).
 */
@Stable
class FrostedBackdropState internal constructor(
    val contentLayer: GraphicsLayer,
    val isPreBlurred: Boolean = false,
    val isStatic: Boolean = false,
) {
    var sourceOriginInRoot by mutableStateOf(Offset.Unspecified)
        internal set

    var hasRecordedContent by mutableStateOf(false)
        internal set

    internal var recordVersion by mutableLongStateOf(0L)
    internal var lastRecordedSize: IntSize = IntSize.Zero
    internal var lastStaticKey: Any? = null
}

val LocalFrostedBackdrop = compositionLocalOf<FrostedBackdropState?> { null }

@Composable
fun rememberFrostedBackdropState(
    isPreBlurred: Boolean = false,
    isStatic: Boolean = false,
): FrostedBackdropState {
    val contentLayer = rememberGraphicsLayer()
    return remember(contentLayer, isPreBlurred, isStatic) {
        FrostedBackdropState(
            contentLayer = contentLayer,
            isPreBlurred = isPreBlurred,
            isStatic = isStatic,
        )
    }
}

/**
 * Records this subtree into [state] so floating G1 glass overlays can render
 * a real hardware-blurred backdrop behind themselves.
 */
fun Modifier.frostedBackdropSource(
    state: FrostedBackdropState,
    enabled: Boolean = true,
    staticKey: Any? = null,
): Modifier =
    this
        .onGloballyPositioned { coords ->
            state.sourceOriginInRoot = coords.positionInRoot()
        }
        .drawWithContent {
            if (!enabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                drawContent()
                return@drawWithContent
            }

            val currentSize = IntSize(size.width.roundToInt(), size.height.roundToInt())
            if (currentSize.width <= 0 || currentSize.height <= 0) {
                drawContent()
                return@drawWithContent
            }

            val shouldRecord =
                !state.isStatic ||
                    !state.hasRecordedContent ||
                    state.lastRecordedSize != currentSize ||
                    state.lastStaticKey != staticKey

            if (shouldRecord) {
                state.contentLayer.record {
                    this@drawWithContent.drawContent()
                }
                state.lastRecordedSize = currentSize
                state.lastStaticKey = staticKey
                state.hasRecordedContent = true
                state.recordVersion++
            }
            drawLayer(state.contentLayer)
        }

private val G1RenderEffectCache = LongSparseArray<androidx.compose.ui.graphics.RenderEffect>()

@RequiresApi(Build.VERSION_CODES.S)
private fun getCachedG1RenderEffect(
    blurPxRounded: Int,
    saturation: Float,
    brightness: Float,
): androidx.compose.ui.graphics.RenderEffect {
    val satInt = (saturation * 100f).roundToInt()
    val brightInt = (brightness * 100f).roundToInt()
    val key = (blurPxRounded.toLong() shl 32) or
        ((satInt.toLong() and 0xFFFFL) shl 16) or
        (brightInt.toLong() and 0xFFFFL)
    val cached = G1RenderEffectCache.get(key)
    if (cached != null) return cached

    val colorMatrix = ColorMatrix().apply {
        setSaturation(saturation)
        postConcat(
            ColorMatrix().apply {
                setScale(brightness, brightness, brightness, 1f)
            },
        )
    }
    val colorFilter = ColorMatrixColorFilter(colorMatrix)
    val created = if (blurPxRounded <= 0) {
        RenderEffect.createColorFilterEffect(colorFilter).asComposeRenderEffect()
    } else {
        val blurEffect = RenderEffect.createBlurEffect(
            blurPxRounded.toFloat(),
            blurPxRounded.toFloat(),
            Shader.TileMode.CLAMP,
        )
        RenderEffect.createColorFilterEffect(colorFilter, blurEffect).asComposeRenderEffect()
    }
    G1RenderEffectCache.put(key, created)
    return created
}

/**
 * Draws a hardware-blurred, saturated, brightness-lifted snapshot of [state]
 * aligned to [surfaceOriginInRoot] on API 31+. Returns `true` if the live
 * blurred backdrop was drawn, or `false` if the caller should use its
 * non-blur fallback opacity.
 */
internal fun DrawScope.drawG1BlurredBackdrop(
    state: FrostedBackdropState?,
    blurLayer: GraphicsLayer,
    surfaceOriginInRoot: Offset,
    blurRadius: Dp = 18.dp,
    saturation: Float = 1.45f,
    brightness: Float = 1.12f,
): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
    if (state == null || !state.hasRecordedContent) return false
    if (state.recordVersion < 0L) return false
    if (size.width < 1f || size.height < 1f) return false
    if (state.sourceOriginInRoot == Offset.Unspecified || surfaceOriginInRoot == Offset.Unspecified) {
        return false
    }

    val downscale = 0.5f
    val scaledW = (size.width * downscale).roundToInt().coerceAtLeast(1)
    val scaledH = (size.height * downscale).roundToInt().coerceAtLeast(1)
    val sx = scaledW.toFloat() / size.width
    val sy = scaledH.toFloat() / size.height

    val blurPxRounded = if (state.isPreBlurred) {
        0
    } else {
        (blurRadius.toPx() * sx).roundToInt().coerceAtLeast(1)
    }
    val effect = getCachedG1RenderEffect(
        blurPxRounded = blurPxRounded,
        saturation = saturation,
        brightness = brightness,
    )
    if (blurLayer.renderEffect != effect) {
        blurLayer.renderEffect = effect
    }

    val offset = state.sourceOriginInRoot - surfaceOriginInRoot
    blurLayer.clip = true
    blurLayer.record(size = IntSize(scaledW, scaledH)) {
        scale(scaleX = sx, scaleY = sy, pivot = Offset.Zero) {
            translate(offset.x, offset.y) {
                drawLayer(state.contentLayer)
            }
        }
    }
    scale(scaleX = 1f / sx, scaleY = 1f / sy, pivot = Offset.Zero) {
        drawLayer(blurLayer)
    }
    return true
}

/**
 * Shared machined frosted glass surface painter: 3-stop body fill,
 * soft diagonal specular sheen, and restrained top catch-light / optional bottom rim shadow.
 */
internal fun DrawScope.drawG1MachinedSurface(
    topColor: Color,
    midColor: Color,
    bottomColor: Color,
    cornerRadiusPx: Float,
    sheenColor: Color = Color(0xFFFFF4F7),
    sheenAlpha: Float = 0.14f,
    topRimColor: Color = Color(0x6BFFF4F7),
    softBevelColor: Color = Color(0x1AFFF4F7),
    bottomRimShadow: Color = Color(0x281C1016),
    rimWidth: Dp = 1.0.dp,
    drawBottomRimShadow: Boolean = true,
) {
    val w = size.width
    val h = size.height
    val cr = cornerRadiusPx.coerceAtMost(minOf(w, h) / 2f).coerceAtLeast(0f)

    // 1. Backlit frosted body.
    drawRoundRect(
        brush = Brush.verticalGradient(
            0.0f to topColor,
            0.55f to midColor,
            1.0f to bottomColor,
        ),
        size = Size(w, h),
        cornerRadius = CornerRadius(cr, cr),
    )

    // 2. Restrained diagonal specular glass sheen.
    drawRoundRect(
        brush = Brush.linearGradient(
            0.0f to sheenColor.copy(alpha = sheenAlpha),
            0.40f to sheenColor.copy(alpha = sheenAlpha * 0.14f),
            0.62f to Color.Transparent,
            1.0f to sheenColor.copy(alpha = sheenAlpha * 0.42f),
            start = Offset.Zero,
            end = Offset(w * 0.72f, h),
        ),
        size = Size(w, h),
        cornerRadius = CornerRadius(cr, cr),
    )

    // 3. Soft top bevel glow + low-glare inner catch-light & bottom shadow rim.
    val softInset = 1.5.dp.toPx()
    val softRadius = (cr - softInset).coerceAtLeast(0f)
    drawRoundRect(
        brush = Brush.verticalGradient(
            0.0f to softBevelColor,
            0.18f to Color.Transparent,
        ),
        topLeft = Offset(softInset, softInset),
        size = Size((w - softInset * 2f).coerceAtLeast(0f), (h - softInset * 2f).coerceAtLeast(0f)),
        cornerRadius = CornerRadius(softRadius, softRadius),
        style = Stroke(width = 1.4.dp.toPx()),
    )

    val rimInset = (rimWidth.toPx() / 2f).coerceAtLeast(0.45.dp.toPx())
    val rimRadius = (cr - rimInset).coerceAtLeast(0f)
    drawRoundRect(
        brush = Brush.verticalGradient(
            0.0f to topRimColor,
            0.38f to Color.Transparent,
            0.76f to Color.Transparent,
            1.0f to if (drawBottomRimShadow) bottomRimShadow else Color.Transparent,
        ),
        topLeft = Offset(rimInset, rimInset),
        size = Size((w - rimInset * 2f).coerceAtLeast(0f), (h - rimInset * 2f).coerceAtLeast(0f)),
        cornerRadius = CornerRadius(rimRadius, rimRadius),
        style = Stroke(width = rimWidth.toPx()),
    )
}

/**
 * Screen atmosphere behind the tab screens. Delegates to the token-driven
 * [me.avinas.tempo.ui.design.AuroraBackground]; [topAccent] tints the main glow
 * (Profile passes its tier colour), otherwise the theme accent is used.
 */
@Composable
fun AmbientStudioAtmosphere(
    modifier: Modifier = Modifier,
    topAccent: Color? = null,
) {
    me.avinas.tempo.ui.design.AuroraBackground(modifier = modifier, emphasis = topAccent)
}
