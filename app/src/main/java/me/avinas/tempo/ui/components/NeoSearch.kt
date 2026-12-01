package me.avinas.tempo.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.avinas.tempo.R
import me.avinas.tempo.ui.theme.TempoAccentBright
import me.avinas.tempo.ui.theme.TempoPrimary
import me.avinas.tempo.ui.theme.TextPrimary
import me.avinas.tempo.ui.theme.TextSecondary
import me.avinas.tempo.ui.theme.rememberReducedMotion

// ──────────────────────────────────────────────────────────────
// Neo-skeuomorphic Search & Tactile Surfaces.
//
// Shares the physical lighting model of NeoSpotlight: one top-left
// light source, one matte dark chassis, and controlled accent light.
// Raised surfaces carry a lit top bevel, shadowed bottom lip, and
// contact shadow; inset channels (the search bed and empty-state dish)
// invert that order — top inner occlusion and a lower rim catch-light.
// ──────────────────────────────────────────────────────────────

private val ChassisInk = Color(0xFF040707)

private val SlabNeutralBrush = Brush.verticalGradient(
    0.0f to Color(0xFF1B2121),
    0.45f to Color(0xFF131717),
    1.0f to Color(0xFF0C1010),
)

private val SearchWellBrush = Brush.verticalGradient(
    0.0f to Color(0xFF060808),
    0.45f to Color(0xFF0B0F0F),
    1.0f to Color(0xFF111616),
)

private val SearchCapsuleFaceBrush = Brush.verticalGradient(
    0.0f to Color(0xFF222C2A),
    0.52f to Color(0xFF17211E),
    1.0f to Color(0xFF0F1715),
)

private val SearchBedBrush = Brush.verticalGradient(
    0.0f to Color(0xFF0C1312),
    0.48f to Color(0xFF111A17),
    1.0f to Color(0xFF17211E),
)

private val DiscNeutralBrush = Brush.verticalGradient(
    0.0f to Color(0xFF202828),
    0.55f to Color(0xFF151C1C),
    1.0f to Color(0xFF0D1212),
)

private val DiscActiveBrush = Brush.verticalGradient(
    0.0f to Color(0xFF1D6B5D),
    0.55f to Color(0xFF155044),
    1.0f to Color(0xFF0B2D28),
)

/**
 * Neutral dark neo-skeuomorphic slab with a lit top bevel, shadowed bottom
 * lip, and contact shadow. Used by search result groups and search empty states
 * so every search surface shares the same physical material.
 */
@Composable
fun NeoTactileSurface(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 20.dp,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressed = onClick != null && isPressed
    val reducedMotion = rememberReducedMotion()

    val lift by animateDpAsState(
        targetValue = if (pressed) 2.dp else 8.dp,
        animationSpec = tween(if (reducedMotion) 0 else 120, easing = FastOutSlowInEasing),
        label = "neo_slab_lift",
    )
    val sink by animateDpAsState(
        targetValue = if (pressed) 1.dp else 0.dp,
        animationSpec = tween(if (reducedMotion) 0 else 120, easing = FastOutSlowInEasing),
        label = "neo_slab_sink",
    )

    Box(
        modifier = modifier
            .graphicsLayer { translationY = sink.toPx() }
            .shadow(
                elevation = lift,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.55f),
                spotColor = Color.Black.copy(alpha = 0.65f),
            )
            .clip(shape)
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        role = Role.Button,
                        onClick = onClick,
                    )
                } else {
                    Modifier
                },
            ),
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            val radius = cornerRadius.toPx()

            // 1. Matte dark body.
            drawRoundRect(
                brush = SlabNeutralBrush,
                size = Size(w, h),
                cornerRadius = CornerRadius(radius, radius),
            )

            // 2. Lit top bevel + subtle specular ridge.
            val bevelDepth = 14.dp.toPx().coerceAtMost(h * 0.35f)
            drawRect(
                brush = Brush.verticalGradient(
                    0.0f to Color.White.copy(alpha = 0.11f),
                    0.55f to Color.White.copy(alpha = 0.03f),
                    1.0f to Color.Transparent,
                    startY = 0f,
                    endY = bevelDepth,
                ),
                size = Size(w, bevelDepth),
            )
            drawLine(
                brush = Brush.horizontalGradient(
                    colorStops = arrayOf(
                        0f to Color.Transparent,
                        0.14f to Color.White.copy(alpha = 0.24f),
                        0.72f to Color.White.copy(alpha = 0.09f),
                        1f to Color.Transparent,
                    ),
                ),
                start = Offset(radius * 0.45f, 1.dp.toPx()),
                end = Offset(w - radius * 0.45f, 1.dp.toPx()),
                strokeWidth = 1.dp.toPx(),
            )

            // 3. Shadowed bottom lip + gentle floor bounce.
            drawRect(
                brush = Brush.verticalGradient(
                    colorStops = arrayOf(
                        0f to Color.Transparent,
                        0.45f to ChassisInk.copy(alpha = 0.18f),
                        1f to ChassisInk.copy(alpha = 0.56f),
                    ),
                    startY = h - bevelDepth,
                    endY = h,
                ),
                topLeft = Offset(0f, h - bevelDepth),
                size = Size(w, bevelDepth),
            )
            drawLine(
                brush = Brush.horizontalGradient(
                    colorStops = arrayOf(
                        0f to Color.Transparent,
                        0.25f to Color.White.copy(alpha = 0.06f),
                        0.75f to Color.White.copy(alpha = 0.06f),
                        1f to Color.Transparent,
                    ),
                ),
                start = Offset(radius, h - 1.dp.toPx()),
                end = Offset(w - radius, h - 1.dp.toPx()),
                strokeWidth = 1.dp.toPx(),
            )

            // 4. Reflective flank edge from top-left light source.
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(Color.White.copy(alpha = 0.12f), Color.Transparent),
                    start = Offset.Zero,
                    end = Offset(w * 0.50f, h * 0.85f),
                ),
                topLeft = Offset(1.dp.toPx(), 1.dp.toPx()),
                size = Size(w - 2.dp.toPx(), h - 2.dp.toPx()),
                cornerRadius = CornerRadius(
                    (radius - 1.dp.toPx()).coerceAtLeast(0f),
                    (radius - 1.dp.toPx()).coerceAtLeast(0f),
                ),
                style = Stroke(width = 1.dp.toPx()),
            )

            // 5. Crisp dark silhouette.
            drawRoundRect(
                color = ChassisInk.copy(alpha = 0.58f),
                topLeft = Offset(0.5.dp.toPx(), 0.5.dp.toPx()),
                size = Size(w - 1.dp.toPx(), h - 1.dp.toPx()),
                cornerRadius = CornerRadius(radius, radius),
                style = Stroke(width = 1.dp.toPx()),
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
        ) {
            content()
        }
    }
}

/**
 * Shared Neo-Skeuomorphic search bar: a low-profile machined graphite capsule
 * holding a shallow, legible inset bed. One top-left light source shapes the
 * rim; focus wakes a narrow mint edge rather than flooding the control.
 */
@Composable
fun NeoSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
    focusRequester: FocusRequester? = null,
    onBack: (() -> Unit)? = null,
    backContentDescription: String? = null,
    clearContentDescription: String? = null,
    clearFocusOnClear: Boolean = false,
    onSearch: (() -> Unit)? = null,
) {
    val focusManager = LocalFocusManager.current
    var isFocused by remember { mutableStateOf(false) }
    val active = isFocused || query.isNotEmpty()
    val reducedMotion = rememberReducedMotion()

    val glowProgress by animateFloatAsState(
        targetValue = when {
            isFocused -> 1f
            query.isNotEmpty() -> 0.42f
            else -> 0f
        },
        animationSpec = tween(if (reducedMotion) 0 else 200, easing = FastOutSlowInEasing),
        label = "neo_search_glow",
    )
    val iconTint by animateColorAsState(
        targetValue = if (active) TempoPrimary else TextSecondary.copy(alpha = 0.78f),
        animationSpec = tween(if (reducedMotion) 0 else 180),
        label = "neo_search_icon_tint",
    )

    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .shadow(
                elevation = 4.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.32f),
                spotColor = Color.Black.copy(alpha = 0.48f),
            )
            .clip(shape),
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            val cr = cornerRadius.toPx().coerceAtMost(h / 2f)
            val inset = 5.dp.toPx()
            val innerCr = (cr - inset).coerceAtLeast(0f)
            val innerW = (w - inset * 2f).coerceAtLeast(0f)
            val innerH = (h - inset * 2f).coerceAtLeast(0f)
            val bedPath = Path().apply {
                addRoundRect(
                    RoundRect(
                        Rect(Offset(inset, inset), Size(innerW, innerH)),
                        innerCr,
                        innerCr,
                    ),
                )
            }

            // 1. Machined graphite capsule face.
            drawRoundRect(
                brush = SearchCapsuleFaceBrush,
                size = Size(w, h),
                cornerRadius = CornerRadius(cr, cr),
            )

            // 2. Top-left light raking across the capsule crown.
            val crownDepth = 12.dp.toPx().coerceAtMost(h * 0.30f)
            drawRect(
                brush = Brush.verticalGradient(
                    0.0f to Color.White.copy(alpha = 0.12f),
                    0.58f to Color.White.copy(alpha = 0.035f),
                    1.0f to Color.Transparent,
                    startY = 0f,
                    endY = crownDepth,
                ),
                size = Size(w, crownDepth),
            )
            drawLine(
                brush = Brush.horizontalGradient(
                    colorStops = arrayOf(
                        0f to Color.Transparent,
                        0.10f to Color.White.copy(alpha = 0.26f),
                        0.66f to Color.White.copy(alpha = 0.10f),
                        1f to Color.Transparent,
                    ),
                ),
                start = Offset(cr * 0.38f, 1.dp.toPx()),
                end = Offset(w - cr * 0.38f, 1.dp.toPx()),
                strokeWidth = 1.dp.toPx(),
            )

            // 3. Shallow inset bed: one surface step down, never a black well.
            drawRoundRect(
                brush = SearchBedBrush,
                topLeft = Offset(inset, inset),
                size = Size(innerW, innerH),
                cornerRadius = CornerRadius(innerCr, innerCr),
            )

            clipPath(bedPath) {
                // 4. Controlled mint illumination when the control is awake.
                if (glowProgress > 0.01f) {
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                TempoPrimary.copy(alpha = 0.065f * glowProgress),
                                Color.Transparent,
                            ),
                            center = Offset(if (onBack != null) 58.dp.toPx() else 30.dp.toPx(), h * 0.50f),
                            radius = w * 0.30f,
                        ),
                        topLeft = Offset(inset, inset),
                        size = Size(innerW, innerH),
                    )
                }

                // 5. Shallow upper/left occlusion cast into the bed.
                val topShadowDepth = 6.dp.toPx()
                drawRect(
                    brush = Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = 0.38f),
                        0.55f to Color.Black.copy(alpha = 0.12f),
                        1.0f to Color.Transparent,
                        startY = inset,
                        endY = inset + topShadowDepth,
                    ),
                    topLeft = Offset(inset, inset),
                    size = Size(innerW, topShadowDepth),
                )
                val leftShadowDepth = 5.dp.toPx()
                drawRect(
                    brush = Brush.horizontalGradient(
                        0.0f to Color.Black.copy(alpha = 0.18f),
                        1.0f to Color.Transparent,
                        startX = inset,
                        endX = inset + leftShadowDepth,
                    ),
                    topLeft = Offset(inset, inset),
                    size = Size(leftShadowDepth, innerH),
                )

                // 6. Lower rim catch-light, weighted toward the lit center.
                val bottomRimAlpha = 0.09f + (0.06f * glowProgress)
                drawLine(
                    brush = Brush.horizontalGradient(
                        colorStops = arrayOf(
                            0f to Color.Transparent,
                            0.16f to Color.White.copy(alpha = bottomRimAlpha),
                            0.82f to Color.White.copy(alpha = bottomRimAlpha * 0.72f),
                            1f to Color.Transparent,
                        ),
                    ),
                    start = Offset(inset + innerCr * 0.42f, h - inset - 1.dp.toPx()),
                    end = Offset(w - inset - innerCr * 0.42f, h - inset - 1.dp.toPx()),
                    strokeWidth = 1.dp.toPx(),
                )
            }

            // 7. Crisp inset seam and narrow mint power-edge on focus.
            drawRoundRect(
                brush = Brush.verticalGradient(
                    0.0f to Color.Black.copy(alpha = 0.42f),
                    0.52f to Color.Black.copy(alpha = 0.16f),
                    1.0f to Color.White.copy(alpha = 0.08f + (0.04f * glowProgress)),
                ),
                topLeft = Offset(inset + 0.5.dp.toPx(), inset + 0.5.dp.toPx()),
                size = Size(innerW - 1.dp.toPx(), innerH - 1.dp.toPx()),
                cornerRadius = CornerRadius(
                    (innerCr - 0.5.dp.toPx()).coerceAtLeast(0f),
                    (innerCr - 0.5.dp.toPx()).coerceAtLeast(0f),
                ),
                style = Stroke(width = 1.dp.toPx()),
            )
            if (glowProgress > 0.01f) {
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        colorStops = arrayOf(
                            0f to TempoAccentBright.copy(alpha = 0.34f * glowProgress),
                            0.38f to TempoPrimary.copy(alpha = 0.20f * glowProgress),
                            1f to TempoPrimary.copy(alpha = 0.06f * glowProgress),
                        ),
                    ),
                    topLeft = Offset(inset + 0.75.dp.toPx(), inset + 0.75.dp.toPx()),
                    size = Size(innerW - 1.5.dp.toPx(), innerH - 1.5.dp.toPx()),
                    cornerRadius = CornerRadius(
                        (innerCr - 0.75.dp.toPx()).coerceAtLeast(0f),
                        (innerCr - 0.75.dp.toPx()).coerceAtLeast(0f),
                    ),
                    style = Stroke(width = 1.dp.toPx()),
                )
            }

            // 8. Dark outer silhouette, with a restrained lit flank.
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(Color.White.copy(alpha = 0.11f), Color.Transparent),
                    start = Offset.Zero,
                    end = Offset(w * 0.46f, h * 0.86f),
                ),
                topLeft = Offset(1.dp.toPx(), 1.dp.toPx()),
                size = Size(w - 2.dp.toPx(), h - 2.dp.toPx()),
                cornerRadius = CornerRadius(
                    (cr - 1.dp.toPx()).coerceAtLeast(0f),
                    (cr - 1.dp.toPx()).coerceAtLeast(0f),
                ),
                style = Stroke(width = 1.dp.toPx()),
            )
            drawRoundRect(
                color = ChassisInk.copy(alpha = 0.46f),
                topLeft = Offset(0.5.dp.toPx(), 0.5.dp.toPx()),
                size = Size(w - 1.dp.toPx(), h - 1.dp.toPx()),
                cornerRadius = CornerRadius(cr, cr),
                style = Stroke(width = 1.dp.toPx()),
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .padding(
                    start = if (onBack != null) 7.dp else 10.dp,
                    end = 8.dp,
                    top = 7.dp,
                    bottom = 7.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                NeoSearchDiscButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = backContentDescription
                        ?: stringResource(R.string.stats_search_close),
                    onClick = onBack,
                    size = 30.dp,
                    hitSize = 48.dp,
                    iconSize = 17.dp,
                )
                Spacer(modifier = Modifier.width(8.dp))
            }

            // Machined lens gives the field its physical focal point.
            NeoSearchLens(
                iconTint = iconTint,
                focusProgress = glowProgress,
            )

            Spacer(modifier = Modifier.width(10.dp))

            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary.copy(alpha = 0.82f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = TextPrimary),
                    cursorBrush = SolidColor(TempoPrimary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            focusManager.clearFocus()
                            onSearch?.invoke()
                        },
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { isFocused = it.isFocused }
                        .then(focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier),
                )
            }

            AnimatedVisibility(
                visible = query.isNotEmpty(),
                enter = fadeIn(tween(if (reducedMotion) 0 else 150)) +
                    scaleIn(initialScale = 0.82f, animationSpec = tween(if (reducedMotion) 0 else 150)),
                exit = fadeOut(tween(if (reducedMotion) 0 else 120)) +
                    scaleOut(targetScale = 0.82f, animationSpec = tween(if (reducedMotion) 0 else 120)),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(modifier = Modifier.width(4.dp))
                    NeoSearchDiscButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = clearContentDescription
                            ?: stringResource(R.string.stats_search_clear),
                        onClick = {
                            onQueryChange("")
                            if (clearFocusOnClear) {
                                focusManager.clearFocus()
                            }
                        },
                        size = 28.dp,
                        hitSize = 48.dp,
                        iconSize = 15.dp,
                    )
                }
            }
        }
    }
}

/**
 * Decorative machined lens holding the search glyph. It is not independently
 * clickable: the whole field owns the search interaction.
 */
@Composable
private fun NeoSearchLens(
    iconTint: Color,
    focusProgress: Float,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(30.dp)
            .shadow(
                elevation = 2.dp,
                shape = CircleShape,
                ambientColor = Color.Black.copy(alpha = 0.30f),
                spotColor = Color.Black.copy(alpha = 0.42f),
            )
            .clip(CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val r = size.minDimension / 2f

            drawCircle(
                brush = DiscNeutralBrush,
                radius = r,
                center = center,
            )

            val crownHeight = size.height * 0.44f
            drawRect(
                brush = Brush.verticalGradient(
                    0.0f to Color.White.copy(alpha = 0.09f),
                    1.0f to Color.Transparent,
                    startY = 0f,
                    endY = crownHeight,
                ),
                size = Size(size.width, crownHeight),
            )

            drawCircle(
                brush = Brush.verticalGradient(
                    0.0f to Color.White.copy(alpha = 0.15f + (0.10f * focusProgress)),
                    0.52f to Color.White.copy(alpha = 0.035f),
                    1.0f to ChassisInk.copy(alpha = 0.44f),
                ),
                radius = r - 0.5.dp.toPx(),
                center = center,
                style = Stroke(width = 1.dp.toPx()),
            )

            if (focusProgress > 0.01f) {
                drawCircle(
                    color = TempoPrimary.copy(alpha = 0.24f * focusProgress),
                    radius = r - 1.dp.toPx(),
                    center = center,
                    style = Stroke(width = 1.dp.toPx()),
                )
            }
        }

        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(17.dp),
        )
    }
}

/**
 * Low-profile circular hardware key with a planar lit crown, shadowed lower
 * lip, restrained contact shadow, and physical press-sink. Used for search
 * clear/back caps and History's adjacent filter button.
 */
@Composable
fun NeoSearchDiscButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    hitSize: Dp = size,
    iconSize: Dp = 20.dp,
    active: Boolean = false,
    showActiveDot: Boolean = false,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val reducedMotion = rememberReducedMotion()

    val lift by animateDpAsState(
        targetValue = if (isPressed) 0.5.dp else 2.dp,
        animationSpec = tween(if (reducedMotion) 0 else 110, easing = FastOutSlowInEasing),
        label = "neo_disc_lift",
    )
    val sink by animateDpAsState(
        targetValue = if (isPressed) 1.dp else 0.dp,
        animationSpec = tween(if (reducedMotion) 0 else 110, easing = FastOutSlowInEasing),
        label = "neo_disc_sink",
    )

    Box(
        modifier = modifier
            .size(hitSize)
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .graphicsLayer { translationY = sink.toPx() }
                .shadow(
                    elevation = lift,
                    shape = CircleShape,
                    ambientColor = Color.Black.copy(alpha = 0.42f),
                    spotColor = Color.Black.copy(alpha = 0.56f),
                )
                .clip(CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val r = this.size.minDimension / 2f

                // Low-profile cap body.
                drawCircle(
                    brush = if (active) DiscActiveBrush else DiscNeutralBrush,
                    radius = r,
                    center = center,
                )

                // Planar crown light rather than a spherical specular blob.
                val crownHeight = this.size.height * 0.42f
                drawRect(
                    brush = Brush.verticalGradient(
                        0.0f to Color.White.copy(alpha = if (active) 0.12f else 0.075f),
                        1.0f to Color.Transparent,
                        startY = 0f,
                        endY = crownHeight,
                    ),
                    size = Size(this.size.width, crownHeight),
                )

                // Turned lower lip.
                val lipHeight = this.size.height * 0.34f
                drawRect(
                    brush = Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        1.0f to ChassisInk.copy(alpha = if (active) 0.28f else 0.34f),
                        startY = this.size.height - lipHeight,
                        endY = this.size.height,
                    ),
                    topLeft = Offset(0f, this.size.height - lipHeight),
                    size = Size(this.size.width, lipHeight),
                )

                // Beveled rim: restrained top crown, dark shadowed base.
                val topRim = if (active) {
                    TempoAccentBright.copy(alpha = 0.40f)
                } else {
                    Color.White.copy(alpha = 0.15f)
                }
                drawCircle(
                    brush = Brush.verticalGradient(
                        0.0f to topRim,
                        0.5f to Color.White.copy(alpha = 0.035f),
                        1.0f to ChassisInk.copy(alpha = 0.42f),
                    ),
                    radius = r - 0.5.dp.toPx(),
                    center = center,
                    style = Stroke(width = 1.dp.toPx()),
                )

                // Outer hairline silhouette.
                drawCircle(
                    color = ChassisInk.copy(alpha = 0.38f),
                    radius = r - 0.25.dp.toPx(),
                    center = center,
                    style = Stroke(width = 0.5.dp.toPx()),
                )
            }

            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (active) TempoAccentBright else TextSecondary,
                modifier = Modifier.size(iconSize),
            )
        }

        if (showActiveDot && active) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 3.dp, end = 3.dp)
                    .size(8.dp)
                    .shadow(2.dp, CircleShape)
                    .clip(CircleShape)
                    .background(TempoAccentBright),
            )
        }
    }
}

/**
 * Shared Neo-Skeuomorphic empty/prompt state for search screens and search
 * dialogs: a recessed circular icon dish with an engraved glyph, clear copy,
 * and an optional tactile action button.
 */
@Composable
fun NeoSearchEmptyState(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector = Icons.Rounded.SearchOff,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    compact: Boolean = false,
) {
    val content: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = if (compact) 16.dp else 24.dp,
                    vertical = if (compact) 24.dp else 28.dp,
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val dishSize = if (compact) 48.dp else 60.dp
            val glyphSize = if (compact) 22.dp else 26.dp

            // Recessed circular dish holding the engraved icon.
            Box(
                modifier = Modifier.size(dishSize),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.matchParentSize()) {
                    val r = size.minDimension / 2f
                    val circlePath = Path().apply {
                        addOval(Rect(Offset.Zero, size))
                    }

                    drawCircle(
                        brush = SearchWellBrush,
                        radius = r,
                        center = center,
                    )

                    clipPath(circlePath) {
                        val shadowDepth = 10.dp.toPx()
                        drawRect(
                            brush = Brush.verticalGradient(
                                0.0f to Color.Black.copy(alpha = 0.72f),
                                1.0f to Color.Transparent,
                                startY = 0f,
                                endY = shadowDepth,
                            ),
                            size = Size(size.width, shadowDepth),
                        )
                    }

                    drawCircle(
                        brush = Brush.verticalGradient(
                            0.0f to Color.Black.copy(alpha = 0.80f),
                            0.5f to Color.Black.copy(alpha = 0.25f),
                            1.0f to Color.White.copy(alpha = 0.14f),
                        ),
                        radius = r - 0.5.dp.toPx(),
                        center = center,
                        style = Stroke(width = 1.dp.toPx()),
                    )
                }

                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = Color.Black.copy(alpha = 0.55f),
                    modifier = Modifier
                        .size(glyphSize)
                        .graphicsLayer { translationY = 0.75.dp.toPx() },
                )
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = TextSecondary,
                    modifier = Modifier.size(glyphSize),
                )
            }

            Spacer(modifier = Modifier.height(if (compact) 12.dp else 14.dp))

            Text(
                text = title,
                style = if (compact) {
                    MaterialTheme.typography.bodyMedium
                } else {
                    MaterialTheme.typography.titleSmall
                },
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
                textAlign = TextAlign.Center,
            )

            if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    textAlign = TextAlign.Center,
                )
            }

            if (actionLabel != null && onAction != null) {
                Spacer(modifier = Modifier.height(14.dp))
                TactileActionButton(
                    text = actionLabel,
                    onClick = onAction,
                )
            }
        }
    }

    if (compact) {
        Box(
            modifier = modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
    } else {
        NeoTactileSurface(
            modifier = modifier.fillMaxWidth(),
            cornerRadius = 20.dp,
            contentPadding = PaddingValues(0.dp),
        ) {
            content()
        }
    }
}
