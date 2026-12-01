package me.avinas.tempo.ui.spotlight

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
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
import me.avinas.tempo.ui.components.LocalInCaptureContext
import me.avinas.tempo.ui.components.MusicNotePlaceholder
import me.avinas.tempo.ui.theme.StorySerifFamily
import me.avinas.tempo.ui.theme.rememberReducedMotion
import java.text.NumberFormat
import java.util.Locale

// Set by SpotlightStoryScreen's pager so pages can skip entrance choreography on re-visit.
val LocalStorySeenPages = compositionLocalOf<SnapshotStateMap<String, Boolean>?> { null }
val LocalStoryPageId = compositionLocalOf<String?> { null }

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
    val heightScale = (maxHeight.value / 800f).coerceIn(0.75f, 1.18f)
    val widthScale = (maxWidth.value / 360f).coerceIn(0.85f, 1.25f)
    val scale = minOf(heightScale, widthScale)

    return remember(scale, heightScale, maxHeight, maxWidth, cardFrame) {
        SpotlightDimens(
            scale = scale,
            screenTopPadding = cardFrame?.top ?: (maxHeight * 0.115f).coerceAtLeast(76.dp),
            screenBottomPadding = cardFrame?.bottom ?: (maxHeight * 0.17f).coerceAtLeast(136.dp),
            horizontalPadding = (22.dp * widthScale).coerceIn(16.dp, 28.dp),
            spacerSmall = (maxHeight * 0.014f).coerceAtLeast(8.dp),
            spacerMedium = (maxHeight * 0.024f).coerceAtLeast(14.dp),
            spacerLarge = (maxHeight * 0.042f).coerceAtLeast(24.dp),
            textDisplay = (84f * scale).sp,
            textHeadline = (31f * scale).sp,
            textTitle = (23f * scale).sp,
            textBody = (15.5f * scale).coerceAtLeast(13f).sp,
            textLabel = (12f * scale).coerceAtLeast(11f).sp,
            imageMain = (minOf(maxHeight * 0.24f, maxWidth * 0.56f)).coerceIn(148.dp, 240.dp),
            imageList = (maxHeight * 0.056f).coerceIn(38.dp, 52.dp),
            imageGrid = (maxHeight * 0.036f).coerceIn(26.dp, 34.dp),
            bubbleMain = (minOf(maxHeight * 0.25f, maxWidth * 0.52f)).coerceIn(160.dp, 236.dp),
            cardCornerRadius = (20.dp * scale).coerceIn(14.dp, 24.dp),
            gridSpacing = 7.dp,
        )
    }
}

/**
 * Staggered entrance animation that keeps the child measured in place from frame 0,
 * preventing vertical layout jumps inside SpaceBetween / Centered columns while
 * honoring capture mode, static share previews, re-visits, and reduced motion.
 */
@Composable
fun EnterAnimation(
    delay: Int = 0,
    content: @Composable () -> Unit,
) {
    val skip = shouldSkipStoryMotion()
    if (skip) {
        content()
        return
    }

    val density = LocalDensity.current
    val initialTranslationPx = with(density) { 18.dp.toPx() }
    val alphaAnim = remember { Animatable(0f) }
    val offsetAnim = remember { Animatable(initialTranslationPx) }

    LaunchedEffect(Unit) {
        delay((delay + 40).toLong())
        launch {
            alphaAnim.animateTo(1f, tween(durationMillis = 380, easing = FastOutSlowInEasing))
        }
        launch {
            offsetAnim.animateTo(0f, tween(durationMillis = 420, easing = FastOutSlowInEasing))
        }
    }

    Box(
        modifier = Modifier.graphicsLayer {
            alpha = alphaAnim.value
            translationY = offsetAnim.value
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
            .border(borderWidth, borderColor, shape)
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
        lerp(Color.White, adapted, 0.08f).copy(alpha = 0.85f) to adapted.copy(alpha = 0.25f)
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
    Text(
        text = text,
        style = MaterialTheme.typography.titleLarge.copy(fontSize = dimens.textTitle),
        fontWeight = FontWeight.Bold,
        color = storyInk(0.86f),
        textAlign = TextAlign.Center,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

@Composable
internal fun StoryNarrativeQuote(
    text: String,
    dimens: SpotlightDimens,
    modifier: Modifier = Modifier,
    maxLines: Int = 3,
    textAlign: TextAlign = TextAlign.Center,
) {
    Text(
        text = text,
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
