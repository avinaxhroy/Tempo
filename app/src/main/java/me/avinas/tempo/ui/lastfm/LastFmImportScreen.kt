package me.avinas.tempo.ui.lastfm

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import me.avinas.tempo.R
import me.avinas.tempo.data.lastfm.LastFmImportService
import me.avinas.tempo.ui.components.DeepOceanBackground
import me.avinas.tempo.ui.theme.*
import java.text.NumberFormat
import java.util.Locale

/**
 * Helper data class for destructuring in ImportProgressContent
 */
private data class Tuple6<A, B, C, D, E, F>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D,
    val fifth: E,
    val sixth: F,
)

/**
 * Screen for Last.fm import flow.
 * Handles: username input → discovery → tier selection → import progress → completion
 */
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LastFmImportScreen(
    onNavigateBack: () -> Unit,
    viewModel: LastFmViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsState()
    val importProgress by viewModel.importProgress.collectAsState()

    val exportFilePicker =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri != null) {
                viewModel.selectExportFile(uri)
            }
        }

    DeepOceanBackground {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.settings_import_lastfm),
                                color = TextPrimary,
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onNavigateBack) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.settings_back),
                                tint = TextPrimary,
                            )
                        }
                    },
                    colors =
                        TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent,
                        ),
                )
            },
            containerColor = Color.Transparent,
        ) { paddingValues ->
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(paddingValues),
            ) {
                when {
                    // Show import completion
                    uiState.importResult != null -> {
                        ImportCompletionContent(
                            result = uiState.importResult!!,
                            onDone = {
                                viewModel.reset()
                                onNavigateBack()
                            },
                        )
                    }

                    // Show import progress
                    uiState.isImporting -> {
                        ImportProgressContent(
                            progress = importProgress,
                            onCancel = viewModel::cancelImport,
                        )
                    }

                    // Show tier selection for staged offline export file
                    uiState.stagedFile != null -> {
                        FileTierSelectionContent(
                            stagedFile = uiState.stagedFile!!,
                            onSelectTier = viewModel::startFileImport,
                            onBack = viewModel::clearSelectedFile,
                        )
                    }

                    // Show tier selection
                    uiState.showTierSelection && uiState.discoveryResult != null -> {
                        TierSelectionContent(
                            discovery = uiState.discoveryResult!!,
                            onSelectTier = viewModel::startImportDirect,
                            onBack = viewModel::reset,
                        )
                    }

                    // Show loading while discovering or staging file
                    uiState.isLoading || uiState.isStagingFile -> {
                        LoadingContent(
                            message =
                                if (uiState.isStagingFile) {
                                    "Preparing export file..."
                                } else {
                                    "Discovering your Last.fm account..."
                                },
                        )
                    }

                    // Already connected — show management screen with Sync Now
                    uiState.isConnected && uiState.username != null -> {
                        ConnectedContent(
                            username = uiState.username!!,
                            syncFrequency = uiState.syncFrequency,
                            isSyncing = uiState.isSyncing,
                            lastSyncResult = uiState.lastSyncResult,
                            resumableImport = uiState.resumableImport,
                            error = uiState.error,
                            onSyncNow = viewModel::syncNow,
                            onResumeImport = viewModel::resumeInterruptedImport,
                            onImportExportFile = { exportFilePicker.launch(LASTFM_EXPORT_MIME_TYPES) },
                            onSetFrequency = viewModel::setSyncFrequency,
                            onDisconnect = viewModel::disconnect,
                            onClearError = viewModel::clearError,
                        )
                    }

                    // Show username input
                    else -> {
                        UsernameInputContent(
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
        }
    }
}

@Composable
private fun UsernameInputContent(
    error: String?,
    resumableImport: me.avinas.tempo.data.local.entities.LastFmImportMetadata?,
    onSubmit: (String) -> Unit,
    onResumeImport: () -> Unit,
    onImportExportFile: () -> Unit,
    onClearError: () -> Unit,
) {
    var username by remember { mutableStateOf("") }
    val focusManager = LocalFocusManager.current

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        // Last.fm Logo/Title
        Icon(
            painter =
                androidx.compose.ui.res
                    .painterResource(id = me.avinas.tempo.R.drawable.ic_lastfm),
            contentDescription = null,
            tint = LastFmRed,
            modifier = Modifier.size(64.dp),
        )

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = "Connect Last.fm",
            style = MaterialTheme.typography.headlineMedium,
            color = TextPrimary,
            fontWeight = FontWeight.Bold,
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = "Import your scrobble history to unlock powerful listening insights",
            style = MaterialTheme.typography.bodyLarge,
            color = TextSecondary,
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(32.dp))

        // Username input
        OutlinedTextField(
            value = username,
            onValueChange = {
                username = it
                if (error != null) onClearError()
            },
            label = { Text("Last.fm Username") },
            placeholder = { Text("Enter your username") },
            singleLine = true,
            isError = error != null,
            supportingText =
                if (error != null) {
                    { Text(error, color = MaterialTheme.colorScheme.error) }
                } else {
                    null
                },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions =
                KeyboardActions(
                    onDone = {
                        focusManager.clearFocus()
                        if (username.isNotBlank()) {
                            onSubmit(username.trim())
                        }
                    },
                ),
            colors =
                OutlinedTextFieldDefaults.colors(
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    focusedBorderColor = LastFmRed,
                    unfocusedBorderColor = GlassBorderMedium,
                    focusedLabelColor = LastFmRed,
                    unfocusedLabelColor = TextSecondary,
                    cursorColor = LastFmRed,
                ),
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(modifier = Modifier.height(24.dp))

        // Connect button
        Button(
            onClick = {
                focusManager.clearFocus()
                if (username.isNotBlank()) {
                    onSubmit(username.trim())
                }
            },
            enabled = username.isNotBlank(),
            colors =
                ButtonDefaults.buttonColors(
                    containerColor = LastFmRed,
                    disabledContainerColor = LastFmRed.copy(alpha = 0.5f),
                ),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(56.dp),
            shape = RoundedCornerShape(12.dp),
        ) {
            Text(
                text = "Connect",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        if (resumableImport != null) {
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                isHighlighted = true,
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "Interrupted import for ${resumableImport.lastfmUsername} (${resumableImport.progressPercentage}%)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = onResumeImport,
                        colors = ButtonDefaults.buttonColors(containerColor = LastFmRed),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("Resume Import", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }

        // Offline export option for massive multi-year histories
        OutlinedButton(
            onClick = onImportExportFile,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            shape = RoundedCornerShape(12.dp),
        ) {
            Icon(
                imageVector = Icons.Default.FileOpen,
                contentDescription = null,
                tint = TextPrimary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Import CSV / JSON Export File",
                color = TextPrimary,
                fontWeight = FontWeight.Medium,
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Info text
        Text(
            text = "For 10+ year histories (100K+ scrobbles), importing a CSV/JSON export file is instant with no API rate limits. Your data stays on your device.",
            style = MaterialTheme.typography.bodySmall,
            color = TextTertiary,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun LoadingContent(
    message: String = "Discovering your Last.fm account...",
) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CircularProgressIndicator(
                color = LastFmRed,
                modifier = Modifier.size(48.dp),
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = message,
                color = TextSecondary,
            )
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

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = stagedFile.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Offline Last.fm export ($sizeMb) — zero API rate limits",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
            }
        }

        item {
            Text(
                text = "Choose Import Level",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                fontWeight = FontWeight.SemiBold,
            )
        }

        item {
            TierCard(
                tier = LastFmImportService.Companion.Tiers.QUICK,
                isRecommended = false,
                totalScrobbles = 0L,
                onClick = { onSelectTier(LastFmImportService.Companion.Tiers.QUICK) },
            )
        }

        item {
            TierCard(
                tier = LastFmImportService.Companion.Tiers.STANDARD,
                isRecommended = true,
                totalScrobbles = 0L,
                onClick = { onSelectTier(LastFmImportService.Companion.Tiers.STANDARD) },
            )
        }

        item {
            TierCard(
                tier = LastFmImportService.Companion.Tiers.DEEP,
                isRecommended = false,
                totalScrobbles = 0L,
                onClick = { onSelectTier(LastFmImportService.Companion.Tiers.DEEP) },
            )
        }

        item {
            TextButton(
                onClick = onBack,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(text = "Choose a different file", color = TextSecondary)
            }
        }
    }
}

@Composable
private fun TierSelectionContent(
    discovery: LastFmImportService.DiscoveryResult,
    onSelectTier: (LastFmImportService.TierConfig) -> Unit,
    onBack: () -> Unit,
) {
    val numberFormat = remember { NumberFormat.getNumberInstance(Locale.getDefault()) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Header with account info
        item {
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                ) {
                    Text(
                        text = "Welcome, ${discovery.username}!",
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        StatItem(
                            label = "Total Scrobbles",
                            value = numberFormat.format(discovery.totalScrobbles),
                        )
                        StatItem(
                            label = "Top Tracks",
                            value = numberFormat.format(discovery.topTracksCount),
                        )
                    }

                    // Recommend Standard for most users - it captures listening identity
                    // Quick is for testing, Deep for power users who want more history
                    val recommendedTier = "Standard"
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Default.Info,
                            contentDescription = null,
                            tint = LastFmRed,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Recommended: $recommendedTier",
                            style = MaterialTheme.typography.bodyMedium,
                            color = LastFmRed,
                        )
                    }
                }
            }
        }

        // Tier selection title
        item {
            Text(
                text = "Choose Import Level",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        // Tier cards - Quick, Standard (recommended), Deep
        item {
            TierCard(
                tier = LastFmImportService.Companion.Tiers.QUICK,
                isRecommended = false,
                totalScrobbles = discovery.totalScrobbles,
                onClick = { onSelectTier(LastFmImportService.Companion.Tiers.QUICK) },
            )
        }

        item {
            TierCard(
                tier = LastFmImportService.Companion.Tiers.STANDARD,
                isRecommended = true, // Standard is recommended for most users
                totalScrobbles = discovery.totalScrobbles,
                onClick = { onSelectTier(LastFmImportService.Companion.Tiers.STANDARD) },
            )
        }

        item {
            TierCard(
                tier = LastFmImportService.Companion.Tiers.DEEP,
                isRecommended = false,
                totalScrobbles = discovery.totalScrobbles,
                onClick = { onSelectTier(LastFmImportService.Companion.Tiers.DEEP) },
            )
        }

        // User-friendly explanation
        item {
            Text(
                text = "💡 All your history is saved! This just affects how fast your charts load.",
                style = MaterialTheme.typography.bodySmall,
                color = TextTertiary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }

        // Back button
        item {
            TextButton(
                onClick = onBack,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Use a different account",
                    color = TextSecondary,
                )
            }
        }
    }
}

@Composable
private fun TierCard(
    tier: LastFmImportService.TierConfig,
    isRecommended: Boolean,
    totalScrobbles: Long,
    onClick: () -> Unit,
) {
    val numberFormat = remember { NumberFormat.getNumberInstance(Locale.getDefault()) }
    val description =
        when (tier.name) {
            "QUICK" -> {
                "Last ${tier.recentMonths} months + loved tracks. Fast and lightweight. Perfect for getting started."
            }

            "STANDARD" -> {
                "Last ${tier.recentMonths} months + top ${numberFormat.format(
                    tier.topTracksCount,
                )} tracks + loved. Captures your listening identity. ~${tier.estimatedCoverage}% coverage."
            }

            "DEEP" -> {
                "Last ${tier.recentMonths} months + top ${numberFormat.format(
                    tier.topTracksCount,
                )} tracks + loved. For deep historical analysis. ~${tier.estimatedCoverage}% coverage."
            }

            else -> {
                "Import tier"
            }
        }

    val icon =
        when (tier.name) {
            "QUICK" -> "⚡"
            "STANDARD" -> "⭐"
            "DEEP" -> "📊"
            else -> "📁"
        }

    GlassCard(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick),
        isHighlighted = isRecommended,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(text = icon, style = MaterialTheme.typography.titleLarge)
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = tier.name.lowercase().replaceFirstChar { it.uppercase() },
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                if (isRecommended) {
                    Box(
                        modifier =
                            Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(LastFmRed.copy(alpha = 0.3f))
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = "Recommended",
                            style = MaterialTheme.typography.labelSmall,
                            color = LastFmRed,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
            )
        }
    }
}

@Composable
private fun ImportProgressContent(
    progress: LastFmImportService.ImportProgress,
    onCancel: () -> Unit,
) {
    val numberFormat = remember { NumberFormat.getNumberInstance(Locale.getDefault()) }

    // Extract values from the progress state
    val (progressPercent, phase, message, eventsCreated, archived, total) =
        when (progress) {
            is LastFmImportService.ImportProgress.Importing -> {
                val percent =
                    if (progress.total > 0) {
                        ((progress.current * 100) / progress.total).toInt().coerceIn(0, 100)
                    } else {
                        0
                    }
                val msg = "Processing ${numberFormat.format(progress.current)} of ${numberFormat.format(progress.total)}"
                Tuple6(percent, progress.phase, msg, progress.eventsCreated, progress.archived, progress.total)
            }

            is LastFmImportService.ImportProgress.Discovering -> {
                Tuple6(0, "Discovering", progress.message, 0L, 0L, 0L)
            }

            is LastFmImportService.ImportProgress.ScanningFile -> {
                Tuple6(0, "Scanning Export", progress.message, 0L, 0L, 0L)
            }

            is LastFmImportService.ImportProgress.Processing -> {
                Tuple6(50, "Processing", progress.message, 0L, 0L, 0L)
            }

            is LastFmImportService.ImportProgress.RateLimited -> {
                val seconds = (progress.retryAfterMs / 1000L).coerceAtLeast(1L)
                Tuple6(0, "Paused for Last.fm Rate Limit", "Resuming automatically in ${seconds}s...", 0L, 0L, 0L)
            }

            else -> {
                Tuple6(0, "Preparing", "Starting import...", 0L, 0L, 0L)
            }
        }

    val animatedProgress by animateFloatAsState(
        targetValue = (progressPercent.toFloat() / 100f).coerceIn(0f, 1f),
        label = "progress",
    )

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        // Progress indicator
        Box(
            modifier = Modifier.size(120.dp),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(
                progress = { animatedProgress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxSize(),
                color = LastFmRed,
                trackColor = GlassBorderMedium,
                strokeWidth = 8.dp,
            )

            Text(
                text = "$progressPercent%",
                style = MaterialTheme.typography.headlineMedium,
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
            )
        }

        Spacer(modifier = Modifier.height(32.dp))

        Text(
            text = phase,
            style = MaterialTheme.typography.titleMedium,
            color = TextPrimary,
            fontWeight = FontWeight.SemiBold,
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(24.dp))

        // Stats during import
        GlassCard(
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                StatItem(
                    label = "Events",
                    value = numberFormat.format(eventsCreated),
                )
                StatItem(
                    label = "Archived",
                    value = numberFormat.format(archived),
                )
                StatItem(
                    label = "Total",
                    value = numberFormat.format(total),
                )
            }
        }

        Spacer(modifier = Modifier.height(32.dp))

        // Cancel button
        TextButton(onClick = onCancel) {
            Icon(
                Icons.Default.Close,
                contentDescription = null,
                tint = TextSecondary,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Cancel Import",
                color = TextSecondary,
            )
        }
    }
}

@Composable
private fun ImportCompletionContent(
    result: LastFmImportService.ImportResult,
    onDone: () -> Unit,
) {
    val numberFormat = remember { NumberFormat.getNumberInstance(Locale.getDefault()) }

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        // Status icon
        val badgeColor = if (result.success) TempoSuccess else TempoError
        Box(
            modifier =
                Modifier
                    .size(80.dp)
                    .clip(RoundedCornerShape(40.dp))
                    .background(badgeColor.copy(alpha = 0.2f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (result.success) Icons.Default.Check else Icons.Default.Close,
                contentDescription = null,
                tint = badgeColor,
                modifier = Modifier.size(40.dp),
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        Text(
            text = if (result.success) "Import Complete!" else "Import Incomplete",
            style = MaterialTheme.typography.headlineMedium,
            color = TextPrimary,
            fontWeight = FontWeight.Bold,
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text =
                when {
                    !result.success -> result.errorMessage ?: "The import stopped before finishing"
                    result.alreadyImported -> "Everything Last.fm returned was already in your library"
                    else -> "Your Last.fm history is now connected"
                },
            style = MaterialTheme.typography.bodyLarge,
            color = TextSecondary,
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(32.dp))

        // Results summary
        GlassCard(
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
            ) {
                if (result.skippedPages > 0) {
                    // The import reported success but left holes; say so instead of letting the
                    // user believe their history is complete.
                    Text(
                        text =
                            "${result.skippedPages} page(s) of history could not be fetched " +
                                "and were skipped. Re-run the import to fill the gaps.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                }

                if (result.alreadyImported) {
                    // A zeroed "Active Events" row on its own is what users reported as
                    // "it says 0 active listens" - say why the number is zero.
                    Text(
                        text =
                            "No new scrobbles were added: every play Last.fm returned is already in " +
                                "your library, so nothing was double-counted.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                }

                ResultRow(
                    label = "Active Events",
                    value = numberFormat.format(result.activeSetCount),
                    description = "Recent scrobbles for quick access",
                )

                Spacer(modifier = Modifier.height(12.dp))

                ResultRow(
                    label = "Archived",
                    value = numberFormat.format(result.archivedCount),
                    description = "Historical data stored efficiently",
                )

                Spacer(modifier = Modifier.height(12.dp))

                ResultRow(
                    label = "Duplicates Skipped",
                    value = numberFormat.format(result.duplicatesSkipped),
                    description = "Already in your library",
                )

                Spacer(modifier = Modifier.height(12.dp))

                ResultRow(
                    label = "Duration",
                    value = "${result.durationSeconds}s",
                    description = "Time to import",
                )
            }
        }

        Spacer(modifier = Modifier.height(32.dp))

        // Done button
        Button(
            onClick = onDone,
            colors =
                ButtonDefaults.buttonColors(
                    containerColor = LastFmRed,
                ),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(56.dp),
            shape = RoundedCornerShape(12.dp),
        ) {
            Text(
                text = "Done",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun ConnectedContent(
    username: String,
    syncFrequency: String,
    isSyncing: Boolean,
    lastSyncResult: String?,
    resumableImport: me.avinas.tempo.data.local.entities.LastFmImportMetadata?,
    error: String?,
    onSyncNow: () -> Unit,
    onResumeImport: () -> Unit,
    onImportExportFile: () -> Unit,
    onSetFrequency: (String) -> Unit,
    onDisconnect: () -> Unit,
    onClearError: () -> Unit,
) {
    LazyColumn(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(vertical = 24.dp),
    ) {
        item {
            // Header
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(72.dp)
                            .clip(RoundedCornerShape(36.dp))
                            .background(LastFmRed.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter =
                            androidx.compose.ui.res
                                .painterResource(id = me.avinas.tempo.R.drawable.ic_lastfm),
                        contentDescription = null,
                        tint = LastFmRed,
                        modifier = Modifier.size(40.dp),
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "Connected as",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextTertiary,
                )
                Text(
                    text = username,
                    style = MaterialTheme.typography.headlineSmall,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        // Error banner
        if (error != null) {
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Default.Info,
                            contentDescription = null,
                            tint = TempoError,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = TempoError,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = onClearError, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = TextTertiary)
                        }
                    }
                }
            }
        }

        if (resumableImport != null) {
            item {
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    isHighlighted = true,
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "Interrupted Import (${resumableImport.progressPercentage}%)",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Resume from where your previous multi-year import left off.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextTertiary,
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(
                            onClick = onResumeImport,
                            colors = ButtonDefaults.buttonColors(containerColor = LastFmRed),
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text("Resume Import", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        item {
            // Sync card
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Sync History",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Sync pulls your latest scrobbles since the last import. It does not run in real time — use the button below to fetch recent plays immediately.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextTertiary,
                    )
                    if (lastSyncResult != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = lastSyncResult,
                            style = MaterialTheme.typography.bodySmall,
                            color = TempoSuccess,
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = onSyncNow,
                        enabled = !isSyncing,
                        colors =
                            ButtonDefaults.buttonColors(
                                containerColor = LastFmRed,
                                disabledContainerColor = LastFmRed.copy(alpha = 0.4f),
                            ),
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        if (isSyncing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = TextPrimary,
                                strokeWidth = 2.dp,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Syncing…", fontWeight = FontWeight.SemiBold)
                        } else {
                            Text("Sync Now", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        item {
            // Auto-sync frequency card
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Automatic Sync",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Automatically check for new scrobbles in the background.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextTertiary,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    listOf("NONE" to "Off", "DAILY" to "Daily", "WEEKLY" to "Weekly").forEach { (value, label) ->
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onSetFrequency(value) }
                                    .background(
                                        if (syncFrequency == value) {
                                            LastFmRed.copy(alpha = 0.2f)
                                        } else {
                                            Color.Transparent
                                        },
                                    ).padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimary,
                            )
                            if (syncFrequency == value) {
                                Icon(
                                    Icons.Default.Check,
                                    contentDescription = null,
                                    tint = LastFmRed,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            // Offline CSV / JSON file import card for huge histories
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Import Export File",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Have 10+ years of scrobbles? Import a Last.fm CSV or JSON export offline with zero rate limits.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextTertiary,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = onImportExportFile,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(46.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.FileOpen,
                            contentDescription = null,
                            tint = TextPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Select CSV / JSON / ZIP", color = TextPrimary)
                    }
                }
            }
        }

        item {
            // Disconnect
            TextButton(
                onClick = onDisconnect,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Disconnect Last.fm",
                    color = TextQuaternary,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun StatItem(
    label: String,
    value: String,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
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
private fun ResultRow(
    label: String,
    value: String,
    description: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = TextPrimary,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = TextTertiary,
            )
        }
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            color = TempoPop,
            fontWeight = FontWeight.Bold,
        )
    }
}

/**
 * Glass card component matching the app's design.
 */
@Composable
private fun GlassCard(
    modifier: Modifier = Modifier,
    isHighlighted: Boolean = false,
    content: @Composable () -> Unit,
) {
    val backgroundColor =
        if (isHighlighted) {
            TempoPop.copy(alpha = 0.15f)
        } else {
            GlassFrostSoft
        }

    val borderColor =
        if (isHighlighted) {
            TempoPop.copy(alpha = 0.5f)
        } else {
            GlassBorderMedium
        }

    Card(
        modifier = modifier,
        colors =
            CardDefaults.cardColors(
                containerColor = backgroundColor,
            ),
        shape = RoundedCornerShape(16.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, borderColor),
    ) {
        content()
    }
}
