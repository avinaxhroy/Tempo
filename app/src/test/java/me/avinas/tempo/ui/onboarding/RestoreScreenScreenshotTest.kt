package me.avinas.tempo.ui.onboarding

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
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
import me.avinas.tempo.ui.theme.TempoTheme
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
    fun rendersReadySummaryByDefault() {
        compose.setContent {
            TempoTheme {
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .testTag(tag),
                ) {
                    RestoreScreenContent(
                        showImportOptions = false,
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
        compose.onNodeWithText("You're ready to track").assertIsDisplayed()
        compose.onNodeWithText("Already have listening history?").assertIsDisplayed()
        compose.onNodeWithText("Start Tracking").assertIsDisplayed()
        compose.onNodeWithText("Skip").assertDoesNotExist()

        compose.onNodeWithTag(tag).captureRoboImage("build/outputs/roborazzi/restore_screen_ready.png")
    }

    @Test
    fun rendersCollapsedAboveTheFold() {
        compose.setContent {
            TempoTheme {
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .testTag(tag),
                ) {
                    RestoreScreenContent(
                        showImportOptions = true,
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
        compose.onNodeWithText("Bring your history").assertIsDisplayed()
        compose.onNodeWithText("Last.fm").assertIsDisplayed()
        compose.onNodeWithText("Spotify").assertIsDisplayed()
        compose.onNodeWithText("YouTube Music").assertIsDisplayed()
        compose.onNodeWithText("Apple Music").assertIsDisplayed()
        compose.onNodeWithText("Google Drive").assertIsDisplayed()
        compose.onNodeWithText("Restore from File").assertIsDisplayed()
        compose.onNodeWithText("Start Tracking").assertIsDisplayed()

        compose.onNodeWithTag(tag).captureRoboImage("build/outputs/roborazzi/restore_screen_collapsed.png")
    }

    @Test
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
            TempoTheme {
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .testTag(tag),
                ) {
                    RestoreScreenContent(
                        showImportOptions = true,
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
        compose.onNodeWithText("Last.fm Username").assertIsDisplayed()
        compose.onNodeWithText("1 found").assertIsDisplayed()

        compose.onNodeWithTag(tag).captureRoboImage("build/outputs/roborazzi/restore_screen_lastfm_expanded.png")
    }
}
