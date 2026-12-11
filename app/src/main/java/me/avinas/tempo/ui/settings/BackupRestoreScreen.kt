package me.avinas.tempo.ui.settings

import android.app.Activity
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import me.avinas.tempo.R
import me.avinas.tempo.data.drive.BackupInterval
import me.avinas.tempo.data.drive.BackupSettings
import me.avinas.tempo.data.drive.DriveBackupInfo
import me.avinas.tempo.data.drive.GoogleAccount
import me.avinas.tempo.data.importexport.ImportConflictStrategy
import me.avinas.tempo.data.importexport.ImportExportResult
import me.avinas.tempo.ui.components.CachedAsyncImage
import me.avinas.tempo.ui.components.TempoDialogBody
import me.avinas.tempo.ui.components.TempoDialogButtonRow
import me.avinas.tempo.ui.components.TempoDialogIcon
import me.avinas.tempo.ui.components.TempoDialogPrimaryButton
import me.avinas.tempo.ui.components.TempoDialogSecondaryButton
import me.avinas.tempo.ui.components.TempoDialogSurface
import me.avinas.tempo.ui.components.TempoDialogTitle
import me.avinas.tempo.ui.components.TempoDropdownMenu
import me.avinas.tempo.ui.components.TempoDropdownMenuItem
import me.avinas.tempo.ui.components.TempoSnackbar
import me.avinas.tempo.ui.design.ButtonTone
import me.avinas.tempo.ui.design.FieldIconButton
import me.avinas.tempo.ui.design.GhostButton
import me.avinas.tempo.ui.design.GroupStack
import me.avinas.tempo.ui.design.HeroCard
import me.avinas.tempo.ui.design.Notice
import me.avinas.tempo.ui.design.RowButton
import me.avinas.tempo.ui.design.RowGroup
import me.avinas.tempo.ui.design.SettingsPageScaffold
import me.avinas.tempo.ui.design.SettingsRow
import me.avinas.tempo.ui.design.StatColumn
import me.avinas.tempo.ui.design.SwitchRow
import me.avinas.tempo.ui.design.TempoProgressBar
import me.avinas.tempo.ui.design.TempoSpinner
import me.avinas.tempo.ui.design.TempoType
import me.avinas.tempo.ui.theme.Tempo
import me.avinas.tempo.utils.FormatUtils.formatBytes
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Dedicated Backup & Restore screen with Google Drive integration.
 */
@Composable
fun BackupRestoreScreen(
    onNavigateBack: () -> Unit,
    viewModel: BackupRestoreViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val importExportProgress by viewModel.importExportProgress.collectAsState()
    val importExportResult by viewModel.importExportResult.collectAsState()
    val conflictDialogUri by viewModel.showConflictDialog.collectAsState()
    
    val scope = rememberCoroutineScope()
    
    // Google Drive states
    val googleAccount by viewModel.googleAccount.collectAsState()
    val isSignedIn by viewModel.isSignedIn.collectAsState()
    val driveBackups by viewModel.driveBackups.collectAsState()
    val backupSettings by viewModel.backupSettings.collectAsState()
    val driveOperation by viewModel.driveOperation.collectAsState()
    val driveRestoreDialog by viewModel.showDriveRestoreDialog.collectAsState()
    
    val snackbarHostState = remember { SnackbarHostState() }
    
    // Get Activity context for Credential Manager
    val context = LocalContext.current
    val activity = context as? Activity
    
    // Track if we've shown the activity error to avoid spamming
    var activityErrorShown by remember { mutableStateOf(false) }

    // A backup/restore runs on an application scope and survives this screen,
    // but blocking back while one is active prevents the user from accidentally
    // leaving in the middle of a long operation with no visible progress.
    val isOperationActive = driveOperation is DriveOperationState.Downloading ||
        driveOperation is DriveOperationState.Restoring ||
        driveOperation is DriveOperationState.Uploading ||
        importExportProgress != null
    BackHandler(enabled = isOperationActive) { }
    // Handle sign-in request from ViewModel
    val signInRequested by viewModel.signInRequested.collectAsState()
    val consentRequested by viewModel.consentRequested.collectAsState()
    
    // Consent Flow Launcher
    val consentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        viewModel.onConsentComplete(result.resultCode == Activity.RESULT_OK)
    }
    
    // Bridge Activity context for sign-in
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

    
    // File picker for import (ZIP)
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let { viewModel.startImport(it) }
    }
    
    // File creator for export (ZIP)
    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri: Uri? ->
        uri?.let { viewModel.exportData(it) }
    }
    
    // Show result snackbar after successful import/restore
    LaunchedEffect(importExportResult) {
        importExportResult?.let { result ->
            when (result) {
                is ImportExportResult.Success -> {
                    val imageText = if (result.imagesCount > 0) " and ${result.imagesCount} images" else ""
                    snackbarHostState.showSnackbar(
                        "Successfully processed ${result.totalRecords} records$imageText"
                    )
                }
                is ImportExportResult.Error -> {
                    snackbarHostState.showSnackbar(result.message)
                }
            }
            viewModel.clearImportExportResult()
        }
    }
    
    // Show Drive operation results
    LaunchedEffect(driveOperation) {
        when (val op = driveOperation) {
            is DriveOperationState.Success -> {
                snackbarHostState.showSnackbar(op.message)
                viewModel.clearDriveOperation()
            }
            is DriveOperationState.Error -> {
                snackbarHostState.showSnackbar(op.message)
                viewModel.clearDriveOperation()
            }
            else -> {}
        }
    }
    
    BackupRestoreContent(
        uiState = uiState,
        isSignedIn = isSignedIn,
        googleAccount = googleAccount,
        driveBackups = driveBackups,
        backupSettings = backupSettings,
        driveOperation = driveOperation,
        isOperationActive = isOperationActive,
        snackbarHostState = snackbarHostState,
        onBack = onNavigateBack,
        onSignIn = viewModel::requestSignIn,
        onSignOut = viewModel::signOut,
        onBackupNow = viewModel::backupToDrive,
        onRestore = viewModel::startDriveRestore,
        onDelete = viewModel::deleteDriveBackup,
        onRefresh = viewModel::loadDriveBackups,
        onSetInterval = viewModel::setBackupInterval,
        onSetWifiOnly = viewModel::setWifiOnly,
        onToggleLocalImages = viewModel::toggleIncludeLocalImages,
        onChooseFolder = viewModel::chooseLocalBackupFolder,
        onExport = { exportLauncher.launch("tempo_backup_${System.currentTimeMillis()}.zip") },
        onImport = {
            importLauncher.launch(
                arrayOf("application/zip", "application/x-zip", "application/x-zip-compressed", "application/octet-stream"),
            )
        },
    )

    importExportProgress?.let { progress -> ImportProgressDialog(progress = progress) }

    conflictDialogUri?.let { uri ->
        ImportConflictDialog(
            onReplace = { viewModel.importData(uri, ImportConflictStrategy.REPLACE) },
            onSkip = { viewModel.importData(uri, ImportConflictStrategy.SKIP) },
            onCancel = { viewModel.cancelImport() },
        )
    }

    driveRestoreDialog?.let { backup ->
        Dialog(onDismissRequest = { viewModel.cancelDriveRestore() }) {
            TempoDialogSurface {
                TempoDialogIcon(icon = Icons.Rounded.CloudDownload, tint = Tempo.colors.accent)
                Spacer(Modifier.height(14.dp))
                TempoDialogTitle("Restore from Cloud")
                Spacer(Modifier.height(8.dp))
                TempoDialogBody(
                    buildString {
                        append("Restore backup from ${formatDate(backup.createdAt)}?")
                        append("\nSize: ${formatBytes(backup.sizeBytes)}")
                        if (backup.appVersion != null) append("\nApp version: ${backup.appVersion}")
                        append("\n\nHow should duplicates be handled?")
                    },
                )
                Spacer(Modifier.height(22.dp))
                TempoDialogPrimaryButton("Replace Existing", { viewModel.restoreFromDrive(backup, ImportConflictStrategy.REPLACE) })
                Spacer(Modifier.height(8.dp))
                TempoDialogSecondaryButton("Skip Duplicates", { viewModel.restoreFromDrive(backup, ImportConflictStrategy.SKIP) })
                Spacer(Modifier.height(4.dp))
                GhostButton("Cancel", { viewModel.cancelDriveRestore() }, color = Tempo.colors.textTertiary)
            }
        }
    }

    when (val op = driveOperation) {
        is DriveOperationState.SigningIn -> OperationDialog("Signing in...", null)
        is DriveOperationState.Loading -> OperationDialog("Loading...", null)
        is DriveOperationState.Restoring -> OperationDialog("Restoring...", null)
        is DriveOperationState.Uploading -> OperationDialog("Uploading to Google Drive...", op.progress)
        is DriveOperationState.Downloading -> OperationDialog("Downloading from Google Drive...", op.progress)
        else -> {}
    }
}

@Composable
internal fun BackupRestoreContent(
    uiState: BackupRestoreUiState,
    isSignedIn: Boolean,
    googleAccount: GoogleAccount?,
    driveBackups: List<DriveBackupInfo>,
    backupSettings: BackupSettings,
    driveOperation: DriveOperationState,
    isOperationActive: Boolean,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onBackupNow: () -> Unit,
    onRestore: (DriveBackupInfo) -> Unit,
    onDelete: (DriveBackupInfo) -> Unit,
    onRefresh: () -> Unit,
    onSetInterval: (BackupInterval) -> Unit,
    onSetWifiOnly: (Boolean) -> Unit,
    onToggleLocalImages: (Boolean) -> Unit,
    onChooseFolder: () -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
) {
    SettingsPageScaffold(
        title = stringResource(R.string.settings_backup_restore),
        onBack = onBack,
        backEnabled = !isOperationActive,
        snackbarHost = { SnackbarHost(snackbarHostState) { TempoSnackbar(it) } },
    ) {
        GroupStack {
            if (backupSettings.lastBackupStatus == me.avinas.tempo.data.drive.BackupStatus.FAILED) {
                Notice(
                    icon = Icons.Rounded.CloudUpload,
                    tone = me.avinas.tempo.ui.design.NoticeTone.Warning,
                    text = stringResource(R.string.ln_backup_failed),
                )
            }

            DataOverviewSection(uiState)

            GoogleDriveSection(
                isSignedIn = isSignedIn,
                googleAccount = googleAccount,
                backupSettings = backupSettings,
                driveOperation = driveOperation,
                onSignIn = onSignIn,
                onSignOut = onSignOut,
                onBackupNow = onBackupNow,
            )

            if (isSignedIn && driveBackups.isNotEmpty()) {
                DriveHistorySection(
                    driveBackups = driveBackups,
                    onRestore = onRestore,
                    onDelete = onDelete,
                    onRefresh = onRefresh,
                )
            }

            AutomaticBackupSection(
                backupSettings = backupSettings,
                onSetInterval = onSetInterval,
                onSetWifiOnly = onSetWifiOnly,
                onChooseFolder = onChooseFolder,
            )

            LocalBackupSection(
                uiState = uiState,
                onToggleLocalImages = onToggleLocalImages,
                onExport = onExport,
                onImport = onImport,
            )

            Notice(
                icon = Icons.Rounded.Info,
                text = "Google Drive backups are stored in your Drive account. Only the 5 most recent backups are kept. " +
                    "Album art from streaming services will be re-downloaded; local album art is only included if toggled on.",
            )
        }
    }
}

/** A modal that blocks while a Drive operation runs: a bar when its progress is known, a spinner when not. */
@Composable
private fun OperationDialog(title: String, progress: Float?) {
    val c = Tempo.colors
    Dialog(onDismissRequest = {}) {
        TempoDialogSurface {
            TempoDialogTitle(title)
            Spacer(Modifier.height(20.dp))
            if (progress == null) {
                TempoSpinner(size = 28.dp)
            } else {
                TempoProgressBar(progress = progress, height = 6.dp)
                Spacer(Modifier.height(8.dp))
                Text("${(progress * 100).toInt()}%", style = TempoType.captionNum, color = c.textTertiary)
            }
        }
    }
}

@Composable
private fun DataOverviewSection(uiState: BackupRestoreUiState) {
    HeroCard {
        if (uiState.isLoading) {
            Box(Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.Center) { TempoSpinner() }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                StatColumn(formatCount(uiState.trackCount), stringResource(R.string.backup_restore_tracks_label), Modifier.weight(1f))
                StatColumn(formatCount(uiState.artistCount), stringResource(R.string.backup_restore_artists_label), Modifier.weight(1f))
                StatColumn(formatCount(uiState.eventCount), stringResource(R.string.backup_restore_plays_label), Modifier.weight(1f))
                StatColumn(formatCount(uiState.localImageCount), stringResource(R.string.backup_restore_images_label), Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun GoogleDriveSection(
    isSignedIn: Boolean,
    googleAccount: GoogleAccount?,
    backupSettings: BackupSettings,
    driveOperation: DriveOperationState,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onBackupNow: () -> Unit,
) {
    val c = Tempo.colors
    RowGroup(label = "Google Drive") {
        Divider()
        if (!isSignedIn) {
            SettingsRow(
                title = "Connect Google Account",
                subtitle = "Back up your data to Google Drive",
                icon = Icons.Rounded.Cloud,
                onClick = onSignIn,
            )
        } else {
            SettingsRow(
                title = googleAccount?.displayName ?: "Google Account",
                subtitle = googleAccount?.email ?: "",
                leading = {
                    if (googleAccount?.photoUrl != null) {
                        CachedAsyncImage(
                            imageUrl = googleAccount.photoUrl.toString(),
                            contentDescription = "Profile",
                            modifier = Modifier.size(36.dp).clip(CircleShape),
                            contentScale = ContentScale.Crop,
                        )
                    } else {
                        Box(Modifier.size(36.dp).clip(CircleShape).background(c.surface3), contentAlignment = Alignment.Center) {
                            Text(googleAccount?.email?.firstOrNull()?.uppercase() ?: "G", style = TempoType.bodyStrong, color = c.textPrimary)
                        }
                    }
                },
                showChevron = false,
                trailing = { GhostButton("Sign Out", onSignOut, color = c.textSecondary) },
            )
            Divider()
            SettingsRow(
                title = "Backup to Drive",
                subtitle = backupSettings.lastBackupTime?.let { "Last backup: ${formatRelativeTime(it)}" },
                icon = Icons.Rounded.CloudUpload,
                showChevron = false,
                trailing = {
                    RowButton(
                        text = "Backup Now",
                        onClick = onBackupNow,
                        tone = ButtonTone.Primary,
                        enabled = !driveOperation.isBusy && backupSettings.isGoogleDriveEnabled,
                    )
                },
            )
        }
    }
}

@Composable
private fun DriveHistorySection(
    driveBackups: List<DriveBackupInfo>,
    onRestore: (DriveBackupInfo) -> Unit,
    onDelete: (DriveBackupInfo) -> Unit,
    onRefresh: () -> Unit,
) {
    val c = Tempo.colors
    RowGroup(label = "Backup History (${driveBackups.size})") {
        driveBackups.forEach { backup ->
            Divider()
            SettingsRow(
                title = formatDate(backup.createdAt),
                subtitle = buildString {
                    append(formatBytes(backup.sizeBytes))
                    if (backup.deviceName != null) append(" • ${backup.deviceName}")
                },
                showChevron = false,
                trailing = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FieldIconButton(Icons.Rounded.CloudDownload, "Restore", { onRestore(backup) })
                        FieldIconButton(Icons.Rounded.DeleteOutline, "Delete", { onDelete(backup) })
                    }
                },
            )
        }
        Divider()
        SettingsRow(
            title = "Refresh",
            icon = Icons.Rounded.Refresh,
            showChevron = false,
            onClick = onRefresh,
        )
    }
}

@Composable
private fun AutomaticBackupSection(
    backupSettings: BackupSettings,
    onSetInterval: (BackupInterval) -> Unit,
    onSetWifiOnly: (Boolean) -> Unit,
    onChooseFolder: () -> Unit,
) {
    var intervalExpanded by remember { mutableStateOf(false) }
    RowGroup(label = "Automatic Backups") {
        Divider()
        Box {
            SettingsRow(
                title = "Auto-backup",
                icon = Icons.Rounded.Schedule,
                value = backupSettings.backupInterval.displayName,
                onClick = { intervalExpanded = true },
            )
            TempoDropdownMenu(
                expanded = intervalExpanded,
                onDismissRequest = { intervalExpanded = false },
            ) {
                BackupInterval.entries.forEach { interval ->
                    TempoDropdownMenuItem(
                        title = interval.displayName,
                        onClick = {
                            onSetInterval(interval)
                            intervalExpanded = false
                        },
                        isSelected = backupSettings.backupInterval == interval,
                    )
                }
            }
        }
        Divider()
        SettingsRow(
            title = "Automatic backup folder",
            subtitle = "Choose or change where scheduled device backups are saved",
            icon = Icons.Rounded.FolderOpen,
            showChevron = false,
            trailing = { RowButton("Choose folder", onChooseFolder) },
        )
        Divider()
        SwitchRow(
            icon = Icons.Rounded.Wifi,
            title = "Drive on Wi-Fi only",
            subtitle = "Device backups still run offline; only the Google Drive upload waits for Wi-Fi",
            checked = backupSettings.wifiOnly,
            onCheckedChange = onSetWifiOnly,
        )
    }
}

@Composable
private fun LocalBackupSection(
    uiState: BackupRestoreUiState,
    onToggleLocalImages: (Boolean) -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
) {
    RowGroup(label = stringResource(R.string.backup_restore_local_backup_header)) {
        Divider()
        SwitchRow(
            icon = Icons.Rounded.Image,
            title = stringResource(R.string.backup_restore_include_local_images),
            subtitle = if (uiState.localImageCount > 0) {
                stringResource(R.string.backup_restore_local_images_desc, uiState.localImageCount, uiState.localImageSizeFormatted)
            } else {
                stringResource(R.string.backup_restore_no_local_images)
            },
            checked = uiState.includeLocalImages,
            onCheckedChange = onToggleLocalImages,
        )
        Divider()
        SettingsRow(
            title = stringResource(R.string.backup_restore_export_device),
            subtitle = stringResource(R.string.backup_restore_estimated_size, uiState.estimatedExportSizeFormatted),
            icon = Icons.Rounded.Save,
            showChevron = false,
            trailing = { RowButton(stringResource(R.string.backup_restore_export_button), onExport, tone = ButtonTone.Primary) },
        )
        Divider()
        SettingsRow(
            title = stringResource(R.string.backup_restore_import_device),
            subtitle = stringResource(R.string.backup_restore_import_file_desc),
            icon = Icons.Rounded.FolderOpen,
            showChevron = false,
            trailing = { RowButton(stringResource(R.string.backup_restore_import_button), onImport) },
        )
    }
}

private fun formatCount(count: Int): String {
    return when {
        count >= 1000 -> String.format(java.util.Locale.US, "%.1fK", count / 1000.0)
        else -> count.toString()
    }
}

private fun formatDate(timestamp: Long): String {
    val sdf = SimpleDateFormat("MMM d, yyyy 'at' h:mm a", Locale.getDefault())
    return sdf.format(Date(timestamp))
}

private fun formatRelativeTime(timestamp: Long): String {
    val now = System.currentTimeMillis()
    val diff = now - timestamp
    
    return when {
        diff < 60_000 -> "Just now"
        diff < 3_600_000 -> "${diff / 60_000} min ago"
        diff < 86_400_000 -> (diff / 3_600_000).let { if (it == 1L) "1 hour ago" else "$it hours ago" }
        diff < 604_800_000 -> (diff / 86_400_000).let { if (it == 1L) "Yesterday" else "$it days ago" }
        else -> formatDate(timestamp)
    }
}
