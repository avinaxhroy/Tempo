package me.avinas.tempo.ui.spotlight

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.avinas.tempo.R
import me.avinas.tempo.ui.components.CachedAsyncImage
import me.avinas.tempo.ui.components.LocalInCaptureContext
import me.avinas.tempo.ui.design.currentLocale
import me.avinas.tempo.ui.design.formatCount
import me.avinas.tempo.ui.design.formatDuration
import me.avinas.tempo.ui.design.formatHours
import me.avinas.tempo.ui.design.localizedDateFormatter
import me.avinas.tempo.ui.theme.AppFontFamily
import me.avinas.tempo.ui.theme.StorySerifFamily
import me.avinas.tempo.ui.theme.Tempo
import me.avinas.tempo.ui.theme.rememberReducedMotion
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/*
 * Spotlight scene cards, shared with the 320dp-wide share canvas.
 * Each card displays one hero number and one line over a data-driven visual.
 */

// ──────────────────────────────────────────────────────────────
// Frame, caption, light
// ──────────────────────────────────────────────────────────────

private val SceneShape = RoundedCornerShape(28.dp)
private val CoverShape = RoundedCornerShape(24.dp)

/** Room a scene keeps clear at the top (kicker, share) and bottom (hero number + line) for its picture to sit between. */
private val KickerRoom = 60.dp
private val CaptionRoom = 132.dp
private val Kicker = TextStyle(fontFamily = AppFontFamily, fontWeight = FontWeight.Bold, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 1.6.sp)
private val Hero = TextStyle(fontFamily = AppFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 60.sp, lineHeight = 62.sp, letterSpacing = (-2).sp, fontFeatureSettings = "tnum")
private val Line = TextStyle(fontFamily = StorySerifFamily, fontStyle = FontStyle.Italic, fontSize = 22.sp, lineHeight = 26.sp)
private val Ink = Color(0xFFF7F3EA)

/**
 * The frame of every scene: roughly square, edge to edge, a kicker and a share button floating on it, and the
 * caption (hero number + one line) on the scene's own ground at the bottom.
 */
@Composable
private fun Scene(
    kicker: String,
    hero: String,
    line: String,
    showShareButton: Boolean,
    onShareClick: () -> Unit,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    ink: Color = Ink,
    scrim: Boolean = true,
    aspect: Float = 1f,
    aboveHero: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier
            .fillMaxWidth()
            .aspectRatio(aspect)
            .clip(SceneShape)
            .background(Color(0xFF0B0B10))
            .clipToBounds()
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .semantics(mergeDescendants = true) {},
    ) {
        content()
        if (scrim) Box(Modifier.matchParentSize().background(Brush.verticalGradient(0.62f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.55f))))
        Box(Modifier.matchParentSize().border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.14f), Color.White.copy(alpha = 0.03f))), SceneShape))
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp).height(48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(kicker.uppercase(currentLocale()), style = Kicker, color = ink.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).semantics { heading() })
            if (showShareButton) {
                val label = stringResource(R.string.ln_spotlight_share_cd)
                Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onShareClick).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
                    Box(Modifier.size(36.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.28f)).border(1.dp, ink.copy(alpha = 0.25f), CircleShape), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Share, null, tint = ink, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
        Column(Modifier.align(Alignment.BottomStart).padding(start = 22.dp, end = 22.dp, bottom = 20.dp)) {
            aboveHero?.invoke(this)
            Text(hero, style = Hero, color = ink, maxLines = 1, autoSize = TextAutoSize.StepBased(32.sp, 60.sp, 2.sp))
            Text(line, style = Line, color = ink.copy(alpha = 0.82f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A soft light: radial falloff, added onto what is under it. */
private fun DrawScope.glow(center: Offset, radius: Float, color: Color, strength: Float = 1f) {
    drawCircle(Brush.radialGradient(listOf(color.copy(alpha = color.alpha * strength), color.copy(alpha = 0f)), center, radius), radius, center, blendMode = BlendMode.Plus)
}

/** Light fades in once when the scene first appears; still with reduced motion. */
@Composable
private fun rememberReveal(): Float {
    val reduced = rememberReducedMotion()
    val a = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(Unit) { if (!reduced) a.animateTo(1f, tween(1100, delayMillis = 100, easing = FastOutSlowInEasing)) }
    return a.value
}

@Composable
private fun rememberLoop(periodMs: Int, label: String): Float {
    if (rememberReducedMotion()) return 0f
    return rememberInfiniteTransition(label = label).animateFloat(0f, 1f, infiniteRepeatable(tween(periodMs, easing = LinearEasing)), label = label).value
}

/**
 * Blurred, dimmed art filling the scene, for scenes built around a cover or a photo.
 * Loaded at the scene's own size (never a small image stretched) and blurred at that size:
 * on the GPU from Android 12 (outside software capture), in software before.
 */
@Composable
private fun BoxScope.ArtBed(url: String?, fallback: List<Color>, dim: Float = 0.45f) {
    Box(Modifier.matchParentSize().background(Brush.verticalGradient(fallback)))
    if (!url.isNullOrBlank()) {
        val saturate = remember {
            ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(1.2f) })
        }
        val gpuBlur = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S && !LocalInCaptureContext.current
        BoxWithConstraints(Modifier.matchParentSize()) {
            val sizeDp = maxOf(maxWidth.value, maxHeight.value).toInt().coerceIn(160, 520)
            CachedAsyncImage(
                imageUrl = url,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (gpuBlur) Modifier.blur(30.dp, BlurredEdgeTreatment.Rectangle) else Modifier),
                contentScale = ContentScale.Crop,
                targetSizeDp = sizeDp,
                blurRadius = if (gpuBlur) null else 30.dp,
                colorFilter = saturate,
            )
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = dim)))
        }
    }
}

/**
 * Artwork with a designed stand-in beneath it: a tone gradient, soft light and the initial. Shown
 * when there is no image and while one loads or fails, so an empty slot never reads as broken.
 */
@Composable
private fun BoxScope.ArtSlot(url: String?, label: String, tone: Color, filter: ColorFilter? = null, targetDp: Int = 200, initial: Boolean = true) {
    Box(Modifier.matchParentSize().background(Brush.linearGradient(listOf(lerp(tone, Color.White, 0.18f), tone, lerp(tone, Color.Black, 0.55f)))))
    Canvas(Modifier.matchParentSize()) {
        glow(Offset(size.width * 0.7f, size.height * 0.25f), size.width * 0.8f, Color.White.copy(alpha = 0.08f))
        for (g in 1..4) drawCircle(Color.White.copy(alpha = 0.06f), radius = size.minDimension * (0.18f + g * 0.12f), center = Offset(size.width * 0.7f, size.height * 0.25f), style = Stroke(1.dp.toPx()))
    }
    if (initial) Text(label.trim().take(1).uppercase(), style = Hero.copy(fontSize = 40.sp, lineHeight = 40.sp), color = Color.White.copy(alpha = 0.55f), modifier = Modifier.align(Alignment.BottomStart).padding(8.dp))
    if (!url.isNullOrBlank()) {
        CachedAsyncImage(imageUrl = url, contentDescription = null, modifier = Modifier.matchParentSize(), contentScale = ContentScale.Crop, targetSizeDp = targetDp, colorFilter = filter)
    }
}

private fun stars(seed: Int, n: Int) = Random(seed).let { r -> List(n) { Triple(r.nextFloat(), r.nextFloat(), r.nextFloat()) } }

// ──────────────────────────────────────────────────────────────
// 1. Your hours: the sky over a Samrat Yantra
// ──────────────────────────────────────────────────────────────

@Composable
fun DashboardCosmicClockCard(
    data: SpotlightCardData.CosmicClock,
    showShareButton: Boolean = true,
    onShareClick: () -> Unit = {},
) {
    val locale = currentLocale()
    val levels = data.hourlyLevels.takeIf { it.size == 24 } ?: List(24) { 0 }
    val peak = levels.indices.maxByOrNull { levels[it] } ?: 12
    val night = data.nightPercentage >= data.dayPercentage
    val reveal = rememberReveal()
    val twinkle = rememberLoop(4000, "twinkle")
    val starField = remember { stars(11, 90) }
    val measurer = rememberTextMeasurer()
    val labelStyle = Kicker.copy(fontSize = 9.sp, color = Ink.copy(alpha = 0.55f), letterSpacing = 0.8.sp)
    val labels = remember(locale) { listOf(0, 6, 12, 18).associateWith { hourLabel(it, locale) } }
    Scene(
        kicker = stringResource(R.string.sp_p_hours),
        hero = hourLabel(peak, locale),
        line = if (night) stringResource(R.string.sp_s_hours_night, data.sunListenerType, data.nightPercentage) else stringResource(R.string.sp_s_hours_day, data.sunListenerType, data.dayPercentage),
        showShareButton = showShareButton,
        onShareClick = onShareClick,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val horizon = h * 0.66f
            // The sky at the hour you listen most.
            val sky = if (night) listOf(Color(0xFF060A1E), Color(0xFF142158), Color(0xFF4A3478), Color(0xFFE08A6A))
            else listOf(Color(0xFF1E5BC6), Color(0xFF5E9BE6), Color(0xFFB7D3F2), Color(0xFFF6C987))
            drawRect(Brush.verticalGradient(0f to sky[0], 0.45f to sky[1], 0.85f to sky[2], 1f to sky[3], endY = horizon))
            if (night) starField.forEach { (x, y, s) ->
                val a = 0.25f + 0.6f * ((s + twinkle) % 1f).let { if (it > 0.5f) 1f - it else it } * 2f
                drawCircle(Color.White.copy(alpha = a * 0.8f), radius = (0.5f + s * 1.1f) * density, center = Offset(x * w, y * horizon * 0.92f))
            }
            // The sun's path across the dial, midnight on the left horizon, noon overhead.
            val c = Offset(w / 2f, horizon)
            val r = w * 0.40f
            fun at(hour: Float, radius: Float = r): Offset {
                val a = (180f + hour / 24f * 180f) * (PI / 180f).toFloat()
                return Offset(c.x + radius * cos(a), c.y + radius * sin(a))
            }
            drawArc(Ink.copy(alpha = 0.22f), 180f, 180f, false, Offset(c.x - r, c.y - r), Size(r * 2, r * 2), style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f, 7f))))
            labels.forEach { (hour, text) ->
                val l = measurer.measure(text, labelStyle)
                val p = at(hour.toFloat(), r + 16.dp.toPx())
                drawText(l, topLeft = Offset(p.x - l.size.width / 2f, p.y - l.size.height / 2f - if (hour == 0) 8.dp.toPx() else 0f))
            }
            // Your listening, as an aurora along that path: thicker and brighter where you played more.
            val maxL = levels.max().coerceAtLeast(1)
            // Sampled between hours so the band swells smoothly instead of stepping hour by hour.
            val steps = 192
            val sweep = 180f / steps
            for (k in 0 until steps) {
                val t = (k + 0.5f) / steps * 24f - 0.5f
                val i0 = t.toInt().coerceIn(0, 23)
                val i1 = (i0 + 1).coerceAtMost(23)
                val f = (t - i0).coerceIn(0f, 1f)
                val v = ((levels[i0] * (1 - f) + levels[i1] * f) / maxL.toFloat()) * reveal
                if (v <= 0.01f) continue
                val start = 180f + k * sweep
                val color = lerp(Color(0xFF39E6C8), Color(0xFFB57BFF), k / steps.toFloat())
                val tl = Offset(c.x - r, c.y - r)
                val box = Size(r * 2, r * 2)
                drawArc(color.copy(alpha = 0.05f + 0.07f * v), start, sweep * 1.05f, false, tl, box, style = Stroke(r * 0.45f * v + 6.dp.toPx()), blendMode = BlendMode.Plus)
                drawArc(color.copy(alpha = 0.10f * v), start, sweep * 1.05f, false, tl, box, style = Stroke(r * 0.20f * v + 3.dp.toPx()), blendMode = BlendMode.Plus)
                drawArc(lerp(color, Color.White, 0.35f).copy(alpha = 0.9f), start, sweep * 1.05f, false, tl, box, style = Stroke(r * 0.05f * v + 1.5.dp.toPx()))
            }
            // The moon (or sun) at your peak hour.
            val orb = at(peak + 0.5f)
            val orbR = r * 0.085f
            val orbColor = if (night) Color(0xFFF3F0E2) else Color(0xFFFFD86B)
            glow(orb, orbR * 7f, orbColor.copy(alpha = 0.55f), reveal)
            glow(orb, orbR * 3f, orbColor.copy(alpha = 0.8f), reveal)
            drawCircle(orbColor, orbR, orb)
            if (night) drawCircle(Color(0xFF10163A).copy(alpha = 0.85f), orbR * 0.9f, orb + Offset(orbR * 0.45f, -orbR * 0.2f))
            // The Samrat Yantra: the great sundial of Jaipur, in silhouette against the horizon.
            val ground = Color(0xFF07080F)
            drawRect(ground, Offset(0f, horizon), Size(w, h - horizon))
            val baseW = w * 0.34f
            val gnomon = Path().apply {
                moveTo(c.x - baseW / 2f, horizon); lineTo(c.x + baseW / 2f, horizon); lineTo(c.x + baseW / 2f, horizon - r * 0.62f); close()
            }
            drawPath(gnomon, ground)
            // Its stair runs up the hypotenuse.
            for (k in 1..7) {
                val t = k / 8f
                val x = c.x - baseW / 2f + baseW * t
                val y = horizon - r * 0.62f * t
                drawRect(ground, Offset(x - 3.dp.toPx(), y - 3.dp.toPx()), Size(6.dp.toPx(), 4.dp.toPx()))
            }
            // The two quadrant arcs either side.
            drawArc(ground, 180f, 180f, true, Offset(c.x - baseW * 1.1f, horizon - baseW * 0.32f), Size(baseW * 0.7f, baseW * 0.64f))
            drawArc(ground, 180f, 180f, true, Offset(c.x + baseW * 0.4f, horizon - baseW * 0.32f), Size(baseW * 0.7f, baseW * 0.64f))
            // Rim light where the sky meets the stone.
            drawLine(sky[3].copy(alpha = 0.6f), Offset(0f, horizon), Offset(w, horizon), strokeWidth = 1.dp.toPx())
        }
    }
}

// ──────────────────────────────────────────────────────────────
// 2. Your week: seven columns of light, taller where you play more
// ──────────────────────────────────────────────────────────────

@Composable
fun DashboardWeekendWarriorCard(
    data: SpotlightCardData.WeekendWarrior,
    showShareButton: Boolean = true,
    onShareClick: () -> Unit = {},
) {
    val weekendWins = data.weekendAverage > data.weekdayAverage
    val hi = max(max(data.weekdayAverage, data.weekendAverage), 1)
    val measurer = rememberTextMeasurer()
    val loc = currentLocale()
    val dayLabel = "${stringResource(R.string.sp_p_weekdays).uppercase(loc)}  ${formatCount(data.weekdayAverage)}"
    val endLabel = "${stringResource(R.string.sp_p_weekends).uppercase(loc)}  ${formatCount(data.weekendAverage)}"
    val days = remember(loc) { DayOfWeek.values().map { it.getDisplayName(java.time.format.TextStyle.NARROW, loc).uppercase(loc) } }
    val reveal = rememberReveal()
    val cool = Color(0xFF8FA8FF)
    val warm = Color(0xFFFF8A5C)
    val letters = Kicker.copy(fontSize = 9.sp, color = Ink.copy(alpha = 0.5f), letterSpacing = 0.8.sp)
    Scene(
        kicker = stringResource(R.string.sp_p_week),
        hero = formatCount(hi),
        line = stringResource(if (weekendWins) R.string.sp_s_week_weekend else R.string.sp_s_week_weekday, data.warriorType),
        showShareButton = showShareButton,
        onShareClick = onShareClick,
        aspect = 1f,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawRect(Brush.verticalGradient(listOf(Color(0xFF0D1128), Color(0xFF06070F))))
            val padX = 22.dp.toPx()
            val baseY = h - CaptionRoom.toPx() - 62.dp.toPx()
            val areaH = baseY - (KickerRoom.toPx() + 14.dp.toPx())
            val colW = (w - 2 * padX) / 7f
            val barW = colW * 0.5f
            val seg = 5.dp.toPx()
            val pitch = 8.dp.toPx()
            for (d in 0 until 7) {
                val weekend = d >= 5
                val value = if (weekend) data.weekendAverage else data.weekdayAverage
                val lead = weekend == weekendWins
                val color = if (weekend) warm else cool
                val cx = padX + colW * (d + 0.5f)
                val segs = value / hi.toFloat() * (areaH / pitch) * reveal
                val full = segs.toInt()
                for (s in 0..full) {
                    val frac = if (s < full) 1f else segs - full
                    if (frac <= 0.02f) continue
                    val bottom = baseY - s * pitch - 1.dp.toPx()
                    val a = (if (lead) 0.95f else 0.42f) * (0.55f + 0.45f * s / full.coerceAtLeast(1)) * frac
                    drawRoundRect(color.copy(alpha = a), Offset(cx - barW / 2f, bottom - seg), Size(barW, seg), CornerRadius(1.5.dp.toPx()))
                }
                val l = measurer.measure(days[d], letters)
                drawText(l, topLeft = Offset(cx - l.size.width / 2f, baseY + 8.dp.toPx()))
            }
            drawLine(Ink.copy(alpha = 0.16f), Offset(padX, baseY), Offset(w - padX, baseY), 1.dp.toPx())
            fun group(text: String, center: Float, color: Color, lead: Boolean) {
                val l = measurer.measure(text, Kicker.copy(fontSize = 9.sp, color = color.copy(alpha = if (lead) 1f else 0.6f), letterSpacing = 0.8.sp))
                drawText(l, topLeft = Offset(center - l.size.width / 2f, baseY + 26.dp.toPx()))
            }
            group(dayLabel, padX + colW * 2.5f, cool, !weekendWins)
            group(endLabel, padX + colW * 6f, warm, weekendWins)
        }
    }
}

// ──────────────────────────────────────────────────────────────
// 3. Forgotten favorite: the song, and the quiet after it
// ──────────────────────────────────────────────────────────────

private val Gold = Color(0xFFE9B85C)
private val GoldHot = Color(0xFFFFE6A8)

@Composable
fun DashboardForgottenFavoriteCard(
    data: SpotlightCardData.ForgottenFavorite,
    showShareButton: Boolean = true,
    onShareClick: () -> Unit = {},
) {
    val seed = remember(data.songTitle, data.artistName) { (data.songTitle + data.artistName).hashCode() }
    val noise = remember(seed) { Random(seed).let { r -> List(FadeBars) { 0.35f + r.nextFloat() * 0.65f } } }
    val tone = remember(data.songTitle) { toneFor(data.songTitle) }
    val faded = remember { ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0.55f) }) }
    val reveal = rememberReveal()
    Scene(
        kicker = stringResource(R.string.sp_p_lost),
        hero = pluralStringResource(R.plurals.ln_days, data.daysSinceLastPlay, data.daysSinceLastPlay),
        line = stringResource(R.string.sp_s_lost, data.songTitle),
        showShareButton = showShareButton,
        onShareClick = onShareClick,
    ) {
        ArtBed(data.albumArtUrl, listOf(lerp(Color(0xFF0B0B10), tone, 0.35f), Color(0xFF0B0B10)), dim = 0.62f)
        Row(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = KickerRoom), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(76.dp).shadow(14.dp, RoundedCornerShape(10.dp), spotColor = Color.Black, ambientColor = Color.Black).clip(RoundedCornerShape(10.dp))) {
                ArtSlot(data.albumArtUrl, data.songTitle, tone, faded, 160)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(data.songTitle, style = TextStyle(fontFamily = AppFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 22.sp), color = Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(data.artistName, style = TextStyle(fontFamily = AppFontFamily, fontSize = 13.sp, lineHeight = 18.sp), color = Ink.copy(alpha = 0.65f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        // The track as a waveform that was loud once and then goes flat.
        Canvas(Modifier.align(Alignment.BottomStart).padding(bottom = CaptionRoom + 6.dp).fillMaxWidth().height(60.dp).padding(horizontal = 20.dp)) {
            val pitch = size.width / FadeBars
            val bw = pitch * 0.5f
            val mid = size.height / 2f
            val cut = (FadeBars * 0.36f).toInt()
            for (i in 0 until (FadeBars * reveal).toInt()) {
                val x = i * pitch + (pitch - bw) / 2f
                if (i < cut) {
                    val t = i / cut.toFloat()
                    val hh = (size.height * 0.5f * (1f - 0.75f * t * t) * noise[i]).coerceAtLeast(3.dp.toPx())
                    drawRoundRect(lerp(GoldHot, Gold, t).copy(alpha = 0.95f - 0.35f * t), Offset(x, mid - hh), Size(bw, hh * 2f), CornerRadius(bw / 2f))
                } else drawCircle(Ink.copy(alpha = 0.22f), bw / 2f, Offset(x + bw / 2f, mid))
            }
            val mx = cut * pitch
            drawLine(Ink.copy(alpha = 0.45f), Offset(mx, 0f), Offset(mx, size.height), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f, 5f)))
            drawCircle(Gold, 3.dp.toPx(), Offset(mx, mid))
        }
    }
}

private const val FadeBars = 56

// ──────────────────────────────────────────────────────────────
// 4. Longest session: one unbroken stretch, measured on an hour ruler
// ──────────────────────────────────────────────────────────────

@Composable
fun DashboardDeepDiveCard(
    data: SpotlightCardData.DeepDive,
    showShareButton: Boolean = true,
    onShareClick: () -> Unit = {},
) {
    val minutes = data.durationMinutes.coerceAtLeast(1)
    val hours = ceil(minutes / 60.0).toInt().coerceAtLeast(1)
    val labelStep = ceil(hours / 5.0).toInt()
    val reveal = rememberReveal()
    val pulse = rememberLoop(5000, "session")
    val measurer = rememberTextMeasurer()
    val labelStyle = Kicker.copy(fontSize = 9.sp, color = Ink.copy(alpha = 0.55f), letterSpacing = 0.8.sp)
    val labels = remember(hours) { (0..hours).map { if (it == 0) "0" else formatHours(it * 3_600_000L) } }
    val cyan = Color(0xFF39E6C8)
    val violet = Color(0xFFB57BFF)
    Scene(
        kicker = stringResource(R.string.sp_p_session),
        hero = formatDuration(data.durationMinutes * 60_000L),
        line = stringResource(R.string.sp_p_session_phrase),
        showShareButton = showShareButton,
        onShareClick = onShareClick,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawRect(Brush.verticalGradient(listOf(Color(0xFF050914), Color(0xFF02030A))))
            val x0 = 22.dp.toPx()
            val x1 = w - 22.dp.toPx()
            val span = x1 - x0
            val top = KickerRoom.toPx()
            val midY = top + (h - CaptionRoom.toPx() - top) * 0.42f
            val endX = x0 + span * (minutes / (hours * 60f)).coerceAtMost(1f)
            val half = 40.dp.toPx()
            drawRoundRect(Brush.horizontalGradient(listOf(cyan.copy(alpha = 0.10f), violet.copy(alpha = 0.14f)), x0, endX), Offset(x0, midY - half * 1.25f), Size(endX - x0, half * 2.5f), CornerRadius(half))
            val pitch = 4.dp.toPx()
            val count = ((endX - x0) / pitch).toInt().coerceAtLeast(1)
            for (i in 0 until (count * reveal).toInt()) {
                val t = i / count.toFloat()
                val body = 0.28f + 0.72f * abs(sin(i * 0.21f + 1.3f) * 0.6f + sin(i * 0.07f + 0.4f) * 0.4f)
                val wobble = 0.08f * sin(pulse * 2f * PI.toFloat() - i * 0.2f)
                val edge = (min(t, 1f - t) * 14f).coerceIn(0.15f, 1f)
                val hh = half * (body + wobble).coerceIn(0.1f, 1f) * edge
                val x = x0 + i * pitch
                drawRoundRect(lerp(cyan, violet, t), Offset(x, midY - hh), Size(2.dp.toPx(), hh * 2f), CornerRadius(1.dp.toPx()))
            }
            drawLine(Ink.copy(alpha = 0.2f), Offset(endX, midY), Offset(x1, midY), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f, 7f)))
            drawCircle(violet.copy(alpha = 0.35f), 7.dp.toPx(), Offset(endX, midY))
            drawCircle(Color.White, 3.dp.toPx(), Offset(endX, midY))
            val rulerY = midY + 58.dp.toPx()
            drawLine(Ink.copy(alpha = 0.18f), Offset(x0, rulerY), Offset(x1, rulerY), 1.dp.toPx())
            drawLine(Brush.horizontalGradient(listOf(cyan, violet), x0, endX), Offset(x0, rulerY), Offset(endX, rulerY), 2.dp.toPx())
            for (hr in 0..hours) {
                val x = x0 + span * hr / hours
                drawLine(Ink.copy(alpha = 0.35f), Offset(x, rulerY), Offset(x, rulerY + 6.dp.toPx()), 1.dp.toPx())
                if (hr % labelStep == 0) {
                    val l = measurer.measure(labels[hr], labelStyle)
                    drawText(l, topLeft = Offset((x - l.size.width / 2f).coerceIn(0f, w - l.size.width), rulerY + 10.dp.toPx()))
                }
            }
        }
    }
}

// ──────────────────────────────────────────────────────────────
// 5. New obsession: the artist's own photo, and how much of you they took
// ──────────────────────────────────────────────────────────────

@Composable
fun DashboardNewObsessionCard(
    data: SpotlightCardData.NewObsession,
    showShareButton: Boolean = true,
    onShareClick: () -> Unit = {},
    onOpen: (() -> Unit)? = null,
) {
    val locale = currentLocale()
    val tone = remember(data.artistName) { toneFor(data.artistName) }
    val share = data.percentOfListening.coerceIn(0, 100)
    val lit = if (share == 0) 0 else (share / 2.5f).roundToInt().coerceIn(1, ShareTicks)
    val reveal = rememberReveal()
    Scene(
        kicker = stringResource(R.string.sp_p_new),
        hero = formatCount(data.playCount),
        line = stringResource(R.string.sp_s_new, data.percentOfListening),
        showShareButton = showShareButton,
        onShareClick = onShareClick,
        onClick = onOpen,
        aboveHero = {
            Text(
                data.artistName.uppercase(locale),
                style = TextStyle(fontFamily = AppFontFamily, fontWeight = FontWeight.Bold, fontSize = 36.sp, lineHeight = 36.sp, letterSpacing = (-1).sp),
                color = Ink,
                maxLines = 2,
                autoSize = TextAutoSize.StepBased(18.sp, 40.sp, 1.sp),
            )
            Spacer(Modifier.height(12.dp))
            // Forty ticks, one per 2.5% of everything you played; the lit ones are theirs.
            Canvas(Modifier.fillMaxWidth().height(10.dp)) {
                val pitch = size.width / ShareTicks
                for (i in 0 until ShareTicks) {
                    val on = i < lit && i < lit * reveal + 0.999f
                    drawRect(Ink.copy(alpha = if (on) 0.95f else 0.22f), Offset(i * pitch, 0f), Size(2.dp.toPx(), size.height))
                }
            }
            Spacer(Modifier.height(14.dp))
        },
    ) {
        ArtSlot(data.artistImageUrl, data.artistName, tone, null, 480, initial = false)
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0.25f to Color.Transparent, 0.62f to Color.Black.copy(alpha = 0.55f), 1f to Color.Black.copy(alpha = 0.9f))))
    }
}

private const val ShareTicks = 40

// ──────────────────────────────────────────────────────────────
// 6. First find: a portrait at the start of a line of plays
// ──────────────────────────────────────────────────────────────

@Composable
fun DashboardEarlyAdopterCard(
    data: SpotlightCardData.EarlyAdopter,
    showShareButton: Boolean = true,
    onShareClick: () -> Unit = {},
    onOpen: (() -> Unit)? = null,
) {
    val locale = currentLocale()
    val date = remember(data.discoveryDate) { runCatching { LocalDate.parse(data.discoveryDate) }.getOrNull() }
    val heroDate = date?.format(localizedDateFormatter("d MMM", locale)) ?: data.discoveryDate
    val tone = remember(data.artistName) { toneFor(data.artistName) }
    val portrait = remember { ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0.7f) }) }
    val reveal = rememberReveal()
    val pulse = rememberLoop(3000, "now")
    val plays = data.playCount.coerceAtLeast(0)
    Scene(
        kicker = stringResource(R.string.sp_p_first),
        hero = heroDate,
        line = stringResource(R.string.sp_s_first, data.artistName),
        showShareButton = showShareButton,
        onShareClick = onShareClick,
        onClick = onOpen,
    ) {
        ArtBed(data.artistImageUrl, listOf(lerp(Color(0xFF0B0B10), tone, 0.45f), Color(0xFF0B0B10)), dim = 0.62f)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            Row(Modifier.padding(start = 22.dp, end = 22.dp, top = KickerRoom).height(maxHeight - KickerRoom - CaptionRoom), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(100.dp).shadow(16.dp, CircleShape, spotColor = Color.Black, ambientColor = Color.Black).clip(CircleShape).border(2.dp, Ink.copy(alpha = 0.85f), CircleShape)) {
                    ArtSlot(data.artistImageUrl, data.artistName, tone, portrait, 180, initial = false)
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    // Each dot is a play since; the last one is today.
                    Canvas(Modifier.fillMaxWidth().height(28.dp)) {
                        val n = TrailDots
                        val pitch = size.width / (n - 1)
                        val mid = size.height / 2f
                        val litCount = plays.coerceIn(1, n - 1)
                        for (i in 0 until n - 1) {
                            val on = i < litCount && i < litCount * reveal + 0.999f
                            drawCircle(if (on) lerp(GoldHot, Gold, i / (n - 1f)) else Ink.copy(alpha = 0.22f), if (on) 2.6.dp.toPx() else 1.8.dp.toPx(), Offset(i * pitch, mid))
                        }
                        val now = Offset(size.width, mid)
                        drawCircle(Color.White.copy(alpha = 0.35f * (1f - pulse) * reveal), (6f + 8f * pulse).dp.toPx(), now, style = Stroke(1.dp.toPx()))
                        drawCircle(Color.White, 4.dp.toPx(), now)
                    }
                    if (plays > 0) Text(pluralStringResource(R.plurals.stats_play_count, plays, plays), style = Kicker.copy(fontSize = 10.sp, letterSpacing = 0.8.sp), color = Ink.copy(alpha = 0.6f), maxLines = 1, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
    }
}

private const val TrailDots = 28

// ──────────────────────────────────────────────────────────────
// 7. Deep cuts: a tile for every song of theirs you played
// ──────────────────────────────────────────────────────────────

@Composable
fun DashboardArtistLoyaltyCard(
    data: SpotlightCardData.ArtistLoyalty,
    showShareButton: Boolean = true,
    onShareClick: () -> Unit = {},
    onOpen: (() -> Unit)? = null,
) {
    val tracks = data.uniqueTrackCount.coerceIn(1, 30)
    val tone = remember(data.artistName) { toneFor(data.artistName) }
    val reveal = rememberReveal()
    Scene(
        kicker = stringResource(R.string.sp_p_depth),
        hero = formatCount(data.uniqueTrackCount),
        line = stringResource(R.string.sp_s_depth, data.artistName),
        showShareButton = showShareButton,
        onShareClick = onShareClick,
        onClick = onOpen,
    ) {
        ArtBed(data.artistImageUrl, listOf(lerp(Color(0xFF0B0B10), tone, 0.4f), Color(0xFF0B0B10)), dim = 0.7f)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val plotH = maxHeight - KickerRoom - CaptionRoom
            Row(Modifier.padding(start = 22.dp, end = 22.dp, top = KickerRoom).height(plotH)) {
                Canvas(Modifier.weight(1f).fillMaxHeight()) {
                    val gap = 5.dp.toPx()
                    var cols = 3
                    var tile = 0f
                    for (c in 3..8) {
                        val rows = (tracks + c - 1) / c
                        val t = min((size.width - (c - 1) * gap) / c, (size.height - (rows - 1) * gap) / rows)
                        if (t > tile) { tile = t; cols = c }
                    }
                    val rows = (tracks + cols - 1) / cols
                    val gridH = rows * tile + (rows - 1) * gap
                    val oy = (size.height - gridH) / 2f
                    for (i in 0 until tracks) {
                        val a = (reveal * (tracks + 6) - i).coerceIn(0f, 1f)
                        if (a <= 0f) continue
                        val x = (i % cols) * (tile + gap)
                        val y = oy + (i / cols) * (tile + gap)
                        val color = if (i == 0) GoldHot else lerp(Color(0xFFFFB25A), Color(0xFFFF5E8A), i / tracks.toFloat())
                        drawRoundRect(color.copy(alpha = (if (i == 0) 1f else 0.78f) * a), Offset(x, y), Size(tile, tile), CornerRadius(tile * 0.22f))
                    }
                }
                Spacer(Modifier.width(18.dp))
                Box(Modifier.fillMaxHeight().aspectRatio(0.82f).shadow(16.dp, RoundedCornerShape(14.dp), spotColor = Color.Black, ambientColor = Color.Black).clip(RoundedCornerShape(14.dp))) {
                    ArtSlot(data.artistImageUrl, data.artistName, tone, targetDp = 180)
                }
            }
        }
    }
}

// ──────────────────────────────────────────────────────────────
// 8. New and familiar: every dot a share of your listening, the new ones lit
// ──────────────────────────────────────────────────────────────

@Composable
fun DashboardDiscoveryCard(
    data: SpotlightCardData.Discovery,
    showShareButton: Boolean = true,
    onShareClick: () -> Unit = {},
) {
    val newPct = data.newContentPercentage.coerceIn(0, 100)
    val reveal = rememberReveal()
    Scene(
        kicker = stringResource(R.string.sp_p_horizon),
        hero = "$newPct%",
        line = stringResource(R.string.sp_s_horizon, data.discoveryType),
        showShareButton = showShareButton,
        onShareClick = onShareClick,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawRect(Brush.verticalGradient(listOf(Color(0xFF0E0B1E), Color(0xFF05040C))))
            val cols = 20
            val rows = 8
            val total = cols * rows
            val litCount = (newPct / 100f * total).roundToInt().let { if (newPct > 0) it.coerceAtLeast(1) else 0 }
            val padX = 22.dp.toPx()
            val pitch = (w - 2 * padX) / cols
            val top = KickerRoom.toPx()
            val oy = top + (h - CaptionRoom.toPx() - top - rows * pitch) / 2f
            val hot = Color(0xFFFFB25A)
            val known = Color(0xFF6E58C8)
            for (i in 0 until total) {
                val col = i % cols
                val row = i / cols
                val c = Offset(padX + (col + 0.5f) * pitch, oy + (row + 0.5f) * pitch)
                val on = i < litCount
                val a = (reveal * (total + 30) - i).coerceIn(0f, 1f)
                if (on) {
                    drawCircle(lerp(hot, GoldHot, 0.4f).copy(alpha = a), pitch * 0.30f, c)
                } else drawCircle(known.copy(alpha = 0.45f * a), pitch * 0.22f, c)
            }
        }
    }
}

// ──────────────────────────────────────────────────────────────
// 9. Peak hours: strings lifted by your busiest window
// ──────────────────────────────────────────────────────────────

@Composable
fun DashboardListeningPeakCard(
    data: SpotlightCardData.ListeningPeak,
    showShareButton: Boolean = true,
    onShareClick: () -> Unit = {},
) {
    Scene(
        kicker = stringResource(R.string.sp_p_peak),
        hero = data.peakTimeRange,
        line = stringResource(R.string.sp_s_peak, formatDuration(data.totalMinutes * 60_000L)),
        showShareButton = showShareButton,
        onShareClick = onShareClick,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.verticalGradient(listOf(Color(0xFF07122E), Color(0xFF02040C))))
            for (i in 0 until 22) {
                val y0 = size.height * 0.30f + i * 9.dp.toPx()
                val f = 1f - i / 22f
                val path = Path().apply { moveTo(0f, y0) }
                for (j in 0..90) {
                    val nx = j / 90f
                    val bump = kotlin.math.exp(-((nx - 0.55f) / 0.12f).let { it * it } / 2f)
                    path.lineTo(nx * size.width, y0 - bump * 90.dp.toPx() * f)
                }
                drawPath(path, lerp(Color(0xFF38BDF8), Color(0xFFC084FC), i / 21f), style = Stroke(1.4.dp.toPx()), alpha = 0.3f + 0.7f * f)
            }
        }
    }
}

// ──────────────────────────────────────────────────────────────
// The cover: a compact sleeve with the period's record sliding out of it
// ──────────────────────────────────────────────────────────────

/** What the story can do right now. */
sealed interface CoverState {
    data class Ready(val onPlay: () -> Unit) : CoverState
    data object Composing : CoverState
    data class Failed(val onRetry: () -> Unit) : CoverState
    data class Locked(val message: String, val countdown: StoryCountdown?) : CoverState
}

/**
 * The story as one short row: the period's top cover is the sleeve, the vinyl slides out and turns
 * while the story is ready, and stays inside while it is locked. Accent light, blurred art behind.
 */
@Composable
fun SpotlightCoverScene(
    title: String,
    kicker: String,
    artUrl: String?,
    state: CoverState,
    modifier: Modifier = Modifier,
) {
    val accent = Tempo.colors.accent
    val reduced = rememberReducedMotion()
    val out = remember { Animatable(0f) }
    val open = state is CoverState.Ready || state is CoverState.Composing
    LaunchedEffect(open) { if (reduced) out.snapTo(if (open) 1f else 0f) else out.animateTo(if (open) 1f else 0f, tween(900, easing = FastOutSlowInEasing)) }
    val turn = if (state is CoverState.Ready) rememberLoop(9000, "vinyl") else 0f
    val onClick = when (state) {
        is CoverState.Ready -> state.onPlay
        is CoverState.Failed -> state.onRetry
        else -> null
    }
    val dark = Color(0xFF101014)
    val sleeve = 92.dp
    Box(
        modifier
            .fillMaxWidth()
            .clip(CoverShape)
            .background(Color(0xFF08080C))
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier),
    ) {
        Box(Modifier.matchParentSize()) { ArtBed(artUrl, listOf(lerp(Color(0xFF08080C), accent, 0.35f), Color(0xFF08080C)), dim = 0.55f) }
        Canvas(Modifier.matchParentSize()) { glow(Offset(size.width * 0.2f, size.height * 0.4f), size.width * 0.7f, accent.copy(alpha = 0.18f)) }
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(sleeve * 1.42f).height(sleeve)) {
                Box(Modifier.size(sleeve * 0.96f).offset(x = sleeve * 0.42f * out.value).align(Alignment.CenterStart).graphicsLayer { rotationZ = turn * 360f }) {
                    Canvas(Modifier.matchParentSize()) {
                        drawCircle(Color(0xFF0A0A0A))
                        for (g in 1..10) drawCircle(Color.White.copy(alpha = 0.045f), radius = size.minDimension / 2f * (0.36f + g * 0.062f), style = Stroke(0.6.dp.toPx()))
                        drawArc(Brush.sweepGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.16f), Color.Transparent, Color.Transparent, Color.White.copy(alpha = 0.10f), Color.Transparent)), 0f, 360f, true, alpha = 0.9f)
                        drawCircle(accent, radius = size.minDimension * 0.17f)
                        drawCircle(Color(0xFF0A0A0A), radius = size.minDimension * 0.018f)
                    }
                }
                Box(Modifier.size(sleeve).shadow(14.dp, RoundedCornerShape(6.dp)).clip(RoundedCornerShape(6.dp))) {
                    ArtSlot(artUrl, title, lerp(Color(0xFF1A1A1F), accent, 0.65f), targetDp = 120)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(kicker.uppercase(currentLocale()), style = Kicker, color = Ink.copy(alpha = 0.8f), maxLines = 1)
                Text(
                    title,
                    style = Hero.copy(fontSize = 30.sp, lineHeight = 34.sp, letterSpacing = (-0.8).sp),
                    color = Ink,
                    maxLines = 1,
                    autoSize = TextAutoSize.StepBased(20.sp, 30.sp, 1.sp),
                    modifier = Modifier.semantics { heading() },
                )
                Spacer(Modifier.height(8.dp))
                val (l1, l2) = when (state) {
                    is CoverState.Ready -> stringResource(R.string.ln_spotlight_play) to null
                    CoverState.Composing -> stringResource(R.string.spotlight_composing_story) to null
                    is CoverState.Failed -> stringResource(R.string.story_retry) to stringResource(R.string.story_error_subtitle)
                    is CoverState.Locked -> state.message to state.countdown?.let { pluralStringResource(R.plurals.ln_spotlight_days_to_go, it.daysToGo, it.daysToGo) }
                }
                if (state is CoverState.Locked) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Lock, null, tint = Ink, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(l1, style = TextStyle(fontFamily = AppFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 17.sp), color = Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                } else {
                    Row(Modifier.clip(CircleShape).background(Ink).padding(start = 10.dp, end = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        when (state) {
                            is CoverState.Ready -> Icon(Icons.Rounded.PlayArrow, null, tint = dark, modifier = Modifier.size(20.dp))
                            CoverState.Composing -> CircularProgressIndicator(Modifier.size(16.dp), color = dark, strokeWidth = 2.dp)
                            else -> Icon(Icons.Rounded.Refresh, null, tint = dark, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(l1, style = TextStyle(fontFamily = AppFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 18.sp), color = dark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (l2 != null) Text(l2, style = TextStyle(fontFamily = AppFontFamily, fontSize = 12.sp, lineHeight = 16.sp), color = Ink.copy(alpha = 0.7f), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                if (state is CoverState.Locked && state.countdown != null) {
                    Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(4.dp).clip(CircleShape).background(Ink.copy(alpha = 0.18f))) {
                        Box(Modifier.fillMaxWidth(state.countdown.progress.coerceIn(0f, 1f)).height(4.dp).clip(CircleShape).background(accent))
                    }
                }
            }
        }
    }
}

// ──────────────────────────────────────────────────────────────
// Drawing helpers
// ──────────────────────────────────────────────────────────────

/** A stable, muted colour per name, for art that has not loaded or does not exist. */
private fun toneFor(seed: String): Color = Color.hsv(seed.hashCode().mod(360).toFloat(), 0.45f, 0.46f)

/** "11 PM" / "23:00" in the user's clock style, without minutes when the locale allows. */
private fun hourLabel(hour: Int, locale: Locale): String =
    LocalTime.of(hour, 0).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale))
        .replace(Regex("""[:.]00(?=[\s\u00A0\u202F]*[^\d\s])"""), "")
