package me.avinas.tempo.ui.home.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.ui.components.GlassCard
import me.avinas.tempo.ui.components.GlassCardVariant
import me.avinas.tempo.ui.components.NeoSpotlightCta
import me.avinas.tempo.ui.components.NeoSpotlightSurface
import me.avinas.tempo.ui.components.SpotlightStoryRing
import me.avinas.tempo.ui.components.TelemetryMiniCell
import me.avinas.tempo.ui.components.TrendLine
import me.avinas.tempo.ui.theme.*
import androidx.compose.ui.res.stringResource
import me.avinas.tempo.R
import java.util.Locale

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
    var scrubbingTime by remember { mutableStateOf<String?>(null) }
    var scrubbingLabel by remember { mutableStateOf<String?>(null) }

    // Reset scrubbing state when time range changes
    LaunchedEffect(selectedRange) {
        scrubbingTime = null
        scrubbingLabel = null
    }

    val dailyAvgFormatted = remember(dailyAvgMinutes) {
        val h = dailyAvgMinutes / 60
        val m = dailyAvgMinutes % 60
        if (h > 0) "${h}h ${m}m" else "${m}m"
    }
    val peakFormatted = remember(peakDayMinutes) {
        val h = peakDayMinutes / 60
        val m = peakDayMinutes % 60
        if (h > 0) "${h}h ${m}m" else "${m}m"
    }

    GlassCard(
        modifier = modifier.fillMaxWidth(),
        variant = GlassCardVariant.Obsidian,
        shape = RoundedCornerShape(24.dp),
        borderColor = GlassBorderSoft,
        borderWidth = 0.8.dp,
        contentPadding = PaddingValues(18.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth()
        ) {
            // Period kicker (clean editorial label, no indicator dot)
            Text(
                text = periodLabel.uppercase(Locale.getDefault()),
                style = KickerSmall,
                color = TextTertiary,
                letterSpacing = 1.0.sp
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Large Hero Metric with DisplayFontFamily
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = scrubbingTime ?: listeningTime,
                    style = MaterialTheme.typography.displayMedium.copy(
                        fontFamily = DisplayFontFamily,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-1).sp
                    ),
                    color = TextPrimary,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )

                if (scrubbingLabel != null) {
                    Text(
                        text = "• $scrubbingLabel",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = DisplayFontFamily,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(bottom = 6.dp)
                    )
                }
            }

            if (selectedRange != TimeRange.ALL_TIME) {
                Spacer(modifier = Modifier.height(6.dp))

                // Delta pill context (hidden on All Time where no comparison baseline exists)
                val roundedPercent = timeChangePercent.toInt()
                val isPositive = roundedPercent >= 0
                val percentString = when {
                    roundedPercent > 999 -> "+999%+"
                    roundedPercent < -999 -> "-999%+"
                    isPositive -> "+$roundedPercent%"
                    else -> "$roundedPercent%"
                }
                val comparisonColor = if (isPositive) TempoSuccessBright else TempoWarningBright
                val arrowIcon = if (isPositive) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown
                val comparisonText = when (selectedRange) {
                    TimeRange.TODAY -> stringResource(R.string.home_vs_yesterday)
                    TimeRange.THIS_WEEK -> stringResource(R.string.home_vs_last_week)
                    TimeRange.THIS_MONTH -> stringResource(R.string.home_vs_last_month)
                    TimeRange.THIS_YEAR -> stringResource(R.string.home_vs_last_year)
                    TimeRange.ALL_TIME -> ""
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(comparisonColor.copy(alpha = 0.14f))
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Icon(
                                imageVector = arrowIcon,
                                contentDescription = null,
                                tint = comparisonColor,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = percentString,
                                style = MaterialTheme.typography.labelSmall,
                                color = comparisonColor,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.3.sp
                            )
                        }
                    }

                    if (comparisonText.isNotBlank()) {
                        Text(
                            text = comparisonText,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Hairline separator
            Spacer(modifier = Modifier.height(16.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.8.dp)
                    .background(GlassBorderSoft)
            )
            Spacer(modifier = Modifier.height(14.dp))

            // Secondary Telemetry Metrics Row
            if (trendData.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TelemetryMiniCell(
                        label = stringResource(R.string.home_daily_avg),
                        value = dailyAvgFormatted,
                        modifier = Modifier.weight(1f)
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .width(0.8.dp)
                            .background(GlassBorderSoft)
                    )

                    TelemetryMiniCell(
                        label = stringResource(R.string.home_active_days),
                        value = "$activeDays / $totalDays",
                        modifier = Modifier.weight(1f)
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .width(0.8.dp)
                            .background(GlassBorderSoft)
                    )

                    TelemetryMiniCell(
                        label = stringResource(R.string.home_peak_day),
                        value = peakFormatted,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))
            }

            // Chart Box (hidden when all values are zero or empty)
            val hasChartActivity = trendData.any { it > 0f }
            if (hasChartActivity) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(112.dp)
                ) {
                    if (dailyLabels.isNotEmpty() && trendData.size == dailyLabels.size) {
                        InteractiveTrendLine(
                            dataPoints = trendData,
                            labels = dailyLabels,
                            modifier = Modifier.fillMaxSize(),
                            lineColor = HomeAccentMuted,
                            fillColor = HomeAccentMuted.copy(alpha = 0.14f),
                            strokeWidth = 2.5.dp,
                            formatValue = { value ->
                                val minutes = value.toLong()
                                val hours = minutes / 60
                                val mins = minutes % 60
                                if (hours > 0) "${hours}h ${mins}m" else "${mins}m"
                            },
                            onValueSelected = { value, label ->
                                val minutes = value.toLong()
                                val hours = minutes / 60
                                val mins = minutes % 60
                                scrubbingTime = if (hours > 0) "${hours}h ${mins}m" else "${mins}m"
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
                            lineColor = HomeAccentMuted,
                            fillColor = HomeAccentMuted.copy(alpha = 0.14f),
                            strokeWidth = 2.5.dp
                        )
                    }
                }
            }
        }
    }
}


@Composable
fun SpotlightStoryCard(
    onClick: () -> Unit,
    onRingClick: () -> Unit,
    albumArtUrl: String? = null,
    storyAvailable: Boolean = true,
    storyViewed: Boolean = false,
    modifier: Modifier = Modifier
) {
    NeoSpotlightSurface(
        modifier = modifier.fillMaxWidth(),
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (storyAvailable) {
                SpotlightStoryRing(
                    albumArtUrl = albumArtUrl,
                    size = 58.dp,
                    viewed = storyViewed,
                    contentDescription = stringResource(R.string.spotlight_view_story),
                    onClick = onRingClick
                )
            }

            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = stringResource(R.string.home_spotlight_title),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = DisplayFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp
                    ),
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.home_spotlight_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 2,
                    lineHeight = 16.sp
                )
            }

            NeoSpotlightCta(size = 38.dp, iconSize = 12.dp)
        }
    }
}
