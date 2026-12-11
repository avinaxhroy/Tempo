package me.avinas.tempo.ui.patterns

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.runtime.collectAsState
import me.avinas.tempo.ui.stats.*
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.avinas.tempo.R
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.ui.design.BarDatum
import me.avinas.tempo.ui.design.InlineMessage
import me.avinas.tempo.ui.design.MeterRow
import me.avinas.tempo.ui.design.Numeral
import me.avinas.tempo.ui.design.SkeletonLine
import me.avinas.tempo.ui.design.SplitBar
import me.avinas.tempo.ui.design.TempoSpace
import me.avinas.tempo.ui.design.TempoType
import me.avinas.tempo.ui.design.formatCount
import me.avinas.tempo.ui.design.formatDuration
import me.avinas.tempo.ui.design.readingColumn
import me.avinas.tempo.ui.home.InsightNoteCard
import me.avinas.tempo.ui.design.AreaChart
import me.avinas.tempo.ui.design.CapsuleColumns
import me.avinas.tempo.ui.design.CardHeading
import me.avinas.tempo.ui.design.HeroCard
import me.avinas.tempo.ui.design.SectionTitle
import me.avinas.tempo.ui.design.StatColumn
import me.avinas.tempo.ui.design.TempoCard
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import me.avinas.tempo.ui.theme.Tempo
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Stats → Patterns (DESIGN.md §7.2): how and when you listen. A section with no data for the
 * period is left out, never shown empty.
 */
fun LazyListScope.patternsSection(
    patterns: PatternsData?,
    range: TimeRange,
    loading: Boolean,
    onCheckSupportedApps: () -> Unit,
) {
    if (loading || patterns == null) {
        item(key = "patterns_loading") {
            PatternsColumn(top = 24.dp) {
                SkeletonLine(0.45f, 64.dp)
                Spacer(Modifier.height(10.dp))
                SkeletonLine(0.6f, 20.dp)
                Spacer(Modifier.height(24.dp))
                SkeletonLine(1f, 110.dp)
            }
        }
        return
    }
    if (patterns.isEmpty) {
        item(key = "patterns_empty") {
            PatternsColumn(top = 24.dp) {
                InlineMessage(
                    icon = Icons.Rounded.Headphones,
                    text = stringResource(R.string.ln_home_empty),
                    actionLabel = stringResource(R.string.ln_home_check_apps),
                    onAction = onCheckSupportedApps,
                )
            }
        }
        return
    }

    val peak = patterns.hourly.filter { it.totalTimeMs > 0 }.maxByOrNull { it.totalTimeMs }
    if (peak != null) {
        item(key = "patterns_peak") {
            val locale = me.avinas.tempo.ui.design.currentLocale()
            val byHour = patterns.hourly.associate { it.hour to it.totalTimeMs }
            val points = (0 until 24).map { h ->
                BarDatum(
                    value = (byHour[h] ?: 0L) / 60_000f,
                    label = if (h % 6 == 0) hourLabel(h, locale) else null,
                    description = hourLabel(h, locale),
                    isCurrent = h == peak.hour,
                )
            }
            var scrub by remember(points) { mutableStateOf<Int?>(null) }
            val shown = scrub?.let { points[it] }
            PatternsColumn(top = 20.dp) {
                HeroCard {
                    Numeral(
                        value = shown?.let { formatDuration((it.value * 60_000).toLong()) } ?: hourLabel(peak.hour, locale),
                        phrase = shown?.description ?: stringResource(R.string.ln_patterns_peak_phrase),
                    )
                    Spacer(Modifier.height(16.dp))
                    AreaChart(points, summary = "${hourLabel(peak.hour, locale)} ${stringResource(R.string.ln_patterns_peak_phrase)}", height = 120.dp, onScrub = { scrub = it })
                }
            }
        }
    }

    val days = patterns.dayOfWeek.filter { it.totalTimeMs > 0 }
    if (days.isNotEmpty()) {
        item(key = "patterns_week") {
            val locale = me.avinas.tempo.ui.design.currentLocale()
            val byDay = patterns.dayOfWeek.associate { it.dayOfWeek to it.totalTimeMs }
            val busiest = days.maxBy { it.totalTimeMs }
            val busiestName = DayOfWeek.of(busiest.dayOfWeek).getDisplayName(TextStyle.FULL, locale)
            PatternsColumn {
                TempoCard {
                    CardHeading(stringResource(R.string.ln_patterns_your_week))
                    CapsuleColumns(
                        values = (1..7).map { (byDay[it] ?: 0L) / 60_000f },
                        labels = (1..7).map { DayOfWeek.of(it).getDisplayName(TextStyle.NARROW, locale) },
                        summary = stringResource(R.string.ln_patterns_biggest_day, busiestName),
                        highlight = busiest.dayOfWeek - 1,
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(stringResource(R.string.ln_patterns_biggest_day, busiestName.replaceFirstChar { it.titlecase(locale) }), style = TempoType.body, color = Tempo.colors.textSecondary)
                }
            }
        }
    }

    val discovery = patterns.discovery
    if (discovery != null && (discovery.newArtistsCount > 0 || discovery.newTracksCount > 0 || discovery.repeatListensCount > 0)) {
        item(key = "patterns_discovery") {
            val total = discovery.newTracksCount + discovery.repeatListensCount
            val newShare = if (total > 0) discovery.newTracksCount.toFloat() / total else 0f
            val newPct = (newShare * 100).roundToInt()
            PatternsColumn {
                TempoCard {
                    CardHeading(stringResource(R.string.ln_patterns_discovery))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        StatColumn(formatCount(discovery.newArtistsCount), stringResource(R.string.ln_patterns_new_artists), Modifier.weight(1f))
                        StatColumn(formatCount(discovery.newTracksCount), stringResource(R.string.ln_patterns_new_tracks), Modifier.weight(1f))
                    }
                    if (total > 0) {
                        Spacer(Modifier.height(16.dp))
                        SplitBar(newShare, stringResource(R.string.ln_patterns_split, newPct, 100 - newPct))
                    }
                    discovery.topNewArtist?.takeIf { it.isNotBlank() }?.let {
                        Spacer(Modifier.height(12.dp))
                        Text(stringResource(R.string.ln_patterns_best_find, it), style = TempoType.body, color = Tempo.colors.textSecondary)
                    }
                }
            }
        }
    }

    if (patterns.genres.isNotEmpty()) {
        item(key = "patterns_genres") {
            val max = patterns.genres.maxOf { it.totalTimeMs }.coerceAtLeast(1L)
            val locale = me.avinas.tempo.ui.design.currentLocale()
            PatternsColumn {
                TempoCard {
                    CardHeading(stringResource(R.string.ln_patterns_genres))
                    patterns.genres.forEachIndexed { i, g ->
                        MeterRow(
                            label = g.genre.replaceFirstChar { it.titlecase(locale) },
                            fraction = g.totalTimeMs.toFloat() / max,
                            value = formatDuration(g.totalTimeMs),
                            emphasised = i == 0,
                        )
                    }
                }
            }
        }
    }

    val audio = patterns.audio
    if (audio != null && audio.tracksWithFeatures > 0) {
        item(key = "patterns_sound") {
            PatternsColumn {
                TempoCard {
                    CardHeading(
                        stringResource(R.string.ln_patterns_sound),
                        trailing = audio.averageTempo.takeIf { it > 0f }?.let { stringResource(R.string.ln_patterns_bpm, it.roundToInt()) },
                    )
                    MeterRow(stringResource(R.string.ln_patterns_energy), audio.averageEnergy, pct(audio.averageEnergy))
                    MeterRow(stringResource(R.string.ln_patterns_mood), audio.averageValence, pct(audio.averageValence))
                    MeterRow(stringResource(R.string.ln_patterns_dance), audio.averageDanceability, pct(audio.averageDanceability))
                    MeterRow(stringResource(R.string.ln_patterns_acoustic), audio.averageAcousticness, pct(audio.averageAcousticness))
                }
            }
        }
    }

    val notes = patterns.insights.filter { it.description.isNotBlank() && it.type != me.avinas.tempo.data.stats.InsightType.RATE_APP }
    if (notes.isNotEmpty()) {
        item(key = "patterns_notes") {
            val margin = TempoSpace.screenMargin()
            Column(Modifier.fillMaxWidth().padding(top = 24.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                SectionTitle(stringResource(R.string.ln_section_notes), modifier = Modifier.readingColumn(margin))
                androidx.compose.foundation.lazy.LazyRow(
                    Modifier.fillMaxWidth(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = margin),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(notes.size) { i -> InsightNoteCard(notes[i]) }
                }
            }
        }
    }
}

@Composable
private fun PatternsColumn(top: androidx.compose.ui.unit.Dp = 12.dp, content: @Composable () -> Unit) {
    val margin = TempoSpace.screenMargin()
    Column(Modifier.readingColumn(margin).padding(top = top)) { content() }
}

private fun pct(v: Float) = "${(v.coerceIn(0f, 1f) * 100).roundToInt()}%"

/** "11 PM" / "23:00" in the user's clock style, without minutes when the locale allows. */
private fun hourLabel(hour: Int, locale: Locale): String =
    LocalTime.of(hour, 0).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale))
        .replace(Regex("""[:.]00(?=[\s\u00A0\u202F]*[^\d\s])"""), "")

/** Patterns as its own screen, opened from Home. Follows the shared period. */
@Composable
fun PatternsScreen(
    onBack: () -> Unit,
    onNavigateToSupportedApps: () -> Unit,
    viewModel: PatternsViewModel = androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    PatternsScreenContent(state, onBack, viewModel::onPeriodSelected, onNavigateToSupportedApps)
}

@Composable
fun PatternsScreenContent(
    state: PatternsUiState,
    onBack: () -> Unit,
    onPeriodSelected: (TimeRange) -> Unit,
    onCheckSupportedApps: () -> Unit,
) {
    val margin = TempoSpace.screenMargin()
    val bottomInset = me.avinas.tempo.ui.design.rememberContentBottomPadding(withNavBar = false, extra = 16.dp)
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
        me.avinas.tempo.ui.design.AuroraBackground()
        androidx.compose.foundation.lazy.LazyColumn(
            Modifier.fillMaxSize().statusBarsPadding(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = bottomInset + me.avinas.tempo.ui.design.FloatingPillClearance),
            horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
        ) {
            item(key = "top") {
                Column(Modifier.readingColumn(margin)) {
                    me.avinas.tempo.ui.design.MastheadAction(
                        androidx.compose.material.icons.Icons.AutoMirrored.Rounded.ArrowBack,
                        stringResource(R.string.common_back),
                        onBack,
                        Modifier.offset(x = (-12).dp),
                    )
                    me.avinas.tempo.ui.design.Masthead(
                        headline = me.avinas.tempo.ui.design.serifHeadline(
                            stringResource(R.string.ln_stats_headline_patterns),
                            stringResource(R.string.ln_stats_headline_patterns_serif),
                        ),
                        kicker = me.avinas.tempo.ui.home.periodTabLabel(state.range),
                        modifier = Modifier.padding(top = 0.dp),
                    )
                }
            }
            patternsSection(patterns = state.data, range = state.range, loading = state.data == null, onCheckSupportedApps = onCheckSupportedApps)
        }
        me.avinas.tempo.ui.design.FloatingPeriodPill(
            options = me.avinas.tempo.ui.home.HomePeriods,
            selected = state.range,
            label = { me.avinas.tempo.ui.home.periodTabLabel(it) },
            onSelect = onPeriodSelected,
            modifier = Modifier.align(androidx.compose.ui.Alignment.BottomCenter).padding(horizontal = margin).padding(bottom = bottomInset),
        )
    }
}
