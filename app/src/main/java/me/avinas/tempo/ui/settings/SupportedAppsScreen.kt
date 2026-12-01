package me.avinas.tempo.ui.settings

import android.graphics.drawable.Drawable
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.rememberAsyncImagePainter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import me.avinas.tempo.R
import me.avinas.tempo.data.InstalledApp
import me.avinas.tempo.data.local.entities.AppPreference
import me.avinas.tempo.data.preferences.TrackingRulesPreferences
import me.avinas.tempo.ui.components.DeepOceanBackground
import me.avinas.tempo.ui.components.GlassCard
import me.avinas.tempo.ui.components.GlassCardVariant
import me.avinas.tempo.ui.components.NeoSearchEmptyState
import me.avinas.tempo.ui.components.SettingsGroupCard
import me.avinas.tempo.ui.components.SettingsSearchBar
import me.avinas.tempo.ui.components.SettingsSectionHeader
import me.avinas.tempo.ui.components.SettingsStatusPill
import me.avinas.tempo.ui.components.TactileActionButton
import me.avinas.tempo.ui.components.TempoTactileSwitch
import me.avinas.tempo.ui.theme.GlassBorderSoft
import me.avinas.tempo.ui.theme.GlassFrostSoft
import me.avinas.tempo.ui.theme.TempoDarkSurfaceElevated
import me.avinas.tempo.ui.theme.TempoPrimary
import me.avinas.tempo.ui.theme.TempoSuccess
import me.avinas.tempo.ui.theme.TempoWarning
import me.avinas.tempo.ui.theme.TextPrimary
import me.avinas.tempo.ui.theme.TextQuaternary
import me.avinas.tempo.ui.theme.TextSecondary
import me.avinas.tempo.ui.theme.TextTertiary

/**
 * Semaphore that limits the number of concurrent PackageManager icon loads.
 * PackageManager.getApplicationIcon() internally acquires locks on AssetManager/ResourcesImpl.
 * Without this limit, loading many icons in parallel causes severe lock contention which
 * can starve the main thread and trigger an ANR (Input dispatching timed out).
 */
private val iconLoadingSemaphore = Semaphore(permits = 4)

private val FilterChipShape = RoundedCornerShape(10.dp)
private val DurationChipShape = RoundedCornerShape(8.dp)
private val DetectedAccentBarShape = RoundedCornerShape(999.dp)

private enum class AppFilterTab {
    ALL,
    ACTIVE,
    BLOCKED,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SupportedAppsScreen(
    onNavigateBack: () -> Unit,
    viewModel: AppPreferenceViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val trackingRules = remember(context) { TrackingRulesPreferences(context.applicationContext) }

    var showAddAppDialog by remember { mutableStateOf(false) }
    var durationApp by remember { mutableStateOf<AppPreference?>(null) }
    var rulesRevision by remember { mutableIntStateOf(0) }
    var selectedFilter by rememberSaveable { mutableStateOf(AppFilterTab.ALL) }

    val listState = rememberLazyListState()
    val isScrolled by remember { derivedStateOf { listState.canScrollBackward } }
    val isSearching = uiState.searchQuery.isNotBlank()

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.settings_manage_apps),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onNavigateBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.settings_back),
                                tint = TextPrimary,
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = { showAddAppDialog = true }) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = stringResource(R.string.supported_apps_add_title),
                                tint = TextPrimary,
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        titleContentColor = TextPrimary,
                        navigationIconContentColor = TextPrimary,
                    ),
                )
                HorizontalDivider(
                    color = if (isScrolled) GlassBorderSoft else Color.Transparent,
                )
            }
        },
    ) { padding ->
        DeepOceanBackground {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    SettingsSearchBar(
                        query = uiState.searchQuery,
                        onQueryChange = viewModel::setSearchQuery,
                        placeholder = stringResource(R.string.supported_apps_search_placeholder),
                    )

                    if (!isSearching) {
                        Spacer(modifier = Modifier.height(10.dp))
                        val activeCount = uiState.preinstalledApps.count { it.isEnabled } +
                            uiState.userAddedApps.count { it.isEnabled }
                        val blockedCount = uiState.blockedApps.size
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            AppFilterChip(
                                label = stringResource(R.string.supported_apps_filter_all),
                                selected = selectedFilter == AppFilterTab.ALL,
                                onClick = { selectedFilter = AppFilterTab.ALL },
                            )
                            AppFilterChip(
                                label = "${stringResource(R.string.supported_apps_filter_active)} ($activeCount)",
                                selected = selectedFilter == AppFilterTab.ACTIVE,
                                onClick = { selectedFilter = AppFilterTab.ACTIVE },
                            )
                            AppFilterChip(
                                label = "${stringResource(R.string.supported_apps_filter_blocked)} ($blockedCount)",
                                selected = selectedFilter == AppFilterTab.BLOCKED,
                                onClick = { selectedFilter = AppFilterTab.BLOCKED },
                            )
                        }
                    }
                }

                if (uiState.isLoading) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = TempoPrimary)
                    }
                } else {
                    val displayedPreinstalled = remember(uiState.preinstalledApps, selectedFilter, isSearching) {
                        when {
                            isSearching || selectedFilter == AppFilterTab.ALL -> uiState.preinstalledApps
                            selectedFilter == AppFilterTab.ACTIVE -> uiState.preinstalledApps.filter { it.isEnabled }
                            else -> emptyList()
                        }
                    }
                    val displayedUserApps = remember(uiState.userAddedApps, selectedFilter, isSearching) {
                        when {
                            isSearching || selectedFilter == AppFilterTab.ALL -> uiState.userAddedApps
                            selectedFilter == AppFilterTab.ACTIVE -> uiState.userAddedApps.filter { it.isEnabled }
                            else -> emptyList()
                        }
                    }
                    val showDetected = uiState.detectedApps.isNotEmpty() &&
                        (isSearching || selectedFilter == AppFilterTab.ALL)
                    val showBlocked = uiState.blockedApps.isNotEmpty() &&
                        (isSearching || selectedFilter == AppFilterTab.ALL || selectedFilter == AppFilterTab.BLOCKED)
                    val showSearchResults = isSearching && uiState.searchResults.isNotEmpty()
                    val showNeverTracked = uiState.neverTrackedApps.isNotEmpty() &&
                        (isSearching || selectedFilter == AppFilterTab.ALL)

                    val nothingVisible = !showDetected &&
                        displayedPreinstalled.isEmpty() &&
                        displayedUserApps.isEmpty() &&
                        !showSearchResults &&
                        !showBlocked &&
                        !showNeverTracked

                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        if (showDetected) {
                            item(key = "section_detected_apps") {
                                Column {
                                    SettingsSectionHeader(stringResource(R.string.supported_apps_detected_header))
                                    Text(
                                        text = stringResource(R.string.supported_apps_detected_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextTertiary,
                                        modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 10.dp),
                                    )
                                    GlassCard(
                                        contentPadding = PaddingValues(0.dp),
                                        variant = GlassCardVariant.Obsidian,
                                    ) {
                                        Column(modifier = Modifier.animateContentSize()) {
                                            uiState.detectedApps.forEachIndexed { index, app ->
                                                DetectedAppItem(
                                                    app = app,
                                                    onAllow = { viewModel.allowDetectedApp(app.packageName) },
                                                    onBlock = { viewModel.blockApp(app.packageName) },
                                                    showDivider = index < uiState.detectedApps.size - 1,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (displayedPreinstalled.isNotEmpty()) {
                            item(key = "section_music_apps") {
                                Column {
                                    SettingsSectionHeader(stringResource(R.string.supported_apps_music_header))
                                    SettingsGroupCard {
                                        Column(modifier = Modifier.animateContentSize()) {
                                            displayedPreinstalled.forEachIndexed { index, app ->
                                                AppPreferenceItem(
                                                    app = app,
                                                    onToggle = { enabled ->
                                                        viewModel.toggleAppEnabled(app.packageName, enabled)
                                                    },
                                                    onBlock = { viewModel.blockApp(app.packageName) },
                                                    onDurationClick = { durationApp = app },
                                                    durationSummary = appDurationSummary(trackingRules, app.packageName, rulesRevision),
                                                    showDivider = index < displayedPreinstalled.size - 1,
                                                    isInstalled = app.packageName in uiState.installedPackageNames,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (displayedUserApps.isNotEmpty()) {
                            item(key = "section_user_apps") {
                                Column {
                                    SettingsSectionHeader(stringResource(R.string.supported_apps_your_header))
                                    SettingsGroupCard {
                                        Column(modifier = Modifier.animateContentSize()) {
                                            displayedUserApps.forEachIndexed { index, app ->
                                                AppPreferenceItem(
                                                    app = app,
                                                    onToggle = { enabled ->
                                                        viewModel.toggleAppEnabled(app.packageName, enabled)
                                                    },
                                                    onRemove = { viewModel.removeApp(app.packageName) },
                                                    onDurationClick = { durationApp = app },
                                                    durationSummary = appDurationSummary(trackingRules, app.packageName, rulesRevision),
                                                    showDivider = index < displayedUserApps.size - 1,
                                                    isUserAdded = true,
                                                    isInstalled = app.packageName in uiState.installedPackageNames,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (showSearchResults) {
                            item(key = "section_search_results") {
                                Column {
                                    SettingsSectionHeader(stringResource(R.string.supported_apps_other_header))
                                    Text(
                                        text = stringResource(R.string.supported_apps_other_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextTertiary,
                                        modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 10.dp),
                                    )
                                    SettingsGroupCard {
                                        Column(modifier = Modifier.animateContentSize()) {
                                            uiState.searchResults.forEachIndexed { index, app ->
                                                AllowableAppItem(
                                                    app = app,
                                                    onAllow = { viewModel.allowApp(app.packageName) },
                                                    onBlock = { viewModel.blockApp(app.packageName) },
                                                    showDivider = index < uiState.searchResults.size - 1,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (showBlocked) {
                            item(key = "section_blocked_apps") {
                                Column {
                                    SettingsSectionHeader(stringResource(R.string.supported_apps_blocked_header))
                                    SettingsGroupCard {
                                        Column(modifier = Modifier.animateContentSize()) {
                                            uiState.blockedApps.forEachIndexed { index, app ->
                                                BlockedAppItem(
                                                    app = app,
                                                    onUnblock = { viewModel.unblockApp(app.packageName) },
                                                    showDivider = index < uiState.blockedApps.size - 1,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (showNeverTracked) {
                            item(key = "section_never_tracked") {
                                Column {
                                    SettingsSectionHeader(stringResource(R.string.supported_apps_never_tracked_header))
                                    Text(
                                        text = stringResource(R.string.supported_apps_never_tracked_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextTertiary,
                                        modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 10.dp),
                                    )
                                    SettingsGroupCard {
                                        Column(modifier = Modifier.animateContentSize()) {
                                            uiState.neverTrackedApps.forEachIndexed { index, app ->
                                                NeverTrackedAppItem(
                                                    app = app,
                                                    showDivider = index < uiState.neverTrackedApps.size - 1,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (nothingVisible) {
                            item(key = "empty_apps") {
                                NeoSearchEmptyState(
                                    title = stringResource(R.string.supported_apps_empty_title),
                                    subtitle = stringResource(R.string.supported_apps_empty_desc),
                                    icon = if (isSearching) Icons.Rounded.SearchOff else Icons.Rounded.Apps,
                                    actionLabel = if (isSearching) stringResource(R.string.settings_search_clear) else null,
                                    onAction = if (isSearching) ({ viewModel.setSearchQuery("") }) else null,
                                )
                            }
                        }

                        item(key = "help_text") {
                            Text(
                                text = stringResource(R.string.tracking_rules_help),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextTertiary,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAddAppDialog) {
        AddAppDialog(
            onDismiss = { showAddAppDialog = false },
            onAddApp = { packageName, displayName ->
                viewModel.addCustomApp(packageName, displayName)
                showAddAppDialog = false
            },
        )
    }

    durationApp?.let { app ->
        AppDurationDialog(
            app = app,
            trackingRules = trackingRules,
            onDismiss = { durationApp = null },
            onSaved = {
                rulesRevision++
                durationApp = null
            },
        )
    }
}

@Composable
private fun AppFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .clip(FilterChipShape)
            .clickable(onClick = onClick),
        shape = FilterChipShape,
        color = if (selected) TempoDarkSurfaceElevated else GlassFrostSoft,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) TempoPrimary.copy(alpha = 0.45f) else GlassBorderSoft,
        ),
        tonalElevation = 0.dp,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) TextPrimary else TextSecondary,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
        )
    }
}

@Composable
private fun AppPreferenceItem(
    app: AppPreference,
    onToggle: (Boolean) -> Unit,
    onDurationClick: () -> Unit,
    durationSummary: String,
    onBlock: (() -> Unit)? = null,
    onRemove: (() -> Unit)? = null,
    showDivider: Boolean = true,
    isUserAdded: Boolean = false,
    isInstalled: Boolean = false,
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(
                packageName = app.packageName,
                modifier = Modifier.size(40.dp),
            )

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = app.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isInstalled) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (app.isEnabled) TempoSuccess else TextTertiary),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = app.packageName,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Surface(
                    modifier = Modifier
                        .clip(DurationChipShape)
                        .clickable(onClick = onDurationClick),
                    shape = DurationChipShape,
                    color = GlassFrostSoft,
                    border = BorderStroke(1.dp, GlassBorderSoft),
                    tonalElevation = 0.dp,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Timer,
                            contentDescription = stringResource(R.string.tracking_duration_limit),
                            tint = TextSecondary,
                            modifier = Modifier.size(13.dp),
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = durationSummary,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(6.dp))

            if (isUserAdded && onRemove != null) {
                IconButton(onClick = onRemove) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = stringResource(R.string.supported_apps_remove),
                        tint = TextTertiary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            } else if (!isUserAdded && onBlock != null) {
                IconButton(onClick = onBlock) {
                    Icon(
                        imageVector = Icons.Rounded.Block,
                        contentDescription = stringResource(R.string.supported_apps_block),
                        tint = TextTertiary,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .toggleable(
                        value = app.isEnabled,
                        role = Role.Switch,
                        onValueChange = onToggle,
                    ),
            ) {
                TempoTactileSwitch(checked = app.isEnabled)
            }
        }

        if (showDivider) {
            HorizontalDivider(
                color = GlassBorderSoft,
                modifier = Modifier.padding(start = 70.dp, end = 16.dp),
            )
        }
    }
}

@Composable
private fun BlockedAppItem(
    app: AppPreference,
    onUnblock: () -> Unit,
    showDivider: Boolean = true,
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(
                packageName = app.packageName,
                modifier = Modifier.size(40.dp),
            )

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = app.packageName,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextQuaternary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(modifier = Modifier.width(10.dp))

            TactileActionButton(
                text = stringResource(R.string.supported_apps_unblock),
                onClick = onUnblock,
            )
        }

        if (showDivider) {
            HorizontalDivider(
                color = GlassBorderSoft,
                modifier = Modifier.padding(start = 70.dp, end = 16.dp),
            )
        }
    }
}

/**
 * An inbox row: an app Tempo refused to track, with what it was playing and how often.
 */
@Composable
private fun DetectedAppItem(
    app: DetectedAppUi,
    onAllow: () -> Unit,
    onBlock: () -> Unit,
    showDivider: Boolean = true,
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(34.dp)
                    .clip(DetectedAccentBarShape)
                    .background(TempoWarning.copy(alpha = 0.85f)),
            )
            Spacer(modifier = Modifier.width(12.dp))

            AppIcon(
                packageName = app.packageName,
                modifier = Modifier.size(38.dp),
            )

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = app.packageName,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val detail = buildString {
                    app.lastTitle?.takeIf { it.isNotBlank() }?.let { append("Heard: $it") }
                    if (app.detectionCount > 1) {
                        if (isNotEmpty()) append(" • ")
                        append("${app.detectionCount}×")
                    }
                }
                if (detail.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(modifier = Modifier.width(6.dp))

            TextButton(onClick = onBlock) {
                Text(
                    text = stringResource(R.string.supported_apps_block),
                    color = TextTertiary,
                    style = MaterialTheme.typography.labelMedium,
                )
            }

            TactileActionButton(
                text = stringResource(R.string.supported_apps_allow),
                onClick = onAllow,
            )
        }

        if (showDivider) {
            HorizontalDivider(
                color = GlassBorderSoft,
                modifier = Modifier.padding(start = 64.dp, end = 16.dp),
            )
        }
    }
}

/** An installed app Tempo knows nothing about, surfaced by search with an Allow action. */
@Composable
private fun AllowableAppItem(
    app: InstalledApp,
    onAllow: () -> Unit,
    onBlock: () -> Unit,
    showDivider: Boolean = true,
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(
                packageName = app.packageName,
                modifier = Modifier.size(40.dp),
            )

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = app.packageName,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            TextButton(onClick = onBlock) {
                Text(
                    text = stringResource(R.string.supported_apps_block),
                    color = TextTertiary,
                    style = MaterialTheme.typography.labelMedium,
                )
            }

            TactileActionButton(
                text = stringResource(R.string.supported_apps_allow),
                onClick = onAllow,
            )
        }

        if (showDivider) {
            HorizontalDivider(
                color = GlassBorderSoft,
                modifier = Modifier.padding(start = 70.dp, end = 16.dp),
            )
        }
    }
}

/**
 * A voice-note/call/recorder app. Read-only on purpose.
 */
@Composable
private fun NeverTrackedAppItem(
    app: InstalledApp,
    showDivider: Boolean = true,
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(
                packageName = app.packageName,
                modifier = Modifier.size(40.dp),
            )

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    color = TextTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = app.packageName,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextQuaternary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            SettingsStatusPill(
                text = stringResource(R.string.supported_apps_never_tracked_badge),
                color = TextTertiary,
            )
        }

        if (showDivider) {
            HorizontalDivider(
                color = GlassBorderSoft,
                modifier = Modifier.padding(start = 70.dp, end = 16.dp),
            )
        }
    }
}

@Composable
fun AppIcon(packageName: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var icon by remember(packageName) { mutableStateOf<Drawable?>(null) }

    LaunchedEffect(packageName) {
        withContext(Dispatchers.IO) {
            try {
                iconLoadingSemaphore.withPermit {
                    icon = context.packageManager.getApplicationIcon(packageName)
                }
            } catch (_: Exception) {
                // Keep null on error (e.g. package not found)
            }
        }
    }

    if (icon != null) {
        Image(
            painter = rememberAsyncImagePainter(icon),
            contentDescription = null,
            modifier = modifier,
            contentScale = ContentScale.Fit,
        )
    } else {
        Box(
            modifier = modifier.background(GlassFrostSoft, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Android,
                contentDescription = null,
                tint = TextTertiary,
                modifier = Modifier.padding(6.dp),
            )
        }
    }
}
