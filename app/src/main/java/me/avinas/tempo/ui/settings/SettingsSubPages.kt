package me.avinas.tempo.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.FilterAlt
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.HourglassBottom
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Merge
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.Policy
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.VolunteerActivism
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import me.avinas.tempo.R
import me.avinas.tempo.ui.components.SettingsGroupCard
import me.avinas.tempo.ui.components.SettingsInsetDivider
import me.avinas.tempo.ui.components.SettingsOption
import me.avinas.tempo.ui.components.SettingsSectionHeader
import me.avinas.tempo.ui.components.SettingsStatusBanner
import me.avinas.tempo.ui.components.SettingsSwitch
import me.avinas.tempo.ui.theme.TempoError
import me.avinas.tempo.ui.theme.TempoSuccess
import me.avinas.tempo.ui.theme.TempoWarning
import me.avinas.tempo.ui.theme.TextSecondary
import me.avinas.tempo.utils.OemBackgroundHelper

@Composable
internal fun TrackingSettingsPage(
    uiState: SettingsUiState,
    notificationListenerEnabled: Boolean,
    isXiaomiDevice: Boolean,
    autostartState: OemBackgroundHelper.AutostartState,
    needsBackgroundProtection: Boolean = false,
    batteryLevel: Int,
    selectedCoverSourceName: String,
    minimumPlayDurationMs: Long,
    defaultMaxMusicDurationMs: Long?,
    overrideCount: Int,
    trackUnrecognizedApps: Boolean,
    onOpenNotificationListenerSettings: () -> Unit,
    onOpenSupportedApps: () -> Unit,
    onOpenBackgroundProtection: () -> Unit,
    onMinimumPlayClick: () -> Unit,
    onDefaultMaxClick: () -> Unit,
    onOverridesClick: () -> Unit,
    onTrackUnrecognizedChange: (Boolean) -> Unit,
    onTogglePauseLowBattery: (Boolean) -> Unit,
    onOpenCoverSourceDialog: () -> Unit,
    onToggleFilterPodcasts: (Boolean) -> Unit,
    onToggleFilterAudiobooks: (Boolean) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        SettingsSectionHeader(stringResource(R.string.settings_section_status_access))
        SettingsGroupCard {
            SettingsOption(
                title = stringResource(R.string.settings_manage_permissions),
                subtitle = stringResource(R.string.settings_manage_permissions_desc),
                icon = Icons.Rounded.NotificationsActive,
                badgeText = if (notificationListenerEnabled) {
                    stringResource(R.string.settings_status_enabled)
                } else {
                    stringResource(R.string.settings_status_required)
                },
                badgeColor = if (notificationListenerEnabled) TempoSuccess else TempoWarning,
                onClick = onOpenNotificationListenerSettings,
            )
            SettingsInsetDivider(hasLeadingIcon = true)
            SettingsOption(
                title = stringResource(R.string.settings_manage_apps),
                subtitle = stringResource(R.string.settings_manage_apps_desc),
                icon = Icons.Rounded.Apps,
                onClick = onOpenSupportedApps,
            )
            SettingsInsetDivider(hasLeadingIcon = true)
            SettingsOption(
                title = if (needsBackgroundProtection) {
                    stringResource(R.string.settings_configure_required)
                } else {
                    stringResource(R.string.settings_background_protection)
                },
                subtitle = stringResource(R.string.settings_prevent_killed),
                icon = Icons.Rounded.Security,
                badgeText = if (needsBackgroundProtection) {
                    stringResource(R.string.settings_status_action_needed)
                } else {
                    stringResource(R.string.settings_status_protected)
                },
                badgeColor = if (needsBackgroundProtection) TempoWarning else TempoSuccess,
                onClick = onOpenBackgroundProtection,
            )
        }

        Spacer(modifier = Modifier.height(22.dp))

        SettingsSectionHeader(stringResource(R.string.tracking_rules_section))
        SettingsGroupCard {
            SettingsOption(
                title = stringResource(R.string.tracking_count_listen_after),
                subtitle = formatDuration(minimumPlayDurationMs),
                icon = Icons.Rounded.HourglassBottom,
                onClick = onMinimumPlayClick,
            )
            SettingsInsetDivider(hasLeadingIcon = true)
            SettingsOption(
                title = stringResource(R.string.tracking_default_max_duration),
                subtitle = defaultMaxMusicDurationMs?.let(::formatDuration)
                    ?: stringResource(R.string.tracking_no_limit),
                icon = Icons.Rounded.Timer,
                onClick = onDefaultMaxClick,
            )
            SettingsInsetDivider(hasLeadingIcon = true)
            SettingsOption(
                title = stringResource(R.string.tracking_content_exceptions),
                subtitle = if (overrideCount == 0) {
                    stringResource(R.string.tracking_content_exception_types)
                } else {
                    pluralStringResource(R.plurals.tracking_saved_rules, overrideCount, overrideCount)
                },
                icon = Icons.Rounded.Tune,
                onClick = onOverridesClick,
            )
            SettingsInsetDivider(hasLeadingIcon = true)
            SettingsSwitch(
                title = stringResource(R.string.tracking_track_unrecognized_apps),
                subtitle = stringResource(R.string.tracking_track_unrecognized_apps_desc),
                checked = trackUnrecognizedApps,
                onCheckedChange = onTrackUnrecognizedChange,
                icon = Icons.Rounded.Android,
            )
        }

        Spacer(modifier = Modifier.height(22.dp))

        SettingsSectionHeader(stringResource(R.string.settings_content_filtering))
        SettingsGroupCard {
            SettingsSwitch(
                title = stringResource(R.string.settings_filter_podcasts),
                subtitle = stringResource(R.string.settings_filter_podcasts_desc),
                checked = uiState.filterPodcasts,
                onCheckedChange = onToggleFilterPodcasts,
                icon = Icons.Rounded.FilterAlt,
            )
            SettingsInsetDivider(hasLeadingIcon = true)
            SettingsSwitch(
                title = stringResource(R.string.settings_filter_audiobooks),
                subtitle = stringResource(R.string.settings_filter_audiobooks_desc),
                checked = uiState.filterAudiobooks,
                onCheckedChange = onToggleFilterAudiobooks,
                icon = Icons.Rounded.FilterAlt,
            )
        }

        Spacer(modifier = Modifier.height(22.dp))

        SettingsSectionHeader(stringResource(R.string.settings_section_artwork_power))
        SettingsGroupCard {
            SettingsOption(
                title = stringResource(R.string.settings_cover_source_title),
                subtitle = selectedCoverSourceName,
                icon = Icons.Rounded.Album,
                onClick = onOpenCoverSourceDialog,
            )
            SettingsInsetDivider(hasLeadingIcon = true)
            SettingsSwitch(
                title = stringResource(R.string.settings_pause_tracking_low_battery),
                subtitle = if (uiState.pauseTrackingOnLowBattery) {
                    stringResource(R.string.settings_pause_tracking_on_desc, batteryLevel)
                } else {
                    stringResource(R.string.settings_pause_tracking_off_desc)
                },
                checked = uiState.pauseTrackingOnLowBattery,
                onCheckedChange = onTogglePauseLowBattery,
                icon = Icons.Rounded.BatterySaver,
            )
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
internal fun NotificationsSettingsPage(
    uiState: SettingsUiState,
    onToggleDailySummary: (Boolean) -> Unit,
    onToggleWeeklyRecap: (Boolean) -> Unit,
    onToggleDailyChallenges: (Boolean) -> Unit,
    onToggleAchievements: (Boolean) -> Unit,
    onOpenExperience: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        SettingsSectionHeader(stringResource(R.string.settings_section_recaps))
        SettingsGroupCard {
            SettingsSwitch(
                title = stringResource(R.string.settings_daily_summary),
                subtitle = stringResource(R.string.settings_daily_summary_desc),
                checked = uiState.dailySummaryEnabled,
                onCheckedChange = onToggleDailySummary,
                icon = Icons.Rounded.NotificationsNone,
            )
            SettingsInsetDivider(hasLeadingIcon = true)
            SettingsSwitch(
                title = stringResource(R.string.settings_weekly_recap),
                subtitle = stringResource(R.string.settings_weekly_recap_desc),
                checked = uiState.weeklyRecapEnabled,
                onCheckedChange = onToggleWeeklyRecap,
                icon = Icons.Rounded.NotificationsNone,
            )
        }

        Spacer(modifier = Modifier.height(22.dp))

        SettingsSectionHeader(stringResource(R.string.settings_section_milestones))
        if (uiState.isGamificationEnabled) {
            SettingsGroupCard {
                SettingsSwitch(
                    title = stringResource(R.string.settings_daily_challenges),
                    subtitle = stringResource(R.string.settings_daily_challenges_desc),
                    checked = uiState.dailyChallengesEnabled,
                    onCheckedChange = onToggleDailyChallenges,
                    icon = Icons.Rounded.EmojiEvents,
                )
                SettingsInsetDivider(hasLeadingIcon = true)
                SettingsSwitch(
                    title = stringResource(R.string.settings_achievements),
                    subtitle = stringResource(R.string.settings_achievements_desc),
                    checked = uiState.achievementsEnabled,
                    onCheckedChange = onToggleAchievements,
                    icon = Icons.Rounded.EmojiEvents,
                )
            }
        } else {
            SettingsStatusBanner(
                icon = Icons.Rounded.EmojiEvents,
                title = stringResource(R.string.settings_gamification_disabled_title),
                subtitle = stringResource(R.string.settings_gamification_disabled_desc),
                actionLabel = stringResource(R.string.settings_gamification_disabled_action),
                accentColor = TextSecondary,
                onClick = onOpenExperience,
            )
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
internal fun ExperienceSettingsPage(
    uiState: SettingsUiState,
    currentLanguageName: String,
    onOpenLanguageDialog: () -> Unit,
    onToggleExtendedAudio: (Boolean) -> Unit,
    onToggleGamification: (Boolean) -> Unit,
    onToggleHideStreaks: (Boolean) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        SettingsSectionHeader(stringResource(R.string.settings_language))
        SettingsGroupCard {
            SettingsOption(
                title = stringResource(R.string.settings_language_title),
                subtitle = currentLanguageName,
                icon = Icons.Rounded.Language,
                onClick = onOpenLanguageDialog,
            )
        }

        Spacer(modifier = Modifier.height(22.dp))

        SettingsSectionHeader(stringResource(R.string.settings_section_insights_display))
        SettingsGroupCard {
            SettingsSwitch(
                title = stringResource(R.string.settings_extended_audio),
                subtitle = stringResource(R.string.settings_extended_audio_desc),
                checked = uiState.extendedAudioAnalysisEnabled,
                onCheckedChange = onToggleExtendedAudio,
                icon = Icons.Rounded.AutoAwesome,
            )
            SettingsInsetDivider(hasLeadingIcon = true)
            SettingsSwitch(
                title = stringResource(R.string.settings_enable_gamification),
                subtitle = stringResource(R.string.settings_enable_gamification_desc),
                checked = uiState.isGamificationEnabled,
                onCheckedChange = onToggleGamification,
                icon = Icons.Rounded.EmojiEvents,
            )
            SettingsInsetDivider(hasLeadingIcon = true)
            SettingsSwitch(
                title = stringResource(R.string.settings_hide_streaks),
                subtitle = stringResource(R.string.settings_hide_streaks_desc),
                checked = uiState.hideStreaks,
                onCheckedChange = onToggleHideStreaks,
                icon = Icons.Rounded.VisibilityOff,
            )
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
internal fun ImportHistorySettingsPage(
    uiState: SettingsUiState,
    onOpenLastFmImport: () -> Unit,
    onOpenListenBrainzImport: () -> Unit,
    onOpenSpotifyJsonImport: () -> Unit,
    onOpenAppleMusicImport: () -> Unit,
    onOpenYouTubeMusicImport: () -> Unit,
    onOpenDeezerImport: () -> Unit,
    onOpenMusicoletImport: () -> Unit,
    onOpenExtensionImport: () -> Unit,
) {
    val lastFmIcon = ImageVector.vectorResource(id = R.drawable.ic_lastfm)
    val listenBrainzIcon = ImageVector.vectorResource(id = R.drawable.ic_import_listenbrainz)
    val spotifyIcon = ImageVector.vectorResource(id = R.drawable.ic_spotify_mark)
    val appleMusicIcon = ImageVector.vectorResource(id = R.drawable.ic_import_apple_music)
    val youTubeMusicIcon = ImageVector.vectorResource(id = R.drawable.ic_ytmusic_mark)
    val deezerIcon = ImageVector.vectorResource(id = R.drawable.ic_import_deezer)
    val musicoletIcon = ImageVector.vectorResource(id = R.drawable.ic_import_musicolet)
    val browserExtensionIcon = ImageVector.vectorResource(id = R.drawable.ic_import_browser_extension)

    Column(modifier = Modifier.fillMaxWidth()) {
        SettingsSectionHeader(stringResource(R.string.settings_section_live_sync))
        SettingsGroupCard {
            if (uiState.isLastFmConnected) {
                SettingsOption(
                    title = stringResource(R.string.settings_lastfm_connected, uiState.lastFmUsername ?: "Connected"),
                    subtitle = when (uiState.lastFmSyncFrequency) {
                        "DAILY" -> stringResource(R.string.settings_lastfm_sync_daily)
                        "WEEKLY" -> stringResource(R.string.settings_lastfm_sync_weekly)
                        else -> stringResource(R.string.settings_lastfm_import_complete)
                    },
                    icon = lastFmIcon,
                    badgeText = stringResource(R.string.settings_status_connected),
                    badgeColor = TempoSuccess,
                    onClick = onOpenLastFmImport,
                )
            } else {
                SettingsOption(
                    title = stringResource(R.string.settings_import_lastfm),
                    subtitle = stringResource(R.string.settings_import_lastfm_desc),
                    icon = lastFmIcon,
                    onClick = onOpenLastFmImport,
                )
            }
            SettingsInsetDivider(hasLeadingIcon = true)
            if (uiState.isListenBrainzConnected) {
                SettingsOption(
                    title = stringResource(R.string.settings_listenbrainz_connected, uiState.listenBrainzUsername ?: "Connected"),
                    subtitle = when (uiState.listenBrainzSyncFrequency) {
                        "DAILY" -> stringResource(R.string.settings_listenbrainz_sync_daily)
                        "WEEKLY" -> stringResource(R.string.settings_listenbrainz_sync_weekly)
                        else -> stringResource(R.string.settings_listenbrainz_import_complete)
                    },
                    icon = listenBrainzIcon,
                    badgeText = stringResource(R.string.settings_status_connected),
                    badgeColor = TempoSuccess,
                    onClick = onOpenListenBrainzImport,
                )
            } else {
                SettingsOption(
                    title = stringResource(R.string.settings_import_listenbrainz),
                    subtitle = stringResource(R.string.settings_import_listenbrainz_desc),
                    icon = listenBrainzIcon,
                    onClick = onOpenListenBrainzImport,
                )
            }
        }

        Spacer(modifier = Modifier.height(22.dp))

        SettingsSectionHeader(stringResource(R.string.settings_section_platform_exports))
        SettingsGroupCard {
            SettingsOption(
                title = stringResource(R.string.settings_import_spotify_json),
                subtitle = stringResource(R.string.settings_import_spotify_json_desc),
                icon = spotifyIcon,
                onClick = onOpenSpotifyJsonImport,
            )
            SettingsInsetDivider(hasLeadingIcon = true)
            SettingsOption(
                title = stringResource(R.string.settings_import_apple_music),
                subtitle = stringResource(R.string.settings_import_apple_music_desc),
                icon = appleMusicIcon,
                onClick = onOpenAppleMusicImport,
            )
            SettingsInsetDivider(hasLeadingIcon = true)
            SettingsOption(
                title = stringResource(R.string.settings_import_youtube_music),
                subtitle = stringResource(R.string.settings_import_youtube_music_desc),
                icon = youTubeMusicIcon,
                onClick = onOpenYouTubeMusicImport,
            )
            SettingsInsetDivider(hasLeadingIcon = true)
            SettingsOption(
                title = stringResource(R.string.settings_import_deezer),
                subtitle = stringResource(R.string.settings_import_deezer_desc),
                icon = deezerIcon,
                onClick = onOpenDeezerImport,
            )
            SettingsInsetDivider(hasLeadingIcon = true)
            SettingsOption(
                title = stringResource(R.string.settings_import_musicolet),
                subtitle = stringResource(R.string.settings_import_musicolet_desc),
                icon = musicoletIcon,
                onClick = onOpenMusicoletImport,
            )
        }

        Spacer(modifier = Modifier.height(22.dp))

        SettingsSectionHeader(stringResource(R.string.settings_section_browser))
        SettingsGroupCard {
            SettingsOption(
                title = stringResource(R.string.settings_import_extension),
                subtitle = stringResource(R.string.settings_import_extension_desc),
                icon = browserExtensionIcon,
                onClick = onOpenExtensionImport,
            )
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
internal fun DataPrivacySettingsPage(
    uiState: SettingsUiState,
    onOpenBackup: () -> Unit,
    onToggleSmartMerge: (Boolean) -> Unit,
    onOpenEnrichmentReport: () -> Unit,
    onOpenYourData: () -> Unit,
    onToggleAnalytics: (Boolean) -> Unit,
    onResetAnalyticsId: () -> Unit,
    onOpenClearDataDialog: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        SettingsSectionHeader(stringResource(R.string.settings_section_backup_library))
        SettingsGroupCard {
            SettingsOption(
                title = stringResource(R.string.settings_backup_restore),
                subtitle = stringResource(R.string.settings_backup_restore_desc),
                icon = Icons.Rounded.Backup,
                onClick = onOpenBackup,
            )
            SettingsInsetDivider(hasLeadingIcon = true)
            SettingsSwitch(
                title = stringResource(R.string.settings_smart_merge),
                subtitle = stringResource(R.string.settings_smart_merge_desc),
                checked = uiState.mergeAlternateVersions,
                onCheckedChange = onToggleSmartMerge,
                icon = Icons.Rounded.Merge,
            )
            SettingsInsetDivider(hasLeadingIcon = true)
            SettingsOption(
                title = stringResource(R.string.enrichment_report_settings_option),
                subtitle = stringResource(R.string.enrichment_report_settings_option_desc),
                icon = Icons.Rounded.AutoAwesome,
                onClick = onOpenEnrichmentReport,
            )
            SettingsInsetDivider(hasLeadingIcon = true)
            SettingsOption(
                title = stringResource(R.string.settings_data_diagnostics),
                subtitle = stringResource(R.string.settings_data_diagnostics_desc),
                icon = Icons.Rounded.Analytics,
                onClick = onOpenYourData,
            )
        }

        if (uiState.analyticsConfigured) {
            Spacer(modifier = Modifier.height(22.dp))
            SettingsSectionHeader(stringResource(R.string.settings_section_privacy_telemetry))
            SettingsGroupCard {
                SettingsSwitch(
                    title = stringResource(R.string.settings_analytics_toggle),
                    subtitle = stringResource(R.string.settings_analytics_toggle_desc),
                    checked = uiState.analyticsEnabled,
                    onCheckedChange = onToggleAnalytics,
                    icon = Icons.Rounded.PrivacyTip,
                )
                SettingsInsetDivider(hasLeadingIcon = true)
                SettingsOption(
                    title = stringResource(R.string.settings_analytics_reset_id),
                    subtitle = stringResource(R.string.settings_analytics_reset_id_desc),
                    icon = Icons.Rounded.Refresh,
                    onClick = onResetAnalyticsId,
                )
            }
        }

        Spacer(modifier = Modifier.height(22.dp))

        SettingsSectionHeader(stringResource(R.string.settings_section_danger_zone))
        SettingsGroupCard {
            SettingsOption(
                title = stringResource(R.string.settings_clear_all),
                subtitle = stringResource(R.string.settings_clear_all_desc),
                textColor = TempoError,
                icon = Icons.Rounded.DeleteForever,
                iconTint = TempoError,
                onClick = onOpenClearDataDialog,
            )
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
internal fun AboutCommunitySettingsPage(
    versionName: String,
    onOpenUrl: (String) -> Unit,
    onRateApp: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        SettingsSectionHeader(stringResource(R.string.settings_community))
        SettingsGroupCard {
            SettingsOption(
                title = stringResource(R.string.settings_reddit),
                subtitle = stringResource(R.string.settings_reddit_sub),
                icon = Icons.Rounded.Forum,
                onClick = { onOpenUrl("https://www.reddit.com/r/TempoStats/") },
            )
            SettingsInsetDivider(hasLeadingIcon = true)
            SettingsOption(
                title = stringResource(R.string.settings_github),
                subtitle = stringResource(R.string.settings_github_desc),
                icon = Icons.Rounded.Code,
                onClick = { onOpenUrl("https://github.com/avinaxhroy/Tempo") },
            )
            SettingsInsetDivider(hasLeadingIcon = true)
            SettingsOption(
                title = stringResource(R.string.settings_contribute),
                subtitle = stringResource(R.string.settings_contribute_desc),
                icon = Icons.Rounded.VolunteerActivism,
                onClick = { onOpenUrl("https://github.com/avinaxhroy/Tempo/blob/main/CONTRIBUTION.md") },
            )
        }

        Spacer(modifier = Modifier.height(22.dp))

        SettingsSectionHeader(stringResource(R.string.settings_section_app_info))
        SettingsGroupCard {
            SettingsOption(
                title = stringResource(R.string.settings_rate_play_store),
                icon = Icons.Rounded.StarOutline,
                onClick = onRateApp,
            )
            SettingsInsetDivider(hasLeadingIcon = true)
            SettingsOption(
                title = stringResource(R.string.settings_privacy_policy),
                icon = Icons.Rounded.Policy,
                onClick = { onOpenUrl("https://tempo.avinash.im/privacy/") },
            )
            SettingsInsetDivider(hasLeadingIcon = true)
            SettingsOption(
                title = stringResource(R.string.settings_version),
                subtitle = versionName,
                icon = Icons.Rounded.Info,
                showArrow = false,
            )
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}
