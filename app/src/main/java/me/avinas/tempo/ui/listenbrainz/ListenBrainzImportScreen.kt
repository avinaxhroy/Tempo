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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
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
import me.avinas.tempo.ui.components.GlassCard
import me.avinas.tempo.ui.components.GlassCardVariant
import me.avinas.tempo.ui.components.importflow.ImportCompletedCard
import me.avinas.tempo.ui.components.importflow.ImportNote
import me.avinas.tempo.ui.components.importflow.ImportNoticeCard
import me.avinas.tempo.ui.components.importflow.ImportPrimaryButton
import me.avinas.tempo.ui.components.importflow.ImportProgressCard
import me.avinas.tempo.ui.components.importflow.ImportScreenScaffold
import me.avinas.tempo.ui.components.importflow.ImportSecondaryButton
import me.avinas.tempo.ui.components.importflow.ImportSelectedFileChip
import me.avinas.tempo.ui.components.importflow.ImportServiceBadge
import me.avinas.tempo.ui.components.importflow.formatImportCount
import me.avinas.tempo.ui.components.importflow.friendlyImportErrorMessage
import me.avinas.tempo.ui.theme.GlassBorderMedium
import me.avinas.tempo.ui.theme.GlassBorderSoft
import me.avinas.tempo.ui.theme.TempoError
import me.avinas.tempo.ui.theme.TempoPrimary
import me.avinas.tempo.ui.theme.TempoSuccess
import me.avinas.tempo.ui.theme.TempoWarning
import me.avinas.tempo.ui.theme.TextPrimary
import me.avinas.tempo.ui.theme.TextSecondary
import me.avinas.tempo.ui.theme.TextTertiary

private val ListenBrainzAccent = Color(0xFFEB743B)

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
        serviceAccent = ListenBrainzAccent,
        onNavigateBack = onNavigateBack,
        onBackOverride = backOverride,
    ) {
        AnimatedVisibility(visible = uiState.error != null) {
            ImportNoticeCard(
                message = friendlyImportErrorMessage(uiState.error ?: ""),
                accent = TempoError,
                textColor = TempoError,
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
                    serviceAccent = ListenBrainzAccent,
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
        AlertDialog(
            onDismissRequest = { showDisconnectDialog = false },
            title = { Text(stringResource(R.string.listenbrainz_disconnect_title)) },
            text = { Text(stringResource(R.string.listenbrainz_disconnect_desc)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDisconnectDialog = false
                        viewModel.disconnect()
                    },
                ) {
                    Text(stringResource(R.string.listenbrainz_disconnect_confirm), color = TempoError)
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
private fun ResumeImportBanner(
    metadata: ListenBrainzImportMetadata,
    onResume: () -> Unit,
    onDiscard: () -> Unit,
) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        variant = GlassCardVariant.QuietGlass,
        shape = RoundedCornerShape(20.dp),
        borderColor = ListenBrainzAccent.copy(alpha = 0.35f),
        borderWidth = 1.dp,
        contentPadding = PaddingValues(18.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.listenbrainz_resume_title, metadata.listenbrainzUsername),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text =
                    stringResource(
                        R.string.listenbrainz_resume_desc,
                        metadata.listensProcessed,
                        maxOf(metadata.totalListensFound, metadata.listensProcessed),
                    ),
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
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
private fun ApiConnectCard(
    serviceIcon: ImageVector,
    initialUsername: String,
    onDiscover: (String, String?) -> Unit,
) {
    var username by rememberSaveable { mutableStateOf(initialUsername) }
    var showTokenField by rememberSaveable { mutableStateOf(false) }
    var token by rememberSaveable { mutableStateOf("") }
    var tokenVisible by rememberSaveable { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current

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
                    accent = ListenBrainzAccent,
                    size = 42.dp,
                    iconSize = 22.dp,
                    cornerRadius = 12.dp,
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.listenbrainz_connect_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.listenbrainz_connect_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                label = { Text(stringResource(R.string.listenbrainz_username_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions =
                    KeyboardActions(
                        onDone = {
                            keyboard?.hide()
                            if (username.isNotBlank() || token.isNotBlank()) {
                                onDiscover(username, token.ifBlank { null })
                            }
                        },
                    ),
                colors = listenBrainzTextFieldColors(),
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
                    tint = TempoPrimary,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.listenbrainz_token_toggle),
                    style = MaterialTheme.typography.labelLarge,
                    color = TempoPrimary,
                )
            }

            AnimatedVisibility(visible = showTokenField) {
                Column(modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    OutlinedTextField(
                        value = token,
                        onValueChange = { token = it },
                        label = { Text(stringResource(R.string.listenbrainz_token_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        visualTransformation =
                            if (tokenVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { tokenVisible = !tokenVisible }) {
                                Icon(
                                    imageVector =
                                        if (tokenVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription =
                                        if (tokenVisible) {
                                            stringResource(R.string.listenbrainz_token_hide)
                                        } else {
                                            stringResource(R.string.listenbrainz_token_show)
                                        },
                                    tint = TextSecondary,
                                )
                            }
                        },
                        colors = listenBrainzTextFieldColors(),
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = TempoSuccess,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.listenbrainz_token_security_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextTertiary,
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
private fun ExportFileImportCard(
    isStaging: Boolean,
    selectedFileName: String?,
    selectedTierName: String,
    onSelectTierName: (String) -> Unit,
    onPickFile: () -> Unit,
    onClearFile: () -> Unit,
    onStartImport: () -> Unit,
) {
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
                    text = stringResource(R.string.listenbrainz_export_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.listenbrainz_export_desc),
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = stringResource(R.string.listenbrainz_export_steps),
                style = MaterialTheme.typography.bodySmall,
                color = TextTertiary,
            )
            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    "QUICK" to stringResource(R.string.listenbrainz_tier_quick_label),
                    "STANDARD" to stringResource(R.string.listenbrainz_tier_standard_label),
                    "DEEP" to stringResource(R.string.listenbrainz_tier_deep_label),
                ).forEach { (key, label) ->
                    FilterChip(
                        selected = selectedTierName == key,
                        onClick = { onSelectTierName(key) },
                        label = { Text(label) },
                        colors =
                            FilterChipDefaults.filterChipColors(
                                selectedContainerColor = TempoPrimary.copy(alpha = 0.2f),
                                selectedLabelColor = TempoPrimary,
                            ),
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text =
                    when (selectedTierName) {
                        "QUICK" -> stringResource(R.string.listenbrainz_tier_quick_summary)
                        "DEEP" -> stringResource(R.string.listenbrainz_tier_deep_summary)
                        else -> stringResource(R.string.listenbrainz_tier_standard_summary)
                    },
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )

            Spacer(modifier = Modifier.height(14.dp))

            if (isStaging) {
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = TempoPrimary,
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.listenbrainz_staging_file),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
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
private fun TierSelectionCard(
    discovery: ListenBrainzImportService.DiscoveryResult,
    onSelectTier: (ListenBrainzImportService.TierConfig) -> Unit,
    onUseExportFile: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            variant = GlassCardVariant.QuietGlass,
            shape = RoundedCornerShape(20.dp),
            contentPadding = PaddingValues(18.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.listenbrainz_account_found, discovery.username),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text =
                        stringResource(
                            R.string.listenbrainz_total_listens_formatted,
                            formatImportCount(discovery.totalListens),
                        ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = ListenBrainzAccent,
                )
                if (discovery.tokenValidated) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.listenbrainz_token_verified),
                        style = MaterialTheme.typography.bodySmall,
                        color = TempoSuccess,
                    )
                }
            }
        }

        if (discovery.totalListens >= 100_000L) {
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                variant = GlassCardVariant.QuietGlass,
                shape = RoundedCornerShape(20.dp),
                borderColor = TempoWarning.copy(alpha = 0.30f),
                borderWidth = 1.dp,
                contentPadding = PaddingValues(16.dp),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = stringResource(R.string.listenbrainz_large_history_tip),
                        style = MaterialTheme.typography.bodySmall,
                        color = TempoWarning,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    ImportSecondaryButton(
                        text = stringResource(R.string.listenbrainz_switch_to_file),
                        onClick = onUseExportFile,
                    )
                }
            }
        }

        if (discovery.totalListens == 0L) {
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                variant = GlassCardVariant.QuietGlass,
                shape = RoundedCornerShape(20.dp),
                contentPadding = PaddingValues(18.dp),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = stringResource(R.string.listenbrainz_empty_account_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.listenbrainz_empty_account_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
            }
        } else if (discovery.totalListens <= ListenBrainzImportService.ARCHIVE_THRESHOLD) {
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                variant = GlassCardVariant.QuietGlass,
                shape = RoundedCornerShape(20.dp),
                contentPadding = PaddingValues(18.dp),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = stringResource(R.string.listenbrainz_all_active_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.listenbrainz_all_active_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    ImportPrimaryButton(
                        text = stringResource(R.string.listenbrainz_start_import),
                        onClick = { onSelectTier(ListenBrainzImportService.Companion.Tiers.STANDARD) },
                    )
                }
            }
        } else {
            val tiers =
                listOf(
                    ListenBrainzImportService.Companion.Tiers.QUICK,
                    ListenBrainzImportService.Companion.Tiers.STANDARD,
                    ListenBrainzImportService.Companion.Tiers.DEEP,
                )
            tiers.forEach { tier ->
                val isRecommended = tier.name == discovery.recommendedTier.name
                val (label, icon) =
                    when (tier.name) {
                        "QUICK" -> stringResource(R.string.listenbrainz_tier_quick_label) to Icons.Default.Bolt
                        "STANDARD" -> stringResource(R.string.listenbrainz_tier_standard_label) to Icons.Default.Star
                        else -> stringResource(R.string.listenbrainz_tier_deep_label) to Icons.Default.BarChart
                    }
                GlassCard(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .clickable { onSelectTier(tier) },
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
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ImportServiceBadge(
                                    icon = icon,
                                    accent = if (isRecommended) TempoPrimary else ListenBrainzAccent,
                                    size = 34.dp,
                                    iconSize = 18.dp,
                                    cornerRadius = 10.dp,
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text =
                                        stringResource(
                                            R.string.listenbrainz_tier_card_title,
                                            label,
                                            tier.recentMonths,
                                            formatImportCount(tier.topTracksCount),
                                        ),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary,
                                )
                            }
                            if (isRecommended) {
                                Spacer(modifier = Modifier.width(8.dp))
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
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.listenbrainz_tier_archive_note, tier.estimatedCoverage),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                    }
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
        serviceAccent = ListenBrainzAccent,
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
private fun ConnectedAccountCard(
    uiState: ListenBrainzUiState,
    onSyncNow: () -> Unit,
    onSyncFrequencyChange: (String) -> Unit,
    onReimportApi: () -> Unit,
    onImportExportFile: () -> Unit,
    onClearToken: () -> Unit,
    onDisconnect: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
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
                            text = uiState.username ?: "ListenBrainz",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                        )
                        uiState.lastSyncResult?.let {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(text = it, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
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

                if (uiState.hasTokenSaved) {
                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider(color = GlassBorderSoft, thickness = 1.dp)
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
                                tint = TempoSuccess,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.listenbrainz_token_stored),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                            )
                        }
                        TextButton(
                            onClick = onClearToken,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.listenbrainz_remove_token),
                                color = TempoWarning,
                            )
                        }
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

        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            variant = GlassCardVariant.QuietGlass,
            shape = RoundedCornerShape(20.dp),
            contentPadding = PaddingValues(18.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.listenbrainz_sync_frequency),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("DAILY" to "Daily", "WEEKLY" to "Weekly", "NONE" to "Off").forEach { (freq, label) ->
                        FilterChip(
                            selected = uiState.syncFrequency == freq,
                            onClick = { onSyncFrequencyChange(freq) },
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

        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            variant = GlassCardVariant.QuietGlass,
            shape = RoundedCornerShape(20.dp),
            contentPadding = PaddingValues(18.dp),
        ) {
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
                TextButton(
                    onClick = onDisconnect,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                ) {
                    Text(
                        text = stringResource(R.string.listenbrainz_disconnect_confirm),
                        color = TempoError,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }
}

@Composable
private fun listenBrainzTextFieldColors() =
    OutlinedTextFieldDefaults.colors(
        focusedBorderColor = TempoPrimary,
        unfocusedBorderColor = GlassBorderMedium,
        focusedLabelColor = TempoPrimary,
        unfocusedLabelColor = TextSecondary,
        focusedTextColor = TextPrimary,
        unfocusedTextColor = TextPrimary,
        cursorColor = TempoPrimary,
    )
