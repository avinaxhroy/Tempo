package me.avinas.tempo.ui.listenbrainz

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.avinas.tempo.R
import me.avinas.tempo.data.listenbrainz.ListenBrainzImportService
import me.avinas.tempo.data.local.entities.ListenBrainzImportMetadata
import me.avinas.tempo.ui.components.importflow.ImportCompletedCard
import me.avinas.tempo.ui.components.importflow.ImportNote
import me.avinas.tempo.ui.components.importflow.ImportNoticeCard
import me.avinas.tempo.ui.components.importflow.ImportPrimaryButton
import me.avinas.tempo.ui.components.importflow.ImportProgressCard
import me.avinas.tempo.ui.components.importflow.ImportScreenScaffold
import me.avinas.tempo.ui.components.importflow.ImportSecondaryButton
import me.avinas.tempo.ui.components.importflow.ImportSelectedFileChip
import me.avinas.tempo.ui.components.TempoConfirmDialog
import me.avinas.tempo.ui.components.importflow.ImportServiceMark
import me.avinas.tempo.ui.design.FieldIconButton
import me.avinas.tempo.ui.design.FormField
import me.avinas.tempo.ui.design.GhostButton
import me.avinas.tempo.ui.design.HairlineDivider
import me.avinas.tempo.ui.design.HeroCard
import me.avinas.tempo.ui.design.Notice
import me.avinas.tempo.ui.design.RowGroup
import me.avinas.tempo.ui.design.SettingsRow
import me.avinas.tempo.ui.design.NoticeTone
import me.avinas.tempo.ui.design.Pill
import me.avinas.tempo.ui.design.SegmentedToggle
import me.avinas.tempo.ui.design.TempoCard
import me.avinas.tempo.ui.design.TempoSpinner
import me.avinas.tempo.ui.design.TempoType
import me.avinas.tempo.ui.theme.Tempo
import me.avinas.tempo.ui.components.importflow.formatImportCount
import me.avinas.tempo.ui.components.importflow.friendlyImportErrorMessage


private val LISTENBRAINZ_EXPORT_MIME_TYPES =
    arrayOf(
        "application/zip",
        "application/x-zip-compressed",
        "application/json",
        "text/plain",
        "application/octet-stream",
        "*/*",
    )

@Composable
fun ListenBrainzImportScreen(
    onNavigateBack: () -> Unit,
    viewModel: ListenBrainzViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val importProgress by viewModel.importProgress.collectAsStateWithLifecycle()

    var showDisconnectDialog by remember { mutableStateOf(false) }
    var showFileImportSection by rememberSaveable { mutableStateOf(false) }
    var selectedFileTierName by rememberSaveable { mutableStateOf("STANDARD") }

    val filePicker =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri != null) {
                viewModel.selectExportFile(uri)
            }
        }

    val backOverride: (() -> Unit)? =
        when {
            uiState.importResult != null -> {
                {
                    viewModel.reset()
                    onNavigateBack()
                }
            }
            uiState.showTierSelection -> {
                { viewModel.backToInput() }
            }
            uiState.isConnected && showFileImportSection -> {
                { showFileImportSection = false }
            }
            else -> null
        }

    val listenBrainzIcon = ImageVector.vectorResource(id = R.drawable.ic_import_listenbrainz)

    ImportScreenScaffold(
        title = stringResource(R.string.listenbrainz_title),
        serviceIcon = listenBrainzIcon,
        onNavigateBack = onNavigateBack,
        onBackOverride = backOverride,
    ) {
        AnimatedVisibility(visible = uiState.error != null) {
            ImportNoticeCard(
                message = friendlyImportErrorMessage(uiState.error ?: ""),
                tone = NoticeTone.Negative,
                modifier = Modifier.padding(bottom = 12.dp),
                onDismiss = viewModel::clearError,
            )
        }

        val resumable = uiState.resumableImport
        if (resumable != null &&
            !uiState.isImporting &&
            !uiState.isLoading &&
            !uiState.showTierSelection &&
            uiState.importResult == null
        ) {
            ResumeImportBanner(
                metadata = resumable,
                onResume = viewModel::resumeInterruptedImport,
                onDiscard = viewModel::discardInterruptedImport,
            )
            Spacer(modifier = Modifier.height(14.dp))
        }

        when {
            uiState.isLoading -> {
                val message =
                    (importProgress as? ListenBrainzImportService.ImportProgress.Discovering)?.message
                        ?: stringResource(R.string.listenbrainz_discovering)
                ImportProgressCard(
                    serviceIcon = listenBrainzIcon,
                    title = stringResource(R.string.listenbrainz_connect_title),
                    message = message,
                    progress = null,
                )
            }

            uiState.isImporting -> {
                ImportProgressSection(
                    serviceIcon = listenBrainzIcon,
                    progress = importProgress,
                    onCancel = viewModel::cancelImport,
                )
            }

            uiState.importResult != null -> {
                ImportCompletionSection(
                    result = uiState.importResult!!,
                    onDone = {
                        viewModel.reset()
                        onNavigateBack()
                    },
                )
            }

            uiState.showTierSelection && uiState.discoveryResult != null -> {
                TierSelectionCard(
                    discovery = uiState.discoveryResult!!,
                    onSelectTier = viewModel::startApiImport,
                    onUseExportFile = {
                        viewModel.backToInput()
                        showFileImportSection = true
                    },
                )
            }

            uiState.isConnected && !showFileImportSection -> {
                ConnectedAccountCard(
                    uiState = uiState,
                    onSyncNow = viewModel::syncNow,
                    onSyncFrequencyChange = viewModel::setSyncFrequency,
                    onReimportApi = {
                        val user = uiState.username ?: return@ConnectedAccountCard
                        viewModel.discoverUser(user, null)
                    },
                    onImportExportFile = { showFileImportSection = true },
                    onClearToken = viewModel::clearToken,
                    onDisconnect = { showDisconnectDialog = true },
                )
            }

            else -> {
                ApiConnectCard(
                    serviceIcon = listenBrainzIcon,
                    initialUsername = uiState.username ?: "",
                    onDiscover = viewModel::discoverUser,
                )
                Spacer(modifier = Modifier.height(14.dp))
                ExportFileImportCard(
                    isStaging = uiState.isStagingFile,
                    selectedFileName = uiState.selectedFileName,
                    selectedTierName = selectedFileTierName,
                    onSelectTierName = { selectedFileTierName = it },
                    onPickFile = { filePicker.launch(LISTENBRAINZ_EXPORT_MIME_TYPES) },
                    onClearFile = viewModel::clearSelectedFile,
                    onStartImport = {
                        viewModel.startFileImport(
                            ListenBrainzImportService.Companion.Tiers.fromName(selectedFileTierName),
                        )
                    },
                )
                if (uiState.isConnected && showFileImportSection) {
                    Spacer(modifier = Modifier.height(12.dp))
                    ImportSecondaryButton(
                        text = stringResource(R.string.listenbrainz_back_to_account),
                        onClick = { showFileImportSection = false },
                    )
                }
            }
        }
    }

    if (showDisconnectDialog) {
        TempoConfirmDialog(
            title = stringResource(R.string.listenbrainz_disconnect_title),
            body = stringResource(R.string.listenbrainz_disconnect_desc),
            confirmLabel = stringResource(R.string.listenbrainz_disconnect_confirm),
            cancelLabel = stringResource(R.string.common_cancel),
            onConfirm = {
                showDisconnectDialog = false
                viewModel.disconnect()
            },
            onDismiss = { showDisconnectDialog = false },
            destructive = true,
        )
    }
}

@Composable
private fun ResumeImportBanner(
    metadata: ListenBrainzImportMetadata,
    onResume: () -> Unit,
    onDiscard: () -> Unit,
) {
    TempoCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.listenbrainz_resume_title, metadata.listenbrainzUsername),
                style = TempoType.bodyStrong,
                color = Tempo.colors.textPrimary,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text =
                    stringResource(
                        R.string.listenbrainz_resume_desc,
                        metadata.listensProcessed,
                        maxOf(metadata.totalListensFound, metadata.listensProcessed),
                    ),
                style = TempoType.body,
                color = Tempo.colors.textSecondary,
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ImportSecondaryButton(
                    text = stringResource(R.string.listenbrainz_discard_resume),
                    onClick = onDiscard,
                    modifier = Modifier.weight(1f),
                )
                ImportPrimaryButton(
                    text = stringResource(R.string.listenbrainz_resume_action),
                    onClick = onResume,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
internal fun ApiConnectCard(
    serviceIcon: ImageVector,
    initialUsername: String,
    onDiscover: (String, String?) -> Unit,
) {
    var username by rememberSaveable { mutableStateOf(initialUsername) }
    var showTokenField by rememberSaveable { mutableStateOf(false) }
    var token by rememberSaveable { mutableStateOf("") }
    var tokenVisible by rememberSaveable { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current

    HeroCard {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.Top) {
                ImportServiceMark(icon = serviceIcon, size = 22.dp)
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.listenbrainz_connect_title),
                        style = TempoType.title,
                        color = Tempo.colors.textPrimary,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.listenbrainz_connect_desc),
                        style = TempoType.body,
                        color = Tempo.colors.textSecondary,
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            FormField(
    value = username,
    onValueChange = { username = it },
    modifier = Modifier.fillMaxWidth(),
    label = stringResource(R.string.listenbrainz_username_label),
    singleLine = true,
    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
    keyboardActions = KeyboardActions(
                        onDone = {
                            keyboard?.hide()
                            if (username.isNotBlank() || token.isNotBlank()) {
                                onDiscover(username, token.ifBlank { null })
                            }
                        },
                    ),
)

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showTokenField = !showTokenField }
                        .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Default.Key,
                    contentDescription = null,
                    tint = Tempo.colors.accent,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.listenbrainz_token_toggle),
                    style = TempoType.bodyStrong,
                    color = Tempo.colors.accent,
                )
            }

            AnimatedVisibility(visible = showTokenField) {
                Column(modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    FormField(
    value = token,
    onValueChange = { token = it },
    modifier = Modifier.fillMaxWidth(),
    label = stringResource(R.string.listenbrainz_token_label),
    singleLine = true,
    visualTransformation = if (tokenVisible) VisualTransformation.None else PasswordVisualTransformation(),
    trailing = { FieldIconButton(icon = if (tokenVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility, contentDescription = if (tokenVisible) {
                                            stringResource(R.string.listenbrainz_token_hide)
                                        } else {
                                            stringResource(R.string.listenbrainz_token_show)
                                        }, onClick = { tokenVisible = !tokenVisible }) },
)
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = Tempo.colors.positive,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.listenbrainz_token_security_note),
                            style = TempoType.body,
                            color = Tempo.colors.textTertiary,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            ImportPrimaryButton(
                text = stringResource(R.string.listenbrainz_continue),
                enabled = username.isNotBlank() || token.isNotBlank(),
                onClick = {
                    keyboard?.hide()
                    onDiscover(username, token.ifBlank { null })
                },
            )
        }
    }
}

@Composable
internal fun ExportFileImportCard(
    isStaging: Boolean,
    selectedFileName: String?,
    selectedTierName: String,
    onSelectTierName: (String) -> Unit,
    onPickFile: () -> Unit,
    onClearFile: () -> Unit,
    onStartImport: () -> Unit,
) {
    TempoCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(20.dp)) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.Top) {
                ImportServiceMark(icon = Icons.Default.FileOpen, size = 20.dp)
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.listenbrainz_export_title),
                    style = TempoType.title,
                    color = Tempo.colors.textPrimary,
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.listenbrainz_export_desc),
                style = TempoType.body,
                color = Tempo.colors.textSecondary,
            )
            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = stringResource(R.string.listenbrainz_export_steps),
                style = TempoType.body,
                color = Tempo.colors.textTertiary,
            )
            Spacer(modifier = Modifier.height(12.dp))

            val tierLabels = mapOf(
                "QUICK" to stringResource(R.string.listenbrainz_tier_quick_label),
                "STANDARD" to stringResource(R.string.listenbrainz_tier_standard_label),
                "DEEP" to stringResource(R.string.listenbrainz_tier_deep_label),
            )
            SegmentedToggle(
                options = listOf("QUICK", "STANDARD", "DEEP"),
                selected = selectedTierName,
                label = { key -> tierLabels[key] ?: key },
                onSelect = onSelectTierName,
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text =
                    when (selectedTierName) {
                        "QUICK" -> stringResource(R.string.listenbrainz_tier_quick_summary)
                        "DEEP" -> stringResource(R.string.listenbrainz_tier_deep_summary)
                        else -> stringResource(R.string.listenbrainz_tier_standard_summary)
                    },
                style = TempoType.body,
                color = Tempo.colors.textSecondary,
            )

            Spacer(modifier = Modifier.height(14.dp))

            if (isStaging) {
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TempoSpinner(size = 18.dp)
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.listenbrainz_staging_file),
                        style = TempoType.body,
                        color = Tempo.colors.textSecondary,
                    )
                }
            } else if (selectedFileName == null) {
                ImportSecondaryButton(
                    text = stringResource(R.string.listenbrainz_select_export_file),
                    onClick = onPickFile,
                    icon = Icons.Default.FileOpen,
                )
            } else {
                ImportSelectedFileChip(
                    label = selectedFileName,
                    onClear = onClearFile,
                )
                Spacer(modifier = Modifier.height(12.dp))
                ImportPrimaryButton(
                    text = stringResource(R.string.listenbrainz_start_file_import),
                    onClick = onStartImport,
                )
            }
        }
    }
}

@Composable
internal fun TierSelectionCard(
    discovery: ListenBrainzImportService.DiscoveryResult,
    onSelectTier: (ListenBrainzImportService.TierConfig) -> Unit,
    onUseExportFile: () -> Unit,
) {
    val c = Tempo.colors
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        HeroCard {
            Text(
                text = stringResource(R.string.listenbrainz_account_found, discovery.username),
                style = TempoType.title,
                color = c.textPrimary,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.listenbrainz_total_listens_formatted, formatImportCount(discovery.totalListens)),
                style = TempoType.body,
                color = c.textSecondary,
            )
            if (discovery.tokenValidated) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(stringResource(R.string.listenbrainz_token_verified), style = TempoType.caption, color = c.textTertiary)
            }
        }

        if (discovery.totalListens >= 100_000L) {
            Notice(
                icon = Icons.Rounded.Info,
                tone = NoticeTone.Warning,
                text = stringResource(R.string.listenbrainz_large_history_tip),
                actionLabel = stringResource(R.string.listenbrainz_switch_to_file),
                onAction = onUseExportFile,
            )
        }

        if (discovery.totalListens == 0L) {
            Notice(
                icon = Icons.Rounded.Info,
                title = stringResource(R.string.listenbrainz_empty_account_title),
                text = stringResource(R.string.listenbrainz_empty_account_desc),
            )
        } else if (discovery.totalListens <= ListenBrainzImportService.ARCHIVE_THRESHOLD) {
            TempoCard {
                Text(stringResource(R.string.listenbrainz_all_active_title), style = TempoType.bodyStrong, color = c.textPrimary)
                Spacer(modifier = Modifier.height(4.dp))
                Text(stringResource(R.string.listenbrainz_all_active_desc), style = TempoType.body, color = c.textSecondary)
                Spacer(modifier = Modifier.height(16.dp))
                ImportPrimaryButton(
                    text = stringResource(R.string.listenbrainz_start_import),
                    onClick = { onSelectTier(ListenBrainzImportService.Companion.Tiers.STANDARD) },
                )
            }
        } else {
            RowGroup(label = stringResource(R.string.lastfm_choose_level)) {
                listOf(
                    ListenBrainzImportService.Companion.Tiers.QUICK,
                    ListenBrainzImportService.Companion.Tiers.STANDARD,
                    ListenBrainzImportService.Companion.Tiers.DEEP,
                ).forEach { tier ->
                    val isRecommended = tier.name == discovery.recommendedTier.name
                    val (label, icon) =
                        when (tier.name) {
                            "QUICK" -> stringResource(R.string.listenbrainz_tier_quick_label) to Icons.Default.Bolt
                            "STANDARD" -> stringResource(R.string.listenbrainz_tier_standard_label) to Icons.Default.Star
                            else -> stringResource(R.string.listenbrainz_tier_deep_label) to Icons.Default.BarChart
                        }
                    val title = stringResource(R.string.listenbrainz_tier_card_title, label, tier.recentMonths, formatImportCount(tier.topTracksCount))
                    Divider()
                    SettingsRow(
                        title = if (isRecommended) "$title · ${stringResource(R.string.lastfm_recommended)}" else title,
                        subtitle = stringResource(R.string.listenbrainz_tier_archive_note, tier.estimatedCoverage),
                        icon = icon,
                        onClick = { onSelectTier(tier) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ImportProgressSection(
    serviceIcon: ImageVector,
    progress: ListenBrainzImportService.ImportProgress,
    onCancel: () -> Unit,
) {
    val (title, message, fraction, stats) =
        when (progress) {
            is ListenBrainzImportService.ImportProgress.Importing -> {
                val ratio =
                    if (progress.total > 0L) {
                        (progress.current.toFloat() / progress.total.toFloat()).coerceIn(0f, 1f)
                    } else {
                        null
                    }
                val msg =
                    stringResource(
                        R.string.listenbrainz_progress_counter,
                        formatImportCount(progress.current),
                        formatImportCount(progress.total),
                    )
                val statPairs =
                    listOf(
                        stringResource(R.string.listenbrainz_stat_recent_plays) to formatImportCount(progress.eventsCreated),
                        stringResource(R.string.listenbrainz_stat_older_plays) to formatImportCount(progress.archived),
                    )
                Quad(progress.phase, msg, ratio, statPairs)
            }

            is ListenBrainzImportService.ImportProgress.RateLimited ->
                Quad(
                    stringResource(R.string.listenbrainz_title),
                    stringResource(R.string.listenbrainz_rate_limited, (progress.retryAfterMs / 1000L).coerceAtLeast(1L)),
                    null,
                    emptyList(),
                )

            is ListenBrainzImportService.ImportProgress.ScanningFile ->
                Quad(stringResource(R.string.listenbrainz_title), progress.message, null, emptyList())

            is ListenBrainzImportService.ImportProgress.Discovering ->
                Quad(stringResource(R.string.listenbrainz_title), progress.message, null, emptyList())

            else ->
                Quad(
                    stringResource(R.string.listenbrainz_title),
                    stringResource(R.string.listenbrainz_preparing),
                    null,
                    emptyList(),
                )
        }

    ImportProgressCard(
        serviceIcon = serviceIcon,
        title = title,
        message = message,
        progress = fraction,
        stats = stats,
        cancelLabel = stringResource(R.string.lastfm_cancel_import),
        onCancel = onCancel,
    )
}

private data class Quad<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D,
)

@Composable
private fun ImportCompletionSection(
    result: ListenBrainzImportService.ImportResult,
    onDone: () -> Unit,
) {
    val stats =
        listOf(
            stringResource(R.string.listenbrainz_stat_recent_plays) to formatImportCount(result.eventsImported),
            stringResource(R.string.listenbrainz_stat_older_plays) to formatImportCount(result.listensArchived),
            stringResource(R.string.listenbrainz_stat_duplicates) to formatImportCount(result.duplicatesSkipped),
        )
    val notes =
        if (result.skippedPages > 0) {
            listOf(
                ImportNote(
                    stringResource(R.string.listenbrainz_skipped_pages_warning, result.skippedPages),
                    isWarning = true,
                ),
            )
        } else {
            emptyList()
        }

    ImportCompletedCard(
        title =
            if (result.alreadyImported) {
                stringResource(R.string.listenbrainz_already_imported_title)
            } else {
                stringResource(R.string.lastfm_import_complete)
            },
        stats = stats,
        notes = notes,
        doneLabel = stringResource(R.string.lastfm_done),
        onDone = onDone,
    )
}

@Composable
internal fun ConnectedAccountCard(
    uiState: ListenBrainzUiState,
    onSyncNow: () -> Unit,
    onSyncFrequencyChange: (String) -> Unit,
    onReimportApi: () -> Unit,
    onImportExportFile: () -> Unit,
    onClearToken: () -> Unit,
    onDisconnect: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        HeroCard {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = uiState.username ?: "ListenBrainz",
                            style = TempoType.title,
                            color = Tempo.colors.textPrimary,
                        )
                        uiState.lastSyncResult?.let {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(text = it, style = TempoType.body, color = Tempo.colors.textSecondary)
                        }
                    }
                    Pill(text = stringResource(R.string.settings_status_connected))
                }

                if (uiState.hasTokenSaved) {
                    Spacer(modifier = Modifier.height(12.dp))
                    HairlineDivider()
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = Tempo.colors.positive,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.listenbrainz_token_stored),
                                style = TempoType.body,
                                color = Tempo.colors.textSecondary,
                            )
                        }
                        GhostButton(stringResource(R.string.listenbrainz_remove_token), onClearToken, color = Tempo.colors.textSecondary)
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                ImportPrimaryButton(
                    text = stringResource(R.string.listenbrainz_sync_now),
                    loading = uiState.isSyncing,
                    icon = if (uiState.isSyncing) null else Icons.Default.Refresh,
                    onClick = onSyncNow,
                )
            }
        }

        TempoCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.listenbrainz_sync_frequency),
                    style = TempoType.bodyStrong,
                    color = Tempo.colors.textPrimary,
                )
                Spacer(modifier = Modifier.height(8.dp))
                SegmentedToggle(
                    options = listOf("DAILY", "WEEKLY", "NONE"),
                    selected = uiState.syncFrequency,
                    label = { freq -> when (freq) { "DAILY" -> "Daily"; "WEEKLY" -> "Weekly"; else -> "Off" } },
                    onSelect = onSyncFrequencyChange,
                )
            }
        }

        TempoCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ImportSecondaryButton(
                    text = stringResource(R.string.listenbrainz_reimport_api),
                    onClick = onReimportApi,
                )
                ImportSecondaryButton(
                    text = stringResource(R.string.listenbrainz_import_export_file),
                    onClick = onImportExportFile,
                    icon = Icons.Default.FileOpen,
                )
                GhostButton(stringResource(R.string.listenbrainz_disconnect_confirm), onDisconnect, color = Tempo.colors.negative, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}
