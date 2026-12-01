package me.avinas.tempo.data.spotify

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import com.squareup.moshi.JsonDataException
import com.squareup.moshi.JsonEncodingException
import com.squareup.moshi.JsonReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.avinas.tempo.data.local.DatabaseOptimization
import me.avinas.tempo.data.local.DatabaseTransactionRunner
import me.avinas.tempo.data.local.DeviceTimeZone
import me.avinas.tempo.data.local.dao.EnrichedMetadataDao
import me.avinas.tempo.data.local.dao.ListeningEventDao
import me.avinas.tempo.data.local.dao.TrackAliasDao
import me.avinas.tempo.data.local.dao.TrackDao
import me.avinas.tempo.data.local.entities.EnrichedMetadata
import me.avinas.tempo.data.local.entities.EnrichmentStatus
import me.avinas.tempo.data.local.entities.ListeningEvent
import me.avinas.tempo.data.local.entities.Track
import me.avinas.tempo.data.preferences.TrackingRulesPreferences
import me.avinas.tempo.data.repository.ArtistLinkingService
import me.avinas.tempo.data.repository.StatsRepository
import me.avinas.tempo.data.repository.TrackResolver
import me.avinas.tempo.data.youtube.SeekableZipReader
import me.avinas.tempo.worker.EnrichmentWorker
import okio.Buffer
import okio.BufferedSource
import okio.ByteString
import okio.ByteString.Companion.of
import okio.buffer
import okio.source
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.SequenceInputStream
import java.nio.ByteBuffer
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipInputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

@Singleton
class SpotifyJsonImportService @Inject constructor(
    private val trackResolver: TrackResolver,
    private val listeningEventDao: ListeningEventDao,
    private val artistLinkingService: ArtistLinkingService,
    private val enrichedMetadataDao: EnrichedMetadataDao,
    private val statsRepository: StatsRepository,
    private val trackDao: TrackDao,
    private val trackAliasDao: TrackAliasDao,
    private val transactionRunner: DatabaseTransactionRunner,
    private val databaseOptimization: DatabaseOptimization,
) {
    companion object {
        private const val TAG = "SpotifyJsonImport"
        private const val DEFAULT_COMPLETION_PERCENTAGE = 80
        private const val MAX_FILE_SIZE_BYTES = 500L * 1024 * 1024
        private const val MAX_TOTAL_STAGED_BYTES = 2L * 1024 * 1024 * 1024
        private const val MIN_FREE_DISK_HEADROOM_BYTES = 64L * 1024 * 1024
        private const val MAX_MS_PLAYED = 86_400_000L
        private const val MAX_START_OFFSET_MS = 4L * 60 * 60 * 1000L
        private const val MAX_STRING_LENGTH = 500
        private const val CANCELLATION_CHECK_INTERVAL = 100
        private const val PROGRESS_EMIT_INTERVAL_MS = 250L
        private const val IMPORT_FLUSH_BATCH = 1_000
        private const val METADATA_UPSERT_BATCH = 500
        private const val MAX_STAGED_FILES = 200
        private const val MAX_ZIP_ENTRIES = 10_000
        private const val MAX_ERRORS = 30
        private const val TRACK_INDEX_PAGE_SIZE = 2_000
        private const val MAX_INDEXED_TRACKS = 100_000
        private const val SNIFF_BYTES = 8 * 1024
        private const val MAX_PARSED_ENTRIES_PER_FILE = 1_500_000
        private const val MAX_PARSED_ENTRIES_TOTAL = 2_500_000

        // Precompiled Moshi JsonReader key tries: selectName() matches keys directly against
        // Okio's byte buffer with zero String allocations per field (eliminates millions of
        // key String allocations across multi-year exports).
        private val EXTENDED_KEY_OPTIONS: JsonReader.Options = JsonReader.Options.of(
            "ts",
            "ms_played",
            "master_metadata_track_name",
            "master_metadata_album_artist_name",
            "master_metadata_album_album_name",
            "spotify_track_uri",
            "episode_name",
            "episode_show_name",
            "spotify_episode_uri",
            "audiobook_title",
            "audiobook_uri",
            "audiobook_chapter_uri",
            "audiobook_chapter_title",
            "reason_end",
            "skipped",
        )

        private val BASIC_KEY_OPTIONS: JsonReader.Options = JsonReader.Options.of(
            "endTime",
            "artistName",
            "trackName",
            "albumName",
            "trackUri",
            "podcastName",
            "episodeName",
            "msPlayed",
        )

        private val ARRAY_SNIFF_KEY_OPTIONS: JsonReader.Options = JsonReader.Options.of(
            "ts",
            "ms_played",
            "master_metadata_track_name",
            "spotify_track_uri",
            "episode_show_name",
            "spotify_episode_uri",
            "audiobook_title",
            "audiobook_uri",
            "endTime",
            "trackName",
            "artistName",
            "msPlayed",
            "podcastName",
            "episodeName",
        )

        private val NDJSON_SNIFF_KEY_OPTIONS: JsonReader.Options = JsonReader.Options.of(
            "ts",
            "ms_played",
            "master_metadata_track_name",
            "spotify_track_uri",
        )

        private fun canonicalReasonEnd(raw: String?): String? {
            if (raw.isNullOrEmpty()) return null
            return when (raw) {
                "trackdone" -> "trackdone"
                "fwdbtn" -> "fwdbtn"
                "backbtn" -> "backbtn"
                "donebad" -> "donebad"
                "endplay" -> "endplay"
                "logout" -> "logout"
                "remote" -> "remote"
                "trackerror" -> "trackerror"
                "unexpected-exit" -> "unexpected-exit"
                "unexpected-exit-while-paused" -> "unexpected-exit-while-paused"
                "unknown" -> "unknown"
                else -> raw.trim().lowercase(Locale.ROOT).takeIf { it.isNotEmpty() }
            }
        }

        // 2006-01-01T00:00:00Z (Spotify founded April 2006)
        internal const val SPOTIFY_MIN_EPOCH_MS = 1_136_073_600_000L
        private const val MAX_FUTURE_SKEW_MS = 7L * 24 * 60 * 60 * 1000L

        const val IMPORT_SOURCE = "com.spotify.music.import.json"
        const val IMPORT_SOURCE_BASIC = "com.spotify.music.import.json.basic"

        const val STAGED_IMPORT_DIR = "spotify_imports"
        private const val STAGED_MANIFEST_PREFIX = "spotify-manifest-"
        private const val STAGED_HISTORY_PREFIX = "spotify-history-"
        private const val STAGED_IMPORT_MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000L

        // Legitimate short tracks/interludes played to completion ("trackdone")
        // are kept above this floor even if shorter than the user's skip threshold.
        private const val MIN_COMPLETED_SHORT_TRACK_MS = 5_000L

        // Spotify reason_end values that indicate an explicit user skip.
        // "trackdone" = completed; "endplay"/"logout"/"unexpected" = interrupted, not skips.
        private val SKIP_REASONS = setOf("fwdbtn", "backbtn", "donebad")

        private val UTF8_BOM: ByteString = of(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        private val CONTROL_CHARS_REGEX = Regex("[\\r\\n\\t\\u0000-\\u001F\\u007F]+")

        private val NON_HISTORY_FILE_KEYWORDS = listOf(
            "readmefirst",
            "userdata",
            "yourlibrary",
            "playlist",
            "searchqueries",
            "inferences",
            "follow",
            "identifiers",
            "marquee",
            "payments",
            "identity",
            "podcastinteractivity",
            "duofamily",
            "familyplan",
            "yoursoundcapsule",
            "tasteprofiles",
            "wrapped",
            "useraddress",
            "technical_log",
            "technicallog",
        )

        internal fun sanitizeDisplayName(value: String): String =
            value.replace(CONTROL_CHARS_REGEX, " ").trim().take(120).ifBlank { "spotify_export.json" }

        private fun isZipMagic(header: ByteArray, len: Int): Boolean =
            len >= 4 &&
                header[0] == 0x50.toByte() &&
                header[1] == 0x4B.toByte() &&
                (
                    (header[2] == 0x03.toByte() && header[3] == 0x04.toByte()) ||
                        (header[2] == 0x05.toByte() && header[3] == 0x06.toByte())
                    )

        internal fun isLikelySpotifyHistoryFileName(name: String): Boolean {
            val base = name.substringAfterLast('/').substringAfterLast('\\').lowercase(Locale.ROOT)
            if (base.startsWith("._")) return false
            if (!base.endsWith(".json") && !base.endsWith(".ndjson")) return false
            return base.contains("streaming_history") ||
                base.contains("streaminghistory") ||
                base.contains("endsong")
        }

        internal fun isBlockedNonHistoryEntryName(name: String): Boolean {
            val normalized = name.replace('\\', '/').lowercase(Locale.ROOT)
            if (normalized.contains("__macosx/")) return true
            val base = normalized.substringAfterLast('/')
            if (base.startsWith("._") || base.startsWith(".")) return true
            if (!base.endsWith(".json") && !base.endsWith(".ndjson")) return true
            return NON_HISTORY_FILE_KEYWORDS.any { base.contains(it) }
        }
    }

    private val importMutex = Mutex()

    private val _importState = MutableStateFlow<ImportState>(ImportState.Idle)
    val importState: StateFlow<ImportState> = _importState.asStateFlow()

    sealed class ImportState {
        object Idle : ImportState()

        data class Parsing(
            val fileName: String,
            val filesProcessed: Int,
            val totalFiles: Int,
            val progressFraction: Float? = null,
            val detail: String? = null,
        ) : ImportState()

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
        val podcastsSkipped: Int,
        val lowQualitySkipped: Int,
        val filesProcessed: Int,
        val totalEntries: Int,
        val errors: List<String>,
        val nonMusicSkipped: Int = 0,
    ) {
        val isSuccess: Boolean
            get() =
                (
                    eventsCreated > 0 ||
                        duplicatesSkipped > 0 ||
                        lowQualitySkipped > 0 ||
                        podcastsSkipped > 0 ||
                        nonMusicSkipped > 0
                    ) || (filesProcessed > 0 && errors.isEmpty())
    }

    data class ParsedEntry(
        val trackName: String,
        val artistName: String,
        val albumName: String?,
        val spotifyTrackId: String?,
        val endTimeMillis: Long,
        val msPlayed: Long,
        val wasSkipped: Boolean = false,
        val isPodcast: Boolean = false,
        val reasonEnd: String? = null,
        val source: String = IMPORT_SOURCE,
    )

    internal enum class SpotifyFileFormat(val priority: Int) {
        EXTENDED_ARRAY(0),
        EXTENDED_NDJSON(1),
        BASIC_MUSIC_ARRAY(2),
        BASIC_PODCAST_ARRAY(3),
        UNSUPPORTED(4),
    }

    private sealed class ReadOutcome {
        data class Music(val entry: ParsedEntry) : ReadOutcome()
        object Podcast : ReadOutcome()
        object NonMusic : ReadOutcome()
        object Malformed : ReadOutcome()
    }

    private data class StagedSource(
        val file: File,
        val label: String,
        val format: SpotifyFileFormat,
    )

    private data class ImportCheckpoint(
        val fileIndex: Int,
        val entriesProcessedInFile: Int,
    )

    fun writeImportManifest(context: Context, uris: List<Uri>): File {
        val dir = ensureStagingDir(context)
        cleanupStaleStagedFiles(dir)
        val runId = UUID.randomUUID().toString()
        val manifest = File(dir, "$STAGED_MANIFEST_PREFIX$runId.txt")
        manifest.writeText(uris.joinToString("\n") { it.toString() }, Charsets.UTF_8)
        return manifest
    }

    fun cleanupImportManifest(context: Context, manifestPath: String?) {
        if (manifestPath.isNullOrBlank()) return
        val dir = File(context.applicationContext.filesDir, STAGED_IMPORT_DIR)
        val canonicalDir = runCatching { dir.canonicalFile }.getOrNull() ?: return
        val manifest = runCatching { File(manifestPath).canonicalFile }.getOrNull() ?: return
        if (manifest.parentFile != canonicalDir) return
        val runId = manifest.name.removePrefix(STAGED_MANIFEST_PREFIX).removeSuffix(".txt")
        runCatching { manifest.delete() }
        runCatching { File(canonicalDir, "$STAGED_HISTORY_PREFIX$runId").deleteRecursively() }
        runCatching { File(canonicalDir, "$STAGED_MANIFEST_PREFIX$runId.checkpoint").delete() }
    }

    fun reportError(message: String) {
        _importState.value = ImportState.Error(message)
    }

    private fun ensureStagingDir(context: Context): File {
        val dir = File(context.applicationContext.filesDir, STAGED_IMPORT_DIR)
        if (!dir.exists() && !dir.mkdirs()) {
            throw IOException("Could not create Spotify import staging directory")
        }
        return dir
    }

    private fun cleanupStaleStagedFiles(dir: File) {
        val cutoff = System.currentTimeMillis() - STAGED_IMPORT_MAX_AGE_MS
        dir.listFiles()?.forEach { child ->
            if (child.lastModified() < cutoff) {
                runCatching { child.deleteRecursively() }
            }
        }
    }

    suspend fun importFromManifest(
        context: Context,
        manifestPath: String,
    ): ImportResult = withContext(Dispatchers.IO) {
        val manifestFile = File(manifestPath)
        if (!manifestFile.isFile || !manifestFile.canRead()) {
            val msg = "Import file list is no longer available. Please select your files again."
            _importState.value = ImportState.Error(msg)
            return@withContext ImportResult(0, 0, 0, 0, 0, 0, 0, listOf(msg))
        }
        val uris = manifestFile
            .readLines(Charsets.UTF_8)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapNotNull { runCatching { Uri.parse(it) }.getOrNull() }
        val runId = manifestFile.name.removePrefix(STAGED_MANIFEST_PREFIX).removeSuffix(".txt")
        try {
            importInternal(context.applicationContext, uris, runId = runId)
        } finally {
            val state = _importState.value
            if (state is ImportState.Completed || state is ImportState.Error) {
                cleanupImportManifest(context, manifestPath)
            }
        }
    }

    suspend fun importFromUris(
        context: Context,
        uris: List<Uri>,
    ): ImportResult = withContext(Dispatchers.IO) {
        val runId = UUID.randomUUID().toString()
        try {
            importInternal(context.applicationContext, uris, runId = runId)
        } finally {
            val dir = File(context.applicationContext.filesDir, STAGED_IMPORT_DIR)
            runCatching { File(dir, "$STAGED_HISTORY_PREFIX$runId").deleteRecursively() }
            runCatching { File(dir, "$STAGED_MANIFEST_PREFIX$runId.checkpoint").delete() }
        }
    }

    private suspend fun importInternal(
        context: Context,
        uris: List<Uri>,
        runId: String,
    ): ImportResult = importMutex.withLock {
        _importState.value = ImportState.Parsing("", 0, uris.size, progressFraction = 0f, detail = "Preparing files...")

        val errors = mutableListOf<String>()
        if (uris.isEmpty()) {
            val msg = "No files selected"
            val result = ImportResult(0, 0, 0, 0, 0, 0, 0, listOf(msg))
            _importState.value = ImportState.Error(msg)
            return@withLock result
        }

        val stagingDir = ensureStagingDir(context)
        cleanupStaleStagedFiles(stagingDir)
        val runStagingDir = File(stagingDir, "$STAGED_HISTORY_PREFIX$runId").apply { mkdirs() }
        val checkpointFile = File(stagingDir, "$STAGED_MANIFEST_PREFIX$runId.checkpoint")
        val existingStagedManifest = File(runStagingDir, "staged_sources.txt")

        var stagedSources = loadStagedSourcesManifest(existingStagedManifest)
        if (stagedSources.isEmpty()) {
            val discovered = mutableListOf<StagedSource>()
            var stagedCounter = 0
            var totalStagedBytes = 0L

            for ((index, uri) in uris.withIndex()) {
                coroutineContext.ensureActive()
                if (discovered.size >= MAX_STAGED_FILES) {
                    addCappedError(errors, "Too many history files (capped at $MAX_STAGED_FILES)")
                    break
                }
                val rawName = getFileName(context, uri) ?: "file_${index + 1}"
                val fileName = sanitizeDisplayName(rawName)
                _importState.value = ImportState.Parsing(
                    fileName = fileName,
                    filesProcessed = index,
                    totalFiles = uris.size,
                    progressFraction = (index.toFloat() / uris.size.coerceAtLeast(1)) * 0.15f,
                    detail = "Scanning $fileName...",
                )
                try {
                    val extracted = stageSourcesFromUri(
                        context = context,
                        uri = uri,
                        fileName = fileName,
                        outDir = runStagingDir,
                        nextId = { ++stagedCounter },
                        remainingBudget = { MAX_TOTAL_STAGED_BYTES - totalStagedBytes },
                        remainingSlots = { MAX_STAGED_FILES - discovered.size },
                        onBytesStaged = { totalStagedBytes += it },
                        onWarning = { addCappedError(errors, it) },
                    )
                    discovered.addAll(extracted)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to read $fileName", e)
                    // ponytail: no e.message — exception text can carry paths/SQL internals.
                    addCappedError(errors, "Could not read $fileName")
                }
            }

            // Process Extended Streaming History before Account Data (basic) so tracks get
            // full spotifyId/album upfront and overlapping basic plays are cleanly skipped.
            stagedSources = discovered.sortedWith(
                compareBy<StagedSource> { it.format.priority }.thenBy { it.label.lowercase(Locale.ROOT) },
            )
            if (stagedSources.isNotEmpty()) {
                saveStagedSourcesManifest(existingStagedManifest, stagedSources)
            }
        }

        if (stagedSources.isEmpty()) {
            val finalErrors = if (errors.isNotEmpty()) {
                errors
            } else {
                listOf("No Spotify streaming history files found. Select Streaming_History_Audio_*.json, StreamingHistory_music_*.json, endsong_*.json, or your Spotify data ZIP.")
            }
            val result = ImportResult(0, 0, 0, 0, 0, 0, 0, finalErrors)
            _importState.value = ImportState.Completed(result)
            return@withLock result
        }

        val minimumPlayDurationMs = runCatching {
            TrackingRulesPreferences(context).minimumPlayDurationMs
        }.getOrDefault(TrackingRulesPreferences.DEFAULT_MIN_PLAY_DURATION_MS)
        val maxValidTimestampMs = System.currentTimeMillis() + MAX_FUTURE_SKEW_MS

        val deviceZone = ZoneId.systemDefault()
        val fixedTzOffsetMinutes: Int? = if (deviceZone.rules.isFixedOffset) {
            deviceZone.rules.getOffset(Instant.EPOCH).totalSeconds / 60
        } else {
            null
        }

        val trackIndex = buildImportTrackIndex()
        var artistCache = artistLinkingService.preloadBulkArtistCache()
        val pendingChunk = ArrayList<ParsedEntry>(IMPORT_FLUSH_BATCH)
        val chunkEvents = ArrayList<ListeningEvent>(IMPORT_FLUSH_BATCH)
        val chunkNewMetadata = ArrayList<EnrichedMetadata>(IMPORT_FLUSH_BATCH)
        val chunkBackfillMetadata = ArrayList<EnrichedMetadata>(64)
        val chunkNewTrackIds = HashSet<Long>(IMPORT_FLUSH_BATCH)

        var filesProcessed = 0
        var totalEntries = 0
        var tracksImported = 0
        var eventsCreated = 0
        var duplicatesSkipped = 0
        var podcastsSkipped = 0
        var lowQualitySkipped = 0
        var nonMusicSkipped = 0
        var totalMusicSeen = 0
        var lastProgressEmitAt = 0L

        val checkpoint = readCheckpoint(checkpointFile)
        val totalStagedBytes = stagedSources.sumOf { it.file.length().coerceAtLeast(1L) }.coerceAtLeast(1L)
        var completedFilesBytes = 0L

        suspend fun flushChunk() {
            if (pendingChunk.isEmpty()) return
            val chunkNow = System.currentTimeMillis()

            try {
                var chunkTracksCreated = 0
                var chunkEventsInserted = 0
                var chunkEventsSkipped = 0

                transactionRunner.run {
                    chunkEvents.clear()
                    chunkNewMetadata.clear()
                    chunkBackfillMetadata.clear()
                    chunkNewTrackIds.clear()

                    for (i in pendingChunk.indices) {
                        val entry = pendingChunk[i]
                        val resolved = resolveAndPrepareEntry(
                            entry = entry,
                            trackIndex = trackIndex,
                            artistCache = artistCache,
                            chunkNewMetadata = chunkNewMetadata,
                            chunkBackfillMetadata = chunkBackfillMetadata,
                            nowMs = chunkNow,
                        )
                        if (resolved.isNewTrack) {
                            chunkTracksCreated++
                            chunkNewTrackIds.add(resolved.trackId)
                        }
                        chunkEvents.add(
                            createListeningEvent(
                                trackId = resolved.trackId,
                                trackDurationMs = resolved.trackDurationMs,
                                entry = entry,
                                deviceZone = deviceZone,
                                fixedTzOffsetMinutes = fixedTzOffsetMinutes,
                            ),
                        )
                    }

                    if (chunkEvents.isNotEmpty()) {
                        val insertResult = listeningEventDao.insertAllBatchedWithDedup(
                            events = chunkEvents,
                            knownEmptyTrackIds = chunkNewTrackIds,
                        )
                        chunkEventsInserted += insertResult.inserted
                        chunkEventsSkipped += insertResult.skipped
                    }

                    // Brand-new tracks have zero existing metadata or artwork — single INSERT OR IGNORE
                    // avoids pre-read IN(...) and per-track artwork SELECTs entirely.
                    if (chunkNewMetadata.isNotEmpty()) {
                        chunkNewMetadata.chunked(METADATA_UPSERT_BATCH).forEach { rows ->
                            try {
                                enrichedMetadataDao.insertAllIfAbsent(rows)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Log.w(TAG, "Failed to batch-insert enriched metadata for ${rows.size} tracks", e)
                            }
                        }
                    }

                    if (chunkBackfillMetadata.isNotEmpty()) {
                        chunkBackfillMetadata.chunked(METADATA_UPSERT_BATCH).forEach { rows ->
                            try {
                                enrichedMetadataDao.upsertAllFromAutomaticEnrichment(rows)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Log.w(TAG, "Failed to batch-upsert backfilled metadata for ${rows.size} tracks", e)
                            }
                        }
                    }
                }

                tracksImported += chunkTracksCreated
                eventsCreated += chunkEventsInserted
                duplicatesSkipped += chunkEventsSkipped
                pendingChunk.clear()
            } catch (e: CancellationException) {
                pendingChunk.clear()
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Chunk transaction failed (${pendingChunk.size} entries), falling back per-entry", e)
                // The rolled-back transaction may have inserted tracks/artists into the in-memory
                // caches whose rows no longer exist in SQLite. Clear caches so fallback resolves
                // against committed DB state only.
                trackIndex.clear()
                trackIndex.isComplete = false
                artistCache = ArtistLinkingService.BulkArtistCache(isComplete = false)
                val singleNewMetadata = ArrayList<EnrichedMetadata>(1)
                val singleBackfillMetadata = ArrayList<EnrichedMetadata>(1)
                for (i in pendingChunk.indices) {
                    val entry = pendingChunk[i]
                    coroutineContext.ensureActive()
                    try {
                        singleNewMetadata.clear()
                        singleBackfillMetadata.clear()
                        val resolved = resolveAndPrepareEntry(
                            entry = entry,
                            trackIndex = trackIndex,
                            artistCache = artistCache,
                            chunkNewMetadata = singleNewMetadata,
                            chunkBackfillMetadata = singleBackfillMetadata,
                            nowMs = chunkNow,
                        )
                        if (resolved.isNewTrack) {
                            tracksImported++
                        }
                        val event = createListeningEvent(
                            trackId = resolved.trackId,
                            trackDurationMs = resolved.trackDurationMs,
                            entry = entry,
                            deviceZone = deviceZone,
                            fixedTzOffsetMinutes = fixedTzOffsetMinutes,
                        )
                        // Route single-entry fallback through insertAllBatchedWithDedup so
                        // Layer 1 fingerprints and Layer 2 reconciliation are never bypassed.
                        val singleResult = listeningEventDao.insertAllBatchedWithDedup(listOf(event))
                        eventsCreated += singleResult.inserted
                        duplicatesSkipped += singleResult.skipped
                        if (singleNewMetadata.isNotEmpty()) {
                            runCatching { enrichedMetadataDao.insertAllIfAbsent(singleNewMetadata) }
                        }
                        if (singleBackfillMetadata.isNotEmpty()) {
                            runCatching { enrichedMetadataDao.upsertAllFromAutomaticEnrichment(singleBackfillMetadata) }
                        }
                    } catch (e2: CancellationException) {
                        throw e2
                    } catch (e2: Exception) {
                        // ponytail: track titles are PII — never into logcat or the errors list.
                        Log.e(TAG, "Failed to import an entry", e2)
                        addCappedError(errors, "Failed to import an entry")
                    }
                }
                pendingChunk.clear()
            } finally {
                chunkEvents.clear()
                chunkNewMetadata.clear()
                chunkBackfillMetadata.clear()
                chunkNewTrackIds.clear()
            }
        }

        try {
            for ((sourceIdx, source) in stagedSources.withIndex()) {
                coroutineContext.ensureActive()
                val fileLen = source.file.length().coerceAtLeast(1L)
                if (checkpoint != null && sourceIdx < checkpoint.fileIndex) {
                    completedFilesBytes += fileLen
                    filesProcessed++
                    continue
                }
                val skipCount = if (checkpoint != null && sourceIdx == checkpoint.fileIndex) {
                    checkpoint.entriesProcessedInFile
                } else {
                    0
                }

                val baseFraction = 0.15f + (completedFilesBytes.toFloat() / totalStagedBytes.toFloat()) * 0.85f
                _importState.value = ImportState.Parsing(
                    fileName = source.label,
                    filesProcessed = sourceIdx,
                    totalFiles = stagedSources.size,
                    progressFraction = baseFraction.coerceIn(0f, 1f),
                    detail = "Importing ${source.label} (${sourceIdx + 1}/${stagedSources.size})...",
                )

                var entriesSeenInFile = 0
                var malformedInFile = 0
                var fileParsedAnything = false
                var hitGlobalCap = false

                // Okio's source().buffer() already buffers directly in 8 KB segments; wrapping
                // FileInputStream directly avoids a redundant 32 KB BufferedInputStream copy.
                val countingStream = CountingInputStream(FileInputStream(source.file))
                try {
                    countingStream.use { input ->
                        streamSpotifySource(
                            inputStream = input,
                            format = source.format,
                            maxValidTimestampMs = maxValidTimestampMs,
                            onOutcome = { outcome ->
                                entriesSeenInFile++
                                val checkBoundary = entriesSeenInFile % CANCELLATION_CHECK_INTERVAL == 0
                                if (checkBoundary) {
                                    coroutineContext.ensureActive()
                                }
                                if (entriesSeenInFile > MAX_PARSED_ENTRIES_PER_FILE) {
                                    addCappedError(errors, "${source.label} exceeded entry safety limit ($MAX_PARSED_ENTRIES_PER_FILE)")
                                    return@streamSpotifySource false
                                }
                                if (totalEntries >= MAX_PARSED_ENTRIES_TOTAL) {
                                    hitGlobalCap = true
                                    return@streamSpotifySource false
                                }
                                if (entriesSeenInFile <= skipCount) {
                                    return@streamSpotifySource true
                                }

                                when (outcome) {
                                    is ReadOutcome.Podcast -> {
                                        fileParsedAnything = true
                                        totalEntries++
                                        podcastsSkipped++
                                    }
                                    is ReadOutcome.NonMusic -> {
                                        fileParsedAnything = true
                                        totalEntries++
                                        nonMusicSkipped++
                                    }
                                    is ReadOutcome.Malformed -> {
                                        malformedInFile++
                                    }
                                    is ReadOutcome.Music -> {
                                        fileParsedAnything = true
                                        totalEntries++
                                        val entry = outcome.entry
                                        if (!shouldImportSpotifyPlay(entry, minimumPlayDurationMs)) {
                                            lowQualitySkipped++
                                        } else {
                                            totalMusicSeen++
                                            pendingChunk.add(entry)
                                            if (pendingChunk.size >= IMPORT_FLUSH_BATCH) {
                                                flushChunk()
                                                writeCheckpoint(checkpointFile, sourceIdx, entriesSeenInFile)
                                            }
                                        }
                                    }
                                }

                                if (checkBoundary) {
                                    val now = System.currentTimeMillis()
                                    if (now - lastProgressEmitAt >= PROGRESS_EMIT_INTERVAL_MS) {
                                        lastProgressEmitAt = now
                                        val bytesDone = completedFilesBytes + countingStream.bytesRead.coerceAtMost(fileLen)
                                        val frac = (0.15f + (bytesDone.toFloat() / totalStagedBytes.toFloat()) * 0.85f).coerceIn(0f, 1f)
                                        _importState.value = ImportState.Importing(
                                            current = totalMusicSeen,
                                            total = totalEntries,
                                            tracksImported = tracksImported,
                                            eventsCreated = eventsCreated,
                                            progressFraction = frac,
                                        )
                                    }
                                }
                                true
                            },
                        )
                    }

                    flushChunk()
                    writeCheckpoint(checkpointFile, sourceIdx + 1, 0)

                    if (malformedInFile > 0) {
                        addCappedError(errors, "Skipped $malformedInFile malformed entries in ${source.label}")
                    }
                    if (!fileParsedAnything && malformedInFile == 0) {
                        addCappedError(errors, "No valid entries in ${source.label}")
                    } else {
                        filesProcessed++
                    }
                    Log.i(TAG, "Processed $entriesSeenInFile entries from ${source.label}")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to parse ${source.label}", e)
                    // Flush whatever valid entries were buffered before the stream failed.
                    runCatching { flushChunk() }
                    addCappedError(errors, "Failed to parse ${source.label}")
                }

                completedFilesBytes += fileLen
                if (hitGlobalCap) {
                    addCappedError(errors, "Reached maximum import entry cap ($MAX_PARSED_ENTRIES_TOTAL)")
                    break
                }
            }

            if (totalEntries == 0 && errors.isEmpty()) {
                errors.add("No entries found in files")
            }

            if (eventsCreated >= 5_000 || tracksImported >= 1_000) {
                runCatching {
                    databaseOptimization.checkpointWal()
                    databaseOptimization.analyzeDatabase()
                }
            }

            val result = ImportResult(
                tracksImported = tracksImported,
                eventsCreated = eventsCreated,
                duplicatesSkipped = duplicatesSkipped,
                podcastsSkipped = podcastsSkipped,
                lowQualitySkipped = lowQualitySkipped,
                filesProcessed = filesProcessed,
                totalEntries = totalEntries,
                errors = errors,
                nonMusicSkipped = nonMusicSkipped,
            )

            _importState.value = ImportState.Completed(result)
            Log.i(
                TAG,
                "Import complete: $tracksImported tracks, $eventsCreated events, $duplicatesSkipped duplicates, " +
                    "$podcastsSkipped podcasts, $nonMusicSkipped non-music, $lowQualitySkipped low-quality skipped",
            )

            if (tracksImported > 0) {
                try {
                    EnrichmentWorker.schedulePostImportEnrichment(context, tracksImported.toLong())
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to schedule post-import enrichment", e)
                }
            }

            result
        } finally {
            trackIndex.clear()
            artistCache.clear()
            if (eventsCreated > 0 || tracksImported > 0) {
                runCatching { statsRepository.invalidateCache() }
                    .onFailure { Log.w(TAG, "Failed to invalidate stats after Spotify import", it) }
            }
        }
    }

    internal fun shouldImportSpotifyPlay(
        entry: ParsedEntry,
        minimumPlayDurationMs: Long,
    ): Boolean {
        if (entry.msPlayed >= minimumPlayDurationMs) return true
        // Keep short tracks/interludes that played to completion without being skipped.
        return entry.reasonEnd == "trackdone" && !entry.wasSkipped && entry.msPlayed >= MIN_COMPLETED_SHORT_TRACK_MS
    }

    // -------------------------------------------------------------------------
    // Phase 1: File & ZIP discovery + staging
    // -------------------------------------------------------------------------

    private suspend fun stageSourcesFromUri(
        context: Context,
        uri: Uri,
        fileName: String,
        outDir: File,
        nextId: () -> Int,
        remainingBudget: () -> Long,
        remainingSlots: () -> Int,
        onBytesStaged: (Long) -> Unit,
        onWarning: (String) -> Unit,
    ): List<StagedSource> {
        val declaredSize = getFileSize(context, uri)
        if (declaredSize != null && declaredSize > MAX_TOTAL_STAGED_BYTES) {
            onWarning("File too large (${declaredSize / 1_048_576}MB): $fileName")
            return emptyList()
        }

        val seekableZip = tryStageFromSeekableZip(
            context = context,
            uri = uri,
            fileName = fileName,
            outDir = outDir,
            nextId = nextId,
            remainingBudget = remainingBudget,
            remainingSlots = remainingSlots,
            onBytesStaged = onBytesStaged,
            onWarning = onWarning,
        )
        if (seekableZip != null) return seekableZip

        // Fast path: a readable non-ZIP local file:// URI can be streamed in place without
        // duplicating tens or hundreds of MB into app-private staging storage.
        val localFile = localFileOrNull(uri)
        if (localFile != null && !isLocalZipFile(localFile)) {
            val size = localFile.length()
            val cap = minOf(MAX_FILE_SIZE_BYTES, remainingBudget())
            if (size > cap) {
                onWarning("File too large (${size / 1_048_576}MB): $fileName")
                return emptyList()
            }
            if (remainingSlots() <= 0) {
                onWarning("Too many history files (capped at $MAX_STAGED_FILES)")
                return emptyList()
            }
            val format = detectSpotifyFileFormat(localFile, fileName)
            if (format == SpotifyFileFormat.UNSUPPORTED) {
                onWarning("Skipped non-history file: $fileName")
                return emptyList()
            }
            onBytesStaged(size)
            return listOf(StagedSource(localFile, fileName, format))
        }

        val rawStream = context.contentResolver.openInputStream(uri)
        if (rawStream == null) {
            onWarning("Could not open: $fileName")
            return emptyList()
        }

        return rawStream.use { raw ->
            val buffered = BufferedInputStream(raw, 64 * 1024)
            buffered.mark(64)
            val magic = ByteArray(4)
            val read = readUpTo(buffered, magic)
            buffered.reset()

            if (isZipMagic(magic, read)) {
                stageFromSequentialZip(
                    inputStream = buffered,
                    fileName = fileName,
                    outDir = outDir,
                    nextId = nextId,
                    remainingBudget = remainingBudget,
                    remainingSlots = remainingSlots,
                    onBytesStaged = onBytesStaged,
                    onWarning = onWarning,
                )
            } else {
                if (remainingSlots() <= 0) {
                    onWarning("Too many history files (capped at $MAX_STAGED_FILES)")
                    return@use emptyList()
                }
                val cap = minOf(MAX_FILE_SIZE_BYTES, remainingBudget())
                if (cap <= 0L) {
                    onWarning("Total import size limit reached, skipped $fileName")
                    return@use emptyList()
                }
                val outFile = File(outDir, "src_${nextId()}.json")
                val bytes = copyStreamCapped(buffered, outFile, cap, outDir)
                if (bytes < 0L) {
                    runCatching { outFile.delete() }
                    onWarning("File too large or low disk space: $fileName")
                    return@use emptyList()
                }
                val format = detectSpotifyFileFormat(outFile, fileName)
                if (format == SpotifyFileFormat.UNSUPPORTED) {
                    runCatching { outFile.delete() }
                    onWarning("Skipped non-history file: $fileName")
                    return@use emptyList()
                }
                onBytesStaged(bytes)
                listOf(StagedSource(outFile, fileName, format))
            }
        }
    }

    private suspend fun tryStageFromSeekableZip(
        context: Context,
        uri: Uri,
        fileName: String,
        outDir: File,
        nextId: () -> Int,
        remainingBudget: () -> Long,
        remainingSlots: () -> Int,
        onBytesStaged: (Long) -> Unit,
        onWarning: (String) -> Unit,
    ): List<StagedSource>? {
        val pfd = try {
            context.contentResolver.openFileDescriptor(uri, "r")
        } catch (_: Exception) {
            null
        } ?: return null

        return pfd.use { descriptor ->
            FileInputStream(descriptor.fileDescriptor).use { fis ->
                val channel = fis.channel
                val magicBuf = ByteBuffer.allocate(4)
                val read = try {
                    channel.read(magicBuf, 0L)
                } catch (_: Exception) {
                    return@use null
                }
                if (!isZipMagic(magicBuf.array(), read)) {
                    return@use null
                }

                val reader = SeekableZipReader.open(channel) ?: return@use null
                val nonDirEntries = reader.entries.filter { !it.isDirectory }
                if (nonDirEntries.size > MAX_ZIP_ENTRIES) {
                    onWarning("$fileName contains too many ZIP entries (${nonDirEntries.size})")
                    return@use emptyList()
                }

                val staged = mutableListOf<StagedSource>()

                // Pass 1: known Spotify history filenames
                val nameMatched = nonDirEntries.filter { entry ->
                    isLikelySpotifyHistoryFileName(entry.name) && !isBlockedNonHistoryEntryName(entry.name)
                }

                for (entry in nameMatched) {
                    coroutineContext.ensureActive()
                    if (remainingSlots() <= 0) {
                        onWarning("Too many history files in archive (capped at $MAX_STAGED_FILES)")
                        break
                    }
                    val safeName = sanitizeDisplayName(entry.name.substringAfterLast('/').substringAfterLast('\\'))
                    val cap = minOf(MAX_FILE_SIZE_BYTES, remainingBudget())
                    if (cap <= 0L) {
                        onWarning("Total import size limit reached, skipped $safeName")
                        break
                    }
                    val outFile = File(outDir, "src_${nextId()}.json")
                    try {
                        val bytes = reader.openEntry(entry).use { entryIn ->
                            copyStreamCapped(entryIn, outFile, cap, outDir)
                        }
                        if (bytes < 0L) {
                            runCatching { outFile.delete() }
                            onWarning("Skipped oversized entry: $safeName")
                            continue
                        }
                        val format = detectSpotifyFileFormat(outFile, safeName)
                        if (format == SpotifyFileFormat.UNSUPPORTED) {
                            runCatching { outFile.delete() }
                            continue
                        }
                        onBytesStaged(bytes)
                        staged.add(StagedSource(outFile, "$fileName/$safeName", format))
                    } catch (e: CancellationException) {
                        runCatching { outFile.delete() }
                        throw e
                    } catch (e: Exception) {
                        runCatching { outFile.delete() }
                        Log.w(TAG, "Failed extracting $safeName from $fileName", e)
                        onWarning("Failed to extract $safeName")
                    }
                }

                // Pass 2: if no filename matched (e.g. renamed JSONs inside ZIP), sniff non-blocked JSON entries
                if (staged.isEmpty()) {
                    val candidates = nonDirEntries.filter { !isBlockedNonHistoryEntryName(it.name) }
                    for (entry in candidates) {
                        coroutineContext.ensureActive()
                        if (remainingSlots() <= 0) break
                        val safeName = sanitizeDisplayName(entry.name.substringAfterLast('/').substringAfterLast('\\'))
                        try {
                            reader.openEntry(entry).use { entryIn ->
                                val head = readHead(entryIn, SNIFF_BYTES)
                                val format = detectSpotifyFileFormatFromBytes(head, safeName)
                                if (format != SpotifyFileFormat.UNSUPPORTED) {
                                    val cap = minOf(MAX_FILE_SIZE_BYTES, remainingBudget())
                                    if (cap <= 0L) return@use
                                    val outFile = File(outDir, "src_${nextId()}.json")
                                    val combined = SequenceInputStream(ByteArrayInputStream(head), entryIn)
                                    val bytes = copyStreamCapped(combined, outFile, cap, outDir)
                                    if (bytes >= 0L) {
                                        onBytesStaged(bytes)
                                        staged.add(StagedSource(outFile, "$fileName/$safeName", format))
                                    } else {
                                        runCatching { outFile.delete() }
                                        onWarning("Skipped oversized entry: $safeName")
                                    }
                                }
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.w(TAG, "Skipping unreadable ZIP entry $safeName", e)
                        }
                    }
                }

                if (staged.isEmpty()) {
                    onWarning("No Spotify streaming history JSON files found in $fileName")
                }
                staged
            }
        }
    }

    private suspend fun stageFromSequentialZip(
        inputStream: InputStream,
        fileName: String,
        outDir: File,
        nextId: () -> Int,
        remainingBudget: () -> Long,
        remainingSlots: () -> Int,
        onBytesStaged: (Long) -> Unit,
        onWarning: (String) -> Unit,
    ): List<StagedSource> {
        val staged = mutableListOf<StagedSource>()
        var entryCount = 0

        ZipInputStream(inputStream).use { zis ->
            while (true) {
                coroutineContext.ensureActive()
                val entry = try {
                    zis.nextEntry
                } catch (e: Exception) {
                    Log.w(TAG, "Stopped reading ZIP $fileName after corrupt entry", e)
                    onWarning("Some entries in $fileName could not be read")
                    break
                } ?: break

                entryCount++
                if (entryCount > MAX_ZIP_ENTRIES) {
                    onWarning("$fileName exceeded ZIP entry limit ($MAX_ZIP_ENTRIES)")
                    break
                }
                if (entry.isDirectory || isBlockedNonHistoryEntryName(entry.name)) {
                    zis.closeEntry()
                    continue
                }
                if (remainingSlots() <= 0) {
                    onWarning("Too many history files in archive (capped at $MAX_STAGED_FILES)")
                    zis.closeEntry()
                    break
                }

                val safeName = sanitizeDisplayName(entry.name.substringAfterLast('/').substringAfterLast('\\'))
                val uncloseable = NonClosingInputStream(zis)
                val head = readHead(uncloseable, SNIFF_BYTES)
                val format = detectSpotifyFileFormatFromBytes(head, safeName)
                if (format != SpotifyFileFormat.UNSUPPORTED) {
                    val cap = minOf(MAX_FILE_SIZE_BYTES, remainingBudget())
                    if (cap > 0L) {
                        val outFile = File(outDir, "src_${nextId()}.json")
                        val combined = SequenceInputStream(ByteArrayInputStream(head), uncloseable)
                        val bytes = copyStreamCapped(combined, outFile, cap, outDir)
                        if (bytes >= 0L) {
                            onBytesStaged(bytes)
                            staged.add(StagedSource(outFile, "$fileName/$safeName", format))
                        } else {
                            runCatching { outFile.delete() }
                            onWarning("Skipped oversized entry: $safeName")
                        }
                    } else {
                        onWarning("Total import size limit reached, skipped $safeName")
                    }
                }
                zis.closeEntry()
            }
        }

        if (staged.isEmpty()) {
            onWarning("No Spotify streaming history JSON files found in $fileName")
        }
        return staged
    }

    private fun copyStreamCapped(
        input: InputStream,
        dest: File,
        maxBytes: Long,
        diskCheckDir: File,
    ): Long {
        if (diskCheckDir.usableSpace in 1L until MIN_FREE_DISK_HEADROOM_BYTES) {
            return -1L
        }
        var total = 0L
        val buf = ByteArray(32 * 1024)
        FileOutputStream(dest).use { out ->
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                total += n
                if (total > maxBytes) {
                    return -1L
                }
                out.write(buf, 0, n)
            }
        }
        return total
    }

    private fun readUpTo(input: InputStream, buf: ByteArray): Int {
        var total = 0
        while (total < buf.size) {
            val n = input.read(buf, total, buf.size - total)
            if (n <= 0) break
            total += n
        }
        return total
    }

    private fun readHead(input: InputStream, maxBytes: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream(minOf(maxBytes, 8192))
        val buf = ByteArray(8192)
        var total = 0
        while (total < maxBytes) {
            val toRead = minOf(buf.size, maxBytes - total)
            val n = input.read(buf, 0, toRead)
            if (n <= 0) break
            out.write(buf, 0, n)
            total += n
        }
        return out.toByteArray()
    }

    // -------------------------------------------------------------------------
    // Format Detection (Content-First, BOM-Safe)
    // -------------------------------------------------------------------------

    internal fun detectSpotifyFileFormat(file: File, fileNameHint: String): SpotifyFileFormat {
        val head = FileInputStream(file).use { readHead(it, SNIFF_BYTES) }
        return detectSpotifyFileFormatFromBytes(head, fileNameHint)
    }

    internal fun detectSpotifyFileFormatFromBytes(head: ByteArray, fileNameHint: String): SpotifyFileFormat {
        if (head.isEmpty()) return SpotifyFileFormat.UNSUPPORTED
        val source = ByteArrayInputStream(head).source().buffer()
        stripUtf8Bom(source)
        val firstChar = skipWhitespace(source.peek())

        return when (firstChar) {
            '['.code.toLong() -> detectArrayFormat(source.peek(), fileNameHint)
            '{'.code.toLong() -> detectNdjsonFormat(source.peek())
            else -> SpotifyFileFormat.UNSUPPORTED
        }
    }

    private fun detectArrayFormat(peekSource: BufferedSource, fileNameHint: String): SpotifyFileFormat {
        return try {
            val reader = JsonReader.of(peekSource).apply { isLenient = true }
            reader.beginArray()
            if (!reader.hasNext()) {
                // Empty JSON array `[]` — use filename hint so valid empty export files aren't called unsupported
                return when {
                    fileNameHint.contains("streaming_history", ignoreCase = true) ||
                        fileNameHint.contains("endsong", ignoreCase = true) -> SpotifyFileFormat.EXTENDED_ARRAY
                    fileNameHint.contains("streaminghistory_podcast", ignoreCase = true) -> SpotifyFileFormat.BASIC_PODCAST_ARRAY
                    fileNameHint.contains("streaminghistory", ignoreCase = true) -> SpotifyFileFormat.BASIC_MUSIC_ARRAY
                    else -> SpotifyFileFormat.UNSUPPORTED
                }
            }
            if (reader.peek() != JsonReader.Token.BEGIN_OBJECT) return SpotifyFileFormat.UNSUPPORTED
            reader.beginObject()
            var hasTs = false
            var hasMsPlayedUnderscore = false
            var hasMasterMeta = false
            var hasEndTime = false
            var hasTrackOrArtist = false
            var hasMsPlayedCamel = false
            var hasPodcastBasic = false

            try {
                while (reader.hasNext()) {
                    when (reader.selectName(ARRAY_SNIFF_KEY_OPTIONS)) {
                        0 -> hasTs = true
                        1 -> hasMsPlayedUnderscore = true
                        2, 3, 4, 5, 6, 7 -> hasMasterMeta = true
                        8 -> hasEndTime = true
                        9, 10 -> hasTrackOrArtist = true
                        11 -> hasMsPlayedCamel = true
                        12, 13 -> hasPodcastBasic = true
                        else -> reader.skipName()
                    }
                    if (hasTs || hasMsPlayedUnderscore || hasMasterMeta) {
                        return SpotifyFileFormat.EXTENDED_ARRAY
                    }
                    reader.skipValue()
                }
            } catch (_: Exception) {
                // Head snippet may have truncated mid-object; classify using any keys already seen.
            }

            when {
                hasTs || hasMsPlayedUnderscore || hasMasterMeta -> SpotifyFileFormat.EXTENDED_ARRAY
                hasEndTime && hasPodcastBasic && !hasTrackOrArtist -> SpotifyFileFormat.BASIC_PODCAST_ARRAY
                hasEndTime && (hasTrackOrArtist || hasMsPlayedCamel) -> SpotifyFileFormat.BASIC_MUSIC_ARRAY
                else -> SpotifyFileFormat.UNSUPPORTED
            }
        } catch (_: Exception) {
            SpotifyFileFormat.UNSUPPORTED
        }
    }

    private fun detectNdjsonFormat(peekSource: BufferedSource): SpotifyFileFormat {
        // Legacy endsong NDJSON puts one complete JSON object per line. Pretty-printed
        // non-history objects (YourLibrary.json, Playlist1.json, Userdata.json) start
        // with a bare "{" line and will fail single-line object parsing here.
        val firstLine = try {
            var line: String? = null
            while (!peekSource.exhausted()) {
                val candidate = peekSource.readUtf8Line() ?: break
                if (candidate.isNotBlank()) {
                    line = candidate.trim()
                    break
                }
            }
            line
        } catch (_: Exception) {
            null
        } ?: return SpotifyFileFormat.UNSUPPORTED

        if (!firstLine.startsWith("{") || !firstLine.endsWith("}")) {
            return SpotifyFileFormat.UNSUPPORTED
        }

        return try {
            val reader = JsonReader.of(Buffer().writeUtf8(firstLine)).apply { isLenient = true }
            reader.beginObject()
            var isExtended = false
            while (reader.hasNext()) {
                if (reader.selectName(NDJSON_SNIFF_KEY_OPTIONS) >= 0) {
                    isExtended = true
                    break
                } else {
                    reader.skipName()
                }
                reader.skipValue()
            }
            if (isExtended) SpotifyFileFormat.EXTENDED_NDJSON else SpotifyFileFormat.UNSUPPORTED
        } catch (_: Exception) {
            SpotifyFileFormat.UNSUPPORTED
        }
    }

    // -------------------------------------------------------------------------
    // Phase 2: Streaming Parser (O(1) Memory, Resilient Token Recovery)
    // -------------------------------------------------------------------------

    private suspend fun streamSpotifySource(
        inputStream: InputStream,
        format: SpotifyFileFormat,
        maxValidTimestampMs: Long,
        onOutcome: suspend (ReadOutcome) -> Boolean,
    ) {
        val source = inputStream.source().buffer()
        stripUtf8Bom(source)

        when (format) {
            SpotifyFileFormat.EXTENDED_ARRAY -> streamJsonArray(
                source = source,
                readElement = { reader -> readExtendedObject(reader, maxValidTimestampMs) },
                onOutcome = onOutcome,
            )
            SpotifyFileFormat.EXTENDED_NDJSON -> streamExtendedNdjson(
                source = source,
                maxValidTimestampMs = maxValidTimestampMs,
                onOutcome = onOutcome,
            )
            SpotifyFileFormat.BASIC_MUSIC_ARRAY -> streamJsonArray(
                source = source,
                readElement = { reader -> readBasicStreamingHistoryObject(reader, maxValidTimestampMs) },
                onOutcome = onOutcome,
            )
            SpotifyFileFormat.BASIC_PODCAST_ARRAY -> streamJsonArray(
                source = source,
                readElement = { reader -> readBasicPodcastObject(reader) },
                onOutcome = onOutcome,
            )
            SpotifyFileFormat.UNSUPPORTED -> Unit
        }
    }

    private suspend fun streamJsonArray(
        source: BufferedSource,
        readElement: (JsonReader) -> ReadOutcome,
        onOutcome: suspend (ReadOutcome) -> Boolean,
    ) {
        val reader = JsonReader.of(source).apply { isLenient = true }
        reader.beginArray()
        while (reader.hasNext()) {
            val outcome = if (reader.peek() != JsonReader.Token.BEGIN_OBJECT) {
                try {
                    reader.skipValue()
                } catch (e: JsonEncodingException) {
                    throw e
                } catch (e: EOFException) {
                    throw e
                } catch (_: Exception) {
                    break
                }
                ReadOutcome.Malformed
            } else {
                readElement(reader)
            }
            if (!onOutcome(outcome)) return
        }
        runCatching { reader.endArray() }
    }

    private suspend fun streamExtendedNdjson(
        source: BufferedSource,
        maxValidTimestampMs: Long,
        onOutcome: suspend (ReadOutcome) -> Boolean,
    ) {
        val lineBuffer = Buffer()
        while (!source.exhausted()) {
            val line = source.readUtf8Line() ?: break
            if (line.isBlank()) continue
            val outcome = try {
                lineBuffer.clear()
                lineBuffer.writeUtf8(line)
                val reader = JsonReader.of(lineBuffer).apply { isLenient = true }
                if (reader.peek() != JsonReader.Token.BEGIN_OBJECT) {
                    ReadOutcome.Malformed
                } else {
                    readExtendedObject(reader, maxValidTimestampMs)
                }
            } catch (_: Exception) {
                ReadOutcome.Malformed
            }
            if (!onOutcome(outcome)) return
        }
    }

    private fun readBasicPodcastObject(reader: JsonReader): ReadOutcome {
        return try {
            reader.skipValue()
            ReadOutcome.Podcast
        } catch (e: JsonEncodingException) {
            throw e
        } catch (e: EOFException) {
            throw e
        } catch (_: Exception) {
            ReadOutcome.Malformed
        }
    }

    private fun readBasicStreamingHistoryObject(
        reader: JsonReader,
        maxValidTimestampMs: Long,
    ): ReadOutcome {
        var endTime: String? = null
        var artistName: String? = null
        var trackName: String? = null
        var albumName: String? = null
        var trackUri: String? = null
        var podcastName: String? = null
        var episodeName: String? = null
        var msPlayed: Long? = null

        var inObject = false
        try {
            reader.beginObject()
            inObject = true
            while (reader.hasNext()) {
                when (reader.selectName(BASIC_KEY_OPTIONS)) {
                    0 -> endTime = reader.readFlexibleStringOrNull()
                    1 -> artistName = reader.readFlexibleStringOrNull()
                    2 -> trackName = reader.readFlexibleStringOrNull()
                    3 -> albumName = reader.readFlexibleStringOrNull()
                    4 -> trackUri = reader.readFlexibleStringOrNull()
                    5 -> podcastName = reader.readFlexibleStringOrNull()
                    6 -> episodeName = reader.readFlexibleStringOrNull()
                    7 -> msPlayed = reader.readFlexibleLongOrNull()
                    else -> {
                        reader.skipName()
                        reader.skipValue()
                    }
                }
            }
            reader.endObject()
            inObject = false
        } catch (e: JsonEncodingException) {
            throw e
        } catch (e: EOFException) {
            throw e
        } catch (_: Exception) {
            if (inObject) drainToEndObject(reader)
            return ReadOutcome.Malformed
        }

        if (!podcastName.isNullOrBlank() || !episodeName.isNullOrBlank()) {
            return ReadOutcome.Podcast
        }

        val cleanTrack = sanitizeTrimmed(trackName)
        val cleanArtist = sanitizeTrimmed(artistName)
        if (cleanTrack == null || cleanArtist == null) {
            return if (trackName == null && artistName == null && msPlayed != null) {
                ReadOutcome.NonMusic
            } else {
                ReadOutcome.Malformed
            }
        }

        val parsedTs = parseSpotifyTimestamp(endTime)
        if (!isValidSpotifyTimestamp(parsedTs, maxValidTimestampMs)) {
            return ReadOutcome.Malformed
        }

        return ReadOutcome.Music(
            ParsedEntry(
                trackName = cleanTrack,
                artistName = cleanArtist,
                albumName = sanitizeTrimmed(albumName),
                spotifyTrackId = extractSpotifyTrackId(trackUri),
                endTimeMillis = parsedTs,
                msPlayed = sanitizeMsPlayed(msPlayed),
                wasSkipped = false,
                isPodcast = false,
                reasonEnd = null,
                source = IMPORT_SOURCE_BASIC,
            ),
        )
    }

    private fun readExtendedObject(
        reader: JsonReader,
        maxValidTimestampMs: Long,
    ): ReadOutcome {
        var timestamp: String? = null
        var msPlayed: Long? = null
        var trackName: String? = null
        var artistName: String? = null
        var albumName: String? = null
        var trackUri: String? = null
        var episodeName: String? = null
        var episodeShowName: String? = null
        var episodeUri: String? = null
        var audiobookTitle: String? = null
        var audiobookUri: String? = null
        var audiobookChapterUri: String? = null
        var audiobookChapterTitle: String? = null
        var reasonEnd: String? = null
        var skipped: Boolean? = null

        var inObject = false
        try {
            reader.beginObject()
            inObject = true
            while (reader.hasNext()) {
                when (reader.selectName(EXTENDED_KEY_OPTIONS)) {
                    0 -> timestamp = reader.readFlexibleStringOrNull()
                    1 -> msPlayed = reader.readFlexibleLongOrNull()
                    2 -> trackName = reader.readFlexibleStringOrNull()
                    3 -> artistName = reader.readFlexibleStringOrNull()
                    4 -> albumName = reader.readFlexibleStringOrNull()
                    5 -> trackUri = reader.readFlexibleStringOrNull()
                    6 -> episodeName = reader.readFlexibleStringOrNull()
                    7 -> episodeShowName = reader.readFlexibleStringOrNull()
                    8 -> episodeUri = reader.readFlexibleStringOrNull()
                    9 -> audiobookTitle = reader.readFlexibleStringOrNull()
                    10 -> audiobookUri = reader.readFlexibleStringOrNull()
                    11 -> audiobookChapterUri = reader.readFlexibleStringOrNull()
                    12 -> audiobookChapterTitle = reader.readFlexibleStringOrNull()
                    13 -> reasonEnd = reader.readFlexibleStringOrNull()
                    14 -> skipped = reader.readFlexibleBooleanOrNull()
                    else -> {
                        reader.skipName()
                        reader.skipValue()
                    }
                }
            }
            reader.endObject()
            inObject = false
        } catch (e: JsonEncodingException) {
            throw e
        } catch (e: EOFException) {
            throw e
        } catch (_: Exception) {
            if (inObject) drainToEndObject(reader)
            return ReadOutcome.Malformed
        }

        if (!episodeUri.isNullOrBlank() || !episodeName.isNullOrBlank() || !episodeShowName.isNullOrBlank()) {
            return ReadOutcome.Podcast
        }

        if (!audiobookUri.isNullOrBlank() ||
            !audiobookChapterUri.isNullOrBlank() ||
            !audiobookTitle.isNullOrBlank() ||
            !audiobookChapterTitle.isNullOrBlank()
        ) {
            return ReadOutcome.NonMusic
        }

        val cleanTrack = sanitizeTrimmed(trackName)
        val cleanArtist = sanitizeTrimmed(artistName)
        if (cleanTrack == null || cleanArtist == null) {
            // Spotify routinely writes valid rows with all-null track metadata for local files,
            // removed catalog tracks, or video streams. Treat these as non-music rather than errors.
            val parsedTs = parseSpotifyTimestamp(timestamp)
            return if (parsedTs != 0L || msPlayed != null) {
                ReadOutcome.NonMusic
            } else {
                ReadOutcome.Malformed
            }
        }

        val parsedTs = parseSpotifyTimestamp(timestamp)
        if (!isValidSpotifyTimestamp(parsedTs, maxValidTimestampMs)) {
            return ReadOutcome.Malformed
        }

        val normalizedReasonEnd = canonicalReasonEnd(reasonEnd)
        val wasSkipped = skipped == true || (normalizedReasonEnd != null && normalizedReasonEnd in SKIP_REASONS)

        return ReadOutcome.Music(
            ParsedEntry(
                trackName = cleanTrack,
                artistName = cleanArtist,
                albumName = sanitizeTrimmed(albumName),
                spotifyTrackId = extractSpotifyTrackId(trackUri),
                endTimeMillis = parsedTs,
                msPlayed = sanitizeMsPlayed(msPlayed),
                wasSkipped = wasSkipped,
                isPodcast = false,
                reasonEnd = normalizedReasonEnd,
                source = IMPORT_SOURCE,
            ),
        )
    }

    private fun drainToEndObject(reader: JsonReader) {
        try {
            while (reader.hasNext()) {
                when (reader.peek()) {
                    JsonReader.Token.NAME -> {
                        reader.nextName()
                        reader.skipValue()
                    }
                    JsonReader.Token.END_OBJECT -> break
                    else -> reader.skipValue()
                }
            }
            if (reader.peek() == JsonReader.Token.END_OBJECT) {
                reader.endObject()
            }
        } catch (_: Exception) {
            // Stream is unrecoverable; outer loop will terminate.
        }
    }

    private fun isValidSpotifyTimestamp(epochMillis: Long, maxValidTimestampMs: Long): Boolean =
        epochMillis >= SPOTIFY_MIN_EPOCH_MS && epochMillis <= maxValidTimestampMs

    private fun stripUtf8Bom(source: BufferedSource) {
        if (source.rangeEquals(0, UTF8_BOM)) {
            source.skip(UTF8_BOM.size.toLong())
        }
    }

    private fun skipWhitespace(source: BufferedSource): Long {
        while (!source.exhausted()) {
            val b = source.readByte().toInt() and 0xFF
            if (!b.toChar().isWhitespace()) {
                return b.toLong()
            }
        }
        return -1L
    }

    // -------------------------------------------------------------------------
    // Phase 3: Compact Preloaded Track Index & Fast Chunk Resolution
    // -------------------------------------------------------------------------

    /**
     * Compact track entry stored in [SpotifyTrackIndex]. Uses unboxed primitives for flags
     * and duration (-1L when unknown) and omits the full album string to cut per-track heap
     * footprint on 50k–100k track libraries.
     */
    private class CachedTrack(
        val id: Long,
        val title: String,
        val artist: String,
        val spotifyId: String?,
        val hasAlbum: Boolean,
        val hasPrimaryArtist: Boolean,
        val durationMs: Long,
    ) {
        val durationOrNull: Long? get() = if (durationMs > 0L) durationMs else null
    }

    private class SpotifyTrackIndex(
        var isComplete: Boolean = true,
        private val trackByIdEnabled: Boolean = false,
    ) {
        private var indexedCount: Int = 0
        val byId = if (trackByIdEnabled) HashMap<Long, CachedTrack>(1024) else null
        val bySpotifyId = HashMap<String, CachedTrack>(2048)
        val byTitle = HashMap<String, Any>(2048)
        val aliases = HashMap<String, Long>(64)

        fun aliasKey(title: String, artist: String): String =
            "${title.trim().lowercase(Locale.ROOT)}|${artist.trim().lowercase(Locale.ROOT)}"

        fun titleKey(title: String): String = title.trim().lowercase(Locale.ROOT)

        fun put(track: CachedTrack) {
            val existingById = byId?.get(track.id)
            if (existingById == null && indexedCount >= MAX_INDEXED_TRACKS) {
                isComplete = false
                return
            }
            if (byId != null) {
                val previous = byId.put(track.id, track)
                if (previous != null) {
                    removeFromSecondaryMaps(previous)
                } else {
                    indexedCount++
                }
            } else {
                indexedCount++
            }
            track.spotifyId?.takeIf { it.isNotBlank() }?.let { bySpotifyId[it] = track }
            addToTitleBucket(track)
        }

        fun update(previous: CachedTrack, updated: CachedTrack) {
            byId?.put(updated.id, updated)
            if (previous.spotifyId != updated.spotifyId || !previous.title.equals(updated.title, ignoreCase = true)) {
                removeFromSecondaryMaps(previous)
            }
            updated.spotifyId?.takeIf { it.isNotBlank() }?.let { bySpotifyId[it] = updated }
            addToTitleBucket(updated)
        }

        @Suppress("UNCHECKED_CAST")
        private fun addToTitleBucket(track: CachedTrack) {
            val tk = titleKey(track.title)
            when (val existing = byTitle[tk]) {
                null -> byTitle[tk] = track
                is CachedTrack -> {
                    if (existing.id == track.id) {
                        byTitle[tk] = track
                    } else {
                        byTitle[tk] = arrayListOf(existing, track)
                    }
                }
                is MutableList<*> -> {
                    val list = existing as MutableList<CachedTrack>
                    val idx = list.indexOfFirst { it.id == track.id }
                    if (idx >= 0) list[idx] = track else list.add(track)
                }
            }
        }

        @Suppress("UNCHECKED_CAST")
        private fun removeFromSecondaryMaps(track: CachedTrack) {
            track.spotifyId?.takeIf { it.isNotBlank() }?.let { spId ->
                if (bySpotifyId[spId]?.id == track.id) bySpotifyId.remove(spId)
            }
            val tk = titleKey(track.title)
            when (val bucket = byTitle[tk]) {
                is CachedTrack -> {
                    if (bucket.id == track.id) byTitle.remove(tk)
                }
                is MutableList<*> -> {
                    val list = bucket as MutableList<CachedTrack>
                    list.removeAll { it.id == track.id }
                    if (list.isEmpty()) {
                        byTitle.remove(tk)
                    } else if (list.size == 1) {
                        byTitle[tk] = list[0]
                    }
                }
            }
        }

        @Suppress("UNCHECKED_CAST")
        fun find(entry: ParsedEntry): CachedTrack? {
            entry.spotifyTrackId?.let { spId ->
                bySpotifyId[spId]?.let { return it }
            }

            val tk = titleKey(entry.trackName)
            val bucket = byTitle[tk]
            val incomingArtist = entry.artistName

            // 1. Exact case-insensitive (title, artist) match
            if (bucket is CachedTrack) {
                if (bucket.artist.equals(incomingArtist, ignoreCase = true)) {
                    return bucket
                }
            } else if (bucket is MutableList<*>) {
                val list = bucket as List<CachedTrack>
                for (i in list.indices) {
                    if (list[i].artist.equals(incomingArtist, ignoreCase = true)) {
                        return list[i]
                    }
                }
            }

            // 2. Alias match (renamed/merged tracks)
            if (aliases.isNotEmpty() && byId != null) {
                aliases[aliasKey(entry.trackName, incomingArtist)]?.let { targetId ->
                    byId[targetId]?.let { return it }
                }
            }

            // 3. Fuzzy artist match within the same title bucket (mirrors TrackDao.findByTitleAndArtistFuzzy)
            if (incomingArtist.isNotEmpty()) {
                if (bucket is CachedTrack) {
                    val cand = bucket.artist
                    if (cand.isNotEmpty() &&
                        (cand.contains(incomingArtist, ignoreCase = true) || incomingArtist.contains(cand, ignoreCase = true))
                    ) {
                        return bucket
                    }
                } else if (bucket is MutableList<*>) {
                    val list = bucket as List<CachedTrack>
                    for (i in list.indices) {
                        val cand = list[i].artist
                        if (cand.isNotEmpty() &&
                            (cand.contains(incomingArtist, ignoreCase = true) || incomingArtist.contains(cand, ignoreCase = true))
                        ) {
                            return list[i]
                        }
                    }
                }
            }
            return null
        }

        fun clear() {
            indexedCount = 0
            byId?.clear()
            bySpotifyId.clear()
            byTitle.clear()
            aliases.clear()
        }
    }

    private suspend fun buildImportTrackIndex(): SpotifyTrackIndex {
        val rawAliases = try {
            trackAliasDao.getAllSync()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
        // Only allocate byId HashMap when aliases actually exist (saves ~6-8 MB on 100k tracks).
        val index = SpotifyTrackIndex(isComplete = true, trackByIdEnabled = rawAliases.isNotEmpty())
        try {
            var afterId = 0L
            var loaded = 0
            while (loaded < MAX_INDEXED_TRACKS) {
                val page = trackDao.getImportTrackRowsAfter(afterId, TRACK_INDEX_PAGE_SIZE)
                if (page.isEmpty()) break
                for (t in page) {
                    index.put(
                        CachedTrack(
                            id = t.id,
                            title = t.title,
                            artist = t.artist.trim(),
                            spotifyId = t.spotifyId,
                            hasAlbum = !t.album.isNullOrBlank(),
                            hasPrimaryArtist = t.primaryArtistId != null,
                            durationMs = t.duration ?: -1L,
                        ),
                    )
                    loaded++
                    if (loaded >= MAX_INDEXED_TRACKS) {
                        index.isComplete = false
                        break
                    }
                }
                afterId = page.last().id
                if (page.size < TRACK_INDEX_PAGE_SIZE) break
            }

            val idMap = index.byId
            if (idMap != null) {
                for (a in rawAliases) {
                    if (idMap.containsKey(a.targetTrackId)) {
                        index.aliases[index.aliasKey(a.originalTitle, a.originalArtist)] = a.targetTrackId
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to preload track index; falling back to incremental lookups", e)
            index.isComplete = false
        }
        return index
    }

    private data class ResolvedTrackOutcome(
        val trackId: Long,
        val trackDurationMs: Long?,
        val isNewTrack: Boolean,
    )

    private suspend fun resolveAndPrepareEntry(
        entry: ParsedEntry,
        trackIndex: SpotifyTrackIndex,
        artistCache: ArtistLinkingService.BulkArtistCache,
        chunkNewMetadata: MutableList<EnrichedMetadata>,
        chunkBackfillMetadata: MutableList<EnrichedMetadata>,
        nowMs: Long,
    ): ResolvedTrackOutcome {
        val hit = trackIndex.find(entry)
        if (hit != null) {
            var resolved = hit
            val needsSpotifyBackfill = hit.spotifyId.isNullOrBlank() && !entry.spotifyTrackId.isNullOrBlank()
            val needsAlbumBackfill = !hit.hasAlbum && !entry.albumName.isNullOrBlank()

            if (needsSpotifyBackfill || needsAlbumBackfill) {
                val resolution = trackResolver.resolve(
                    TrackResolver.Query(
                        title = entry.trackName,
                        artist = entry.artistName,
                        album = entry.albumName,
                        spotifyId = entry.spotifyTrackId,
                    ),
                )
                val t = resolution.track
                val updated = CachedTrack(
                    id = t.id,
                    title = t.title,
                    artist = t.artist.trim(),
                    spotifyId = t.spotifyId,
                    hasAlbum = !t.album.isNullOrBlank(),
                    hasPrimaryArtist = t.primaryArtistId != null,
                    durationMs = t.duration ?: -1L,
                )
                trackIndex.update(resolved, updated)
                resolved = updated
                if (needsSpotifyBackfill) {
                    chunkBackfillMetadata.add(buildEnrichedMetadata(resolved.id, entry, nowMs))
                }
            }

            if (!resolved.hasPrimaryArtist) {
                val fullTrack = trackDao.getTrackById(resolved.id)
                val linkedArtist = if (fullTrack != null) {
                    try {
                        artistLinkingService.linkArtistsForTrack(fullTrack).artist.trim()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to backfill artists for track ${resolved.id}", e)
                        resolved.artist
                    }
                } else {
                    resolved.artist
                }
                // Mark attempted (hasPrimaryArtist = true) so an un-linkable track never repeats DB lookups.
                val updated = CachedTrack(
                    id = resolved.id,
                    title = resolved.title,
                    artist = linkedArtist,
                    spotifyId = resolved.spotifyId,
                    hasAlbum = resolved.hasAlbum,
                    hasPrimaryArtist = true,
                    durationMs = resolved.durationMs,
                )
                trackIndex.update(resolved, updated)
                resolved = updated
            }

            return ResolvedTrackOutcome(
                trackId = resolved.id,
                trackDurationMs = resolved.durationOrNull,
                isNewTrack = false,
            )
        }

        if (trackIndex.isComplete) {
            val candidate = Track(
                title = entry.trackName,
                artist = entry.artistName,
                album = entry.albumName,
                duration = null,
                albumArtUrl = null,
                spotifyId = entry.spotifyTrackId,
                youtubeId = null,
                musicbrainzId = null,
                primaryArtistId = null,
                contentType = "MUSIC",
            )
            val insertedId = trackDao.insert(candidate)
            if (insertedId > 0L) {
                val insertedTrack = candidate.copy(id = insertedId)
                val linked = try {
                    artistLinkingService.linkArtistsForNewTrackBulk(insertedTrack, artistCache)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to link artists for track $insertedId", e)
                    insertedTrack
                }
                trackIndex.put(
                    CachedTrack(
                        id = linked.id,
                        title = linked.title,
                        artist = linked.artist.trim(),
                        spotifyId = linked.spotifyId,
                        hasAlbum = !linked.album.isNullOrBlank(),
                        hasPrimaryArtist = true,
                        durationMs = linked.duration ?: -1L,
                    ),
                )
                chunkNewMetadata.add(buildEnrichedMetadata(linked.id, entry, nowMs))
                return ResolvedTrackOutcome(
                    trackId = linked.id,
                    trackDurationMs = linked.duration,
                    isNewTrack = true,
                )
            }
        }

        // Fallback when index hit capacity or concurrent live-tracking race hit UNIQUE(spotify_id).
        val resolution = trackResolver.resolve(
            TrackResolver.Query(
                title = entry.trackName,
                artist = entry.artistName,
                album = entry.albumName,
                spotifyId = entry.spotifyTrackId,
            ),
        )
        var t = resolution.track
        if (resolution.isNewTrack) {
            t = try {
                artistLinkingService.linkArtistsForNewTrackBulk(t, artistCache)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Failed to link artists for track ${t.id}", e)
                t
            }
            chunkNewMetadata.add(buildEnrichedMetadata(t.id, entry, nowMs))
        }
        trackIndex.put(
            CachedTrack(
                id = t.id,
                title = t.title,
                artist = t.artist.trim(),
                spotifyId = t.spotifyId,
                hasAlbum = !t.album.isNullOrBlank(),
                hasPrimaryArtist = t.primaryArtistId != null,
                durationMs = t.duration ?: -1L,
            ),
        )
        return ResolvedTrackOutcome(
            trackId = t.id,
            trackDurationMs = t.duration,
            isNewTrack = resolution.isNewTrack,
        )
    }

    private fun createListeningEvent(
        trackId: Long,
        trackDurationMs: Long?,
        entry: ParsedEntry,
        deviceZone: ZoneId,
        fixedTzOffsetMinutes: Int?,
    ): ListeningEvent {
        val playDuration = if (entry.msPlayed > 0L) entry.msPlayed else 210_000L
        val startOffset = playDuration.coerceAtMost(MAX_START_OFFSET_MS)
        val startTimestamp = (entry.endTimeMillis - startOffset).coerceAtLeast(SPOTIFY_MIN_EPOCH_MS)

        val completionPercentage = when {
            entry.wasSkipped -> {
                if (trackDurationMs != null && trackDurationMs > 0L) {
                    ((playDuration * 100L) / trackDurationMs).toInt().coerceIn(1, 99)
                } else {
                    40
                }
            }
            entry.reasonEnd == "trackdone" -> 100
            trackDurationMs != null && trackDurationMs > 0L -> {
                ((playDuration * 100L) / trackDurationMs).toInt().coerceIn(1, 100)
            }
            else -> DEFAULT_COMPLETION_PERCENTAGE
        }

        val tzOffset = fixedTzOffsetMinutes ?: DeviceTimeZone.offsetMinutesAt(startTimestamp, deviceZone)

        return ListeningEvent(
            track_id = trackId,
            timestamp = startTimestamp,
            playDuration = playDuration,
            completionPercentage = completionPercentage,
            source = entry.source,
            wasSkipped = entry.wasSkipped,
            isReplay = false,
            estimatedDurationMs = trackDurationMs ?: playDuration,
            pauseCount = 0,
            sessionId = null,
            endTimestamp = entry.endTimeMillis,
            tzOffsetMinutes = tzOffset,
        )
    }

    private fun buildEnrichedMetadata(trackId: Long, entry: ParsedEntry, nowMs: Long): EnrichedMetadata =
        EnrichedMetadata(
            trackId = trackId,
            spotifyId = entry.spotifyTrackId,
            artistName = entry.artistName,
            albumTitle = entry.albumName,
            enrichmentStatus = EnrichmentStatus.PENDING,
            cacheTimestamp = nowMs,
            lastEnrichmentAttempt = null,
        )

    // -------------------------------------------------------------------------
    // Checkpointing & Staged Manifest Persistence
    // -------------------------------------------------------------------------

    private fun saveStagedSourcesManifest(file: File, sources: List<StagedSource>) {
        runCatching {
            file.writeText(
                sources.joinToString("\n") { "${it.file.absolutePath}\t${it.label}\t${it.format.name}" },
                Charsets.UTF_8,
            )
        }
    }

    private fun loadStagedSourcesManifest(file: File): List<StagedSource> {
        if (!file.isFile) return emptyList()
        return runCatching {
            file.readLines(Charsets.UTF_8).mapNotNull { line ->
                val parts = line.split('\t')
                if (parts.size < 3) return@mapNotNull null
                val f = File(parts[0])
                val format = runCatching { SpotifyFileFormat.valueOf(parts[2]) }.getOrNull() ?: return@mapNotNull null
                if (f.isFile && f.canRead()) StagedSource(f, parts[1], format) else null
            }
        }.getOrDefault(emptyList())
    }

    private fun readCheckpoint(file: File): ImportCheckpoint? {
        if (!file.isFile) return null
        return runCatching {
            val parts = file.readText(Charsets.UTF_8).trim().split('\t')
            if (parts.size < 2) null else ImportCheckpoint(parts[0].toInt(), parts[1].toInt())
        }.getOrNull()
    }

    private fun writeCheckpoint(file: File, fileIndex: Int, entriesProcessedInFile: Int) {
        runCatching {
            file.writeText("$fileIndex\t$entriesProcessedInFile", Charsets.UTF_8)
        }
    }

    // -------------------------------------------------------------------------
    // Utilities
    // -------------------------------------------------------------------------

    private fun addCappedError(errors: MutableList<String>, message: String) {
        // ponytail: a hostile file can produce one error per entry — cap the list so it
        // can't OOM the process or blow the WorkManager input-data limit downstream.
        if (errors.size < MAX_ERRORS) {
            errors.add(message)
        } else if (errors.size == MAX_ERRORS) {
            errors.add("…and more (capped at $MAX_ERRORS)")
        }
    }

    private fun sanitizeMsPlayed(msPlayed: Long?): Long {
        if (msPlayed == null || msPlayed < 0L) return 0L
        return msPlayed.coerceAtMost(MAX_MS_PLAYED)
    }

    private fun sanitizeTrimmed(value: String?): String? {
        if (value.isNullOrEmpty()) return null
        val trimmed = if (value[0] <= ' ' || value[value.length - 1] <= ' ') value.trim() else value
        if (trimmed.isEmpty()) return null
        return if (trimmed.length <= MAX_STRING_LENGTH) trimmed else trimmed.substring(0, MAX_STRING_LENGTH)
    }

    private fun localFileOrNull(uri: Uri): File? {
        if (uri.scheme != "file") return null
        val path = uri.path ?: return null
        return File(path).takeIf { it.isFile && it.canRead() }
    }

    private fun isLocalZipFile(file: File): Boolean =
        try {
            FileInputStream(file).use { fis ->
                val magic = ByteArray(4)
                val read = readUpTo(fis, magic)
                isZipMagic(magic, read)
            }
        } catch (_: Exception) {
            false
        }

    private fun getFileSize(context: Context, uri: Uri): Long? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) cursor.getLong(sizeIndex) else null
                } else {
                    null
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to get file size", e)
            null
        }
    }

    private fun getFileName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIndex >= 0 && !cursor.isNull(nameIndex)) cursor.getString(nameIndex) else null
                } else {
                    null
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to get file name", e)
            null
        }
    }

    fun resetState() {
        _importState.value = ImportState.Idle
    }

    private class CountingInputStream(stream: InputStream) : FilterInputStream(stream) {
        var bytesRead: Long = 0L
            private set

        override fun read(): Int {
            val b = super.read()
            if (b >= 0) bytesRead++
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = super.read(b, off, len)
            if (n > 0) bytesRead += n
            return n
        }
    }

    private class NonClosingInputStream(stream: InputStream) : FilterInputStream(stream) {
        override fun close() {
            // Shared ZipInputStream stays open across entries.
        }
    }
}

private fun JsonReader.readFlexibleStringOrNull(): String? =
    when (peek()) {
        JsonReader.Token.NULL -> {
            nextNull<Unit>()
            null
        }
        JsonReader.Token.STRING -> nextString()
        JsonReader.Token.NUMBER -> nextString()
        JsonReader.Token.BOOLEAN -> nextBoolean().toString()
        else -> {
            skipValue()
            null
        }
    }

private fun JsonReader.readFlexibleLongOrNull(): Long? =
    when (peek()) {
        JsonReader.Token.NULL -> {
            nextNull<Unit>()
            null
        }
        JsonReader.Token.NUMBER -> {
            try {
                nextLong()
            } catch (_: JsonDataException) {
                try {
                    nextDouble().toLong()
                } catch (_: Exception) {
                    skipValue()
                    null
                }
            }
        }
        JsonReader.Token.STRING -> nextString().trim().toLongOrNull()
        else -> {
            skipValue()
            null
        }
    }

private fun JsonReader.readFlexibleBooleanOrNull(): Boolean? =
    when (peek()) {
        JsonReader.Token.NULL -> {
            nextNull<Unit>()
            null
        }
        JsonReader.Token.BOOLEAN -> nextBoolean()
        JsonReader.Token.STRING -> when (nextString().trim().lowercase(Locale.ROOT)) {
            "true", "1" -> true
            "false", "0" -> false
            else -> null
        }
        JsonReader.Token.NUMBER -> try {
            nextLong() != 0L
        } catch (_: Exception) {
            skipValue()
            null
        }
        else -> {
            skipValue()
            null
        }
    }
