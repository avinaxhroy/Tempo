package me.avinas.tempo.ui.settings

import android.graphics.drawable.Drawable
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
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
import me.avinas.tempo.ui.design.AuroraBackground
import me.avinas.tempo.ui.design.BodyText
import me.avinas.tempo.ui.design.ButtonTone
import me.avinas.tempo.ui.design.GhostButton
import me.avinas.tempo.ui.design.InlineMessage
import me.avinas.tempo.ui.design.Masthead
import me.avinas.tempo.ui.design.MastheadAction
import me.avinas.tempo.ui.design.RowButton
import me.avinas.tempo.ui.design.RowGroup
import me.avinas.tempo.ui.design.SearchField
import me.avinas.tempo.ui.design.SegmentedToggle
import me.avinas.tempo.ui.design.SettingsGroupGap
import me.avinas.tempo.ui.design.SettingsRow
import me.avinas.tempo.ui.design.SettingsTopBar
import me.avinas.tempo.ui.design.TempoSpace
import me.avinas.tempo.ui.design.TempoSpinner
import me.avinas.tempo.ui.design.TempoSwitch
import me.avinas.tempo.ui.design.TempoType
import me.avinas.tempo.ui.design.rememberContentBottomPadding
import me.avinas.tempo.ui.theme.Tempo

/**
 * Semaphore that limits the number of concurrent PackageManager icon loads.
 * PackageManager.getApplicationIcon() internally acquires locks on AssetManager/ResourcesImpl.
 * Without this limit, loading many icons in parallel causes severe lock contention which
 * can starve the main thread and trigger an ANR (Input dispatching timed out).
 */
private val iconLoadingSemaphore = Semaphore(permits = 4)

private enum class AppFilterTab {
    ALL,
    ACTIVE,
    BLOCKED,
}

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

    SupportedAppsContent(
        uiState = uiState,
        summaryFor = { appDurationSummary(trackingRules, it, rulesRevision) },
        onNavigateBack = onNavigateBack,
        onAdd = { showAddAppDialog = true },
        onSearch = viewModel::setSearchQuery,
        onToggle = viewModel::toggleAppEnabled,
        onDuration = { durationApp = it },
        onBlock = viewModel::blockApp,
        onUnblock = viewModel::unblockApp,
        onRemove = viewModel::removeApp,
        onAllow = viewModel::allowApp,
        onAllowDetected = viewModel::allowDetectedApp,
    )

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
internal fun SupportedAppsContent(
    uiState: AppPreferenceUiState,
    summaryFor: @Composable (String) -> String,
    onNavigateBack: () -> Unit,
    onAdd: () -> Unit,
    onSearch: (String) -> Unit,
    onToggle: (String, Boolean) -> Unit,
    onDuration: (AppPreference) -> Unit,
    onBlock: (String) -> Unit,
    onUnblock: (String) -> Unit,
    onRemove: (String) -> Unit,
    onAllow: (String) -> Unit,
    onAllowDetected: (String) -> Unit,
) {
    val c = Tempo.colors
    val margin = TempoSpace.screenMargin()
    var selectedFilter by rememberSaveable { mutableStateOf(AppFilterTab.ALL) }

    val listState = rememberLazyListState()
    val isSearching = uiState.searchQuery.isNotBlank()
    val title = stringResource(R.string.settings_manage_apps)

    Box(Modifier.fillMaxSize()) {
        AuroraBackground()
        Column(Modifier.fillMaxSize()) {
            SettingsTopBar(
                title = title,
                onBack = onNavigateBack,
                scrollProvider = { if (listState.firstVisibleItemIndex > 0) Int.MAX_VALUE / 2 else listState.firstVisibleItemScrollOffset },
                actions = {
                    MastheadAction(Icons.Rounded.Add, stringResource(R.string.supported_apps_add_title), onAdd)
                },
            )

            val displayedPreinstalled = remember(uiState.preinstalledApps, selectedFilter, isSearching) {
                when {
                    isSearching || selectedFilter == AppFilterTab.ALL -> uiState.preinstalledApps
                    selectedFilter == AppFilterTab.ACTIVE -> uiState.preinstalledApps.filter { it.isEnabled }
                    else -> emptyList()
                }
            }
            val installedMusic = displayedPreinstalled.filter { it.packageName in uiState.installedPackageNames }
            val notInstalledMusic = displayedPreinstalled.filter { it.packageName !in uiState.installedPackageNames }
            val displayedUserApps = remember(uiState.userAddedApps, selectedFilter, isSearching) {
                when {
                    isSearching || selectedFilter == AppFilterTab.ALL -> uiState.userAddedApps
                    selectedFilter == AppFilterTab.ACTIVE -> uiState.userAddedApps.filter { it.isEnabled }
                    else -> emptyList()
                }
            }
            val showDetected = uiState.detectedApps.isNotEmpty() && (isSearching || selectedFilter == AppFilterTab.ALL)
            val showBlocked = uiState.blockedApps.isNotEmpty() &&
                (isSearching || selectedFilter == AppFilterTab.ALL || selectedFilter == AppFilterTab.BLOCKED)
            val showSearchResults = isSearching && uiState.searchResults.isNotEmpty()
            val showNeverTracked = uiState.neverTrackedApps.isNotEmpty() && (isSearching || selectedFilter == AppFilterTab.ALL)
            val nothingVisible = !showDetected && displayedPreinstalled.isEmpty() && displayedUserApps.isEmpty() &&
                !showSearchResults && !showBlocked && !showNeverTracked

            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.widthIn(max = TempoSpace.contentMaxWidth + margin * 2).fillMaxHeight(),
                    contentPadding = PaddingValues(start = margin, end = margin, bottom = rememberContentBottomPadding(withNavBar = false, extra = 32.dp)),
                    verticalArrangement = Arrangement.spacedBy(SettingsGroupGap),
                ) {
                    item(key = "masthead") {
                        Column {
                            Masthead(headline = AnnotatedString(title))
                        }
                    }

                    item(key = "controls") {
                        Column {
                            SearchField(
                                query = uiState.searchQuery,
                                onQueryChange = onSearch,
                                placeholder = stringResource(R.string.supported_apps_search_placeholder),
                                clearDescription = stringResource(R.string.settings_search_clear),
                            )
                            if (!isSearching) {
                                val activeCount = uiState.preinstalledApps.count { it.isEnabled } + uiState.userAddedApps.count { it.isEnabled }
                                val blockedCount = uiState.blockedApps.size
                                val allLabel = stringResource(R.string.supported_apps_filter_all)
                                val activeLabel = "${stringResource(R.string.supported_apps_filter_active)} ($activeCount)"
                                val blockedLabel = "${stringResource(R.string.supported_apps_filter_blocked)} ($blockedCount)"
                                SegmentedToggle(
                                    options = AppFilterTab.entries.toList(),
                                    selected = selectedFilter,
                                    label = {
                                        when (it) {
                                            AppFilterTab.ALL -> allLabel
                                            AppFilterTab.ACTIVE -> activeLabel
                                            AppFilterTab.BLOCKED -> blockedLabel
                                        }
                                    },
                                    onSelect = { selectedFilter = it },
                                    modifier = Modifier.padding(top = 12.dp),
                                )
                            }
                        }
                    }

                    if (uiState.isLoading) {
                        item(key = "loading") {
                            Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) { TempoSpinner(size = 32.dp) }
                        }
                    } else {
                        if (showDetected) {
                            item(key = "section_detected_apps") {
                                RowGroup(
                                    label = stringResource(R.string.supported_apps_detected_header),
                                    footnote = stringResource(R.string.supported_apps_detected_desc),
                                    modifier = Modifier.animateContentSize(),
                                ) {
                                    uiState.detectedApps.forEach { app ->
                                        Divider()
                                        DetectedAppRow(
                                            app = app,
                                            onAllow = { onAllowDetected(app.packageName) },
                                            onBlock = { onBlock(app.packageName) },
                                        )
                                    }
                                }
                            }
                        }

                        if (installedMusic.isNotEmpty()) {
                            item(key = "section_music_apps") {
                                RowGroup(label = stringResource(R.string.supported_apps_music_header), modifier = Modifier.animateContentSize()) {
                                    installedMusic.forEach { app ->
                                        Divider()
                                        AppRow(
                                            app = app,
                                            summary = summaryFor(app.packageName),
                                            onToggle = { onToggle(app.packageName, it) },
                                            onDurationClick = { onDuration(app) },
                                            onBlock = { onBlock(app.packageName) },
                                        )
                                    }
                                }
                            }
                        }

                        if (notInstalledMusic.isNotEmpty()) {
                            item(key = "section_not_installed") {
                                RowGroup(label = stringResource(R.string.ln_apps_not_installed), modifier = Modifier.animateContentSize()) {
                                    notInstalledMusic.forEach { app ->
                                        Divider()
                                        AppRow(
                                            app = app,
                                            summary = summaryFor(app.packageName),
                                            onToggle = { onToggle(app.packageName, it) },
                                            onDurationClick = { onDuration(app) },
                                            onBlock = { onBlock(app.packageName) },
                                        )
                                    }
                                }
                            }
                        }

                        if (displayedUserApps.isNotEmpty()) {
                            item(key = "section_user_apps") {
                                RowGroup(label = stringResource(R.string.supported_apps_your_header), modifier = Modifier.animateContentSize()) {
                                    displayedUserApps.forEach { app ->
                                        Divider()
                                        AppRow(
                                            app = app,
                                            summary = summaryFor(app.packageName),
                                            showPackage = true,
                                            onToggle = { onToggle(app.packageName, it) },
                                            onDurationClick = { onDuration(app) },
                                            onRemove = { onRemove(app.packageName) },
                                        )
                                    }
                                }
                            }
                        }

                        if (showSearchResults) {
                            item(key = "section_search_results") {
                                RowGroup(
                                    label = stringResource(R.string.supported_apps_other_header),
                                    footnote = stringResource(R.string.supported_apps_other_desc),
                                    modifier = Modifier.animateContentSize(),
                                ) {
                                    uiState.searchResults.forEach { app ->
                                        Divider()
                                        AllowableAppRow(
                                            app = app,
                                            onAllow = { onAllow(app.packageName) },
                                            onBlock = { onBlock(app.packageName) },
                                        )
                                    }
                                }
                            }
                        }

                        if (showBlocked) {
                            item(key = "section_blocked_apps") {
                                RowGroup(label = stringResource(R.string.supported_apps_blocked_header), modifier = Modifier.animateContentSize()) {
                                    uiState.blockedApps.forEach { app ->
                                        Divider()
                                        SettingsRow(
                                            title = app.displayName,
                                            subtitle = app.packageName,
                                            leading = { AppIcon(app.packageName, Modifier.size(36.dp)) },
                                            showChevron = false,
                                            trailing = {
                                                RowButton(stringResource(R.string.supported_apps_unblock), { onUnblock(app.packageName) })
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        if (showNeverTracked) {
                            item(key = "section_never_tracked") {
                                RowGroup(
                                    label = stringResource(R.string.supported_apps_never_tracked_header),
                                    footnote = stringResource(R.string.supported_apps_never_tracked_desc),
                                    modifier = Modifier.animateContentSize(),
                                ) {
                                    uiState.neverTrackedApps.forEach { app ->
                                        Divider()
                                        SettingsRow(
                                            title = app.displayName,
                                            subtitle = app.packageName,
                                            leading = { AppIcon(app.packageName, Modifier.size(36.dp)) },
                                            value = stringResource(R.string.supported_apps_never_tracked_badge),
                                            showChevron = false,
                                        )
                                    }
                                }
                            }
                        }

                        if (nothingVisible) {
                            item(key = "empty_apps") {
                                InlineMessage(
                                    icon = if (isSearching) Icons.Rounded.SearchOff else Icons.Rounded.Apps,
                                    title = stringResource(R.string.supported_apps_empty_title),
                                    text = stringResource(R.string.supported_apps_empty_desc),
                                    actionLabel = if (isSearching) stringResource(R.string.settings_search_clear) else null,
                                    onAction = if (isSearching) ({ onSearch("") }) else null,
                                )
                            }
                        }

                        item(key = "help_text") {
                            Text(
                                text = stringResource(R.string.ln_apps_help),
                                style = TempoType.caption,
                                color = c.textTertiary,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** A tracked app: tap the row to set its limit, the icon to block or remove it, the switch to track it. */
@Composable
private fun AppRow(
    app: AppPreference,
    summary: String,
    onToggle: (Boolean) -> Unit,
    onDurationClick: () -> Unit,
    onBlock: (() -> Unit)? = null,
    onRemove: (() -> Unit)? = null,
    showPackage: Boolean = false,
) {
    val c = Tempo.colors
    val subtitle = buildList {
        if (showPackage) add(app.packageName)
        add(summary)
    }.joinToString(" · ")
    val rowAction = onRemove ?: onBlock
    val rowActionLabel = stringResource(if (onRemove != null) R.string.supported_apps_remove else R.string.supported_apps_block)
    SettingsRow(
        title = app.displayName,
        subtitle = subtitle,
        leading = { AppIcon(app.packageName, Modifier.size(36.dp)) },
        showChevron = false,
        onClick = onDurationClick,
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (rowAction != null) {
                    Box(
                        Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button, onClick = rowAction)
                            .semantics { contentDescription = rowActionLabel },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (onRemove != null) Icons.Rounded.DeleteOutline else Icons.Rounded.Block,
                            null,
                            tint = c.textTertiary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                TempoSwitch(checked = app.isEnabled, onCheckedChange = onToggle)
            }
        },
    )
}

/** An inbox row: an app Tempo refused to track, with what it was playing and how often. */
@Composable
private fun DetectedAppRow(
    app: DetectedAppUi,
    onAllow: () -> Unit,
    onBlock: () -> Unit,
) {
    val c = Tempo.colors
    val detail = buildString {
        app.lastTitle?.takeIf { it.isNotBlank() }?.let { append("Heard: $it") }
        if (app.detectionCount > 1) {
            if (isNotEmpty()) append(" • ")
            append("${app.detectionCount}×")
        }
    }
    SettingsRow(
        title = app.displayName,
        subtitle = detail.ifEmpty { app.packageName },
        leading = { AppIcon(app.packageName, Modifier.size(36.dp)) },
        showChevron = false,
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GhostButton(stringResource(R.string.supported_apps_block), onBlock, color = c.textTertiary)
                RowButton(stringResource(R.string.supported_apps_allow), onAllow, tone = ButtonTone.Primary)
            }
        },
    )
}

/** An installed app Tempo knows nothing about, surfaced by search with an Allow action. */
@Composable
private fun AllowableAppRow(
    app: InstalledApp,
    onAllow: () -> Unit,
    onBlock: () -> Unit,
) {
    val c = Tempo.colors
    SettingsRow(
        title = app.displayName,
        subtitle = app.packageName,
        leading = { AppIcon(app.packageName, Modifier.size(36.dp)) },
        showChevron = false,
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GhostButton(stringResource(R.string.supported_apps_block), onBlock, color = c.textTertiary)
                RowButton(stringResource(R.string.supported_apps_allow), onAllow, tone = ButtonTone.Primary)
            }
        },
    )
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
            modifier = modifier.background(Tempo.colors.surface3, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Android,
                contentDescription = null,
                tint = Tempo.colors.textTertiary,
                modifier = Modifier.padding(6.dp),
            )
        }
    }
}
