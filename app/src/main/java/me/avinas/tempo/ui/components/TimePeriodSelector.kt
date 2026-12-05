package me.avinas.tempo.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.avinas.tempo.R
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.ui.theme.*

/**
 * Editorial segmented pill selector for time periods (Week / Month / Year / All-Time).
 *
 * Upgraded with:
 * - Active pill with specular gradient and subtle accent glow
 * - High-contrast [TextOnAccent] for active selection
 * - Tactile haptic feedback on tab changes
 * - Sleek sunken rail background with hairline glass border
 */
@Composable
fun TimePeriodSelector(
    selectedRange: TimeRange,
    onRangeSelected: (TimeRange) -> Unit,
    availableRanges: List<TimeRange> = listOf(TimeRange.THIS_MONTH, TimeRange.THIS_YEAR, TimeRange.ALL_TIME),
    modifier: Modifier = Modifier,
    itemHeight: Dp = 40.dp,
) {
    val haptic = LocalHapticFeedback.current
    val reducedMotion = rememberReducedMotion()
    val railShape = RoundedCornerShape(23.dp)
    val pillShape = RoundedCornerShape(19.dp)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
            .clip(railShape)
            .background(TempoDarkSurfaceSunken)
            .border(1.dp, GlassBorderSoft, railShape)
            .padding(3.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            availableRanges.forEach { range ->
                val isSelected = range == selectedRange
                val contentColor by animateColorAsState(
                    targetValue = if (isSelected) TextOnAccent else TextSecondary,
                    animationSpec = tween(if (reducedMotion) 0 else 180),
                    label = "textColor"
                )

                val displayText = when (range) {
                    TimeRange.TODAY -> stringResource(R.string.stats_range_today)
                    TimeRange.THIS_WEEK -> stringResource(R.string.stats_range_week)
                    TimeRange.THIS_MONTH -> stringResource(R.string.stats_range_month)
                    TimeRange.THIS_YEAR -> stringResource(R.string.stats_range_year)
                    TimeRange.ALL_TIME -> stringResource(R.string.stats_range_all_time)
                }

                val itemWeight = 2f + displayText.length.toFloat()

                val activeModifier = if (isSelected) {
                    Modifier
                        .shadow(
                            elevation = 4.dp,
                            shape = pillShape,
                            ambientColor = Color.Black.copy(alpha = 0.25f),
                            spotColor = Color.Black.copy(alpha = 0.35f)
                        )
                        .clip(pillShape)
                        .background(TempoPrimary)
                        .border(0.5.dp, Color.White.copy(alpha = 0.12f), pillShape)
                } else {
                    Modifier
                        .clip(pillShape)
                        .background(Color.Transparent)
                }

                Box(
                    modifier = Modifier
                        .weight(itemWeight)
                        .defaultMinSize(minHeight = 48.dp)
                        .height(itemHeight)
                        .then(activeModifier)
                        .semantics {
                            role = Role.Tab
                            selected = isSelected
                        }
                        .premiumClickable(
                            onClick = {
                                if (!isSelected) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onRangeSelected(range)
                                }
                            },
                            pressedScale = 0.97f
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    val maxPillFont = if (availableRanges.size >= 5) 12.sp else 13.sp
                    Text(
                        text = displayText,
                        color = contentColor,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = maxPillFont),
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }
        }
    }
}

private val DetailTimeRanges = listOf(TimeRange.THIS_WEEK, TimeRange.THIS_MONTH, TimeRange.THIS_YEAR, TimeRange.ALL_TIME)

/**
 * Floating period filter for the artist, album and song detail screens.
 * Pinned to the bottom of the screen's root [Box]; pair it with at least
 * [DetailTimeFilterContentPadding] of bottom content padding.
 */
@Composable
fun BoxScope.DetailTimeFilterBar(
    selectedRange: TimeRange,
    onRangeSelected: (TimeRange) -> Unit,
) {
    TimePeriodSelector(
        selectedRange = selectedRange,
        onRangeSelected = onRangeSelected,
        availableRanges = DetailTimeRanges,
        itemHeight = 48.dp,
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(bottom = 20.dp)
            .padding(horizontal = 32.dp)
    )
}

val DetailTimeFilterContentPadding = 120.dp
