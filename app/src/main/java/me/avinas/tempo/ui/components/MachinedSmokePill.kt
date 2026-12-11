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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.avinas.tempo.R
import me.avinas.tempo.ui.theme.FrostedGlassPalette
import me.avinas.tempo.ui.theme.LocalFrostedGlassPalette
import me.avinas.tempo.ui.theme.TempoDarkBackground
import me.avinas.tempo.ui.theme.rememberReducedMotion

/**
 * Floating G1 · Machined Frosted Glass (Balanced) pill with an internal grooved
 * vertical split separating a translucent recessed search well on the left from
 * a raised convex glass action disc (Share, Filter, etc.) on the right.
 */
@Composable
fun MachinedSmokePill(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    onFocusChanged: ((Boolean) -> Unit)? = null,
    onBack: (() -> Unit)? = null,
    backContentDescription: String? = null,
    clearContentDescription: String? = null,
    onSearch: (() -> Unit)? = null,
    trailingActionIcon: ImageVector? = null,
    trailingActionContentDescription: String? = null,
    trailingActionActive: Boolean = false,
    onTrailingActionClick: (() -> Unit)? = null,
) {
    val focusManager = LocalFocusManager.current
    val effectiveFocusRequester = focusRequester ?: remember { FocusRequester() }
    val wellInteractionSource = remember { MutableInteractionSource() }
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
        label = "machined_smoke_focus",
    )
    val elevation by animateDpAsState(
        targetValue = if (isFocused) 14.dp else 11.dp,
        animationSpec = tween(if (reducedMotion) 0 else 200, easing = FastOutSlowInEasing),
        label = "machined_frosted_elevation",
    )
    val searchIconTint by animateColorAsState(
        targetValue = if (active) palette.accentInk else palette.inkMuted,
        animationSpec = tween(if (reducedMotion) 0 else 180),
        label = "machined_frosted_search_tint",
    )
    val backdropState = LocalFrostedBackdrop.current
    val pillBlurLayer = rememberGraphicsLayer()
    var pillOriginInRoot by remember { mutableStateOf(Offset.Unspecified) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(46.dp)
            .shadow(
                elevation = elevation,
                shape = CircleShape,
                ambientColor = Color.Black.copy(alpha = 0.42f),
                spotColor = Color.Black.copy(alpha = 0.52f),
            )
            .clip(CircleShape)
            .onGloballyPositioned { coords ->
                pillOriginInRoot = coords.positionInRoot()
            },
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val h = size.height

            val hasLiveBlur = drawG1BlurredBackdrop(
                state = backdropState,
                blurLayer = pillBlurLayer,
                surfaceOriginInRoot = pillOriginInRoot,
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
                cornerRadiusPx = h / 2f,
                sheenColor = palette.sheenColor,
                sheenAlpha = palette.sheenAlpha,
                topRimColor = palette.topRimColor,
                softBevelColor = palette.softBevelColor,
                bottomRimShadow = palette.bottomRimShadow,
                rimWidth = 1.05.dp,
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
                .padding(horizontal = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Left Bay: Recessed translucent search well.
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(36.dp)
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = wellInteractionSource,
                        indication = null,
                    ) {
                        effectiveFocusRequester.requestFocus()
                    },
            ) {
                Canvas(modifier = Modifier.matchParentSize()) {
                    val w = size.width
                    val h = size.height
                    drawRect(
                        color = lerp(palette.wellFill, palette.wellFocusedFill, focusProgress),
                        size = Size(w, h),
                    )
                    // Recessed well bevel: top inner shadow + bottom inner catch-light.
                    val inset = 0.5.dp.toPx()
                    val innerH = (h - inset * 2f).coerceAtLeast(0f)
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0.0f to palette.wellTopShadow,
                            0.52f to Color.Transparent,
                            1.0f to palette.wellBottomCatchLight,
                        ),
                        topLeft = Offset(inset, inset),
                        size = Size((w - inset * 2f).coerceAtLeast(0f), innerH),
                        cornerRadius = CornerRadius(innerH / 2f, innerH / 2f),
                        style = Stroke(width = 1.dp.toPx()),
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight()
                        .padding(
                            start = if (onBack != null) 4.dp else 12.dp,
                            end = if (query.isNotEmpty()) 4.dp else 12.dp,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (onBack != null) {
                        val backInteractionSource = remember { MutableInteractionSource() }
                        val backPressed by backInteractionSource.collectIsPressedAsState()
                        val backScale by animateFloatAsState(
                            targetValue = if (backPressed) 0.90f else 1f,
                            animationSpec = tween(if (reducedMotion) 0 else 110, easing = FastOutSlowInEasing),
                            label = "machined_smoke_back_scale",
                        )
                        Box(
                            modifier = Modifier
                                .size(width = 34.dp, height = 36.dp)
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
                                    .size(18.dp)
                                    .graphicsLayer {
                                        scaleX = backScale
                                        scaleY = backScale
                                    },
                            )
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = searchIconTint,
                            modifier = Modifier.size(17.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }

                    Box(
                        modifier = Modifier.weight(1f),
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
                                .onFocusChanged {
                                    isFocused = it.isFocused
                                    onFocusChanged?.invoke(it.isFocused)
                                }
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
                        val clearInteractionSource = remember { MutableInteractionSource() }
                        val clearPressed by clearInteractionSource.collectIsPressedAsState()
                        val clearScale by animateFloatAsState(
                            targetValue = if (clearPressed) 0.90f else 1f,
                            animationSpec = tween(if (reducedMotion) 0 else 110, easing = FastOutSlowInEasing),
                            label = "machined_smoke_clear_scale",
                        )
                        Box(
                            modifier = Modifier
                                .size(width = 32.dp, height = 36.dp)
                                .clickable(
                                    interactionSource = clearInteractionSource,
                                    indication = null,
                                    role = Role.Button,
                                    onClick = { onQueryChange("") },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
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
                                    modifier = Modifier.size(12.dp),
                                )
                            }
                        }
                    }
                }
            }

            if (hasTrailingAction) {
                Spacer(modifier = Modifier.width(6.dp))
                // Internal machined grooved vertical split hinting at two distinct functions.
                Row(
                    modifier = Modifier.height(20.dp),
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
                Spacer(modifier = Modifier.width(6.dp))

                // Right Bay: Raised tactile action disc.
                MachinedSmokeActionDisc(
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
private fun MachinedSmokeActionDisc(
    icon: ImageVector,
    contentDescription: String?,
    active: Boolean,
    palette: FrostedGlassPalette,
    onClick: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val reducedMotion = rememberReducedMotion()
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.91f else 1f,
        animationSpec = tween(if (reducedMotion) 0 else 110, easing = FastOutSlowInEasing),
        label = "machined_smoke_disc_scale",
    )

    Box(
        modifier = Modifier
            .size(36.dp)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .shadow(
                elevation = 4.dp,
                shape = CircleShape,
                ambientColor = Color.Black.copy(alpha = 0.16f),
                spotColor = Color.Black.copy(alpha = 0.24f),
            )
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                },
            )
            .semantics {
                if (contentDescription != null) {
                    this.contentDescription = contentDescription
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val strokeInset = 0.45.dp.toPx()
            val radius = size.minDimension / 2f
            val top = if (active) palette.discActiveTop else palette.discTop
            val bottom = if (active) palette.discActiveBottom else palette.discBottom

            drawCircle(
                brush = Brush.verticalGradient(
                    0.0f to top,
                    1.0f to bottom,
                ),
            )
            drawCircle(
                brush = Brush.linearGradient(
                    0.0f to palette.sheenColor.copy(alpha = palette.sheenAlpha),
                    0.5f to palette.sheenColor.copy(alpha = palette.sheenAlpha * 0.14f),
                    1.0f to palette.sheenColor.copy(alpha = palette.sheenAlpha * 0.42f),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height),
                ),
            )
            drawCircle(
                brush = Brush.verticalGradient(
                    0.0f to palette.topRimColor,
                    0.50f to Color.Transparent,
                    1.0f to palette.bottomRimShadow,
                ),
                radius = radius - strokeInset,
                style = Stroke(width = 0.9.dp.toPx()),
            )
        }

        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (active) palette.accentInk else palette.ink,
            modifier = Modifier.size(17.dp),
        )

        if (active) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 4.dp, end = 4.dp)
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(palette.accentInk),
            )
        }
    }
}

/**
 * Soft top gradient fade behind the floating pill so scrolling rows melt cleanly
 * beneath status bar and pill without creating a hard-edged bar.
 */
@Composable
fun BoxScope.FloatingTopEdgeScrim(
    visible: Boolean,
    modifier: Modifier = Modifier,
) {
    val reducedMotion = rememberReducedMotion()
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(if (reducedMotion) 0 else 180),
        label = "floating_top_edge_scrim",
    )
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    if (alpha > 0.01f) {
        Box(
            modifier = modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(statusBarTop + 92.dp)
                .graphicsLayer { this.alpha = alpha }
                .background(
                    Brush.verticalGradient(
                        0.0f to TempoDarkBackground.copy(alpha = 0.72f),
                        0.52f to TempoDarkBackground.copy(alpha = 0.28f),
                        1.0f to Color.Transparent,
                    ),
                ),
        )
    }
}

/**
 * Compact 26dp G1 frosted-glass micro-chip used beneath the floating pill for
 * subtle section orientation or active filter chips.
 */
@Composable
fun MachinedSmokeMicroChip(
    label: String,
    modifier: Modifier = Modifier,
    accentDotColor: Color? = null,
    isAccent: Boolean = false,
    onDismiss: (() -> Unit)? = null,
    dismissContentDescription: String? = null,
) {
    val haptics = LocalHapticFeedback.current
    val palette = LocalFrostedGlassPalette.current
    val backdropState = LocalFrostedBackdrop.current
    val chipBlurLayer = rememberGraphicsLayer()
    var chipOriginInRoot by remember { mutableStateOf(Offset.Unspecified) }
    val textColor = if (isAccent) palette.accentInk else palette.ink

    Row(
        modifier = modifier
            .height(26.dp)
            .shadow(
                elevation = 3.dp,
                shape = CircleShape,
                ambientColor = Color.Black.copy(alpha = 0.16f),
                spotColor = Color.Black.copy(alpha = 0.24f),
            )
            .clip(CircleShape)
            .onGloballyPositioned { coords ->
                chipOriginInRoot = coords.positionInRoot()
            }
            .drawBehind {
                val h = size.height
                val w = size.width
                val hasLiveBlur = drawG1BlurredBackdrop(
                    state = backdropState,
                    blurLayer = chipBlurLayer,
                    surfaceOriginInRoot = chipOriginInRoot,
                    blurRadius = palette.compactBlurRadius,
                    saturation = palette.saturation,
                    brightness = palette.brightness,
                )
                val topColor = when {
                    isAccent -> palette.discActiveTop
                    hasLiveBlur -> palette.discTop
                    else -> palette.fallbackDiscTop
                }
                val bottomColor = when {
                    isAccent -> palette.discActiveBottom
                    hasLiveBlur -> palette.discBottom
                    else -> palette.fallbackDiscBottom
                }
                drawRect(
                    brush = Brush.verticalGradient(
                        0.0f to topColor,
                        1.0f to bottomColor,
                    ),
                )
                val inset = 0.45.dp.toPx()
                val innerH = (h - inset * 2f).coerceAtLeast(0f)
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        0.0f to palette.topRimColor,
                        0.5f to Color.Transparent,
                        1.0f to palette.bottomRimShadow,
                    ),
                    topLeft = Offset(inset, inset),
                    size = Size((w - inset * 2f).coerceAtLeast(0f), innerH),
                    cornerRadius = CornerRadius(innerH / 2f, innerH / 2f),
                    style = Stroke(width = 0.85.dp.toPx()),
                )
            }
            .then(
                if (onDismiss != null) {
                    Modifier.clickable(role = Role.Button) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onDismiss()
                    }
                } else {
                    Modifier
                },
            )
            .semantics {
                if (dismissContentDescription != null) {
                    contentDescription = dismissContentDescription
                }
            }
            .padding(start = 10.dp, end = if (onDismiss != null) 8.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (accentDotColor != null) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(frostedSemanticInk(accentDotColor, palette)),
            )
        }

        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        if (onDismiss != null) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = null,
                tint = palette.accentInk,
                modifier = Modifier.size(12.dp),
            )
        }
    }
}
