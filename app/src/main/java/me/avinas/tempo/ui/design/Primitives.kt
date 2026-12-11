package me.avinas.tempo.ui.design

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.avinas.tempo.ui.components.CachedAsyncImage
import me.avinas.tempo.ui.theme.Tempo
import me.avinas.tempo.ui.theme.rememberReducedMotion

// Core pieces the screens compose: headlines, tabs, the lead number, rows and media tiles.

// ──────────────────────────────────────────────────────────────
// Headlines and tabs
// ──────────────────────────────────────────────────────────────

/**
 * Builds a headline where [serifPart] (the word that changes with the period or view) is set in
 * Instrument Serif italic. Falls back to plain text when the word isn't found, so a translation
 * that reorders or inflects the word still renders.
 */
fun serifHeadline(full: String, serifPart: String?, serifStyle: SpanStyle = TempoType.headlineSerif): AnnotatedString = buildAnnotatedString {
    val index = if (serifPart.isNullOrBlank()) -1 else full.indexOf(serifPart)
    if (index < 0) {
        append(full)
        return@buildAnnotatedString
    }
    append(full.substring(0, index))
    withStyle(serifStyle) { append(serifPart!!) }
    append(full.substring(index + serifPart!!.length))
}

/** Screen opener: optional kicker line, a headline sentence, up to two trailing actions. */
@Composable
fun Masthead(
    headline: AnnotatedString,
    modifier: Modifier = Modifier,
    kicker: String? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val c = Tempo.colors
    Row(modifier = modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            if (kicker != null) {
                Text(kicker.uppercase(), style = TempoType.section, color = c.textTertiary, maxLines = 1)
                Spacer(Modifier.height(6.dp))
            }
            Text(headline, style = TempoType.headline, color = c.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
        }
        Row(verticalAlignment = Alignment.CenterVertically, content = trailing)
    }
}

/** Plain icon action for a masthead: 48dp target, no well. */
@Composable
fun MastheadAction(icon: ImageVector, contentDescription: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = Tempo.colors.textSecondary, modifier = Modifier.size(22.dp))
    }
}

/** Text tabs with a sliding accent underline: for switching between views of a screen (Charts · Patterns). */
@Composable
fun <T> TextTabs(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    spacing: Dp = 24.dp,
) {
    val c = Tempo.colors
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val bounds = remember { mutableStateMapOf<Int, Pair<Dp, Dp>>() }
    val selectedIndex = options.indexOf(selected).coerceAtLeast(0)
    val target = bounds[selectedIndex]
    val spec = spring<Dp>(dampingRatio = 0.85f, stiffness = 500f)
    val indicatorX by animateDpAsState(target?.first ?: 0.dp, spec, label = "tabX")
    val indicatorW by animateDpAsState(target?.second ?: 0.dp, spec, label = "tabW")

    Box(modifier.fillMaxWidth().height(48.dp)) {
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(spacing), verticalAlignment = Alignment.CenterVertically) {
            options.forEachIndexed { index, option ->
                val isSelected = index == selectedIndex
                val color by animateColorAsState(if (isSelected) c.textPrimary else c.textTertiary, tween(160), label = "tabColor")
                Box(
                    Modifier
                        .heightIn(min = 48.dp)
                        .onPlaced { coords ->
                            val x = with(density) { coords.parentLayoutCoordinates?.localPositionOf(coords, Offset.Zero)?.x?.toDp() ?: 0.dp }
                            bounds[index] = x to with(density) { coords.size.width.toDp() }
                        }
                        .clickable(interactionSource = null, indication = null, role = Role.Tab) {
                            if (!isSelected) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelect(option)
                            }
                        }
                        .semantics { this.selected = isSelected },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label(option), style = TempoType.bodyStrong.copy(fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium), color = color, maxLines = 1)
                }
            }
        }
        if (target != null) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .offset { IntOffset(indicatorX.roundToPx(), 0) }
                    .padding(bottom = 6.dp)
                    .width(indicatorW)
                    .height(2.dp)
                    .clip(TempoShapes.xs)
                    .background(c.accent),
            )
        }
    }
}

/** "Charts →": secondary text with an arrow, 48dp tall target. */
@Composable
fun TextLink(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = Tempo.colors.textSecondary) {
    Row(
        modifier.heightIn(min = 48.dp).clip(TempoShapes.sm).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = TempoType.caption.copy(fontWeight = FontWeight.SemiBold, fontSize = 13.sp), color = color, maxLines = 1)
        Spacer(Modifier.width(4.dp))
        Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = color, modifier = Modifier.size(14.dp))
    }
}

// ──────────────────────────────────────────────────────────────
// Numbers
// ──────────────────────────────────────────────────────────────

/** One point of a chart. [label] is drawn under the axis when not null. */
@Immutable
data class BarDatum(
    val value: Float,
    val label: String?,
    val description: String,
    val isCurrent: Boolean = false,
    val isFuture: Boolean = false,
)

/**
 * The lead number: digits at [TempoType.numeral], units ("h", "PM") at a third of that, then an
 * italic phrase and an optional trailing element. Digits roll when the value changes.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Numeral(
    value: String,
    modifier: Modifier = Modifier,
    phrase: String? = null,
    compact: Boolean = rememberIsCompactLayout(),
    accessibilityText: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = Tempo.colors
    val style = if (compact) TempoType.numeralCompact else TempoType.numeral
    val unitStyle = TempoType.title.copy(fontSize = (style.fontSize.value / 3f).sp, fontWeight = FontWeight.Medium)
    Column(modifier.semantics(mergeDescendants = true) { if (accessibilityText != null) contentDescription = accessibilityText }) {
        RollingValue(value, style, unitStyle, c.textPrimary, c.textSecondary)
        if (phrase != null || trailing != null) {
            Spacer(Modifier.height(4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                if (phrase != null) Text(phrase, style = TempoType.phrase, color = c.textSecondary)
                trailing?.invoke()
            }
        }
    }
}

@Composable
private fun RollingValue(value: String, numberStyle: TextStyle, unitStyle: TextStyle, color: Color, unitColor: Color) {
    val reduced = rememberReducedMotion()
    // Runs of digits roll per character; runs of letters ("h", "PM") are set small as one unit.
    val runs = remember(value) { splitRuns(value) }
    Row(verticalAlignment = Alignment.Bottom) {
        var index = 0
        runs.forEach { (text, isUnit) ->
            if (isUnit) {
                Text(text.trim(), style = unitStyle, color = unitColor, modifier = Modifier.padding(start = 3.dp, bottom = (numberStyle.fontSize.value * 0.12f).dp, end = 6.dp))
                index += text.length
            } else {
                text.forEach { ch ->
                    val i = index++
                    if (ch == ' ') {
                        Spacer(Modifier.width(2.dp))
                    } else {
                        key(i) {
                            AnimatedContent(
                                targetState = ch,
                                transitionSpec = {
                                    if (reduced) {
                                        fadeIn(tween(150)) togetherWith fadeOut(tween(150))
                                    } else {
                                        val up = targetState > initialState
                                        (slideInVertically(tween(320, easing = FastOutSlowInEasing)) { if (up) it else -it } + fadeIn(tween(220))) togetherWith
                                            (slideOutVertically(tween(320, easing = FastOutSlowInEasing)) { if (up) -it else it } + fadeOut(tween(180)))
                                    }
                                },
                                label = "digit",
                            ) { digit -> Text(digit.toString(), style = numberStyle, color = color) }
                        }
                    }
                }
            }
        }
    }
}

private fun isNumeralChar(ch: Char) = ch.isDigit() || ch == '.' || ch == ',' || ch == '/' || ch == ':'

/** "16h 42m" → [("16",false),("h ",true),("42",false),("m",true)]. Spaces join the preceding run. */
internal fun splitRuns(value: String): List<Pair<String, Boolean>> {
    val runs = mutableListOf<Pair<String, Boolean>>()
    val sb = StringBuilder()
    var unit: Boolean? = null
    value.forEach { ch ->
        val isUnit = if (ch == ' ') unit ?: false else !isNumeralChar(ch)
        if (unit != null && isUnit != unit) {
            runs += sb.toString() to unit!!
            sb.clear()
        }
        unit = isUnit
        sb.append(ch)
    }
    if (sb.isNotEmpty()) runs += sb.toString() to (unit ?: false)
    return runs
}

/** "↑ 12% vs last week". The caller hides it when there is no previous period or it rounds to 0. */
@Composable
fun Delta(percent: Double, comparison: String, modifier: Modifier = Modifier) = DeltaLabel(percent, comparison, modifier)

/** Label · 4dp meter · value. [emphasised] rows fill with the accent, others with accentMuted. */
@Composable
fun MeterRow(label: String, fraction: Float, value: String, modifier: Modifier = Modifier, emphasised: Boolean = false) {
    val c = Tempo.colors
    Row(modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = TempoType.body, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(TempoSpace.ledgerColumn).padding(end = 12.dp))
        Box(Modifier.weight(1f).height(6.dp).clip(CircleShape).background(c.surface3)) {
            Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(6.dp).clip(CircleShape).background(if (emphasised) c.accent else c.accentMuted))
        }
        Text(value, style = TempoType.bodyStrongNum, color = c.textPrimary, maxLines = 1, modifier = Modifier.widthIn(min = 56.dp).padding(start = 12.dp))
    }
}

/** Two-part bar with a caption, e.g. 38% new · 62% repeat. */
@Composable
fun SplitBar(fraction: Float, caption: String, modifier: Modifier = Modifier) {
    val c = Tempo.colors
    val f = fraction.coerceIn(0f, 1f)
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(8.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            if (f > 0f) Box(Modifier.weight(f).fillMaxSize().clip(CircleShape).background(c.accent))
            if (f < 1f) Box(Modifier.weight(1f - f).fillMaxSize().clip(CircleShape).background(c.surface3))
        }
        Spacer(Modifier.height(8.dp))
        Text(caption, style = TempoType.captionNum, color = c.textTertiary)
    }
}

/** Progress line: 2dp in rows, 4–6dp for levels. */
@Composable
fun ProgressLine(progress: Float, modifier: Modifier = Modifier, thickness: Dp = 2.dp, color: Color = Tempo.colors.accent) {
    val c = Tempo.colors
    Box(modifier.fillMaxWidth().height(thickness).clip(CircleShape).background(c.surface3)) {
        Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(thickness).clip(CircleShape).background(color))
    }
}

// ──────────────────────────────────────────────────────────────
// Media
// ──────────────────────────────────────────────────────────────

@Immutable
data class RailItem(
    val key: Any,
    val title: String,
    val subtitle: String?,
    val imageUrl: String?,
    val onClick: () -> Unit,
    val circle: Boolean = false,
)

/** Top-N covers with an oversized rank numeral the cover overlaps. */
@Composable
fun RankRail(items: List<RailItem>, modifier: Modifier = Modifier, contentPadding: PaddingValues = PaddingValues(), coverSize: Dp = 112.dp) {
    val c = Tempo.colors
    LazyRow(modifier.fillMaxWidth(), contentPadding = contentPadding, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        itemsIndexed(items, key = { _, it -> it.key }) { index, item ->
            Column(Modifier.width(coverSize + 36.dp).clip(TempoShapes.md).clickable(role = Role.Button, onClick = item.onClick).padding(bottom = 4.dp)) {
                Box(Modifier.height(coverSize).fillMaxWidth()) {
                    Text(
                        "${index + 1}",
                        style = TempoType.numeral.copy(fontSize = 64.sp, lineHeight = 64.sp, fontWeight = FontWeight.SemiBold),
                        color = if (index == 0) c.textPrimary else c.textTertiary,
                        modifier = Modifier.align(Alignment.BottomStart).offset(x = (-2).dp, y = 12.dp),
                    )
                    Artwork(item.imageUrl, coverSize, modifier = Modifier.align(Alignment.CenterEnd), circle = item.circle, fallbackText = item.title)
                }
                Spacer(Modifier.height(8.dp))
                Column(Modifier.padding(start = 36.dp)) {
                    Text(item.title, style = TempoType.body.copy(fontWeight = FontWeight.Medium), color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (item.subtitle != null) Text(item.subtitle, style = TempoType.caption, color = c.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/**
 * Ranked row: rank, art, title/subtitle, value. Lives inside a grouped card. Also the row of the
 * History log (no rank, the time of day as the value); [dimmed] quietens a row that carries less
 * weight (a skipped play) without colouring it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChartRow(
    title: String,
    modifier: Modifier = Modifier,
    rank: Int? = null,
    subtitle: String? = null,
    value: String? = null,
    valueCaption: String? = null,
    imageUrl: String? = null,
    circle: Boolean = false,
    showArt: Boolean = true,
    onClick: (() -> Unit)? = null,
    horizontalPadding: Dp = 0.dp,
    onLongClick: (() -> Unit)? = null,
    dimmed: Boolean = false,
    /** Non-null puts the row in multi-select: a tick replaces the rank. */
    selected: Boolean? = null,
) {
    val c = Tempo.colors
    val tap = when {
        onClick == null -> Modifier
        onLongClick == null -> Modifier.clickable(role = Role.Button, onClick = onClick)
        else -> Modifier.combinedClickable(role = Role.Button, onLongClick = onLongClick, onClick = onClick)
    }
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .then(tap)
            .padding(horizontal = horizontalPadding, vertical = 10.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected != null) {
            Box(Modifier.width(36.dp)) { SelectionTick(selected) }
        } else if (rank != null) {
            Text("$rank", style = TempoType.ledgerValue.copy(fontSize = 18.sp), color = if (rank <= 3) c.textPrimary else c.textTertiary, modifier = Modifier.width(36.dp), maxLines = 1)
        }
        if (showArt) {
            Artwork(imageUrl, 48.dp, circle = circle, fallbackText = title, modifier = if (dimmed) Modifier.graphicsLayer { alpha = 0.6f } else Modifier)
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = TempoType.bodyStrong, color = if (dimmed) c.textSecondary else c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = TempoType.body, color = if (dimmed) c.textTertiary else c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (value != null) {
            Spacer(Modifier.width(12.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(value, style = TempoType.bodyStrongNum, color = if (dimmed) c.textSecondary else c.textPrimary, maxLines = 1, softWrap = false)
                if (valueCaption != null) Text(valueCaption, style = TempoType.captionNum, color = c.textTertiary, maxLines = 1, softWrap = false)
            }
        }
    }
}

/**
 * Behind a media card: the real cover, loaded at the card's own size (never a small image
 * stretched, which is what made it look pixelated) and blurred at that size: on the GPU from
 * Android 12, in software before. A small saturation lift keeps it from turning muddy and a scrim
 * darkens only where the text sits. Without art, a quiet accent tint.
 */
@Composable
fun ArtWash(imageUrl: String?, modifier: Modifier = Modifier, drift: Boolean = false) {
    val c = Tempo.colors
    val reduced = rememberReducedMotion()
    val scale = if (drift && !reduced) {
        rememberInfiniteTransition(label = "wash").animateFloat(1f, 1.05f, infiniteRepeatable(tween(24_000, easing = LinearEasing), RepeatMode.Reverse), label = "washScale").value
    } else {
        1f
    }
    val saturate = remember {
        androidx.compose.ui.graphics.ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix().apply { setToSaturation(1.2f) })
    }
    val gpuBlur = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxSize()) {
        if (!imageUrl.isNullOrBlank()) {
            val sizeDp = maxOf(maxWidth.value, maxHeight.value).toInt().coerceIn(160, 520)
            CachedAsyncImage(
                imageUrl = imageUrl,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (gpuBlur) Modifier.blur(30.dp, androidx.compose.ui.draw.BlurredEdgeTreatment.Rectangle) else Modifier)
                    .graphicsLayer { scaleX = scale; scaleY = scale; alpha = 0.72f },
                contentScale = ContentScale.Crop,
                targetSizeDp = sizeDp,
                blurRadius = if (gpuBlur) null else 30.dp,
                colorFilter = saturate,
            )
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(c.bg.copy(alpha = 0.30f), c.bg.copy(alpha = 0.64f)))))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, c.bg.copy(alpha = 0.25f)))))
        } else {
            Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(c.accent.copy(alpha = 0.10f), Color.Transparent))))
        }
    }
}

private val cardEdge = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.07f), Color.White.copy(alpha = 0.015f)))

/** A media card: art wash behind large art, an overline, title, subtitle and a value. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LeadTile(
    rankLabel: String,
    title: String,
    subtitle: String?,
    value: String,
    valueCaption: String?,
    imageUrl: String?,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    circle: Boolean = false,
    artSize: Dp = 112.dp,
    onLongClick: (() -> Unit)? = null,
    /** Non-null puts the tile in multi-select: a tick sits in the top corner. */
    selected: Boolean? = null,
) {
    val c = Tempo.colors
    val tap = when {
        onClick == null -> Modifier
        onLongClick == null -> Modifier.clickable(role = Role.Button, onClick = onClick)
        else -> Modifier.combinedClickable(role = Role.Button, onLongClick = onLongClick, onClick = onClick)
    }
    Box(
        modifier
            .fillMaxWidth()
            .clip(CardShapes.card)
            .background(c.surface1)
            .border(1.dp, cardEdge, CardShapes.card)
            .then(tap)
            .semantics(mergeDescendants = true) {},
    ) {
        ArtWash(imageUrl, Modifier.matchParentSize())
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Artwork(imageUrl, artSize, circle = circle, fallbackText = title)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(rankLabel.uppercase(), style = TempoType.section, color = c.textTertiary, maxLines = 1)
                Spacer(Modifier.height(6.dp))
                Text(title, style = TempoType.title, color = c.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) Text(subtitle, style = TempoType.body, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(value, style = TempoType.ledgerValue, color = c.textPrimary, maxLines = 1)
                    if (valueCaption != null) {
                        Spacer(Modifier.width(8.dp))
                        Text(valueCaption, style = TempoType.captionNum, color = c.textTertiary, maxLines = 1, modifier = Modifier.padding(bottom = 4.dp))
                    }
                }
            }
        }
        if (selected != null) SelectionTick(selected, Modifier.align(Alignment.TopEnd).padding(12.dp))
    }
}

/** Full-width Spotlight entry: drifting art wash, a story ring around the art, an arrow button. */
@Composable
fun SpotlightTile(
    title: String,
    subtitle: String,
    imageUrl: String?,
    storyAvailable: Boolean,
    storyViewed: Boolean,
    onClick: () -> Unit,
    onRingClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Tempo.colors
    Box(
        modifier
            .fillMaxWidth()
            .clip(CardShapes.card)
            .background(c.surface1)
            .border(1.dp, cardEdge, CardShapes.card)
            .clickable(role = Role.Button, onClickLabel = title, onClick = onClick),
    ) {
        ArtWash(imageUrl, Modifier.matchParentSize(), drift = true)
        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            val ring = if (storyAvailable && !storyViewed) c.accent else c.hairlineStrong
            Box(
                Modifier.size(56.dp).clip(CircleShape).border(2.dp, ring, CircleShape).clickable(enabled = storyAvailable, role = Role.Button, onClick = onRingClick).padding(5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Artwork(imageUrl, 46.dp, circle = true, fallbackText = "♪")
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = TempoType.bodyStrong.copy(fontWeight = FontWeight.SemiBold), color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = TempoType.body, color = c.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.size(40.dp).clip(CircleShape).background(c.textPrimary), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = c.bg, modifier = Modifier.size(20.dp))
            }
        }
    }
}
