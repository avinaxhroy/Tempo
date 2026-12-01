package me.avinas.tempo.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import me.avinas.tempo.ui.theme.TempoTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = android.app.Application::class)
class ImportHistorySettingsScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val tag = "import_history_settings"

    @Test
    fun rendersAllImportSources() {
        compose.setContent {
            TempoTheme {
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .background(Color(0xFF0A0E0E))
                            .padding(16.dp)
                            .testTag(tag),
                ) {
                    ImportHistorySettingsPage(
                        uiState = SettingsUiState(),
                        onOpenLastFmImport = {},
                        onOpenListenBrainzImport = {},
                        onOpenSpotifyJsonImport = {},
                        onOpenAppleMusicImport = {},
                        onOpenYouTubeMusicImport = {},
                        onOpenDeezerImport = {},
                        onOpenMusicoletImport = {},
                        onOpenExtensionImport = {},
                    )
                }
            }
        }

        compose.onNodeWithText("Import from Last.fm").assertExists()
        compose.onNodeWithText("Import from ListenBrainz").assertExists()
        compose.onNodeWithText("Import Spotify Data Export").assertExists()
        compose.onNodeWithText("Import Apple Music Data Export").assertExists()
        compose.onNodeWithText("Import YouTube Music Data").assertExists()
        compose.onNodeWithText("Import Deezer Data Export").assertExists()
        compose.onNodeWithText("Import Musicolet Data").assertExists()
        compose.onNodeWithText("Import Browser Extension Plays").assertExists()
        compose.onNodeWithTag(tag).captureRoboImage("build/outputs/roborazzi/import_history_settings_icons.png")
    }
}
