package me.avinas.tempo.ui.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SentimentSatisfied
import androidx.compose.material.icons.rounded.Whatshot
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.clip
import me.avinas.tempo.R
import me.avinas.tempo.data.stats.InsightCardData
import me.avinas.tempo.data.stats.InsightPayload
import me.avinas.tempo.data.stats.InsightType
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.ui.design.AreaChart
import me.avinas.tempo.ui.design.ChartRow
import me.avinas.tempo.ui.design.FloatingPeriodPill
import me.avinas.tempo.ui.design.FloatingPillClearance
import me.avinas.tempo.ui.design.HeroCard
import me.avinas.tempo.ui.design.LeadTile
import me.avinas.tempo.ui.design.NoteCard
import me.avinas.tempo.ui.design.SectionTitle
import me.avinas.tempo.ui.design.Sparkline
import me.avinas.tempo.ui.design.StatColumn
import me.avinas.tempo.ui.design.TempoCard
import me.avinas.tempo.ui.design.Delta
import me.avinas.tempo.ui.design.InlineMessage
import me.avinas.tempo.ui.design.LevelAvatar
import me.avinas.tempo.ui.design.Masthead
import me.avinas.tempo.ui.design.Numeral
import me.avinas.tempo.ui.design.RailItem
import me.avinas.tempo.ui.design.RankRail
import me.avinas.tempo.ui.design.SkeletonBox
import me.avinas.tempo.ui.design.SkeletonLine
import me.avinas.tempo.ui.design.SpotlightTile
import me.avinas.tempo.ui.design.TempoShapes
import me.avinas.tempo.ui.design.TempoSpace
import me.avinas.tempo.ui.design.TempoType
import me.avinas.tempo.ui.design.TextTabs
import me.avinas.tempo.ui.design.readingColumn
import me.avinas.tempo.ui.design.formatDuration
import me.avinas.tempo.ui.design.localizedDateFormatter
import me.avinas.tempo.ui.design.serifHeadline
import me.avinas.tempo.ui.theme.Tempo
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

val HomePeriods = listOf(TimeRange.THIS_WEEK, TimeRange.THIS_MONTH, TimeRange.THIS_YEAR, TimeRange.ALL_TIME)

/** What Home shows about the user's level; null when gamification is off. */
data class HomeLevel(val level: Int, val progress: Float)

/**
 * Home, stateless (DESIGN.md §7.1): masthead, a hero card with the total and its trend, the
 * Spotlight card, what's on rotation, today, notes, a footer, and the floating period pill.
 * Dialogs and view-model wiring stay in [HomeScreen].
 */
@Composable
fun HomeContent(
    state: HomeUiState,
    insights: List<InsightCardData>,
    isLoading: Boolean,
    level: HomeLevel?,
    storyAvailable: Boolean,
    storyViewed: Boolean,
    contentBottomPadding: Dp,
    onPeriodSelected: (TimeRange) -> Unit,
    onOpenProfile: () -> Unit,
    onOpenStats: () -> Unit,
    onOpenSpotlight: (ring: Boolean) -> Unit,
    onOpenTrack: (Long) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenToday: () -> Unit,
    onOpenSupportedApps: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    notice: (@Composable () -> Unit)? = null,
    spotlightModifier: Modifier = Modifier,
    onOpenPatterns: () -> Unit = {},
) {
    val c = Tempo.colors
    val margin = TempoSpace.screenMargin()
    val range = state.selectedTimeRange
    val updating = isLoading && state.hasData
    val dim by animateFloatAsState(if (updating) 0.6f else 1f, tween(180), label = "homeDim")
    val showTabs = !(state.isNewUser && !state.hasData)
    val userName = state.userName ?: stringResource(R.string.home_user_default)

    Box(modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(bottom = contentBottomPadding + if (showTabs) FloatingPillClearance else 0.dp),
            modifier = Modifier.fillMaxSize().statusBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item(key = "masthead") {
                val locale = me.avinas.tempo.ui.design.currentLocale()
                val kicker = remember(locale) { LocalDate.now().format(localizedDateFormatter("EEE d MMM", locale)) }
                val (full, serif) = homeHeadline(range, firstWeek = state.isNewUser && !state.hasData)
                Masthead(headline = serifHeadline(full, serif), kicker = kicker, modifier = Modifier.readingColumn(margin)) {
                    LevelAvatar(
                        imagePath = state.profileImagePath,
                        name = userName,
                        size = 44.dp,
                        progress = level?.progress,
                        onClick = onOpenProfile,
                        onClickLabel = stringResource(R.string.home_open_profile),
                    )
                }
            }

            if (updating) {
                item(key = "updating") {
                    LinearProgressIndicator(Modifier.readingColumn(margin).padding(top = 8.dp).height(2.dp), color = c.accent, trackColor = c.hairline)
                }
            }

            if (notice != null) {
                item(key = "notice") { Box(Modifier.readingColumn(margin).padding(top = 12.dp)) { notice() } }
            }

            when {
                state.error != null && !state.hasData && !isLoading -> item(key = "error") {
                    TempoCard(Modifier.readingColumn(margin).padding(top = 20.dp)) {
                        InlineMessage(
                            icon = Icons.Rounded.ErrorOutline,
                            text = stringResource(R.string.ln_home_error),
                            iconTint = c.negative,
                            actionLabel = stringResource(R.string.home_retry),
                            onAction = onRetry,
                        )
                    }
                }
                isLoading && !state.hasData -> item(key = "skeleton") { HomeSkeleton(Modifier.readingColumn(margin).padding(top = 20.dp)) }
                state.hasData -> homeSections(
                    state = state,
                    insights = insights,
                    margin = margin,
                    dim = dim,
                    storyAvailable = storyAvailable,
                    storyViewed = storyViewed,
                    spotlightModifier = spotlightModifier,
                    onOpenStats = onOpenStats,
                    onOpenSpotlight = onOpenSpotlight,
                    onOpenTrack = onOpenTrack,
                    onOpenArtist = onOpenArtist,
                    onOpenToday = onOpenToday,
                    onOpenPatterns = onOpenPatterns,
                )
                else -> item(key = "empty") {
                    HeroCard(Modifier.readingColumn(margin).padding(top = 20.dp)) {
                        if (!state.isNewUser) {
                            Numeral(value = "0m", phrase = periodPhrase(range))
                            Spacer(Modifier.height(20.dp))
                        }
                        InlineMessage(
                            icon = Icons.Rounded.Headphones,
                            text = stringResource(if (state.isNewUser) R.string.ln_home_new_user else R.string.ln_home_empty),
                            actionLabel = stringResource(R.string.ln_home_check_apps),
                            onAction = onOpenSupportedApps,
                            secondaryLabel = if (!state.isNewUser && range != TimeRange.ALL_TIME) stringResource(R.string.ln_home_see_all_time) else null,
                            onSecondary = { onPeriodSelected(TimeRange.ALL_TIME) },
                        )
                    }
                }
            }
        }

        if (showTabs) {
            FloatingPeriodPill(
                options = HomePeriods,
                selected = range,
                label = { periodTabLabel(it) },
                onSelect = onPeriodSelected,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = margin)
                    .padding(bottom = contentBottomPadding - 12.dp),
            )
        }
    }
}

private fun LazyListScope.homeSections(
    state: HomeUiState,
    insights: List<InsightCardData>,
    margin: Dp,
    dim: Float,
    storyAvailable: Boolean,
    storyViewed: Boolean,
    spotlightModifier: Modifier,
    onOpenStats: () -> Unit,
    onOpenSpotlight: (Boolean) -> Unit,
    onOpenTrack: (Long) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenToday: () -> Unit,
    onOpenPatterns: () -> Unit,
) {
    val range = state.selectedTimeRange
    item(key = "lead") {
        var scrub by remember(state.bars) { mutableStateOf<Int?>(null) }
        val scrubbed = scrub?.let { state.bars.getOrNull(it) }
        val total = formatDuration(state.listeningOverview?.totalListeningTimeMs ?: 0L)
        val phrase = periodPhrase(range)
        val delta = state.periodComparison?.timeChangePercent
        val busiest = state.bars.maxByOrNull { it.value }
        HeroCard(Modifier.readingColumn(margin).padding(top = 20.dp).graphicsLayer { alpha = dim }) {
            Numeral(
                value = if (scrubbed != null) formatDuration((scrubbed.value * 60_000).toLong()) else total,
                phrase = scrubbed?.description ?: phrase,
                accessibilityText = "$total $phrase",
            ) {
                if (scrubbed == null && range != TimeRange.ALL_TIME && delta != null && abs(delta) >= 0.5) {
                    Delta(delta, comparisonLabel(range))
                }
            }
            if (state.bars.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                AreaChart(
                    points = state.bars,
                    summary = if (busiest != null) stringResource(R.string.ln_bars_summary, busiest.description, formatDuration((busiest.value * 60_000).toLong())) else phrase,
                    onScrub = { scrub = it },
                )
            }
            Spacer(Modifier.height(18.dp))
            val longestContext = state.bars.takeIf { range == TimeRange.THIS_WEEK || range == TimeRange.THIS_MONTH }?.maxByOrNull { it.value }?.description
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatColumn(formatDuration(state.dailyAvgMinutes * 60_000), stringResource(R.string.ln_home_daily_average), Modifier.weight(1f))
                StatColumn(stringResource(R.string.ln_home_days_value, state.activeDaysCount, state.totalDaysCount), stringResource(R.string.ln_home_days_with_music), Modifier.weight(1f))
                StatColumn(formatDuration(state.peakDayMinutes * 60_000), stringResource(R.string.ln_home_longest_day), Modifier.weight(1f), caption = longestContext)
            }
        }
    }

    item(key = "spotlight") {
        SpotlightTile(
            title = stringResource(R.string.home_spotlight_title),
            subtitle = stringResource(R.string.ln_home_spotlight_subtitle),
            imageUrl = state.spotlightTopTrack?.albumArtUrl,
            storyAvailable = storyAvailable,
            storyViewed = storyViewed,
            onClick = { onOpenSpotlight(false) },
            onRingClick = { onOpenSpotlight(true) },
            modifier = Modifier.readingColumn(margin).padding(top = 12.dp).then(spotlightModifier),
        )
    }

    if (state.topTracks.isNotEmpty() || state.topArtist != null) {
        item(key = "rotation") {
            Column(Modifier.fillMaxWidth().padding(top = 28.dp).graphicsLayer { alpha = dim }, horizontalAlignment = Alignment.CenterHorizontally) {
                SectionTitle(stringResource(R.string.ln_section_on_rotation), actionLabel = stringResource(R.string.ln_link_charts), onAction = onOpenStats, modifier = Modifier.readingColumn(margin))
                if (state.topTracks.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    RankRail(
                        items = state.topTracks.map { t ->
                            RailItem(key = t.trackId, title = t.title, subtitle = t.artist, imageUrl = t.albumArtUrl, onClick = { onOpenTrack(t.trackId) })
                        },
                        contentPadding = PaddingValues(horizontal = margin - 4.dp),
                        modifier = Modifier.widthIn(max = TempoSpace.contentMaxWidth + margin * 2),
                    )
                }
                state.topArtist?.let { artist ->
                    Spacer(Modifier.height(12.dp))
                    LeadTile(
                        rankLabel = stringResource(R.string.ln_home_most_played_artist),
                        title = artist.artist,
                        subtitle = null,
                        value = pluralStringResource(R.plurals.redesign_plays, artist.playCount, artist.playCount),
                        valueCaption = formatDuration(artist.totalTimeMs),
                        imageUrl = artist.imageUrl,
                        circle = true,
                        artSize = 72.dp,
                        onClick = { onOpenArtist(artist.artistId?.takeIf { it > 0 }?.let { "id:$it" } ?: artist.artist) },
                        modifier = Modifier.readingColumn(margin),
                    )
                }
            }
        }
    }

    val today = state.todayOverview
    if (today != null && today.totalPlayCount > 0) {
        item(key = "today") {
            TempoCard(Modifier.readingColumn(margin).padding(top = 12.dp), onClick = onOpenToday) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.ln_section_today).uppercase(), style = TempoType.section, color = Tempo.colors.textTertiary)
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(formatDuration(today.totalListeningTimeMs), style = TempoType.ledgerValue, color = Tempo.colors.textPrimary)
                            Spacer(Modifier.width(8.dp))
                            Text(pluralStringResource(R.plurals.redesign_plays, today.totalPlayCount, today.totalPlayCount), style = TempoType.caption, color = Tempo.colors.textTertiary, modifier = Modifier.padding(bottom = 4.dp))
                        }
                    }
                    val hours = remember(state.todayHourlyDistribution) {
                        val byHour = state.todayHourlyDistribution.associate { it.hour to it.totalTimeMs.toFloat() }
                        val now = java.time.LocalTime.now().hour
                        (0..now).map { byHour[it] ?: 0f }
                    }
                    Sparkline(hours, Modifier.width(132.dp))
                }
                state.todayTopTrack?.let { t ->
                    Spacer(Modifier.height(12.dp))
                    Row(
                        Modifier.fillMaxWidth().clip(TempoShapes.md).background(Tempo.colors.surface2).padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        me.avinas.tempo.ui.design.Artwork(t.albumArtUrl, 40.dp, fallbackText = t.title)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(t.title, style = TempoType.body.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium), color = Tempo.colors.textPrimary, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            Text(t.artist, style = TempoType.caption, color = Tempo.colors.textTertiary, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        }
                        Text(stringResource(R.string.ln_link_details), style = TempoType.caption, color = Tempo.colors.textSecondary)
                    }
                }
            }
        }
    }

    val notes = insights.filterNot { it.payload is InsightPayload.TopArtistData || it.type == InsightType.RATE_APP || it.description.isBlank() }
    if (notes.isNotEmpty()) {
        item(key = "notes") {
            Column(Modifier.fillMaxWidth().padding(top = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                SectionTitle(stringResource(R.string.ln_section_notes), actionLabel = stringResource(R.string.ln_link_patterns), onAction = onOpenPatterns, modifier = Modifier.readingColumn(margin))
                Spacer(Modifier.height(4.dp))
                androidx.compose.foundation.lazy.LazyRow(
                    Modifier.widthIn(max = TempoSpace.contentMaxWidth + margin * 2).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = margin),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(notes.size) { i -> InsightNoteCard(notes[i]) }
                }
            }
        }
    }

    item(key = "footer") {
        Row(Modifier.readingColumn(margin).padding(top = 28.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(
                    when (range) {
                        TimeRange.THIS_MONTH -> R.string.ln_home_footer_month
                        TimeRange.THIS_YEAR -> R.string.ln_home_footer_year
                        TimeRange.ALL_TIME -> R.string.ln_home_footer_all
                        else -> R.string.ln_home_footer_week
                    },
                ),
                style = TempoType.phrase.copy(fontSize = 20.sp),
                color = Tempo.colors.textTertiary,
                modifier = Modifier.weight(1f),
            )
            // Patterns is reached from the Notes section; without notes, the footer is the way in.
            if (notes.isEmpty()) {
                me.avinas.tempo.ui.design.TextLink(stringResource(R.string.ln_link_patterns), onOpenPatterns)
            } else {
                me.avinas.tempo.ui.design.TextLink(stringResource(R.string.ln_home_footer_link), onOpenStats)
            }
        }
    }
}

/** An insight as a card in the Notes carousel. */
@Composable
fun InsightNoteCard(insight: InsightCardData, modifier: Modifier = Modifier) {
    NoteCard(
        icon = insightIcon(insight.type),
        text = insight.description,
        modifier = modifier,
        visual = insightVisual(insight),
    )
}

private fun insightVisual(insight: InsightCardData): (@Composable () -> Unit)? = when (val p = insight.payload) {
    is InsightPayload.PeakTimeData -> {
        {
            val byHour = p.hourlyDistribution.associate { it.hour to it.totalTimeMs.toFloat() }
            Sparkline((0 until 24).map { byHour[it] ?: 0f }, Modifier.fillMaxWidth(), highlight = p.peakHour)
        }
    }
    is InsightPayload.EngagementData -> {
        { me.avinas.tempo.ui.design.ProgressLine(p.completionRate.toFloat().let { if (it > 1f) it / 100f else it }, Modifier.padding(top = 12.dp), thickness = 4.dp) }
    }
    else -> null
}

fun insightIcon(type: InsightType): ImageVector = when (type) {
    InsightType.PEAK_TIME -> Icons.Rounded.Schedule
    InsightType.DISCOVERY -> Icons.Rounded.Explore
    InsightType.BINGE -> Icons.Rounded.Repeat
    InsightType.STREAK -> Icons.Rounded.Whatshot
    InsightType.MOOD -> Icons.Rounded.SentimentSatisfied
    InsightType.ENERGY, InsightType.DANCEABILITY, InsightType.TEMPO -> Icons.Rounded.Bolt
    InsightType.GENRE -> Icons.Rounded.LibraryMusic
    InsightType.LOYALTY -> Icons.Rounded.FavoriteBorder
    InsightType.ACOUSTICNESS, InsightType.AUDIO_PROFILE -> Icons.Rounded.GraphicEq
    InsightType.TOP_ARTIST -> Icons.Rounded.MusicNote
    InsightType.ENGAGEMENT, InsightType.PERSONALITY, InsightType.RATE_APP -> Icons.Rounded.Insights
}

@Composable
private fun HomeSkeleton(modifier: Modifier) {
    Column(modifier) {
        SkeletonLine(0.55f, 64.dp)
        Spacer(Modifier.height(10.dp))
        SkeletonLine(0.4f, 20.dp)
        Spacer(Modifier.height(24.dp))
        Row(Modifier.fillMaxWidth().height(120.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
            listOf(0.4f, 0.7f, 0.5f, 0.9f, 0.6f, 0.3f, 0.2f).forEach { SkeletonBox(Modifier.weight(1f).fillMaxHeight(it), TempoShapes.xs) }
        }
        Spacer(Modifier.height(24.dp))
        repeat(3) {
            SkeletonLine(0.7f, 22.dp)
            Spacer(Modifier.height(18.dp))
        }
        SkeletonBox(Modifier.fillMaxWidth().height(84.dp), TempoShapes.md)
    }
}

@Composable
private fun homeHeadline(range: TimeRange, firstWeek: Boolean): Pair<String, String> = when {
    firstWeek -> stringResource(R.string.ln_home_headline_first) to stringResource(R.string.ln_home_headline_first_serif)
    range == TimeRange.THIS_MONTH -> stringResource(R.string.ln_home_headline_month) to stringResource(R.string.ln_home_headline_month_serif)
    range == TimeRange.THIS_YEAR -> stringResource(R.string.ln_home_headline_year) to stringResource(R.string.ln_home_headline_year_serif)
    range == TimeRange.ALL_TIME -> stringResource(R.string.ln_home_headline_all) to stringResource(R.string.ln_home_headline_all_serif)
    else -> stringResource(R.string.ln_home_headline_week) to stringResource(R.string.ln_home_headline_week_serif)
}

@Composable
fun periodPhrase(range: TimeRange): String = stringResource(
    when (range) {
        TimeRange.THIS_MONTH -> R.string.ln_home_phrase_month
        TimeRange.THIS_YEAR -> R.string.ln_home_phrase_year
        TimeRange.ALL_TIME -> R.string.ln_home_phrase_all
        else -> R.string.ln_home_phrase_week
    },
)

@Composable
fun periodTabLabel(range: TimeRange): String = stringResource(
    when (range) {
        TimeRange.TODAY -> R.string.stats_range_today
        TimeRange.THIS_WEEK -> R.string.stats_range_week
        TimeRange.THIS_MONTH -> R.string.stats_range_month
        TimeRange.THIS_YEAR -> R.string.stats_range_year
        TimeRange.ALL_TIME -> R.string.stats_range_all_time
    },
)

@Composable
private fun comparisonLabel(range: TimeRange): String = stringResource(
    when (range) {
        TimeRange.TODAY -> R.string.home_vs_yesterday
        TimeRange.THIS_MONTH -> R.string.home_vs_last_month
        TimeRange.THIS_YEAR -> R.string.home_vs_last_year
        else -> R.string.home_vs_last_week
    },
)
