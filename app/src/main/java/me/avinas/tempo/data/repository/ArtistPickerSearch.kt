package me.avinas.tempo.data.repository

import me.avinas.tempo.data.local.dao.ArtistAliasDao
import me.avinas.tempo.data.local.dao.ArtistDao
import me.avinas.tempo.data.local.entities.Artist
import me.avinas.tempo.utils.LibrarySearch
import javax.inject.Inject

/**
 * Artist search shared by every picker that edits the library (merge artist, move songs,
 * edit a song's artists). Ranks every artist name and alias with [LibrarySearch], then breaks
 * ties by play count so the artist you actually listen to sits above a same-named stray.
 */
class ArtistPickerSearch @Inject constructor(
    private val artistDao: ArtistDao,
    private val artistAliasDao: ArtistAliasDao,
) {
    suspend fun search(query: String, excludeIds: Set<Long> = emptySet()): List<Artist> {
        if (LibrarySearch.fold(query).isEmpty()) return emptyList()
        val candidates = artistDao.getAllArtistNames().map { LibrarySearch.Candidate(it.id, it.name) } +
            artistAliasDao.getAllSync().map { LibrarySearch.Candidate(it.targetArtistId, it.originalName) }
        val ranked = LibrarySearch.rank(query, candidates, excludeIds).take(CANDIDATE_LIMIT)
        if (ranked.isEmpty()) return emptyList()
        val ids = ranked.map { it.id }
        val rows = ids.chunked(SQL_CHUNK).flatMap { artistDao.getArtistsForPicker(it) }
        val plays = playCounts(ids)
        val order = ranked.withIndex().associate { (index, match) -> match.id to (match.tier to index) }
        return rows
            .filter { it.id in order }
            .sortedWith(
                compareBy<Artist> { order.getValue(it.id).first }
                    .thenByDescending { plays[it.id] ?: 0 }
                    .thenBy { order.getValue(it.id).second }
            )
            .take(RESULT_LIMIT)
    }

    suspend fun playCounts(artistIds: List<Long>): Map<Long, Int> =
        artistIds.distinct().chunked(SQL_CHUNK)
            .flatMap { artistDao.getPlayCounts(it) }
            .associate { it.artistId to it.playCount }

    private companion object {
        const val CANDIDATE_LIMIT = 200
        const val RESULT_LIMIT = 50
        const val SQL_CHUNK = 500
    }
}
