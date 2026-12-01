package me.avinas.tempo.data.applemusic

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import me.avinas.tempo.data.local.dao.EnrichedMetadataDao
import me.avinas.tempo.data.local.dao.ListeningEventDao
import me.avinas.tempo.data.local.entities.EnrichedMetadata
import me.avinas.tempo.data.local.entities.EnrichmentStatus
import me.avinas.tempo.data.local.entities.ListeningEvent
import me.avinas.tempo.data.local.entities.Track
import me.avinas.tempo.data.preferences.TrackingRulesPreferences
import me.avinas.tempo.data.repository.ArtistLinkingService
import me.avinas.tempo.data.repository.StatsRepository
import me.avinas.tempo.data.repository.TrackRepository
import me.avinas.tempo.data.repository.TrackResolver
import me.avinas.tempo.utils.ArtistParser
import me.avinas.tempo.worker.EnrichmentWorker

/**
 * Imports Apple Music listening history from a privacy export (privacy.apple.com).
 *
 * Shape mirrors [me.avinas.tempo.data.deezer.DeezerDataImportService] deliberately: same
 * staging contract, same batched insert path, same orphan cleanup. The only real differences
 * are the archive format and the fact that Apple's export carries no ISRC, so tracks are always
 * resolved from title/artist text.
 *
 * Enrichment is intentionally not attempted inline. [EnrichmentWorker.schedulePostImportEnrichment]
 * is called afterwards and its queries are ordered by play count, so the most-played tracks get
 * their metadata lookups first.
 */
@Singleton
class AppleMusicImportService @Inject constructor(
    private val trackResolver: TrackResolver,
    private val listeningEventDao: ListeningEventDao,
    private val trackRepository: TrackRepository,
    private val artistLinkingService: ArtistLinkingService,
    private val enrichedMetadataDao: EnrichedMetadataDao,
    private val statsRepository: StatsRepository,
) {

    companion object {
        private const val TAG = "AppleMusicImportService"

        /**
         * Distinct from the live source `com.apple.android.music`, so imported history and
         * tracked playbacks stay separable while still being recognisably Apple Music.
         */
        const val IMPORT_SOURCE = "com.apple.android.music.import.csv"

        const val STAGED_IMPORT_DIR = "apple_music_imports"
        const val STAGED_IMPORT_PREFIX = "apple-music-import-"
        private const val STAGED_IMPORT_MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000

        private const val TEMP_FILE_PREFIX = "apple-music-temp-"
        private const val TEMP_DIR_NAME = "apple_music_temp"

        /** Privacy exports bundle years of activity; the outer archive is often 100-500 MB. */
        private const val MAX_FILE_SIZE_BYTES = 1024L * 1024 * 1024

        private const val FLUSH_BATCH_SIZE = 500
        private const val SCRUB_COALESCE_WINDOW = 512
        private const val IO_BUFFER_SIZE = 64 * 1024
        private const val MAX_ERRORS = 20
        private const val DEFAULT_COMPLETION_PERCENTAGE = 80
        private const val SKIP_PLAY_DURATION_MS = 30_000L
        private const val PROGRESS_UPDATE_INTERVAL = 100
        private const val MAX_TRACK_CACHE = 20_000

        private val CONTROL_CHARS_REGEX = Regex("[\\r\\n\\t\\u0000-\\u001F\\u007F]+")

        private fun caseInsensitiveHash(value: String): Int {
            var h = 0
            for (i in 0 until value.length) {
                val ch = value[i]
                val lower = if (ch in 'A'..'Z') ch.code + 32 else ch.lowercaseChar().code
                h = 31 * h + lower
            }
            return h
        }

        internal fun shouldImportApplePlay(
            msPlayed: Long,
            minimumPlayDurationMs: Long = TrackingRulesPreferences.DEFAULT_MIN_PLAY_DURATION_MS,
        ): Boolean = msPlayed >= minimumPlayDurationMs

        /** Same skip definition the live tracker uses, so imported and tracked skips agree. */
        internal fun isAppleSkip(msPlayed: Long, completionPercentage: Int): Boolean =
            msPlayed < SKIP_PLAY_DURATION_MS || completionPercentage < 30

        internal fun sanitizeDisplayName(value: String): String =
            value
                .replace(CONTROL_CHARS_REGEX, " ")
                .trim()
                .take(120)
                .ifBlank { "apple-music-export.zip" }

        /** The staged export the worker owns, when [uri] already points at readable local storage. */
        internal fun localFileOrNull(uri: Uri): File? {
            if (uri.scheme != "file") return null
            val path = uri.path ?: return null
            return File(path).takeIf { it.isFile && it.canRead() }
        }

        private val ALLOWED_STAGED_SUFFIXES = listOf(".zip", ".csv", ".import")

        internal fun stagedExtensionFor(displayName: String?): String = when {
            displayName.isNullOrBlank() -> ".import"
            displayName.endsWith(".zip", ignoreCase = true) -> ".zip"
            displayName.endsWith(".csv", ignoreCase = true) -> ".csv"
            else -> ".import"
        }

        internal fun userFacingError(error: Exception): String {
            val message = error.message.orEmpty()
            return when {
                message.contains("does not contain Apple Music play activity", ignoreCase = true) ->
                    "This file does not contain Apple Music play activity"
                message.contains("play-activity columns", ignoreCase = true) ->
                    "The Apple Music play-activity columns in this export are not supported"
                message.contains("No valid Apple Music listening", ignoreCase = true) ->
                    "No valid Apple Music listening history entries found"
                message.contains("oversized", ignoreCase = true) ||
                    message.contains("too large", ignoreCase = true) ->
                    "This Apple Music export is too large to import safely on this device"
                message.contains("Could not open the Apple Music export", ignoreCase = true) ||
                    error is SecurityException ->
                    "Invalid file URI"
                error is java.util.zip.ZipException ->
                    "The selected file is not a valid Apple Music export ZIP"
                else -> "Apple Music import failed"
            }
        }
    }

    sealed class ImportState {
        object Idle : ImportState()
        data class Parsing(val fileName: String) : ImportState()
        data class Importing(
            val current: Int,
            val total: Int,
            val tracksImported: Int,
            val eventsCreated: Int,
            val progressFraction: Float? = null,
        ) : ImportState()
        data class Completed(val result: ImportResult) : ImportState()
        data class Error(val message: String) : ImportState()
    }

    data class ImportResult(
        val tracksImported: Int,
        val eventsCreated: Int,
        val duplicatesSkipped: Int,
        val shortPlaysSkipped: Int,
        val malformedRows: Int,
        val totalEntries: Int,
        /** Rows whose artist was recovered from the sibling files rather than a column. */
        val artistRecoveredRows: Int,
        val errors: List<String>,
    ) {
        val isSuccess: Boolean
            get() = eventsCreated > 0 || duplicatesSkipped > 0 || shortPlaysSkipped > 0
    }

    private val importMutex = Mutex()

    private val _importState = MutableStateFlow<ImportState>(ImportState.Idle)
    val importState: StateFlow<ImportState> = _importState.asStateFlow()

    /**
     * Copies the chosen export into app-private storage so the worker can restart after process
     * death without depending on a provider's persistable-URI support.
     */
    suspend fun stageImportFile(context: Context, uri: Uri): File =
        withContext(Dispatchers.IO) {
            val application = context.applicationContext
            val directory = File(application.filesDir, STAGED_IMPORT_DIR)
            if (!directory.exists() && !directory.mkdirs()) {
                throw IOException("Could not prepare Apple Music import storage")
            }
            cleanupStaleStagedFiles(directory)

            val suffix = stagedExtensionFor(getFileName(application, uri))
            val staged = File.createTempFile(STAGED_IMPORT_PREFIX, suffix, directory)
            try {
                copyUriWithLimit(application, uri, staged)
                staged
            } catch (failure: Throwable) {
                runCatching { staged.delete() }
                throw failure
            }
        }

    fun deleteStagedImportFile(context: Context, filePath: String?) {
        if (filePath.isNullOrBlank()) return
        val directory = File(context.applicationContext.filesDir, STAGED_IMPORT_DIR)
        val canonicalDirectory = runCatching { directory.canonicalFile }.getOrNull() ?: return
        val file = runCatching { File(filePath).canonicalFile }.getOrNull() ?: return

        val owned = file.parentFile == canonicalDirectory &&
            file.name.startsWith(STAGED_IMPORT_PREFIX) &&
            ALLOWED_STAGED_SUFFIXES.any { file.name.endsWith(it, ignoreCase = true) }
        if (owned && file.exists() && !file.delete()) {
            Log.w(TAG, "Could not delete staged Apple Music import file")
        }
    }

    suspend fun importFromUri(context: Context, uri: Uri): ImportResult =
        importMutex.withLock {
            withContext(Dispatchers.IO) {
                val application = context.applicationContext
                val tempDir = File(application.cacheDir, TEMP_DIR_NAME)
                cleanupStaleTempDir(tempDir)

                val rawName = getFileName(application, uri)
                val fileName = sanitizeDisplayName(rawName ?: "apple-music-export.zip")
                _importState.value = ImportState.Parsing(fileName)

                val errors = mutableListOf<String>()
                val declaredSize = getFileSize(application, uri)
                if (declaredSize != null && declaredSize > MAX_FILE_SIZE_BYTES) {
                    val result = emptyResult(listOf("This Apple Music export is too large to import safely on this device"))
                    _importState.value = ImportState.Error(result.errors.first())
                    return@withContext result
                }

                var workingCopy: File? = null
                var importStarted = false
                try {
                    if (!tempDir.exists() && !tempDir.mkdirs()) {
                        throw IOException("Could not prepare Apple Music import workspace")
                    }

                    // The worker stages the export into app-private storage before enqueuing, so
                    // re-copying it here would double both the disk footprint and the read cost
                    // of an archive that is routinely hundreds of megabytes.
                    val sourceFile = localFileOrNull(uri)?.also { staged ->
                        if (staged.length() > MAX_FILE_SIZE_BYTES) {
                            throw IOException("This Apple Music export is too large to import safely on this device")
                        }
                    } ?: File.createTempFile(TEMP_FILE_PREFIX, stagedExtensionFor(rawName), tempDir).also { copy ->
                        workingCopy = copy
                        copyUriWithLimit(application, uri, copy)
                    }

                    val minimumPlayDurationMs = TrackingRulesPreferences(application).minimumPlayDurationMs
                    val session = StreamingImportSession(
                        errors = errors,
                        minimumPlayDurationMs = minimumPlayDurationMs,
                        knownTotalEntries = 0,
                    )
                    val summary =
                        try {
                            AppleMusicExportParser().parseStreaming(
                                input = sourceFile,
                                tempDir = tempDir,
                                originalFileName = rawName,
                                cancellationCheck = { coroutineContext.ensureActive() },
                            ) { batch, bytesRead, totalBytes ->
                                importStarted = true
                                val fraction =
                                    if (totalBytes > 0L) {
                                        (bytesRead.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                    } else {
                                        null
                                    }
                                session.ingestBatch(batch, fraction)
                            }
                        } catch (failure: Throwable) {
                            session.cleanupOrphansOnAbort()
                            throw failure
                        }

                    if (summary.entriesEmitted == 0) {
                        throw IllegalArgumentException("No valid Apple Music listening history entries found")
                    }

                    importStarted = true
                    val result = session.finish(
                        malformedRows = summary.malformedRows,
                        skippedNonAudioRows = summary.skippedNonAudioRows,
                        artistRecoveredRows = summary.artistRecoveredRows,
                        totalEntriesEmitted = summary.entriesEmitted,
                    )

                    if (result.tracksImported > 0 || result.eventsCreated > 0 || result.duplicatesSkipped > 0) {
                        try {
                            EnrichmentWorker.schedulePostImportEnrichment(application, result.tracksImported.toLong())
                        } catch (e: Exception) {
                            Log.w(TAG, "Failed to schedule post-import enrichment", e)
                        }
                    }

                    _importState.value = ImportState.Completed(result)
                    result
                } catch (e: CancellationException) {
                    _importState.value = ImportState.Idle
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Apple Music import failed", e)
                    addCappedError(errors, userFacingError(e))
                    val result = emptyResult(errors.toList())
                    _importState.value = ImportState.Error(errors.firstOrNull() ?: "Apple Music import failed")
                    result
                } finally {
                    if (importStarted) {
                        // A cancelled import may already have committed batches.
                        runCatching { statsRepository.invalidateCache() }
                            .onFailure { Log.w(TAG, "Failed to invalidate stats after Apple Music import", it) }
                    }
                    workingCopy?.let { file ->
                        if (file.exists() && !file.delete()) {
                            Log.w(TAG, "Could not delete temporary Apple Music import file")
                        }
                    }
                    tempDir.deleteRecursively()
                }
            }
        }

    /**
     * The only parts of a track resolution the import reads back on cache hits.
     *
     * Intentionally omits `isNewTrack` so repeated plays of a newly created track are never
     * counted again as newly discovered tracks.
     */
    private class CachedTrack(
        val trackId: Long,
        val durationMs: Long?,
    )

    /** Case-insensitive track cache key that avoids per-row `.lowercase()` String allocations. */
    private class TrackCacheKey(
        private val title: String,
        private val artist: String,
        private val album: String?,
    ) {
        private val hash: Int = computeHash()

        private fun computeHash(): Int {
            var h = caseInsensitiveHash(title)
            h = 31 * h + caseInsensitiveHash(artist)
            h = 31 * h + if (album == null) 0 else caseInsensitiveHash(album)
            return h
        }

        override fun hashCode(): Int = hash

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is TrackCacheKey) return false
            return hash == other.hash &&
                (title === other.title || title.equals(other.title, ignoreCase = true)) &&
                (artist === other.artist || artist.equals(other.artist, ignoreCase = true)) &&
                (album === other.album || (album != null && other.album != null && album.equals(other.album, ignoreCase = true)))
        }
    }

    /** Case-insensitive scrub-coalescing key (`title` + `playedAtMillis`) with zero String allocations. */
    private class PlayKey(
        private val trackName: String,
        private val playedAtMillis: Long,
    ) {
        private val hash: Int = 31 * caseInsensitiveHash(trackName) + playedAtMillis.hashCode()

        override fun hashCode(): Int = hash

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is PlayKey) return false
            return playedAtMillis == other.playedAtMillis &&
                hash == other.hash &&
                (trackName === other.trackName || trackName.equals(other.trackName, ignoreCase = true))
        }
    }

    /**
     * Stateful streaming importer with O(1) memory relative to export length.
     *
     * Buffers at most [SCRUB_COALESCE_WINDOW] plays to collapse Apple's adjacent scrub-split rows
     * (keeping the longest duration) before resolving tracks and flushing in [FLUSH_BATCH_SIZE]
     * Room transactions.
     */
    private inner class StreamingImportSession(
        private val errors: MutableList<String>,
        private val minimumPlayDurationMs: Long,
        private val knownTotalEntries: Int,
    ) {
        private val trackCache = HashMap<TrackCacheKey, CachedTrack>()
        private val createdTrackIds = LinkedHashSet<Long>()
        private val metadataPreparedIds = HashSet<Long>()
        private val pendingMetadata = LinkedHashMap<Long, Track>()
        private val pendingEvents = ArrayList<ListeningEvent>(FLUSH_BATCH_SIZE)
        private val coalesceWindow = LinkedHashMap<PlayKey, AppleMusicExportParser.Entry>(SCRUB_COALESCE_WINDOW * 2)
        private var bulkArtistCache: ArtistLinkingService.BulkArtistCache? = null

        private suspend fun artistCache(): ArtistLinkingService.BulkArtistCache =
            bulkArtistCache ?: artistLinkingService.preloadBulkArtistCache().also { bulkArtistCache = it }

        private var ingestedCount = 0
        private var tracksImported = 0
        private var eventsCreated = 0
        private var duplicatesSkipped = 0
        private var shortPlaysSkipped = 0

        suspend fun ingestBatch(
            entries: List<AppleMusicExportParser.Entry>,
            progressFraction: Float?,
        ) {
            for (i in entries.indices) {
                val entry = entries[i]
                if (ingestedCount % PROGRESS_UPDATE_INTERVAL == 0) {
                    coroutineContext.ensureActive()
                    _importState.value = ImportState.Importing(
                        current = ingestedCount,
                        total = knownTotalEntries,
                        tracksImported = tracksImported,
                        eventsCreated = eventsCreated,
                        progressFraction = progressFraction,
                    )
                }
                ingestedCount++

                val playKey = PlayKey(entry.trackName, entry.playedAtMillis)
                val previous = coalesceWindow[playKey]
                if (previous == null) {
                    coalesceWindow[playKey] = entry
                    if (coalesceWindow.size > SCRUB_COALESCE_WINDOW) {
                        val oldestIterator = coalesceWindow.entries.iterator()
                        val oldest = oldestIterator.next().value
                        oldestIterator.remove()
                        processCanonicalEntry(oldest)
                    }
                } else {
                    val incomingIsBetter =
                        entry.msPlayed > previous.msPlayed ||
                            (entry.msPlayed == previous.msPlayed &&
                                ArtistParser.isUnknownArtist(previous.artistName) &&
                                !ArtistParser.isUnknownArtist(entry.artistName))
                    if (incomingIsBetter) {
                        coalesceWindow[playKey] = entry
                    }
                    duplicatesSkipped++
                }
            }
        }

        suspend fun finish(
            malformedRows: Int,
            skippedNonAudioRows: Int,
            artistRecoveredRows: Int,
            totalEntriesEmitted: Int,
        ): ImportResult {
            try {
                if (coalesceWindow.isNotEmpty()) {
                    val remaining = coalesceWindow.values.toList()
                    coalesceWindow.clear()
                    for (entry in remaining) {
                        coroutineContext.ensureActive()
                        processCanonicalEntry(entry)
                    }
                }
                flush()
                flushMetadata()
            } catch (failure: Throwable) {
                cleanupOrphansOnAbort()
                throw failure
            }

            if (errors.isNotEmpty() && createdTrackIds.isNotEmpty()) {
                val removed = runCatching { removeOrphanedTracks(createdTrackIds) }.getOrDefault(0)
                tracksImported = (tracksImported - removed).coerceAtLeast(0)
            }
            _importState.value = ImportState.Importing(
                current = totalEntriesEmitted,
                total = totalEntriesEmitted,
                tracksImported = tracksImported,
                eventsCreated = eventsCreated,
                progressFraction = 1f,
            )

            return ImportResult(
                tracksImported = tracksImported,
                eventsCreated = eventsCreated,
                duplicatesSkipped = duplicatesSkipped,
                shortPlaysSkipped = shortPlaysSkipped,
                malformedRows = malformedRows,
                totalEntries = totalEntriesEmitted + malformedRows + skippedNonAudioRows,
                artistRecoveredRows = artistRecoveredRows,
                errors = errors.toList(),
            )
        }

        suspend fun cleanupOrphansOnAbort() {
            if (createdTrackIds.isEmpty()) return
            withContext(NonCancellable) {
                runCatching { removeOrphanedTracks(createdTrackIds) }
                    .onSuccess { removed -> tracksImported = (tracksImported - removed).coerceAtLeast(0) }
                    .onFailure { Log.w(TAG, "Failed to clean up orphaned Apple Music tracks", it) }
            }
        }

        private suspend fun processCanonicalEntry(entry: AppleMusicExportParser.Entry) {
            if (!shouldImportApplePlay(entry.msPlayed, minimumPlayDurationMs)) {
                shortPlaysSkipped++
                return
            }

            try {
                val cacheKey = TrackCacheKey(entry.trackName, entry.artistName, entry.albumName)
                val cachedTrack = trackCache[cacheKey] ?: resolveAppleTrack(entry).let { resolved ->
                    val linkedTrack =
                        if (resolved.isNewTrack) {
                            try {
                                artistLinkingService.linkArtistsForNewTrackBulk(resolved.track, artistCache())
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Log.w(TAG, "Failed to link artists for Apple Music track ${resolved.trackId}", e)
                                resolved.track
                            }
                        } else if (resolved.track.primaryArtistId == null) {
                            try {
                                artistLinkingService.linkArtistsForTrack(resolved.track)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Log.w(TAG, "Failed to link artists for Apple Music track ${resolved.trackId}", e)
                                resolved.track
                            }
                        } else {
                            resolved.track
                        }

                    if (resolved.isNewTrack && createdTrackIds.add(resolved.trackId)) {
                        tracksImported++
                    }

                    if (metadataPreparedIds.size >= MAX_TRACK_CACHE) metadataPreparedIds.clear()
                    if (metadataPreparedIds.add(resolved.trackId)) {
                        pendingMetadata[resolved.trackId] = linkedTrack
                    }

                    CachedTrack(
                        trackId = resolved.trackId,
                        durationMs = linkedTrack.duration,
                    ).also { cached ->
                        if (trackCache.size >= MAX_TRACK_CACHE) trackCache.clear()
                        trackCache[cacheKey] = cached
                    }
                }

                val knownDurationMs = cachedTrack.durationMs?.takeIf { it > 0L }
                val completionPercentage = knownDurationMs?.let { duration ->
                    ((entry.msPlayed * 100L) / duration).coerceIn(0L, 100L).toInt()
                } ?: DEFAULT_COMPLETION_PERCENTAGE

                // Apple logs "Event Start Timestamp", i.e. when playback BEGAN, which is the
                // same point the live tracker stores in `timestamp`. Treating it as the end
                // shifted every imported play backwards by its own length.
                val startTimestamp = entry.playedAtMillis
                pendingEvents.add(
                    ListeningEvent(
                        track_id = cachedTrack.trackId,
                        timestamp = startTimestamp,
                        playDuration = entry.msPlayed,
                        completionPercentage = completionPercentage,
                        source = IMPORT_SOURCE,
                        wasSkipped = isAppleSkip(entry.msPlayed, completionPercentage),
                        isReplay = false,
                        estimatedDurationMs = knownDurationMs,
                        pauseCount = 0,
                        sessionId = null,
                        endTimestamp = startTimestamp + entry.msPlayed,
                    ),
                )
                if (pendingEvents.size >= FLUSH_BATCH_SIZE) flush()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to import an Apple Music history row", e)
                addCappedError(errors, "A listening-history row could not be imported")
            }
        }

        private suspend fun flushMetadata() {
            if (pendingMetadata.isEmpty()) return
            val batch = pendingMetadata.values.toList()
            pendingMetadata.clear()
            try {
                ensureEnrichedMetadataBatch(batch)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Metadata preparation is secondary: never lose listening events if it fails.
                Log.w(TAG, "Failed to prepare enrichment metadata for Apple Music batch", e)
            }
        }

        private suspend fun flush() {
            if (pendingEvents.isEmpty()) return
            try {
                val inserted = listeningEventDao.insertAllBatchedWithDedup(pendingEvents)
                eventsCreated += inserted.inserted
                duplicatesSkipped += inserted.skipped
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Batch insert failed, falling back to individual inserts", e)
                for (event in pendingEvents) {
                    try {
                        val single = listeningEventDao.insertAllBatchedWithDedup(listOf(event))
                        eventsCreated += single.inserted
                        duplicatesSkipped += single.skipped
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (e2: Exception) {
                        Log.e(TAG, "Failed to insert individual event for track ${event.track_id}", e2)
                        addCappedError(errors, "A listening event could not be imported")
                    }
                }
            } finally {
                pendingEvents.clear()
            }
            flushMetadata()
        }
    }

    internal suspend fun importEntries(
        parsed: AppleMusicExportParser.ParseResult,
        errors: MutableList<String>,
        minimumPlayDurationMs: Long,
    ): ImportResult {
        val session = StreamingImportSession(
            errors = errors,
            minimumPlayDurationMs = minimumPlayDurationMs,
            knownTotalEntries = parsed.entries.size,
        )
        try {
            session.ingestBatch(parsed.entries, progressFraction = null)
        } catch (failure: Throwable) {
            session.cleanupOrphansOnAbort()
            throw failure
        }
        return session.finish(
            malformedRows = parsed.malformedRows,
            skippedNonAudioRows = parsed.skippedNonAudioRows,
            artistRecoveredRows = parsed.artistRecoveredRows,
            totalEntriesEmitted = parsed.entries.size,
        )
    }

    /**
     * Resolves an Apple Music play to a [Track]. When the export left the artist unknown,
     * checks if the user's own Tempo library already has a single unambiguous real-artist track
     * with the same title (or title + album) so we avoid creating an "Unknown Artist" duplicate.
     */
    private suspend fun resolveAppleTrack(entry: AppleMusicExportParser.Entry): TrackResolver.Resolution {
        if (ArtistParser.isUnknownArtist(entry.artistName)) {
            val knownCandidates =
                trackRepository.findCandidatesByTitle(entry.trackName).filterNot { candidate ->
                    ArtistParser.isUnknownArtist(candidate.artist) ||
                        ArtistParser.isPlaceholderArtistName(candidate.artist)
                }
            val entryAlbum = entry.albumName?.trim()?.takeIf { it.isNotEmpty() }
            val matched =
                if (entryAlbum != null) {
                    knownCandidates
                        .filter { it.album?.trim()?.equals(entryAlbum, ignoreCase = true) == true }
                        .singleOrNull()
                        ?: knownCandidates.singleOrNull()?.takeIf { it.album.isNullOrBlank() }
                } else {
                    knownCandidates.singleOrNull()
                }

            if (matched != null) {
                var updated = matched
                var dirty = false
                if (updated.album.isNullOrBlank() && entryAlbum != null) {
                    updated = updated.copy(album = entryAlbum)
                    dirty = true
                }
                if ((updated.duration == null || updated.duration <= 0L) && entry.mediaDurationMs != null) {
                    updated = updated.copy(duration = entry.mediaDurationMs)
                    dirty = true
                }
                if (dirty) trackRepository.update(updated)
                return TrackResolver.Resolution(
                    trackId = updated.id,
                    isNewTrack = false,
                    track = updated,
                )
            }
        }

        return trackResolver.resolve(
            TrackResolver.Query(
                title = entry.trackName,
                artist = entry.artistName,
                album = entry.albumName,
                duration = entry.mediaDurationMs,
            ),
        )
    }

    private suspend fun ensureEnrichedMetadataBatch(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        val now = System.currentTimeMillis()
        val existingByTrackId =
            tracks.map { it.id }
                .distinct()
                .chunked(900)
                .flatMap { enrichedMetadataDao.forTracksSync(it) }
                .associateBy { it.trackId }

        val toUpsert = ArrayList<EnrichedMetadata>()
        for (track in tracks) {
            val existing = existingByTrackId[track.id]
            val unknownArtist = ArtistParser.isUnknownArtist(track.artist)
            if (existing == null) {
                toUpsert += EnrichedMetadata(
                    trackId = track.id,
                    albumTitle = track.album,
                    artistName = track.artist.takeUnless { unknownArtist },
                    trackDurationMs = track.duration,
                    enrichmentStatus = if (unknownArtist) EnrichmentStatus.SKIPPED else EnrichmentStatus.PENDING,
                    cacheTimestamp = now,
                )
            } else {
                var updated = existing
                var changed = false
                if (updated.albumTitle.isNullOrBlank() && !track.album.isNullOrBlank()) {
                    updated = updated.copy(albumTitle = track.album)
                    changed = true
                }
                if (updated.trackDurationMs == null && track.duration != null && track.duration > 0L) {
                    updated = updated.copy(trackDurationMs = track.duration)
                    changed = true
                }
                if (!unknownArtist &&
                    (updated.artistName.isNullOrBlank() || ArtistParser.isUnknownArtist(updated.artistName.orEmpty()))
                ) {
                    updated = updated.copy(artistName = track.artist)
                    changed = true
                }
                if (changed) toUpsert += updated
            }
        }
        if (toUpsert.isNotEmpty()) {
            enrichedMetadataDao.upsertAll(toUpsert)
        }
    }

    private suspend fun removeOrphanedTracks(createdTrackIds: Set<Long>): Int {
        if (createdTrackIds.isEmpty()) return 0

        val trackIdsWithEvents = HashSet<Long>()
        createdTrackIds.toList().chunked(900).forEach { chunk ->
            listeningEventDao.getTimestampsForTracks(chunk).forEach { row ->
                trackIdsWithEvents.add(row.track_id)
            }
        }

        var removed = 0
        for (trackId in createdTrackIds) {
            if (trackId in trackIdsWithEvents) continue
            if (trackRepository.deleteTrackWithAllData(trackId).success) removed++
        }
        if (removed > 0) {
            Log.i(TAG, "Removed $removed orphaned tracks left by an interrupted Apple Music import")
        }
        return removed
    }

    private fun emptyResult(errors: List<String>) = ImportResult(
        tracksImported = 0,
        eventsCreated = 0,
        duplicatesSkipped = 0,
        shortPlaysSkipped = 0,
        malformedRows = 0,
        totalEntries = 0,
        artistRecoveredRows = 0,
        errors = errors,
    )

    private suspend fun copyUriWithLimit(context: Context, uri: Uri, destination: File) {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("Could not open the Apple Music export")
        input.use { source ->
            FileOutputStream(destination).use { output ->
                val buffer = ByteArray(IO_BUFFER_SIZE)
                var total = 0L
                while (true) {
                    coroutineContext.ensureActive()
                    val count = source.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > MAX_FILE_SIZE_BYTES) {
                        throw IOException("This Apple Music export is too large to import safely on this device")
                    }
                    output.write(buffer, 0, count)
                }
            }
        }
    }

    private fun cleanupStaleStagedFiles(directory: File) {
        val cutoff = System.currentTimeMillis() - STAGED_IMPORT_MAX_AGE_MS
        directory.listFiles()
            ?.asSequence()
            ?.filter { it.isFile && it.name.startsWith(STAGED_IMPORT_PREFIX) && it.lastModified() < cutoff }
            ?.forEach { if (!it.delete()) Log.w(TAG, "Could not delete stale staged Apple Music import") }
    }

    private fun cleanupStaleTempDir(directory: File) {
        runCatching { directory.deleteRecursively() }
            .onFailure { Log.w(TAG, "Could not clear the Apple Music import workspace", it) }
    }

    private fun getFileSize(context: Context, uri: Uri): Long? = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val index = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (index >= 0 && !cursor.isNull(index)) cursor.getLong(index) else null
        }
    } catch (e: Exception) {
        Log.w(TAG, "Unable to read the Apple Music export size", e)
        null
    }

    private fun getFileName(context: Context, uri: Uri): String? = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0) cursor.getString(index) else null
        }
    } catch (e: Exception) {
        Log.w(TAG, "Unable to read the Apple Music export name", e)
        null
    }

    private fun addCappedError(errors: MutableList<String>, message: String) {
        if (errors.size < MAX_ERRORS) errors.add(message)
        else if (errors.size == MAX_ERRORS) errors.add("…and more errors")
    }

    fun resetState() {
        _importState.value = ImportState.Idle
    }
}
