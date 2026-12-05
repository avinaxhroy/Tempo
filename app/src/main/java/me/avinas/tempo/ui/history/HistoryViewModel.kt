package me.avinas.tempo.ui.history

import me.avinas.tempo.data.local.entities.ListeningEvent
import me.avinas.tempo.data.local.entities.ManualContentMark
import me.avinas.tempo.data.local.entities.ManualContentRuleResolver
import me.avinas.tempo.data.local.entities.Track
import me.avinas.tempo.data.local.entities.UserPreferences
import me.avinas.tempo.data.local.DatabaseTransactionRunner
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import me.avinas.tempo.data.local.dao.HistoryItem
import me.avinas.tempo.data.local.dao.LastFmImportMetadataDao
import me.avinas.tempo.data.local.dao.ScrobbleArchiveDao
import me.avinas.tempo.data.local.entities.ScrobbleArchive
import me.avinas.tempo.data.repository.ListeningRepository
import me.avinas.tempo.data.repository.RefreshCoordinator
import me.avinas.tempo.data.repository.StatsRepository
import me.avinas.tempo.data.repository.TrackRepository
import me.avinas.tempo.data.stats.TimeRange
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.Immutable
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import me.avinas.tempo.data.analytics.AnalyticsTracker
import me.avinas.tempo.data.analytics.FeatureFirstUsed
import me.avinas.tempo.data.analytics.TempoFeature
import java.util.Locale

private val GroupDateFormatter = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.getDefault())
private const val ARCHIVE_PAGE_SIZE = 50

enum class HistoryTimeRange {
    ALL_TIME,
    LAST_7_DAYS,
    LAST_30_DAYS;

    fun computeStartTime(nowMillis: Long = System.currentTimeMillis()): Long? = when (this) {
        ALL_TIME -> null
        LAST_7_DAYS -> nowMillis - 7L * 24 * 60 * 60 * 1000L
        LAST_30_DAYS -> nowMillis - 30L * 24 * 60 * 60 * 1000L
    }
}

sealed interface HistoryDayKey {
    data object Today : HistoryDayKey
    data object Yesterday : HistoryDayKey
    data class Date(val formatted: String) : HistoryDayKey
}

private data class CorrectionUndoSnapshot(
    val insertedMark: ManualContentMark,
    val replacedMarks: List<ManualContentMark>,
    val previousTracks: List<Track>,
    val deletedEvents: List<ListeningEvent>,
    val previousPrefs: UserPreferences,
)

/**
 * History view mode - controls what data is shown.
 */
enum class HistoryViewMode {
    /**
     * Unified mode: Shows all listening events combined chronologically.
     * This is the default when no Last.fm import exists.
     */
    UNIFIED,
    
    /**
     * Separated mode: Shows two sections:
     * 1. "Recent Activity" - Live tracking (Spotify/notifications, source != fm.last.import)
     * 2. "Last.fm History" - Imported history (source == fm.last.import + archive)
     * This is the default when Last.fm import exists.
     */
    SEPARATED
}

/**
 * Represents an archived scrobble expanded for display in history.
 * Archive stores compressed timestamps, so we expand them for timeline display.
 */
data class ArchiveHistoryItem(
    val archiveId: Long,
    val timestamp: Long,
    val trackTitle: String,
    val artistName: String,
    val albumName: String?,
    val albumArtUrl: String?,
    val playCount: Int, // Total plays of this track in archive
    val isFromArchive: Boolean = true
)

@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val statsRepository: StatsRepository,
    private val listeningRepository: ListeningRepository,
    private val trackRepository: TrackRepository,
    private val manualContentMarkDao: me.avinas.tempo.data.local.dao.ManualContentMarkDao,
    private val userPreferencesDao: me.avinas.tempo.data.local.dao.UserPreferencesDao,
    private val lastFmImportMetadataDao: LastFmImportMetadataDao,
    private val scrobbleArchiveDao: ScrobbleArchiveDao,
    private val refreshCoordinator: RefreshCoordinator,
    private val tracker: AnalyticsTracker,
    private val transactionRunner: DatabaseTransactionRunner,
) : ViewModel() {

    private val _uiState = MutableStateFlow(HistoryUiState())
    val uiState: StateFlow<HistoryUiState> = _uiState.asStateFlow()

    private var searchJob: kotlinx.coroutines.Job? = null
    private var lastCorrectionUndo: CorrectionUndoSnapshot? = null

    // Cached import boundary (calculated once on init)
    private var importBoundaryTimestamp: Long? = null
    private var hasLastFmImport: Boolean = false

    init {
        initializeViewMode()
        observeDataChanges()
        observeRefreshEvents()
    }
    
    /**
     * Initialize view mode based on import status.
     * If user has Last.fm import, use SEPARATED mode with two sections.
     * Otherwise, use UNIFIED mode showing all history together.
     */
    private fun initializeViewMode() {
        viewModelScope.launch {
            // Check for completed Last.fm import
            val lastImport = lastFmImportMetadataDao.getLatestCompleted()
            
            if (lastImport != null) {
                hasLastFmImport = true
                importBoundaryTimestamp = lastImport.importStartedAt
                
                // Check archive size for UI hints
                val archiveCount = scrobbleArchiveDao.getTotalCount()
                val archivePlays = scrobbleArchiveDao.getTotalPlayCount()
                
                _uiState.update { it.copy(
                    viewMode = HistoryViewMode.SEPARATED,
                    hasArchiveData = archiveCount > 0,
                    archiveTrackCount = archiveCount,
                    archiveTotalPlays = archivePlays,
                    recentBoundaryDate = importBoundaryTimestamp
                ) }
                
                Log.d(TAG, "Last.fm import found. Using SEPARATED mode. " +
                        "Archive: $archiveCount tracks, $archivePlays plays")
            } else {
                // No import - use unified mode
                hasLastFmImport = false
                importBoundaryTimestamp = null
                _uiState.update { it.copy(
                    viewMode = HistoryViewMode.UNIFIED,
                    hasArchiveData = false
                ) }
            }
            
            loadHistory()
        }
    }
    
    private fun observeDataChanges() {
        viewModelScope.launch {
            // The overview's *value* was never used here — only its emissions, as a "rows changed"
            // signal. Collecting the overview made every write pay a full ALL_TIME aggregate
            // (five-table aggregates + a scan of every event ever). The bounded trigger flow has the
            // same Room invalidation semantics for a single index-served row read.
            listeningRepository.recentEvents(1)
                .collect { _ ->
                    // Refresh history when new listening events are added
                    // Only refresh if we are on the first page to avoid jumping
                    // Also skip if we're in the middle of a delete operation to prevent
                    // overwriting optimistic UI updates
                    if (_uiState.value.page == 0 && !suppressObserverRefresh) {
                        loadHistory()
                    }
                }
        }
    }
    
    /**
     * Listen for "new track recorded" events from MusicTrackingService.
     */
    @OptIn(kotlinx.coroutines.FlowPreview::class)
    private fun observeRefreshEvents() {
        viewModelScope.launch {
            refreshCoordinator.refreshEvents
                .debounce(1_500)
                .collect {
                    if (_uiState.value.page == 0 && !suppressObserverRefresh) {
                        loadHistory()
                    }
                }
        }
    }
    
    /** Pull-to-refresh handler. */
    suspend fun refresh() {
        _uiState.update { it.copy(isRefreshing = true, error = null) }
        val startTime = System.currentTimeMillis()
        try {
            _uiState.update { it.copy(
                page = 0,
                rawItems = emptyList(),
                groupedItems = emptyMap(),
                lastFmItems = emptyList(),
                lastFmGroupedItems = emptyMap(),
                lastFmPage = 0,
                hasMoreLastFm = true,
                archiveItems = emptyList(),
                archivePage = 0,
                hasMoreArchive = false,
                isLoadingMoreArchive = false,
                isLoading = true
            ) }
            // Fetch data inline so we actually wait for it before clearing isRefreshing
            fetchHistoryForRefresh()
        } finally {
            // Keep spinner visible for at least 600ms to prevent flicker
            val elapsed = System.currentTimeMillis() - startTime
            if (elapsed < 600) delay(600 - elapsed)
            _uiState.update { it.copy(isRefreshing = false) }
        }
    }

    /**
     * Awaitable version of history loading used by pull-to-refresh.
     * Mirrors the logic in loadHistory() / loadLastFmHistory() but runs sequentially.
     */
    private suspend fun fetchHistoryForRefresh() {
        try {
            val currentState = _uiState.value
            val prefs = userPreferencesDao.getSync() ?: UserPreferences()
            val filterPodcasts = prefs.filterPodcasts
            val filterAudiobooks = prefs.filterAudiobooks
            val searchQuery = currentState.searchQuery.takeIf { it.isNotBlank() }
            val effectiveStartTime = currentState.timeRange.computeStartTime()

            if (currentState.viewMode == HistoryViewMode.SEPARATED && hasLastFmImport) {
                val result = statsRepository.getHistoryExcludingLastFm(
                    searchQuery = searchQuery,
                    startTime = effectiveStartTime,
                    endTime = null,
                    includeSkips = currentState.showSkips,
                    filterPodcasts = filterPodcasts,
                    filterAudiobooks = filterAudiobooks,
                    page = 0
                )
                _uiState.update { state ->
                    state.copy(
                        rawItems = result.items,
                        groupedItems = groupHistoryItems(result.items),
                        isLoading = false,
                        isLoadingMore = false,
                        error = null,
                        page = 0,
                        hasMore = result.hasMore
                    )
                }

                // Also load Last.fm section
                val lastFmResult = statsRepository.getHistoryLastFmOnly(
                    searchQuery = searchQuery,
                    startTime = effectiveStartTime,
                    endTime = null,
                    includeSkips = currentState.showSkips,
                    filterPodcasts = filterPodcasts,
                    filterAudiobooks = filterAudiobooks,
                    page = 0
                )
                val (archiveItems, hasMoreArchive) = loadArchiveItems(
                    query = searchQuery,
                    startTime = effectiveStartTime,
                    endTime = null,
                    page = 0
                )
                _uiState.update { state ->
                    state.copy(
                        lastFmItems = lastFmResult.items,
                        lastFmGroupedItems = groupHistoryItems(lastFmResult.items),
                        archiveItems = archiveItems,
                        archivePage = 0,
                        hasMoreArchive = hasMoreArchive,
                        isLoadingMoreArchive = false,
                        isLoadingMoreLastFm = false,
                        lastFmPage = 0,
                        hasMoreLastFm = lastFmResult.hasMore
                    )
                }
            } else {
                val result = statsRepository.getHistory(
                    timeRange = TimeRange.ALL_TIME,
                    searchQuery = searchQuery,
                    startTime = effectiveStartTime,
                    endTime = null,
                    includeSkips = currentState.showSkips,
                    filterPodcasts = filterPodcasts,
                    filterAudiobooks = filterAudiobooks,
                    page = 0
                )
                val (archiveItems, hasMoreArchive) = if (hasLastFmImport && currentState.hasArchiveData) {
                    loadArchiveItems(
                        query = searchQuery,
                        startTime = effectiveStartTime,
                        endTime = null,
                        page = 0
                    )
                } else {
                    emptyList<ArchiveHistoryItem>() to false
                }
                _uiState.update { state ->
                    state.copy(
                        rawItems = result.items,
                        groupedItems = groupHistoryItems(result.items),
                        archiveItems = archiveItems,
                        archivePage = 0,
                        hasMoreArchive = hasMoreArchive,
                        isLoadingMoreArchive = false,
                        isLoading = false,
                        isLoadingMore = false,
                        error = null,
                        page = 0,
                        hasMore = result.hasMore
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error during pull-to-refresh", e)
            val hasItems = hasAnyDisplayedItems(_uiState.value)
            _uiState.update { state ->
                state.copy(
                    isLoading = false,
                    isLoadingMore = false,
                    error = if (hasItems) state.error else "Something went wrong while loading your listening history.",
                    feedbackMessage = if (hasItems) "Couldn't refresh history. Please try again." else state.feedbackMessage,
                    feedbackIsError = if (hasItems) true else state.feedbackIsError,
                    canUndoLastCorrection = if (hasItems) false else state.canUndoLastCorrection
                )
            }
        }
    }

    fun onSearchQueryChanged(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            delay(500) // Debounce
            _uiState.update { it.copy(
                page = 0,
                rawItems = emptyList(),
                groupedItems = emptyMap(),
                lastFmItems = emptyList(),
                lastFmGroupedItems = emptyMap(),
                lastFmPage = 0,
                hasMoreLastFm = true,
                archiveItems = emptyList(),
                archivePage = 0,
                hasMoreArchive = false,
                isLoadingMoreArchive = false,
                isLoading = true
            ) }
            loadHistory()
        }
    }

    fun onFilterChanged(timeRange: HistoryTimeRange, showSkips: Boolean) {
        // Deliberate (the filter sheet was applied), unlike the per-keystroke search callback.
        tracker.track(FeatureFirstUsed(TempoFeature.HISTORY_FILTER))
        _uiState.update { it.copy(
            timeRange = timeRange,
            startDate = timeRange.computeStartTime(),
            endDate = null,
            showSkips = showSkips,
            page = 0,
            rawItems = emptyList(),
            groupedItems = emptyMap(),
            lastFmItems = emptyList(),
            lastFmGroupedItems = emptyMap(),
            lastFmPage = 0,
            hasMoreLastFm = true,
            archiveItems = emptyList(),
            archivePage = 0,
            hasMoreArchive = false,
            isLoadingMoreArchive = false,
            isLoading = true
        ) }
        loadHistory()
    }

    /**
     * Switch between SEPARATED and UNIFIED view modes.
     */
    fun setViewMode(mode: HistoryViewMode) {
        tracker.track(FeatureFirstUsed(TempoFeature.HISTORY_VIEW_MODE))
        if (_uiState.value.viewMode == mode) return

        _uiState.update { it.copy(
            viewMode = mode,
            page = 0,
            rawItems = emptyList(),
            groupedItems = emptyMap(),
            lastFmItems = emptyList(),
            lastFmGroupedItems = emptyMap(),
            lastFmPage = 0,
            hasMoreLastFm = true,
            archiveItems = emptyList(),
            archivePage = 0,
            hasMoreArchive = false,
            isLoadingMoreArchive = false,
            isLoading = true
        ) }
        loadHistory()
    }

    fun loadMore() {
        if (_uiState.value.isLoadingMore || !_uiState.value.hasMore) return
        _uiState.update { it.copy(isLoadingMore = true) }
        loadHistory(isLoadMore = true)
    }

    /**
     * Load more items for the Last.fm history section (separate pagination).
     */
    fun loadMoreLastFmHistory() {
        if (_uiState.value.isLoadingMoreLastFm || !_uiState.value.hasMoreLastFm) return
        _uiState.update { it.copy(isLoadingMoreLastFm = true) }
        loadLastFmHistory(isLoadMore = true)
    }

    /**
     * Load more items for the Archive history section.
     */
    fun loadMoreArchive() {
        val currentState = _uiState.value
        if (currentState.isLoadingMoreArchive || !currentState.hasMoreArchive || !hasLastFmImport) return
        _uiState.update { it.copy(isLoadingMoreArchive = true) }
        viewModelScope.launch {
            try {
                val state = _uiState.value
                val nextPage = state.archivePage + 1
                val searchQuery = state.searchQuery.takeIf { it.isNotBlank() }
                val effectiveStartTime = state.timeRange.computeStartTime()
                val (nextItems, hasMore) = loadArchiveItems(
                    query = searchQuery,
                    startTime = effectiveStartTime,
                    endTime = null,
                    page = nextPage
                )
                _uiState.update { latest ->
                    val merged = (latest.archiveItems + nextItems).distinctBy { it.archiveId }
                    latest.copy(
                        archiveItems = merged,
                        archivePage = nextPage,
                        hasMoreArchive = hasMore,
                        isLoadingMoreArchive = false
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error loading more archive history", e)
                _uiState.update {
                    it.copy(
                        isLoadingMoreArchive = false,
                        feedbackMessage = "Couldn't load more archived tracks.",
                        feedbackIsError = true,
                        canUndoLastCorrection = false
                    )
                }
            }
        }
    }

    /**
     * Main history loading function.
     * In SEPARATED mode: Loads "Recent Activity" (non-Last.fm events)
     * In UNIFIED mode: Loads all events combined (plus archive summary below)
     */
    private fun loadHistory(isLoadMore: Boolean = false) {
        viewModelScope.launch {
            try {
                val currentState = _uiState.value
                val page = if (isLoadMore) currentState.page + 1 else 0

                // Get user preferences for content filtering
                val prefs = userPreferencesDao.getSync() ?: UserPreferences()
                val filterPodcasts = prefs.filterPodcasts
                val filterAudiobooks = prefs.filterAudiobooks

                val searchQuery = currentState.searchQuery.takeIf { it.isNotBlank() }
                val effectiveStartTime = currentState.timeRange.computeStartTime()

                if (currentState.viewMode == HistoryViewMode.SEPARATED && hasLastFmImport) {
                    // SEPARATED MODE: Load only non-Last.fm events for "Recent Activity"
                    val result = statsRepository.getHistoryExcludingLastFm(
                        searchQuery = searchQuery,
                        startTime = effectiveStartTime,
                        endTime = null,
                        includeSkips = currentState.showSkips,
                        filterPodcasts = filterPodcasts,
                        filterAudiobooks = filterAudiobooks,
                        page = page
                    )

                    // Offset pagination shifts under live inserts, so page N+1 can
                    // overlap page N's tail. Dedup by id: duplicates become
                    // duplicate Lazy keys -> subcompose crash mid-fling.
                    val newItems = if (currentState.rawItems.isEmpty() || !isLoadMore)
                        result.items else (currentState.rawItems + result.items).distinctBy { it.id }

                    _uiState.update { state ->
                        val grouped = groupHistoryItems(newItems)
                        state.copy(
                            rawItems = newItems,
                            groupedItems = grouped,
                            isLoading = false,
                            isLoadingMore = false,
                            error = null,
                            page = page,
                            hasMore = result.hasMore
                        )
                    }

                    // Also load Last.fm history section if first load
                    if (!isLoadMore) {
                        loadLastFmHistory(isLoadMore = false)
                    }

                } else {
                    // UNIFIED MODE: Load all events combined
                    val result = statsRepository.getHistory(
                        timeRange = TimeRange.ALL_TIME,
                        searchQuery = searchQuery,
                        startTime = effectiveStartTime,
                        endTime = null,
                        includeSkips = currentState.showSkips,
                        filterPodcasts = filterPodcasts,
                        filterAudiobooks = filterAudiobooks,
                        page = page
                    )

                    val newItemsUnified = if (currentState.rawItems.isEmpty() || !isLoadMore)
                        result.items else (currentState.rawItems + result.items).distinctBy { it.id }

                    var archiveItems = currentState.archiveItems
                    var archivePage = currentState.archivePage
                    var hasMoreArchive = currentState.hasMoreArchive
                    if (!isLoadMore && hasLastFmImport && currentState.hasArchiveData) {
                        val (loadedArchive, moreArchive) = loadArchiveItems(
                            query = searchQuery,
                            startTime = effectiveStartTime,
                            endTime = null,
                            page = 0
                        )
                        archiveItems = loadedArchive
                        archivePage = 0
                        hasMoreArchive = moreArchive
                    }

                    _uiState.update { state ->
                        val grouped = groupHistoryItems(newItemsUnified)
                        state.copy(
                            rawItems = newItemsUnified,
                            groupedItems = grouped,
                            archiveItems = archiveItems,
                            archivePage = archivePage,
                            hasMoreArchive = hasMoreArchive,
                            isLoadingMoreArchive = false,
                            isLoading = false,
                            isLoadingMore = false,
                            error = null,
                            page = page,
                            hasMore = result.hasMore
                        )
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error loading history", e)
                val hasItems = hasAnyDisplayedItems(_uiState.value)
                _uiState.update { state ->
                    state.copy(
                        isLoading = false,
                        isLoadingMore = false,
                        error = if (hasItems) state.error else "Something went wrong while loading your listening history.",
                        feedbackMessage = if (hasItems) "Couldn't load more history. Please try again." else state.feedbackMessage,
                        feedbackIsError = if (hasItems) true else state.feedbackIsError,
                        canUndoLastCorrection = if (hasItems) false else state.canUndoLastCorrection
                    )
                }
            }
        }
    }

    /**
     * Load Last.fm history section (imported events + archive).
     * Only used in SEPARATED mode.
     */
    private fun loadLastFmHistory(isLoadMore: Boolean = false) {
        viewModelScope.launch {
            try {
                val currentState = _uiState.value
                val page = if (isLoadMore) currentState.lastFmPage + 1 else 0

                val prefs = userPreferencesDao.getSync() ?: UserPreferences()
                val filterPodcasts = prefs.filterPodcasts
                val filterAudiobooks = prefs.filterAudiobooks
                val searchQuery = currentState.searchQuery.takeIf { it.isNotBlank() }
                val effectiveStartTime = currentState.timeRange.computeStartTime()

                // Load Last.fm imported events from listening_events table
                val result = statsRepository.getHistoryLastFmOnly(
                    searchQuery = searchQuery,
                    startTime = effectiveStartTime,
                    endTime = null,
                    includeSkips = currentState.showSkips,
                    filterPodcasts = filterPodcasts,
                    filterAudiobooks = filterAudiobooks,
                    page = page
                )

                val newLastFmItems = if (currentState.lastFmItems.isEmpty() || !isLoadMore)
                    result.items else (currentState.lastFmItems + result.items).distinctBy { it.id }

                // Also load archive items (page 0)
                var archiveItems = currentState.archiveItems
                var archivePage = currentState.archivePage
                var hasMoreArchive = currentState.hasMoreArchive
                if (!isLoadMore) {
                    val (loadedArchive, moreArchive) = loadArchiveItems(
                        query = searchQuery,
                        startTime = effectiveStartTime,
                        endTime = null,
                        page = 0
                    )
                    archiveItems = loadedArchive
                    archivePage = 0
                    hasMoreArchive = moreArchive
                }

                _uiState.update { state ->
                    val groupedLastFm = groupHistoryItems(newLastFmItems)
                    state.copy(
                        lastFmItems = newLastFmItems,
                        lastFmGroupedItems = groupedLastFm,
                        archiveItems = archiveItems,
                        archivePage = archivePage,
                        hasMoreArchive = hasMoreArchive,
                        isLoadingMoreArchive = false,
                        isLoadingMoreLastFm = false,
                        lastFmPage = page,
                        hasMoreLastFm = result.hasMore
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error loading Last.fm history", e)
                val hasItems = hasAnyDisplayedItems(_uiState.value)
                _uiState.update { state ->
                    state.copy(
                        isLoadingMoreLastFm = false,
                        error = if (hasItems) state.error else "Something went wrong while loading your listening history.",
                        feedbackMessage = if (hasItems) "Couldn't load imported plays. Please try again." else state.feedbackMessage,
                        feedbackIsError = if (hasItems) true else state.feedbackIsError,
                        canUndoLastCorrection = if (hasItems) false else state.canUndoLastCorrection
                    )
                }
            }
        }
    }

    /**
     * Load archive items with pagination support (n+1 probe avoids full COUNT(*)).
     */
    private suspend fun loadArchiveItems(
        query: String?,
        startTime: Long?,
        endTime: Long?,
        page: Int,
        pageSize: Int = ARCHIVE_PAGE_SIZE
    ): Pair<List<ArchiveHistoryItem>, Boolean> {
        if (!hasLastFmImport) return emptyList<ArchiveHistoryItem>() to false

        val archives = scrobbleArchiveDao.getArchivePaginated(
            searchQuery = query,
            startTime = startTime,
            endTime = endTime,
            limit = pageSize + 1,
            offset = page * pageSize
        )
        val hasMore = archives.size > pageSize
        val items = archives.take(pageSize).map { archive ->
            ArchiveHistoryItem(
                archiveId = archive.id,
                timestamp = archive.lastScrobble,
                trackTitle = archive.trackTitle,
                artistName = archive.artistName,
                albumName = archive.albumName,
                albumArtUrl = archive.albumArtUrl,
                playCount = archive.playCount,
                isFromArchive = true
            )
        }
        return items to hasMore
    }

    private fun groupHistoryItems(items: List<HistoryItem>): Map<HistoryDayKey, List<HistoryItem>> {
        val today = Instant.now().atZone(ZoneId.systemDefault()).toLocalDate()
        val yesterday = today.minusDays(1)
        val dateFormatter = GroupDateFormatter

        return items.groupBy { item ->
            val itemDate = Instant.ofEpochMilli(item.timestamp).atZone(ZoneId.systemDefault()).toLocalDate()
            when {
                itemDate.isEqual(today) -> HistoryDayKey.Today
                itemDate.isEqual(yesterday) -> HistoryDayKey.Yesterday
                else -> HistoryDayKey.Date(itemDate.format(dateFormatter))
            }
        }
    }

    private fun hasAnyDisplayedItems(state: HistoryUiState): Boolean =
        state.rawItems.isNotEmpty() || state.lastFmItems.isNotEmpty() || state.archiveItems.isNotEmpty()

    // Track pending deletes to prevent double-delete attempts
    private val pendingDeletes = mutableSetOf<Long>()

    // Suppress observer-triggered refresh during delete operations
    // This prevents race conditions where loadHistory() from observer
    // would override our optimistic UI updates
    @Volatile
    private var suppressObserverRefresh = false

    /**
     * Delete a listening event from the database.
     * Also deletes the associated track if it has no other listening events.
     * Updates UI immediately for instant feedback (optimistic update).
     */
    fun deleteListeningEvent(id: Long) {
        // Prevent duplicate delete attempts (e.g., user tapping multiple times quickly)
        if (pendingDeletes.contains(id)) {
            Log.d(TAG, "Delete already in progress for event $id, ignoring duplicate request")
            return
        }

        viewModelScope.launch {
            val previousState = _uiState.value
            try {
                // Mark as pending and suppress observer refresh
                pendingDeletes.add(id)
                suppressObserverRefresh = true

                // Look up in both rawItems and lastFmItems (covers SEPARATED mode Last.fm rows)
                val inRaw = previousState.rawItems.find { it.id == id }
                val inLastFm = previousState.lastFmItems.find { it.id == id }
                val historyItem = inRaw ?: inLastFm

                if (historyItem == null) {
                    Log.w(TAG, "Could not find track_id for listening event $id")
                    _uiState.update {
                        it.copy(
                            deleteResetTick = it.deleteResetTick + 1,
                            feedbackMessage = "Couldn't delete that play. Please try again.",
                            feedbackIsError = true,
                            canUndoLastCorrection = false
                        )
                    }
                    return@launch
                }

                val trackId = historyItem.track_id

                // OPTIMISTIC UPDATE: Remove from UI immediately for instant feedback
                _uiState.update { state ->
                    val updatedRaw = if (inRaw != null) state.rawItems.filter { it.id != id } else state.rawItems
                    val updatedLastFm = if (inLastFm != null) state.lastFmItems.filter { it.id != id } else state.lastFmItems
                    state.copy(
                        rawItems = updatedRaw,
                        groupedItems = if (inRaw != null) groupHistoryItems(updatedRaw) else state.groupedItems,
                        lastFmItems = updatedLastFm,
                        lastFmGroupedItems = if (inLastFm != null) groupHistoryItems(updatedLastFm) else state.lastFmGroupedItems,
                        error = null
                    )
                }

                // Now perform database deletion in the background
                val deletedRows = listeningRepository.deleteById(id)

                if (deletedRows > 0) {
                    Log.d(TAG, "Successfully deleted listening event $id (deleted $deletedRows row)")

                    // Check if the track has any other listening events
                    val remainingEvents = listeningRepository.getEventsForTrack(trackId)

                    if (remainingEvents.isEmpty()) {
                        // Track is orphaned, delete it
                        val deletedTrackRows = trackRepository.deleteById(trackId)
                        Log.d(TAG, "Deleted orphaned track $trackId (deleted $deletedTrackRows row)")
                    } else {
                        Log.d(TAG, "Track $trackId still has ${remainingEvents.size} listening event(s), keeping it")
                    }

                    // Keep suppress flag on briefly to let DB changes propagate
                    // then allow observer refreshes again
                    delay(500)
                } else {
                    // Rollback: Database deletion failed, restore previous state and reset swipe
                    Log.w(TAG, "Failed to delete listening event $id - no rows affected, rolling back UI")
                    _uiState.update {
                        previousState.copy(
                            deleteResetTick = it.deleteResetTick + 1,
                            feedbackMessage = "Couldn't delete that play. Please try again.",
                            feedbackIsError = true,
                            canUndoLastCorrection = false
                        )
                    }
                }
            } catch (e: Exception) {
                // On error, restore state and reset swipe
                Log.e(TAG, "Error deleting listening event $id", e)
                _uiState.update {
                    previousState.copy(
                        deleteResetTick = it.deleteResetTick + 1,
                        feedbackMessage = "Couldn't delete that play. Please try again.",
                        feedbackIsError = true,
                        canUndoLastCorrection = false
                    )
                }
                loadHistory() // Resync UI with database after delete failure
            } finally {
                // Always remove from pending set and re-enable observer
                pendingDeletes.remove(id)
                suppressObserverRefresh = false
            }
        }
    }

    /** Save a title exception and correct matching history without deleting the track or rule. */
    fun markContent(trackId: Long, contentType: String, deleteFromHistory: Boolean) {
        tracker.track(FeatureFirstUsed(TempoFeature.MANUAL_CONTENT_MARK))
        viewModelScope.launch {
            _uiState.update { it.copy(isMarking = true) }
            try {
                val track = trackRepository.getById(trackId).first() ?: run {
                    _uiState.update { it.copy(isMarking = false) }
                    return@launch
                }

                // 1. Save the block pattern for future content. "Unknown Artist" is a
                // transient metadata placeholder, so binding an exact TITLE_ARTIST rule to it
                // would stop matching as soon as the real artist/channel is discovered.
                val hasStableArtist = !me.avinas.tempo.utils.ArtistParser.isUnknownArtist(track.artist)
                val mark = ManualContentMark(
                    targetTrackId = trackId,
                    patternType = if (hasStableArtist) "TITLE_ARTIST" else "TITLE",
                    originalTitle = track.title,
                    originalArtist = if (hasStableArtist) track.artist else "",
                    patternValue = track.title,
                    contentType = contentType,
                    markedAt = System.currentTimeMillis()
                )
                val previousTracks = mutableListOf<Track>()
                val deletedEvents = mutableListOf<ListeningEvent>()
                var insertedMark = mark
                var replacedMarks: List<ManualContentMark> = emptyList()
                var previousPrefs = UserPreferences()

                transactionRunner.run {
                    val allMarksBefore = manualContentMarkDao.getAllSync()
                    replacedMarks = allMarksBefore.filter {
                        it.patternType.equals(mark.patternType, ignoreCase = true) &&
                            ManualContentRuleResolver.matches(it, mark.originalTitle, mark.originalArtist)
                    }
                    val insertedId = manualContentMarkDao.insertMark(mark)
                    insertedMark = mark.copy(
                        id = insertedId,
                        originalTitle = mark.originalTitle.trim(),
                        originalArtist = mark.originalArtist.trim()
                    )
                    Log.d(TAG, "Saved block pattern for '${track.title}' by '${track.artist}' as $contentType")

                    // Enable content filtering if not already enabled.
                    val prefs = userPreferencesDao.getSync() ?: UserPreferences()
                    previousPrefs = prefs
                    val updatedPrefs = when (contentType) {
                        "PODCAST" -> if (!prefs.filterPodcasts) prefs.copy(filterPodcasts = true) else prefs
                        "AUDIOBOOK" -> if (!prefs.filterAudiobooks) prefs.copy(filterAudiobooks = true) else prefs
                        else -> prefs
                    }
                    val finalPrefs = if (!prefs.hasSeenHistoryCoachMark) {
                        updatedPrefs.copy(hasSeenHistoryCoachMark = true)
                    } else {
                        updatedPrefs
                    }
                    userPreferencesDao.upsert(finalPrefs)

                    val marks = manualContentMarkDao.getAllSync()
                    trackRepository.all().first()
                        .filter { ManualContentRuleResolver.matches(mark, it.title, it.artist) }
                        .forEach { matchingTrack ->
                            val effectiveType = resolveEffectiveContentType(matchingTrack.title, matchingTrack.artist, marks)
                            if (effectiveType == "ALWAYS_MUSIC") {
                                previousTracks.add(matchingTrack)
                                trackRepository.update(matchingTrack.copy(contentType = "MUSIC"))
                            } else if (deleteFromHistory) {
                                deletedEvents.addAll(listeningRepository.getEventsForTrack(matchingTrack.id))
                                listeningRepository.deleteByTrackId(matchingTrack.id)
                            } else {
                                previousTracks.add(matchingTrack)
                                trackRepository.update(matchingTrack.copy(contentType = effectiveType ?: contentType))
                            }
                        }
                }
                lastCorrectionUndo = CorrectionUndoSnapshot(
                    insertedMark = insertedMark,
                    replacedMarks = replacedMarks,
                    previousTracks = previousTracks,
                    deletedEvents = deletedEvents,
                    previousPrefs = previousPrefs
                )
                val feedbackMsg = if (contentType == "ALWAYS_MUSIC") {
                    "Always Music saved for \"${track.title}\""
                } else if (deleteFromHistory) {
                    "Blocked \"${track.title}\" - removed matching plays from history & stats"
                } else {
                    "Classification updated for \"${track.title}\""
                }
                _uiState.update {
                    it.copy(
                        feedbackMessage = feedbackMsg,
                        feedbackIsError = false,
                        canUndoLastCorrection = true,
                        isMarking = false
                    )
                }

                // Invalidate stats cache
                statsRepository.invalidateCache()

                // Refresh history
                loadHistory()

            } catch (e: Exception) {
                Log.e(TAG, "Error marking content", e)
                _uiState.update {
                    it.copy(
                        feedbackMessage = "Couldn't update that rule. Please try again.",
                        feedbackIsError = true,
                        canUndoLastCorrection = false,
                        isMarking = false
                    )
                }
            }
        }
    }

    /** Apply an artist correction while preserving more-specific Always Music exceptions. */
    fun markArtistContent(trackId: Long, contentType: String, deleteFromHistory: Boolean) {
        tracker.track(FeatureFirstUsed(TempoFeature.MANUAL_ARTIST_MARK))
        viewModelScope.launch {
            _uiState.update { it.copy(isMarking = true) }
            try {
                val track = trackRepository.getById(trackId).first() ?: run {
                    _uiState.update { it.copy(isMarking = false) }
                    return@launch
                }

                val artistName = track.artist
                if (me.avinas.tempo.utils.ArtistParser.isUnknownArtist(artistName)) {
                    _uiState.update {
                        it.copy(
                            feedbackMessage = "Artist/channel is unknown — use the track-level correction instead",
                            feedbackIsError = false,
                            canUndoLastCorrection = false,
                            isMarking = false
                        )
                    }
                    return@launch
                }

                // 1. Save the artist-level block pattern for future content
                val mark = ManualContentMark(
                    targetTrackId = trackId,
                    patternType = "ARTIST",
                    originalTitle = "", // Empty - we match by artist only
                    originalArtist = artistName,
                    patternValue = artistName,
                    contentType = contentType,
                    markedAt = System.currentTimeMillis()
                )
                var affectedTracks = 0
                var protectedTracks = 0
                val previousTracks = mutableListOf<Track>()
                val deletedEvents = mutableListOf<ListeningEvent>()
                var insertedMark = mark
                var replacedMarks: List<ManualContentMark> = emptyList()
                var previousPrefs = UserPreferences()

                transactionRunner.run {
                    val allMarksBefore = manualContentMarkDao.getAllSync()
                    replacedMarks = allMarksBefore.filter {
                        it.patternType.equals(mark.patternType, ignoreCase = true) &&
                            ManualContentRuleResolver.matches(it, mark.originalTitle, mark.originalArtist)
                    }
                    val insertedId = manualContentMarkDao.insertMark(mark)
                    insertedMark = mark.copy(
                        id = insertedId,
                        originalTitle = mark.originalTitle.trim(),
                        originalArtist = mark.originalArtist.trim()
                    )
                    Log.d(TAG, "Saved artist block pattern for '$artistName' as $contentType")

                    val prefs = userPreferencesDao.getSync() ?: UserPreferences()
                    previousPrefs = prefs
                    val updatedPrefs = when (contentType) {
                        "PODCAST" -> if (!prefs.filterPodcasts) prefs.copy(filterPodcasts = true) else prefs
                        "AUDIOBOOK" -> if (!prefs.filterAudiobooks) prefs.copy(filterAudiobooks = true) else prefs
                        else -> prefs
                    }
                    val finalPrefs = if (!prefs.hasSeenHistoryCoachMark) {
                        updatedPrefs.copy(hasSeenHistoryCoachMark = true)
                    } else {
                        updatedPrefs
                    }
                    userPreferencesDao.upsert(finalPrefs)

                    val artistTracks = trackRepository.all().first()
                        .filter { ManualContentRuleResolver.matches(mark, it.title, it.artist) }
                    val allMarks = manualContentMarkDao.getAllSync()
                    for (artistTrack in artistTracks) {
                        val effectiveType = resolveEffectiveContentType(
                            artistTrack.title,
                            artistTrack.artist,
                            allMarks
                        )

                        if (effectiveType == "ALWAYS_MUSIC") {
                            previousTracks.add(artistTrack)
                            trackRepository.update(artistTrack.copy(contentType = "MUSIC"))
                            protectedTracks++
                            continue
                        }

                        if (deleteFromHistory) {
                            deletedEvents.addAll(listeningRepository.getEventsForTrack(artistTrack.id))
                            listeningRepository.deleteByTrackId(artistTrack.id)
                        } else {
                            previousTracks.add(artistTrack)
                            trackRepository.update(
                                artistTrack.copy(contentType = effectiveType ?: contentType)
                            )
                        }
                        affectedTracks++
                    }
                }

                lastCorrectionUndo = CorrectionUndoSnapshot(
                    insertedMark = insertedMark,
                    replacedMarks = replacedMarks,
                    previousTracks = previousTracks,
                    deletedEvents = deletedEvents,
                    previousPrefs = previousPrefs
                )

                Log.d(
                    TAG,
                    "Applied artist correction '$contentType' to $affectedTracks track(s) for '$artistName'; " +
                        "preserved $protectedTracks more-specific ALWAYS_MUSIC exception(s)"
                )

                // Show success feedback
                val feedbackMsg = if (contentType == "ALWAYS_MUSIC") {
                    "Always Music saved for \"$artistName\"; more-specific exceptions kept"
                } else if (!deleteFromHistory) {
                    "Classification updated for \"$artistName\""
                } else if (protectedTracks > 0) {
                    "Blocked \"$artistName\" - kept $protectedTracks specific Always Music exception${if (protectedTracks == 1) "" else "s"}"
                } else {
                    "Blocked \"$artistName\" - removed all matching content from history & stats"
                }
                _uiState.update {
                    it.copy(
                        feedbackMessage = feedbackMsg,
                        feedbackIsError = false,
                        canUndoLastCorrection = true,
                        isMarking = false
                    )
                }

                // Invalidate stats cache
                statsRepository.invalidateCache()

                // Refresh history
                loadHistory()

            } catch (e: Exception) {
                Log.e(TAG, "Error blocking artist", e)
                _uiState.update {
                    it.copy(
                        feedbackMessage = "Couldn't update that rule. Please try again.",
                        feedbackIsError = true,
                        canUndoLastCorrection = false,
                        isMarking = false
                    )
                }
            }
        }
    }

    /** Revert the most recent track or artist classification/block action. */
    fun undoLastCorrection() {
        val snapshot = lastCorrectionUndo ?: return
        lastCorrectionUndo = null
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isMarking = true,
                    feedbackMessage = null,
                    feedbackIsError = false,
                    canUndoLastCorrection = false
                )
            }
            try {
                transactionRunner.run {
                    manualContentMarkDao.deleteMark(snapshot.insertedMark)
                    snapshot.replacedMarks.forEach { manualContentMarkDao.insertMark(it) }
                    snapshot.previousTracks.forEach { trackRepository.update(it) }
                    if (snapshot.deletedEvents.isNotEmpty()) {
                        listeningRepository.insertAll(snapshot.deletedEvents)
                    }
                    userPreferencesDao.upsert(snapshot.previousPrefs)
                }
                statsRepository.invalidateCache()
                _uiState.update {
                    it.copy(
                        feedbackMessage = "Undid last change",
                        feedbackIsError = false,
                        canUndoLastCorrection = false,
                        isMarking = false
                    )
                }
                loadHistory()
            } catch (e: Exception) {
                Log.e(TAG, "Error undoing content correction", e)
                _uiState.update {
                    it.copy(
                        feedbackMessage = "Couldn't undo the last change.",
                        feedbackIsError = true,
                        canUndoLastCorrection = false,
                        isMarking = false
                    )
                }
            }
        }
    }

    /** Resolve manual content rules exactly like the tracking service. */
    private fun resolveEffectiveContentType(
        title: String,
        artist: String,
        marks: List<ManualContentMark>
    ): String? = ManualContentRuleResolver.resolve(marks, title, artist)?.contentType?.uppercase()

    fun clearFeedbackMessage() {
        _uiState.update {
            it.copy(
                feedbackMessage = null,
                feedbackIsError = false,
                canUndoLastCorrection = false
            )
        }
    }

    companion object {
        private const val TAG = "HistoryViewModel"
    }

}

@Immutable
data class HistoryUiState(
    val isLoading: Boolean = true,
    val isLoadingMore: Boolean = false,
    val isRefreshing: Boolean = false,
    val isMarking: Boolean = false, // True when marking content in progress
    val error: String? = null,
    
    // Recent Activity Section (non-Last.fm events)
    val rawItems: List<HistoryItem> = emptyList(),
    val groupedItems: Map<HistoryDayKey, List<HistoryItem>> = emptyMap(),
    val page: Int = 0,
    val hasMore: Boolean = true,

    // Last.fm History Section (imported events)
    val lastFmItems: List<HistoryItem> = emptyList(),
    val lastFmGroupedItems: Map<HistoryDayKey, List<HistoryItem>> = emptyMap(),
    val lastFmPage: Int = 0,
    val hasMoreLastFm: Boolean = true,
    val isLoadingMoreLastFm: Boolean = false,

    // Filters
    val searchQuery: String = "",
    val timeRange: HistoryTimeRange = HistoryTimeRange.ALL_TIME,
    val startDate: Long? = null,
    val endDate: Long? = null,
    val showSkips: Boolean = true,
    // User feedback & transient UI recovery
    val feedbackMessage: String? = null,
    val feedbackIsError: Boolean = false,
    val canUndoLastCorrection: Boolean = false,
    val deleteResetTick: Int = 0,

    // View Mode & Archive Integration
    val viewMode: HistoryViewMode = HistoryViewMode.UNIFIED,
    val hasArchiveData: Boolean = false,
    val archiveTrackCount: Int = 0,
    val archiveTotalPlays: Long = 0,
    val recentBoundaryDate: Long? = null,
    val archiveItems: List<ArchiveHistoryItem> = emptyList(),
    val archivePage: Int = 0,
    val hasMoreArchive: Boolean = false,
    val isLoadingMoreArchive: Boolean = false,
)
