package me.avinas.tempo.ui.history

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import me.avinas.tempo.ui.components.LocalFrostedBackdrop
import me.avinas.tempo.ui.components.frostedBackdropSource
import me.avinas.tempo.ui.components.rememberFrostedBackdropState
import me.avinas.tempo.ui.design.StickyPillBar
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FilterAltOff
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import kotlinx.coroutines.launch
import me.avinas.tempo.R
import me.avinas.tempo.data.local.dao.HistoryItem
import me.avinas.tempo.ui.components.LocalWalkthroughController
import me.avinas.tempo.ui.components.TempoDialogBody
import me.avinas.tempo.ui.components.TempoDialogDangerButton
import me.avinas.tempo.ui.components.TempoDialogIcon
import me.avinas.tempo.ui.components.TempoDialogSecondaryButton
import me.avinas.tempo.ui.components.TempoDialogSurface
import me.avinas.tempo.ui.components.TempoDialogTitle
import me.avinas.tempo.ui.components.TempoDropdownMenu
import me.avinas.tempo.ui.components.TempoDropdownMenuItem
import me.avinas.tempo.ui.components.TempoIcons
import me.avinas.tempo.ui.components.TempoMenuDivider
import me.avinas.tempo.ui.components.TempoSnackbar
import me.avinas.tempo.ui.components.TempoSnackbarVariant
import me.avinas.tempo.ui.components.WalkthroughStep
import me.avinas.tempo.ui.design.SwitchRow
import me.avinas.tempo.ui.design.AuroraBackground
import me.avinas.tempo.ui.design.ChartRow
import me.avinas.tempo.ui.design.DangerButton
import me.avinas.tempo.ui.design.FieldButton
import me.avinas.tempo.ui.design.GhostButton
import me.avinas.tempo.ui.design.HairlineDivider
import me.avinas.tempo.ui.design.InlineMessage
import me.avinas.tempo.ui.design.Masthead
import me.avinas.tempo.ui.design.NavBarHeight
import me.avinas.tempo.ui.design.PrimaryButton
import me.avinas.tempo.ui.design.SearchField
import me.avinas.tempo.ui.design.SecondaryButton
import me.avinas.tempo.ui.design.SectionTitle
import me.avinas.tempo.ui.design.SegmentedToggle
import me.avinas.tempo.ui.design.SkeletonBox
import me.avinas.tempo.ui.design.TempoChip
import me.avinas.tempo.ui.design.TempoShapes
import me.avinas.tempo.ui.design.TempoSpace
import me.avinas.tempo.ui.design.TempoType
import me.avinas.tempo.ui.design.groupedShape
import me.avinas.tempo.ui.design.readingColumn
import me.avinas.tempo.ui.design.rememberContentBottomPadding
import me.avinas.tempo.ui.design.serifHeadline
import me.avinas.tempo.ui.theme.Tempo
import me.avinas.tempo.utils.ArtistParser
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

private val ShortTimeFormatter = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)

/** Art 48dp + its gutters: where a row's text starts, so dividers can inset to it. */
private val RowTextStart = 14.dp + 48.dp + 14.dp
private val RowPadding = 14.dp

// ──────────────────────────────────────────────────────────────
// Screen: state, sheets, dialogs. All drawing is in HistoryContent.
// ──────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    viewModel: HistoryViewModel = hiltViewModel(),
    onNavigateToTrack: (Long) -> Unit,
) {
    val uiState by viewModel.uiState.collectAsState()
    val listState = rememberLazyListState()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val walkthrough = LocalWalkthroughController.current
    val undoLabel = stringResource(R.string.common_undo)
    var searchFocused by remember { mutableStateOf(false) }

    // A new query, filter or layout is a new list: start it at the top.
    LaunchedEffect(uiState.viewMode, uiState.timeRange, uiState.showSkips, uiState.searchQuery) {
        listState.scrollToItem(0)
    }
    // The keyboard gets out of the way when the user drags the list (not when a new query resets it).
    val focusedNow by rememberUpdatedState(searchFocused)
    val dismissKeyboard = remember(focusManager) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && focusedNow) focusManager.clearFocus()
                return Offset.Zero
            }
        }
    }

    BackHandler(enabled = uiState.searchQuery.isNotBlank() || searchFocused) {
        focusManager.clearFocus()
        if (uiState.searchQuery.isNotBlank()) viewModel.onSearchQueryChanged("")
    }

    LaunchedEffect(uiState.feedbackMessage, uiState.canUndoLastCorrection) {
        uiState.feedbackMessage?.let { message ->
            val canUndo = uiState.canUndoLastCorrection
            val result = snackbarHostState.showSnackbar(
                message = message,
                actionLabel = if (canUndo) undoLabel else null,
                duration = if (canUndo) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed && canUndo) viewModel.undoLastCorrection() else viewModel.clearFeedbackMessage()
        }
    }

    val isAtBottom by remember(listState) {
        derivedStateOf {
            val info = listState.layoutInfo
            info.totalItemsCount > 0 && (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - 4
        }
    }
    LaunchedEffect(isAtBottom, listState) { if (isAtBottom) viewModel.loadMore() }

    var showFilterSheet by remember { mutableStateOf(false) }
    var classifyTarget by remember { mutableStateOf<HistoryItem?>(null) }
    var pendingArtistBlock by remember { mutableStateOf<Pair<HistoryItem, String>?>(null) }
    val haptics = LocalHapticFeedback.current

    if (showFilterSheet) {
        HistorySheet(onDismiss = { showFilterSheet = false }) {
            HistoryFilterSheetContent(
                currentShowSkips = uiState.showSkips,
                currentTimeRange = uiState.timeRange,
                onApply = { range, skips ->
                    viewModel.onFilterChanged(range, skips)
                    showFilterSheet = false
                },
                onReset = {
                    viewModel.onFilterChanged(HistoryTimeRange.ALL_TIME, true)
                    showFilterSheet = false
                },
            )
        }
    }

    classifyTarget?.let { target ->
        HistorySheet(onDismiss = { classifyTarget = null }) {
            HistoryClassifySheetContent(
                item = target,
                onApply = { contentType, applyToArtist ->
                    classifyTarget = null
                    val blocking = contentType != "ALWAYS_MUSIC"
                    when {
                        applyToArtist && blocking -> pendingArtistBlock = target to contentType
                        applyToArtist -> viewModel.markArtistContent(target.track_id, contentType, false)
                        else -> viewModel.markContent(target.track_id, contentType, blocking)
                    }
                },
            )
        }
    }

    pendingArtistBlock?.let { (target, contentType) ->
        Dialog(onDismissRequest = { pendingArtistBlock = null }) {
            TempoDialogSurface {
                TempoDialogIcon(icon = TempoIcons.AlertCircle, tint = Tempo.colors.negative, size = 48)
                Spacer(Modifier.height(16.dp))
                TempoDialogTitle(text = stringResource(R.string.history_confirm_block_artist_title, target.artist))
                Spacer(Modifier.height(8.dp))
                TempoDialogBody(text = stringResource(R.string.history_confirm_block_artist_body, target.artist))
                Spacer(Modifier.height(24.dp))
                TempoDialogDangerButton(
                    text = stringResource(R.string.history_confirm_block_artist_button),
                    onClick = {
                        pendingArtistBlock = null
                        viewModel.markArtistContent(target.track_id, contentType, true)
                    },
                )
                Spacer(Modifier.height(8.dp))
                TempoDialogSecondaryButton(
                    text = stringResource(R.string.common_cancel),
                    onClick = { pendingArtistBlock = null },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }
    }

    val actions = remember(viewModel, onNavigateToTrack) {
        HistoryActions(
            onSearchChange = viewModel::onSearchQueryChanged,
            onSearchFocusChange = { searchFocused = it },
            onOpenFilters = {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                showFilterSheet = true
            },
            onClearDate = { viewModel.onFilterChanged(HistoryTimeRange.ALL_TIME, viewModel.uiState.value.showSkips) },
            onClearSkips = { viewModel.onFilterChanged(viewModel.uiState.value.timeRange, true) },
            onResetFilters = { viewModel.onFilterChanged(HistoryTimeRange.ALL_TIME, true) },
            onViewMode = viewModel::setViewMode,
            onOpenTrack = { id ->
                walkthrough.dismiss()
                onNavigateToTrack(id)
            },
            onDelete = viewModel::deleteListeningEvent,
            onAlwaysMusic = { viewModel.markContent(it, "ALWAYS_MUSIC", false) },
            onClassify = { classifyTarget = it },
            onLoadMore = { list ->
                when (list) {
                    HistoryPaging.RECENT -> viewModel.loadMore()
                    HistoryPaging.LAST_FM -> viewModel.loadMoreLastFmHistory()
                    HistoryPaging.ARCHIVE -> viewModel.loadMoreArchive()
                }
            },
            onRetry = { scope.launch { viewModel.refresh() } },
        )
    }

    Box(Modifier.fillMaxSize()) {
        AuroraBackground()
        PullToRefreshBox(
            isRefreshing = uiState.isRefreshing,
            onRefresh = { scope.launch { viewModel.refresh() } },
            modifier = Modifier.fillMaxSize(),
        ) {
            HistoryContent(
                state = uiState,
                listState = listState,
                contentBottomPadding = rememberContentBottomPadding(),
                modifier = Modifier.nestedScroll(dismissKeyboard),
                actions = actions,
                firstPlayModifier = Modifier.onGloballyPositioned { walkthrough.registerTarget(WalkthroughStep.HISTORY_FILTER, it) },
                onFirstPlayShown = { walkthrough.checkAndTrigger(WalkthroughStep.HISTORY_FILTER) },
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .widthIn(max = 560.dp)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(bottom = NavBarHeight + 12.dp),
            snackbar = { data ->
                TempoSnackbar(
                    data = data,
                    variant = if (uiState.feedbackIsError) TempoSnackbarVariant.Error else TempoSnackbarVariant.fromMessage(data.visuals.message),
                )
            },
        )

        if (uiState.isMarking) {
            Box(
                Modifier.fillMaxSize().background(Tempo.colors.bg.copy(alpha = 0.6f)).clickable(enabled = false) {},
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = Tempo.colors.accent, modifier = Modifier.size(36.dp), strokeWidth = 3.dp)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HistorySheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val c = Tempo.colors
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.surface1,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        dragHandle = {
            Box(Modifier.padding(vertical = 12.dp).size(width = 36.dp, height = 4.dp).clip(TempoShapes.xs).background(c.hairlineStrong))
        },
        content = { content() },
    )
}

/** Everything the content can ask the screen to do. One object, so previews and tests pass a no-op. */
@Immutable
class HistoryActions(
    val onSearchChange: (String) -> Unit = {},
    val onSearchFocusChange: (Boolean) -> Unit = {},
    val onOpenFilters: () -> Unit = {},
    val onClearDate: () -> Unit = {},
    val onClearSkips: () -> Unit = {},
    val onResetFilters: () -> Unit = {},
    val onViewMode: (HistoryViewMode) -> Unit = {},
    val onOpenTrack: (Long) -> Unit = {},
    val onDelete: (Long) -> Unit = {},
    val onAlwaysMusic: (Long) -> Unit = {},
    val onClassify: (HistoryItem) -> Unit = {},
    val onLoadMore: (HistoryPaging) -> Unit = {},
    val onRetry: () -> Unit = {},
)

// ──────────────────────────────────────────────────────────────
// Content (stateless): masthead, one pinned search bar, then the log as day cards.
// ──────────────────────────────────────────────────────────────

@Composable
fun HistoryContent(
    state: HistoryUiState,
    contentBottomPadding: Dp,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    actions: HistoryActions = HistoryActions(),
    firstPlayModifier: Modifier = Modifier,
    onFirstPlayShown: suspend () -> Unit = {},
) {
    val c = Tempo.colors
    val margin = TempoSpace.screenMargin()
    val entries = remember(state) { buildHistoryEntries(state) }
    val filterActive = state.timeRange != HistoryTimeRange.ALL_TIME || !state.showSkips
    val hasImports = state.recentBoundaryDate != null || state.hasArchiveData || state.lastFmGroupedItems.isNotEmpty()
    val showScope = hasImports || filterActive
    val firstPlayKey = remember(entries) { entries.firstOrNull { it is HistoryEntry.Play }?.key }

    // Once the search row has scrolled away, the same search lives on in a glass pill (as on the
    // detail screens). It also stays while it has focus, so typing never loses the keyboard.
    val density = LocalDensity.current
    val scrolledAway by remember(listState) {
        derivedStateOf {
            listState.firstVisibleItemIndex >= 2 ||
                (listState.firstVisibleItemIndex == 1 && listState.firstVisibleItemScrollOffset > with(density) { 24.dp.toPx() })
        }
    }
    var pillFocused by remember { mutableStateOf(false) }
    val showPill = scrolledAway || pillFocused
    val topAlpha = if (showPill && !scrolledAway) 0f else 1f
    val backdrop = rememberFrostedBackdropState()

    Box(modifier.fillMaxSize()) {
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(bottom = contentBottomPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxSize().frostedBackdropSource(backdrop).statusBarsPadding(),
    ) {
        item(key = "masthead", contentType = "masthead") {
            val full = stringResource(R.string.ln_history_headline)
            val serif = stringResource(R.string.ln_history_headline_serif)
            Masthead(headline = serifHeadline(full, serif), modifier = Modifier.readingColumn(margin).alpha(topAlpha))
        }

        item(key = "search", contentType = "search") {
            Box(Modifier.alpha(topAlpha)) {
                SearchRow(query = state.searchQuery, filterActive = filterActive, margin = margin, actions = actions)
            }
        }

        if (showScope) {
            item(key = "scope", contentType = "scope") {
                Column(Modifier.readingColumn(margin).padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (hasImports) {
                        SegmentedToggle(
                            options = listOf(HistoryViewMode.SEPARATED, HistoryViewMode.UNIFIED),
                            selected = state.viewMode,
                            label = {
                                stringResource(if (it == HistoryViewMode.SEPARATED) R.string.history_view_mode_separated else R.string.history_view_mode_unified)
                            },
                            onSelect = actions.onViewMode,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (filterActive) {
                        ActiveFilters(state.timeRange, state.showSkips, actions)
                    }
                }
            }
        }

        when {
            entries.isEmpty() && state.isLoading -> item(key = "skeleton", contentType = "skeleton") { HistorySkeleton(margin) }

            entries.isEmpty() && state.error != null -> item(key = "error", contentType = "message") {
                Box(Modifier.readingColumn(margin).padding(top = 32.dp)) {
                    InlineMessage(
                        icon = Icons.Rounded.ErrorOutline,
                        iconTint = c.negative,
                        title = stringResource(R.string.history_error_title),
                        text = state.error,
                        actionLabel = stringResource(R.string.common_retry),
                        onAction = actions.onRetry,
                    )
                }
            }

            entries.isEmpty() -> item(key = "empty", contentType = "message") {
                Box(Modifier.readingColumn(margin).padding(top = 32.dp)) {
                    when {
                        state.searchQuery.isNotBlank() -> InlineMessage(
                            icon = Icons.Rounded.Search,
                            title = stringResource(R.string.history_search_empty_title),
                            text = stringResource(R.string.history_search_empty_subtitle, state.searchQuery),
                            actionLabel = stringResource(R.string.stats_search_clear),
                            onAction = { actions.onSearchChange("") },
                        )
                        filterActive -> InlineMessage(
                            icon = Icons.Rounded.FilterAltOff,
                            title = stringResource(R.string.history_filter_empty_title),
                            text = stringResource(R.string.history_filter_empty_subtitle),
                            actionLabel = stringResource(R.string.history_reset_filters),
                            onAction = actions.onResetFilters,
                        )
                        else -> InlineMessage(
                            icon = Icons.Rounded.History,
                            title = stringResource(R.string.history_empty_title),
                            text = stringResource(R.string.history_empty_message),
                        )
                    }
                }
            }

            else -> items(entries, key = { it.key }, contentType = { it.contentType }) { entry ->
                when (entry) {
                    is HistoryEntry.SourceHeader -> SourceHeader(entry, margin, first = entries.first() === entry)
                    is HistoryEntry.DayHeader -> DayHeader(entry, margin)
                    is HistoryEntry.Play -> {
                        val isFirstPlay = entry.key == firstPlayKey
                        if (isFirstPlay) LaunchedEffect(Unit) { onFirstPlayShown() }
                        PlayRow(
                            entry = entry,
                            margin = margin,
                            deleteResetTick = state.deleteResetTick,
                            actions = actions,
                            modifier = if (isFirstPlay) firstPlayModifier else Modifier,
                        )
                    }
                    is HistoryEntry.ArchiveHeader -> ArchiveHeader(entry, margin)
                    is HistoryEntry.ArchivePlay -> ArchiveRow(entry, margin)
                    is HistoryEntry.Loading -> Box(Modifier.fillMaxWidth().padding(vertical = 20.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = c.accent, modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                    }
                    is HistoryEntry.LoadMore -> Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                        SecondaryButton(
                            text = stringResource(if (entry.list == HistoryPaging.ARCHIVE) R.string.history_load_more_archive else R.string.history_load_more_lastfm),
                            onClick = { actions.onLoadMore(entry.list) },
                        )
                    }
                    HistoryEntry.Footer -> Text(
                        stringResource(R.string.ln_history_footer),
                        style = TempoType.phrase,
                        color = c.textTertiary,
                        modifier = Modifier.readingColumn(margin).padding(top = 32.dp, bottom = 8.dp),
                    )
                }
            }
        }
    }

    CompositionLocalProvider(LocalFrostedBackdrop provides backdrop) {
        AnimatedVisibility(
            visible = showPill,
            enter = fadeIn(tween(160)) + slideInVertically(tween(160)) { -it / 2 },
            exit = fadeOut(tween(120)) + slideOutVertically(tween(120)) { -it / 2 },
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            StickyPillBar(collapseProgressProvider = { 1f }, modifier = Modifier.widthIn(max = TempoSpace.contentMaxWidth + margin * 2)) {
                SearchField(
                    query = state.searchQuery,
                    onQueryChange = actions.onSearchChange,
                    placeholder = stringResource(R.string.ln_history_search_hint),
                    clearDescription = stringResource(R.string.stats_search_clear),
                    onFocusChange = {
                        pillFocused = it
                        actions.onSearchFocusChange(it)
                    },
                    bare = true,
                    modifier = Modifier.weight(1f),
                )
                FieldButton(
                    icon = Icons.Rounded.Tune,
                    contentDescription = stringResource(R.string.history_filter_title),
                    onClick = actions.onOpenFilters,
                    active = filterActive,
                    bare = true,
                )
            }
        }
    }
    }
}

// ── Search ────────────────────────────────────────────────────

/** The search field with the filter button beside it. It scrolls with the page; nothing is pinned. */
@Composable
private fun SearchRow(query: String, filterActive: Boolean, margin: Dp, actions: HistoryActions) {
    Row(
        Modifier.readingColumn(margin).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SearchField(
            query = query,
            onQueryChange = actions.onSearchChange,
            placeholder = stringResource(R.string.ln_history_search_hint),
            clearDescription = stringResource(R.string.stats_search_clear),
            onFocusChange = actions.onSearchFocusChange,
            modifier = Modifier.weight(1f),
        )
        FieldButton(
            icon = Icons.Rounded.Tune,
            contentDescription = stringResource(R.string.history_filter_title),
            onClick = actions.onOpenFilters,
            active = filterActive,
        )
    }
}

@Composable
private fun HistoryDayKey.title(): String = when (this) {
    HistoryDayKey.Today -> stringResource(R.string.history_day_today)
    HistoryDayKey.Yesterday -> stringResource(R.string.history_day_yesterday)
    is HistoryDayKey.Date -> formatted
}

// ── Scope: what the list is limited to ────────────────────────

@Composable
private fun ActiveFilters(timeRange: HistoryTimeRange, showSkips: Boolean, actions: HistoryActions) {
    val c = Tempo.colors
    val haptics = LocalHapticFeedback.current
    val dateLabel = when (timeRange) {
        HistoryTimeRange.LAST_7_DAYS -> stringResource(R.string.history_last_7_days)
        HistoryTimeRange.LAST_30_DAYS -> stringResource(R.string.history_last_30_days)
        HistoryTimeRange.ALL_TIME -> null
    }
    val completedLabel = stringResource(R.string.history_filter_completed_only)
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (dateLabel != null) {
            TempoChip(
                text = dateLabel,
                selected = true,
                onClick = { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); actions.onClearDate() },
                trailingIcon = Icons.Rounded.Close,
                modifier = Modifier.removeDescription(stringResource(R.string.history_filter_remove_chip_cd, dateLabel)),
            )
        }
        if (!showSkips) {
            TempoChip(
                text = completedLabel,
                selected = true,
                onClick = { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); actions.onClearSkips() },
                trailingIcon = Icons.Rounded.Close,
                modifier = Modifier.removeDescription(stringResource(R.string.history_filter_remove_chip_cd, completedLabel)),
            )
        }
        if (dateLabel != null && !showSkips) {
            GhostButton(stringResource(R.string.history_reset), onClick = actions.onResetFilters, color = c.textSecondary)
        }
    }
}

private fun Modifier.removeDescription(text: String): Modifier = this.semantics(mergeDescendants = true) { contentDescription = text }

// ── Headers ───────────────────────────────────────────────────

@Composable
private fun SourceHeader(entry: HistoryEntry.SourceHeader, margin: Dp, first: Boolean) {
    val (title, caption) = when (entry.source) {
        HistorySource.RECENT -> stringResource(R.string.history_recent_activity) to stringResource(R.string.history_recent_activity_subtitle)
        HistorySource.LAST_FM -> stringResource(R.string.history_lastfm_history) to
            if (entry.hasArchive) stringResource(R.string.history_archive_summary, entry.archivePlays.compact(), entry.archiveTracks)
            else stringResource(R.string.history_lastfm_subtitle)
    }
    SectionTitle(title, caption = caption, modifier = Modifier.readingColumn(margin).padding(top = if (first) 12.dp else 36.dp))
}

@Composable
private fun DayHeader(entry: HistoryEntry.DayHeader, margin: Dp) {
    val c = Tempo.colors
    Row(
        Modifier.readingColumn(margin).padding(top = 20.dp, bottom = 8.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(
            entry.day.title(),
            style = TempoType.bodyStrong.copy(fontWeight = FontWeight.SemiBold),
            color = c.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        Spacer(Modifier.width(12.dp))
        Text(pluralStringResource(R.plurals.history_day_plays, entry.plays, entry.plays), style = TempoType.captionNum, color = c.textTertiary, maxLines = 1)
    }
}

@Composable
private fun ArchiveHeader(entry: HistoryEntry.ArchiveHeader, margin: Dp) {
    val c = Tempo.colors
    Column(Modifier.readingColumn(margin).padding(top = 28.dp, bottom = 8.dp).padding(horizontal = 4.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                stringResource(R.string.history_from_archive),
                style = TempoType.bodyStrong.copy(fontWeight = FontWeight.SemiBold),
                color = c.textPrimary,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.history_archive_showing_count, entry.shown, entry.total), style = TempoType.captionNum, color = c.textTertiary, maxLines = 1)
        }
        Text(stringResource(R.string.history_archive_readonly_note), style = TempoType.caption, color = c.textTertiary)
    }
}

// ── Rows ──────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayRow(
    entry: HistoryEntry.Play,
    margin: Dp,
    deleteResetTick: Int,
    actions: HistoryActions,
    modifier: Modifier = Modifier,
) {
    val c = Tempo.colors
    val item = entry.item
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var showMenu by remember(item.id) { mutableStateOf(false) }
    var showDeleteDialog by remember(item.id) { mutableStateOf(false) }
    val dismissState = key(item.id) { rememberSwipeToDismissBoxState() }
    val shape = remember(entry.isFirst, entry.isLast) { groupedShape(entry.isFirst, entry.isLast) }

    LaunchedEffect(deleteResetTick) {
        if (deleteResetTick > 0) dismissState.snapTo(SwipeToDismissBoxValue.Settled)
    }
    LaunchedEffect(dismissState.currentValue) {
        if (dismissState.currentValue == SwipeToDismissBoxValue.EndToStart) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            showDeleteDialog = true
        }
    }

    if (showDeleteDialog) {
        val settle = {
            showDeleteDialog = false
            scope.launch { dismissState.snapTo(SwipeToDismissBoxValue.Settled) }
            Unit
        }
        Dialog(onDismissRequest = settle) {
            TempoDialogSurface {
                TempoDialogIcon(icon = TempoIcons.Trash, tint = c.negative, size = 48)
                Spacer(Modifier.height(16.dp))
                TempoDialogTitle(text = stringResource(R.string.history_delete_dialog_title))
                Spacer(Modifier.height(8.dp))
                TempoDialogBody(text = stringResource(R.string.history_delete_dialog_message, item.title))
                Spacer(Modifier.height(24.dp))
                TempoDialogDangerButton(
                    text = stringResource(R.string.history_delete_button),
                    onClick = {
                        showDeleteDialog = false
                        actions.onDelete(item.id)
                    },
                    icon = TempoIcons.Trash,
                )
                Spacer(Modifier.height(8.dp))
                TempoDialogSecondaryButton(text = stringResource(R.string.common_cancel), onClick = settle, modifier = Modifier.heightIn(min = 48.dp))
            }
        }
    }

    val skipped = item.completionPercentage < 30 && item.source != "fm.last.import"
    val tags = buildList {
        when {
            item.content_type == "PODCAST" -> add(stringResource(R.string.history_tag_podcast))
            item.content_type == "AUDIOBOOK" -> add(stringResource(R.string.history_tag_audiobook))
            item.source.startsWith("desktop:") -> add(stringResource(R.string.history_tag_desktop))
        }
        if (skipped) add(stringResource(R.string.history_tag_skipped))
    }
    val deleteLabel = stringResource(R.string.history_menu_delete_play)
    val fixLabel = stringResource(R.string.history_menu_fix_content)
    val alwaysLabel = stringResource(R.string.history_menu_always_music)

    Box(
        modifier
            .readingColumn(margin)
            .semantics {
                customActions = listOf(
                    CustomAccessibilityAction(fixLabel) { actions.onClassify(item); true },
                    CustomAccessibilityAction(alwaysLabel) { actions.onAlwaysMusic(item.track_id); true },
                    CustomAccessibilityAction(deleteLabel) { showDeleteDialog = true; true },
                )
            },
    ) {
        SwipeToDismissBox(
            state = dismissState,
            modifier = Modifier.clip(shape),
            enableDismissFromStartToEnd = false,
            enableDismissFromEndToStart = true,
            backgroundContent = {
                val dismissing = dismissState.targetValue == SwipeToDismissBoxValue.EndToStart || dismissState.currentValue == SwipeToDismissBoxValue.EndToStart
                if (dismissing) {
                    Box(Modifier.fillMaxSize().background(c.negative), contentAlignment = Alignment.CenterEnd) {
                        Icon(TempoIcons.Trash, null, tint = c.bg, modifier = Modifier.padding(end = 24.dp).size(20.dp))
                    }
                }
            },
        ) {
            Column(Modifier.fillMaxWidth().background(c.surface1)) {
                ChartRow(
                    title = item.title,
                    subtitle = item.artist,
                    value = playTime(item.timestamp, entry.day == HistoryDayKey.Today),
                    valueCaption = tags.joinToString(" · ").ifEmpty { null },
                    imageUrl = item.album_art_url,
                    dimmed = skipped,
                    horizontalPadding = RowPadding,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        actions.onOpenTrack(item.track_id)
                    },
                    onLongClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        showMenu = true
                    },
                )
                if (!entry.isLast) HairlineDivider(Modifier.padding(end = RowPadding), startIndent = RowTextStart)
            }
        }

        TempoDropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
            TempoDropdownMenuItem(
                title = fixLabel,
                leadingIcon = Icons.Rounded.Tune,
                leadingIconTint = c.textSecondary,
                onClick = { showMenu = false; actions.onClassify(item) },
            )
            TempoDropdownMenuItem(
                title = alwaysLabel,
                leadingIcon = Icons.Rounded.MusicNote,
                leadingIconTint = c.textSecondary,
                onClick = { showMenu = false; actions.onAlwaysMusic(item.track_id) },
            )
            TempoMenuDivider()
            TempoDropdownMenuItem(
                title = deleteLabel,
                leadingIcon = TempoIcons.Trash,
                leadingIconTint = c.negative,
                isDestructive = true,
                onClick = { showMenu = false; showDeleteDialog = true },
            )
        }
    }
}

@Composable
private fun ArchiveRow(entry: HistoryEntry.ArchivePlay, margin: Dp) {
    val c = Tempo.colors
    val item = entry.item
    Column(Modifier.readingColumn(margin).clip(groupedShape(entry.isFirst, entry.isLast)).background(c.surface1)) {
        ChartRow(
            title = item.trackTitle,
            subtitle = item.artistName,
            value = pluralStringResource(R.plurals.history_archive_track_plays, item.playCount, item.playCount),
            imageUrl = item.albumArtUrl,
            horizontalPadding = RowPadding,
        )
        if (!entry.isLast) HairlineDivider(Modifier.padding(end = RowPadding), startIndent = RowTextStart)
    }
}

/** "Just now", "12m ago" for the last hour, otherwise the clock time: scannable down a column. */
@Composable
private fun playTime(timestamp: Long, isToday: Boolean): String {
    val time = Instant.ofEpochMilli(timestamp)
    if (isToday) {
        val minutes = ChronoUnit.MINUTES.between(time, Instant.now())
        if (minutes < 1) return stringResource(R.string.history_time_just_now)
        if (minutes < 60) return stringResource(R.string.history_time_minutes_ago, minutes.toInt())
    }
    return time.atZone(ZoneId.systemDefault()).toLocalTime().format(ShortTimeFormatter)
}

private fun Long.compact(): String = when {
    this >= 1_000_000 -> String.format(Locale.US, "%.1fM", this / 1_000_000.0)
    this >= 1_000 -> String.format(Locale.US, "%.1fK", this / 1_000.0)
    else -> toString()
}

// ── Loading ───────────────────────────────────────────────────

/** The real layout, empty: two day headers over two cards of rows. */
@Composable
private fun HistorySkeleton(margin: Dp) {
    Column(Modifier.readingColumn(margin)) {
        repeat(2) { group ->
            Row(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 8.dp).padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                SkeletonBox(Modifier.size(width = 88.dp, height = 16.dp))
                SkeletonBox(Modifier.size(width = 48.dp, height = 12.dp))
            }
            val rows = if (group == 0) 4 else 3
            repeat(rows) { row ->
                val first = row == 0
                val last = row == rows - 1
                Column(Modifier.fillMaxWidth().clip(groupedShape(first, last)).background(Tempo.colors.surface1)) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(horizontal = RowPadding, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        SkeletonBox(Modifier.size(48.dp), TempoShapes.sm)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SkeletonBox(Modifier.fillMaxWidth(0.62f).height(14.dp))
                            SkeletonBox(Modifier.fillMaxWidth(0.38f).height(12.dp))
                        }
                        SkeletonBox(Modifier.size(width = 44.dp, height = 12.dp))
                    }
                    if (!last) HairlineDivider(Modifier.padding(end = RowPadding), startIndent = RowTextStart)
                }
            }
        }
    }
}

// ──────────────────────────────────────────────────────────────
// Sheets
// ──────────────────────────────────────────────────────────────

@Composable
private fun SheetLabel(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(me.avinas.tempo.ui.design.currentLocale()), style = TempoType.section, color = Tempo.colors.textTertiary, modifier = modifier.semantics { heading() })
}

@Composable
fun HistoryFilterSheetContent(
    currentShowSkips: Boolean,
    currentTimeRange: HistoryTimeRange,
    onApply: (HistoryTimeRange, Boolean) -> Unit,
    onReset: () -> Unit,
) {
    val c = Tempo.colors
    var showSkips by remember(currentShowSkips) { mutableStateOf(currentShowSkips) }
    var range by remember(currentTimeRange) { mutableStateOf(currentTimeRange) }
    val haptics = LocalHapticFeedback.current
    val hasChanges = range != HistoryTimeRange.ALL_TIME || !showSkips

    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.history_filter_title), style = TempoType.title, color = c.textPrimary, modifier = Modifier.weight(1f).semantics { heading() })
            GhostButton(
                text = stringResource(R.string.history_reset),
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    range = HistoryTimeRange.ALL_TIME
                    showSkips = true
                    onReset()
                },
                color = if (hasChanges) c.textPrimary else c.textTertiary,
            )
        }

        Spacer(Modifier.height(16.dp))
        SheetLabel(stringResource(R.string.history_time_range))
        Spacer(Modifier.height(10.dp))
        SegmentedToggle(
            options = HistoryTimeRange.entries,
            selected = range,
            label = {
                stringResource(
                    when (it) {
                        HistoryTimeRange.ALL_TIME -> R.string.history_all_time
                        HistoryTimeRange.LAST_7_DAYS -> R.string.history_7_days_abbr
                        HistoryTimeRange.LAST_30_DAYS -> R.string.history_30_days_abbr
                    },
                )
            },
            onSelect = { range = it },
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(24.dp))
        SheetLabel(stringResource(R.string.history_playback))
        Spacer(Modifier.height(10.dp))
        Column(Modifier.fillMaxWidth().clip(TempoShapes.md).background(c.surface2)) {
            SwitchRow(
                title = stringResource(R.string.history_show_skipped),
                subtitle = stringResource(R.string.history_filter_skipped_desc),
                checked = showSkips,
                onCheckedChange = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    showSkips = it
                },
            )
        }

        Spacer(Modifier.height(28.dp))
        PrimaryButton(
            text = stringResource(R.string.history_apply_filters),
            onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onApply(range, showSkips)
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private class ClassifyOption(val contentType: String, val title: String, val description: String, val icon: ImageVector)

@Composable
private fun HistoryClassifySheetContent(item: HistoryItem, onApply: (contentType: String, applyToArtist: Boolean) -> Unit) {
    val c = Tempo.colors
    val haptics = LocalHapticFeedback.current
    val unknownArtist = ArtistParser.isUnknownArtist(item.artist)
    var selected by remember(item.id) { mutableStateOf<String?>(null) }
    var applyToArtist by remember(item.id) { mutableStateOf(false) }

    val options = listOf(
        ClassifyOption("PODCAST", stringResource(R.string.history_tag_podcast), stringResource(R.string.history_classify_podcast_desc), TempoIcons.Podcast),
        ClassifyOption("AUDIOBOOK", stringResource(R.string.history_tag_audiobook), stringResource(R.string.history_classify_audiobook_desc), TempoIcons.Audiobook),
        ClassifyOption("NON_MUSIC", stringResource(R.string.history_video_non_music_track), stringResource(R.string.history_classify_non_music_desc), Icons.Default.PlayCircle),
        ClassifyOption("ALWAYS_MUSIC", stringResource(R.string.tracking_always_music), stringResource(R.string.history_classify_always_music_desc), Icons.Rounded.MusicNote),
    )
    val blocking = selected != null && selected != "ALWAYS_MUSIC"

    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding()) {
        Text(stringResource(R.string.history_classify_title), style = TempoType.title, color = c.textPrimary, modifier = Modifier.semantics { heading() })
        Text("${item.title} · ${item.artist}", style = TempoType.body, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)

        Spacer(Modifier.height(20.dp))
        SheetLabel(stringResource(R.string.history_classify_what))
        Spacer(Modifier.height(10.dp))
        Column(Modifier.fillMaxWidth().clip(TempoShapes.md).background(c.surface2)) {
            options.forEachIndexed { index, option ->
                val isSelected = selected == option.contentType
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp)
                        .background(if (isSelected) c.accentContainer else androidx.compose.ui.graphics.Color.Transparent)
                        .clickable {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            selected = option.contentType
                        }
                        .semantics { role = Role.RadioButton; this.selected = isSelected }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(option.icon, null, tint = if (isSelected) c.accent else c.textSecondary, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(option.title, style = TempoType.bodyStrong, color = c.textPrimary)
                        Text(option.description, style = TempoType.body, color = c.textTertiary)
                    }
                    if (isSelected) {
                        Spacer(Modifier.width(8.dp))
                        Icon(Icons.Rounded.Check, null, tint = c.accent, modifier = Modifier.size(20.dp))
                    }
                }
                if (index < options.lastIndex) HairlineDivider(startIndent = 52.dp)
            }
        }

        Spacer(Modifier.height(24.dp))
        SheetLabel(stringResource(R.string.history_classify_scope))
        Spacer(Modifier.height(10.dp))
        val trackScope = stringResource(R.string.history_classify_scope_track)
        val artistScope = stringResource(R.string.history_classify_scope_artist, item.artist)
        SegmentedToggle(
            options = listOf(false, true),
            selected = applyToArtist && !unknownArtist,
            label = { if (it) artistScope else trackScope },
            onSelect = { if (!it || !unknownArtist) applyToArtist = it },
            modifier = Modifier.fillMaxWidth(),
        )
        if (unknownArtist) {
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.history_classify_scope_artist_unknown), style = TempoType.caption, color = c.textTertiary)
        } else if (blocking && applyToArtist) {
            Spacer(Modifier.height(14.dp))
            InlineMessage(
                icon = TempoIcons.AlertCircle,
                iconTint = c.negative,
                text = stringResource(R.string.history_classify_artist_warning, item.artist),
            )
        }

        Spacer(Modifier.height(24.dp))
        val submit = when {
            selected == "ALWAYS_MUSIC" || !blocking -> stringResource(R.string.history_classify_apply_save)
            applyToArtist -> stringResource(R.string.history_classify_apply_block_artist)
            else -> stringResource(R.string.history_classify_apply_block_track)
        }
        val confirm = { selected?.let { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); onApply(it, applyToArtist) }; Unit }
        if (blocking) DangerButton(submit, confirm, Modifier.fillMaxWidth(), enabled = selected != null)
        else PrimaryButton(submit, confirm, Modifier.fillMaxWidth(), enabled = selected != null)
    }
}
