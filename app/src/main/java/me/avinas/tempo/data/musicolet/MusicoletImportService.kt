package me.avinas.tempo.data.musicolet

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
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
import me.avinas.tempo.data.repository.ArtistLinkingService
import me.avinas.tempo.data.repository.StatsRepository
import me.avinas.tempo.data.repository.TrackResolver
import me.avinas.tempo.worker.EnrichmentWorker
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

/**
 * Imports listening history from a Musicolet backup.
 *
 * Musicolet is an offline player, so it has no server to fetch history from. What it
 * has is a backup ZIP (Settings → Backup and restore → Backup now) holding two kinds
 * of Blowfish-encrypted SQLite database: `DB_SONGS_LOG` with one row per song and its
 * lifetime play count and last-played time, and one `PCs_M_<year>.<month>` database per
 * month of play counts ([MusicoletArchiveReader]).
 *
 * Musicolet never records a timestamp per play, so the timeline is reconstructed from
 * period counts ([MusicoletReconstruction]) and every event this service writes is
 * marked as such by its source, which ranks it below every measured source in
 * [me.avinas.tempo.data.local.SourceAuthority]. Re-importing the same backup is a
 * no-op: the reconstruction anchors in-progress periods to the backup's own snapshot
 * time, per-bucket reconciliation avoids doubling updated months, and
 * [ListeningEventDao.insertAllBatchedWithDedup] drops identical fingerprints.
 */
@Singleton
class MusicoletImportService
    @Inject
    constructor(
        private val trackResolver: TrackResolver,
        private val listeningEventDao: ListeningEventDao,
        private val artistLinkingService: ArtistLinkingService,
        private val enrichedMetadataDao: EnrichedMetadataDao,
        private val statsRepository: StatsRepository,
        private val opener: MusicoletTableOpener,
        private val trackDao: TrackDao,
        private val trackAliasDao: TrackAliasDao,
        private val transactionRunner: DatabaseTransactionRunner,
        private val databaseOptimization: DatabaseOptimization,
    ) {
        companion object {
            private const val TAG = "MusicoletImport"

            /**
             * Musicolet stores counts, not plays, and the flag lives in the source
             * string so `SourceAuthority` can rank it as reconstructed history and
             * refuse to let it displace anything Tempo measured itself.
             */
            const val IMPORT_SOURCE = "in.krosbits.musicolet.import.reconstructed"

            /** Musicolet's own play threshold means a play happened; assume it completed. */
            private const val COMPLETION_PERCENTAGE = 80

            /** Used when the database has no usable duration for a song. */
            private const val DEFAULT_TRACK_DURATION_MS = 210_000L

            /** Longer than any song; a bogus duration must not bill hours of listening. */
            private const val MAX_TRACK_DURATION_MS = 6L * 3_600_000L

            private const val INSERT_BATCH = 1_000
            private const val METADATA_BATCH = 500
            private const val CANCELLATION_CHECK_INTERVAL = 32
            private const val PROGRESS_EMIT_INTERVAL_MS = 250L
            private const val MAX_STORED_ERRORS = 50
            private const val MAX_STORED_WARNINGS = 20

            /** Bounds track resolution on a database that is not really a library. */
            private const val MAX_SONGS = 200_000

            /** Bounds staging a single backup archive. */
            private const val MAX_STAGED_BACKUP_BYTES = 1024L * 1024 * 1024
            private const val MIN_FREE_DISK_HEADROOM_BYTES = 64L * 1024 * 1024

            private const val TRACK_INDEX_PAGE_SIZE = 2_000
            private const val MAX_INDEXED_TRACKS = 100_000

            private const val WORK_DIR_PREFIX = "musicolet_import_"
            private const val STAGED_DIR_NAME = "musicolet_imports"
            private const val STAGED_MANIFEST_PREFIX = "musicolet-manifest-"
            private const val STAGED_ARCHIVE_PREFIX = "musicolet-archive-"
            private const val STAGED_MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000L

            private val CONTROL_CHARS = Regex("[\\r\\n\\t\\u0000-\\u001F\\u007F]+")
        }

        private val parser = MusicoletBackupParser(opener)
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
                val current: Long,
                val total: Long,
                val tracksImported: Int,
                val eventsCreated: Int,
                val progressFraction: Float? = null,
            ) : ImportState()

            data class Completed(
                val result: ImportResult,
            ) : ImportState()

            data class Error(
                val message: String,
            ) : ImportState()
        }

        data class ImportResult(
            /** Songs in the backup database. */
            val songsFound: Int,
            /** Songs that had any play to import. */
            val songsImported: Int,
            val tracksImported: Int,
            val eventsCreated: Int,
            val duplicatesSkipped: Int,
            val periodFilesRead: Int,
            val filesProcessed: Int,
            /** Plays Musicolet counted but never dated (older than its period files). */
            val undatedPlays: Long = 0,
            /** How many of those were placed anyway, at the start of the song's history. */
            val anchoredUndatedPlays: Long = 0,
            /** Plays added from an exact last-played time outside the reconstructed periods. */
            val lastPlayedAnchors: Long = 0,
            /** Plays that could not be placed without colliding with another. */
            val droppedPlays: Long = 0,
            /** Plays for songs that are no longer in the backup's song database. */
            val unmatchedPeriodPlays: Long = 0,
            /** True when the event ceiling was hit and later songs were left out. */
            val truncated: Boolean = false,
            val earliestPlayMs: Long? = null,
            val latestPlayMs: Long? = null,
            val errors: List<String> = emptyList(),
            val warnings: List<String> = emptyList(),
        ) {
            val isSuccess: Boolean get() = errors.isEmpty() || eventsCreated > 0 || duplicatesSkipped > 0
        }

        fun reportError(message: String) {
            _importState.value = ImportState.Error(message)
        }

        fun resetState() {
            _importState.value = ImportState.Idle
        }

        /**
         * Persists a URI list in app-private storage so WorkManager restarts (and multi-file
         * picks) stay well within WorkManager's 10 KB input Data limit.
         */
        fun writeImportManifest(
            context: Context,
            uris: List<Uri>,
        ): File {
            val dir = ensureStagingDir(context)
            cleanupStaleStagedFiles(dir)
            val runId = UUID.randomUUID().toString()
            val manifest = File(dir, "$STAGED_MANIFEST_PREFIX$runId.txt")
            manifest.writeText(uris.joinToString("\n") { it.toString() }, Charsets.UTF_8)
            return manifest
        }

        fun cleanupImportManifest(
            context: Context,
            manifestPath: String?,
        ) {
            if (manifestPath.isNullOrBlank()) return
            val dir = File(context.applicationContext.filesDir, STAGED_DIR_NAME)
            val canonicalDir = runCatching { dir.canonicalFile }.getOrNull() ?: return
            val manifest = runCatching { File(manifestPath).canonicalFile }.getOrNull() ?: return
            if (manifest.parentFile != canonicalDir) return
            val runId = manifest.name.removePrefix(STAGED_MANIFEST_PREFIX).removeSuffix(".txt")
            runCatching { manifest.delete() }
            runCatching { deleteRecursively(File(canonicalDir, "$STAGED_ARCHIVE_PREFIX$runId")) }
        }

        suspend fun importFromManifest(
            context: Context,
            manifestPath: String,
            options: MusicoletImportOptions = MusicoletImportOptions(),
        ): ImportResult =
            withContext(Dispatchers.IO) {
                val manifestFile = File(manifestPath)
                if (!manifestFile.isFile || !manifestFile.canRead()) {
                    val msg = "Import file list is no longer available. Please select your backup again."
                    _importState.value = ImportState.Error(msg)
                    return@withContext ImportResult(
                        songsFound = 0,
                        songsImported = 0,
                        tracksImported = 0,
                        eventsCreated = 0,
                        duplicatesSkipped = 0,
                        periodFilesRead = 0,
                        filesProcessed = 0,
                        errors = listOf(msg),
                    )
                }
                val uris =
                    manifestFile
                        .readLines(Charsets.UTF_8)
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .mapNotNull { runCatching { Uri.parse(it) }.getOrNull() }
                val runId = manifestFile.name.removePrefix(STAGED_MANIFEST_PREFIX).removeSuffix(".txt")
                try {
                    importInternal(context.applicationContext, uris, options, runId)
                } finally {
                    val state = _importState.value
                    if (state is ImportState.Completed || state is ImportState.Error) {
                        cleanupImportManifest(context, manifestPath)
                    }
                }
            }

        /**
         * Imports every Musicolet backup or `DB_SONGS_LOG` file in [uris].
         *
         * A bare database yields last-played times only — its period files live beside
         * it inside the backup — which the warnings say plainly rather than silently
         * importing a thin slice of history.
         */
        suspend fun importFromUris(
            context: Context,
            uris: List<Uri>,
            options: MusicoletImportOptions = MusicoletImportOptions(),
        ): ImportResult =
            withContext(Dispatchers.IO) {
                val runId = UUID.randomUUID().toString()
                try {
                    importInternal(context.applicationContext, uris, options, runId)
                } finally {
                    val dir = File(context.applicationContext.filesDir, STAGED_DIR_NAME)
                    runCatching { deleteRecursively(File(dir, "$STAGED_ARCHIVE_PREFIX$runId")) }
                }
            }

        private suspend fun importInternal(
            context: Context,
            uris: List<Uri>,
            options: MusicoletImportOptions,
            runId: String,
        ): ImportResult =
            importMutex.withLock {
                _importState.value =
                    ImportState.Parsing("", 0, uris.size, progressFraction = 0f, detail = "Preparing backup...")

                val errors = mutableListOf<String>()
                var suppressedErrors = 0
                val warnings = mutableListOf<String>()
                var suppressedWarnings = 0

                fun addError(message: String) {
                    if (errors.size < MAX_STORED_ERRORS) errors.add(message) else suppressedErrors++
                }
                fun addWarning(message: String) {
                    if (message in warnings) return
                    if (warnings.size < MAX_STORED_WARNINGS) warnings.add(message) else suppressedWarnings++
                }

                // Decrypted databases are the listener's history in the clear, so a run that
                // was killed mid-import (or a process death WorkManager restarted) must not
                // leave them behind in the cache directory.
                cleanStaleWorkDirs(context.cacheDir)

                val stagingDir = ensureStagingDir(context)
                cleanupStaleStagedFiles(stagingDir)
                val runStageDir = File(stagingDir, "$STAGED_ARCHIVE_PREFIX$runId").apply { mkdirs() }
                val workDir = File(context.cacheDir, "$WORK_DIR_PREFIX${UUID.randomUUID()}")
                try {
                    val combinedSongs = mutableListOf<MusicoletSong>()
                    val combinedPeriods = mutableListOf<MusicoletPeriodPlays>()
                    var periodFilesRead = 0
                    var unmatchedPeriodPlays = 0L
                    var filesProcessed = 0
                    var lastProgressAt = 0L

                    for ((index, uri) in uris.withIndex()) {
                        coroutineContext.ensureActive()
                        val fileName = sanitizeDisplayName(displayName(context, uri) ?: "file_${index + 1}")
                        val baseFrac = (index.toFloat() / uris.size.coerceAtLeast(1)) * 0.30f
                        val fileSpan = 0.30f / uris.size.coerceAtLeast(1)
                        _importState.value =
                            ImportState.Parsing(
                                fileName = fileName,
                                filesProcessed = index,
                                totalFiles = uris.size,
                                progressFraction = baseFrac,
                                detail = "Reading $fileName...",
                            )

                        val uriWorkDir = File(workDir, "u_$index")
                        try {
                            val stagedFile = stageUriIfNeeded(context, uri, runStageDir, index)
                            val archive =
                                if (stagedFile != null) {
                                    MusicoletArchiveReader.readFile(stagedFile, fileName, uriWorkDir) { done, total ->
                                        val now = System.currentTimeMillis()
                                        if (now - lastProgressAt >= PROGRESS_EMIT_INTERVAL_MS) {
                                            lastProgressAt = now
                                            val frac =
                                                if (total > 0) {
                                                    baseFrac + (done.toFloat() / total) * (fileSpan * 0.5f)
                                                } else {
                                                    baseFrac
                                                }
                                            _importState.value =
                                                ImportState.Parsing(
                                                    fileName = fileName,
                                                    filesProcessed = index,
                                                    totalFiles = uris.size,
                                                    progressFraction = frac.coerceIn(0f, 0.30f),
                                                    detail =
                                                        if (total > 0) {
                                                            "Extracting $done/$total databases..."
                                                        } else {
                                                            "Extracting $fileName..."
                                                        },
                                                )
                                        }
                                    }
                                } else {
                                    context.contentResolver.openInputStream(uri)?.use { stream ->
                                        MusicoletArchiveReader.read(stream, fileName, uriWorkDir)
                                    }
                                }
                            if (archive == null) {
                                addError("Could not open $fileName.")
                                continue
                            }

                            coroutineContext.ensureActive()
                            val parsedRaw =
                                parser.parse(
                                    archive = archive,
                                    maxSongs = (MAX_SONGS - combinedSongs.size).coerceAtLeast(1),
                                    deletePeriodFilesAfterRead = true,
                                ) { done, total ->
                                    val now = System.currentTimeMillis()
                                    if (now - lastProgressAt >= PROGRESS_EMIT_INTERVAL_MS) {
                                        lastProgressAt = now
                                        val frac =
                                            if (total > 0) {
                                                baseFrac + fileSpan * 0.5f + (done.toFloat() / total) * (fileSpan * 0.5f)
                                            } else {
                                                baseFrac + fileSpan * 0.5f
                                            }
                                        _importState.value =
                                            ImportState.Parsing(
                                                fileName = fileName,
                                                filesProcessed = index,
                                                totalFiles = uris.size,
                                                progressFraction = frac.coerceIn(0f, 0.30f),
                                                detail = "Reading period databases ($done/$total)...",
                                            )
                                    }
                                }
                            parsedRaw.warnings.forEach { addWarning(it) }
                            if (parsedRaw.songs.isEmpty()) {
                                addError("No Musicolet songs found in $fileName.")
                                continue
                            }

                            // Merge duplicate (title, artist) copies within one backup (moved/re-encoded files)
                            // by summing their plays before combining across multiple selected files.
                            val parsed =
                                MusicoletReconstruction.mergeDuplicateSongs(
                                    parsedRaw,
                                    combinePlaysByMax = false,
                                )

                            val offset = combinedSongs.size
                            combinedSongs += parsed.songs
                            parsed.periodPlays.forEach { combinedPeriods += it.copy(songIndex = it.songIndex + offset) }
                            periodFilesRead += parsed.periodFilesRead
                            unmatchedPeriodPlays += parsed.unmatchedPeriodPlays
                            filesProcessed++

                            if (combinedSongs.size >= MAX_SONGS) {
                                addWarning("Reached maximum song limit ($MAX_SONGS).")
                                break
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: OutOfMemoryError) {
                            throw e
                        } catch (e: Exception) {
                            Log.e(TAG, "Failed to read $fileName", e)
                            addError("Could not read $fileName.")
                        } finally {
                            // Delete decrypted SQLite files for this URI immediately after parsing.
                            deleteRecursively(uriWorkDir)
                        }
                    }

                    if (combinedSongs.isEmpty()) {
                        if (errors.isEmpty()) addError("No Musicolet listening data found.")
                        val result =
                            ImportResult(
                                songsFound = 0,
                                songsImported = 0,
                                tracksImported = 0,
                                eventsCreated = 0,
                                duplicatesSkipped = 0,
                                periodFilesRead = 0,
                                filesProcessed = 0,
                                errors = errors,
                                warnings = warnings,
                            )
                        _importState.value = ImportState.Completed(result)
                        return@withLock result
                    }

                    if (periodFilesRead == 0) {
                        addWarning(
                            "This file has no per-month play counts, so only each song's " +
                                "last-played time could be imported. Import the whole backup ZIP " +
                                "from Musicolet's Backup and restore to bring the full history across.",
                        )
                    }

                    // If multiple backup files were picked in one run, deduplicate overlapping songs
                    // by taking the maximum count per period rather than double-counting.
                    val combinedBackup =
                        MusicoletParsedBackup(
                            songs = combinedSongs,
                            periodPlays = combinedPeriods,
                            periodFilesRead = periodFilesRead,
                            unmatchedPeriodPlays = unmatchedPeriodPlays,
                            warnings = warnings,
                        ).let { raw ->
                            if (filesProcessed > 1) {
                                MusicoletReconstruction.mergeDuplicateSongs(raw, combinePlaysByMax = true)
                            } else {
                                raw
                            }
                        }

                    val wallNowMs = System.currentTimeMillis()
                    val snapshotNowMs =
                        MusicoletReconstruction.deriveBackupSnapshotMs(
                            songs = combinedBackup.songs,
                            fallbackNowMs = wallNowMs,
                        )
                    val zone = ZoneId.systemDefault()

                    val imported =
                        streamImportBackup(
                            context = context,
                            backup = combinedBackup,
                            options = MusicoletReconstruction.Options(options.includeUndatedPlays),
                            snapshotNowMs = snapshotNowMs,
                            zone = zone,
                        )

                    if (suppressedErrors > 0) errors.add("...and $suppressedErrors more errors omitted.")
                    if (suppressedWarnings > 0) warnings.add("...and $suppressedWarnings more notes omitted.")

                    val result =
                        ImportResult(
                            songsFound = combinedBackup.songs.size,
                            songsImported = imported.summary.songsWithPlays,
                            tracksImported = imported.tracksImported,
                            eventsCreated = imported.eventsCreated,
                            duplicatesSkipped = imported.duplicatesSkipped,
                            periodFilesRead = periodFilesRead,
                            filesProcessed = filesProcessed,
                            undatedPlays = imported.summary.undatedPlays,
                            anchoredUndatedPlays = imported.summary.anchoredUndatedPlays,
                            lastPlayedAnchors = imported.summary.lastPlayedAnchors,
                            droppedPlays = imported.summary.droppedPlays,
                            unmatchedPeriodPlays = unmatchedPeriodPlays,
                            truncated = imported.summary.truncated,
                            earliestPlayMs = imported.earliestPlayMs,
                            latestPlayMs = imported.latestPlayMs,
                            errors = errors,
                            warnings = warnings,
                        )

                    _importState.value = ImportState.Completed(result)
                    Log.i(
                        TAG,
                        "Import complete: ${result.eventsCreated} events from ${result.songsImported} songs " +
                            "(${result.duplicatesSkipped} duplicates, ${result.undatedPlays} undated, " +
                            "${result.droppedPlays} unplaceable)",
                    )
                    result
                } catch (e: CancellationException) {
                    throw e
                } catch (e: OutOfMemoryError) {
                    val message = "Not enough memory to read this backup."
                    Log.e(TAG, message, e)
                    _importState.value = ImportState.Error(message)
                    throw e
                } finally {
                    // The decrypted databases are the listener's history in the clear;
                    // they never outlive the import that needed them.
                    deleteRecursively(workDir)
                }
            }

        private data class StreamedImportOutcome(
            val summary: MusicoletReconstruction.Summary,
            val tracksImported: Int,
            val eventsCreated: Int,
            val duplicatesSkipped: Int,
            val earliestPlayMs: Long?,
            val latestPlayMs: Long?,
        )

        /**
         * Streams reconstructed songs directly into transactional DB chunks using preloaded
         * track and artist indices, keeping peak heap flat even across 10+ years of data.
         */
        private suspend fun streamImportBackup(
            context: Context,
            backup: MusicoletParsedBackup,
            options: MusicoletReconstruction.Options,
            snapshotNowMs: Long,
            zone: ZoneId,
        ): StreamedImportOutcome {
            val fixedTzOffsetMinutes: Int? =
                if (zone.rules.isFixedOffset) {
                    zone.rules.getOffset(Instant.EPOCH).totalSeconds / 60
                } else {
                    null
                }

            val trackIndex = buildImportTrackIndex()
            var artistCache = artistLinkingService.preloadBulkArtistCache()

            var tracksImported = 0
            var eventsCreated = 0
            var duplicatesSkipped = 0
            var earliest: Long? = null
            var latest: Long? = null
            var processedPlays = 0L
            var songsProcessed = 0
            val totalSongs = backup.songs.size.coerceAtLeast(1)
            val estimatedTotalPlays =
                backup.songs
                    .sumOf { it.totalPlays }
                    .coerceAtLeast(backup.periodPlays.sumOf { it.plays })
                    .coerceAtLeast(1L)
            var lastProgressEmitAt = 0L

            val pendingSongs = ArrayList<MusicoletReconstruction.StreamedSongPlays>(64)
            var pendingEventCount = 0

            val chunkEvents = ArrayList<ListeningEvent>(INSERT_BATCH)
            val chunkNewMetadata = ArrayList<EnrichedMetadata>(128)
            val chunkNewTrackIds = HashSet<Long>(128)

            suspend fun flushChunk() {
                if (pendingSongs.isEmpty()) return
                val chunkNow = System.currentTimeMillis()
                try {
                    var chunkTracksCreated = 0
                    var chunkEventsInserted = 0
                    var chunkEventsSkipped = 0

                    transactionRunner.run {
                        chunkEvents.clear()
                        chunkNewMetadata.clear()
                        chunkNewTrackIds.clear()

                        for (streamed in pendingSongs) {
                            val song = streamed.song
                            val resolved =
                                resolveAndPrepareTrack(
                                    song = song,
                                    trackIndex = trackIndex,
                                    artistCache = artistCache,
                                    chunkNewMetadata = chunkNewMetadata,
                                    nowMs = chunkNow,
                                )
                            if (resolved.isNewTrack) {
                                chunkTracksCreated++
                                chunkNewTrackIds.add(resolved.trackId)
                            }
                            val duration = playDurationOf(song)
                            val trackIsBrandNew = resolved.trackId in chunkNewTrackIds

                            for (bucket in streamed.buckets) {
                                if (!trackIsBrandNew) {
                                    // Per-bucket reconciliation for reconstructed plays:
                                    // - equal count -> fast no-op (immune to timezone/clock shifts)
                                    // - newer backup has higher count -> replace ONLY IMPORT_SOURCE rows in this bucket
                                    // - older backup has lower count -> skip so history never shrinks
                                    val existingCount =
                                        listeningEventDao.countByTrackSourceInRange(
                                            trackId = resolved.trackId,
                                            source = IMPORT_SOURCE,
                                            startMs = bucket.window.startMs,
                                            endMs = bucket.window.endMs,
                                        )
                                    when {
                                        existingCount == bucket.timestamps.size -> {
                                            chunkEventsSkipped += bucket.timestamps.size
                                            continue
                                        }

                                        existingCount > bucket.timestamps.size -> {
                                            chunkEventsSkipped += bucket.timestamps.size
                                            continue
                                        }

                                        existingCount > 0 -> {
                                            listeningEventDao.deleteByTrackSourceInRange(
                                                trackId = resolved.trackId,
                                                source = IMPORT_SOURCE,
                                                startMs = bucket.window.startMs,
                                                endMs = bucket.window.endMs,
                                            )
                                        }
                                    }
                                }

                                for (timestamp in bucket.timestamps) {
                                    chunkEvents.add(
                                        buildEvent(
                                            trackId = resolved.trackId,
                                            timestamp = timestamp,
                                            duration = duration,
                                            fixedTzOffsetMinutes = fixedTzOffsetMinutes,
                                        ),
                                    )
                                    if (timestamp < (earliest ?: Long.MAX_VALUE)) earliest = timestamp
                                    if (timestamp > (latest ?: Long.MIN_VALUE)) latest = timestamp
                                }
                            }
                        }

                        if (chunkEvents.isNotEmpty()) {
                            val insertResult =
                                listeningEventDao.insertAllBatchedWithDedup(
                                    events = chunkEvents,
                                    knownEmptyTrackIds = chunkNewTrackIds,
                                )
                            chunkEventsInserted += insertResult.inserted
                            chunkEventsSkipped += insertResult.skipped
                        }

                        if (chunkNewMetadata.isNotEmpty()) {
                            chunkNewMetadata.chunked(METADATA_BATCH).forEach { rows ->
                                try {
                                    enrichedMetadataDao.insertAllIfAbsent(rows)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    Log.w(TAG, "Failed to batch-insert enriched metadata for ${rows.size} tracks", e)
                                }
                            }
                        }
                    }

                    tracksImported += chunkTracksCreated
                    eventsCreated += chunkEventsInserted
                    duplicatesSkipped += chunkEventsSkipped
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Chunk transaction failed (${pendingSongs.size} songs), falling back per song", e)
                    // Rolled-back transaction may have added uncommitted rows into caches; reset them.
                    trackIndex.clear()
                    trackIndex.isComplete = false
                    artistCache = ArtistLinkingService.BulkArtistCache(isComplete = false)

                    for (streamed in pendingSongs) {
                        coroutineContext.ensureActive()
                        try {
                            val song = streamed.song
                            val singleMetadata = ArrayList<EnrichedMetadata>(1)
                            val resolved =
                                resolveAndPrepareTrack(
                                    song = song,
                                    trackIndex = trackIndex,
                                    artistCache = artistCache,
                                    chunkNewMetadata = singleMetadata,
                                    nowMs = chunkNow,
                                )
                            if (resolved.isNewTrack) tracksImported++

                            val duration = playDurationOf(song)
                            val events = ArrayList<ListeningEvent>(streamed.timestamps.size)
                            for (ts in streamed.timestamps) {
                                events.add(buildEvent(resolved.trackId, ts, duration, fixedTzOffsetMinutes))
                                if (ts < (earliest ?: Long.MAX_VALUE)) earliest = ts
                                if (ts > (latest ?: Long.MIN_VALUE)) latest = ts
                            }
                            if (events.isNotEmpty()) {
                                val res = listeningEventDao.insertAllBatchedWithDedup(events)
                                eventsCreated += res.inserted
                                duplicatesSkipped += res.skipped
                            }
                            if (singleMetadata.isNotEmpty()) {
                                runCatching { enrichedMetadataDao.insertAllIfAbsent(singleMetadata) }
                            }
                        } catch (e2: CancellationException) {
                            throw e2
                        } catch (e2: Exception) {
                            Log.w(TAG, "Failed to import events for a song in fallback", e2)
                        }
                    }
                } finally {
                    pendingSongs.clear()
                    pendingEventCount = 0
                    chunkEvents.clear()
                    chunkNewMetadata.clear()
                    chunkNewTrackIds.clear()
                }
            }

            try {
                val summary =
                    MusicoletReconstruction.streamPlan(
                        backup = backup,
                        options = options,
                        nowMs = snapshotNowMs,
                        zone = zone,
                    ) { streamed ->
                        songsProcessed++
                        if (songsProcessed % CANCELLATION_CHECK_INTERVAL == 0) {
                            coroutineContext.ensureActive()
                        }

                        pendingSongs.add(streamed)
                        pendingEventCount += streamed.timestamps.size
                        processedPlays += streamed.timestamps.size

                        if (pendingEventCount >= INSERT_BATCH) {
                            flushChunk()
                        }

                        val now = System.currentTimeMillis()
                        if (now - lastProgressEmitAt >= PROGRESS_EMIT_INTERVAL_MS) {
                            lastProgressEmitAt = now
                            val songFrac = (streamed.songIndex + 1).toFloat() / totalSongs.toFloat()
                            val overallFrac = (0.30f + songFrac * 0.70f).coerceIn(0.30f, 0.99f)
                            _importState.value =
                                ImportState.Importing(
                                    current = processedPlays,
                                    total = maxOf(estimatedTotalPlays, processedPlays),
                                    tracksImported = tracksImported,
                                    eventsCreated = eventsCreated,
                                    progressFraction = overallFrac,
                                )
                        }
                    }

                flushChunk()

                if (eventsCreated >= 5_000 || tracksImported >= 1_000) {
                    runCatching {
                        databaseOptimization.checkpointWal()
                        databaseOptimization.analyzeDatabase()
                    }
                }

                if (tracksImported > 0) {
                    try {
                        EnrichmentWorker.schedulePostImportEnrichment(context, tracksImported.toLong())
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to schedule post-import enrichment", e)
                    }
                }

                return StreamedImportOutcome(
                    summary = summary,
                    tracksImported = tracksImported,
                    eventsCreated = eventsCreated,
                    duplicatesSkipped = duplicatesSkipped,
                    earliestPlayMs = earliest,
                    latestPlayMs = latest,
                )
            } finally {
                trackIndex.clear()
                artistCache.clear()
                if (eventsCreated > 0 || tracksImported > 0) {
                    try {
                        statsRepository.invalidateCache()
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to invalidate stats cache after import", e)
                    }
                }
            }
        }

        // ---------------------------------------------------------------------
        // Compact Preloaded Track Index & Fast Resolution
        // ---------------------------------------------------------------------

        private class CachedTrack(
            val id: Long,
            val title: String,
            val artist: String,
            val hasAlbum: Boolean,
            val hasPrimaryArtist: Boolean,
            val durationMs: Long,
        )

        private class MusicoletTrackIndex(
            var isComplete: Boolean = true,
            trackByIdEnabled: Boolean = false,
        ) {
            private var indexedCount: Int = 0
            val byId = if (trackByIdEnabled) HashMap<Long, CachedTrack>(1024) else null
            val byTitle = HashMap<String, Any>(2048)
            val aliases = HashMap<String, Long>(64)

            fun aliasKey(
                title: String,
                artist: String,
            ): String = "${title.trim().lowercase(Locale.ROOT)}|${artist.trim().lowercase(Locale.ROOT)}"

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
                        removeFromTitleBucket(previous)
                    } else {
                        indexedCount++
                    }
                } else {
                    indexedCount++
                }
                addToTitleBucket(track)
            }

            fun update(
                previous: CachedTrack,
                updated: CachedTrack,
            ) {
                byId?.put(updated.id, updated)
                if (!previous.title.equals(updated.title, ignoreCase = true)) {
                    removeFromTitleBucket(previous)
                }
                addToTitleBucket(updated)
            }

            @Suppress("UNCHECKED_CAST")
            private fun addToTitleBucket(track: CachedTrack) {
                val tk = titleKey(track.title)
                when (val existing = byTitle[tk]) {
                    null -> byTitle[tk] = track
                    is CachedTrack -> {
                        byTitle[tk] =
                            if (existing.id == track.id) track else arrayListOf(existing, track)
                    }
                    is MutableList<*> -> {
                        val list = existing as MutableList<CachedTrack>
                        val idx = list.indexOfFirst { it.id == track.id }
                        if (idx >= 0) list[idx] = track else list.add(track)
                    }
                }
            }

            @Suppress("UNCHECKED_CAST")
            private fun removeFromTitleBucket(track: CachedTrack) {
                val tk = titleKey(track.title)
                when (val bucket = byTitle[tk]) {
                    is CachedTrack -> if (bucket.id == track.id) byTitle.remove(tk)
                    is MutableList<*> -> {
                        val list = bucket as MutableList<CachedTrack>
                        list.removeAll { it.id == track.id }
                        if (list.isEmpty()) byTitle.remove(tk) else if (list.size == 1) byTitle[tk] = list[0]
                    }
                }
            }

            @Suppress("UNCHECKED_CAST")
            fun find(
                title: String,
                artist: String,
            ): CachedTrack? {
                val tk = titleKey(title)
                val bucket = byTitle[tk]

                // 1. Exact case-insensitive (title, artist)
                if (bucket is CachedTrack) {
                    if (bucket.artist.equals(artist, ignoreCase = true)) return bucket
                } else if (bucket is MutableList<*>) {
                    val list = bucket as List<CachedTrack>
                    for (i in list.indices) {
                        if (list[i].artist.equals(artist, ignoreCase = true)) return list[i]
                    }
                }

                // 2. Alias match (renamed/merged tracks)
                if (aliases.isNotEmpty() && byId != null) {
                    aliases[aliasKey(title, artist)]?.let { targetId ->
                        byId[targetId]?.let { return it }
                    }
                }

                // 3. Fuzzy artist match within the same title bucket
                if (artist.isNotEmpty()) {
                    if (bucket is CachedTrack) {
                        val cand = bucket.artist
                        if (cand.isNotEmpty() &&
                            (cand.contains(artist, ignoreCase = true) || artist.contains(cand, ignoreCase = true))
                        ) {
                            return bucket
                        }
                    } else if (bucket is MutableList<*>) {
                        val list = bucket as List<CachedTrack>
                        for (i in list.indices) {
                            val cand = list[i].artist
                            if (cand.isNotEmpty() &&
                                (cand.contains(artist, ignoreCase = true) || artist.contains(cand, ignoreCase = true))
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
                byTitle.clear()
                aliases.clear()
            }
        }

        private suspend fun buildImportTrackIndex(): MusicoletTrackIndex {
            val rawAliases =
                try {
                    trackAliasDao.getAllSync()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
            val index = MusicoletTrackIndex(isComplete = true, trackByIdEnabled = rawAliases.isNotEmpty())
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

        private data class ResolvedTrack(
            val trackId: Long,
            val isNewTrack: Boolean,
        )

        private suspend fun resolveAndPrepareTrack(
            song: MusicoletSong,
            trackIndex: MusicoletTrackIndex,
            artistCache: ArtistLinkingService.BulkArtistCache,
            chunkNewMetadata: MutableList<EnrichedMetadata>,
            nowMs: Long,
        ): ResolvedTrack {
            val hit = trackIndex.find(song.title, song.artist)
            if (hit != null) {
                var resolved = hit
                val needsAlbumBackfill = !hit.hasAlbum && !song.album.isNullOrBlank()
                val needsDurationBackfill = hit.durationMs <= 0L && (song.durationMs ?: 0L) > 0L

                if (needsAlbumBackfill || needsDurationBackfill) {
                    val resolution =
                        trackResolver.resolve(
                            TrackResolver.Query(
                                title = song.title,
                                artist = song.artist,
                                album = song.album,
                                duration = song.durationMs,
                            ),
                        )
                    val t = resolution.track
                    val updated =
                        CachedTrack(
                            id = t.id,
                            title = t.title,
                            artist = t.artist.trim(),
                            hasAlbum = !t.album.isNullOrBlank(),
                            hasPrimaryArtist = t.primaryArtistId != null,
                            durationMs = t.duration ?: -1L,
                        )
                    trackIndex.update(resolved, updated)
                    resolved = updated
                }

                if (!resolved.hasPrimaryArtist) {
                    val fullTrack = trackDao.getTrackById(resolved.id)
                    val linkedArtist =
                        if (fullTrack != null) {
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
                    val updated =
                        CachedTrack(
                            id = resolved.id,
                            title = resolved.title,
                            artist = linkedArtist,
                            hasAlbum = resolved.hasAlbum,
                            hasPrimaryArtist = true,
                            durationMs = resolved.durationMs,
                        )
                    trackIndex.update(resolved, updated)
                    resolved = updated
                }

                return ResolvedTrack(resolved.id, isNewTrack = false)
            }

            if (trackIndex.isComplete) {
                val candidate =
                    Track(
                        title = song.title,
                        artist = song.artist,
                        album = song.album?.trim()?.takeIf { it.isNotEmpty() },
                        duration = song.durationMs?.takeIf { it > 0L },
                        albumArtUrl = null,
                        spotifyId = null,
                        youtubeId = null,
                        musicbrainzId = null,
                        primaryArtistId = null,
                        contentType = "MUSIC",
                    )
                val insertedId = trackDao.insert(candidate)
                if (insertedId > 0L) {
                    val insertedTrack = candidate.copy(id = insertedId)
                    val linked =
                        try {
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
                            hasAlbum = !linked.album.isNullOrBlank(),
                            hasPrimaryArtist = true,
                            durationMs = linked.duration ?: -1L,
                        ),
                    )
                    chunkNewMetadata.add(buildEnrichedMetadata(linked.id, song, nowMs))
                    return ResolvedTrack(linked.id, isNewTrack = true)
                }
            }

            val resolution =
                trackResolver.resolve(
                    TrackResolver.Query(
                        title = song.title,
                        artist = song.artist,
                        album = song.album,
                        duration = song.durationMs,
                    ),
                )
            var t = resolution.track
            if (resolution.isNewTrack) {
                t =
                    try {
                        artistLinkingService.linkArtistsForNewTrackBulk(t, artistCache)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to link artists for track ${resolution.trackId}", e)
                        t
                    }
                chunkNewMetadata.add(buildEnrichedMetadata(t.id, song, nowMs))
            }
            trackIndex.put(
                CachedTrack(
                    id = t.id,
                    title = t.title,
                    artist = t.artist.trim(),
                    hasAlbum = !t.album.isNullOrBlank(),
                    hasPrimaryArtist = t.primaryArtistId != null,
                    durationMs = t.duration ?: -1L,
                ),
            )
            return ResolvedTrack(t.id, isNewTrack = resolution.isNewTrack)
        }

        private fun buildEvent(
            trackId: Long,
            timestamp: Long,
            duration: Long,
            fixedTzOffsetMinutes: Int?,
        ): ListeningEvent =
            ListeningEvent(
                track_id = trackId,
                timestamp = timestamp,
                playDuration = duration,
                completionPercentage = COMPLETION_PERCENTAGE,
                source = IMPORT_SOURCE,
                wasSkipped = false,
                isReplay = false,
                estimatedDurationMs = duration,
                pauseCount = 0,
                sessionId = null,
                endTimestamp = timestamp + duration,
                tzOffsetMinutes = fixedTzOffsetMinutes ?: DeviceTimeZone.offsetMinutesAt(timestamp),
            )

        private fun buildEnrichedMetadata(
            trackId: Long,
            song: MusicoletSong,
            nowMs: Long,
        ): EnrichedMetadata =
            EnrichedMetadata(
                trackId = trackId,
                spotifyId = null,
                artistName = song.artist,
                albumTitle = song.album,
                enrichmentStatus = EnrichmentStatus.PENDING,
                cacheTimestamp = nowMs,
                lastEnrichmentAttempt = nowMs,
            )

        private fun playDurationOf(song: MusicoletSong): Long =
            song.durationMs?.takeIf { it in 1..MAX_TRACK_DURATION_MS } ?: DEFAULT_TRACK_DURATION_MS

        /**
         * Stages [uri] into app-private storage (or returns it directly when it is already a
         * readable local file) so seekable ZIP reading works and WorkManager restarts after
         * process death never fail on non-persistable SAF grants.
         */
        private fun stageUriIfNeeded(
            context: Context,
            uri: Uri,
            stageDir: File,
            index: Int,
        ): File? {
            if (uri.scheme.equals("file", ignoreCase = true)) {
                val local = uri.path?.let { File(it) }
                if (local != null && local.isFile && local.canRead()) return local
            }
            val target = File(stageDir, "source_$index.bin")
            if (target.isFile && target.length() > 0L) return target
            val usable = stageDir.usableSpace
            if (usable in 1L until MIN_FREE_DISK_HEADROOM_BYTES) return null

            val input = context.contentResolver.openInputStream(uri) ?: return null
            return try {
                input.use { stream ->
                    var total = 0L
                    val buf = ByteArray(64 * 1024)
                    FileOutputStream(target).use { out ->
                        while (true) {
                            val n = stream.read(buf)
                            if (n < 0) break
                            if (n == 0) continue
                            total += n
                            if (total > MAX_STAGED_BACKUP_BYTES) {
                                out.close()
                                target.delete()
                                return null
                            }
                            out.write(buf, 0, n)
                        }
                    }
                    if (total > 0L) target else {
                        target.delete()
                        null
                    }
                }
            } catch (e: Exception) {
                target.delete()
                throw e
            }
        }

        private fun ensureStagingDir(context: Context): File {
            val dir = File(context.applicationContext.filesDir, STAGED_DIR_NAME)
            if (!dir.exists() && !dir.mkdirs()) {
                throw IOException("Could not create Musicolet import staging directory")
            }
            return dir
        }

        private fun cleanupStaleStagedFiles(dir: File) {
            val cutoff = System.currentTimeMillis() - STAGED_MAX_AGE_MS
            dir.listFiles()?.forEach { child ->
                if (child.lastModified() < cutoff) {
                    runCatching { deleteRecursively(child) }
                }
            }
        }

        private fun sanitizeDisplayName(raw: String): String =
            raw.replace(CONTROL_CHARS, " ").trim().take(120).ifBlank { "musicolet_backup.zip" }

        private fun displayName(
            context: Context,
            uri: Uri,
        ): String? =
            try {
                context.contentResolver
                    .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
                    ?: uri.lastPathSegment
            } catch (_: Exception) {
                uri.lastPathSegment
            }

        /**
         * Removes import directories left by an earlier run — one killed mid-import, or a
         * process death WorkManager restarted — so decrypted history does not sit in the
         * cache directory indefinitely. [importMutex] guarantees at most one run at a time.
         */
        private fun cleanStaleWorkDirs(cacheDir: File) {
            try {
                cacheDir.listFiles()?.forEach { entry ->
                    if (entry.isDirectory && entry.name.startsWith(WORK_DIR_PREFIX)) {
                        deleteRecursively(entry)
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to clean up stale import directories", e)
            }
        }

        private fun deleteRecursively(dir: File) {
            try {
                if (!dir.exists()) return
                dir.walkBottomUp().forEach { it.delete() }
                dir.delete()
            } catch (e: Exception) {
                Log.w(TAG, "Failed to clean up import directory ${dir.name}", e)
            }
        }
    }

/**
 * What the listener chose on the import screen.
 *
 * Musicolet counts plays from before it started keeping per-month files but has no date
 * for them. [includeUndatedPlays] decides whether those are placed at the start of the
 * song's known history — which makes lifetime totals match Musicolet, at the cost of
 * dating plays earlier than they happened — or left out and merely reported.
 */
data class MusicoletImportOptions(
    val includeUndatedPlays: Boolean = false,
)
