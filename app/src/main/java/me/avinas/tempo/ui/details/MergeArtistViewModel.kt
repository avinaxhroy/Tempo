package me.avinas.tempo.ui.details

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.avinas.tempo.data.local.entities.Artist
import me.avinas.tempo.data.repository.ArtistMergeRepository
import javax.inject.Inject

/**
 * UI state for the artist merge dialog.
 *
 * The dialog merges any number of artists at once: the user ticks every duplicate in the search
 * results, then picks which name survives ([keepArtistId], defaulting to the most played).
 */
data class MergeArtistUiState(
    val source: Artist? = null,
    val query: String = "",
    val searchResults: List<Artist> = emptyList(),
    val playCounts: Map<Long, Int> = emptyMap(),
    val isSearching: Boolean = false,
    val selected: List<Artist> = emptyList(),
    val keepArtistId: Long? = null,
    val isConfirming: Boolean = false,
    val mergeStatus: ArtistMergeStatus = ArtistMergeStatus.Idle,
) {
    /** Source first, then the ticked artists in the order they were ticked. */
    val mergeGroup: List<Artist> get() = listOfNotNull(source) + selected

    val selectedIds: Set<Long> get() = selected.mapTo(HashSet()) { it.id }
}

sealed class ArtistMergeStatus {
    object Idle : ArtistMergeStatus()
    object Processing : ArtistMergeStatus()
    data class Success(val keptArtistId: Long, val sourceKept: Boolean) : ArtistMergeStatus()
    /** [message] is the technical cause, if any; the dialog shows a translated sentence first. */
    data class Error(val message: String?) : ArtistMergeStatus()
    /** The page was opened from a name that has no artist row yet. */
    object NotSaved : ArtistMergeStatus()
}

/**
 * ViewModel for merging artists.
 *
 * After a merge every other artist's tracks, albums and aliases point at the kept artist, the
 * others are deleted, and their names become aliases so future plays land on the kept artist.
 */
@HiltViewModel
class MergeArtistViewModel @Inject constructor(
    private val artistMergeRepository: ArtistMergeRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(MergeArtistUiState())
    val uiState: StateFlow<MergeArtistUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null

    /** Start a fresh dialog for [source]. */
    fun setSource(source: Artist) {
        searchJob?.cancel()
        _uiState.value = MergeArtistUiState(source = source)
        if (source.id > 0) {
            viewModelScope.launch {
                val plays = runCatching { artistMergeRepository.getPlayCounts(listOf(source.id)) }.getOrDefault(emptyMap())
                _uiState.update { it.copy(playCounts = it.playCounts + plays) }
            }
        }
    }

    /**
     * Start with a group already picked (artists ticked together on Stats): the first is the
     * source, the rest are selected, and the dialog opens on "which name stays".
     */
    fun setGroup(artists: List<Artist>) {
        val source = artists.firstOrNull() ?: return
        searchJob?.cancel()
        _uiState.value = MergeArtistUiState(source = source, selected = artists.drop(1))
        viewModelScope.launch {
            val plays = runCatching { artistMergeRepository.getPlayCounts(artists.map { it.id }) }.getOrDefault(emptyMap())
            _uiState.update { it.copy(playCounts = it.playCounts + plays) }
            openConfirm()
        }
    }

    fun onQueryChange(query: String) {
        _uiState.update { it.copy(query = query) }
        searchJob?.cancel()
        if (query.isBlank()) {
            _uiState.update { it.copy(searchResults = emptyList(), isSearching = false) }
            return
        }
        searchJob = viewModelScope.launch {
            delay(SEARCH_DEBOUNCE_MS)
            runSearch(query)
        }
    }

    private suspend fun runSearch(query: String) {
        _uiState.update { it.copy(isSearching = true) }
        try {
            val sourceId = _uiState.value.source?.id?.takeIf { it > 0 }
            val results = artistMergeRepository.searchArtists(query, sourceId)
            // Play counts only order and label the rows; a failure there must not hide results.
            val plays = runCatching { artistMergeRepository.getPlayCounts(results.map { it.id }) }
                .getOrElse { if (it is CancellationException) throw it else emptyMap() }
            _uiState.update {
                it.copy(searchResults = results, playCounts = it.playCounts + plays, isSearching = false)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _uiState.update {
                it.copy(isSearching = false, mergeStatus = ArtistMergeStatus.Error(e.message))
            }
        }
    }

    fun toggleSelection(artist: Artist) {
        _uiState.update { state ->
            val selected = if (artist.id in state.selectedIds) {
                state.selected.filterNot { it.id == artist.id }
            } else {
                state.selected + artist
            }
            state.copy(
                selected = selected,
                keepArtistId = state.keepArtistId?.takeIf { id -> id == state.source?.id || selected.any { it.id == id } },
                mergeStatus = ArtistMergeStatus.Idle,
            )
        }
    }

    fun openConfirm() {
        _uiState.update { state ->
            if (state.selected.isEmpty()) return@update state
            val keep = state.keepArtistId ?: state.mergeGroup.maxByOrNull { state.playCounts[it.id] ?: 0 }?.id
            state.copy(isConfirming = true, keepArtistId = keep, mergeStatus = ArtistMergeStatus.Idle)
        }
    }

    fun cancelConfirm() {
        _uiState.update { it.copy(isConfirming = false) }
    }

    fun chooseKeep(artistId: Long) {
        _uiState.update { it.copy(keepArtistId = artistId) }
    }

    fun confirmMerge() {
        val state = _uiState.value
        val source = state.source
        if (source == null || source.id <= 0) {
            _uiState.update { it.copy(mergeStatus = ArtistMergeStatus.NotSaved, isConfirming = false) }
            return
        }
        if (state.mergeStatus is ArtistMergeStatus.Processing || state.selected.isEmpty()) return
        val keepId = state.keepArtistId ?: source.id
        val others = state.mergeGroup.map { it.id }.filter { it != keepId }

        viewModelScope.launch {
            _uiState.update { it.copy(mergeStatus = ArtistMergeStatus.Processing, isConfirming = false) }
            try {
                artistMergeRepository.mergeArtistsInto(keepId, others)
                _uiState.update {
                    it.copy(mergeStatus = ArtistMergeStatus.Success(keepId, sourceKept = keepId == source.id))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Something changed underneath the dialog (another merge, a repair pass). Drop
                // the stale picks and refresh the results so the next attempt uses live rows.
                _uiState.update {
                    it.copy(
                        selected = emptyList(),
                        keepArtistId = null,
                        mergeStatus = ArtistMergeStatus.Error(e.message),
                    )
                }
                if (state.query.isNotBlank()) runSearch(state.query)
            }
        }
    }

    private companion object {
        const val SEARCH_DEBOUNCE_MS = 180L
    }
}
