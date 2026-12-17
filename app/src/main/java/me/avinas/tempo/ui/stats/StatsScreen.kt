package me.avinas.tempo.ui.stats

import me.avinas.tempo.ui.design.groupedRow

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import me.avinas.tempo.ui.theme.Tempo
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import kotlinx.coroutines.launch
import me.avinas.tempo.R
import me.avinas.tempo.data.repository.SortBy
import me.avinas.tempo.data.stats.StatItem
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.data.stats.TopAlbum
import me.avinas.tempo.data.stats.TopArtist
import me.avinas.tempo.data.stats.TopTrack
import me.avinas.tempo.ui.components.AmbientStudioAtmosphere
import me.avinas.tempo.ui.components.CachedAsyncImage
import me.avinas.tempo.ui.components.DeepOceanBackground
import me.avinas.tempo.ui.components.EmptyState
import me.avinas.tempo.ui.components.GlassCard
import me.avinas.tempo.ui.components.GlassCardVariant
import me.avinas.tempo.ui.components.LocalFrostedBackdrop
import me.avinas.tempo.ui.components.LocalWalkthroughController
import me.avinas.tempo.ui.components.frostedBackdropSource
import me.avinas.tempo.ui.components.rememberFrostedBackdropState
import me.avinas.tempo.ui.components.NeoSearchEmptyState
import me.avinas.tempo.ui.components.TempoDropdownMenu
import me.avinas.tempo.ui.components.TempoDropdownMenuItem
import me.avinas.tempo.ui.components.TempoSnackbar
import me.avinas.tempo.ui.components.WalkthroughStep
import me.avinas.tempo.ui.design.FieldButton
import me.avinas.tempo.ui.design.Masthead
import me.avinas.tempo.ui.design.SearchField
import me.avinas.tempo.ui.design.StickyPillBar
import me.avinas.tempo.ui.design.TempoSpace
import me.avinas.tempo.ui.design.serifHeadline
import me.avinas.tempo.ui.details.formatListeningTime
import me.avinas.tempo.ui.theme.GlassBorderSoft
import me.avinas.tempo.ui.theme.GlassFrostSoft
import me.avinas.tempo.ui.theme.GlassFrostStrong
import me.avinas.tempo.ui.theme.TempoDarkSurfaceElevated
import me.avinas.tempo.ui.theme.TempoPrimary
import me.avinas.tempo.ui.theme.TextOnAccent
import me.avinas.tempo.ui.theme.TextPrimary
import me.avinas.tempo.ui.theme.TextSecondary
import me.avinas.tempo.ui.theme.TextTertiary
import me.avinas.tempo.ui.theme.rememberReducedMotion

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun StatsScreen(
    viewModel: StatsViewModel = hiltViewModel(),
    pendingTimeRange: TimeRange? = null,
    onPendingTimeRangeConsumed: () -> Unit = {},
    onNavigateToTrack: (Long) -> Unit,
    onNavigateToArtist: (String) -> Unit,
    onNavigateToAlbum: suspend (albumTitle: String, artistName: String) -> Boolean,
    onNavigateToSupportedApps: () -> Unit,
) {
    LaunchedEffect(pendingTimeRange) {
        if (pendingTimeRange != null) {
            viewModel.applyPendingFilter(pendingTimeRange)
            onPendingTimeRangeConsumed()
        }
    }
    val uiState by viewModel.uiState.collectAsState()
    // New tab/range/sort = new list: recreate state so scroll resets to
    // 0 synchronously before the next measure.
    val listState = remember(
        uiState.selectedTab,
        uiState.selectedTimeRange,
        uiState.selectedSortBy,
    ) { LazyListState() }
    LaunchedEffect(uiState.searchQuery) {
        listState.scrollToItem(0)
    }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val reducedMotion = rememberReducedMotion()
    var showShareDialog by remember { mutableStateOf(false) }

    val walkthroughController = LocalWalkthroughController.current

    // Multi-select: long-press rows to merge duplicates or fix songs right from the charts.
    var selecting by remember { mutableStateOf(false) }
    var selectedItems by remember { mutableStateOf<Map<String, StatItem>>(emptyMap()) }
    var pendingEdit by remember { mutableStateOf<StatsEdit?>(null) }
    val clearSelection = {
        selecting = false
        selectedItems = emptyMap()
    }
    LaunchedEffect(uiState.selectedTab, uiState.selectedTimeRange, uiState.selectedSortBy, uiState.searchQuery) {
        clearSelection()
    }
    BackHandler(enabled = selecting) { clearSelection() }
    val toggleSelection: (StatItem) -> Unit = { item ->
        // Artists only seen by name have no row to merge.
        if (item !is TopArtist || (item.artistId ?: 0L) > 0L) {
            val key = itemKey(item)
            selectedItems = if (key in selectedItems) selectedItems - key else selectedItems + (key to item)
        }
    }
    val startSelection: (StatItem) -> Unit = { item ->
        walkthroughController.dismiss()
        selecting = true
        toggleSelection(item)
    }
    val resources = androidx.compose.ui.platform.LocalContext.current.resources
    val finishEdit: (String) -> Unit = { message ->
        pendingEdit = null
        clearSelection()
        scope.launch {
            viewModel.refresh()
            snackbarHostState.showSnackbar(message, duration = SnackbarDuration.Short)
        }
    }

    // Search + sticky pill state: inline SearchField at top; StickyPillBar floats in on scroll
    // or while the pill's SearchField is focused (uniform with HistoryScreen).
    var searchFocused by remember { mutableStateOf(false) }
    var pillFocused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val focusedNow by rememberUpdatedState(searchFocused)
    val dismissKeyboard = remember(focusManager) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && focusedNow) focusManager.clearFocus()
                return Offset.Zero
            }
        }
    }
    BackHandler(enabled = !selecting && (uiState.searchQuery.isNotBlank() || searchFocused)) {
        focusManager.clearFocus()
        if (uiState.searchQuery.isNotBlank()) viewModel.onSearchQueryChanged("")
    }

    // Keyed on `listState` so pagination continues observing the active list after filter switches.
    val isAtBottom by remember(listState) {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            if (layoutInfo.totalItemsCount == 0) {
                false
            } else {
                val lastVisibleIndex = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                lastVisibleIndex >= layoutInfo.totalItemsCount - 3
            }
        }
    }

    LaunchedEffect(isAtBottom, listState) {
        if (isAtBottom) {
            viewModel.loadMore()
        }
    }

    val density = LocalDensity.current
    val scrolledAway by remember(listState) {
        derivedStateOf {
            listState.firstVisibleItemIndex >= 2 ||
                (listState.firstVisibleItemIndex == 1 && listState.firstVisibleItemScrollOffset > with(density) { 24.dp.toPx() })
        }
    }
    val showPill = scrolledAway || pillFocused
    val topAlpha = if (showPill && !scrolledAway) 0f else 1f

    val contentLoadingAlpha by animateFloatAsState(
        targetValue = if (uiState.isLoading && uiState.items.isNotEmpty()) 0.65f else 1f,
        animationSpec = tween(durationMillis = if (reducedMotion) 0 else 180),
        label = "stats_content_loading_alpha",
    )

    val albumNotFoundMessage = stringResource(R.string.stats_album_not_found)
    val onStatItemClick: (StatItem) -> Unit = remember(
        onNavigateToTrack,
        onNavigateToArtist,
        onNavigateToAlbum,
        albumNotFoundMessage,
    ) {
        { clickedItem: StatItem ->
            walkthroughController.dismiss()
            when (clickedItem) {
                is TopTrack -> onNavigateToTrack(clickedItem.trackId)
                is TopArtist -> {
                    val identifier =
                        if (clickedItem.artistId != null && clickedItem.artistId > 0) {
                            "id:${clickedItem.artistId}"
                        } else {
                            clickedItem.artist
                        }
                    onNavigateToArtist(identifier)
                }
                is TopAlbum -> {
                    scope.launch {
                        val navigated = onNavigateToAlbum(clickedItem.album, clickedItem.artist)
                        if (!navigated) {
                            snackbarHostState.showSnackbar(
                                message = albumNotFoundMessage,
                                duration = SnackbarDuration.Short,
                            )
                        }
                    }
                }
            }
            Unit
        }
    }

    val margin = TempoSpace.screenMargin()
    val searchPlaceholder = stringResource(
        when (uiState.selectedTab) {
            StatsTab.TOP_SONGS -> R.string.stats_search_hint_songs
            StatsTab.TOP_ARTISTS -> R.string.stats_search_hint_artists
            StatsTab.TOP_ALBUMS -> R.string.stats_search_hint_albums
        },
    )
    val canShare = uiState.items.isNotEmpty()

    Box(modifier = Modifier.fillMaxSize()) {
        val bgBackdropState = rememberFrostedBackdropState(isPreBlurred = true, isStatic = true)
        val overlayBackdropState = rememberFrostedBackdropState()
        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .frostedBackdropSource(overlayBackdropState)
                    .pointerInput(searchFocused) {
                        if (searchFocused) {
                            awaitEachGesture {
                                val down = awaitFirstDown(
                                    requireUnconsumed = false,
                                    pass = PointerEventPass.Final,
                                )
                                val up = waitForUpOrCancellation(pass = PointerEventPass.Final)
                                if (up != null && !down.isConsumed && !up.isConsumed) {
                                    focusManager.clearFocus()
                                }
                            }
                        }
                    },
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .frostedBackdropSource(bgBackdropState),
                ) {
                    DeepOceanBackground { }
                    AmbientStudioAtmosphere()
                }
                androidx.compose.runtime.CompositionLocalProvider(LocalFrostedBackdrop provides bgBackdropState) {
                    PullToRefreshBox(
                        isRefreshing = uiState.isRefreshing,
                        onRefresh = {
                            scope.launch {
                                viewModel.refresh()
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(top = 0.dp, bottom = me.avinas.tempo.ui.design.rememberContentBottomPadding() + me.avinas.tempo.ui.design.FloatingPillClearance),
                        modifier = Modifier
                            .fillMaxHeight()
                            .widthIn(max = 640.dp)
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .nestedScroll(dismissKeyboard),
                    ) {
                        item(key = "stats_header", contentType = "masthead") {
                            val full = stringResource(R.string.ln_stats_headline_charts)
                            val serif = stringResource(R.string.ln_stats_headline_charts_serif)
                            Masthead(
                                headline = serifHeadline(full, serif),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = margin)
                                    .alpha(topAlpha),
                            )
                        }

                        item(key = "stats_search", contentType = "search") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = margin)
                                    .alpha(topAlpha)
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                SearchField(
                                    query = uiState.searchQuery,
                                    onQueryChange = viewModel::onSearchQueryChanged,
                                    placeholder = searchPlaceholder,
                                    clearDescription = stringResource(R.string.stats_search_clear),
                                    onFocusChange = { searchFocused = it },
                                    modifier = Modifier.weight(1f),
                                )
                                if (canShare) {
                                    FieldButton(
                                        icon = Icons.Rounded.Share,
                                        contentDescription = stringResource(R.string.stats_share),
                                        onClick = { showShareDialog = true },
                                    )
                                }
                            }
                        }

                        if (uiState.isLoading && uiState.items.isNotEmpty()) {
                            item(key = "stats_updating") {
                                LinearProgressIndicator(
                                    Modifier.fillMaxWidth().padding(horizontal = margin).height(2.dp),
                                    color = Tempo.colors.accent,
                                    trackColor = Tempo.colors.hairline,
                                )
                            }
                        }

                        item(key = "stats_axis") {
                            me.avinas.tempo.ui.design.SegmentedToggle(
                                options = StatsTab.entries,
                                selected = uiState.selectedTab,
                                label = {
                                    stringResource(
                                        when (it) {
                                            StatsTab.TOP_SONGS -> R.string.stats_tab_songs
                                            StatsTab.TOP_ARTISTS -> R.string.stats_tab_artists
                                            StatsTab.TOP_ALBUMS -> R.string.stats_tab_albums
                                        },
                                    )
                                },
                                onSelect = { tab ->
                                    walkthroughController.dismiss()
                                    viewModel.onTabSelected(tab)
                                },
                                modifier = Modifier.fillMaxWidth().padding(horizontal = margin).padding(top = 4.dp),
                            )
                        }

                            if (uiState.isLoading && uiState.items.isEmpty()) {
                                item(key = "loading_skeleton") {
                                    StatsLoadingSkeleton()
                                }
                            } else if (uiState.items.isEmpty()) {
                                item(key = "empty_state") {
                                    if (uiState.error != null) {
                                        StatsErrorState(
                                            onRetry = { viewModel.retry() },
                                            modifier = Modifier.fillParentMaxHeight(0.68f),
                                        )
                                    } else if (uiState.searchQuery.isNotBlank()) {
                                        SearchEmptyState(
                                            query = uiState.searchQuery,
                                            onClear = { viewModel.onSearchQueryChanged("") },
                                        )
                                    } else {
                                        EmptyState(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .fillParentMaxHeight(0.68f),
                                            timeRange = uiState.selectedTimeRange,
                                            onCheckSupportedApps = onNavigateToSupportedApps,
                                            onViewAllTime = { viewModel.onTimeRangeSelected(TimeRange.ALL_TIME) },
                                        )
                                    }
                                }
                            } else {
                                item(key = "sort_by_selector") {
                                    LaunchedEffect(uiState.selectedTab) {
                                        walkthroughController.checkAndTrigger(WalkthroughStep.STATS_SORT)
                                    }

                                    SortBySelector(
                                        selectedSortBy = uiState.selectedSortBy,
                                        onSortBySelected = {
                                            walkthroughController.dismiss()
                                            viewModel.onSortBySelected(it)
                                        },
                                        modifier = Modifier.onGloballyPositioned { coordinates ->
                                            walkthroughController.registerTarget(
                                                WalkthroughStep.STATS_SORT,
                                                coordinates,
                                            )
                                        },
                                    )
                                }

                                // In search mode there is no hero: every match shows its global rank.
                                val isSearching = uiState.searchQuery.isNotBlank()
                                val firstItem = if (isSearching) null else uiState.items.firstOrNull()
                                val remainingItems = if (isSearching) uiState.items else uiState.items.drop(1)

                                if (firstItem != null) {
                                    item(key = "hero_item") {
                                        LaunchedEffect(firstItem, pendingTimeRange) {
                                            if (pendingTimeRange == null) {
                                                walkthroughController.checkAndTrigger(WalkthroughStep.STATS_ITEM_CLICK)
                                            }
                                        }

                                        Box(
                                            modifier = Modifier
                                                .graphicsLayer { alpha = contentLoadingAlpha }
                                                .onGloballyPositioned { coordinates ->
                                                    walkthroughController.registerTarget(
                                                        WalkthroughStep.STATS_ITEM_CLICK,
                                                        coordinates,
                                                    )
                                                },
                                        ) {
                                            HeroStatItem(
                                                item = firstItem,
                                                sortBy = uiState.selectedSortBy,
                                                onClick = { if (selecting) toggleSelection(firstItem) else onStatItemClick(firstItem) },
                                                onLongClick = { startSelection(firstItem) },
                                                selected = if (selecting) itemKey(firstItem) in selectedItems else null,
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(12.dp))
                                    }
                                }

                                itemsIndexed(
                                    items = remainingItems,
                                    key = { _, item -> itemKey(item) },
                                    contentType = { _, item ->
                                        when (item) {
                                            is TopTrack -> "track"
                                            is TopArtist -> "artist"
                                            is TopAlbum -> "album"
                                        }
                                    },
                                ) { index, item ->
                                    val rank = if (isSearching) (itemRank(item) ?: (index + 1)) else (index + 2)
                                    RankedStatItem(
                                        rank = rank,
                                        item = item,
                                        sortBy = uiState.selectedSortBy,
                                        onClick = { if (selecting) toggleSelection(it) else onStatItemClick(it) },
                                        onLongClick = startSelection,
                                        selected = if (selecting) itemKey(item) in selectedItems else null,
                                        isFirst = index == 0,
                                        isLast = index == remainingItems.lastIndex && !uiState.isLoadingMore,
                                        modifier = Modifier.graphicsLayer { alpha = contentLoadingAlpha },
                                    )
                                }

                                if (uiState.isLoadingMore) {
                                    item(key = "loading_more") {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(16.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            CircularProgressIndicator(
                                                color = TempoPrimary,
                                                modifier = Modifier.size(28.dp),
                                                strokeWidth = 2.5.dp,
                                            )
                                        }
                                    }
                                }
                            }
                    }
                }
            }
                }
            }

            CompositionLocalProvider(LocalFrostedBackdrop provides overlayBackdropState) {
                AnimatedVisibility(
                    visible = showPill,
                    enter = fadeIn(tween(if (reducedMotion) 0 else 160)) +
                        slideInVertically(tween(if (reducedMotion) 0 else 160)) { -it / 2 },
                    exit = fadeOut(tween(if (reducedMotion) 0 else 120)) +
                        slideOutVertically(tween(if (reducedMotion) 0 else 120)) { -it / 2 },
                    modifier = Modifier.align(Alignment.TopCenter),
                ) {
                    StickyPillBar(
                        collapseProgressProvider = { 1f },
                        modifier = Modifier.widthIn(max = TempoSpace.contentMaxWidth + margin * 2),
                    ) {
                        SearchField(
                            query = uiState.searchQuery,
                            onQueryChange = viewModel::onSearchQueryChanged,
                            placeholder = searchPlaceholder,
                            clearDescription = stringResource(R.string.stats_search_clear),
                            onFocusChange = {
                                pillFocused = it
                                searchFocused = it
                            },
                            bare = true,
                            modifier = Modifier.weight(1f),
                        )
                        if (canShare) {
                            FieldButton(
                                icon = Icons.Rounded.Share,
                                contentDescription = stringResource(R.string.stats_share),
                                onClick = { showShareDialog = true },
                                bare = true,
                            )
                        }
                    }
                }
            }

            val pillRanges = if (uiState.selectedTimeRange == TimeRange.TODAY) StatsAvailableRanges else StatsAvailableRanges - TimeRange.TODAY
            val pillBottom = me.avinas.tempo.ui.design.rememberContentBottomPadding() - 12.dp

            // Soft bottom scrim so scrolling rows fade cleanly beneath the floating range pill and nav bar
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(120.dp)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Tempo.colors.bg.copy(alpha = 0.56f),
                                Tempo.colors.bg.copy(alpha = 0.85f),
                            ),
                        ),
                    ),
            )

            if (selecting) {
                StatsSelectionBar(
                    tab = uiState.selectedTab,
                    count = selectedItems.size,
                    onDone = clearSelection,
                    onAction = { action ->
                        val picked = selectedItems.values.toList()
                        pendingEdit = when (uiState.selectedTab) {
                            StatsTab.TOP_SONGS -> StatsEdit.Songs(action, picked.filterIsInstance<TopTrack>())
                            StatsTab.TOP_ARTISTS -> StatsEdit.Artists(picked.filterIsInstance<TopArtist>())
                            StatsTab.TOP_ALBUMS -> StatsEdit.Albums(picked.filterIsInstance<TopAlbum>())
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = me.avinas.tempo.ui.design.TempoSpace.screenMargin())
                        .padding(bottom = pillBottom),
                )
            } else me.avinas.tempo.ui.design.FloatingPeriodPill(
                options = pillRanges,
                selected = uiState.selectedTimeRange,
                label = { me.avinas.tempo.ui.home.periodTabLabel(it) },
                onSelect = viewModel::onTimeRangeSelected,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = me.avinas.tempo.ui.design.TempoSpace.screenMargin())
                    .padding(bottom = pillBottom),
            )

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .widthIn(max = 560.dp)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(bottom = me.avinas.tempo.ui.design.NavBarHeight + 12.dp),
                snackbar = { snackbarData ->
                    TempoSnackbar(snackbarData)
                },
            )
        }

        when (val edit = pendingEdit) {
            is StatsEdit.Songs -> me.avinas.tempo.ui.details.SongEditSheet(
                action = edit.action,
                songs = edit.tracks,
                artist = null,
                onDismiss = { pendingEdit = null },
                onFinished = { finishEdit(me.avinas.tempo.ui.details.describeLibraryEdit(resources, it)) },
            )
            is StatsEdit.Artists -> {
                val group = edit.artists.map {
                    me.avinas.tempo.data.local.entities.Artist(id = it.artistId ?: 0L, name = it.artist, imageUrl = it.imageUrl)
                }
                me.avinas.tempo.ui.details.ArtistMergeSearchDialog(
                    source = group.first(),
                    preselected = group,
                    onDismiss = { pendingEdit = null },
                    onMergeComplete = { _, _ ->
                        finishEdit(resources.getQuantityString(R.plurals.le_merged_artists, group.size, group.size))
                    },
                )
            }
            is StatsEdit.Albums -> me.avinas.tempo.ui.details.MergeAlbumsSheet(
                albums = edit.albums,
                onDismiss = { pendingEdit = null },
                onFinished = { finishEdit(me.avinas.tempo.ui.details.describeLibraryEdit(resources, it)) },
            )
            null -> Unit
        }

        if (showShareDialog) {
            StatsShareDialog(
                tab = uiState.selectedTab,
                timeRange = uiState.selectedTimeRange,
                items = uiState.items,
                overview = uiState.analyticsData?.overview,
                onDismiss = { showShareDialog = false },
            )
        }
    }
}

@Composable
fun StatsTabSelector(
    selectedTab: StatsTab,
    onTabSelected: (StatsTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val songsLabel = stringResource(R.string.stats_tab_songs)
    val artistsLabel = stringResource(R.string.stats_tab_artists)
    val albumsLabel = stringResource(R.string.stats_tab_albums)
    me.avinas.tempo.ui.design.TempoTabs(
        tabs = StatsTab.entries,
        selected = selectedTab,
        onSelect = onTabSelected,
        label = { tab ->
            when (tab) {
                StatsTab.TOP_SONGS -> songsLabel
                StatsTab.TOP_ARTISTS -> artistsLabel
                StatsTab.TOP_ALBUMS -> albumsLabel
            }
        },
        modifier = modifier,
    )
}

@Composable
fun SortBySelector(
    selectedSortBy: SortBy,
    onSortBySelected: (SortBy) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val reducedMotion = rememberReducedMotion()
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(if (reducedMotion) 0 else 180, easing = FastOutSlowInEasing),
        label = "sort_chevron_rotation",
    )

    val selectedLabel = stringResource(
        when (selectedSortBy) {
            SortBy.COMBINED_SCORE -> R.string.stats_sort_combined
            SortBy.PLAY_COUNT -> R.string.stats_sort_play_count
            SortBy.TOTAL_TIME -> R.string.stats_sort_total_time
        },
    )
    val sortCd = stringResource(R.string.stats_sort_menu_cd, selectedLabel)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            Row(
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(
                        role = Role.DropdownList,
                        onClick = { expanded = true },
                    )
                    .semantics { contentDescription = sortCd }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.stats_sort_by),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
                Text(
                    text = selectedLabel,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = TempoPrimary,
                )
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = null,
                    tint = TempoPrimary,
                    modifier = Modifier
                        .size(16.dp)
                        .graphicsLayer { rotationZ = chevronRotation },
                )
            }

            TempoDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
            ) {
                SortBy.entries.forEach { sortBy ->
                    val title = when (sortBy) {
                        SortBy.COMBINED_SCORE -> stringResource(R.string.stats_sort_combined)
                        SortBy.PLAY_COUNT -> stringResource(R.string.stats_sort_play_count)
                        SortBy.TOTAL_TIME -> stringResource(R.string.stats_sort_total_time)
                    }
                    val subtitle = when (sortBy) {
                        SortBy.COMBINED_SCORE -> stringResource(R.string.stats_sort_combined_desc)
                        SortBy.PLAY_COUNT -> stringResource(R.string.stats_sort_play_count_desc)
                        SortBy.TOTAL_TIME -> stringResource(R.string.stats_sort_total_time_desc)
                    }
                    val icon = when (sortBy) {
                        SortBy.COMBINED_SCORE -> Icons.Rounded.AutoAwesome
                        SortBy.PLAY_COUNT -> Icons.Rounded.PlayArrow
                        SortBy.TOTAL_TIME -> Icons.Rounded.Schedule
                    }
                    TempoDropdownMenuItem(
                        title = title,
                        subtitle = subtitle,
                        onClick = {
                            expanded = false
                            onSortBySelected(sortBy)
                        },
                        leadingIcon = icon,
                        isSelected = sortBy == selectedSortBy,
                    )
                }
            }
        }
    }
}

private data class StatRowDisplay(
    val title: String,
    val subtitle: String?,
    val imageUrl: String?,
    val isArtist: Boolean,
    val isAlbum: Boolean,
    val primaryMetric: String,
    val secondaryMetric: String,
)

@Composable
private fun rememberStatRowDisplay(
    item: StatItem,
    sortBy: SortBy,
): StatRowDisplay {
    val title: String
    val subtitle: String?
    val imageUrl: String?
    val playCount: Int
    val totalTimeMs: Long
    val isArtist: Boolean
    val isAlbum: Boolean

    when (item) {
        is TopTrack -> {
            title = item.title
            subtitle = item.artist
            imageUrl = item.albumArtUrl
            playCount = item.playCount
            totalTimeMs = item.totalTimeMs
            isArtist = false
            isAlbum = false
        }
        is TopArtist -> {
            title = item.artist
            subtitle = if (item.uniqueTracks > 0) {
                pluralStringResource(R.plurals.stats_track_count, item.uniqueTracks, item.uniqueTracks)
            } else {
                null
            }
            imageUrl = item.imageUrl
            playCount = item.playCount
            totalTimeMs = item.totalTimeMs
            isArtist = true
            isAlbum = false
        }
        is TopAlbum -> {
            title = item.album
            subtitle = item.artist
            imageUrl = item.albumArtUrl
            playCount = item.playCount
            totalTimeMs = item.totalTimeMs
            isArtist = false
            isAlbum = true
        }
    }

    val playsText = pluralStringResource(R.plurals.stats_play_count, playCount, playCount)
    val timeText = formatListeningTime(totalTimeMs)
    val (primaryMetric, secondaryMetric) = when (sortBy) {
        SortBy.PLAY_COUNT -> playsText to timeText
        SortBy.TOTAL_TIME, SortBy.COMBINED_SCORE -> timeText to playsText
    }

    return StatRowDisplay(
        title = title,
        subtitle = subtitle,
        imageUrl = imageUrl,
        isArtist = isArtist,
        isAlbum = isAlbum,
        primaryMetric = primaryMetric,
        secondaryMetric = secondaryMetric,
    )
}

@Composable
fun HeroStatItem(
    item: StatItem,
    sortBy: SortBy = SortBy.COMBINED_SCORE,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    selected: Boolean? = null,
) {
    val c = Tempo.colors
    val display = rememberStatRowDisplay(item, sortBy)
    val artShape: Shape = if (display.isArtist) CircleShape else RoundedCornerShape(16.dp)
    val metricSummary = "${display.primaryMetric}, ${display.secondaryMetric}"
    val spoken = stringResource(
        R.string.stats_row_spoken,
        1,
        display.title,
        display.subtitle.orEmpty(),
        metricSummary,
    )
    val overline = stringResource(
        when {
            display.isArtist -> R.string.stats_hero_top_artist
            display.isAlbum -> R.string.stats_hero_top_album
            else -> R.string.stats_hero_top_track
        }
    )
    val margin = me.avinas.tempo.ui.design.TempoSpace.screenMargin()
    me.avinas.tempo.ui.design.LeadTile(
        rankLabel = "01 · $overline",
        title = display.title,
        subtitle = display.subtitle,
        value = display.primaryMetric,
        valueCaption = display.secondaryMetric,
        imageUrl = display.imageUrl,
        circle = display.isArtist,
        onClick = onClick,
        onLongClick = onLongClick,
        selected = selected,
        modifier = Modifier
            .padding(horizontal = margin, vertical = 4.dp)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = spoken
            },
    )
}

@Composable
fun RankedStatItem(
    rank: Int,
    item: StatItem,
    sortBy: SortBy = SortBy.COMBINED_SCORE,
    onClick: (StatItem) -> Unit,
    modifier: Modifier = Modifier,
    isFirst: Boolean = false,
    isLast: Boolean = false,
    onLongClick: ((StatItem) -> Unit)? = null,
    selected: Boolean? = null,
) {
    val c = Tempo.colors
    val display = rememberStatRowDisplay(item, sortBy)
    val metricSummary = "${display.primaryMetric}, ${display.secondaryMetric}"
    val spoken = stringResource(
        R.string.stats_row_spoken,
        rank,
        display.title,
        display.subtitle.orEmpty(),
        metricSummary,
    )
    val margin = me.avinas.tempo.ui.design.TempoSpace.screenMargin()
    // Ranks 2…n read as one card: the first and last rows carry its corners.
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = margin)
            .padding(top = if (isFirst) 4.dp else 0.dp)
            .groupedRow(isFirst, isLast, c.surface1),
    ) {
        me.avinas.tempo.ui.design.ChartRow(
            title = display.title,
            rank = rank,
            subtitle = display.subtitle,
            value = display.primaryMetric,
            valueCaption = display.secondaryMetric,
            imageUrl = display.imageUrl,
            circle = display.isArtist,
            onClick = { onClick(item) },
            onLongClick = onLongClick?.let { { it(item) } },
            selected = selected,
            horizontalPadding = 14.dp,
            modifier = Modifier.semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = spoken
            },
        )
        if (!isLast) {
            me.avinas.tempo.ui.design.HairlineDivider(
                modifier = Modifier.padding(end = 14.dp),
                startIndent = 14.dp + 36.dp + 48.dp + 14.dp,
            )
        }
    }
}

@Composable
private fun StatArtwork(
    imageUrl: String?,
    isArtist: Boolean,
    isAlbum: Boolean,
    shape: Shape,
    sizeDp: Int,
    borderColor: Color,
) {
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(shape)
            .background(TempoDarkSurfaceElevated)
            .border(0.8.dp, borderColor, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (imageUrl != null) {
            CachedAsyncImage(
                imageUrl = imageUrl,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                targetSizeDp = sizeDp,
            )
        } else {
            val fallbackIcon = when {
                isArtist -> Icons.Rounded.Person
                isAlbum -> Icons.Rounded.Album
                else -> Icons.Rounded.MusicNote
            }
            Icon(
                imageVector = fallbackIcon,
                contentDescription = null,
                tint = TextTertiary,
                modifier = Modifier.size((sizeDp * 0.44f).dp),
            )
        }
    }
}

@Composable
private fun StatsLoadingSkeleton() {
    val reducedMotion = rememberReducedMotion()
    val pulseAlpha = if (reducedMotion) {
        0.55f
    } else {
        val transition = rememberInfiniteTransition(label = "stats_skeleton_pulse")
        val animated by transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 0.70f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 900),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "stats_skeleton_alpha",
        )
        animated
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .graphicsLayer { alpha = pulseAlpha },
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Hero placeholder
        GlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .height(96.dp),
            variant = GlassCardVariant.Obsidian,
            borderColor = GlassBorderSoft,
            borderWidth = 0.8.dp,
            shape = RoundedCornerShape(22.dp),
            contentPadding = PaddingValues(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(GlassFrostStrong),
                )
                Spacer(modifier = Modifier.width(14.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.65f)
                            .height(18.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(GlassFrostStrong),
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.4f)
                            .height(14.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(GlassFrostSoft),
                    )
                }
            }
        }

        // Row placeholders
        repeat(6) {
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(72.dp),
                variant = GlassCardVariant.Obsidian,
                borderColor = GlassBorderSoft,
                borderWidth = 0.8.dp,
                shape = RoundedCornerShape(18.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(GlassFrostStrong),
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.55f)
                                .height(15.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(GlassFrostStrong),
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.35f)
                                .height(12.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(GlassFrostSoft),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchEmptyState(query: String, onClear: () -> Unit) {
    NeoSearchEmptyState(
        title = stringResource(R.string.stats_search_no_results, query),
        actionLabel = stringResource(R.string.stats_search_clear),
        onAction = onClear,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 32.dp),
    )
}

/** Error state view with plain-language copy and retry action. */
@Composable
private fun StatsErrorState(onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 32.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.TrendingDown,
                contentDescription = null,
                modifier = Modifier.size(48.dp),
                tint = TextTertiary,
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.stats_error_title),
                style = MaterialTheme.typography.titleLarge,
                color = TextPrimary,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.stats_error_message),
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(20.dp))
            Button(
                onClick = onRetry,
                colors = ButtonDefaults.buttonColors(
                    containerColor = TempoPrimary,
                    contentColor = TextOnAccent,
                ),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text(stringResource(R.string.stats_error_retry))
            }
        }
    }
}

/** Global ranking position carried by search results (null outside search mode). */
private fun itemRank(item: StatItem): Int? = when (item) {
    is TopTrack -> item.rank
    is TopArtist -> item.rank
    is TopAlbum -> item.rank
}

private fun itemKey(item: StatItem): String = when (item) {
    is TopTrack -> "track_${item.trackId}"
    is TopArtist -> "artist_${item.artistId ?: item.artist}"
    is TopAlbum -> "album_${item.album}_${item.artist}"
}

private val StatsAvailableRanges = listOf(
    TimeRange.TODAY,
    TimeRange.THIS_WEEK,
    TimeRange.THIS_MONTH,
    TimeRange.THIS_YEAR,
    TimeRange.ALL_TIME,
)

/** A bulk edit started from a Stats selection. */
private sealed interface StatsEdit {
    data class Songs(val action: me.avinas.tempo.ui.details.SongEditAction, val tracks: List<TopTrack>) : StatsEdit
    data class Artists(val artists: List<TopArtist>) : StatsEdit
    data class Albums(val albums: List<TopAlbum>) : StatsEdit
}

/**
 * Takes the period pill's place while rows are selected: the count, Done, and what can be done
 * with the selection on this tab (songs: artist, album, merge; artists and albums: merge).
 */
@Composable
internal fun StatsSelectionBar(
    tab: StatsTab,
    count: Int,
    onDone: () -> Unit,
    onAction: (me.avinas.tempo.ui.details.SongEditAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Tempo.colors
    Column(
        modifier
            .widthIn(max = 560.dp)
            .fillMaxWidth()
            .clip(me.avinas.tempo.ui.design.TempoShapes.lg)
            .background(c.surface2)
            .border(1.dp, c.hairline, me.avinas.tempo.ui.design.TempoShapes.lg)
            .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = pluralStringResource(R.plurals.le_n_selected, count, count),
                style = me.avinas.tempo.ui.design.TempoType.bodyStrong,
                color = c.textPrimary,
                modifier = Modifier.weight(1f),
            )
            me.avinas.tempo.ui.design.GhostButton(stringResource(R.string.le_done), onClick = onDone)
        }
        if (count == 0) {
            Text(
                text = stringResource(R.string.le_stats_select_hint),
                style = me.avinas.tempo.ui.design.TempoType.caption,
                color = c.textTertiary,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            return@Column
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (tab == StatsTab.TOP_SONGS) {
                me.avinas.tempo.ui.design.RowButton(
                    text = stringResource(R.string.le_action_move),
                    icon = Icons.Rounded.Person,
                    onClick = { onAction(me.avinas.tempo.ui.details.SongEditAction.MOVE_TO_ARTIST) },
                    modifier = Modifier.weight(1f),
                )
                me.avinas.tempo.ui.design.RowButton(
                    text = stringResource(R.string.le_action_album),
                    icon = Icons.Rounded.Album,
                    onClick = { onAction(me.avinas.tempo.ui.details.SongEditAction.ADD_TO_ALBUM) },
                    modifier = Modifier.weight(1f),
                )
            }
            me.avinas.tempo.ui.design.RowButton(
                text = stringResource(
                    when (tab) {
                        StatsTab.TOP_SONGS -> R.string.le_action_merge
                        StatsTab.TOP_ARTISTS -> R.string.le_action_merge_artists
                        StatsTab.TOP_ALBUMS -> R.string.le_action_merge_albums
                    },
                ),
                icon = me.avinas.tempo.ui.components.TempoIcons.MergeStreams,
                onClick = { onAction(me.avinas.tempo.ui.details.SongEditAction.MERGE) },
                enabled = count > 1,
                modifier = Modifier.weight(1f),
                tone = if (tab == StatsTab.TOP_SONGS) me.avinas.tempo.ui.design.ButtonTone.Tonal else me.avinas.tempo.ui.design.ButtonTone.Primary,
            )
        }
    }
}
