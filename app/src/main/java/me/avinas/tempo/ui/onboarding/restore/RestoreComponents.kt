package me.avinas.tempo.ui.onboarding.restore

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.Role
import me.avinas.tempo.ui.design.CardShapes
import me.avinas.tempo.ui.design.HairlineDivider
import me.avinas.tempo.ui.design.PrimaryButton
import me.avinas.tempo.ui.design.ProgressLine
import me.avinas.tempo.ui.design.SecondaryButton
import me.avinas.tempo.ui.design.TempoShapes
import me.avinas.tempo.ui.design.TempoType
import me.avinas.tempo.ui.theme.Tempo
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.avinas.tempo.R
import me.avinas.tempo.ui.components.FrostedActionPill
import me.avinas.tempo.ui.components.FrostedPillBadge
import me.avinas.tempo.ui.components.GlassCard
import me.avinas.tempo.ui.components.GlassCardVariant
import me.avinas.tempo.ui.components.frostedSemanticInk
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

/** Centered step header (no eyebrow pill above the heading). */
@Composable
fun RestoreHeader(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    badge: String? = null,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (badge != null) {
            FrostedPillBadge(
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            ) { palette ->
                Text(
                    text = badge.uppercase(Locale.getDefault()),
                    style = KickerSmall,
                    color = palette.accentInk,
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
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = TextSecondary,
            fontSize = adaptiveTextUnitByCategory(15.sp, 14.sp, 13.5.sp),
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

/** One card holding several restore rows, separated by inset hairlines (the [RowGroup] surface). */
@Composable
fun RestoreGroupCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Tempo.colors
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(CardShapes.card)
                .background(c.surface1)
                .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.07f), Color.White.copy(alpha = 0.015f))), CardShapes.card),
        content = content,
    )
}

/** Hairline between restore rows, inset to the text start. */
@Composable
fun RestoreInsetDivider(modifier: Modifier = Modifier) {
    HairlineDivider(modifier = modifier, startIndent = 56.dp)
}

/**
 * One restore option (service, Drive, local file): the service's own mark in its brand colour
 * (the only place that colour appears), title, one-line subtitle, its state as a word on the
 * right, and a chevron. Tapping reveals [content] in place.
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
    dimmed: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Tempo.colors
    val reducedMotion = rememberReducedMotion()
    val haptic = LocalHapticFeedback.current
    val contentAlpha by animateFloatAsState(
        targetValue = if (dimmed) 0.45f else 1f,
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 200),
        label = "restore_card_dim",
    )
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 240, easing = FastOutSlowInEasing),
        label = "restore_chevron_rotation",
    )

    val cardBody: @Composable () -> Unit = {
        Column(modifier = Modifier.fillMaxWidth().alpha(contentAlpha)) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp)
                        .clickable(enabled = interactionEnabled, role = Role.Button) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggle()
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                    Icon(imageVector = icon, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
                }
                Spacer(modifier = Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = title, style = TempoType.bodyStrong, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(text = subtitle, style = TempoType.body, color = c.textTertiary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (badgeText != null) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = badgeText, style = TempoType.body, color = c.textSecondary, maxLines = 1)
                }
                if (interactionEnabled) {
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription =
                            if (expanded) stringResource(R.string.restore_collapse) else stringResource(R.string.restore_expand),
                        tint = c.textTertiary,
                        modifier = Modifier.size(22.dp).graphicsLayer { rotationZ = chevronRotation },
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
                Column(
                    modifier = Modifier.fillMaxWidth().padding(start = 56.dp, end = 16.dp, top = 2.dp, bottom = 18.dp),
                    content = content,
                )
            }
        }
    }

    if (embedded) {
        Box(modifier = modifier.fillMaxWidth()) { cardBody() }
    } else {
        RestoreGroupCard(modifier = modifier) { cardBody() }
    }
}

/** The action inside an expanded restore row: the app's primary button, full width. */
@Composable
fun RestoreActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    val haptic = LocalHapticFeedback.current
    PrimaryButton(
        text = text,
        onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        },
        modifier = modifier.fillMaxWidth(),
        icon = icon,
        enabled = enabled,
    )
}

/** A quiet row that opens step-by-step export instructions. */
@Composable
fun RestoreGuideRow(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    text: String = stringResource(R.string.restore_see_how),
) {
    val c = Tempo.colors
    val haptic = LocalHapticFeedback.current
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(TempoShapes.full)
                .background(c.surface2)
                .clickable(role = Role.Button) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
                .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(imageVector = Icons.Rounded.PlayCircle, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(10.dp))
        Text(text = text, style = TempoType.body.copy(fontWeight = FontWeight.SemiBold), color = c.textPrimary, modifier = Modifier.weight(1f))
        Icon(imageVector = Icons.Rounded.ChevronRight, contentDescription = null, tint = c.textTertiary, modifier = Modifier.size(18.dp))
    }
}

/** Shared inline progress layout for file-based service importers. */
@Composable
fun RestoreProgressPanel(
    message: String,
    progress: Float,
    modifier: Modifier = Modifier,
    onCancel: (() -> Unit)? = null,
    cancelLabel: String = stringResource(R.string.restore_cancel),
) {
    val c = Tempo.colors
    val clamped = progress.coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = clamped,
        animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
        label = "restore_inline_progress",
    )

    Column(modifier = modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = message,
                style = TempoType.body,
                color = c.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = "${(clamped * 100).toInt()}%", style = TempoType.bodyStrongNum, color = c.textPrimary)
        }
        Spacer(modifier = Modifier.height(10.dp))
        ProgressLine(progress = animatedProgress, thickness = 4.dp)
        if (onCancel != null) {
            Spacer(modifier = Modifier.height(14.dp))
            SecondaryButton(text = cancelLabel, onClick = onCancel, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** Shared inline completion state for service importers. */
@Composable
fun RestoreCompletedPanel(
    summary: String,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
    autoContinuing: Boolean = false,
    warnings: List<String> = emptyList(),
    warningNote: String? = null,
) {
    val c = Tempo.colors
    Column(modifier = modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(imageVector = Icons.Rounded.Check, contentDescription = null, tint = c.positive, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = stringResource(R.string.restore_import_complete), style = TempoType.bodyStrong, color = c.textPrimary)
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(text = summary, style = TempoType.body, color = c.textSecondary)

        if (warningNote != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(text = warningNote, style = TempoType.body, color = c.warning)
        }

        if (warnings.isNotEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(text = "${warnings.size} warning(s):", style = TempoType.body.copy(fontWeight = FontWeight.SemiBold), color = c.warning)
            Spacer(modifier = Modifier.height(4.dp))
            warnings.take(3).forEach { warning ->
                Text(text = "• $warning", style = TempoType.body, color = c.textSecondary)
            }
            if (warnings.size > 3) {
                Text(text = "...and ${warnings.size - 3} more", style = TempoType.body, color = c.textTertiary)
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        RestoreActionButton(text = stringResource(R.string.restore_continue), onClick = onContinue)
    }
}

/** Shared inline error state for service importers. */
@Composable
fun RestoreErrorPanel(
    message: String,
    onRetry: () -> Unit,
    onSelectFiles: () -> Unit,
    modifier: Modifier = Modifier,
    primaryLabel: String = stringResource(R.string.restore_select_files),
) {
    val c = Tempo.colors
    Column(modifier = modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Icon(imageVector = Icons.Rounded.ErrorOutline, contentDescription = null, tint = c.negative, modifier = Modifier.padding(top = 1.dp).size(20.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = message, style = TempoType.body, color = c.textSecondary)
        }
        Spacer(modifier = Modifier.height(14.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton(text = stringResource(R.string.restore_retry), onClick = onRetry, modifier = Modifier.weight(1f))
            RestoreActionButton(text = primaryLabel, onClick = onSelectFiles, modifier = Modifier.weight(1f))
        }
    }
}
