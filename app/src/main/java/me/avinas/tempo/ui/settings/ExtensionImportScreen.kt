package me.avinas.tempo.ui.settings

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.avinas.tempo.R
import me.avinas.tempo.data.desktop.ExtensionPlaysImportService
import me.avinas.tempo.ui.components.importflow.ImportCompletedCard
import me.avinas.tempo.ui.components.importflow.ImportErrorCard
import me.avinas.tempo.ui.components.importflow.ImportFileHeroCard
import me.avinas.tempo.ui.components.importflow.ImportHowToCard
import me.avinas.tempo.ui.components.importflow.ImportNote
import me.avinas.tempo.ui.components.importflow.ImportProgressCard
import me.avinas.tempo.ui.components.importflow.ImportScreenScaffold
import me.avinas.tempo.ui.components.importflow.formatImportCount
import me.avinas.tempo.ui.components.importflow.rememberImportSelectionLabel
import me.avinas.tempo.ui.theme.TempoPrimary
import me.avinas.tempo.ui.theme.TextSecondary

private val EXTENSION_IMPORT_MIME_TYPES =
    arrayOf("application/json", "text/plain", "application/octet-stream")

/**
 * Screen for importing plays exported from the Tempo Stats browser extension.
 */
@Composable
fun ExtensionImportScreen(
    onNavigateBack: () -> Unit,
    viewModel: ExtensionImportViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val importState by viewModel.importState.collectAsStateWithLifecycle()
    val selectedUris by viewModel.selectedUris.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val appContext = context.applicationContext

    val filePicker =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenMultipleDocuments(),
        ) { uris ->
            if (uris.isNotEmpty()) {
                // Persist read permissions for selected documents across process restarts.
                uris.forEach { uri ->
                    try {
                        appContext.contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION,
                        )
                    } catch (_: SecurityException) {
                    }
                }
                viewModel.setSelectedUris(uris)
            }
        }

    val isTerminalState =
        uiState is ExtensionImportUiState.Completed || uiState is ExtensionImportUiState.Error

    val extensionIcon = ImageVector.vectorResource(id = R.drawable.ic_import_browser_extension)

    ImportScreenScaffold(
        title = stringResource(R.string.extension_import_title),
        serviceIcon = extensionIcon,
        serviceAccent = TempoPrimary,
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
            ExtensionImportUiState.Idle -> {
                val selectionLabel = rememberImportSelectionLabel(context = context, uris = selectedUris)
                ImportFileHeroCard(
                    serviceIcon = extensionIcon,
                    serviceAccent = TempoPrimary,
                    title = stringResource(R.string.extension_import_headline),
                    description = stringResource(R.string.settings_import_extension_desc),
                    selectLabel = stringResource(R.string.extension_import_choose_file),
                    startImportLabel = stringResource(R.string.extension_import_button),
                    selectedLabel = selectionLabel,
                    onSelect = { filePicker.launch(EXTENSION_IMPORT_MIME_TYPES) },
                    onClear = viewModel::clearSelectedUris,
                    onImport = viewModel::startImport,
                )

                Spacer(modifier = Modifier.height(14.dp))

                ImportHowToCard(
                    title = stringResource(R.string.extension_import_headline),
                ) {
                    Text(
                        text = stringResource(R.string.extension_import_how_to),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
            }

            ExtensionImportUiState.Importing -> {
                val message =
                    when (val current = importState) {
                        is ExtensionPlaysImportService.ImportState.Parsing -> {
                            val fileMsg = stringResource(R.string.extension_import_parsing, current.fileName)
                            if (current.fileCount > 1) {
                                "$fileMsg (${stringResource(R.string.extension_import_file_counter, current.fileIndex + 1, current.fileCount)})"
                            } else {
                                fileMsg
                            }
                        }

                        is ExtensionPlaysImportService.ImportState.Importing ->
                            stringResource(R.string.extension_import_progress, current.processed)

                        else -> stringResource(R.string.extension_import_running)
                    }

                val liveStats =
                    when (val current = importState) {
                        is ExtensionPlaysImportService.ImportState.Importing ->
                            listOf(
                                stringResource(R.string.extension_import_stat_imported) to formatImportCount(current.imported),
                            )

                        else -> emptyList()
                    }

                ImportProgressCard(
                    serviceIcon = extensionIcon,
                    serviceAccent = TempoPrimary,
                    title = stringResource(R.string.extension_import_running),
                    message = message,
                    progress = null,
                    stats = liveStats,
                    onCancel = viewModel::cancelImport,
                )
            }

            is ExtensionImportUiState.Completed -> {
                val result = state.result
                val stats =
                    buildList {
                        add(stringResource(R.string.extension_import_stat_imported) to formatImportCount(result.eventsImported))
                        add(stringResource(R.string.extension_import_stat_duplicates) to formatImportCount(result.duplicatesSkipped))
                        add(stringResource(R.string.extension_import_stat_tracks) to formatImportCount(result.tracksCreated))
                        if (result.tooShortSkipped > 0) {
                            add(stringResource(R.string.extension_import_stat_too_short) to formatImportCount(result.tooShortSkipped))
                        }
                        if (result.malformedSkipped > 0) {
                            add(stringResource(R.string.extension_import_stat_unreadable) to formatImportCount(result.malformedSkipped))
                        }
                        add(stringResource(R.string.extension_import_stat_files) to formatImportCount(result.filesProcessed))
                    }
                val notes =
                    if (result.truncated) {
                        listOf(ImportNote(stringResource(R.string.extension_import_truncated), isWarning = true))
                    } else {
                        emptyList()
                    }

                ImportCompletedCard(
                    title = stringResource(R.string.extension_import_result_title),
                    stats = stats,
                    notes = notes,
                    warnings = result.errors.take(5),
                    doneLabel = stringResource(R.string.extension_import_done),
                    onDone = {
                        viewModel.resetState()
                        onNavigateBack()
                    },
                    importAnotherLabel = stringResource(R.string.import_common_import_another),
                    onImportAnother = { viewModel.resetState() },
                )
            }

            is ExtensionImportUiState.Error -> {
                ImportErrorCard(
                    title = stringResource(R.string.extension_import_failed_title),
                    message = state.message,
                    retryLabel = stringResource(R.string.extension_import_retry),
                    backLabel = stringResource(R.string.settings_back),
                    onRetry = viewModel::resetUiToIdle,
                    onBack = {
                        viewModel.resetState()
                        onNavigateBack()
                    },
                )
            }
        }
    }
}
