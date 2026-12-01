package me.avinas.tempo.ui.history

import me.avinas.tempo.data.local.entities.ManualContentRuleResolver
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
            val prefs = userPreferencesDao.getSync() ?: me.avinas.tempo.data.local.entities.UserPreferences()
            val filterPodcasts = prefs.filterPodcasts
            val filterAudiobooks = prefs.filterAudiobooks
            val searchQuery = currentState.searchQuery.takeIf { it.isNotBlank() }

            if (currentState.viewMode == HistoryViewMode.SEPARATED && hasLastFmImport) {
                val result = statsRepository.getHistoryExcludingLastFm(
                    searchQuery = searchQuery,
                    startTime = currentState.startDate,
                    endTime = currentState.endDate,
                    includeSkips = currentState.showSkips,
                    filterPodcasts = filterPodcasts,
                    filterAudiobooks = filterAudiobooks,
                    page = 0
                )
                val shouldShowCoachMark = checkShouldShowCoachMark(result.items)
                _uiState.update { state ->
                    state.copy(
                        rawItems = result.items,
                        groupedItems = groupHistoryItems(result.items),
                        isLoading = false,
                        isLoadingMore = false,
                        error = null,
                        page = 0,
                        hasMore = result.hasMore,
                        showCoachMark = shouldShowCoachMark
                    )
                }

                // Also load Last.fm section
                val lastFmResult = statsRepository.getHistoryLastFmOnly(
                    searchQuery = searchQuery,
                    startTime = currentState.startDate,
                    endTime = currentState.endDate,
                    includeSkips = currentState.showSkips,
                    filterPodcasts = filterPodcasts,
                    filterAudiobooks = filterAudiobooks,
                    page = 0
                )
                val archiveItems = loadArchiveItems(
                    query = searchQuery,
                    startTime = currentState.startDate,
                    endTime = currentState.endDate,
                    page = 0
                )
                _uiState.update { state ->
                    state.copy(
                        lastFmItems = lastFmResult.items,
                        lastFmGroupedItems = groupHistoryItems(lastFmResult.items),
                        archiveItems = archiveItems,
                        isLoadingMoreLastFm = false,
                        lastFmPage = 0,
                        hasMoreLastFm = lastFmResult.hasMore
                    )
                }
            } else {
                val result = statsRepository.getHistory(
                    timeRange = TimeRange.ALL_TIME,
                    searchQuery = searchQuery,
                    startTime = currentState.startDate,
                    endTime = currentState.endDate,
                    includeSkips = currentState.showSkips,
                    filterPodcasts = filterPodcasts,
                    filterAudiobooks = filterAudiobooks,
                    page = 0
                )
                val shouldShowCoachMark = checkShouldShowCoachMark(result.items)
                _uiState.update { state ->
                    state.copy(
                        rawItems = result.items,
                        groupedItems = groupHistoryItems(result.items),
                        isLoading = false,
                        isLoadingMore = false,
                        error = null,
                        page = 0,
                        hasMore = result.hasMore,
                        showCoachMark = shouldShowCoachMark
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error during pull-to-refresh", e)
            _uiState.update { it.copy(isLoading = false, isLoadingMore = false, error = e.message) }
        }
    }

    fun onSearchQueryChanged(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            kotlinx.coroutines.delay(500) // Debounce
            _uiState.update { it.copy(
                page = 0,
                rawItems = emptyList(),
                groupedItems = emptyMap(),
                // Reset Last.fm section too
                lastFmItems = emptyList(),
                lastFmGroupedItems = emptyMap(),
                lastFmPage = 0,
                hasMoreLastFm = true,
                archiveItems = emptyList(),
                isLoading = true
            ) }
            loadHistory()
        }
    }

    fun onFilterChanged(startTime: Long?, endTime: Long?, showSkips: Boolean) {
        // Deliberate (the filter sheet was applied), unlike the per-keystroke search callback.
        tracker.track(FeatureFirstUsed(TempoFeature.HISTORY_FILTER))
        _uiState.update { it.copy(
            startDate = startTime,
            endDate = endTime,
            showSkips = showSkips,
            page = 0,
            rawItems = emptyList(),
            groupedItems = emptyMap(),
            // Reset Last.fm section too
            lastFmItems = emptyList(),
            lastFmGroupedItems = emptyMap(),
            lastFmPage = 0,
            hasMoreLastFm = true,
            archiveItems = emptyList(),
            isLoading = true
        ) }
        loadHistory()
    }
    
    /**
     * Switch between RECENT and ALL_TIME view modes.
     */
    fun setViewMode(mode: HistoryViewMode) {
        tracker.track(FeatureFirstUsed(TempoFeature.HISTORY_VIEW_MODE))
        if (_uiState.value.viewMode == mode) return
        
        _uiState.update { it.copy(
            viewMode = mode,
            page = 0,
            rawItems = emptyList(),
            groupedItems = emptyMap(),
            // Reset Last.fm section too
            lastFmItems = emptyList(),
            lastFmGroupedItems = emptyMap(),
            lastFmPage = 0,
            hasMoreLastFm = true,
            archiveItems = emptyList(),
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
     * Main history loading function.
     * In SEPARATED mode: Loads "Recent Activity" (non-Last.fm events)
     * In UNIFIED mode: Loads all events combined
     */
    private fun loadHistory(isLoadMore: Boolean = false) {
        viewModelScope.launch {
            try {
                val currentState = _uiState.value
                val page = if (isLoadMore) currentState.page + 1 else 0
                
                // Get user preferences for content filtering
                val prefs = userPreferencesDao.getSync() ?: me.avinas.tempo.data.local.entities.UserPreferences()
                val filterPodcasts = prefs.filterPodcasts
                val filterAudiobooks = prefs.filterAudiobooks
                
                val searchQuery = currentState.searchQuery.takeIf { it.isNotBlank() }
                
                if (currentState.viewMode == HistoryViewMode.SEPARATED && hasLastFmImport) {
                    // SEPARATED MODE: Load only non-Last.fm events for "Recent Activity"
                    val result = statsRepository.getHistoryExcludingLastFm(
                        searchQuery = searchQuery,
                        startTime = currentState.startDate,
                        endTime = currentState.endDate,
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

                    val shouldShowCoachMark = checkShouldShowCoachMark(newItems)

                    _uiState.update { state ->
                        val grouped = groupHistoryItems(newItems)
                        state.copy(
                            rawItems = newItems,
                            groupedItems = grouped,
                            isLoading = false,
                            isLoadingMore = false,
                            error = null,
                            page = page,
                            hasMore = result.hasMore,
                            showCoachMark = shouldShowCoachMark
                        )
                    }

                    // Also load Last.fm history section if first load
                    if (!isLoadMore) {
                        loadLastFmHistory(isLoadMore = false)
                    }

                } else {
                    // UNIFIED MODE: Load all events combined (original behavior)
                    val result = statsRepository.getHistory(
                        timeRange = TimeRange.ALL_TIME,
                        searchQuery = searchQuery,
                        startTime = currentState.startDate,
                        endTime = currentState.endDate,
                        includeSkips = currentState.showSkips,
                        filterPodcasts = filterPodcasts,
                        filterAudiobooks = filterAudiobooks,
                        page = page
                    )

                    val newItemsUnified = if (currentState.rawItems.isEmpty() || !isLoadMore)
                        result.items else (currentState.rawItems + result.items).distinctBy { it.id }

                    val shouldShowCoachMark = checkShouldShowCoachMark(newItemsUnified)

                    _uiState.update { state ->
                        val grouped = groupHistoryItems(newItemsUnified)
                        state.copy(
                            rawItems = newItemsUnified,
                            groupedItems = grouped,
                            isLoading = false,
                            isLoadingMore = false,
                            error = null,
                            page = page,
                            hasMore = result.hasMore,
                            showCoachMark = shouldShowCoachMark
                        )
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error loading history", e)
                _uiState.update { 
                    it.copy(
                        isLoading = false,
                        isLoadingMore = false,
                        error = e.message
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
                
                val prefs = userPreferencesDao.getSync() ?: me.avinas.tempo.data.local.entities.UserPreferences()
                val filterPodcasts = prefs.filterPodcasts
                val filterAudiobooks = prefs.filterAudiobooks
                val searchQuery = currentState.searchQuery.takeIf { it.isNotBlank() }
                
                // Load Last.fm imported events from listening_events table
                val result = statsRepository.getHistoryLastFmOnly(
                    searchQuery = searchQuery,
                    startTime = currentState.startDate,
                    endTime = currentState.endDate,
                    includeSkips = currentState.showSkips,
                    filterPodcasts = filterPodcasts,
                    filterAudiobooks = filterAudiobooks,
                    page = page
                )
                
                val newLastFmItems = if (currentState.lastFmItems.isEmpty() || !isLoadMore)
                    result.items else (currentState.lastFmItems + result.items).distinctBy { it.id }
                
                // Also load archive items (first page only, grouped by track)
                var archiveItems = currentState.archiveItems
                if (!isLoadMore) {
                    archiveItems = loadArchiveItems(
                        query = searchQuery,
                        startTime = currentState.startDate,
                        endTime = currentState.endDate,
                        page = 0
                    )
                }
                
                _uiState.update { state ->
                    val groupedLastFm = groupHistoryItems(newLastFmItems)
                    state.copy(
                        lastFmItems = newLastFmItems,
                        lastFmGroupedItems = groupedLastFm,
                        archiveItems = archiveItems,
                        isLoadingMoreLastFm = false,
                        lastFmPage = page,
                        hasMoreLastFm = result.hasMore
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error loading Last.fm history", e)
                _uiState.update { 
                    it.copy(isLoadingMoreLastFm = false, error = e.message) 
                }
            }
        }
    }
    
    /**
     * Load archive items with pagination support.
     */
    private suspend fun loadArchiveItems(
        query: String?,
        startTime: Long?,
        endTime: Long?,
        page: Int,
        pageSize: Int = 50
    ): List<ArchiveHistoryItem> {
        if (!hasLastFmImport) return emptyList()
        
        val archives = scrobbleArchiveDao.getArchivePaginated(
            searchQuery = query,
            startTime = startTime,
            endTime = endTime,
            limit = pageSize,
            offset = page * pageSize
        )
        
        return archives.map { archive ->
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
    }

    private fun groupHistoryItems(items: List<HistoryItem>): Map<String, List<HistoryItem>> {
        val today = Instant.now().atZone(ZoneId.systemDefault()).toLocalDate()
        val yesterday = today.minusDays(1)
        val dateFormatter = GroupDateFormatter

        return items.groupBy { item ->
            val itemDate = Instant.ofEpochMilli(item.timestamp).atZone(ZoneId.systemDefault()).toLocalDate()
            when {
                itemDate.isEqual(today) -> "Today"
                itemDate.isEqual(yesterday) -> "Yesterday"
                else -> itemDate.format(dateFormatter)
            }
        }
    }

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
            try {
                // Mark as pending and suppress observer refresh
                pendingDeletes.add(id)
                suppressObserverRefresh = true
                
                // Get track_id and item info before deleting
                val historyItem = _uiState.value.rawItems.find { it.id == id }
                val trackId = historyItem?.track_id
                
                if (trackId == null) {
                    Log.w(TAG, "Could not find track_id for listening event $id")
                    _uiState.update { it.copy(error = "Could not find item to delete") }
                    pendingDeletes.remove(id)
                    suppressObserverRefresh = false
                    return@launch
                }
                
                // OPTIMISTIC UPDATE: Remove from UI immediately for instant feedback
                val previousState = _uiState.value
                _uiState.update { state ->
                    val updatedItems = state.rawItems.filter { it.id != id }
                    val grouped = groupHistoryItems(updatedItems)
                    state.copy(
                        rawItems = updatedItems,
                        groupedItems = grouped,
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
                    kotlinx.coroutines.delay(500)
                } else {
                    // Database reports 0 rows affected
                    // This could mean: already deleted (by another process), or error
                    // Check if item was already removed from our UI state (already deleted)
                    if (!previousState.rawItems.any { it.id == id }) {
                        // Item wasn't even in our list - already deleted, no rollback needed
                        Log.d(TAG, "Event $id was already deleted (not in previous state)")
                    } else {
                        // Rollback: Database deletion failed, restore previous state
                        Log.w(TAG, "Failed to delete listening event $id - no rows affected, rolling back UI")
                        _uiState.update { previousState.copy(error = "Failed to delete: No rows affected") }
                    }
                }
            } catch (e: Exception) {
                // On error, reload the history to get the correct state
                Log.e(TAG, "Error deleting listening event $id", e)
                _uiState.update { it.copy(error = "Failed to delete: ${e.message}") }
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
                val mark = me.avinas.tempo.data.local.entities.ManualContentMark(
                    targetTrackId = trackId,
                    patternType = if (hasStableArtist) "TITLE_ARTIST" else "TITLE",
                    originalTitle = track.title,
                    originalArtist = if (hasStableArtist) track.artist else "",
                    patternValue = track.title,
                    contentType = contentType,
                    markedAt = System.currentTimeMillis()
                )
                transactionRunner.run {
                    manualContentMarkDao.insertMark(mark)
                    Log.d(TAG, "Saved block pattern for '${track.title}' by '${track.artist}' as $contentType")

                    // Enable content filtering if not already enabled.
                    val prefs = userPreferencesDao.getSync() ?: me.avinas.tempo.data.local.entities.UserPreferences()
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
                                trackRepository.update(matchingTrack.copy(contentType = "MUSIC"))
                            } else if (deleteFromHistory) {
                                listeningRepository.deleteByTrackId(matchingTrack.id)
                            } else {
                                trackRepository.update(matchingTrack.copy(contentType = effectiveType ?: contentType))
                            }
                        }
                }
                val feedbackMsg = if (contentType == "ALWAYS_MUSIC") {
                    "Always Music saved for \"${track.title}\""
                } else if (deleteFromHistory) {
                    "Blocked \"${track.title}\" - removed matching plays from history & stats"
                } else {
                    "Classification updated for \"${track.title}\""
                }
                _uiState.update { it.copy(showCoachMark = false, feedbackMessage = feedbackMsg, isMarking = false) }

                // Invalidate stats cache
                statsRepository.invalidateCache()
                
                // Refresh history
                loadHistory()

            } catch (e: Exception) {
                Log.e(TAG, "Error marking content", e)
                _uiState.update { it.copy(error = "Failed to block content: ${e.message}", isMarking = false) }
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
                            isMarking = false
                        )
                    }
                    return@launch
                }

                // 1. Save the artist-level block pattern for future content
                val mark = me.avinas.tempo.data.local.entities.ManualContentMark(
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

                transactionRunner.run {
                    manualContentMarkDao.insertMark(mark)
                    Log.d(TAG, "Saved artist block pattern for '$artistName' as $contentType")

                    val prefs = userPreferencesDao.getSync() ?: me.avinas.tempo.data.local.entities.UserPreferences()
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
                            trackRepository.update(artistTrack.copy(contentType = "MUSIC"))
                            protectedTracks++
                            continue
                        }

                        if (deleteFromHistory) {
                            listeningRepository.deleteByTrackId(artistTrack.id)
                        } else {
                            trackRepository.update(
                                artistTrack.copy(contentType = effectiveType ?: contentType)
                            )
                        }
                        affectedTracks++
                    }
                }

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
                _uiState.update { it.copy(showCoachMark = false, feedbackMessage = feedbackMsg, isMarking = false) }

                // Invalidate stats cache
                statsRepository.invalidateCache()

                // Refresh history
                loadHistory()

            } catch (e: Exception) {
                Log.e(TAG, "Error blocking artist", e)
                _uiState.update { it.copy(error = "Failed to block artist: ${e.message}", isMarking = false) }
            }
        }
    }
    
    /** Resolve manual content rules exactly like the tracking service. */
    private fun resolveEffectiveContentType(
        title: String,
        artist: String,
        marks: List<me.avinas.tempo.data.local.entities.ManualContentMark>
    ): String? = ManualContentRuleResolver.resolve(marks, title, artist)?.contentType?.uppercase()

    private suspend fun checkShouldShowCoachMark(history: List<HistoryItem>): Boolean {
        if (history.isEmpty()) {
            Log.d(TAG, "CoachMark: Not showing - history is empty")
            return false
        }
        val prefs = userPreferencesDao.getSync()
        if (prefs == null) {
            Log.d(TAG, "CoachMark: Not showing - prefs is null")
            return false
        }
        val shouldShow = prefs.hasSeenHistoryCoachMark == false
        Log.d(TAG, "CoachMark: hasSeenHistoryCoachMark=${prefs.hasSeenHistoryCoachMark}, shouldShow=$shouldShow")
        return shouldShow
    }

    fun dismissCoachMark() {
        viewModelScope.launch {
            val prefs = userPreferencesDao.getSync() ?: return@launch
            userPreferencesDao.upsert(prefs.copy(hasSeenHistoryCoachMark = true))
            _uiState.update { it.copy(showCoachMark = false) }
        }
    }

    fun clearFeedbackMessage() {
        _uiState.update { it.copy(feedbackMessage = null) }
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
    val groupedItems: Map<String, List<HistoryItem>> = emptyMap(),
    val page: Int = 0,
    val hasMore: Boolean = true,
    
    // Last.fm History Section (imported events)
    val lastFmItems: List<HistoryItem> = emptyList(),
    val lastFmGroupedItems: Map<String, List<HistoryItem>> = emptyMap(),
    val lastFmPage: Int = 0,
    val hasMoreLastFm: Boolean = true,
    val isLoadingMoreLastFm: Boolean = false,
    
    // Filters
    val searchQuery: String = "",
    val startDate: Long? = null,
    val endDate: Long? = null,
    val showSkips: Boolean = true,
    val showCoachMark: Boolean = false,
    // User feedback
    val feedbackMessage: String? = null,
    
    // View Mode & Archive Integration
    
    /**
     * Current view mode:
     * - UNIFIED: All events combined (no Last.fm import)
     * - SEPARATED: Two sections - Recent Activity + Last.fm History
     */
    val viewMode: HistoryViewMode = HistoryViewMode.UNIFIED,
    
    /**
     * Whether user has archived Last.fm scrobbles.
     */
    val hasArchiveData: Boolean = false,
    
    /**
     * Number of unique tracks in archive.
     */
    val archiveTrackCount: Int = 0,
    
    /**
     * Total play count across all archived tracks.
     */
    val archiveTotalPlays: Long = 0,
    
    /**
     * Timestamp of the Last.fm import (for UI display).
     */
    val recentBoundaryDate: Long? = null,
    
    /**
     * Archived items (long-tail tracks from Last.fm import).
     * Shown at the bottom of Last.fm History section.
     */
    val archiveItems: List<ArchiveHistoryItem> = emptyList()
)
