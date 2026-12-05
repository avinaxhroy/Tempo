package me.avinas.tempo.ui.home.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForwardIos
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingFlat
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import me.avinas.tempo.R
import me.avinas.tempo.data.stats.HourlyDistribution
import me.avinas.tempo.data.stats.ListeningOverview
import me.avinas.tempo.data.stats.PeriodComparison
import me.avinas.tempo.data.stats.TopArtist
import me.avinas.tempo.data.stats.TopTrack
import me.avinas.tempo.ui.components.CachedAsyncImage
import me.avinas.tempo.ui.components.GlassCard
import me.avinas.tempo.ui.components.GlassCardVariant
import me.avinas.tempo.ui.theme.*
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Today's listening summary card showing total listening time, play count,
 * hourly activity equalizer wave, and the top track or artist.
 */
@Composable
fun TodaysListenWidget(
    todayOverview: ListeningOverview?,
    topTrack: TopTrack?,
    topArtist: TopArtist?,
    hourlyDistribution: List<HourlyDistribution>,
    periodComparison: PeriodComparison? = null,
    onTrackClick: (() -> Unit)? = null,
    onArtistClick: (() -> Unit)? = null,
    onMoreInsightsClick: (() -> Unit)? = null,
    onOpenOverview: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val totalPlays = todayOverview?.totalPlayCount ?: 0
    if (totalPlays <= 0) return

    val overviewAction = onOpenOverview ?: onMoreInsightsClick

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var liveDate by remember { mutableStateOf(LocalDate.now()) }
    var liveHour by remember { mutableIntStateOf(LocalTime.now().hour) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                liveDate = LocalDate.now()
                liveHour = LocalTime.now().hour
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(todayOverview, hourlyDistribution) {
        liveDate = LocalDate.now()
        liveHour = LocalTime.now().hour
    }

    val is24Hour = remember(context) { android.text.format.DateFormat.is24HourFormat(context) }
    val currentDateLabel = remember(liveDate) {
        liveDate.format(DateTimeFormatter.ofPattern("MMM d", Locale.getDefault())).uppercase(Locale.getDefault())
    }
    val openOverviewCd = stringResource(R.string.today_widget_open_cd)

    GlassCard(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (overviewAction != null) {
                    Modifier
                        .semantics {
                            role = Role.Button
                            contentDescription = openOverviewCd
                        }
                        .premiumClickable(onClick = overviewAction, pressedScale = 0.985f)
                } else {
                    Modifier
                }
            ),
        shape = RoundedCornerShape(22.dp),
        variant = GlassCardVariant.Obsidian,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(11.dp)
        ) {
            if (overviewAction != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.today_kicker_date, currentDateLabel),
                            style = KickerSmall,
                            color = TextTertiary,
                            letterSpacing = 0.7.sp
                        )

                        Text(
                            text = "·",
                            style = CaptionSmall,
                            color = TextTertiary
                        )

                        DayOverDayTrendInline(
                            periodComparison = periodComparison
                        )
                    }

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(100.dp))
                            .background(GlassFrostMedium)
                            .border(0.5.dp, GlassBorderSoft, RoundedCornerShape(100.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.home_today_recap),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForwardIos,
                            contentDescription = null,
                            tint = TextSecondary,
                            modifier = Modifier.size(9.dp)
                        )
                    }
                }
            }

            // ─── Upper Zone: Metric & Day Cadence Wave (Side-by-Side) ───
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // Left: Headline Time + Volume subtitle (plus kicker when no recap header)
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (overviewAction == null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.today_kicker_date, currentDateLabel),
                                style = KickerSmall,
                                color = TextTertiary,
                                letterSpacing = 0.7.sp
                            )

                            Text(
                                text = "·",
                                style = CaptionSmall,
                                color = TextTertiary
                            )

                            DayOverDayTrendInline(
                                periodComparison = periodComparison
                            )
                        }
                    }

                    // Headline listening time
                    Text(
                        text = formatListeningTime(todayOverview?.totalListeningTimeMs ?: 0),
                        fontFamily = DisplayFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 26.sp,
                        lineHeight = 29.sp,
                        color = TextPrimary
                    )

                    // Volume summary
                    val tracksCount = todayOverview?.uniqueTracksCount ?: totalPlays
                    val playsSummary = pluralStringResource(R.plurals.today_plays_count, totalPlays, totalPlays)
                    val tracksSummary = if (tracksCount > 0) {
                        " · " + pluralStringResource(R.plurals.today_tracks_count, tracksCount, tracksCount)
                    } else {
                        ""
                    }
                    Text(
                        text = "$playsSummary$tracksSummary",
                        style = CaptionSmall,
                        color = TextSecondary
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                // Right: Compact Day Cadence Equalizer
                CompactDayCadenceEqualizer(
                    hourlyDistribution = hourlyDistribution,
                    currentHour = liveHour,
                    is24Hour = is24Hour,
                    modifier = Modifier
                        .width(116.dp)
                        .height(46.dp)
                )
            }

            // ─── Subtle Hairline Divider ───
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(0.5.dp)
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                Color.Transparent,
                                GlassBorderSoft,
                                GlassBorderSoft,
                                Color.Transparent
                            )
                        )
                    )
            )

            // ─── Lower Zone: Unboxed Media Row (Track or Artist) ───
            if (topTrack != null) {
                CompactTrackRow(
                    track = topTrack,
                    onClick = onTrackClick
                )
            } else if (topArtist != null) {
                CompactArtistRow(
                    artist = topArtist,
                    onClick = onArtistClick
                )
            } else {
                CompactRecapFooter(
                    todayOverview = todayOverview
                )
            }
        }
    }
}

/**
 * Inline trend delta indicator.
 */
@Composable
private fun DayOverDayTrendInline(
    periodComparison: PeriodComparison?
) {
    if (periodComparison != null) {
        val timeChange = periodComparison.timeChangePercent
        val hasYesterdayBaseline = periodComparison.previousPeriodTimeMs > 0L
        when {
            !hasYesterdayBaseline && periodComparison.currentPeriodTimeMs > 0L -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.TrendingUp,
                        contentDescription = null,
                        tint = HomeSuccessMuted,
                        modifier = Modifier.size(11.dp)
                    )
                    Text(
                        text = stringResource(R.string.today_widget_no_prior),
                        style = CaptionSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = HomeSuccessMuted
                    )
                }
            }
            timeChange > 0.5 -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.TrendingUp,
                        contentDescription = null,
                        tint = HomeSuccessMuted,
                        modifier = Modifier.size(11.dp)
                    )
                    Text(
                        text = "+${timeChange.roundToInt()}%",
                        style = CaptionSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = HomeSuccessMuted
                    )
                }
            }
            timeChange < -0.5 -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.TrendingDown,
                        contentDescription = null,
                        tint = TextTertiary,
                        modifier = Modifier.size(11.dp)
                    )
                    Text(
                        text = "-${abs(timeChange).roundToInt()}%",
                        style = CaptionSmall,
                        fontWeight = FontWeight.Medium,
                        color = TextTertiary
                    )
                }
            }
            else -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.TrendingFlat,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(11.dp)
                    )
                    Text(
                        text = "even",
                        style = CaptionSmall,
                        fontWeight = FontWeight.Medium,
                        color = TextSecondary
                    )
                }
            }
        }
    } else {
        Text(
            text = "today",
            style = CaptionSmall,
            color = TextTertiary
        )
    }
}

/**
 * Compact, organic hourly cadence equalizer wave.
 */
@Composable
private fun CompactDayCadenceEqualizer(
    hourlyDistribution: List<HourlyDistribution>,
    currentHour: Int,
    is24Hour: Boolean,
    modifier: Modifier = Modifier
) {
    val isReducedMotion = rememberReducedMotion()

    val animProgress = remember { Animatable(if (isReducedMotion) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!isReducedMotion) {
            animProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing)
            )
        }
    }

    val maxPlays = remember(hourlyDistribution) {
        hourlyDistribution.maxOfOrNull { it.playCount }?.coerceAtLeast(1) ?: 1
    }

    val startHour = remember(hourlyDistribution) {
        val firstActive = hourlyDistribution.filter { it.playCount > 0 }.minOfOrNull { it.hour } ?: 8
        firstActive.coerceAtMost(8).coerceAtLeast(0)
    }

    val endHour = remember(startHour, currentHour, hourlyDistribution) {
        val lastActive = hourlyDistribution.filter { it.playCount > 0 }.maxOfOrNull { it.hour } ?: currentHour
        maxOf(currentHour, lastActive, startHour + 9).coerceAtMost(23)
    }

    val hoursToShow = remember(startHour, endHour) {
        (startHour..endHour).toList()
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // The Bars
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            hoursToShow.forEach { hour ->
                val hourData = hourlyDistribution.find { it.hour == hour }
                val playCount = hourData?.playCount ?: 0
                val isCurrentHour = hour == currentHour
                val isPeak = playCount > 0 && playCount == maxPlays

                val normalizedHeight = if (playCount > 0) {
                    ((playCount.toFloat() / maxPlays) * animProgress.value).coerceIn(0.15f, 1f)
                } else {
                    0.08f
                }
                val barBrush: Brush = when {
                    isCurrentHour && playCount > 0 -> {
                        Brush.verticalGradient(
                            listOf(
                                TextPrimary.copy(alpha = 0.90f),
                                HomeAccentMuted
                            )
                        )
                    }
                    isPeak -> {
                        Brush.verticalGradient(
                            listOf(
                                HomeAccentMuted,
                                HomeAccentDeep
                            )
                        )
                    }
                    playCount > 0 -> {
                        val alpha = (0.65f + 0.35f * (playCount.toFloat() / maxPlays)).coerceIn(0.6f, 1f)
                        Brush.verticalGradient(
                            listOf(
                                Color(0xFF6B7B78).copy(alpha = alpha),
                                Color(0xFF475452).copy(alpha = alpha)
                            )
                        )
                    }
                    isCurrentHour -> {
                        SolidColor(Color.White.copy(alpha = 0.24f))
                    }
                    else -> {
                        SolidColor(Color.White.copy(alpha = 0.08f))
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(normalizedHeight)
                        .clip(RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp, bottomStart = 1.dp, bottomEnd = 1.dp))
                        .background(barBrush)
                )
            }
        }

        Spacer(modifier = Modifier.height(3.dp))

        // Time axis labels
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = formatHourLabel(startHour, is24Hour),
                style = CaptionSmall,
                color = TextTertiary,
                letterSpacing = 0.2.sp
            )

            Text(
                text = if (endHour == currentHour) "NOW" else formatHourLabel(endHour, is24Hour),
                style = CaptionSmall,
                fontWeight = if (endHour == currentHour) FontWeight.Bold else FontWeight.Normal,
                color = if (endHour == currentHour) TextPrimary else TextTertiary,
                letterSpacing = 0.2.sp
            )
        }
    }
}

/**
 * Row displaying today's top track with album art and play metrics.
 */
@Composable
private fun CompactTrackRow(
    track: TopTrack,
    onClick: (() -> Unit)?
) {
    val labelText = stringResource(
        if (track.playCount > 1) R.string.today_widget_most_played else R.string.today_widget_lead_track
    )
    val playsText = pluralStringResource(R.plurals.today_plays_count, track.playCount, track.playCount)
    val durationText = if (track.totalTimeMs > 0) formatListeningTime(track.totalTimeMs) else ""
    val cdText = stringResource(
        R.string.today_anthem_row_cd,
        labelText,
        track.title,
        track.artist,
        playsText,
        durationText,
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clearAndSetSemantics {
                if (onClick != null) {
                    role = Role.Button
                }
                contentDescription = cdText
            }
            .then(
                if (onClick != null) {
                    Modifier.premiumClickable(onClick = onClick, pressedScale = 0.98f, role = Role.Button)
                } else {
                    Modifier
                }
            )
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Album art
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(TempoDarkSurfaceElevated)
                .border(0.5.dp, GlassBorderMedium, RoundedCornerShape(10.dp))
        ) {
            CachedAsyncImage(
                imageUrl = track.albumArtUrl,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                placeholder = {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(GlassFrostSoft),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            )
        }

        // Title, artist, and plays
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = labelText,
                    style = KickerSmall,
                    color = TextSecondary,
                    letterSpacing = 0.6.sp
                )

                Text(
                    text = "·",
                    style = CaptionSmall,
                    color = TextTertiary
                )

                Text(
                    text = playsText,
                    style = CaptionSmall,
                    color = TextTertiary
                )

                if (durationText.isNotEmpty()) {
                    Text(
                        text = "· $durationText",
                        style = CaptionSmall,
                        color = TextTertiary
                    )
                }
            }

            Text(
                text = track.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = track.artist,
                style = MaterialTheme.typography.bodySmall,
                fontSize = 12.sp,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Circular chevron button
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(GlassFrostMedium)
                .border(0.5.dp, GlassBorderSoft, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowForwardIos,
                contentDescription = null,
                tint = TextSecondary,
                modifier = Modifier.size(10.dp)
            )
        }
    }
}

/**
 * Row displaying today's top artist with avatar and play metrics.
 */
@Composable
private fun CompactArtistRow(
    artist: TopArtist,
    onClick: (() -> Unit)?
) {
    val labelText = stringResource(R.string.today_widget_top_artist)
    val playsText = pluralStringResource(R.plurals.today_plays_count, artist.playCount, artist.playCount)
    val cdText = "$labelText: ${artist.artist}, $playsText"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clearAndSetSemantics {
                if (onClick != null) {
                    role = Role.Button
                }
                contentDescription = cdText
            }
            .then(
                if (onClick != null) {
                    Modifier.premiumClickable(onClick = onClick, pressedScale = 0.98f, role = Role.Button)
                } else {
                    Modifier
                }
            )
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Circular artist photo
        CachedAsyncImage(
            imageUrl = artist.imageUrl,
            contentDescription = null,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(TempoDarkSurfaceElevated)
                .border(0.5.dp, GlassBorderMedium, CircleShape),
            contentScale = ContentScale.Crop,
            placeholder = {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(GlassFrostSoft),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Person,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        )

        // Artist name and stats
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = labelText,
                style = KickerSmall,
                color = TextSecondary,
                letterSpacing = 0.6.sp
            )
            Text(
                text = artist.artist,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = playsText,
                style = CaptionSmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Circular chevron button
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(GlassFrostMedium)
                .border(0.5.dp, GlassBorderSoft, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowForwardIos,
                contentDescription = null,
                tint = TextSecondary,
                modifier = Modifier.size(10.dp)
            )
        }
    }
}

/**
 * Fallback recap row when neither top track nor top artist is present.
 */
@Composable
private fun CompactRecapFooter(
    todayOverview: ListeningOverview?
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.GraphicEq,
                contentDescription = null,
                tint = TextSecondary,
                modifier = Modifier.size(14.dp)
            )
            val artistsCount = todayOverview?.uniqueArtistsCount ?: 0
            Text(
                text = if (artistsCount > 0) {
                    stringResource(R.string.today_widget_active_artists, artistsCount)
                } else {
                    stringResource(R.string.today_widget_recap_fallback)
                },
                style = CaptionSmall,
                color = TextSecondary
            )
        }

        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = stringResource(R.string.home_today_recap),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                fontSize = 11.sp,
                color = TextPrimary
            )
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowForwardIos,
                contentDescription = null,
                tint = TextSecondary,
                modifier = Modifier.size(9.dp)
            )
        }
    }
}

private fun formatListeningTime(ms: Long): String {
    val totalSeconds = ms / 1000
    val totalMinutes = totalSeconds / 60
    val hours = totalMinutes / 60
    val mins = totalMinutes % 60
    return when {
        hours == 0L && mins == 0L && totalSeconds > 0 -> "${totalSeconds}s"
        hours == 0L -> "${mins}m"
        mins == 0L -> "${hours}h"
        else -> "${hours}h ${mins}m"
    }
}

private fun formatHourLabel(hour: Int, is24Hour: Boolean = false): String {
    if (is24Hour) {
        return String.format(Locale.getDefault(), "%02d:00", hour)
    }
    val h = when (val mod = hour % 12) {
        0 -> 12
        else -> mod
    }
    val amPm = if (hour >= 12) "PM" else "AM"
    return "$h $amPm"
}
