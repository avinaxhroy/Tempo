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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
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
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import me.avinas.tempo.R
import me.avinas.tempo.ui.clay.ClayTokens
import me.avinas.tempo.data.applemusic.AppleMusicImportService
import me.avinas.tempo.data.drive.DriveBackupInfo
import me.avinas.tempo.data.importexport.ImportConflictStrategy
import me.avinas.tempo.data.importexport.ImportExportResult
import me.avinas.tempo.data.lastfm.LastFmImportService
import me.avinas.tempo.data.remote.lastfm.LastFmApiKeyStorage
import me.avinas.tempo.data.spotify.SpotifyJsonImportService
import me.avinas.tempo.data.youtube.YouTubeMusicImportService
import me.avinas.tempo.ui.applemusic.APPLE_MUSIC_IMPORT_MIME_TYPES
import me.avinas.tempo.ui.applemusic.AppleMusicGuideDialog
import me.avinas.tempo.ui.applemusic.AppleMusicImportUiState
import me.avinas.tempo.ui.applemusic.AppleMusicImportViewModel
import me.avinas.tempo.ui.applemusic.localizedAppleMusicErrorMessage
import me.avinas.tempo.ui.components.DeepOceanBackground
import me.avinas.tempo.ui.components.GlassCard
import me.avinas.tempo.ui.components.GlassCardVariant
import me.avinas.tempo.ui.components.TempoDialogBody
import me.avinas.tempo.ui.components.TempoDialogDangerButton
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
import me.avinas.tempo.ui.settings.BackupRestoreViewModel
import me.avinas.tempo.ui.settings.DriveOperationState
import me.avinas.tempo.ui.spotify.SpotifyJsonImportUiState
import me.avinas.tempo.ui.spotify.SpotifyJsonImportViewModel
import me.avinas.tempo.ui.theme.GlassBorderMedium
import me.avinas.tempo.ui.theme.GlassBorderSoft
import me.avinas.tempo.ui.theme.GlassFrostSoft
import me.avinas.tempo.ui.theme.HomeSuccessMuted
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
import me.avinas.tempo.ui.utils.adaptiveTextUnitByCategory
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

    var activityErrorShown by remember { mutableStateOf(false) }

    // Guard against concurrent LaunchedEffect calls double-invoking onFinish.
    var hasFinished by remember { mutableStateOf(false) }
    val safeOnFinish: () -> Unit = {
        if (!hasFinished) {
            hasFinished = true
            onFinish()
        }
    }

    var showImportOptions by rememberSaveable { mutableStateOf(false) }
    var expandedId by rememberSaveable { mutableStateOf<String?>(null) }

    val driveOperation by viewModel.driveOperation.collectAsState()
    val importExportProgress by viewModel.importExportProgress.collectAsState()

    val lastFmUiState by lastFmViewModel.uiState.collectAsState()
    val lastFmImportProgress by lastFmViewModel.importProgress.collectAsState()

    val spotifyJsonImportUiState by spotifyJsonImportViewModel.uiState.collectAsState()
    val spotifyJsonImportState by spotifyJsonImportViewModel.importState.collectAsState()

    val youTubeMusicImportUiState by youTubeMusicImportViewModel.uiState.collectAsState()
    val youTubeMusicImportState by youTubeMusicImportViewModel.importState.collectAsState()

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

    // Auto-open importer workbench if an operation or result is active.
    LaunchedEffect(
        isOperationActive,
        lastFmUiState.discoveryResult,
        lastFmUiState.importResult,
        spotifyJsonImportUiState,
        youTubeMusicImportUiState,
        appleMusicImportUiState,
    ) {
        if (isOperationActive ||
            lastFmUiState.discoveryResult != null ||
            lastFmUiState.importResult != null ||
            spotifyJsonImportUiState is SpotifyJsonImportUiState.Importing ||
            spotifyJsonImportUiState is SpotifyJsonImportUiState.Completed ||
            youTubeMusicImportUiState is YouTubeMusicImportUiState.Importing ||
            youTubeMusicImportUiState is YouTubeMusicImportUiState.Completed ||
            appleMusicImportUiState is AppleMusicImportUiState.Importing
        ) {
            showImportOptions = true
        }
    }

    BackHandler(enabled = !isOperationActive, onBack = onBack)

    val isSignedIn by viewModel.isSignedIn.collectAsState()
    val driveBackups by viewModel.driveBackups.collectAsState()
    val importExportResult by viewModel.importExportResult.collectAsState()

    val conflictDialogUri by viewModel.showConflictDialog.collectAsState()
    val driveRestoreDialog by viewModel.showDriveRestoreDialog.collectAsState()

    val snackbarHostState = remember { SnackbarHostState() }

    val signInRequested by viewModel.signInRequested.collectAsState()
    val consentRequested by viewModel.consentRequested.collectAsState()

    val signInErrorMessage = stringResource(R.string.restore_error_signin)
    val consentErrorMessage = stringResource(R.string.restore_error_consent)
    val driveErrorMessage = stringResource(R.string.restore_error_drive_generic)
    val localErrorMessage = stringResource(R.string.restore_error_local_generic)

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
                    snackbarHostState.showSnackbar(signInErrorMessage)
                    activityErrorShown = true
                }
            }
        }
    }

    LaunchedEffect(consentRequested) {
        if (consentRequested) {
            val pendingIntent = viewModel.getDriveConsentPendingIntent()
            if (pendingIntent != null) {
                try {
                    val intentSenderRequest = IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                    consentLauncher.launch(intentSenderRequest)
                } catch (_: Exception) {
                    snackbarHostState.showSnackbar(consentErrorMessage)
                    viewModel.onConsentComplete(false)
                }
            } else {
                viewModel.onConsentComplete(true)
            }
        }
    }

    LaunchedEffect(importExportResult) {
        when (importExportResult) {
            is ImportExportResult.Success -> {
                safeOnFinish()
                viewModel.clearImportExportResult()
            }

            is ImportExportResult.Error -> {
                snackbarHostState.showSnackbar(localErrorMessage)
                viewModel.clearImportExportResult()
            }

            else -> {}
        }
    }

    LaunchedEffect(driveOperation) {
        when (driveOperation) {
            is DriveOperationState.Success -> {
                viewModel.clearDriveOperation()
            }

            is DriveOperationState.Error -> {
                snackbarHostState.showSnackbar(driveErrorMessage)
                viewModel.clearDriveOperation()
            }

            else -> {}
        }
    }

    val importLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument(),
        ) { uri: Uri? ->
            uri?.let { viewModel.startImport(it) }
        }

    RestoreScreenContent(
        showImportOptions = showImportOptions,
        onShowImportOptionsChange = { showImportOptions = it },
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
        onSpotifyCancel = { spotifyJsonImportViewModel.cancelImport(context) },
        onSpotifyReset = spotifyJsonImportViewModel::resetState,
        onSpotifyFinish = {
            spotifyJsonImportViewModel.resetState()
            safeOnFinish()
        },
        youTubeMusicImportUiState = youTubeMusicImportUiState,
        youTubeMusicImportState = youTubeMusicImportState,
        onYouTubeImport = { uris -> youTubeMusicImportViewModel.importFiles(context, uris) },
        onYouTubeCancel = { youTubeMusicImportViewModel.cancelImport(context) },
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
                    text =
                        if (progress.phase.contains("Import", ignoreCase = true)) {
                            stringResource(R.string.restore_restoring)
                        } else {
                            stringResource(R.string.restore_processing)
                        },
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
                TempoDialogTitle(text = stringResource(R.string.restore_from_cloud))
                Spacer(modifier = Modifier.height(8.dp))
                val downloadingState = driveOperation as? DriveOperationState.Downloading
                if (downloadingState != null) {
                    val currentProgress = downloadingState.progress.coerceIn(0f, 1f)
                    TempoDialogBody(
                        text = stringResource(R.string.restore_downloading_backup, (currentProgress * 100).toInt()),
                    )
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
                    TempoDialogBody(text = stringResource(R.string.restore_applying_backup))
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

    // Local Conflict Resolution (only shown when existing data exists; safe default first)
    conflictDialogUri?.let { uri ->
        Dialog(onDismissRequest = { viewModel.cancelImport() }) {
            TempoDialogSurface {
                TempoDialogIcon(icon = Icons.Rounded.FolderOpen, tint = TempoPrimary)
                Spacer(modifier = Modifier.height(16.dp))
                TempoDialogTitle(text = stringResource(R.string.restore_options))
                Spacer(modifier = Modifier.height(8.dp))
                TempoDialogBody(text = stringResource(R.string.restore_conflict_body))
                Spacer(modifier = Modifier.height(22.dp))
                TempoDialogPrimaryButton(
                    text = stringResource(R.string.restore_skip_dupes),
                    onClick = { viewModel.importData(uri, ImportConflictStrategy.SKIP) },
                )
                Spacer(modifier = Modifier.height(10.dp))
                TempoDialogDangerButton(
                    text = stringResource(R.string.restore_replace_all),
                    onClick = { viewModel.importData(uri, ImportConflictStrategy.REPLACE) },
                )
                Spacer(modifier = Modifier.height(4.dp))
                TextButton(
                    onClick = { viewModel.cancelImport() },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.restore_cancel), color = TextTertiary)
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
                TempoDialogTitle(text = stringResource(R.string.restore_this_backup))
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
                    text = stringResource(R.string.restore_restore),
                    onClick = { viewModel.restoreFromDrive(backup, ImportConflictStrategy.REPLACE) },
                )
                Spacer(modifier = Modifier.height(10.dp))
                TempoDialogSecondaryButton(
                    text = stringResource(R.string.restore_cancel),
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
    onLastFmUsernameSubmit: (String, String?) -> Unit,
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
    showImportOptions: Boolean = false,
    onShowImportOptionsChange: (Boolean) -> Unit = {},
    onSpotifyCancel: () -> Unit = {},
    onYouTubeCancel: () -> Unit = {},
) {
    fun toggleExpanded(id: String) {
        onExpandedIdChange(if (expandedId == id) null else id)
    }

    val reducedMotion = rememberReducedMotion()
    val entered = remember(reducedMotion) { mutableStateOf(reducedMotion) }
    LaunchedEffect(Unit) { entered.value = true }

    DeepOceanBackground(
        modifier =
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            OnboardingTopBar(
                stepIndex = 6,
                totalSteps = 6,
                onBack = onBack,
                backEnabled = !isOperationActive,
                skipLabel = null,
            )

            if (!showImportOptions) {
                ReadySummaryStage(
                    entered = entered.value,
                    onShowImportOptions = { onShowImportOptionsChange(true) },
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = adaptiveSizeByCategory(24.dp, 20.dp, 16.dp)),
                )
            } else {
                Column(
                    modifier =
                        Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = adaptiveSizeByCategory(24.dp, 20.dp, 16.dp)),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(modifier = Modifier.height(4.dp))

                    AnimatedOpacity(delay = 60, visible = entered.value) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            RestoreHeader(
                                badge = null,
                                title = stringResource(R.string.restore_bring_history_title),
                                subtitle = stringResource(R.string.restore_bring_history_subtitle),
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            TextButton(
                                onClick = { onShowImportOptionsChange(false) },
                                enabled = !isOperationActive,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.restore_hide_options),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (isOperationActive) TextTertiary else TempoPrimary,
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    AnimatedOpacity(delay = 140, visible = entered.value) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            RestoreSectionTitle(text = stringResource(R.string.restore_section_services))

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
                                    onCancel = onSpotifyCancel,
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
                                    onCancel = onYouTubeCancel,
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

                    AnimatedOpacity(delay = 220, visible = entered.value) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            RestoreSectionTitle(text = stringResource(R.string.restore_section_backups))

                            RestoreGroupCard {
                                ExpandableRestoreCard(
                                    title = stringResource(R.string.restore_google_drive),
                                    subtitle =
                                        if (isSignedIn && driveBackups.isNotEmpty()) {
                                            stringResource(R.string.restore_drive_choose)
                                        } else {
                                            stringResource(R.string.restore_drive_subtitle)
                                        },
                                    accent = GoogleDriveBlue,
                                    icon = Icons.Rounded.Cloud,
                                    expanded = expandedId == "drive",
                                    onToggle = { toggleExpanded("drive") },
                                    interactionEnabled = !isOperationActive,
                                    embedded = true,
                                    badgeText =
                                        if (isSignedIn && driveBackups.isNotEmpty()) {
                                            stringResource(R.string.restore_drive_found, driveBackups.size)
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
                                    title = stringResource(R.string.restore_from_file),
                                    subtitle = stringResource(R.string.restore_file_subtitle),
                                    accent = TempoPrimary,
                                    icon = Icons.Rounded.FolderOpen,
                                    expanded = expandedId == "local",
                                    onToggle = { toggleExpanded("local") },
                                    interactionEnabled = !isOperationActive,
                                    embedded = true,
                                    dimmed = isOperationActive && expandedId != "local",
                                ) {
                                    Text(
                                        text = stringResource(R.string.restore_file_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary,
                                    )
                                    Spacer(modifier = Modifier.height(12.dp))
                                    RestoreActionButton(
                                        text = stringResource(R.string.restore_file_select_btn),
                                        onClick = onSelectLocalBackup,
                                        containerColor = TempoPrimary,
                                        contentColor = TextOnAccent,
                                        icon = Icons.Rounded.FolderOpen,
                                    )
                                }
                            }

                            Text(
                                text = stringResource(R.string.restore_more_importers),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                textAlign = TextAlign.Center,
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(top = 14.dp, bottom = 16.dp),
                            )
                        }
                    }
                }
            }

            OnboardingFooter(
                text = stringResource(R.string.restore_start_tracking),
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
private fun ReadySummaryStage(
    entered: Boolean,
    onShowImportOptions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        AnimatedOpacity(delay = 60, visible = entered) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                StudioOnboardingIcon(
                    kind = StudioIconKind.ReadyEmblem,
                    accent = HomeSuccessMuted,
                    size = 84.dp,
                )

                Spacer(modifier = Modifier.height(22.dp))

                Text(
                    text = stringResource(R.string.restore_ready_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    color = TextPrimary,
                    fontSize = adaptiveTextUnitByCategory(28.sp, 25.sp, 22.sp),
                    modifier = Modifier.semantics { heading() },
                )

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = stringResource(R.string.restore_ready_subtitle),
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                    color = TextSecondary,
                    lineHeight = adaptiveTextUnitByCategory(23.sp, 21.sp, 20.sp),
                    fontSize = adaptiveTextUnitByCategory(16.sp, 15.sp, 14.sp),
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            }
        }

        Spacer(modifier = Modifier.height(28.dp))

        AnimatedOpacity(delay = 160, visible = entered) {
            GlassCard(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onShowImportOptions()
                        },
                variant = GlassCardVariant.QuietGlass,
                shape = RoundedCornerShape(20.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier =
                            Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF1A1F1F))
                                .border(1.dp, GlassBorderMedium, RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = null,
                            tint = TextPrimary,
                            modifier = Modifier.size(21.dp),
                        )
                    }

                    Spacer(modifier = Modifier.width(14.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.restore_have_history_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary,
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = stringResource(R.string.restore_have_history_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            lineHeight = 18.sp,
                        )
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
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
                text = stringResource(R.string.restore_drive_signin_desc),
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
            Spacer(modifier = Modifier.height(12.dp))
            RestoreActionButton(
                text = stringResource(R.string.restore_connect_google),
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
                    text = stringResource(R.string.restore_drive_checking),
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
                                .heightIn(min = 48.dp)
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
                            contentDescription = stringResource(R.string.restore_restore),
                            tint = TempoPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }

        else -> {
            Text(
                text = stringResource(R.string.restore_no_backups),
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
    onUsernameSubmit: (String, String?) -> Unit,
    onSelectTier: (LastFmImportService.TierConfig) -> Unit,
    onCancel: () -> Unit,
    onCancelImport: () -> Unit,
    onClearError: () -> Unit,
    onFinishImport: () -> Unit,
    modifier: Modifier = Modifier,
    expanded: Boolean? = null,
    onExpandedChange: ((Boolean) -> Unit)? = null,
    embedded: Boolean = false,
    dimmed: Boolean = false,
) {
    val lastFmAccent = LastFmRed
    var username by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf("") }
    var internalExpanded by remember { mutableStateOf(false) }
    val isExpanded = expanded ?: internalExpanded

    fun setExpanded(value: Boolean) {
        if (expanded == null) {
            internalExpanded = value
        } else {
            onExpandedChange?.invoke(value)
        }
    }

    LaunchedEffect(uiState.discoveryResult, uiState.showTierSelection) {
        if (uiState.discoveryResult == null && !uiState.showTierSelection && !uiState.isImporting) {
            username = ""
        }
    }

    LaunchedEffect(uiState.hasApiKeySaved) {
        if (uiState.hasApiKeySaved) {
            apiKey = ""
        }
    }

    LaunchedEffect(uiState.discoveryResult, uiState.isImporting, uiState.importResult) {
        if (uiState.discoveryResult != null || uiState.isImporting || uiState.importResult != null) {
            setExpanded(true)
        }
    }

    val badgeText =
        when {
            uiState.importResult != null -> stringResource(R.string.restore_done_badge)
            uiState.isImporting -> stringResource(R.string.restore_importing_badge)
            else -> null
        }
    val badgeColor = if (uiState.importResult != null) TempoSuccess else lastFmAccent

    ExpandableRestoreCard(
        title = stringResource(R.string.restore_lastfm_title),
        subtitle = stringResource(R.string.restore_lastfm_subtitle),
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
            uiState.importResult != null -> {
                LastFmImportComplete(
                    result = uiState.importResult!!,
                    onDone = onFinishImport,
                )
            }

            uiState.isImporting -> {
                LastFmImportProgress(
                    progress = importProgress,
                    onCancel = onCancelImport,
                )
            }

            uiState.showTierSelection && uiState.discoveryResult != null -> {
                LastFmTierSelection(
                    discovery = uiState.discoveryResult!!,
                    onSelectTier = onSelectTier,
                    onBack = onCancel,
                )
            }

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
                        text = stringResource(R.string.lastfm_discovering_short),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
            }

            else -> {
                LastFmUsernameInput(
                    username = username,
                    onUsernameChange = { newValue ->
                        username = newValue
                        if (uiState.error != null) onClearError()
                    },
                    apiKey = apiKey,
                    onApiKeyChange = { newValue ->
                        apiKey = newValue
                        if (uiState.error != null) onClearError()
                    },
                    hasApiKeySaved = uiState.hasApiKeySaved,
                    error = uiState.error,
                    onSubmit = { onUsernameSubmit(username.trim(), apiKey.trim().ifBlank { null }) },
                )
            }
        }
    }
}

@Composable
private fun LastFmUsernameInput(
    username: String,
    onUsernameChange: (String) -> Unit,
    apiKey: String,
    onApiKeyChange: (String) -> Unit,
    hasApiKeySaved: Boolean,
    error: String?,
    onSubmit: () -> Unit,
) {
    var apiKeyVisible by remember { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current
    val focusManager = LocalFocusManager.current
    val canSubmit = username.isNotBlank() && (apiKey.isNotBlank() || hasApiKeySaved)

    Column(modifier = Modifier.fillMaxWidth()) {
        val noticePrefix = stringResource(R.string.restore_lastfm_api_notice_prefix)
        val getKeyLabel = stringResource(R.string.restore_lastfm_api_get_key)
        val noticeSuffix = stringResource(R.string.restore_lastfm_api_notice_suffix)
        val noticeText =
            buildAnnotatedString {
                append(noticePrefix)
                withLink(
                    LinkAnnotation.Url(
                        url = LastFmApiKeyStorage.CREATE_API_KEY_URL,
                        styles =
                            TextLinkStyles(
                                style =
                                    SpanStyle(
                                        color = LastFmRed,
                                        fontWeight = FontWeight.SemiBold,
                                        textDecoration = TextDecoration.Underline,
                                    ),
                            ),
                        linkInteractionListener = {
                            runCatching { uriHandler.openUri(LastFmApiKeyStorage.CREATE_API_KEY_URL) }
                        },
                    ),
                ) {
                    append(getKeyLabel)
                }
                append(noticeSuffix)
            }

        Text(
            text = noticeText,
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
        )

        Spacer(modifier = Modifier.height(8.dp))

        OutlinedTextField(
            value = username,
            onValueChange = onUsernameChange,
            label = { Text(stringResource(R.string.restore_lastfm_username_label)) },
            placeholder = { Text(stringResource(R.string.restore_lastfm_username_placeholder), color = TextTertiary) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            keyboardActions =
                KeyboardActions(
                    onNext = { focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Down) },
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

        Spacer(modifier = Modifier.height(8.dp))

        OutlinedTextField(
            value = apiKey,
            onValueChange = onApiKeyChange,
            label = {
                Text(
                    if (hasApiKeySaved) {
                        stringResource(R.string.restore_lastfm_apikey_saved_label)
                    } else {
                        stringResource(R.string.restore_lastfm_apikey_label)
                    },
                )
            },
            placeholder = {
                Text(
                    if (hasApiKeySaved) {
                        stringResource(R.string.restore_lastfm_apikey_saved_placeholder)
                    } else {
                        stringResource(R.string.restore_lastfm_apikey_placeholder)
                    },
                    color = TextTertiary,
                )
            },
            singleLine = true,
            isError = error != null,
            supportingText =
                if (error != null) {
                    { Text(error, color = MaterialTheme.colorScheme.error) }
                } else {
                    null
                },
            visualTransformation =
                if (apiKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { apiKeyVisible = !apiKeyVisible }) {
                    Icon(
                        imageVector =
                            if (apiKeyVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                        contentDescription =
                            if (apiKeyVisible) {
                                stringResource(R.string.restore_lastfm_hide_key)
                            } else {
                                stringResource(R.string.restore_lastfm_show_key)
                            },
                        tint = TextSecondary,
                    )
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions =
                KeyboardActions(
                    onDone = { if (canSubmit) onSubmit() },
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

        Spacer(modifier = Modifier.height(10.dp))

        RestoreActionButton(
            text = stringResource(R.string.restore_lastfm_connect),
            onClick = onSubmit,
            containerColor = LastFmRed,
            contentColor = Color.White,
            enabled = canSubmit,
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
            text = stringResource(R.string.lastfm_welcome, discovery.username),
            style = MaterialTheme.typography.titleMedium,
            color = TextPrimary,
            fontWeight = FontWeight.Bold,
        )

        Text(
            text = stringResource(R.string.lastfm_total_scrobbles, numberFormat.format(discovery.totalScrobbles)),
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
        )

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = stringResource(R.string.lastfm_complete_history),
            style = MaterialTheme.typography.bodyMedium,
            color = TextPrimary,
        )
        Text(
            text = stringResource(R.string.restore_lastfm_choose_tracks),
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
        )

        Spacer(modifier = Modifier.height(12.dp))

        LastFmTierOption(
            name = stringResource(R.string.restore_lastfm_tier_quick),
            description = stringResource(R.string.restore_lastfm_tier_quick_desc),
            icon = Icons.Default.Bolt,
            isRecommended = false,
            onClick = { onSelectTier(LastFmImportService.Companion.Tiers.QUICK) },
        )

        Spacer(modifier = Modifier.height(8.dp))

        LastFmTierOption(
            name = stringResource(R.string.restore_lastfm_tier_standard),
            description = stringResource(R.string.restore_lastfm_tier_standard_desc),
            icon = Icons.Default.Star,
            isRecommended = true,
            onClick = { onSelectTier(LastFmImportService.Companion.Tiers.STANDARD) },
        )

        Spacer(modifier = Modifier.height(8.dp))

        LastFmTierOption(
            name = stringResource(R.string.restore_lastfm_tier_deep),
            description = stringResource(R.string.restore_lastfm_tier_deep_desc),
            icon = Icons.Default.BarChart,
            isRecommended = false,
            onClick = { onSelectTier(LastFmImportService.Companion.Tiers.DEEP) },
        )

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = stringResource(R.string.restore_lastfm_all_saved_note),
            style = MaterialTheme.typography.bodySmall,
            color = TextTertiary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(modifier = Modifier.height(6.dp))

        TextButton(
            onClick = onBack,
            modifier =
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .heightIn(min = 48.dp),
        ) {
            Text(
                text = stringResource(R.string.restore_lastfm_different_account),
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
                .heightIn(min = 48.dp)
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
                    text = stringResource(R.string.lastfm_recommended),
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

            is LastFmImportService.ImportProgress.Discovering ->
                ProgressData(0, "Discovering", 0, 0, 0, 0, false)

            is LastFmImportService.ImportProgress.ScanningFile ->
                ProgressData(0, "Scanning Export", 0, 0, 0, 0, false)

            is LastFmImportService.ImportProgress.Processing ->
                ProgressData(0, "Processing", 0, 0, 0, 0, false)

            is LastFmImportService.ImportProgress.RateLimited ->
                ProgressData(0, "Waiting for Last.fm rate limit...", 0, 0, 0, 0, false)

            else ->
                ProgressData(0, "Preparing", 0, 0, 0, 0, false)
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
                text = stringResource(R.string.lastfm_progress, numberFormat.format(progressData.current), numberFormat.format(progressData.total)),
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
        } else {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.lastfm_this_may_take),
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

        TextButton(
            onClick = onCancel,
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Text(
                text = stringResource(R.string.restore_cancel),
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
            uiState is SpotifyJsonImportUiState.Completed -> stringResource(R.string.restore_done_badge)
            uiState is SpotifyJsonImportUiState.Importing -> stringResource(R.string.restore_importing_badge)
            selectedUris.isNotEmpty() -> stringResource(R.string.restore_ready_badge, selectedUris.size)
            else -> null
        }
    val badgeColor = if (uiState is SpotifyJsonImportUiState.Completed) TempoSuccess else SpotifyGreen

    ExpandableRestoreCard(
        title = stringResource(R.string.restore_spotify_title),
        subtitle = stringResource(R.string.restore_spotify_subtitle),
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
                val hintPrefix = stringResource(R.string.restore_spotify_hint_prefix)
                val hintLink = stringResource(R.string.spotify_json_import_intro_link)
                val hintSuffix = stringResource(R.string.restore_spotify_hint_suffix)
                Text(
                    text =
                        buildAnnotatedString {
                            append(hintPrefix)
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
                                append(hintLink)
                            }
                            append(hintSuffix)
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )

                Spacer(modifier = Modifier.height(10.dp))

                RestoreGuideRow(
                    accent = SpotifyGreen,
                    onClick = { showGuide = true },
                )

                Spacer(modifier = Modifier.height(10.dp))

                if (selectedUris.isEmpty()) {
                    RestoreActionButton(
                        text = stringResource(R.string.restore_select_zip_json),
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
                            text = stringResource(R.string.restore_files_ready, selectedUris.size),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = SpotifyGreen,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = {
                                filePickerLauncher.launch(arrayOf("application/zip", "application/json", "text/plain", "*/*"))
                            },
                            modifier = Modifier.heightIn(min = 48.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.restore_change),
                                style = MaterialTheme.typography.labelMedium,
                                color = TextPrimary,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    RestoreActionButton(
                        text = stringResource(R.string.restore_start_import),
                        onClick = { onImport(selectedUris) },
                        containerColor = SpotifyGreen,
                        contentColor = TextOnAccent,
                    )
                }
            }

            is SpotifyJsonImportUiState.Importing -> {
                val preparing = stringResource(R.string.restore_preparing)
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
                            preparing to 0f
                        }
                    }

                RestoreProgressPanel(
                    message = message,
                    progress = progress,
                    accent = SpotifyGreen,
                    onCancel = onCancel,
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
                    primaryLabel = stringResource(R.string.restore_select_files),
                    onRetry = onReset,
                    onSelectFiles = {
                        selectedUris = emptyList()
                        onReset()
                        filePickerLauncher.launch(arrayOf("application/zip", "application/json", "text/plain", "*/*"))
                    },
                )
            }
        }

        if (showGuide) {
            SpotifyGuideDialog(onDismiss = { showGuide = false })
        }
    }
}

@Composable
private fun SpotifyGuideDialog(
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        TempoDialogSurface {
            TempoDialogIcon(
                icon = ImageVector.vectorResource(id = R.drawable.ic_spotify_mark),
                tint = SpotifyGreen,
            )
            Spacer(modifier = Modifier.height(16.dp))
            TempoDialogTitle(text = stringResource(R.string.spotify_guide_title))
            Spacer(modifier = Modifier.height(14.dp))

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
                                            color = SpotifyGreen,
                                            textDecoration = TextDecoration.Underline,
                                        ),
                                ),
                        ),
                    ) {
                        append(linkText)
                    }
                }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = step1,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    lineHeight = 19.sp,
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
                        lineHeight = 19.sp,
                    )
                }
            }

            Spacer(modifier = Modifier.height(22.dp))
            TempoDialogPrimaryButton(
                text = stringResource(R.string.spotify_guide_close),
                onClick = onDismiss,
                containerColor = SpotifyGreen,
                contentColor = TextOnAccent,
            )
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

    val badgeText =
        when {
            uiState is YouTubeMusicImportUiState.Completed -> stringResource(R.string.restore_done_badge)
            uiState is YouTubeMusicImportUiState.Importing -> stringResource(R.string.restore_importing_badge)
            else -> null
        }
    val badgeColor = if (uiState is YouTubeMusicImportUiState.Completed) TempoSuccess else YouTubeMusicRed

    ExpandableRestoreCard(
        title = stringResource(R.string.restore_youtube_title),
        subtitle = stringResource(R.string.restore_youtube_subtitle),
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
                val hintPrefix = stringResource(R.string.restore_youtube_hint_prefix)
                val hintLink = stringResource(R.string.youtube_import_intro_link)
                val hintSuffix = stringResource(R.string.restore_youtube_hint_suffix)
                Text(
                    text =
                        buildAnnotatedString {
                            append(hintPrefix)
                            withLink(
                                LinkAnnotation.Url(
                                    url = "https://takeout.google.com",
                                    styles =
                                        TextLinkStyles(
                                            style = SpanStyle(color = YouTubeMusicRed, textDecoration = TextDecoration.Underline),
                                        ),
                                ),
                            ) {
                                append(hintLink)
                            }
                            append(hintSuffix)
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
                    text = stringResource(R.string.restore_select_files),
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
                val preparing = stringResource(R.string.restore_preparing)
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
                            preparing to 0f
                        }
                    }

                RestoreProgressPanel(
                    message = message,
                    progress = progress,
                    accent = YouTubeMusicRed,
                    onCancel = onCancel,
                )
            }

            is YouTubeMusicImportUiState.Completed -> {
                val result = uiState.result
                RestoreCompletedPanel(
                    summary = "${numberFormat.format(result.tracksImported)} tracks, ${numberFormat.format(result.eventsCreated)} events",
                    accent = YouTubeMusicRed,
                    buttonContentColor = Color.White,
                    autoContinuing = false,
                    warnings = result.errors,
                    onContinue = onFinish,
                )
            }

            is YouTubeMusicImportUiState.Error -> {
                RestoreErrorPanel(
                    message = uiState.message,
                    accent = YouTubeMusicRed,
                    buttonContentColor = Color.White,
                    primaryLabel = stringResource(R.string.restore_select_files),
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

    val badgeText =
        when {
            uiState is AppleMusicImportUiState.Completed -> stringResource(R.string.restore_done_badge)
            uiState is AppleMusicImportUiState.Importing -> stringResource(R.string.restore_importing_badge)
            else -> null
        }
    val badgeColor = if (uiState is AppleMusicImportUiState.Completed) TempoSuccess else AppleMusicPink

    ExpandableRestoreCard(
        title = stringResource(R.string.restore_apple_title),
        subtitle = stringResource(R.string.restore_apple_subtitle),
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
                val hintPrefix = stringResource(R.string.restore_apple_hint_prefix)
                val hintLink = stringResource(R.string.apple_music_import_intro_link)
                val hintSuffix = stringResource(R.string.restore_apple_hint_suffix)
                Text(
                    text =
                        buildAnnotatedString {
                            append(hintPrefix)
                            withLink(
                                LinkAnnotation.Url(
                                    url = "https://privacy.apple.com",
                                    styles =
                                        TextLinkStyles(
                                            style = SpanStyle(color = AppleMusicPink, textDecoration = TextDecoration.Underline),
                                        ),
                                ),
                            ) {
                                append(hintLink)
                            }
                            append(hintSuffix)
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
                    text = stringResource(R.string.restore_select_file),
                    onClick = { filePickerLauncher.launch(APPLE_MUSIC_IMPORT_MIME_TYPES) },
                    containerColor = AppleMusicPink,
                    contentColor = Color.White,
                    icon = Icons.Rounded.FolderOpen,
                )
            }

            is AppleMusicImportUiState.Importing -> {
                val preparing = stringResource(R.string.restore_preparing)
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
                            preparing to 0f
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
                    autoContinuing = false,
                    onContinue = onFinish,
                )
            }

            is AppleMusicImportUiState.Error -> {
                RestoreErrorPanel(
                    message = localizedAppleMusicErrorMessage(uiState.message),
                    accent = AppleMusicPink,
                    buttonContentColor = Color.White,
                    primaryLabel = stringResource(R.string.restore_select_file),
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
