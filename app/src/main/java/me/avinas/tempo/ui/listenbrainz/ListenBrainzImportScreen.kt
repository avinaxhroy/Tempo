package me.avinas.tempo.ui.listenbrainz

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import me.avinas.tempo.R
import me.avinas.tempo.data.listenbrainz.ListenBrainzImportService
import me.avinas.tempo.data.local.entities.ListenBrainzImportMetadata
import me.avinas.tempo.ui.components.DeepOceanBackground
import me.avinas.tempo.ui.components.GlassCard
import me.avinas.tempo.ui.components.GlassCardVariant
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListenBrainzImportScreen(
    onNavigateBack: () -> Unit,
    viewModel: ListenBrainzViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsState()
    val importProgress by viewModel.importProgress.collectAsState()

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

    DeepOceanBackground {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                TopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = ImageVector.vectorResource(id = R.drawable.ic_import_listenbrainz),
                                contentDescription = null,
                                tint = ListenBrainzAccent,
                                modifier = Modifier.size(22.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.listenbrainz_title),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = {
                                if (uiState.showTierSelection) {
                                    viewModel.backToInput()
                                } else {
                                    if (uiState.importResult != null) {
                                        viewModel.reset()
                                    }
                                    onNavigateBack()
                                }
                            },
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.settings_back),
                                tint = TextPrimary,
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                )
            },
        ) { padding ->
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(horizontal = 16.dp)
                        .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(modifier = Modifier.height(12.dp))

                AnimatedVisibility(visible = uiState.error != null) {
                    ErrorBanner(
                        message = uiState.error ?: "",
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
                    Spacer(modifier = Modifier.height(12.dp))
                }

                when {
                    uiState.isLoading -> {
                        LoadingDiscoveryCard(
                            message =
                                (importProgress as? ListenBrainzImportService.ImportProgress.Discovering)?.message
                                    ?: stringResource(R.string.listenbrainz_discovering),
                        )
                    }

                    uiState.isImporting -> {
                        ImportProgressCard(
                            progress = importProgress,
                            onCancel = viewModel::cancelImport,
                        )
                    }

                    uiState.importResult != null -> {
                        ImportCompletionCard(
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
                            initialUsername = uiState.username ?: "",
                            onDiscover = viewModel::discoverUser,
                        )
                        Spacer(modifier = Modifier.height(16.dp))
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
                            TextButton(onClick = { showFileImportSection = false }) {
                                Text(stringResource(R.string.listenbrainz_back_to_account), color = TempoPrimary)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(32.dp))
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
        contentPadding = PaddingValues(16.dp),
        variant = GlassCardVariant.HighProminence,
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
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = onDiscard, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.listenbrainz_discard_resume))
                }
                Button(
                    onClick = onResume,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = ListenBrainzAccent, contentColor = Color.White),
                ) {
                    Text(stringResource(R.string.listenbrainz_resume_action))
                }
            }
        }
    }
}

@Composable
private fun ErrorBanner(
    message: String,
    onDismiss: () -> Unit,
) {
    GlassCard(
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
        contentPadding = PaddingValues(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.Info, contentDescription = null, tint = TempoError, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = TempoError,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.Close, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun ApiConnectCard(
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
        contentPadding = PaddingValues(20.dp),
        variant = GlassCardVariant.HighProminence,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.listenbrainz_connect_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.listenbrainz_connect_desc),
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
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
                colors =
                    OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ListenBrainzAccent,
                        focusedLabelColor = ListenBrainzAccent,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                    ),
            )

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showTokenField = !showTokenField }
                        .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.Key, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.listenbrainz_token_toggle),
                    style = MaterialTheme.typography.labelMedium,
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
                                    contentDescription = null,
                                    tint = TextSecondary,
                                )
                            }
                        },
                        colors =
                            OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = ListenBrainzAccent,
                                focusedLabelColor = ListenBrainzAccent,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary,
                            ),
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.Lock,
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

            Spacer(modifier = Modifier.height(16.dp))

            Button(
                onClick = {
                    keyboard?.hide()
                    onDiscover(username, token.ifBlank { null })
                },
                enabled = username.isNotBlank() || token.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = ListenBrainzAccent,
                        contentColor = Color.White,
                    ),
            ) {
                Text(stringResource(R.string.listenbrainz_continue))
            }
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
        contentPadding = PaddingValues(20.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.FileOpen, contentDescription = null, tint = TempoPrimary, modifier = Modifier.size(22.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.listenbrainz_export_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.listenbrainz_export_desc),
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
            Spacer(modifier = Modifier.height(12.dp))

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
                    "QUICK" to "Quick",
                    "STANDARD" to "Standard",
                    "DEEP" to "Deep",
                ).forEach { (key, label) ->
                    val selected = selectedTierName == key
                    FilterChip(
                        selected = selected,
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

            Spacer(modifier = Modifier.height(12.dp))

            if (isStaging) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = TempoPrimary)
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.listenbrainz_staging_file),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
            } else if (selectedFileName == null) {
                OutlinedButton(
                    onClick = onPickFile,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.listenbrainz_select_export_file))
                }
            } else {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White.copy(alpha = 0.06f))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = selectedFileName,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onClearFile, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Close, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(16.dp))
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = onStartImport,
                    modifier = Modifier.fillMaxWidth(),
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = TempoPrimary,
                            contentColor = Color.White,
                        ),
                ) {
                    Text(stringResource(R.string.listenbrainz_start_file_import))
                }
            }
        }
    }
}

@Composable
private fun LoadingDiscoveryCard(message: String) {
    GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(28.dp)) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CircularProgressIndicator(color = ListenBrainzAccent)
            Spacer(modifier = Modifier.height(16.dp))
            Text(text = message, style = MaterialTheme.typography.bodyMedium, color = TextPrimary, textAlign = TextAlign.Center)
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
        GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.listenbrainz_account_found, discovery.username),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.listenbrainz_total_listens, discovery.totalListens),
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
            GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = stringResource(R.string.listenbrainz_large_history_tip),
                        style = MaterialTheme.typography.bodySmall,
                        color = TempoWarning,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    TextButton(onClick = onUseExportFile) {
                        Text(stringResource(R.string.listenbrainz_switch_to_file), color = TempoPrimary)
                    }
                }
            }
        }

        if (discovery.totalListens == 0L) {
            GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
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
            GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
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
                    Button(
                        onClick = { onSelectTier(ListenBrainzImportService.Companion.Tiers.STANDARD) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = ListenBrainzAccent, contentColor = Color.White),
                    ) {
                        Text(stringResource(R.string.listenbrainz_start_import))
                    }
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
                GlassCard(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clickable { onSelectTier(tier) },
                    contentPadding = PaddingValues(16.dp),
                    variant = if (isRecommended) GlassCardVariant.HighProminence else GlassCardVariant.LowProminence,
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${tier.name} (${tier.recentMonths} mo + top ${tier.topTracksCount})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                            )
                            if (isRecommended) {
                                Text(
                                    text = stringResource(R.string.lastfm_recommended),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ListenBrainzAccent,
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(4.dp))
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
private fun ImportProgressCard(
    progress: ListenBrainzImportService.ImportProgress,
    onCancel: () -> Unit,
) {
    GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(20.dp)) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when (progress) {
                is ListenBrainzImportService.ImportProgress.Importing -> {
                    Text(
                        text = progress.phase,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    val ratio =
                        if (progress.total > 0L) {
                            (progress.current.toFloat() / progress.total.toFloat()).coerceIn(0f, 1f)
                        } else {
                            0f
                        }
                    LinearProgressIndicator(
                        progress = { ratio },
                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                        color = ListenBrainzAccent,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "${progress.current} / ${progress.total}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        StatBadge(label = "Active", value = progress.eventsCreated.toString())
                        StatBadge(label = "New Tracks", value = progress.tracksCreated.toString())
                        StatBadge(label = "Archived", value = progress.archived.toString())
                    }
                }

                is ListenBrainzImportService.ImportProgress.RateLimited -> {
                    CircularProgressIndicator(color = TempoWarning)
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.listenbrainz_rate_limited, progress.retryAfterMs / 1000L),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TempoWarning,
                        textAlign = TextAlign.Center,
                    )
                }

                else -> {
                    val label =
                        when (progress) {
                            is ListenBrainzImportService.ImportProgress.ScanningFile -> progress.message
                            is ListenBrainzImportService.ImportProgress.Discovering -> progress.message
                            else -> stringResource(R.string.listenbrainz_preparing)
                        }
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                        color = ListenBrainzAccent,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(text = label, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                }
            }

            Spacer(modifier = Modifier.height(18.dp))
            OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.lastfm_cancel_import))
            }
        }
    }
}

@Composable
private fun StatBadge(
    label: String,
    value: String,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text = value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = TextPrimary)
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
    }
}

@Composable
private fun ImportCompletionCard(
    result: ListenBrainzImportService.ImportResult,
    onDone: () -> Unit,
) {
    GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(22.dp)) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.Default.CheckCircle,
                contentDescription = null,
                tint = TempoSuccess,
                modifier = Modifier.size(48.dp),
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text =
                    if (result.alreadyImported) {
                        stringResource(R.string.listenbrainz_already_imported_title)
                    } else {
                        stringResource(R.string.lastfm_import_complete)
                    },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                StatBadge(label = "Active", value = result.eventsImported.toString())
                StatBadge(label = "Archived", value = result.listensArchived.toString())
                StatBadge(label = "Duplicates", value = result.duplicatesSkipped.toString())
            }
            if (result.skippedPages > 0) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.listenbrainz_skipped_pages_warning, result.skippedPages),
                    style = MaterialTheme.typography.bodySmall,
                    color = TempoWarning,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(modifier = Modifier.height(18.dp))
            Button(
                onClick = onDone,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = ListenBrainzAccent, contentColor = Color.White),
            ) {
                Text(stringResource(R.string.lastfm_done))
            }
        }
    }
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
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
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
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Check, contentDescription = null, tint = TempoSuccess, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.settings_status_connected),
                            style = MaterialTheme.typography.labelMedium,
                            color = TempoSuccess,
                        )
                    }
                }

                if (uiState.hasTokenSaved) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Lock, contentDescription = null, tint = TempoSuccess, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.listenbrainz_token_stored),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                            )
                        }
                        TextButton(onClick = onClearToken) {
                            Text(stringResource(R.string.listenbrainz_remove_token), color = TempoWarning)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                Button(
                    onClick = onSyncNow,
                    enabled = !uiState.isSyncing,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = ListenBrainzAccent, contentColor = Color.White),
                ) {
                    if (uiState.isSyncing) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.listenbrainz_sync_now))
                    }
                }
            }
        }

        GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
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
                        )
                    }
                }
            }
        }

        GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(18.dp)) {
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onReimportApi, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.listenbrainz_reimport_api))
                }
                OutlinedButton(onClick = onImportExportFile, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.listenbrainz_import_export_file))
                }
                TextButton(onClick = onDisconnect, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.listenbrainz_disconnect_confirm), color = TempoError)
                }
            }
        }
    }
}
