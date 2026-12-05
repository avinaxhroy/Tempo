package me.avinas.tempo.ui.settings

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.avinas.tempo.R
import me.avinas.tempo.data.importexport.ImportConflictStrategy
import me.avinas.tempo.data.importexport.ImportExportResult
import me.avinas.tempo.data.local.entities.AlbumArtSource
import me.avinas.tempo.data.preferences.TrackingRulesPreferences
import me.avinas.tempo.service.TrackingServiceHeartbeat
import me.avinas.tempo.ui.components.DeepOceanBackground
import me.avinas.tempo.ui.components.TempoSnackbar
import me.avinas.tempo.ui.theme.GlassBorderSoft
import me.avinas.tempo.ui.theme.TempoDarkBackground
import me.avinas.tempo.ui.theme.TextPrimary
import me.avinas.tempo.ui.theme.rememberReducedMotion
import me.avinas.tempo.utils.BatteryUtils
import me.avinas.tempo.utils.OemBackgroundHelper
import me.avinas.tempo.utils.PermissionUtils
import me.avinas.tempo.utils.ReviewUtils

internal enum class SettingsPage {
    HUB,
    TRACKING,
    NOTIFICATIONS,
    EXPERIENCE,
    IMPORT_HISTORY,
    DATA_PRIVACY,
    ABOUT,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onNavigateBack: () -> Unit,
    onNavigateToOnboarding: (() -> Unit)? = null,
    onNavigateToBackup: (() -> Unit)? = null,
    onNavigateToSupportedApps: (() -> Unit)? = null,
    onNavigateToBackgroundProtection: (() -> Unit)? = null,
    onNavigateToLastFmImport: (() -> Unit)? = null,
    onNavigateToListenBrainzImport: (() -> Unit)? = null,
    onNavigateToSpotifyJsonImport: (() -> Unit)? = null,
    onNavigateToDeezerImport: (() -> Unit)? = null,
    onNavigateToAppleMusicImport: (() -> Unit)? = null,
    onNavigateToYouTubeMusicImport: (() -> Unit)? = null,
    onNavigateToMusicoletImport: (() -> Unit)? = null,
    onNavigateToExtensionImport: (() -> Unit)? = null,
    onNavigateToDesktop: () -> Unit = {},
    onNavigateToEnrichmentReport: (() -> Unit)? = null,
    onNavigateToYourData: (() -> Unit)? = null,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()
    val reducedMotion = rememberReducedMotion()
    val versionName = remember {
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "Unknown"
        } catch (_: Exception) {
            "Unknown"
        }
    }

    var pageStack by rememberSaveable(
        stateSaver = listSaver(
            save = { stack -> stack.map(SettingsPage::name) },
            restore = { saved ->
                saved.mapNotNull { name -> runCatching { SettingsPage.valueOf(name) }.getOrNull() }
                    .ifEmpty { listOf(SettingsPage.HUB) }
            },
        ),
    ) { mutableStateOf(listOf(SettingsPage.HUB)) }
    val currentPage = pageStack.last()
    fun pushPage(page: SettingsPage) {
        if (pageStack.lastOrNull() != page) {
            pageStack = pageStack + page
        }
    }
    fun popPage() {
        if (pageStack.size > 1) {
            pageStack = pageStack.dropLast(1)
        }
    }

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var isContentScrolled by remember { mutableStateOf(false) }

    var showProfileDialog by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var showCoverSourceDialog by remember { mutableStateOf(false) }
    var showClearDataDialog by remember { mutableStateOf(false) }
    var showResetAnalyticsDialog by remember { mutableStateOf(false) }
    var showMinPlayDialog by remember { mutableStateOf(false) }
    var showDefaultMaxDialog by remember { mutableStateOf(false) }
    var showContentOverridesDialog by remember { mutableStateOf(false) }

    val trackingRules = remember(context) { TrackingRulesPreferences(context.applicationContext) }
    var rulesRevision by remember { mutableIntStateOf(0) }
    val minimumPlayDurationMs = remember(rulesRevision) { trackingRules.minimumPlayDurationMs }
    val defaultMaxMusicDurationMs = remember(rulesRevision) { trackingRules.defaultMaxMusicDurationMs }
    val trackUnrecognizedApps = remember(rulesRevision) { trackingRules.trackUnrecognizedApps }
    val contentOverrides by viewModel.contentOverrides.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val importExportProgress by viewModel.importExportProgress.collectAsStateWithLifecycle()
    val importExportResult by viewModel.importExportResult.collectAsStateWithLifecycle()
    val conflictDialogUri by viewModel.showConflictDialog.collectAsStateWithLifecycle()
    val profileImageEvent by viewModel.profileImageEvent.collectAsStateWithLifecycle()
    val coverSourceUpdateEvent by viewModel.coverSourceUpdateEvent.collectAsStateWithLifecycle()
    val isClearingData by viewModel.isClearingData.collectAsStateWithLifecycle()
    val analyticsIdResetMessage = stringResource(R.string.settings_analytics_reset_id_done)
    val ruleRemovedLabel = stringResource(R.string.tracking_rule_removed)
    val undoLabel = stringResource(R.string.tracking_undo)

    val isXiaomiDevice = remember { OemBackgroundHelper.isXiaomiDevice() }
    var autostartState by remember { mutableStateOf(OemBackgroundHelper.getAutostartState(context)) }
    var notificationListenerEnabled by remember {
        mutableStateOf(PermissionUtils.isNotificationListenerEnabled(context))
    }
    var batteryOptimizationExempt by remember {
        mutableStateOf(OemBackgroundHelper.isBatteryOptimizationExempt(context))
    }
    var backgroundRestricted by remember {
        mutableStateOf(OemBackgroundHelper.isBackgroundRestricted(context))
    }
    var listenerConnected by remember {
        mutableStateOf(
            TrackingServiceHeartbeat.isListenerConnectedInProcess ||
                TrackingServiceHeartbeat.snapshot(context).listenerConnected
        )
    }
    val needsBackgroundProtection =
        !batteryOptimizationExempt ||
            backgroundRestricted ||
            (isXiaomiDevice && autostartState == OemBackgroundHelper.AutostartState.DISABLED) ||
            (notificationListenerEnabled && !listenerConnected)

    val automaticCoverLabel = stringResource(R.string.settings_cover_source_automatic)
    val coverSourceOptions: List<Pair<AlbumArtSource?, String>> = remember(automaticCoverLabel) {
        listOf(
            null to automaticCoverLabel,
            AlbumArtSource.MUSICBRAINZ to "MusicBrainz",
            AlbumArtSource.ITUNES to "Apple Music / iTunes",
            AlbumArtSource.DEEZER to "Deezer",
        )
    }
    val selectedCoverSourceName =
        coverSourceOptions.firstOrNull { it.first == uiState.preferredCoverSource }?.second
            ?: automaticCoverLabel

    val currentLocale = remember { AppCompatDelegate.getApplicationLocales().get(0)?.language ?: "en" }
    val langEnglish = stringResource(R.string.settings_language_english)
    val langFrench = stringResource(R.string.settings_language_french)
    val langGerman = stringResource(R.string.settings_language_german)
    val langHungarian = stringResource(R.string.settings_language_hungarian)
    val langPortuguese = stringResource(R.string.settings_language_portuguese)
    val langRussian = stringResource(R.string.settings_language_russian)
    val languages = remember(langEnglish, langFrench, langGerman, langHungarian, langPortuguese, langRussian) {
        listOf(
            "en" to langEnglish,
            "fr" to langFrench,
            "de" to langGerman,
            "hu" to langHungarian,
            "pt" to langPortuguese,
            "ru" to langRussian,
        )
    }
    val currentLanguageName =
        languages.firstOrNull { it.first == currentLocale }?.second
            ?: langEnglish

    var batteryLevel by remember { mutableIntStateOf(BatteryUtils.getBatteryLevel(context)) }
    val isBatteryCritical = batteryLevel <= BatteryUtils.CRITICAL_BATTERY_LEVEL
    val isLowBattery = batteryLevel <= BatteryUtils.LOW_BATTERY_LEVEL

    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(2 * 60 * 1000L)
                batteryLevel = BatteryUtils.getBatteryLevel(context)
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                autostartState = OemBackgroundHelper.getAutostartState(context)
                notificationListenerEnabled = PermissionUtils.isNotificationListenerEnabled(context)
                batteryOptimizationExempt = OemBackgroundHelper.isBatteryOptimizationExempt(context)
                backgroundRestricted = OemBackgroundHelper.isBackgroundRestricted(context)
                listenerConnected =
                    TrackingServiceHeartbeat.isListenerConnectedInProcess ||
                    TrackingServiceHeartbeat.snapshot(context).listenerConnected
                batteryLevel = BatteryUtils.getBatteryLevel(context, forceRefresh = true)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val profileImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { uri: Uri? ->
        uri?.let(viewModel::updateProfileImage)
    }

    LaunchedEffect(importExportResult) {
        importExportResult?.let { result ->
            when (result) {
                is ImportExportResult.Success -> {
                    snackbarHostState.showSnackbar(
                        context.getString(R.string.settings_import_success, result.totalRecords, result.imagesCount),
                    )
                }

                is ImportExportResult.Error -> {
                    snackbarHostState.showSnackbar(result.message)
                }
            }
            viewModel.clearImportExportResult()
        }
    }

    LaunchedEffect(profileImageEvent) {
        profileImageEvent?.let { event ->
            val messageRes = when (event) {
                ProfileImageEvent.UPDATED -> R.string.settings_profile_photo_updated
                ProfileImageEvent.REMOVED -> R.string.settings_profile_photo_removed
                ProfileImageEvent.UPDATE_FAILED -> R.string.settings_profile_photo_update_failed
                ProfileImageEvent.REMOVE_FAILED -> R.string.settings_profile_photo_remove_failed
            }
            snackbarHostState.showSnackbar(context.getString(messageRes))
            viewModel.clearProfileImageEvent()
        }
    }

    LaunchedEffect(coverSourceUpdateEvent) {
        coverSourceUpdateEvent?.let { event ->
            val message = if (event.queuedCount > 0) {
                context.getString(R.string.settings_cover_source_refreshing, event.queuedCount)
            } else {
                context.getString(R.string.settings_cover_source_updated)
            }
            snackbarHostState.showSnackbar(message)
            viewModel.clearCoverSourceUpdateEvent()
        }
    }

    LaunchedEffect(uiState.analyticsIdResetAt) {
        if (uiState.analyticsIdResetAt != null) {
            snackbarHostState.showSnackbar(analyticsIdResetMessage)
            viewModel.clearAnalyticsIdReset()
        }
    }

    BackHandler(enabled = pageStack.size > 1 || searchQuery.isNotEmpty()) {
        if (pageStack.size > 1) {
            popPage()
        } else {
            searchQuery = ""
        }
    }

    val topBarTitle = when (currentPage) {
        SettingsPage.HUB -> stringResource(R.string.settings_title)
        SettingsPage.TRACKING -> stringResource(R.string.settings_hub_tracking_title)
        SettingsPage.NOTIFICATIONS -> stringResource(R.string.settings_notifications)
        SettingsPage.EXPERIENCE -> stringResource(R.string.settings_hub_experience_title)
        SettingsPage.IMPORT_HISTORY -> stringResource(R.string.settings_import_history)
        SettingsPage.DATA_PRIVACY -> stringResource(R.string.settings_hub_data_title)
        SettingsPage.ABOUT -> stringResource(R.string.settings_hub_about_title)
    }

    val topBarContainerColor by animateColorAsState(
        targetValue = if (isContentScrolled) TempoDarkBackground.copy(alpha = 0.94f) else Color.Transparent,
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 180),
        label = "SettingsTopBarColor",
    )

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Text(
                            text = topBarTitle,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary,
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = {
                                if (pageStack.size > 1) {
                                    popPage()
                                } else {
                                    onNavigateBack()
                                }
                            },
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.settings_back),
                                tint = TextPrimary,
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = topBarContainerColor,
                        titleContentColor = TextPrimary,
                        navigationIconContentColor = TextPrimary,
                    ),
                )
                HorizontalDivider(
                    color = if (isContentScrolled) GlassBorderSoft else Color.Transparent,
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) { TempoSnackbar(it) } },
    ) { padding ->
        DeepOceanBackground {
            AnimatedContent(
                targetState = pageStack,
                transitionSpec = {
                    val forward = targetState.size >= initialState.size
                    val openMs = if (reducedMotion) 0 else 260
                    val closeMs = if (reducedMotion) 0 else 220
                    val slideInOffset = { width: Int ->
                        val drift = (width * 0.08f).toInt()
                        if (forward) drift else -drift
                    }
                    val slideOutOffset = { width: Int ->
                        val recede = (width * 0.04f).toInt()
                        if (forward) -recede else recede
                    }
                    (slideInHorizontally(animationSpec = tween(openMs, easing = FastOutSlowInEasing), initialOffsetX = slideInOffset) +
                        fadeIn(animationSpec = tween(openMs, easing = FastOutSlowInEasing)))
                        .togetherWith(
                            slideOutHorizontally(animationSpec = tween(closeMs, easing = FastOutSlowInEasing), targetOffsetX = slideOutOffset) +
                                fadeOut(animationSpec = tween(closeMs)),
                        )
                },
                label = "SettingsPageTransition",
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            ) { stack ->
                val page = stack.last()
                val scrollState = rememberScrollState()
                val canScrollBackward by remember(scrollState) {
                    derivedStateOf { scrollState.canScrollBackward }
                }
                LaunchedEffect(page, currentPage, canScrollBackward) {
                    if (page == currentPage) {
                        isContentScrolled = canScrollBackward
                    }
                }
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 640.dp)
                            .fillMaxWidth()
                            .verticalScroll(scrollState)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        when (page) {
                            SettingsPage.HUB -> {
                                SettingsHubContent(
                                    uiState = uiState,
                                    searchQuery = searchQuery,
                                    onSearchQueryChange = { searchQuery = it },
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
                                    overrideCount = contentOverrides.size,
                                    trackUnrecognizedApps = trackUnrecognizedApps,
                                    onOpenPage = { pushPage(it) },
                                    onOpenProfileDialog = { showProfileDialog = true },
                                    onPickProfilePhoto = { profileImageLauncher.launch("image/*") },
                                    onOpenNotificationListenerSettings = {
                                        openNotificationAccess(context) { msg ->
                                            coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                                        }
                                    },
                                    onOpenSupportedApps = { onNavigateToSupportedApps?.invoke() },
                                    onOpenBackgroundProtection = { onNavigateToBackgroundProtection?.invoke() },
                                    onMinimumPlayClick = { showMinPlayDialog = true },
                                    onDefaultMaxClick = { showDefaultMaxDialog = true },
                                    onOverridesClick = { showContentOverridesDialog = true },
                                    onTrackUnrecognizedChange = { enabled ->
                                        trackingRules.trackUnrecognizedApps = enabled
                                        rulesRevision++
                                    },
                                    onOpenLanguageDialog = { showLanguageDialog = true },
                                    onOpenCoverSourceDialog = { showCoverSourceDialog = true },
                                    onOpenDesktop = onNavigateToDesktop,
                                    onOpenLastFmImport = { onNavigateToLastFmImport?.invoke() },
                                    onOpenListenBrainzImport = { onNavigateToListenBrainzImport?.invoke() },
                                    onOpenSpotifyJsonImport = { onNavigateToSpotifyJsonImport?.invoke() },
                                    onOpenDeezerImport = { onNavigateToDeezerImport?.invoke() },
                                    onOpenAppleMusicImport = { onNavigateToAppleMusicImport?.invoke() },
                                    onOpenYouTubeMusicImport = { onNavigateToYouTubeMusicImport?.invoke() },
                                    onOpenMusicoletImport = { onNavigateToMusicoletImport?.invoke() },
                                    onOpenExtensionImport = { onNavigateToExtensionImport?.invoke() },
                                    onOpenBackup = { onNavigateToBackup?.invoke() },
                                    onOpenEnrichmentReport = { onNavigateToEnrichmentReport?.invoke() },
                                    onOpenYourData = { onNavigateToYourData?.invoke() },
                                    onOpenClearDataDialog = { showClearDataDialog = true },
                                    onOpenUrl = { url ->
                                        openExternalUrl(context, url) { msg ->
                                            coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                                        }
                                    },
                                    onRateApp = { ReviewUtils.openPlayStoreListing(context) },
                                    onToggleDailySummary = viewModel::toggleDailySummary,
                                    onToggleWeeklyRecap = viewModel::toggleWeeklyRecap,
                                    onToggleDailyChallenges = viewModel::toggleDailyChallenges,
                                    onToggleAchievements = viewModel::toggleAchievements,
                                    onTogglePauseLowBattery = viewModel::togglePauseTrackingOnLowBattery,
                                    onToggleFilterPodcasts = viewModel::toggleFilterPodcasts,
                                    onToggleFilterAudiobooks = viewModel::toggleFilterAudiobooks,
                                    onToggleExtendedAudio = viewModel::toggleExtendedAudioAnalysis,
                                    onToggleGamification = viewModel::toggleGamificationEnabled,
                                    onToggleHideStreaks = viewModel::toggleHideStreaks,
                                    onToggleSmartMerge = viewModel::toggleMergeAlternateVersions,
                                    onToggleAnalytics = viewModel::setAnalyticsEnabled,
                                    onRequestResetAnalyticsId = { showResetAnalyticsDialog = true },
                                )
                            }

                            SettingsPage.TRACKING -> {
                                TrackingSettingsPage(
                                    uiState = uiState,
                                    notificationListenerEnabled = notificationListenerEnabled,
                                    isXiaomiDevice = isXiaomiDevice,
                                    autostartState = autostartState,
                                    needsBackgroundProtection = needsBackgroundProtection,
                                    batteryLevel = batteryLevel,
                                    minimumPlayDurationMs = minimumPlayDurationMs,
                                    defaultMaxMusicDurationMs = defaultMaxMusicDurationMs,
                                    overrideCount = contentOverrides.size,
                                    trackUnrecognizedApps = trackUnrecognizedApps,
                                    onOpenNotificationListenerSettings = {
                                        openNotificationAccess(context) { msg ->
                                            coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                                        }
                                    },
                                    onOpenSupportedApps = { onNavigateToSupportedApps?.invoke() },
                                    onOpenBackgroundProtection = { onNavigateToBackgroundProtection?.invoke() },
                                    onMinimumPlayClick = { showMinPlayDialog = true },
                                    onDefaultMaxClick = { showDefaultMaxDialog = true },
                                    onOverridesClick = { showContentOverridesDialog = true },
                                    onTrackUnrecognizedChange = { enabled ->
                                        trackingRules.trackUnrecognizedApps = enabled
                                        rulesRevision++
                                    },
                                    onTogglePauseLowBattery = viewModel::togglePauseTrackingOnLowBattery,
                                    onToggleFilterPodcasts = viewModel::toggleFilterPodcasts,
                                    onToggleFilterAudiobooks = viewModel::toggleFilterAudiobooks,
                                )
                            }

                            SettingsPage.NOTIFICATIONS -> {
                                NotificationsSettingsPage(
                                    uiState = uiState,
                                    onToggleDailySummary = viewModel::toggleDailySummary,
                                    onToggleWeeklyRecap = viewModel::toggleWeeklyRecap,
                                    onToggleDailyChallenges = viewModel::toggleDailyChallenges,
                                    onToggleAchievements = viewModel::toggleAchievements,
                                    onOpenExperience = { pushPage(SettingsPage.EXPERIENCE) },
                                )
                            }

                            SettingsPage.EXPERIENCE -> {
                                ExperienceSettingsPage(
                                    uiState = uiState,
                                    currentLanguageName = currentLanguageName,
                                    onOpenLanguageDialog = { showLanguageDialog = true },
                                    onToggleExtendedAudio = viewModel::toggleExtendedAudioAnalysis,
                                    onToggleGamification = viewModel::toggleGamificationEnabled,
                                    onToggleHideStreaks = viewModel::toggleHideStreaks,
                                )
                            }

                            SettingsPage.IMPORT_HISTORY -> {
                                ImportHistorySettingsPage(
                                    uiState = uiState,
                                    onOpenLastFmImport = { onNavigateToLastFmImport?.invoke() },
                                    onOpenListenBrainzImport = { onNavigateToListenBrainzImport?.invoke() },
                                    onOpenSpotifyJsonImport = { onNavigateToSpotifyJsonImport?.invoke() },
                                    onOpenAppleMusicImport = { onNavigateToAppleMusicImport?.invoke() },
                                    onOpenYouTubeMusicImport = { onNavigateToYouTubeMusicImport?.invoke() },
                                    onOpenDeezerImport = { onNavigateToDeezerImport?.invoke() },
                                    onOpenMusicoletImport = { onNavigateToMusicoletImport?.invoke() },
                                    onOpenExtensionImport = { onNavigateToExtensionImport?.invoke() },
                                )
                            }

                            SettingsPage.DATA_PRIVACY -> {
                                DataPrivacySettingsPage(
                                    uiState = uiState,
                                    selectedCoverSourceName = selectedCoverSourceName,
                                    onOpenBackup = { onNavigateToBackup?.invoke() },
                                    onToggleSmartMerge = viewModel::toggleMergeAlternateVersions,
                                    onOpenCoverSourceDialog = { showCoverSourceDialog = true },
                                    onOpenEnrichmentReport = { onNavigateToEnrichmentReport?.invoke() },
                                    onOpenYourData = { onNavigateToYourData?.invoke() },
                                    onToggleAnalytics = viewModel::setAnalyticsEnabled,
                                    onRequestResetAnalyticsId = { showResetAnalyticsDialog = true },
                                    onOpenClearDataDialog = { showClearDataDialog = true },
                                )
                            }

                            SettingsPage.ABOUT -> {
                                AboutCommunitySettingsPage(
                                    versionName = versionName,
                                    onOpenUrl = { url ->
                                        openExternalUrl(context, url) { msg ->
                                            coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                                        }
                                    },
                                    onRateApp = { ReviewUtils.openPlayStoreListing(context) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showProfileDialog) {
        ProfileEditDialog(
            initialName = uiState.userName,
            profileImagePath = uiState.profileImagePath,
            onDismiss = { showProfileDialog = false },
            onSaveName = { newName ->
                viewModel.updateUserName(newName)
                showProfileDialog = false
            },
            onChangePhoto = { profileImageLauncher.launch("image/*") },
            onRemovePhoto = viewModel::removeProfileImage,
        )
    }

    if (showLanguageDialog) {
        LanguageSelectorDialog(
            languages = languages,
            currentLocale = currentLocale,
            onSelectLanguage = { langTag ->
                val localeList = LocaleListCompat.forLanguageTags(langTag)
                AppCompatDelegate.setApplicationLocales(localeList)
                showLanguageDialog = false
                (context as? Activity)?.recreate()
            },
            onDismiss = { showLanguageDialog = false },
        )
    }

    if (showCoverSourceDialog) {
        CoverSourceSelectorDialog(
            options = coverSourceOptions,
            selectedSource = uiState.preferredCoverSource,
            onSelectSource = { source ->
                viewModel.setPreferredCoverSource(source)
                showCoverSourceDialog = false
            },
            onDismiss = { showCoverSourceDialog = false },
        )
    }

    importExportProgress?.let { progress ->
        ImportProgressDialog(
            progress = progress,
            onCancel = viewModel::cancelActiveImportExport,
        )
    }

    conflictDialogUri?.let { uri ->
        ImportConflictDialog(
            onReplace = { viewModel.importData(uri, ImportConflictStrategy.REPLACE) },
            onSkip = { viewModel.importData(uri, ImportConflictStrategy.SKIP) },
            onCancel = viewModel::cancelImport,
        )
    }

    if (showResetAnalyticsDialog) {
        ResetAnalyticsIdConfirmDialog(
            onConfirm = {
                showResetAnalyticsDialog = false
                viewModel.resetAnalyticsId()
            },
            onDismiss = { showResetAnalyticsDialog = false },
        )
    }

    if (showClearDataDialog) {
        ClearDataConfirmDialog(
            isClearing = isClearingData,
            onBackupFirst = onNavigateToBackup?.let { navigateToBackup ->
                {
                    showClearDataDialog = false
                    navigateToBackup()
                }
            },
            onConfirm = {
                viewModel.clearAllData {
                    showClearDataDialog = false
                    onNavigateToOnboarding?.invoke()
                }
            },
            onDismiss = { showClearDataDialog = false },
        )
    }

    if (showMinPlayDialog) {
        MinimumPlayDurationDialog(
            initialMs = minimumPlayDurationMs,
            onDismiss = { showMinPlayDialog = false },
            onSave = { value ->
                trackingRules.minimumPlayDurationMs = value
                rulesRevision++
                showMinPlayDialog = false
            },
        )
    }

    if (showDefaultMaxDialog) {
        DefaultMaxDurationDialog(
            initialMs = defaultMaxMusicDurationMs,
            onDismiss = { showDefaultMaxDialog = false },
            onSave = { value ->
                trackingRules.defaultMaxMusicDurationMs = value
                rulesRevision++
                showDefaultMaxDialog = false
            },
        )
    }

    if (showContentOverridesDialog) {
        ContentOverridesDialog(
            rules = contentOverrides,
            onAdd = viewModel::addContentOverride,
            onDelete = { mark ->
                viewModel.removeContentOverride(mark)
                coroutineScope.launch {
                    val result = snackbarHostState.showSnackbar(
                        message = ruleRemovedLabel,
                        actionLabel = undoLabel,
                        duration = SnackbarDuration.Short,
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        viewModel.restoreContentOverride(mark)
                    }
                }
            },
            onDismiss = { showContentOverridesDialog = false },
        )
    }
}

private fun openNotificationAccess(
    context: Context,
    onError: (String) -> Unit,
) {
    try {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        onError(context.getString(R.string.settings_notification_settings_error))
    }
}

private fun openExternalUrl(
    context: Context,
    url: String,
    onError: (String) -> Unit,
) {
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        onError(context.getString(R.string.settings_no_browser))
    }
}
