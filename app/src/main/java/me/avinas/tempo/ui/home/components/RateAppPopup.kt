package me.avinas.tempo.ui.home.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.avinas.tempo.R
import me.avinas.tempo.ui.components.MonopoDialogHost
import me.avinas.tempo.ui.components.MonopoHorizonDivider
import me.avinas.tempo.ui.components.MonopoMaybeLaterButton
import me.avinas.tempo.ui.components.MonopoWatermarkHeader
import me.avinas.tempo.ui.components.NeoRecapPrimaryButton
import me.avinas.tempo.ui.components.RecapMeshPalette
import me.avinas.tempo.ui.components.RecapMonopoBackdrop
import me.avinas.tempo.ui.components.fitEditorialHeadlineSize
import me.avinas.tempo.ui.theme.StorySerifFamily
import me.avinas.tempo.ui.theme.TempoAccentBright
import me.avinas.tempo.ui.theme.TempoDarkBackground
import me.avinas.tempo.ui.theme.TempoPrimary
import me.avinas.tempo.ui.theme.TempoTheme

// Dusty Rose & Warm Amber atmospheric mesh tuned for `rate_starboy`:
// deep rose-obsidian base + lower-right warm amber lobe catching the star cushion.
private val RateMonopoPalette = RecapMeshPalette(
    base = Color(0xFF090507),
    primary = Color(0xFF7D3B56),
    secondary = Color(0xFFA65E79),
    glow = Color(0xFFD2894E),
)

private val RateStarHaloGlow = Color(0xFFFFC870)

/** The star-cushion portrait: 1239 x 1269, so the box tracks the art's aspect. */
private const val ART_ASPECT = 1269f / 1239f

/**
 * Play Store review prompt (`P2 · Golden Split`).
 *
 * Floating medium card coated in Tempo's 35mm-grained Dusty Rose & Warm Amber
 * Monopo field: archival `TEMPO · GOOGLE PLAY` watermark and tactile close well
 * at top, non-overlapping golden-split editorial typography + grounded `Starboy`
 * above a 1dp horizon shelf, and the moulded neo-skeuomorphic Ivory CTA below.
 * Keeps the card visible with spinner state while Play Review IPC launches,
 * blocking premature dismissal until [onRate] completes.
 */
@Composable
fun RateAppPopup(
    onDismiss: () -> Unit,
    onRate: () -> Unit,
    isSubmitting: Boolean = false
) {
    val closeLabel = stringResource(R.string.rate_close)

    MonopoDialogHost(
        canDismiss = !isSubmitting,
        closeLabel = closeLabel,
        horizontalPadding = 18.dp,
        verticalPadding = 20.dp,
        scrimTopAlpha = 0.56f,
        scrimBottomAlpha = 0.85f,
        useScaleEntrance = true,
        onDismiss = onDismiss,
    ) { maxWidth, maxHeight, entrance, isLeaving, leaveAndRun ->
        ReviewCard(
            compact = maxHeight < 620.dp || maxWidth < 340.dp,
            maxHeight = maxHeight,
            entrance = entrance(),
            isSubmitting = isSubmitting,
            onRate = { if (!isSubmitting && !isLeaving) onRate() },
            onDismiss = { if (!isSubmitting && !isLeaving) leaveAndRun(onDismiss) },
        )
    }
}

/**
 * The card itself, without the dialog window: the preview and the screenshot test
 * both render this directly, so what a designer reviews is what the device draws.
 */
@Composable
internal fun ReviewCard(
    compact: Boolean,
    maxHeight: Dp,
    entrance: Float,
    isSubmitting: Boolean,
    onRate: () -> Unit,
    onDismiss: () -> Unit
) {
    val cornerRadius = if (compact) 26.dp else 30.dp
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val rim = remember {
        Brush.verticalGradient(
            0f to Color.White.copy(alpha = 0.28f),
            0.42f to TempoAccentBright.copy(alpha = 0.22f),
            1f to Color.White.copy(alpha = 0.10f)
        )
    }

    Box(
        modifier = Modifier
            .widthIn(max = 400.dp)
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            .shadow(
                elevation = 28.dp,
                shape = shape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = 0.62f),
                spotColor = Color.Black.copy(alpha = 0.78f)
            )
            .clip(shape)
            .border(1.dp, rim, shape)
    ) {
        RecapMonopoBackdrop(palette = RateMonopoPalette)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = if (compact) 18.dp else 20.dp)
                .padding(top = if (compact) 16.dp else 18.dp, bottom = if (compact) 10.dp else 12.dp)
        ) {
            // 1. Minimal archival header: tracked watermark left, tactile close well right.
            MonopoWatermarkHeader(
                watermark = stringResource(R.string.rate_watermark),
                closeLabel = stringResource(R.string.rate_close),
                onClose = onDismiss,
                closeEnabled = !isSubmitting,
            )

            Spacer(Modifier.height(if (compact) 12.dp else 14.dp))

            // 2. Golden Split hero: non-overlapping left copy + unclipped right Starboy on ground shadow.
            Hero(
                compact = compact,
                entrance = entrance,
                headline = stringResource(R.string.rate_enjoying),
                body = stringResource(R.string.rate_message)
            )

            Spacer(Modifier.height(if (compact) 10.dp else 12.dp))

            // 3. Horizon shelf rule + Spotlight-matched neo-skeuomorphic CTA footer.
            MonopoHorizonDivider(alpha = 0.15f)

            Spacer(Modifier.height(if (compact) 14.dp else 16.dp))

            NeoRecapPrimaryButton(
                text = stringResource(R.string.rate_cta_review),
                compact = compact,
                enabled = !isSubmitting,
                isLoading = isSubmitting,
                loadingLabel = stringResource(R.string.rate_submitting),
                onClick = onRate
            )

            Spacer(Modifier.height(2.dp))

            MonopoMaybeLaterButton(
                text = stringResource(R.string.rate_maybe_later),
                onClick = onDismiss,
                enabled = !isSubmitting,
                alpha = 0.68f,
            )
        }
    }
}

/**
 * Copy on the left, the portrait on the right, both bottom-aligned along the horizon
 * floor without overlap so large font scales or narrow viewports never clip art.
 */
@Composable
private fun Hero(
    compact: Boolean,
    entrance: Float,
    headline: String,
    body: String
) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val gap = if (compact) 8.dp else 10.dp
        val targetArt = (maxWidth * (if (compact) 0.43f else 0.47f)).coerceIn(92.dp, 150.dp)
        val maxArtAllowed = ((maxWidth - gap) * 0.48f).coerceAtLeast(0.dp)
        val artWidth = targetArt.coerceAtMost(maxArtAllowed)
        val artHeight = artWidth * ART_ASPECT
        val copyWidth = (maxWidth - artWidth - gap).coerceAtLeast(0.dp)

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom
        ) {
            Column(
                modifier = Modifier
                    .width(copyWidth)
                    .padding(bottom = 4.dp)
            ) {
                Headline(
                    text = headline,
                    width = copyWidth,
                    compact = compact
                )
                Spacer(Modifier.height(if (compact) 6.dp else 8.dp))
                Text(
                    text = body,
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = if (compact) 12.sp else 12.5.sp,
                    lineHeight = if (compact) 17.5.sp else 18.5.sp,
                    letterSpacing = 0.1.sp
                )
            }

            Spacer(Modifier.width(gap))

            Box(
                modifier = Modifier.size(artWidth, artHeight),
                contentAlignment = Alignment.BottomCenter
            ) {
                Portrait(entrance = entrance)
            }
        }
    }
}

@Composable
private fun Headline(
    text: String,
    width: Dp,
    compact: Boolean
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val widthPx = with(density) { width.roundToPx() }
    val fit = remember(text, widthPx, compact, density) {
        fitEditorialHeadlineSize(
            measurer = measurer,
            text = text,
            startSp = if (compact) 34f else 38f,
            minSp = 21f,
            preferSingleLine = false,
            lineHeightRatio = 0.96f,
            maxWidthPx = widthPx,
        )
    }

    Text(
        text = text,
        softWrap = true,
        style = TextStyle(
            fontFamily = StorySerifFamily,
            fontStyle = FontStyle.Italic,
            fontWeight = FontWeight.Normal,
            fontSize = fit.sp,
            lineHeight = (fit * 0.96f).sp,
            letterSpacing = (-0.3).sp,
            color = Color(0xFFFFFDFC),
            shadow = Shadow(
                color = Color.Black.copy(alpha = 0.34f),
                offset = Offset(0f, 2f),
                blurRadius = 10f
            )
        ),
        modifier = Modifier
            .fillMaxWidth()
            .semantics { heading() }
    )
}

/**
 * Unclipped `rate_starboy` seated strictly within its box on a warm starlight halo
 * and dark elliptical ground shadow along the bottom edge.
 */
@Composable
private fun Portrait(entrance: Float) {
    val lift = 14.dp * (1f - entrance)

    Canvas(
        Modifier
            .fillMaxSize()
            .graphicsLayer { translationY = lift.toPx() }
    ) {
        if (size.width <= 1f || size.height <= 1f) return@Canvas

        // Warm cushion ambient glow integrating Starboy's yellow pillow into the mesh.
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    RateStarHaloGlow.copy(alpha = 0.30f * entrance),
                    TempoPrimary.copy(alpha = 0.12f * entrance),
                    Color.Transparent
                ),
                center = Offset(size.width * 0.50f, size.height * 0.58f),
                radius = (size.width * 0.56f).coerceAtLeast(1f)
            ),
            radius = size.width * 0.56f,
            center = Offset(size.width * 0.50f, size.height * 0.58f)
        )

        val poolHeight = size.height * 0.10f
        drawOval(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.Black.copy(alpha = 0.68f * (0.4f + 0.6f * entrance)),
                    Color.Transparent
                ),
                center = Offset(size.width * 0.50f, size.height - poolHeight * 0.5f),
                radius = (size.width * 0.46f).coerceAtLeast(1f)
            ),
            topLeft = Offset(size.width * 0.06f, size.height - poolHeight),
            size = Size(size.width * 0.88f, poolHeight)
        )
    }

    Image(
        painter = painterResource(R.drawable.rate_starboy),
        contentDescription = null,
        contentScale = ContentScale.Fit,
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationY = lift.toPx()
                alpha = 0.25f + 0.75f * entrance
            }
    )
}

@Preview(name = "Review prompt — P2 Golden Split", widthDp = 392, heightDp = 812, showBackground = true)
@Preview(name = "Review prompt — compact 320dp", widthDp = 320, heightDp = 640, showBackground = true)
@Composable
private fun RateAppPopupPreview() {
    TempoTheme {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(TempoDarkBackground)
                .padding(horizontal = 18.dp, vertical = 20.dp),
            contentAlignment = Alignment.Center
        ) {
            ReviewCard(
                compact = false,
                maxHeight = 720.dp,
                entrance = 1f,
                isSubmitting = false,
                onRate = {},
                onDismiss = {}
            )
        }
    }
}
