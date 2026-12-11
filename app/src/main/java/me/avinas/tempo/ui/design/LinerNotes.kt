package me.avinas.tempo.ui.design

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastForEachIndexed
import me.avinas.tempo.ui.components.CachedAsyncImage
import me.avinas.tempo.ui.theme.Tempo
import me.avinas.tempo.ui.theme.rememberReducedMotion
import kotlin.math.max
import kotlin.math.min

// "Liner Notes" components (DESIGN.md §8). Screens compose these; they never style text,
// colour or shape themselves.

// ──────────────────────────────────────────────────────────────
// Headlines
// ──────────────────────────────────────────────────────────────

// ──────────────────────────────────────────────────────────────
// Media
// ──────────────────────────────────────────────────────────────


/** Colour of a row's trailing value: state is read from the words, colour only flags what needs action. */
enum class ValueTone { Neutral, Warning, Negative, Accent }

/**
 * Settings-style row (DESIGN.md §7.4): line icon (or any [leading]), title, optional subtitle, the
 * current value, then a chevron or [trailing]. One row shape for the hub, every sub-page and every
 * list of options, so a value always sits where the eye already is.
 */
@Composable
fun SettingsRow(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    leading: (@Composable () -> Unit)? = null,
    subtitle: String? = null,
    value: String? = null,
    valueTone: ValueTone = ValueTone.Neutral,
    attention: Boolean = false,
    destructive: Boolean = false,
    showChevron: Boolean = true,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = Tempo.colors
    val titleColor = when {
        !enabled -> c.textDisabled
        destructive -> c.negative
        else -> c.textPrimary
    }
    val valueColor = when (valueTone) {
        ValueTone.Neutral -> c.textTertiary
        ValueTone.Warning -> c.warning
        ValueTone.Negative -> c.negative
        ValueTone.Accent -> c.accent
    }
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(16.dp))
        } else if (icon != null) {
            Icon(icon, null, tint = if (destructive) c.negative else c.textSecondary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = TempoType.bodyStrong, color = titleColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = TempoType.body, color = c.textTertiary, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        if (attention) {
            Spacer(Modifier.width(8.dp))
            Box(Modifier.size(8.dp).clip(CircleShape).background(c.warning))
        }
        if (value != null) {
            Spacer(Modifier.width(12.dp))
            Text(value, style = TempoType.body, color = valueColor, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 140.dp))
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        } else if (showChevron && onClick != null) {
            Spacer(Modifier.width(4.dp))
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = c.textTertiary, modifier = Modifier.size(20.dp))
        }
    }
}

/**
 * A group of rows in one card, separated by inset hairlines. [label] sits above it, [footnote] under
 * it: the one place a group explains itself.
 */
@Composable
fun RowGroup(
    modifier: Modifier = Modifier,
    label: String? = null,
    footnote: String? = null,
    content: @Composable GroupScope.() -> Unit,
) {
    val c = Tempo.colors
    Column(modifier.fillMaxWidth()) {
        if (label != null) {
            Text(label.uppercase(), style = TempoType.section, color = c.textTertiary, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp).semantics { heading() })
        }
        Column(Modifier.fillMaxWidth().clip(CardShapes.card).background(c.surface1).border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.07f), Color.White.copy(alpha = 0.015f))), CardShapes.card)) {
            GroupScope().content()
        }
        if (footnote != null) {
            Text(footnote, style = TempoType.caption, color = c.textTertiary, modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp))
        }
    }
}

class GroupScope internal constructor() {
    private var count = 0

    /** Call between rows; draws nothing before the first. */
    @Composable
    fun Divider(indent: Dp = 52.dp) {
        if (count++ > 0) HairlineDivider(startIndent = indent)
    }
}

enum class NoticeTone { Neutral, Warning, Negative }

/** One transient message: glyph, sentence, one action, dismiss. One at a time per screen. */
@Composable
fun Notice(
    text: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    tone: NoticeTone = NoticeTone.Neutral,
    title: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
) {
    val c = Tempo.colors
    val tint = when (tone) {
        NoticeTone.Neutral -> c.textSecondary
        NoticeTone.Warning -> c.warning
        NoticeTone.Negative -> c.negative
    }
    Row(
        modifier.fillMaxWidth().clip(CardShapes.card).background(c.surface1).border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.07f), Color.White.copy(alpha = 0.015f))), CardShapes.card).padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.padding(top = 2.dp).size(20.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            if (title != null) Text(title, style = TempoType.body.copy(fontWeight = FontWeight.SemiBold), color = c.textPrimary)
            Text(text, style = TempoType.body, color = c.textSecondary)
            if (actionLabel != null && onAction != null) TextLink(actionLabel, onAction, color = c.textPrimary, modifier = Modifier.offset(x = (-4).dp))
        }
        if (onDismiss != null) {
            Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onDismiss).semantics { contentDescription = "Dismiss" }, contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Close, null, tint = c.textTertiary, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** Inline empty or error block that sits inside the screen layout, not a centred page. */
@Composable
fun InlineMessage(
    icon: ImageVector,
    text: String,
    modifier: Modifier = Modifier,
    iconTint: Color = Tempo.colors.textTertiary,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
    title: String? = null,
) {
    val c = Tempo.colors
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Top) {
            Icon(icon, null, tint = iconTint, modifier = Modifier.padding(top = 1.dp).size(20.dp))
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                if (title != null) Text(title, style = TempoType.bodyStrong, color = c.textPrimary)
                Text(text, style = TempoType.body.copy(fontSize = 15.sp, lineHeight = 21.sp), color = c.textSecondary)
            }
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                PrimaryButton(actionLabel, onAction)
                if (secondaryLabel != null && onSecondary != null) GhostButton(secondaryLabel, onSecondary, color = c.textSecondary)
            }
        }
    }
}

// ──────────────────────────────────────────────────────────────
// Calendar
// ──────────────────────────────────────────────────────────────

/**
 * A month grid: days with music are filled with the accent, today has a ring, future days are
 * dim. Weeks start on Monday, matching the rest of the app.
 */
@Composable
fun StreakCalendar(
    month: java.time.YearMonth,
    activeDays: Set<java.time.LocalDate>,
    today: java.time.LocalDate,
    weekdayLabels: List<String>,
    modifier: Modifier = Modifier,
) {
    val c = Tempo.colors
    val first = month.atDay(1)
    val leading = first.dayOfWeek.value - 1
    val days = month.lengthOfMonth()
    val cells = (0 until leading).map { null } + (1..days).map { month.atDay(it) }
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth()) {
            weekdayLabels.forEach { Text(it, style = TempoType.caption, color = c.textTertiary, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
        }
        Spacer(Modifier.height(6.dp))
        cells.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                week.forEach { day ->
                    Box(Modifier.weight(1f).height(40.dp), contentAlignment = Alignment.Center) {
                        if (day != null) {
                            val active = day in activeDays
                            val isToday = day == today
                            val future = day.isAfter(today)
                            Box(
                                Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(if (active) c.accent else Color.Transparent)
                                    .then(if (isToday && !active) Modifier.border(1.5.dp, c.textSecondary, CircleShape) else Modifier),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "${day.dayOfMonth}",
                                    style = TempoType.captionNum.copy(fontWeight = if (active || isToday) FontWeight.SemiBold else FontWeight.Medium),
                                    color = when {
                                        active -> c.onAccent
                                        future -> c.textDisabled
                                        isToday -> c.textPrimary
                                        else -> c.textTertiary
                                    },
                                )
                            }
                        }
                    }
                }
                repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

// ──────────────────────────────────────────────────────────────
// Skeleton
// ──────────────────────────────────────────────────────────────

/** A skeleton line of the given width fraction. */
@Composable
fun SkeletonLine(widthFraction: Float, height: Dp, modifier: Modifier = Modifier) {
    SkeletonBox(modifier.fillMaxWidth(widthFraction).height(height), shape = TempoShapes.sm)
}

/** Shared role semantics for tab rows built outside [TextTabs]. */
fun Modifier.tabSemantics(selected: Boolean): Modifier = semantics {
    role = Role.Tab
    this.selected = selected
}

/**
 * Avatar with the level as a thin accent ring. Without gamification the ring is dropped.
 */
@Composable
fun LevelAvatar(
    imagePath: String?,
    name: String,
    size: Dp,
    modifier: Modifier = Modifier,
    progress: Float? = null,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
) {
    val c = Tempo.colors
    val stroke = if (size >= 64.dp) 3.dp else 2.dp
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClickLabel = onClickLabel, onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (progress != null) {
            Canvas(Modifier.fillMaxSize()) {
                val w = stroke.toPx()
                val inset = w / 2f
                val arcSize = Size(this.size.width - w, this.size.height - w)
                drawArc(c.surface3, 0f, 360f, false, Offset(inset, inset), arcSize, style = androidx.compose.ui.graphics.drawscope.Stroke(w))
                drawArc(c.accent, -90f, 360f * progress.coerceIn(0f, 1f), false, Offset(inset, inset), arcSize, style = androidx.compose.ui.graphics.drawscope.Stroke(w, cap = androidx.compose.ui.graphics.StrokeCap.Round))
            }
        }
        val inner = if (progress != null) size - stroke * 2 - 4.dp else size
        Artwork(imagePath, inner, circle = true, fallbackText = name)
    }
}

/** Centred reading column (max 600dp) with the page margin on both sides. */
fun Modifier.readingColumn(margin: Dp): Modifier =
    this.widthIn(max = TempoSpace.contentMaxWidth + margin * 2).fillMaxWidth().padding(horizontal = margin)
