package me.avinas.tempo.ui.design

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.SouthEast
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.avinas.tempo.ui.components.CachedAsyncImage
import me.avinas.tempo.ui.theme.AppFontFamily
import me.avinas.tempo.ui.theme.StorySerifFamily
import androidx.compose.ui.text.font.FontStyle
import me.avinas.tempo.ui.theme.Tempo

// ──────────────────────────────────────────────────────────────
// Foundations: type, shape, spacing. Screens use only these.
// ──────────────────────────────────────────────────────────────

object TempoType {
    private const val TNUM = "tnum"

    /** The one lead number per screen. Regular weight: at this size, Bold reads as shouting. */
    val numeral = TextStyle(fontFamily = AppFontFamily, fontWeight = FontWeight.Normal, fontSize = 72.sp, lineHeight = 72.sp, letterSpacing = (-2.2).sp, fontFeatureSettings = TNUM)
    val numeralCompact = numeral.copy(fontSize = 56.sp, lineHeight = 56.sp, letterSpacing = (-1.7).sp)

    /** Headline sentence; one word of it is set in [headlineSerif]. */
    val headline = TextStyle(fontFamily = AppFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 30.sp, lineHeight = 36.sp, letterSpacing = (-0.45).sp)

    /** The italic word inside a [headline]: the word that changes when you change something. */
    val headlineSerif = SpanStyle(fontFamily = StorySerifFamily, fontStyle = FontStyle.Italic, fontWeight = FontWeight.Normal, fontSize = 34.sp, letterSpacing = 0.sp)

    /** The one cover line in the app: Welcome's headline over the illustration. */
    val cover = TextStyle(fontFamily = AppFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 38.sp, lineHeight = 44.sp, letterSpacing = (-0.8).sp)

    /** The italic word inside [cover], optically matched like [headlineSerif]. */
    val coverSerif = SpanStyle(fontFamily = StorySerifFamily, fontStyle = FontStyle.Italic, fontWeight = FontWeight.Normal, fontSize = 44.sp, letterSpacing = 0.sp)

    /** Phrase after a numeral ("listened this week"). Never for numbers or anything under 20sp. */
    val phrase = TextStyle(fontFamily = StorySerifFamily, fontStyle = FontStyle.Italic, fontWeight = FontWeight.Normal, fontSize = 22.sp, lineHeight = 28.sp)

    /** Left column of ledgers, ranks. */
    val ledgerValue = TextStyle(fontFamily = AppFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.2).sp, fontFeatureSettings = TNUM)
    val title = TextStyle(fontFamily = AppFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 24.sp, letterSpacing = (-0.1).sp)
    val bodyStrong = TextStyle(fontFamily = AppFontFamily, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 22.sp)
    val body = TextStyle(fontFamily = AppFontFamily, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp)
    val caption = TextStyle(fontFamily = AppFontFamily, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.06.sp)

    /** `01  ON ROTATION` section markers. */
    val section = TextStyle(fontFamily = AppFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, lineHeight = 16.sp, letterSpacing = 1.3.sp, fontFeatureSettings = TNUM)

    /** Tabular variants so columns of numbers line up. */
    val titleNum = title.copy(fontFeatureSettings = TNUM)
    val bodyStrongNum = bodyStrong.copy(fontFeatureSettings = TNUM)
    val captionNum = caption.copy(fontFeatureSettings = TNUM)

    // Night Studio names, kept so screens that are not rebuilt yet keep compiling.
    val display = TextStyle(fontFamily = AppFontFamily, fontWeight = FontWeight.Bold, fontSize = 56.sp, lineHeight = 60.sp, letterSpacing = (-1.1).sp, fontFeatureSettings = TNUM)
    val displayCompact = display.copy(fontSize = 44.sp, lineHeight = 48.sp, letterSpacing = (-0.8).sp)
    val bodyLarge = bodyStrong
    val bodyLargeNum = bodyStrongNum
    val overline = section
}

object TempoShapes {
    val xs = RoundedCornerShape(2.dp)
    val sm = RoundedCornerShape(8.dp)
    val md = RoundedCornerShape(16.dp)
    val lg = RoundedCornerShape(28.dp)
    val full = RoundedCornerShape(50)
}

object TempoSpace {
    val xxs = 4.dp
    val xs = 8.dp
    val sm = 12.dp
    val md = 16.dp
    val ml = 20.dp
    val lg = 24.dp
    val xl = 32.dp
    val section = 40.dp
    val xxl = 48.dp

    /** Fixed width of the value column in every ledger, so numbers line up down the page. */
    val ledgerColumn = 104.dp

    /** Max width of a reading column. */
    val contentMaxWidth = 600.dp

    /** Side margin of every screen. */
    @Composable
    fun screenMargin(): Dp = if (LocalConfiguration.current.screenWidthDp >= 400) 24.dp else 20.dp
}

/** Height of [me.avinas.tempo.ui.navigation.TempoBottomNavigation] without the system inset. */
val NavBarHeight = 64.dp

/**
 * Bottom padding for a scrolling screen under the tab bar: the bar, the system navigation
 * inset (48dp with 3-button nav, ~24dp with gestures) and breathing room. Using this instead
 * of a fixed number is what keeps the last item reachable on every device.
 */
@Composable
fun rememberContentBottomPadding(withNavBar: Boolean = true, extra: Dp = 24.dp): Dp {
    val density = LocalDensity.current
    val inset = with(density) { WindowInsets.navigationBars.getBottom(this).toDp() }
    return inset + (if (withNavBar) NavBarHeight else 0.dp) + extra
}

/** True when type is large or the screen narrow, so strips should wrap to two rows. */
@Composable
fun rememberIsCompactLayout(): Boolean {
    val config = LocalConfiguration.current
    return config.screenWidthDp < 380 || config.fontScale >= 1.15f
}

// ──────────────────────────────────────────────────────────────
// Surfaces
// ──────────────────────────────────────────────────────────────

/**
 * The one container (DESIGN.md §6.6): `surface1`, no border. Only for tappable media, a group of
 * controls or progress rows, or a transient message. Never nested.
 */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    shape: Shape = TempoShapes.md,
    color: Color = Tempo.colors.surface1,
    contentPadding: PaddingValues = PaddingValues(TempoSpace.md),
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .clip(shape)
            .background(color)
            .then(if (onClick != null) Modifier.clickable(onClickLabel = onClickLabel, role = Role.Button, onClick = onClick) else Modifier)
            .padding(contentPadding),
        content = content,
    )
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = Tempo.colors
    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = TempoType.title, color = c.textPrimary)
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(subtitle, style = TempoType.caption, color = c.textTertiary)
            }
        }
        trailing?.invoke()
        if (actionLabel != null && onAction != null) {
            GhostButton(text = actionLabel, onClick = onAction)
        }
    }
}

@Composable
fun Overline(text: String, modifier: Modifier = Modifier, color: Color = Tempo.colors.textTertiary) {
    Text(text.uppercase(), style = TempoType.overline, color = color, modifier = modifier, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

// ──────────────────────────────────────────────────────────────
// Numbers
// ──────────────────────────────────────────────────────────────

/**
 * Renders "368h 5m" with the numbers at [numberStyle] and the units at [unitSize],
 * so the value, not the unit, carries the weight.
 */
@Composable
fun DurationText(
    text: String,
    modifier: Modifier = Modifier,
    numberStyle: TextStyle = TempoType.display,
    unitSize: TextUnit = (numberStyle.fontSize.value * 0.42f).sp,
    color: Color = Tempo.colors.textPrimary,
    unitColor: Color = Tempo.colors.textSecondary,
) {
    val annotated = remember(text, unitSize, unitColor) {
        buildAnnotatedString {
            text.forEach { ch ->
                if (ch.isDigit() || ch == '.' || ch == ',') {
                    append(ch)
                } else {
                    withStyle(SpanStyle(fontSize = unitSize, color = unitColor, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp)) { append(ch) }
                }
            }
        }
    }
    Text(annotated, style = numberStyle, color = color, modifier = modifier, maxLines = 1)
}

@Composable
fun StatBlock(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    valueStyle: TextStyle = TempoType.titleNum,
    valueColor: Color = Tempo.colors.textPrimary,
    caption: String? = null,
    captionColor: Color = Tempo.colors.textTertiary,
) {
    val c = Tempo.colors
    Column(modifier = modifier.semantics(mergeDescendants = true) {}) {
        Text(value, style = valueStyle, color = valueColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(2.dp))
        Text(label, style = TempoType.caption, color = c.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (caption != null) {
            Text(caption, style = TempoType.caption, color = captionColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

data class StatItem(val value: String, val label: String, val caption: String? = null, val valueColor: Color? = null, val onClick: (() -> Unit)? = null)

/** 2–4 stats separated by hairlines, no box. Wraps to two rows on compact layouts. */
@Composable
fun StatStrip(items: List<StatItem>, modifier: Modifier = Modifier) {
    val c = Tempo.colors
    val compact = rememberIsCompactLayout()
    val rows = if (compact && items.size > 2) items.chunked(2) else listOf(items)
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(TempoSpace.md)) {
        rows.forEach { row ->
            Row(modifier = Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min)) {
                row.forEachIndexed { i, item ->
                    if (i > 0) {
                        Box(Modifier.padding(horizontal = TempoSpace.sm).width(1.dp).fillMaxHeight().background(c.hairline))
                    }
                    StatBlock(
                        value = item.value,
                        label = item.label,
                        caption = item.caption,
                        valueColor = item.valueColor ?: c.textPrimary,
                        modifier = Modifier
                            .weight(1f)
                            .then(if (item.onClick != null) Modifier.clip(TempoShapes.xs).clickable(onClick = item.onClick) else Modifier),
                    )
                }
            }
        }
    }
}

/** "↑ 12% vs last week". Hidden by the caller when there is nothing to compare. */
@Composable
fun DeltaLabel(percent: Double, comparison: String, modifier: Modifier = Modifier) {
    val c = Tempo.colors
    val up = percent >= 0
    val tint = if (up) c.positive else c.negative
    val pct = kotlin.math.abs(percent)
    val formatted = if (pct >= 100) "%.0f%%".format(pct) else "%.0f%%".format(pct)
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(if (up) Icons.Rounded.NorthEast else Icons.Rounded.SouthEast, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(formatted, style = TempoType.captionNum.copy(fontWeight = FontWeight.SemiBold), color = tint)
        Spacer(Modifier.width(6.dp))
        Text(comparison, style = TempoType.caption, color = c.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun TempoProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    height: Dp = 4.dp,
    color: Color = Tempo.colors.accent,
    trackColor: Color = Tempo.colors.surface3,
) {
    val animated by animateFloatAsState(progress.coerceIn(0f, 1f), tween(600, easing = FastOutSlowInEasing), label = "progress")
    Box(modifier = modifier.fillMaxWidth().height(height).clip(TempoShapes.full).background(trackColor)) {
        Box(Modifier.fillMaxWidth(animated).fillMaxHeight().clip(TempoShapes.full).background(color))
    }
}

// ──────────────────────────────────────────────────────────────
// Controls
// ──────────────────────────────────────────────────────────────

/** Underline tabs: Songs / Artists / Albums, Quests / Badges. */
@Composable
fun <T> TempoTabs(
    tabs: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: @Composable (T) -> String,
    modifier: Modifier = Modifier,
) {
    val c = Tempo.colors
    val haptic = LocalHapticFeedback.current
    Row(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TempoSpace.lg)) {
        tabs.forEach { tab ->
            val isSelected = tab == selected
            val color by animateColorAsState(if (isSelected) c.textPrimary else c.textTertiary, tween(160), label = "tabText")
            val underline by animateDpAsState(if (isSelected) 3.dp else 0.dp, tween(220), label = "tabUnderline")
            Column(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clip(TempoShapes.xs)
                    .semantics { this.selected = isSelected }
                    .clickable(role = Role.Tab) {
                        if (!isSelected) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelect(tab)
                        }
                    }
                    .padding(top = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(label(tab), style = TempoType.bodyLarge.copy(fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium), color = color)
                Spacer(Modifier.height(9.dp))
                Box(Modifier.height(3.dp).width(28.dp)) {
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(underline).clip(TempoShapes.full).background(c.accent))
                }
            }
        }
    }
}

@Composable
fun TempoChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    trailingIcon: ImageVector? = null,
) {
    val c = Tempo.colors
    val bg by animateColorAsState(if (selected) c.accentContainer else c.surface2, tween(160), label = "chipBg")
    val fg by animateColorAsState(if (selected) c.accent else c.textSecondary, tween(160), label = "chipFg")
    Row(
        modifier = modifier
            .heightIn(min = 36.dp)
            .clip(TempoShapes.full)
            .background(bg)
            .border(1.dp, if (selected) c.accent.copy(alpha = 0.28f) else c.hairline, TempoShapes.full)
            .semantics { this.selected = selected }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingIcon != null) {
            Icon(leadingIcon, null, tint = fg, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, style = TempoType.caption.copy(fontWeight = FontWeight.SemiBold, fontSize = 13.sp), color = fg, maxLines = 1)
        if (trailingIcon != null) {
            Spacer(Modifier.width(4.dp))
            Icon(trailingIcon, null, tint = fg, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true, loading: Boolean = false) {
    val c = Tempo.colors
    val live = enabled && !loading
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(TempoShapes.full)
            .background(if (enabled) c.accent else c.surface3)
            .clickable(enabled = live, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (loading) {
            androidx.compose.material3.CircularProgressIndicator(Modifier.size(18.dp), color = c.onAccent, strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
        } else if (icon != null) {
            Icon(icon, null, tint = if (enabled) c.onAccent else c.textTertiary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = TempoType.bodyLarge.copy(fontWeight = FontWeight.SemiBold), color = if (enabled) c.onAccent else c.textTertiary)
    }
}

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true) {
    val c = Tempo.colors
    val ink = if (enabled) c.textPrimary else c.textDisabled
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(TempoShapes.full)
            .background(c.surface2)
            .border(1.dp, c.hairline, TempoShapes.full)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = ink, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = TempoType.bodyLarge.copy(fontWeight = FontWeight.SemiBold), color = ink)
    }
}

/** The destructive twin of [PrimaryButton]: a tonal `negative` capsule, so it works on every base. */
@Composable
fun DangerButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val c = Tempo.colors
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(TempoShapes.full)
            .background(if (enabled) c.negative.copy(alpha = 0.16f) else c.surface3)
            .border(1.dp, if (enabled) c.negative.copy(alpha = 0.45f) else c.hairline, TempoShapes.full)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(text, style = TempoType.bodyLarge.copy(fontWeight = FontWeight.SemiBold), color = if (enabled) c.negative else c.textTertiary)
    }
}

@Composable
fun GhostButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = Tempo.colors.accent) {
    Box(
        modifier = modifier
            .heightIn(min = 40.dp)
            .clip(TempoShapes.full)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = TempoType.body.copy(fontWeight = FontWeight.SemiBold), color = color)
    }
}

/** 40dp round icon button on `surface2`; the touch target is 48dp. */
@Composable
fun TempoIconButton(icon: ImageVector, contentDescription: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = Tempo.colors.textPrimary) {
    val c = Tempo.colors
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(c.surface2).border(1.dp, c.hairline, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        }
    }
}

// ──────────────────────────────────────────────────────────────
// Rows, tiles, banners
// ──────────────────────────────────────────────────────────────

@Composable
fun TempoListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    showChevron: Boolean = false,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = TempoSpace.md, vertical = 10.dp),
) {
    val c = Tempo.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(TempoSpace.sm))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = TempoType.bodyLarge, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(subtitle, style = TempoType.body, color = c.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(TempoSpace.sm))
            trailing()
        }
        if (showChevron) {
            Spacer(Modifier.width(4.dp))
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = c.textTertiary, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
fun HairlineDivider(modifier: Modifier = Modifier, startIndent: Dp = 0.dp) {
    Box(modifier.padding(start = startIndent).fillMaxWidth().height(1.dp).background(Tempo.colors.hairline))
}

/** 36dp rounded well holding a 20dp icon, used by settings and quest rows. */
@Composable
fun IconWell(icon: ImageVector, modifier: Modifier = Modifier, tint: Color = Tempo.colors.textSecondary, size: Dp = 36.dp) {
    Box(modifier.size(size).clip(TempoShapes.sm).background(Tempo.colors.surface3), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(size * 0.55f))
    }
}

/** Artwork with a consistent shape and a quiet fallback. Artists are circles. */
@Composable
fun Artwork(
    url: String?,
    size: Dp,
    modifier: Modifier = Modifier,
    circle: Boolean = false,
    fallbackText: String? = null,
) {
    val c = Tempo.colors
    val shape = if (circle) CircleShape else if (size <= 56.dp) TempoShapes.sm else TempoShapes.md
    Box(modifier.size(size).clip(shape).background(c.surface3), contentAlignment = Alignment.Center) {
        val fallback: @Composable () -> Unit = {
            Text(
                (fallbackText ?: "").trim().take(1).uppercase(),
                style = TempoType.title.copy(fontSize = (size.value * 0.38f).sp),
                color = c.textTertiary,
            )
        }
        if (url.isNullOrBlank()) fallback() else {
            CachedAsyncImage(
                imageUrl = url,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                targetSizeDp = size.value.toInt(),
                error = fallback,
                placeholder = { Box(Modifier.fillMaxSize().background(c.surface3)) },
            )
        }
    }
}

/** Square tile filled with artwork; text sits on a bottom scrim. */
@Composable
fun ArtTile(
    imageUrl: String?,
    overline: String,
    title: String,
    caption: String?,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    circleArt: Boolean = false,
) {
    val c = Tempo.colors
    Box(
        modifier = modifier
            .clip(TempoShapes.lg)
            .background(c.surface2)
            .border(1.dp, c.hairline, TempoShapes.lg)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier),
    ) {
        if (!imageUrl.isNullOrBlank()) {
            CachedAsyncImage(imageUrl = imageUrl, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop, targetSizeDp = 220)
        } else {
            Box(
                Modifier.fillMaxSize().background(Brush.radialGradient(listOf(c.accentGlow, Color.Transparent))),
                contentAlignment = Alignment.Center,
            ) {
                Text(title.trim().take(1).uppercase(), style = TempoType.headline.copy(fontSize = 44.sp), color = c.textTertiary)
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to c.bg.copy(alpha = 0.92f))),
        )
        Column(Modifier.align(Alignment.BottomStart).padding(14.dp)) {
            Overline(overline, color = c.accent)
            Spacer(Modifier.height(4.dp))
            Text(title, style = TempoType.bodyLarge.copy(fontWeight = FontWeight.SemiBold), color = c.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (caption != null) {
                Text(caption, style = TempoType.caption, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

enum class BannerTone { Neutral, Warning, Negative, Accent }

@Composable
fun Banner(
    text: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    tone: BannerTone = BannerTone.Neutral,
    title: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
) {
    val c = Tempo.colors
    val tint = when (tone) {
        BannerTone.Neutral -> c.textSecondary
        BannerTone.Warning -> c.warning
        BannerTone.Negative -> c.negative
        BannerTone.Accent -> c.accent
    }
    Panel(modifier = modifier.fillMaxWidth(), shape = TempoShapes.md, contentPadding = PaddingValues(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 6.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Icon(icon, null, tint = tint, modifier = Modifier.padding(top = 2.dp).size(20.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                if (title != null) Text(title, style = TempoType.body.copy(fontWeight = FontWeight.SemiBold), color = c.textPrimary)
                Text(text, style = TempoType.body, color = c.textSecondary)
                if (actionLabel != null && onAction != null) {
                    // Under the text, so long copy or large type never squeezes the message.
                    GhostButton(
                        actionLabel,
                        onAction,
                        color = tint.takeIf { tone != BannerTone.Neutral } ?: c.accent,
                        modifier = Modifier.offset(x = (-10).dp),
                    )
                }
            }
            if (onDismiss != null) {
                Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onDismiss).semantics { contentDescription = "Dismiss" }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Close, null, tint = c.textTertiary, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

/** Shared empty / error layout: icon, title, body, one action. */
@Composable
fun MessageState(
    icon: ImageVector,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    iconTint: Color = Tempo.colors.textTertiary,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
) {
    val c = Tempo.colors
    Column(modifier.fillMaxWidth().padding(horizontal = TempoSpace.lg, vertical = TempoSpace.xl), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(64.dp).clip(CircleShape).background(c.surface2), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = iconTint, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.height(TempoSpace.md))
        Text(title, style = TempoType.title, color = c.textPrimary, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(body, style = TempoType.body, color = c.textSecondary, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 320.dp))
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(TempoSpace.lg))
            PrimaryButton(actionLabel, onAction)
        }
        if (secondaryLabel != null && onSecondary != null) {
            Spacer(Modifier.height(4.dp))
            GhostButton(secondaryLabel, onSecondary)
        }
    }
}

/** Skeleton block: `surface2`, no shimmer flash. */
@Composable
fun SkeletonBox(modifier: Modifier = Modifier, shape: Shape = TempoShapes.sm) {
    Box(modifier.clip(shape).background(Tempo.colors.surface2))
}

/** Top bar: large title on the left, up to two actions on the right. */
@Composable
fun TempoTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    navigation: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val c = Tempo.colors
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 64.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (navigation != null) {
            navigation()
            Spacer(Modifier.width(4.dp))
        }
        Column(Modifier.weight(1f)) {
            if (subtitle != null) Text(subtitle, style = TempoType.caption, color = c.textTertiary, maxLines = 1)
            Text(title, style = TempoType.headline, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(verticalAlignment = Alignment.CenterVertically, content = actions)
    }
}
