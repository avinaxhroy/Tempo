package me.avinas.tempo.ui.stats

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.avinas.tempo.data.repository.RefreshCoordinator
import me.avinas.tempo.data.repository.SortBy
import me.avinas.tempo.data.repository.StatsRepository
import me.avinas.tempo.data.stats.StatItem
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.data.stats.TopAlbum
import me.avinas.tempo.data.stats.TopArtist
import me.avinas.tempo.data.stats.TopTrack
import javax.inject.Inject

@OptIn(FlowPreview::class)
@HiltViewModel
class StatsViewModel
    @Inject
    constructor(
        private val statsRepository: StatsRepository,
        private val refreshCoordinator: RefreshCoordinator,
        private val periodStore: me.avinas.tempo.ui.navigation.SelectedPeriodStore = me.avinas.tempo.ui.navigation.SelectedPeriodStore(),
    ) : ViewModel() {
        private val _uiState = MutableStateFlow(StatsUiState())
        val uiState: StateFlow<StatsUiState> = _uiState.asStateFlow()

        // Refresh trigger to force data reload with debounce
        private val refreshTrigger = MutableStateFlow(0L)

        // Track last loaded analytics time range to skip redundant reloads
        // Analytics is time-range dependent, not tab-dependent
        private var lastAnalyticsTimeRange: TimeRange? = null
        private var loadJob: Job? = null

        init {
            _uiState.update { it.copy(selectedTimeRange = periodStore.period.value) }
            loadJob = loadData()
            observeDataChanges()
            viewModelScope.launch {
                // Home changed the shared period: follow it.
                periodStore.period.collect { range ->
                    if (range != _uiState.value.selectedTimeRange && _uiState.value.selectedTimeRange in me.avinas.tempo.ui.navigation.SelectedPeriodStore.SHARED) {
                        onTimeRangeSelected(range)
                    }
                }
            }
        }

        private fun observeDataChanges() {
            viewModelScope.launch {
                // Observe listening overview changes - this triggers when new events are added
                statsRepository
                    .observeListeningOverview(_uiState.value.selectedTimeRange, withLeeway = false)
                    .collect { _ ->
                        // Force refresh when new listening events are detected
                        refreshTrigger.value = System.currentTimeMillis()
                    }
            }

            viewModelScope.launch {
                // Observe metadata updates - this triggers when content is marked as podcast/audiobook
                // or when track metadata is enriched
                statsRepository
                    .observeMetadataUpdates()
                    .collect {
                        // Force refresh when metadata changes (e.g., content marked as podcast)
                        refreshTrigger.value = System.currentTimeMillis()
                    }
            }

            // Listen for new track events from MusicTrackingService
            viewModelScope.launch {
                refreshCoordinator.refreshEvents.collect {
                    refreshTrigger.value = System.currentTimeMillis()
                }
            }

            // React to refresh triggers with debounce to prevent excessive refreshes
            viewModelScope.launch {
                refreshTrigger
                    .filter { it > 0 }
                    .debounce(500) // Wait 500ms before triggering refresh
                    .distinctUntilChanged()
                    .collect { _ ->
                        // Invalidate cache and reload data
                        statsRepository.invalidateCache(_uiState.value.selectedTimeRange)
                        loadJob?.cancel()
                        loadJob = loadData()
                    }
            }
        }

        fun onTabSelected(tab: StatsTab) {
            if (_uiState.value.selectedTab == tab && _uiState.value.items.isNotEmpty() && _uiState.value.error == null) return
            searchJob?.cancel()
            loadJob?.cancel()
            _uiState.update { it.copy(selectedTab = tab, isLoading = true, error = null, page = 0, hasMore = true) }
            loadJob = loadData()
        }

        fun onTimeRangeSelected(timeRange: TimeRange) {
            periodStore.select(timeRange)
            if (_uiState.value.selectedTimeRange == timeRange && _uiState.value.items.isNotEmpty() && _uiState.value.error == null) return
            searchJob?.cancel()
            loadJob?.cancel()
            _uiState.update { it.copy(selectedTimeRange = timeRange, isLoading = true, error = null, page = 0, hasMore = true) }
            loadJob = loadData()
        }

        fun applyPendingFilter(timeRange: TimeRange) {
            searchJob?.cancel()
            loadJob?.cancel()
            statsRepository.invalidateCache(timeRange)
            lastAnalyticsTimeRange = null
            _uiState.update {
                it.copy(
                    selectedTimeRange = timeRange,
                    searchQuery = "",
                    items = emptyList(),
                    isLoading = true,
                    error = null,
                    page = 0,
                    hasMore = true,
                )
            }
            loadJob = loadData()
        }

        fun onSortBySelected(sortBy: SortBy) {
            if (_uiState.value.selectedSortBy == sortBy && _uiState.value.items.isNotEmpty() && _uiState.value.error == null) return
            searchJob?.cancel()
            loadJob?.cancel()
            _uiState.update { it.copy(selectedSortBy = sortBy, isLoading = true, error = null, page = 0, hasMore = true) }
            loadJob = loadData()
        }

        // Search state: debounced query that live-filters the current ranking.
        // While active, results come from searchTop* (global ranks, capped) and
        // pagination is disabled — search results are a bounded, complete set.
        private var searchJob: Job? = null

        fun onSearchQueryChanged(query: String) {
            _uiState.update { it.copy(searchQuery = query) }
            searchJob?.cancel()
            searchJob =
                viewModelScope.launch {
                    delay(300) // Debounce keystrokes
                    loadJob?.cancel()
                    _uiState.update { it.copy(isLoading = true, error = null, page = 0, hasMore = false) }
                    loadJob = loadData()
                }
        }

        fun loadMore() {
            val state = _uiState.value
            if (state.isLoading || state.isLoadingMore || !state.hasMore) return
            if (state.searchQuery.isNotBlank()) return // Search results are not paginated
            _uiState.update { it.copy(isLoadingMore = true) }
            loadData(isLoadMore = true)
        }

        /** Retries loading stats data after a failure. */
        fun retry() {
            searchJob?.cancel()
            loadJob?.cancel()
            _uiState.update { it.copy(error = null, isLoading = true, items = emptyList(), page = 0, hasMore = true) }
            loadJob = loadData()
        }

        private fun loadData(isLoadMore: Boolean = false): Job =
            viewModelScope.launch {
                try {
                    val currentState = _uiState.value
                    val page = if (isLoadMore) currentState.page + 1 else 0
                    val timeRange = currentState.selectedTimeRange
                    val sortBy = currentState.selectedSortBy
                    val searchQuery = currentState.searchQuery.takeIf { it.isNotBlank() }

                    val (result, hasMore) =
                        if (searchQuery != null) {
                            // Search mode: matches with global ranks, capped, no pagination
                            val matches =
                                when (currentState.selectedTab) {
                                    StatsTab.TOP_SONGS -> statsRepository.searchTopTracks(timeRange, sortBy, searchQuery, withLeeway = false)
                                    StatsTab.TOP_ARTISTS -> statsRepository.searchTopArtists(timeRange, sortBy, searchQuery, withLeeway = false)
                                    StatsTab.TOP_ALBUMS -> statsRepository.searchTopAlbums(timeRange, sortBy, searchQuery, withLeeway = false)
                                }
                            matches to false
                        } else {
                            when (currentState.selectedTab) {
                                StatsTab.TOP_SONGS -> {
                                    val res = statsRepository.getTopTracks(timeRange, sortBy, page, withLeeway = false)
                                    res.items to res.hasMore
                                }

                                StatsTab.TOP_ARTISTS -> {
                                    val res = statsRepository.getTopArtists(timeRange, sortBy, page, withLeeway = false)
                                    res.items to res.hasMore
                                }

                                StatsTab.TOP_ALBUMS -> {
                                    val res = statsRepository.getTopAlbums(timeRange, sortBy, page, withLeeway = false)
                                    res.items to res.hasMore
                                }
                            }
                        }

                    _uiState.update { state ->
                        val newItems =
                            if (isLoadMore) {
                                (state.items + result).distinctBy { item ->
                                    when (item) {
                                        is TopTrack -> "track_${item.trackId}"
                                        is TopArtist -> "artist_${item.artistId ?: item.artist}"
                                        is TopAlbum -> "album_${item.album}_${item.artist}"
                                    }
                                }
                            } else {
                                result
                            }
                        state.copy(
                            items = newItems,
                            isLoading = false,
                            isLoadingMore = false,
                            page = page,
                            hasMore = hasMore,
                            error = null,
                        )
                    }

                    // Fetch listening overview only if time range changed (needed for share dialog)
                    if (page == 0 && timeRange != lastAnalyticsTimeRange) {
                        lastAnalyticsTimeRange = timeRange
                        loadAnalyticsData(timeRange)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isLoadingMore = false,
                            error = e.message?.takeIf { msg -> msg.isNotBlank() } ?: "load_failed",
                        )
                    }
                }
            }

        private suspend fun loadAnalyticsData(timeRange: TimeRange) {
            try {
                val overview = statsRepository.getListeningOverview(timeRange, withLeeway = false)
                _uiState.update {
                    it.copy(
                        analyticsData =
                            AnalyticsUiData(
                                overview = overview,
                                hourlyDistribution = emptyList(),
                                insightCards = emptyList(),
                            ),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Non-fatal if overview loading fails
            }
        }

        /** Pull-to-refresh handler. */
        suspend fun refresh() {
            _uiState.update { it.copy(isRefreshing = true, error = null) }
            val startTime = System.currentTimeMillis()
            try {
                statsRepository.invalidateCache()
                lastAnalyticsTimeRange = null // Force analytics reload on manual refresh
                // Fetch data directly (inline, awaitable) without wiping current items or showing dual spinners
                fetchDataForRefresh()
            } finally {
                withContext(NonCancellable) {
                    // Keep spinner visible for at least 600ms to prevent flicker
                    val elapsed = System.currentTimeMillis() - startTime
                    if (elapsed < 600) delay(600 - elapsed)
                    _uiState.update { it.copy(isRefreshing = false) }
                }
            }
        }

        /** Awaitable version of data loading used by pull-to-refresh. */
        private suspend fun fetchDataForRefresh() {
            try {
                val currentState = _uiState.value
                val timeRange = currentState.selectedTimeRange
                val sortBy = currentState.selectedSortBy
                val searchQuery = currentState.searchQuery.takeIf { it.isNotBlank() }

                val (result, hasMore) =
                    if (searchQuery != null) {
                        val matches =
                            when (currentState.selectedTab) {
                                StatsTab.TOP_SONGS -> statsRepository.searchTopTracks(timeRange, sortBy, searchQuery, withLeeway = false)
                                StatsTab.TOP_ARTISTS -> statsRepository.searchTopArtists(timeRange, sortBy, searchQuery, withLeeway = false)
                                StatsTab.TOP_ALBUMS -> statsRepository.searchTopAlbums(timeRange, sortBy, searchQuery, withLeeway = false)
                            }
                        matches to false
                    } else {
                        when (currentState.selectedTab) {
                            StatsTab.TOP_SONGS -> {
                                val res = statsRepository.getTopTracks(timeRange, sortBy, 0, withLeeway = false)
                                res.items to res.hasMore
                            }

                            StatsTab.TOP_ARTISTS -> {
                                val res = statsRepository.getTopArtists(timeRange, sortBy, 0, withLeeway = false)
                                res.items to res.hasMore
                            }

                            StatsTab.TOP_ALBUMS -> {
                                val res = statsRepository.getTopAlbums(timeRange, sortBy, 0, withLeeway = false)
                                res.items to res.hasMore
                            }
                        }
                    }

                _uiState.update { state ->
                    state.copy(
                        items = result,
                        isLoading = false,
                        isLoadingMore = false,
                        page = 0,
                        hasMore = hasMore,
                        error = null,
                    )
                }

                lastAnalyticsTimeRange = null
                loadAnalyticsData(timeRange)
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isLoadingMore = false,
                        error = e.message?.takeIf { msg -> msg.isNotBlank() } ?: "refresh_failed",
                    )
                }
            }
        }
    }

enum class StatsTab {
    TOP_SONGS,
    TOP_ARTISTS,
    TOP_ALBUMS,
}

@Immutable
data class StatsUiState(
    val isLoading: Boolean = true,
    val isLoadingMore: Boolean = false,
    val isRefreshing: Boolean = false,
    val error: String? = null,
    val selectedTab: StatsTab = StatsTab.TOP_SONGS,
    val selectedTimeRange: TimeRange = TimeRange.THIS_WEEK,
    val selectedSortBy: SortBy = SortBy.COMBINED_SCORE, // Default to combined score
    val items: List<StatItem> = emptyList(), // Can be TopTrack, TopArtist, or TopAlbum
    val searchQuery: String = "",
    val page: Int = 0,
    val hasMore: Boolean = true,
    val analyticsData: AnalyticsUiData? = null,
)

@Immutable
data class AnalyticsUiData(
    val overview: me.avinas.tempo.data.stats.ListeningOverview,
    val hourlyDistribution: List<me.avinas.tempo.data.stats.HourlyDistribution>,
    val insightCards: List<me.avinas.tempo.data.stats.InsightCardData>,
)
