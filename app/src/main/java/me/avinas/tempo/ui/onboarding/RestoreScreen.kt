package me.avinas.tempo.ui.onboarding

import android.app.Activity
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import me.avinas.tempo.R
import me.avinas.tempo.data.applemusic.AppleMusicImportService
import me.avinas.tempo.data.drive.DriveBackupInfo
import me.avinas.tempo.data.importexport.ImportConflictStrategy
import me.avinas.tempo.data.importexport.ImportExportResult
import me.avinas.tempo.data.lastfm.LastFmImportService
import me.avinas.tempo.data.spotify.SpotifyJsonImportService
import me.avinas.tempo.data.youtube.YouTubeMusicImportService
import me.avinas.tempo.ui.applemusic.APPLE_MUSIC_IMPORT_MIME_TYPES
import me.avinas.tempo.ui.applemusic.AppleMusicGuideDialog
import me.avinas.tempo.ui.applemusic.AppleMusicImportUiState
import me.avinas.tempo.ui.applemusic.AppleMusicImportViewModel
import me.avinas.tempo.ui.applemusic.localizedAppleMusicErrorMessage
import me.avinas.tempo.ui.components.DeepOceanBackground
import me.avinas.tempo.ui.components.TempoDialogBody
import me.avinas.tempo.ui.components.TempoDialogIcon
import me.avinas.tempo.ui.components.TempoDialogPrimaryButton
import me.avinas.tempo.ui.components.TempoDialogSecondaryButton
import me.avinas.tempo.ui.components.TempoDialogSurface
import me.avinas.tempo.ui.components.TempoDialogTitle
import me.avinas.tempo.ui.components.TempoSnackbar
import me.avinas.tempo.ui.lastfm.LastFmUiState
import me.avinas.tempo.ui.lastfm.LastFmViewModel
import me.avinas.tempo.ui.onboarding.restore.ExpandableRestoreCard
import me.avinas.tempo.ui.onboarding.restore.RestoreActionButton
import me.avinas.tempo.ui.onboarding.restore.RestoreCompletedPanel
import me.avinas.tempo.ui.onboarding.restore.RestoreErrorPanel
import me.avinas.tempo.ui.onboarding.restore.RestoreGroupCard
import me.avinas.tempo.ui.onboarding.restore.RestoreGuideRow
import me.avinas.tempo.ui.onboarding.restore.RestoreHeader
import me.avinas.tempo.ui.onboarding.restore.RestoreInsetDivider
import me.avinas.tempo.ui.onboarding.restore.RestoreProgressPanel
import me.avinas.tempo.ui.onboarding.restore.RestoreSectionTitle
import me.avinas.tempo.ui.onboarding.restore.RestoreTopBar
import me.avinas.tempo.ui.settings.BackupRestoreViewModel
import me.avinas.tempo.ui.settings.DriveOperationState
import me.avinas.tempo.ui.spotify.SpotifyJsonImportUiState
import me.avinas.tempo.ui.spotify.SpotifyJsonImportViewModel
import me.avinas.tempo.ui.theme.GlassBorderMedium
import me.avinas.tempo.ui.theme.GlassBorderSoft
import me.avinas.tempo.ui.theme.GlassFrostSoft
import me.avinas.tempo.ui.theme.LastFmRed
import me.avinas.tempo.ui.theme.SpotifyGreen
import me.avinas.tempo.ui.theme.TempoPrimary
import me.avinas.tempo.ui.theme.TempoSuccess
import me.avinas.tempo.ui.theme.TextOnAccent
import me.avinas.tempo.ui.theme.TextPrimary
import me.avinas.tempo.ui.theme.TextSecondary
import me.avinas.tempo.ui.theme.TextTertiary
import me.avinas.tempo.ui.theme.rememberReducedMotion
import me.avinas.tempo.ui.utils.adaptiveSizeByCategory
import me.avinas.tempo.ui.youtube.TakeoutGuideDialog
import me.avinas.tempo.ui.youtube.YouTubeMusicImportUiState
import me.avinas.tempo.ui.youtube.YouTubeMusicImportViewModel
import me.avinas.tempo.utils.FormatUtils.formatBytes
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val GoogleDriveBlue = Color(0xFF4285F4)
private val YouTubeMusicRed = Color(0xFFE53935)
private val AppleMusicPink = Color(0xFFFA2D48)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RestoreScreen(
    onFinish: () -> Unit,
    onBack: () -> Unit,
    viewModel: BackupRestoreViewModel = hiltViewModel(),
    lastFmViewModel: LastFmViewModel = hiltViewModel(),
    spotifyJsonImportViewModel: SpotifyJsonImportViewModel = hiltViewModel(),
    youTubeMusicImportViewModel: YouTubeMusicImportViewModel = hiltViewModel(),
    appleMusicImportViewModel: AppleMusicImportViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val activity = context as? Activity

    // Track if we've shown the activity error to avoid spamming
    var activityErrorShown by remember { mutableStateOf(false) }

    // Guard against onFinish being called multiple times from different LaunchedEffect blocks.
    // Multiple paths (import success, Spotify success, Last.fm success, Start Tracking button) can
    // call onFinish concurrently; calling it more than once causes NavController to try to
    // transition a back-stack entry that no longer exists → IllegalStateException.
    var hasFinished by remember { mutableStateOf(false) }
    val safeOnFinish: () -> Unit = {
        if (!hasFinished) {
            hasFinished = true
            onFinish()
        }
    }

    // Single-expanded accordion — only one restore option open at a time.
    var expandedId by remember { mutableStateOf<String?>(null) }

    // Handle system back press - block during active operations
    val driveOperation by viewModel.driveOperation.collectAsState()
    val importExportProgress by viewModel.importExportProgress.collectAsState()

    // Last.fm State
    val lastFmUiState by lastFmViewModel.uiState.collectAsState()
    val lastFmImportProgress by lastFmViewModel.importProgress.collectAsState()

    // Spotify JSON Import State
    val spotifyJsonImportUiState by spotifyJsonImportViewModel.uiState.collectAsState()
    val spotifyJsonImportState by spotifyJsonImportViewModel.importState.collectAsState()

    // YouTube Music Import State
    val youTubeMusicImportUiState by youTubeMusicImportViewModel.uiState.collectAsState()
    val youTubeMusicImportState by youTubeMusicImportViewModel.importState.collectAsState()

    // Apple Music Import State
    val appleMusicImportUiState by appleMusicImportViewModel.uiState.collectAsState()
    val appleMusicImportState by appleMusicImportViewModel.importState.collectAsState()

    val isOperationActive =
        driveOperation is DriveOperationState.Downloading ||
            driveOperation is DriveOperationState.Restoring ||
            driveOperation is DriveOperationState.Uploading ||
            importExportProgress != null ||
            lastFmUiState.isImporting ||
            lastFmUiState.isLoading ||
            spotifyJsonImportUiState is SpotifyJsonImportUiState.Importing ||
            youTubeMusicImportUiState is YouTubeMusicImportUiState.Importing ||
            appleMusicImportUiState is AppleMusicImportUiState.Importing

    BackHandler(enabled = !isOperationActive, onBack = onBack)

    val isSignedIn by viewModel.isSignedIn.collectAsState()
    val driveBackups by viewModel.driveBackups.collectAsState()
    val importExportResult by viewModel.importExportResult.collectAsState()

    // Dialog States
    val conflictDialogUri by viewModel.showConflictDialog.collectAsState()
    val driveRestoreDialog by viewModel.showDriveRestoreDialog.collectAsState()

    // Error Handling State
    val snackbarHostState = remember { SnackbarHostState() }

    // Handle Sign-In/Restore/Consent callbacks
    val signInRequested by viewModel.signInRequested.collectAsState()
    val consentRequested by viewModel.consentRequested.collectAsState()

    // Consent Flow Launcher
    val consentLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.StartIntentSenderForResult(),
        ) { result ->
            viewModel.onConsentComplete(result.resultCode == Activity.RESULT_OK)
        }

    LaunchedEffect(signInRequested) {
        if (signInRequested) {
            if (activity != null) {
                viewModel.onSignInReady(activity)
            } else {
                viewModel.cancelSignIn()
                if (!activityErrorShown) {
                    snackbarHostState.showSnackbar("Cannot sign in: Activity not available")
                    activityErrorShown = true
                }
            }
        }
    }

    // Handle Drive Consent Flow
    LaunchedEffect(consentRequested) {
        if (consentRequested) {
            val pendingIntent = viewModel.getDriveConsentPendingIntent()
            if (pendingIntent != null) {
                try {
                    val intentSenderRequest = IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                    consentLauncher.launch(intentSenderRequest)
                } catch (e: Exception) {
                    snackbarHostState.showSnackbar("Failed to open consent screen: ${e.message}")
                    viewModel.onConsentComplete(false)
                }
            } else {
                // No pending intent means consent isn't actually needed
                viewModel.onConsentComplete(true)
            }
        }
    }

    // Success Handling - Finish onboarding on successful restore
    LaunchedEffect(importExportResult) {
        when (val result = importExportResult) {
            is ImportExportResult.Success -> {
                safeOnFinish()
                viewModel.clearImportExportResult()
            }

            is ImportExportResult.Error -> {
                snackbarHostState.showSnackbar("Restore failed: ${result.message}")
                viewModel.clearImportExportResult()
            }

            else -> {}
        }
    }

    LaunchedEffect(driveOperation) {
        when (val op = driveOperation) {
            is DriveOperationState.Success -> {
                viewModel.clearDriveOperation()
            }

            is DriveOperationState.Error -> {
                snackbarHostState.showSnackbar("Drive error: ${op.message}")
                viewModel.clearDriveOperation()
            }

            else -> {}
        }
    }

    // Local Backup Picker
    val importLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument(),
        ) { uri: Uri? ->
            uri?.let { viewModel.startImport(it) }
        }

    RestoreScreenContent(
        expandedId = expandedId,
        onExpandedIdChange = { expandedId = it },
        isOperationActive = isOperationActive,
        onBack = onBack,
        onFinish = safeOnFinish,
        isSignedIn = isSignedIn,
        driveBackups = driveBackups,
        driveOperation = driveOperation,
        onRequestDriveSignIn = viewModel::requestSignIn,
        onSelectDriveBackup = viewModel::startDriveRestore,
        onSelectLocalBackup = {
            importLauncher.launch(arrayOf("application/zip", "application/octet-stream"))
        },
        lastFmUiState = lastFmUiState,
        lastFmImportProgress = lastFmImportProgress,
        onLastFmUsernameSubmit = lastFmViewModel::discoverUser,
        onLastFmSelectTier = lastFmViewModel::startImportDirect,
        onLastFmCancel = lastFmViewModel::reset,
        onLastFmCancelImport = lastFmViewModel::cancelImport,
        onLastFmClearError = lastFmViewModel::clearError,
        onLastFmFinish = {
            lastFmViewModel.reset()
            safeOnFinish()
        },
        spotifyJsonImportUiState = spotifyJsonImportUiState,
        spotifyJsonImportState = spotifyJsonImportState,
        onSpotifyImport = { uris -> spotifyJsonImportViewModel.importFiles(context, uris) },
        onSpotifyReset = spotifyJsonImportViewModel::resetState,
        onSpotifyFinish = {
            spotifyJsonImportViewModel.resetState()
            safeOnFinish()
        },
        youTubeMusicImportUiState = youTubeMusicImportUiState,
        youTubeMusicImportState = youTubeMusicImportState,
        onYouTubeImport = { uris -> youTubeMusicImportViewModel.importFiles(context, uris) },
        onYouTubeReset = youTubeMusicImportViewModel::resetState,
        onYouTubeFinish = {
            youTubeMusicImportViewModel.resetState()
            safeOnFinish()
        },
        appleMusicImportUiState = appleMusicImportUiState,
        appleMusicImportState = appleMusicImportState,
        onAppleMusicImport = { uri -> appleMusicImportViewModel.importFile(context, uri) },
        onAppleMusicCancel = appleMusicImportViewModel::cancelImport,
        onAppleMusicReset = appleMusicImportViewModel::resetState,
        onAppleMusicFinish = {
            appleMusicImportViewModel.resetState()
            safeOnFinish()
        },
        snackbarHostState = snackbarHostState,
    )

    // Progress Dialog — Local Backup
    importExportProgress?.let { progress ->
        Dialog(
            onDismissRequest = {},
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        ) {
            TempoDialogSurface {
                TempoDialogIcon(icon = Icons.Rounded.FolderOpen, tint = TempoPrimary)
                Spacer(modifier = Modifier.height(16.dp))
                TempoDialogTitle(
                    text = if (progress.phase.contains("Import", ignoreCase = true)) "Restoring..." else "Processing...",
                )
                Spacer(modifier = Modifier.height(8.dp))
                TempoDialogBody(text = progress.phase)
                Spacer(modifier = Modifier.height(20.dp))
                if (progress.isIndeterminate || progress.total <= 0) {
                    CircularProgressIndicator(
                        color = TempoPrimary,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(32.dp),
                    )
                } else {
                    LinearProgressIndicator(
                        progress = { (progress.current.toFloat() / progress.total.toFloat()).coerceIn(0f, 1f) },
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape),
                        color = TempoPrimary,
                        trackColor = GlassFrostSoft,
                    )
                }
            }
        }
    }

    // Progress Dialog — Google Drive
    if (driveOperation is DriveOperationState.Downloading || driveOperation is DriveOperationState.Restoring) {
        Dialog(
            onDismissRequest = {},
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        ) {
            TempoDialogSurface {
                TempoDialogIcon(icon = Icons.Rounded.CloudDownload, tint = TempoPrimary)
                Spacer(modifier = Modifier.height(16.dp))
                TempoDialogTitle(text = "Restoring from Cloud...")
                Spacer(modifier = Modifier.height(8.dp))
                val downloadingState = driveOperation as? DriveOperationState.Downloading
                if (downloadingState != null) {
                    val currentProgress = downloadingState.progress.coerceIn(0f, 1f)
                    TempoDialogBody(text = "Downloading your backup (${(currentProgress * 100).toInt()}%)")
                    Spacer(modifier = Modifier.height(20.dp))
                    LinearProgressIndicator(
                        progress = { currentProgress },
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape),
                        color = TempoPrimary,
                        trackColor = GlassFrostSoft,
                    )
                } else {
                    TempoDialogBody(text = "Applying your backup to Tempo...")
                    Spacer(modifier = Modifier.height(20.dp))
                    CircularProgressIndicator(
                        color = TempoPrimary,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(32.dp),
                    )
                }
            }
        }
    }

    // Local Conflict Resolution
    conflictDialogUri?.let { uri ->
        Dialog(onDismissRequest = { viewModel.cancelImport() }) {
            TempoDialogSurface {
                TempoDialogIcon(icon = Icons.Rounded.FolderOpen, tint = TempoPrimary)
                Spacer(modifier = Modifier.height(16.dp))
                TempoDialogTitle(text = "Restore Options")
                Spacer(modifier = Modifier.height(8.dp))
                TempoDialogBody(text = "How should we handle data conflicts?")
                Spacer(modifier = Modifier.height(22.dp))
                TempoDialogPrimaryButton(
                    text = "Replace Everything",
                    onClick = { viewModel.importData(uri, ImportConflictStrategy.REPLACE) },
                )
                Spacer(modifier = Modifier.height(10.dp))
                TempoDialogSecondaryButton(
                    text = "Skip Duplicates",
                    onClick = { viewModel.importData(uri, ImportConflictStrategy.SKIP) },
                )
                Spacer(modifier = Modifier.height(4.dp))
                TextButton(onClick = { viewModel.cancelImport() }) {
                    Text("Cancel", color = TextTertiary)
                }
            }
        }
    }

    // Drive Restore Confirmation
    driveRestoreDialog?.let { backup ->
        Dialog(onDismissRequest = { viewModel.cancelDriveRestore() }) {
            TempoDialogSurface {
                TempoDialogIcon(icon = Icons.Rounded.CloudDownload, tint = TempoPrimary)
                Spacer(modifier = Modifier.height(16.dp))
                TempoDialogTitle(text = "Restore this backup?")
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = GlassFrostSoft,
                    border = BorderStroke(1.dp, GlassBorderSoft),
                    tonalElevation = 0.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = SimpleDateFormat("MMM dd, yyyy", Locale.getDefault()).format(Date(backup.createdAt)),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary,
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = formatBytes(backup.sizeBytes) + (backup.deviceName?.let { " • $it" } ?: ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(22.dp))
                TempoDialogPrimaryButton(
                    text = "Restore",
                    onClick = { viewModel.restoreFromDrive(backup, ImportConflictStrategy.REPLACE) },
                )
                Spacer(modifier = Modifier.height(10.dp))
                TempoDialogSecondaryButton(
                    text = "Cancel",
                    onClick = { viewModel.cancelDriveRestore() },
                )
            }
        }
    }
}

@Composable
internal fun RestoreScreenContent(
    expandedId: String?,
    onExpandedIdChange: (String?) -> Unit,
    isOperationActive: Boolean,
    onBack: () -> Unit,
    onFinish: () -> Unit,
    isSignedIn: Boolean,
    driveBackups: List<DriveBackupInfo>,
    driveOperation: DriveOperationState,
    onRequestDriveSignIn: () -> Unit,
    onSelectDriveBackup: (DriveBackupInfo) -> Unit,
    onSelectLocalBackup: () -> Unit,
    lastFmUiState: LastFmUiState,
    lastFmImportProgress: LastFmImportService.ImportProgress,
    onLastFmUsernameSubmit: (String) -> Unit,
    onLastFmSelectTier: (LastFmImportService.TierConfig) -> Unit,
    onLastFmCancel: () -> Unit,
    onLastFmCancelImport: () -> Unit,
    onLastFmClearError: () -> Unit,
    onLastFmFinish: () -> Unit,
    spotifyJsonImportUiState: SpotifyJsonImportUiState,
    spotifyJsonImportState: SpotifyJsonImportService.ImportState,
    onSpotifyImport: (List<Uri>) -> Unit,
    onSpotifyReset: () -> Unit,
    onSpotifyFinish: () -> Unit,
    youTubeMusicImportUiState: YouTubeMusicImportUiState,
    youTubeMusicImportState: YouTubeMusicImportService.ImportState,
    onYouTubeImport: (List<Uri>) -> Unit,
    onYouTubeReset: () -> Unit,
    onYouTubeFinish: () -> Unit,
    appleMusicImportUiState: AppleMusicImportUiState,
    appleMusicImportState: AppleMusicImportService.ImportState,
    onAppleMusicImport: (Uri) -> Unit,
    onAppleMusicCancel: () -> Unit,
    onAppleMusicReset: () -> Unit,
    onAppleMusicFinish: () -> Unit,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    fun toggleExpanded(id: String) {
        onExpandedIdChange(if (expandedId == id) null else id)
    }

    val reducedMotion = rememberReducedMotion()
    val entered = remember(reducedMotion) { mutableStateOf(reducedMotion) }
    LaunchedEffect(Unit) { entered.value = true }

    // ponytail: no Scaffold — its content padding double-applies the system-bar
    // insets under edge-to-edge (every other onboarding screen skips Scaffold).
    DeepOceanBackground(
        modifier =
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Fixed top bar — never scrolls away
            RestoreTopBar(
                onBack = onBack,
                onSkip = onFinish,
                skipEnabled = !isOperationActive,
                backEnabled = !isOperationActive,
            )

            // Scrollable content
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = adaptiveSizeByCategory(24.dp, 20.dp, 16.dp)),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(modifier = Modifier.height(4.dp))

                AnimatedOpacity(delay = 80, visible = entered.value) {
                    RestoreHeader(
                        badge = "OPTIONAL",
                        title = "Bring your history",
                        subtitle = "Import from another service or restore a Tempo backup. You can always do this later in Settings.",
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))

                AnimatedOpacity(delay = 180, visible = entered.value) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        RestoreSectionTitle(text = "Import from services")

                        RestoreGroupCard {
                            LastFmImportCard(
                                uiState = lastFmUiState,
                                importProgress = lastFmImportProgress,
                                onUsernameSubmit = onLastFmUsernameSubmit,
                                onSelectTier = onLastFmSelectTier,
                                onCancel = onLastFmCancel,
                                onCancelImport = onLastFmCancelImport,
                                onClearError = onLastFmClearError,
                                onFinishImport = onLastFmFinish,
                                expanded = expandedId == "lastfm",
                                onExpandedChange = { open -> onExpandedIdChange(if (open) "lastfm" else null) },
                                embedded = true,
                                dimmed = isOperationActive && expandedId != "lastfm",
                            )

                            RestoreInsetDivider()

                            SpotifyJsonImportCard(
                                uiState = spotifyJsonImportUiState,
                                importState = spotifyJsonImportState,
                                onImport = onSpotifyImport,
                                onReset = onSpotifyReset,
                                onFinish = onSpotifyFinish,
                                expanded = expandedId == "spotify",
                                onExpandedChange = { open -> onExpandedIdChange(if (open) "spotify" else null) },
                                embedded = true,
                                dimmed = isOperationActive && expandedId != "spotify",
                            )

                            RestoreInsetDivider()

                            YouTubeMusicImportCard(
                                uiState = youTubeMusicImportUiState,
                                importState = youTubeMusicImportState,
                                onImport = onYouTubeImport,
                                onReset = onYouTubeReset,
                                onFinish = onYouTubeFinish,
                                expanded = expandedId == "youtube",
                                onExpandedChange = { open -> onExpandedIdChange(if (open) "youtube" else null) },
                                embedded = true,
                                dimmed = isOperationActive && expandedId != "youtube",
                            )

                            RestoreInsetDivider()

                            AppleMusicImportCard(
                                uiState = appleMusicImportUiState,
                                importState = appleMusicImportState,
                                onImport = onAppleMusicImport,
                                onReset = onAppleMusicReset,
                                onFinish = onAppleMusicFinish,
                                onCancel = onAppleMusicCancel,
                                expanded = expandedId == "apple",
                                onExpandedChange = { open -> onExpandedIdChange(if (open) "apple" else null) },
                                embedded = true,
                                dimmed = isOperationActive && expandedId != "apple",
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                AnimatedOpacity(delay = 280, visible = entered.value) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        RestoreSectionTitle(text = "Restore Tempo backup")

                        RestoreGroupCard {
                            ExpandableRestoreCard(
                                title = "Google Drive",
                                subtitle =
                                    if (isSignedIn && driveBackups.isNotEmpty()) {
                                        "Tap to choose a cloud backup"
                                    } else {
                                        "Restore from your cloud backups"
                                    },
                                accent = GoogleDriveBlue,
                                icon = Icons.Rounded.Cloud,
                                expanded = expandedId == "drive",
                                onToggle = { toggleExpanded("drive") },
                                interactionEnabled = !isOperationActive,
                                embedded = true,
                                badgeText =
                                    if (isSignedIn && driveBackups.isNotEmpty()) {
                                        "${driveBackups.size} found"
                                    } else {
                                        null
                                    },
                                badgeColor = TempoPrimary,
                                dimmed = isOperationActive && expandedId != "drive",
                            ) {
                                DriveBackupContent(
                                    isSignedIn = isSignedIn,
                                    driveOperation = driveOperation,
                                    driveBackups = driveBackups,
                                    onRequestSignIn = onRequestDriveSignIn,
                                    onSelectBackup = onSelectDriveBackup,
                                )
                            }

                            RestoreInsetDivider()

                            ExpandableRestoreCard(
                                title = "Restore from File",
                                subtitle = "Select a Tempo .zip backup",
                                accent = TempoPrimary,
                                icon = Icons.Rounded.FolderOpen,
                                expanded = expandedId == "local",
                                onToggle = { toggleExpanded("local") },
                                interactionEnabled = !isOperationActive,
                                embedded = true,
                                dimmed = isOperationActive && expandedId != "local",
                            ) {
                                Text(
                                    text = "Pick a .zip backup file previously exported from Tempo.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                RestoreActionButton(
                                    text = "Select Backup File",
                                    onClick = onSelectLocalBackup,
                                    containerColor = TempoPrimary,
                                    contentColor = TextOnAccent,
                                    icon = Icons.Rounded.FolderOpen,
                                )
                            }
                        }

                        Text(
                            text = "More importers (ListenBrainz, Deezer, Musicolet) are available in Settings.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextTertiary,
                            textAlign = TextAlign.Center,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(top = 14.dp, bottom = 16.dp),
                        )
                    }
                }
            }

            // Pinned CTA — same rect as every other step; locked while importing/restoring.
            OnboardingFooter(
                text = "Start Tracking",
                onClick = onFinish,
                enabled = !isOperationActive,
                modifier = Modifier.padding(top = 10.dp),
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier =
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 80.dp),
            snackbar = { TempoSnackbar(it) },
        )
    }
}

@Composable
private fun DriveBackupContent(
    isSignedIn: Boolean,
    driveOperation: DriveOperationState,
    driveBackups: List<DriveBackupInfo>,
    onRequestSignIn: () -> Unit,
    onSelectBackup: (DriveBackupInfo) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    when {
        !isSignedIn -> {
            Text(
                text = "Sign in to list backups from your Google Drive.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
            Spacer(modifier = Modifier.height(12.dp))
            RestoreActionButton(
                text = "Connect Google Account",
                onClick = onRequestSignIn,
                containerColor = GoogleDriveBlue,
                contentColor = Color.White,
            )
        }

        driveOperation is DriveOperationState.Loading || driveOperation is DriveOperationState.SigningIn -> {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = GoogleDriveBlue,
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "Checking Drive backups…",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
            }
        }

        driveBackups.isNotEmpty() -> {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                driveBackups.forEach { backup ->
                    val shape = RoundedCornerShape(12.dp)
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(shape)
                                .background(GlassFrostSoft)
                                .border(1.dp, GlassBorderSoft, shape)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelectBackup(backup)
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text =
                                    SimpleDateFormat(
                                        "MMM dd, yyyy",
                                        Locale.getDefault(),
                                    ).format(Date(backup.createdAt)),
                                color = TextPrimary,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = formatBytes(backup.sizeBytes) + (backup.deviceName?.let { " • $it" } ?: ""),
                                color = TextSecondary,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.CloudDownload,
                            contentDescription = "Restore",
                            tint = TempoPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }

        else -> {
            Text(
                text = "No backups found on Drive.",
                color = TextTertiary,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/**
 * Last.fm Import Card for onboarding.
 * Compact card that handles the full Last.fm import flow inline.
 */
@Composable
fun LastFmImportCard(
    uiState: LastFmUiState,
    importProgress: LastFmImportService.ImportProgress,
    onUsernameSubmit: (String) -> Unit,
    onSelectTier: (LastFmImportService.TierConfig) -> Unit,
    onCancel: () -> Unit,
    onCancelImport: () -> Unit,
    onClearError: () -> Unit,
    onFinishImport: () -> Unit,
    modifier: Modifier = Modifier,
    // ponytail: hoisted accordion state; null = self-managed (legacy callers)
    expanded: Boolean? = null,
    onExpandedChange: ((Boolean) -> Unit)? = null,
    embedded: Boolean = false,
    dimmed: Boolean = false,
) {
    val lastFmAccent = LastFmRed
    var username by remember { mutableStateOf("") }
    var internalExpanded by remember { mutableStateOf(false) }
    val isExpanded = expanded ?: internalExpanded

    fun setExpanded(value: Boolean) {
        if (expanded == null) {
            internalExpanded = value
        } else {
            onExpandedChange?.invoke(value)
        }
    }

    // Reset username when state is reset (e.g., when going back from tier selection)
    LaunchedEffect(uiState.discoveryResult, uiState.showTierSelection) {
        if (uiState.discoveryResult == null && !uiState.showTierSelection && !uiState.isImporting) {
            username = ""
        }
    }

    // Auto-expand when there's discovery result or import in progress
    LaunchedEffect(uiState.discoveryResult, uiState.isImporting, uiState.importResult) {
        if (uiState.discoveryResult != null || uiState.isImporting || uiState.importResult != null) {
            setExpanded(true)
        }
    }

    val badgeText =
        when {
            uiState.importResult != null -> "Done"
            uiState.isImporting -> "Importing"
            else -> null
        }
    val badgeColor = if (uiState.importResult != null) TempoSuccess else lastFmAccent

    ExpandableRestoreCard(
        title = "Last.fm",
        subtitle = "Import years of listening history",
        accent = lastFmAccent,
        icon = ImageVector.vectorResource(id = R.drawable.ic_lastfm),
        expanded = isExpanded,
        onToggle = {
            if (!uiState.isImporting && !uiState.isLoading) {
                setExpanded(!isExpanded)
            }
        },
        modifier = modifier,
        interactionEnabled = !uiState.isImporting && !uiState.isLoading,
        embedded = embedded,
        badgeText = badgeText,
        badgeColor = badgeColor,
        dimmed = dimmed,
    ) {
        when {
            // Import complete
            uiState.importResult != null -> {
                LastFmImportComplete(
                    result = uiState.importResult!!,
                    onDone = onFinishImport,
                )
            }

            // Import in progress
            uiState.isImporting -> {
                LastFmImportProgress(
                    progress = importProgress,
                    onCancel = onCancelImport,
                )
            }

            // Tier selection
            uiState.showTierSelection && uiState.discoveryResult != null -> {
                LastFmTierSelection(
                    discovery = uiState.discoveryResult!!,
                    onSelectTier = onSelectTier,
                    onBack = onCancel,
                )
            }

            // Loading/discovering
            uiState.isLoading -> {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        color = lastFmAccent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Discovering your account...",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
            }

            // Username input (default state)
            else -> {
                LastFmUsernameInput(
                    username = username,
                    onUsernameChange = { newValue ->
                        username = newValue
                        if (uiState.error != null) onClearError()
                    },
                    error = uiState.error,
                    onSubmit = { onUsernameSubmit(username.trim()) },
                )
            }
        }
    }
}

@Composable
private fun LastFmUsernameInput(
    username: String,
    onUsernameChange: (String) -> Unit,
    error: String?,
    onSubmit: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = username,
            onValueChange = onUsernameChange,
            label = { Text("Last.fm Username") },
            placeholder = { Text("Enter your username", color = TextTertiary) },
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
                    onDone = { if (username.isNotBlank()) onSubmit() },
                ),
            shape = RoundedCornerShape(12.dp),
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

        Spacer(modifier = Modifier.height(12.dp))

        RestoreActionButton(
            text = "Connect",
            onClick = onSubmit,
            containerColor = LastFmRed,
            contentColor = Color.White,
            enabled = username.isNotBlank(),
        )
    }
}

@Composable
private fun LastFmTierSelection(
    discovery: LastFmImportService.DiscoveryResult,
    onSelectTier: (LastFmImportService.TierConfig) -> Unit,
    onBack: () -> Unit,
) {
    val numberFormat = remember { NumberFormat.getNumberInstance(Locale.getDefault()) }

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = "Welcome, ${discovery.username}!",
            style = MaterialTheme.typography.titleMedium,
            color = TextPrimary,
            fontWeight = FontWeight.Bold,
        )

        Text(
            text = "${numberFormat.format(discovery.totalScrobbles)} total scrobbles",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
        )

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = "Your complete history is imported.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextPrimary,
        )
        Text(
            text = "Choose which tracks power your leaderboards:",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
        )

        Spacer(modifier = Modifier.height(12.dp))

        LastFmTierOption(
            name = "Quick",
            description = "Recent 3 months in leaderboards",
            icon = Icons.Default.Bolt,
            isRecommended = false,
            onClick = { onSelectTier(LastFmImportService.Companion.Tiers.QUICK) },
        )

        Spacer(modifier = Modifier.height(8.dp))

        LastFmTierOption(
            name = "Standard",
            description = "Last year + top tracks in leaderboards",
            icon = Icons.Default.Star,
            isRecommended = true,
            onClick = { onSelectTier(LastFmImportService.Companion.Tiers.STANDARD) },
        )

        Spacer(modifier = Modifier.height(8.dp))

        LastFmTierOption(
            name = "Deep",
            description = "Last 2 years + more tracks in leaderboards",
            icon = Icons.Default.BarChart,
            isRecommended = false,
            onClick = { onSelectTier(LastFmImportService.Companion.Tiers.DEEP) },
        )

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = "All your tracks are saved. This just affects chart speed.",
            style = MaterialTheme.typography.bodySmall,
            color = TextTertiary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(modifier = Modifier.height(6.dp))

        TextButton(
            onClick = onBack,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        ) {
            Text(
                text = "Use different account",
                color = TextSecondary,
            )
        }
    }
}

@Composable
private fun LastFmTierOption(
    name: String,
    description: String,
    icon: ImageVector,
    isRecommended: Boolean,
    onClick: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(
                    color = if (isRecommended) LastFmRed.copy(alpha = 0.12f) else GlassFrostSoft,
                )
                .border(
                    width = 1.dp,
                    color = if (isRecommended) LastFmRed.copy(alpha = 0.45f) else GlassBorderSoft,
                    shape = shape,
                )
                .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
                .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier =
                Modifier
                    .size(32.dp)
                    .background(LastFmRed.copy(alpha = 0.18f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = LastFmRed,
                modifier = Modifier.size(16.dp),
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = name,
                style = MaterialTheme.typography.bodyMedium,
                color = TextPrimary,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
        }

        if (isRecommended) {
            Surface(
                shape = CircleShape,
                color = LastFmRed.copy(alpha = 0.22f),
                tonalElevation = 0.dp,
            ) {
                Text(
                    text = "Recommended",
                    style = MaterialTheme.typography.labelSmall,
                    color = LastFmRed,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
    }
}

@Composable
private fun LastFmImportProgress(
    progress: LastFmImportService.ImportProgress,
    onCancel: () -> Unit,
) {
    val numberFormat = remember { NumberFormat.getNumberInstance(Locale.getDefault()) }

    val progressData =
        when (progress) {
            is LastFmImportService.ImportProgress.Importing -> {
                val percent =
                    if (progress.total > 0) {
                        ((progress.current * 100) / progress.total).toInt().coerceIn(0, 100)
                    } else {
                        0
                    }
                ProgressData(
                    percent = percent,
                    phase = progress.phase,
                    current = progress.current,
                    total = progress.total,
                    eventsCreated = progress.eventsCreated,
                    archived = progress.archived,
                    isEverythingTier = progress.tierName == "EVERYTHING",
                )
            }

            is LastFmImportService.ImportProgress.Discovering -> {
                ProgressData(0, "Discovering", 0, 0, 0, 0, false)
            }

            is LastFmImportService.ImportProgress.ScanningFile -> {
                ProgressData(0, "Scanning Export", 0, 0, 0, 0, false)
            }

            is LastFmImportService.ImportProgress.Processing -> {
                ProgressData(0, "Processing", 0, 0, 0, 0, false)
            }

            is LastFmImportService.ImportProgress.RateLimited -> {
                ProgressData(0, "Waiting for Last.fm rate limit...", 0, 0, 0, 0, false)
            }

            else -> {
                ProgressData(0, "Preparing", 0, 0, 0, 0, false)
            }
        }

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(76.dp),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(
                progress = { (progressData.percent / 100f).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxSize(),
                color = LastFmRed,
                trackColor = GlassFrostSoft,
                strokeWidth = 6.dp,
            )

            Text(
                text = "${progressData.percent}%",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        Text(
            text = progressData.phase,
            style = MaterialTheme.typography.titleSmall,
            color = TextPrimary,
            fontWeight = FontWeight.SemiBold,
        )

        if (progressData.total > 0) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "${numberFormat.format(progressData.current)} of ${numberFormat.format(progressData.total)} scrobbles",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
        } else {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "This may take a few minutes",
                style = MaterialTheme.typography.bodySmall,
                color = TextTertiary,
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        if (progressData.isEverythingTier) {
            ImportStatItem(
                label = "Imported",
                value = numberFormat.format(progressData.eventsCreated),
                color = TempoSuccess,
            )
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                ImportStatItem(
                    label = "Active",
                    value = numberFormat.format(progressData.eventsCreated),
                    color = TempoSuccess,
                )
                ImportStatItem(
                    label = "Archived",
                    value = numberFormat.format(progressData.archived),
                    color = TextSecondary,
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        TextButton(onClick = onCancel) {
            Text(
                text = "Cancel",
                color = TextSecondary,
            )
        }
    }
}

private data class ProgressData(
    val percent: Int,
    val phase: String,
    val current: Long,
    val total: Long,
    val eventsCreated: Long,
    val archived: Long,
    val isEverythingTier: Boolean,
)

@Composable
private fun ImportStatItem(
    label: String,
    value: String,
    color: Color,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            color = color,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = TextTertiary,
        )
    }
}

@Composable
private fun LastFmImportComplete(
    result: LastFmImportService.ImportResult,
    onDone: () -> Unit,
) {
    val numberFormat = remember { NumberFormat.getNumberInstance(Locale.getDefault()) }

    val summary =
        when {
            result.totalImported > 0 -> "${numberFormat.format(result.totalImported)} scrobbles imported"
            result.alreadyImported -> "Nothing new — your history is already in Tempo"
            else -> "No new scrobbles found this time"
        }

    val warningNote =
        if (result.skippedPages > 0) {
            "${result.skippedPages} page(s) of history could not be fetched and were " +
                "skipped. Re-run the import to fill the gaps."
        } else {
            null
        }

    RestoreCompletedPanel(
        summary = summary,
        accent = LastFmRed,
        buttonContentColor = Color.White,
        warningNote = warningNote,
        onContinue = onDone,
    )
}

@Composable
fun SpotifyJsonImportCard(
    uiState: SpotifyJsonImportUiState,
    importState: SpotifyJsonImportService.ImportState,
    onImport: (List<Uri>) -> Unit,
    onReset: () -> Unit,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier,
    // ponytail: hoisted accordion state; null = self-managed (legacy callers)
    expanded: Boolean? = null,
    onExpandedChange: ((Boolean) -> Unit)? = null,
    embedded: Boolean = false,
    dimmed: Boolean = false,
) {
    val numberFormat = remember { NumberFormat.getNumberInstance(Locale.getDefault()) }
    var internalExpanded by remember { mutableStateOf(false) }
    val isExpanded = expanded ?: internalExpanded

    fun setExpanded(value: Boolean) {
        if (expanded == null) {
            internalExpanded = value
        } else {
            onExpandedChange?.invoke(value)
        }
    }
    var selectedUris by remember { mutableStateOf<List<Uri>>(emptyList()) }

    val filePickerLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenMultipleDocuments(),
        ) { uris ->
            selectedUris = uris
            if (uris.isNotEmpty()) {
                setExpanded(true)
            }
        }

    LaunchedEffect(uiState) {
        if (uiState is SpotifyJsonImportUiState.Importing || uiState is SpotifyJsonImportUiState.Completed) {
            setExpanded(true)
        }
    }

    val badgeText =
        when {
            uiState is SpotifyJsonImportUiState.Completed -> "Done"
            uiState is SpotifyJsonImportUiState.Importing -> "Importing"
            selectedUris.isNotEmpty() -> "${selectedUris.size} ready"
            else -> null
        }
    val badgeColor = if (uiState is SpotifyJsonImportUiState.Completed) TempoSuccess else SpotifyGreen

    ExpandableRestoreCard(
        title = "Spotify",
        subtitle = "Extended streaming history (ZIP / JSON)",
        accent = SpotifyGreen,
        icon = ImageVector.vectorResource(id = R.drawable.ic_spotify_mark),
        expanded = isExpanded,
        onToggle = {
            if (uiState !is SpotifyJsonImportUiState.Importing) {
                setExpanded(!isExpanded)
            }
        },
        modifier = modifier,
        interactionEnabled = uiState !is SpotifyJsonImportUiState.Importing,
        embedded = embedded,
        badgeText = badgeText,
        badgeColor = badgeColor,
        dimmed = dimmed,
    ) {
        when (uiState) {
            is SpotifyJsonImportUiState.Idle -> {
                Text(
                    text =
                        buildAnnotatedString {
                            append("Get your data from ")
                            withLink(
                                LinkAnnotation.Url(
                                    url = "https://spotify.com/account/privacy",
                                    styles =
                                        TextLinkStyles(
                                            style =
                                                SpanStyle(
                                                    color = SpotifyGreen,
                                                    textDecoration = TextDecoration.Underline,
                                                ),
                                        ),
                                ),
                            ) {
                                append("spotify.com/account/privacy")
                            }
                            append(", then select the ZIP or JSON files.")
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )

                Spacer(modifier = Modifier.height(12.dp))

                if (selectedUris.isEmpty()) {
                    RestoreActionButton(
                        text = "Select ZIP or JSON Files",
                        onClick = {
                            filePickerLauncher.launch(arrayOf("application/zip", "application/json", "text/plain", "*/*"))
                        },
                        containerColor = SpotifyGreen,
                        contentColor = TextOnAccent,
                        icon = Icons.Rounded.FolderOpen,
                    )
                } else {
                    val chipShape = RoundedCornerShape(12.dp)
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(chipShape)
                                .background(SpotifyGreen.copy(alpha = 0.10f))
                                .border(1.dp, SpotifyGreen.copy(alpha = 0.25f), chipShape)
                                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${selectedUris.size} file(s) ready",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = SpotifyGreen,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = {
                                filePickerLauncher.launch(arrayOf("application/zip", "application/json", "text/plain", "*/*"))
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = "Change",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextPrimary,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    RestoreActionButton(
                        text = "Start Import",
                        onClick = { onImport(selectedUris) },
                        containerColor = SpotifyGreen,
                        contentColor = TextOnAccent,
                    )
                }
            }

            is SpotifyJsonImportUiState.Importing -> {
                val (message, progress) =
                    when (importState) {
                        is SpotifyJsonImportService.ImportState.Parsing -> {
                            (importState.detail ?: "Parsing ${importState.fileName}...") to
                                (
                                    importState.progressFraction
                                        ?: (importState.filesProcessed.toFloat() / importState.totalFiles.coerceAtLeast(1))
                                    )
                        }

                        is SpotifyJsonImportService.ImportState.Importing -> {
                            "Importing ${importState.current} plays (${importState.eventsCreated} events)" to
                                (
                                    importState.progressFraction
                                        ?: (importState.current.toFloat() / importState.total.coerceAtLeast(1))
                                    )
                        }

                        else -> {
                            "Preparing..." to 0f
                        }
                    }

                RestoreProgressPanel(
                    message = message,
                    progress = progress,
                    accent = SpotifyGreen,
                )
            }

            is SpotifyJsonImportUiState.Completed -> {
                val result = uiState.result
                RestoreCompletedPanel(
                    summary = "${numberFormat.format(result.tracksImported)} tracks, ${numberFormat.format(result.eventsCreated)} events",
                    accent = SpotifyGreen,
                    buttonContentColor = TextOnAccent,
                    onContinue = onFinish,
                )
            }

            is SpotifyJsonImportUiState.Error -> {
                RestoreErrorPanel(
                    message = uiState.message,
                    accent = SpotifyGreen,
                    buttonContentColor = TextOnAccent,
                    primaryLabel = "Select Files",
                    onRetry = onReset,
                    onSelectFiles = {
                        selectedUris = emptyList()
                        onReset()
                        filePickerLauncher.launch(arrayOf("application/zip", "application/json", "text/plain", "*/*"))
                    },
                )
            }
        }
    }
}

@Composable
fun YouTubeMusicImportCard(
    uiState: YouTubeMusicImportUiState,
    importState: YouTubeMusicImportService.ImportState,
    onImport: (List<Uri>) -> Unit,
    onReset: () -> Unit,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier,
    // ponytail: hoisted accordion state; null = self-managed (legacy callers)
    expanded: Boolean? = null,
    onExpandedChange: ((Boolean) -> Unit)? = null,
    embedded: Boolean = false,
    dimmed: Boolean = false,
) {
    val numberFormat = remember { NumberFormat.getNumberInstance(Locale.getDefault()) }
    var internalExpanded by remember { mutableStateOf(false) }
    var showGuide by remember { mutableStateOf(false) }
    val isExpanded = expanded ?: internalExpanded

    fun setExpanded(value: Boolean) {
        if (expanded == null) {
            internalExpanded = value
        } else {
            onExpandedChange?.invoke(value)
        }
    }
    var selectedUris by remember { mutableStateOf<List<Uri>>(emptyList()) }

    val filePickerLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenMultipleDocuments(),
        ) { uris ->
            selectedUris = uris
            if (uris.isNotEmpty()) {
                setExpanded(true)
                onImport(uris)
            }
        }

    LaunchedEffect(uiState) {
        if (uiState is YouTubeMusicImportUiState.Importing || uiState is YouTubeMusicImportUiState.Completed) {
            setExpanded(true)
        }
    }

    LaunchedEffect(uiState) {
        val completed = uiState as? YouTubeMusicImportUiState.Completed
        if (completed != null && completed.result.errors.isEmpty()) {
            kotlinx.coroutines.delay(2000)
            onFinish()
        }
    }

    val badgeText =
        when {
            uiState is YouTubeMusicImportUiState.Completed -> "Done"
            uiState is YouTubeMusicImportUiState.Importing -> "Importing"
            else -> null
        }
    val badgeColor = if (uiState is YouTubeMusicImportUiState.Completed) TempoSuccess else YouTubeMusicRed

    ExpandableRestoreCard(
        title = "YouTube Music",
        subtitle = "Google Takeout export (ZIP / JSON)",
        accent = YouTubeMusicRed,
        icon = ImageVector.vectorResource(id = R.drawable.ic_ytmusic_mark),
        expanded = isExpanded,
        onToggle = {
            if (uiState !is YouTubeMusicImportUiState.Importing) {
                setExpanded(!isExpanded)
            }
        },
        modifier = modifier,
        interactionEnabled = uiState !is YouTubeMusicImportUiState.Importing,
        embedded = embedded,
        badgeText = badgeText,
        badgeColor = badgeColor,
        dimmed = dimmed,
    ) {
        when (uiState) {
            is YouTubeMusicImportUiState.Idle -> {
                Text(
                    text =
                        buildAnnotatedString {
                            append("Get your data from ")
                            withLink(
                                LinkAnnotation.Url(
                                    url = "https://takeout.google.com",
                                    styles =
                                        TextLinkStyles(
                                            style = SpanStyle(color = YouTubeMusicRed, textDecoration = TextDecoration.Underline),
                                        ),
                                ),
                            ) {
                                append("takeout.google.com")
                            }
                            append(
                                ", deselect all → select only \"YouTube and YouTube Music\" → only \"history\" → JSON format. Download the ZIP and select it here directly (if Takeout split the export into several ZIPs, select all of them).",
                            )
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )

                Spacer(modifier = Modifier.height(10.dp))

                RestoreGuideRow(
                    accent = YouTubeMusicRed,
                    onClick = { showGuide = true },
                )

                Spacer(modifier = Modifier.height(10.dp))

                RestoreActionButton(
                    text = "Select File",
                    onClick = {
                        filePickerLauncher.launch(
                            arrayOf("application/zip", "application/x-zip", "application/json", "text/plain", "*/*"),
                        )
                    },
                    containerColor = YouTubeMusicRed,
                    contentColor = Color.White,
                    icon = Icons.Rounded.FolderOpen,
                )
            }

            is YouTubeMusicImportUiState.Importing -> {
                val (message, progress) =
                    when (importState) {
                        is YouTubeMusicImportService.ImportState.Parsing -> {
                            (importState.detail ?: "Parsing ${importState.fileName}...") to
                                (
                                    importState.progressFraction
                                        ?: (importState.filesProcessed.toFloat() / importState.totalFiles.coerceAtLeast(1))
                                    )
                        }

                        is YouTubeMusicImportService.ImportState.Importing -> {
                            "Importing ${importState.current} entries (${importState.eventsCreated} events)" to
                                (
                                    importState.progressFraction
                                        ?: (importState.current.toFloat() / importState.total.coerceAtLeast(1))
                                    )
                        }

                        else -> {
                            "Preparing..." to 0f
                        }
                    }

                RestoreProgressPanel(
                    message = message,
                    progress = progress,
                    accent = YouTubeMusicRed,
                )
            }

            is YouTubeMusicImportUiState.Completed -> {
                val result = uiState.result
                RestoreCompletedPanel(
                    summary = "${numberFormat.format(result.tracksImported)} tracks, ${numberFormat.format(result.eventsCreated)} events",
                    accent = YouTubeMusicRed,
                    buttonContentColor = Color.White,
                    autoContinuing = result.errors.isEmpty(),
                    warnings = result.errors,
                    onContinue = onFinish,
                )
            }

            is YouTubeMusicImportUiState.Error -> {
                RestoreErrorPanel(
                    message = uiState.message,
                    accent = YouTubeMusicRed,
                    buttonContentColor = Color.White,
                    primaryLabel = "Select Files",
                    onRetry = onReset,
                    onSelectFiles = {
                        selectedUris = emptyList()
                        onReset()
                        filePickerLauncher.launch(
                            arrayOf("application/zip", "application/x-zip", "application/json", "text/plain", "*/*"),
                        )
                    },
                )
            }
        }

        if (showGuide) {
            TakeoutGuideDialog(onDismiss = { showGuide = false })
        }
    }
}

@Composable
fun AppleMusicImportCard(
    uiState: AppleMusicImportUiState,
    importState: AppleMusicImportService.ImportState,
    onImport: (Uri) -> Unit,
    onReset: () -> Unit,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier,
    onCancel: (() -> Unit)? = null,
    expanded: Boolean? = null,
    onExpandedChange: ((Boolean) -> Unit)? = null,
    embedded: Boolean = false,
    dimmed: Boolean = false,
) {
    val numberFormat = remember { NumberFormat.getNumberInstance(Locale.getDefault()) }
    var internalExpanded by remember { mutableStateOf(false) }
    var showGuide by remember { mutableStateOf(false) }
    val isExpanded = expanded ?: internalExpanded

    fun setExpanded(value: Boolean) {
        if (expanded == null) {
            internalExpanded = value
        } else {
            onExpandedChange?.invoke(value)
        }
    }

    val filePickerLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri != null) {
                setExpanded(true)
                onImport(uri)
            }
        }

    LaunchedEffect(uiState) {
        if (uiState is AppleMusicImportUiState.Importing || uiState is AppleMusicImportUiState.Completed) {
            setExpanded(true)
        }
    }

    // The view model persists its work id, so a leftover Completed from an import finished in
    // Settings can arrive here already terminal. Advancing onboarding on that would skip the
    // step, so only a run this card watched go through Importing is allowed to auto-continue.
    var sawImporting by remember { mutableStateOf(false) }

    LaunchedEffect(uiState) {
        when (uiState) {
            is AppleMusicImportUiState.Importing -> {
                sawImporting = true
            }

            is AppleMusicImportUiState.Completed -> {
                if (sawImporting) {
                    kotlinx.coroutines.delay(2000)
                    onFinish()
                }
            }

            else -> Unit
        }
    }

    val badgeText =
        when {
            uiState is AppleMusicImportUiState.Completed -> "Done"
            uiState is AppleMusicImportUiState.Importing -> "Importing"
            else -> null
        }
    val badgeColor = if (uiState is AppleMusicImportUiState.Completed) TempoSuccess else AppleMusicPink

    ExpandableRestoreCard(
        title = "Apple Music",
        subtitle = "Apple privacy archive (ZIP)",
        accent = AppleMusicPink,
        icon = ImageVector.vectorResource(id = R.drawable.ic_import_apple_music),
        expanded = isExpanded,
        onToggle = {
            if (uiState !is AppleMusicImportUiState.Importing) {
                setExpanded(!isExpanded)
            }
        },
        modifier = modifier,
        interactionEnabled = uiState !is AppleMusicImportUiState.Importing,
        embedded = embedded,
        badgeText = badgeText,
        badgeColor = badgeColor,
        dimmed = dimmed,
    ) {
        when (uiState) {
            is AppleMusicImportUiState.Idle -> {
                Text(
                    text =
                        buildAnnotatedString {
                            append("Request a copy of your data at ")
                            withLink(
                                LinkAnnotation.Url(
                                    url = "https://privacy.apple.com",
                                    styles =
                                        TextLinkStyles(
                                            style = SpanStyle(color = AppleMusicPink, textDecoration = TextDecoration.Underline),
                                        ),
                                ),
                            ) {
                                append("privacy.apple.com")
                            }
                            append(
                                ", tick only \"Apple Media Services information\" and download the ZIP when Apple emails you — up to 7 days. Select that ZIP here, don't unzip it.",
                            )
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )

                Spacer(modifier = Modifier.height(10.dp))

                RestoreGuideRow(
                    accent = AppleMusicPink,
                    onClick = { showGuide = true },
                )

                Spacer(modifier = Modifier.height(10.dp))

                RestoreActionButton(
                    text = "Select File",
                    onClick = { filePickerLauncher.launch(APPLE_MUSIC_IMPORT_MIME_TYPES) },
                    containerColor = AppleMusicPink,
                    contentColor = Color.White,
                    icon = Icons.Rounded.FolderOpen,
                )
            }

            is AppleMusicImportUiState.Importing -> {
                val (message, progress) =
                    when (importState) {
                        is AppleMusicImportService.ImportState.Parsing -> {
                            "Reading ${importState.fileName}..." to 0.05f
                        }

                        is AppleMusicImportService.ImportState.Importing -> {
                            val label =
                                if (importState.total > 0) {
                                    "Importing ${importState.current}/${importState.total}"
                                } else {
                                    "Importing ${importState.current} plays..."
                                }
                            val fraction =
                                importState.progressFraction
                                    ?: (importState.current.toFloat() / importState.total.coerceAtLeast(1))
                            label to fraction
                        }

                        else -> {
                            "Preparing..." to 0f
                        }
                    }

                RestoreProgressPanel(
                    message = message,
                    progress = progress,
                    accent = AppleMusicPink,
                    onCancel = onCancel,
                    cancelLabel = stringResource(R.string.apple_music_import_cancel),
                )
            }

            is AppleMusicImportUiState.Completed -> {
                val result = uiState.result
                RestoreCompletedPanel(
                    summary = "${numberFormat.format(result.tracksImported)} tracks, ${numberFormat.format(result.eventsCreated)} events",
                    accent = AppleMusicPink,
                    buttonContentColor = Color.White,
                    autoContinuing = sawImporting,
                    onContinue = onFinish,
                )
            }

            is AppleMusicImportUiState.Error -> {
                RestoreErrorPanel(
                    message = localizedAppleMusicErrorMessage(uiState.message),
                    accent = AppleMusicPink,
                    buttonContentColor = Color.White,
                    primaryLabel = "Select File",
                    onRetry = onReset,
                    onSelectFiles = {
                        onReset()
                        filePickerLauncher.launch(APPLE_MUSIC_IMPORT_MIME_TYPES)
                    },
                )
            }
        }

        if (showGuide) {
            AppleMusicGuideDialog(onDismiss = { showGuide = false })
        }
    }
}
