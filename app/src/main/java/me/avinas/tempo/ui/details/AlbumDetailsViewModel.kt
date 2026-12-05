package me.avinas.tempo.ui.details

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.avinas.tempo.R
import me.avinas.tempo.data.local.entities.Album
import me.avinas.tempo.data.local.entities.Track
import me.avinas.tempo.data.repository.AlbumMergeRepository
import me.avinas.tempo.data.repository.AlbumRenameResult
import me.avinas.tempo.data.repository.StatsRepository
import me.avinas.tempo.data.stats.AlbumDetails
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.data.stats.TrackWithStats
import javax.inject.Inject

@HiltViewModel
class AlbumDetailsViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val statsRepository: StatsRepository,
    private val albumMergeRepository: AlbumMergeRepository,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val albumId: Long = checkNotNull(savedStateHandle["albumId"])

    private val _uiState = MutableStateFlow(AlbumDetailsUiState())
    val uiState: StateFlow<AlbumDetailsUiState> = _uiState.asStateFlow()

    // ponytail: single debounce job instead of a Flow; the query is a string field
    // in state, so a plain Job is the smallest thing that debounces without a Flow pipeline.
    private var searchJob: Job? = null

    private var loadJob: Job? = null

    init {
        loadAlbumDetails()
    }

    private fun loadAlbumDetails(quiet: Boolean = false, rollbackRange: TimeRange? = null) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            if (!quiet) _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                val details = statsRepository.getAlbumDetails(albumId, _uiState.value.selectedTimeRange)
                // Deduplicate tracks once in ViewModel instead of on every recomposition
                val deduplicatedDetails = details.copy(
                    tracks = details.tracks.distinctBy { it.track.id }
                )

                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isRangeLoading = false,
                        albumDetails = deduplicatedDetails,
                        error = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { state ->
                    if (quiet && rollbackRange != null && state.albumDetails != null) {
                        state.copy(
                            selectedTimeRange = rollbackRange,
                            isRangeLoading = false,
                            snackbarMessage = context.getString(R.string.details_error_range_load),
                        )
                    } else {
                        state.copy(
                            isLoading = false,
                            isRangeLoading = false,
                            error = context.getString(R.string.details_error_load_album),
                        )
                    }
                }
            }
        }
    }

    fun refresh() {
        loadAlbumDetails()
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    /** Switch the time filter; the page stays on screen while the new range loads. */
    fun onTimeRangeSelected(range: TimeRange) {
        val previousRange = _uiState.value.selectedTimeRange
        if (previousRange == range) return
        _uiState.update { it.copy(selectedTimeRange = range, isRangeLoading = true) }
        loadAlbumDetails(quiet = true, rollbackRange = previousRange)
    }

    fun toggleEditMode() {
        _uiState.update { it.copy(isEditMode = !it.isEditMode) }
    }

    fun openAddDialog() {
        _uiState.update { it.copy(addDialogVisible = true, addQuery = "", addResults = emptyList()) }
        searchCandidates("")
    }

    fun closeAddDialog() {
        searchJob?.cancel()
        _uiState.update { it.copy(addDialogVisible = false, addQuery = "", addResults = emptyList()) }
    }

    fun onAddQueryChange(query: String) {
        _uiState.update { it.copy(addQuery = query) }
        searchCandidates(query)
    }

    private fun searchCandidates(query: String) {
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            // ponytail: fixed 220ms debounce; skip leading-edge for blank queries so the
            // dialog shows all candidates immediately on open.
            if (query.isNotBlank()) delay(220)
            _uiState.update { it.copy(isSearching = true) }
            try {
                val results = statsRepository.getCandidateTracksForAlbum(albumId, query)
                val existingIds = _uiState.value.albumDetails
                    ?.tracks?.map { it.track.id }?.toSet() ?: emptySet()
                _uiState.update {
                    it.copy(
                        addResults = results.filter { track -> track.id !in existingIds },
                        isSearching = false
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isSearching = false) }
            }
        }
    }

    fun addTrackToAlbum(track: Track) {
        viewModelScope.launch {
            try {
                statsRepository.addTrackToAlbum(albumId, track.id)
                _uiState.update { it.copy(addDialogVisible = false) }
                loadAlbumDetails()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(snackbarMessage = context.getString(R.string.details_error_album_add_track))
                }
            }
        }
    }

    fun requestRemove(track: TrackWithStats) {
        _uiState.update { it.copy(pendingRemove = track) }
    }

    fun cancelRemove() {
        _uiState.update { it.copy(pendingRemove = null) }
    }

    fun showEditTitleDialog() {
        _uiState.update {
            it.copy(
                showEditTitleDialog = true,
                editTitleError = null,
                mergeTargetAlbum = null,
            )
        }
    }

    fun dismissEditTitleDialog() {
        _uiState.update {
            it.copy(
                showEditTitleDialog = false,
                isSavingTitle = false,
                editTitleError = null,
                mergeTargetAlbum = null,
            )
        }
    }

    fun clearEditTitleWarnings() {
        _uiState.update {
            if (it.editTitleError == null) it
            else it.copy(editTitleError = null)
        }
    }

    fun updateAlbumTitle(newTitle: String) {
        val trimmed = newTitle.trim()
        val currentTitle = _uiState.value.albumDetails?.album?.title

        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(editTitleError = context.getString(R.string.details_edit_album_empty)) }
            return
        }
        if (currentTitle != null && trimmed == currentTitle) {
            _uiState.update { it.copy(editTitleError = context.getString(R.string.details_edit_album_unchanged)) }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSavingTitle = true, editTitleError = null, mergeTargetAlbum = null) }
            try {
                when (val result = albumMergeRepository.renameAlbum(albumId, trimmed)) {
                    is AlbumRenameResult.Success -> {
                        _uiState.update { state ->
                            state.copy(
                                isSavingTitle = false,
                                showEditTitleDialog = false,
                                editTitleError = null,
                                mergeTargetAlbum = null,
                                albumDetails = state.albumDetails?.let { details ->
                                    details.copy(album = details.album.copy(title = trimmed))
                                },
                            )
                        }
                        loadAlbumDetails(quiet = true)
                    }
                    is AlbumRenameResult.DuplicateFound -> {
                        _uiState.update {
                            it.copy(
                                isSavingTitle = false,
                                mergeTargetAlbum = result.targetAlbum,
                            )
                        }
                    }
                    is AlbumRenameResult.NotFound, is AlbumRenameResult.Failure -> {
                        _uiState.update {
                            it.copy(
                                isSavingTitle = false,
                                editTitleError = context.getString(R.string.details_edit_album_error_save),
                            )
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(
                        isSavingTitle = false,
                        editTitleError = context.getString(R.string.details_edit_album_error_save),
                    )
                }
            }
        }
    }

    fun confirmEditTitleMerge() {
        val target = _uiState.value.mergeTargetAlbum ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingTitle = true, editTitleError = null) }
            try {
                val merged = albumMergeRepository.mergeAlbums(albumId, target.id)
                if (!merged) {
                    _uiState.update {
                        it.copy(
                            isSavingTitle = false,
                            editTitleError = context.getString(R.string.details_edit_album_error_merge),
                        )
                    }
                    return@launch
                }
                _uiState.update {
                    it.copy(
                        isSavingTitle = false,
                        showEditTitleDialog = false,
                        mergeTargetAlbum = null,
                        editTitleError = null,
                        mergedNavigateToAlbumId = target.id,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(
                        isSavingTitle = false,
                        editTitleError = context.getString(R.string.details_edit_album_error_merge),
                    )
                }
            }
        }
    }

    fun cancelEditTitleMerge() {
        _uiState.update { it.copy(mergeTargetAlbum = null, editTitleError = null) }
    }

    fun consumeMergedNavigation() {
        _uiState.update { it.copy(mergedNavigateToAlbumId = null) }
    }

    fun confirmRemove() {
        val track = _uiState.value.pendingRemove ?: return
        viewModelScope.launch {
            try {
                statsRepository.removeTrackFromAlbum(albumId, track.track.id)
                _uiState.update { it.copy(pendingRemove = null) }
                loadAlbumDetails()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        pendingRemove = null,
                        snackbarMessage = context.getString(R.string.details_error_album_remove_track),
                    )
                }
            }
        }
    }
}

@androidx.compose.runtime.Immutable
data class AlbumDetailsUiState(
    val isLoading: Boolean = true,
    val albumDetails: AlbumDetails? = null,
    val selectedTimeRange: TimeRange = TimeRange.ALL_TIME,
    val isRangeLoading: Boolean = false,
    val error: String? = null,
    val snackbarMessage: String? = null,
    val isEditMode: Boolean = false,
    val addDialogVisible: Boolean = false,
    val addQuery: String = "",
    val addResults: List<Track> = emptyList(),
    val isSearching: Boolean = false,
    val pendingRemove: TrackWithStats? = null,
    val showEditTitleDialog: Boolean = false,
    val isSavingTitle: Boolean = false,
    val editTitleError: String? = null,
    val mergeTargetAlbum: Album? = null,
    val mergedNavigateToAlbumId: Long? = null,
)
