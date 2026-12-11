package me.avinas.tempo.ui.onboarding

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.github.takahirom.roborazzi.captureRoboImage
import me.avinas.tempo.data.applemusic.AppleMusicImportService
import me.avinas.tempo.data.drive.DriveBackupInfo
import me.avinas.tempo.data.lastfm.LastFmImportService
import me.avinas.tempo.data.spotify.SpotifyJsonImportService
import me.avinas.tempo.data.youtube.YouTubeMusicImportService
import me.avinas.tempo.ui.applemusic.AppleMusicImportUiState
import me.avinas.tempo.ui.lastfm.LastFmUiState
import me.avinas.tempo.ui.settings.DriveOperationState
import me.avinas.tempo.ui.spotify.SpotifyJsonImportUiState
import me.avinas.tempo.ui.design.RedesignAppearances
import me.avinas.tempo.ui.design.RedesignTestHost
import me.avinas.tempo.ui.youtube.YouTubeMusicImportUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Visual & layout verification for the onboarding RestoreScreen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = android.app.Application::class)
class RestoreScreenScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val tag = "restore_screen_case"

    @Test
    fun rendersTrackingOffNotice() {
        compose.setContent {
            RedesignTestHost(RedesignAppearances.first().second, tag) {
                Box(modifier = Modifier.fillMaxSize()) {
                    RestoreScreenContent(
                        notificationsOff = true,
                        expandedId = null,
                        onExpandedIdChange = {},
                        isOperationActive = false,
                        onBack = {},
                        onFinish = {},
                        isSignedIn = false,
                        driveBackups = emptyList(),
                        driveOperation = DriveOperationState.Idle,
                        onRequestDriveSignIn = {},
                        onSelectDriveBackup = {},
                        onSelectLocalBackup = {},
                        lastFmUiState = LastFmUiState(),
                        lastFmImportProgress = LastFmImportService.ImportProgress.Idle,
                        onLastFmUsernameSubmit = { _, _ -> },
                        onLastFmSelectTier = {},
                        onLastFmCancel = {},
                        onLastFmCancelImport = {},
                        onLastFmClearError = {},
                        onLastFmFinish = {},
                        spotifyJsonImportUiState = SpotifyJsonImportUiState.Idle,
                        spotifyJsonImportState = SpotifyJsonImportService.ImportState.Idle,
                        onSpotifyImport = {},
                        onSpotifyReset = {},
                        onSpotifyFinish = {},
                        youTubeMusicImportUiState = YouTubeMusicImportUiState.Idle,
                        youTubeMusicImportState = YouTubeMusicImportService.ImportState.Idle,
                        onYouTubeImport = {},
                        onYouTubeReset = {},
                        onYouTubeFinish = {},
                        appleMusicImportUiState = AppleMusicImportUiState.Idle,
                        appleMusicImportState = AppleMusicImportService.ImportState.Idle,
                        onAppleMusicImport = {},
                        onAppleMusicCancel = {},
                        onAppleMusicReset = {},
                        onAppleMusicFinish = {},
                    )
                }
            }
        }

        compose.waitForIdle()
        compose.onNodeWithText("You're set").assertIsDisplayed()
        compose.onNodeWithText("Tracking is off").assertIsDisplayed()
        compose.onNodeWithText("Start tracking").assertIsDisplayed()
        compose.onNodeWithText("Skip").assertDoesNotExist()

        compose.onNodeWithTag(tag).captureRoboImage("build/outputs/roborazzi/restore_screen_ready.png")
    }

    @Test
    fun rendersCollapsedAboveTheFold() {
        compose.setContent {
            RedesignTestHost(RedesignAppearances.first().second, tag) {
                Box(modifier = Modifier.fillMaxSize()) {
                    RestoreScreenContent(
                        expandedId = null,
                        onExpandedIdChange = {},
                        isOperationActive = false,
                        onBack = {},
                        onFinish = {},
                        isSignedIn = false,
                        driveBackups = emptyList(),
                        driveOperation = DriveOperationState.Idle,
                        onRequestDriveSignIn = {},
                        onSelectDriveBackup = {},
                        onSelectLocalBackup = {},
                        lastFmUiState = LastFmUiState(),
                        lastFmImportProgress = LastFmImportService.ImportProgress.Idle,
                        onLastFmUsernameSubmit = { _, _ -> },
                        onLastFmSelectTier = {},
                        onLastFmCancel = {},
                        onLastFmCancelImport = {},
                        onLastFmClearError = {},
                        onLastFmFinish = {},
                        spotifyJsonImportUiState = SpotifyJsonImportUiState.Idle,
                        spotifyJsonImportState = SpotifyJsonImportService.ImportState.Idle,
                        onSpotifyImport = {},
                        onSpotifyReset = {},
                        onSpotifyFinish = {},
                        youTubeMusicImportUiState = YouTubeMusicImportUiState.Idle,
                        youTubeMusicImportState = YouTubeMusicImportService.ImportState.Idle,
                        onYouTubeImport = {},
                        onYouTubeReset = {},
                        onYouTubeFinish = {},
                        appleMusicImportUiState = AppleMusicImportUiState.Idle,
                        appleMusicImportState = AppleMusicImportService.ImportState.Idle,
                        onAppleMusicImport = {},
                        onAppleMusicCancel = {},
                        onAppleMusicReset = {},
                        onAppleMusicFinish = {},
                    )
                }
            }
        }

        compose.waitForIdle()
        compose.onNodeWithText("Last.fm").assertExists()
        compose.onNodeWithText("Spotify").assertExists()
        compose.onNodeWithText("YouTube Music").assertExists()
        compose.onNodeWithText("Apple Music").assertExists()
        compose.onNodeWithText("Google Drive").assertExists()
        compose.onNodeWithText("Backup file").assertExists()
        compose.onNodeWithText("Start tracking").assertIsDisplayed()

        compose.onNodeWithTag(tag).captureRoboImage("build/outputs/roborazzi/restore_screen_collapsed.png")
    }

    @Test
    @Config(qualifiers = "w411dp-h1700dp-xxhdpi")
    fun rendersExpandedServiceAndDriveBackupsReady() {
        val sampleBackups =
            listOf(
                DriveBackupInfo(
                    fileId = "1",
                    fileName = "tempo_backup_1.zip",
                    createdAt = 1_760_000_000_000L,
                    sizeBytes = 4_250_000L,
                    appVersion = "4.8.3",
                    deviceName = "Pixel 9 Pro",
                ),
            )

        compose.setContent {
            RedesignTestHost(RedesignAppearances.first().second, tag) {
                Box(modifier = Modifier.fillMaxSize()) {
                    RestoreScreenContent(
                        expandedId = "lastfm",
                        onExpandedIdChange = {},
                        isOperationActive = false,
                        onBack = {},
                        onFinish = {},
                        isSignedIn = true,
                        driveBackups = sampleBackups,
                        driveOperation = DriveOperationState.Idle,
                        onRequestDriveSignIn = {},
                        onSelectDriveBackup = {},
                        onSelectLocalBackup = {},
                        lastFmUiState = LastFmUiState(),
                        lastFmImportProgress = LastFmImportService.ImportProgress.Idle,
                        onLastFmUsernameSubmit = { _, _ -> },
                        onLastFmSelectTier = {},
                        onLastFmCancel = {},
                        onLastFmCancelImport = {},
                        onLastFmClearError = {},
                        onLastFmFinish = {},
                        spotifyJsonImportUiState = SpotifyJsonImportUiState.Idle,
                        spotifyJsonImportState = SpotifyJsonImportService.ImportState.Idle,
                        onSpotifyImport = {},
                        onSpotifyReset = {},
                        onSpotifyFinish = {},
                        youTubeMusicImportUiState = YouTubeMusicImportUiState.Idle,
                        youTubeMusicImportState = YouTubeMusicImportService.ImportState.Idle,
                        onYouTubeImport = {},
                        onYouTubeReset = {},
                        onYouTubeFinish = {},
                        appleMusicImportUiState = AppleMusicImportUiState.Idle,
                        appleMusicImportState = AppleMusicImportService.ImportState.Idle,
                        onAppleMusicImport = {},
                        onAppleMusicCancel = {},
                        onAppleMusicReset = {},
                        onAppleMusicFinish = {},
                    )
                }
            }
        }

        compose.waitForIdle()
        compose.onNodeWithText("Last.fm Username").assertExists()

        compose.onNodeWithTag(tag).captureRoboImage("build/outputs/roborazzi/restore_screen_lastfm_expanded.png")
    }
}
