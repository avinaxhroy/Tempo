package me.avinas.tempo.ui.settings

import android.app.Application
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import me.avinas.tempo.data.InstalledApp
import me.avinas.tempo.data.local.entities.AppPreference
import me.avinas.tempo.ui.design.RedesignAppearances
import me.avinas.tempo.ui.design.RedesignTestHost
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Full-screen settings routes, stateless. Images: `liner_settings_screen_*.png`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h1500dp-xxhdpi", application = Application::class)
class SettingsScreensScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun supportedApps() {
        val state = AppPreferenceUiState(
            preinstalledApps = listOf(
                AppPreference("com.spotify.music", "Spotify", isEnabled = true),
                AppPreference("com.google.android.apps.youtube.music", "YouTube Music", isEnabled = true),
                AppPreference("com.apple.android.music", "Apple Music", isEnabled = false),
                AppPreference("deezer.android.app", "Deezer", isEnabled = true),
            ),
            userAddedApps = listOf(AppPreference("org.example.player", "Example Player", isEnabled = true, isUserAdded = true)),
            blockedApps = listOf(AppPreference("com.example.video", "Video Hub", isEnabled = false, isBlocked = true)),
            detectedApps = listOf(DetectedAppUi("com.example.podcast", "Pod Player", "Episode 12", 3)),
            neverTrackedApps = listOf(InstalledApp("com.example.recorder", "Voice Recorder")),
            installedPackageNames = setOf("com.spotify.music", "com.google.android.apps.youtube.music", "org.example.player"),
            isLoading = false,
        )
        compose.setContent {
            RedesignTestHost(RedesignAppearances.first().second, "apps") {
                SupportedAppsContent(
                    uiState = state,
                    summaryFor = { "Limit: 20m 00s" },
                    onNavigateBack = {}, onAdd = {}, onSearch = {}, onToggle = { _, _ -> }, onDuration = {},
                    onBlock = {}, onUnblock = {}, onRemove = {}, onAllow = {}, onAllowDetected = {},
                )
            }
        }
        compose.onNodeWithTag("apps").captureRoboImage("build/outputs/roborazzi/liner_settings_screen_supported_apps.png")
    }

    @Test
    fun backgroundProtection() {
        compose.setContent {
            RedesignTestHost(RedesignAppearances.first().second, "bg") {
                BackgroundProtectionContent(
                    vendor = me.avinas.tempo.utils.OemBackgroundHelper.OemVendor.SAMSUNG,
                    osName = "Samsung Galaxy S23",
                    autostartState = me.avinas.tempo.utils.OemBackgroundHelper.AutostartState.UNKNOWN,
                    notificationAccessGranted = true,
                    listenerConnected = false,
                    isReconnecting = false,
                    batteryExempt = false,
                    backgroundRestricted = false,
                    onBack = {},
                    onListenerAction = {},
                )
            }
        }
        compose.onNodeWithTag("bg").captureRoboImage("build/outputs/roborazzi/liner_settings_screen_background.png")
    }

    @Test
    fun backup() {
        val now = System.currentTimeMillis()
        compose.setContent {
            RedesignTestHost(RedesignAppearances.first().second, "backup") {
                BackupRestoreContent(
                    uiState = BackupRestoreUiState(isLoading = false, trackCount = 2481, artistCount = 640, eventCount = 18230, localImageCount = 12, localImageSizeBytes = 4_200_000, estimatedExportSizeBytes = 31_000_000),
                    isSignedIn = true,
                    googleAccount = me.avinas.tempo.data.drive.GoogleAccount("avi@example.com", "Avinash", null),
                    driveBackups = listOf(
                        me.avinas.tempo.data.drive.DriveBackupInfo("1", "a.zip", now - 86_400_000, 12_400_000, "4.8.44", "Pixel 8"),
                        me.avinas.tempo.data.drive.DriveBackupInfo("2", "b.zip", now - 9 * 86_400_000, 11_900_000, "4.8.39", "Pixel 8"),
                    ),
                    backupSettings = me.avinas.tempo.data.drive.BackupSettings(isGoogleDriveEnabled = true, lastBackupTime = now - 86_400_000, lastBackupStatus = me.avinas.tempo.data.drive.BackupStatus.FAILED),
                    driveOperation = DriveOperationState.Idle,
                    isOperationActive = false,
                    snackbarHostState = androidx.compose.material3.SnackbarHostState(),
                    onBack = {}, onSignIn = {}, onSignOut = {}, onBackupNow = {}, onRestore = {}, onDelete = {}, onRefresh = {},
                    onSetInterval = {}, onSetWifiOnly = {}, onToggleLocalImages = {}, onChooseFolder = {}, onExport = {}, onImport = {},
                )
            }
        }
        compose.onNodeWithTag("backup").captureRoboImage("build/outputs/roborazzi/liner_settings_screen_backup.png")
    }

    @Test
    fun enrichment() {
        compose.setContent {
            RedesignTestHost(RedesignAppearances.first().second, "enrich") {
                EnrichmentReportContent(
                    stats = EnrichmentReportViewModel.Stats(totalTracks = 2481, enriched = 1900, pending = 120, failed = 40, skipped = 11, notFound = 410, notQueued = 0, withAlbumArt = 2210),
                    progress = EnrichmentReportViewModel.BulkProgress(),
                    blockedNotFound = 55,
                    onBack = {}, onStart = {}, onCancel = {},
                )
            }
        }
        compose.onNodeWithTag("enrich").captureRoboImage("build/outputs/roborazzi/liner_settings_screen_enrichment.png")
    }

    @Test
    fun diagnostics() {
        compose.setContent {
            RedesignTestHost(RedesignAppearances.first().second, "diag") {
                YourDataContent(
                    uiState = DiagnosticsUiState(isLoading = false, report = "Tempo 4.8.44\nDB v61\nListener: connected\nTracks: 2481", analyticsConfigured = true, analyticsEnabled = true),
                    onBack = {}, onRefresh = {},
                )
            }
        }
        compose.onNodeWithTag("diag").captureRoboImage("build/outputs/roborazzi/liner_settings_screen_diagnostics.png")
    }

    private fun desktop(tag: String, state: me.avinas.tempo.ui.desktop.DesktopLinkUiState) {
        compose.setContent {
            RedesignTestHost(RedesignAppearances.first().second, tag) {
                me.avinas.tempo.ui.desktop.DesktopLinkContent(
                    uiState = state,
                    context = androidx.compose.ui.platform.LocalContext.current,
                    onBack = {}, onScanClick = {}, onGenerateQuickConnect = {}, onManualConnect = { _, _, _ -> }, onDisconnect = {},
                )
            }
        }
        compose.onNodeWithTag(tag).captureRoboImage("build/outputs/roborazzi/liner_settings_screen_$tag.png")
    }

    private val endpoints = listOf(
        me.avinas.tempo.desktop.LocalEndpoint("192.168.1.24", "wlan0", me.avinas.tempo.desktop.LocalTransportKind.WIFI, 1),
        me.avinas.tempo.desktop.LocalEndpoint("192.168.42.129", "rndis0", me.avinas.tempo.desktop.LocalTransportKind.USB_TETHER, 2),
    )

    @Test
    fun desktopUnpaired() = desktop(
        "desktop_unpaired",
        me.avinas.tempo.ui.desktop.DesktopLinkUiState(
            phase = me.avinas.tempo.ui.desktop.PairingPhase.UNPAIRED, isServerRunning = true,
            phoneIp = "192.168.1.24", localEndpoints = endpoints, quickConnectCode = "TEMPO-8F2A-91C4-7D10",
        ),
    )

    @Test
    fun desktopPaired() = desktop(
        "desktop_paired",
        me.avinas.tempo.ui.desktop.DesktopLinkUiState(
            phase = me.avinas.tempo.ui.desktop.PairingPhase.PAIRED, isServerRunning = true, phoneIp = "192.168.1.24",
            localEndpoints = endpoints, shortPairCode = "4821", connectedClientsCount = 1, decryptedTokenPreview = "a9f3c1e7b2d84f60",
            session = me.avinas.tempo.data.local.entities.DesktopPairingSession(id = "1", authToken = "x", deviceName = "Avi MacBook", pairedAtMs = 0L, lastSeenMs = System.currentTimeMillis()),
            desktopStats = me.avinas.tempo.ui.desktop.DesktopStats(
                totalPlays = 812, totalListeningTimeMs = 190 * 3_600_000L, last7DaysPlays = 64, last7DaysListeningTimeMs = 14 * 3_600_000L,
                topArtist = "Radiohead", topTrack = "Everything In Its Right Place", topTrackArtist = "Radiohead",
                sourceBreakdown = listOf(me.avinas.tempo.data.local.dao.ListeningEventDao.SourceCount("desktop:chrome", 700), me.avinas.tempo.data.local.dao.ListeningEventDao.SourceCount("desktop:spotify", 112)),
            ),
        ),
    )

    private fun lastFm(tag: String, content: @androidx.compose.runtime.Composable () -> Unit) {
        compose.setContent {
            RedesignTestHost(RedesignAppearances.first().second, tag) {
                val icon = androidx.compose.ui.graphics.vector.ImageVector.vectorResource(me.avinas.tempo.R.drawable.ic_lastfm)
                me.avinas.tempo.ui.components.importflow.ImportScreenScaffold(title = "Last.fm import", serviceIcon = icon, onNavigateBack = {}) { content() }
            }
        }
        compose.onNodeWithTag(tag).captureRoboImage("build/outputs/roborazzi/liner_settings_screen_$tag.png")
    }

    @Test
    fun lastFmConnect() = lastFm("lastfm_connect") {
        me.avinas.tempo.ui.lastfm.UsernameInputContent(
            serviceIcon = androidx.compose.ui.graphics.vector.ImageVector.vectorResource(me.avinas.tempo.R.drawable.ic_lastfm),
            hasApiKeySaved = false, error = null, resumableImport = null,
            onSubmit = { _, _ -> }, onResumeImport = {}, onImportExportFile = {}, onClearError = {},
        )
    }

    @Test
    fun lastFmTiers() = lastFm("lastfm_tiers") {
        me.avinas.tempo.ui.lastfm.TierSelectionContent(
            discovery = me.avinas.tempo.data.lastfm.LastFmImportService.DiscoveryResult("avi", 48210, null, null, null, 3200, 410),
            onSelectTier = {}, onBack = {},
        )
    }

    @Test
    fun lastFmConnected() = lastFm("lastfm_connected") {
        me.avinas.tempo.ui.lastfm.ConnectedContent(
            username = "avi", syncFrequency = "DAILY", hasApiKeySaved = true, apiKeyRevision = 0, isSavingApiKey = false,
            isSyncing = false, lastSyncResult = "Synced 42 new plays", resumableImport = null, error = null,
            onSyncNow = {}, onSaveApiKey = {}, onClearApiKey = {}, onResumeImport = {}, onImportExportFile = {},
            onSetFrequency = {}, onRequestDisconnect = {}, onClearError = {},
        )
    }

    private fun listenBrainz(tag: String, content: @androidx.compose.runtime.Composable () -> Unit) {
        compose.setContent {
            RedesignTestHost(RedesignAppearances.first().second, tag) {
                val icon = androidx.compose.ui.graphics.vector.ImageVector.vectorResource(me.avinas.tempo.R.drawable.ic_import_listenbrainz)
                me.avinas.tempo.ui.components.importflow.ImportScreenScaffold(title = "ListenBrainz", serviceIcon = icon, onNavigateBack = {}) { content() }
            }
        }
        compose.onNodeWithTag(tag).captureRoboImage("build/outputs/roborazzi/liner_settings_screen_$tag.png")
    }

    @Test
    fun listenBrainzConnect() = listenBrainz("lb_connect") {
        val icon = androidx.compose.ui.graphics.vector.ImageVector.vectorResource(me.avinas.tempo.R.drawable.ic_import_listenbrainz)
        androidx.compose.foundation.layout.Column {
            me.avinas.tempo.ui.listenbrainz.ApiConnectCard(serviceIcon = icon, initialUsername = "", onDiscover = { _, _ -> })
            androidx.compose.foundation.layout.Spacer(Modifier.androidx_height14())
            me.avinas.tempo.ui.listenbrainz.ExportFileImportCard(
                isStaging = false, selectedFileName = null, selectedTierName = "STANDARD", onSelectTierName = {},
                onPickFile = {}, onClearFile = {}, onStartImport = {},
            )
        }
    }

    @Test
    fun listenBrainzTiers() = listenBrainz("lb_tiers") {
        me.avinas.tempo.ui.listenbrainz.TierSelectionCard(
            discovery = me.avinas.tempo.data.listenbrainz.ListenBrainzImportService.DiscoveryResult(
                "avi", 142_000L, null, true, me.avinas.tempo.data.listenbrainz.ListenBrainzImportService.Companion.Tiers.STANDARD,
            ),
            onSelectTier = {}, onUseExportFile = {},
        )
    }

    @Test
    fun listenBrainzConnected() = listenBrainz("lb_connected") {
        me.avinas.tempo.ui.listenbrainz.ConnectedAccountCard(
            uiState = me.avinas.tempo.ui.listenbrainz.ListenBrainzUiState(isConnected = true, username = "avi", syncFrequency = "WEEKLY", hasTokenSaved = true, lastSyncResult = "Synced 18 new listens"),
            onSyncNow = {}, onSyncFrequencyChange = {}, onReimportApi = {}, onImportExportFile = {}, onClearToken = {}, onDisconnect = {},
        )
    }

    private fun dialog(tag: String, content: @androidx.compose.runtime.Composable () -> Unit) {
        compose.setContent {
            RedesignTestHost(RedesignAppearances.first().second, tag) {
                androidx.compose.foundation.layout.Column(Modifier.androidx_pad()) { content() }
            }
        }
        compose.onNodeWithTag(tag).captureRoboImage("build/outputs/roborazzi/liner_settings_dialog_$tag.png")
    }

    @Test
    fun dialogClearData() = dialog("clear") {
        me.avinas.tempo.ui.components.TempoDialogSurface {
            me.avinas.tempo.ui.components.TempoDialogIcon(icon = me.avinas.tempo.ui.components.TempoIcons.Trash, tint = me.avinas.tempo.ui.theme.Tempo.colors.negative)
            me.avinas.tempo.ui.components.TempoDialogTitle("Clear all data?")
            me.avinas.tempo.ui.components.TempoDialogBody("This permanently deletes your listening history and preferences.")
            me.avinas.tempo.ui.components.TempoDialogPrimaryButton("Back up first", {})
            me.avinas.tempo.ui.components.TempoDialogDangerButton("Clear everything", {})
            me.avinas.tempo.ui.components.TempoDialogSecondaryButton("Cancel", {})
        }
    }

    @Test
    fun dialogOverrides() = dialog("overrides") {
        ContentOverridesDialogContent(rules = emptyList(), onAdd = { _, _, _ -> }, onDelete = {}, onDismiss = {})
    }
}


private fun Modifier.androidx_pad(): Modifier = this.then(Modifier.padding(16.dp))
private fun Modifier.androidx_height14(): Modifier = this.then(Modifier.height(14.dp))
