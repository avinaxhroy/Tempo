package me.avinas.tempo.ui.details

import android.content.Context
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.avinas.tempo.R
import me.avinas.tempo.data.local.entities.Artist
import me.avinas.tempo.data.repository.StatsRepository
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.data.stats.TopTrack
import javax.inject.Inject

enum class ArtistSongsSort {
    PLAYS,
    TIME,
    TITLE,
}

@Immutable
data class ArtistAllSongsUiState(
    val artistName: String = "",
    val artist: Artist? = null,
    val timeRange: TimeRange = TimeRange.ALL_TIME,
    val songs: List<TopTrack> = emptyList(),
    val isLoading: Boolean = true,
    val error: String? = null,
    val searchQuery: String = "",
    val sort: ArtistSongsSort = ArtistSongsSort.PLAYS,
    val snackbarMessage: String? = null,
)

@HiltViewModel
class ArtistAllSongsViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val statsRepository: StatsRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    companion object {
        private const val TAG = "ArtistAllSongsVM"
    }

    private val initialArtistId: Long = savedStateHandle["artistId"] ?: 0L
    private val initialArtistName: String? = savedStateHandle.get<String>("artistName")?.takeIf { it.isNotBlank() }
    private val timeRange: TimeRange = savedStateHandle.get<String>("timeRange")
        ?.let { runCatching { TimeRange.valueOf(it) }.getOrNull() }
        ?: TimeRange.ALL_TIME

    private var resolvedArtistId: Long? = initialArtistId.takeIf { it > 0L }
    private var loadJob: Job? = null

    private val _uiState = MutableStateFlow(
        ArtistAllSongsUiState(
            artistName = initialArtistName.orEmpty(),
            timeRange = timeRange,
        ),
    )
    val uiState: StateFlow<ArtistAllSongsUiState> = _uiState.asStateFlow()

    init {
        load(showLoading = true)
    }

    fun retry() {
        load(showLoading = true)
    }

    fun reloadAfterLibraryEdit() {
        load(showLoading = false)
    }

    fun onSearchQueryChange(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun onSortSelected(sort: ArtistSongsSort) {
        _uiState.update { it.copy(sort = sort) }
    }

    fun showLibraryEditMessage(message: String) {
        _uiState.update { it.copy(snackbarMessage = message) }
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    private fun load(showLoading: Boolean) {
        val artistId = resolvedArtistId
        val name = initialArtistName ?: _uiState.value.artist?.name
        if (artistId == null && name.isNullOrBlank()) {
            _uiState.update {
                it.copy(
                    isLoading = false,
                    error = context.getString(R.string.details_artist_not_found),
                )
            }
            return
        }

        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            if (showLoading) {
                _uiState.update { it.copy(isLoading = true, error = null) }
            }
            try {
                val (details, songs) = coroutineScope {
                    val detailsDeferred = async {
                        when {
                            artistId != null -> statsRepository.getArtistDetails(artistId, timeRange)
                            !name.isNullOrBlank() -> statsRepository.getArtistDetailsByName(name, timeRange)
                            else -> null
                        }
                    }
                    val songsDeferred = async {
                        when {
                            artistId != null -> statsRepository.getAllTracksForArtist(artistId, timeRange)
                            !name.isNullOrBlank() -> statsRepository.getAllTracksForArtistByName(name, timeRange)
                            else -> emptyList()
                        }
                    }
                    detailsDeferred.await() to songsDeferred.await()
                }
                details?.artist?.id?.takeIf { it > 0L }?.let { resolvedArtistId = it }
                _uiState.update { state ->
                    state.copy(
                        artistName = details?.artist?.name ?: state.artistName,
                        artist = details?.artist ?: state.artist,
                        songs = songs,
                        isLoading = false,
                        error = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load all songs for artist", e)
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        error = context.getString(R.string.details_error_load_artist),
                    )
                }
            }
        }
    }
}
