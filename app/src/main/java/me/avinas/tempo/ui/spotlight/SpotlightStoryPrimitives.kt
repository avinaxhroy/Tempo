package me.avinas.tempo.ui.spotlight

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.avinas.tempo.R
import me.avinas.tempo.ui.components.CachedAsyncImage
import me.avinas.tempo.ui.components.FitToHeight
import me.avinas.tempo.ui.components.LocalInCaptureContext
import me.avinas.tempo.ui.components.MusicNotePlaceholder
import me.avinas.tempo.ui.theme.StorySerifFamily
import me.avinas.tempo.ui.theme.rememberReducedMotion
import java.text.NumberFormat
import java.util.Locale

// Set by SpotlightStoryScreen's pager so pages can skip entrance choreography on re-visit,
// wait for visibility before entering, and pause infinite loops while held/sharing/backgrounded.
val LocalStorySeenPages = compositionLocalOf<SnapshotStateMap<String, Boolean>?> { null }
val LocalStoryPageId = compositionLocalOf<String?> { null }
val LocalStoryMotionPaused = compositionLocalOf { false }
val LocalStoryPageActive = compositionLocalOf { true }

@Composable
fun isStoryPageSeen(): Boolean {
    val seenMap = LocalStorySeenPages.current ?: return false
    val id = LocalStoryPageId.current ?: return false
    return seenMap[id] == true
}

@Composable
internal fun shouldSkipStoryMotion(): Boolean =
    LocalInCaptureContext.current ||
        LocalStoryStaticPreview.current ||
        isStoryPageSeen() ||
        rememberReducedMotion()

@Composable
internal fun shouldPauseStoryLoop(): Boolean =
    LocalStoryMotionPaused.current ||
        LocalInCaptureContext.current ||
        LocalStoryStaticPreview.current ||
        rememberReducedMotion()

@Composable
internal fun formatStoryPercent(value: Int): String =
    stringResource(R.string.story_percent_format, value)

@Composable
internal fun formatStoryRank(rank: Int): String =
    stringResource(R.string.story_rank_hash, rank)

internal fun formatStoryInteger(value: Int): String =
    NumberFormat.getIntegerInstance(Locale.getDefault()).format(value)

internal fun formatStoryLong(value: Long): String =
    NumberFormat.getIntegerInstance(Locale.getDefault()).format(value)

internal fun formatStoryDuration(context: Context, totalTimeMs: Long): String {
    if (totalTimeMs in 1L..59_999L) {
        return context.getString(R.string.share_time_less_than_minute)
    }
    return formatStoryMinutes(context, (totalTimeMs / 60_000L).toInt())
}

internal fun formatStoryMinutes(context: Context, totalMinutes: Int): String {
    val safeMins = totalMinutes.coerceAtLeast(0)
    val hours = safeMins / 60
    val mins = safeMins % 60
    return if (hours > 0) {
        context.getString(R.string.spotlight_time_hours, hours, mins)
    } else {
        context.getString(R.string.spotlight_time_minutes, mins)
    }
}

data class SpotlightDimens(
    val scale: Float,
    val screenTopPadding: Dp,
    val screenBottomPadding: Dp,
    val horizontalPadding: Dp,
    val contentMaxWidth: Dp,
    val usableHeight: Dp,
    val usableWidth: Dp,
    val isCompactHeight: Boolean,
    val isCompactWidth: Boolean,
    val isExpandedWidth: Boolean,
    val spacerSmall: Dp,
    val spacerMedium: Dp,
    val spacerLarge: Dp,
    val textDisplay: TextUnit,
    val textHeadline: TextUnit,
    val textTitle: TextUnit,
    val textBody: TextUnit,
    val textLabel: TextUnit,
    val imageMain: Dp,
    val imageList: Dp,
    val imageGrid: Dp,
    val bubbleMain: Dp,
    val cardCornerRadius: Dp,
    val gridSpacing: Dp,
)

@Composable
fun rememberSpotlightDimens(
    maxHeight: Dp,
    maxWidth: Dp = 360.dp,
): SpotlightDimens {
    val cardFrame = LocalStoryCardFrame.current
    val topPad = cardFrame?.top ?: (maxHeight * if (maxHeight < 640.dp) 0.095f else 0.115f).coerceIn(48.dp, 96.dp)
    val bottomPad = cardFrame?.bottom ?: (maxHeight * if (maxHeight < 640.dp) 0.135f else 0.17f).coerceIn(64.dp, 148.dp)
    val usableHeight = (maxHeight - topPad - bottomPad).coerceAtLeast(240.dp)
    val constrainedWidth = minOf(maxWidth, if (maxWidth >= 600.dp) 536.dp else 520.dp)
    val hPad = (20.dp * (constrainedWidth.value / 360f)).coerceIn(14.dp, 28.dp)
    val usableWidth = (constrainedWidth - hPad * 2).coerceAtLeast(240.dp)

    val heightScale = (usableHeight.value / 592f).coerceIn(0.60f, 1.30f)
    val widthScale = (usableWidth.value / 316f).coerceIn(0.84f, 1.28f)
    val scale = minOf(heightScale, widthScale)
    val isCompactHeight = usableHeight < 465.dp
    val isCompactWidth = maxWidth < 340.dp
    val isExpandedWidth = maxWidth >= 560.dp
    val maxHeroWidthBound = usableWidth * 0.56f
    val maxHeroHeightBound = usableHeight * 0.32f

    return remember(
        scale,
        topPad,
        bottomPad,
        hPad,
        usableHeight,
        usableWidth,
        isCompactHeight,
        isCompactWidth,
        isExpandedWidth,
        maxHeroWidthBound,
        maxHeroHeightBound,
    ) {
        SpotlightDimens(
            scale = scale,
            screenTopPadding = topPad,
            screenBottomPadding = bottomPad,
            horizontalPadding = hPad,
            contentMaxWidth = if (maxWidth >= 600.dp) 536.dp else 500.dp,
            usableHeight = usableHeight,
            usableWidth = usableWidth,
            isCompactHeight = isCompactHeight,
            isCompactWidth = isCompactWidth,
            isExpandedWidth = isExpandedWidth,
            spacerSmall = (usableHeight * 0.018f).coerceIn(5.dp, 14.dp),
            spacerMedium = (usableHeight * 0.030f).coerceIn(8.dp, 22.dp),
            spacerLarge = (usableHeight * 0.050f).coerceIn(12.dp, 36.dp),
            textDisplay = (82f * scale).coerceIn(48f, 98f).sp,
            textHeadline = (31f * scale).coerceIn(22f, 38f).sp,
            textTitle = (22f * scale).coerceIn(16f, 27f).sp,
            textBody = (15.5f * scale).coerceIn(12.5f, 18.5f).sp,
            textLabel = (12f * scale).coerceIn(11f, 14f).sp,
            imageMain = minOf(maxHeroHeightBound, maxHeroWidthBound).coerceIn(104.dp, 240.dp),
            imageList = (usableHeight * 0.072f).coerceIn(30.dp, 52.dp),
            imageGrid = (usableHeight * 0.044f).coerceIn(22.dp, 34.dp),
            bubbleMain = minOf(usableHeight * 0.34f, usableWidth * 0.62f).coerceIn(124.dp, 238.dp),
            cardCornerRadius = (18.dp * scale).coerceIn(12.dp, 24.dp),
            gridSpacing = if (isCompactHeight) 5.dp else 7.dp,
        )
    }
}

/**
 * Centers story slides within a readable editorial max-width column across tablets while
 * keeping compact screens (< [minNaturalHeight]) safe from vertical clipping via [FitToHeight].
 */
@Composable
internal fun ResponsiveStoryStage(
    dimens: SpotlightDimens,
    minNaturalHeight: Dp = 445.dp,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.(isCompactFallback: Boolean) -> Unit,
) {
    val compactFallback = dimens.usableHeight < minNaturalHeight
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(
                top = dimens.screenTopPadding,
                start = dimens.horizontalPadding,
                end = dimens.horizontalPadding,
                bottom = dimens.screenBottomPadding,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (compactFallback) {
            FitToHeight(modifier = Modifier.widthIn(max = dimens.contentMaxWidth).fillMaxWidth()) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    content(true)
                }
            }
        } else {
            Column(
                modifier = Modifier.widthIn(max = dimens.contentMaxWidth).fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                content(false)
            }
        }
    }
}

/** Solid high-contrast editorial plaque (warm ivory on dark backdrops, obsidian ink on light paper). */
@Composable
internal fun StorySolidPlaque(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(18.dp),
    backgroundColor: Color = LocalStoryInk.current.plaqueBackground,
    contentColor: Color = LocalStoryInk.current.plaqueContent,
    borderColor: Color = Color.Transparent,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable (inkColor: Color) -> Unit,
) {
    Box(
        modifier = modifier
            .clip(shape)
            .background(backgroundColor, shape)
            .then(
                if (borderColor != Color.Transparent) Modifier.border(1.dp, borderColor, shape) else Modifier
            )
            .padding(contentPadding),
        contentAlignment = contentAlignment,
    ) {
        content(contentColor)
    }
}

/** Clean opaque matte gallery / ticket card without semi-transparent glass fog. */
@Composable
internal fun StoryMatteCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(18.dp),
    backgroundColor: Color = LocalStoryInk.current.matteSurface,
    borderColor: Color = LocalStoryInk.current.matteBorder,
    borderWidth: Dp = 1.dp,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .clip(shape)
            .background(backgroundColor, shape)
            .then(
                if (borderWidth > 0.dp && borderColor != Color.Transparent) {
                    Modifier.border(borderWidth, borderColor, shape)
                } else {
                    Modifier
                }
            )
            .padding(contentPadding),
        contentAlignment = contentAlignment,
    ) {
        content()
    }
}

/** Crisp architectural wireframe frame with transparent interior and thin hairline border. */
@Composable
internal fun StoryOutlinedFrame(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(18.dp),
    borderColor: Color = LocalStoryInk.current.hairline,
    borderWidth: Dp = 1.2.dp,
    backgroundColor: Color = Color.Transparent,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .clip(shape)
            .then(
                if (backgroundColor != Color.Transparent) Modifier.background(backgroundColor, shape) else Modifier
            )
            .border(borderWidth, borderColor, shape)
            .padding(contentPadding),
        contentAlignment = contentAlignment,
    ) {
        content()
    }
}

/** Solid jewel-toned accent pill with WCAG high-contrast ink. */
@Composable
internal fun StorySolidPill(
    darkAccent: Color,
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = 14.dp,
    verticalPadding: Dp = 6.dp,
    content: @Composable (contentColor: Color) -> Unit,
) {
    val (bg, fg) = LocalStoryInk.current.solidBadgeColors(darkAccent)
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        contentAlignment = Alignment.Center,
    ) {
        content(fg)
    }
}

/** Editorial horizontal hairline rule. */
@Composable
internal fun StoryHairlineRule(
    modifier: Modifier = Modifier,
    color: Color = LocalStoryInk.current.hairline,
    thickness: Dp = 1.dp,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(thickness)
            .background(color),
    )
}

/** Classic left-bar editorial pull-quote block (replaces generic boxy quote frames). */
@Composable
internal fun StoryPullQuoteBlock(
    accentColor: Color,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val adapted = storyAdaptiveAccent(accentColor)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .heightIn(min = 32.dp)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .fillMaxHeight()
                .padding(vertical = 2.dp)
                .clip(RoundedCornerShape(50))
                .background(adapted),
        )
        Spacer(modifier = Modifier.width(14.dp))
        Box(modifier = Modifier.weight(1f)) {
            content()
        }
    }
}

/**
 * Staggered entrance animation that keeps the child measured in place from frame 0,
 * triggers only once the slide becomes visible, and honors capture mode, static previews,
 * re-visits, and reduced motion.
 */
@Composable
fun EnterAnimation(
    delay: Int = 0,
    travelDp: Dp = 10.dp,
    durationMs: Int = 300,
    scaleFrom: Float = 1f,
    content: @Composable () -> Unit,
) {
    val skip = shouldSkipStoryMotion()
    if (skip) {
        content()
        return
    }

    val isPageActive = LocalStoryPageActive.current
    var hasStarted by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val initialTranslationPx = with(density) { travelDp.toPx() }
    val alphaAnim = remember { Animatable(0f) }
    val offsetAnim = remember { Animatable(initialTranslationPx) }
    val scaleAnim = remember { Animatable(scaleFrom) }

    LaunchedEffect(isPageActive) {
        if (!isPageActive || hasStarted) return@LaunchedEffect
        hasStarted = true
        delay((delay.coerceAtMost(420) + 20).toLong())
        launch {
            alphaAnim.animateTo(1f, tween(durationMillis = durationMs, easing = FastOutSlowInEasing))
        }
        launch {
            offsetAnim.animateTo(0f, tween(durationMillis = durationMs, easing = FastOutSlowInEasing))
        }
        if (scaleFrom != 1f) {
            launch {
                scaleAnim.animateTo(1f, tween(durationMillis = durationMs, easing = FastOutSlowInEasing))
            }
        }
    }

    Box(
        modifier = Modifier.graphicsLayer {
            alpha = alphaAnim.value
            translationY = offsetAnim.value
            if (scaleFrom != 1f) {
                scaleX = scaleAnim.value
                scaleY = scaleAnim.value
            }
        },
    ) {
        content()
    }
}

@Composable
internal fun StorySurfaceCard(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(20.dp),
    backgroundColor: Color = storySurface(),
    borderColor: Color = storyBorder(),
    borderWidth: Dp = 1.dp,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    contentAlignment: Alignment = Alignment.Center,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .clip(shape)
            .background(backgroundColor, shape)
            .then(
                if (borderWidth > 0.dp && borderColor != Color.Transparent) {
                    Modifier.border(borderWidth, borderColor, shape)
                } else {
                    Modifier
                }
            )
            .padding(contentPadding),
        contentAlignment = contentAlignment,
    ) {
        content()
    }
}

@Composable
internal fun storyTintedCardColors(accent: Color): Pair<Color, Color> {
    val dark = isStoryDark()
    return if (dark) {
        accent.copy(alpha = 0.13f) to accent.copy(alpha = 0.30f)
    } else {
        val adapted = storyAdaptiveAccent(accent)
        lerp(Color.White, adapted, 0.08f) to adapted.copy(alpha = 0.28f)
    }
}

@Composable
internal fun StoryAccentPill(
    darkAccent: Color,
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = 16.dp,
    verticalPadding: Dp = 7.dp,
    content: @Composable (contentColor: Color) -> Unit,
) {
    val (bg, border, fg) = LocalStoryInk.current.pillColors(darkAccent)
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(50))
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        contentAlignment = Alignment.Center,
    ) {
        content(fg)
    }
}

@Composable
internal fun StorySectionHeader(
    text: String,
    dimens: SpotlightDimens,
    modifier: Modifier = Modifier,
) {
    val headerWeight = LocalStoryInk.current.headlineWeight ?: FontWeight.Bold
    Text(
        text = text,
        style = MaterialTheme.typography.titleLarge.copy(fontSize = dimens.textTitle),
        fontWeight = headerWeight,
        color = storyInk(0.86f),
        textAlign = TextAlign.Center,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

private fun preventWidowWord(text: String): String {
    val trimmed = text.trimEnd()
    val lastSpace = trimmed.lastIndexOf(' ')
    if (lastSpace <= 0) return text
    val tail = trimmed.substring(lastSpace + 1)
    if (tail.length <= 12 && '\u00A0' !in tail && !trimmed.substring(0, lastSpace).endsWith('\n')) {
        return trimmed.substring(0, lastSpace) + '\u00A0' + tail
    }
    return text
}

@Composable
internal fun StoryNarrativeQuote(
    text: String,
    dimens: SpotlightDimens,
    modifier: Modifier = Modifier,
    maxLines: Int = 3,
    textAlign: TextAlign = TextAlign.Center,
) {
    val displayText = remember(text) { preventWidowWord(text) }
    Text(
        text = displayText,
        style = MaterialTheme.typography.bodyLarge.copy(
            fontFamily = StorySerifFamily,
            fontStyle = FontStyle.Italic,
            fontSize = (dimens.textBody.value * 1.18f).coerceAtLeast(16f).sp,
            lineHeight = (dimens.textBody.value * 1.45f).coerceAtLeast(20f).sp,
        ),
        color = storyInk(0.84f),
        textAlign = textAlign,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

@Composable
internal fun AutoFitStoryText(
    text: String,
    maxFontSize: TextUnit,
    modifier: Modifier = Modifier,
    baseStyle: TextStyle = MaterialTheme.typography.displayLarge,
    color: Color = storyInk(),
    fontWeight: FontWeight = FontWeight.Bold,
    fontStyle: FontStyle? = null,
    textAlign: TextAlign = TextAlign.Center,
    lineHeightFactor: Float = 1.12f,
    minFontSize: TextUnit = 14.sp,
    maxLines: Int = 2,
) {
    Text(
        text = text,
        modifier = modifier,
        color = color,
        fontStyle = fontStyle,
        fontWeight = fontWeight,
        textAlign = textAlign,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        autoSize = TextAutoSize.StepBased(
            minFontSize = minFontSize,
            maxFontSize = maxFontSize,
            stepSize = 1.sp,
        ),
        style = baseStyle.copy(
            fontSize = maxFontSize,
            lineHeight = (maxFontSize.value * lineHeightFactor).sp,
        ),
    )
}

@Composable
internal fun ListCover(imageUrl: String?, size: Dp, shape: Shape) {
    val placeholderTint = storyInk(0.55f)
    val placeholderBg = storySurface()
    CachedAsyncImage(
        imageUrl = imageUrl,
        contentDescription = null,
        modifier = Modifier.size(size).clip(shape),
        contentScale = ContentScale.Crop,
        allowHardware = false,
        placeholder = {
            MusicNotePlaceholder(
                modifier = Modifier.size(size).clip(shape).background(placeholderBg),
                tint = placeholderTint,
            )
        },
        error = {
            MusicNotePlaceholder(
                modifier = Modifier.size(size).clip(shape).background(placeholderBg),
                tint = placeholderTint,
            )
        },
    )
}

@Composable
internal fun HeroCoverWithFallback(
    imageUrl: String?,
    size: Dp,
    shape: Shape,
    borderWidth: Dp,
    borderColor: Color,
    placeholderModifier: Modifier = Modifier,
    blurRadius: Dp? = null,
) {
    val placeholderTint = storyInk(0.6f)
    val placeholderBg = storySurface()
    val borderMod = Modifier
        .size(size)
        .clip(shape)
        .border(borderWidth, borderColor, shape)

    if (imageUrl.isNullOrBlank()) {
        Box(
            modifier = borderMod.background(placeholderBg).then(placeholderModifier),
            contentAlignment = Alignment.Center,
        ) {
            MusicNotePlaceholder(
                modifier = Modifier.fillMaxSize(),
                tint = placeholderTint,
            )
        }
    } else {
        CachedAsyncImage(
            imageUrl = imageUrl,
            contentDescription = null,
            modifier = borderMod,
            contentScale = ContentScale.Crop,
            allowHardware = false,
            blurRadius = blurRadius,
            placeholder = {
                MusicNotePlaceholder(
                    modifier = Modifier.fillMaxSize().then(placeholderModifier),
                    tint = placeholderTint,
                )
            },
            error = {
                MusicNotePlaceholder(
                    modifier = Modifier.fillMaxSize().then(placeholderModifier),
                    tint = placeholderTint,
                )
            },
        )
    }
}
