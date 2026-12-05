package me.avinas.tempo.ui.home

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
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.avinas.tempo.data.repository.RefreshCoordinator
import me.avinas.tempo.data.repository.SortBy
import me.avinas.tempo.data.repository.StatsRepository
import me.avinas.tempo.data.stats.HourlyDistribution
import me.avinas.tempo.data.stats.ListeningOverview
import me.avinas.tempo.data.stats.PeriodComparison
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.data.stats.TopArtist
import me.avinas.tempo.data.stats.TopTrack
import java.time.LocalDate
import java.time.LocalTime
import javax.inject.Inject

@Immutable
data class TodaysOverviewUiState(
    val overview: ListeningOverview? = null,
    val topTracks: List<TopTrack> = emptyList(),
    val totalTracksCount: Int = 0,
    val topArtists: List<TopArtist> = emptyList(),
    val totalArtistsCount: Int = 0,
    val hourlyDistribution: List<HourlyDistribution> = emptyList(),
    val periodComparison: PeriodComparison? = null,
    val sortBy: SortBy = SortBy.PLAY_COUNT,
    val showAllTracks: Boolean = false,
    val showAllArtists: Boolean = false,
    val currentDate: LocalDate = LocalDate.now(),
    val currentHour: Int = LocalTime.now().hour,
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val error: String? = null,
)

@OptIn(FlowPreview::class)
@HiltViewModel
class TodaysOverviewViewModel @Inject constructor(
    private val statsRepository: StatsRepository,
    private val refreshCoordinator: RefreshCoordinator,
) : ViewModel() {

    private val _uiState = MutableStateFlow(TodaysOverviewUiState(isLoading = true))
    val uiState: StateFlow<TodaysOverviewUiState> = _uiState.asStateFlow()

    private val reactiveReload = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private var loadJob: Job? = null
    private var lastLoadedDate: LocalDate = LocalDate.now()

    init {
        loadData(invalidateToday = false)
        observeChanges()
    }

    private fun observeChanges() {
        viewModelScope.launch {
            reactiveReload
                .debounce(1_000)
                .collect {
                    if (!_uiState.value.isRefreshing) {
                        loadData(invalidateToday = false)
                    }
                }
        }

        viewModelScope.launch {
            statsRepository.observeListeningOverview(TimeRange.TODAY, withLeeway = false)
                .distinctUntilChanged()
                .drop(1) // Skip initial Room emission; init already kicks off the first fetch.
                .collect { overview ->
                    _uiState.update {
                        it.copy(
                            overview = overview,
                            currentDate = LocalDate.now(),
                            currentHour = LocalTime.now().hour,
                        )
                    }
                    reactiveReload.tryEmit(Unit)
                }
        }

        viewModelScope.launch {
            statsRepository.observeMetadataUpdates()
                .collect { reactiveReload.tryEmit(Unit) }
        }

        viewModelScope.launch {
            refreshCoordinator.refreshEvents
                .collect { reactiveReload.tryEmit(Unit) }
        }
    }

    fun onResume() {
        val today = LocalDate.now()
        val hour = LocalTime.now().hour
        if (today != lastLoadedDate) {
            lastLoadedDate = today
            loadData(invalidateToday = true)
        } else if (hour != _uiState.value.currentHour) {
            _uiState.update { it.copy(currentDate = today, currentHour = hour) }
        }
    }

    fun onSortBySelected(sortBy: SortBy) {
        if (_uiState.value.sortBy == sortBy) return
        val state = _uiState.value
        loadRankings(
            targetSortBy = sortBy,
            targetShowAllTracks = state.showAllTracks,
            targetShowAllArtists = state.showAllArtists,
        )
    }

    fun onToggleShowAllTracks() {
        val state = _uiState.value
        loadRankings(
            targetSortBy = state.sortBy,
            targetShowAllTracks = !state.showAllTracks,
            targetShowAllArtists = state.showAllArtists,
        )
    }

    fun onToggleShowAllArtists() {
        val state = _uiState.value
        loadRankings(
            targetSortBy = state.sortBy,
            targetShowAllTracks = state.showAllTracks,
            targetShowAllArtists = !state.showAllArtists,
        )
    }

    fun refresh() {
        loadJob?.cancel()
        val state = _uiState.value
        loadJob = viewModelScope.launch {
            val start = System.currentTimeMillis()
            _uiState.update { it.copy(isRefreshing = true, error = null) }
            try {
                fetchAll(
                    targetSortBy = state.sortBy,
                    targetShowAllTracks = state.showAllTracks,
                    targetShowAllArtists = state.showAllArtists,
                    invalidateToday = true,
                )
            } finally {
                withContext(NonCancellable) {
                    val elapsed = System.currentTimeMillis() - start
                    if (elapsed < 450L) delay(450L - elapsed)
                    _uiState.update { it.copy(isRefreshing = false) }
                }
            }
        }
    }

    fun retry() {
        _uiState.update { it.copy(isLoading = true, error = null) }
        loadData(invalidateToday = true)
    }

    private fun loadData(invalidateToday: Boolean) {
        loadJob?.cancel()
        val state = _uiState.value
        loadJob = viewModelScope.launch {
            fetchAll(
                targetSortBy = state.sortBy,
                targetShowAllTracks = state.showAllTracks,
                targetShowAllArtists = state.showAllArtists,
                invalidateToday = invalidateToday,
            )
        }
    }

    private fun loadRankings(
        targetSortBy: SortBy,
        targetShowAllTracks: Boolean,
        targetShowAllArtists: Boolean,
    ) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            try {
                val today = LocalDate.now()
                if (today != lastLoadedDate) {
                    lastLoadedDate = today
                    fetchAll(
                        targetSortBy = targetSortBy,
                        targetShowAllTracks = targetShowAllTracks,
                        targetShowAllArtists = targetShowAllArtists,
                        invalidateToday = true,
                    )
                    return@launch
                }

                val trackLimit = if (targetShowAllTracks) EXPANDED_LIMIT else COLLAPSED_LIMIT
                val artistLimit = if (targetShowAllArtists) EXPANDED_LIMIT else COLLAPSED_LIMIT

                coroutineScope {
                    val tracksDeferred = async {
                        statsRepository.getTopTracks(
                            timeRange = TimeRange.TODAY,
                            sortBy = targetSortBy,
                            page = 0,
                            pageSize = trackLimit,
                            withLeeway = false,
                        )
                    }
                    val artistsDeferred = async {
                        statsRepository.getTopArtists(
                            timeRange = TimeRange.TODAY,
                            sortBy = targetSortBy,
                            page = 0,
                            pageSize = artistLimit,
                            withLeeway = false,
                        )
                    }

                    val tracksResult = tracksDeferred.await()
                    val artistsResult = artistsDeferred.await()

                    _uiState.update {
                        it.copy(
                            topTracks = tracksResult.items,
                            totalTracksCount = tracksResult.totalCount,
                            topArtists = artistsResult.items,
                            totalArtistsCount = artistsResult.totalCount,
                            sortBy = targetSortBy,
                            showAllTracks = targetShowAllTracks,
                            showAllArtists = targetShowAllArtists,
                            currentDate = today,
                            currentHour = LocalTime.now().hour,
                            error = null,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        error = e.message?.takeIf { msg -> msg.isNotBlank() } ?: "load_failed",
                    )
                }
            }
        }
    }

    private suspend fun fetchAll(
        targetSortBy: SortBy,
        targetShowAllTracks: Boolean,
        targetShowAllArtists: Boolean,
        invalidateToday: Boolean,
    ) {
        try {
            val today = LocalDate.now()
            val dateChanged = today != lastLoadedDate
            if (invalidateToday || dateChanged) {
                statsRepository.invalidateCache(TimeRange.TODAY)
            }
            lastLoadedDate = today

            val trackLimit = if (targetShowAllTracks) EXPANDED_LIMIT else COLLAPSED_LIMIT
            val artistLimit = if (targetShowAllArtists) EXPANDED_LIMIT else COLLAPSED_LIMIT

            coroutineScope {
                val overviewDeferred = async {
                    statsRepository.getListeningOverview(TimeRange.TODAY, withLeeway = false)
                }
                val tracksDeferred = async {
                    statsRepository.getTopTracks(
                        timeRange = TimeRange.TODAY,
                        sortBy = targetSortBy,
                        page = 0,
                        pageSize = trackLimit,
                        withLeeway = false,
                    )
                }
                val artistsDeferred = async {
                    statsRepository.getTopArtists(
                        timeRange = TimeRange.TODAY,
                        sortBy = targetSortBy,
                        page = 0,
                        pageSize = artistLimit,
                        withLeeway = false,
                    )
                }
                val hourlyDeferred = async {
                    statsRepository.getHourlyDistribution(TimeRange.TODAY)
                }
                val comparisonDeferred = async {
                    statsRepository.getPeriodComparison(TimeRange.TODAY, withLeeway = false)
                }

                val overview = overviewDeferred.await()
                val tracksResult = tracksDeferred.await()
                val artistsResult = artistsDeferred.await()
                val hourly = hourlyDeferred.await()
                val comparison = comparisonDeferred.await()

                _uiState.update {
                    it.copy(
                        overview = overview,
                        topTracks = tracksResult.items,
                        totalTracksCount = tracksResult.totalCount,
                        topArtists = artistsResult.items,
                        totalArtistsCount = artistsResult.totalCount,
                        hourlyDistribution = hourly,
                        periodComparison = comparison,
                        sortBy = targetSortBy,
                        showAllTracks = targetShowAllTracks,
                        showAllArtists = targetShowAllArtists,
                        currentDate = today,
                        currentHour = LocalTime.now().hour,
                        isLoading = false,
                        error = null,
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _uiState.update {
                it.copy(
                    isLoading = false,
                    error = e.message?.takeIf { msg -> msg.isNotBlank() } ?: "load_failed",
                )
            }
        }
    }

    companion object {
        const val COLLAPSED_LIMIT = 5
        const val EXPANDED_LIMIT = 50
    }
}
