package me.avinas.tempo.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.avinas.tempo.ui.theme.StorySerifFamily
import me.avinas.tempo.ui.theme.rememberReducedMotion
import java.util.Locale
import kotlin.math.roundToInt

@Immutable
internal data class RecapMeshPalette(
    val base: Color,
    val primary: Color,
    val secondary: Color,
    val glow: Color,
)

private const val RECAP_MESH_GRAIN_AGSL = """
uniform float2 uSize;
uniform float3 uBase;
uniform float3 uPrimary;
uniform float3 uSecondary;
uniform float3 uGlow;

float hash12(float2 p) {
    float3 p3 = fract(float3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float lobe(float2 uv, float2 center, float2 radii, float angle) {
    float2 d = uv - center;
    float c = cos(angle);
    float s = sin(angle);
    float2 r = float2(d.x * c - d.y * s, d.x * s + d.y * c) / max(radii, float2(0.01));
    return exp(-dot(r, r) * 1.45);
}

half4 main(float2 fragCoord) {
    float2 uv = fragCoord / max(uSize, float2(1.0));
    float3 col = uBase;

    float w1 = lobe(uv, float2(0.24, 0.22), float2(0.54, 0.34), -0.32);
    float w2 = lobe(uv, float2(0.62, 0.44), float2(0.60, 0.30), 0.24);
    float w3 = lobe(uv, float2(0.76, 0.78), float2(0.56, 0.40), -0.22);
    float w4 = lobe(uv, float2(0.18, 0.82), float2(0.46, 0.34), 0.18);

    col = mix(col, uPrimary, clamp(w1 * 0.88, 0.0, 0.92));
    col = mix(col, uSecondary, clamp(w2 * 0.84, 0.0, 0.88));
    col = mix(col, uGlow, clamp(w3 * 0.82, 0.0, 0.86));
    col = mix(col, mix(uPrimary, uBase, 0.35), clamp(w4 * 0.55, 0.0, 0.65));

    // Readability conditioning so light editorial typography stays legible over bright hues.
    float topScrim = (1.0 - smoothstep(0.0, 0.18, uv.y)) * 0.12;
    float botScrim = smoothstep(0.44, 1.0, uv.y) * 0.46;
    col *= (1.0 - max(topScrim, botScrim));

    // Heavy triangular 35mm film grain + shadow dust floor.
    float2 gCoord = floor(fragCoord * 0.68);
    float h1 = hash12(gCoord);
    float h2 = hash12(gCoord + float2(17.3, 41.7));
    float tri = h1 + h2 - 1.0;
    float3 warmSpeck = float3(tri * 0.095, tri * 0.090, tri * 0.084);
    float shadowDust = max(0.0, h1 - 0.42) * 0.075;
    col = clamp(col + warmSpeck + float3(shadowDust), 0.0, 1.0);

    return half4(half3(col), half(1.0));
}
"""

/** Process-shared lazy grain bitmaps/paints so API 26–32 / software renders reuse one tile. */
private object SharedSoftwareGrain {
    private val bitmap: Bitmap by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { buildTileableFilmGrainBitmap() }
    val grainPaint: Paint by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        Paint().apply {
            isAntiAlias = false
            isFilterBitmap = false
            shader = BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            xfermode = PorterDuffXfermode(PorterDuff.Mode.OVERLAY)
        }
    }
    val dustPaint: Paint by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        Paint().apply {
            isAntiAlias = false
            isFilterBitmap = false
            alpha = 28
            shader = BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
        }
    }
}

private fun buildTileableFilmGrainBitmap(sizePx: Int = 192): Bitmap {
    val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val pixels = IntArray(sizePx * sizePx)
    val cell = 2
    var seed = 0x133742
    fun nextRand(): Float {
        seed = seed * 1664525 + 1013904223
        return ((seed ushr 8) and 0xFFFFFF) / 16777216f
    }
    var y = 0
    while (y < sizePx) {
        var x = 0
        while (x < sizePx) {
            val tri = (nextRand() + nextRand() - 1f) * 58f
            val warm = (nextRand() - 0.5f) * 8f
            val base = 128f + tri
            val r = (base + warm).roundToInt().coerceIn(0, 255)
            val g = base.roundToInt().coerceIn(0, 255)
            val b = (base - warm * 0.6f).roundToInt().coerceIn(0, 255)
            val argb = (0xA8 shl 24) or (r shl 16) or (g shl 8) or b
            for (dy in 0 until cell) {
                val py = y + dy
                if (py >= sizePx) continue
                val row = py * sizePx
                for (dx in 0 until cell) {
                    val px = x + dx
                    if (px < sizePx) pixels[row + px] = argb
                }
            }
            x += cell
        }
        y += cell
    }
    bmp.setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
    return bmp
}

/**
 * Shared full-bleed modal host for Tempo's editorial popups: owns the scrim,
 * `safeDrawing` window insets, reduced-motion entrance clock, and guarded
 * animated dismissal without firing stale navigation actions on configuration changes.
 */
@Composable
internal fun MonopoDialogHost(
    canDismiss: Boolean = true,
    closeLabel: String,
    horizontalPadding: Dp = 18.dp,
    verticalPadding: Dp = 20.dp,
    scrimTopAlpha: Float = 0.56f,
    scrimBottomAlpha: Float = 0.85f,
    useScaleEntrance: Boolean = false,
    onDismiss: () -> Unit,
    content: @Composable (
        maxWidth: Dp,
        maxHeight: Dp,
        entrance: () -> Float,
        isLeaving: Boolean,
        leaveAndRun: (() -> Unit) -> Unit,
    ) -> Unit,
) {
    val reducedMotion = rememberReducedMotion()
    var visible by remember { mutableStateOf(reducedMotion) }
    var leaving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        if (!leaving) visible = true
    }

    val entrance = remember { Animatable(if (reducedMotion) 1f else 0f) }
    LaunchedEffect(visible, reducedMotion) {
        if (visible) {
            if (reducedMotion) {
                entrance.snapTo(1f)
            } else if (entrance.value < 1f) {
                delay(60)
                entrance.animateTo(1f, tween(durationMillis = 680, easing = FastOutSlowInEasing))
            }
        }
    }

    fun leaveAndRun(action: () -> Unit) {
        if (leaving) return
        leaving = true
        if (!visible || reducedMotion) {
            visible = false
            action()
            return
        }
        visible = false
        scope.launch {
            delay(175)
            action()
        }
    }

    Dialog(
        onDismissRequest = { if (canDismiss) leaveAndRun(onDismiss) },
        properties = DialogProperties(
            dismissOnBackPress = canDismiss,
            dismissOnClickOutside = canDismiss,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(Modifier.fillMaxSize()) {
            AnimatedVisibility(
                visible = visible,
                enter = if (reducedMotion) EnterTransition.None else fadeIn(tween(220)),
                exit = if (reducedMotion) ExitTransition.None else fadeOut(tween(160)),
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Black.copy(alpha = scrimTopAlpha),
                                    Color.Black.copy(alpha = scrimBottomAlpha),
                                )
                            )
                        )
                        // Hide the full-screen backdrop container from TalkBack so focus starts inside the sheet.
                        .clearAndSetSemantics {}
                        .clickable(
                            enabled = canDismiss,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClickLabel = closeLabel,
                            onClick = { leaveAndRun(onDismiss) },
                        )
                )
            }

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = horizontalPadding, vertical = verticalPadding),
                contentAlignment = Alignment.Center,
            ) {
                AnimatedVisibility(
                    visible = visible,
                    enter = when {
                        reducedMotion -> EnterTransition.None
                        useScaleEntrance -> scaleIn(
                            initialScale = 0.94f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMediumLow,
                            ),
                        ) + fadeIn(tween(200))
                        else -> slideInVertically(
                            initialOffsetY = { it / 6 },
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMedium,
                            ),
                        ) + fadeIn(tween(220))
                    },
                    exit = when {
                        reducedMotion -> ExitTransition.None
                        useScaleEntrance -> scaleOut(targetScale = 0.97f, animationSpec = tween(150)) +
                            fadeOut(tween(130))
                        else -> slideOutVertically(targetOffsetY = { it / 6 }, animationSpec = tween(180)) +
                            fadeOut(tween(160))
                    },
                ) {
                    content(maxWidth, maxHeight, { entrance.value }, leaving, ::leaveAndRun)
                }
            }
        }
    }
}

/**
 * Multi-stop organic mesh field coated with 35mm triangular film grain (AGSL on API 33+
 * hardware-accelerated canvases; tileable BitmapShader fallback under software / Robolectric).
 */
@Composable
internal fun BoxScope.RecapMonopoBackdrop(palette: RecapMeshPalette) {
    val reducedMotion = rememberReducedMotion()
    val animMs = if (reducedMotion) 0 else 480
    val base by animateColorAsState(palette.base, tween(animMs, easing = FastOutSlowInEasing), label = "mesh_base")
    val primary by animateColorAsState(palette.primary, tween(animMs, easing = FastOutSlowInEasing), label = "mesh_primary")
    val secondary by animateColorAsState(palette.secondary, tween(animMs, easing = FastOutSlowInEasing), label = "mesh_secondary")
    val glow by animateColorAsState(palette.glow, tween(animMs, easing = FastOutSlowInEasing), label = "mesh_glow")

    val agslState = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                val shader = RuntimeShader(RECAP_MESH_GRAIN_AGSL)
                val paint = Paint().apply {
                    isDither = false
                    isAntiAlias = false
                    flags = flags and Paint.DITHER_FLAG.inv()
                    this.shader = shader
                }
                shader to paint
            }.getOrNull()
        } else {
            null
        }
    }

    Box(
        Modifier
            .matchParentSize()
            .drawBehind {
                val w = size.width.coerceAtLeast(1f)
                val h = size.height.coerceAtLeast(1f)

                var renderedByAgsl = false
                drawIntoCanvas { canvas ->
                    val nativeCanvas = canvas.nativeCanvas
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && agslState != null && nativeCanvas.isHardwareAccelerated) {
                        renderedByAgsl = runCatching {
                            val (shader, paint) = agslState
                            shader.setFloatUniform("uSize", w, h)
                            shader.setFloatUniform("uBase", base.red, base.green, base.blue)
                            shader.setFloatUniform("uPrimary", primary.red, primary.green, primary.blue)
                            shader.setFloatUniform("uSecondary", secondary.red, secondary.green, secondary.blue)
                            shader.setFloatUniform("uGlow", glow.red, glow.green, glow.blue)
                            nativeCanvas.drawRect(0f, 0f, w, h, paint)
                            true
                        }.getOrElse { false }
                    }
                }

                if (!renderedByAgsl) {
                    drawIntoCanvas { canvas ->
                        val nativeCanvas = canvas.nativeCanvas
                        val saveCount = nativeCanvas.saveLayer(0f, 0f, w, h, null)
                        try {
                            drawRect(base)
                            drawRect(
                                Brush.radialGradient(
                                    colors = listOf(primary.copy(alpha = 0.88f), Color.Transparent),
                                    center = Offset(w * 0.24f, h * 0.22f),
                                    radius = w * 0.78f,
                                )
                            )
                            drawRect(
                                Brush.radialGradient(
                                    colors = listOf(secondary.copy(alpha = 0.82f), Color.Transparent),
                                    center = Offset(w * 0.64f, h * 0.44f),
                                    radius = w * 0.84f,
                                )
                            )
                            drawRect(
                                Brush.radialGradient(
                                    colors = listOf(glow.copy(alpha = 0.80f), Color.Transparent),
                                    center = Offset(w * 0.76f, h * 0.78f),
                                    radius = w * 0.78f,
                                )
                            )
                            drawRect(
                                Brush.verticalGradient(
                                    0.0f to Color.Black.copy(alpha = 0.12f),
                                    0.20f to Color.Transparent,
                                    0.44f to Color.Transparent,
                                    1.0f to Color.Black.copy(alpha = 0.46f),
                                )
                            )
                            nativeCanvas.drawRect(0f, 0f, w, h, SharedSoftwareGrain.grainPaint)
                            nativeCanvas.drawRect(0f, 0f, w, h, SharedSoftwareGrain.dustPaint)
                        } finally {
                            nativeCanvas.restoreToCount(saveCount)
                        }
                    }
                }
            }
    )
}

/** Shared top archival watermark row with optional subtitle below it and close button on the right. */
@Composable
internal fun MonopoWatermarkHeader(
    watermark: String,
    closeLabel: String,
    onClose: () -> Unit,
    subtitle: String? = null,
    closeEnabled: Boolean = true,
) {
    val fontScale = LocalDensity.current.fontScale.coerceIn(1f, 2f)
    val trackedSpacing = (2.0f / fontScale).sp

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = watermark.uppercase(me.avinas.tempo.ui.design.currentLocale()),
                color = Color.White.copy(alpha = 0.70f),
                fontSize = 10.5.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = trackedSpacing,
                maxLines = 2,
                overflow = TextOverflow.Clip,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = Color.White.copy(alpha = 0.86f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.3.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        NeoRecapCloseButton(
            label = closeLabel,
            onClick = onClose,
            enabled = closeEnabled,
        )
    }
}

@Composable
internal fun MonopoHorizonDivider(alpha: Float = 0.15f) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(Color.White.copy(alpha = alpha))
    )
}

@Composable
internal fun MonopoMaybeLaterButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    alpha: Float = 0.68f,
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
        colors = ButtonDefaults.textButtonColors(
            contentColor = Color.White.copy(alpha = alpha),
            disabledContentColor = Color.White.copy(alpha = alpha * 0.5f),
        ),
        shape = RoundedCornerShape(24.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Text(
            text = text,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.1.sp,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Fits an editorial `StorySerifFamily` italic headline inside [maxWidthPx], optionally
 * preferring a single line before stepping down to fit inside two balanced lines.
 */
internal fun fitEditorialHeadlineSize(
    measurer: TextMeasurer,
    text: String,
    startSp: Float,
    minSp: Float,
    preferSingleLine: Boolean,
    lineHeightRatio: Float,
    maxWidthPx: Int,
): Float {
    if (maxWidthPx <= 0) return minSp
    var size = startSp
    if (preferSingleLine) {
        while (size >= 26f) {
            val measured = measurer.measure(
                text = AnnotatedString(text),
                style = TextStyle(
                    fontFamily = StorySerifFamily,
                    fontStyle = FontStyle.Italic,
                    fontWeight = FontWeight.Normal,
                    fontSize = size.sp,
                    letterSpacing = (-0.3).sp,
                ),
                maxLines = 1,
                softWrap = false,
            )
            if (measured.size.width <= maxWidthPx) return size
            size -= 0.5f
        }
    }
    while (size > minSp) {
        val measured = measurer.measure(
            text = AnnotatedString(text),
            style = TextStyle(
                fontFamily = StorySerifFamily,
                fontStyle = FontStyle.Italic,
                fontWeight = FontWeight.Normal,
                fontSize = size.sp,
                lineHeight = (size * lineHeightRatio).sp,
                letterSpacing = (-0.3).sp,
            ),
            constraints = Constraints(maxWidth = maxWidthPx),
        )
        if (measured.lineCount <= 2) return size
        size -= 0.5f
    }
    return minSp
}

/**
 * Moulded warm-ivory neo-skeuomorphic CTA pill matching Tempo's hardware
 * button vocabulary (`NeoSpotlightCta` / `NeoSearchDiscButton`): overhead
 * radial specular crown, convex body, 1dp directional rim, keyboard focus ring,
 * and physical press-sink.
 */
@Composable
internal fun NeoRecapPrimaryButton(
    text: String,
    compact: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isLoading: Boolean = false,
    loadingLabel: String? = null,
) {
    val reducedMotion = rememberReducedMotion()
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val isFocused by interactionSource.collectIsFocusedAsState()
    val interactive = enabled && !isLoading
    val minHeight = if (compact) 48.dp else 52.dp
    val shape = remember { RoundedCornerShape(999.dp) }
    val animMs = if (reducedMotion) 0 else 110

    val lift by animateDpAsState(
        targetValue = when {
            !interactive -> 2.dp
            isPressed -> 2.dp
            else -> 8.dp
        },
        animationSpec = tween(animMs, easing = FastOutSlowInEasing),
        label = "recap_cta_lift",
    )
    val sink by animateDpAsState(
        targetValue = if (interactive && isPressed && !reducedMotion) 1.5.dp else 0.dp,
        animationSpec = tween(animMs, easing = FastOutSlowInEasing),
        label = "recap_cta_sink",
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .graphicsLayer {
                translationY = sink.toPx()
                alpha = if (enabled) 1f else 0.62f
            }
            .shadow(
                elevation = lift,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.50f),
                spotColor = Color.Black.copy(alpha = 0.65f),
            )
            .clip(shape)
            .clickable(
                enabled = interactive,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics(mergeDescendants = true) {
                if (isLoading) {
                    contentDescription = loadingLabel ?: text
                    disabled()
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            val borderPad = 1.dp.toPx()
            if (w <= borderPad || h <= borderPad) return@Canvas
            val r = h / 2f

            drawRoundRect(
                brush = Brush.verticalGradient(
                    0.0f to Color(0xFFFAF7F5),
                    0.56f to Color(0xFFEAE2DF),
                    1.0f to Color(0xFFCFC4C0),
                ),
                size = Size(w, h),
                cornerRadius = CornerRadius(r, r),
            )

            drawRoundRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.White.copy(alpha = if (!interactive || isPressed) 0.45f else 0.85f),
                        Color.Transparent,
                    ),
                    center = Offset(w * 0.5f, h * 0.08f),
                    radius = (w * 0.55f).coerceAtLeast(1f),
                ),
                size = Size(w, h),
                cornerRadius = CornerRadius(r, r),
            )

            drawRoundRect(
                brush = Brush.verticalGradient(
                    0.0f to Color.White.copy(alpha = 0.92f),
                    0.5f to Color.White.copy(alpha = 0.16f),
                    1.0f to Color(0xFF100C0D).copy(alpha = 0.28f),
                ),
                topLeft = Offset(0.5.dp.toPx(), 0.5.dp.toPx()),
                size = Size((w - 1.dp.toPx()).coerceAtLeast(1f), (h - 1.dp.toPx()).coerceAtLeast(1f)),
                cornerRadius = CornerRadius(r, r),
                style = Stroke(width = 1.dp.toPx()),
            )

            drawRoundRect(
                color = Color(0xFF0A0608).copy(alpha = 0.45f),
                topLeft = Offset(0.25.dp.toPx(), 0.25.dp.toPx()),
                size = Size((w - 0.5.dp.toPx()).coerceAtLeast(1f), (h - 0.5.dp.toPx()).coerceAtLeast(1f)),
                cornerRadius = CornerRadius(r, r),
                style = Stroke(width = 0.75.dp.toPx()),
            )

            if (isFocused) {
                drawRoundRect(
                    color = Color(0xFF100C0D).copy(alpha = 0.85f),
                    topLeft = Offset(2.dp.toPx(), 2.dp.toPx()),
                    size = Size((w - 4.dp.toPx()).coerceAtLeast(1f), (h - 4.dp.toPx()).coerceAtLeast(1f)),
                    cornerRadius = CornerRadius(r, r),
                    style = Stroke(width = 2.dp.toPx()),
                )
            }
        }

        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                color = Color(0xFF100C0D),
                strokeWidth = 2.dp,
            )
        } else {
            Text(
                text = text,
                color = Color(0xFF100C0D),
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.1).sp,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
            )
        }
    }
}

/**
 * Recessed 48dp-accessible circular hairline close well shared across editorial popups.
 */
@Composable
internal fun NeoRecapCloseButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val reducedMotion = rememberReducedMotion()
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val isFocused by interactionSource.collectIsFocusedAsState()
    val density = LocalDensity.current
    val sinkPx = with(density) { (if (enabled && isPressed && !reducedMotion) 1.dp else 0.dp).toPx() }

    Box(
        modifier = modifier
            .size(48.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .clip(CircleShape)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(34.dp)
                .graphicsLayer { translationY = sinkPx }
                .clip(CircleShape)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Black.copy(alpha = 0.44f),
                            Color.White.copy(alpha = 0.08f),
                        )
                    )
                )
                .border(
                    width = if (isFocused) 2.dp else 1.dp,
                    color = Color.White.copy(alpha = if (isFocused) 0.90f else 0.14f),
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(11.dp)) {
                val stroke = 1.55.dp.toPx()
                val inset = stroke / 2f
                drawLine(
                    Color.White.copy(alpha = 0.80f),
                    Offset(inset, inset),
                    Offset(size.width - inset, size.height - inset),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    Color.White.copy(alpha = 0.80f),
                    Offset(size.width - inset, inset),
                    Offset(inset, size.height - inset),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}
