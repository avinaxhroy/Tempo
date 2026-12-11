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
import me.avinas.tempo.data.local.dao.AlbumSearchResult
import me.avinas.tempo.data.local.entities.Artist
import me.avinas.tempo.data.repository.ArtistPickerSearch
import me.avinas.tempo.data.repository.LibraryEditRepository
import me.avinas.tempo.utils.LibrarySearch
import javax.inject.Inject

/** What the user asked to do with the selected songs. */
enum class SongEditAction { MOVE_TO_ARTIST, ADD_TO_ALBUM, MERGE }

/** The finished edit, so the page can say what happened and reload. */
sealed interface LibraryEditOutcome {
    data class Moved(
        val moved: Int,
        val mergedDuplicates: Int,
        val failed: Int,
        val targetName: String,
        val sourceArtistDeleted: Boolean,
        val targetArtistCount: Int = 1,
    ) : LibraryEditOutcome

    data class AddedToAlbum(val count: Int, val albumTitle: String) : LibraryEditOutcome
    data class Merged(val count: Int) : LibraryEditOutcome
    data class MergedAlbums(val count: Int, val keptTitle: String) : LibraryEditOutcome
}

data class LibraryEditUiState(
    val query: String = "",
    val artistResults: List<Artist> = emptyList(),
    val playCounts: Map<Long, Int> = emptyMap(),
    val isSearching: Boolean = false,
    val pickedArtist: Artist? = null,
    /** A new artist name to create, when the user picked "Create “…”". */
    val newArtistName: String? = null,
    /** Who a new album is credited to: the page's artist, or the main artist of a mixed selection. */
    val albumArtist: Artist? = null,
    val albums: List<AlbumSearchResult> = emptyList(),
    val pickedAlbum: AlbumSearchResult? = null,
    val newAlbumTitle: String = "",
    val keepTrackId: Long? = null,
    val keepAlbum: LibraryEditRepository.AlbumRef? = null,
    val isWorking: Boolean = false,
    val failed: Boolean = false,
    val outcome: LibraryEditOutcome? = null,
) {
    /** Offer "Create “query”" unless a result already has exactly that name. */
    val canCreateArtist: Boolean
        get() {
            val folded = LibrarySearch.fold(query)
            return folded.isNotEmpty() && artistResults.none { LibrarySearch.fold(it.name) == folded }
        }

    val targetArtistName: String? get() = pickedArtist?.name ?: newArtistName
}

/**
 * Drives the bulk edit sheets opened from a multi-song selection. One instance per sheet; the
 * page reloads when [LibraryEditUiState.outcome] arrives.
 */
@HiltViewModel
class LibraryEditViewModel @Inject constructor(
    private val repository: LibraryEditRepository,
    private val artistSearch: ArtistPickerSearch,
) : ViewModel() {

    private val _uiState = MutableStateFlow(LibraryEditUiState())
    val uiState: StateFlow<LibraryEditUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null
    private var excludeArtistId: Long? = null

    // ── Move to artist ───────────────────────────────────────────

    fun startMove(fromArtistId: Long?) {
        excludeArtistId = fromArtistId
    }

    fun onArtistQueryChange(query: String) {
        _uiState.update { it.copy(query = query) }
        searchJob?.cancel()
        if (query.isBlank()) {
            _uiState.update { it.copy(artistResults = emptyList(), isSearching = false) }
            return
        }
        searchJob = viewModelScope.launch {
            delay(SEARCH_DEBOUNCE_MS)
            _uiState.update { it.copy(isSearching = true) }
            try {
                val results = artistSearch.search(query, setOfNotNull(excludeArtistId))
                val plays = artistSearch.playCounts(results.map { it.id })
                _uiState.update { it.copy(artistResults = results, playCounts = it.playCounts + plays, isSearching = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isSearching = false) }
            }
        }
    }

    fun pickArtist(artist: Artist) {
        _uiState.update { it.copy(pickedArtist = artist, newArtistName = null, failed = false) }
    }

    fun pickNewArtist() {
        val name = _uiState.value.query.trim().takeIf { it.isNotEmpty() } ?: return
        _uiState.update { it.copy(pickedArtist = null, newArtistName = name, failed = false) }
    }

    fun move(trackIds: List<Long>, fromArtistId: Long?) {
        val state = _uiState.value
        val name = state.targetArtistName ?: return
        perform {
            val result = repository.moveTracksToArtist(
                trackIds,
                fromArtistId,
                LibraryEditRepository.ArtistTarget(state.pickedArtist?.id, name),
            )
            if (result.moved == 0) error("Nothing moved")
            LibraryEditOutcome.Moved(result.moved, result.mergedDuplicates, result.failed, name, result.sourceArtistDeleted)
        }
    }

    // ── Albums ───────────────────────────────────────────────────

    /** Pick the album owner ([artist], or the main artist of [trackIds]) and load their albums. */
    fun prepareAlbum(trackIds: List<Long>, artist: Artist?) {
        viewModelScope.launch {
            val owner = artist?.takeIf { it.id > 0 }
                ?: runCatching { repository.dominantArtist(trackIds) }.getOrNull()
                ?: return@launch
            val albums = runCatching { repository.albumsForArtist(owner.id) }.getOrDefault(emptyList())
            _uiState.update { it.copy(albumArtist = owner, albums = albums) }
        }
    }

    fun pickAlbum(album: AlbumSearchResult) {
        _uiState.update { it.copy(pickedAlbum = album, newAlbumTitle = "", failed = false) }
    }

    fun onNewAlbumTitleChange(title: String) {
        _uiState.update { it.copy(newAlbumTitle = title, pickedAlbum = if (title.isBlank()) it.pickedAlbum else null, failed = false) }
    }

    fun addToAlbum(trackIds: List<Long>) {
        val state = _uiState.value
        val newTitle = state.newAlbumTitle.trim()
        val artistId = state.albumArtist?.id ?: return
        if (state.pickedAlbum == null && newTitle.isEmpty()) return
        perform {
            val (albumId, title) = state.pickedAlbum?.let { it.id to it.title }
                ?: repository.createAlbum(newTitle, artistId).let { it.id to it.title }
            repository.addTracksToAlbum(trackIds, albumId)
            LibraryEditOutcome.AddedToAlbum(trackIds.size, title)
        }
    }

    // ── Merge songs ──────────────────────────────────────────────

    fun chooseKeep(trackId: Long) {
        _uiState.update { it.copy(keepTrackId = trackId) }
    }

    fun merge(trackIds: List<Long>, defaultKeep: Long) {
        val keep = _uiState.value.keepTrackId ?: defaultKeep
        perform {
            val merged = repository.mergeTracks(keep, trackIds)
            if (merged == 0) error("Nothing merged")
            LibraryEditOutcome.Merged(merged + 1)
        }
    }

    /** Clear a delivered outcome; the edit is done, so the picks start fresh next time. */
    fun consumeOutcome() {
        _uiState.value = LibraryEditUiState()
    }

    fun chooseKeepAlbum(album: LibraryEditRepository.AlbumRef) {
        _uiState.update { it.copy(keepAlbum = album) }
    }

    fun mergeAlbums(albums: List<LibraryEditRepository.AlbumRef>, defaultKeep: LibraryEditRepository.AlbumRef) {
        val keep = _uiState.value.keepAlbum ?: defaultKeep
        perform {
            val merged = repository.mergeAlbums(keep, albums)
            if (merged == 0) error("Nothing merged")
            LibraryEditOutcome.MergedAlbums(merged + 1, keep.title)
        }
    }

    private fun perform(block: suspend () -> LibraryEditOutcome) {
        if (_uiState.value.isWorking) return
        viewModelScope.launch {
            _uiState.update { it.copy(isWorking = true, failed = false) }
            try {
                val outcome = block()
                _uiState.update { it.copy(isWorking = false, outcome = outcome) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("LibraryEditViewModel", "Library edit failed", e)
                _uiState.update { it.copy(isWorking = false, failed = true) }
            }
        }
    }

    private companion object {
        const val SEARCH_DEBOUNCE_MS = 180L
    }
}
