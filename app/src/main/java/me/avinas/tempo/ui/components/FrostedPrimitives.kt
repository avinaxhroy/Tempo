package me.avinas.tempo.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import me.avinas.tempo.ui.theme.FrostedGlassPalette
import me.avinas.tempo.ui.theme.GoldDark
import me.avinas.tempo.ui.theme.GoldLight
import me.avinas.tempo.ui.theme.HomeAccentMuted
import me.avinas.tempo.ui.theme.HomeSuccessMuted
import me.avinas.tempo.ui.theme.HomeWarningMuted
import me.avinas.tempo.ui.theme.LocalFrostedGlassPalette
import me.avinas.tempo.ui.theme.TempoAccent
import me.avinas.tempo.ui.theme.TempoAccentBright
import me.avinas.tempo.ui.theme.TempoError
import me.avinas.tempo.ui.theme.TempoErrorAlt
import me.avinas.tempo.ui.theme.TempoErrorSoft
import me.avinas.tempo.ui.theme.TempoPrimary
import me.avinas.tempo.ui.theme.TempoSuccess
import me.avinas.tempo.ui.theme.TempoSuccessBright
import me.avinas.tempo.ui.theme.TempoSuccessDeep
import me.avinas.tempo.ui.theme.TempoWarning
import me.avinas.tempo.ui.theme.TempoWarningBright
import me.avinas.tempo.ui.theme.TextPrimary
import me.avinas.tempo.ui.theme.TextSecondary
import me.avinas.tempo.ui.theme.TextTertiary
import me.avinas.tempo.ui.theme.premiumClickable
import me.avinas.tempo.ui.theme.rememberReducedMotion

/**
 * Resolves a semantic or pastel foreground color into an accessible ink tone
 * against the active [FrostedGlassPalette] (dark ink on Warm Blush Cream,
 * luminous ink on Dusty Rose Smoke).
 */
fun frostedSemanticInk(
    color: Color,
    palette: FrostedGlassPalette,
): Color =
    if (!palette.isDarkGlass) {
        when (color) {
            TempoPrimary, TempoAccentBright, TempoAccent, HomeAccentMuted -> palette.accentInk
            TempoSuccess, TempoSuccessBright, TempoSuccessDeep, HomeSuccessMuted -> palette.successInk
            TempoWarning, TempoWarningBright, GoldLight, GoldDark, HomeWarningMuted -> palette.goldInk
            TempoError, TempoErrorAlt, TempoErrorSoft -> Color(0xFF931A26)
            TextPrimary, TextSecondary, TextTertiary -> palette.inkSecondary
            else -> lerp(color, palette.ink, 0.58f)
        }
    } else {
        when (color) {
            TextTertiary -> palette.inkMuted
            TextSecondary -> palette.inkSecondary
            TextPrimary -> palette.ink
            else -> if (color.luminance() < 0.28f) lerp(color, palette.ink, 0.45f) else color
        }
    }

/**
 * Sticky top bar combining live frosted glass with Tempo's machined
 * skeuomorphism: starts as standalone convex frosted glass discs and
 * interactively docks into a sculpted 48dp frosted capsule containing
 * an engraved vertical groove pair and recessed translucent title well.
 */
@Composable
fun FloatingStickyFrostedTopBar(
    collapseProgressProvider: () -> Float,
    title: String,
    subtitle: String? = null,
    leadingThumbnail: (@Composable () -> Unit)? = null,
    backContentDescription: String,
    onBack: (() -> Unit)?,
    primaryActionIcon: ImageVector,
    primaryActionContentDescription: String,
    onPrimaryAction: () -> Unit,
    secondaryActionIcon: ImageVector,
    secondaryActionContentDescription: String,
    onSecondaryAction: () -> Unit,
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = 16.dp,
) {
    val palette = LocalFrostedGlassPalette.current
    val reducedMotion = rememberReducedMotion()
    val backdropState = LocalFrostedBackdrop.current
    val pillBlurLayer = rememberGraphicsLayer()
    var pillOriginInRoot by remember { mutableStateOf(Offset.Unspecified) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = horizontalPadding, vertical = 8.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
        ) {
            // Outer sculpted 48dp frosted glass capsule blooming smoothly on scroll.
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        val p = collapseProgressProvider().coerceIn(0f, 1f)
                        alpha = p
                        scaleX = if (reducedMotion) 1f else 0.94f + 0.06f * p
                    }
                    .shadow(
                        elevation = 10.dp,
                        shape = CircleShape,
                        ambientColor = Color.Black.copy(alpha = 0.34f),
                        spotColor = Color.Black.copy(alpha = 0.44f),
                    )
                    .clip(CircleShape)
                    .onGloballyPositioned { coords ->
                        pillOriginInRoot = coords.positionInRoot()
                    }
                    .drawBehind {
                        val p = collapseProgressProvider().coerceIn(0f, 1f)
                        if (p <= 0.01f) return@drawBehind
                        val hasLiveBlur = drawG1BlurredBackdrop(
                            state = backdropState,
                            blurLayer = pillBlurLayer,
                            surfaceOriginInRoot = pillOriginInRoot,
                            blurRadius = palette.blurRadius,
                            saturation = palette.saturation,
                            brightness = palette.brightness,
                        )
                        drawG1MachinedSurface(
                            topColor = if (hasLiveBlur) palette.bodyTop else palette.fallbackBodyTop,
                            midColor = if (hasLiveBlur) palette.bodyMid else palette.fallbackBodyMid,
                            bottomColor = if (hasLiveBlur) palette.bodyBottom else palette.fallbackBodyBottom,
                            cornerRadiusPx = size.height / 2f,
                            sheenColor = palette.sheenColor,
                            sheenAlpha = palette.sheenAlpha,
                            topRimColor = palette.topRimColor,
                            softBevelColor = palette.softBevelColor,
                            bottomRimShadow = palette.bottomRimShadow,
                            rimWidth = 1.0.dp,
                        )
                    },
            )

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onBack != null) {
                    MorphingFrostedActionButton(
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = backContentDescription,
                        collapseProgressProvider = collapseProgressProvider,
                        palette = palette,
                        onClick = onBack,
                    )

                    MachinedGrooveSeam(
                        collapseProgressProvider = collapseProgressProvider,
                        palette = palette,
                    )
                }

                // Center Bay: Recessed translucent title well (matching MachinedSmokePill's left bay).
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp)
                        .padding(horizontal = 4.dp)
                        .graphicsLayer {
                            val p = collapseProgressProvider().coerceIn(0f, 1f)
                            val t = ((p - 0.22f) / 0.78f).coerceIn(0f, 1f)
                            alpha = t
                            translationY = if (reducedMotion) 0f else (1f - t) * 5.dp.toPx()
                        }
                        .clip(CircleShape)
                        .drawBehind {
                            val p = collapseProgressProvider().coerceIn(0f, 1f)
                            if (p <= 0.22f) return@drawBehind
                            val w = size.width
                            val h = size.height
                            drawRect(
                                color = palette.wellFill,
                                size = Size(w, h),
                            )
                            val inset = 0.45.dp.toPx()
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
                                style = Stroke(width = 0.9.dp.toPx()),
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (leadingThumbnail != null) {
                            Box(
                                modifier = Modifier.size(24.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                leadingThumbnail()
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = if (leadingThumbnail != null) {
                                Alignment.Start
                            } else {
                                Alignment.CenterHorizontally
                            },
                        ) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = palette.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = if (leadingThumbnail != null) TextAlign.Start else TextAlign.Center,
                            )
                            if (!subtitle.isNullOrBlank()) {
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.inkSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = if (leadingThumbnail != null) TextAlign.Start else TextAlign.Center,
                                )
                            }
                        }
                    }
                }

                MachinedGrooveSeam(
                    collapseProgressProvider = collapseProgressProvider,
                    palette = palette,
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MorphingFrostedActionButton(
                        icon = primaryActionIcon,
                        contentDescription = primaryActionContentDescription,
                        collapseProgressProvider = collapseProgressProvider,
                        palette = palette,
                        onClick = onPrimaryAction,
                    )
                    MorphingFrostedActionButton(
                        icon = secondaryActionIcon,
                        contentDescription = secondaryActionContentDescription,
                        collapseProgressProvider = collapseProgressProvider,
                        palette = palette,
                        onClick = onSecondaryAction,
                    )
                }
            }
        }
    }
}

@Composable
private fun MachinedGrooveSeam(
    collapseProgressProvider: () -> Float,
    palette: FrostedGlassPalette,
) {
    Row(
        modifier = Modifier
            .height(20.dp)
            .padding(horizontal = 2.dp)
            .graphicsLayer {
                alpha = collapseProgressProvider().coerceIn(0f, 1f)
            },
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
private fun MorphingFrostedActionButton(
    icon: ImageVector,
    contentDescription: String,
    collapseProgressProvider: () -> Float,
    palette: FrostedGlassPalette,
    onClick: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val reducedMotion = rememberReducedMotion()
    val backdropState = LocalFrostedBackdrop.current
    val blurLayer = rememberGraphicsLayer()
    var discOriginInRoot by remember { mutableStateOf(Offset.Unspecified) }
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.91f else 1f,
        animationSpec = tween(if (reducedMotion) 0 else 110, easing = FastOutSlowInEasing),
        label = "morph_frosted_disc_scale",
    )

    val p = collapseProgressProvider().coerceIn(0f, 1f)
    val discSize = lerp(40.dp, 36.dp, p)
    val discElevation = lerp(4.dp, 2.dp, p)

    Box(
        modifier = Modifier
            .size(width = 44.dp, height = 48.dp)
            .clip(CircleShape)
            .semantics {
                role = Role.Button
                this.contentDescription = contentDescription
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(discSize)
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                }
                .shadow(
                    elevation = discElevation,
                    shape = CircleShape,
                    ambientColor = Color.Black.copy(alpha = 0.18f),
                    spotColor = Color.Black.copy(alpha = 0.28f),
                )
                .clip(CircleShape)
                .onGloballyPositioned { coords ->
                    discOriginInRoot = coords.positionInRoot()
                }
                .drawBehind {
                    val w = size.width
                    val h = size.height
                    val radius = size.minDimension / 2f
                    val progress = collapseProgressProvider().coerceIn(0f, 1f)

                    // Only sample live backdrop when standalone; once docked inside the
                    // scrolled capsule (progress > 0.5f), the outer capsule already blurs behind it.
                    val hasLiveBlur = if (progress <= 0.5f) {
                        drawG1BlurredBackdrop(
                            state = backdropState,
                            blurLayer = blurLayer,
                            surfaceOriginInRoot = discOriginInRoot,
                            blurRadius = palette.compactBlurRadius,
                            saturation = palette.saturation,
                            brightness = palette.brightness,
                        )
                    } else {
                        backdropState != null && backdropState.hasRecordedContent
                    }

                    drawCircle(
                        brush = Brush.verticalGradient(
                            0.0f to if (hasLiveBlur) palette.discTop else palette.fallbackDiscTop,
                            1.0f to if (hasLiveBlur) palette.discBottom else palette.fallbackDiscBottom,
                        ),
                    )
                    drawCircle(
                        brush = Brush.linearGradient(
                            0.0f to palette.sheenColor.copy(alpha = palette.sheenAlpha),
                            0.45f to palette.sheenColor.copy(alpha = palette.sheenAlpha * 0.14f),
                            1.0f to palette.sheenColor.copy(alpha = palette.sheenAlpha * 0.42f),
                            start = Offset.Zero,
                            end = Offset(w, h),
                        ),
                    )
                    val strokeInset = 0.45.dp.toPx()
                    drawCircle(
                        brush = Brush.verticalGradient(
                            0.0f to palette.topRimColor,
                            0.48f to Color.Transparent,
                            1.0f to palette.bottomRimShadow,
                        ),
                        radius = radius - strokeInset,
                        style = Stroke(width = 0.9.dp.toPx()),
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = palette.ink,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/**
 * Compact frosted glass icon button (34dp disc in a 48dp touch target by default)
 * for inline actions, dialog close buttons, and compact row indicators.
 */
@Composable
fun FrostedCompactIconButton(
    icon: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    buttonSize: Dp = 34.dp,
    touchTargetSize: Dp = 48.dp,
    shape: Shape = CircleShape,
    iconSize: Dp = 15.dp,
    iconTint: Color? = null,
    isActive: Boolean = false,
    flat: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val palette = LocalFrostedGlassPalette.current
    val backdropState = LocalFrostedBackdrop.current
    val blurLayer = rememberGraphicsLayer()
    var originInRoot by remember { mutableStateOf(Offset.Unspecified) }
    val resolvedTint = iconTint?.let { frostedSemanticInk(it, palette) }
        ?: if (isActive) palette.accentInk else palette.ink

    val outerModifier = if (onClick != null) {
        modifier
            .sizeIn(minWidth = touchTargetSize, minHeight = touchTargetSize)
            .clip(shape)
            .semantics {
                role = Role.Button
                if (contentDescription != null) {
                    this.contentDescription = contentDescription
                }
            }
            .premiumClickable(onClick = onClick)
    } else {
        modifier
    }

    val shadowMod = if (flat) {
        Modifier
    } else {
        Modifier.shadow(
            elevation = 3.dp,
            shape = shape,
            ambientColor = Color.Black.copy(alpha = 0.16f),
            spotColor = Color.Black.copy(alpha = 0.24f),
        )
    }

    Box(
        modifier = outerModifier,
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(buttonSize)
                .then(shadowMod)
                .clip(shape)
                .onGloballyPositioned { coords ->
                    originInRoot = coords.positionInRoot()
                }
                .drawBehind {
                    val w = size.width
                    val h = size.height
                    val cr = if (shape == CircleShape) h / 2f else 10.dp.toPx()
                    val hasLiveBlur = drawG1BlurredBackdrop(
                        state = backdropState,
                        blurLayer = blurLayer,
                        surfaceOriginInRoot = originInRoot,
                        blurRadius = palette.compactBlurRadius,
                        saturation = palette.saturation,
                        brightness = palette.brightness,
                    )
                    val topColor = when {
                        isActive -> palette.discActiveTop
                        hasLiveBlur -> palette.discTop
                        else -> palette.fallbackDiscTop
                    }
                    val midColor = when {
                        isActive -> lerp(palette.discActiveTop, palette.discActiveBottom, 0.5f)
                        hasLiveBlur -> palette.bodyMid
                        else -> palette.fallbackBodyMid
                    }
                    val bottomColor = when {
                        isActive -> palette.discActiveBottom
                        hasLiveBlur -> palette.discBottom
                        else -> palette.fallbackDiscBottom
                    }
                    drawG1MachinedSurface(
                        topColor = topColor,
                        midColor = midColor,
                        bottomColor = bottomColor,
                        cornerRadiusPx = cr,
                        sheenColor = palette.sheenColor,
                        sheenAlpha = if (flat) palette.sheenAlpha * 0.45f else palette.sheenAlpha,
                        topRimColor = palette.topRimColor,
                        softBevelColor = palette.softBevelColor,
                        bottomRimShadow = palette.bottomRimShadow,
                        rimWidth = 0.85.dp,
                        drawBottomRimShadow = !flat,
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = if (onClick == null) contentDescription else null,
                tint = resolvedTint,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

/**
 * Frosted glass action pill button for inline header actions (Add Song / Edit),
 * secondary CTA buttons, and interactive filter pills.
 */
@Composable
fun FrostedActionPill(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    isActive: Boolean = false,
    accentColor: Color? = null,
    minTouchHeight: Dp = 48.dp,
    cornerRadius: Dp? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
    enabled: Boolean = true,
) {
    val haptics = LocalHapticFeedback.current
    val palette = LocalFrostedGlassPalette.current
    val backdropState = LocalFrostedBackdrop.current
    val blurLayer = rememberGraphicsLayer()
    var originInRoot by remember { mutableStateOf(Offset.Unspecified) }
    val pillShape = remember(cornerRadius) {
        cornerRadius?.let(::RoundedCornerShape) ?: CircleShape
    }
    val baseInk = accentColor?.let { frostedSemanticInk(it, palette) }
        ?: if (isActive) palette.accentInk else palette.ink
    val resolvedInk = if (enabled) baseInk else baseInk.copy(alpha = 0.48f)

    Box(
        modifier = modifier
            .heightIn(min = minTouchHeight)
            .clip(pillShape)
            .semantics { role = Role.Button }
            .then(
                if (enabled) {
                    Modifier.premiumClickable(
                        role = Role.Button,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onClick()
                        },
                    )
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .shadow(
                    elevation = 3.dp,
                    shape = pillShape,
                    ambientColor = Color.Black.copy(alpha = 0.16f),
                    spotColor = Color.Black.copy(alpha = 0.24f),
                )
                .clip(pillShape)
                .onGloballyPositioned { coords ->
                    originInRoot = coords.positionInRoot()
                }
                .drawBehind {
                    val cr = cornerRadius?.toPx() ?: (size.height / 2f)
                    val hasLiveBlur = drawG1BlurredBackdrop(
                        state = backdropState,
                        blurLayer = blurLayer,
                        surfaceOriginInRoot = originInRoot,
                        blurRadius = palette.compactBlurRadius,
                        saturation = palette.saturation,
                        brightness = palette.brightness,
                    )
                    val topColor = when {
                        isActive && hasLiveBlur -> palette.discActiveTop
                        isActive -> lerp(palette.discActiveTop, palette.fallbackDiscTop, 0.28f)
                        hasLiveBlur -> palette.discTop
                        else -> palette.fallbackDiscTop
                    }
                    val midColor = when {
                        isActive && hasLiveBlur -> lerp(palette.discActiveTop, palette.discActiveBottom, 0.5f)
                        isActive -> lerp(palette.discActiveBottom, palette.fallbackBodyMid, 0.28f)
                        hasLiveBlur -> palette.bodyMid
                        else -> palette.fallbackBodyMid
                    }
                    val bottomColor = when {
                        isActive && hasLiveBlur -> palette.discActiveBottom
                        isActive -> lerp(palette.discActiveBottom, palette.fallbackDiscBottom, 0.28f)
                        hasLiveBlur -> palette.discBottom
                        else -> palette.fallbackDiscBottom
                    }
                    drawG1MachinedSurface(
                        topColor = topColor,
                        midColor = midColor,
                        bottomColor = bottomColor,
                        cornerRadiusPx = cr,
                        sheenColor = palette.sheenColor,
                        sheenAlpha = palette.sheenAlpha,
                        topRimColor = palette.topRimColor,
                        softBevelColor = palette.softBevelColor,
                        bottomRimShadow = palette.bottomRimShadow,
                        rimWidth = 0.9.dp,
                    )
                }
                .padding(contentPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = resolvedInk,
                    modifier = Modifier.size(14.dp),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = resolvedInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Compact frosted glass capsule badge for period pills, status pills, recap chips,
 * and trend indicators.
 */
@Composable
fun FrostedPillBadge(
    modifier: Modifier = Modifier,
    flat: Boolean = false,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = 10.dp, vertical = 5.dp),
    content: @Composable RowScope.(FrostedGlassPalette) -> Unit,
) {
    val palette = LocalFrostedGlassPalette.current
    val backdropState = LocalFrostedBackdrop.current
    val blurLayer = rememberGraphicsLayer()
    var originInRoot by remember { mutableStateOf(Offset.Unspecified) }

    val shadowMod = if (flat) {
        Modifier
    } else {
        Modifier.shadow(
            elevation = 3.dp,
            shape = CircleShape,
            ambientColor = Color.Black.copy(alpha = 0.16f),
            spotColor = Color.Black.copy(alpha = 0.24f),
        )
    }

    val baseModifier = modifier
        .then(shadowMod)
        .clip(CircleShape)
        .onGloballyPositioned { coords ->
            originInRoot = coords.positionInRoot()
        }
        .drawBehind {
            val hasLiveBlur = drawG1BlurredBackdrop(
                state = backdropState,
                blurLayer = blurLayer,
                surfaceOriginInRoot = originInRoot,
                blurRadius = palette.compactBlurRadius,
                saturation = palette.saturation,
                brightness = palette.brightness,
            )
            drawG1MachinedSurface(
                topColor = if (hasLiveBlur) palette.discTop else palette.fallbackDiscTop,
                midColor = if (hasLiveBlur) palette.bodyMid else palette.fallbackBodyMid,
                bottomColor = if (hasLiveBlur) palette.discBottom else palette.fallbackDiscBottom,
                cornerRadiusPx = size.height / 2f,
                sheenColor = palette.sheenColor,
                sheenAlpha = if (flat) palette.sheenAlpha * 0.45f else palette.sheenAlpha,
                topRimColor = palette.topRimColor,
                softBevelColor = palette.softBevelColor,
                bottomRimShadow = palette.bottomRimShadow,
                rimWidth = if (flat) 0.75.dp else 0.85.dp,
                drawBottomRimShadow = !flat,
            )
        }
        .let { m ->
            if (onClick != null) {
                m.premiumClickable(onClick = onClick, role = Role.Button)
            } else {
                m
            }
        }
        .padding(contentPadding)

    Row(
        modifier = baseModifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        content(palette)
    }
}

/**
 * Shared frosted glass segmented rail with raised machined active key, matching
 * [TimePeriodSelector] and [TabSwitcher].
 */
@Composable
fun <T> FrostedSegmentedRail(
    items: List<T>,
    selectedItem: T,
    labelFor: @Composable (T) -> String,
    onItemSelected: (T) -> Unit,
    modifier: Modifier = Modifier,
    railHeight: Dp = 46.dp,
    fillMaxWidth: Boolean = true,
    horizontalItemPadding: Dp = 12.dp,
) {
    val haptics = LocalHapticFeedback.current
    val reducedMotion = rememberReducedMotion()
    val palette = LocalFrostedGlassPalette.current
    val backdropState = LocalFrostedBackdrop.current
    val blurLayer = rememberGraphicsLayer()
    var railOriginInRoot by remember { mutableStateOf(Offset.Unspecified) }

    Box(
        modifier = modifier
            .then(if (fillMaxWidth) Modifier.fillMaxWidth() else Modifier)
            .height(railHeight)
            .shadow(
                elevation = 8.dp,
                shape = CircleShape,
                ambientColor = Color.Black.copy(alpha = 0.30f),
                spotColor = Color.Black.copy(alpha = 0.40f),
            )
            .clip(CircleShape)
            .onGloballyPositioned { coords ->
                railOriginInRoot = coords.positionInRoot()
            }
            .drawBehind {
                val hasLiveBlur = drawG1BlurredBackdrop(
                    state = backdropState,
                    blurLayer = blurLayer,
                    surfaceOriginInRoot = railOriginInRoot,
                    blurRadius = palette.blurRadius,
                    saturation = palette.saturation,
                    brightness = palette.brightness,
                )
                drawG1MachinedSurface(
                    topColor = if (hasLiveBlur) palette.bodyTop else palette.fallbackBodyTop,
                    midColor = if (hasLiveBlur) palette.bodyMid else palette.fallbackBodyMid,
                    bottomColor = if (hasLiveBlur) palette.bodyBottom else palette.fallbackBodyBottom,
                    cornerRadiusPx = size.height / 2f,
                    sheenColor = palette.sheenColor,
                    sheenAlpha = palette.sheenAlpha,
                    topRimColor = palette.topRimColor,
                    softBevelColor = palette.softBevelColor,
                    bottomRimShadow = palette.bottomRimShadow,
                    rimWidth = 1.0.dp,
                )
            }
            .padding(4.dp),
    ) {
        Row(
            modifier = if (fillMaxWidth) Modifier.fillMaxSize() else Modifier.fillMaxHeight(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEach { item ->
                val isSelected = item == selectedItem
                val contentColor by animateColorAsState(
                    targetValue = if (isSelected) palette.activeKeyText else palette.inkMuted,
                    animationSpec = tween(if (reducedMotion) 0 else 180),
                    label = "frostedSegmentColor",
                )
                val activeModifier = if (isSelected) {
                    Modifier
                        .shadow(
                            elevation = 4.dp,
                            shape = CircleShape,
                            ambientColor = Color.Black.copy(alpha = 0.28f),
                            spotColor = Color.Black.copy(alpha = 0.38f),
                        )
                        .clip(CircleShape)
                        .drawBehind {
                            val w = size.width
                            val h = size.height
                            val cr = h / 2f
                            drawRoundRect(
                                brush = Brush.verticalGradient(
                                    0.0f to palette.activeKeyTop,
                                    1.0f to palette.activeKeyBottom,
                                ),
                                size = Size(w, h),
                                cornerRadius = CornerRadius(cr, cr),
                            )
                            drawRoundRect(
                                brush = Brush.linearGradient(
                                    0.0f to palette.sheenColor.copy(alpha = palette.activeKeySheenAlpha),
                                    0.65f to Color.Transparent,
                                    start = Offset.Zero,
                                    end = Offset(w * 0.7f, h),
                                ),
                                size = Size(w, h),
                                cornerRadius = CornerRadius(cr, cr),
                            )
                            val inset = 0.45.dp.toPx()
                            val innerH = (h - inset * 2f).coerceAtLeast(0f)
                            drawRoundRect(
                                brush = Brush.verticalGradient(
                                    0.0f to palette.activeKeyTopRim,
                                    0.55f to Color.Transparent,
                                    1.0f to palette.activeKeyBottomShadow,
                                ),
                                topLeft = Offset(inset, inset),
                                size = Size((w - inset * 2f).coerceAtLeast(0f), innerH),
                                cornerRadius = CornerRadius(innerH / 2f, innerH / 2f),
                                style = Stroke(width = 0.85.dp.toPx()),
                            )
                        }
                } else {
                    Modifier.clip(CircleShape)
                }

                Box(
                    modifier = Modifier
                        .then(if (fillMaxWidth) Modifier.weight(1f) else Modifier)
                        .fillMaxHeight()
                        .then(activeModifier)
                        .semantics {
                            role = Role.Tab
                            selected = isSelected
                        }
                        .premiumClickable(
                            onClick = {
                                if (!isSelected) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onItemSelected(item)
                                }
                            },
                            pressedScale = 0.97f,
                            role = Role.Tab,
                        )
                        .padding(horizontal = horizontalItemPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = labelFor(item),
                        color = contentColor,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
