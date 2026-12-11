package me.avinas.tempo.ui.settings

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.github.takahirom.roborazzi.captureRoboImage
import me.avinas.tempo.ui.design.RedesignAppearances
import me.avinas.tempo.ui.design.RedesignTestHost
import me.avinas.tempo.ui.design.SettingsPageScaffold
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every page behind the Settings hub, in the real page chrome. Images: `liner_settings_*.png`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h1500dp-xxhdpi", application = Application::class)
class SettingsPagesScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private fun shot(name: String, title: String, content: @Composable () -> Unit) {
        compose.setContent {
            RedesignTestHost(RedesignAppearances.first().second, name) {
                SettingsPageScaffold(title = title, onBack = {}) { content() }
            }
        }
        compose.onNodeWithTag(name).captureRoboImage("build/outputs/roborazzi/liner_settings_$name.png")
    }

    @Test
    fun tracking() = shot("tracking", "Tracking & playback") {
        TrackingSettingsPage(
            uiState = SettingsUiState(pauseTrackingOnLowBattery = true, filterPodcasts = true),
            notificationListenerEnabled = false,
            needsBackgroundProtection = true,
            batteryLevel = 84,
            minimumPlayDurationMs = 30_000L,
            defaultMaxMusicDurationMs = 20 * 60_000L,
            overrideCount = 2,
            trackUnrecognizedApps = false,
            onOpenNotificationListenerSettings = {},
            onOpenBackgroundProtection = {},
            onMinimumPlayClick = {},
            onDefaultMaxClick = {},
            onOverridesClick = {},
            onTrackUnrecognizedChange = {},
            onTogglePauseLowBattery = {},
            onToggleFilterPodcasts = {},
            onToggleFilterAudiobooks = {},
        )
    }

    @Test
    fun notificationsAndExperience() = shot("experience", "Levels & insights") {
        ExperienceSettingsPage(
            uiState = SettingsUiState(isGamificationEnabled = true),
            onToggleExtendedAudio = {},
            onToggleGamification = {},
            onToggleHideStreaks = {},
        )
    }

    @Test
    fun dataPrivacy() = shot("data_privacy", "Data & privacy") {
        DataPrivacySettingsPage(
            uiState = SettingsUiState(analyticsConfigured = true, analyticsEnabled = true),
            selectedCoverSourceName = "Automatic (default)",
            onToggleSmartMerge = {},
            onOpenCoverSourceDialog = {},
            onOpenEnrichmentReport = {},
            onOpenYourData = {},
            onToggleAnalytics = {},
            onRequestResetAnalyticsId = {},
            onOpenClearDataDialog = {},
        )
    }

    @Test
    fun importHistory() = shot("import_history", "Import listening history") {
        ImportHistorySettingsPage(
            uiState = SettingsUiState(isLastFmConnected = true, lastFmUsername = "avi", hasLastFmApiKey = false),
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

    @Test
    fun about() = shot("about", "About & community") {
        AboutCommunitySettingsPage(versionName = "4.8.44", onOpenUrl = {}, onRateApp = {})
    }

    @Test
    fun appearance() = shot("appearance", "Appearance") {
        AppearanceSettingsContent(appearance = RedesignAppearances.first().second, onChange = {}, onPickPhoto = {}, onReset = {})
    }

    @Test
    fun dialog() {
        compose.setContent {
            RedesignTestHost(RedesignAppearances.first().second, "dialog") {
                DefaultMaxDurationDialogContent(initialMs = 20 * 60_000L, onDismiss = {}, onSave = {})
            }
        }
        compose.onNodeWithTag("dialog").captureRoboImage("build/outputs/roborazzi/liner_settings_dialog.png")
    }
}
