package me.avinas.tempo.ui.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.HourglassBottom
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Merge
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Policy
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.VolunteerActivism
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import me.avinas.tempo.ui.theme.Tempo
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import me.avinas.tempo.R
import me.avinas.tempo.ui.design.GroupStack
import me.avinas.tempo.ui.design.Notice
import me.avinas.tempo.ui.design.NoticeTone
import me.avinas.tempo.ui.design.RowGroup
import me.avinas.tempo.ui.design.SettingsRow
import me.avinas.tempo.ui.design.SwitchRow
import me.avinas.tempo.ui.design.ValueTone

// The pages behind the Settings hub. Each is a GroupStack of RowGroups: the title of a row says what
// it is, the value on the right says where it stands, the subtitle only explains.

@Composable
internal fun TrackingSettingsPage(
    uiState: SettingsUiState,
    notificationListenerEnabled: Boolean,
    needsBackgroundProtection: Boolean = false,
    batteryLevel: Int,
    minimumPlayDurationMs: Long,
    defaultMaxMusicDurationMs: Long?,
    overrideCount: Int,
    trackUnrecognizedApps: Boolean,
    onOpenNotificationListenerSettings: () -> Unit,
    onOpenBackgroundProtection: () -> Unit,
    onMinimumPlayClick: () -> Unit,
    onDefaultMaxClick: () -> Unit,
    onOverridesClick: () -> Unit,
    onTrackUnrecognizedChange: (Boolean) -> Unit,
    onTogglePauseLowBattery: (Boolean) -> Unit,
    onToggleFilterPodcasts: (Boolean) -> Unit,
    onToggleFilterAudiobooks: (Boolean) -> Unit,
) {
    GroupStack {
        RowGroup(label = stringResource(R.string.settings_section_status_access)) {
            Divider()
            SettingsRow(
                title = stringResource(R.string.settings_manage_permissions),
                subtitle = stringResource(R.string.settings_manage_permissions_desc),
                icon = Icons.Rounded.NotificationsActive,
                value = stringResource(if (notificationListenerEnabled) R.string.settings_status_enabled else R.string.settings_status_required),
                valueTone = if (notificationListenerEnabled) ValueTone.Neutral else ValueTone.Warning,
                onClick = onOpenNotificationListenerSettings,
            )
            Divider()
            SettingsRow(
                title = stringResource(if (needsBackgroundProtection) R.string.settings_configure_required else R.string.settings_background_protection),
                subtitle = stringResource(R.string.settings_prevent_killed),
                icon = Icons.Rounded.Security,
                value = stringResource(if (needsBackgroundProtection) R.string.settings_status_action_needed else R.string.settings_status_protected),
                valueTone = if (needsBackgroundProtection) ValueTone.Warning else ValueTone.Neutral,
                onClick = onOpenBackgroundProtection,
            )
            Divider()
            SwitchRow(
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

        RowGroup(label = stringResource(R.string.tracking_rules_section)) {
            Divider()
            SettingsRow(
                title = stringResource(R.string.tracking_count_listen_after),
                icon = Icons.Rounded.HourglassBottom,
                value = formatDuration(minimumPlayDurationMs),
                onClick = onMinimumPlayClick,
            )
            Divider()
            SettingsRow(
                title = stringResource(R.string.tracking_default_max_duration),
                icon = Icons.Rounded.Timer,
                value = defaultMaxMusicDurationMs?.let(::formatDuration) ?: stringResource(R.string.tracking_no_limit),
                onClick = onDefaultMaxClick,
            )
            Divider()
            SettingsRow(
                title = stringResource(R.string.tracking_content_exceptions),
                subtitle = if (overrideCount == 0) stringResource(R.string.tracking_content_exception_types) else null,
                icon = Icons.Rounded.Tune,
                value = if (overrideCount == 0) null else pluralStringResource(R.plurals.tracking_saved_rules, overrideCount, overrideCount),
                onClick = onOverridesClick,
            )
            Divider()
            SwitchRow(
                title = stringResource(R.string.tracking_track_unrecognized_apps),
                subtitle = stringResource(R.string.tracking_track_unrecognized_apps_desc),
                checked = trackUnrecognizedApps,
                onCheckedChange = onTrackUnrecognizedChange,
                icon = Icons.Rounded.Android,
            )
        }

        RowGroup(label = stringResource(R.string.settings_content_filtering)) {
            Divider()
            SwitchRow(
                title = stringResource(R.string.settings_filter_podcasts),
                subtitle = stringResource(R.string.settings_filter_podcasts_desc),
                checked = uiState.filterPodcasts,
                onCheckedChange = onToggleFilterPodcasts,
                icon = Icons.Rounded.Podcasts,
            )
            Divider()
            SwitchRow(
                title = stringResource(R.string.settings_filter_audiobooks),
                subtitle = stringResource(R.string.settings_filter_audiobooks_desc),
                checked = uiState.filterAudiobooks,
                onCheckedChange = onToggleFilterAudiobooks,
                icon = Icons.AutoMirrored.Rounded.MenuBook,
            )
        }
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
    systemNotificationsAllowed: Boolean = true,
    onOpenSystemNotificationSettings: () -> Unit = {},
) {
    GroupStack {
        if (!systemNotificationsAllowed) {
            Notice(
                icon = Icons.Rounded.NotificationsActive,
                tone = NoticeTone.Warning,
                title = stringResource(R.string.ln_notif_blocked_title),
                text = stringResource(R.string.ln_notif_blocked_desc),
                actionLabel = stringResource(R.string.ln_notif_blocked_action),
                onAction = onOpenSystemNotificationSettings,
            )
        }
        RowGroup(label = stringResource(R.string.settings_section_recaps)) {
            Divider()
            SwitchRow(
                title = stringResource(R.string.settings_daily_summary),
                subtitle = stringResource(R.string.settings_daily_summary_desc),
                checked = uiState.dailySummaryEnabled,
                onCheckedChange = onToggleDailySummary,
                icon = Icons.Rounded.Today,
            )
            Divider()
            SwitchRow(
                title = stringResource(R.string.settings_weekly_recap),
                subtitle = stringResource(R.string.settings_weekly_recap_desc),
                checked = uiState.weeklyRecapEnabled,
                onCheckedChange = onToggleWeeklyRecap,
                icon = Icons.Rounded.DateRange,
            )
        }

        if (uiState.isGamificationEnabled) {
            RowGroup(label = stringResource(R.string.settings_section_milestones)) {
                Divider()
                SwitchRow(
                    title = stringResource(R.string.settings_daily_challenges),
                    subtitle = stringResource(R.string.settings_daily_challenges_desc),
                    checked = uiState.dailyChallengesEnabled,
                    onCheckedChange = onToggleDailyChallenges,
                    icon = Icons.Rounded.Flag,
                )
                Divider()
                SwitchRow(
                    title = stringResource(R.string.settings_achievements),
                    subtitle = stringResource(R.string.settings_achievements_desc),
                    checked = uiState.achievementsEnabled,
                    onCheckedChange = onToggleAchievements,
                    icon = Icons.Rounded.EmojiEvents,
                )
            }
        } else {
            Notice(
                icon = Icons.Rounded.EmojiEvents,
                tone = NoticeTone.Neutral,
                title = stringResource(R.string.settings_gamification_disabled_title),
                text = stringResource(R.string.settings_gamification_disabled_desc),
                actionLabel = stringResource(R.string.settings_gamification_disabled_action),
                onAction = onOpenExperience,
            )
        }
    }
}

@Composable
internal fun ExperienceSettingsPage(
    uiState: SettingsUiState,
    onToggleExtendedAudio: (Boolean) -> Unit,
    onToggleGamification: (Boolean) -> Unit,
    onToggleHideStreaks: (Boolean) -> Unit,
) {
    GroupStack {
        RowGroup(label = stringResource(R.string.ln_levels_group_levels)) {
            Divider()
            SwitchRow(
                title = stringResource(R.string.settings_enable_gamification),
                subtitle = stringResource(R.string.settings_enable_gamification_desc),
                checked = uiState.isGamificationEnabled,
                onCheckedChange = onToggleGamification,
                icon = Icons.Rounded.EmojiEvents,
            )
            Divider()
            SwitchRow(
                title = stringResource(R.string.settings_hide_streaks),
                subtitle = stringResource(R.string.settings_hide_streaks_desc),
                checked = uiState.hideStreaks,
                onCheckedChange = onToggleHideStreaks,
                icon = Icons.Rounded.VisibilityOff,
            )
        }

        RowGroup(label = stringResource(R.string.ln_levels_group_insights)) {
            Divider()
            SwitchRow(
                title = stringResource(R.string.settings_extended_audio),
                subtitle = stringResource(R.string.settings_extended_audio_desc),
                checked = uiState.extendedAudioAnalysisEnabled,
                onCheckedChange = onToggleExtendedAudio,
                icon = Icons.Rounded.AutoAwesome,
            )
        }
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

    GroupStack {
        RowGroup(label = stringResource(R.string.settings_section_live_sync)) {
            Divider()
            if (uiState.isLastFmConnected) {
                SettingsRow(
                    title = stringResource(
                        R.string.settings_lastfm_connected,
                        uiState.lastFmUsername ?: stringResource(R.string.settings_status_connected),
                    ),
                    subtitle = if (!uiState.hasLastFmApiKey) {
                        stringResource(R.string.settings_lastfm_key_required_desc)
                    } else {
                        when (uiState.lastFmSyncFrequency) {
                            "DAILY" -> stringResource(R.string.settings_lastfm_sync_daily)
                            "WEEKLY" -> stringResource(R.string.settings_lastfm_sync_weekly)
                            else -> stringResource(R.string.settings_lastfm_import_complete)
                        }
                    },
                    icon = lastFmIcon,
                    value = stringResource(if (uiState.hasLastFmApiKey) R.string.settings_status_connected else R.string.settings_status_key_needed),
                    valueTone = if (uiState.hasLastFmApiKey) ValueTone.Neutral else ValueTone.Warning,
                    onClick = onOpenLastFmImport,
                )
            } else {
                SettingsRow(
                    title = stringResource(R.string.settings_import_row_lastfm),
                    subtitle = stringResource(R.string.settings_import_row_lastfm_desc),
                    icon = lastFmIcon,
                    onClick = onOpenLastFmImport,
                )
            }
            Divider()
            if (uiState.isListenBrainzConnected) {
                SettingsRow(
                    title = stringResource(
                        R.string.settings_listenbrainz_connected,
                        uiState.listenBrainzUsername ?: stringResource(R.string.settings_status_connected),
                    ),
                    subtitle = when (uiState.listenBrainzSyncFrequency) {
                        "DAILY" -> stringResource(R.string.settings_listenbrainz_sync_daily)
                        "WEEKLY" -> stringResource(R.string.settings_listenbrainz_sync_weekly)
                        else -> stringResource(R.string.settings_listenbrainz_import_complete)
                    },
                    icon = listenBrainzIcon,
                    value = stringResource(R.string.settings_status_connected),
                    onClick = onOpenListenBrainzImport,
                )
            } else {
                SettingsRow(
                    title = stringResource(R.string.settings_import_row_listenbrainz),
                    subtitle = stringResource(R.string.settings_import_row_listenbrainz_desc),
                    icon = listenBrainzIcon,
                    onClick = onOpenListenBrainzImport,
                )
            }
        }

        RowGroup(label = stringResource(R.string.settings_section_platform_exports)) {
            Divider()
            SettingsRow(
                title = stringResource(R.string.settings_import_row_spotify),
                subtitle = stringResource(R.string.settings_import_row_spotify_desc),
                icon = spotifyIcon,
                onClick = onOpenSpotifyJsonImport,
            )
            Divider()
            SettingsRow(
                title = stringResource(R.string.settings_import_row_apple_music),
                subtitle = stringResource(R.string.settings_import_row_apple_music_desc),
                icon = appleMusicIcon,
                onClick = onOpenAppleMusicImport,
            )
            Divider()
            SettingsRow(
                title = stringResource(R.string.settings_import_row_youtube_music),
                subtitle = stringResource(R.string.settings_import_row_youtube_music_desc),
                icon = youTubeMusicIcon,
                onClick = onOpenYouTubeMusicImport,
            )
            Divider()
            SettingsRow(
                title = stringResource(R.string.settings_import_row_deezer),
                subtitle = stringResource(R.string.settings_import_row_deezer_desc),
                icon = deezerIcon,
                onClick = onOpenDeezerImport,
            )
            Divider()
            SettingsRow(
                title = stringResource(R.string.settings_import_row_musicolet),
                subtitle = stringResource(R.string.settings_import_row_musicolet_desc),
                icon = musicoletIcon,
                onClick = onOpenMusicoletImport,
            )
        }

        RowGroup(label = stringResource(R.string.settings_section_browser)) {
            Divider()
            SettingsRow(
                title = stringResource(R.string.settings_import_row_extension),
                subtitle = stringResource(R.string.settings_import_row_extension_desc),
                icon = browserExtensionIcon,
                onClick = onOpenExtensionImport,
            )
        }
    }
}

@Composable
internal fun DataPrivacySettingsPage(
    uiState: SettingsUiState,
    selectedCoverSourceName: String,
    onToggleSmartMerge: (Boolean) -> Unit,
    onOpenCoverSourceDialog: () -> Unit,
    onOpenEnrichmentReport: () -> Unit,
    onOpenYourData: () -> Unit,
    onToggleAnalytics: (Boolean) -> Unit,
    onRequestResetAnalyticsId: () -> Unit,
    onOpenClearDataDialog: () -> Unit,
) {
    GroupStack {
        RowGroup(label = stringResource(R.string.settings_section_artwork_metadata)) {
            Divider()
            SwitchRow(
                title = stringResource(R.string.settings_smart_merge),
                subtitle = stringResource(R.string.settings_smart_merge_desc),
                checked = uiState.mergeAlternateVersions,
                onCheckedChange = onToggleSmartMerge,
                icon = Icons.Rounded.Merge,
            )
            Divider()
            SettingsRow(
                title = stringResource(R.string.settings_cover_source_title),
                icon = Icons.Rounded.Album,
                value = selectedCoverSourceName,
                onClick = onOpenCoverSourceDialog,
            )
            Divider()
            SettingsRow(
                title = stringResource(R.string.enrichment_report_settings_option),
                subtitle = stringResource(R.string.enrichment_report_settings_option_desc),
                icon = Icons.Rounded.AutoAwesome,
                onClick = onOpenEnrichmentReport,
            )
        }

        RowGroup(label = stringResource(R.string.settings_section_privacy_telemetry)) {
            if (uiState.analyticsConfigured) {
                Divider()
                SwitchRow(
                    title = stringResource(R.string.settings_analytics_toggle),
                    subtitle = stringResource(R.string.settings_analytics_toggle_desc),
                    checked = uiState.analyticsEnabled,
                    onCheckedChange = onToggleAnalytics,
                    icon = Icons.Rounded.PrivacyTip,
                )
                Divider()
                SettingsRow(
                    title = stringResource(R.string.settings_analytics_reset_id),
                    subtitle = stringResource(R.string.settings_analytics_reset_id_desc),
                    icon = Icons.Rounded.Refresh,
                    showChevron = false,
                    onClick = onRequestResetAnalyticsId,
                )
            }
            Divider()
            SettingsRow(
                title = stringResource(R.string.settings_data_diagnostics),
                subtitle = stringResource(R.string.settings_data_diagnostics_desc),
                icon = Icons.Rounded.Analytics,
                onClick = onOpenYourData,
            )
        }

        RowGroup(label = stringResource(R.string.settings_section_danger_zone)) {
            Divider()
            SettingsRow(
                title = stringResource(R.string.settings_clear_all),
                subtitle = stringResource(R.string.settings_clear_all_desc),
                icon = Icons.Rounded.DeleteForever,
                destructive = true,
                showChevron = false,
                onClick = onOpenClearDataDialog,
            )
        }
    }
}

@Composable
internal fun AboutCommunitySettingsPage(
    versionName: String,
    onOpenUrl: (String) -> Unit,
    onRateApp: () -> Unit,
) {
    GroupStack {
        RowGroup(label = stringResource(R.string.settings_community)) {
            Divider()
            SettingsRow(
                title = stringResource(R.string.settings_reddit),
                subtitle = stringResource(R.string.settings_reddit_sub),
                icon = Icons.Rounded.Forum,
                showChevron = false,
                trailing = { ExternalMark() },
                onClick = { onOpenUrl("https://www.reddit.com/r/TempoStats/") },
            )
            Divider()
            SettingsRow(
                title = stringResource(R.string.settings_github),
                subtitle = stringResource(R.string.settings_github_desc),
                icon = Icons.Rounded.Code,
                showChevron = false,
                trailing = { ExternalMark() },
                onClick = { onOpenUrl("https://github.com/avinaxhroy/Tempo") },
            )
            Divider()
            SettingsRow(
                title = stringResource(R.string.settings_contribute),
                subtitle = stringResource(R.string.settings_contribute_desc),
                icon = Icons.Rounded.VolunteerActivism,
                showChevron = false,
                trailing = { ExternalMark() },
                onClick = { onOpenUrl("https://github.com/avinaxhroy/Tempo/blob/main/CONTRIBUTION.md") },
            )
        }

        RowGroup(label = stringResource(R.string.settings_section_app_info)) {
            Divider()
            SettingsRow(
                title = stringResource(R.string.settings_rate_play_store),
                icon = Icons.Rounded.StarOutline,
                showChevron = false,
                trailing = { ExternalMark() },
                onClick = onRateApp,
            )
            Divider()
            SettingsRow(
                title = stringResource(R.string.settings_privacy_policy),
                icon = Icons.Rounded.Policy,
                showChevron = false,
                trailing = { ExternalMark() },
                onClick = { onOpenUrl("https://tempo.avinash.im/privacy/") },
            )
            Divider()
            SettingsRow(
                title = stringResource(R.string.settings_version),
                icon = Icons.Rounded.Info,
                value = versionName,
            )
        }
    }
}

/** The mark on a row that leaves the app (browser or Play Store), where a chevron would promise an in-app page. */
@Composable
private fun ExternalMark() {
    Icon(
        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
        contentDescription = null,
        tint = Tempo.colors.textTertiary,
        modifier = Modifier.size(18.dp),
    )
}
