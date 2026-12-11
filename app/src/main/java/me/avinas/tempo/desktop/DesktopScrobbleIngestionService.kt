package me.avinas.tempo.desktop

import android.content.Context
import android.os.Environment
import android.os.StatFs
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import me.avinas.tempo.data.local.dao.TrackAliasDao
import me.avinas.tempo.data.local.entities.ListeningEvent
import me.avinas.tempo.data.local.entities.Track
import me.avinas.tempo.data.repository.ArtistLinkingService
import me.avinas.tempo.data.repository.EnrichedMetadataRepository
import me.avinas.tempo.data.repository.ListeningRepository
import me.avinas.tempo.data.repository.RefreshCoordinator
import me.avinas.tempo.data.repository.TrackRepository
import me.avinas.tempo.utils.ArtistParser
import me.avinas.tempo.utils.BatteryUtils
import me.avinas.tempo.worker.EnrichmentWorker
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Processes incoming desktop play payloads: validates the auth token via [DesktopPairingManager],
 * parses the JSON `plays` array, upserts [Track] records (the payload carries no provider ids, so
 * matching walks exact name, then the alias a rename or merge left behind, then fuzzy), dedupes
 * against existing [ListeningEvent] rows, inserts survivors with `source = "desktop:<source_app>"`,
 * and updates the pairing session's `last_seen_ms`.
 *
 * Plays are rejected if the battery is ≤ 20%, and the desktop is told via a special error code so
 * it can avoid syncing again until later.
 *
 * Payload: `auth_token`, `device_name`, and a `plays` array of `title`, `artist`, `album`,
 * `timestamp_utc`, `duration_ms` and `source_app` (mirrors [desktopplan.md]).
 */
@Singleton
class DesktopPlayIngestionService @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val pairingManager: DesktopPairingManager,
    private val trackRepository: TrackRepository,
    private val listeningRepository: ListeningRepository,
    private val enrichedMetadataRepository: EnrichedMetadataRepository,
    private val artistLinkingService: ArtistLinkingService,
    private val refreshCoordinator: RefreshCoordinator,
    private val trackAliasDao: TrackAliasDao
) {
    companion object {
        private const val TAG = "DesktopIngestion"

        /** Deduplication window: skip if same track exists within ±5 min. */
        private const val DEDUP_WINDOW_MS = 300_000L

        /** Minimum sensible play duration to accept (5 seconds). */
        private const val MIN_PLAY_DURATION_MS = 5_000L

        /** Assumed completion percentage for desktop plays (90 %, stricter than Last.fm's
         *  50 % threshold, since desktop clients only log finished tracks). */
        private const val DESKTOP_COMPLETION_PERCENT = 90
    }

    /**
     * `battery_critical` is returned as an [IngestionResult.Error] when the battery is ≤ 20%, so
     * the desktop can retry later.
     */
    suspend fun ingest(token: String, payload: JSONObject): IngestionResult {
        val session = pairingManager.validateToken(token)
            ?: return IngestionResult.InvalidToken

        if (BatteryUtils.isCriticalUnplugged(context, forceRefresh = true)) {
            Log.w(TAG, "Rejecting play ingestion: battery level is critical and unplugged (≤ 20%)")
            return IngestionResult.Error("battery_critical")
        }

        val availableBytes = try {
            val stat = StatFs(Environment.getDataDirectory().path)
            stat.availableBlocksLong * stat.blockSizeLong
        } catch (e: Exception) {
            Log.w(TAG, "Could not check available storage", e)
            Long.MAX_VALUE // Assume enough space if we can't check
        }
        if (availableBytes < 100 * 1024 * 1024) { // < 100MB
            Log.w(TAG, "Rejecting play ingestion: low storage (${availableBytes / (1024 * 1024)}MB available)")
            return IngestionResult.Error("low_storage")
        }

        val deviceName = payload.optString("device_name", session.deviceName)
        val playsArray = try {
            payload.getJSONArray("plays")
        } catch (e: Exception) {
            Log.w(TAG, "Payload missing 'plays' array")
            return IngestionResult.Error("missing_plays_array")
        }

        var accepted = 0
        var duplicates = 0
        val newTrackIds = mutableSetOf<Long>()
        val resolvedTrackCache = HashMap<String, Long>(minOf(playsArray.length(), 64))

        for (i in 0 until playsArray.length()) {
            val entry = playsArray.optJSONObject(i) ?: continue

            val title = entry.optString("title").trim().takeIf { it.isNotBlank() } ?: continue
            val artist = entry.optString("artist").trim().takeIf { it.isNotBlank() } ?: continue
            val album = entry.optString("album").takeIf { it.isNotBlank() }
            val timestampUtc = entry.optLong("timestamp_utc", 0L).takeIf { it > 0L } ?: continue
            val durationMs = entry.optLong("duration_ms", 0L)
            // listened_ms is sent by the browser extension and represents actual listened time.
            // Fall back to duration_ms (full track duration) for desktop app plays that
            // don't send this field.
            val listenedMs = entry.optLong("listened_ms", 0L).takeIf { it > 0L } ?: durationMs
            val sourceApp = entry.optString("source_app", "Desktop").trim()

            // Guard: ignore implausibly short plays
            if (durationMs in 1 until MIN_PLAY_DURATION_MS) {
                Log.d(TAG, "Skipping short play ($durationMs ms): $title")
                continue
            }

            try {
                val trackKey = "${title.lowercase()}\u0000${artist.lowercase()}"
                val cachedTrackId = resolvedTrackCache[trackKey]
                val trackResolution = if (cachedTrackId != null) {
                    TrackResolution(id = cachedTrackId, isNew = false)
                } else {
                    findOrCreateTrack(title, artist, album, durationMs).also {
                        resolvedTrackCache[trackKey] = it.id
                    }
                }
                val trackId = trackResolution.id
                if (trackResolution.isNew) {
                    // Link artists (creates Artist records and TrackArtist relationships)
                    if (!ArtistParser.isUnknownArtist(artist)) {
                        try {
                            artistLinkingService.linkArtistsForTrack(
                                trackResolution.track ?: Track(
                                    id = trackId,
                                    title = title,
                                    artist = artist,
                                    album = album,
                                    duration = durationMs.takeIf { it > 0L },
                                    albumArtUrl = null,
                                    spotifyId = null,
                                    musicbrainzId = null,
                                    contentType = "MUSIC"
                                )
                            )
                        } catch (e: Exception) {
                            Log.w(TAG, "Failed to link artists for track $trackId", e)
                        }
                    }
                    enrichedMetadataRepository.createPendingIfNotExists(trackId)
                    newTrackIds.add(trackId)
                } else {
                    // Existing track: if album art is still missing (enrichment never succeeded
                    // or failed previously) re-queue it so it gets another attempt.
                    // This is the common case when a desktop sync resends a track that was
                    // ingested before but whose EnrichmentWorker run produced no art.
                    val existingMeta = enrichedMetadataRepository.forTrackSync(trackId)
                    if (existingMeta == null || existingMeta.albumArtUrl.isNullOrBlank()) {
                        if (existingMeta == null) {
                            enrichedMetadataRepository.createPendingIfNotExists(trackId)
                        } else {
                            // Reset status to PENDING so the worker picks it up again
                            enrichedMetadataRepository.markForReEnrichment(trackId)
                        }
                        newTrackIds.add(trackId)
                    }
                }

                val isDuplicate = checkDuplicate(trackId, timestampUtc)
                if (isDuplicate) {
                    Log.d(TAG, "Duplicate skipped: $title @ $timestampUtc")
                    duplicates++
                    continue
                }

                val completionPct = if (durationMs > 0L) {
                    ((listenedMs.toDouble() / durationMs) * 100).toInt().coerceIn(0, 100)
                } else {
                    DESKTOP_COMPLETION_PERCENT
                }
                val event = ListeningEvent(
                    track_id = trackId,
                    timestamp = timestampUtc,
                    playDuration = listenedMs.coerceAtLeast(0L),
                    completionPercentage = completionPct,
                    source = "desktop:$sourceApp",
                    wasSkipped = completionPct < 30,
                    isReplay = false,
                    estimatedDurationMs = durationMs.takeIf { it > 0L }
                )
                listeningRepository.insert(event)
                accepted++
                Log.d(TAG, "Accepted: $title by $artist @ $timestampUtc")

            } catch (e: Exception) {
                Log.e(TAG, "Error processing play [$title / $artist]", e)
                // Continue with remaining entries rather than aborting the whole batch
            }
        }

        pairingManager.recordSuccessfulSync(
            token = token,
            deviceName = deviceName.ifBlank { session.deviceName }
        )

        // Rotate for forward secrecy; the client uses the new token next time.
        val rotatedToken = pairingManager.rotateToken(token)
        val rotatedTokenStr = rotatedToken ?: token

        // Keep individual expedited jobs only for small live syncs (<= 3 new tracks);
        // coalesce larger offline backlogs into one immediate batch job.
        if (newTrackIds.size in 1..3) {
            for (trackId in newTrackIds) {
                EnrichmentWorker.enqueueImmediate(context, trackId)
            }
        } else if (newTrackIds.size > 3) {
            EnrichmentWorker.enqueueImmediate(context, trackId = null)
        }

        // Notify the History screen (and other observers) that new plays were added.
        // Without this, the History ViewModel only reacts through the Room-backed
        // observeListeningOverview() Flow, which may not fire while the screen is
        // in the background or on a non-zero page. This mirrors what MusicTrackingService
        // does after recording a live play.
        if (accepted > 0) {
            refreshCoordinator.notifyNewTrackRecorded()
        }

        Log.i(TAG, "Ingestion complete: $accepted accepted, $duplicates duplicates (device: $deviceName)")
        return IngestionResult.Success(accepted, duplicates, nextToken = rotatedTokenStr)
    }

    // Helpers

    private suspend fun findOrCreateTrack(
        title: String,
        artist: String,
        album: String?,
        durationMs: Long
    ): TrackResolution {
        // 1. Exact case-insensitive match
        trackRepository.findByTitleAndArtist(title, artist)?.let {
            return TrackResolution(id = it.id, isNew = false)
        }
        // 2. A name the user renamed away or merged into another row. The payload carries
        //    no provider ids, so without this step a desktop or extension play of a title
        //    the user had already replaced re-created it as a second track with its own
        //    play count — the rename looked like it had been undone.
        trackAliasDao.findAliasTargetTrack(title, artist)?.let {
            return TrackResolution(id = it.id, isNew = false, track = it)
        }
        // 3. Fuzzy substring match (handles minor whitespace / case differences)
        trackRepository.findByTitleAndArtistFuzzy(title, artist)?.let {
            return TrackResolution(id = it.id, isNew = false)
        }
        // 4. Any-artist intersection match:
        //    Fetch every track with the same title, then check whether at least one
        //    individual artist name from the incoming play exists in the stored artist
        //    string (or vice-versa).  This handles:
        //      - Desktop sends only the primary artist ("Farhan Khan") but phone stores
        //        the full list ("Farhan Khan, Mujtaba Aziz Naza, Mr. Doss").
        //      - Different separators: "A & B" vs "A, B", "A feat. B" vs "A ft. B", etc.
        val candidates = trackRepository.findCandidatesByTitle(title)
        candidates.firstOrNull { ArtistParser.hasAnyMatchingArtist(it.artist, artist) }?.let {
            return TrackResolution(id = it.id, isNew = false)
        }
        // 5. No match found — create a new track record
        val newTrack = Track(
            title = title,
            artist = artist,
            album = album,
            duration = durationMs.takeIf { it > 0L },
            albumArtUrl = null,
            spotifyId = null,
            musicbrainzId = null,
            contentType = "MUSIC"
        )
        val id = trackRepository.insert(newTrack)
        return TrackResolution(id = id, isNew = true, track = newTrack.copy(id = id))
    }

    private data class TrackResolution(
        val id: Long,
        val isNew: Boolean,
        val track: Track? = null
    )

    private suspend fun checkDuplicate(trackId: Long, timestampUtc: Long): Boolean {
        val windowStart = timestampUtc - DEDUP_WINDOW_MS
        val windowEnd = timestampUtc + DEDUP_WINDOW_MS
        return listeningRepository.hasEventForTrackInRange(trackId, windowStart, windowEnd)
    }
}
