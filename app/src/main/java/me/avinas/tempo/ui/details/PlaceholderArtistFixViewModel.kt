package me.avinas.tempo.ui.details

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import me.avinas.tempo.data.local.dao.TrackArtistDao
import me.avinas.tempo.data.local.dao.TrackDao
import me.avinas.tempo.data.repository.LibraryEditRepository
import me.avinas.tempo.data.youtube.YouTubeArtistLookup
import me.avinas.tempo.data.youtube.YouTubeCreditParser
import me.avinas.tempo.utils.LibrarySearch
import javax.inject.Inject

/** One song under the placeholder artist and what the lookup found for it. */
data class PlaceholderSongUi(
    val trackId: Long,
    val title: String,
    val album: String?,
    val artUrl: String?,
    val youtubeId: String?,
    val lookup: LookupState = if (youtubeId.isNullOrBlank()) LookupState.NoVideo else LookupState.Waiting,
    val checked: Boolean = false,
) {
    val suggestion: YouTubeCreditParser.Suggestion? get() = (lookup as? LookupState.Found)?.suggestion
    val listenUrl: String
        get() = youtubeId?.takeIf { it.isNotBlank() }?.let { "https://music.youtube.com/watch?v=$it" }
            ?: "https://music.youtube.com/search?q=${android.net.Uri.encode(title)}"
}

sealed interface LookupState {
    data object NoVideo : LookupState
    data object Waiting : LookupState
    data object Looking : LookupState
    data class Found(val suggestion: YouTubeCreditParser.Suggestion) : LookupState
    data object NotFound : LookupState
}

data class PlaceholderFixUiState(
    val isLoading: Boolean = true,
    val songs: List<PlaceholderSongUi> = emptyList(),
    val hasStarted: Boolean = false,
    val isLookingUp: Boolean = false,
    val isApplying: Boolean = false,
    val failed: Boolean = false,
    val outcome: LibraryEditOutcome.Moved? = null,
) {
    val lookedUp: Int get() = songs.count { it.lookup is LookupState.Found || it.lookup == LookupState.NotFound }
    val lookupTotal: Int get() = songs.count { it.lookup != LookupState.NoVideo }
    val checkedCount: Int get() = songs.count { it.checked && it.suggestion != null }
}

/**
 * "Find real artists" for songs filed under a placeholder artist ("Release", "Video", ...).
 *
 * Runs only when the user taps the button: each song's YouTube video id is looked up through
 * YouTube's public oEmbed endpoint, the channel/title become a suggested artist, confident
 * suggestions are pre-ticked, and one Apply moves every ticked song to its artist (new artists
 * are created, exact duplicates are merged).
 */
@HiltViewModel
class PlaceholderArtistFixViewModel @Inject constructor(
    private val trackDao: TrackDao,
    private val trackArtistDao: TrackArtistDao,
    private val lookup: YouTubeArtistLookup,
    private val repository: LibraryEditRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(PlaceholderFixUiState())
    val uiState: StateFlow<PlaceholderFixUiState> = _uiState.asStateFlow()

    private var artistId: Long = -1
    private var lookupJob: Job? = null

    fun load(artistId: Long) {
        if (this.artistId == artistId) return
        this.artistId = artistId
        viewModelScope.launch {
            val tracks = (trackArtistDao.getTracksForArtist(artistId) + trackDao.getTracksByPrimaryArtist(artistId))
                .distinctBy { it.id }
                .sortedBy { it.title.lowercase() }
            _uiState.value = PlaceholderFixUiState(
                isLoading = false,
                songs = tracks.map { PlaceholderSongUi(it.id, it.title, it.album, it.albumArtUrl, it.youtubeId) },
            )
        }
    }

    fun startLookup() {
        if (lookupJob?.isActive == true) return
        _uiState.update { it.copy(hasStarted = true, isLookingUp = true) }
        lookupJob = viewModelScope.launch {
            val gate = Semaphore(PARALLEL_LOOKUPS)
            _uiState.value.songs
                .filter { it.lookup == LookupState.Waiting || it.lookup == LookupState.NotFound }
                .map { song ->
                    async {
                        gate.withPermit {
                            updateSong(song.trackId) { it.copy(lookup = LookupState.Looking) }
                            val info = song.youtubeId?.let { lookup.lookup(it) }
                            val suggestion = info?.let { YouTubeCreditParser.suggest(it, song.title) }
                            updateSong(song.trackId) {
                                it.copy(
                                    lookup = suggestion?.let(LookupState::Found) ?: LookupState.NotFound,
                                    checked = suggestion != null && suggestion.confidence != YouTubeCreditParser.Confidence.LOW,
                                )
                            }
                        }
                    }
                }
                .awaitAll()
            _uiState.update { it.copy(isLookingUp = false) }
        }
    }

    fun toggle(trackId: Long) = updateSong(trackId) { if (it.suggestion != null) it.copy(checked = !it.checked) else it }

    fun apply() {
        val state = _uiState.value
        if (state.isApplying || state.checkedCount == 0) return
        lookupJob?.cancel()
        viewModelScope.launch {
            _uiState.update { it.copy(isApplying = true, isLookingUp = false, failed = false) }
            try {
                // Group by folded name so "Daft Punk" and "daft punk" land on one artist.
                val groups = state.songs
                    .filter { it.checked && it.suggestion != null }
                    .groupBy { LibrarySearch.fold(it.suggestion!!.artist) }
                var moved = 0
                var merged = 0
                var failed = 0
                var sourceDeleted = false
                for ((_, songs) in groups) {
                    val name = songs.first().suggestion!!.artist
                    val result = repository.moveTracksToArtist(
                        songs.map { it.trackId },
                        artistId,
                        LibraryEditRepository.ArtistTarget(null, name),
                        refresh = false,
                    )
                    moved += result.moved
                    merged += result.mergedDuplicates
                    failed += result.failed
                    sourceDeleted = sourceDeleted || result.sourceArtistDeleted
                }
                if (moved > 0) repository.refreshAfterMoves()
                val movedIds = groups.values.flatten().mapTo(HashSet()) { it.trackId }
                _uiState.update {
                    it.copy(
                        isApplying = false,
                        songs = it.songs.filterNot { song -> song.trackId in movedIds },
                        outcome = LibraryEditOutcome.Moved(moved, merged, failed, "", sourceDeleted, targetArtistCount = groups.size),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("PlaceholderArtistFix", "Applying suggestions failed", e)
                _uiState.update { it.copy(isApplying = false, failed = true) }
            }
        }
    }

    fun consumeOutcome() {
        _uiState.update { it.copy(outcome = null) }
    }

    private fun updateSong(trackId: Long, transform: (PlaceholderSongUi) -> PlaceholderSongUi) {
        _uiState.update { state -> state.copy(songs = state.songs.map { if (it.trackId == trackId) transform(it) else it }) }
    }

    private companion object {
        const val PARALLEL_LOOKUPS = 4
    }
}
