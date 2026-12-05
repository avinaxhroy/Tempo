package me.avinas.tempo.ui.spotify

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
import me.avinas.tempo.data.spotify.SpotifyJsonImportService
import me.avinas.tempo.ui.components.importflow.ImportCompletedCard
import me.avinas.tempo.ui.components.importflow.ImportErrorCard
import me.avinas.tempo.ui.components.importflow.ImportFileHeroCard
import me.avinas.tempo.ui.components.importflow.ImportHowToCard
import me.avinas.tempo.ui.components.importflow.ImportProgressCard
import me.avinas.tempo.ui.components.importflow.ImportScreenScaffold
import me.avinas.tempo.ui.components.importflow.UriListSaver
import me.avinas.tempo.ui.components.importflow.formatImportCount
import me.avinas.tempo.ui.components.importflow.rememberImportSelectionLabel
import me.avinas.tempo.ui.theme.SpotifyGreen
import me.avinas.tempo.ui.theme.TempoPrimary
import me.avinas.tempo.ui.theme.TextSecondary

private val SPOTIFY_IMPORT_MIME_TYPES =
    arrayOf("application/zip", "application/json", "text/plain", "*/*")

@Composable
fun SpotifyJsonImportScreen(
    onNavigateBack: () -> Unit,
    viewModel: SpotifyJsonImportViewModel = hiltViewModel(),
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
        uiState is SpotifyJsonImportUiState.Completed || uiState is SpotifyJsonImportUiState.Error

    val spotifyIcon = ImageVector.vectorResource(id = R.drawable.ic_spotify_mark)

    ImportScreenScaffold(
        title = stringResource(R.string.settings_import_spotify_json),
        serviceIcon = spotifyIcon,
        serviceAccent = SpotifyGreen,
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
            is SpotifyJsonImportUiState.Idle -> {
                val selectionLabel = rememberImportSelectionLabel(context = context, uris = selectedUris)
                val introPrefix = stringResource(R.string.spotify_json_import_intro_prefix)
                val introLink = stringResource(R.string.spotify_json_import_intro_link)
                val introSuffix = stringResource(R.string.spotify_json_import_intro_suffix)
                val description =
                    buildAnnotatedString {
                        append(introPrefix)
                        withLink(
                            LinkAnnotation.Url(
                                url = "https://www.spotify.com/account/privacy",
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
                    serviceIcon = spotifyIcon,
                    serviceAccent = SpotifyGreen,
                    title = stringResource(R.string.spotify_json_import_intro_title),
                    description = description,
                    selectLabel = stringResource(R.string.spotify_json_import_select_files),
                    startImportLabel = stringResource(R.string.import_common_start),
                    selectedLabel = selectionLabel,
                    onSelect = { filePickerLauncher.launch(SPOTIFY_IMPORT_MIME_TYPES) },
                    onClear = { selectedUris = emptyList() },
                    onImport = {
                        if (selectedUris.isNotEmpty()) {
                            viewModel.importFiles(context, selectedUris)
                        }
                    },
                )

                Spacer(modifier = Modifier.height(14.dp))

                SpotifyHowToCard()
            }

            is SpotifyJsonImportUiState.Importing -> {
                val (message, progress) =
                    when (val current = importState) {
                        is SpotifyJsonImportService.ImportState.Parsing -> {
                            val label =
                                current.detail
                                    ?: stringResource(R.string.spotify_json_import_parsing, current.fileName)
                            val fraction =
                                current.progressFraction
                                    ?: (current.filesProcessed.toFloat() / current.totalFiles.coerceAtLeast(1))
                            label to fraction
                        }

                        is SpotifyJsonImportService.ImportState.Importing -> {
                            val label =
                                stringResource(
                                    R.string.spotify_json_import_progress,
                                    formatImportCount(current.current),
                                    formatImportCount(current.tracksImported),
                                    formatImportCount(current.eventsCreated),
                                )
                            val fraction =
                                current.progressFraction
                                    ?: (current.current.toFloat() / current.total.coerceAtLeast(1))
                            label to fraction
                        }

                        else -> stringResource(R.string.spotify_json_import_preparing) to 0f
                    }

                ImportProgressCard(
                    serviceIcon = spotifyIcon,
                    serviceAccent = SpotifyGreen,
                    title = stringResource(R.string.spotify_json_import_importing),
                    message = message,
                    progress = progress,
                    hint = stringResource(R.string.spotify_json_import_background_hint),
                    onCancel = { viewModel.cancelImport(context) },
                )
            }

            is SpotifyJsonImportUiState.Completed -> {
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

            is SpotifyJsonImportUiState.Error -> {
                ImportErrorCard(
                    title = stringResource(R.string.spotify_json_import_failed),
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
private fun SpotifyHowToCard() {
    val step1Prefix = stringResource(R.string.spotify_json_import_step_1_prefix)
    val linkText = stringResource(R.string.spotify_json_import_intro_link)
    val step1 =
        buildAnnotatedString {
            append(step1Prefix)
            withLink(
                LinkAnnotation.Url(
                    url = "https://www.spotify.com/account/privacy",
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
                append(linkText)
            }
        }

    ImportHowToCard(title = stringResource(R.string.spotify_json_import_how_to_title)) {
        Text(
            text = step1,
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            modifier = Modifier.padding(vertical = 2.dp),
        )
        listOf(
            stringResource(R.string.spotify_json_import_step_2),
            stringResource(R.string.spotify_json_import_step_3),
            stringResource(R.string.spotify_json_import_step_4),
            stringResource(R.string.spotify_json_import_step_5),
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
    result: SpotifyJsonImportService.ImportResult,
    onDone: () -> Unit,
    onImportAnother: () -> Unit,
) {
    val stats =
        buildList {
            add(stringResource(R.string.spotify_json_import_stat_tracks) to formatImportCount(result.tracksImported))
            add(stringResource(R.string.spotify_json_import_stat_events) to formatImportCount(result.eventsCreated))
            add(stringResource(R.string.spotify_json_import_stat_duplicates) to formatImportCount(result.duplicatesSkipped))
            if (result.podcastsSkipped > 0) {
                add(stringResource(R.string.spotify_json_import_stat_podcasts) to formatImportCount(result.podcastsSkipped))
            }
            if (result.nonMusicSkipped > 0) {
                add(stringResource(R.string.spotify_json_import_stat_non_music) to formatImportCount(result.nonMusicSkipped))
            }
            if (result.lowQualitySkipped > 0) {
                add(stringResource(R.string.spotify_json_import_stat_short) to formatImportCount(result.lowQualitySkipped))
            }
            add(stringResource(R.string.spotify_json_import_stat_files) to formatImportCount(result.filesProcessed))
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
        title = stringResource(R.string.spotify_json_import_complete),
        stats = stats,
        warningsTitle =
            if (result.errors.isNotEmpty()) {
                stringResource(R.string.spotify_json_import_warnings, result.errors.size)
            } else {
                null
            },
        warnings = warnings,
        onDone = onDone,
        importAnotherLabel = stringResource(R.string.import_common_import_another),
        onImportAnother = onImportAnother,
    )
}
