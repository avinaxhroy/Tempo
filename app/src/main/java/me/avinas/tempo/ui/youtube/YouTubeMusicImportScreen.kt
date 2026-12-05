package me.avinas.tempo.ui.youtube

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
import me.avinas.tempo.data.youtube.YouTubeMusicImportService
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
import me.avinas.tempo.ui.theme.YouTubeRed

private val YOUTUBE_IMPORT_MIME_TYPES =
    arrayOf("application/zip", "application/x-zip", "application/json", "text/plain", "*/*")

@Composable
fun YouTubeMusicImportScreen(
    onNavigateBack: () -> Unit,
    viewModel: YouTubeMusicImportViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val importState by viewModel.importState.collectAsStateWithLifecycle()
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
        uiState is YouTubeMusicImportUiState.Completed || uiState is YouTubeMusicImportUiState.Error

    val ytIcon = ImageVector.vectorResource(id = R.drawable.ic_ytmusic_mark)

    ImportScreenScaffold(
        title = stringResource(R.string.settings_import_youtube_music),
        serviceIcon = ytIcon,
        serviceAccent = YouTubeRed,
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
            is YouTubeMusicImportUiState.Idle -> {
                val selectionLabel = rememberImportSelectionLabel(context = context, uris = selectedUris)
                val introPrefix = stringResource(R.string.youtube_import_intro_prefix)
                val introLink = stringResource(R.string.youtube_import_intro_link)
                val introSuffix = stringResource(R.string.youtube_import_intro_suffix)
                val description =
                    buildAnnotatedString {
                        append(introPrefix)
                        withLink(
                            LinkAnnotation.Url(
                                url = "https://takeout.google.com",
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
                            append(introLink)
                        }
                        append(introSuffix)
                    }

                ImportFileHeroCard(
                    serviceIcon = ytIcon,
                    serviceAccent = YouTubeRed,
                    title = stringResource(R.string.youtube_import_intro_title),
                    description = description,
                    selectLabel = stringResource(R.string.youtube_import_select_files),
                    startImportLabel = stringResource(R.string.import_common_start),
                    selectedLabel = selectionLabel,
                    onSelect = { filePickerLauncher.launch(YOUTUBE_IMPORT_MIME_TYPES) },
                    onClear = { selectedUris = emptyList() },
                    onImport = {
                        if (selectedUris.isNotEmpty()) {
                            viewModel.importFiles(context, selectedUris)
                        }
                    },
                )

                Spacer(modifier = Modifier.height(14.dp))

                ImportHowToCard(
                    title = stringResource(R.string.youtube_import_how_to_title),
                    notes =
                        listOf(
                            stringResource(R.string.youtube_import_note_multipart),
                            stringResource(R.string.youtube_import_note_music_only),
                            stringResource(R.string.youtube_import_note_watch_history),
                            stringResource(R.string.youtube_import_note_enrichment),
                        ),
                    notesDefaultExpanded = false,
                ) {
                    TakeoutTutorial()
                }
            }

            is YouTubeMusicImportUiState.Importing -> {
                val (message, progress) =
                    when (val current = importState) {
                        is YouTubeMusicImportService.ImportState.Parsing -> {
                            val label =
                                current.detail
                                    ?: stringResource(R.string.youtube_import_parsing, current.fileName)
                            val fraction =
                                current.progressFraction
                                    ?: (current.filesProcessed.toFloat() / current.totalFiles.coerceAtLeast(1))
                            label to fraction
                        }

                        is YouTubeMusicImportService.ImportState.Importing -> {
                            val label =
                                stringResource(
                                    R.string.youtube_import_progress,
                                    formatImportCount(current.current),
                                    formatImportCount(current.tracksImported),
                                    formatImportCount(current.eventsCreated),
                                )
                            val fraction =
                                current.progressFraction
                                    ?: (current.current.toFloat() / current.total.coerceAtLeast(1))
                            label to fraction
                        }

                        else -> stringResource(R.string.youtube_import_preparing) to 0f
                    }

                ImportProgressCard(
                    serviceIcon = ytIcon,
                    serviceAccent = YouTubeRed,
                    title = stringResource(R.string.youtube_import_importing),
                    message = message,
                    progress = progress,
                    hint = stringResource(R.string.youtube_import_background_hint),
                    onCancel = { viewModel.cancelImport(context) },
                )
            }

            is YouTubeMusicImportUiState.Completed -> {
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

            is YouTubeMusicImportUiState.Error -> {
                ImportErrorCard(
                    title = stringResource(R.string.youtube_import_failed),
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
    result: YouTubeMusicImportService.ImportResult,
    onDone: () -> Unit,
    onImportAnother: () -> Unit,
) {
    val stats =
        buildList {
            add(stringResource(R.string.youtube_import_stat_tracks) to formatImportCount(result.tracksImported))
            add(stringResource(R.string.youtube_import_stat_events) to formatImportCount(result.eventsCreated))
            add(stringResource(R.string.youtube_import_stat_duplicates) to formatImportCount(result.duplicatesSkipped))
            if (result.tracksRepaired > 0) {
                add(stringResource(R.string.youtube_import_stat_repaired) to formatImportCount(result.tracksRepaired))
            }
            if (result.podcastsSkipped > 0) {
                add(stringResource(R.string.youtube_import_stat_podcasts) to formatImportCount(result.podcastsSkipped))
            }
            if (result.nonMusicSkipped > 0) {
                add(stringResource(R.string.youtube_import_stat_non_music) to formatImportCount(result.nonMusicSkipped))
            }
            add(stringResource(R.string.youtube_import_stat_files) to formatImportCount(result.filesProcessed))
        }

    val warnings =
        if (result.errors.isEmpty()) {
            emptyList()
        } else {
            val top = result.errors.take(5)
            if (result.errors.size > 5) {
                top + stringResource(R.string.import_common_and_more_warnings, result.errors.size - 5)
            } else {
                top
            }
        }

    ImportCompletedCard(
        title = stringResource(R.string.youtube_import_complete),
        stats = stats,
        warningsTitle =
            if (result.errors.isNotEmpty()) {
                stringResource(R.string.youtube_import_warnings, result.errors.size)
            } else {
                null
            },
        warnings = warnings,
        onDone = onDone,
        importAnotherLabel = stringResource(R.string.import_common_import_another),
        onImportAnother = onImportAnother,
    )
}
