package me.avinas.tempo.data.repository

import android.util.Log
import kotlinx.coroutines.CancellationException
import me.avinas.tempo.data.local.AppDatabase
import me.avinas.tempo.data.local.withWriteTransaction
import me.avinas.tempo.data.local.ArchiveTimestampCodec
import me.avinas.tempo.data.local.dao.ArtistDao
import me.avinas.tempo.data.local.dao.ScrobbleArchiveDao
import me.avinas.tempo.data.local.dao.TrackAliasDao
import me.avinas.tempo.data.local.dao.TrackArtistDao
import me.avinas.tempo.data.local.dao.TrackDao
import me.avinas.tempo.data.local.entities.Artist
import me.avinas.tempo.data.local.entities.ArtistRole
import me.avinas.tempo.data.local.entities.ScrobbleArchive
import me.avinas.tempo.data.local.entities.TrackAlias
import me.avinas.tempo.data.local.entities.TrackArtist
import me.avinas.tempo.ui.details.TrackArtistCredit
import me.avinas.tempo.utils.ArtistParser
import javax.inject.Inject
import javax.inject.Singleton

data class EditableArtistCredit(
    val artistId: Long?,
    val name: String,
    val role: ArtistRole = ArtistRole.PRIMARY,
)

data class TrackArtistUpdateOutcome(
    val updatedArtistDisplay: String,
    val credits: List<TrackArtistCredit>,
)

/**
 * Format edited artist credits into a canonical `tracks.artist` string that
 * [ArtistParser.parse] can decompose back into individual artists.
 */
internal fun formatTrackArtistDisplay(credits: List<EditableArtistCredit>): String {
    val clean = credits.filter { it.name.isNotBlank() }
    if (clean.isEmpty()) return ""
    val nonFeatured = clean.filter { it.role != ArtistRole.FEATURED }
    val featured = clean.filter { it.role == ArtistRole.FEATURED }
    return if (nonFeatured.isNotEmpty() && featured.isNotEmpty()) {
        "${nonFeatured.joinToString(", ") { it.name.trim() }} feat. ${featured.joinToString(", ") { it.name.trim() }}"
    } else {
        clean.joinToString(", ") { it.name.trim() }
    }
}

/**
 * Manages manual multi-artist credit assignment for individual tracks (duets,
 * remixes, and collaborations), keeping `tracks.artist`, `tracks.primary_artist_id`,
 * `track_artists`, `track_aliases`, and `scrobbles_archive` consistent.
 */
@Singleton
class TrackCreditRepository @Inject constructor(
    private val database: AppDatabase,
    private val trackDao: TrackDao,
    private val artistDao: ArtistDao,
    private val trackArtistDao: TrackArtistDao,
    private val trackAliasDao: TrackAliasDao,
    private val scrobbleArchiveDao: ScrobbleArchiveDao,
    private val artistLinkingService: ArtistLinkingService,
    private val statsRepository: StatsRepository,
    private val challengeRepository: ChallengeRepository,
) {
    companion object {
        private const val TAG = "TrackCreditRepository"
    }

    /** Transaction runner; overridden in unit tests. */
    internal var transactionRunner: suspend (suspend () -> Unit) -> Unit = { block ->
        database.withWriteTransaction { block() }
    }

    private val artistSearch by lazy { ArtistPickerSearch(artistDao, database.artistAliasDao()) }

    suspend fun searchLibraryArtists(query: String): List<Artist> = artistSearch.search(query)

    /**
     * @param refresh invalidate caches and refresh quests afterwards. Batch edits pass false and
     * call [refreshAfterEdits] once at the end.
     */
    suspend fun updateTrackArtists(
        trackId: Long,
        rawCredits: List<EditableArtistCredit>,
        refresh: Boolean = true,
    ): Result<TrackArtistUpdateOutcome> {
        val cleanedInputs = rawCredits
            .map { it.copy(name = it.name.trim()) }
            .filter { it.name.isNotEmpty() }

        if (cleanedInputs.isEmpty()) {
            return Result.failure(IllegalArgumentException("At least one artist is required."))
        }

        return try {
            val resolvedPairs = ArrayList<Pair<Artist, ArtistRole>>(cleanedInputs.size)
            for (credit in cleanedInputs) {
                val resolvedArtist = credit.artistId
                    ?.takeIf { it > 0L }
                    ?.let { artistDao.getArtistById(it) }
                    ?: artistLinkingService.getOrCreateArtist(credit.name)
                resolvedPairs.add(resolvedArtist to credit.role)
            }

            // Deduplicate by artist ID while keeping first-seen order; PRIMARY takes precedence
            // over FEATURED if the same artist was added twice.
            val dedupedById = LinkedHashMap<Long, Pair<Artist, ArtistRole>>(resolvedPairs.size)
            for ((artist, role) in resolvedPairs) {
                val existing = dedupedById[artist.id]
                if (existing == null) {
                    dedupedById[artist.id] = artist to role
                } else if (role == ArtistRole.PRIMARY && existing.second == ArtistRole.FEATURED) {
                    dedupedById[artist.id] = artist to ArtistRole.PRIMARY
                }
            }

            val finalEntries = dedupedById.values.toList()
            val primaryArtist = finalEntries.firstOrNull { it.second == ArtistRole.PRIMARY }?.first
                ?: finalEntries.first().first

            val formattedCredits = finalEntries.map { (artist, role) ->
                EditableArtistCredit(artistId = artist.id, name = artist.name, role = role)
            }
            val newArtistDisplay = formatTrackArtistDisplay(formattedCredits)

            transactionRunner {
                val track = trackDao.getTrackById(trackId)
                    ?: error("Track $trackId not found")

                val trimmedTitle = track.title.trim()
                val trimmedOldArtist = track.artist.trim()
                val trimmedNewArtist = newArtistDisplay.trim()

                trackAliasDao.deleteAliasForTrack(trackId, trimmedTitle, trimmedNewArtist)
                if (!trimmedOldArtist.equals(trimmedNewArtist, ignoreCase = true) &&
                    !ArtistParser.isUnsafeTrackAlias(trimmedTitle, trimmedOldArtist)
                ) {
                    trackAliasDao.insertAlias(
                        TrackAlias(
                            targetTrackId = trackId,
                            originalTitle = trimmedTitle,
                            originalArtist = trimmedOldArtist,
                        ),
                    )
                }

                trackDao.updateArtistString(trackId, newArtistDisplay)
                trackDao.updatePrimaryArtistId(trackId, primaryArtist.id)

                trackArtistDao.deleteAllForTrack(trackId)
                val junctions = finalEntries.mapIndexed { index, (artist, role) ->
                    TrackArtist(
                        trackId = trackId,
                        artistId = artist.id,
                        role = role,
                        creditOrder = index,
                    )
                }
                trackArtistDao.insertAllBatched(junctions)

                rekeyArchiveRow(
                    previousArtist = track.artist,
                    title = track.title,
                    newArtist = newArtistDisplay,
                )
            }

            if (refresh) refreshAfterEdits()

            val outcomeCredits = finalEntries.map { (artist, role) ->
                TrackArtistCredit(
                    id = artist.id,
                    name = artist.name,
                    role = role,
                )
            }
            Result.success(TrackArtistUpdateOutcome(newArtistDisplay, outcomeCredits))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to update artists for track $trackId", e)
            Result.failure(e)
        }
    }

    suspend fun refreshAfterEdits() {
        statsRepository.invalidateCache()
        statsRepository.notifyMetadataUpdate()
        runCatching { challengeRepository.refreshChallengeProgress() }
            .onFailure { e ->
                if (e is CancellationException) throw e
                Log.w(TAG, "Challenge refresh after track credit update failed", e)
            }
    }

    private suspend fun rekeyArchiveRow(
        previousArtist: String,
        title: String,
        newArtist: String,
    ) {
        val archiveRow = scrobbleArchiveDao.findByArtistAndTitle(previousArtist, title) ?: return
        val newHash = ScrobbleArchive.generateTrackHash(newArtist, title)
        if (newHash == archiveRow.trackHash) return

        val retargeted = archiveRow.copy(
            id = 0,
            trackHash = newHash,
            trackTitle = title,
            artistName = newArtist,
            artistNameNormalized = newArtist.lowercase().trim(),
            updatedAt = System.currentTimeMillis(),
        )
        scrobbleArchiveDao.upsertWithMerge(
            retargeted,
            ArchiveTimestampCodec::decompress,
            ArchiveTimestampCodec::compress,
        )
        scrobbleArchiveDao.delete(archiveRow)
    }
}
