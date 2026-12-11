package me.avinas.tempo.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import me.avinas.tempo.R
import me.avinas.tempo.ui.design.BodyText
import me.avinas.tempo.ui.design.ButtonTone
import me.avinas.tempo.ui.design.GroupStack
import me.avinas.tempo.ui.design.HeroCard
import me.avinas.tempo.ui.design.PrimaryButton
import me.avinas.tempo.ui.design.ProgressLine
import me.avinas.tempo.ui.design.RowButton
import me.avinas.tempo.ui.design.RowGroup
import me.avinas.tempo.ui.design.SettingsPageScaffold
import me.avinas.tempo.ui.design.SettingsRow
import me.avinas.tempo.ui.design.TempoCard
import me.avinas.tempo.ui.design.TempoProgressBar
import me.avinas.tempo.ui.design.TempoType
import me.avinas.tempo.ui.theme.Tempo

/**
 * Enrichment Report screen.
 *
 * Shows library-wide analytics: how many songs have metadata / cover art vs. how many don't,
 * and lets the user trigger a bulk "Enrich All" sweep that runs in the background (survives
 * leaving the screen) with a live progress bar and a cancel option.
 */
@Composable
fun EnrichmentReportScreen(
    onNavigateBack: () -> Unit,
    viewModel: EnrichmentReportViewModel = hiltViewModel()
) {
    val stats by viewModel.stats.collectAsStateWithLifecycle()
    val progress by viewModel.bulkProgress.collectAsStateWithLifecycle()
    val blockedNotFound by viewModel.blockedNotFound.collectAsStateWithLifecycle()

    // Poll DB counts while the sweep is running so the breakdown stays current.
    LaunchedEffect(progress.isRunning) {
        if (progress.isRunning) {
            while (true) {
                delay(3000)
                viewModel.refresh()
            }
        }
    }

    // When a sweep finishes (or is cancelled), do one final refresh so the numbers
    // reflect the end state immediately instead of staying stale.
    LaunchedEffect(progress.isRunning, progress.isDone) {
        if (!progress.isRunning && (progress.isDone || progress.total > 0)) {
            viewModel.refresh()
        }
    }

    EnrichmentReportContent(
        stats = stats,
        progress = progress,
        blockedNotFound = blockedNotFound,
        onBack = onNavigateBack,
        onStart = { viewModel.startEnrichAll() },
        onCancel = { viewModel.cancelEnrichAll() },
    )
}

@Composable
internal fun EnrichmentReportContent(
    stats: EnrichmentReportViewModel.Stats,
    progress: EnrichmentReportViewModel.BulkProgress,
    blockedNotFound: Int,
    onBack: () -> Unit,
    onStart: () -> Unit,
    onCancel: () -> Unit,
) {
    val c = Tempo.colors
    SettingsPageScaffold(
        title = stringResource(R.string.enrichment_report_title),
        onBack = onBack,
        lead = stringResource(R.string.enrichment_report_description),
    ) {
        GroupStack {
            HeroCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Coverage(
                        label = stringResource(R.string.enrichment_report_coverage),
                        percent = stats.coveragePercent,
                        summary = "${stats.enriched} / ${stats.totalTracks}",
                        modifier = Modifier.weight(1f),
                    )
                    Coverage(
                        label = stringResource(R.string.enrichment_report_art_coverage),
                        percent = stats.artCoveragePercent,
                        summary = "${stats.withAlbumArt} / ${stats.totalTracks}",
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            if (progress.isRunning) {
                TempoCard {
                    Text(
                        text = when {
                            progress.total > 0 ->
                                stringResource(R.string.enrichment_report_progress, progress.processed, progress.total)
                            progress.isWaiting -> stringResource(R.string.enrichment_report_waiting)
                            else -> stringResource(R.string.enrichment_report_starting)
                        },
                        style = TempoType.bodyStrong,
                        color = c.textPrimary,
                    )
                    Spacer(Modifier.height(14.dp))
                    TempoProgressBar(
                        progress = if (progress.total > 0) (progress.processed.toFloat() / progress.total).coerceIn(0f, 1f) else 0f,
                        height = 6.dp,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("${progress.percent}%", style = TempoType.captionNum, color = c.textTertiary, modifier = Modifier.weight(1f))
                        RowButton(stringResource(R.string.enrichment_report_cancel), onCancel)
                    }
                }
            } else {
                val nothingToDo = stats.unenriched == 0
                TempoCard {
                    Text(stringResource(R.string.enrichment_report_enrich_all), style = TempoType.bodyStrong, color = c.textPrimary)
                    Spacer(Modifier.height(4.dp))
                    BodyText(stringResource(R.string.enrichment_report_enrich_all_desc), color = c.textTertiary)
                    Spacer(Modifier.height(16.dp))
                    if (nothingToDo) {
                        BodyText(stringResource(R.string.enrichment_report_nothing_to_do), color = c.textSecondary)
                    } else {
                        PrimaryButton(
                            text = stringResource(R.string.enrichment_report_enrich_all_button, stats.unenriched),
                            onClick = onStart,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    // Songs that failed every lookup recently are skipped by the sweep for 7 days
                    // (rate-limit / abuse guard); say so instead of leaving the count unexplained.
                    if (blockedNotFound > 0) {
                        Spacer(Modifier.height(12.dp))
                        Text(stringResource(R.string.enrichment_report_blocked, blockedNotFound), style = TempoType.caption, color = c.textTertiary)
                    }
                }
                if (progress.isDone && stats.totalTracks > 0) {
                    Text(stringResource(R.string.enrichment_report_complete), style = TempoType.caption, color = c.textTertiary)
                }
            }

            RowGroup(label = stringResource(R.string.enrichment_report_art_coverage)) {
                Divider()
                Count(stringResource(R.string.enrichment_report_with_art), stats.withAlbumArt)
                Divider()
                Count(stringResource(R.string.enrichment_report_without_art), stats.withoutAlbumArt)
            }

            RowGroup(label = stringResource(R.string.enrichment_report_coverage)) {
                Divider()
                Count(stringResource(R.string.enrichment_report_enriched), stats.enriched)
                Divider()
                Count(stringResource(R.string.enrichment_report_pending), stats.pending)
                Divider()
                Count(stringResource(R.string.enrichment_report_failed), stats.failed)
                Divider()
                Count(stringResource(R.string.enrichment_report_skipped), stats.skipped)
                Divider()
                Count(stringResource(R.string.enrichment_report_not_found), stats.notFound)
                if (stats.notQueued > 0) {
                    Divider()
                    Count(stringResource(R.string.enrichment_report_not_queued), stats.notQueued)
                }
            }
        }
    }
}

@Composable
private fun Coverage(label: String, percent: Int, summary: String, modifier: Modifier = Modifier) {
    val c = Tempo.colors
    Column(modifier) {
        Text(label, style = TempoType.caption, color = c.textTertiary, maxLines = 2)
        Spacer(Modifier.height(6.dp))
        Text("$percent%", style = TempoType.numeralCompact.copy(fontSize = 44.sp, lineHeight = 48.sp), color = c.textPrimary)
        Spacer(Modifier.height(10.dp))
        ProgressLine(progress = percent / 100f, thickness = 4.dp)
        Spacer(Modifier.height(6.dp))
        Text(summary, style = TempoType.captionNum, color = c.textTertiary)
    }
}

@Composable
private fun Count(label: String, value: Int) {
    SettingsRow(title = label, value = "$value", showChevron = false)
}
