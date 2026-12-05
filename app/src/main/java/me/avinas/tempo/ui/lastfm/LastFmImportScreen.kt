package me.avinas.tempo.ui.lastfm

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.avinas.tempo.R
import me.avinas.tempo.data.lastfm.LastFmImportService
import me.avinas.tempo.data.remote.lastfm.LastFmApiKeyStorage
import me.avinas.tempo.ui.components.GlassCard
import me.avinas.tempo.ui.components.GlassCardVariant
import me.avinas.tempo.ui.components.importflow.ImportCompletedCard
import me.avinas.tempo.ui.components.importflow.ImportNote
import me.avinas.tempo.ui.components.importflow.ImportNoticeCard
import me.avinas.tempo.ui.components.importflow.ImportPrimaryButton
import me.avinas.tempo.ui.components.importflow.ImportProgressCard
import me.avinas.tempo.ui.components.importflow.ImportScreenScaffold
import me.avinas.tempo.ui.components.importflow.ImportSecondaryButton
import me.avinas.tempo.ui.components.importflow.ImportServiceBadge
import me.avinas.tempo.ui.components.importflow.formatImportCount
import me.avinas.tempo.ui.components.importflow.friendlyImportErrorMessage
import me.avinas.tempo.ui.theme.GlassBorderMedium
import me.avinas.tempo.ui.theme.GlassBorderSoft
import me.avinas.tempo.ui.theme.LastFmRed
import me.avinas.tempo.ui.theme.TempoError
import me.avinas.tempo.ui.theme.TempoPrimary
import me.avinas.tempo.ui.theme.TempoSuccess
import me.avinas.tempo.ui.theme.TempoWarning
import me.avinas.tempo.ui.theme.TextPrimary
import me.avinas.tempo.ui.theme.TextSecondary
import me.avinas.tempo.ui.theme.TextTertiary
import java.util.Locale

private val LASTFM_EXPORT_MIME_TYPES =
    arrayOf(
        "text/csv",
        "text/comma-separated-values",
        "application/csv",
        "application/json",
        "text/plain",
        "application/zip",
        "application/x-zip-compressed",
        "application/octet-stream",
        "*/*",
    )

private data class ProgressSnapshot(
    val fraction: Float?,
    val phase: String,
    val message: String,
    val eventsCreated: Long,
    val archived: Long,
    val total: Long,
)

@Composable
fun LastFmImportScreen(
    onNavigateBack: () -> Unit,
    viewModel: LastFmViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val importProgress by viewModel.importProgress.collectAsStateWithLifecycle()
    var showDisconnectDialog by remember { mutableStateOf(false) }

    val exportFilePicker =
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
            uiState.stagedFile != null -> {
                { viewModel.clearSelectedFile() }
            }
            uiState.showTierSelection -> {
                { viewModel.reset() }
            }
            else -> null
        }

    val lastFmIcon = ImageVector.vectorResource(id = R.drawable.ic_lastfm)

    ImportScreenScaffold(
        title = stringResource(R.string.settings_import_lastfm),
        serviceIcon = lastFmIcon,
        serviceAccent = LastFmRed,
        onNavigateBack = onNavigateBack,
        onBackOverride = backOverride,
    ) {
        when {
            uiState.importResult != null -> {
                ImportCompletionContent(
                    result = uiState.importResult!!,
                    onDone = {
                        viewModel.reset()
                        onNavigateBack()
                    },
                )
            }

            uiState.isImporting -> {
                ImportProgressContent(
                    serviceIcon = lastFmIcon,
                    progress = importProgress,
                    onCancel = viewModel::cancelImport,
                )
            }

            uiState.stagedFile != null -> {
                FileTierSelectionContent(
                    stagedFile = uiState.stagedFile!!,
                    onSelectTier = viewModel::startFileImport,
                    onBack = viewModel::clearSelectedFile,
                )
            }

            uiState.showTierSelection && uiState.discoveryResult != null -> {
                TierSelectionContent(
                    discovery = uiState.discoveryResult!!,
                    onSelectTier = viewModel::startImportDirect,
                    onBack = viewModel::reset,
                )
            }

            uiState.isLoading || uiState.isStagingFile -> {
                val loadingMessage =
                    if (uiState.isStagingFile) {
                        stringResource(R.string.lastfm_screen_staging_file)
                    } else {
                        stringResource(R.string.lastfm_discovering)
                    }
                ImportProgressCard(
                    serviceIcon = lastFmIcon,
                    serviceAccent = LastFmRed,
                    title = stringResource(R.string.lastfm_connect),
                    message = loadingMessage,
                    progress = null,
                )
            }

            uiState.isConnected && uiState.username != null -> {
                ConnectedContent(
                    username = uiState.username!!,
                    syncFrequency = uiState.syncFrequency,
                    hasApiKeySaved = uiState.hasApiKeySaved,
                    apiKeyRevision = uiState.apiKeyRevision,
                    isSavingApiKey = uiState.isSavingApiKey,
                    isSyncing = uiState.isSyncing,
                    lastSyncResult = uiState.lastSyncResult,
                    resumableImport = uiState.resumableImport,
                    error = uiState.error,
                    onSyncNow = viewModel::syncNow,
                    onSaveApiKey = viewModel::saveApiKey,
                    onClearApiKey = viewModel::clearApiKey,
                    onResumeImport = viewModel::resumeInterruptedImport,
                    onImportExportFile = { exportFilePicker.launch(LASTFM_EXPORT_MIME_TYPES) },
                    onSetFrequency = viewModel::setSyncFrequency,
                    onRequestDisconnect = { showDisconnectDialog = true },
                    onClearError = viewModel::clearError,
                )
            }

            else -> {
                UsernameInputContent(
                    serviceIcon = lastFmIcon,
                    hasApiKeySaved = uiState.hasApiKeySaved,
                    error = uiState.error,
                    resumableImport = uiState.resumableImport,
                    onSubmit = viewModel::discoverUser,
                    onResumeImport = viewModel::resumeInterruptedImport,
                    onImportExportFile = { exportFilePicker.launch(LASTFM_EXPORT_MIME_TYPES) },
                    onClearError = viewModel::clearError,
                )
            }
        }
    }

    if (showDisconnectDialog) {
        AlertDialog(
            onDismissRequest = { showDisconnectDialog = false },
            title = { Text(stringResource(R.string.lastfm_screen_disconnect_title)) },
            text = { Text(stringResource(R.string.lastfm_screen_disconnect_desc)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDisconnectDialog = false
                        viewModel.disconnect()
                    },
                ) {
                    Text(
                        text = stringResource(R.string.lastfm_screen_disconnect_confirm),
                        color = TempoError,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showDisconnectDialog = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

@Composable
private fun UsernameInputContent(
    serviceIcon: ImageVector,
    hasApiKeySaved: Boolean,
    error: String?,
    resumableImport: me.avinas.tempo.data.local.entities.LastFmImportMetadata?,
    onSubmit: (String, String?) -> Unit,
    onResumeImport: () -> Unit,
    onImportExportFile: () -> Unit,
    onClearError: () -> Unit,
) {
    var username by rememberSaveable { mutableStateOf("") }
    var apiKey by rememberSaveable { mutableStateOf("") }
    var apiKeyVisible by rememberSaveable { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val uriHandler = LocalUriHandler.current
    val canSubmit = username.isNotBlank() && (apiKey.isNotBlank() || hasApiKeySaved)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        AnimatedVisibility(visible = error != null) {
            ImportNoticeCard(
                message = friendlyImportErrorMessage(error ?: ""),
                accent = TempoError,
                textColor = TempoError,
                onDismiss = onClearError,
            )
        }

        if (resumableImport != null) {
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                variant = GlassCardVariant.QuietGlass,
                shape = RoundedCornerShape(20.dp),
                borderColor = LastFmRed.copy(alpha = 0.35f),
                borderWidth = 1.dp,
                contentPadding = PaddingValues(18.dp),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text =
                            stringResource(
                                R.string.lastfm_screen_resume_title,
                                resumableImport.lastfmUsername,
                                resumableImport.progressPercentage,
                            ),
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.lastfm_screen_resume_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                    if (!hasApiKeySaved) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.lastfm_screen_resume_need_key),
                            style = MaterialTheme.typography.bodySmall,
                            color = TempoWarning,
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    ImportPrimaryButton(
                        text = stringResource(R.string.lastfm_screen_resume_cta),
                        onClick = onResumeImport,
                        enabled = hasApiKeySaved,
                    )
                }
            }
        }

        // Path 1: Connect with Last.fm Pro API Key
        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            variant = GlassCardVariant.QuietGlass,
            shape = RoundedCornerShape(20.dp),
            contentPadding = PaddingValues(20.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ImportServiceBadge(
                        icon = serviceIcon,
                        accent = LastFmRed,
                        size = 42.dp,
                        iconSize = 22.dp,
                        cornerRadius = 12.dp,
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.lastfm_screen_connect_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = stringResource(R.string.lastfm_screen_connect_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = stringResource(R.string.lastfm_screen_api_notice),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )

                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                runCatching { uriHandler.openUri(LastFmApiKeyStorage.CREATE_API_KEY_URL) }
                            },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Default.Key,
                        contentDescription = null,
                        tint = TempoPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.lastfm_screen_get_api_key),
                        style = MaterialTheme.typography.labelLarge,
                        color = TempoPrimary,
                        fontWeight = FontWeight.SemiBold,
                        textDecoration = TextDecoration.Underline,
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                OutlinedTextField(
                    value = username,
                    onValueChange = {
                        username = it
                        if (error != null) onClearError()
                    },
                    label = { Text(stringResource(R.string.lastfm_screen_username_label)) },
                    placeholder = { Text(stringResource(R.string.lastfm_screen_username_hint)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions =
                        KeyboardActions(
                            onNext = { focusManager.moveFocus(FocusDirection.Down) },
                        ),
                    colors = lastFmTextFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = apiKey,
                    onValueChange = {
                        apiKey = it
                        if (error != null) onClearError()
                    },
                    label = {
                        Text(
                            if (hasApiKeySaved) {
                                stringResource(R.string.lastfm_screen_api_key_saved_label)
                            } else {
                                stringResource(R.string.lastfm_screen_api_key_label)
                            },
                        )
                    },
                    placeholder = {
                        Text(
                            if (hasApiKeySaved) {
                                stringResource(R.string.lastfm_screen_api_key_saved_hint)
                            } else {
                                stringResource(R.string.lastfm_screen_api_key_hint)
                            },
                        )
                    },
                    singleLine = true,
                    visualTransformation =
                        if (apiKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { apiKeyVisible = !apiKeyVisible }) {
                            Icon(
                                imageVector =
                                    if (apiKeyVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription =
                                    if (apiKeyVisible) {
                                        stringResource(R.string.lastfm_screen_api_key_hide)
                                    } else {
                                        stringResource(R.string.lastfm_screen_api_key_show)
                                    },
                                tint = TextSecondary,
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions =
                        KeyboardActions(
                            onDone = {
                                focusManager.clearFocus()
                                if (canSubmit) {
                                    onSubmit(username.trim(), apiKey.trim().ifBlank { null })
                                }
                            },
                        ),
                    colors = lastFmTextFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = TempoSuccess,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.lastfm_screen_keystore_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextTertiary,
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                ImportPrimaryButton(
                    text = stringResource(R.string.lastfm_screen_connect_cta),
                    enabled = canSubmit,
                    onClick = {
                        focusManager.clearFocus()
                        if (canSubmit) {
                            onSubmit(username.trim(), apiKey.trim().ifBlank { null })
                        }
                    },
                )
            }
        }

        // Path 2: Free Offline CSV / JSON Export Import
        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            variant = GlassCardVariant.QuietGlass,
            shape = RoundedCornerShape(20.dp),
            contentPadding = PaddingValues(20.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ImportServiceBadge(
                        icon = Icons.Default.FileOpen,
                        accent = TempoPrimary,
                        size = 40.dp,
                        iconSize = 20.dp,
                        cornerRadius = 12.dp,
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = stringResource(R.string.lastfm_screen_offline_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = stringResource(R.string.lastfm_screen_offline_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = stringResource(R.string.lastfm_screen_offline_steps),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextTertiary,
                )

                Spacer(modifier = Modifier.height(16.dp))

                ImportSecondaryButton(
                    text = stringResource(R.string.lastfm_screen_offline_cta),
                    onClick = onImportExportFile,
                    icon = Icons.Default.FileOpen,
                )
            }
        }
    }
}

@Composable
private fun FileTierSelectionContent(
    stagedFile: LastFmImportService.StagedImportFile,
    onSelectTier: (LastFmImportService.TierConfig) -> Unit,
    onBack: () -> Unit,
) {
    val sizeMb = String.format(Locale.getDefault(), "%.1f MB", stagedFile.sizeBytes / (1024.0 * 1024.0))

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            variant = GlassCardVariant.QuietGlass,
            shape = RoundedCornerShape(20.dp),
            contentPadding = PaddingValues(18.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stagedFile.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.lastfm_screen_offline_file_meta, sizeMb),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
            }
        }

        Text(
            text = stringResource(R.string.lastfm_choose_level),
            style = MaterialTheme.typography.titleMedium,
            color = TextPrimary,
            fontWeight = FontWeight.SemiBold,
        )

        TierCard(
            tier = LastFmImportService.Companion.Tiers.QUICK,
            isRecommended = false,
            onClick = { onSelectTier(LastFmImportService.Companion.Tiers.QUICK) },
        )
        TierCard(
            tier = LastFmImportService.Companion.Tiers.STANDARD,
            isRecommended = true,
            onClick = { onSelectTier(LastFmImportService.Companion.Tiers.STANDARD) },
        )
        TierCard(
            tier = LastFmImportService.Companion.Tiers.DEEP,
            isRecommended = false,
            onClick = { onSelectTier(LastFmImportService.Companion.Tiers.DEEP) },
        )

        ImportSecondaryButton(
            text = stringResource(R.string.lastfm_screen_choose_different_file),
            onClick = onBack,
        )
    }
}

@Composable
private fun TierSelectionContent(
    discovery: LastFmImportService.DiscoveryResult,
    onSelectTier: (LastFmImportService.TierConfig) -> Unit,
    onBack: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            variant = GlassCardVariant.QuietGlass,
            shape = RoundedCornerShape(20.dp),
            contentPadding = PaddingValues(18.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.lastfm_welcome, discovery.username),
                    style = MaterialTheme.typography.titleLarge,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    StatItem(
                        label = stringResource(R.string.lastfm_screen_total_scrobbles_label),
                        value = formatImportCount(discovery.totalScrobbles),
                    )
                    StatItem(
                        label = stringResource(R.string.lastfm_screen_top_tracks),
                        value = formatImportCount(discovery.topTracksCount),
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = null,
                        tint = TempoPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text =
                            stringResource(
                                R.string.lastfm_recommended_tier,
                                stringResource(R.string.lastfm_screen_tier_standard_title),
                            ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TempoPrimary,
                    )
                }
            }
        }

        Text(
            text = stringResource(R.string.lastfm_choose_level),
            style = MaterialTheme.typography.titleMedium,
            color = TextPrimary,
            fontWeight = FontWeight.SemiBold,
        )

        TierCard(
            tier = LastFmImportService.Companion.Tiers.QUICK,
            isRecommended = false,
            onClick = { onSelectTier(LastFmImportService.Companion.Tiers.QUICK) },
        )
        TierCard(
            tier = LastFmImportService.Companion.Tiers.STANDARD,
            isRecommended = true,
            onClick = { onSelectTier(LastFmImportService.Companion.Tiers.STANDARD) },
        )
        TierCard(
            tier = LastFmImportService.Companion.Tiers.DEEP,
            isRecommended = false,
            onClick = { onSelectTier(LastFmImportService.Companion.Tiers.DEEP) },
        )

        ImportNoticeCard(
            message = stringResource(R.string.lastfm_screen_tier_hint),
            accent = TempoPrimary,
        )

        ImportSecondaryButton(
            text = stringResource(R.string.lastfm_screen_use_different_account),
            onClick = onBack,
        )
    }
}

@Composable
private fun TierCard(
    tier: LastFmImportService.TierConfig,
    isRecommended: Boolean,
    onClick: () -> Unit,
) {
    val (title, description, icon) =
        when (tier.name) {
            "QUICK" ->
                Triple(
                    stringResource(R.string.lastfm_screen_tier_quick_title),
                    stringResource(R.string.lastfm_screen_tier_quick_desc, tier.recentMonths),
                    Icons.Default.Bolt,
                )

            "STANDARD" ->
                Triple(
                    stringResource(R.string.lastfm_screen_tier_standard_title),
                    stringResource(
                        R.string.lastfm_screen_tier_standard_desc,
                        tier.recentMonths,
                        formatImportCount(tier.topTracksCount),
                        tier.estimatedCoverage,
                    ),
                    Icons.Default.Star,
                )

            else ->
                Triple(
                    stringResource(R.string.lastfm_screen_tier_deep_title),
                    stringResource(
                        R.string.lastfm_screen_tier_deep_desc,
                        tier.recentMonths,
                        formatImportCount(tier.topTracksCount),
                        tier.estimatedCoverage,
                    ),
                    Icons.Default.BarChart,
                )
        }

    GlassCard(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .clickable(onClick = onClick),
        variant = GlassCardVariant.QuietGlass,
        shape = RoundedCornerShape(20.dp),
        borderColor = if (isRecommended) TempoPrimary.copy(alpha = 0.45f) else null,
        borderWidth = if (isRecommended) 1.dp else null,
        contentPadding = PaddingValues(16.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ImportServiceBadge(
                        icon = icon,
                        accent = if (isRecommended) TempoPrimary else LastFmRed,
                        size = 34.dp,
                        iconSize = 18.dp,
                        cornerRadius = 10.dp,
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                if (isRecommended) {
                    Surface(
                        shape = CircleShape,
                        color = TempoPrimary.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, TempoPrimary.copy(alpha = 0.30f)),
                    ) {
                        Text(
                            text = stringResource(R.string.lastfm_recommended),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = TempoPrimary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
        }
    }
}

@Composable
private fun ImportProgressContent(
    serviceIcon: ImageVector,
    progress: LastFmImportService.ImportProgress,
    onCancel: () -> Unit,
) {
    val snapshot =
        when (progress) {
            is LastFmImportService.ImportProgress.Importing -> {
                val fraction =
                    if (progress.total > 0L) {
                        (progress.current.toFloat() / progress.total.toFloat()).coerceIn(0f, 1f)
                    } else {
                        null
                    }
                val msg =
                    stringResource(
                        R.string.lastfm_screen_progress_count,
                        formatImportCount(progress.current),
                        formatImportCount(progress.total),
                    )
                ProgressSnapshot(
                    fraction = fraction,
                    phase = progress.phase,
                    message = msg,
                    eventsCreated = progress.eventsCreated,
                    archived = progress.archived,
                    total = progress.total,
                )
            }

            is LastFmImportService.ImportProgress.Discovering ->
                ProgressSnapshot(
                    fraction = null,
                    phase = stringResource(R.string.lastfm_discovering_short),
                    message = progress.message,
                    eventsCreated = 0L,
                    archived = 0L,
                    total = 0L,
                )

            is LastFmImportService.ImportProgress.ScanningFile ->
                ProgressSnapshot(
                    fraction = null,
                    phase = stringResource(R.string.lastfm_screen_staging_file),
                    message = progress.message,
                    eventsCreated = 0L,
                    archived = 0L,
                    total = 0L,
                )

            is LastFmImportService.ImportProgress.Processing ->
                ProgressSnapshot(
                    fraction = 0.5f,
                    phase = stringResource(R.string.lastfm_import_title),
                    message = progress.message,
                    eventsCreated = 0L,
                    archived = 0L,
                    total = 0L,
                )

            is LastFmImportService.ImportProgress.RateLimited -> {
                val seconds = (progress.retryAfterMs / 1000L).coerceAtLeast(1L)
                ProgressSnapshot(
                    fraction = null,
                    phase = stringResource(R.string.lastfm_screen_rate_limited_title),
                    message = stringResource(R.string.lastfm_screen_rate_limited_desc, seconds),
                    eventsCreated = 0L,
                    archived = 0L,
                    total = 0L,
                )
            }

            else ->
                ProgressSnapshot(
                    fraction = null,
                    phase = stringResource(R.string.lastfm_import_title),
                    message = stringResource(R.string.lastfm_this_may_take),
                    eventsCreated = 0L,
                    archived = 0L,
                    total = 0L,
                )
        }

    val stats =
        if (snapshot.total > 0L || snapshot.eventsCreated > 0L || snapshot.archived > 0L) {
            listOf(
                stringResource(R.string.lastfm_screen_stat_events) to formatImportCount(snapshot.eventsCreated),
                stringResource(R.string.lastfm_screen_stat_archived) to formatImportCount(snapshot.archived),
                stringResource(R.string.lastfm_screen_stat_total) to formatImportCount(snapshot.total),
            )
        } else {
            emptyList()
        }

    ImportProgressCard(
        serviceIcon = serviceIcon,
        serviceAccent = LastFmRed,
        title = snapshot.phase,
        message = snapshot.message,
        progress = snapshot.fraction,
        stats = stats,
        cancelLabel = stringResource(R.string.lastfm_cancel_import),
        onCancel = onCancel,
    )
}

@Composable
private fun ImportCompletionContent(
    result: LastFmImportService.ImportResult,
    onDone: () -> Unit,
) {
    val subtitle =
        when {
            !result.success -> result.errorMessage ?: stringResource(R.string.lastfm_screen_complete_stopped)
            result.alreadyImported -> stringResource(R.string.lastfm_screen_complete_already)
            else -> stringResource(R.string.lastfm_history_connected)
        }

    val stats =
        listOf(
            stringResource(R.string.lastfm_screen_stat_recent_plays) to formatImportCount(result.activeSetCount),
            stringResource(R.string.lastfm_screen_stat_older_plays) to formatImportCount(result.archivedCount),
            stringResource(R.string.lastfm_screen_stat_duplicates) to formatImportCount(result.duplicatesSkipped),
            stringResource(R.string.lastfm_screen_stat_duration) to "${result.durationSeconds}s",
        )

    val notes =
        buildList {
            if (result.skippedPages > 0) {
                add(
                    ImportNote(
                        stringResource(R.string.lastfm_screen_skipped_pages, result.skippedPages),
                        isWarning = true,
                    ),
                )
            }
            if (result.alreadyImported) {
                add(ImportNote(stringResource(R.string.lastfm_screen_already_note)))
            }
        }

    ImportCompletedCard(
        title =
            if (result.success) {
                stringResource(R.string.lastfm_import_complete)
            } else {
                stringResource(R.string.lastfm_screen_complete_incomplete)
            },
        subtitle = subtitle,
        isSuccess = result.success,
        stats = stats,
        notes = notes,
        doneLabel = stringResource(R.string.lastfm_done),
        onDone = onDone,
    )
}

@Composable
private fun ConnectedContent(
    username: String,
    syncFrequency: String,
    hasApiKeySaved: Boolean,
    apiKeyRevision: Int,
    isSavingApiKey: Boolean,
    isSyncing: Boolean,
    lastSyncResult: String?,
    resumableImport: me.avinas.tempo.data.local.entities.LastFmImportMetadata?,
    error: String?,
    onSyncNow: () -> Unit,
    onSaveApiKey: (String) -> Unit,
    onClearApiKey: () -> Unit,
    onResumeImport: () -> Unit,
    onImportExportFile: () -> Unit,
    onSetFrequency: (String) -> Unit,
    onRequestDisconnect: () -> Unit,
    onClearError: () -> Unit,
) {
    var apiKeyInput by rememberSaveable { mutableStateOf("") }
    var apiKeyVisible by rememberSaveable { mutableStateOf(false) }
    var showReplaceField by rememberSaveable { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current
    val focusManager = LocalFocusManager.current

    LaunchedEffect(apiKeyRevision) {
        if (apiKeyRevision > 0) {
            apiKeyInput = ""
            showReplaceField = false
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        AnimatedVisibility(visible = error != null) {
            ImportNoticeCard(
                message = friendlyImportErrorMessage(error ?: ""),
                accent = TempoError,
                textColor = TempoError,
                onDismiss = onClearError,
            )
        }

        // Account status card
        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            variant = GlassCardVariant.QuietGlass,
            shape = RoundedCornerShape(20.dp),
            contentPadding = PaddingValues(18.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.lastfm_screen_connected_as),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextTertiary,
                        )
                        Text(
                            text = username,
                            style = MaterialTheme.typography.titleLarge,
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Surface(
                        shape = CircleShape,
                        color = TempoSuccess.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, TempoSuccess.copy(alpha = 0.28f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = TempoSuccess,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.settings_status_connected),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = TempoSuccess,
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(color = GlassBorderSoft, thickness = 1.dp)
                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = stringResource(R.string.lastfm_screen_sync_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.lastfm_screen_sync_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
                if (!hasApiKeySaved) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.lastfm_screen_sync_need_key),
                        style = MaterialTheme.typography.bodySmall,
                        color = TempoWarning,
                    )
                }
                if (lastSyncResult != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = lastSyncResult,
                        style = MaterialTheme.typography.bodySmall,
                        color = TempoSuccess,
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                ImportPrimaryButton(
                    text =
                        if (isSyncing) {
                            stringResource(R.string.lastfm_screen_syncing)
                        } else {
                            stringResource(R.string.lastfm_screen_sync_now)
                        },
                    enabled = hasApiKeySaved,
                    loading = isSyncing,
                    icon = if (isSyncing) null else Icons.Default.Refresh,
                    onClick = onSyncNow,
                )
            }
        }

        if (resumableImport != null) {
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                variant = GlassCardVariant.QuietGlass,
                shape = RoundedCornerShape(20.dp),
                borderColor = LastFmRed.copy(alpha = 0.35f),
                borderWidth = 1.dp,
                contentPadding = PaddingValues(18.dp),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text =
                            stringResource(
                                R.string.lastfm_screen_resume_connected_title,
                                resumableImport.progressPercentage,
                            ),
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.lastfm_screen_resume_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                    if (!hasApiKeySaved) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.lastfm_screen_resume_need_key),
                            style = MaterialTheme.typography.bodySmall,
                            color = TempoWarning,
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    ImportPrimaryButton(
                        text = stringResource(R.string.lastfm_screen_resume_cta),
                        enabled = hasApiKeySaved,
                        onClick = onResumeImport,
                    )
                }
            }
        }

        // Auto-sync frequency card
        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            variant = GlassCardVariant.QuietGlass,
            shape = RoundedCornerShape(20.dp),
            contentPadding = PaddingValues(18.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.lastfm_screen_auto_sync_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.lastfm_screen_auto_sync_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("DAILY" to "Daily", "WEEKLY" to "Weekly", "NONE" to "Off").forEach { (value, label) ->
                        FilterChip(
                            selected = syncFrequency == value,
                            onClick = { onSetFrequency(value) },
                            label = { Text(label) },
                            colors =
                                FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = TempoPrimary.copy(alpha = 0.2f),
                                    selectedLabelColor = TempoPrimary,
                                ),
                        )
                    }
                }
            }
        }

        // Personal Last.fm API Key card
        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            variant = GlassCardVariant.QuietGlass,
            shape = RoundedCornerShape(20.dp),
            borderColor = if (!hasApiKeySaved) LastFmRed.copy(alpha = 0.35f) else null,
            borderWidth = if (!hasApiKeySaved) 1.dp else null,
            contentPadding = PaddingValues(18.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (hasApiKeySaved) Icons.Default.Lock else Icons.Default.Key,
                        contentDescription = null,
                        tint = if (hasApiKeySaved) TempoSuccess else LastFmRed,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text =
                            if (hasApiKeySaved) {
                                stringResource(R.string.lastfm_screen_key_card_saved)
                            } else {
                                stringResource(R.string.lastfm_screen_key_card_missing)
                            },
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                if (hasApiKeySaved && !showReplaceField) {
                    Text(
                        text = stringResource(R.string.lastfm_screen_key_saved_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        ImportSecondaryButton(
                            text = stringResource(R.string.lastfm_screen_key_replace),
                            onClick = { showReplaceField = true },
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = onClearApiKey,
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.lastfm_screen_key_remove),
                                color = TempoError,
                            )
                        }
                    }
                } else {
                    Text(
                        text = stringResource(R.string.lastfm_screen_api_notice),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    runCatching { uriHandler.openUri(LastFmApiKeyStorage.CREATE_API_KEY_URL) }
                                },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.lastfm_screen_get_api_key),
                            style = MaterialTheme.typography.labelLarge,
                            color = TempoPrimary,
                            fontWeight = FontWeight.SemiBold,
                            textDecoration = TextDecoration.Underline,
                        )
                    }
                    OutlinedTextField(
                        value = apiKeyInput,
                        onValueChange = {
                            apiKeyInput = it
                            if (error != null) onClearError()
                        },
                        label = { Text(stringResource(R.string.lastfm_screen_api_key_label)) },
                        placeholder = { Text(stringResource(R.string.lastfm_screen_api_key_hint)) },
                        singleLine = true,
                        visualTransformation =
                            if (apiKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { apiKeyVisible = !apiKeyVisible }) {
                                Icon(
                                    imageVector =
                                        if (apiKeyVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription =
                                        if (apiKeyVisible) {
                                            stringResource(R.string.lastfm_screen_api_key_hide)
                                        } else {
                                            stringResource(R.string.lastfm_screen_api_key_show)
                                        },
                                    tint = TextSecondary,
                                )
                            }
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions =
                            KeyboardActions(
                                onDone = {
                                    focusManager.clearFocus()
                                    if (apiKeyInput.isNotBlank() && !isSavingApiKey) {
                                        onSaveApiKey(apiKeyInput.trim())
                                    }
                                },
                            ),
                        colors = lastFmTextFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    ImportPrimaryButton(
                        text =
                            if (showReplaceField) {
                                stringResource(R.string.lastfm_screen_key_verify_short)
                            } else {
                                stringResource(R.string.lastfm_screen_key_verify_save)
                            },
                        enabled = apiKeyInput.isNotBlank(),
                        loading = isSavingApiKey,
                        onClick = {
                            focusManager.clearFocus()
                            if (apiKeyInput.isNotBlank()) {
                                onSaveApiKey(apiKeyInput.trim())
                            }
                        },
                    )
                    if (showReplaceField) {
                        Spacer(modifier = Modifier.height(10.dp))
                        ImportSecondaryButton(
                            text = stringResource(R.string.common_cancel),
                            onClick = {
                                showReplaceField = false
                                apiKeyInput = ""
                            },
                        )
                    }
                }
            }
        }

        // Offline CSV / JSON export card
        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            variant = GlassCardVariant.QuietGlass,
            shape = RoundedCornerShape(20.dp),
            contentPadding = PaddingValues(18.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.lastfm_screen_offline_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.lastfm_screen_offline_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
                Spacer(modifier = Modifier.height(12.dp))
                ImportSecondaryButton(
                    text = stringResource(R.string.lastfm_screen_offline_cta),
                    onClick = onImportExportFile,
                    icon = Icons.Default.FileOpen,
                )
            }
        }

        TextButton(
            onClick = onRequestDisconnect,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
        ) {
            Text(
                text = stringResource(R.string.lastfm_screen_disconnect),
                color = TempoError,
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

@Composable
private fun StatItem(
    label: String,
    value: String,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge,
            color = TextPrimary,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = TextTertiary,
        )
    }
}

@Composable
private fun lastFmTextFieldColors() =
    OutlinedTextFieldDefaults.colors(
        focusedTextColor = TextPrimary,
        unfocusedTextColor = TextPrimary,
        focusedBorderColor = TempoPrimary,
        unfocusedBorderColor = GlassBorderMedium,
        focusedLabelColor = TempoPrimary,
        unfocusedLabelColor = TextSecondary,
        cursorColor = TempoPrimary,
    )
