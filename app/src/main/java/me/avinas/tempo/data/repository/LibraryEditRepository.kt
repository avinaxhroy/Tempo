package me.avinas.tempo.data.repository

import android.util.Log
import kotlinx.coroutines.CancellationException
import me.avinas.tempo.data.local.dao.AlbumDao
import me.avinas.tempo.data.local.dao.AlbumSearchResult
import me.avinas.tempo.data.local.dao.ArtistDao
import me.avinas.tempo.data.local.dao.TrackArtistDao
import me.avinas.tempo.data.local.dao.TrackDao
import me.avinas.tempo.data.local.entities.Album
import me.avinas.tempo.data.local.entities.Artist
import me.avinas.tempo.data.local.entities.ArtistRole
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Bulk edits on many songs at once: move to another artist, put in an album (including one the
 * user creates), take out of an album, merge into one song.
 *
 * Every per-song step reuses the single-song code paths ([TrackCreditRepository],
 * [TrackAliasRepository]) so aliases, the scrobble archive and listening history stay as
 * consistent as they are for one-at-a-time edits; caches are refreshed once at the end instead
 * of once per song.
 */
@Singleton
class LibraryEditRepository @Inject constructor(
    private val trackDao: TrackDao,
    private val artistDao: ArtistDao,
    private val albumDao: AlbumDao,
    private val trackArtistDao: TrackArtistDao,
    private val trackCreditRepository: TrackCreditRepository,
    private val trackAliasRepository: TrackAliasRepository,
    private val statsRepository: StatsRepository,
    private val albumMergeRepository: AlbumMergeRepository,
) {
    /** Where songs should go: an existing artist row, or a name to find or create. */
    data class ArtistTarget(val artistId: Long?, val name: String)

    data class MoveResult(
        val moved: Int,
        /** Songs that turned out to be exact duplicates of one already under the target, and were merged into it. */
        val mergedDuplicates: Int,
        val failed: Int,
        /** The source artist had nothing left and was removed (e.g. an emptied "Release"). */
        val sourceArtistDeleted: Boolean,
    )

    /**
     * Credit [trackIds] to [target] instead of [fromArtistId] (or instead of their main artist
     * when [fromArtistId] is null or not credited). Featured artists are kept.
     */
    suspend fun moveTracksToArtist(
        trackIds: List<Long>,
        fromArtistId: Long?,
        target: ArtistTarget,
        refresh: Boolean = true,
    ): MoveResult {
        var moved = 0
        var merged = 0
        var failed = 0
        for (trackId in trackIds.distinct()) {
            try {
                val credits = creditsWithReplacement(trackId, fromArtistId, target) ?: continue
                trackCreditRepository.updateTrackArtists(trackId, credits, refresh = false).getOrThrow()
                moved++
                if (mergeIntoExistingTwin(trackId)) merged++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not move track $trackId to '${target.name}'", e)
                failed++
            }
        }
        val sourceDeleted = fromArtistId != null && moved > 0 && deleteIfEmpty(fromArtistId)
        if (moved > 0 && refresh) trackCreditRepository.refreshAfterEdits()
        return MoveResult(moved, merged, failed, sourceDeleted)
    }

    private suspend fun creditsWithReplacement(
        trackId: Long,
        fromArtistId: Long?,
        target: ArtistTarget,
    ): List<EditableArtistCredit>? {
        trackDao.getTrackById(trackId) ?: return null
        val current = trackArtistDao.getRelationshipsForTrack(trackId)
            .sortedBy { it.creditOrder }
            .mapNotNull { rel ->
                artistDao.getArtistById(rel.artistId)?.let { EditableArtistCredit(it.id, it.name, rel.role) }
            }
        val replacement = EditableArtistCredit(target.artistId?.takeIf { it > 0 }, target.name.trim())
        if (current.isEmpty()) return listOf(replacement)
        val index = current.indexOfFirst { it.artistId == fromArtistId }
            .takeIf { it >= 0 }
            ?: current.indexOfFirst { it.role == ArtistRole.PRIMARY }.takeIf { it >= 0 }
            ?: 0
        return current.toMutableList().apply { this[index] = replacement.copy(role = this[index].role) }
    }

    /**
     * After a move, the song may now be an exact copy of one the target already had (same title,
     * same credits). Two rows for one song split its play count, so fold the moved one in.
     */
    private suspend fun mergeIntoExistingTwin(trackId: Long): Boolean {
        val track = trackDao.getTrackById(trackId) ?: return false
        val twin = trackDao.findDuplicateOf(trackId, track.title, track.artist) ?: return false
        return trackAliasRepository.mergeTracks(trackId, twin.id)
    }

    private suspend fun deleteIfEmpty(artistId: Long): Boolean {
        if (trackArtistDao.getTrackCountForArtist(artistId) > 0) return false
        if (trackDao.getTracksByPrimaryArtist(artistId).isNotEmpty()) return false
        artistDao.deleteById(artistId)
        return true
    }

    /**
     * Merge every song in [otherTrackIds] into [keepTrackId]: their plays move over, their
     * titles become aliases and the rows go away.
     *
     * @return how many songs were merged.
     */
    suspend fun mergeTracks(keepTrackId: Long, otherTrackIds: List<Long>): Int =
        otherTrackIds.distinct().filter { it != keepTrackId }.count { trackAliasRepository.mergeTracks(it, keepTrackId) }

    /**
     * The artist most of [trackIds] are by (their primary artist): the natural owner of an album
     * made from a selection that came from a mixed list such as Stats.
     */
    suspend fun dominantArtist(trackIds: List<Long>): Artist? {
        val id = trackIds.distinct().chunked(SQL_CHUNK)
            .flatMap { trackDao.getTracksByIdsRaw(it) }
            .mapNotNull { it.primaryArtistId }
            .groupingBy { it }.eachCount()
            .maxByOrNull { it.value }?.key ?: return null
        return artistDao.getArtistById(id)
    }

    /** An album as the charts know it: its title and the artist it is credited to. */
    data class AlbumRef(val title: String, val artistName: String)

    /**
     * Merge every album in [others] into [keep]: songs that exist on both are merged, the rest
     * move over, and the other albums go away.
     *
     * @return how many albums were merged into [keep].
     */
    suspend fun mergeAlbums(keep: AlbumRef, others: List<AlbumRef>): Int {
        val keepId = statsRepository.getAlbumIdByTitleAndArtist(keep.title, keep.artistName)
            ?: error("Album '${keep.title}' not found")
        var merged = 0
        for (other in others.distinct()) {
            if (other == keep) continue
            val otherId = statsRepository.getAlbumIdByTitleAndArtist(other.title, other.artistName) ?: continue
            if (otherId != keepId && albumMergeRepository.mergeAlbums(otherId, keepId)) merged++
        }
        return merged
    }

    suspend fun albumsForArtist(artistId: Long): List<AlbumSearchResult> =
        albumDao.getAlbumsByArtistWithArtist(artistId)

    suspend fun searchAlbums(query: String): List<AlbumSearchResult> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        return albumDao.searchAlbumsWithArtist(trimmed, null, 40)
    }

    /** Find the artist's album called [title], or create it as a custom album. */
    suspend fun createAlbum(title: String, artistId: Long): Album {
        val clean = title.trim()
        require(clean.isNotEmpty()) { "Album title is empty" }
        albumDao.findForArtist(clean, artistId)?.let { return it }
        val album = Album(
            title = clean,
            artistId = artistId,
            releaseYear = null,
            artworkUrl = null,
            releaseType = Album.RELEASE_TYPE_CUSTOM,
        )
        val id = albumDao.insert(album)
        return if (id > 0) album.copy(id = id) else checkNotNull(albumDao.findForArtist(clean, artistId))
    }

    /** Put [trackIds] in [albumId]. Returns how many songs changed album. */
    suspend fun addTracksToAlbum(trackIds: List<Long>, albumId: Long): Int {
        val album = albumDao.getAlbumById(albumId) ?: error("Album $albumId not found")
        var changed = 0
        for (track in trackIds.distinct().chunked(SQL_CHUNK).flatMap { trackDao.getTracksByIdsRaw(it) }) {
            if (track.album == album.title) continue
            trackDao.setTrackAlbum(track.id, album.title)
            changed++
        }
        if (changed > 0) refresh()
        return changed
    }

    suspend fun removeTracksFromAlbum(trackIds: List<Long>): Int {
        trackIds.distinct().forEach { trackDao.setTrackAlbum(it, null) }
        if (trackIds.isNotEmpty()) refresh()
        return trackIds.distinct().size
    }

    /** Refresh caches once after several [moveTracksToArtist] calls made with `refresh = false`. */
    suspend fun refreshAfterMoves() = trackCreditRepository.refreshAfterEdits()

    private suspend fun refresh() {
        statsRepository.invalidateCache()
        statsRepository.notifyMetadataUpdate()
    }

    private companion object {
        const val TAG = "LibraryEditRepository"
        const val SQL_CHUNK = 500
    }
}
