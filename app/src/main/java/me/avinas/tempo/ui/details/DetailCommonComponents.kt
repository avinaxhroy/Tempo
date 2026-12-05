package me.avinas.tempo.ui.details

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.avinas.tempo.R
import me.avinas.tempo.ui.components.DeepOceanBackground
import me.avinas.tempo.ui.components.FrostedIconButton
import me.avinas.tempo.ui.components.GlassCard
import me.avinas.tempo.ui.components.GlassCardVariant
import me.avinas.tempo.ui.theme.GlassBorderMedium
import me.avinas.tempo.ui.theme.GlassBorderSoft
import me.avinas.tempo.ui.theme.KickerSmall
import me.avinas.tempo.ui.theme.TempoDarkBackground
import me.avinas.tempo.ui.theme.TempoDarkSurfaceElevated
import me.avinas.tempo.ui.theme.TempoError
import me.avinas.tempo.ui.theme.TempoPrimary
import me.avinas.tempo.ui.theme.TextPrimary
import me.avinas.tempo.ui.theme.TextSecondary
import me.avinas.tempo.ui.theme.TextTertiary
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// ──────────────────────────────────────────────────────────────
// Shared Top Bar & Scrim
// ──────────────────────────────────────────────────────────────

@Composable
internal fun DetailTopBar(
    showCollapsedTitle: Boolean,
    title: String,
    subtitle: String?,
    shareContentDescription: String,
    menuContentDescription: String,
    onNavigateBack: () -> Unit,
    onShare: () -> Unit,
    onMenuClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FrostedIconButton(
            icon = Icons.AutoMirrored.Rounded.ArrowBack,
            contentDescription = stringResource(R.string.details_action_back),
            onClick = onNavigateBack,
        )

        AnimatedVisibility(
            visible = showCollapsedTitle,
            enter = fadeIn(tween(180)) + slideInVertically(tween(180)) { -10 },
            exit = fadeOut(tween(140)) + slideOutVertically(tween(140)) { -10 },
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }

        if (!showCollapsedTitle) {
            Spacer(modifier = Modifier.weight(1f))
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FrostedIconButton(
                icon = Icons.Rounded.Share,
                contentDescription = shareContentDescription,
                onClick = onShare,
            )

            FrostedIconButton(
                icon = Icons.Rounded.MoreVert,
                contentDescription = menuContentDescription,
                onClick = onMenuClick,
            )
        }
    }
}

@Composable
internal fun BoxScope.DetailHeaderScrim(headerScrimAlpha: Float) {
    Box(
        modifier = Modifier
            .align(Alignment.TopCenter)
            .fillMaxWidth()
            .height(136.dp)
            .graphicsLayer { alpha = headerScrimAlpha }
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        TempoDarkBackground.copy(alpha = 0.94f),
                        TempoDarkBackground.copy(alpha = 0.60f),
                        Color.Transparent,
                    )
                )
            )
    )
}

// ──────────────────────────────────────────────────────────────
// Error State, Empty-Range Banner & Snackbar Host
// ──────────────────────────────────────────────────────────────

@Composable
internal fun DetailErrorState(
    icon: ImageVector,
    message: String,
    onNavigateBack: () -> Unit,
    onRetry: () -> Unit,
) {
    DeepOceanBackground {
        Box(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FrostedIconButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.details_action_back),
                    onClick = onNavigateBack,
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = TempoError.copy(alpha = 0.7f),
                    modifier = Modifier.size(36.dp),
                )
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = message,
                    color = TextPrimary,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(20.dp))
                OutlinedButton(
                    onClick = onRetry,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(0.8.dp, GlassBorderMedium),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.common_retry).uppercase(Locale.getDefault()))
                }
            }
        }
    }
}

@Composable
internal fun DetailEmptyRangeBanner(
    accent: Color,
    onResetToAllTime: () -> Unit,
    modifier: Modifier = Modifier,
) {
    GlassCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        variant = GlassCardVariant.QuietGlass,
        accentColor = accent,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.details_empty_range_title),
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
            )
            TextButton(
                onClick = onResetToAllTime,
                modifier = Modifier.heightIn(min = 48.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = TempoPrimary),
            ) {
                Text(
                    text = stringResource(R.string.details_empty_range_action),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
internal fun BoxScope.DetailSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    SnackbarHost(
        hostState = hostState,
        modifier = modifier
            .align(Alignment.BottomCenter)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(bottom = 84.dp, start = 16.dp, end = 16.dp),
    ) { data ->
        Snackbar(
            snackbarData = data,
            shape = RoundedCornerShape(14.dp),
            containerColor = TempoDarkSurfaceElevated,
            contentColor = TextPrimary,
            actionColor = TempoPrimary,
            modifier = Modifier.border(0.8.dp, GlassBorderMedium, RoundedCornerShape(14.dp)),
        )
    }
}

// ──────────────────────────────────────────────────────────────
// Milestone Timeline Grid (High-Contrast Dark Room Ink)
// ──────────────────────────────────────────────────────────────

internal data class FlatTimelineInk(
    val title: Color,
    val value: Color,
    val icon: Color,
    val divider: Color,
)

internal val DarkRoomInk = FlatTimelineInk(
    title = TextTertiary,
    value = TextPrimary,
    icon = TextSecondary,
    divider = GlassBorderSoft,
)

internal data class OdysseyMilestone(
    val icon: ImageVector,
    val title: String,
    val value: String,
)

@Composable
internal fun DetailMilestoneGrid(
    milestones: List<OdysseyMilestone>,
    modifier: Modifier = Modifier,
) {
    if (milestones.isEmpty()) return
    val ink = DarkRoomInk

    Column(modifier = modifier.fillMaxWidth()) {
        if (milestones.size <= 3) {
            TimeFlowRibbon(
                stationCount = milestones.size,
                ink = ink,
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                milestones.forEach { milestone ->
                    Box(modifier = Modifier.weight(1f)) {
                        FlatMilestoneRow(milestone = milestone, ink = ink)
                    }
                }
            }
        } else {
            val rows = milestones.chunked(2)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                rows.forEachIndexed { rowIndex, rowItems ->
                    Column(modifier = Modifier.fillMaxWidth()) {
                        TimeFlowRibbon(
                            stationCount = rowItems.size,
                            ink = ink,
                            showRingOnFirst = rowIndex == 0,
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            rowItems.forEach { milestone ->
                                Box(modifier = Modifier.weight(1f)) {
                                    FlatMilestoneRow(milestone = milestone, ink = ink)
                                }
                            }
                            if (rowItems.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun TimeFlowRibbon(
    stationCount: Int,
    ink: FlatTimelineInk,
    showRingOnFirst: Boolean = true,
) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(10.dp),
    ) {
        val cy = size.height / 2f
        val arrowLen = 5.dp.toPx()
        val endX = size.width - arrowLen
        val step = if (stationCount > 0) size.width / stationCount else size.width

        drawLine(
            brush = Brush.horizontalGradient(
                colors = listOf(ink.divider, ink.icon.copy(alpha = 0.55f)),
                startX = 0f,
                endX = endX,
            ),
            start = Offset(0f, cy),
            end = Offset(endX, cy),
            strokeWidth = 1.2.dp.toPx(),
            cap = StrokeCap.Round,
        )

        val chevronBase = endX + 1.2.dp.toPx()
        drawLine(
            color = ink.icon,
            start = Offset(chevronBase - 2.6.dp.toPx(), cy - 3.dp.toPx()),
            end = Offset(chevronBase, cy),
            strokeWidth = 1.2.dp.toPx(),
            cap = StrokeCap.Round,
        )
        drawLine(
            color = ink.icon,
            start = Offset(chevronBase - 2.6.dp.toPx(), cy + 3.dp.toPx()),
            end = Offset(chevronBase, cy),
            strokeWidth = 1.2.dp.toPx(),
            cap = StrokeCap.Round,
        )

        repeat(stationCount) { index ->
            drawCircle(
                color = if (index == stationCount - 1) ink.value else ink.icon,
                radius = 2.8.dp.toPx(),
                center = Offset(index * step, cy),
            )
            if (showRingOnFirst && index == 0 && stationCount > 1) {
                drawCircle(
                    color = ink.icon.copy(alpha = 0.45f),
                    radius = 5.2.dp.toPx(),
                    center = Offset(0f, cy),
                    style = Stroke(width = 1.dp.toPx()),
                )
            }
        }
    }
}

@Composable
internal fun FlatMilestoneRow(
    milestone: OdysseyMilestone,
    ink: FlatTimelineInk,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = milestone.icon,
                contentDescription = null,
                tint = ink.icon,
                modifier = Modifier.size(11.dp),
            )
            Text(
                text = milestone.title.uppercase(Locale.getDefault()),
                style = KickerSmall,
                color = ink.title,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = milestone.value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = ink.value,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// ──────────────────────────────────────────────────────────────
// Shared Footer & Cached Date Formatters
// ──────────────────────────────────────────────────────────────

@Composable
internal fun DetailFooter() {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .width(36.dp)
                .height(1.dp)
                .background(GlassBorderSoft),
        )
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = stringResource(R.string.details_footer).uppercase(Locale.getDefault()),
            style = KickerSmall,
            color = TextTertiary,
            letterSpacing = 2.sp,
        )
    }
}

private val DetailMediumDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d, yyyy")

private val DetailFullDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMMM d, yyyy")

private val DetailChartDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d")

internal fun formatDetailMediumDate(timestamp: Long): String {
    return runCatching {
        Instant.ofEpochMilli(timestamp)
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
            .format(DetailMediumDateFormatter.withLocale(Locale.getDefault()))
    }.getOrDefault("")
}

internal fun formatDetailFullDate(timestamp: Long): String {
    return runCatching {
        Instant.ofEpochMilli(timestamp)
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
            .format(DetailFullDateFormatter.withLocale(Locale.getDefault()))
    }.getOrDefault("")
}

internal fun formatDetailChartDate(isoDate: String): String {
    if (isoDate.isBlank()) return ""
    return runCatching {
        LocalDate.parse(isoDate.take(10))
            .format(DetailChartDateFormatter.withLocale(Locale.getDefault()))
    }.getOrDefault(isoDate)
}
