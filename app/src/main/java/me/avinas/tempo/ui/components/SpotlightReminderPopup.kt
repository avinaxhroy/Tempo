package me.avinas.tempo.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.BitmapImage
import coil3.Image
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.avinas.tempo.R
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.ui.components.share.ArtworkPalette
import me.avinas.tempo.ui.components.share.luma
import me.avinas.tempo.ui.components.share.mixColors
import me.avinas.tempo.ui.spotlight.SpotlightPeriodFormatter
import me.avinas.tempo.ui.theme.StorySerifFamily
import me.avinas.tempo.ui.theme.TempoDarkBackground
import me.avinas.tempo.ui.theme.TempoTheme
import kotlin.math.abs

enum class SpotlightReminderType {
    WEEKLY,
    MONTHLY,
    YEARLY
}

/**
 * The sleeve art the prompt sells, fetched alongside the reminder flag.
 *
 * Crisp album covers tease the period without spoiling the story's stats,
 * while their extracted colors dynamically drive the popup's background mesh.
 */
@Immutable
data class SpotlightReminderPreview(
    val artUrls: List<String> = emptyList()
)

/**
 * Period-aware fallback palettes before artwork decodes or on a fresh install
 * without cover URLs.
 */
internal fun fallbackRecapMeshPalette(timeRange: TimeRange): RecapMeshPalette =
    when (timeRange) {
        TimeRange.THIS_WEEK -> RecapMeshPalette(
            base = Color(0xFF090507),
            primary = Color(0xFF7D3B56),
            secondary = Color(0xFFA85E7A),
            glow = Color(0xFFC67668),
        )
        TimeRange.THIS_MONTH -> RecapMeshPalette(
            base = Color(0xFF04070D),
            primary = Color(0xFF102C5C),
            secondary = Color(0xFF6F94AA),
            glow = Color(0xFFD25C2A),
        )
        TimeRange.THIS_YEAR -> RecapMeshPalette(
            base = Color(0xFF06050C),
            primary = Color(0xFF3F2169),
            secondary = Color(0xFF7964A4),
            glow = Color(0xFFD57359),
        )
        TimeRange.ALL_TIME -> RecapMeshPalette(
            base = Color(0xFF040809),
            primary = Color(0xFF17444A),
            secondary = Color(0xFF527B77),
            glow = Color(0xFFB5895A),
        )
        TimeRange.TODAY -> RecapMeshPalette(
            base = Color(0xFF050604),
            primary = Color(0xFF465242),
            secondary = Color(0xFF9E7947),
            glow = Color(0xFF7D5E38),
        )
    }

/**
 * Derives a four-stop organic mesh palette from the top sleeves' [ArtworkPalette]s,
 * conditioning luminance and saturation so light placard typography remains readable
 * over bright or monochrome covers and never collapses on pitch-dark art.
 */
internal fun deriveRecapMeshPalette(
    artPalettes: List<ArtworkPalette>,
    timeRange: TimeRange,
): RecapMeshPalette {
    if (artPalettes.isEmpty()) return fallbackRecapMeshPalette(timeRange)

    val lead = artPalettes[0]
    val base = mixColors(lead.darkest, Color(0xFF050608), 0.78f).let { mixed ->
        if (luma(mixed) > 0.07f) mixColors(mixed, Color(0xFF050608), 0.75f) else mixed
    }

    val primary = conditionMeshTone(
        color = pickChromaticTone(lead),
        minLuma = 0.14f,
        maxLuma = 0.44f,
        minSat = 0.34f,
        maxSat = 0.78f,
    )

    val secondaryRaw = when {
        artPalettes.size >= 2 -> pickChromaticTone(artPalettes[1])
        else -> shiftHue(primary, 32f)
    }
    val secondary = conditionMeshTone(
        color = secondaryRaw,
        minLuma = 0.16f,
        maxLuma = 0.50f,
        minSat = 0.30f,
        maxSat = 0.78f,
    )

    val glowRaw = when {
        artPalettes.size >= 3 -> pickChromaticTone(artPalettes[2])
        artPalettes.size == 2 -> shiftHue(pickChromaticTone(artPalettes[1]), -22f)
        else -> shiftHue(lead.vivid, -24f)
    }
    val glow = conditionMeshTone(
        color = glowRaw,
        minLuma = 0.18f,
        maxLuma = 0.54f,
        minSat = 0.34f,
        maxSat = 0.82f,
    )

    return RecapMeshPalette(
        base = base,
        primary = primary,
        secondary = secondary,
        glow = glow,
    )
}

private fun pickChromaticTone(palette: ArtworkPalette): Color {
    val vividSat = saturationOf(palette.vivid)
    val vividLuma = luma(palette.vivid)
    return if (vividSat >= 0.18f && vividLuma in 0.10f..0.76f) {
        mixColors(palette.vivid, palette.dominant, 0.35f)
    } else {
        palette.dominant
    }
}

private fun conditionMeshTone(
    color: Color,
    minLuma: Float,
    maxLuma: Float,
    minSat: Float,
    maxSat: Float,
): Color {
    val (h, rawS, rawV) = rgbToHsv(color)
    // Preserve genuinely monochrome covers as quiet charcoal/slate instead of inventing fake hue.
    val s = if (rawS < 0.08f) rawS.coerceAtMost(0.10f) else rawS.coerceIn(minSat, maxSat)
    var v = rawV.coerceIn(0.16f, 0.82f)
    var candidate = hsvToColor(h, s, v)

    val currentLuma = luma(candidate)
    if (currentLuma !in minLuma..maxLuma) {
        var lo = 0f
        var hi = 1f
        val target = currentLuma.coerceIn(minLuma, maxLuma)
        repeat(10) {
            val mid = (lo + hi) * 0.5f
            val probe = hsvToColor(h, s, mid)
            if (luma(probe) < target) lo = mid else hi = mid
        }
        v = (lo + hi) * 0.5f
        candidate = hsvToColor(h, s, v)
    }
    return candidate
}

private fun shiftHue(color: Color, deltaDeg: Float): Color {
    val (h, s, v) = rgbToHsv(color)
    return hsvToColor((h + deltaDeg + 360f) % 360f, s, v)
}

private fun saturationOf(color: Color): Float {
    val maxC = maxOf(color.red, color.green, color.blue)
    val minC = minOf(color.red, color.green, color.blue)
    return if (maxC <= 0f) 0f else (maxC - minC) / maxC
}

private fun rgbToHsv(color: Color): Triple<Float, Float, Float> {
    val r = color.red
    val g = color.green
    val b = color.blue
    val maxC = maxOf(r, g, b)
    val minC = minOf(r, g, b)
    val d = maxC - minC
    val h = when {
        d <= 1e-5f -> 0f
        maxC == r -> 60f * (((g - b) / d) % 6f)
        maxC == g -> 60f * ((b - r) / d + 2f)
        else -> 60f * ((r - g) / d + 4f)
    }.let { (it + 360f) % 360f }
    val s = if (maxC <= 1e-5f) 0f else d / maxC
    return Triple(h, s, maxC)
}

private fun hsvToColor(hueDeg: Float, sat: Float, value: Float): Color {
    val h = ((hueDeg % 360f) + 360f) % 360f / 60f
    val c = value * sat
    val x = c * (1f - abs(h % 2f - 1f))
    val m = value - c
    val (r, g, b) = when (h.toInt()) {
        0 -> Triple(c, x, 0f)
        1 -> Triple(x, c, 0f)
        2 -> Triple(0f, c, x)
        3 -> Triple(0f, x, c)
        4 -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return Color(
        red = (r + m).coerceIn(0f, 1f),
        green = (g + m).coerceIn(0f, 1f),
        blue = (b + m).coerceIn(0f, 1f),
    )
}

/**
 * Weekly / monthly / yearly story prompt (C4 · Quiet Luxury).
 *
 * Floating taller popup window with a dynamic multi-lobe color mesh extracted
 * from the period's top sleeves, heavy 35mm silver-halide film grain, suspended
 * crisp album sleeves grounded by an elliptical floor shadow, hairline placard
 * divider, un-underlined editorial serif headline, and a moulded neo-skeuomorphic CTA.
 */
@Composable
fun SpotlightReminderPopup(
    type: SpotlightReminderType,
    timeRange: TimeRange? = null,
    onDismiss: () -> Unit,
    onViewStory: () -> Unit,
    preview: SpotlightReminderPreview? = null
) {
    val context = LocalContext.current
    val targetTimeRange = timeRange ?: when (type) {
        SpotlightReminderType.WEEKLY -> TimeRange.THIS_WEEK
        SpotlightReminderType.MONTHLY -> TimeRange.THIS_MONTH
        SpotlightReminderType.YEARLY -> TimeRange.THIS_YEAR
    }

    val periodLabel = remember(targetTimeRange, context) { recapPeriodLabel(context, targetTimeRange) }
    val headline = stringResource(
        when (type) {
            SpotlightReminderType.WEEKLY -> R.string.spotlight_recap_headline_weekly
            SpotlightReminderType.MONTHLY -> R.string.spotlight_recap_headline_monthly
            SpotlightReminderType.YEARLY -> R.string.spotlight_recap_headline_yearly
        }
    )
    val cta = stringResource(
        when (type) {
            SpotlightReminderType.WEEKLY -> R.string.spotlight_recap_cta_weekly
            SpotlightReminderType.MONTHLY -> R.string.spotlight_recap_cta_monthly
            SpotlightReminderType.YEARLY -> R.string.spotlight_recap_cta_yearly
        }
    )
    val closeLabel = stringResource(R.string.spotlight_recap_close)

    MonopoDialogHost(
        closeLabel = closeLabel,
        horizontalPadding = 16.dp,
        verticalPadding = 16.dp,
        scrimTopAlpha = 0.54f,
        scrimBottomAlpha = 0.84f,
        useScaleEntrance = false,
        onDismiss = onDismiss,
    ) { maxWidth, maxHeight, entrance, _, leaveAndRun ->
        RecapSheet(
            kicker = stringResource(R.string.home_spotlight_title),
            periodLabel = periodLabel,
            headline = headline,
            subtitle = stringResource(R.string.spotlight_recap_subtitle),
            cta = cta,
            maybeLater = stringResource(R.string.spotlight_recap_maybe_later),
            closeLabel = closeLabel,
            preview = preview,
            entrance = entrance,
            maxHeight = maxHeight,
            maxWidth = maxWidth,
            onClose = { leaveAndRun(onDismiss) },
            onViewStory = { leaveAndRun(onViewStory) },
            timeRange = targetTimeRange,
        )
    }
}

@Composable
internal fun RecapSheet(
    kicker: String,
    periodLabel: String,
    headline: String,
    subtitle: String,
    cta: String,
    maybeLater: String,
    closeLabel: String,
    preview: SpotlightReminderPreview?,
    entrance: () -> Float = { 1f },
    maxHeight: Dp,
    onClose: () -> Unit,
    onViewStory: () -> Unit,
    timeRange: TimeRange = TimeRange.THIS_WEEK,
    onPaletteReady: ((RecapMeshPalette) -> Unit)? = null,
    maxWidth: Dp = 400.dp,
) {
    val compact = maxHeight < 620.dp || maxWidth < 340.dp
    val cornerRadius = if (compact) 26.dp else 30.dp
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }

    val urls = remember(preview?.artUrls) {
        preview?.artUrls
            .orEmpty()
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(3)
            .toList()
    }
    val extractedPalettes = remember(urls) { mutableStateMapOf<Int, ArtworkPalette>() }
    val paletteSnapshot = extractedPalettes.toMap()
    val dynamicPalette = remember(urls, paletteSnapshot, timeRange) {
        val ordered = urls.indices.mapNotNull { paletteSnapshot[it] }
        deriveRecapMeshPalette(ordered, timeRange)
    }

    LaunchedEffect(dynamicPalette, urls, paletteSnapshot.size) {
        if (urls.isEmpty() || paletteSnapshot.size >= urls.size) {
            onPaletteReady?.invoke(dynamicPalette)
        }
    }

    val targetMinHeight = if (compact) {
        (maxHeight * 0.86f).coerceAtMost(474.dp)
    } else {
        (maxHeight * 0.76f).coerceIn(500.dp, 576.dp)
    }.coerceAtMost(maxHeight)

    val rimBrush = remember {
        Brush.verticalGradient(
            0f to Color.White.copy(alpha = 0.28f),
            0.5f to Color.White.copy(alpha = 0.14f),
            1f to Color.White.copy(alpha = 0.10f),
        )
    }

    val scope = rememberCoroutineScope()

    Box(
        Modifier
            .widthIn(max = 400.dp)
            .fillMaxWidth()
            .heightIn(min = targetMinHeight, max = maxHeight)
            .shadow(
                elevation = 32.dp,
                shape = shape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = 0.72f),
                spotColor = Color.Black.copy(alpha = 0.85f),
            )
            .clip(shape)
            .border(1.dp, rimBrush, shape)
    ) {
        RecapMonopoBackdrop(palette = dynamicPalette)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = targetMinHeight)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = if (compact) 16.dp else 20.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // 1. Minimal editorial header: archival TEMPO SPOTLIGHT watermark + period label on left, close well on right.
            MonopoWatermarkHeader(
                watermark = kicker,
                subtitle = periodLabel,
                closeLabel = closeLabel,
                onClose = onClose,
            )

            // 2. Upper showcase: suspended crisp triad + elliptical floor shadow.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = if (compact) 10.dp else 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                TriadShowcase(
                    artUrls = urls,
                    progress = entrance,
                    compact = compact,
                    onArtDecoded = { slotIndex, image ->
                        scope.launch {
                            val palette = withContext(Dispatchers.Default) {
                                extractArtworkPalette(image)
                            }
                            if (palette != null) {
                                extractedPalettes[slotIndex] = palette
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (compact) 124.dp else 156.dp),
                )

                Spacer(Modifier.height(if (compact) 6.dp else 10.dp))

                Canvas(
                    modifier = Modifier
                        .width(if (compact) 156.dp else 184.dp)
                        .height(if (compact) 12.dp else 16.dp)
                ) {
                    drawOval(
                        brush = Brush.radialGradient(
                            colors = listOf(Color.Black.copy(alpha = 0.56f), Color.Transparent),
                            center = center,
                            radius = size.width * 0.5f,
                        )
                    )
                }
            }

            // 3. Lower museum placard separated by a 1dp hairline rule.
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                MonopoHorizonDivider(alpha = 0.16f)

                Spacer(Modifier.height(if (compact) 14.dp else 18.dp))

                Headline(
                    text = headline,
                    compact = compact,
                )

                Spacer(Modifier.height(if (compact) 8.dp else 10.dp))

                Text(
                    text = subtitle,
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = if (compact) 13.sp else 13.8.sp,
                    lineHeight = if (compact) 19.sp else 20.5.sp,
                    letterSpacing = 0.1.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(0.92f),
                )

                Spacer(Modifier.height(if (compact) 16.dp else 22.dp))

                NeoRecapPrimaryButton(
                    text = cta,
                    compact = compact,
                    onClick = onViewStory,
                )

                Spacer(Modifier.height(2.dp))

                MonopoMaybeLaterButton(
                    text = maybeLater,
                    onClick = onClose,
                    alpha = 0.70f,
                )
            }
        }
    }
}

@Composable
private fun Headline(
    text: String,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val available = constraints.maxWidth
        val fitted = remember(text, available, compact, density) {
            fitEditorialHeadlineSize(
                measurer = measurer,
                text = text,
                startSp = if (compact) 32f else 38f,
                minSp = 21f,
                preferSingleLine = true,
                lineHeightRatio = 1.06f,
                maxWidthPx = available,
            )
        }

        Text(
            text = text,
            softWrap = true,
            textAlign = TextAlign.Center,
            style = TextStyle(
                fontFamily = StorySerifFamily,
                fontStyle = FontStyle.Italic,
                fontWeight = FontWeight.Normal,
                fontSize = fitted.sp,
                lineHeight = (fitted * 1.06f).sp,
                letterSpacing = (-0.3).sp,
                color = Color(0xFFFFFDFC),
                shadow = Shadow(
                    color = Color.Black.copy(alpha = 0.36f),
                    offset = Offset(0f, 2f),
                    blurRadius = 10f,
                ),
            ),
            modifier = Modifier
                .fillMaxWidth()
                .semantics { heading() },
        )
    }
}

private data class TriadSlot(
    val size: Dp,
    val centerXFraction: Float,
    val topOffset: Dp,
    val rotation: Float,
    val cascade: Int,
    val artIndex: Int,
    val fallbackLabel: String,
)

private fun triadLayout(count: Int, scale: Float): List<TriadSlot> {
    fun slot(
        size: Float,
        centerX: Float,
        top: Float,
        rotation: Float,
        cascade: Int,
        artIndex: Int,
        label: String,
    ) = TriadSlot(size.dp * scale, centerX, top.dp * scale, rotation, cascade, artIndex, label)

    return when (count) {
        1 -> listOf(slot(140f, 0f, 4f, 0f, 0, 0, "TEMPO"))
        2 -> listOf(
            slot(112f, -0.18f, 14f, -8.5f, 1, 1, ""),
            slot(130f, 0.10f, 4f, 4.5f, 0, 0, "TEMPO"),
        )
        else -> listOf(
            slot(100f, -0.235f, 20f, -10.5f, 1, 1, ""),
            slot(100f, 0.235f, 20f, 10.5f, 1, 2, ""),
            slot(134f, 0f, 2f, 0f, 0, 0, "TEMPO"),
        )
    }
}

@Composable
private fun TriadShowcase(
    artUrls: List<String>,
    progress: () -> Float,
    compact: Boolean,
    onArtDecoded: (slotIndex: Int, image: Image) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scale = if (compact) 0.82f else 1f
    val slots = remember(artUrls.size, scale) {
        triadLayout(if (artUrls.isEmpty()) 3 else artUrls.size, scale)
    }

    BoxWithConstraints(modifier) {
        val width = maxWidth
        slots.forEach { slot ->
            key(slot.artIndex) {
                val corner = if (slot.cascade == 0) 20.dp * scale else 15.dp * scale
                val shape = remember(corner) { RoundedCornerShape(corner) }
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .offset(x = width * slot.centerXFraction, y = slot.topOffset)
                        .size(slot.size)
                        .graphicsLayer {
                            val local = triadProgress(progress(), slot.cascade)
                            alpha = local
                            translationY = (1f - local) * 20.dp.toPx()
                            scaleX = 0.93f + 0.07f * local
                            scaleY = scaleX
                            rotationZ = slot.rotation
                            shadowElevation = (if (slot.cascade == 0) 20.dp else 12.dp).toPx()
                            this.shape = shape
                            clip = true
                        }
                ) {
                    CrispSleeve(
                        artUrl = artUrls.getOrNull(slot.artIndex),
                        fallbackLabel = slot.fallbackLabel,
                        shape = shape,
                        isHero = slot.cascade == 0,
                        onImageReady = { image -> onArtDecoded(slot.artIndex, image) },
                    )
                }
            }
        }
    }
}

private fun triadProgress(progress: Float, cascade: Int): Float {
    val start = 0.08f + cascade * 0.16f
    return ((progress - start) / 0.50f).coerceIn(0f, 1f)
}

@Composable
private fun CrispSleeve(
    artUrl: String?,
    fallbackLabel: String,
    shape: Shape,
    isHero: Boolean,
    onImageReady: (Image) -> Unit,
) {
    val hasArt = !artUrl.isNullOrBlank()
    val fontScale = LocalDensity.current.fontScale.coerceIn(1f, 2f)

    Box(
        Modifier
            .fillMaxSize()
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF1D171A), Color(0xFF0B090A))
                )
            )
    ) {
        // Blind-debossed archival fallback; stripped from semantics whenever cover art is supplied.
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(if (hasArt) Modifier.clearAndSetSemantics {} else Modifier)
                .padding(12.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.12f)))
            if (fallbackLabel.isNotEmpty()) {
                Text(
                    text = fallbackLabel,
                    color = Color.White.copy(alpha = 0.36f),
                    fontSize = if (isHero) 11.sp else 10.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (2.4f / fontScale).sp,
                    maxLines = 1,
                )
            } else {
                Spacer(Modifier.height(1.dp))
            }
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(Modifier.fillMaxWidth(0.62f).height(1.dp).background(Color.White.copy(alpha = 0.10f)))
                Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.12f)))
            }
        }

        if (hasArt) {
            CachedAsyncImage(
                imageUrl = artUrl!!,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                targetSizeDp = 240,
                allowHardware = false,
                onSuccess = { state -> onImageReady(state.result.image) },
            )
        }

        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.62f to Color.Transparent,
                        1.0f to Color.Black.copy(alpha = 0.28f),
                    )
                )
        )
        Box(
            Modifier
                .fillMaxSize()
                .border(
                    width = 1.dp,
                    color = Color.White.copy(alpha = if (isHero) 0.36f else 0.22f),
                    shape = shape,
                )
        )
    }
}

private fun extractArtworkPalette(image: Image): ArtworkPalette? {
    if (image is BitmapImage) {
        val bmp = image.bitmap
        if (bmp.isRecycled) return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && bmp.config == Bitmap.Config.HARDWARE) {
            val copy = runCatching { bmp.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull() ?: return null
            return try {
                ArtworkPalette.from(copy)
            } finally {
                if (!copy.isRecycled) copy.recycle()
            }
        }
        return runCatching { ArtworkPalette.from(bmp) }.getOrNull()
    }
    val w = if (image.width > 0) image.width.coerceAtMost(32) else 32
    val h = if (image.height > 0) image.height.coerceAtMost(32) else 32
    val temp = runCatching { image.toBitmap(w, h) }.getOrNull() ?: return null
    return try {
        ArtworkPalette.from(temp)
    } finally {
        if (!temp.isRecycled) temp.recycle()
    }
}

private fun recapPeriodLabel(context: Context, timeRange: TimeRange): String {
    val label = SpotlightPeriodFormatter.periodLabel(context, timeRange)
    if (timeRange != TimeRange.THIS_WEEK) return label
    return label
        .replace(" - ", " — ")
        .replace(Regex("(?<=\\d)-(?=\\d)"), " — ")
}

@Preview(name = "Recap — weekly", widthDp = 392, heightDp = 812, showBackground = true)
@Preview(name = "Recap — monthly", widthDp = 392, heightDp = 812, showBackground = true)
@Preview(name = "Recap — yearly", widthDp = 392, heightDp = 812, showBackground = true)
@Preview(name = "Recap — small phone", widthDp = 320, heightDp = 640, showBackground = true)
@Composable
private fun SpotlightRecapSheetPreview() {
    TempoTheme {
        PreviewStage {
            RecapSheet(
                kicker = "Tempo Spotlight",
                periodLabel = "Nov 9 — 15",
                headline = "Your week, on repeat.",
                subtitle = "Your favorite tracks, top artists and listening highlights are ready.",
                cta = "Explore your week",
                maybeLater = "Maybe later",
                closeLabel = "Close",
                preview = SpotlightReminderPreview(),
                entrance = { 1f },
                maxHeight = 760.dp,
                onClose = {},
                onViewStory = {},
                timeRange = TimeRange.THIS_WEEK,
            )
        }
    }
}

@Composable
private fun PreviewStage(content: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(TempoDarkBackground)
            .padding(horizontal = 16.dp, vertical = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}
