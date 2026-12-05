package me.avinas.tempo.ui.deezer

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.avinas.tempo.R
import me.avinas.tempo.data.deezer.DeezerDataImportService
import me.avinas.tempo.ui.components.importflow.ImportCompletedCard
import me.avinas.tempo.ui.components.importflow.ImportErrorCard
import me.avinas.tempo.ui.components.importflow.ImportFileHeroCard
import me.avinas.tempo.ui.components.importflow.ImportHowToCard
import me.avinas.tempo.ui.components.importflow.ImportProgressCard
import me.avinas.tempo.ui.components.importflow.ImportScreenScaffold
import me.avinas.tempo.ui.components.importflow.UriListSaver
import me.avinas.tempo.ui.components.importflow.formatImportCount
import me.avinas.tempo.ui.components.importflow.rememberImportSelectionLabel
import me.avinas.tempo.ui.theme.TempoPrimary
import me.avinas.tempo.ui.theme.TextSecondary

private val DeezerPurple = Color(0xFFA238FF)

internal val DEEZER_IMPORT_MIME_TYPES =
    arrayOf(
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "application/zip",
        "application/octet-stream",
        "*/*",
    )

@Composable
fun DeezerImportScreen(
    onNavigateBack: () -> Unit,
    viewModel: DeezerImportViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val importState by viewModel.importState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var selectedUris by rememberSaveable(stateSaver = UriListSaver) { mutableStateOf<List<Uri>>(emptyList()) }

    val picker =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenMultipleDocuments(),
        ) { uris ->
            if (uris.isNotEmpty()) {
                selectedUris = uris
            }
        }

    val isTerminalState =
        uiState is DeezerImportUiState.Completed || uiState is DeezerImportUiState.Error

    val deezerIcon = ImageVector.vectorResource(id = R.drawable.ic_import_deezer)

    ImportScreenScaffold(
        title = stringResource(R.string.settings_import_deezer),
        serviceIcon = deezerIcon,
        serviceAccent = DeezerPurple,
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
            DeezerImportUiState.Idle -> {
                val selectionLabel = rememberImportSelectionLabel(context = context, uris = selectedUris)
                ImportFileHeroCard(
                    serviceIcon = deezerIcon,
                    serviceAccent = DeezerPurple,
                    title = stringResource(R.string.deezer_import_intro_title),
                    description = stringResource(R.string.deezer_import_intro_desc),
                    selectLabel = stringResource(R.string.deezer_import_select_file),
                    startImportLabel = stringResource(R.string.deezer_import_start),
                    selectedLabel = selectionLabel,
                    onSelect = { picker.launch(DEEZER_IMPORT_MIME_TYPES) },
                    onClear = { selectedUris = emptyList() },
                    onImport = {
                        if (selectedUris.isNotEmpty()) {
                            viewModel.importFiles(context, selectedUris)
                        }
                    },
                )

                Spacer(modifier = Modifier.height(14.dp))

                DeezerHowToCard()
            }

            DeezerImportUiState.Staging -> {
                ImportProgressCard(
                    serviceIcon = deezerIcon,
                    serviceAccent = DeezerPurple,
                    title = stringResource(R.string.deezer_import_preparing),
                    message = stringResource(R.string.deezer_import_staging_hint),
                    progress = null,
                    cancelLabel = stringResource(R.string.deezer_import_cancel),
                    onCancel = viewModel::cancelImport,
                )
            }

            DeezerImportUiState.Importing -> {
                val (message, progress) =
                    when (val current = importState) {
                        is DeezerDataImportService.ImportState.Parsing ->
                            stringResource(R.string.deezer_import_reading, current.fileName) to 0.05f

                        is DeezerDataImportService.ImportState.Importing -> {
                            val text =
                                if (current.total > 0) {
                                    stringResource(
                                        R.string.deezer_import_progress,
                                        current.current,
                                        current.total,
                                        current.tracksImported,
                                        current.eventsCreated,
                                    )
                                } else {
                                    stringResource(
                                        R.string.deezer_import_progress_streaming,
                                        current.current,
                                        current.tracksImported,
                                        current.eventsCreated,
                                    )
                                }
                            val fraction =
                                current.progressFraction
                                    ?: (current.current.toFloat() / current.total.coerceAtLeast(1))
                            text to fraction
                        }

                        else -> stringResource(R.string.deezer_import_preparing) to 0f
                    }

                ImportProgressCard(
                    serviceIcon = deezerIcon,
                    serviceAccent = DeezerPurple,
                    title = stringResource(R.string.deezer_import_importing),
                    message = message,
                    progress = progress,
                    hint = stringResource(R.string.deezer_import_background_hint),
                    cancelLabel = stringResource(R.string.deezer_import_cancel),
                    onCancel = viewModel::cancelImport,
                )
            }

            is DeezerImportUiState.Completed -> {
                CompletedContent(
                    result = state.result,
                    onDone = {
                        viewModel.resetState()
                        onNavigateBack()
                    },
                    onImportAnother = {
                        selectedUris = emptyList()
                        viewModel.resetState()
                    },
                )
            }

            is DeezerImportUiState.Error -> {
                ImportErrorCard(
                    title = stringResource(R.string.deezer_import_failed),
                    message = localizedDeezerErrorMessage(state.message),
                    retryLabel = stringResource(R.string.deezer_import_try_again),
                    backLabel = stringResource(R.string.settings_back),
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
private fun DeezerHowToCard() {
    val step1Prefix = stringResource(R.string.deezer_import_step_1_prefix)
    val step1Link = stringResource(R.string.deezer_import_step_1_link)
    val step1Suffix = stringResource(R.string.deezer_import_step_1_suffix)
    val step1 =
        buildAnnotatedString {
            append(step1Prefix)
            withLink(
                LinkAnnotation.Url(
                    url = "https://www.deezer.com",
                    styles =
                        TextLinkStyles(
                            style =
                                SpanStyle(
                                    color = TempoPrimary,
                                    textDecoration = TextDecoration.Underline,
                                ),
                        ),
                ),
            ) {
                append(step1Link)
            }
            append(step1Suffix)
        }

    ImportHowToCard(
        title = stringResource(R.string.deezer_import_how_to_title),
        notes = listOf(stringResource(R.string.deezer_import_short_plays_note)),
    ) {
        Text(
            text = step1,
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            modifier = Modifier.padding(vertical = 2.dp),
        )
        listOf(
            stringResource(R.string.deezer_import_step_2),
            stringResource(R.string.deezer_import_step_3),
            stringResource(R.string.deezer_import_step_4),
            stringResource(R.string.deezer_import_step_5),
        ).forEach { step ->
            Text(
                text = step,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                modifier = Modifier.padding(vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun CompletedContent(
    result: DeezerDataImportService.ImportResult,
    onDone: () -> Unit,
    onImportAnother: () -> Unit,
) {
    val stats =
        buildList {
            add(stringResource(R.string.deezer_import_stat_events) to formatImportCount(result.eventsCreated))
            add(stringResource(R.string.deezer_import_stat_tracks) to formatImportCount(result.tracksImported))
            add(stringResource(R.string.deezer_import_stat_duplicates) to formatImportCount(result.duplicatesSkipped))
            add(stringResource(R.string.deezer_import_stat_short) to formatImportCount(result.shortPlaysSkipped))
            if (result.malformedRows > 0) {
                add(stringResource(R.string.deezer_import_stat_malformed) to formatImportCount(result.malformedRows))
            }
        }

    val warningLines =
        if (result.errors.isEmpty()) {
            emptyList()
        } else {
            val mapped =
                result.errors.take(5).map { warning ->
                    when {
                        warning.contains("Metadata for a Deezer track", ignoreCase = true) ->
                            stringResource(R.string.deezer_import_warning_metadata)
                        warning.contains("additional artist credit", ignoreCase = true) ->
                            stringResource(R.string.deezer_import_warning_artist_credit)
                        warning.contains("listening event", ignoreCase = true) ->
                            stringResource(R.string.deezer_import_warning_event)
                        warning.contains("listening-history row", ignoreCase = true) ->
                            stringResource(R.string.deezer_import_warning_row)
                        warning.contains("more errors", ignoreCase = true) ->
                            stringResource(R.string.deezer_import_warning_more)
                        else ->
                            stringResource(R.string.deezer_import_warning_unknown)
                    }
                }
            if (result.errors.size > 5) {
                mapped + stringResource(R.string.deezer_import_warning_more)
            } else {
                mapped
            }
        }

    ImportCompletedCard(
        title = stringResource(R.string.deezer_import_complete),
        stats = stats,
        warningsTitle =
            if (result.errors.isNotEmpty()) {
                stringResource(R.string.deezer_import_warnings, result.errors.size)
            } else {
                null
            },
        warnings = warningLines,
        doneLabel = stringResource(R.string.deezer_import_done),
        onDone = onDone,
        importAnotherLabel = stringResource(R.string.deezer_import_another),
        onImportAnother = onImportAnother,
    )
}

@Composable
private fun localizedDeezerErrorMessage(message: String): String =
    when {
        message.contains("does not contain Deezer listening history", ignoreCase = true) ->
            stringResource(R.string.deezer_import_error_missing_history)
        message.contains("listening-history columns", ignoreCase = true) &&
            message.contains("not supported", ignoreCase = true) ->
            stringResource(R.string.deezer_import_error_unsupported_columns)
        message.contains("No Deezer listening-history entries", ignoreCase = true) ->
            stringResource(R.string.deezer_import_error_no_entries)
        message.contains("too large", ignoreCase = true) ->
            stringResource(R.string.deezer_import_error_too_large)
        message.contains("not a valid Deezer XLSX", ignoreCase = true) ->
            stringResource(R.string.deezer_import_error_invalid_xlsx)
        message.contains("Not enough memory", ignoreCase = true) ->
            stringResource(R.string.deezer_import_error_out_of_memory)
        message.contains("No file selected", ignoreCase = true) ->
            stringResource(R.string.deezer_import_error_no_file)
        message.contains("Invalid file URI", ignoreCase = true) ->
            stringResource(R.string.deezer_import_error_invalid_uri)
        message.contains("Deezer import failed", ignoreCase = true) ->
            stringResource(R.string.deezer_import_error_generic)
        else -> message
    }
