package me.avinas.tempo.ui.musicolet

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.avinas.tempo.R
import me.avinas.tempo.data.musicolet.MusicoletImportService
import me.avinas.tempo.ui.components.importflow.ImportCompletedCard
import me.avinas.tempo.ui.components.importflow.ImportErrorCard
import me.avinas.tempo.ui.components.importflow.ImportFileHeroCard
import me.avinas.tempo.ui.components.importflow.ImportHowToCard
import me.avinas.tempo.ui.components.importflow.ImportNote
import me.avinas.tempo.ui.components.importflow.ImportProgressCard
import me.avinas.tempo.ui.components.importflow.ImportScreenScaffold
import me.avinas.tempo.ui.components.importflow.UriListSaver
import me.avinas.tempo.ui.components.importflow.formatImportCount
import me.avinas.tempo.ui.components.importflow.rememberImportSelectionLabel
import me.avinas.tempo.ui.theme.TextPrimary
import me.avinas.tempo.ui.theme.TextSecondary
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Musicolet's own accent, so the screen reads as its importer rather than a generic one. */
private val MusicoletAccent = Color(0xFF6E56CF)

private val MUSICOLET_IMPORT_MIME_TYPES =
    arrayOf("application/zip", "application/x-zip", "*/*")

@Composable
fun MusicoletImportScreen(
    onNavigateBack: () -> Unit,
    viewModel: MusicoletImportViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val importState by viewModel.importState.collectAsStateWithLifecycle()
    val includeUndated by viewModel.includeUndatedPlays.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var selectedUris by rememberSaveable(stateSaver = UriListSaver) { mutableStateOf<List<Uri>>(emptyList()) }

    val filePickerLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenMultipleDocuments(),
        ) { uris ->
            if (uris.isNotEmpty()) {
                selectedUris = uris
            }
        }

    val isTerminalState =
        uiState is MusicoletImportUiState.Completed || uiState is MusicoletImportUiState.Error

    val musicoletIcon = ImageVector.vectorResource(id = R.drawable.ic_import_musicolet)

    ImportScreenScaffold(
        title = stringResource(R.string.settings_import_musicolet),
        serviceIcon = musicoletIcon,
        serviceAccent = MusicoletAccent,
        onNavigateBack = onNavigateBack,
        onBackOverride =
            if (isTerminalState) {
                {
                    viewModel.resetState()
                    onNavigateBack()
                }
            } else {
                null
            },
    ) {
        when (val state = uiState) {
            is MusicoletImportUiState.Idle -> {
                val selectionLabel = rememberImportSelectionLabel(context = context, uris = selectedUris)
                ImportFileHeroCard(
                    serviceIcon = musicoletIcon,
                    serviceAccent = MusicoletAccent,
                    title = stringResource(R.string.musicolet_import_intro_title),
                    description = stringResource(R.string.musicolet_import_intro_desc),
                    selectLabel = stringResource(R.string.musicolet_import_select_file),
                    startImportLabel = stringResource(R.string.import_common_start),
                    selectedLabel = selectionLabel,
                    onSelect = { filePickerLauncher.launch(MUSICOLET_IMPORT_MIME_TYPES) },
                    onClear = { selectedUris = emptyList() },
                    onImport = {
                        if (selectedUris.isNotEmpty()) {
                            viewModel.importFiles(context, selectedUris)
                        }
                    },
                    optionsContent = {
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable(
                                        role = Role.Switch,
                                        onClick = { viewModel.setIncludeUndatedPlays(!includeUndated) },
                                    )
                                    .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.musicolet_import_undated_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary,
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = stringResource(R.string.musicolet_import_undated_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Switch(
                                checked = includeUndated,
                                onCheckedChange = viewModel::setIncludeUndatedPlays,
                            )
                        }
                    },
                )

                Spacer(modifier = Modifier.height(14.dp))

                ImportHowToCard(
                    title = stringResource(R.string.musicolet_import_how_to_title),
                    notes = listOf(stringResource(R.string.musicolet_import_how_to_safe)),
                ) {
                    Text(
                        text = stringResource(R.string.musicolet_import_how_to_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
            }

            is MusicoletImportUiState.Importing -> {
                val (message, progress) =
                    when (val current = importState) {
                        is MusicoletImportService.ImportState.Parsing -> {
                            val label =
                                current.detail
                                    ?: if (current.fileName.isNotBlank()) {
                                        stringResource(R.string.musicolet_import_reading, current.fileName)
                                    } else {
                                        stringResource(R.string.musicolet_import_reading_fallback)
                                    }
                            val frac =
                                current.progressFraction
                                    ?: (current.filesProcessed.toFloat() / current.totalFiles.coerceAtLeast(1))
                            label to frac
                        }

                        is MusicoletImportService.ImportState.Importing -> {
                            val label =
                                stringResource(
                                    R.string.musicolet_import_progress,
                                    formatImportCount(current.current),
                                    formatImportCount(current.total),
                                    formatImportCount(current.tracksImported),
                                    formatImportCount(current.eventsCreated),
                                )
                            val frac =
                                current.progressFraction
                                    ?: (current.current.toFloat() / current.total.coerceAtLeast(1))
                            label to frac
                        }

                        else -> stringResource(R.string.musicolet_import_preparing) to 0f
                    }

                ImportProgressCard(
                    serviceIcon = musicoletIcon,
                    serviceAccent = MusicoletAccent,
                    title = stringResource(R.string.musicolet_import_importing),
                    message = message,
                    progress = progress,
                    onCancel = { viewModel.cancelImport(context) },
                )
            }

            is MusicoletImportUiState.Completed -> {
                CompletedContent(
                    result = state.result,
                    onDone = {
                        selectedUris = emptyList()
                        viewModel.resetState()
                        onNavigateBack()
                    },
                    onImportAnother = {
                        selectedUris = emptyList()
                        viewModel.resetState()
                    },
                )
            }

            is MusicoletImportUiState.Error -> {
                ImportErrorCard(
                    title = stringResource(R.string.musicolet_import_failed),
                    message = state.message,
                    onRetry = { viewModel.resetState() },
                    onBack = {
                        viewModel.resetState()
                        onNavigateBack()
                    },
                )
            }
        }
    }
}

@Composable
private fun CompletedContent(
    result: MusicoletImportService.ImportResult,
    onDone: () -> Unit,
    onImportAnother: () -> Unit,
) {
    val stats =
        buildList {
            add(stringResource(R.string.musicolet_import_stat_songs) to formatImportCount(result.songsImported))
            add(stringResource(R.string.musicolet_import_stat_events) to formatImportCount(result.eventsCreated))
            add(stringResource(R.string.musicolet_import_stat_tracks) to formatImportCount(result.tracksImported))
            add(stringResource(R.string.musicolet_import_stat_duplicates) to formatImportCount(result.duplicatesSkipped))
            if (result.periodFilesRead > 0) {
                add(stringResource(R.string.musicolet_import_stat_periods) to formatImportCount(result.periodFilesRead))
            }
            if (result.lastPlayedAnchors > 0) {
                add(stringResource(R.string.musicolet_import_stat_anchors) to formatImportCount(result.lastPlayedAnchors))
            }
        }

    val period = formatPeriod(result.earliestPlayMs, result.latestPlayMs)
    val notes =
        buildList {
            if (result.undatedPlays > 0) {
                val msg =
                    if (result.anchoredUndatedPlays > 0) {
                        stringResource(
                            R.string.musicolet_import_undated_anchored,
                            formatImportCount(result.anchoredUndatedPlays),
                        )
                    } else {
                        stringResource(
                            R.string.musicolet_import_undated_omitted,
                            formatImportCount(result.undatedPlays),
                        )
                    }
                add(ImportNote(msg))
            }
            if (result.unmatchedPeriodPlays > 0) {
                add(
                    ImportNote(
                        stringResource(
                            R.string.musicolet_import_unmatched_periods,
                            formatImportCount(result.unmatchedPeriodPlays),
                        ),
                    ),
                )
            }
            if (result.droppedPlays > 0) {
                add(
                    ImportNote(
                        stringResource(
                            R.string.musicolet_import_dropped_plays,
                            formatImportCount(result.droppedPlays),
                        ),
                        isWarning = true,
                    ),
                )
            }
            if (result.truncated) {
                add(ImportNote(stringResource(R.string.musicolet_import_truncated), isWarning = true))
            }
        }

    ImportCompletedCard(
        title = stringResource(R.string.musicolet_import_complete),
        subtitle = period?.let { stringResource(R.string.musicolet_import_covers_period, it) },
        stats = stats,
        notes = notes,
        warningsTitle =
            if (result.warnings.isNotEmpty()) {
                stringResource(R.string.musicolet_import_warnings_title)
            } else {
                null
            },
        warnings = result.warnings.take(5),
        onDone = onDone,
        importAnotherLabel = stringResource(R.string.musicolet_import_another),
        onImportAnother = onImportAnother,
    )
}

/** `Mar 2019 – Oct 2026`, or null when the import placed no dated plays. */
private fun formatPeriod(
    earliestMs: Long?,
    latestMs: Long?,
): String? {
    if (earliestMs == null || latestMs == null) return null
    val formatter = DateTimeFormatter.ofPattern("MMM yyyy", Locale.getDefault())
    val zone = ZoneId.systemDefault()
    val start = Instant.ofEpochMilli(earliestMs).atZone(zone).format(formatter)
    val end = Instant.ofEpochMilli(latestMs).atZone(zone).format(formatter)
    return if (start == end) start else "$start – $end"
}
