package me.avinas.tempo.ui.home.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.avinas.tempo.R
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.ui.components.SpotlightStoryRing
import me.avinas.tempo.ui.components.TrendLine
import me.avinas.tempo.ui.design.DeltaLabel
import me.avinas.tempo.ui.design.DurationText
import me.avinas.tempo.ui.design.Overline
import me.avinas.tempo.ui.design.Panel
import me.avinas.tempo.ui.design.StatItem
import me.avinas.tempo.ui.design.StatStrip
import me.avinas.tempo.ui.design.TempoShapes
import me.avinas.tempo.ui.design.TempoSpace
import me.avinas.tempo.ui.design.TempoType
import me.avinas.tempo.ui.design.rememberIsCompactLayout
import me.avinas.tempo.ui.theme.Tempo

private fun formatMinutes(minutes: Long): String {
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h == 0L -> "${m}m"
        m == 0L -> "${h}h"
        else -> "${h}h ${m}m"
    }
}

/**
 * The Home headline: period, total time, change vs the previous period, the trend chart and
 * three supporting numbers. Sits directly on the background; no card.
 */
@Composable
fun HeroCard(
    userName: String,
    listeningTime: String,
    periodLabel: String,
    timeChangePercent: Double,
    trendData: List<Float>,
    selectedRange: TimeRange,
    dailyLabels: List<String> = emptyList(),
    dailyAvgMinutes: Long = 0L,
    activeDays: Int = 0,
    totalDays: Int = 0,
    peakDayMinutes: Long = 0L,
    modifier: Modifier = Modifier
) {
    val c = Tempo.colors
    var scrubbingTime by remember { mutableStateOf<String?>(null) }
    var scrubbingLabel by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(selectedRange) {
        scrubbingTime = null
        scrubbingLabel = null
    }
    val compact = rememberIsCompactLayout()

    val comparisonText = when (selectedRange) {
        TimeRange.TODAY -> stringResource(R.string.home_vs_yesterday)
        TimeRange.THIS_WEEK -> stringResource(R.string.home_vs_last_week)
        TimeRange.THIS_MONTH -> stringResource(R.string.home_vs_last_month)
        TimeRange.THIS_YEAR -> stringResource(R.string.home_vs_last_year)
        TimeRange.ALL_TIME -> ""
    }
    val showDelta = selectedRange != TimeRange.ALL_TIME && timeChangePercent.toInt() != 0

    Column(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = false) {},
    ) {
        Overline(scrubbingLabel ?: periodLabel)
        Spacer(Modifier.height(6.dp))
        DurationText(
            text = scrubbingTime ?: listeningTime,
            numberStyle = if (compact) TempoType.displayCompact else TempoType.display,
            modifier = Modifier.semantics { contentDescription = "$periodLabel: ${scrubbingTime ?: listeningTime}" },
        )
        if (showDelta) {
            Spacer(Modifier.height(6.dp))
            DeltaLabel(percent = timeChangePercent.coerceIn(-999.0, 999.0), comparison = comparisonText)
        }

        val hasChartActivity = trendData.any { it > 0f }
        if (hasChartActivity) {
            Spacer(Modifier.height(TempoSpace.lg))
            Box(Modifier.fillMaxWidth().height(140.dp)) {
                if (dailyLabels.isNotEmpty() && trendData.size == dailyLabels.size) {
                    InteractiveTrendLine(
                        dataPoints = trendData,
                        labels = dailyLabels,
                        modifier = Modifier.fillMaxSize(),
                        lineColor = c.accent,
                        fillColor = c.accent.copy(alpha = 0.20f),
                        strokeWidth = 2.5.dp,
                        formatValue = { formatMinutes(it.toLong()) },
                        onValueSelected = { value, label ->
                            scrubbingTime = formatMinutes(value.toLong())
                            scrubbingLabel = label
                        },
                        onSelectionCleared = {
                            scrubbingTime = null
                            scrubbingLabel = null
                        }
                    )
                } else {
                    TrendLine(
                        dataPoints = trendData,
                        modifier = Modifier.fillMaxSize(),
                        lineColor = c.accent,
                        fillColor = c.accent.copy(alpha = 0.20f),
                        strokeWidth = 2.5.dp
                    )
                }
            }
        }

        if (trendData.isNotEmpty()) {
            Spacer(Modifier.height(TempoSpace.lg))
            StatStrip(
                items = listOf(
                    StatItem(formatMinutes(dailyAvgMinutes), stringResource(R.string.home_daily_avg)),
                    StatItem("$activeDays / $totalDays", stringResource(R.string.home_active_days)),
                    StatItem(formatMinutes(peakDayMinutes), stringResource(R.string.home_peak_day)),
                ),
            )
        }
    }
}

/** Spotlight entry: a quiet panel washed with the accent, the story ring on the left. */
@Composable
fun SpotlightStoryCard(
    onClick: () -> Unit,
    onRingClick: () -> Unit,
    albumArtUrl: String? = null,
    storyAvailable: Boolean = true,
    storyViewed: Boolean = false,
    modifier: Modifier = Modifier
) {
    val c = Tempo.colors
    Panel(
        modifier = modifier.fillMaxWidth(),
        shape = TempoShapes.lg,
        onClick = onClick,
        contentPadding = PaddingValues(0.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.horizontalGradient(listOf(c.accentGlow, Color.Transparent)))
                .padding(horizontal = TempoSpace.md, vertical = 14.dp),
        ) {
            if (storyAvailable) {
                SpotlightStoryRing(
                    albumArtUrl = albumArtUrl,
                    size = 56.dp,
                    viewed = storyViewed,
                    contentDescription = stringResource(R.string.spotlight_view_story),
                    onClick = onRingClick
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.home_spotlight_title),
                    style = TempoType.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = c.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(R.string.home_spotlight_subtitle),
                    style = TempoType.body,
                    color = c.textSecondary,
                    maxLines = 2,
                )
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = c.accent, modifier = Modifier.size(24.dp))
        }
    }
}

/** Today at a glance: time, plays and the most played track. Opens Today's overview. */
@Composable
fun TodayCard(
    overview: me.avinas.tempo.data.stats.ListeningOverview?,
    topTrack: me.avinas.tempo.data.stats.TopTrack?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Tempo.colors
    val minutes = (overview?.totalListeningTimeMs ?: 0L) / 60_000
    val plays = overview?.totalPlayCount ?: 0
    Panel(modifier = modifier.fillMaxWidth(), onClick = onClick, contentPadding = PaddingValues(0.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = TempoSpace.md, end = TempoSpace.sm, top = TempoSpace.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Overline(stringResource(R.string.period_today), modifier = Modifier.weight(1f))
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = c.textTertiary, modifier = Modifier.size(20.dp))
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = TempoSpace.md, vertical = 6.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            DurationText(formatMinutes(minutes), numberStyle = TempoType.headline)
            Text(
                text = androidx.compose.ui.res.pluralStringResource(R.plurals.redesign_plays, plays, plays),
                style = TempoType.body,
                color = c.textSecondary,
                modifier = Modifier.padding(start = 10.dp, bottom = 5.dp),
            )
        }
        if (topTrack != null) {
            me.avinas.tempo.ui.design.HairlineDivider(modifier = Modifier.padding(top = 8.dp))
            me.avinas.tempo.ui.design.TempoListRow(
                title = topTrack.title,
                subtitle = topTrack.artist,
                leading = { me.avinas.tempo.ui.design.Artwork(topTrack.albumArtUrl, 44.dp, fallbackText = topTrack.title) },
                trailing = {
                    Text(
                        androidx.compose.ui.res.pluralStringResource(R.plurals.redesign_plays, topTrack.playCount, topTrack.playCount),
                        style = TempoType.captionNum,
                        color = c.textTertiary,
                    )
                },
            )
        }
    }
}
