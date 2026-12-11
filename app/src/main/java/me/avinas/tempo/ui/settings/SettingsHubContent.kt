package me.avinas.tempo.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HourglassBottom
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Merge
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Policy
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.VolunteerActivism
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.avinas.tempo.R
import me.avinas.tempo.data.drive.BackupInterval
import me.avinas.tempo.data.drive.BackupStatus
import me.avinas.tempo.ui.design.GroupStack
import me.avinas.tempo.ui.design.InlineMessage
import me.avinas.tempo.ui.design.Notice
import me.avinas.tempo.ui.design.NoticeTone
import me.avinas.tempo.ui.design.RowGroup
import me.avinas.tempo.ui.design.SearchField
import me.avinas.tempo.ui.design.SettingsGroupGap
import me.avinas.tempo.ui.design.SettingsRow
import me.avinas.tempo.ui.design.SwitchRow
import me.avinas.tempo.ui.design.TempoType
import me.avinas.tempo.ui.design.ValueTone
import me.avinas.tempo.ui.theme.Tempo
import me.avinas.tempo.utils.OemBackgroundHelper

private const val TOTAL_IMPORT_SOURCES = 8

@Immutable
private sealed interface SearchResultEntry {
    val key: String
    val category: String
    val title: String
    val subtitle: String?
    val keywords: String
    val icon: ImageVector

    data class Action(
        override val key: String,
        override val category: String,
        override val title: String,
        override val subtitle: String?,
        override val keywords: String,
        override val icon: ImageVector,
        val destructive: Boolean = false,
        val showArrow: Boolean = true,
        val value: String? = null,
        val tone: ValueTone = ValueTone.Neutral,
        val onClick: (() -> Unit)? = null,
    ) : SearchResultEntry

    data class Toggle(
        override val key: String,
        override val category: String,
        override val title: String,
        override val subtitle: String?,
        override val keywords: String,
        override val icon: ImageVector,
        val checked: Boolean,
        val onCheckedChange: (Boolean) -> Unit,
    ) : SearchResultEntry
}

@Immutable
private data class BackupHubSummary(
    val subtitle: String,
    val badgeText: String?,
    val tone: ValueTone,
    val failed: Boolean,
)

@Composable
private fun rememberBackupHubSummary(uiState: SettingsUiState): BackupHubSummary {
    val intervalLabel = when (uiState.backupInterval) {
        BackupInterval.DAILY -> stringResource(R.string.settings_hub_backup_interval_daily)
        BackupInterval.WEEKLY -> stringResource(R.string.settings_hub_backup_interval_weekly)
        BackupInterval.MONTHLY -> stringResource(R.string.settings_hub_backup_interval_monthly)
        BackupInterval.MANUAL -> null
    }
    val subtitle = when {
        uiState.isGoogleDriveBackupEnabled && intervalLabel != null ->
            stringResource(R.string.settings_hub_backup_drive_scheduled, intervalLabel)
        uiState.isGoogleDriveBackupEnabled ->
            stringResource(R.string.settings_hub_backup_drive_manual)
        intervalLabel != null ->
            stringResource(R.string.settings_hub_backup_auto_scheduled, intervalLabel)
        else -> stringResource(R.string.settings_hub_backup_subtitle)
    }
    val failed = uiState.lastBackupStatus == BackupStatus.FAILED
    val badgeText = when {
        failed -> stringResource(R.string.settings_status_backup_failed)
        uiState.backupInterval != BackupInterval.MANUAL -> stringResource(R.string.settings_status_auto)
        uiState.isGoogleDriveBackupEnabled -> stringResource(R.string.settings_status_connected)
        else -> null
    }
    val tone = if (failed) ValueTone.Warning else ValueTone.Neutral
    return remember(subtitle, badgeText, tone, failed) {
        BackupHubSummary(
            subtitle = subtitle,
            badgeText = badgeText,
            tone = tone,
            failed = failed,
        )
    }
}

@Composable
internal fun SettingsHubContent(
    uiState: SettingsUiState,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    notificationListenerEnabled: Boolean,
    isXiaomiDevice: Boolean,
    autostartState: OemBackgroundHelper.AutostartState,
    needsBackgroundProtection: Boolean = false,
    batteryLevel: Int,
    isLowBattery: Boolean,
    isBatteryCritical: Boolean,
    currentLanguageName: String,
    selectedCoverSourceName: String,
    selectedFrostedGlassName: String,
    versionName: String,
    minimumPlayDurationMs: Long,
    defaultMaxMusicDurationMs: Long?,
    overrideCount: Int,
    trackUnrecognizedApps: Boolean,
    onOpenPage: (SettingsPage) -> Unit,
    onOpenProfileDialog: () -> Unit,
    onPickProfilePhoto: () -> Unit,
    onOpenNotificationListenerSettings: () -> Unit,
    onOpenSupportedApps: () -> Unit,
    onOpenBackgroundProtection: () -> Unit,
    onMinimumPlayClick: () -> Unit,
    onDefaultMaxClick: () -> Unit,
    onOverridesClick: () -> Unit,
    onTrackUnrecognizedChange: (Boolean) -> Unit,
    onOpenLanguageDialog: () -> Unit,
    onOpenCoverSourceDialog: () -> Unit,
    onOpenFrostedGlassDialog: () -> Unit,
    onOpenDesktop: () -> Unit,
    onOpenLastFmImport: () -> Unit,
    onOpenListenBrainzImport: () -> Unit,
    onOpenSpotifyJsonImport: () -> Unit,
    onOpenDeezerImport: () -> Unit,
    onOpenAppleMusicImport: () -> Unit,
    onOpenYouTubeMusicImport: () -> Unit,
    onOpenMusicoletImport: () -> Unit,
    onOpenExtensionImport: () -> Unit,
    onOpenBackup: () -> Unit,
    onOpenEnrichmentReport: () -> Unit,
    onOpenYourData: () -> Unit,
    onOpenClearDataDialog: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onRateApp: () -> Unit,
    onToggleDailySummary: (Boolean) -> Unit,
    onToggleWeeklyRecap: (Boolean) -> Unit,
    onToggleDailyChallenges: (Boolean) -> Unit,
    onToggleAchievements: (Boolean) -> Unit,
    onTogglePauseLowBattery: (Boolean) -> Unit,
    onToggleFilterPodcasts: (Boolean) -> Unit,
    onToggleFilterAudiobooks: (Boolean) -> Unit,
    onToggleExtendedAudio: (Boolean) -> Unit,
    onToggleGamification: (Boolean) -> Unit,
    onToggleHideStreaks: (Boolean) -> Unit,
    onToggleSmartMerge: (Boolean) -> Unit,
    onToggleAnalytics: (Boolean) -> Unit,
    onRequestResetAnalyticsId: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        SearchField(
            query = searchQuery,
            onQueryChange = onSearchQueryChange,
            placeholder = stringResource(R.string.settings_search_placeholder),
            clearDescription = stringResource(R.string.settings_search_clear),
        )

        Spacer(modifier = Modifier.height(24.dp))

        if (searchQuery.isNotBlank()) {
            SettingsSearchResults(
                query = searchQuery,
                onClearSearch = { onSearchQueryChange("") },
                uiState = uiState,
                notificationListenerEnabled = notificationListenerEnabled,
                isXiaomiDevice = isXiaomiDevice,
                autostartState = autostartState,
                needsBackgroundProtection = needsBackgroundProtection,
                batteryLevel = batteryLevel,
                isLowBattery = isLowBattery,
                isBatteryCritical = isBatteryCritical,
                currentLanguageName = currentLanguageName,
                selectedCoverSourceName = selectedCoverSourceName,
                selectedFrostedGlassName = selectedFrostedGlassName,
                versionName = versionName,
                minimumPlayDurationMs = minimumPlayDurationMs,
                defaultMaxMusicDurationMs = defaultMaxMusicDurationMs,
                overrideCount = overrideCount,
                trackUnrecognizedApps = trackUnrecognizedApps,
                onOpenProfileDialog = onOpenProfileDialog,
                onOpenNotificationListenerSettings = onOpenNotificationListenerSettings,
                onOpenSupportedApps = onOpenSupportedApps,
                onOpenBackgroundProtection = onOpenBackgroundProtection,
                onMinimumPlayClick = onMinimumPlayClick,
                onDefaultMaxClick = onDefaultMaxClick,
                onOverridesClick = onOverridesClick,
                onTrackUnrecognizedChange = onTrackUnrecognizedChange,
                onOpenLanguageDialog = onOpenLanguageDialog,
                onOpenCoverSourceDialog = onOpenCoverSourceDialog,
                onOpenFrostedGlassDialog = onOpenFrostedGlassDialog,
                onOpenDesktop = onOpenDesktop,
                onOpenLastFmImport = onOpenLastFmImport,
                onOpenListenBrainzImport = onOpenListenBrainzImport,
                onOpenSpotifyJsonImport = onOpenSpotifyJsonImport,
                onOpenDeezerImport = onOpenDeezerImport,
                onOpenAppleMusicImport = onOpenAppleMusicImport,
                onOpenYouTubeMusicImport = onOpenYouTubeMusicImport,
                onOpenMusicoletImport = onOpenMusicoletImport,
                onOpenExtensionImport = onOpenExtensionImport,
                onOpenBackup = onOpenBackup,
                onOpenEnrichmentReport = onOpenEnrichmentReport,
                onOpenYourData = onOpenYourData,
                onOpenClearDataDialog = onOpenClearDataDialog,
                onOpenUrl = onOpenUrl,
                onRateApp = onRateApp,
                onToggleDailySummary = onToggleDailySummary,
                onToggleWeeklyRecap = onToggleWeeklyRecap,
                onToggleDailyChallenges = onToggleDailyChallenges,
                onToggleAchievements = onToggleAchievements,
                onTogglePauseLowBattery = onTogglePauseLowBattery,
                onToggleFilterPodcasts = onToggleFilterPodcasts,
                onToggleFilterAudiobooks = onToggleFilterAudiobooks,
                onToggleExtendedAudio = onToggleExtendedAudio,
                onToggleGamification = onToggleGamification,
                onToggleHideStreaks = onToggleHideStreaks,
                onToggleSmartMerge = onToggleSmartMerge,
                onToggleAnalytics = onToggleAnalytics,
                onRequestResetAnalyticsId = onRequestResetAnalyticsId,
            )
        } else {
            // Only surfaces when the user has to act.
            if (!notificationListenerEnabled) {
                Notice(
                    icon = Icons.Rounded.WarningAmber,
                    tone = NoticeTone.Warning,
                    title = stringResource(R.string.settings_banner_permission_title),
                    text = stringResource(R.string.settings_banner_permission_desc),
                    actionLabel = stringResource(R.string.settings_banner_permission_action),
                    onAction = onOpenNotificationListenerSettings,
                )
                Spacer(modifier = Modifier.height(24.dp))
            } else if (needsBackgroundProtection) {
                val xiaomi = isXiaomiDevice && autostartState == OemBackgroundHelper.AutostartState.DISABLED
                Notice(
                    icon = Icons.Rounded.Security,
                    tone = NoticeTone.Warning,
                    title = stringResource(if (xiaomi) R.string.settings_banner_xiaomi_title else R.string.settings_banner_bg_title),
                    text = stringResource(if (xiaomi) R.string.settings_banner_xiaomi_desc else R.string.settings_banner_bg_desc),
                    actionLabel = stringResource(R.string.settings_banner_xiaomi_action),
                    onAction = onOpenBackgroundProtection,
                )
                Spacer(modifier = Modifier.height(24.dp))
            }

            // Group 1: Core Experience
            val trackingNeedsAttention = !notificationListenerEnabled || needsBackgroundProtection
            val trackingSubtitle = when {
                !notificationListenerEnabled -> stringResource(R.string.settings_hub_tracking_permission_needed)
                needsBackgroundProtection -> stringResource(R.string.settings_hub_tracking_bg_needed)
                else -> {
                    val filterText = if (uiState.filterPodcasts || uiState.filterAudiobooks) {
                        stringResource(R.string.settings_hub_tracking_filters_on)
                    } else {
                        stringResource(R.string.settings_hub_tracking_filters_off)
                    }
                    "${stringResource(R.string.settings_hub_tracking_active)} · $filterText"
                }
            }

            val totalNotifCount = if (uiState.isGamificationEnabled) 4 else 2
            val enabledNotifCount = listOfNotNull(
                uiState.dailySummaryEnabled,
                uiState.weeklyRecapEnabled,
                uiState.dailyChallengesEnabled.takeIf { uiState.isGamificationEnabled },
                uiState.achievementsEnabled.takeIf { uiState.isGamificationEnabled },
            ).count { it }
            // Group 2: Connections & Import
            val bothLiveSyncConnected = uiState.isLastFmConnected && uiState.isListenBrainzConnected
            val importSubtitle = when {
                bothLiveSyncConnected ->
                    stringResource(R.string.settings_hub_import_both_connected, TOTAL_IMPORT_SOURCES - 2)
                uiState.isLastFmConnected && !uiState.lastFmUsername.isNullOrBlank() ->
                    stringResource(
                        R.string.settings_hub_import_connected,
                        uiState.lastFmUsername,
                        TOTAL_IMPORT_SOURCES - 1,
                    )
                uiState.isListenBrainzConnected && !uiState.listenBrainzUsername.isNullOrBlank() ->
                    stringResource(
                        R.string.settings_hub_import_listenbrainz_connected,
                        uiState.listenBrainzUsername,
                        TOTAL_IMPORT_SOURCES - 1,
                    )
                else -> stringResource(R.string.settings_hub_import_default, TOTAL_IMPORT_SOURCES - 3)
            }
            val importBadgeText = when {
                uiState.isLastFmConnected && !uiState.hasLastFmApiKey ->
                    stringResource(R.string.settings_status_key_needed)
                uiState.isLastFmConnected || uiState.isListenBrainzConnected ->
                    stringResource(R.string.settings_status_connected)
                else -> null
            }
            val importKeyNeeded = uiState.isLastFmConnected && !uiState.hasLastFmApiKey
            val desktopBadgeText = when {
                isBatteryCritical -> stringResource(R.string.settings_status_critical_battery, batteryLevel)
                isLowBattery -> stringResource(R.string.settings_status_low_battery, batteryLevel)
                else -> null
            }
            val desktopBadgeTone = if (isBatteryCritical) ValueTone.Negative else ValueTone.Warning

            val backupSummary = rememberBackupHubSummary(uiState)
            val groupGap = SettingsGroupGap

            val trackingValue = stringResource(
                when {
                    !notificationListenerEnabled -> R.string.settings_status_required
                    needsBackgroundProtection -> R.string.settings_status_action_needed
                    else -> R.string.settings_hub_tracking_active
                },
            )
            val onText = stringResource(R.string.ln_settings_on)
            val offText = stringResource(R.string.ln_settings_off)

            RowGroup(label = stringResource(R.string.ln_settings_group_listening)) {
                Divider()
                SettingsRow(
                    title = stringResource(R.string.settings_hub_tracking_title),
                    icon = Icons.Rounded.GraphicEq,
                    value = trackingValue,
                    valueTone = if (trackingNeedsAttention) ValueTone.Warning else ValueTone.Neutral,
                    onClick = { onOpenPage(SettingsPage.TRACKING) },
                )
                Divider()
                SettingsRow(
                    title = stringResource(R.string.settings_manage_apps),
                    icon = Icons.Rounded.Apps,
                    onClick = onOpenSupportedApps,
                )
                Divider()
                SettingsRow(
                    title = stringResource(R.string.settings_notifications),
                    icon = Icons.Rounded.NotificationsNone,
                    value = if (enabledNotifCount == 0) offText else stringResource(R.string.settings_hub_notifications_summary, enabledNotifCount, totalNotifCount),
                    onClick = { onOpenPage(SettingsPage.NOTIFICATIONS) },
                )
            }

            Spacer(modifier = Modifier.height(groupGap))
            RowGroup(label = stringResource(R.string.ln_settings_group_look)) {
                Divider()
                SettingsRow(
                    title = stringResource(R.string.settings_appearance_title),
                    icon = Icons.Rounded.Palette,
                    value = selectedFrostedGlassName,
                    onClick = { onOpenPage(SettingsPage.APPEARANCE) },
                )
                Divider()
                SettingsRow(
                    title = stringResource(R.string.settings_language_title),
                    icon = Icons.Rounded.Language,
                    value = currentLanguageName,
                    onClick = onOpenLanguageDialog,
                )
                Divider()
                SettingsRow(
                    title = stringResource(R.string.ln_settings_levels_title),
                    icon = Icons.Rounded.EmojiEvents,
                    value = if (uiState.isGamificationEnabled) onText else offText,
                    onClick = { onOpenPage(SettingsPage.EXPERIENCE) },
                )
            }

            Spacer(modifier = Modifier.height(groupGap))
            RowGroup(label = stringResource(R.string.ln_settings_group_data)) {
                Divider()
                SettingsRow(
                    title = stringResource(R.string.settings_hub_import_title),
                    icon = Icons.Rounded.CloudDownload,
                    subtitle = importSubtitle,
                    value = importBadgeText,
                    valueTone = if (importKeyNeeded) ValueTone.Warning else ValueTone.Neutral,
                    attention = uiState.isLastFmConnected && !uiState.hasLastFmApiKey,
                    onClick = { onOpenPage(SettingsPage.IMPORT_HISTORY) },
                )
                Divider()
                SettingsRow(
                    title = stringResource(R.string.desktop_link_settings_title),
                    icon = Icons.Rounded.Devices,
                    subtitle = stringResource(R.string.desktop_link_settings_subtitle),
                    value = desktopBadgeText,
                    valueTone = desktopBadgeTone,
                    attention = desktopBadgeText != null,
                    onClick = onOpenDesktop,
                )
                Divider()
                SettingsRow(
                    title = stringResource(R.string.settings_backup_restore),
                    icon = Icons.Rounded.Backup,
                    subtitle = backupSummary.subtitle,
                    value = backupSummary.badgeText,
                    valueTone = backupSummary.tone,
                    attention = backupSummary.failed,
                    onClick = onOpenBackup,
                )
                Divider()
                SettingsRow(
                    title = stringResource(R.string.settings_hub_data_title),
                    icon = Icons.Rounded.Shield,
                    subtitle = stringResource(R.string.settings_hub_data_subtitle),
                    onClick = { onOpenPage(SettingsPage.DATA_PRIVACY) },
                )
            }

            Spacer(modifier = Modifier.height(groupGap))
            RowGroup(label = stringResource(R.string.ln_settings_group_about)) {
                Divider()
                SettingsRow(
                    title = stringResource(R.string.settings_hub_about_title),
                    icon = Icons.Rounded.Info,
                    value = versionName,
                    onClick = { onOpenPage(SettingsPage.ABOUT) },
                )
            }

            Spacer(modifier = Modifier.height(28.dp))
            Text(
                text = stringResource(R.string.ln_settings_footer),
                style = TempoType.phrase.copy(fontSize = 20.sp, lineHeight = 26.sp),
                color = Tempo.colors.textTertiary,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            )
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SettingsSearchResults(
    query: String,
    onClearSearch: () -> Unit,
    uiState: SettingsUiState,
    notificationListenerEnabled: Boolean,
    isXiaomiDevice: Boolean,
    autostartState: OemBackgroundHelper.AutostartState,
    needsBackgroundProtection: Boolean = false,
    batteryLevel: Int,
    isLowBattery: Boolean,
    isBatteryCritical: Boolean,
    currentLanguageName: String,
    selectedCoverSourceName: String,
    selectedFrostedGlassName: String,
    versionName: String,
    minimumPlayDurationMs: Long,
    defaultMaxMusicDurationMs: Long?,
    overrideCount: Int,
    trackUnrecognizedApps: Boolean,
    onOpenProfileDialog: () -> Unit,
    onOpenNotificationListenerSettings: () -> Unit,
    onOpenSupportedApps: () -> Unit,
    onOpenBackgroundProtection: () -> Unit,
    onMinimumPlayClick: () -> Unit,
    onDefaultMaxClick: () -> Unit,
    onOverridesClick: () -> Unit,
    onTrackUnrecognizedChange: (Boolean) -> Unit,
    onOpenLanguageDialog: () -> Unit,
    onOpenCoverSourceDialog: () -> Unit,
    onOpenFrostedGlassDialog: () -> Unit,
    onOpenDesktop: () -> Unit,
    onOpenLastFmImport: () -> Unit,
    onOpenListenBrainzImport: () -> Unit,
    onOpenSpotifyJsonImport: () -> Unit,
    onOpenDeezerImport: () -> Unit,
    onOpenAppleMusicImport: () -> Unit,
    onOpenYouTubeMusicImport: () -> Unit,
    onOpenMusicoletImport: () -> Unit,
    onOpenExtensionImport: () -> Unit,
    onOpenBackup: () -> Unit,
    onOpenEnrichmentReport: () -> Unit,
    onOpenYourData: () -> Unit,
    onOpenClearDataDialog: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onRateApp: () -> Unit,
    onToggleDailySummary: (Boolean) -> Unit,
    onToggleWeeklyRecap: (Boolean) -> Unit,
    onToggleDailyChallenges: (Boolean) -> Unit,
    onToggleAchievements: (Boolean) -> Unit,
    onTogglePauseLowBattery: (Boolean) -> Unit,
    onToggleFilterPodcasts: (Boolean) -> Unit,
    onToggleFilterAudiobooks: (Boolean) -> Unit,
    onToggleExtendedAudio: (Boolean) -> Unit,
    onToggleGamification: (Boolean) -> Unit,
    onToggleHideStreaks: (Boolean) -> Unit,
    onToggleSmartMerge: (Boolean) -> Unit,
    onToggleAnalytics: (Boolean) -> Unit,
    onRequestResetAnalyticsId: () -> Unit,
) {
    val backupSummary = rememberBackupHubSummary(uiState)
    val entries = buildList<SearchResultEntry> {
        val catProfile = stringResource(R.string.settings_profile)
        val catTracking = stringResource(R.string.settings_hub_tracking_title)
        val catNotif = stringResource(R.string.settings_notifications)
        val catExperience = stringResource(R.string.ln_settings_levels_title)
        val catConnections = stringResource(R.string.settings_group_connections)
        val catDataApp = stringResource(R.string.settings_group_data_app)
        val catData = stringResource(R.string.settings_hub_data_title)
        val catAbout = stringResource(R.string.settings_hub_about_title)

        add(
            SearchResultEntry.Action(
                key = "profile",
                category = catProfile,
                title = stringResource(R.string.settings_profile_dialog_title),
                subtitle = uiState.userName,
                keywords = stringResource(R.string.settings_search_kw_profile),
                icon = Icons.Rounded.Edit,
                onClick = onOpenProfileDialog,
            ),
        )

        add(
            SearchResultEntry.Action(
                key = "permissions",
                category = catTracking,
                title = stringResource(R.string.settings_manage_permissions),
                subtitle = stringResource(R.string.settings_manage_permissions_desc),
                keywords = stringResource(R.string.settings_search_kw_permissions),
                icon = Icons.Rounded.NotificationsActive,
                value = if (notificationListenerEnabled) {
                    stringResource(R.string.settings_status_enabled)
                } else {
                    stringResource(R.string.settings_status_required)
                },
                tone = if (notificationListenerEnabled) ValueTone.Neutral else ValueTone.Warning,
                onClick = onOpenNotificationListenerSettings,
            ),
        )
        add(
            SearchResultEntry.Action(
                key = "supported_apps",
                category = catTracking,
                title = stringResource(R.string.settings_manage_apps),
                subtitle = stringResource(R.string.settings_manage_apps_desc),
                keywords = stringResource(R.string.settings_search_kw_apps),
                icon = Icons.Rounded.Apps,
                onClick = onOpenSupportedApps,
            ),
        )
        add(
            SearchResultEntry.Action(
                key = "min_play_duration",
                category = catTracking,
                title = stringResource(R.string.tracking_count_listen_after),
                subtitle = formatDuration(minimumPlayDurationMs),
                keywords = stringResource(R.string.settings_search_kw_min_play),
                icon = Icons.Rounded.HourglassBottom,
                onClick = onMinimumPlayClick,
            ),
        )
        add(
            SearchResultEntry.Action(
                key = "default_max_duration",
                category = catTracking,
                title = stringResource(R.string.tracking_default_max_duration),
                subtitle = defaultMaxMusicDurationMs?.let(::formatDuration)
                    ?: stringResource(R.string.tracking_no_limit),
                keywords = stringResource(R.string.settings_search_kw_max_duration),
                icon = Icons.Rounded.Timer,
                onClick = onDefaultMaxClick,
            ),
        )
        add(
            SearchResultEntry.Action(
                key = "content_exceptions",
                category = catTracking,
                title = stringResource(R.string.tracking_content_exceptions),
                subtitle = if (overrideCount == 0) {
                    stringResource(R.string.tracking_content_exception_types)
                } else {
                    pluralStringResource(R.plurals.tracking_saved_rules, overrideCount, overrideCount)
                },
                keywords = stringResource(R.string.settings_search_kw_exceptions),
                icon = Icons.Rounded.Tune,
                onClick = onOverridesClick,
            ),
        )
        add(
            SearchResultEntry.Toggle(
                key = "track_unrecognized",
                category = catTracking,
                title = stringResource(R.string.tracking_track_unrecognized_apps),
                subtitle = stringResource(R.string.tracking_track_unrecognized_apps_desc),
                keywords = stringResource(R.string.settings_search_kw_unrecognized),
                icon = Icons.Rounded.Android,
                checked = trackUnrecognizedApps,
                onCheckedChange = onTrackUnrecognizedChange,
            ),
        )
        add(
            SearchResultEntry.Action(
                key = "background_protection",
                category = catTracking,
                title = if (needsBackgroundProtection) {
                    stringResource(R.string.settings_configure_required)
                } else {
                    stringResource(R.string.settings_background_protection)
                },
                subtitle = stringResource(R.string.settings_prevent_killed),
                keywords = stringResource(R.string.settings_search_kw_bg_protection),
                icon = Icons.Rounded.Security,
                value = if (needsBackgroundProtection) {
                    stringResource(R.string.settings_status_action_needed)
                } else {
                    stringResource(R.string.settings_status_protected)
                },
                tone = if (needsBackgroundProtection) ValueTone.Warning else ValueTone.Neutral,
                onClick = onOpenBackgroundProtection,
            ),
        )
        add(
            SearchResultEntry.Toggle(
                key = "filter_podcasts",
                category = catTracking,
                title = stringResource(R.string.settings_filter_podcasts),
                subtitle = stringResource(R.string.settings_filter_podcasts_desc),
                keywords = stringResource(R.string.settings_search_kw_filter_podcasts),
                icon = Icons.Rounded.Podcasts,
                checked = uiState.filterPodcasts,
                onCheckedChange = onToggleFilterPodcasts,
            ),
        )
        add(
            SearchResultEntry.Toggle(
                key = "filter_audiobooks",
                category = catTracking,
                title = stringResource(R.string.settings_filter_audiobooks),
                subtitle = stringResource(R.string.settings_filter_audiobooks_desc),
                keywords = stringResource(R.string.settings_search_kw_filter_audiobooks),
                icon = Icons.AutoMirrored.Rounded.MenuBook,
                checked = uiState.filterAudiobooks,
                onCheckedChange = onToggleFilterAudiobooks,
            ),
        )
        add(
            SearchResultEntry.Toggle(
                key = "low_battery",
                category = catTracking,
                title = stringResource(R.string.settings_pause_tracking_low_battery),
                subtitle = if (uiState.pauseTrackingOnLowBattery) {
                    stringResource(R.string.settings_pause_tracking_on_desc, batteryLevel)
                } else {
                    stringResource(R.string.settings_pause_tracking_off_desc)
                },
                keywords = stringResource(R.string.settings_search_kw_low_battery),
                icon = Icons.Rounded.BatterySaver,
                checked = uiState.pauseTrackingOnLowBattery,
                onCheckedChange = onTogglePauseLowBattery,
            ),
        )

        add(
            SearchResultEntry.Toggle(
                key = "daily_summary",
                category = catNotif,
                title = stringResource(R.string.settings_daily_summary),
                subtitle = stringResource(R.string.settings_daily_summary_desc),
                keywords = stringResource(R.string.settings_search_kw_daily_summary),
                icon = Icons.Rounded.Today,
                checked = uiState.dailySummaryEnabled,
                onCheckedChange = onToggleDailySummary,
            ),
        )
        add(
            SearchResultEntry.Toggle(
                key = "weekly_recap",
                category = catNotif,
                title = stringResource(R.string.settings_weekly_recap),
                subtitle = stringResource(R.string.settings_weekly_recap_desc),
                keywords = stringResource(R.string.settings_search_kw_weekly_recap),
                icon = Icons.Rounded.DateRange,
                checked = uiState.weeklyRecapEnabled,
                onCheckedChange = onToggleWeeklyRecap,
            ),
        )
        if (uiState.isGamificationEnabled) {
            add(
                SearchResultEntry.Toggle(
                    key = "daily_challenges",
                    category = catNotif,
                    title = stringResource(R.string.settings_daily_challenges),
                    subtitle = stringResource(R.string.settings_daily_challenges_desc),
                    keywords = stringResource(R.string.settings_search_kw_daily_challenges),
                    icon = Icons.Rounded.Flag,
                    checked = uiState.dailyChallengesEnabled,
                    onCheckedChange = onToggleDailyChallenges,
                ),
            )
            add(
                SearchResultEntry.Toggle(
                    key = "achievements",
                    category = catNotif,
                    title = stringResource(R.string.settings_achievements),
                    subtitle = stringResource(R.string.settings_achievements_desc),
                    keywords = stringResource(R.string.settings_search_kw_achievements),
                    icon = Icons.Rounded.EmojiEvents,
                    checked = uiState.achievementsEnabled,
                    onCheckedChange = onToggleAchievements,
                ),
            )
        }

        add(
            SearchResultEntry.Action(
                key = "frosted_glass_style",
                category = catExperience,
                title = stringResource(R.string.settings_appearance_title),
                subtitle = selectedFrostedGlassName,
                keywords = stringResource(R.string.settings_search_kw_frosted_glass),
                icon = Icons.Rounded.Palette,
                onClick = onOpenFrostedGlassDialog,
            ),
        )
        add(
            SearchResultEntry.Action(
                key = "language",
                category = catExperience,
                title = stringResource(R.string.settings_language_title),
                subtitle = currentLanguageName,
                keywords = stringResource(R.string.settings_search_kw_language),
                icon = Icons.Rounded.Language,
                onClick = onOpenLanguageDialog,
            ),
        )
        add(
            SearchResultEntry.Toggle(
                key = "extended_audio",
                category = catExperience,
                title = stringResource(R.string.settings_extended_audio),
                subtitle = stringResource(R.string.settings_extended_audio_desc),
                keywords = stringResource(R.string.settings_search_kw_extended_audio),
                icon = Icons.Rounded.AutoAwesome,
                checked = uiState.extendedAudioAnalysisEnabled,
                onCheckedChange = onToggleExtendedAudio,
            ),
        )
        add(
            SearchResultEntry.Toggle(
                key = "gamification",
                category = catExperience,
                title = stringResource(R.string.settings_enable_gamification),
                subtitle = stringResource(R.string.settings_enable_gamification_desc),
                keywords = stringResource(R.string.settings_search_kw_gamification),
                icon = Icons.Rounded.EmojiEvents,
                checked = uiState.isGamificationEnabled,
                onCheckedChange = onToggleGamification,
            ),
        )
        add(
            SearchResultEntry.Toggle(
                key = "hide_streaks",
                category = catExperience,
                title = stringResource(R.string.settings_hide_streaks),
                subtitle = stringResource(R.string.settings_hide_streaks_desc),
                keywords = stringResource(R.string.settings_search_kw_hide_streaks),
                icon = Icons.Rounded.VisibilityOff,
                checked = uiState.hideStreaks,
                onCheckedChange = onToggleHideStreaks,
            ),
        )

        add(
            SearchResultEntry.Action(
                key = "lastfm",
                category = catConnections,
                title = if (uiState.isLastFmConnected) {
                    stringResource(
                        R.string.settings_lastfm_connected,
                        uiState.lastFmUsername ?: stringResource(R.string.settings_status_connected),
                    )
                } else {
                    stringResource(R.string.settings_import_row_lastfm)
                },
                subtitle = if (uiState.isLastFmConnected && !uiState.hasLastFmApiKey) {
                    stringResource(R.string.settings_lastfm_key_required_desc)
                } else {
                    stringResource(R.string.settings_import_row_lastfm_desc)
                },
                keywords = stringResource(R.string.settings_search_kw_lastfm),
                icon = Icons.Rounded.CloudDownload,
                value = if (uiState.isLastFmConnected) {
                    if (uiState.hasLastFmApiKey) {
                        stringResource(R.string.settings_status_connected)
                    } else {
                        stringResource(R.string.settings_status_key_needed)
                    }
                } else {
                    null
                },
                tone = if (uiState.hasLastFmApiKey) ValueTone.Neutral else ValueTone.Warning,
                onClick = onOpenLastFmImport,
            ),
        )
        add(
            SearchResultEntry.Action(
                key = "listenbrainz",
                category = catConnections,
                title = if (uiState.isListenBrainzConnected) {
                    stringResource(
                        R.string.settings_listenbrainz_connected,
                        uiState.listenBrainzUsername ?: stringResource(R.string.settings_status_connected),
                    )
                } else {
                    stringResource(R.string.settings_import_row_listenbrainz)
                },
                subtitle = stringResource(R.string.settings_import_row_listenbrainz_desc),
                keywords = stringResource(R.string.settings_search_kw_listenbrainz),
                icon = Icons.Rounded.CloudDownload,
                value = if (uiState.isListenBrainzConnected) {
                    stringResource(R.string.settings_status_connected)
                } else {
                    null
                },
                onClick = onOpenListenBrainzImport,
            ),
        )
        add(
            SearchResultEntry.Action(
                key = "spotify_json",
                category = catConnections,
                title = stringResource(R.string.settings_import_row_spotify),
                subtitle = stringResource(R.string.settings_import_row_spotify_desc),
                keywords = stringResource(R.string.settings_search_kw_spotify),
                icon = Icons.Rounded.LibraryMusic,
                onClick = onOpenSpotifyJsonImport,
            ),
        )
        add(
            SearchResultEntry.Action(
                key = "apple_music",
                category = catConnections,
                title = stringResource(R.string.settings_import_row_apple_music),
                subtitle = stringResource(R.string.settings_import_row_apple_music_desc),
                keywords = stringResource(R.string.settings_search_kw_apple_music),
                icon = Icons.Rounded.LibraryMusic,
                onClick = onOpenAppleMusicImport,
            ),
        )
        add(
            SearchResultEntry.Action(
                key = "youtube_music",
                category = catConnections,
                title = stringResource(R.string.settings_import_row_youtube_music),
                subtitle = stringResource(R.string.settings_import_row_youtube_music_desc),
                keywords = stringResource(R.string.settings_search_kw_youtube_music),
                icon = Icons.Rounded.LibraryMusic,
                onClick = onOpenYouTubeMusicImport,
            ),
        )
        add(
            SearchResultEntry.Action(
                key = "deezer",
                category = catConnections,
                title = stringResource(R.string.settings_import_row_deezer),
                subtitle = stringResource(R.string.settings_import_row_deezer_desc),
                keywords = stringResource(R.string.settings_search_kw_deezer),
                icon = Icons.Rounded.LibraryMusic,
                onClick = onOpenDeezerImport,
            ),
        )
        add(
            SearchResultEntry.Action(
                key = "musicolet",
                category = catConnections,
                title = stringResource(R.string.settings_import_row_musicolet),
                subtitle = stringResource(R.string.settings_import_row_musicolet_desc),
                keywords = stringResource(R.string.settings_search_kw_musicolet),
                icon = Icons.Rounded.LibraryMusic,
                onClick = onOpenMusicoletImport,
            ),
        )
        add(
            SearchResultEntry.Action(
                key = "extension_import",
                category = catConnections,
                title = stringResource(R.string.settings_import_row_extension),
                subtitle = stringResource(R.string.settings_import_row_extension_desc),
                keywords = stringResource(R.string.settings_search_kw_extension),
                icon = Icons.Rounded.Extension,
                onClick = onOpenExtensionImport,
            ),
        )
        val desktopBadgeText = when {
            isBatteryCritical -> stringResource(R.string.settings_status_critical_battery, batteryLevel)
            isLowBattery -> stringResource(R.string.settings_status_low_battery, batteryLevel)
            else -> null
        }
        val desktopBadgeTone = if (isBatteryCritical) ValueTone.Negative else ValueTone.Warning
        add(
            SearchResultEntry.Action(
                key = "desktop_sync",
                category = catConnections,
                title = stringResource(R.string.desktop_link_settings_title),
                subtitle = stringResource(R.string.desktop_link_settings_subtitle),
                keywords = stringResource(R.string.settings_search_kw_desktop),
                icon = Icons.Rounded.Devices,
                value = desktopBadgeText,
                tone = desktopBadgeTone,
                onClick = onOpenDesktop,
            ),
        )

        add(
            SearchResultEntry.Action(
                key = "backup_restore",
                category = catDataApp,
                title = stringResource(R.string.settings_backup_restore),
                subtitle = backupSummary.subtitle,
                keywords = stringResource(R.string.settings_search_kw_backup),
                icon = Icons.Rounded.Backup,
                value = backupSummary.badgeText,
                tone = backupSummary.tone,
                onClick = onOpenBackup,
            ),
        )
        add(
            SearchResultEntry.Toggle(
                key = "smart_merge",
                category = catData,
                title = stringResource(R.string.settings_smart_merge),
                subtitle = stringResource(R.string.settings_smart_merge_desc),
                keywords = stringResource(R.string.settings_search_kw_smart_merge),
                icon = Icons.Rounded.Merge,
                checked = uiState.mergeAlternateVersions,
                onCheckedChange = onToggleSmartMerge,
            ),
        )
        add(
            SearchResultEntry.Action(
                key = "cover_source",
                category = catData,
                title = stringResource(R.string.settings_cover_source_title),
                subtitle = selectedCoverSourceName,
                keywords = stringResource(R.string.settings_search_kw_cover_source),
                icon = Icons.Rounded.Album,
                onClick = onOpenCoverSourceDialog,
            ),
        )
        add(
            SearchResultEntry.Action(
                key = "enrichment_report",
                category = catData,
                title = stringResource(R.string.enrichment_report_settings_option),
                subtitle = stringResource(R.string.enrichment_report_settings_option_desc),
                keywords = stringResource(R.string.settings_search_kw_enrichment),
                icon = Icons.Rounded.AutoAwesome,
                onClick = onOpenEnrichmentReport,
            ),
        )
        add(
            SearchResultEntry.Action(
                key = "data_diagnostics",
                category = catData,
                title = stringResource(R.string.settings_data_diagnostics),
                subtitle = stringResource(R.string.settings_data_diagnostics_desc),
                keywords = stringResource(R.string.settings_search_kw_diagnostics),
                icon = Icons.Rounded.Analytics,
                onClick = onOpenYourData,
            ),
        )
        if (uiState.analyticsConfigured) {
            add(
                SearchResultEntry.Toggle(
                    key = "analytics_toggle",
                    category = catData,
                    title = stringResource(R.string.settings_analytics_toggle),
                    subtitle = stringResource(R.string.settings_analytics_toggle_desc),
                    keywords = stringResource(R.string.settings_search_kw_analytics),
                    icon = Icons.Rounded.PrivacyTip,
                    checked = uiState.analyticsEnabled,
                    onCheckedChange = onToggleAnalytics,
                ),
            )
            add(
                SearchResultEntry.Action(
                    key = "analytics_reset",
                    category = catData,
                    title = stringResource(R.string.settings_analytics_reset_id),
                    subtitle = stringResource(R.string.settings_analytics_reset_id_desc),
                    keywords = stringResource(R.string.settings_search_kw_analytics_reset),
                    icon = Icons.Rounded.Refresh,
                    showArrow = false,
                    onClick = onRequestResetAnalyticsId,
                ),
            )
        }
        add(
            SearchResultEntry.Action(
                key = "clear_all",
                category = catData,
                title = stringResource(R.string.settings_clear_all),
                subtitle = stringResource(R.string.settings_clear_all_desc),
                keywords = stringResource(R.string.settings_search_kw_clear_all),
                icon = Icons.Rounded.DeleteForever,
                destructive = true,
                showArrow = false,
                onClick = onOpenClearDataDialog,
            ),
        )

        add(
            SearchResultEntry.Action(
                key = "reddit",
                category = catAbout,
                title = stringResource(R.string.settings_reddit),
                subtitle = stringResource(R.string.settings_reddit_sub),
                keywords = stringResource(R.string.settings_search_kw_reddit),
                icon = Icons.Rounded.Forum,
                onClick = { onOpenUrl("https://www.reddit.com/r/TempoStats/") },
            ),
        )
        add(
            SearchResultEntry.Action(
                key = "github",
                category = catAbout,
                title = stringResource(R.string.settings_github),
                subtitle = stringResource(R.string.settings_github_desc),
                keywords = stringResource(R.string.settings_search_kw_github),
                icon = Icons.Rounded.Code,
                onClick = { onOpenUrl("https://github.com/avinaxhroy/Tempo") },
            ),
        )
        add(
            SearchResultEntry.Action(
                key = "contribute",
                category = catAbout,
                title = stringResource(R.string.settings_contribute),
                subtitle = stringResource(R.string.settings_contribute_desc),
                keywords = stringResource(R.string.settings_search_kw_contribute),
                icon = Icons.Rounded.VolunteerActivism,
                onClick = { onOpenUrl("https://github.com/avinaxhroy/Tempo/blob/main/CONTRIBUTION.md") },
            ),
        )
        add(
            SearchResultEntry.Action(
                key = "rate",
                category = catAbout,
                title = stringResource(R.string.settings_rate_play_store),
                subtitle = null,
                keywords = stringResource(R.string.settings_search_kw_rate),
                icon = Icons.Rounded.StarOutline,
                onClick = onRateApp,
            ),
        )
        add(
            SearchResultEntry.Action(
                key = "privacy_policy",
                category = catAbout,
                title = stringResource(R.string.settings_privacy_policy),
                subtitle = null,
                keywords = stringResource(R.string.settings_search_kw_privacy_policy),
                icon = Icons.Rounded.Policy,
                onClick = { onOpenUrl("https://tempo.avinash.im/privacy/") },
            ),
        )
        add(
            SearchResultEntry.Action(
                key = "version",
                category = catAbout,
                title = stringResource(R.string.settings_version),
                subtitle = versionName,
                keywords = stringResource(R.string.settings_search_kw_version),
                icon = Icons.Rounded.Info,
                showArrow = false,
                onClick = null,
            ),
        )
    }

    val normalized = query.trim()
    // Titles win: when anything is named like the query, only those rows show. Otherwise fall back
    // to the looser match (subtitle, page name, keywords) so "battery" still finds the right switch.
    val grouped = remember(normalized, entries) {
        val byTitle = entries.filter { it.title.contains(normalized, ignoreCase = true) }
        val matches = byTitle.ifEmpty {
            entries.filter { entry ->
                (entry.subtitle?.contains(normalized, ignoreCase = true) == true) ||
                    entry.category.contains(normalized, ignoreCase = true) ||
                    entry.keywords.contains(normalized, ignoreCase = true)
            }
        }
        matches.groupBy { it.category }
    }

    if (grouped.isEmpty()) {
        InlineMessage(
            icon = Icons.Rounded.SearchOff,
            title = stringResource(R.string.settings_search_empty_title),
            text = stringResource(R.string.settings_search_empty_desc),
            actionLabel = stringResource(R.string.settings_search_clear),
            onAction = onClearSearch,
        )
    } else {
        GroupStack {
            grouped.entries.forEach { (category, items) ->
                RowGroup(label = category) {
                    items.forEach { entry ->
                        Divider()
                        when (entry) {
                            is SearchResultEntry.Toggle -> SwitchRow(
                                title = entry.title,
                                subtitle = entry.subtitle,
                                checked = entry.checked,
                                onCheckedChange = entry.onCheckedChange,
                                icon = entry.icon,
                            )

                            is SearchResultEntry.Action -> SettingsRow(
                                title = entry.title,
                                subtitle = entry.subtitle,
                                icon = entry.icon,
                                value = entry.value,
                                valueTone = entry.tone,
                                destructive = entry.destructive,
                                showChevron = entry.showArrow,
                                onClick = entry.onClick,
                            )
                        }
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}
