package me.avinas.tempo.ui.history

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
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FilterAltOff
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import kotlinx.coroutines.launch
import me.avinas.tempo.R
import me.avinas.tempo.data.local.dao.HistoryItem
import me.avinas.tempo.ui.components.CachedAsyncImage
import me.avinas.tempo.ui.components.DeepOceanBackground
import me.avinas.tempo.ui.components.GlassCard
import me.avinas.tempo.ui.components.GlassCardVariant
import me.avinas.tempo.ui.components.LocalWalkthroughController
import me.avinas.tempo.ui.components.NeoSearchBar
import me.avinas.tempo.ui.components.NeoSearchDiscButton
import me.avinas.tempo.ui.components.NeoSearchEmptyState
import me.avinas.tempo.ui.components.TactileActionButton
import me.avinas.tempo.ui.components.TempoDialogBody
import me.avinas.tempo.ui.components.TempoDialogDangerButton
import me.avinas.tempo.ui.components.TempoDialogIcon
import me.avinas.tempo.ui.components.TempoDialogPrimaryButton
import me.avinas.tempo.ui.components.TempoDialogSecondaryButton
import me.avinas.tempo.ui.components.TempoDialogSurface
import me.avinas.tempo.ui.components.TempoDialogTitle
import me.avinas.tempo.ui.components.TempoDropdownMenu
import me.avinas.tempo.ui.components.TempoDropdownMenuItem
import me.avinas.tempo.ui.components.TempoIcons
import me.avinas.tempo.ui.components.TempoMenuDivider
import me.avinas.tempo.ui.components.TempoMenuKicker
import me.avinas.tempo.ui.components.TempoSnackbar
import me.avinas.tempo.ui.components.TempoTactileSwitch
import me.avinas.tempo.ui.components.WalkthroughStep
import me.avinas.tempo.ui.theme.AppFontFamily
import me.avinas.tempo.ui.theme.GlassBorderMedium
import me.avinas.tempo.ui.theme.GlassBorderSoft
import me.avinas.tempo.ui.theme.GlassFrostMedium
import me.avinas.tempo.ui.theme.GoldDark
import me.avinas.tempo.ui.theme.GoldLight
import me.avinas.tempo.ui.theme.GoldenAmber
import me.avinas.tempo.ui.theme.InsightMood
import me.avinas.tempo.ui.theme.KickerSmall
import me.avinas.tempo.ui.theme.TempoAccentBright
import me.avinas.tempo.ui.theme.TempoCyan
import me.avinas.tempo.ui.theme.TempoDarkBackground
import me.avinas.tempo.ui.theme.TempoDarkSurfaceElevated
import me.avinas.tempo.ui.theme.TempoDarkSurfaceSunken
import me.avinas.tempo.ui.theme.TempoError
import me.avinas.tempo.ui.theme.TempoErrorDeep
import me.avinas.tempo.ui.theme.TempoPrimary
import me.avinas.tempo.ui.theme.TempoPrimaryDeep
import me.avinas.tempo.ui.theme.TempoSurfaceCard
import me.avinas.tempo.ui.theme.TextOnAccent
import me.avinas.tempo.ui.theme.TextPrimary
import me.avinas.tempo.ui.theme.TextSecondary
import me.avinas.tempo.ui.theme.TextTertiary
import me.avinas.tempo.ui.theme.innerShadow
import me.avinas.tempo.ui.theme.premiumClickable
import me.avinas.tempo.ui.theme.rememberReducedMotion
import me.avinas.tempo.utils.ArtistParser
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

private val ShortTimeFormatter = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
private val GroupCornerRadius = 20.dp
private val GroupCardFillBrush = Brush.verticalGradient(
    colors = listOf(TempoDarkSurfaceElevated.copy(alpha = 0.92f), TempoSurfaceCard.copy(alpha = 0.96f))
)
private val ArchiveCardFillBrush = Brush.verticalGradient(
    colors = listOf(TempoDarkSurfaceElevated.copy(alpha = 0.78f), TempoSurfaceCard.copy(alpha = 0.88f))
)

private enum class GroupRowPosition {
    SINGLE,
    FIRST,
    MIDDLE,
    LAST;

    val isFirst: Boolean get() = this == SINGLE || this == FIRST
    val isLast: Boolean get() = this == SINGLE || this == LAST
}

private fun groupRowPosition(index: Int, totalCount: Int): GroupRowPosition = when {
    totalCount <= 1 -> GroupRowPosition.SINGLE
    index == 0 -> GroupRowPosition.FIRST
    index == totalCount - 1 -> GroupRowPosition.LAST
    else -> GroupRowPosition.MIDDLE
}

private fun groupRowShape(position: GroupRowPosition): RoundedCornerShape = when (position) {
    GroupRowPosition.SINGLE -> RoundedCornerShape(GroupCornerRadius)
    GroupRowPosition.FIRST -> RoundedCornerShape(topStart = GroupCornerRadius, topEnd = GroupCornerRadius)
    GroupRowPosition.MIDDLE -> RoundedCornerShape(0.dp)
    GroupRowPosition.LAST -> RoundedCornerShape(bottomStart = GroupCornerRadius, bottomEnd = GroupCornerRadius)
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    viewModel: HistoryViewModel = hiltViewModel(),
    onNavigateToTrack: (Long) -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    // New search/filter/mode = new list: reset scroll synchronously via state recreation.
    val listState = remember(uiState.viewMode, uiState.startDate, uiState.endDate, uiState.showSkips, uiState.searchQuery) {
        LazyListState()
    }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current

    LaunchedEffect(uiState.feedbackMessage) {
        uiState.feedbackMessage?.let { message ->
            snackbarHostState.showSnackbar(
                message = message,
                duration = SnackbarDuration.Short
            )
            viewModel.clearFeedbackMessage()
        }
    }

    val isAtBottom by remember {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            if (layoutInfo.totalItemsCount == 0) {
                false
            } else {
                val lastVisibleIndex = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                lastVisibleIndex >= layoutInfo.totalItemsCount - 4
            }
        }
    }

    LaunchedEffect(isAtBottom) {
        if (isAtBottom) {
            viewModel.loadMore()
        }
    }

    val isScrolled by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0
        }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showFilterSheet by remember { mutableStateOf(false) }

    if (showFilterSheet) {
        ModalBottomSheet(
            onDismissRequest = { showFilterSheet = false },
            sheetState = sheetState,
            containerColor = TempoDarkSurfaceElevated,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
            dragHandle = {
                Box(
                    modifier = Modifier
                        .padding(vertical = 12.dp)
                        .size(width = 36.dp, height = 4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(GlassBorderMedium)
                )
            }
        ) {
            HistoryFilterSheetContent(
                currentShowSkips = uiState.showSkips,
                currentStartDate = uiState.startDate,
                onApply = { start, end, skips ->
                    viewModel.onFilterChanged(start, end, skips)
                    showFilterSheet = false
                },
                onReset = {
                    viewModel.onFilterChanged(null, null, true)
                    showFilterSheet = false
                }
            )
        }
    }

    val hasImportHistory = uiState.recentBoundaryDate != null ||
        uiState.hasArchiveData ||
        uiState.lastFmGroupedItems.isNotEmpty()
    val isFilterActive = uiState.startDate != null || !uiState.showSkips

    DeepOceanBackground {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                HistoryTopChrome(
                    isScrolled = isScrolled,
                    searchQuery = uiState.searchQuery,
                    onSearchQueryChange = viewModel::onSearchQueryChanged,
                    isFilterActive = isFilterActive,
                    startDate = uiState.startDate,
                    showSkips = uiState.showSkips,
                    onOpenFilterSheet = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        showFilterSheet = true
                    },
                    onClearDateFilter = {
                        viewModel.onFilterChanged(null, null, uiState.showSkips)
                    },
                    onClearSkipsFilter = {
                        viewModel.onFilterChanged(uiState.startDate, uiState.endDate, true)
                    },
                    onResetAllFilters = {
                        viewModel.onFilterChanged(null, null, true)
                    },
                    showViewModeToggle = hasImportHistory,
                    viewMode = uiState.viewMode,
                    onViewModeChange = viewModel::setViewMode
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
                        .fillMaxWidth()
                ) {
                    HistoryListContent(
                        groupedItems = uiState.groupedItems,
                        isLoading = uiState.isLoading,
                        isLoadingMore = uiState.isLoadingMore,
                        error = uiState.error,
                        listState = listState,
                        viewModel = viewModel,
                        onNavigateToTrack = onNavigateToTrack,
                        onRetry = {
                            scope.launch { viewModel.refresh() }
                        },
                        viewMode = uiState.viewMode,
                        hasArchiveData = uiState.hasArchiveData,
                        archiveItems = uiState.archiveItems,
                        archiveTrackCount = uiState.archiveTrackCount,
                        archiveTotalPlays = uiState.archiveTotalPlays,
                        lastFmGroupedItems = uiState.lastFmGroupedItems,
                        isLoadingMoreLastFm = uiState.isLoadingMoreLastFm,
                        hasMoreLastFm = uiState.hasMoreLastFm,
                        onLoadMoreLastFm = viewModel::loadMoreLastFmHistory,
                        searchQuery = uiState.searchQuery,
                        isFilterActive = isFilterActive,
                        onClearSearch = { viewModel.onSearchQueryChanged("") },
                        onResetFilters = { viewModel.onFilterChanged(null, null, true) }
                    )
                }
            }

            // Soft bottom scrim so scrolling rows fade cleanly beneath the floating nav bar
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(112.dp)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color(0xFF080A0A).copy(alpha = 0.88f),
                                Color(0xFF080A0A)
                            )
                        )
                    )
            )

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 100.dp),
                snackbar = { snackbarData ->
                    TempoSnackbar(snackbarData)
                }
            )

            if (uiState.isMarking) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.45f))
                        .clickable(enabled = false) { },
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        color = TempoPrimary,
                        modifier = Modifier.size(36.dp),
                        strokeWidth = 3.dp
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryTopChrome(
    isScrolled: Boolean,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    isFilterActive: Boolean,
    startDate: Long?,
    showSkips: Boolean,
    onOpenFilterSheet: () -> Unit,
    onClearDateFilter: () -> Unit,
    onClearSkipsFilter: () -> Unit,
    onResetAllFilters: () -> Unit,
    showViewModeToggle: Boolean,
    viewMode: HistoryViewMode,
    onViewModeChange: (HistoryViewMode) -> Unit
) {
    val reducedMotion = rememberReducedMotion()
    val headerAlpha by animateFloatAsState(
        targetValue = if (isScrolled) 1f else 0f,
        animationSpec = tween(if (reducedMotion) 0 else 180),
        label = "historyHeaderAlpha"
    )

    Surface(
        color = TempoDarkBackground.copy(alpha = 0.94f * headerAlpha),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp)
                    .padding(top = 12.dp, bottom = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.nav_history),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFamily = AppFontFamily,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (showViewModeToggle) {
                        HistoryViewModeToggle(
                            selectedMode = viewMode,
                            onModeSelected = onViewModeChange
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    NeoSearchBar(
                        query = searchQuery,
                        onQueryChange = onSearchQueryChange,
                        placeholder = stringResource(R.string.history_search_hint),
                        modifier = Modifier.weight(1f),
                        clearContentDescription = stringResource(R.string.stats_search_clear),
                    )

                    NeoSearchDiscButton(
                        icon = Icons.Rounded.Tune,
                        contentDescription = stringResource(R.string.history_filter_title),
                        active = isFilterActive,
                        showActiveDot = true,
                        size = 48.dp,
                        iconSize = 20.dp,
                        onClick = onOpenFilterSheet,
                    )
                }

                AnimatedVisibility(
                    visible = isFilterActive,
                    enter = fadeIn(tween(if (reducedMotion) 0 else 160)) +
                        expandVertically(tween(if (reducedMotion) 0 else 180)),
                    exit = fadeOut(tween(if (reducedMotion) 0 else 120)) +
                        shrinkVertically(tween(if (reducedMotion) 0 else 160))
                ) {
                    ActiveFilterChipsRow(
                        startDate = startDate,
                        showSkips = showSkips,
                        onClearDate = onClearDateFilter,
                        onClearSkips = onClearSkipsFilter,
                        onResetAll = onResetAllFilters,
                        modifier = Modifier.padding(top = 10.dp)
                    )
                }
            }

            HorizontalDivider(
                thickness = 0.8.dp,
                color = GlassBorderSoft.copy(alpha = 0.7f * headerAlpha)
            )
        }
    }
}

@Composable
private fun HistoryViewModeToggle(
    selectedMode: HistoryViewMode,
    onModeSelected: (HistoryViewMode) -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val options = listOf(
        HistoryViewMode.SEPARATED to stringResource(R.string.history_view_mode_separated),
        HistoryViewMode.UNIFIED to stringResource(R.string.history_view_mode_unified)
    )

    Box(
        modifier = Modifier
            .height(36.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(TempoDarkSurfaceSunken)
            .border(1.dp, GlassBorderSoft, RoundedCornerShape(18.dp))
            .padding(3.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            options.forEach { (mode, label) ->
                val isSelected = selectedMode == mode
                val textColor by animateColorAsState(
                    targetValue = if (isSelected) TextOnAccent else TextSecondary,
                    label = "historyViewModeColor"
                )

                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .then(
                            if (isSelected) {
                                Modifier
                                    .clip(RoundedCornerShape(15.dp))
                                    .background(TempoPrimary)
                            } else {
                                Modifier.clip(RoundedCornerShape(15.dp))
                            }
                        )
                        .clickable(role = Role.Tab) {
                            if (!isSelected) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onModeSelected(mode)
                            }
                        }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = textColor,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun ActiveFilterChipsRow(
    startDate: Long?,
    showSkips: Boolean,
    onClearDate: () -> Unit,
    onClearSkips: () -> Unit,
    onResetAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    val dateRangeLabel = when (getRangeLabel(startDate)) {
        "Last 7 Days" -> stringResource(R.string.history_last_7_days)
        "Last 30 Days" -> stringResource(R.string.history_last_30_days)
        else -> null
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (dateRangeLabel != null) {
            DismissibleFilterChip(
                label = dateRangeLabel,
                onDismiss = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClearDate()
                }
            )
        }
        if (!showSkips) {
            DismissibleFilterChip(
                label = stringResource(R.string.history_filter_completed_only),
                onDismiss = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClearSkips()
                }
            )
        }
        if (dateRangeLabel != null && !showSkips) {
            Box(
                modifier = Modifier
                    .heightIn(min = 32.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onResetAll()
                    }
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.history_reset),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = TempoPrimary
                )
            }
        }
    }
}

@Composable
private fun DismissibleFilterChip(
    label: String,
    onDismiss: () -> Unit
) {
    Row(
        modifier = Modifier
            .heightIn(min = 32.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(TempoPrimary.copy(alpha = 0.12f))
            .border(0.8.dp, TempoPrimary.copy(alpha = 0.30f), RoundedCornerShape(16.dp))
            .clickable(onClick = onDismiss)
            .padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = TempoAccentBright,
            maxLines = 1
        )
        Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = stringResource(R.string.stats_search_clear),
            tint = TempoAccentBright,
            modifier = Modifier.size(14.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryFilterSheetContent(
    currentShowSkips: Boolean,
    currentStartDate: Long?,
    onApply: (Long?, Long?, Boolean) -> Unit,
    onReset: () -> Unit
) {
    var showSkips by remember { mutableStateOf(currentShowSkips) }
    var selectedRange by remember { mutableStateOf(getRangeLabel(currentStartDate)) }
    val haptics = LocalHapticFeedback.current
    val hasChanges = selectedRange != "All Time" || !showSkips

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
            .padding(bottom = 28.dp)
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.history_filter_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
            Box(
                modifier = Modifier
                    .heightIn(min = 40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = hasChanges) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        selectedRange = "All Time"
                        showSkips = true
                        onReset()
                    }
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.history_reset),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (hasChanges) TempoPrimary else TextTertiary
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        Text(
            text = stringResource(R.string.history_time_range).uppercase(Locale.getDefault()),
            style = KickerSmall,
            color = TextSecondary,
            letterSpacing = 1.sp
        )
        Spacer(modifier = Modifier.height(10.dp))

        val ranges = listOf(
            "All Time" to stringResource(R.string.history_all_time),
            "Last 7 Days" to stringResource(R.string.history_7_days_abbr),
            "Last 30 Days" to stringResource(R.string.history_30_days_abbr)
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(TempoDarkSurfaceSunken)
                .innerShadow(
                    color = Color.Black.copy(alpha = 0.55f),
                    cornersRadius = 24.dp,
                    blur = 4.dp,
                    offsetY = 1.dp
                )
                .border(
                    1.dp,
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.12f),
                            Color.White.copy(alpha = 0.03f)
                        )
                    ),
                    RoundedCornerShape(24.dp)
                )
                .padding(3.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                ranges.forEach { (key, label) ->
                    val isSelected = selectedRange == key
                    val contentColor by animateColorAsState(
                        targetValue = if (isSelected) TextOnAccent else TextSecondary,
                        label = "filterRangeContentColor"
                    )

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .then(
                                if (isSelected) {
                                    Modifier
                                        .shadow(
                                            elevation = 4.dp,
                                            shape = RoundedCornerShape(21.dp),
                                            spotColor = TempoPrimary.copy(alpha = 0.4f),
                                            ambientColor = Color.Black.copy(alpha = 0.7f)
                                        )
                                        .clip(RoundedCornerShape(21.dp))
                                        .background(
                                            Brush.verticalGradient(
                                                listOf(
                                                    TempoAccentBright,
                                                    TempoPrimary,
                                                    TempoPrimaryDeep
                                                )
                                            )
                                        )
                                        .border(
                                            1.dp,
                                            Brush.verticalGradient(
                                                listOf(
                                                    Color.White.copy(alpha = 0.45f),
                                                    Color.Transparent
                                                )
                                            ),
                                            RoundedCornerShape(21.dp)
                                        )
                                } else {
                                    Modifier.clip(RoundedCornerShape(21.dp))
                                }
                            )
                            .premiumClickable(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    selectedRange = key
                                },
                                pressedScale = 0.96f
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            color = contentColor,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(22.dp))

        Text(
            text = stringResource(R.string.history_playback).uppercase(Locale.getDefault()),
            style = KickerSmall,
            color = TextSecondary,
            letterSpacing = 1.sp
        )
        Spacer(modifier = Modifier.height(10.dp))

        GlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .clickable {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    showSkips = !showSkips
                },
            shape = RoundedCornerShape(18.dp),
            backgroundColor = TempoDarkSurfaceSunken.copy(alpha = 0.75f),
            variant = GlassCardVariant.LowProminence,
            borderColor = GlassBorderSoft,
            borderWidth = 0.8.dp,
            contentPadding = PaddingValues(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.history_show_skipped),
                        color = TextPrimary,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.history_filter_skipped_desc),
                        color = TextSecondary,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                TempoTactileSwitch(checked = showSkips)
            }
        }

        Spacer(modifier = Modifier.height(28.dp))

        TempoDialogPrimaryButton(
            text = stringResource(R.string.history_apply_filters),
            onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                val (start, end) = getRangeBounds(selectedRange)
                onApply(start, end, showSkips)
            }
        )
    }
}

fun getRangeLabel(start: Long?): String {
    if (start == null) return "All Time"
    val now = System.currentTimeMillis()
    val diff = now - start
    return when {
        diff <= 8 * 24 * 60 * 60 * 1000L -> "Last 7 Days"
        diff <= 31 * 24 * 60 * 60 * 1000L -> "Last 30 Days"
        else -> "All Time"
    }
}

fun getRangeBounds(label: String): Pair<Long?, Long?> {
    val now = System.currentTimeMillis()
    return when (label) {
        "Last 7 Days" -> Pair(now - 7 * 24 * 60 * 60 * 1000L, now)
        "Last 30 Days" -> Pair(now - 30 * 24 * 60 * 60 * 1000L, now)
        else -> Pair(null, null)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HistoryListContent(
    groupedItems: Map<String, List<HistoryItem>>,
    isLoading: Boolean,
    isLoadingMore: Boolean,
    error: String?,
    listState: LazyListState,
    viewModel: HistoryViewModel,
    onNavigateToTrack: (Long) -> Unit,
    onRetry: () -> Unit,
    viewMode: HistoryViewMode,
    hasArchiveData: Boolean,
    archiveItems: List<ArchiveHistoryItem>,
    archiveTrackCount: Int,
    archiveTotalPlays: Long,
    lastFmGroupedItems: Map<String, List<HistoryItem>>,
    isLoadingMoreLastFm: Boolean,
    hasMoreLastFm: Boolean,
    onLoadMoreLastFm: () -> Unit,
    searchQuery: String,
    isFilterActive: Boolean,
    onClearSearch: () -> Unit,
    onResetFilters: () -> Unit
) {
    val allEmpty = groupedItems.isEmpty() && lastFmGroupedItems.isEmpty() && archiveItems.isEmpty()

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(top = 4.dp, bottom = 120.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        if (isLoading && allEmpty) {
            item(key = "loading_skeleton") {
                HistoryLoadingSkeleton()
            }
        } else if (!isLoading && error != null && allEmpty) {
            item(key = "error_state") {
                NeoSearchEmptyState(
                    title = stringResource(R.string.history_error_title),
                    subtitle = error,
                    icon = Icons.Rounded.ErrorOutline,
                    actionLabel = stringResource(R.string.common_retry),
                    onAction = onRetry,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 24.dp)
                )
            }
        } else if (!isLoading && allEmpty) {
            item(key = "empty_state") {
                when {
                    searchQuery.isNotBlank() -> {
                        NeoSearchEmptyState(
                            title = stringResource(R.string.history_search_empty_title),
                            subtitle = stringResource(R.string.history_search_empty_subtitle, searchQuery),
                            actionLabel = stringResource(R.string.stats_search_clear),
                            onAction = onClearSearch,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 24.dp)
                        )
                    }
                    isFilterActive -> {
                        NeoSearchEmptyState(
                            title = stringResource(R.string.history_filter_empty_title),
                            subtitle = stringResource(R.string.history_filter_empty_subtitle),
                            icon = Icons.Rounded.FilterAltOff,
                            actionLabel = stringResource(R.string.history_reset_filters),
                            onAction = onResetFilters,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 24.dp)
                        )
                    }
                    else -> {
                        NeoSearchEmptyState(
                            title = stringResource(R.string.history_empty_title),
                            subtitle = stringResource(R.string.history_empty_message),
                            icon = Icons.Rounded.History,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 24.dp)
                        )
                    }
                }
            }
        }

        // SECTION 1: Recent Activity (or Unified Timeline)
        if (viewMode == HistoryViewMode.SEPARATED && groupedItems.isNotEmpty()) {
            item(key = "recent_activity_header") {
                HistorySourceSectionHeader(
                    title = stringResource(R.string.history_recent_activity),
                    subtitle = stringResource(R.string.history_recent_activity_subtitle),
                    accentColor = TempoPrimary
                )
            }
        }

        groupedItems.entries.forEachIndexed { groupIndex, (header, itemsList) ->
            stickyHeader(key = "header_$header") {
                HistoryDayHeader(
                    title = header,
                    playCount = itemsList.size,
                    isLastFmSection = false
                )
            }

            itemsIndexed(
                items = itemsList,
                key = { _, item -> item.id },
                contentType = { _, _ -> "history_item" }
            ) { index, item ->
                val position = groupRowPosition(index, itemsList.size)
                val isFirstItem = groupIndex == 0 && index == 0
                val walkthroughController = LocalWalkthroughController.current

                if (isFirstItem) {
                    LaunchedEffect(Unit) {
                        walkthroughController.checkAndTrigger(WalkthroughStep.HISTORY_FILTER)
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (isFirstItem) {
                                Modifier.onGloballyPositioned { coordinates ->
                                    walkthroughController.registerTarget(
                                        WalkthroughStep.HISTORY_FILTER,
                                        coordinates
                                    )
                                }
                            } else Modifier
                        )
                ) {
                    SwipeToDeleteHistoryItem(
                        item = item,
                        groupHeader = header,
                        position = position,
                        onDelete = { viewModel.deleteListeningEvent(item.id) },
                        onClick = { onNavigateToTrack(item.track_id) },
                        onMarkContent = viewModel::markContent,
                        onMarkArtist = viewModel::markArtistContent
                    )
                }
            }
        }

        if (isLoadingMore) {
            item(key = "loading_more_recent") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        color = TempoPrimary,
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.5.dp
                    )
                }
            }
        }

        // SECTION 2: Last.fm History (in SEPARATED mode)
        if (viewMode == HistoryViewMode.SEPARATED && (lastFmGroupedItems.isNotEmpty() || archiveItems.isNotEmpty())) {
            item(key = "lastfm_history_header") {
                val subtitle = if (hasArchiveData) {
                    stringResource(
                        R.string.history_archive_summary,
                        archiveTotalPlays.formatNumber(),
                        archiveTrackCount
                    )
                } else {
                    stringResource(R.string.history_lastfm_subtitle)
                }
                HistorySourceSectionHeader(
                    title = stringResource(R.string.history_lastfm_history),
                    subtitle = subtitle,
                    accentColor = GoldLight,
                    modifier = Modifier.padding(top = if (groupedItems.isNotEmpty()) 12.dp else 0.dp)
                )
            }

            lastFmGroupedItems.entries.forEach { (header, itemsList) ->
                stickyHeader(key = "lastfm_header_$header") {
                    HistoryDayHeader(
                        title = header,
                        playCount = itemsList.size,
                        isLastFmSection = true
                    )
                }

                itemsIndexed(
                    items = itemsList,
                    key = { _, item -> "lastfm_${item.id}" },
                    contentType = { _, _ -> "history_item" }
                ) { index, item ->
                    val position = groupRowPosition(index, itemsList.size)
                    SwipeToDeleteHistoryItem(
                        item = item,
                        groupHeader = header,
                        position = position,
                        onDelete = { viewModel.deleteListeningEvent(item.id) },
                        onClick = { onNavigateToTrack(item.track_id) },
                        onMarkContent = viewModel::markContent,
                        onMarkArtist = viewModel::markArtistContent
                    )
                }
            }

            if (isLoadingMoreLastFm) {
                item(key = "loading_more_lastfm") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            color = GoldDark,
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.5.dp
                        )
                    }
                }
            } else if (hasMoreLastFm && lastFmGroupedItems.isNotEmpty()) {
                item(key = "load_more_lastfm_action") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        TactileActionButton(
                            text = stringResource(R.string.history_load_more_lastfm),
                            onClick = onLoadMoreLastFm
                        )
                    }
                }
            }

            if (archiveItems.isNotEmpty()) {
                stickyHeader(key = "archive_sub_header") {
                    ArchiveDayHeader(
                        itemCount = archiveItems.size,
                        totalTracks = archiveTrackCount
                    )
                }

                itemsIndexed(
                    items = archiveItems,
                    key = { _, item -> "archive_sep_${item.archiveId}" },
                    contentType = { _, _ -> "archive_item" }
                ) { index, archiveItem ->
                    ArchiveHistoryListItem(
                        item = archiveItem,
                        position = groupRowPosition(index, archiveItems.size)
                    )
                }
            }
        }

        // UNIFIED MODE: Archive section at bottom
        if (viewMode == HistoryViewMode.UNIFIED && archiveItems.isNotEmpty()) {
            stickyHeader(key = "archive_header") {
                ArchiveDayHeader(
                    itemCount = archiveItems.size,
                    totalTracks = archiveTrackCount
                )
            }

            itemsIndexed(
                items = archiveItems,
                key = { _, item -> "archive_uni_${item.archiveId}" },
                contentType = { _, _ -> "archive_item" }
            ) { index, archiveItem ->
                ArchiveHistoryListItem(
                    item = archiveItem,
                    position = groupRowPosition(index, archiveItems.size)
                )
            }
        }
    }
}

@Composable
private fun HistorySourceSectionHeader(
    title: String,
    subtitle: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(accentColor)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            modifier = Modifier.padding(start = 15.dp)
        )
    }
}

@Composable
private fun HistoryDayHeader(
    title: String,
    playCount: Int,
    isLastFmSection: Boolean = false
) {
    val accentColor = if (isLastFmSection) GoldLight else TempoPrimary
    val isToday = title == "Today"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF0C1010))
            .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            modifier = Modifier.weight(1f)
        ) {
            if (isToday || isLastFmSection) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(accentColor)
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (isLastFmSection) GoldLight else TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        Text(
            text = pluralStringResource(R.plurals.history_day_plays, playCount, playCount),
            style = MaterialTheme.typography.labelSmall,
            color = TextTertiary,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun ArchiveDayHeader(
    itemCount: Int,
    totalTracks: Int
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF0C1010))
            .padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(GoldLight)
            )
            Text(
                text = stringResource(R.string.history_from_archive),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = GoldLight
            )
        }

        Text(
            text = stringResource(R.string.history_archive_showing_count, itemCount, totalTracks),
            style = MaterialTheme.typography.labelSmall,
            color = TextTertiary,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun HistoryGroupRowContainer(
    position: GroupRowPosition,
    fillBrush: Brush = GroupCardFillBrush,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = remember(position) { groupRowShape(position) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(fillBrush, shape)
            .drawBehind {
                val strokeWidth = 0.8.dp.toPx()
                val half = strokeWidth / 2f
                val r = GroupCornerRadius.toPx()
                val w = size.width
                val h = size.height
                val borderColor = GlassBorderSoft

                when (position) {
                    GroupRowPosition.SINGLE -> {
                        drawRoundRect(
                            color = borderColor,
                            topLeft = androidx.compose.ui.geometry.Offset(half, half),
                            size = androidx.compose.ui.geometry.Size(w - strokeWidth, h - strokeWidth),
                            cornerRadius = CornerRadius(r, r),
                            style = Stroke(width = strokeWidth)
                        )
                    }
                    GroupRowPosition.FIRST -> {
                        val path = Path().apply {
                            moveTo(half, h)
                            lineTo(half, r)
                            arcTo(Rect(half, half, 2 * r - half, 2 * r - half), 180f, 90f, false)
                            lineTo(w - r, half)
                            arcTo(Rect(w - 2 * r + half, half, w - half, 2 * r - half), 270f, 90f, false)
                            lineTo(w - half, h)
                        }
                        drawPath(path, color = borderColor, style = Stroke(width = strokeWidth))
                    }
                    GroupRowPosition.MIDDLE -> {
                        drawLine(
                            color = borderColor,
                            start = androidx.compose.ui.geometry.Offset(half, 0f),
                            end = androidx.compose.ui.geometry.Offset(half, h),
                            strokeWidth = strokeWidth
                        )
                        drawLine(
                            color = borderColor,
                            start = androidx.compose.ui.geometry.Offset(w - half, 0f),
                            end = androidx.compose.ui.geometry.Offset(w - half, h),
                            strokeWidth = strokeWidth
                        )
                    }
                    GroupRowPosition.LAST -> {
                        val path = Path().apply {
                            moveTo(half, 0f)
                            lineTo(half, h - r)
                            arcTo(Rect(half, h - 2 * r + half, 2 * r - half, h - half), 180f, -90f, false)
                            lineTo(w - r, h - half)
                            arcTo(Rect(w - 2 * r + half, h - 2 * r + half, w - half, h - half), 90f, -90f, false)
                            lineTo(w - half, 0f)
                        }
                        drawPath(path, color = borderColor, style = Stroke(width = strokeWidth))
                    }
                }
            }
    ) {
        content()
        if (!position.isLast) {
            HorizontalDivider(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 76.dp, end = 16.dp),
                thickness = 0.6.dp,
                color = GlassBorderSoft
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeToDeleteHistoryItem(
    item: HistoryItem,
    groupHeader: String,
    position: GroupRowPosition,
    onDelete: () -> Unit,
    onClick: () -> Unit,
    onMarkContent: ((Long, String, Boolean) -> Unit)? = null,
    onMarkArtist: ((Long, String, Boolean) -> Unit)? = null
) {
    var showDeleteDialog by remember(item.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val shape = remember(position) { groupRowShape(position) }

    val dismissState = key(item.id) {
        rememberSwipeToDismissBoxState()
    }

    LaunchedEffect(dismissState.currentValue) {
        if (dismissState.currentValue == SwipeToDismissBoxValue.EndToStart) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            showDeleteDialog = true
        }
    }

    if (showDeleteDialog) {
        Dialog(onDismissRequest = {
            showDeleteDialog = false
            scope.launch { dismissState.snapTo(SwipeToDismissBoxValue.Settled) }
        }) {
            TempoDialogSurface {
                TempoDialogIcon(
                    icon = TempoIcons.Trash,
                    tint = TempoError,
                    size = 48
                )
                Spacer(modifier = Modifier.height(16.dp))
                TempoDialogTitle(text = stringResource(R.string.history_delete_dialog_title))
                Spacer(modifier = Modifier.height(8.dp))
                TempoDialogBody(text = stringResource(R.string.history_delete_dialog_message, item.title))
                Spacer(modifier = Modifier.height(24.dp))
                TempoDialogDangerButton(
                    text = stringResource(R.string.history_delete_button),
                    onClick = {
                        showDeleteDialog = false
                        onDelete()
                    },
                    icon = TempoIcons.Trash
                )
                Spacer(modifier = Modifier.height(8.dp))
                TempoDialogSecondaryButton(
                    text = stringResource(R.string.common_cancel),
                    onClick = {
                        showDeleteDialog = false
                        scope.launch { dismissState.snapTo(SwipeToDismissBoxValue.Settled) }
                    }
                )
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = if (position.isLast) 10.dp else 0.dp)
    ) {
        SwipeToDismissBox(
            state = dismissState,
            modifier = Modifier.clip(shape),
            backgroundContent = {
                val isDismissing = dismissState.targetValue == SwipeToDismissBoxValue.EndToStart ||
                    dismissState.currentValue == SwipeToDismissBoxValue.EndToStart

                if (isDismissing) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(shape)
                            .background(
                                Brush.horizontalGradient(
                                    listOf(
                                        Color.Transparent,
                                        TempoErrorDeep.copy(alpha = 0.65f),
                                        TempoError.copy(alpha = 0.95f)
                                    )
                                )
                            ),
                        contentAlignment = Alignment.CenterEnd
                    ) {
                        Icon(
                            imageVector = TempoIcons.Trash,
                            contentDescription = stringResource(R.string.history_delete_button),
                            tint = Color.White,
                            modifier = Modifier
                                .padding(end = 22.dp)
                                .size(20.dp)
                        )
                    }
                }
            },
            enableDismissFromStartToEnd = false,
            enableDismissFromEndToStart = true
        ) {
            HistoryGroupRowContainer(position = position) {
                HistoryRowContent(
                    item = item,
                    groupHeader = groupHeader,
                    onClick = onClick,
                    onDeleteClick = { showDeleteDialog = true },
                    onMarkContent = { type, delete -> onMarkContent?.invoke(item.track_id, type, delete) },
                    onMarkArtist = { type, delete -> onMarkArtist?.invoke(item.track_id, type, delete) }
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HistoryRowContent(
    item: HistoryItem,
    groupHeader: String,
    onClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onMarkContent: ((String, Boolean) -> Unit)? = null,
    onMarkArtist: ((String, Boolean) -> Unit)? = null
) {
    var showMenu by remember { mutableStateOf(false) }
    val walkthroughController = LocalWalkthroughController.current
    val haptics = LocalHapticFeedback.current

    val badgeSpec: Pair<String, Color>? = when {
        item.content_type == "PODCAST" -> stringResource(R.string.history_tag_podcast) to TempoCyan
        item.content_type == "AUDIOBOOK" -> stringResource(R.string.history_tag_audiobook) to GoldenAmber
        item.source.startsWith("desktop:") -> stringResource(R.string.history_tag_desktop) to InsightMood
        item.completionPercentage < 30 && item.source != "fm.last.import" ->
            stringResource(R.string.history_tag_skipped) to TextSecondary
        else -> null
    }

    Box(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = {
                        walkthroughController.dismiss()
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onClick()
                    },
                    onLongClick = {
                        walkthroughController.dismiss()
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        showMenu = true
                    }
                )
                .padding(start = 14.dp, end = 4.dp, top = 11.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .border(0.5.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                val artFallback: @Composable () -> Unit = {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(TempoDarkSurfaceSunken),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = when (item.content_type) {
                                "PODCAST" -> TempoIcons.Podcast
                                "AUDIOBOOK" -> TempoIcons.Audiobook
                                else -> Icons.Rounded.MusicNote
                            },
                            contentDescription = null,
                            tint = TextTertiary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                if (item.album_art_url.isNullOrBlank()) {
                    artFallback()
                } else {
                    artFallback()
                    CachedAsyncImage(
                        imageUrl = item.album_art_url,
                        contentDescription = "Album art for ${item.title}",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                        targetSizeDp = 48,
                        placeholder = artFallback,
                        error = artFallback
                    )
                }
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(2.dp))

                Text(
                    text = item.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(10.dp))

            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = formatHistoryTimestamp(item.timestamp, groupHeader),
                    style = MaterialTheme.typography.labelSmall,
                    color = TextTertiary,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )

                if (badgeSpec != null) {
                    Spacer(modifier = Modifier.height(3.dp))
                    val (label, color) = badgeSpec
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(color.copy(alpha = 0.12f))
                            .border(0.6.dp, color.copy(alpha = 0.28f), RoundedCornerShape(5.dp))
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = color,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
            }

            Box {
                IconButton(
                    onClick = {
                        walkthroughController.dismiss()
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        showMenu = true
                    },
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = stringResource(R.string.history_more_options),
                        tint = TextTertiary,
                        modifier = Modifier.size(18.dp)
                    )
                }

                TempoDropdownMenu(
                    expanded = showMenu,
                    onDismissRequest = { showMenu = false }
                ) {
                    TempoMenuKicker(text = stringResource(R.string.tracking_always_music))
                    TempoDropdownMenuItem(
                        title = stringResource(R.string.history_always_music_track),
                        leadingIcon = Icons.Rounded.MusicNote,
                        leadingIconTint = TempoPrimary,
                        onClick = {
                            onMarkContent?.invoke("ALWAYS_MUSIC", false)
                            showMenu = false
                        }
                    )
                    TempoDropdownMenuItem(
                        title = stringResource(R.string.history_always_music_artist, item.artist),
                        leadingIcon = Icons.Rounded.MusicNote,
                        leadingIconTint = TempoPrimary,
                        enabled = !ArtistParser.isUnknownArtist(item.artist),
                        onClick = {
                            onMarkArtist?.invoke("ALWAYS_MUSIC", false)
                            showMenu = false
                        }
                    )

                    TempoMenuDivider()

                    TempoMenuKicker(text = stringResource(R.string.history_block_track))
                    TempoDropdownMenuItem(
                        title = stringResource(R.string.history_its_a_podcast),
                        subtitle = stringResource(R.string.history_remove_and_block),
                        leadingIcon = TempoIcons.Podcast,
                        leadingIconTint = TempoCyan,
                        onClick = {
                            onMarkContent?.invoke("PODCAST", true)
                            showMenu = false
                        }
                    )
                    TempoDropdownMenuItem(
                        title = stringResource(R.string.history_its_an_audiobook),
                        subtitle = stringResource(R.string.history_remove_and_block),
                        leadingIcon = TempoIcons.Audiobook,
                        leadingIconTint = GoldenAmber,
                        onClick = {
                            onMarkContent?.invoke("AUDIOBOOK", true)
                            showMenu = false
                        }
                    )
                    TempoDropdownMenuItem(
                        title = stringResource(R.string.history_video_non_music_track),
                        subtitle = stringResource(R.string.history_video_non_music_track_description),
                        leadingIcon = Icons.Default.PlayCircle,
                        leadingIconTint = TempoError,
                        isDestructive = true,
                        onClick = {
                            onMarkContent?.invoke("NON_MUSIC", true)
                            showMenu = false
                        }
                    )

                    TempoMenuDivider()

                    TempoMenuKicker(
                        text = stringResource(R.string.history_block_entire_artist),
                        color = TempoError.copy(alpha = 0.8f)
                    )
                    TempoDropdownMenuItem(
                        title = stringResource(R.string.history_artist_is_podcast, item.artist),
                        subtitle = stringResource(R.string.history_remove_all_from_source),
                        leadingIcon = TempoIcons.Podcast,
                        leadingIconTint = TempoError,
                        isDestructive = true,
                        onClick = {
                            onMarkArtist?.invoke("PODCAST", true)
                            showMenu = false
                        }
                    )
                    TempoDropdownMenuItem(
                        title = stringResource(R.string.history_artist_is_audiobook, item.artist),
                        subtitle = stringResource(R.string.history_remove_all_from_source),
                        leadingIcon = TempoIcons.Audiobook,
                        leadingIconTint = TempoError,
                        isDestructive = true,
                        onClick = {
                            onMarkArtist?.invoke("AUDIOBOOK", true)
                            showMenu = false
                        }
                    )
                    TempoDropdownMenuItem(
                        title = stringResource(R.string.history_video_non_music_artist, item.artist),
                        subtitle = stringResource(R.string.history_video_non_music_artist_description),
                        leadingIcon = Icons.Default.Close,
                        leadingIconTint = TempoError,
                        isDestructive = true,
                        onClick = {
                            onMarkArtist?.invoke("NON_MUSIC", true)
                            showMenu = false
                        }
                    )

                    TempoMenuDivider()

                    TempoDropdownMenuItem(
                        title = stringResource(R.string.history_delete_button),
                        leadingIcon = TempoIcons.Trash,
                        leadingIconTint = TempoError,
                        isDestructive = true,
                        onClick = {
                            showMenu = false
                            onDeleteClick()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun ArchiveHistoryListItem(
    item: ArchiveHistoryItem,
    position: GroupRowPosition
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = if (position.isLast) 10.dp else 0.dp)
    ) {
        HistoryGroupRowContainer(
            position = position,
            fillBrush = ArchiveCardFillBrush
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 11.dp)
            ) {
                CachedAsyncImage(
                    imageUrl = item.albumArtUrl,
                    contentDescription = "Album art for ${item.trackTitle}",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .border(0.5.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(10.dp)),
                    targetSizeDp = 48,
                    placeholder = {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(TempoDarkSurfaceSunken),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Album,
                                contentDescription = null,
                                tint = TextTertiary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                )

                Spacer(modifier = Modifier.width(14.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.trackTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = item.artistName,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(10.dp))

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(GoldDark.copy(alpha = 0.12f))
                        .border(0.8.dp, GoldDark.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = pluralStringResource(R.plurals.history_archive_track_plays, item.playCount, item.playCount),
                        style = MaterialTheme.typography.labelSmall,
                        color = GoldLight,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryLoadingSkeleton() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    ) {
        repeat(2) { groupIndex ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                HistorySkeletonBlock(modifier = Modifier.size(width = 76.dp, height = 14.dp), cornerRadius = 6.dp)
                HistorySkeletonBlock(modifier = Modifier.size(width = 48.dp, height = 12.dp), cornerRadius = 6.dp)
            }

            val rowCount = if (groupIndex == 0) 4 else 3
            repeat(rowCount) { rowIndex ->
                val position = groupRowPosition(rowIndex, rowCount)
                HistoryGroupRowContainer(position = position) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        HistorySkeletonBlock(modifier = Modifier.size(48.dp), cornerRadius = 10.dp)
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            HistorySkeletonBlock(
                                modifier = Modifier
                                    .fillMaxWidth(0.65f)
                                    .height(14.dp),
                                cornerRadius = 6.dp
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            HistorySkeletonBlock(
                                modifier = Modifier
                                    .fillMaxWidth(0.40f)
                                    .height(12.dp),
                                cornerRadius = 5.dp
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        HistorySkeletonBlock(modifier = Modifier.size(width = 40.dp, height = 12.dp), cornerRadius = 5.dp)
                    }
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

@Composable
private fun HistorySkeletonBlock(modifier: Modifier, cornerRadius: Dp) {
    val reducedMotion = rememberReducedMotion()
    val pulse = rememberInfiniteTransition(label = "historySkeleton").animateFloat(
        initialValue = 0.40f,
        targetValue = 0.85f,
        animationSpec = infiniteRepeatable(
            tween(900, easing = FastOutSlowInEasing),
            RepeatMode.Reverse,
        ),
        label = "historySkeletonAlpha",
    )
    Box(
        modifier
            .graphicsLayer { alpha = if (reducedMotion) 0.65f else pulse.value }
            .clip(RoundedCornerShape(cornerRadius))
            .background(GlassFrostMedium)
            .border(0.8.dp, GlassBorderSoft, RoundedCornerShape(cornerRadius))
    )
}

private fun Long.formatNumber(): String {
    return when {
        this >= 1_000_000 -> String.format(Locale.US, "%.1fM", this / 1_000_000.0)
        this >= 1_000 -> String.format(Locale.US, "%.1fK", this / 1_000.0)
        else -> this.toString()
    }
}

private fun formatHistoryTimestamp(timestamp: Long, groupHeader: String): String {
    val time = Instant.ofEpochMilli(timestamp)
    if (groupHeader == "Today") {
        val now = Instant.now()
        val diff = ChronoUnit.MINUTES.between(time, now)
        return when {
            diff < 1 -> "Just now"
            diff < 60 -> "${diff}m ago"
            diff < 24 * 60 -> "${diff / 60}h ago"
            else -> time.atZone(ZoneId.systemDefault()).toLocalTime().format(ShortTimeFormatter)
        }
    }
    return time.atZone(ZoneId.systemDefault()).toLocalTime().format(ShortTimeFormatter)
}
