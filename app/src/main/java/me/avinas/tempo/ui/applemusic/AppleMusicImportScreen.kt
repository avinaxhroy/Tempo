package me.avinas.tempo.ui.applemusic

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.avinas.tempo.R
import me.avinas.tempo.data.applemusic.AppleMusicImportService
import me.avinas.tempo.ui.components.importflow.ImportCompletedCard
import me.avinas.tempo.ui.components.importflow.ImportErrorCard
import me.avinas.tempo.ui.components.importflow.ImportFileHeroCard
import me.avinas.tempo.ui.components.importflow.ImportHowToCard
import me.avinas.tempo.ui.components.importflow.ImportNoticeCard
import me.avinas.tempo.ui.components.importflow.ImportProgressCard
import me.avinas.tempo.ui.components.importflow.ImportScreenScaffold
import me.avinas.tempo.ui.components.importflow.NullableUriSaver
import me.avinas.tempo.ui.components.importflow.formatImportCount
import me.avinas.tempo.ui.components.importflow.rememberImportSelectionLabel

private val ApplePink = Color(0xFFFA2D48)

/** Amber used only for the beta importer caution, so it reads as a caution, not an error. */
private val AppleNoticeAmber = Color(0xFFFFB020)

internal val APPLE_MUSIC_IMPORT_MIME_TYPES =
    arrayOf(
        "application/zip",
        "application/x-zip-compressed",
        "application/octet-stream",
        "*/*",
    )

@Composable
fun AppleMusicImportScreen(
    onNavigateBack: () -> Unit,
    viewModel: AppleMusicImportViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val importState by viewModel.importState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var selectedUri by rememberSaveable(stateSaver = NullableUriSaver) { mutableStateOf<Uri?>(null) }

    val picker =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri != null) {
                selectedUri = uri
            }
        }

    val isTerminalState =
        uiState is AppleMusicImportUiState.Completed || uiState is AppleMusicImportUiState.Error

    val appleIcon = ImageVector.vectorResource(id = R.drawable.ic_import_apple_music)

    ImportScreenScaffold(
        title = stringResource(R.string.settings_import_apple_music),
        serviceIcon = appleIcon,
        serviceAccent = ApplePink,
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
            AppleMusicImportUiState.Idle -> {
                val selectionLabel =
                    rememberImportSelectionLabel(
                        context = context,
                        uris = listOfNotNull(selectedUri),
                    )
                ImportFileHeroCard(
                    serviceIcon = appleIcon,
                    serviceAccent = ApplePink,
                    title = stringResource(R.string.apple_music_import_intro_title),
                    description = stringResource(R.string.apple_music_import_intro_desc),
                    selectLabel = stringResource(R.string.apple_music_import_select_file),
                    startImportLabel = stringResource(R.string.apple_music_import_start),
                    selectedLabel = selectionLabel,
                    onSelect = { picker.launch(APPLE_MUSIC_IMPORT_MIME_TYPES) },
                    onClear = { selectedUri = null },
                    onImport = { selectedUri?.let { viewModel.importFile(context, it) } },
                )

                Spacer(modifier = Modifier.height(14.dp))

                AppleBackupNotice()

                Spacer(modifier = Modifier.height(14.dp))

                ImportHowToCard(
                    title = stringResource(R.string.apple_music_import_how_to_title),
                    notes =
                        listOf(
                            stringResource(R.string.apple_music_import_multipart_note),
                            stringResource(R.string.apple_music_import_short_plays_note),
                        ),
                    notesDefaultExpanded = false,
                ) {
                    AppleMusicTutorial()
                }
            }

            AppleMusicImportUiState.Importing -> {
                val (message, progress) =
                    when (val current = importState) {
                        is AppleMusicImportService.ImportState.Parsing ->
                            stringResource(R.string.apple_music_import_reading, current.fileName) to 0.05f

                        is AppleMusicImportService.ImportState.Importing -> {
                            val text =
                                if (current.total > 0) {
                                    stringResource(
                                        R.string.apple_music_import_progress,
                                        current.current,
                                        current.total,
                                        current.tracksImported,
                                        current.eventsCreated,
                                    )
                                } else {
                                    stringResource(
                                        R.string.apple_music_import_progress_streaming,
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

                        else -> stringResource(R.string.apple_music_import_preparing) to 0f
                    }

                ImportProgressCard(
                    serviceIcon = appleIcon,
                    serviceAccent = ApplePink,
                    title = stringResource(R.string.apple_music_import_importing),
                    message = message,
                    progress = progress,
                    hint = stringResource(R.string.apple_music_import_background_hint),
                    cancelLabel = stringResource(R.string.apple_music_import_cancel),
                    onCancel = viewModel::cancelImport,
                )
            }

            is AppleMusicImportUiState.Completed -> {
                CompletedContent(
                    result = state.result,
                    onDone = {
                        viewModel.resetState()
                        onNavigateBack()
                    },
                    onImportAnother = {
                        selectedUri = null
                        viewModel.resetState()
                    },
                )
            }

            is AppleMusicImportUiState.Error -> {
                ImportErrorCard(
                    title = stringResource(R.string.apple_music_import_failed),
                    message = localizedAppleMusicErrorMessage(state.message),
                    retryLabel = stringResource(R.string.apple_music_import_try_again),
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
internal fun AppleBackupNotice(modifier: Modifier = Modifier) {
    ImportNoticeCard(
        message = stringResource(R.string.apple_music_import_backup_notice),
        accent = AppleNoticeAmber,
        modifier = modifier,
    )
}

@Composable
private fun CompletedContent(
    result: AppleMusicImportService.ImportResult,
    onDone: () -> Unit,
    onImportAnother: () -> Unit,
) {
    val stats =
        buildList {
            add(stringResource(R.string.apple_music_import_stat_events) to formatImportCount(result.eventsCreated))
            add(stringResource(R.string.apple_music_import_stat_tracks) to formatImportCount(result.tracksImported))
            add(stringResource(R.string.apple_music_import_stat_duplicates) to formatImportCount(result.duplicatesSkipped))
            add(stringResource(R.string.apple_music_import_stat_short) to formatImportCount(result.shortPlaysSkipped))
            if (result.malformedRows > 0) {
                add(stringResource(R.string.apple_music_import_stat_malformed) to formatImportCount(result.malformedRows))
            }
            if (result.artistRecoveredRows > 0) {
                add(stringResource(R.string.apple_music_import_stat_matched) to formatImportCount(result.artistRecoveredRows))
            }
        }

    val warningLines =
        if (result.errors.isEmpty()) {
            emptyList()
        } else {
            val mapped =
                result.errors.take(5).map { warning ->
                    when {
                        warning.contains("artist", ignoreCase = true) ->
                            stringResource(R.string.apple_music_import_warning_artist)
                        warning.contains("listening event", ignoreCase = true) ->
                            stringResource(R.string.apple_music_import_warning_event)
                        warning.contains("listening-history row", ignoreCase = true) ->
                            stringResource(R.string.apple_music_import_warning_row)
                        warning.contains("more errors", ignoreCase = true) ->
                            stringResource(R.string.apple_music_import_warning_more)
                        else ->
                            stringResource(R.string.apple_music_import_warning_unknown)
                    }
                }
            if (result.errors.size > 5) {
                mapped + stringResource(R.string.apple_music_import_warning_more)
            } else {
                mapped
            }
        }

    ImportCompletedCard(
        title = stringResource(R.string.apple_music_import_complete),
        stats = stats,
        warningsTitle =
            if (result.errors.isNotEmpty()) {
                stringResource(R.string.apple_music_import_warnings, result.errors.size)
            } else {
                null
            },
        warnings = warningLines,
        doneLabel = stringResource(R.string.apple_music_import_done),
        onDone = onDone,
        importAnotherLabel = stringResource(R.string.apple_music_import_another),
        onImportAnother = onImportAnother,
    )
}

@Composable
internal fun localizedAppleMusicErrorMessage(message: String): String =
    when {
        message.contains("does not contain Apple Music play activity", ignoreCase = true) ->
            stringResource(R.string.apple_music_import_error_missing_history)
        message.contains("columns in this export are not supported", ignoreCase = true) ||
            message.contains("play-activity columns", ignoreCase = true) ->
            stringResource(R.string.apple_music_import_error_unsupported_columns)
        message.contains("No valid Apple Music listening", ignoreCase = true) ||
            message.contains("No Apple Music listening-history entries", ignoreCase = true) ->
            stringResource(R.string.apple_music_import_error_no_entries)
        message.contains("oversized file", ignoreCase = true) ||
            message.contains("too large", ignoreCase = true) ->
            stringResource(R.string.apple_music_import_error_too_large)
        message.contains("not a valid", ignoreCase = true) ->
            stringResource(R.string.apple_music_import_error_invalid_zip)
        message.contains("Not enough memory", ignoreCase = true) ->
            stringResource(R.string.apple_music_import_error_out_of_memory)
        message.contains("No file selected", ignoreCase = true) ->
            stringResource(R.string.apple_music_import_error_no_file)
        message.contains("Invalid file URI", ignoreCase = true) ||
            message.contains("could not open", ignoreCase = true) ->
            stringResource(R.string.apple_music_import_error_invalid_uri)
        message.contains("Apple Music import failed", ignoreCase = true) ->
            stringResource(R.string.apple_music_import_error_generic)
        else -> message
    }
