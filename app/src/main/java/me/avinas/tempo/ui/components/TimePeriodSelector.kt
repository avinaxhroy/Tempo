package me.avinas.tempo.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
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
 * Editorial segmented pill selector for time periods (Week / Month / Year / All-Time)
 * styled in G1 · Machined Frosted Glass with a raised machined obsidian active key.
 */
@Composable
fun TimePeriodSelector(
    selectedRange: TimeRange,
    onRangeSelected: (TimeRange) -> Unit,
    availableRanges: List<TimeRange> = listOf(TimeRange.THIS_MONTH, TimeRange.THIS_YEAR, TimeRange.ALL_TIME),
    modifier: Modifier = Modifier,
    itemHeight: Dp = 31.dp,
) {
    val haptic = LocalHapticFeedback.current
    val reducedMotion = rememberReducedMotion()
    val palette = LocalFrostedGlassPalette.current
    val railShape = RoundedCornerShape(50)
    val pillShape = RoundedCornerShape(50)
    val backdropState = LocalFrostedBackdrop.current
    val blurLayer = rememberGraphicsLayer()
    var railOriginInRoot by remember { mutableStateOf(Offset.Unspecified) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
            .shadow(
                elevation = 10.dp,
                shape = railShape,
                ambientColor = Color.Black.copy(alpha = 0.36f),
                spotColor = Color.Black.copy(alpha = 0.46f),
            )
            .clip(railShape)
            .onGloballyPositioned { coords ->
                railOriginInRoot = coords.positionInRoot()
            }
            .drawBehind {
                val h = size.height
                val cr = h / 2f

                val hasLiveBlur = drawG1BlurredBackdrop(
                    state = backdropState,
                    blurLayer = blurLayer,
                    surfaceOriginInRoot = railOriginInRoot,
                    blurRadius = palette.blurRadius,
                    saturation = palette.saturation,
                    brightness = palette.brightness,
                )

                drawG1MachinedSurface(
                    topColor = if (hasLiveBlur) palette.bodyTop else palette.fallbackBodyTop,
                    midColor = if (hasLiveBlur) palette.bodyMid else palette.fallbackBodyMid,
                    bottomColor = if (hasLiveBlur) palette.bodyBottom else palette.fallbackBodyBottom,
                    cornerRadiusPx = cr,
                    sheenColor = palette.sheenColor,
                    sheenAlpha = palette.sheenAlpha,
                    topRimColor = palette.topRimColor,
                    softBevelColor = palette.softBevelColor,
                    bottomRimShadow = palette.bottomRimShadow,
                    rimWidth = 1.0.dp,
                )
            }
            .padding(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            availableRanges.forEach { range ->
                val isSelected = range == selectedRange
                val contentColor by animateColorAsState(
                    targetValue = if (isSelected) palette.activeKeyText else palette.inkMuted,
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
                            ambientColor = Color.Black.copy(alpha = 0.28f),
                            spotColor = Color.Black.copy(alpha = 0.38f)
                        )
                        .clip(pillShape)
                        .drawBehind {
                            val w = size.width
                            val h = size.height
                            val cr = h / 2f
                            drawRoundRect(
                                brush = Brush.verticalGradient(
                                    0.0f to palette.activeKeyTop,
                                    1.0f to palette.activeKeyBottom,
                                ),
                                size = Size(w, h),
                                cornerRadius = CornerRadius(cr, cr),
                            )
                            drawRoundRect(
                                brush = Brush.linearGradient(
                                    0.0f to palette.sheenColor.copy(alpha = palette.activeKeySheenAlpha),
                                    0.65f to Color.Transparent,
                                    start = Offset.Zero,
                                    end = Offset(w * 0.7f, h),
                                ),
                                size = Size(w, h),
                                cornerRadius = CornerRadius(cr, cr),
                            )
                            val inset = 0.45.dp.toPx()
                            val innerH = (h - inset * 2f).coerceAtLeast(0f)
                            drawRoundRect(
                                brush = Brush.verticalGradient(
                                    0.0f to palette.activeKeyTopRim,
                                    0.55f to Color.Transparent,
                                    1.0f to palette.activeKeyBottomShadow,
                                ),
                                topLeft = Offset(inset, inset),
                                size = Size((w - inset * 2f).coerceAtLeast(0f), innerH),
                                cornerRadius = CornerRadius(innerH / 2f, innerH / 2f),
                                style = Stroke(width = 0.85.dp.toPx()),
                            )
                        }
                } else {
                    Modifier
                        .clip(pillShape)
                }

                Box(
                    modifier = Modifier
                        .weight(itemWeight)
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
                    val maxPillFont = if (availableRanges.size >= 5) 11.5.sp else 12.5.sp
                    Text(
                        text = displayText,
                        color = contentColor,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = maxPillFont),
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
    me.avinas.tempo.ui.design.FloatingPeriodPill(
        options = DetailTimeRanges,
        selected = selectedRange,
        label = { me.avinas.tempo.ui.home.periodTabLabel(it) },
        onSelect = onRangeSelected,
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(bottom = 16.dp)
            .padding(horizontal = 20.dp),
    )
}

/** Bottom padding for a detail screen's list: the floating pill, its gap and the system bar. */
val DetailTimeFilterContentPadding: androidx.compose.ui.unit.Dp
    @Composable get() = me.avinas.tempo.ui.design.rememberContentBottomPadding(withNavBar = false, extra = 16.dp) +
        me.avinas.tempo.ui.design.FloatingPillClearance
