package me.avinas.tempo.ui.stats

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.avinas.tempo.R
import me.avinas.tempo.data.repository.SortBy
import me.avinas.tempo.data.stats.StatItem
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.data.stats.TopAlbum
import me.avinas.tempo.data.stats.TopArtist
import me.avinas.tempo.data.stats.TopTrack
import me.avinas.tempo.ui.components.CachedAsyncImage
import me.avinas.tempo.ui.components.DeepOceanBackground
import me.avinas.tempo.ui.components.EmptyState
import me.avinas.tempo.ui.components.FrostedIconButton
import me.avinas.tempo.ui.components.GlassCard
import me.avinas.tempo.ui.components.GlassCardVariant
import me.avinas.tempo.ui.components.LocalWalkthroughController
import me.avinas.tempo.ui.components.NeoSearchBar
import me.avinas.tempo.ui.components.NeoSearchEmptyState
import me.avinas.tempo.ui.components.TempoDropdownMenu
import me.avinas.tempo.ui.components.TempoDropdownMenuItem
import me.avinas.tempo.ui.components.TempoSnackbar
import me.avinas.tempo.ui.components.TimePeriodSelector
import me.avinas.tempo.ui.components.WalkthroughStep
import me.avinas.tempo.ui.details.formatListeningTime
import me.avinas.tempo.ui.theme.AppFontFamily
import me.avinas.tempo.ui.theme.BronzeLight
import me.avinas.tempo.ui.theme.CaptionSmall
import me.avinas.tempo.ui.theme.GlassBorderSoft
import me.avinas.tempo.ui.theme.GlassFrostSoft
import me.avinas.tempo.ui.theme.GlassFrostStrong
import me.avinas.tempo.ui.theme.GoldDark
import me.avinas.tempo.ui.theme.GoldLight
import me.avinas.tempo.ui.theme.HomeAccentMuted
import me.avinas.tempo.ui.theme.SilverLight
import me.avinas.tempo.ui.theme.TempoAccentBright
import me.avinas.tempo.ui.theme.TempoDarkBackground
import me.avinas.tempo.ui.theme.TempoDarkSurfaceElevated
import me.avinas.tempo.ui.theme.TempoDarkSurfaceSunken
import me.avinas.tempo.ui.theme.TempoPrimary
import me.avinas.tempo.ui.theme.TextOnAccent
import me.avinas.tempo.ui.theme.TextPrimary
import me.avinas.tempo.ui.theme.TextSecondary
import me.avinas.tempo.ui.theme.TextTertiary
import me.avinas.tempo.ui.theme.premiumClickable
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
    // New tab/range/sort/search = new list: recreate state so scroll resets to
    // 0 synchronously before the next measure.
    val listState = remember(
        uiState.selectedTab,
        uiState.selectedTimeRange,
        uiState.selectedSortBy,
        uiState.searchQuery,
    ) { LazyListState() }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val reducedMotion = rememberReducedMotion()
    var showShareDialog by remember { mutableStateOf(false) }

    // Search drawer state: closed = header title + frosted buttons; open = NeoSearchBar inline.
    var searchOpen by remember { mutableStateOf(false) }
    val searchFocusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(searchOpen) {
        if (searchOpen) {
            if (!reducedMotion) {
                // Reveal first, focus after header crossfade settles to avoid IME jolt.
                delay(220)
            }
            searchFocusRequester.requestFocus()
            keyboard?.show()
        }
    }
    BackHandler(enabled = searchOpen) {
        keyboard?.hide()
        searchOpen = false
    }

    val walkthroughController = LocalWalkthroughController.current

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

    val isScrolled by remember(listState) {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0
        }
    }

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

    DeepOceanBackground {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                StatsTopChrome(
                    isScrolled = isScrolled,
                    selectedTab = uiState.selectedTab,
                    hasItems = uiState.items.isNotEmpty(),
                    searchQuery = uiState.searchQuery,
                    searchOpen = searchOpen,
                    isUpdating = uiState.isLoading && uiState.items.isNotEmpty(),
                    searchFocusRequester = searchFocusRequester,
                    onOpenSearch = { searchOpen = true },
                    onCloseSearch = {
                        keyboard?.hide()
                        searchOpen = false
                    },
                    onSearchQueryChange = viewModel::onSearchQueryChanged,
                    onClearSearch = { viewModel.onSearchQueryChanged("") },
                    onOpenShare = { showShareDialog = true },
                )

                PullToRefreshBox(
                    isRefreshing = uiState.isRefreshing,
                    onRefresh = {
                        scope.launch {
                            viewModel.refresh()
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(top = 4.dp, bottom = 152.dp),
                            modifier = Modifier
                                .fillMaxHeight()
                                .widthIn(max = 640.dp)
                                .fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            item(key = "stats_tab_selector") {
                                StatsTabSelector(
                                    selectedTab = uiState.selectedTab,
                                    onTabSelected = { tab ->
                                        walkthroughController.dismiss()
                                        viewModel.onTabSelected(tab)
                                    },
                                    modifier = Modifier.padding(horizontal = 16.dp),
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
                                                onClick = { onStatItemClick(firstItem) },
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(6.dp))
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
                                        onClick = onStatItemClick,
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

            // Soft bottom scrim so scrolling rows fade cleanly beneath the floating range pill and nav bar
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(136.dp)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color(0xFF080A0A).copy(alpha = 0.90f),
                                Color(0xFF080A0A),
                            ),
                        ),
                    ),
            )

            // Floating Time Period Filter tucked cleanly above the bottom bar
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .widthIn(max = 560.dp)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(bottom = 72.dp)
                    .padding(horizontal = 16.dp),
            ) {
                TimePeriodSelector(
                    selectedRange = uiState.selectedTimeRange,
                    onRangeSelected = viewModel::onTimeRangeSelected,
                    availableRanges = StatsAvailableRanges,
                    itemHeight = 48.dp,
                )
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .widthIn(max = 560.dp)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(bottom = 128.dp),
                snackbar = { snackbarData ->
                    TempoSnackbar(snackbarData)
                },
            )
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
private fun StatsTopChrome(
    isScrolled: Boolean,
    selectedTab: StatsTab,
    hasItems: Boolean,
    searchQuery: String,
    searchOpen: Boolean,
    isUpdating: Boolean,
    searchFocusRequester: FocusRequester,
    onOpenSearch: () -> Unit,
    onCloseSearch: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onClearSearch: () -> Unit,
    onOpenShare: () -> Unit,
) {
    val reducedMotion = rememberReducedMotion()
    val headerAlpha by animateFloatAsState(
        targetValue = if (isScrolled) 1f else 0f,
        animationSpec = tween(if (reducedMotion) 0 else 180),
        label = "statsHeaderAlpha",
    )
    val isSearchActive = searchQuery.isNotBlank()
    val searchPlaceholder = stringResource(
        when (selectedTab) {
            StatsTab.TOP_SONGS -> R.string.stats_search_hint_songs
            StatsTab.TOP_ARTISTS -> R.string.stats_search_hint_artists
            StatsTab.TOP_ALBUMS -> R.string.stats_search_hint_albums
        },
    )

    Surface(
        color = TempoDarkBackground.copy(alpha = 0.94f * headerAlpha),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp)
                    .padding(top = 10.dp, bottom = 10.dp),
            ) {
                AnimatedContent(
                    targetState = searchOpen,
                    transitionSpec = {
                        val dur = if (reducedMotion) 0 else 200
                        fadeIn(tween(dur)) togetherWith fadeOut(tween(dur))
                    },
                    label = "stats_header_search_swap",
                ) { isSearchVisible ->
                    if (isSearchVisible) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            NeoSearchBar(
                                query = searchQuery,
                                onQueryChange = onSearchQueryChange,
                                placeholder = searchPlaceholder,
                                modifier = Modifier.fillMaxWidth(),
                                focusRequester = searchFocusRequester,
                                onBack = onCloseSearch,
                                backContentDescription = stringResource(R.string.stats_search_close),
                                clearContentDescription = stringResource(R.string.stats_search_clear),
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = stringResource(R.string.stats_screen_title),
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontFamily = AppFontFamily,
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                FrostedIconButton(
                                    icon = Icons.Rounded.Search,
                                    contentDescription = stringResource(R.string.stats_search_open),
                                    onClick = onOpenSearch,
                                    iconTint = if (isSearchActive) TempoPrimary else TextPrimary,
                                    containerColor = if (isSearchActive) {
                                        TempoPrimary.copy(alpha = 0.14f)
                                    } else {
                                        GlassFrostSoft
                                    },
                                    borderColor = if (isSearchActive) {
                                        TempoPrimary.copy(alpha = 0.35f)
                                    } else {
                                        GlassBorderSoft
                                    },
                                )

                                if (hasItems) {
                                    FrostedIconButton(
                                        icon = Icons.Rounded.Share,
                                        contentDescription = stringResource(R.string.stats_share),
                                        onClick = onOpenShare,
                                        containerColor = GlassFrostSoft,
                                        borderColor = GlassBorderSoft,
                                    )
                                }
                            }
                        }
                    }
                }

                AnimatedVisibility(
                    visible = !searchOpen && isSearchActive,
                    enter = fadeIn(tween(if (reducedMotion) 0 else 160)) +
                        expandVertically(tween(if (reducedMotion) 0 else 180)),
                    exit = fadeOut(tween(if (reducedMotion) 0 else 120)) +
                        shrinkVertically(tween(if (reducedMotion) 0 else 160)),
                ) {
                    ActiveSearchChipRow(
                        query = searchQuery,
                        onClear = onClearSearch,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }

            if (isUpdating) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                    color = HomeAccentMuted,
                    trackColor = GlassBorderSoft,
                )
            } else {
                HorizontalDivider(
                    thickness = 0.8.dp,
                    color = GlassBorderSoft.copy(alpha = 0.7f * headerAlpha),
                )
            }
        }
    }
}

@Composable
private fun ActiveSearchChipRow(
    query: String,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .defaultMinSize(minHeight = 48.dp)
                .clickable(role = Role.Button) {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClear()
                },
            contentAlignment = Alignment.CenterStart,
        ) {
            Row(
                modifier = Modifier
                    .heightIn(min = 34.dp)
                    .clip(RoundedCornerShape(17.dp))
                    .background(TempoPrimary.copy(alpha = 0.12f))
                    .border(0.8.dp, TempoPrimary.copy(alpha = 0.30f), RoundedCornerShape(17.dp))
                    .padding(start = 12.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = stringResource(R.string.stats_search_active_chip, query),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = TempoAccentBright,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 260.dp),
                )
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.stats_search_clear),
                    tint = TempoAccentBright,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

@Composable
fun StatsTabSelector(
    selectedTab: StatsTab,
    onTabSelected: (StatsTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val reducedMotion = rememberReducedMotion()
    val railShape = RoundedCornerShape(25.dp)
    val pillShape = RoundedCornerShape(22.dp)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(railShape)
            .background(TempoDarkSurfaceSunken)
            .border(1.dp, GlassBorderSoft, railShape)
            .padding(3.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            StatsTab.entries.forEach { tab ->
                val isSelected = tab == selectedTab
                val contentColor by animateColorAsState(
                    targetValue = if (isSelected) TextOnAccent else TextSecondary,
                    animationSpec = tween(if (reducedMotion) 0 else 180),
                    label = "statsTabContentColor",
                )

                val activeModifier =
                    if (isSelected) {
                        Modifier
                            .shadow(
                                elevation = 4.dp,
                                shape = pillShape,
                                ambientColor = Color.Black.copy(alpha = 0.25f),
                                spotColor = Color.Black.copy(alpha = 0.35f),
                            )
                            .clip(pillShape)
                            .background(TempoPrimary)
                            .border(0.5.dp, Color.White.copy(alpha = 0.12f), pillShape)
                    } else {
                        Modifier.clip(pillShape)
                    }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .then(activeModifier)
                        .semantics {
                            role = Role.Tab
                            selected = isSelected
                        }
                        .premiumClickable(
                            onClick = {
                                if (!isSelected) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onTabSelected(tab)
                                }
                            },
                            pressedScale = 0.97f,
                            role = Role.Tab,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = when (tab) {
                            StatsTab.TOP_SONGS -> stringResource(R.string.stats_tab_songs)
                            StatsTab.TOP_ARTISTS -> stringResource(R.string.stats_tab_artists)
                            StatsTab.TOP_ALBUMS -> stringResource(R.string.stats_tab_albums)
                        },
                        color = contentColor,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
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
) {
    val display = rememberStatRowDisplay(item, sortBy)
    val artShape: Shape = if (display.isArtist) CircleShape else RoundedCornerShape(12.dp)
    val metricSummary = "${display.primaryMetric}, ${display.secondaryMetric}"
    val spoken = stringResource(
        R.string.stats_row_spoken,
        1,
        display.title,
        display.subtitle.orEmpty(),
        metricSummary,
    )

    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = spoken
            }
            .premiumClickable(
                onClick = onClick,
                role = Role.Button,
                indication = ripple(color = TextPrimary.copy(alpha = 0.08f)),
            ),
        variant = GlassCardVariant.TintedSolid,
        accentColor = GoldDark,
        shape = RoundedCornerShape(22.dp),
        contentPadding = PaddingValues(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "#1",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontFeatureSettings = "tnum",
                ),
                fontWeight = FontWeight.Bold,
                color = GoldLight,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.widthIn(min = 34.dp),
            )

            Spacer(modifier = Modifier.width(6.dp))

            StatArtwork(
                imageUrl = display.imageUrl,
                isArtist = display.isArtist,
                isAlbum = display.isAlbum,
                shape = artShape,
                sizeDp = 64,
                borderColor = GoldDark.copy(alpha = 0.35f),
            )

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = display.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 1,
                    autoSize = TextAutoSize.StepBased(minFontSize = 15.sp, maxFontSize = 22.sp),
                    overflow = TextOverflow.Ellipsis,
                )
                if (!display.subtitle.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = display.subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = display.primaryMetric,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontFeatureSettings = "tnum",
                    ),
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 1,
                    softWrap = false,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = display.secondaryMetric,
                    style = CaptionSmall.copy(
                        fontFeatureSettings = "tnum",
                    ),
                    color = TextTertiary,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
fun RankedStatItem(
    rank: Int,
    item: StatItem,
    sortBy: SortBy = SortBy.COMBINED_SCORE,
    onClick: (StatItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val display = rememberStatRowDisplay(item, sortBy)
    val artShape: Shape = if (display.isArtist) CircleShape else RoundedCornerShape(10.dp)
    val metricSummary = "${display.primaryMetric}, ${display.secondaryMetric}"
    val spoken = stringResource(
        R.string.stats_row_spoken,
        rank,
        display.title,
        display.subtitle.orEmpty(),
        metricSummary,
    )

    val rankColor = when (rank) {
        1 -> GoldLight
        2 -> SilverLight
        3 -> BronzeLight
        else -> TextTertiary
    }
    val variant = when (rank) {
        1 -> GlassCardVariant.TintedSolid
        2, 3 -> GlassCardVariant.QuietGlass
        else -> GlassCardVariant.Obsidian
    }
    val accentColor = when (rank) {
        1 -> GoldDark
        2 -> SilverLight
        3 -> BronzeLight
        else -> null
    }
    val borderColor = when (rank) {
        1 -> GoldDark.copy(alpha = 0.28f)
        2 -> SilverLight.copy(alpha = 0.22f)
        3 -> BronzeLight.copy(alpha = 0.22f)
        else -> GlassBorderSoft
    }

    GlassCard(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = spoken
            }
            .premiumClickable(
                onClick = { onClick(item) },
                role = Role.Button,
                indication = ripple(color = TextPrimary.copy(alpha = 0.08f)),
            ),
        variant = variant,
        accentColor = accentColor,
        borderColor = borderColor,
        borderWidth = 0.8.dp,
        shape = RoundedCornerShape(18.dp),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "#$rank",
                style = MaterialTheme.typography.titleSmall.copy(
                    fontFeatureSettings = "tnum",
                ),
                fontWeight = if (rank <= 3) FontWeight.Bold else FontWeight.SemiBold,
                color = rankColor,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.widthIn(min = 38.dp),
            )

            Spacer(modifier = Modifier.width(4.dp))

            StatArtwork(
                imageUrl = display.imageUrl,
                isArtist = display.isArtist,
                isAlbum = display.isAlbum,
                shape = artShape,
                sizeDp = 48,
                borderColor = GlassBorderSoft,
            )

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = display.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!display.subtitle.isNullOrBlank()) {
                    Text(
                        text = display.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = display.primaryMetric,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontFeatureSettings = "tnum",
                    ),
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    maxLines = 1,
                    softWrap = false,
                )
                Text(
                    text = display.secondaryMetric,
                    style = CaptionSmall.copy(
                        fontFeatureSettings = "tnum",
                    ),
                    color = TextTertiary,
                    maxLines = 1,
                    softWrap = false,
                )
            }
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
