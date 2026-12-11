package me.avinas.tempo.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.core.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.ui.tooling.preview.Preview
import me.avinas.tempo.ui.theme.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.ui.components.FrostedPillBadge
import me.avinas.tempo.ui.components.frostedSemanticInk
import me.avinas.tempo.ui.design.localizedDateFormatter
import me.avinas.tempo.ui.permissions.isNotificationListenerEnabled
import androidx.compose.ui.res.stringResource
import me.avinas.tempo.R




@Composable
fun EmptyState(
    modifier: Modifier = Modifier,
    timeRange: TimeRange? = null,
    onCheckSupportedApps: () -> Unit,
    onViewAllTime: (() -> Unit)? = null
) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        if (timeRange != null && timeRange != TimeRange.ALL_TIME) {
            TimeRangeEmptyState(
                timeRange = timeRange,
                onCheckSupportedApps = onCheckSupportedApps,
                onViewAllTime = onViewAllTime
            )
        } else {
            SetupGuideEmptyState(onCheckSupportedApps = onCheckSupportedApps)
        }
    }
}

@Composable
private fun TimeRangeEmptyState(
    timeRange: TimeRange,
    onCheckSupportedApps: () -> Unit,
    onViewAllTime: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var isTrackingEnabled by remember { mutableStateOf(isNotificationListenerEnabled(context)) }
    var currentDate by remember { mutableStateOf(java.time.LocalDate.now()) }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME || event == Lifecycle.Event.ON_START) {
                isTrackingEnabled = isNotificationListenerEnabled(context)
                currentDate = java.time.LocalDate.now()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Calculate precise date label for the "Context"
    val contextLabel = remember(timeRange, currentDate) {
        val now = currentDate
        val locale = java.util.Locale.getDefault()
        val formatter = localizedDateFormatter("MMM d", locale)

        when (timeRange) {
            TimeRange.TODAY -> formatter.format(now)
            TimeRange.THIS_WEEK -> {
                val startOfWeek = now.minusDays(now.dayOfWeek.value.toLong() - 1)
                val endOfWeek = startOfWeek.plusDays(6)
                "${startOfWeek.format(formatter)} - ${endOfWeek.format(formatter)}"
            }
            TimeRange.THIS_MONTH -> localizedDateFormatter("MMMM", locale).format(now)
            TimeRange.THIS_YEAR -> java.time.format.DateTimeFormatter.ofPattern("yyyy").format(now)
            else -> ""
        }
    }

    val (icon, title, message) = when (timeRange) {
        TimeRange.TODAY -> Triple(
            Icons.Rounded.DateRange,
            stringResource(R.string.empty_today_title),
            stringResource(R.string.empty_today_message)
        )
        TimeRange.THIS_WEEK -> Triple(
            Icons.Rounded.DateRange,
            stringResource(R.string.empty_week_title),
            stringResource(R.string.empty_week_message)
        )
        TimeRange.THIS_MONTH -> Triple(
            Icons.Rounded.DateRange,
            stringResource(R.string.empty_month_title),
            stringResource(R.string.empty_month_message)
        )
        TimeRange.THIS_YEAR -> {
            val currentYear = currentDate.year
            Triple(
                Icons.Rounded.AutoAwesome,
                stringResource(R.string.empty_year_title, currentYear),
                stringResource(R.string.empty_year_message)
            )
        }
        else -> Triple(
            Icons.Rounded.DateRange,
            stringResource(R.string.empty_default_title),
            stringResource(R.string.empty_default_message)
        )
    }

    // No box: the empty state sits on the screen like any other content.
    val c = me.avinas.tempo.ui.theme.Tempo.colors
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = c.textTertiary, modifier = Modifier.size(32.dp))
        Spacer(modifier = Modifier.height(16.dp))
        Text(title, style = me.avinas.tempo.ui.design.TempoType.title, color = c.textPrimary, textAlign = TextAlign.Center)
        if (contextLabel.isNotEmpty()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(contextLabel, style = me.avinas.tempo.ui.design.TempoType.caption, color = c.textTertiary, textAlign = TextAlign.Center)
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(message, style = me.avinas.tempo.ui.design.TempoType.body, color = c.textSecondary, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 320.dp))
        Spacer(modifier = Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(if (isTrackingEnabled) c.positive else c.warning))
            Spacer(Modifier.width(6.dp))
            Text(
                stringResource(if (isTrackingEnabled) R.string.empty_tracking_active else R.string.empty_tracking_paused),
                style = me.avinas.tempo.ui.design.TempoType.caption,
                color = c.textTertiary,
            )
        }
        Spacer(modifier = Modifier.height(24.dp))
        if (onViewAllTime != null) {
            me.avinas.tempo.ui.design.SecondaryButton(stringResource(R.string.empty_view_all_time), onViewAllTime)
            Spacer(modifier = Modifier.height(4.dp))
            me.avinas.tempo.ui.design.GhostButton(stringResource(R.string.empty_check_apps), onCheckSupportedApps, color = c.textSecondary)
        } else {
            me.avinas.tempo.ui.design.SecondaryButton(stringResource(R.string.empty_check_apps), onCheckSupportedApps)
        }
    }
}

@Composable
private fun SetupGuideEmptyState(
    onCheckSupportedApps: () -> Unit
) {
    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        variant = GlassCardVariant.Obsidian,
        shape = RoundedCornerShape(24.dp),
        borderColor = GlassBorderSoft,
        borderWidth = 0.8.dp,
        contentPadding = PaddingValues(24.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = stringResource(R.string.empty_getting_started),
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontFamily = AppFontFamily,
                    fontWeight = FontWeight.Bold
                ),
                color = TextPrimary,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = stringResource(R.string.empty_stats_flowing),
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(12.dp))

            FrostedPillBadge(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) { palette ->
                Text(
                    text = stringResource(R.string.empty_no_account),
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.inkSecondary,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            Column(
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                StepItem(
                    icon = Icons.AutoMirrored.Rounded.QueueMusic,
                    text = stringResource(R.string.empty_open_apps)
                )
                StepItem(
                    icon = Icons.Rounded.Headphones,
                    text = stringResource(R.string.empty_play_songs)
                )
                StepItem(
                    icon = Icons.Rounded.GraphicEq,
                    text = stringResource(R.string.empty_return_insights)
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            Button(
                onClick = onCheckSupportedApps,
                colors = ButtonDefaults.buttonColors(
                    containerColor = TextPrimary,
                    contentColor = TextOnAccent
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text(
                    text = stringResource(R.string.empty_check_apps),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun StepItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .background(TempoDarkSurfaceElevated, CircleShape)
                .border(0.8.dp, GlassBorderSoft, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = TextPrimary,
                modifier = Modifier.size(18.dp)
            )
        }

        Spacer(modifier = Modifier.width(14.dp))

        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = TextPrimary,
            fontWeight = FontWeight.Medium,
            lineHeight = 20.sp
        )
    }
}

@Composable
private fun PulsingRadar(
    modifier: Modifier = Modifier,
    color: Color = Color(0xFF22C55E)
) {
    val reducedMotion = rememberReducedMotion()
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (!reducedMotion) {
            val infiniteTransition = rememberInfiniteTransition(label = "Radar")

            val scale by infiniteTransition.animateFloat(
                initialValue = 0.8f,
                targetValue = 1.9f, // Expand outward
                animationSpec = infiniteRepeatable(
                    animation = tween(2000, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "RadarScale"
            )

            val alpha by infiniteTransition.animateFloat(
                initialValue = 0.5f,
                targetValue = 0.0f, // Fade out
                animationSpec = infiniteRepeatable(
                    animation = tween(2000, easing = FastOutLinearInEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "RadarAlpha"
            )

            // Ripple — animated properties are read in the draw/layer phases only, so the 60 fps
            // animation never triggers recomposition of the empty state.
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
                    .drawBehind { drawCircle(color.copy(alpha = alpha)) }
            )
        }
        // Core Dot (Static)
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(color, CircleShape)
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF121212)
@Composable
fun EmptyStatePreview() {
    TempoTheme {
        EmptyState(
            modifier = Modifier.fillMaxSize(),
            onCheckSupportedApps = {}
        )
    }
}
