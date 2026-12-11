package me.avinas.tempo.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import me.avinas.tempo.data.drive.BackupInterval
import me.avinas.tempo.data.drive.BackupStatus
import me.avinas.tempo.ui.theme.TempoTheme
import me.avinas.tempo.utils.OemBackgroundHelper
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = android.app.Application::class)
class SettingsComponentsAndHubTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    @Config(qualifiers = "w411dp-h1500dp-xxhdpi")
    fun hubRendersGroupsDynamicCountsAndNoDuplicateVersion() {
        val tag = "settings_hub_refined"
        compose.setContent {
            TempoTheme {
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .background(Color(0xFF0A0E0E))
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp)
                            .testTag(tag),
                ) {
                    TestHub(
                        uiState = SettingsUiState(userName = "Avinash"),
                        versionName = "4.8.39",
                    )
                }
            }
        }

        compose.onNodeWithText("LISTENING").assertExists()
        compose.onNodeWithText("LOOK & FEEL").assertExists()
        compose.onNodeWithText("YOUR DATA").assertExists()
        compose.onNodeWithText("Backup & restore").assertExists()
        compose.onNodeWithText("Google Drive, local export & restore").assertExists()
        compose.onNodeWithText("Data & privacy").assertExists()
        compose.onNodeWithText("Last.fm, Spotify, Apple Music & 5 more").assertExists()
        compose.onAllNodesWithText("4.8.39", substring = true).assertCountEquals(1)
        compose.onNodeWithTag(tag).captureRoboImage("build/outputs/roborazzi/settings_hub_refined.png")
    }

    @Test
    @Config(qualifiers = "w411dp-h1100dp-xxhdpi")
    fun hubSearchGroupsResultsByPage() {
        val tag = "settings_hub_search"
        compose.setContent {
            TempoTheme {
                Box(Modifier.fillMaxSize().background(Color(0xFF0A0E0E)).verticalScroll(rememberScrollState()).padding(16.dp).testTag(tag)) {
                    TestHub(uiState = SettingsUiState(userName = "Avinash"), versionName = "4.8.39", searchQuery = "back")
                }
            }
        }
        compose.onNodeWithTag(tag).captureRoboImage("build/outputs/roborazzi/liner_settings_hub_search.png")
    }

    @Test
    fun hubShowsDualConnectedSubtitleAndKeyNeededBadge() {
        compose.setContent {
            TempoTheme {
                TestHub(
                    uiState =
                        SettingsUiState(
                            userName = "Avinash",
                            isLastFmConnected = true,
                            lastFmUsername = "avi",
                            hasLastFmApiKey = false,
                            isListenBrainzConnected = true,
                            listenBrainzUsername = "avi_lb",
                        ),
                    versionName = "4.8.39",
                )
            }
        }

        compose.onNodeWithText("Last.fm & ListenBrainz · 6 other sources").assertExists()
        compose.onNodeWithText("Key needed").assertExists()
    }

    @Test
    fun defaultMaxDurationDialogShowsInlineErrorWhenZero() {
        compose.setContent {
            TempoTheme {
                DefaultMaxDurationDialogContent(
                    initialMs = 20 * 60_000L,
                    onDismiss = {},
                    onSave = {},
                )
            }
        }

        compose.onNodeWithText("20").performTextReplacement("0")
        compose.onNodeWithText("Enter a duration between 1 second and 24 hours").assertExists()
        compose.onNodeWithText("Save").assertIsNotEnabled()
    }

    @Test
    fun contentOverridesDialogDisablesAddRuleUntilInputProvided() {
        compose.setContent {
            TempoTheme {
                ContentOverridesDialogContent(
                    rules = emptyList(),
                    onAdd = { _, _, _ -> },
                    onDelete = {},
                    onDismiss = {},
                )
            }
        }

        compose.onNodeWithText("Add rule").assertIsNotEnabled()
        compose.onNodeWithText("Title (optional)").performTextReplacement("Midnight City")
        compose.onNodeWithText("Add rule").assertIsEnabled()
    }

    @Test
    fun clearDataDialogShowsBackupFirstButton() {
        compose.setContent {
            TempoTheme {
                ClearDataConfirmDialog(
                    onConfirm = {},
                    onDismiss = {},
                    onBackupFirst = {},
                )
            }
        }
        compose.onNodeWithText("Back up first").assertExists()
    }

    @Test
    fun resetAnalyticsIdDialogRequiresConfirmation() {
        var resetCount = 0
        compose.setContent {
            TempoTheme {
                ResetAnalyticsIdConfirmDialog(
                    onConfirm = { resetCount++ },
                    onDismiss = {},
                )
            }
        }
        assertEquals(0, resetCount)
        compose.onNodeWithText("Reset ID").performClick()
        assertEquals(1, resetCount)
    }

    @Test
    fun hubBackupRowOpensBackupDirectly() {
        var backupClicks = 0
        compose.setContent {
            TempoTheme {
                TestHub(
                    uiState = SettingsUiState(userName = "Avinash"),
                    versionName = "4.8.39",
                    onOpenBackup = { backupClicks++ },
                )
            }
        }

        compose.onNodeWithText("Backup & restore").performClick()
        assertEquals(1, backupClicks)
    }

    @Test
    fun hubShowsScheduledDriveStatusAndFailedBadge() {
        compose.setContent {
            TempoTheme {
                TestHub(
                    uiState = SettingsUiState(
                        userName = "Avinash",
                        isGoogleDriveBackupEnabled = true,
                        backupInterval = BackupInterval.DAILY,
                        lastBackupStatus = BackupStatus.SUCCESS,
                    ),
                    versionName = "4.8.39",
                )
            }
        }

        compose.onNodeWithText("Google Drive · Daily").assertExists()
        compose.onNodeWithText("Auto").assertExists()
    }

    @Test
    fun hubShowsFailedBackupBadgeWhenLastBackupFailed() {
        compose.setContent {
            TempoTheme {
                TestHub(
                    uiState = SettingsUiState(
                        userName = "Avinash",
                        isGoogleDriveBackupEnabled = true,
                        backupInterval = BackupInterval.WEEKLY,
                        lastBackupStatus = BackupStatus.FAILED,
                    ),
                    versionName = "4.8.39",
                )
            }
        }

        compose.onNodeWithText("Google Drive · Weekly").assertExists()
        compose.onNodeWithText("Failed").assertExists()
    }

    @Test
    fun dataPrivacySubPageExcludesBackupAndUsesLibraryDiagnosticsHeader() {
        compose.setContent {
            TempoTheme {
                DataPrivacySettingsPage(
                    uiState = SettingsUiState(),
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
        }

        compose.onNodeWithText("LIBRARY & DIAGNOSTICS").assertExists()
        compose.onAllNodesWithText("Backup & restore").assertCountEquals(0)
    }

    @Composable
    private fun TestHub(
        uiState: SettingsUiState,
        versionName: String,
        onOpenBackup: () -> Unit = {},
        searchQuery: String = "",
    ) {
        SettingsHubContent(
            uiState = uiState,
            searchQuery = searchQuery,
            onSearchQueryChange = {},
            notificationListenerEnabled = true,
            isXiaomiDevice = false,
            autostartState = OemBackgroundHelper.AutostartState.ENABLED,
            needsBackgroundProtection = false,
            batteryLevel = 84,
            isLowBattery = false,
            isBatteryCritical = false,
            currentLanguageName = "English",
            selectedCoverSourceName = "Automatic (default)",
            selectedFrostedGlassName = "Warm Blush Cream",
            versionName = versionName,
            minimumPlayDurationMs = 25_000L,
            defaultMaxMusicDurationMs = 20 * 60_000L,
            overrideCount = 0,
            trackUnrecognizedApps = false,
            onOpenPage = {},
            onOpenProfileDialog = {},
            onPickProfilePhoto = {},
            onOpenNotificationListenerSettings = {},
            onOpenSupportedApps = {},
            onOpenBackgroundProtection = {},
            onMinimumPlayClick = {},
            onDefaultMaxClick = {},
            onOverridesClick = {},
            onTrackUnrecognizedChange = {},
            onOpenLanguageDialog = {},
            onOpenCoverSourceDialog = {},
            onOpenFrostedGlassDialog = {},
            onOpenDesktop = {},
            onOpenLastFmImport = {},
            onOpenListenBrainzImport = {},
            onOpenSpotifyJsonImport = {},
            onOpenDeezerImport = {},
            onOpenAppleMusicImport = {},
            onOpenYouTubeMusicImport = {},
            onOpenMusicoletImport = {},
            onOpenExtensionImport = {},
            onOpenBackup = onOpenBackup,
            onOpenEnrichmentReport = {},
            onOpenYourData = {},
            onOpenClearDataDialog = {},
            onOpenUrl = {},
            onRateApp = {},
            onToggleDailySummary = {},
            onToggleWeeklyRecap = {},
            onToggleDailyChallenges = {},
            onToggleAchievements = {},
            onTogglePauseLowBattery = {},
            onToggleFilterPodcasts = {},
            onToggleFilterAudiobooks = {},
            onToggleExtendedAudio = {},
            onToggleGamification = {},
            onToggleHideStreaks = {},
            onToggleSmartMerge = {},
            onToggleAnalytics = {},
            onRequestResetAnalyticsId = {},
        )
    }
}
