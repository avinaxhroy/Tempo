package me.avinas.tempo.data.repository

import android.util.Log
import me.avinas.tempo.data.local.AppDatabase
import me.avinas.tempo.data.local.withWriteTransaction
import me.avinas.tempo.data.local.ArchiveTimestampCodec
import me.avinas.tempo.data.local.dao.AlbumDao
import me.avinas.tempo.data.local.dao.ArtistAliasDao
import me.avinas.tempo.data.local.dao.ArtistDao
import me.avinas.tempo.data.local.dao.ScrobbleArchiveDao
import me.avinas.tempo.data.local.dao.TrackArtistDao
import me.avinas.tempo.data.local.dao.TrackDao
import me.avinas.tempo.data.local.entities.Album
import me.avinas.tempo.data.local.entities.AlbumArtSource
import me.avinas.tempo.data.local.entities.Artist
import me.avinas.tempo.data.local.entities.ArtistAlias
import me.avinas.tempo.data.local.entities.ScrobbleArchive
import me.avinas.tempo.utils.ArtistNameReplacer
import me.avinas.tempo.utils.ArtistParser
import javax.inject.Inject
import me.avinas.tempo.data.analytics.AnalyticsTracker
import me.avinas.tempo.data.analytics.FeatureFirstUsed
import me.avinas.tempo.data.analytics.TempoFeature
import javax.inject.Singleton

/**
 * Repository for managing artist merging operations.
 * 
 * When merging artists:
 * 1. Creates an alias from source -> target for future lookups
 * 2. Re-links all tracks from source artist to target
 * 3. Copies useful metadata from source to target (if target lacks it)
 * 4. Deletes the source artist
 * 
 * This consolidates listening history under a single canonical artist.
 */
@Singleton
open class ArtistMergeRepository @Inject constructor(
    private val artistAliasDao: ArtistAliasDao,
    private val artistDao: ArtistDao,
    private val trackArtistDao: TrackArtistDao,
    private val trackDao: TrackDao,
    private val albumDao: AlbumDao,
    private val scrobbleArchiveDao: ScrobbleArchiveDao,
    private val database: AppDatabase,
    private val statsRepository: StatsRepository,
    private val tracker: AnalyticsTracker
) {
    companion object {
        private const val TAG = "ArtistMergeRepository"
    }

    private val artistSearch = ArtistPickerSearch(artistDao, artistAliasDao)

    /** The alias recorded for a normalized artist name, if any. */
    suspend fun findAlias(normalizedName: String): ArtistAlias? {
        return artistAliasDao.findAlias(normalizedName)
    }
    
    suspend fun getAliasesForArtist(artistId: Long): List<ArtistAlias> {
        return artistAliasDao.getAliasesForArtist(artistId)
    }

    /** Map `originalName` to `targetArtistId`; false if the alias already exists or is unsafe. */
    suspend fun createAlias(originalName: String, targetArtistId: Long): Boolean {
        if (ArtistParser.isUnsafeArtistAliasName(originalName)) {
            Log.d(TAG, "Skipping unsafe artist alias for '$originalName'")
            return false
        }
        val alias = ArtistAlias.create(originalName, targetArtistId)
        val result = artistAliasDao.insertAlias(alias)
        return result > 0
    }
    
    suspend fun deleteAlias(aliasId: Long) {
        artistAliasDao.deleteById(aliasId)
    }

    /**
     * Merge `sourceArtistId` into `targetArtistId`. The source artist is deleted, and
     * aliases that pointed at it are re-pointed so chained merges keep working.
     */
    suspend fun mergeArtists(sourceArtistId: Long, targetArtistId: Long): Boolean {
        val merged = mergeArtistsInternal(sourceArtistId, targetArtistId)
        if (merged) tracker.track(FeatureFirstUsed(TempoFeature.ARTIST_MERGE))
        return merged
    }

    /**
     * Strict variant for composite operations such as rename+merge. Unlike the
     * forgiving public API, failures are thrown so the caller can report a real
     * failure instead of pretending the merge succeeded.
     */
    internal suspend fun mergeArtistsOrThrow(sourceArtistId: Long, targetArtistId: Long) {
        mergeArtistsInternal(sourceArtistId, targetArtistId, strict = true)
    }

    private suspend fun mergeArtistsInternal(
        sourceArtistId: Long,
        targetArtistId: Long,
        strict: Boolean = false
    ): Boolean {
        if (sourceArtistId == targetArtistId) {
            Log.w(TAG, "Cannot merge artist into itself")
            if (strict) throw IllegalArgumentException("Cannot merge artist into itself")
            return false
        }

        val sourceArtist = artistDao.getArtistById(sourceArtistId)
        val targetArtist = artistDao.getArtistById(targetArtistId)

        if (sourceArtist == null) {
            Log.w(TAG, "Source artist $sourceArtistId not found")
            if (strict) throw IllegalArgumentException("Source artist $sourceArtistId not found")
            return false
        }
        if (targetArtist == null) {
            Log.w(TAG, "Target artist $targetArtistId not found")
            if (strict) throw IllegalArgumentException("Target artist $targetArtistId not found")
            return false
        }

        Log.i(TAG, "Merging artist '${sourceArtist.name}' into '${targetArtist.name}'")

        return try {
            database.withWriteTransaction {
                // 1. Create or repair the alias for future lookups, unless the source
                // name is a generic/placeholder label (e.g. "Untitled", "Unknown") or
                // collapses to the same normalized key as the target.
                val sourceAliasKey = Artist.normalizeName(sourceArtist.name)
                val targetNormalizedKey = Artist.normalizeName(targetArtist.name)
                val existingSourceAlias = artistAliasDao.findAlias(sourceAliasKey)
                if (ArtistParser.isUnsafeArtistAliasName(sourceArtist.name) ||
                    sourceAliasKey == targetNormalizedKey
                ) {
                    if (existingSourceAlias != null) {
                        artistAliasDao.deleteById(existingSourceAlias.id)
                        Log.d(TAG, "Removed unsafe/self alias for '${sourceArtist.name}'")
                    } else {
                        Log.d(TAG, "Skipping alias creation for '${sourceArtist.name}'")
                    }
                } else if (existingSourceAlias != null) {
                    artistAliasDao.updateTargetArtist(existingSourceAlias.id, targetArtistId)
                    Log.d(TAG, "Re-pointed existing alias: '${sourceArtist.name}' -> '${targetArtist.name}'")
                } else {
                    val alias = ArtistAlias.create(sourceArtist.name, targetArtistId)
                    artistAliasDao.insertAlias(alias)
                    Log.d(TAG, "Created alias: '${sourceArtist.name}' -> '${targetArtist.name}'")
                }
                
                // 2. CRITICAL: Update any existing aliases that pointed to the source artist
                // This handles "chained" merges: A->B, then B->C should result in A->C
                // Using atomic update instead of delete+insert to avoid race conditions
                val existingAliases = artistAliasDao.getAliasesForArtist(sourceArtistId)
                var repointedCount = 0
                for (existingAlias in existingAliases) {
                    if (ArtistParser.isUnsafeArtistAliasName(existingAlias.originalName) ||
                        existingAlias.originalNameNormalized == targetNormalizedKey
                    ) {
                        artistAliasDao.deleteById(existingAlias.id)
                    } else {
                        artistAliasDao.updateTargetArtist(existingAlias.id, targetArtistId)
                        repointedCount++
                    }
                }
                if (repointedCount > 0) {
                    Log.d(TAG, "Re-pointed $repointedCount existing aliases to target")
                }

                // 3. Re-link all track_artists from source to target
                // Preserving role priority (PRIMARY > FEATURED) and handling credit order conflicts
                val relationships = trackArtistDao.getRelationshipsForArtist(sourceArtistId)
                var relinkedCount = 0
                var upgradedRoles = 0
                
                for (rel in relationships) {
                    val existingRels = trackArtistDao.getRelationshipsForTrack(rel.trackId)
                    val existingTargetRel = existingRels.find { it.artistId == targetArtistId }
                    
                    if (existingTargetRel == null) {
                        // No existing relationship - create new one with adjusted credit order
                        // Use max existing credit_order + 1 to avoid conflicts
                        val maxOrder = existingRels.maxOfOrNull { it.creditOrder } ?: -1
                        val newCreditOrder = if (rel.role.name == "PRIMARY") {
                            // Primary artists should come first, use original order
                            rel.creditOrder
                        } else {
                            // Featured artists come after existing ones
                            maxOrder + 1
                        }
                        trackArtistDao.insert(rel.copy(
                            artistId = targetArtistId,
                            creditOrder = newCreditOrder
                        ))
                        relinkedCount++
                    } else {
                        // Existing relationship exists - check if we should upgrade the role
                        // PRIMARY role takes precedence over FEATURED
                        if (rel.role.name == "PRIMARY" && existingTargetRel.role.name == "FEATURED") {
                            // Upgrade from FEATURED to PRIMARY
                            trackArtistDao.delete(existingTargetRel)
                            trackArtistDao.insert(existingTargetRel.copy(
                                role = rel.role,
                                creditOrder = minOf(rel.creditOrder, existingTargetRel.creditOrder)
                            ))
                            upgradedRoles++
                        }
                        // Otherwise keep existing relationship as-is
                    }
                    // Delete the old source relationship
                    trackArtistDao.delete(rel)
                }
                Log.d(TAG, "Re-linked $relinkedCount track relationships, upgraded $upgradedRoles roles")

                // 4. Update tracks.primary_artist_id references
                updatePrimaryArtistReferences(sourceArtistId, targetArtistId)

                // 4b. Re-parent albums after deduplicating same-title albums on target.
                // Without deduplicating first, merging two artists that share an album
                // title leaves duplicate Album rows under the target artist.
                val sourceAlbums = albumDao.getAlbumsForArtistSync(sourceArtistId)
                if (sourceAlbums.isNotEmpty()) {
                    val targetAlbumsByTitle = albumDao.getAlbumsForArtistSync(targetArtistId)
                        .associateBy { it.title.trim().lowercase() }
                    for (sAlbum in sourceAlbums) {
                        val matchingTarget = targetAlbumsByTitle[sAlbum.title.trim().lowercase()]
                        if (matchingTarget != null) {
                            val mergedAlbum = mergeDuplicateAlbumMetadata(sAlbum, matchingTarget)
                            if (mergedAlbum != matchingTarget) {
                                if (matchingTarget.musicbrainzId.isNullOrBlank() &&
                                    !sAlbum.musicbrainzId.isNullOrBlank()
                                ) {
                                    albumDao.update(sAlbum.copy(musicbrainzId = null))
                                }
                                albumDao.update(mergedAlbum)
                            }
                            albumDao.deleteById(sAlbum.id)
                        }
                    }
                }
                val reparentedAlbums = albumDao.reassignArtist(sourceArtistId, targetArtistId)
                if (reparentedAlbums > 0) {
                    Log.d(TAG, "Re-parented $reparentedAlbums albums to target artist")
                }

                // 5. Copy metadata from source to target if target lacks it.
                // An ID the target already has is never copied over: the UNIQUE
                // index would reject the update.
                val updatedTarget = mergeArtistMetadata(sourceArtist, targetArtist)
                if (updatedTarget != targetArtist) {
                    // If copying musicbrainzId from source to target, clear it from
                    // source first — the source still exists at this point and the
                    // UNIQUE index on musicbrainz_id would otherwise reject the update.
                    if (targetArtist.musicbrainzId.isNullOrBlank() &&
                        !sourceArtist.musicbrainzId.isNullOrBlank()
                    ) {
                        artistDao.update(sourceArtist.copy(musicbrainzId = null))
                    }
                    artistDao.update(updatedTarget)
                    Log.d(TAG, "Updated target artist metadata")
                }
                
                // 6. CRITICAL: Update tracks.artist text column
                // This is essential because stats aggregation uses this column, not track_artists!
                // First try exact match replacement
                val exactReplaced = trackDao.replaceArtistName(sourceArtist.name, targetArtist.name)
                Log.d(TAG, "Replaced artist name in $exactReplaced tracks (exact match)")
                
                // Then handle multi-artist strings (e.g., "OldArtist, OtherArtist").
                // Skip if source and target have the same name (case-insensitive).
                // The replacement runs in Kotlin over INSTR-selected candidates:
                // word-boundary safe, wildcard-safe (names with % or _ are matched
                // literally), and covers every separator (, & | / + x feat. with ...),
                // unlike the old LIKE-based SQL which only handled ", ".
                if (!sourceArtist.name.equals(targetArtist.name, ignoreCase = true)) {
                    val candidates = trackDao.getTracksContainingArtistName(sourceArtist.name)
                    var multiReplaced = 0
                    for (track in candidates) {
                        // Exact matches were already handled by replaceArtistName above
                        if (track.artist.equals(sourceArtist.name, ignoreCase = true)) continue
                        val updated = ArtistNameReplacer.replaceSegment(
                            track.artist, sourceArtist.name, targetArtist.name
                        ) ?: continue
                        trackDao.updateArtistString(track.id, updated)
                        multiReplaced++
                    }
                    Log.d(TAG, "Replaced artist name in multi-artist strings: $multiReplaced tracks")
                }

                // 6b. Rewrite compressed scrobble archive rows (Last.fm long-tail
                // history). The archive is keyed by artist name, not artist id, so
                // it was previously left pointing at the dead source identity.
                // Timestamps are union-merged in case the target already has a row
                // for the same title.
                val archiveRewritten = rewriteArchivedArtistCredits(
                    oldArtistName = sourceArtist.name,
                    newArtistName = targetArtist.name
                )
                if (archiveRewritten > 0) {
                    Log.d(TAG, "Rewrote $archiveRewritten scrobble archive rows to target identity")
                }

                // 6c. Keep track_aliases matching under both the old and new artist names.
                if (!sourceArtist.name.equals(targetArtist.name, ignoreCase = true) &&
                    !ArtistParser.isUnsafeArtistAliasName(targetArtist.name)
                ) {
                    database.trackAliasDao().duplicateAliasesForRenamedArtist(
                        oldArtistName = sourceArtist.name.trim(),
                        newArtistName = targetArtist.name.trim()
                    )
                }

                // 7. Delete source artist
                artistDao.deleteById(sourceArtistId)
                Log.i(TAG, "Deleted source artist '${sourceArtist.name}'")
            }
            
            // 8. Invalidate stats cache to refresh UI
            statsRepository.invalidateCache()
            Log.d(TAG, "Invalidated stats cache after merge")
            
            true
        } catch (e: Exception) {
            Log.e(TAG, "Error merging artists: ${e.message}", e)
            if (strict) throw e
            false
        }
    }

    /**
     * Retarget compressed archive rows whose artist identity is exactly
     * [oldArtistName]. Rows are union-merged on timestamp because the target
     * identity may already have an archive row for the same title.
     */
    internal suspend fun rewriteArchivedArtistCredits(
        oldArtistName: String,
        newArtistName: String
    ): Int {
        val exactRows = scrobbleArchiveDao.getByArtistNormalized(
            oldArtistName.lowercase().trim()
        )
        val candidateRows = scrobbleArchiveDao.getByArtistNameContaining(oldArtistName)
        val sourceArchiveRows = (exactRows + candidateRows).distinctBy { it.id }
        var archiveRewritten = 0
        for (row in sourceArchiveRows) {
            val updatedArtistName = if (row.artistName.equals(oldArtistName, ignoreCase = true)) {
                newArtistName
            } else {
                ArtistNameReplacer.replaceSegment(row.artistName, oldArtistName, newArtistName)
            } ?: continue
            val newHash = ScrobbleArchive.generateTrackHash(updatedArtistName, row.trackTitle)
            val normalizedNewName = updatedArtistName.lowercase().trim()
            if (newHash == row.trackHash) {
                if (row.artistName != updatedArtistName || row.artistNameNormalized != normalizedNewName) {
                    scrobbleArchiveDao.update(
                        row.copy(
                            artistName = updatedArtistName,
                            artistNameNormalized = normalizedNewName,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                    archiveRewritten++
                }
                continue
            }
            val retargeted = row.copy(
                id = 0,
                trackHash = newHash,
                artistName = updatedArtistName,
                artistNameNormalized = normalizedNewName,
                updatedAt = System.currentTimeMillis()
            )
            scrobbleArchiveDao.upsertWithMerge(
                retargeted,
                ArchiveTimestampCodec::decompress,
                ArchiveTimestampCodec::compress
            )
            scrobbleArchiveDao.delete(row)
            archiveRewritten++
        }
        return archiveRewritten
    }

    private suspend fun updatePrimaryArtistReferences(sourceArtistId: Long, targetArtistId: Long) {
        val tracksWithSource = trackDao.getTracksByPrimaryArtist(sourceArtistId)
        var updateCount = 0
        for (track in tracksWithSource) {
            trackDao.updatePrimaryArtistId(track.id, targetArtistId)
            updateCount++
        }
        if (updateCount > 0) {
            Log.d(TAG, "Updated primary_artist_id for $updateCount tracks")
        }
    }

    private fun mergeDuplicateAlbumMetadata(source: Album, target: Album): Album {
        var result = target

        if (target.artworkUrl.isNullOrBlank() && !source.artworkUrl.isNullOrBlank()) {
            result = result.copy(artworkUrl = source.artworkUrl)
        }
        if (target.releaseYear == null && source.releaseYear != null) {
            result = result.copy(releaseYear = source.releaseYear)
        }
        if (target.releaseType.isNullOrBlank() && !source.releaseType.isNullOrBlank()) {
            result = result.copy(releaseType = source.releaseType)
        }
        if (target.musicbrainzId.isNullOrBlank() && !source.musicbrainzId.isNullOrBlank()) {
            result = result.copy(musicbrainzId = source.musicbrainzId)
        }

        return result
    }

    /**
     * Merge metadata from source artist into target artist.
     * Respects USER_RESET and USER_SELECTED portrait locks and only fills missing fields.
     */
    private fun mergeArtistMetadata(source: Artist, target: Artist): Artist {
        var result = target

        if (target.imageArtSource != AlbumArtSource.USER_RESET) {
            if (target.imageArtSource != AlbumArtSource.USER_SELECTED &&
                source.imageArtSource == AlbumArtSource.USER_SELECTED &&
                !source.imageUrl.isNullOrBlank()
            ) {
                result = result.copy(
                    imageUrl = source.imageUrl,
                    imageArtSource = AlbumArtSource.USER_SELECTED
                )
            } else if (target.imageUrl.isNullOrBlank() && !source.imageUrl.isNullOrBlank()) {
                result = result.copy(
                    imageUrl = source.imageUrl,
                    imageArtSource = source.imageArtSource
                )
            }
        }

        if (target.spotifyId.isNullOrBlank() && !source.spotifyId.isNullOrBlank()) {
            result = result.copy(spotifyId = source.spotifyId)
        }

        if (target.musicbrainzId.isNullOrBlank() && !source.musicbrainzId.isNullOrBlank()) {
            result = result.copy(musicbrainzId = source.musicbrainzId)
        }

        if (target.country.isNullOrBlank() && !source.country.isNullOrBlank()) {
            result = result.copy(country = source.country)
        }

        // Merge genres - combine both lists
        if (source.genres.isNotEmpty()) {
            val combinedGenres = (target.genres + source.genres).distinct()
            result = result.copy(genres = combinedGenres)
        }

        return result
    }

    /**
     * Search for artists by name (for merge destination selection), best match first.
     *
     * Ranking happens in Kotlin over every artist name and alias, so accents and punctuation
     * don't have to be typed exactly and an alias ("Billie Eilish - Topic") finds the artist it
     * was merged into. See [ArtistPickerSearch].
     */
    open suspend fun searchArtists(query: String, excludeArtistId: Long? = null): List<Artist> =
        artistSearch.search(query, setOfNotNull(excludeArtistId))

    /** All-time play counts for [artistIds]; artists with no plays are absent. */
    open suspend fun getPlayCounts(artistIds: List<Long>): Map<Long, Int> = artistSearch.playCounts(artistIds)

    /**
     * Merge every artist in [otherArtistIds] into [keepArtistId] in turn. Stops at the first
     * failure and throws, so the caller can say which merge failed; merges that already ran
     * stay applied (each one is its own transaction).
     *
     * @return the number of artists merged.
     */
    open suspend fun mergeArtistsInto(keepArtistId: Long, otherArtistIds: List<Long>): Int {
        var merged = 0
        for (otherId in otherArtistIds.distinct()) {
            if (otherId == keepArtistId) continue
            mergeArtistsInternal(otherId, keepArtistId, strict = true)
            merged++
        }
        if (merged > 0) tracker.track(FeatureFirstUsed(TempoFeature.ARTIST_MERGE))
        return merged
    }

    /**
     * Get all aliases for backup/export.
     */
    suspend fun getAllAliases(): List<ArtistAlias> {
        return artistAliasDao.getAllSync()
    }
}
