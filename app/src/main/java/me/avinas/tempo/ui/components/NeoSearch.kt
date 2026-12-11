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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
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
import me.avinas.tempo.ui.theme.FrostedGlassPalette
import me.avinas.tempo.ui.theme.LocalFrostedGlassPalette
import me.avinas.tempo.ui.theme.TempoAccent
import me.avinas.tempo.ui.theme.TempoAccentBright
import me.avinas.tempo.ui.theme.TempoPrimary
import me.avinas.tempo.ui.theme.TempoPrimaryDim
import me.avinas.tempo.ui.theme.TextOnAccent
import me.avinas.tempo.ui.theme.TextPrimary
import me.avinas.tempo.ui.theme.TextSecondary
import me.avinas.tempo.ui.theme.rememberReducedMotion

// ──────────────────────────────────────────────────────────────
// Neo-skeuomorphic Search & Tactile Surfaces.
//
// Unified Console Bar & cool-neutral obsidian/graphite hardware
// surfaces: brushed dark aluminum chassis, crisp overhead catch-
// light, recessed vertical seams, and Dusty Rose docked accents.
// ──────────────────────────────────────────────────────────────

private val ChassisInk = Color(0xFF030506)

private val ConsoleIdleTop = Color(0xFF1A1F22)
private val ConsoleIdleBottom = Color(0xFF13171A)
private val ConsoleFocusedTop = Color(0xFF21272B)
private val ConsoleFocusedBottom = Color(0xFF181D21)

private val DockedKeyActiveBrush = Brush.verticalGradient(
    listOf(TempoAccent, TempoPrimaryDim),
)

private val SlabNeutralBrush = Brush.verticalGradient(
    0.0f to Color(0xFF1A1E21),
    0.48f to Color(0xFF131719),
    1.0f to Color(0xFF0D1012),
)

private val SearchWellBrush = Brush.verticalGradient(
    0.0f to Color(0xFF07090B),
    0.55f to Color(0xFF0E1214),
    1.0f to Color(0xFF15191C),
)

private val DiscNeutralBrush = Brush.verticalGradient(
    0.0f to Color(0xFF252B2F),
    0.52f to Color(0xFF191D20),
    1.0f to Color(0xFF111417),
)

private val DiscActiveBrush = DockedKeyActiveBrush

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

            // 1. Matte dark obsidian body.
            drawRoundRect(
                brush = SlabNeutralBrush,
                size = Size(w, h),
                cornerRadius = CornerRadius(radius, radius),
            )

            // 2. Crisp top bevel + subtle specular ridge.
            val bevelDepth = 8.dp.toPx().coerceAtMost(h * 0.25f)
            drawRect(
                brush = Brush.verticalGradient(
                    0.0f to Color.White.copy(alpha = 0.10f),
                    0.55f to Color.White.copy(alpha = 0.025f),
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
                        0.14f to Color.White.copy(alpha = 0.22f),
                        0.72f to Color.White.copy(alpha = 0.08f),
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

            // 4. Reflective flank edge from overhead-left light source.
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(Color.White.copy(alpha = 0.11f), Color.Transparent),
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
                color = ChassisInk.copy(alpha = 0.62f),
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
 * Shared Unified Console Bar: a brushed matte dark-aluminum squircle housing
 * with an overhead catch-light, neutral focus sheen, optional leading Back bay,
 * and optional docked trailing action keycap separated by a recessed vertical seam.
 */
@Composable
fun NeoSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 14.dp,
    focusRequester: FocusRequester? = null,
    onBack: (() -> Unit)? = null,
    backContentDescription: String? = null,
    clearContentDescription: String? = null,
    clearFocusOnClear: Boolean = false,
    onSearch: (() -> Unit)? = null,
    trailingActionIcon: ImageVector? = null,
    trailingActionContentDescription: String? = null,
    trailingActionActive: Boolean = false,
    onTrailingActionClick: (() -> Unit)? = null,
) {
    val focusManager = LocalFocusManager.current
    val effectiveFocusRequester = focusRequester ?: remember { FocusRequester() }
    val barInteractionSource = remember { MutableInteractionSource() }
    var isFocused by remember { mutableStateOf(false) }
    val active = isFocused || query.isNotEmpty()
    val hasTrailingAction = trailingActionIcon != null && onTrailingActionClick != null
    val reducedMotion = rememberReducedMotion()
    val palette = LocalFrostedGlassPalette.current

    val focusProgress by animateFloatAsState(
        targetValue = when {
            isFocused -> 1f
            query.isNotEmpty() -> 0.35f
            else -> 0f
        },
        animationSpec = tween(if (reducedMotion) 0 else 200, easing = FastOutSlowInEasing),
        label = "neo_console_focus",
    )
    val elevation by animateDpAsState(
        targetValue = if (isFocused) 6.dp else 4.dp,
        animationSpec = tween(if (reducedMotion) 0 else 200, easing = FastOutSlowInEasing),
        label = "neo_console_elevation",
    )
    val iconTint by animateColorAsState(
        targetValue = if (active) palette.accentInk else palette.inkMuted,
        animationSpec = tween(if (reducedMotion) 0 else 180),
        label = "neo_console_icon_tint",
    )

    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val backdropState = LocalFrostedBackdrop.current
    val blurLayer = rememberGraphicsLayer()
    var barOriginInRoot by remember { mutableStateOf(Offset.Unspecified) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .shadow(
                elevation = elevation,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.28f),
                spotColor = Color.Black.copy(alpha = 0.36f),
            )
            .clip(shape)
            .onGloballyPositioned { coords ->
                barOriginInRoot = coords.positionInRoot()
            }
            .clickable(
                interactionSource = barInteractionSource,
                indication = null,
            ) {
                effectiveFocusRequester.requestFocus()
            },
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val h = size.height
            val cr = cornerRadius.toPx().coerceAtMost(h / 2f)

            val hasLiveBlur = drawG1BlurredBackdrop(
                state = backdropState,
                blurLayer = blurLayer,
                surfaceOriginInRoot = barOriginInRoot,
                blurRadius = palette.blurRadius,
                saturation = palette.saturation,
                brightness = palette.brightness,
            )

            val idleTop = if (hasLiveBlur) palette.bodyTop else palette.fallbackBodyTop
            val idleMid = if (hasLiveBlur) palette.bodyMid else palette.fallbackBodyMid
            val idleBottom = if (hasLiveBlur) palette.bodyBottom else palette.fallbackBodyBottom
            val focusedTop = if (hasLiveBlur) palette.bodyFocusedTop else palette.fallbackFocusedTop
            val focusedMid = if (hasLiveBlur) palette.bodyFocusedMid else palette.fallbackFocusedMid
            val focusedBottom = if (hasLiveBlur) palette.bodyFocusedBottom else palette.fallbackFocusedBottom
            drawG1MachinedSurface(
                topColor = lerp(idleTop, focusedTop, focusProgress),
                midColor = lerp(idleMid, focusedMid, focusProgress),
                bottomColor = lerp(idleBottom, focusedBottom, focusProgress),
                cornerRadiusPx = cr,
                sheenColor = palette.sheenColor,
                sheenAlpha = palette.sheenAlpha,
                topRimColor = palette.topRimColor,
                softBevelColor = palette.softBevelColor,
                bottomRimShadow = palette.bottomRimShadow,
                rimWidth = 1.0.dp,
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                val backInteractionSource = remember { MutableInteractionSource() }
                val backPressed by backInteractionSource.collectIsPressedAsState()
                val backScale by animateFloatAsState(
                    targetValue = if (backPressed) 0.92f else 1f,
                    animationSpec = tween(if (reducedMotion) 0 else 110, easing = FastOutSlowInEasing),
                    label = "neo_console_back_scale",
                )
                Box(
                    modifier = Modifier
                        .size(width = 44.dp, height = 48.dp)
                        .clickable(
                            interactionSource = backInteractionSource,
                            indication = null,
                            role = Role.Button,
                            onClick = onBack,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = backContentDescription
                            ?: stringResource(R.string.stats_search_close),
                        tint = palette.ink,
                        modifier = Modifier
                            .size(19.dp)
                            .graphicsLayer {
                                scaleX = backScale
                                scaleY = backScale
                            },
                    )
                }
                ConsoleVerticalSeam(height = 20.dp, palette = palette)
                Spacer(modifier = Modifier.width(12.dp))
            } else {
                Spacer(modifier = Modifier.width(14.dp))
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(19.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(
                        end = when {
                            query.isEmpty() && !hasTrailingAction -> 14.dp
                            query.isEmpty() -> 8.dp
                            else -> 0.dp
                        },
                    ),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = palette.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = palette.ink,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    cursorBrush = SolidColor(palette.accentInk),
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
                        .focusRequester(effectiveFocusRequester),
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
                    val clearInteractionSource = remember { MutableInteractionSource() }
                    val clearPressed by clearInteractionSource.collectIsPressedAsState()
                    val clearScale by animateFloatAsState(
                        targetValue = if (clearPressed) 0.90f else 1f,
                        animationSpec = tween(if (reducedMotion) 0 else 110, easing = FastOutSlowInEasing),
                        label = "neo_console_clear_scale",
                    )
                    Box(
                        modifier = Modifier
                            .size(width = 38.dp, height = 48.dp)
                            .clickable(
                                interactionSource = clearInteractionSource,
                                indication = null,
                                role = Role.Button,
                                onClick = {
                                    onQueryChange("")
                                    if (clearFocusOnClear) {
                                        focusManager.clearFocus()
                                    }
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .graphicsLayer {
                                    scaleX = clearScale
                                    scaleY = clearScale
                                }
                                .clip(CircleShape)
                                .background(palette.clearButtonBg),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = clearContentDescription
                                    ?: stringResource(R.string.stats_search_clear),
                                tint = palette.ink,
                                modifier = Modifier.size(13.dp),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(if (hasTrailingAction) 4.dp else 6.dp))
                }
            }

            if (hasTrailingAction) {
                ConsoleVerticalSeam(height = 22.dp, palette = palette)
                ConsoleDockedActionBay(
                    icon = trailingActionIcon,
                    contentDescription = trailingActionContentDescription,
                    active = trailingActionActive,
                    palette = palette,
                    onClick = onTrailingActionClick,
                )
            }
        }
    }
}

@Composable
private fun ConsoleVerticalSeam(
    height: Dp,
    palette: FrostedGlassPalette,
) {
    Row(
        modifier = Modifier.height(height),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(palette.grooveDark),
        )
        Box(
            modifier = Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(palette.grooveLight),
        )
    }
}

@Composable
private fun ConsoleDockedActionBay(
    icon: ImageVector,
    contentDescription: String?,
    active: Boolean,
    palette: FrostedGlassPalette,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val reducedMotion = rememberReducedMotion()

    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.93f else 1f,
        animationSpec = tween(if (reducedMotion) 0 else 110, easing = FastOutSlowInEasing),
        label = "neo_console_bay_scale",
    )
    val activeProgress by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = tween(if (reducedMotion) 0 else 180, easing = FastOutSlowInEasing),
        label = "neo_console_bay_active",
    )
    val iconTint by animateColorAsState(
        targetValue = if (active) palette.accentInk else palette.ink,
        animationSpec = tween(if (reducedMotion) 0 else 160),
        label = "neo_console_bay_tint",
    )

    val keyShape = remember { RoundedCornerShape(10.dp) }

    Box(
        modifier = Modifier
            .size(48.dp)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (activeProgress > 0.01f) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .graphicsLayer {
                        alpha = activeProgress
                        val s = (0.92f + 0.08f * activeProgress) * pressScale
                        scaleX = s
                        scaleY = s
                    }
                    .shadow(
                        elevation = 2.dp * activeProgress,
                        shape = keyShape,
                        ambientColor = Color.Black.copy(alpha = 0.45f),
                        spotColor = Color.Black.copy(alpha = 0.55f),
                    )
                    .clip(keyShape),
            ) {
                Canvas(modifier = Modifier.matchParentSize()) {
                    val w = size.width
                    val h = size.height
                    val cr = 10.dp.toPx()
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0.0f to palette.discActiveTop,
                            1.0f to palette.discActiveBottom,
                        ),
                        size = Size(w, h),
                        cornerRadius = CornerRadius(cr, cr),
                    )
                    drawLine(
                        brush = Brush.horizontalGradient(
                            colorStops = arrayOf(
                                0f to Color.Transparent,
                                0.16f to palette.topRimColor,
                                0.84f to palette.topRimColor,
                                1f to Color.Transparent,
                            ),
                        ),
                        start = Offset(cr * 0.4f, 0.75.dp.toPx()),
                        end = Offset(w - cr * 0.4f, 0.75.dp.toPx()),
                        strokeWidth = 1.dp.toPx(),
                    )
                }
            }
        }

        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = iconTint,
            modifier = Modifier
                .size(19.dp)
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                },
        )
    }
}

/**
 * Low-profile circular hardware key with a crisp top specular arc, directional
 * beveled rim, contact shadow, and physical press-sink.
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
        targetValue = if (isPressed) 1.dp else 4.dp,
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
                    ambientColor = Color.Black.copy(alpha = 0.45f),
                    spotColor = Color.Black.copy(alpha = 0.62f),
                )
                .clip(CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val r = this.size.minDimension / 2f

                // Convex machined graphite or active Dusty Rose disc body.
                drawCircle(
                    brush = if (active) DiscActiveBrush else DiscNeutralBrush,
                    radius = r,
                    center = center,
                )

                // Soft radial overhead specular crown without a hard horizontal edge.
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = if (active) 0.22f else 0.11f),
                            Color.Transparent,
                        ),
                        center = Offset(center.x, r * 0.18f),
                        radius = r * 0.92f,
                    ),
                    radius = r,
                    center = center,
                )

                // Crisp 1dp directional beveled rim.
                val topRim = if (active) {
                    Color.White.copy(alpha = 0.34f)
                } else {
                    Color.White.copy(alpha = 0.22f)
                }
                drawCircle(
                    brush = Brush.verticalGradient(
                        0.0f to topRim,
                        0.5f to Color.White.copy(alpha = 0.04f),
                        1.0f to Color.Black.copy(alpha = 0.58f),
                    ),
                    radius = r - 0.5.dp.toPx(),
                    center = center,
                    style = Stroke(width = 1.dp.toPx()),
                )

                // Clean dark outer contour.
                drawCircle(
                    color = ChassisInk.copy(alpha = 0.52f),
                    radius = r - 0.25.dp.toPx(),
                    center = center,
                    style = Stroke(width = 0.5.dp.toPx()),
                )
            }

            if (!active) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = Color.Black.copy(alpha = 0.55f),
                    modifier = Modifier
                        .size(iconSize)
                        .graphicsLayer { translationY = 0.75.dp.toPx() },
                )
            }
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (active) TextOnAccent else TextPrimary.copy(alpha = 0.84f),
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
                        val shadowDepth = 6.dp.toPx()
                        drawRect(
                            brush = Brush.verticalGradient(
                                0.0f to Color.Black.copy(alpha = 0.62f),
                                1.0f to Color.Transparent,
                                startY = 0f,
                                endY = shadowDepth,
                            ),
                            size = Size(size.width, shadowDepth),
                        )
                    }

                    drawCircle(
                        brush = Brush.verticalGradient(
                            0.0f to Color.Black.copy(alpha = 0.78f),
                            0.5f to Color.White.copy(alpha = 0.05f),
                            1.0f to Color.White.copy(alpha = 0.18f),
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
                me.avinas.tempo.ui.design.RowButton(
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
