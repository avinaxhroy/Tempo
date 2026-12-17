package me.avinas.tempo.data.repository

import android.util.Log
import me.avinas.tempo.data.local.AppDatabase
import me.avinas.tempo.data.local.withWriteTransaction
import me.avinas.tempo.data.local.dao.ArtistDao
import me.avinas.tempo.data.local.dao.TrackDao
import me.avinas.tempo.data.local.dao.UserKnownArtistDao
import me.avinas.tempo.data.local.entities.Artist
import me.avinas.tempo.data.local.entities.ArtistAlias
import me.avinas.tempo.data.local.entities.UserKnownArtist
import me.avinas.tempo.utils.ArtistNameReplacer
import me.avinas.tempo.utils.ArtistParser
import javax.inject.Inject
import me.avinas.tempo.data.analytics.AnalyticsTracker
import me.avinas.tempo.data.analytics.FeatureFirstUsed
import me.avinas.tempo.data.analytics.TempoFeature
import javax.inject.Singleton

/**
 * Artist rename with auto-merge detection: renaming to a name that already exists
 * merges the two (and any split fragments) instead, and the new name is saved as a
 * user known artist so [ArtistParser] never splits it again.
 */
@Singleton
class ArtistRenameRepository @Inject constructor(
    private val artistDao: ArtistDao,
    private val userKnownArtistDao: UserKnownArtistDao,
    private val artistMergeRepository: ArtistMergeRepository,
    private val trackDao: TrackDao,
    private val statsRepository: me.avinas.tempo.data.repository.StatsRepository,
    private val database: AppDatabase,
    private val tracker: AnalyticsTracker
) {
    companion object {
        private const val TAG = "ArtistRenameRepository"
    }

    /**
     * Detect artists in the database that might be fragments split from [newName].
     *
     * For example, if newName = "Tyler, The Creator" and the current artist is "Tyler",
     * this looks for another artist named "The Creator" (the other fragment).
     */
    suspend fun detectSplitArtists(newName: String, currentArtistId: Long): List<Artist> {
        val currentArtist = artistDao.getArtistById(currentArtistId) ?: return emptyList()
        // Split mechanically. ArtistParser.parse() consults user-known bands,
        // which would collapse this user-entered correction back to one part and
        // hide the very fragments we need to offer for merging.
        val allParts = ArtistParser.splitMechanicallyForRenameDetection(newName)

        Log.d(TAG, "detectSplitArtists: newName='$newName', currentArtist='${currentArtist.name}', parts=$allParts")

        // If the new name doesn't split into multiple parts, nothing to detect
        if (allParts.size <= 1) {
            Log.d(TAG, "detectSplitArtists: new name does not split, nothing to detect")
            return emptyList()
        }

        val currentKey = Artist.normalizeName(currentArtist.name)
        val targetKey = Artist.normalizeName(newName)

        // Find the fragments that are NOT the current artist. Use exact normalized
        // identity here: fuzzy matching can consume a real fragment merely because
        // its words overlap with the current malformed/repeated name.
        val otherFragments = allParts.filter { part ->
            val key = Artist.normalizeName(part)
            key.isNotBlank() && key != currentKey && key != targetKey
        }

        Log.d(TAG, "detectSplitArtists: otherFragments=$otherFragments")

        // Search for each fragment in the database
        val matchedArtists = mutableListOf<Artist>()
        for (fragment in otherFragments) {
            // Look for exact or close matches in the artist table
            val candidates = artistDao.searchSync(fragment)
            val fragmentKey = Artist.normalizeName(fragment)
            for (candidate in candidates) {
                if (candidate.id != currentArtistId &&
                    Artist.normalizeName(candidate.name) == fragmentKey
                ) {
                    matchedArtists.add(candidate)
                    Log.d(TAG, "detectSplitArtists: found exact match '${candidate.name}' (ID=${candidate.id}) for fragment '$fragment'")
                }
            }
        }

        return matchedArtists.distinctBy { it.id }
    }

    /**
     * Rename an artist and optionally merge split fragments into it.
     *
     * If the target name already exists as another artist (matching by normalized
     * name), the current artist is merged into that existing artist instead of being
     * renamed: this avoids UNIQUE constraint violations on `normalized_name` and
     * consolidates listening data under the correct name.
     *
     * Returns the ID of the artist that ends up holding the name, which is not
     * `artistId` when a merge happened; null on failure.
     */
    suspend fun renameAndMerge(
        artistId: Long,
        newName: String,
        mergeArtistIds: List<Long> = emptyList()
    ): Long? {
        val renamed = renameAndMergeInternal(artistId, newName, mergeArtistIds)
        if (renamed != null) tracker.track(FeatureFirstUsed(TempoFeature.ARTIST_RENAME))
        return renamed
    }

    private suspend fun renameAndMergeInternal(
        artistId: Long,
        newName: String,
        mergeArtistIds: List<Long>
    ): Long? {
        val artist = artistDao.getArtistById(artistId)
        if (artist == null) {
            Log.w(TAG, "renameAndMerge: artist ID=$artistId not found")
            return null
        }

        val trimmedName = newName.trim()
        if (trimmedName.isBlank()) {
            Log.w(TAG, "renameAndMerge: blank target name for artist ID=$artistId")
            return null
        }
        val normalizedName = Artist.normalizeName(trimmedName)
        val mergeTargetIds = mergeArtistIds.distinct().filter { it > 0 && it != artistId }

        Log.i(TAG, "renameAndMerge: '${artist.name}' → '$trimmedName', merging ${mergeTargetIds.size} artists")

        return try {
            val resultArtistId = database.withWriteTransaction {
                val existingArtist = artistDao.getArtistByNormalizedName(normalizedName)
                val staleTargetAlias = artistMergeRepository.findAlias(normalizedName)
                val targetArtistId: Long

                if (existingArtist != null && existingArtist.id != artistId) {
                    // Target name already exists — merge current artist into existing one
                    Log.i(TAG, "Target name '$trimmedName' already exists as artist ID=${existingArtist.id}, merging instead of renaming")
                    targetArtistId = existingArtist.id

                    if (staleTargetAlias != null && staleTargetAlias.targetArtistId != existingArtist.id) {
                        artistMergeRepository.deleteAlias(staleTargetAlias.id)
                    }

                    // Update the existing artist's display name to the user's typed name
                    val updatedExisting = existingArtist.copy(
                        name = trimmedName,
                        normalizedName = normalizedName
                    )
                    artistDao.update(updatedExisting)

                    if (existingArtist.name != trimmedName) {
                        rewriteTrackAndArchiveArtistCredits(
                            oldArtistName = existingArtist.name,
                            newArtistName = trimmedName
                        )
                    }

                    // Merge any split fragment artists into the existing artist
                    for (mergeId in mergeTargetIds) {
                        if (mergeId != existingArtist.id) {
                            artistMergeRepository.mergeArtistsOrThrow(
                                sourceArtistId = mergeId,
                                targetArtistId = existingArtist.id
                            )
                        }
                    }
                    artistMergeRepository.mergeArtistsOrThrow(
                        sourceArtistId = artistId,
                        targetArtistId = existingArtist.id
                    )
                } else {
                    // No conflict — rename the artist
                    targetArtistId = artistId

                    // Clear any stale alias pointing elsewhere for the chosen target name
                    if (staleTargetAlias != null) {
                        artistMergeRepository.deleteAlias(staleTargetAlias.id)
                    }

                    val updatedArtist = artist.copy(
                        name = trimmedName,
                        normalizedName = normalizedName
                    )
                    artistDao.update(updatedArtist)
                    Log.d(TAG, "Renamed artist to '$trimmedName'")

                    rewriteTrackAndArchiveArtistCredits(
                        oldArtistName = artist.name,
                        newArtistName = trimmedName
                    )

                    // Remember the old artist name as an alias when it is safe and distinct,
                    // so incoming scrobbles under the old name resolve to this renamed artist.
                    val oldKey = Artist.normalizeName(artist.name)
                    if (!artist.name.equals(trimmedName, ignoreCase = true) &&
                        !ArtistParser.isUnsafeArtistAliasName(artist.name) &&
                        oldKey != normalizedName
                    ) {
                        val artistAliasDao = database.artistAliasDao()
                        val existingOldAlias = artistAliasDao.findAlias(oldKey)
                        if (existingOldAlias != null) {
                            artistAliasDao.updateTargetArtist(existingOldAlias.id, artistId)
                        } else {
                            artistAliasDao.insertAlias(ArtistAlias.create(artist.name, artistId))
                        }
                    }

                    // Merge any split fragment artists into the renamed artist
                    for (mergeId in mergeTargetIds) {
                        artistMergeRepository.mergeArtistsOrThrow(
                            sourceArtistId = mergeId,
                            targetArtistId = artistId
                        )
                        Log.d(TAG, "Merged artist ID=$mergeId into ID=$artistId")
                    }
                }

                // Only persist multi-part band names (excluding featuring collaborations and
                // generic/placeholder names) so ArtistParser never splits them again.
                if (ArtistParser.shouldPersistAsUserKnownBand(trimmedName)) {
                    val knownArtist = UserKnownArtist.create(trimmedName)
                    userKnownArtistDao.insert(knownArtist)
                    Log.d(TAG, "Saved user known artist: '$trimmedName'")
                }

                targetArtistId
            }

            // These side effects intentionally happen only after the database
            // transaction commits. Otherwise a rolled-back rename could leave the
            // parser/cache believing in a name that was never persisted.
            statsRepository.invalidateCache()
            if (ArtistParser.shouldPersistAsUserKnownBand(trimmedName)) {
                ArtistParser.addUserKnownBand(trimmedName)
            }

            resultArtistId
        } catch (e: Exception) {
            Log.e(TAG, "Error in renameAndMerge: ${e.message}", e)
            null
        }
    }

    private suspend fun rewriteTrackAndArchiveArtistCredits(
        oldArtistName: String,
        newArtistName: String
    ) {
        // CRITICAL: keep the denormalized tracks.artist strings in sync.
        // Exact replace runs always (also fixes casing-only renames);
        // multi-artist strings go through the wildcard-safe Kotlin-side
        // segment replacer (same as artist merge).
        val exactReplaced = trackDao.replaceArtistName(oldArtistName, newArtistName)
        var multiReplaced = 0
        if (!oldArtistName.equals(newArtistName, ignoreCase = true)) {
            val candidates = trackDao.getTracksContainingArtistName(oldArtistName)
            for (track in candidates) {
                if (track.artist.equals(oldArtistName, ignoreCase = true)) continue
                val updated = ArtistNameReplacer.replaceSegment(
                    track.artist, oldArtistName, newArtistName
                ) ?: continue
                trackDao.updateArtistString(track.id, updated)
                multiReplaced++
            }
        }
        Log.d(TAG, "Updated track artist strings: $exactReplaced exact, $multiReplaced multi-artist")

        val archiveRewritten = artistMergeRepository.rewriteArchivedArtistCredits(
            oldArtistName = oldArtistName,
            newArtistName = newArtistName
        )
        if (archiveRewritten > 0) {
            Log.d(TAG, "Rewrote $archiveRewritten scrobble archive rows after rename")
        }

        if (!oldArtistName.equals(newArtistName, ignoreCase = true) &&
            !ArtistParser.isUnsafeArtistAliasName(newArtistName)
        ) {
            database.trackAliasDao().duplicateAliasesForRenamedArtist(
                oldArtistName = oldArtistName.trim(),
                newArtistName = newArtistName.trim()
            )
        }
    }

    /**
     * Simple rename without merge (just rename + save as known artist).
     */
    suspend fun renameArtist(artistId: Long, newName: String): Long? {
        return renameAndMerge(artistId, newName, emptyList())
    }

    /**
     * Load all user known artists from database into ArtistParser.
     * Should be called on app startup.
     */
    suspend fun loadUserKnownBandsIntoParser() {
        try {
            val names = userKnownArtistDao.getAllNormalizedNames().toSet()
            ArtistParser.loadUserKnownBands(names)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load user known bands: ${e.message}", e)
        }
    }
}
