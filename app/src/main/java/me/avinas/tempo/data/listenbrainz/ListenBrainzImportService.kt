package me.avinas.tempo.data.listenbrainz

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import me.avinas.tempo.data.local.ArchiveTimestampCodec
import me.avinas.tempo.data.local.DatabaseOptimization
import me.avinas.tempo.data.local.dao.EnrichedMetadataDao
import me.avinas.tempo.data.local.dao.ListenBrainzImportMetadataDao
import me.avinas.tempo.data.local.dao.ListeningEventDao
import me.avinas.tempo.data.local.dao.ScrobbleArchiveDao
import me.avinas.tempo.data.local.dao.UserPreferencesDao
import me.avinas.tempo.data.local.entities.AlbumArtSource
import me.avinas.tempo.data.local.entities.EnrichedMetadata
import me.avinas.tempo.data.local.entities.EnrichmentStatus
import me.avinas.tempo.data.local.entities.ListenBrainzImportMetadata
import me.avinas.tempo.data.local.entities.ListeningEvent
import me.avinas.tempo.data.local.entities.ScrobbleArchive
import me.avinas.tempo.data.local.entities.Track
import me.avinas.tempo.data.local.entities.UserPreferences
import me.avinas.tempo.data.remote.listenbrainz.ListenBrainzApi
import me.avinas.tempo.data.remote.listenbrainz.ListenBrainzListen
import me.avinas.tempo.data.remote.listenbrainz.ListenBrainzSanitizer
import me.avinas.tempo.data.remote.listenbrainz.ListenBrainzTokenStorage
import me.avinas.tempo.data.repository.ArtistLinkingService
import me.avinas.tempo.data.repository.StatsRepository
import me.avinas.tempo.data.repository.TrackResolver
import retrofit2.Response
import java.io.File
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.Collections
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext
import kotlin.math.abs

/**
 * Orchestrates ListenBrainz history imports via both the ListenBrainz HTTP API and offline
 * export files (`.zip`, `.jsonl`, `.ndjson`, `.json`), plus incremental catch-up syncs.
 */
@Singleton
class ListenBrainzImportService
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val listenBrainzApi: ListenBrainzApi,
        private val tokenStorage: ListenBrainzTokenStorage,
        private val trackResolver: TrackResolver,
        private val artistLinkingService: ArtistLinkingService,
        private val enrichedMetadataDao: EnrichedMetadataDao,
        private val userPreferencesDao: UserPreferencesDao,
        private val importMetadataDao: ListenBrainzImportMetadataDao,
        private val scrobbleArchiveDao: ScrobbleArchiveDao,
        private val listeningEventDao: ListeningEventDao,
        private val databaseOptimization: DatabaseOptimization,
        private val statsRepository: StatsRepository,
    ) {
        companion object {
            private const val TAG = "ListenBrainzImport"

            const val IMPORT_SOURCE_API = "org.listenbrainz.import"
            const val IMPORT_SOURCE_FILE = "org.listenbrainz.import.file"

            private const val API_PAGE_SIZE = ListenBrainzApi.MAX_ITEMS_PER_GET
            private const val MAX_API_PAGES = 5_000
            private const val SYNC_MAX_PAGES = 20
            private const val MAX_RETRIES_PER_CALL = 4
            private const val MAX_CONSECUTIVE_ERRORS = 5

            private const val EVENT_BATCH_SIZE = 500
            private const val METADATA_BATCH_SIZE = 500
            private const val ARCHIVE_FLUSH_UNIQUE_TRACKS = 1_000
            private const val ARCHIVE_FLUSH_EVENTS = 5_000
            private const val WAL_CHECKPOINT_INTERVAL = 25_000L
            private const val TRACK_CACHE_MAX_ENTRIES = 15_000

            /** Accounts at or below this count stay 100% active without archiving. */
            const val ARCHIVE_THRESHOLD = 15_000L

            private const val DEFAULT_DURATION_MS = 210_000L
            private const val DEFAULT_COMPLETION_PERCENTAGE = 80
            private const val REPLAY_THRESHOLD_MS = 5 * 60 * 1000L

            private const val MAX_FILE_SIZE_BYTES = 500L * 1024 * 1024
            private const val STAGED_DIR_NAME = "listenbrainz_imports"
            private const val STAGED_FILE_PREFIX = "lb_import_"
            private const val STALE_STAGE_AGE_MS = 24L * 60 * 60 * 1000

            object Tiers {
                val QUICK =
                    TierConfig(
                        name = ListenBrainzImportMetadata.TIER_QUICK,
                        topTracksCount = 500,
                        recentMonths = 3,
                        estimatedCoverage = 60,
                    )
                val STANDARD =
                    TierConfig(
                        name = ListenBrainzImportMetadata.TIER_STANDARD,
                        topTracksCount = 1_000,
                        recentMonths = 12,
                        estimatedCoverage = 85,
                    )
                val DEEP =
                    TierConfig(
                        name = ListenBrainzImportMetadata.TIER_DEEP,
                        topTracksCount = 2_000,
                        recentMonths = 24,
                        estimatedCoverage = 92,
                    )

                fun fromName(name: String?): TierConfig =
                    when (name?.uppercase(Locale.ROOT)) {
                        "QUICK" -> QUICK
                        "DEEP" -> DEEP
                        else -> STANDARD
                    }
            }
        }

        data class TierConfig(
            val name: String,
            val topTracksCount: Int,
            val recentMonths: Int,
            val estimatedCoverage: Int,
        )

        sealed class ImportProgress {
            data object Idle : ImportProgress()

            data class Discovering(val message: String) : ImportProgress()

            data class ScanningFile(val message: String) : ImportProgress()

            data class Importing(
                val phase: String,
                val current: Long,
                val total: Long,
                val eventsCreated: Long,
                val tracksCreated: Long,
                val archived: Long,
                val tierName: String = "",
            ) : ImportProgress()

            data class RateLimited(val retryAfterMs: Long) : ImportProgress()

            data class Completed(val result: ImportResult) : ImportProgress()

            data class Failed(
                val error: String,
                val isRecoverable: Boolean = false,
            ) : ImportProgress()
        }

        data class DiscoveryResult(
            val username: String,
            val totalListens: Long,
            val latestListenMs: Long?,
            val tokenValidated: Boolean,
            val recommendedTier: TierConfig,
        )

        data class ImportResult(
            val success: Boolean,
            val eventsImported: Long,
            val tracksCreated: Long,
            val artistsCreated: Long,
            val listensArchived: Long,
            val duplicatesSkipped: Long,
            val malformedSkipped: Long = 0,
            val totalProcessed: Long,
            val durationSeconds: Long = 0,
            val skippedPages: Int = 0,
            val errorMessage: String? = null,
        ) {
            val totalImported: Long get() = eventsImported + listensArchived
            val isComplete: Boolean get() = skippedPages == 0
            val alreadyImported: Boolean
                get() =
                    totalProcessed > 0 &&
                        eventsImported == 0L &&
                        listensArchived == 0L &&
                        duplicatesSkipped > 0
        }

        sealed class ListenBrainzApiError : Exception() {
            data class InvalidInput(override val message: String) : ListenBrainzApiError()

            data class UserNotFound(override val message: String) : ListenBrainzApiError()

            data class InvalidToken(override val message: String) : ListenBrainzApiError()

            data class RateLimited(val retryAfterMs: Long) : ListenBrainzApiError()

            data class ServiceUnavailable(override val message: String) : ListenBrainzApiError()

            data class NetworkError(
                override val message: String,
                override val cause: Throwable?,
            ) : ListenBrainzApiError()

            data class UnknownError(
                override val message: String,
                val statusCode: Int?,
            ) : ListenBrainzApiError()
        }

        private val exportParser = ListenBrainzExportParser()

        @Volatile
        private var userCancelRequested = false

        private val _progress = MutableStateFlow<ImportProgress>(ImportProgress.Idle)
        val progress: StateFlow<ImportProgress> = _progress.asStateFlow()

        private val activeSetKeys = Collections.synchronizedSet(mutableSetOf<String>())
        private val lovedTrackKeys = Collections.synchronizedSet(mutableSetOf<String>())
        private val lovedMbids = Collections.synchronizedSet(mutableSetOf<String>())
        private val pendingMetadata = mutableListOf<EnrichedMetadata>()

        private val trackCache =
            Collections.synchronizedMap(
                object : LinkedHashMap<String, Track>(4096, 0.75f, true) {
                    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Track>?): Boolean =
                        size > TRACK_CACHE_MAX_ENTRIES
                },
            )

        private fun authHeaderOrNull(): String? = tokenStorage.getToken()?.let { "Token $it" }

        // -----------------------------------------------------------------------------------------
        // File Staging
        // -----------------------------------------------------------------------------------------

        suspend fun stageImportFile(uri: Uri): File =
            withContext(Dispatchers.IO) {
                cleanupStaleStagedFiles()
                val displayName = getFileName(uri) ?: "listenbrainz-export"
                val fileSize = getFileSize(uri)
                if (fileSize != null && fileSize > MAX_FILE_SIZE_BYTES) {
                    throw IOException("File exceeds ${MAX_FILE_SIZE_BYTES / (1024 * 1024)}MB size limit")
                }

                val ext =
                    when {
                        displayName.endsWith(".zip", ignoreCase = true) -> ".zip"
                        displayName.endsWith(".jsonl", ignoreCase = true) -> ".jsonl"
                        displayName.endsWith(".ndjson", ignoreCase = true) -> ".ndjson"
                        else -> ".json"
                    }

                val dir = File(context.cacheDir, STAGED_DIR_NAME).apply { mkdirs() }
                val staged = File.createTempFile(STAGED_FILE_PREFIX, ext, dir)
                try {
                    val input =
                        context.contentResolver.openInputStream(uri)
                            ?: throw IOException("Could not open selected file")
                    input.use { raw ->
                        CappedInputStream(raw, MAX_FILE_SIZE_BYTES).use { capped ->
                            FileOutputStream(staged).use { out ->
                                capped.copyTo(out, bufferSize = 64 * 1024)
                            }
                        }
                    }
                    staged
                } catch (e: Throwable) {
                    staged.delete()
                    throw e
                }
            }

        fun deleteStagedImportFile(path: String?) {
            if (path.isNullOrBlank()) return
            runCatching { File(path).delete() }
        }

        fun cleanupStaleStagedFiles() {
            val dir = File(context.cacheDir, STAGED_DIR_NAME)
            if (!dir.exists()) return
            val cutoff = System.currentTimeMillis() - STALE_STAGE_AGE_MS
            dir.listFiles()?.forEach { file ->
                if (file.name.startsWith(STAGED_FILE_PREFIX) && file.lastModified() < cutoff) {
                    file.delete()
                }
            }
        }

        // -----------------------------------------------------------------------------------------
        // Discovery
        // -----------------------------------------------------------------------------------------

        suspend fun discoverUser(
            rawUsername: String,
            rawToken: String? = null,
        ): Result<DiscoveryResult> =
            withContext(Dispatchers.IO) {
                try {
                    _progress.value = ImportProgress.Discovering("Connecting to ListenBrainz...")

                    val trimmedToken = rawToken?.trim()?.takeIf { it.isNotEmpty() }
                    var tokenValidated = false
                    var resolvedUsername = ListenBrainzSanitizer.sanitizeUsername(rawUsername)

                    if (trimmedToken != null) {
                        val validTokenFormat =
                            ListenBrainzSanitizer.sanitizeToken(trimmedToken)
                                ?: return@withContext Result.failure(
                                    ListenBrainzApiError.InvalidToken("Invalid ListenBrainz user token format"),
                                )

                        _progress.value = ImportProgress.Discovering("Validating user token...")
                        val validationResponse =
                            executeApiCall("validateToken") {
                                listenBrainzApi.validateToken("Token $validTokenFormat")
                            }.getOrElse { error ->
                                _progress.value = ImportProgress.Idle
                                return@withContext Result.failure(error)
                            }

                        if (validationResponse.valid != true) {
                            _progress.value = ImportProgress.Idle
                            return@withContext Result.failure(
                                ListenBrainzApiError.InvalidToken("ListenBrainz token was rejected"),
                            )
                        }

                        tokenStorage.saveToken(validTokenFormat)
                        tokenValidated = true
                        if (resolvedUsername == null) {
                            resolvedUsername =
                                validationResponse.userName?.let {
                                    ListenBrainzSanitizer.sanitizeUsername(it)
                                }
                        }
                    } else if (rawUsername.isNotBlank() && resolvedUsername == null) {
                        _progress.value = ImportProgress.Idle
                        return@withContext Result.failure(
                            ListenBrainzApiError.InvalidInput("Invalid ListenBrainz username"),
                        )
                    }

                    val username =
                        resolvedUsername ?: run {
                            _progress.value = ImportProgress.Idle
                            return@withContext Result.failure(
                                ListenBrainzApiError.InvalidInput("Please enter a valid ListenBrainz username"),
                            )
                        }

                    val authHeader = authHeaderOrNull()
                    _progress.value = ImportProgress.Discovering("Checking listen count for $username...")
                    val countResponse =
                        executeApiCall("getListenCount") {
                            listenBrainzApi.getListenCount(username, authHeader)
                        }.getOrElse { error ->
                            _progress.value = ImportProgress.Idle
                            return@withContext Result.failure(error)
                        }

                    val totalListens = (countResponse.payload?.count ?: 0L).coerceAtLeast(0L)
                    var latestListenMs: Long? = null
                    if (totalListens > 0L) {
                        executeApiCall("getLatestListen") {
                            listenBrainzApi.getUserListens(
                                username = username,
                                count = 1,
                                authHeader = authHeader,
                            )
                        }.onSuccess { listensResp ->
                            val latestSec =
                                listensResp.payload?.listens?.firstOrNull()?.listenedAt
                                    ?: listensResp.payload?.latestListenTs
                            latestListenMs =
                                ListenBrainzSanitizer.sanitizeTimestampSec(latestSec)?.times(1000L)
                        }
                    }

                    val recommended =
                        when {
                            totalListens <= ARCHIVE_THRESHOLD -> Tiers.STANDARD
                            totalListens <= 50_000L -> Tiers.DEEP
                            totalListens <= 150_000L -> Tiers.STANDARD
                            else -> Tiers.QUICK
                        }

                    _progress.value = ImportProgress.Idle
                    Result.success(
                        DiscoveryResult(
                            username = username,
                            totalListens = totalListens,
                            latestListenMs = latestListenMs,
                            tokenValidated = tokenValidated,
                            recommendedTier = recommended,
                        ),
                    )
                } catch (e: CancellationException) {
                    _progress.value = ImportProgress.Idle
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Discovery failed", e)
                    _progress.value = ImportProgress.Idle
                    Result.failure(e)
                }
            }

        // -----------------------------------------------------------------------------------------
        // API Import (Paginated + Resumable)
        // -----------------------------------------------------------------------------------------

        suspend fun startApiImport(
            rawUsername: String,
            tier: TierConfig,
            totalListens: Long,
            resumeFrom: ListenBrainzImportMetadata? = null,
        ): Result<ImportResult> =
            withContext(Dispatchers.IO) {
                val username =
                    ListenBrainzSanitizer.sanitizeUsername(rawUsername)
                        ?: return@withContext Result.failure(
                            ListenBrainzApiError.InvalidInput("Invalid ListenBrainz username"),
                        )
                val startMs = resumeFrom?.importStartedAt ?: System.currentTimeMillis()
                var importId = resumeFrom?.id ?: 0L
                userCancelRequested = false

                try {
                    clearWorkingCaches()
                    val useArchive = totalListens > ARCHIVE_THRESHOLD

                    if (importId == 0L) {
                        importId =
                            importMetadataDao.insert(
                                ListenBrainzImportMetadata(
                                    listenbrainzUsername = username,
                                    importMode = ListenBrainzImportMetadata.MODE_API,
                                    importTier = if (useArchive) tier.name else ListenBrainzImportMetadata.TIER_ALL_ACTIVE,
                                    activeTrackThreshold = tier.topTracksCount,
                                    recentMonthsIncluded = tier.recentMonths,
                                    totalListensFound = totalListens,
                                    status = ListenBrainzImportMetadata.STATUS_DISCOVERING,
                                    importStartedAt = startMs,
                                ),
                            )
                    } else {
                        importMetadataDao.updateStatus(importId, ListenBrainzImportMetadata.STATUS_DISCOVERING)
                    }

                    if (useArchive) {
                        buildActiveSetFromApi(username, tier)
                    }

                    importMetadataDao.updateStatus(importId, ListenBrainzImportMetadata.STATUS_IN_PROGRESS)

                    val result =
                        walkApiListens(
                            username = username,
                            importId = importId,
                            totalListens = totalListens,
                            tier = tier,
                            useArchive = useArchive,
                            startMs = startMs,
                            resumeFrom = resumeFrom,
                        )

                    if (result.success) {
                        databaseOptimization.analyzeDatabase()
                        statsRepository.invalidateCache()
                        val currentPrefs = userPreferencesDao.getSync() ?: UserPreferences()
                        userPreferencesDao.upsert(
                            currentPrefs.copy(
                                listenbrainzUsername = username,
                                listenbrainzConnected = true,
                            ),
                        )
                        _progress.value = ImportProgress.Completed(result)
                        Result.success(result)
                    } else {
                        val msg = result.errorMessage ?: "ListenBrainz import stopped"
                        // Keep partial progress resumable in STATUS_IN_PROGRESS instead of marking FAILED.
                        if (result.totalProcessed == 0L) {
                            importMetadataDao.markFailed(importId, System.currentTimeMillis(), msg)
                        }
                        _progress.value = ImportProgress.Failed(msg, isRecoverable = true)
                        Result.failure(Exception(msg))
                    }
                } catch (e: CancellationException) {
                    if (importId > 0L && userCancelRequested) {
                        runCatching {
                            importMetadataDao.updateStatus(importId, ListenBrainzImportMetadata.STATUS_CANCELLED)
                        }
                    }
                    _progress.value = ImportProgress.Idle
                    clearWorkingCaches()
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "API import failed", e)
                    val safeMsg = safeErrorMessage(e, "ListenBrainz import failed")
                    if (importId > 0L) {
                        runCatching {
                            val current = importMetadataDao.getById(importId)
                            if (current == null || current.listensProcessed == 0L) {
                                importMetadataDao.markFailed(importId, System.currentTimeMillis(), safeMsg)
                            }
                        }
                    }
                    _progress.value = ImportProgress.Failed(safeMsg, isRecoverable = true)
                    clearWorkingCaches()
                    Result.failure(Exception(safeMsg))
                }
            }

        private suspend fun buildActiveSetFromApi(
            username: String,
            tier: TierConfig,
        ) {
            val authHeader = authHeaderOrNull()
            _progress.value = ImportProgress.Discovering("Loading top tracks & loved recordings...")

            var offset = 0
            val pageSize = 100
            while (activeSetKeys.size < tier.topTracksCount) {
                coroutineContext.ensureActive()
                val count = minOf(pageSize, tier.topTracksCount - activeSetKeys.size)
                val response =
                    executeApiCall("topRecordings offset=$offset") {
                        listenBrainzApi.getUserTopRecordings(
                            username = username,
                            range = "all_time",
                            count = count,
                            offset = offset,
                            authHeader = authHeader,
                        )
                    }.getOrNull() ?: break

                val recordings = response.payload?.recordings.orEmpty()
                if (recordings.isEmpty()) break
                for (rec in recordings) {
                    val artist = ListenBrainzSanitizer.sanitizeText(rec.artistName) ?: continue
                    val title = ListenBrainzSanitizer.sanitizeText(rec.trackName) ?: continue
                    activeSetKeys.add(ListenBrainzSanitizer.normalizedTrackKey(artist, title))
                }
                if (recordings.size < count) break
                offset += recordings.size
            }

            // Loved tracks (score = 1) stay in the active set too
            var feedbackOffset = 0
            while (feedbackOffset < 1_000) {
                coroutineContext.ensureActive()
                val response =
                    executeApiCall("userFeedback offset=$feedbackOffset") {
                        listenBrainzApi.getUserFeedback(
                            username = username,
                            score = 1,
                            count = 100,
                            offset = feedbackOffset,
                            metadata = true,
                            authHeader = authHeader,
                        )
                    }.getOrNull() ?: break

                val items = response.feedback.orEmpty()
                if (items.isEmpty()) break
                for (item in items) {
                    ListenBrainzSanitizer.sanitizeUuid(item.recordingMbid)?.let { lovedMbids.add(it) }
                    val artist = ListenBrainzSanitizer.sanitizeText(item.trackMetadata?.artistName)
                    val title = ListenBrainzSanitizer.sanitizeText(item.trackMetadata?.trackName)
                    if (artist != null && title != null) {
                        val key = ListenBrainzSanitizer.normalizedTrackKey(artist, title)
                        lovedTrackKeys.add(key)
                        activeSetKeys.add(key)
                    }
                }
                if (items.size < 100) break
                feedbackOffset += items.size
            }
        }

        private suspend fun walkApiListens(
            username: String,
            importId: Long,
            totalListens: Long,
            tier: TierConfig,
            useArchive: Boolean,
            startMs: Long,
            resumeFrom: ListenBrainzImportMetadata?,
        ): ImportResult {
            val attemptStartMs = System.currentTimeMillis()
            val authHeader = authHeaderOrNull()
            val archiveImportId = -importId

            var eventsImported = resumeFrom?.eventsImported ?: 0L
            var tracksCreated = resumeFrom?.tracksCreated ?: 0L
            var artistsCreated = resumeFrom?.artistsCreated ?: 0L
            var listensArchived = resumeFrom?.listensArchived ?: 0L
            var duplicatesSkipped = resumeFrom?.duplicatesSkipped ?: 0L
            var malformedSkipped = 0L
            var listensProcessed = resumeFrom?.listensProcessed ?: 0L
            var pagesFetched = resumeFrom?.pagesFetched ?: 0
            var currentMaxTs: Long? = resumeFrom?.currentMaxTs
            var earliestListenMs: Long? = resumeFrom?.earliestListen
            var latestListenMs: Long? = resumeFrom?.latestListen
            var newestListenSec: Long? = resumeFrom?.lastSyncCursor ?: latestListenMs?.div(1000L)
            var skippedPages = 0
            var consecutiveErrors = 0

            val recentCutoffMs =
                if (useArchive && tier.recentMonths < Int.MAX_VALUE) {
                    startMs - (tier.recentMonths.toLong() * 30L * 24L * 60L * 60L * 1000L)
                } else {
                    0L
                }

            val activeEventsBatch = ArrayList<ListeningEvent>(EVENT_BATCH_SIZE)
            val archiveBatch = HashMap<String, ArchivePendingTrack>()
            var archiveBatchEventCount = 0
            var lastCheckpointProcessed = listensProcessed

            while (pagesFetched < MAX_API_PAGES) {
                coroutineContext.ensureActive()

                val pageResult =
                    executeApiCall("getUserListens max_ts=$currentMaxTs") {
                        listenBrainzApi.getUserListens(
                            username = username,
                            count = API_PAGE_SIZE,
                            maxTs = currentMaxTs,
                            authHeader = authHeader,
                        )
                    }

                val response =
                    pageResult.getOrElse { error ->
                        consecutiveErrors++
                        Log.w(TAG, "Failed page max_ts=$currentMaxTs ($consecutiveErrors/$MAX_CONSECUTIVE_ERRORS)", error)
                        if (consecutiveErrors >= MAX_CONSECUTIVE_ERRORS) {
                            return ImportResult(
                                success = false,
                                eventsImported = eventsImported,
                                tracksCreated = tracksCreated,
                                artistsCreated = artistsCreated,
                                listensArchived = listensArchived,
                                duplicatesSkipped = duplicatesSkipped,
                                malformedSkipped = malformedSkipped,
                                totalProcessed = listensProcessed,
                                skippedPages = skippedPages,
                                errorMessage = safeErrorMessage(error, "Network error during ListenBrainz import"),
                            )
                        }
                        // Retry the exact same currentMaxTs instead of skipping backwards past an entire page.
                        delay(2_000L * consecutiveErrors)
                        continue
                    }

                consecutiveErrors = 0
                pagesFetched++

                val rawListens = response.payload?.listens.orEmpty()
                if (rawListens.isEmpty()) break

                val pageTimestampsSec = ArrayList<Long>(rawListens.size)

                for (raw in rawListens) {
                    val rawTs = raw.listenedAt
                    if (rawTs != null && rawTs > 0L) {
                        pageTimestampsSec.add(rawTs)
                    }
                    val parsed = toParsedListen(raw)
                    if (parsed == null) {
                        malformedSkipped++
                        continue
                    }

                    listensProcessed++
                    val tsSec = parsed.listenedAtSec
                    val tsMs = tsSec * 1000L
                    if (newestListenSec == null || tsSec > newestListenSec) newestListenSec = tsSec
                    if (earliestListenMs == null || tsMs < earliestListenMs) earliestListenMs = tsMs
                    if (latestListenMs == null || tsMs > latestListenMs) latestListenMs = tsMs

                    val normalizedKey = ListenBrainzSanitizer.normalizedTrackKey(parsed.artistName, parsed.trackName)
                    val isLoved =
                        lovedTrackKeys.contains(normalizedKey) ||
                            (parsed.recordingMbid != null && lovedMbids.contains(parsed.recordingMbid))
                    val shouldBeActive =
                        !useArchive ||
                            tsMs >= recentCutoffMs ||
                            isLoved ||
                            activeSetKeys.contains(normalizedKey)

                    if (shouldBeActive) {
                        val prep = prepareListenForActive(parsed, IMPORT_SOURCE_API, activeEventsBatch)
                        when (prep) {
                            is PrepareOutcome.Ready -> {
                                activeEventsBatch.add(prep.event)
                                if (prep.newTrack) tracksCreated++
                                if (prep.newArtist) artistsCreated++
                            }
                            PrepareOutcome.Skipped -> malformedSkipped++
                        }

                        if (activeEventsBatch.size >= EVENT_BATCH_SIZE) {
                            val insertRes = listeningEventDao.insertAllBatchedWithDedup(activeEventsBatch)
                            eventsImported += insertRes.inserted
                            duplicatesSkipped += insertRes.skipped
                            activeEventsBatch.clear()
                        }
                    } else {
                        val pending =
                            archiveBatch.getOrPut(normalizedKey) {
                                ArchivePendingTrack(
                                    trackTitle = parsed.trackName,
                                    artistName = parsed.artistName,
                                    albumName = parsed.albumName,
                                    musicbrainzId = parsed.recordingMbid,
                                    albumArtUrl = parsed.coverArtUrl,
                                    wasLoved = isLoved,
                                    timestamps = ArrayList(4),
                                )
                            }
                        pending.timestamps.add(tsMs)
                        archiveBatchEventCount++

                        if (archiveBatch.size >= ARCHIVE_FLUSH_UNIQUE_TRACKS ||
                            archiveBatchEventCount >= ARCHIVE_FLUSH_EVENTS
                        ) {
                            val archiveStats = saveArchiveBatch(archiveBatch, archiveImportId)
                            listensArchived += archiveStats.newTimestamps
                            duplicatesSkipped += archiveStats.duplicateTimestamps
                            archiveBatch.clear()
                            archiveBatchEventCount = 0
                        }
                    }
                }

                // Unconditional end-of-page flush bounds crash/cancellation exposure to 1 page
                if (activeEventsBatch.isNotEmpty()) {
                    val insertRes = listeningEventDao.insertAllBatchedWithDedup(activeEventsBatch)
                    eventsImported += insertRes.inserted
                    duplicatesSkipped += insertRes.skipped
                    activeEventsBatch.clear()
                }
                flushPendingMetadata()
                if (archiveBatch.isNotEmpty()) {
                    val archiveStats = saveArchiveBatch(archiveBatch, archiveImportId)
                    listensArchived += archiveStats.newTimestamps
                    duplicatesSkipped += archiveStats.duplicateTimestamps
                    archiveBatch.clear()
                    archiveBatchEventCount = 0
                }

                if (listensProcessed - lastCheckpointProcessed >= WAL_CHECKPOINT_INTERVAL) {
                    databaseOptimization.checkpointWal()
                    lastCheckpointProcessed = listensProcessed
                }

                val nextMaxTs = ListenBrainzCursorPolicy.nextBackwardMaxTs(currentMaxTs, pageTimestampsSec)
                currentMaxTs = nextMaxTs

                _progress.value =
                    ImportProgress.Importing(
                        phase = "Importing ListenBrainz history",
                        current = listensProcessed,
                        total = maxOf(totalListens, listensProcessed),
                        eventsCreated = eventsImported,
                        tracksCreated = tracksCreated,
                        archived = listensArchived,
                        tierName = if (useArchive) tier.name else ListenBrainzImportMetadata.TIER_ALL_ACTIVE,
                    )

                importMetadataDao.updateProgress(
                    id = importId,
                    currentMaxTs = currentMaxTs,
                    pagesFetched = pagesFetched,
                    listensProcessed = listensProcessed,
                    eventsImported = eventsImported,
                    tracksCreated = tracksCreated,
                    artistsCreated = artistsCreated,
                    listensArchived = listensArchived,
                    duplicatesSkipped = duplicatesSkipped,
                    lastSyncCursor = newestListenSec,
                    earliestListen = earliestListenMs,
                    latestListen = latestListenMs,
                )

                if (nextMaxTs == null) break
            }

            // Final flush safety net
            if (activeEventsBatch.isNotEmpty()) {
                val insertRes = listeningEventDao.insertAllBatchedWithDedup(activeEventsBatch)
                eventsImported += insertRes.inserted
                duplicatesSkipped += insertRes.skipped
                activeEventsBatch.clear()
            }
            flushPendingMetadata()
            if (archiveBatch.isNotEmpty()) {
                val archiveStats = saveArchiveBatch(archiveBatch, archiveImportId)
                listensArchived += archiveStats.newTimestamps
                duplicatesSkipped += archiveStats.duplicateTimestamps
                archiveBatch.clear()
            }

            importMetadataDao.markCompleted(
                id = importId,
                completedAt = System.currentTimeMillis(),
                eventsImported = eventsImported,
                tracksCreated = tracksCreated,
                artistsCreated = artistsCreated,
                listensArchived = listensArchived,
                duplicatesSkipped = duplicatesSkipped,
                lastSyncCursor = newestListenSec,
                earliestListen = earliestListenMs,
                latestListen = latestListenMs,
            )

            clearWorkingCaches()
            val durationSec = ((System.currentTimeMillis() - attemptStartMs) / 1000L).coerceAtLeast(1L)
            return ImportResult(
                success = true,
                eventsImported = eventsImported,
                tracksCreated = tracksCreated,
                artistsCreated = artistsCreated,
                listensArchived = listensArchived,
                duplicatesSkipped = duplicatesSkipped,
                malformedSkipped = malformedSkipped,
                totalProcessed = listensProcessed,
                durationSeconds = durationSec,
                skippedPages = skippedPages,
            )
        }

        // -----------------------------------------------------------------------------------------
        // File Export Import (.zip / .jsonl / .ndjson / .json)
        // -----------------------------------------------------------------------------------------

        suspend fun startFileImport(
            stagedFilePath: String,
            displayName: String,
            tier: TierConfig,
        ): Result<ImportResult> =
            withContext(Dispatchers.IO) {
                val stagedFile = File(stagedFilePath)
                if (!stagedFile.exists() || !stagedFile.isFile) {
                    val err = "Selected export file is no longer available"
                    _progress.value = ImportProgress.Failed(err, isRecoverable = false)
                    return@withContext Result.failure(IOException(err))
                }

                val startMs = System.currentTimeMillis()
                var importId = 0L
                userCancelRequested = false

                try {
                    clearWorkingCaches()
                    _progress.value = ImportProgress.ScanningFile("Scanning $displayName...")

                    val scanJob = coroutineContext[Job]
                    val scan =
                        exportParser.scanFile(
                            file = stagedFile,
                            maxTopTracks = tier.topTracksCount,
                            cancellationCheck = { scanJob?.ensureActive() },
                        )
                    coroutineContext.ensureActive()

                    if (scan.totalListens == 0L) {
                        val err = "No valid listens found in $displayName"
                        _progress.value = ImportProgress.Failed(err, isRecoverable = false)
                        return@withContext Result.failure(IllegalArgumentException(err))
                    }

                    val useArchive = scan.totalListens > ARCHIVE_THRESHOLD
                    val effectiveTierName =
                        if (useArchive) tier.name else ListenBrainzImportMetadata.TIER_ALL_ACTIVE

                    importId =
                        importMetadataDao.insert(
                            ListenBrainzImportMetadata(
                                listenbrainzUsername = "export:${displayName.take(40)}",
                                importMode = ListenBrainzImportMetadata.MODE_FILE,
                                importTier = effectiveTierName,
                                activeTrackThreshold = tier.topTracksCount,
                                recentMonthsIncluded = tier.recentMonths,
                                totalListensFound = scan.totalListens,
                                earliestListen = scan.earliestTimestampSec?.times(1000L),
                                latestListen = scan.latestTimestampSec?.times(1000L),
                                status = ListenBrainzImportMetadata.STATUS_IN_PROGRESS,
                                importStartedAt = startMs,
                            ),
                        )

                    lovedTrackKeys.addAll(scan.lovedTrackKeys)
                    lovedMbids.addAll(scan.lovedRecordingMbids)
                    if (useArchive) {
                        activeSetKeys.addAll(scan.topTrackKeysByPlayCount)
                        activeSetKeys.addAll(scan.lovedTrackKeys)
                    }

                    val anchorMs = scan.latestTimestampSec?.times(1000L) ?: startMs
                    val recentCutoffMs =
                        if (useArchive && tier.recentMonths < Int.MAX_VALUE) {
                            anchorMs - (tier.recentMonths.toLong() * 30L * 24L * 60L * 60L * 1000L)
                        } else {
                            0L
                        }

                    val archiveImportId = -importId
                    val activeEventsBatch = ArrayList<ListeningEvent>(EVENT_BATCH_SIZE)
                    val archiveBatch = HashMap<String, ArchivePendingTrack>()
                    var archiveBatchEventCount = 0

                    var listensProcessed = 0L
                    var eventsImported = 0L
                    var tracksCreated = 0L
                    var artistsCreated = 0L
                    var listensArchived = 0L
                    var duplicatesSkipped = 0L
                    var lastCheckpointProcessed = 0L

                    val streamSummary =
                        coroutineScope {
                            exportParser.streamFile(
                                file = stagedFile,
                                cancellationCheck = { coroutineContext.ensureActive() },
                            ) { parsed ->
                                listensProcessed++
                                val tsMs = parsed.listenedAtSec * 1000L
                                val normalizedKey =
                                    ListenBrainzSanitizer.normalizedTrackKey(parsed.artistName, parsed.trackName)
                                val isLoved =
                                    lovedTrackKeys.contains(normalizedKey) ||
                                        (parsed.recordingMbid != null && lovedMbids.contains(parsed.recordingMbid))

                                val shouldBeActive =
                                    !useArchive ||
                                        tsMs >= recentCutoffMs ||
                                        isLoved ||
                                        activeSetKeys.contains(normalizedKey)

                                if (shouldBeActive) {
                                    when (
                                        val prep =
                                            prepareListenForActive(parsed, IMPORT_SOURCE_FILE, activeEventsBatch)
                                    ) {
                                        is PrepareOutcome.Ready -> {
                                            activeEventsBatch.add(prep.event)
                                            if (prep.newTrack) tracksCreated++
                                            if (prep.newArtist) artistsCreated++
                                        }
                                        PrepareOutcome.Skipped -> Unit
                                    }

                                    if (activeEventsBatch.size >= EVENT_BATCH_SIZE) {
                                        val res = listeningEventDao.insertAllBatchedWithDedup(activeEventsBatch)
                                        eventsImported += res.inserted
                                        duplicatesSkipped += res.skipped
                                        activeEventsBatch.clear()
                                    }
                                } else {
                                    val pending =
                                        archiveBatch.getOrPut(normalizedKey) {
                                            ArchivePendingTrack(
                                                trackTitle = parsed.trackName,
                                                artistName = parsed.artistName,
                                                albumName = parsed.albumName,
                                                musicbrainzId = parsed.recordingMbid,
                                                albumArtUrl = parsed.coverArtUrl,
                                                wasLoved = isLoved,
                                                timestamps = ArrayList(4),
                                            )
                                        }
                                    pending.timestamps.add(tsMs)
                                    archiveBatchEventCount++

                                    if (archiveBatch.size >= ARCHIVE_FLUSH_UNIQUE_TRACKS ||
                                        archiveBatchEventCount >= ARCHIVE_FLUSH_EVENTS
                                    ) {
                                        val archiveStats = saveArchiveBatch(archiveBatch, archiveImportId)
                                        listensArchived += archiveStats.newTimestamps
                                        duplicatesSkipped += archiveStats.duplicateTimestamps
                                        archiveBatch.clear()
                                        archiveBatchEventCount = 0
                                    }
                                }

                                if (listensProcessed - lastCheckpointProcessed >= WAL_CHECKPOINT_INTERVAL) {
                                    databaseOptimization.checkpointWal()
                                    lastCheckpointProcessed = listensProcessed
                                }

                                if (listensProcessed % 250L == 0L) {
                                    _progress.value =
                                        ImportProgress.Importing(
                                            phase = "Importing $displayName",
                                            current = listensProcessed,
                                            total = scan.totalListens,
                                            eventsCreated = eventsImported,
                                            tracksCreated = tracksCreated,
                                            archived = listensArchived,
                                            tierName = effectiveTierName,
                                        )
                                }
                            }
                        }

                    if (activeEventsBatch.isNotEmpty()) {
                        val res = listeningEventDao.insertAllBatchedWithDedup(activeEventsBatch)
                        eventsImported += res.inserted
                        duplicatesSkipped += res.skipped
                        activeEventsBatch.clear()
                    }
                    flushPendingMetadata()
                    if (archiveBatch.isNotEmpty()) {
                        val archiveStats = saveArchiveBatch(archiveBatch, archiveImportId)
                        listensArchived += archiveStats.newTimestamps
                        duplicatesSkipped += archiveStats.duplicateTimestamps
                        archiveBatch.clear()
                    }

                    importMetadataDao.markCompleted(
                        id = importId,
                        completedAt = System.currentTimeMillis(),
                        eventsImported = eventsImported,
                        tracksCreated = tracksCreated,
                        artistsCreated = artistsCreated,
                        listensArchived = listensArchived,
                        duplicatesSkipped = duplicatesSkipped,
                        lastSyncCursor = scan.latestTimestampSec,
                        earliestListen = scan.earliestTimestampSec?.times(1000L),
                        latestListen = scan.latestTimestampSec?.times(1000L),
                    )

                    databaseOptimization.analyzeDatabase()
                    statsRepository.invalidateCache()

                    val durationSec = ((System.currentTimeMillis() - startMs) / 1000L).coerceAtLeast(1L)
                    val result =
                        ImportResult(
                            success = true,
                            eventsImported = eventsImported,
                            tracksCreated = tracksCreated,
                            artistsCreated = artistsCreated,
                            listensArchived = listensArchived,
                            duplicatesSkipped = duplicatesSkipped,
                            malformedSkipped = streamSummary.malformedCount,
                            totalProcessed = listensProcessed,
                            durationSeconds = durationSec,
                        )
                    _progress.value = ImportProgress.Completed(result)
                    Result.success(result)
                } catch (e: CancellationException) {
                    if (importId > 0L) {
                        runCatching {
                            importMetadataDao.updateStatus(importId, ListenBrainzImportMetadata.STATUS_CANCELLED)
                        }
                    }
                    _progress.value = ImportProgress.Idle
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "File import failed", e)
                    val safeMsg = safeErrorMessage(e, "Export import failed")
                    if (importId > 0L) {
                        runCatching {
                            importMetadataDao.markFailed(importId, System.currentTimeMillis(), safeMsg)
                        }
                    }
                    _progress.value = ImportProgress.Failed(safeMsg, isRecoverable = false)
                    Result.failure(Exception(safeMsg))
                } finally {
                    deleteStagedImportFile(stagedFilePath)
                    clearWorkingCaches()
                }
            }

        // -----------------------------------------------------------------------------------------
        // Incremental Catch-up Sync
        // -----------------------------------------------------------------------------------------

        suspend fun syncNewListens(): Result<Int> =
            withContext(Dispatchers.IO) {
                try {
                    val prefs = userPreferencesDao.getSync()
                    val rawUsername = prefs?.listenbrainzUsername
                    if (prefs == null || !prefs.listenbrainzConnected || rawUsername.isNullOrBlank()) {
                        return@withContext Result.success(0)
                    }
                    val username =
                        ListenBrainzSanitizer.sanitizeUsername(rawUsername)
                            ?: return@withContext Result.success(0)

                    val latestMeta =
                        importMetadataDao.getLatestCompletedApiForUsername(username)
                            ?: importMetadataDao.getLatestCompleted()

                    val previousCursorSec =
                        latestMeta?.lastSyncCursor
                            ?: listeningEventDao.getLatestEventTimestamp()?.div(1000L)
                            ?: ((System.currentTimeMillis() / 1000L) - 7L * 24L * 60L * 60L)

                    val authHeader = authHeaderOrNull()
                    val pendingEvents = ArrayList<ListeningEvent>(256)
                    var currentMaxTs: Long? = null
                    var newestObservedSec: Long? = null
                    var reachedPreviousCursor = false
                    var pages = 0

                    while (pages < SYNC_MAX_PAGES && !reachedPreviousCursor) {
                        coroutineContext.ensureActive()
                        pages++

                        val response =
                            executeApiCall("syncNewListens page=$pages") {
                                listenBrainzApi.getUserListens(
                                    username = username,
                                    count = API_PAGE_SIZE,
                                    maxTs = currentMaxTs,
                                    authHeader = authHeader,
                                )
                            }.getOrElse { error ->
                                return@withContext Result.failure(error)
                            }

                        val rawListens = response.payload?.listens.orEmpty()
                        if (rawListens.isEmpty()) {
                            reachedPreviousCursor = true
                            break
                        }

                        val pageTimestampsSec = ArrayList<Long>(rawListens.size)
                        for (raw in rawListens) {
                            val rawTs = raw.listenedAt
                            if (rawTs != null && rawTs > 0L) pageTimestampsSec.add(rawTs)

                            val parsed = toParsedListen(raw) ?: continue
                            if (newestObservedSec == null || parsed.listenedAtSec > newestObservedSec) {
                                newestObservedSec = parsed.listenedAtSec
                            }
                            if (parsed.listenedAtSec <= previousCursorSec) {
                                reachedPreviousCursor = true
                                continue
                            }

                            when (val prep = prepareListenForActive(parsed, IMPORT_SOURCE_API, pendingEvents)) {
                                is PrepareOutcome.Ready -> pendingEvents.add(prep.event)
                                PrepareOutcome.Skipped -> Unit
                            }
                        }

                        if (reachedPreviousCursor) break
                        currentMaxTs = ListenBrainzCursorPolicy.nextBackwardMaxTs(currentMaxTs, pageTimestampsSec)
                            ?: run {
                                reachedPreviousCursor = true
                                break
                            }
                    }

                    var insertedCount = 0
                    if (pendingEvents.isNotEmpty()) {
                        pendingEvents.chunked(EVENT_BATCH_SIZE).forEach { chunk ->
                            val res = listeningEventDao.insertAllBatchedWithDedup(chunk)
                            insertedCount += res.inserted
                        }
                    }
                    flushPendingMetadata()

                    val nextCursor =
                        ListenBrainzCursorPolicy.resolveNextSyncCursor(
                            previousCursor = previousCursorSec,
                            newestObservedTs = newestObservedSec,
                            reachedPreviousCursor = reachedPreviousCursor,
                        )
                    if (latestMeta != null) {
                        importMetadataDao.updateSyncCursor(
                            id = latestMeta.id,
                            cursor = nextCursor ?: previousCursorSec,
                            timestamp = System.currentTimeMillis(),
                        )
                    }

                    if (insertedCount > 0) {
                        statsRepository.invalidateCache()
                    }
                    clearWorkingCaches()
                    Result.success(insertedCount)
                } catch (e: CancellationException) {
                    clearWorkingCaches()
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Incremental sync failed", e)
                    clearWorkingCaches()
                    Result.failure(e)
                }
            }

        // -----------------------------------------------------------------------------------------
        // Track Resolution, Metadata Batching & Archive Compression
        // -----------------------------------------------------------------------------------------

        private sealed class PrepareOutcome {
            data class Ready(
                val event: ListeningEvent,
                val newTrack: Boolean,
                val newArtist: Boolean,
            ) : PrepareOutcome()

            data object Skipped : PrepareOutcome()
        }

        private suspend fun prepareListenForActive(
            listen: ListenBrainzExportParser.ParsedListen,
            source: String,
            pendingEvents: List<ListeningEvent>,
        ): PrepareOutcome {
            val cacheKey = ListenBrainzSanitizer.normalizedTrackKey(listen.artistName, listen.trackName)
            var track = trackCache[cacheKey]
            var isNewTrack = false
            var isNewArtist = false

            val canBackfillCachedTrack =
                track != null &&
                    ((track.musicbrainzId == null && listen.recordingMbid != null) ||
                        (track.spotifyId == null && listen.spotifyTrackId != null) ||
                        (track.duration == null && listen.durationMs != null))

            if (track == null || canBackfillCachedTrack) {
                val resolution =
                    trackResolver.resolve(
                        TrackResolver.Query(
                            title = listen.trackName,
                            artist = listen.artistName,
                            album = listen.albumName,
                            albumArtUrl = listen.coverArtUrl,
                            duration = listen.durationMs,
                            spotifyId = listen.spotifyTrackId,
                            musicbrainzId = listen.recordingMbid,
                        ),
                    )
                track = resolution.track
                trackCache[cacheKey] = track
                isNewTrack = resolution.isNewTrack
                if (isNewTrack) {
                    try {
                        artistLinkingService.linkArtistsForTrack(track)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to link artists for track ${track.id}", e)
                    }
                    queueEnrichedMetadata(track.id, listen)
                    isNewArtist = true
                }
            }

            val timestampMs = listen.listenedAtSec * 1000L
            val isReplay =
                pendingEvents.any { event ->
                    event.track_id == track.id &&
                        abs(event.timestamp - timestampMs) <= REPLAY_THRESHOLD_MS &&
                        event.timestamp != timestampMs
                }

            val knownDurationMs =
                listen.durationMs ?: track.duration?.takeIf { it > 0L }
            val playDurationMs = knownDurationMs ?: DEFAULT_DURATION_MS

            val event =
                ListeningEvent(
                    track_id = track.id,
                    timestamp = timestampMs,
                    playDuration = playDurationMs,
                    completionPercentage = DEFAULT_COMPLETION_PERCENTAGE,
                    source = source,
                    wasSkipped = false,
                    isReplay = isReplay,
                    estimatedDurationMs = knownDurationMs,
                    pauseCount = 0,
                    sessionId = null,
                    endTimestamp = knownDurationMs?.let { timestampMs + it },
                )
            return PrepareOutcome.Ready(event, isNewTrack, isNewArtist)
        }

        private suspend fun queueEnrichedMetadata(
            trackId: Long,
            listen: ListenBrainzExportParser.ParsedListen,
        ) {
            val metadata =
                EnrichedMetadata(
                    trackId = trackId,
                    musicbrainzRecordingId = listen.recordingMbid,
                    musicbrainzArtistId = listen.artistMbid,
                    musicbrainzReleaseId = listen.releaseMbid,
                    albumTitle = listen.albumName,
                    albumArtUrl = listen.coverArtUrl,
                    albumArtSource =
                        if (listen.coverArtUrl != null) AlbumArtSource.MUSICBRAINZ else AlbumArtSource.NONE,
                    artistName = listen.artistName,
                    spotifyId = listen.spotifyTrackId,
                    enrichmentStatus = EnrichmentStatus.PENDING,
                    cacheTimestamp = System.currentTimeMillis(),
                )
            val shouldFlush =
                synchronized(pendingMetadata) {
                    pendingMetadata.add(metadata)
                    pendingMetadata.size >= METADATA_BATCH_SIZE
                }
            if (shouldFlush) flushPendingMetadata()
        }

        private suspend fun flushPendingMetadata() {
            val batch =
                synchronized(pendingMetadata) {
                    if (pendingMetadata.isEmpty()) return
                    val copy = pendingMetadata.toList()
                    pendingMetadata.clear()
                    copy
                }
            try {
                enrichedMetadataDao.upsertAllFromAutomaticEnrichment(batch)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Failed to flush ${batch.size} metadata rows", e)
            }
        }

        private suspend fun saveArchiveBatch(
            batch: Map<String, ArchivePendingTrack>,
            archiveImportId: Long,
        ): ScrobbleArchiveDao.ArchiveMergeStats {
            val archives = ArrayList<ScrobbleArchive>(batch.size)
            for ((_, pending) in batch) {
                val timestamps = pending.timestamps.sorted()
                if (timestamps.isEmpty()) continue
                archives.add(
                    ScrobbleArchive(
                        trackHash = ScrobbleArchive.generateTrackHash(pending.artistName, pending.trackTitle),
                        trackTitle = pending.trackTitle,
                        artistName = pending.artistName,
                        artistNameNormalized = pending.artistName.lowercase(Locale.ROOT).trim(),
                        albumName = pending.albumName,
                        musicbrainzId = pending.musicbrainzId,
                        timestampsBlob = ArchiveTimestampCodec.compress(timestamps),
                        playCount = timestamps.size,
                        firstScrobble = timestamps.first(),
                        lastScrobble = timestamps.last(),
                        albumArtUrl = pending.albumArtUrl,
                        wasLoved = pending.wasLoved,
                        importId = archiveImportId,
                    ),
                )
            }
            if (archives.isEmpty()) return ScrobbleArchiveDao.ArchiveMergeStats(0, 0)

            return scrobbleArchiveDao.upsertAllWithMergeStats(
                archives = archives,
                decompressTimestamps = ArchiveTimestampCodec::decompress,
                compressTimestamps = ArchiveTimestampCodec::compress,
            )
        }

        private data class ArchivePendingTrack(
            val trackTitle: String,
            val artistName: String,
            val albumName: String?,
            val musicbrainzId: String?,
            val albumArtUrl: String?,
            val wasLoved: Boolean,
            val timestamps: MutableList<Long>,
        )

        // -----------------------------------------------------------------------------------------
        // HTTP Execution with Adaptive Rate Limiting
        // -----------------------------------------------------------------------------------------

        private suspend fun <T> executeApiCall(
            operation: String,
            call: suspend () -> Response<T>,
        ): Result<T> {
            var lastError: Throwable? = null
            for (attempt in 0 until MAX_RETRIES_PER_CALL) {
                coroutineContext.ensureActive()
                try {
                    val response = call()
                    val code = response.code()
                    val remaining = response.headers()["X-RateLimit-Remaining"]
                    val resetIn = response.headers()["X-RateLimit-Reset-In"]
                    val retryAfter = response.headers()["Retry-After"]

                    if (response.isSuccessful) {
                        val body = response.body()
                        // 204 No Content can legitimately occur on stats endpoints when not computed yet
                        if (body != null) {
                            val paceDelay =
                                ListenBrainzCursorPolicy.computeRateLimitDelayMs(
                                    remainingHeader = remaining,
                                    resetInSecHeader = resetIn,
                                    retryAfterSecHeader = retryAfter,
                                    statusCode = code,
                                    attempt = attempt,
                                )
                            if (paceDelay > 0L) delay(paceDelay)
                            return Result.success(body)
                        }
                        if (code == 204) {
                            return Result.failure(ListenBrainzApiError.UnknownError("No content", 204))
                        }
                        lastError = ListenBrainzApiError.UnknownError("Empty response for $operation", code)
                    } else {
                        val apiError = mapHttpError(code, remaining, resetIn, retryAfter, attempt)
                        lastError = apiError
                        when (apiError) {
                            is ListenBrainzApiError.UserNotFound,
                            is ListenBrainzApiError.InvalidToken,
                            is ListenBrainzApiError.InvalidInput,
                            -> return Result.failure(apiError)

                            is ListenBrainzApiError.RateLimited -> {
                                _progress.value = ImportProgress.RateLimited(apiError.retryAfterMs)
                                delay(apiError.retryAfterMs)
                            }
                            else -> delay(2_000L * (attempt + 1))
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastError = ListenBrainzApiError.NetworkError(e.message ?: "Network error", e)
                    delay(1_500L * (attempt + 1))
                }
            }
            return Result.failure(
                lastError ?: ListenBrainzApiError.UnknownError("ListenBrainz request failed: $operation", null),
            )
        }

        private fun mapHttpError(
            code: Int,
            remaining: String?,
            resetIn: String?,
            retryAfter: String?,
            attempt: Int,
        ): ListenBrainzApiError =
            when (code) {
                400 -> ListenBrainzApiError.InvalidInput("Invalid request parameters")
                401, 403 -> ListenBrainzApiError.InvalidToken("Invalid or unauthorized ListenBrainz token")
                404 -> ListenBrainzApiError.UserNotFound("ListenBrainz user not found")
                429 -> {
                    val waitMs =
                        ListenBrainzCursorPolicy.computeRateLimitDelayMs(
                            remainingHeader = remaining,
                            resetInSecHeader = resetIn,
                            retryAfterSecHeader = retryAfter,
                            statusCode = 429,
                            attempt = attempt,
                        )
                    ListenBrainzApiError.RateLimited(waitMs)
                }
                500, 502, 503, 504 ->
                    ListenBrainzApiError.ServiceUnavailable("ListenBrainz is temporarily unavailable ($code)")
                else -> ListenBrainzApiError.UnknownError("HTTP $code", code)
            }

        private fun toParsedListen(raw: ListenBrainzListen): ListenBrainzExportParser.ParsedListen? {
            val validTs = ListenBrainzSanitizer.sanitizeTimestampSec(raw.listenedAt) ?: return null
            val meta = raw.trackMetadata ?: return null
            val cleanTrack = ListenBrainzSanitizer.sanitizeText(meta.trackName) ?: return null
            val cleanArtist = ListenBrainzSanitizer.sanitizeText(meta.artistName) ?: return null
            val cleanAlbum = ListenBrainzSanitizer.sanitizeText(meta.releaseName)
            val info = meta.additionalInfo
            val mapping = meta.mbidMapping

            return ListenBrainzExportParser.ParsedListen(
                trackName = cleanTrack,
                artistName = cleanArtist,
                albumName = cleanAlbum,
                listenedAtSec = validTs,
                durationMs = ListenBrainzSanitizer.sanitizeDurationMs(info?.durationMs, info?.duration),
                recordingMbid =
                    ListenBrainzSanitizer.sanitizeUuid(mapping?.recordingMbid)
                        ?: ListenBrainzSanitizer.sanitizeUuid(info?.recordingMbid),
                releaseMbid =
                    ListenBrainzSanitizer.sanitizeUuid(mapping?.releaseMbid)
                        ?: ListenBrainzSanitizer.sanitizeUuid(info?.releaseMbid),
                artistMbid =
                    ListenBrainzSanitizer.sanitizeUuid(mapping?.artistMbids?.firstOrNull())
                        ?: ListenBrainzSanitizer.sanitizeUuid(mapping?.artists?.firstOrNull()?.artistMbid)
                        ?: ListenBrainzSanitizer.sanitizeUuid(info?.artistMbids?.firstOrNull()),
                spotifyTrackId = ListenBrainzSanitizer.extractSpotifyTrackId(info?.spotifyId),
                coverArtUrl = ListenBrainzSanitizer.buildCoverArtUrl(mapping?.caaReleaseMbid, mapping?.caaId),
            )
        }

        // -----------------------------------------------------------------------------------------
        // Lifecycle & Helpers
        // -----------------------------------------------------------------------------------------

        suspend fun getResumableApiImport(): ListenBrainzImportMetadata? =
            withContext(Dispatchers.IO) {
                importMetadataDao.getActiveImport()?.takeIf {
                    it.isResumable && it.importMode == ListenBrainzImportMetadata.MODE_API
                }
            }

        suspend fun discardResumableImport(id: Long) {
            withContext(Dispatchers.IO) {
                importMetadataDao.updateStatus(id, ListenBrainzImportMetadata.STATUS_CANCELLED)
            }
        }

        private fun safeErrorMessage(
            error: Throwable,
            fallback: String,
        ): String =
            when (error) {
                is ListenBrainzApiError -> error.message ?: fallback
                is IOException, is IllegalArgumentException -> {
                    val msg = error.message?.take(200)
                    if (msg.isNullOrBlank() || msg.contains("/") || msg.contains("\\") || msg.contains("SQL", ignoreCase = true)) {
                        fallback
                    } else {
                        msg
                    }
                }
                else -> fallback
            }

        fun cancelImport() {
            userCancelRequested = true
            _progress.value = ImportProgress.Idle
            clearWorkingCaches()
        }

        fun reportFailed(message: String) {
            _progress.value = ImportProgress.Failed(message, isRecoverable = true)
        }

        fun resetProgress() {
            when (_progress.value) {
                is ImportProgress.Completed,
                is ImportProgress.Failed,
                ImportProgress.Idle,
                -> _progress.value = ImportProgress.Idle
                else -> Unit
            }
        }

        private fun clearWorkingCaches() {
            activeSetKeys.clear()
            lovedTrackKeys.clear()
            lovedMbids.clear()
            trackCache.clear()
            synchronized(pendingMetadata) { pendingMetadata.clear() }
        }

        private fun getFileSize(uri: Uri): Long? =
            try {
                context.contentResolver
                    .query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
                    ?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                            if (idx >= 0 && !cursor.isNull(idx)) cursor.getLong(idx) else null
                        } else {
                            null
                        }
                    }
            } catch (_: Exception) {
                null
            }

        private fun getFileName(uri: Uri): String? =
            try {
                context.contentResolver
                    .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            if (idx >= 0) cursor.getString(idx) else null
                        } else {
                            null
                        }
                    }
            } catch (_: Exception) {
                null
            }

        private class CappedInputStream(
            stream: InputStream,
            private val maxBytes: Long,
        ) : FilterInputStream(stream) {
            private var bytesRead = 0L

            private fun check(n: Int) {
                if (n <= 0) return
                bytesRead += n
                if (bytesRead > maxBytes) {
                    throw IOException("File exceeds ${maxBytes / (1024 * 1024)}MB limit")
                }
            }

            override fun read(): Int = super.read().also { if (it >= 0) check(1) }

            override fun read(
                b: ByteArray,
                off: Int,
                len: Int,
            ): Int = super.read(b, off, len).also { check(it) }
        }
    }
