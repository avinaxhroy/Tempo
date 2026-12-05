package me.avinas.tempo.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForwardIos
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.avinas.tempo.ui.theme.HomeAccentMuted
import me.avinas.tempo.ui.theme.TempoAccent
import me.avinas.tempo.ui.theme.TempoPrimary
import me.avinas.tempo.ui.theme.TempoPrimaryDeep
import me.avinas.tempo.ui.theme.TempoPrimaryDim
import me.avinas.tempo.ui.theme.TempoDarkSurfaceElevated
import me.avinas.tempo.ui.theme.TempoDarkSurfaceSunken
import me.avinas.tempo.ui.theme.TextOnAccent
import me.avinas.tempo.ui.theme.TextTertiary
import me.avinas.tempo.ui.theme.premiumClickable
import me.avinas.tempo.ui.theme.rememberReducedMotion

// ──────────────────────────────────────────────────────────────
// Neo-skeuomorphic Spotlight entry points.
//
// The rule: one matte body, one light source, one accent. The surface is a
// solid slab of deep Dusty Rose obsidian — lit top bevel, shadowed lip along
// the bottom, soft contact shadow. Nothing glows or flashes neon.
// ──────────────────────────────────────────────────────────────

private val SlabInk = Color(0xFF0A0507)

/** Body of the slab: deep Dusty Rose tinted surface built from [TempoPrimaryDeep], lit from the top-left. */
private fun slabFace(enabled: Boolean): Brush =
    if (enabled) {
        Brush.verticalGradient(
            0.0f to lerp(Color(0xFF181115), TempoPrimaryDeep, 0.34f),
            0.42f to lerp(Color(0xFF120D10), TempoPrimaryDeep, 0.24f),
            1.0f to lerp(Color(0xFF0C080A), TempoPrimaryDeep, 0.14f)
        )
    } else {
        Brush.verticalGradient(
            0.0f to Color(0xFF1C1A1B),
            1.0f to Color(0xFF0D0B0C)
        )
    }

/** Disc body: primary Dusty Rose — lit [TempoAccent] crown, [TempoPrimary] body, [TempoPrimaryDim] base. */
private fun discFace(enabled: Boolean): Brush =
    if (enabled) {
        Brush.verticalGradient(
            0.0f to TempoAccent,
            0.55f to TempoPrimary,
            1.0f to TempoPrimaryDim
        )
    } else {
        Brush.verticalGradient(
            0.0f to Color(0xFF2C3332),
            1.0f to Color(0xFF191F1E)
        )
    }

/**
 * A raised, solid card with a lit bevel and a shadowed lip. Pass [onClick] to make
 * the whole slab a button; it sinks toward the floor while pressed.
 */
@Composable
fun NeoSpotlightSurface(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    cornerRadius: Dp = 22.dp,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable BoxScope.() -> Unit
) {
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressed = enabled && isPressed

    val lift by animateDpAsState(
        targetValue = if (pressed) 3.dp else 10.dp,
        animationSpec = tween(130, easing = FastOutSlowInEasing),
        label = "slab_lift"
    )
    val sink by animateDpAsState(
        targetValue = if (pressed) 1.5.dp else 0.dp,
        animationSpec = tween(130, easing = FastOutSlowInEasing),
        label = "slab_sink"
    )

    val face = remember(enabled) { slabFace(enabled) }

    Box(
        modifier = modifier
            .graphicsLayer { translationY = sink.toPx() }
            .shadow(
                elevation = lift,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.55f),
                spotColor = Color.Black.copy(alpha = 0.65f)
            )
            .clip(shape)
            .then(
                if (onClick != null && enabled) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        role = Role.Button,
                        onClick = onClick
                    )
                } else {
                    Modifier
                }
            )
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            val radius = cornerRadius.toPx()

            // 1. Matte body.
            drawRoundRect(
                brush = face,
                size = Size(w, h),
                cornerRadius = CornerRadius(radius, radius)
            )

            if (enabled) {
                // 2. Subtle Dusty Rose studio sheen across the top-left crown.
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(TempoPrimary.copy(alpha = 0.12f), Color.Transparent),
                        center = Offset(w * 0.10f, 0f),
                        radius = w * 0.68f
                    ),
                    size = Size(w, h)
                )
            }

            // 3. Lit top bevel. A soft band plus a sharp top specular ridge.
            drawRect(
                brush = Brush.verticalGradient(
                    0.0f to (if (enabled) TempoAccent else Color.White).copy(alpha = if (enabled) 0.14f else 0.05f),
                    0.55f to (if (enabled) TempoPrimary else Color.White).copy(alpha = if (enabled) 0.04f else 0.02f),
                    1.0f to Color.Transparent,
                    startY = 0f,
                    endY = 12.dp.toPx()
                ),
                size = Size(w, 12.dp.toPx())
            )
            drawLine(
                brush = Brush.horizontalGradient(
                    colorStops = arrayOf(
                        0f to Color.Transparent,
                        0.12f to (if (enabled) TempoAccent else Color.White).copy(alpha = if (enabled) 0.45f else 0.10f),
                        0.68f to (if (enabled) TempoPrimary else Color.White).copy(alpha = if (enabled) 0.20f else 0.05f),
                        1f to Color.Transparent
                    )
                ),
                start = Offset(radius * 0.45f, 1.dp.toPx()),
                end = Offset(w - radius * 0.45f, 1.dp.toPx()),
                strokeWidth = 1.dp.toPx()
            )

            // 4. Machined bottom thickness bevel: subtle shadow roll + dark floor lip.
            val lipHeight = 8.dp.toPx()
            drawRect(
                brush = Brush.verticalGradient(
                    colorStops = arrayOf(
                        0f to Color.Transparent,
                        0.45f to SlabInk.copy(alpha = 0.20f),
                        1f to SlabInk.copy(alpha = 0.52f)
                    ),
                    startY = h - lipHeight,
                    endY = h
                ),
                topLeft = Offset(0f, h - lipHeight),
                size = Size(w, lipHeight)
            )
            drawLine(
                brush = Brush.horizontalGradient(
                    colorStops = arrayOf(
                        0f to Color.Transparent,
                        0.16f to SlabInk.copy(alpha = if (enabled) 0.72f else 0.45f),
                        0.84f to SlabInk.copy(alpha = if (enabled) 0.72f else 0.45f),
                        1f to Color.Transparent
                    )
                ),
                start = Offset(radius * 0.45f, h - 1.dp.toPx()),
                end = Offset(w - radius * 0.45f, h - 1.dp.toPx()),
                strokeWidth = 2.dp.toPx()
            )

            // 5. Light gathering on the lit flank — the reflective edge of the mould.
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        if (enabled) TempoPrimary.copy(alpha = 0.30f) else Color.White.copy(alpha = 0.05f),
                        if (enabled) TempoPrimary.copy(alpha = 0.10f) else Color.Transparent
                    ),
                    start = Offset(0f, 0f),
                    end = Offset(w * 0.55f, h * 0.9f)
                ),
                topLeft = Offset(1.dp.toPx(), 1.dp.toPx()),
                size = Size(w - 2.dp.toPx(), h - 2.dp.toPx()),
                cornerRadius = CornerRadius(radius - 1.dp.toPx(), radius - 1.dp.toPx()),
                style = Stroke(width = 1.dp.toPx())
            )

            // 6. Dark hairline silhouette — separates the slab without an outline glow.
            drawRoundRect(
                color = SlabInk.copy(alpha = if (enabled) 0.50f else 0.38f),
                topLeft = Offset(0.5.dp.toPx(), 0.5.dp.toPx()),
                size = Size(w - 1.dp.toPx(), h - 1.dp.toPx()),
                cornerRadius = CornerRadius(radius, radius),
                style = Stroke(width = 1.dp.toPx())
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding)
        ) {
            content()
        }
    }
}

/**
 * The physical action cue: a moulded primary-colored disc with a specular crown,
 * a shadowed base and a contact shadow. Decorative by default; pass [onClick] to
 * make it actionable on its own.
 */
@Composable
fun NeoSpotlightCta(
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    enabled: Boolean = true,
    icon: ImageVector = Icons.AutoMirrored.Rounded.ArrowForwardIos,
    iconSize: Dp = 13.dp,
    contentDescription: String? = null,
    onClick: (() -> Unit)? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressed = enabled && isPressed

    val sink by animateDpAsState(
        targetValue = if (pressed) 1.5.dp else 0.dp,
        animationSpec = tween(110, easing = FastOutSlowInEasing),
        label = "disc_sink"
    )

    val face = remember(enabled) { discFace(enabled) }

    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer { translationY = sink.toPx() }
            .shadow(
                elevation = if (enabled) 7.dp else 0.dp,
                shape = CircleShape,
                ambientColor = Color.Black.copy(alpha = 0.55f),
                spotColor = Color.Black.copy(alpha = 0.70f)
            )
            .clip(CircleShape)
            .then(
                if (onClick != null && enabled) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        role = Role.Button,
                        onClick = onClick
                    )
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val w = this.size.width
            val h = this.size.height
            val r = w / 2f

            // Moulded body.
            drawCircle(brush = face, radius = r, center = center)

            if (enabled) {
                // Specular crown: soft, off-centre, upper-left.
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = if (pressed) 0.22f else 0.34f),
                            Color.White.copy(alpha = 0.05f),
                            Color.Transparent
                        ),
                        center = Offset(w * 0.30f, h * 0.16f),
                        radius = w * 0.44f
                    ),
                    radius = w * 0.44f,
                    center = Offset(w * 0.30f, h * 0.16f)
                )

                // Shadowed base: the lower third rolls away from the light.
                drawCircle(
                    brush = Brush.verticalGradient(
                        colorStops = arrayOf(
                            0f to Color.Transparent,
                            0.60f to Color.Transparent,
                            1f to SlabInk.copy(alpha = 0.34f)
                        )
                    ),
                    radius = r,
                    center = center
                )
            }

            // Rim: lit at the crown, inked at the base.
            drawCircle(
                brush = Brush.verticalGradient(
                    0.0f to Color.White.copy(alpha = if (enabled) 0.50f else 0.10f),
                    0.5f to Color.White.copy(alpha = if (enabled) 0.09f else 0.04f),
                    1.0f to SlabInk.copy(alpha = 0.35f)
                ),
                radius = r - 0.5.dp.toPx(),
                center = center,
                style = Stroke(width = 1.dp.toPx())
            )

            // Hairline silhouette.
            drawCircle(
                color = SlabInk.copy(alpha = 0.28f),
                radius = r - 0.25.dp.toPx(),
                center = center,
                style = Stroke(width = 0.5.dp.toPx())
            )
        }

        if (!enabled) {
            // Engraved arrow shadow on the matte disabled disc.
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = SlabInk.copy(alpha = 0.38f),
                modifier = Modifier
                    .size(iconSize)
                    .graphicsLayer {
                        translationX = 1.dp.toPx()
                        translationY = 1.dp.toPx()
                    }
            )
        }
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) TextOnAccent else Color.White.copy(alpha = 0.50f),
            modifier = Modifier
                .size(iconSize)
                .graphicsLayer {
                    translationX = 0.5.dp.toPx()
                }
        )
    }
}

private val ActiveSpotlightRingSweep = listOf(
    TempoPrimary,       // Dusty Rose anchor
    Color(0xFFF59E0B),  // Warm Amber
    Color(0xFF34D399),  // Vibrant Mint
    Color(0xFF06B6D4),  // Bright Cyan
    Color(0xFF8B5CF6),  // Vivid Violet
    Color(0xFFEC4899),  // Neon Rose
    TempoPrimary,       // Seamless loop back to Dusty Rose
)

/**
 * Simple circular Spotlight story ring shared across Home and SpotlightScreen:
 * a crisp luminous multi-color ring around a dark-guttered artwork disc with a
 * subtle center play glyph (or recessed lock disc when locked).
 */
@Composable
fun SpotlightStoryRing(
    albumArtUrl: String?,
    modifier: Modifier = Modifier,
    size: Dp = 58.dp,
    viewed: Boolean = false,
    isLocked: Boolean = false,
    contentDescription: String? = null,
    onClick: (() -> Unit)? = null
) {
    val containerModifier = modifier
        .size(size)
        .then(
            if (onClick != null && !isLocked) {
                Modifier
                    .semantics {
                        role = Role.Button
                        if (contentDescription != null) {
                            this.contentDescription = contentDescription
                        }
                    }
                    .premiumClickable(onClick = onClick, pressedScale = 0.94f)
            } else if (contentDescription != null) {
                Modifier.semantics {
                    this.contentDescription = contentDescription
                }
            } else {
                Modifier
            }
        )

    Box(
        modifier = containerModifier,
        contentAlignment = Alignment.Center
    ) {
        if (isLocked) {
            Box(
                modifier = Modifier
                    .size(size - 4.dp)
                    .clip(CircleShape)
                    .background(TempoDarkSurfaceSunken.copy(alpha = 0.65f))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    tint = TextTertiary,
                    modifier = Modifier.size(20.dp)
                )
            }
        } else {
            if (!viewed) {
                val reducedMotion = rememberReducedMotion()
                val rotationAngle: Float = if (reducedMotion) {
                    -45f
                } else {
                    val infiniteTransition = rememberInfiniteTransition(label = "spotlightStoryRing")
                    val animatedRotation by infiniteTransition.animateFloat(
                        initialValue = 0f,
                        targetValue = 360f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(durationMillis = 6000, easing = LinearEasing),
                            repeatMode = RepeatMode.Restart
                        ),
                        label = "spotlightStoryRingRotation"
                    )
                    animatedRotation
                }
                val sweepBrush = remember { Brush.sweepGradient(ActiveSpotlightRingSweep) }

                Canvas(modifier = Modifier.matchParentSize()) {
                    val strokePx = 2.5.dp.toPx()
                    val ringRadius = (this.size.minDimension - strokePx) / 2f
                    rotate(rotationAngle) {
                        drawCircle(
                            brush = sweepBrush,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round),
                            radius = ringRadius,
                            center = center
                        )
                    }
                }
            } else {
                Canvas(modifier = Modifier.matchParentSize()) {
                    val strokePx = 1.5.dp.toPx()
                    val ringRadius = (this.size.minDimension - strokePx) / 2f
                    drawCircle(
                        color = Color.White.copy(alpha = 0.22f),
                        style = Stroke(width = strokePx),
                        radius = ringRadius,
                        center = center
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(size - 10.dp)
                    .clip(CircleShape)
                    .background(TempoDarkSurfaceElevated)
                    .border(1.dp, SlabInk.copy(alpha = 0.85f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (!albumArtUrl.isNullOrBlank()) {
                    CachedAsyncImage(
                        imageUrl = albumArtUrl,
                        contentDescription = null,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape),
                        contentScale = ContentScale.Crop,
                        targetSizeDp = 100
                    )
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = if (viewed) 0.28f else 0.36f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = if (viewed) 0.78f else 0.96f),
                            modifier = Modifier
                                .size(15.dp)
                                .offset(x = 0.8.dp)
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.radialGradient(
                                    colors = listOf(
                                        HomeAccentMuted.copy(alpha = 0.14f),
                                        TempoDarkSurfaceElevated
                                    )
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = if (viewed) 0.78f else 0.96f),
                            modifier = Modifier
                                .size(18.dp)
                                .offset(x = 0.8.dp)
                        )
                    }
                }
            }
        }
    }
}
