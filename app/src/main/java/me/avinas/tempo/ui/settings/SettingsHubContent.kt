package me.avinas.tempo.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Policy
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.VolunteerActivism
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.avinas.tempo.R
import me.avinas.tempo.ui.components.CachedAsyncImage
import me.avinas.tempo.ui.components.GlassCard
import me.avinas.tempo.ui.components.GlassCardVariant
import me.avinas.tempo.ui.components.NeoSearchEmptyState
import me.avinas.tempo.ui.components.SettingsGroupCard
import me.avinas.tempo.ui.components.SettingsHubRow
import me.avinas.tempo.ui.components.SettingsInsetDivider
import me.avinas.tempo.ui.components.SettingsOption
import me.avinas.tempo.ui.components.SettingsSearchBar
import me.avinas.tempo.ui.components.SettingsSectionHeader
import me.avinas.tempo.ui.components.SettingsStatusBanner
import me.avinas.tempo.ui.components.SettingsSwitch
import me.avinas.tempo.ui.components.TactileActionPill
import me.avinas.tempo.ui.theme.Divider as ThemeDivider
import me.avinas.tempo.ui.theme.GlassBorderMedium
import me.avinas.tempo.ui.theme.GlassBorderTint
import me.avinas.tempo.ui.theme.TempoDarkSurfaceElevated
import me.avinas.tempo.ui.theme.TempoDarkSurfaceSunken
import me.avinas.tempo.ui.theme.TempoError
import me.avinas.tempo.ui.theme.TempoPrimary
import me.avinas.tempo.ui.theme.TempoSuccess
import me.avinas.tempo.ui.theme.TempoWarning
import me.avinas.tempo.ui.theme.TextPrimary
import me.avinas.tempo.ui.theme.TextSecondary
import me.avinas.tempo.ui.theme.TextTertiary
import me.avinas.tempo.utils.OemBackgroundHelper

private val HubCardShape = RoundedCornerShape(20.dp)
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
        val textColor: Color = TextPrimary,
        val showArrow: Boolean = true,
        val badgeText: String? = null,
        val badgeColor: Color = TempoPrimary,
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
        SettingsSearchBar(
            query = searchQuery,
            onQueryChange = onSearchQueryChange,
            placeholder = stringResource(R.string.settings_search_placeholder),
        )

        Spacer(modifier = Modifier.height(16.dp))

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
            ProfileHeroCard(
                userName = uiState.userName,
                profileImagePath = uiState.profileImagePath,
                onCardClick = onOpenProfileDialog,
                onAvatarClick = onPickProfilePhoto,
            )

            // Conditional attention banner — only surfaces when user action is needed
            if (!notificationListenerEnabled) {
                Spacer(modifier = Modifier.height(14.dp))
                SettingsStatusBanner(
                    icon = Icons.Rounded.WarningAmber,
                    title = stringResource(R.string.settings_banner_permission_title),
                    subtitle = stringResource(R.string.settings_banner_permission_desc),
                    actionLabel = stringResource(R.string.settings_banner_permission_action),
                    accentColor = TempoWarning,
                    onClick = onOpenNotificationListenerSettings,
                )
            } else if (needsBackgroundProtection) {
                Spacer(modifier = Modifier.height(14.dp))
                SettingsStatusBanner(
                    icon = Icons.Rounded.Security,
                    title = stringResource(
                        if (isXiaomiDevice && autostartState == OemBackgroundHelper.AutostartState.DISABLED) {
                            R.string.settings_banner_xiaomi_title
                        } else {
                            R.string.settings_banner_bg_title
                        },
                    ),
                    subtitle = stringResource(
                        if (isXiaomiDevice && autostartState == OemBackgroundHelper.AutostartState.DISABLED) {
                            R.string.settings_banner_xiaomi_desc
                        } else {
                            R.string.settings_banner_bg_desc
                        },
                    ),
                    actionLabel = stringResource(R.string.settings_banner_xiaomi_action),
                    accentColor = TempoWarning,
                    onClick = onOpenBackgroundProtection,
                )
            }

            Spacer(modifier = Modifier.height(22.dp))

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
            val notificationsSubtitle = if (enabledNotifCount == 0) {
                stringResource(R.string.settings_hub_notifications_all_off)
            } else {
                stringResource(R.string.settings_hub_notifications_summary, enabledNotifCount, totalNotifCount)
            }

            val gamificationLabel = if (uiState.isGamificationEnabled) {
                stringResource(R.string.settings_hub_experience_gamification_on)
            } else {
                stringResource(R.string.settings_hub_experience_gamification_off)
            }
            val experienceSubtitle = "$currentLanguageName · $gamificationLabel"

            SettingsSectionHeader(stringResource(R.string.settings_group_core))
            SettingsGroupCard {
                SettingsHubRow(
                    icon = Icons.Rounded.GraphicEq,
                    title = stringResource(R.string.settings_hub_tracking_title),
                    subtitle = trackingSubtitle,
                    iconTint = if (trackingNeedsAttention) TempoWarning else TempoPrimary,
                    iconContainerColor = if (trackingNeedsAttention) {
                        TempoWarning.copy(alpha = 0.12f)
                    } else {
                        TempoPrimary.copy(alpha = 0.10f)
                    },
                    iconBorderColor = if (trackingNeedsAttention) {
                        TempoWarning.copy(alpha = 0.25f)
                    } else {
                        GlassBorderTint
                    },
                    statusDotColor = if (trackingNeedsAttention) TempoWarning else TempoSuccess,
                    onClick = { onOpenPage(SettingsPage.TRACKING) },
                )
                SettingsInsetDivider(startIndent = 68.dp)
                SettingsHubRow(
                    icon = Icons.Rounded.NotificationsNone,
                    title = stringResource(R.string.settings_notifications),
                    subtitle = notificationsSubtitle,
                    onClick = { onOpenPage(SettingsPage.NOTIFICATIONS) },
                )
                SettingsInsetDivider(startIndent = 68.dp)
                SettingsHubRow(
                    icon = Icons.Rounded.Tune,
                    title = stringResource(R.string.settings_hub_experience_title),
                    subtitle = experienceSubtitle,
                    onClick = { onOpenPage(SettingsPage.EXPERIENCE) },
                )
            }

            Spacer(modifier = Modifier.height(22.dp))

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
            val importBadgeColor =
                if (uiState.isLastFmConnected && !uiState.hasLastFmApiKey) TempoWarning else TempoSuccess
            val desktopBadgeText = when {
                isBatteryCritical -> stringResource(R.string.settings_status_critical_battery, batteryLevel)
                isLowBattery -> stringResource(R.string.settings_status_low_battery, batteryLevel)
                else -> null
            }
            val desktopBadgeColor = if (isBatteryCritical) TempoError else TempoWarning

            SettingsSectionHeader(stringResource(R.string.settings_group_connections))
            SettingsGroupCard {
                SettingsHubRow(
                    icon = Icons.Rounded.CloudDownload,
                    title = stringResource(R.string.settings_hub_import_title),
                    subtitle = importSubtitle,
                    badgeText = importBadgeText,
                    badgeColor = importBadgeColor,
                    onClick = { onOpenPage(SettingsPage.IMPORT_HISTORY) },
                )
                SettingsInsetDivider(startIndent = 68.dp)
                SettingsHubRow(
                    icon = Icons.Rounded.Devices,
                    title = stringResource(R.string.desktop_link_settings_title),
                    subtitle = stringResource(R.string.desktop_link_settings_subtitle),
                    badgeText = desktopBadgeText,
                    badgeColor = desktopBadgeColor,
                    onClick = onOpenDesktop,
                )
            }

            Spacer(modifier = Modifier.height(22.dp))

            // Group 3: Data & App
            SettingsSectionHeader(stringResource(R.string.settings_group_data_app))
            SettingsGroupCard {
                SettingsHubRow(
                    icon = Icons.Rounded.Shield,
                    title = stringResource(R.string.settings_hub_data_title),
                    subtitle = stringResource(R.string.settings_hub_data_subtitle),
                    onClick = { onOpenPage(SettingsPage.DATA_PRIVACY) },
                )
                SettingsInsetDivider(startIndent = 68.dp)
                SettingsHubRow(
                    icon = Icons.Rounded.Info,
                    title = stringResource(R.string.settings_hub_about_title),
                    subtitle = stringResource(R.string.settings_hub_about_subtitle),
                    onClick = { onOpenPage(SettingsPage.ABOUT) },
                )
            }

            Spacer(modifier = Modifier.height(24.dp))
            Text(
                text = stringResource(R.string.settings_version_footer, versionName),
                style = MaterialTheme.typography.bodySmall,
                color = TextTertiary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ProfileHeroCard(
    userName: String,
    profileImagePath: String?,
    onCardClick: () -> Unit,
    onAvatarClick: () -> Unit,
) {
    val changePhotoDesc = stringResource(R.string.settings_change_photo)
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = HubCardShape,
        contentPadding = PaddingValues(14.dp),
        variant = GlassCardVariant.HighProminence,
        accentColor = TempoPrimary,
        accentStrength = 0.04f,
        borderColor = GlassBorderTint,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onAvatarClick)
                    .semantics { contentDescription = changePhotoDesc },
                contentAlignment = Alignment.BottomEnd,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                        .background(TempoDarkSurfaceSunken, CircleShape)
                        .border(1.dp, GlassBorderMedium, CircleShape)
                        .padding(3.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                            .background(TempoDarkSurfaceElevated, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (profileImagePath.isNullOrBlank()) {
                            Text(
                                text = userName.firstOrNull()?.uppercase() ?: "U",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                            )
                        } else {
                            CachedAsyncImage(
                                imageUrl = profileImagePath,
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop,
                            )
                        }
                    }
                }
                Surface(
                    shape = CircleShape,
                    color = TempoDarkSurfaceSunken,
                    border = BorderStroke(1.dp, ThemeDivider),
                    modifier = Modifier.size(20.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = null,
                            tint = TextSecondary,
                            modifier = Modifier.size(11.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Row(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 56.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(role = Role.Button, onClick = onCardClick)
                    .semantics(mergeDescendants = true) {}
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = userName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.settings_profile_edit_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }

                Spacer(modifier = Modifier.width(10.dp))

                TactileActionPill(
                    text = stringResource(R.string.settings_edit),
                )
            }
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
    val entries = buildList<SearchResultEntry> {
        val catProfile = stringResource(R.string.settings_profile)
        val catTracking = stringResource(R.string.settings_hub_tracking_title)
        val catNotif = stringResource(R.string.settings_notifications)
        val catExperience = stringResource(R.string.settings_hub_experience_title)
        val catConnections = stringResource(R.string.settings_group_connections)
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
                badgeText = if (notificationListenerEnabled) {
                    stringResource(R.string.settings_status_enabled)
                } else {
                    stringResource(R.string.settings_status_required)
                },
                badgeColor = if (notificationListenerEnabled) TempoSuccess else TempoWarning,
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
                badgeText = if (needsBackgroundProtection) {
                    stringResource(R.string.settings_status_action_needed)
                } else {
                    stringResource(R.string.settings_status_protected)
                },
                badgeColor = if (needsBackgroundProtection) TempoWarning else TempoSuccess,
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
                badgeText = if (uiState.isLastFmConnected) {
                    if (uiState.hasLastFmApiKey) {
                        stringResource(R.string.settings_status_connected)
                    } else {
                        stringResource(R.string.settings_status_key_needed)
                    }
                } else {
                    null
                },
                badgeColor = if (uiState.hasLastFmApiKey) TempoSuccess else TempoWarning,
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
                badgeText = if (uiState.isListenBrainzConnected) {
                    stringResource(R.string.settings_status_connected)
                } else {
                    null
                },
                badgeColor = TempoSuccess,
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
        val desktopBadgeColor = if (isBatteryCritical) TempoError else TempoWarning
        add(
            SearchResultEntry.Action(
                key = "desktop_sync",
                category = catConnections,
                title = stringResource(R.string.desktop_link_settings_title),
                subtitle = stringResource(R.string.desktop_link_settings_subtitle),
                keywords = stringResource(R.string.settings_search_kw_desktop),
                icon = Icons.Rounded.Devices,
                badgeText = desktopBadgeText,
                badgeColor = desktopBadgeColor,
                onClick = onOpenDesktop,
            ),
        )

        add(
            SearchResultEntry.Action(
                key = "backup_restore",
                category = catData,
                title = stringResource(R.string.settings_backup_restore),
                subtitle = stringResource(R.string.settings_backup_restore_desc),
                keywords = stringResource(R.string.settings_search_kw_backup),
                icon = Icons.Rounded.Backup,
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
                textColor = TempoError,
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
    val grouped = remember(normalized, entries) {
        entries.filter { entry ->
            entry.title.contains(normalized, ignoreCase = true) ||
                (entry.subtitle?.contains(normalized, ignoreCase = true) == true) ||
                entry.category.contains(normalized, ignoreCase = true) ||
                entry.keywords.contains(normalized, ignoreCase = true)
        }.groupBy { it.category }
    }

    if (grouped.isEmpty()) {
        NeoSearchEmptyState(
            title = stringResource(R.string.settings_search_empty_title),
            subtitle = stringResource(R.string.settings_search_empty_desc),
            actionLabel = stringResource(R.string.settings_search_clear),
            onAction = onClearSearch,
        )
    } else {
        grouped.entries.forEachIndexed { groupIndex, (category, items) ->
            if (groupIndex > 0) {
                Spacer(modifier = Modifier.height(20.dp))
            }
            SettingsSectionHeader(category)
            SettingsGroupCard {
                Column(modifier = Modifier.fillMaxWidth()) {
                    items.forEachIndexed { itemIndex, entry ->
                        if (itemIndex > 0) {
                            SettingsInsetDivider(hasLeadingIcon = true)
                        }
                        when (entry) {
                            is SearchResultEntry.Toggle -> {
                                SettingsSwitch(
                                    title = entry.title,
                                    subtitle = entry.subtitle,
                                    checked = entry.checked,
                                    onCheckedChange = entry.onCheckedChange,
                                    icon = entry.icon,
                                )
                            }

                            is SearchResultEntry.Action -> {
                                SettingsOption(
                                    title = entry.title,
                                    subtitle = entry.subtitle,
                                    onClick = entry.onClick,
                                    textColor = entry.textColor,
                                    showArrow = entry.showArrow && entry.onClick != null,
                                    icon = entry.icon,
                                    iconTint = if (entry.textColor != TextPrimary) entry.textColor else TextSecondary,
                                    badgeText = entry.badgeText,
                                    badgeColor = entry.badgeColor,
                                )
                            }
                        }
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}
