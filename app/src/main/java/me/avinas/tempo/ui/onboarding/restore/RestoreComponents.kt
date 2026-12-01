package me.avinas.tempo.ui.onboarding.restore

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.avinas.tempo.ui.components.FrostedIconButton
import me.avinas.tempo.ui.components.GlassCard
import me.avinas.tempo.ui.components.GlassCardVariant
import me.avinas.tempo.ui.theme.GlassBorderMedium
import me.avinas.tempo.ui.theme.GlassBorderSoft
import me.avinas.tempo.ui.theme.GlassBorderStrong
import me.avinas.tempo.ui.theme.GlassFrostSoft
import me.avinas.tempo.ui.theme.KickerSmall
import me.avinas.tempo.ui.theme.TempoError
import me.avinas.tempo.ui.theme.TempoPrimary
import me.avinas.tempo.ui.theme.TempoSuccess
import me.avinas.tempo.ui.theme.TempoWarning
import me.avinas.tempo.ui.theme.TextPrimary
import me.avinas.tempo.ui.theme.TextSecondary
import me.avinas.tempo.ui.theme.TextTertiary
import me.avinas.tempo.ui.theme.rememberReducedMotion
import me.avinas.tempo.ui.utils.adaptiveSizeByCategory
import me.avinas.tempo.ui.utils.adaptiveTextUnitByCategory
import java.util.Locale

/**
 * Fixed top bar for the restore step — back left, skip right.
 * Lives outside the scroll container so it never scrolls away.
 */
@Composable
fun RestoreTopBar(
    onBack: () -> Unit,
    onSkip: () -> Unit,
    skipEnabled: Boolean = true,
    backEnabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FrostedIconButton(
            icon = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = "Back",
            onClick = {
                if (backEnabled) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onBack()
                }
            },
            iconTint = if (backEnabled) TextPrimary else TextPrimary.copy(alpha = 0.35f),
        )
        Spacer(modifier = Modifier.weight(1f))
        TextButton(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onSkip()
            },
            enabled = skipEnabled,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Text(
                text = "Skip",
                color = Color.White.copy(alpha = if (skipEnabled) 0.65f else 0.3f),
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

/** Centered step header with an optional status kicker pill above the title. */
@Composable
fun RestoreHeader(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    badge: String? = "OPTIONAL",
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (badge != null) {
            Surface(
                shape = CircleShape,
                color = TempoPrimary.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, TempoPrimary.copy(alpha = 0.28f)),
                tonalElevation = 0.dp,
            ) {
                Text(
                    text = badge.uppercase(Locale.getDefault()),
                    style = KickerSmall,
                    color = TempoPrimary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
        }
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            color = TextPrimary,
            fontSize = adaptiveTextUnitByCategory(26.sp, 24.sp, 22.sp),
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = TextSecondary,
            fontSize = adaptiveTextUnitByCategory(15.sp, 14.sp, 13.sp),
            lineHeight = adaptiveTextUnitByCategory(21.sp, 20.sp, 19.sp),
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/** Uppercase kicker section label matching SettingsSectionHeader. */
@Composable
fun RestoreSectionTitle(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text.uppercase(Locale.getDefault()),
        style = KickerSmall,
        color = TextTertiary,
        modifier =
            modifier
                .fillMaxWidth()
                .padding(start = 4.dp, bottom = 8.dp),
        textAlign = TextAlign.Start,
    )
}

/** QuietGlass grouped container holding multiple restore rows with inset dividers. */
@Composable
fun RestoreGroupCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    GlassCard(
        modifier = modifier.fillMaxWidth(),
        variant = GlassCardVariant.QuietGlass,
        shape = RoundedCornerShape(22.dp),
        contentPadding = PaddingValues(0.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

/** Hairline divider aligned past the 40dp squircle icon + spacing. */
@Composable
fun RestoreInsetDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(start = 70.dp, end = 16.dp),
        thickness = 1.dp,
        color = GlassBorderStrong,
    )
}

/**
 * Single shared expandable card — every restore option (service, Drive,
 * local file) renders its header and body container through this so icon size,
 * squircle container, padding, status badge, and rotating chevron stay identical.
 */
@Composable
fun ExpandableRestoreCard(
    title: String,
    subtitle: String,
    accent: Color,
    icon: ImageVector,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    interactionEnabled: Boolean = true,
    embedded: Boolean = false,
    badgeText: String? = null,
    badgeColor: Color = accent,
    dimmed: Boolean = false,
    iconSize: Dp = adaptiveSizeByCategory(40.dp, 38.dp, 36.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val reducedMotion = rememberReducedMotion()
    val haptic = LocalHapticFeedback.current

    val activeTint by animateColorAsState(
        targetValue = if (expanded) accent.copy(alpha = 0.035f) else Color.Transparent,
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 220),
        label = "restore_card_tint",
    )
    val contentAlpha by animateFloatAsState(
        targetValue = if (dimmed) 0.45f else 1f,
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 200),
        label = "restore_card_dim",
    )
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(
            durationMillis = if (reducedMotion) 0 else 240,
            easing = FastOutSlowInEasing,
        ),
        label = "restore_chevron_rotation",
    )

    val cardBody: @Composable () -> Unit = {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(activeTint)
                    .alpha(contentAlpha),
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .clickable(enabled = interactionEnabled) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggle()
                        }
                        .padding(horizontal = 16.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(iconSize)
                            .clip(RoundedCornerShape(12.dp))
                            .background(accent.copy(alpha = 0.14f))
                            .border(1.dp, accent.copy(alpha = 0.24f), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(20.dp),
                    )
                }

                Spacer(modifier = Modifier.width(14.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        fontSize = 12.5.sp,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (badgeText != null) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        shape = CircleShape,
                        color = badgeColor.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.28f)),
                        tonalElevation = 0.dp,
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = badgeColor,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }

                if (interactionEnabled) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = if (expanded) "Collapse" else "Expand",
                        tint = TextTertiary,
                        modifier =
                            Modifier
                                .size(20.dp)
                                .graphicsLayer { rotationZ = chevronRotation },
                    )
                }
            }

            AnimatedVisibility(
                visible = expanded,
                enter =
                    expandVertically(
                        expandFrom = Alignment.Top,
                        animationSpec = tween(if (reducedMotion) 0 else 280, easing = FastOutSlowInEasing),
                    ) + fadeIn(tween(if (reducedMotion) 0 else 220)),
                exit =
                    shrinkVertically(
                        shrinkTowards = Alignment.Top,
                        animationSpec = tween(if (reducedMotion) 0 else 220, easing = FastOutSlowInEasing),
                    ) + fadeOut(tween(if (reducedMotion) 0 else 160)),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        thickness = 0.8.dp,
                        color = Color.White.copy(alpha = 0.09f),
                    )
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
                        content = content,
                    )
                }
            }
        }
    }

    if (embedded) {
        Box(modifier = modifier.fillMaxWidth()) {
            cardBody()
        }
    } else {
        GlassCard(
            modifier = modifier.fillMaxWidth(),
            variant = GlassCardVariant.QuietGlass,
            shape = RoundedCornerShape(20.dp),
            contentPadding = PaddingValues(0.dp),
        ) {
            cardBody()
        }
    }
}

/** Unified primary button inside expanded restore cards. */
@Composable
fun RestoreActionButton(
    text: String,
    onClick: () -> Unit,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    val haptic = LocalHapticFeedback.current
    Button(
        onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        },
        enabled = enabled,
        modifier =
            modifier
                .fillMaxWidth()
                .height(46.dp),
        colors =
            ButtonDefaults.buttonColors(
                containerColor = containerColor,
                contentColor = contentColor,
                disabledContainerColor = containerColor.copy(alpha = 0.35f),
                disabledContentColor = contentColor.copy(alpha = 0.55f),
            ),
        shape = RoundedCornerShape(12.dp),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/** Compact tonal pill link opening step-by-step export instructions. */
@Composable
fun RestoreGuideRow(
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    text: String = "See how to do it",
) {
    val haptic = LocalHapticFeedback.current
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(shape)
                .background(accent.copy(alpha = 0.10f))
                .border(1.dp, accent.copy(alpha = 0.20f), shape)
                .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
                .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.PlayCircle,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = accent,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = accent.copy(alpha = 0.75f),
            modifier = Modifier.size(18.dp),
        )
    }
}

/** Shared inline progress layout for file-based service importers. */
@Composable
fun RestoreProgressPanel(
    message: String,
    progress: Float,
    accent: Color,
    modifier: Modifier = Modifier,
    onCancel: (() -> Unit)? = null,
    cancelLabel: String = "Cancel",
) {
    val clamped = progress.coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = clamped,
        animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
        label = "restore_inline_progress",
    )

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "${(clamped * 100).toInt()}%",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = accent,
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        LinearProgressIndicator(
            progress = { animatedProgress },
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape),
            color = accent,
            trackColor = GlassFrostSoft,
        )

        if (onCancel != null) {
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedButton(
                onClick = onCancel,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(42.dp),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, GlassBorderMedium),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondary),
            ) {
                Text(
                    text = cancelLabel,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

/** Shared inline completion state for service importers. */
@Composable
fun RestoreCompletedPanel(
    summary: String,
    accent: Color,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
    buttonContentColor: Color = Color.White,
    autoContinuing: Boolean = false,
    warnings: List<String> = emptyList(),
    warningNote: String? = null,
) {
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier =
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(TempoSuccess.copy(alpha = 0.14f))
                    .border(1.dp, TempoSuccess.copy(alpha = 0.30f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = TempoSuccess,
                modifier = Modifier.size(22.dp),
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = "Import Complete!",
            style = MaterialTheme.typography.titleSmall,
            color = TextPrimary,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(2.dp))

        Text(
            text = summary,
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            textAlign = TextAlign.Center,
        )

        if (warningNote != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = warningNote,
                style = MaterialTheme.typography.bodySmall,
                color = TempoError,
                textAlign = TextAlign.Center,
            )
        }

        if (warnings.isNotEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "${warnings.size} warning(s):",
                    style = MaterialTheme.typography.bodySmall,
                    color = TempoWarning,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(modifier = Modifier.height(4.dp))
                warnings.take(3).forEach { warning ->
                    Text(
                        text = "• $warning",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
                if (warnings.size > 3) {
                    Text(
                        text = "...and ${warnings.size - 3} more",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextTertiary,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        if (autoContinuing && warnings.isEmpty()) {
            Text(
                text = "Continuing automatically...",
                style = MaterialTheme.typography.bodySmall,
                color = TextTertiary,
            )
        } else {
            RestoreActionButton(
                text = "Continue",
                onClick = onContinue,
                containerColor = accent,
                contentColor = buttonContentColor,
            )
        }
    }
}

/** Shared inline error state for service importers. */
@Composable
fun RestoreErrorPanel(
    message: String,
    accent: Color,
    onRetry: () -> Unit,
    onSelectFiles: () -> Unit,
    modifier: Modifier = Modifier,
    buttonContentColor: Color = Color.White,
    primaryLabel: String = "Select Files",
) {
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier =
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(TempoError.copy(alpha = 0.14f))
                    .border(1.dp, TempoError.copy(alpha = 0.30f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = TempoError,
                modifier = Modifier.size(22.dp),
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = onRetry,
                modifier =
                    Modifier
                        .weight(1f)
                        .height(44.dp),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, GlassBorderMedium),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextSecondary),
            ) {
                Text(
                    text = "Retry",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            RestoreActionButton(
                text = primaryLabel,
                onClick = onSelectFiles,
                containerColor = accent,
                contentColor = buttonContentColor,
                modifier = Modifier.weight(1f).height(44.dp),
            )
        }
    }
}
