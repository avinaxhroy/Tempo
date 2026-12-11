package me.avinas.tempo.ui.design

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.avinas.tempo.ui.theme.Tempo
import me.avinas.tempo.ui.theme.rememberReducedMotion
import kotlin.math.max
import kotlin.math.min

// ──────────────────────────────────────────────────────────────
// Card family (DESIGN.md §6.6). Each tier has one job; none is a plain box.
// ──────────────────────────────────────────────────────────────

object CardShapes {
    val hero = RoundedCornerShape(28.dp)
    val card = RoundedCornerShape(22.dp)
    val tile = RoundedCornerShape(18.dp)
}

/** A 1dp edge that is lit at the top and fades out: reads as depth on a dark page, not as an outline. */
private fun litEdge(top: Float, bottom: Float) = Brush.verticalGradient(listOf(Color.White.copy(alpha = top), Color.White.copy(alpha = bottom)))

/**
 * The lead of a screen: a raised gradient surface with a soft accent glow in one corner.
 * One per screen at most.
 */
@Composable
fun HeroCard(
    modifier: Modifier = Modifier,
    glow: Color = Tempo.colors.accent,
    contentPadding: PaddingValues = PaddingValues(20.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Tempo.colors
    Column(
        modifier
            .fillMaxWidth()
            .clip(CardShapes.hero)
            .background(Brush.verticalGradient(listOf(c.surface2, c.surface1)))
            .drawBehind {
                drawRect(
                    Brush.radialGradient(
                        listOf(glow.copy(alpha = 0.16f), Color.Transparent),
                        center = Offset(size.width * 0.92f, 0f),
                        radius = size.width * 0.75f,
                    ),
                )
            }
            .border(1.dp, litEdge(0.10f, 0.02f), CardShapes.hero)
            .padding(contentPadding),
        content = content,
    )
}

/** The standard card: `surface1`, a lit top edge, 22dp corners. Optional tap target. */
@Composable
fun TempoCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    shape: Shape = CardShapes.card,
    contentPadding: PaddingValues = PaddingValues(18.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Tempo.colors
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.surface1)
            .border(1.dp, litEdge(0.07f, 0.015f), shape)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(contentPadding),
        content = content,
    )
}

/** Small number card for grids of 2–4 stats. */
@Composable
fun StatTile(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    valueColor: Color = Tempo.colors.textPrimary,
) {
    val c = Tempo.colors
    Column(
        modifier
            .clip(CardShapes.tile)
            .background(c.surface1)
            .border(1.dp, litEdge(0.07f, 0.015f), CardShapes.tile)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .semantics(mergeDescendants = true) {},
    ) {
        if (icon != null) {
            Icon(icon, null, tint = c.textTertiary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.height(10.dp))
        }
        Text(value, style = TempoType.ledgerValue, color = valueColor, maxLines = 1)
        Spacer(Modifier.height(2.dp))
        Text(label, style = TempoType.caption, color = c.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Value over label, no box: used for a strip inside a [HeroCard]. */
@Composable
fun StatColumn(value: String, label: String, modifier: Modifier = Modifier, caption: String? = null) {
    val c = Tempo.colors
    Column(modifier.semantics(mergeDescendants = true) {}) {
        Text(value, style = TempoType.ledgerValue.copy(fontSize = 20.sp, lineHeight = 26.sp), color = c.textPrimary, maxLines = 1)
        Text(label, style = TempoType.caption, color = c.textTertiary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (caption != null) Text(caption, style = TempoType.caption, color = c.textTertiary.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Section title + optional caption + a text link on the right. No rules. */
@Composable
fun SectionTitle(
    title: String,
    modifier: Modifier = Modifier,
    caption: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val c = Tempo.colors
    Row(modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = TempoType.title, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
            if (caption != null) Text(caption, style = TempoType.caption, color = c.textTertiary, maxLines = 1)
        }
        if (actionLabel != null && onAction != null) TextLink(actionLabel, onAction)
    }
}

/** Round icon chip used at the top of insight cards. */
@Composable
fun IconChip(icon: ImageVector, modifier: Modifier = Modifier, tint: Color = Tempo.colors.textSecondary) {
    Box(modifier.size(36.dp).clip(CircleShape).background(Tempo.colors.surface3), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
    }
}

/** An insight in a fixed-size card for a horizontal carousel: chip, sentence, optional visual. */
@Composable
fun NoteCard(
    icon: ImageVector,
    text: String,
    modifier: Modifier = Modifier,
    visual: (@Composable () -> Unit)? = null,
) {
    TempoCard(modifier.width(248.dp).height(176.dp), contentPadding = PaddingValues(16.dp)) {
        IconChip(icon)
        Spacer(Modifier.height(12.dp))
        Text(
            text,
            style = TempoType.body.copy(fontSize = 15.sp, lineHeight = 21.sp),
            color = Tempo.colors.textPrimary,
            maxLines = if (visual != null) 3 else 5,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (visual != null) {
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth().height(28.dp)) { visual() }
        }
    }
}

// ──────────────────────────────────────────────────────────────
// Toggles
// ──────────────────────────────────────────────────────────────

/**
 * Segmented toggle with a sliding thumb, for switching what a section shows
 * (Songs · Artists · Albums, Quests · Trophies).
 */
@Composable
fun <T> SegmentedToggle(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Tempo.colors
    SegmentedTrack(
        options = options,
        selected = selected,
        label = label,
        onSelect = onSelect,
        modifier = modifier.height(44.dp),
        trackColor = c.surface1,
        trackBorder = litEdge(0.06f, 0.02f),
        thumbColor = c.surface3,
        selectedText = c.textPrimary,
        unselectedText = c.textTertiary,
    )
}

/**
 * The floating period filter: a glass capsule above the tab bar with an accent thumb.
 * Pair with [FloatingPillHeight] in the screen's bottom padding so the last item stays visible.
 */
@Composable
fun <T> FloatingPeriodPill(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Tempo.colors
    SegmentedTrack(
        options = options,
        selected = selected,
        label = label,
        onSelect = onSelect,
        modifier = modifier
            .widthIn(max = 360.dp)
            .fillMaxWidth()
            .height(FloatingPillHeight)
            .shadow(18.dp, CircleShape, ambientColor = Color.Black, spotColor = Color.Black),
        trackColor = c.surface2.copy(alpha = 0.96f),
        trackBorder = litEdge(0.14f, 0.04f),
        thumbColor = c.accent,
        selectedText = c.onAccent,
        unselectedText = c.textSecondary,
    )
}

val FloatingPillHeight = 50.dp

/** Space a scrolling screen reserves under its content for the floating pill. */
val FloatingPillClearance = FloatingPillHeight + 20.dp

@Composable
private fun <T> SegmentedTrack(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier,
    trackColor: Color,
    trackBorder: Brush,
    thumbColor: Color,
    selectedText: Color,
    unselectedText: Color,
) {
    val haptics = LocalHapticFeedback.current
    val index = options.indexOf(selected).coerceAtLeast(0)
    BoxWithConstraints(
        modifier
            .clip(CircleShape)
            .background(trackColor)
            .border(1.dp, trackBorder, CircleShape)
            .padding(4.dp),
    ) {
        val segment = maxWidth / options.size.coerceAtLeast(1)
        val x by animateDpAsState(segment * index, spring(dampingRatio = 0.82f, stiffness = 520f), label = "thumb")
        Box(
            Modifier
                .offset { IntOffset(x.roundToPx(), 0) }
                .width(segment)
                .fillMaxHeight()
                .clip(CircleShape)
                .background(thumbColor),
        )
        Row(Modifier.fillMaxSize()) {
            options.forEachIndexed { i, option ->
                val isSelected = i == index
                val color by animateColorAsState(if (isSelected) selectedText else unselectedText, tween(160), label = "segText")
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .clickable(interactionSource = null, indication = null, role = Role.Tab) {
                            if (!isSelected) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelect(option)
                            }
                        }
                        .semantics { this.selected = isSelected },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label(option),
                        style = TempoType.body.copy(fontWeight = FontWeight.SemiBold),
                        color = color,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

// ──────────────────────────────────────────────────────────────
// Charts
// ──────────────────────────────────────────────────────────────

/**
 * Smooth area chart: an accent line with a soft gradient beneath, ending at the current point,
 * which carries a halo. Future buckets keep their place on the x axis but draw nothing, so a
 * Wednesday line stops halfway across the week. Drag to scrub; [onScrub] reports the index.
 */
@Composable
fun AreaChart(
    points: List<BarDatum>,
    summary: String,
    modifier: Modifier = Modifier,
    height: Dp = 150.dp,
    showLabels: Boolean = true,
    interactive: Boolean = true,
    lineWidth: Dp = 2.5.dp,
    onScrub: (Int?) -> Unit = {},
) {
    val c = Tempo.colors
    val reduced = rememberReducedMotion()
    val measurer = rememberTextMeasurer()
    val labelStyle = TempoType.caption.copy(color = c.textTertiary)
    val haptics = LocalHapticFeedback.current
    var scrub by remember { mutableStateOf<Int?>(null) }
    val reveal = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(points.map { it.value }) {
        if (reduced) reveal.snapTo(1f) else {
            reveal.snapTo(0f)
            reveal.animateTo(1f, tween(700, easing = FastOutSlowInEasing))
        }
    }
    val n = points.size
    val labelH = if (showLabels) 22.dp else 0.dp

    Canvas(
        modifier
            .fillMaxWidth()
            .height(height + labelH)
            .semantics { contentDescription = summary }
            .then(
                if (!interactive || n < 2) Modifier else Modifier.pointerInput(n) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val last = points.indexOfLast { !it.isFuture }.coerceAtLeast(0)
                        fun idx(x: Float) = ((x / size.width) * (n - 1) + 0.5f).toInt().coerceIn(0, last)
                        var cur = idx(down.position.x)
                        scrub = cur; onScrub(cur)
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull() ?: break
                            if (!change.pressed) break
                            val i = idx(change.position.x)
                            if (i != cur) {
                                cur = i; scrub = i; onScrub(i)
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            change.consume()
                        }
                        scrub = null; onScrub(null)
                    }
                },
            ),
    ) {
        if (n == 0) return@Canvas
        val chartH = height.toPx()
        val top = 10.dp.toPx()
        val usable = chartH - top - 2.dp.toPx()
        val maxV = points.maxOf { it.value }.takeIf { it > 0f } ?: 1f
        fun x(i: Int) = if (n == 1) size.width / 2f else i * size.width / (n - 1)
        fun y(v: Float) = top + usable * (1f - (v / maxV).coerceIn(0f, 1f))

        // Baseline.
        drawLine(
            c.textTertiary.copy(alpha = 0.25f),
            Offset(0f, chartH - 1.dp.toPx()),
            Offset(size.width, chartH - 1.dp.toPx()),
            strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 5.dp.toPx())),
        )

        val drawn = points.withIndex().filter { !it.value.isFuture }
        if (drawn.isNotEmpty()) {
            val line = monotonePath(drawn.map { (i, p) -> Offset(x(i), y(p.value)) })
            val fill = Path().apply {
                addPath(line)
                lineTo(x(drawn.last().index), chartH)
                lineTo(x(drawn.first().index), chartH)
                close()
            }
            clipRect(right = size.width * reveal.value) {
                drawPath(fill, Brush.verticalGradient(listOf(c.accent.copy(alpha = 0.30f), c.accent.copy(alpha = 0.0f)), startY = top, endY = chartH))
                drawPath(line, c.accent, style = Stroke(lineWidth.toPx(), cap = StrokeCap.Round))
            }

            val focus = scrub ?: drawn.lastOrNull { it.value.isCurrent }?.index ?: drawn.last().index
            if (reveal.value >= 0.98f) {
                val fx = x(focus); val fy = y(points[focus].value)
                if (scrub != null) {
                    drawLine(c.textTertiary.copy(alpha = 0.5f), Offset(fx, top), Offset(fx, chartH), strokeWidth = 1.dp.toPx())
                }
                drawCircle(c.accent.copy(alpha = 0.22f), radius = 10.dp.toPx(), center = Offset(fx, fy))
                drawCircle(c.bg, radius = 5.5.dp.toPx(), center = Offset(fx, fy))
                drawCircle(c.accent, radius = 4.dp.toPx(), center = Offset(fx, fy))
            }
        }

        if (showLabels) {
            points.forEachIndexed { i, p ->
                if (p.label != null) {
                    val layout = measurer.measure(p.label, labelStyle)
                    val lx = (x(i) - layout.size.width / 2f).coerceIn(0f, size.width - layout.size.width)
                    drawText(layout, topLeft = Offset(lx, chartH + 6.dp.toPx()))
                }
            }
        }
    }
}

/** Tiny area line, no labels or touch: for cards and notes. */
@Composable
fun Sparkline(values: List<Float>, modifier: Modifier = Modifier, highlight: Int? = null) {
    val pts = values.mapIndexed { i, v -> BarDatum(v, null, "", isCurrent = i == (highlight ?: values.lastIndex)) }
    AreaChart(pts, summary = "", modifier = modifier, height = 32.dp, showLabels = false, interactive = false, lineWidth = 2.dp)
}

/**
 * Capsules on full-height tracks: for a handful of categories (days of the week).
 * Only [highlight] takes the accent.
 */
@Composable
fun CapsuleColumns(
    values: List<Float>,
    labels: List<String>,
    summary: String,
    modifier: Modifier = Modifier,
    highlight: Int? = values.indices.maxByOrNull { values[it] },
    height: Dp = 120.dp,
) {
    val c = Tempo.colors
    val reduced = rememberReducedMotion()
    val grow = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(values) {
        if (reduced) grow.snapTo(1f) else {
            grow.snapTo(0f)
            grow.animateTo(1f, tween(600, easing = FastOutSlowInEasing))
        }
    }
    val maxV = values.maxOrNull()?.takeIf { it > 0f } ?: 1f
    Row(modifier.fillMaxWidth().semantics { contentDescription = summary }, horizontalArrangement = Arrangement.SpaceBetween) {
        values.forEachIndexed { i, v ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.width(22.dp).height(height).clip(CircleShape).background(c.surface2), contentAlignment = Alignment.BottomCenter) {
                    val f = (v / maxV).coerceIn(0f, 1f) * grow.value
                    if (v > 0f) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .fillMaxHeight(max(f, 0.08f))
                                .clip(CircleShape)
                                .background(
                                    if (i == highlight) Brush.verticalGradient(listOf(c.accent, c.accent.copy(alpha = 0.75f)))
                                    else Brush.verticalGradient(listOf(c.textTertiary.copy(alpha = 0.55f), c.textTertiary.copy(alpha = 0.35f))),
                                ),
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(labels.getOrElse(i) { "" }, style = TempoType.caption, color = if (i == highlight) c.textPrimary else c.textTertiary)
            }
        }
    }
}

/** Rows inside one card: first/last get the card's corners so a paginated list reads as one surface. */
fun Modifier.groupedRow(isFirst: Boolean, isLast: Boolean, color: Color): Modifier {
    val shape = groupedShape(isFirst, isLast)
    return this.clip(shape).background(color)
}

/** The corners a row carries inside a grouped card: the card's on the first and last row, none between. */
fun groupedShape(isFirst: Boolean, isLast: Boolean): RoundedCornerShape {
    val r = 22.dp
    return RoundedCornerShape(
        topStart = if (isFirst) r else 0.dp,
        topEnd = if (isFirst) r else 0.dp,
        bottomStart = if (isLast) r else 0.dp,
        bottomEnd = if (isLast) r else 0.dp,
    )
}

/** Small caps title at the top of a card, with optional trailing text. */
@Composable
fun CardHeading(title: String, modifier: Modifier = Modifier, trailing: String? = null) {
    val c = Tempo.colors
    Row(modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title.uppercase(), style = TempoType.section, color = c.textTertiary, modifier = Modifier.weight(1f).semantics { heading() })
        if (trailing != null) Text(trailing, style = TempoType.captionNum, color = c.textTertiary)
    }
}

/**
 * Monotone cubic (Fritsch–Carlson) through [pts]: smooth, but never overshoots between points,
 * so steady climbs stay straight instead of rippling.
 */
internal fun monotonePath(pts: List<Offset>): Path {
    val path = Path()
    if (pts.isEmpty()) return path
    path.moveTo(pts[0].x, pts[0].y)
    if (pts.size == 1) return path
    val n = pts.size
    val d = FloatArray(n - 1) { k -> (pts[k + 1].y - pts[k].y) / (pts[k + 1].x - pts[k].x).coerceAtLeast(0.0001f) }
    val m = FloatArray(n)
    m[0] = d[0]
    m[n - 1] = d[n - 2]
    for (k in 1 until n - 1) m[k] = if (d[k - 1] * d[k] <= 0f) 0f else 2f / (1f / d[k - 1] + 1f / d[k])
    for (k in 0 until n - 1) {
        val h = pts[k + 1].x - pts[k].x
        path.cubicTo(
            pts[k].x + h / 3f, pts[k].y + m[k] * h / 3f,
            pts[k + 1].x - h / 3f, pts[k + 1].y - m[k + 1] * h / 3f,
            pts[k + 1].x, pts[k + 1].y,
        )
    }
    return path
}

/** Ring progress around a small icon: quests, badge progress. */
@Composable
fun ProgressRing(
    progress: Float,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    stroke: Dp = 3.dp,
    color: Color = Tempo.colors.accent,
    content: @Composable () -> Unit = {},
) {
    val c = Tempo.colors
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = stroke.toPx()
            val arc = Size(this.size.width - w, this.size.height - w)
            val tl = Offset(w / 2f, w / 2f)
            drawArc(c.surface3, 0f, 360f, false, tl, arc, style = Stroke(w))
            if (progress > 0f) drawArc(color, -90f, 360f * progress.coerceIn(0f, 1f), false, tl, arc, style = Stroke(w, cap = StrokeCap.Round))
        }
        content()
    }
}

/** Small rounded label: XP rewards, counters. */
@Composable
fun Pill(text: String, modifier: Modifier = Modifier, color: Color = Tempo.colors.textSecondary, background: Color = Tempo.colors.surface2) {
    Box(modifier.clip(CircleShape).background(background).padding(horizontal = 10.dp, vertical = 5.dp)) {
        Text(text, style = TempoType.captionNum.copy(fontWeight = FontWeight.SemiBold), color = color, maxLines = 1)
    }
}

/**
 * The profile's atmosphere: colours taken from the user's photo (accent without one), behind the
 * whole screen and fixed while the content scrolls over it.
 */
@Composable
fun ProfileAtmosphere(imagePath: String?, modifier: Modifier = Modifier) {
    ArtBackdrop(imagePath, modifier.fillMaxSize(), intensity = 1f, drift = true, fullScreen = true)
}

private fun Modifier.graphicsLayerAlpha(a: Float): Modifier = this.graphicsLayer { alpha = a.coerceIn(0f, 1f) }
