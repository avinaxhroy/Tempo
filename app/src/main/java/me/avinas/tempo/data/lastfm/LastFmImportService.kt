package me.avinas.tempo.data.lastfm

import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.room.execSQL
import androidx.room.useWriterConnection
import com.squareup.moshi.JsonDataException
import com.squareup.moshi.JsonEncodingException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import me.avinas.tempo.data.local.ArchiveTimestampCodec
import me.avinas.tempo.data.local.dao.EnrichedMetadataDao
import me.avinas.tempo.data.local.dao.LastFmImportMetadataDao
import me.avinas.tempo.data.local.dao.ListeningEventDao
import me.avinas.tempo.data.local.dao.ScrobbleArchiveDao
import me.avinas.tempo.data.local.dao.UserPreferencesDao
import me.avinas.tempo.data.local.entities.AlbumArtSource
import me.avinas.tempo.data.local.entities.EnrichedMetadata
import me.avinas.tempo.data.local.entities.EnrichmentStatus
import me.avinas.tempo.data.local.entities.LastFmImportMetadata
import me.avinas.tempo.data.local.entities.ListeningEvent
import me.avinas.tempo.data.local.entities.ScrobbleArchive
import me.avinas.tempo.data.local.entities.Track
import me.avinas.tempo.data.local.entities.UserPreferences
import me.avinas.tempo.data.remote.lastfm.LastFmApi
import me.avinas.tempo.data.remote.lastfm.LastFmApiKeyStorage
import me.avinas.tempo.data.remote.lastfm.LastFmModelSanitizer
import me.avinas.tempo.data.remote.lastfm.LastFmScrobble
import me.avinas.tempo.data.repository.ArtistLinkingService
import me.avinas.tempo.data.repository.ListeningRepository
import me.avinas.tempo.data.repository.TrackRepository
import me.avinas.tempo.data.repository.TrackResolver
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

/**
 * Service for importing listening history from Last.fm using tiered active/archive storage.
 *
 * Supports:
 * - Full API history import using drift-free backwards timestamp-cursor pagination (`to`),
 *   adaptive rate limiting, active-set caching across resumes, and periodic WAL checkpoints
 *   for 10+ year / 300K+ scrobble histories.
 * - Offline export file import (`.csv`, `.json`, `.jsonl`, `.ndjson`, `.zip`) for instant,
 *   rate-limit-free ingestion of massive multi-year exports.
 * - Incremental catch-up sync without clobbering the import UI state.
 */
@Singleton
class LastFmImportService
    @Inject
    constructor(
        @param:dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
        private val lastFmApi: LastFmApi,
        private val apiKeyStorage: LastFmApiKeyStorage,
        private val trackRepository: TrackRepository,
        private val trackResolver: TrackResolver,
        private val listeningRepository: ListeningRepository,
        private val artistLinkingService: ArtistLinkingService,
        private val enrichedMetadataDao: EnrichedMetadataDao,
        private val userPreferencesDao: UserPreferencesDao,
        private val importMetadataDao: LastFmImportMetadataDao,
        private val scrobbleArchiveDao: ScrobbleArchiveDao,
        private val listeningEventDao: ListeningEventDao,
        private val appDatabase: me.avinas.tempo.data.local.AppDatabase,
        private val statsRepository: me.avinas.tempo.data.repository.StatsRepository,
    ) {
        companion object {
            private const val TAG = "LastFmImportService"

            private const val PAGE_SIZE = 200 // Documented safe max for user.getRecentTracks
            private const val TOP_AND_LOVED_PAGE_SIZE = 1_000 // Max for getTopTracks & getLovedTracks
            private const val BASE_RATE_LIMIT_MS = 250L // ~4 req/sec (under Last.fm's 5 req/sec limit)
            private const val RATE_LIMIT_BACKOFF_MS = 5_000L
            private const val MAX_RETRY_AFTER_MS = 60_000L
            private const val MAX_RETRIES_PER_PAGE = 4
            private const val MAX_CONSECUTIVE_ERRORS = 5

            // Hard ceiling on sync pagination. Sync walks newest→oldest, so hitting the cap
            // means more history is waiting; the cursor must NOT advance until fully caught up.
            private const val SYNC_MAX_PAGES = 50

            // Hard ceiling on full-import API requests. 20k pages x 200 = 4M scrobbles,
            // well past any real Last.fm account.
            private const val MAX_IMPORT_PAGES = 20_000

            // Cap on retries for a body-level "rate limit exceeded" response per request.
            private const val MAX_RATE_LIMIT_RETRIES = 5

            // Cap on the in-memory LRU resolved-track cache.
            private const val TRACK_CACHE_MAX_ENTRIES = 20_000

            // Cap on tracked unique artists per import run.
            private const val SEEN_ARTISTS_MAX_ENTRIES = 50_000

            // SQLite auto_vacuum = INCREMENTAL. Required for PRAGMA incremental_vacuum to do anything.
            private const val AUTO_VACUUM_INCREMENTAL = 2

            // Periodic WAL checkpoint cadence during large multi-year imports.
            private const val WAL_CHECKPOINT_INTERVAL = 25_000L

            // Offline export file staging constraints.
            private const val MAX_FILE_SIZE_BYTES = 500L * 1024 * 1024 // 500 MB
            private const val STAGED_DIR_NAME = "lastfm_imports"
            private const val STAGED_FILE_PREFIX = "lfm_import_"
            private const val ACTIVE_SET_CACHE_PREFIX = "lastfm_active_set_"
            private const val STALE_STAGE_AGE_MS = 24L * 60 * 60 * 1000

            // Archive flush bounds during offline file streaming.
            private const val ARCHIVE_FLUSH_UNIQUE_TRACKS = 1_000
            private const val ARCHIVE_FLUSH_EVENTS = 5_000

            // Source identifier for imported events
            const val IMPORT_SOURCE = "fm.last.import"

            // Default values for imported events (Last.fm doesn't provide these)
            private const val DEFAULT_DURATION_MS = 210_000L // 3.5 minutes

            // An imported scrobble means the track was played, not that it was played to the
            // end. 80 matches the other importers (Spotify/YouTube) and is the documented
            // "assume a full play" value.
            private const val DEFAULT_COMPLETION_PERCENTAGE = 80

            // Replay detection threshold (same track within 5 minutes)
            private const val REPLAY_THRESHOLD_MS = 5 * 60 * 1000L

            // Batch size for active event inserts.
            private const val EVENT_BATCH_SIZE = 500

            // Batch size for enriched metadata inserts.
            private const val METADATA_BATCH_SIZE = 500

            // The "Everything" tier was removed deliberately. For 10+ year Last.fm users,
            // importing all scrobbles as active events (100K-300K rows) degrades SQLite
            // query performance and uses 150-200MB storage. Archive handles long-tail data.
            object Tiers {
                val QUICK =
                    TierConfig(
                        name = "QUICK",
                        topTracksCount = 500,
                        recentMonths = 3,
                        estimatedCoverage = 60,
                    )
                val STANDARD =
                    TierConfig(
                        name = "STANDARD",
                        topTracksCount = 1000,
                        recentMonths = 12,
                        estimatedCoverage = 85,
                    )
                val DEEP =
                    TierConfig(
                        name = "DEEP",
                        topTracksCount = 2000,
                        recentMonths = 24,
                        estimatedCoverage = 92,
                    )

                fun fromName(name: String?): TierConfig =
                    when (name?.uppercase(Locale.ROOT)) {
                        "QUICK", "LIGHTWEIGHT" -> QUICK
                        "DEEP", "COMPREHENSIVE", "EVERYTHING" -> DEEP
                        else -> STANDARD
                    }
            }
        }

        /**
         * Configuration for an import tier.
         */
        data class TierConfig(
            val name: String,
            val topTracksCount: Int,
            val recentMonths: Int,
            val estimatedCoverage: Int,
        )

        /**
         * Staged offline export file copied into app cache for WorkManager streaming
         * after the SAF picker URI permission expires.
         */
        data class StagedImportFile(
            val stagedPath: String,
            val displayName: String,
            val sizeBytes: Long,
        )

        /**
         * Progress state for UI updates (dedicated to full API / file imports, never mutated by
         * background incremental sync).
         */
        sealed class ImportProgress {
            object Idle : ImportProgress()

            data class Discovering(
                val message: String,
            ) : ImportProgress()

            data class ScanningFile(
                val message: String,
            ) : ImportProgress()

            data class Processing(
                val message: String,
            ) : ImportProgress()

            data class Importing(
                val phase: String,
                val current: Long,
                val total: Long,
                val eventsCreated: Long,
                val tracksCreated: Long,
                val archived: Long,
                val tierName: String = "",
            ) : ImportProgress()

            data class Completed(
                val result: ImportResult,
            ) : ImportProgress()

            data class Failed(
                val error: String,
                val isRecoverable: Boolean = false,
            ) : ImportProgress()

            data class RateLimited(
                val retryAfterMs: Long,
            ) : ImportProgress()
        }

        /**
         * API error types for structured retry vs fatal abort decisions.
         */
        sealed class LastFmApiError : Exception() {
            data class UserNotFound(
                override val message: String,
            ) : LastFmApiError()

            data class PrivateProfile(
                override val message: String,
            ) : LastFmApiError()

            data class InvalidApiKey(
                override val message: String,
            ) : LastFmApiError()

            data class MissingApiKey(
                override val message: String,
            ) : LastFmApiError()

            data class ProRequired(
                override val message: String,
            ) : LastFmApiError()

            data class RateLimited(
                val retryAfterMs: Long,
            ) : LastFmApiError() {
                override val message: String = "Rate limit exceeded (retry after ${retryAfterMs / 1000}s)"
            }

            data class ServiceUnavailable(
                override val message: String,
            ) : LastFmApiError()

            data class NetworkError(
                override val message: String,
                override val cause: Throwable?,
            ) : LastFmApiError()

            data class UnknownError(
                override val message: String,
                val errorCode: Int?,
            ) : LastFmApiError()

            val isFatal: Boolean
                get() =
                    this is UserNotFound ||
                        this is PrivateProfile ||
                        this is InvalidApiKey ||
                        this is MissingApiKey ||
                        this is ProRequired

            val isTransient: Boolean
                get() = this is RateLimited || this is ServiceUnavailable || this is NetworkError
        }

        /**
         * Result of user discovery phase.
         */
        data class DiscoveryResult(
            val username: String,
            val totalScrobbles: Long,
            val registeredDate: Long?,
            val latestScrobble: Long?,
            val profileImageUrl: String?,
            val topTracksCount: Int,
            val lovedTracksCount: Int,
        )

        /**
         * Result of import operation.
         */
        data class ImportResult(
            val success: Boolean,
            val eventsImported: Long,
            val tracksCreated: Long,
            val artistsCreated: Long,
            val scrobblesArchived: Long,
            val duplicatesSkipped: Long,
            val totalProcessed: Long,
            val durationSeconds: Long = 0,
            val errorMessage: String? = null,
            val skippedPages: Int = 0,
        ) {
            // Aliases for UI compatibility
            val activeSetCount: Long get() = eventsImported
            val archivedCount: Long get() = scrobblesArchived
            val isComplete: Boolean get() = skippedPages == 0

            val alreadyImported: Boolean
                get() =
                    totalProcessed > 0 &&
                        eventsImported == 0L &&
                        scrobblesArchived == 0L &&
                        duplicatesSkipped > 0

            val totalImported: Long get() = eventsImported + scrobblesArchived
        }

        /**
         * Import counters carried over from an earlier attempt of the same import.
         */
        data class ImportTotals(
            val eventsImported: Long = 0,
            val tracksCreated: Long = 0,
            val artistsCreated: Long = 0,
            val scrobblesArchived: Long = 0,
            val duplicatesSkipped: Long = 0,
            val scrobblesProcessed: Long = 0,
        ) {
            companion object {
                fun from(metadata: LastFmImportMetadata): ImportTotals =
                    ImportTotals(
                        eventsImported = metadata.eventsImported,
                        tracksCreated = metadata.tracksCreated,
                        artistsCreated = metadata.artistsCreated,
                        scrobblesArchived = metadata.scrobblesArchived,
                        duplicatesSkipped = metadata.duplicatesSkipped,
                        scrobblesProcessed = metadata.scrobblesProcessed,
                    )
            }
        }

        // Concurrency guards: prevent overlapping full imports and keep sync out of running imports
        private val importMutex = Mutex()
        private val syncMutex = Mutex()

        // Progress state flow for UI observation
        private val _progress = MutableStateFlow<ImportProgress>(ImportProgress.Idle)
        val progress: StateFlow<ImportProgress> = _progress.asStateFlow()

        // Working caches exclusively owned by the `importMutex`-guarded import run
        // (cleared only inside `finally` when idle — no synchronization wrapper overhead needed).
        private val activeSetKeys = HashSet<String>()
        private val lovedTrackKeys = HashSet<String>()
        private val knownDurations = HashMap<String, Long>()
        private val seenArtistKeys = HashSet<String>()

        // Preloaded artist + alias lookup table for bulk artist linking during an import run.
        private var bulkArtistCache: ArtistLinkingService.BulkArtistCache? = null

        // Bounded LRU cache for resolved tracks keyed by normalized "artist|title" (shared with
        // activeSetKeys / knownDurations to avoid duplicate lowercased string allocations).
        private val trackCache: LinkedHashMap<String, Track> =
            object : LinkedHashMap<String, Track>(2048, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Track>?): Boolean =
                    size > TRACK_CACHE_MAX_ENTRIES
            }

        private val pendingMetadata = ArrayList<EnrichedMetadata>(METADATA_BATCH_SIZE)

        // Adaptive rate limiter shared across requests in an import run
        private val rateLimiter = LastFmRateLimiter(baseDelayMs = BASE_RATE_LIMIT_MS)

        // Streaming export parser for offline CSV/JSON/JSONL/ZIP imports
        private val exportParser = LastFmExportParser()

        // -----------------------------------------------------------------------------------------
        // API Error Handling & Retry
        // -----------------------------------------------------------------------------------------

        /**
         * Inspect Last.fm JSON error codes (Last.fm returns errors inside HTTP 200 bodies).
         *
         * Key codes:
         * - 6: Invalid parameters / user not found
         * - 8: Operation failed (transient backend glitch)
         * - 10: Invalid API key
         * - 11: Service offline (transient)
         * - 16: Temporary error processing request (transient)
         * - 17: Login required (private profile / hidden recent tracks)
         * - 26: Suspended API key
         * - 29: Rate limit exceeded
         * - 33: Pro required for the API key owner
         */
        internal fun checkApiError(
            errorCode: Int?,
            errorMessage: String?,
        ): LastFmApiError? {
            if (errorCode == null || errorCode == 0) return null

            return when (errorCode) {
                6 -> LastFmApiError.UserNotFound(errorMessage ?: "User not found")
                8 -> LastFmApiError.ServiceUnavailable(errorMessage ?: "Last.fm operation failed (error 8)")
                10 -> LastFmApiError.InvalidApiKey("Invalid Last.fm API key. Double-check your key and try again.")
                11 -> LastFmApiError.ServiceUnavailable(errorMessage ?: "Last.fm service offline (error 11)")
                16 -> LastFmApiError.ServiceUnavailable(errorMessage ?: "Last.fm temporary error (error 16)")
                17 ->
                    LastFmApiError.PrivateProfile(
                        "Recent listening history is private on Last.fm. Disable \"Hide recent listening information\" in Last.fm Privacy Settings to import.",
                    )
                26 -> LastFmApiError.InvalidApiKey("This Last.fm API key has been suspended by Last.fm.")
                29 -> LastFmApiError.RateLimited(RATE_LIMIT_BACKOFF_MS)
                33 ->
                    LastFmApiError.ProRequired(
                        "Last.fm requires an active Last.fm Pro subscription on the account that owns this API key. Use a Pro API key or import an offline CSV/JSON export file.",
                    )
                else -> LastFmApiError.UnknownError(errorMessage ?: "Unknown Last.fm error ($errorCode)", errorCode)
            }
        }

        private fun parseErrorBody(raw: String?): Pair<Int?, String?> {
            if (raw.isNullOrBlank()) return null to null
            val parsed =
                runCatching {
                    val json = JSONObject(raw)
                    val code = if (json.has("error")) json.optInt("error", 0).takeIf { it != 0 } else null
                    val msg = json.optString("message").takeIf { it.isNotBlank() }
                    code to msg
                }.getOrNull()
            if (parsed != null && parsed.first != null) return parsed

            val regexCode = Regex(""""error"\s*:\s*(\d+)""").find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull()
            return regexCode to null
        }

        private fun <T> handleHttpError(response: retrofit2.Response<T>): LastFmApiError {
            val retryAfterSec = response.headers()["Retry-After"]?.toLongOrNull()
            val retryAfterMs =
                if (retryAfterSec != null && retryAfterSec > 0L) {
                    (retryAfterSec * 1000L).coerceAtMost(MAX_RETRY_AFTER_MS)
                } else {
                    RATE_LIMIT_BACKOFF_MS
                }

            return when (response.code()) {
                429 -> LastFmApiError.RateLimited(retryAfterMs)
                500, 502, 503, 504 ->
                    LastFmApiError.ServiceUnavailable(
                        "Last.fm service temporarily unavailable (${response.code()})",
                    )
                401 -> {
                    val raw = runCatching { response.errorBody()?.string() }.getOrNull()
                    val (code, msg) = parseErrorBody(raw)
                    if (code != null) {
                        checkApiError(code, msg) ?: LastFmApiError.InvalidApiKey("Last.fm authentication failed. Check your API key.")
                    } else {
                        LastFmApiError.InvalidApiKey("Last.fm authentication failed. Check your API key.")
                    }
                }
                403 -> {
                    val raw = runCatching { response.errorBody()?.string() }.getOrNull()
                    val (code, msg) = parseErrorBody(raw)
                    if (code != null) {
                        checkApiError(code, msg)
                            ?: LastFmApiError.InvalidApiKey(
                                "Last.fm rejected this request (HTTP 403). Make sure your API key belongs to an active Last.fm Pro account, or import a CSV/JSON export file.",
                            )
                    } else {
                        LastFmApiError.InvalidApiKey(
                            "Last.fm rejected this request (HTTP 403). Make sure your API key belongs to an active Last.fm Pro account, or import a CSV/JSON export file.",
                        )
                    }
                }
                404 -> LastFmApiError.UserNotFound("User not found")
                400 -> {
                    val raw = runCatching { response.errorBody()?.string() }.getOrNull()
                    val (code, msg) = parseErrorBody(raw)
                    if (code != null && code in setOf(6, 10, 17, 26, 33)) {
                        checkApiError(code, msg) ?: LastFmApiError.ServiceUnavailable("Last.fm returned HTTP 400")
                    } else {
                        LastFmApiError.ServiceUnavailable("Last.fm returned HTTP 400")
                    }
                }
                else -> LastFmApiError.UnknownError("HTTP error: ${response.code()}", response.code())
            }
        }

        /**
         * Execute an API call with adaptive pacing, exponential backoff, body-level error checks,
         * and immediate coroutine cancellation.
         */
        private suspend fun <T> executeWithRetry(
            operation: String,
            maxRetries: Int = MAX_RETRIES_PER_PAGE,
            emitRateLimitProgress: Boolean = true,
            extractApiError: (T) -> Pair<Int?, String?> = { null to null },
            apiCall: suspend () -> retrofit2.Response<T>,
        ): Result<T> {
            var lastError: Exception? = null
            var backoffMs = RATE_LIMIT_BACKOFF_MS

            for (attempt in 0 until maxRetries) {
                coroutineContext.ensureActive()
                val isLastAttempt = attempt == maxRetries - 1

                try {
                    val response = apiCall()

                    if (!response.isSuccessful) {
                        val httpError = handleHttpError(response)

                        if (httpError is LastFmApiError.RateLimited) {
                            rateLimiter.onRateLimited()
                            val waitMs = maxOf(backoffMs, httpError.retryAfterMs).coerceAtMost(MAX_RETRY_AFTER_MS)
                            Log.w(TAG, "$operation: HTTP 429 rate limited, attempt ${attempt + 1}/$maxRetries")
                            lastError = httpError
                            if (!isLastAttempt) {
                                if (emitRateLimitProgress) _progress.value = ImportProgress.RateLimited(waitMs)
                                delay(waitMs)
                                backoffMs = (backoffMs * 2).coerceAtMost(MAX_RETRY_AFTER_MS)
                            }
                            continue
                        }

                        if (httpError is LastFmApiError.ServiceUnavailable) {
                            rateLimiter.onTransientError()
                            Log.w(TAG, "$operation: ${httpError.message}, attempt ${attempt + 1}/$maxRetries")
                            lastError = httpError
                            if (!isLastAttempt) {
                                delay(backoffMs)
                                backoffMs = (backoffMs * 2).coerceAtMost(MAX_RETRY_AFTER_MS)
                            }
                            continue
                        }

                        // Fatal HTTP errors (401/403/404/other) fail immediately
                        return Result.failure(httpError)
                    }

                    val body = response.body()
                    if (body == null) {
                        lastError = LastFmApiError.ServiceUnavailable("Empty response body")
                        if (!isLastAttempt) {
                            delay(backoffMs)
                            backoffMs = (backoffMs * 2).coerceAtMost(MAX_RETRY_AFTER_MS)
                        }
                        continue
                    }

                    val (errCode, errMsg) = extractApiError(body)
                    val apiError = checkApiError(errCode, errMsg)
                    if (apiError != null) {
                        if (apiError.isFatal) {
                            return Result.failure(apiError)
                        }
                        if (apiError is LastFmApiError.RateLimited) {
                            rateLimiter.onRateLimited()
                            val waitMs = backoffMs.coerceAtMost(MAX_RETRY_AFTER_MS)
                            Log.w(TAG, "$operation: API error 29 rate limited, attempt ${attempt + 1}/$maxRetries")
                            lastError = apiError
                            if (!isLastAttempt) {
                                if (emitRateLimitProgress) _progress.value = ImportProgress.RateLimited(waitMs)
                                delay(waitMs)
                                backoffMs = (backoffMs * 2).coerceAtMost(MAX_RETRY_AFTER_MS)
                            }
                            continue
                        }
                        if (apiError is LastFmApiError.ServiceUnavailable) {
                            rateLimiter.onTransientError()
                            Log.w(TAG, "$operation: ${apiError.message}, attempt ${attempt + 1}/$maxRetries")
                            lastError = apiError
                            if (!isLastAttempt) {
                                delay(backoffMs)
                                backoffMs = (backoffMs * 2).coerceAtMost(MAX_RETRY_AFTER_MS)
                            }
                            continue
                        }
                        return Result.failure(apiError)
                    }

                    rateLimiter.onSuccess()
                    return Result.success(body)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: java.net.UnknownHostException) {
                    lastError = LastFmApiError.NetworkError("No internet connection", e)
                    Log.w(TAG, "$operation: No internet, attempt ${attempt + 1}/$maxRetries", e)
                    if (!isLastAttempt) {
                        delay(backoffMs)
                        backoffMs = (backoffMs * 2).coerceAtMost(MAX_RETRY_AFTER_MS)
                    }
                } catch (e: java.net.SocketTimeoutException) {
                    lastError = LastFmApiError.NetworkError("Connection timed out", e)
                    Log.w(TAG, "$operation: Timeout, attempt ${attempt + 1}/$maxRetries", e)
                    if (!isLastAttempt) {
                        delay(backoffMs)
                        backoffMs = (backoffMs * 2).coerceAtMost(MAX_RETRY_AFTER_MS)
                    }
                } catch (e: JsonDataException) {
                    lastError = LastFmApiError.ServiceUnavailable("Malformed Last.fm response: ${e.message}")
                    Log.w(TAG, "$operation: JSON data error, attempt ${attempt + 1}/$maxRetries", e)
                    if (!isLastAttempt) {
                        delay(backoffMs)
                        backoffMs = (backoffMs * 2).coerceAtMost(MAX_RETRY_AFTER_MS)
                    }
                } catch (e: JsonEncodingException) {
                    lastError = LastFmApiError.ServiceUnavailable("Truncated Last.fm JSON response: ${e.message}")
                    Log.w(TAG, "$operation: JSON encoding error, attempt ${attempt + 1}/$maxRetries", e)
                    if (!isLastAttempt) {
                        delay(backoffMs)
                        backoffMs = (backoffMs * 2).coerceAtMost(MAX_RETRY_AFTER_MS)
                    }
                } catch (e: java.io.IOException) {
                    lastError = LastFmApiError.NetworkError("Network error: ${e.message}", e)
                    Log.w(TAG, "$operation: IO error, attempt ${attempt + 1}/$maxRetries", e)
                    if (!isLastAttempt) {
                        delay(backoffMs)
                        backoffMs = (backoffMs * 2).coerceAtMost(MAX_RETRY_AFTER_MS)
                    }
                }
            }

            return Result.failure(
                lastError ?: LastFmApiError.UnknownError("Failed after $maxRetries retries", null),
            )
        }

        private fun sanitizeUsername(raw: String): String? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.length > 64) return null
            if (trimmed.any { it.isISOControl() || it == '/' || it == '?' || it == '#' || it == '&' }) return null
            return trimmed
        }

        private fun friendlyErrorMessage(
            error: Throwable,
            username: String? = null,
        ): String =
            when (error) {
                is LastFmApiError.UserNotFound ->
                    if (username != null) "User '$username' not found on Last.fm" else error.message
                is LastFmApiError.PrivateProfile -> error.message
                is LastFmApiError.InvalidApiKey -> error.message
                is LastFmApiError.MissingApiKey -> error.message
                is LastFmApiError.ProRequired -> error.message
                is LastFmApiError.NetworkError -> error.message
                is LastFmApiError.RateLimited -> "Last.fm rate limit reached, please try again shortly"
                is LastFmApiError.ServiceUnavailable -> "Last.fm is temporarily unavailable, please try again"
                else -> error.message ?: "Last.fm import failed"
            }

        // -----------------------------------------------------------------------------------------
        // Discovery
        // -----------------------------------------------------------------------------------------

        /**
         * Discover user's Last.fm account information and verify recent tracks are publicly readable.
         *
         * When [rawApiKey] is supplied, it is validated against Last.fm and saved encrypted only
         * after discovery succeeds. Otherwise the previously stored user API key is used.
         */
        suspend fun discoverUser(
            rawUsername: String,
            rawApiKey: String? = null,
        ): Result<DiscoveryResult> =
            withContext(Dispatchers.IO) {
                val username =
                    sanitizeUsername(rawUsername)
                        ?: return@withContext Result.failure(
                            LastFmApiError.UserNotFound("Please enter a valid Last.fm username"),
                        )

                val apiKey =
                    if (!rawApiKey.isNullOrBlank()) {
                        LastFmApiKeyStorage.sanitizeApiKey(rawApiKey)
                            ?: run {
                                val msg = "Please enter a valid Last.fm API key"
                                _progress.value = ImportProgress.Failed(msg, false)
                                return@withContext Result.failure(LastFmApiError.InvalidApiKey(msg))
                            }
                    } else {
                        apiKeyStorage.getApiKey()
                            ?: run {
                                val msg =
                                    "Last.fm now requires your own Last.fm Pro API key. Enter your key above or import a CSV/JSON export file."
                                _progress.value = ImportProgress.Failed(msg, false)
                                return@withContext Result.failure(LastFmApiError.MissingApiKey(msg))
                            }
                    }

                try {
                    _progress.value = ImportProgress.Discovering("Connecting to Last.fm...")

                    val userInfoResult =
                        executeWithRetry(
                            operation = "getUserInfo",
                            extractApiError = { it.error to it.message },
                        ) {
                            lastFmApi.getUserInfo(user = username, apiKey = apiKey)
                        }

                    val userInfo =
                        userInfoResult.getOrElse { error ->
                            val msg = friendlyErrorMessage(error, username)
                            val isRecoverable = error is LastFmApiError && error.isTransient
                            _progress.value = ImportProgress.Failed(msg, isRecoverable)
                            return@withContext Result.failure(error)
                        }

                    val user = userInfo.user
                    if (user == null) {
                        val msg = "User '$username' not found on Last.fm"
                        _progress.value = ImportProgress.Failed(msg, false)
                        return@withContext Result.failure(LastFmApiError.UserNotFound(msg))
                    }

                    val canonicalUsername = user.name?.trim()?.takeIf { it.isNotEmpty() } ?: username

                    _progress.value = ImportProgress.Discovering("Checking scrobble visibility...")

                    // Check getRecentTracks explicitly: Last.fm returns HTTP 200 for user.getInfo
                    // even when "Hide recent listening information" is enabled, failing with
                    // HTTP 403 / Error 17 only on user.getRecentTracks.
                    delay(rateLimiter.currentDelayMs())
                    val recentTracksResult =
                        executeWithRetry(
                            operation = "discoverRecentTracks",
                            extractApiError = { it.error to it.message },
                        ) {
                            lastFmApi.getRecentTracks(
                                user = canonicalUsername,
                                apiKey = apiKey,
                                limit = 1,
                                page = 1,
                                extended = 0,
                            )
                        }

                    val recentTracksResponse =
                        recentTracksResult.getOrElse { error ->
                            if (error is LastFmApiError && error.isFatal) {
                                val msg = friendlyErrorMessage(error, canonicalUsername)
                                _progress.value = ImportProgress.Failed(msg, false)
                                return@withContext Result.failure(error)
                            }
                            null
                        }

                    val latestScrobble =
                        recentTracksResponse
                            ?.recenttracks
                            ?.track
                            ?.firstOrNull { !it.isNowPlaying() && it.date != null }
                            ?.getTimestampMs()

                    val reportedTotalScrobbles =
                        recentTracksResponse
                            ?.recenttracks
                            ?.attr
                            ?.total
                            ?.toLongOrNull()
                            ?.takeIf { it > 0L }
                            ?: user.getPlayCountLong()
                            ?: 0L

                    _progress.value = ImportProgress.Discovering("Analyzing your listening history...")

                    // Fetch top tracks count
                    delay(rateLimiter.currentDelayMs())
                    val topTracksResult =
                        executeWithRetry(
                            operation = "discoverTopTracks",
                            extractApiError = { it.error to it.message },
                        ) {
                            lastFmApi.getTopTracks(user = canonicalUsername, apiKey = apiKey, limit = 1, page = 1)
                        }
                    val topTracksCount =
                        topTracksResult
                            .getOrNull()
                            ?.toptracks
                            ?.attr
                            ?.getTotal() ?: 0

                    // Fetch loved tracks count
                    delay(rateLimiter.currentDelayMs())
                    val lovedTracksResult =
                        executeWithRetry(
                            operation = "discoverLovedTracks",
                            extractApiError = { it.error to it.message },
                        ) {
                            lastFmApi.getLovedTracks(user = canonicalUsername, apiKey = apiKey, limit = 1, page = 1)
                        }
                    val lovedTracksCount =
                        lovedTracksResult
                            .getOrNull()
                            ?.lovedtracks
                            ?.attr
                            ?.getTotal() ?: 0

                    if (!rawApiKey.isNullOrBlank()) {
                        if (!apiKeyStorage.saveApiKey(apiKey)) {
                            val msg = "Could not store API key securely on this device."
                            _progress.value = ImportProgress.Failed(msg, false)
                            return@withContext Result.failure(LastFmApiError.InvalidApiKey(msg))
                        }
                    }

                    _progress.value = ImportProgress.Idle

                    Result.success(
                        DiscoveryResult(
                            username = canonicalUsername,
                            totalScrobbles = reportedTotalScrobbles,
                            registeredDate = user.getRegisteredTimestampMs(),
                            latestScrobble = latestScrobble,
                            profileImageUrl = user.getBestImageUrl(),
                            topTracksCount = topTracksCount,
                            lovedTracksCount = lovedTracksCount,
                        ),
                    )
                } catch (e: CancellationException) {
                    _progress.value = ImportProgress.Idle
                    throw e
                } catch (e: LastFmApiError) {
                    Log.e(TAG, "Discovery failed with API error", e)
                    _progress.value = ImportProgress.Failed(friendlyErrorMessage(e, username), e.isTransient)
                    Result.failure(e)
                } catch (e: Exception) {
                    Log.e(TAG, "Discovery failed", e)
                    _progress.value = ImportProgress.Failed(e.message ?: "Discovery failed", false)
                    Result.failure(e)
                }
            }

        /**
         * Verify that [rawApiKey] works for reading Last.fm profile data (e.g. from the Connected
         * management screen) and persist it only on success.
         */
        suspend fun verifyAndSaveApiKey(
            rawApiKey: String,
            rawUsername: String?,
        ): Result<Unit> =
            withContext(Dispatchers.IO) {
                val sanitized =
                    LastFmApiKeyStorage.sanitizeApiKey(rawApiKey)
                        ?: return@withContext Result.failure(
                            LastFmApiError.InvalidApiKey("Please enter a valid Last.fm API key"),
                        )

                val checkUser = rawUsername?.let(::sanitizeUsername) ?: "rj"
                val result =
                    executeWithRetry(
                        operation = "verifyApiKey",
                        emitRateLimitProgress = false,
                        extractApiError = { it.error to it.message },
                    ) {
                        lastFmApi.getUserInfo(user = checkUser, apiKey = sanitized)
                    }

                result.fold(
                    onSuccess = { response ->
                        if (response.user == null) {
                            return@withContext Result.failure(
                                LastFmApiError.InvalidApiKey(
                                    "Last.fm returned an unexpected response while verifying this API key.",
                                ),
                            )
                        }
                        if (!apiKeyStorage.saveApiKey(sanitized)) {
                            return@withContext Result.failure(
                                LastFmApiError.InvalidApiKey("Could not store API key securely on this device."),
                            )
                        }
                        Result.success(Unit)
                    },
                    onFailure = { error ->
                        Result.failure(error)
                    },
                )
            }

        // -----------------------------------------------------------------------------------------
        // Full API Import (Drift-Free Backwards Timestamp Cursor)
        // -----------------------------------------------------------------------------------------

        /**
         * Start or resume a full Last.fm API history import.
         */
        suspend fun startImport(
            rawUsername: String,
            tier: TierConfig,
            totalScrobbles: Long,
            resumeFrom: LastFmImportMetadata? = null,
        ): Result<ImportResult> =
            withContext(Dispatchers.IO) {
                val username =
                    sanitizeUsername(rawUsername)
                        ?: return@withContext Result.failure(
                            LastFmApiError.UserNotFound("Invalid Last.fm username"),
                        )

                val apiKey =
                    apiKeyStorage.getApiKey()
                        ?: run {
                            val msg = "Enter your Last.fm Pro API key to import, or use an offline CSV/JSON export file."
                            _progress.value = ImportProgress.Failed(msg, false)
                            return@withContext Result.failure(LastFmApiError.MissingApiKey(msg))
                        }

                if (!importMutex.tryLock()) {
                    Log.w(TAG, "An import is already running; rejecting duplicate startImport call")
                    return@withContext Result.failure(IllegalStateException("A Last.fm import is already in progress"))
                }

                // Reference instant for the whole import. On resume this stays the original start
                // so the tier's recent cutoff, pinned `to` upper bound, and final sync cursor never shift.
                val startTimeMs = resumeFrom?.importStartedAt ?: System.currentTimeMillis()
                var importId = resumeFrom?.id ?: 0L

                try {
                    clearWorkingCaches()
                    rateLimiter.reset()
                    Log.i(TAG, "Starting Last.fm import for $username with tier ${tier.name}")

                    importId =
                        if (resumeFrom != null) {
                            Log.i(
                                TAG,
                                "Resuming import ${resumeFrom.id} (earliest=${resumeFrom.earliestScrobble}, page=${resumeFrom.currentPage})",
                            )
                            importMetadataDao.updateStatus(resumeFrom.id, LastFmImportMetadata.STATUS_DISCOVERING)
                            resumeFrom.id
                        } else {
                            importMetadataDao.insert(
                                LastFmImportMetadata(
                                    lastfmUsername = username,
                                    importTier = tier.name,
                                    activeTrackThreshold = tier.topTracksCount,
                                    recentMonthsIncluded = tier.recentMonths,
                                    totalScrobblesFound = totalScrobbles,
                                    status = LastFmImportMetadata.STATUS_DISCOVERING,
                                    importStartedAt = startTimeMs,
                                ),
                            )
                        }

                    // Reuse cached active set on resume when available; otherwise fetch using limit=1000.
                    _progress.value = ImportProgress.Discovering("Building active set...")
                    val activeSetLoaded =
                        if (resumeFrom != null && loadActiveSetCache(importId)) {
                            Log.i(
                                TAG,
                                "Loaded cached active set for import $importId (${activeSetKeys.size} keys, ${knownDurations.size} durations)",
                            )
                            true
                        } else {
                            val built = buildActiveSet(username, tier, apiKey)
                            if (built.isFailure) {
                                val err = built.exceptionOrNull()!!
                                val errorMessage = friendlyErrorMessage(err, username)
                                val recoverable = err is LastFmApiError && err.isTransient
                                if (!recoverable) {
                                    importMetadataDao.markFailed(
                                        id = importId,
                                        failedAt = System.currentTimeMillis(),
                                        errorMessage = errorMessage,
                                    )
                                    deleteActiveSetCache(importId)
                                } else {
                                    // Keep IN_PROGRESS so WorkManager retries on transient errors
                                    importMetadataDao.updateStatus(importId, LastFmImportMetadata.STATUS_IN_PROGRESS)
                                }
                                _progress.value = ImportProgress.Failed(errorMessage, recoverable)
                                return@withContext Result.failure(err)
                            }
                            saveActiveSetCache(importId)
                            true
                        }

                    if (!activeSetLoaded) {
                        val errorMessage = "Failed to build active set"
                        _progress.value = ImportProgress.Failed(errorMessage, true)
                        return@withContext Result.failure(LastFmApiError.NetworkError(errorMessage, null))
                    }

                    importMetadataDao.updateStatus(importId, LastFmImportMetadata.STATUS_IN_PROGRESS)
                    bulkArtistCache = artistLinkingService.preloadBulkArtistCache()
                    val outcome =
                        importScrobbles(
                            username = username,
                            importId = importId,
                            totalScrobbles = totalScrobbles,
                            tier = tier,
                            startTimeMs = startTimeMs,
                            resumeFrom = resumeFrom,
                            apiKey = apiKey,
                        )

                    val result = outcome.result
                    if (result.success) {
                        val syncCursorSec =
                            (outcome.latestScrobbleMs?.div(1000L))
                                ?: (startTimeMs / 1000L)

                        importMetadataDao.markCompleted(
                            id = importId,
                            completedAt = System.currentTimeMillis(),
                            syncCursor = syncCursorSec,
                        )
                        deleteActiveSetCache(importId)

                        val prefs = userPreferencesDao.getSync() ?: UserPreferences()
                        userPreferencesDao.upsert(
                            prefs.copy(
                                lastfmUsername = username,
                                lastfmConnected = true,
                            ),
                        )

                        _progress.value = ImportProgress.Completed(result)
                        runPostImportOptimization()

                        if (result.tracksCreated > 0) {
                            Log.i(
                                TAG,
                                "Scheduling post-import enrichment for ${result.tracksCreated} active tracks (${result.scrobblesArchived} archived)",
                            )
                            me.avinas.tempo.worker.EnrichmentWorker.schedulePostImportEnrichment(
                                context = context,
                                tracksCreated = result.tracksCreated,
                            )
                        }

                        Result.success(result)
                    } else {
                        val errorMsg = result.errorMessage ?: "Last.fm import did not complete"
                        if (outcome.isFatal) {
                            importMetadataDao.markFailed(
                                id = importId,
                                failedAt = System.currentTimeMillis(),
                                errorMessage = errorMsg,
                            )
                            deleteActiveSetCache(importId)
                        }
                        _progress.value = ImportProgress.Failed(errorMsg, isRecoverable = !outcome.isFatal)
                        Result.failure(outcome.error ?: IllegalStateException(errorMsg))
                    }
                } catch (e: CancellationException) {
                    Log.i(TAG, "Import cancelled")
                    _progress.value = ImportProgress.Idle
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Import failed", e)
                    val msg = friendlyErrorMessage(e, username)
                    val isRecoverable = e is LastFmApiError && e.isTransient
                    if (importId > 0L && !isRecoverable) {
                        runCatching {
                            importMetadataDao.markFailed(
                                id = importId,
                                failedAt = System.currentTimeMillis(),
                                errorMessage = msg,
                            )
                        }
                        deleteActiveSetCache(importId)
                    }
                    _progress.value = ImportProgress.Failed(msg, isRecoverable = isRecoverable)
                    Result.failure(e)
                } finally {
                    clearWorkingCaches()
                    importMutex.unlock()
                }
            }

        private data class ImportLoopOutcome(
            val result: ImportResult,
            val latestScrobbleMs: Long?,
            val isFatal: Boolean = false,
            val error: Throwable? = null,
        )

        // -----------------------------------------------------------------------------------------
        // Offline Last.fm Export File Import (CSV / JSON / JSONL / ZIP)
        // -----------------------------------------------------------------------------------------

        /**
         * Copy a user-selected Last.fm export file into app cache so WorkManager can stream it
         * reliably even after the picker URI permission is revoked.
         */
        suspend fun stageImportFile(uri: Uri): Result<StagedImportFile> =
            withContext(Dispatchers.IO) {
                try {
                    cleanupStaleStagedFiles()

                    var displayName = "lastfm-export.csv"
                    var reportedSize = -1L
                    context.contentResolver.query(
                        uri,
                        arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                        null,
                        null,
                        null,
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                            if (nameIdx >= 0) cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { displayName = it }
                            if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) reportedSize = cursor.getLong(sizeIdx)
                        }
                    }

                    if (reportedSize > MAX_FILE_SIZE_BYTES) {
                        return@withContext Result.failure(
                            IllegalArgumentException("Export file is too large (max ${MAX_FILE_SIZE_BYTES / (1024 * 1024)} MB)"),
                        )
                    }

                    val ext =
                        displayName.substringAfterLast('.', "").lowercase(Locale.ROOT).takeIf {
                            it in setOf("csv", "json", "jsonl", "ndjson", "zip", "txt")
                        } ?: "csv"
                    val dir = File(context.cacheDir, STAGED_DIR_NAME).apply { mkdirs() }
                    val stagedFile = File(dir, "$STAGED_FILE_PREFIX${System.currentTimeMillis()}.$ext")

                    var copied = 0L
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(stagedFile).use { output ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                coroutineContext.ensureActive()
                                val read = input.read(buf)
                                if (read == -1) break
                                copied += read
                                if (copied > MAX_FILE_SIZE_BYTES) {
                                    stagedFile.delete()
                                    return@withContext Result.failure(
                                        IllegalArgumentException("Export file exceeds ${MAX_FILE_SIZE_BYTES / (1024 * 1024)} MB limit"),
                                    )
                                }
                                output.write(buf, 0, read)
                            }
                        }
                    } ?: return@withContext Result.failure(IllegalArgumentException("Could not open selected file"))

                    if (copied == 0L) {
                        stagedFile.delete()
                        return@withContext Result.failure(IllegalArgumentException("Selected export file is empty"))
                    }

                    Result.success(
                        StagedImportFile(
                            stagedPath = stagedFile.absolutePath,
                            displayName = displayName,
                            sizeBytes = copied,
                        ),
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to stage Last.fm export file", e)
                    Result.failure(e)
                }
            }

        fun deleteStagedImportFile(stagedFilePath: String?) {
            if (stagedFilePath.isNullOrBlank()) return
            runCatching {
                val stagedDir = File(context.cacheDir, STAGED_DIR_NAME).canonicalFile
                val target = File(stagedFilePath).canonicalFile
                if (target.path.startsWith(stagedDir.path) && target.exists()) {
                    target.delete()
                }
            }
        }

        private fun cleanupStaleStagedFiles() {
            runCatching {
                val dir = File(context.cacheDir, STAGED_DIR_NAME)
                if (!dir.exists()) return
                val cutoff = System.currentTimeMillis() - STALE_STAGE_AGE_MS
                dir.listFiles()?.forEach { file ->
                    if (file.lastModified() < cutoff) file.delete()
                }
            }
        }

        /**
         * Stream-import an offline Last.fm export file (`.csv`, `.json`, `.jsonl`, `.ndjson`, `.zip`).
         * Ideal for 10+ year / 300K–1M+ scrobble histories with zero API rate limits.
         */
        suspend fun startFileImport(
            stagedFilePath: String,
            displayName: String,
            tier: TierConfig,
        ): Result<ImportResult> =
            withContext(Dispatchers.IO) {
                if (!importMutex.tryLock()) {
                    return@withContext Result.failure(IllegalStateException("A Last.fm import is already in progress"))
                }

                val startMs = System.currentTimeMillis()
                var importId = 0L

                try {
                    clearWorkingCaches()
                    val file = File(stagedFilePath)
                    if (!file.exists() || !file.canRead()) {
                        val msg = "Export file could not be read"
                        _progress.value = ImportProgress.Failed(msg, isRecoverable = false)
                        return@withContext Result.failure(IllegalArgumentException(msg))
                    }

                    _progress.value = ImportProgress.ScanningFile("Scanning $displayName...")
                    val scan =
                        exportParser.scanFileSuspend(
                            file = file,
                            maxTopTracks = tier.topTracksCount,
                            nowMs = startMs,
                            cancellationCheck = { coroutineContext.ensureActive() },
                        )

                    if (scan.totalScrobbles == 0L) {
                        val msg = "No valid Last.fm scrobbles found in $displayName"
                        _progress.value = ImportProgress.Failed(msg, isRecoverable = false)
                        return@withContext Result.failure(IllegalArgumentException(msg))
                    }

                    activeSetKeys.addAll(scan.topTrackKeysByPlayCount)
                    bulkArtistCache = artistLinkingService.preloadBulkArtistCache()

                    val existingUsername = userPreferencesDao.getSync()?.lastfmUsername
                    val recordUsername = existingUsername ?: "file:$displayName"
                    importId =
                        importMetadataDao.insert(
                            LastFmImportMetadata(
                                lastfmUsername = recordUsername,
                                importTier = tier.name,
                                activeTrackThreshold = tier.topTracksCount,
                                recentMonthsIncluded = tier.recentMonths,
                                totalScrobblesFound = scan.totalScrobbles,
                                earliestScrobble = scan.earliestTimestampSec?.times(1000L),
                                latestScrobble = scan.latestTimestampSec?.times(1000L),
                                status = LastFmImportMetadata.STATUS_IN_PROGRESS,
                                importStartedAt = startMs,
                            ),
                        )

                    val recentCutoffMs =
                        if (tier.recentMonths < Int.MAX_VALUE) {
                            startMs - (tier.recentMonths.toLong() * 30L * 24L * 60L * 60L * 1000L)
                        } else {
                            0L
                        }

                    var eventsImported = 0L
                    var tracksCreated = 0L
                    var artistsCreated = 0L
                    var scrobblesArchived = 0L
                    var duplicatesSkipped = 0L
                    var scrobblesProcessed = 0L
                    var lastCheckpointProcessed = 0L
                    var lastProgressEmitMs = 0L

                    val activeEventsBatch = ArrayList<ListeningEvent>(EVENT_BATCH_SIZE)
                    val knownEmptyTrackIds = HashSet<Long>(EVENT_BATCH_SIZE)
                    val replayIndex = BatchReplayIndex()
                    val archiveBatch = HashMap<String, ArchivePendingTrack>(ARCHIVE_FLUSH_UNIQUE_TRACKS)
                    var archiveBatchEvents = 0

                    suspend fun flushActive() {
                        if (activeEventsBatch.isEmpty()) return
                        val batchResult = listeningEventDao.insertAllBatchedWithDedup(activeEventsBatch, knownEmptyTrackIds)
                        eventsImported += batchResult.inserted
                        duplicatesSkipped += batchResult.skipped
                        activeEventsBatch.clear()
                        knownEmptyTrackIds.clear()
                        replayIndex.clear()
                    }

                    suspend fun flushArchive() {
                        if (archiveBatch.isEmpty()) return
                        val stats = saveArchiveBatch(archiveBatch, importId)
                        scrobblesArchived += stats.newTimestamps
                        duplicatesSkipped += stats.duplicateTimestamps
                        archiveBatch.clear()
                        archiveBatchEvents = 0
                    }

                    suspend fun processChunk(chunk: List<LastFmExportParser.ParsedScrobble>) {
                        for (item in chunk) {
                            coroutineContext.ensureActive()
                            val timestampMs = item.timestampSec * 1000L
                            val normalizedKey = LastFmModelSanitizer.normalizedKey(item.artistName, item.trackTitle)
                            scrobblesProcessed++

                            val shouldBeActive =
                                activeSetKeys.contains(normalizedKey) ||
                                    timestampMs >= recentCutoffMs

                            if (shouldBeActive) {
                                val prep =
                                    prepareParsedScrobbleForActive(
                                        normalizedKey = normalizedKey,
                                        trackTitle = item.trackTitle,
                                        artistName = item.artistName,
                                        albumName = item.albumName,
                                        albumArtUrl = item.albumArtUrl,
                                        trackMbid = item.trackMbid,
                                        artistMbid = item.artistMbid,
                                        albumMbid = item.albumMbid,
                                        timestampMs = timestampMs,
                                        replayIndex = replayIndex,
                                    )
                                if (prep is ScrobblePrepareResult.Ready) {
                                    activeEventsBatch.add(prep.event)
                                    replayIndex.record(prep.event.track_id, timestampMs)
                                    if (prep.newTrack) {
                                        tracksCreated++
                                        knownEmptyTrackIds.add(prep.event.track_id)
                                    }
                                    if (prep.newArtist) artistsCreated++
                                }

                                if (activeEventsBatch.size >= EVENT_BATCH_SIZE) {
                                    flushActive()
                                }
                            } else {
                                val pending =
                                    archiveBatch.getOrPut(normalizedKey) {
                                        ArchivePendingTrack(
                                            trackTitle = item.trackTitle,
                                            artistName = item.artistName,
                                            albumName = item.albumName,
                                            musicbrainzId = item.trackMbid,
                                            albumArtUrl = item.albumArtUrl,
                                            wasLoved = false,
                                            timestamps = CompactLongList(4),
                                        )
                                    }
                                pending.timestamps.add(timestampMs)
                                archiveBatchEvents++

                                if (archiveBatch.size >= ARCHIVE_FLUSH_UNIQUE_TRACKS ||
                                    archiveBatchEvents >= ARCHIVE_FLUSH_EVENTS
                                ) {
                                    flushArchive()
                                }
                            }
                        }

                        if (scrobblesProcessed - lastCheckpointProcessed >= WAL_CHECKPOINT_INTERVAL) {
                            flushActive()
                            flushArchive()
                            flushPendingMetadata()
                            checkpointWalSilently()
                            lastCheckpointProcessed = scrobblesProcessed
                        }

                        val nowMs = System.currentTimeMillis()
                        if (nowMs - lastProgressEmitMs >= 250L) {
                            lastProgressEmitMs = nowMs
                            _progress.value =
                                ImportProgress.Importing(
                                    phase = "Importing from $displayName",
                                    current = scrobblesProcessed,
                                    total = maxOf(scan.totalScrobbles, scrobblesProcessed),
                                    eventsCreated = eventsImported,
                                    tracksCreated = tracksCreated,
                                    archived = scrobblesArchived,
                                    tierName = tier.name,
                                )
                        }
                    }

                    // Stream directly in bounded chunks on this IO coroutine (zero extra threads or channels)
                    exportParser.streamFileChunks(
                        file = file,
                        chunkSize = EVENT_BATCH_SIZE,
                        nowMs = startMs,
                        cancellationCheck = { coroutineContext.ensureActive() },
                    ) { chunk ->
                        processChunk(chunk)
                    }

                    flushActive()
                    flushArchive()
                    flushPendingMetadata()

                    val durationSeconds = ((System.currentTimeMillis() - startMs) / 1000L).coerceAtLeast(1L)
                    importMetadataDao.updateResults(
                        id = importId,
                        eventsImported = eventsImported,
                        tracksCreated = tracksCreated,
                        artistsCreated = artistsCreated,
                        scrobblesArchived = scrobblesArchived,
                        duplicatesSkipped = duplicatesSkipped,
                    )
                    importMetadataDao.markCompleted(
                        id = importId,
                        completedAt = System.currentTimeMillis(),
                        syncCursor = scan.latestTimestampSec,
                    )

                    val result =
                        ImportResult(
                            success = true,
                            eventsImported = eventsImported,
                            tracksCreated = tracksCreated,
                            artistsCreated = artistsCreated,
                            scrobblesArchived = scrobblesArchived,
                            duplicatesSkipped = duplicatesSkipped,
                            totalProcessed = scrobblesProcessed,
                            durationSeconds = durationSeconds,
                        )

                    _progress.value = ImportProgress.Completed(result)
                    runPostImportOptimization()

                    if (tracksCreated > 0) {
                        me.avinas.tempo.worker.EnrichmentWorker.schedulePostImportEnrichment(
                            context = context,
                            tracksCreated = tracksCreated,
                        )
                    }

                    Result.success(result)
                } catch (e: CancellationException) {
                    if (importId > 0L) {
                        runCatching {
                            importMetadataDao.markCancelled(importId, System.currentTimeMillis())
                        }
                    }
                    _progress.value = ImportProgress.Idle
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "File import failed", e)
                    val msg = e.message ?: "Failed to import Last.fm export file"
                    if (importId > 0L) {
                        runCatching {
                            importMetadataDao.markFailed(importId, System.currentTimeMillis(), msg)
                        }
                    }
                    _progress.value = ImportProgress.Failed(msg, isRecoverable = false)
                    Result.failure(e)
                } finally {
                    deleteStagedImportFile(stagedFilePath)
                    clearWorkingCaches()
                    importMutex.unlock()
                }
            }

        // -----------------------------------------------------------------------------------------
        // Incremental Sync (Isolated from Import Progress & Watermark-Safe)
        // -----------------------------------------------------------------------------------------

        /**
         * Sync new scrobbles since the last completed import for the currently connected user.
         *
         * Does NOT mutate [_progress] so background or manual sync never hijacks the full-import UI.
         */
        suspend fun syncNewScrobbles(): Result<Int> =
            withContext(Dispatchers.IO) {
                val apiKey =
                    apiKeyStorage.getApiKey()
                        ?: return@withContext Result.failure(
                            LastFmApiError.MissingApiKey(
                                "Last.fm now requires your own Last.fm Pro API key to sync. Add your API key above.",
                            ),
                        )

                if (importMutex.isLocked) {
                    Log.d(TAG, "Skipping incremental sync while full Last.fm import is running")
                    return@withContext Result.success(0)
                }
                if (!syncMutex.tryLock()) {
                    Log.d(TAG, "Incremental sync already running, skipping overlapping trigger")
                    return@withContext Result.success(0)
                }

                try {
                    val prefs = userPreferencesDao.getSync()
                    val connectedUsername = prefs?.lastfmUsername?.trim()?.takeIf { it.isNotEmpty() }

                    val lastImport =
                        if (connectedUsername != null) {
                            importMetadataDao.getLatestCompletedForUsername(connectedUsername)
                        } else {
                            importMetadataDao.getLatestCompleted()
                        }

                    if (lastImport == null) {
                        Log.w(TAG, "No completed import found for '${connectedUsername ?: "any"}', cannot sync")
                        return@withContext Result.failure(IllegalStateException("No completed import found"))
                    }

                    val username = lastImport.lastfmUsername
                    val syncCursor =
                        lastImport.lastSyncCursor
                            ?: lastImport.importCompletedAt?.let { it / 1000L }
                            ?: 0L

                    Log.i(TAG, "Syncing scrobbles for $username since ${java.util.Date(syncCursor * 1000L)}")

                    var newScrobbles = 0
                    var page = 1
                    var hasMore = true
                    var skippedPages = 0
                    var minProcessedMs = Long.MAX_VALUE
                    var maxProcessedMs = Long.MIN_VALUE
                    var processedAny = false
                    val syncTrackCache =
                        object : LinkedHashMap<String, Track>(512, 0.75f, true) {
                            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Track>?): Boolean =
                                size > TRACK_CACHE_MAX_ENTRIES
                        }
                    val syncMetadataBatch = ArrayList<EnrichedMetadata>(METADATA_BATCH_SIZE)
                    val syncArtistCache = artistLinkingService.preloadBulkArtistCache()

                    // Pin upper bound so newly arriving scrobbles during sync don't shift pages
                    val syncUpperBoundSec = System.currentTimeMillis() / 1000L + 60L

                    while (hasMore && page <= SYNC_MAX_PAGES) {
                        coroutineContext.ensureActive()

                        val apiResult =
                            executeWithRetry(
                                operation = "syncNewScrobbles page $page",
                                emitRateLimitProgress = false,
                                extractApiError = { it.error to it.message },
                            ) {
                                lastFmApi.getRecentTracks(
                                    user = username,
                                    apiKey = apiKey,
                                    limit = PAGE_SIZE,
                                    page = page,
                                    extended = 0,
                                    from = syncCursor,
                                    to = syncUpperBoundSec,
                                )
                            }

                        val response =
                            apiResult.getOrElse { error ->
                                Log.e(TAG, "Failed to fetch sync page $page", error)
                                if (error is LastFmApiError && error.isFatal) {
                                    return@withContext Result.failure(error)
                                }
                                skippedPages++
                                break
                            }

                        val recentTracks = response.recenttracks
                        val scrobbles = recentTracks?.track ?: emptyList()

                        if (scrobbles.isEmpty()) {
                            hasMore = false
                            break
                        }

                        val eventsToInsert = ArrayList<ListeningEvent>(scrobbles.size)
                        val knownEmptyIds = HashSet<Long>()
                        val syncReplayIndex = BatchReplayIndex()

                        for (scrobble in scrobbles) {
                            if (scrobble.isNowPlaying()) continue

                            val timestamp = scrobble.getTimestampMs() ?: continue
                            val artistName = scrobble.artist?.getArtistName() ?: continue
                            val trackTitle = scrobble.name?.trim()?.takeIf { it.isNotEmpty() } ?: continue

                            processedAny = true
                            if (timestamp < minProcessedMs) minProcessedMs = timestamp
                            if (timestamp > maxProcessedMs) maxProcessedMs = timestamp

                            val cacheKey = LastFmModelSanitizer.normalizedKey(artistName, trackTitle)
                            var track = syncTrackCache[cacheKey]
                            if (track == null) {
                                val resolution =
                                    trackResolver.resolve(
                                        TrackResolver.Query(
                                            title = trackTitle,
                                            artist = artistName,
                                            album = scrobble.getCleanAlbumName(),
                                            albumArtUrl = scrobble.getBestImageUrl(),
                                            musicbrainzId = scrobble.getCleanMbid(),
                                        ),
                                    )
                                track = resolution.track
                                if (resolution.isNewTrack) {
                                    knownEmptyIds.add(track.id)
                                    track = linkArtistsBulkSafely(track, syncArtistCache)
                                    syncMetadataBatch.add(buildEnrichedMetadata(track, scrobble))
                                }
                                syncTrackCache[cacheKey] = track
                            }
                            val trackId = track.id
                            val knownDurationMs = track.duration?.takeIf { it > 0L }
                            val playDurationMs = knownDurationMs ?: DEFAULT_DURATION_MS

                            val isReplay = syncReplayIndex.isReplay(trackId, timestamp, REPLAY_THRESHOLD_MS)
                            syncReplayIndex.record(trackId, timestamp)

                            eventsToInsert.add(
                                ListeningEvent(
                                    track_id = trackId,
                                    timestamp = timestamp,
                                    playDuration = playDurationMs,
                                    completionPercentage = DEFAULT_COMPLETION_PERCENTAGE,
                                    source = IMPORT_SOURCE,
                                    wasSkipped = false,
                                    isReplay = isReplay,
                                    estimatedDurationMs = knownDurationMs,
                                    endTimestamp = knownDurationMs?.let { timestamp + it },
                                ),
                            )
                        }

                        if (eventsToInsert.isNotEmpty()) {
                            val insertResult = listeningEventDao.insertAllBatchedWithDedup(eventsToInsert, knownEmptyIds)
                            newScrobbles += insertResult.inserted
                            Log.d(
                                TAG,
                                "Sync page $page: inserted ${insertResult.inserted}, skipped ${insertResult.skipped}, replaced ${insertResult.replaced}",
                            )
                        }

                        if (syncMetadataBatch.size >= METADATA_BATCH_SIZE) {
                            runCatching { enrichedMetadataDao.upsertAllFromAutomaticEnrichment(syncMetadataBatch.toList()) }
                            syncMetadataBatch.clear()
                        }

                        val totalPages = recentTracks?.attr?.getTotalPages() ?: 1
                        hasMore = page < totalPages
                        page++

                        if (hasMore) delay(rateLimiter.currentDelayMs())
                    }

                    if (syncMetadataBatch.isNotEmpty()) {
                        runCatching { enrichedMetadataDao.upsertAllFromAutomaticEnrichment(syncMetadataBatch.toList()) }
                        syncMetadataBatch.clear()
                    }

                    if (page > SYNC_MAX_PAGES && hasMore) {
                        Log.w(TAG, "Sync stopped at the $SYNC_MAX_PAGES page cap with more history pending")
                    }

                    val now = System.currentTimeMillis()
                    if (processedAny) {
                        val fullyScanned = !hasMore && skippedPages == 0
                        val newCursor =
                            SyncWatermark.nextCursor(
                                currentCursor = syncCursor,
                                minProcessedMs = minProcessedMs,
                                maxProcessedMs = maxProcessedMs,
                                fullyScanned = fullyScanned,
                            )
                        if (newCursor > syncCursor) {
                            importMetadataDao.updateSyncCursor(id = lastImport.id, cursor = newCursor, timestamp = now)
                            Log.i(TAG, "Sync cursor advanced $syncCursor -> $newCursor (fullyScanned=$fullyScanned)")
                        } else if (fullyScanned) {
                            importMetadataDao.updateSyncCursor(id = lastImport.id, cursor = syncCursor, timestamp = now)
                        }
                    } else if (skippedPages == 0) {
                        importMetadataDao.updateSyncCursor(id = lastImport.id, cursor = syncCursor, timestamp = now)
                    }

                    if (newScrobbles > 0) {
                        statsRepository.invalidateCache()
                    }

                    Log.i(TAG, "Sync complete: $newScrobbles new scrobbles imported (skippedPages=$skippedPages)")
                    Result.success(newScrobbles)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Sync failed", e)
                    Result.failure(e)
                } finally {
                    syncMutex.unlock()
                }
            }

        // -----------------------------------------------------------------------------------------
        // Active Set Building & Disk Cache
        // -----------------------------------------------------------------------------------------

        private suspend fun buildActiveSet(
            username: String,
            tier: TierConfig,
            apiKey: String,
        ): Result<Unit> {
            activeSetKeys.clear()
            lovedTrackKeys.clear()
            knownDurations.clear()

            // 1. Fetch loved tracks (limit = 1000 — 5x fewer requests than limit = 200)
            _progress.value = ImportProgress.Discovering("Fetching loved tracks...")
            var lovedPage = 1
            var lovedTracksProcessed = false

            do {
                coroutineContext.ensureActive()
                val result =
                    executeWithRetry(
                        operation = "getLovedTracks page $lovedPage",
                        extractApiError = { it.error to it.message },
                    ) {
                        lastFmApi.getLovedTracks(
                            user = username,
                            apiKey = apiKey,
                            limit = TOP_AND_LOVED_PAGE_SIZE,
                            page = lovedPage,
                        )
                    }

                val response =
                    result.getOrElse { error ->
                        Log.e(TAG, "Failed to fetch loved tracks page $lovedPage", error)
                        if (error is LastFmApiError && error.isFatal) {
                            return Result.failure(error)
                        }
                        if (lovedTracksProcessed) {
                            Log.w(TAG, "Continuing with ${lovedTrackKeys.size} loved tracks from ${lovedPage - 1} pages")
                            break
                        }
                        if (error is LastFmApiError && error.isTransient) {
                            return Result.failure(error)
                        }
                        break
                    }

                val tracks = response.lovedtracks?.track ?: break
                tracks.forEach { track ->
                    val artist = track.artist?.getArtistName()
                    val title = track.name?.trim()?.takeIf { it.isNotEmpty() }
                    if (artist != null && title != null) {
                        val key = track.getNormalizedKey()
                        lovedTrackKeys.add(key)
                        activeSetKeys.add(key)
                    }
                }
                lovedTracksProcessed = true

                val totalPages = response.lovedtracks?.attr?.getTotalPages() ?: 0
                lovedPage++
                if (lovedPage <= totalPages) delay(rateLimiter.currentDelayMs())
            } while (lovedPage <= totalPages && lovedPage <= MAX_IMPORT_PAGES)

            Log.i(TAG, "Added ${lovedTrackKeys.size} loved tracks to active set")

            if (tier.topTracksCount >= Int.MAX_VALUE) {
                return Result.success(Unit)
            }

            // 2. Fetch top tracks (limit = 1000)
            _progress.value = ImportProgress.Discovering("Fetching top tracks...")
            var topPage = 1
            var topTracksFromApi = 0
            var topTracksProcessed = false
            var cumulativePlayCount = 0L

            do {
                coroutineContext.ensureActive()
                val currentUniqueTopTracks = activeSetKeys.size - lovedTrackKeys.size
                if (currentUniqueTopTracks >= tier.topTracksCount) {
                    break
                }

                val result =
                    executeWithRetry(
                        operation = "getTopTracks page $topPage",
                        extractApiError = { it.error to it.message },
                    ) {
                        lastFmApi.getTopTracks(
                            user = username,
                            apiKey = apiKey,
                            limit = TOP_AND_LOVED_PAGE_SIZE,
                            page = topPage,
                        )
                    }

                val response =
                    result.getOrElse { error ->
                        Log.e(TAG, "Failed to fetch top tracks page $topPage", error)
                        if (error is LastFmApiError && error.isFatal) {
                            return Result.failure(error)
                        }
                        if (topTracksProcessed) {
                            Log.w(TAG, "Continuing with ${activeSetKeys.size} tracks from ${topPage - 1} pages")
                            break
                        }
                        if (error is LastFmApiError && error.isTransient) {
                            return Result.failure(error)
                        }
                        break
                    }

                val tracks = response.toptracks?.track ?: break
                tracks.forEach { track ->
                    val name = track.name?.trim()?.takeIf { it.isNotEmpty() }
                    val artist = track.artist?.getArtistName()
                    if (name != null && artist != null) {
                        val key = LastFmModelSanitizer.normalizedKey(artist, name)
                        activeSetKeys.add(key)
                        cumulativePlayCount += track.getPlayCountInt()
                        topTracksFromApi++
                        val durationMs = track.getDurationMs()
                        if (durationMs != null && durationMs > 0L) {
                            knownDurations[key] = durationMs
                        }
                    }
                }
                topTracksProcessed = true

                val totalPages = response.toptracks?.attr?.getTotalPages() ?: 0
                topPage++

                val uniqueTopTracks = activeSetKeys.size - lovedTrackKeys.size
                if (uniqueTopTracks >= tier.topTracksCount) {
                    break
                }

                if (topPage <= totalPages) delay(rateLimiter.currentDelayMs())
            } while (topPage <= totalPages && topPage <= MAX_IMPORT_PAGES)

            val uniqueTopTracks = activeSetKeys.size - lovedTrackKeys.size
            Log.i(
                TAG,
                "Active set ready: ${activeSetKeys.size} tracks (${lovedTrackKeys.size} loved + $uniqueTopTracks top, $cumulativePlayCount plays, ${knownDurations.size} durations)",
            )
            return Result.success(Unit)
        }

        private fun activeSetCacheFile(importId: Long): File =
            File(context.cacheDir, "$ACTIVE_SET_CACHE_PREFIX$importId.txt")

        private fun saveActiveSetCache(importId: Long) {
            if (importId <= 0L) return
            runCatching {
                activeSetCacheFile(importId).bufferedWriter(Charsets.UTF_8).use { writer ->
                    for (k in lovedTrackKeys) {
                        writer.write("L\t")
                        writer.write(k.replace('\n', ' ').replace('\r', ' '))
                        writer.newLine()
                    }
                    for (k in activeSetKeys) {
                        if (k !in lovedTrackKeys) {
                            writer.write("A\t")
                            writer.write(k.replace('\n', ' ').replace('\r', ' '))
                            writer.newLine()
                        }
                    }
                    for ((k, dur) in knownDurations) {
                        writer.write("D\t")
                        writer.write(dur.toString())
                        writer.write("\t")
                        writer.write(k.replace('\n', ' ').replace('\r', ' '))
                        writer.newLine()
                    }
                }
            }.onFailure { e ->
                Log.w(TAG, "Failed to persist active set cache for import $importId", e)
            }
        }

        private fun loadActiveSetCache(importId: Long): Boolean {
            if (importId <= 0L) return false
            val file = activeSetCacheFile(importId)
            if (!file.exists() || !file.canRead()) return false
            return runCatching {
                activeSetKeys.clear()
                lovedTrackKeys.clear()
                knownDurations.clear()
                file.bufferedReader(Charsets.UTF_8).useLines { lines ->
                    for (line in lines) {
                        when {
                            line.startsWith("L\t") -> {
                                val k = line.substring(2)
                                lovedTrackKeys.add(k)
                                activeSetKeys.add(k)
                            }
                            line.startsWith("A\t") -> {
                                activeSetKeys.add(line.substring(2))
                            }
                            line.startsWith("D\t") -> {
                                val rest = line.substring(2)
                                val tab = rest.indexOf('\t')
                                if (tab > 0) {
                                    val dur = rest.substring(0, tab).toLongOrNull()
                                    val k = rest.substring(tab + 1)
                                    if (dur != null && dur > 0L) knownDurations[k] = dur
                                }
                            }
                        }
                    }
                }
                true
            }.getOrDefault(false)
        }

        private fun deleteActiveSetCache(importId: Long) {
            if (importId <= 0L) return
            runCatching {
                val f = activeSetCacheFile(importId)
                if (f.exists()) f.delete()
            }
        }

        // -----------------------------------------------------------------------------------------
        // Main Scrobble Walk (Timestamp-Cursor Pagination)
        // -----------------------------------------------------------------------------------------

        private suspend fun importScrobbles(
            username: String,
            importId: Long,
            totalScrobbles: Long,
            tier: TierConfig,
            startTimeMs: Long,
            resumeFrom: LastFmImportMetadata?,
            apiKey: String,
        ): ImportLoopOutcome {
            val resumeTotals = resumeFrom?.let { ImportTotals.from(it) } ?: ImportTotals()
            var eventsImported = resumeTotals.eventsImported
            var tracksCreated = resumeTotals.tracksCreated
            var artistsCreated = resumeTotals.artistsCreated
            var scrobblesArchived = resumeTotals.scrobblesArchived
            var duplicatesSkipped = resumeTotals.duplicatesSkipped
            var scrobblesProcessed = resumeTotals.scrobblesProcessed
            var skippedPages = 0
            var pagesFetched = resumeFrom?.currentPage?.coerceAtLeast(0) ?: 0
            var earliestScrobbleMs: Long? = resumeFrom?.earliestScrobble
            var latestScrobbleMs: Long? = resumeFrom?.latestScrobble
            var lastCheckpointProcessed = scrobblesProcessed

            val attemptStartMs = System.currentTimeMillis()
            val archiveBatch = HashMap<String, ArchivePendingTrack>(256)
            val activeEventsBatch = ArrayList<ListeningEvent>(EVENT_BATCH_SIZE)
            val knownEmptyTrackIds = HashSet<Long>(EVENT_BATCH_SIZE)
            val replayIndex = BatchReplayIndex()

            val recentCutoffMs =
                if (tier.recentMonths < Int.MAX_VALUE) {
                    startTimeMs - (tier.recentMonths.toLong() * 30L * 24L * 60L * 60L * 1000L)
                } else {
                    0L
                }

            val pinnedUpperBoundSec = (startTimeMs / 1000L).coerceAtLeast(2L)
            var cursor = LastFmBackwardCursor.initial(pinnedUpperBoundSec, resumeFrom)
            var restartedAfterEmptyLegacyResume = false
            var consecutiveErrors = 0

            while (pagesFetched < MAX_IMPORT_PAGES) {
                coroutineContext.ensureActive()

                val result =
                    executeWithRetry(
                        operation = "getRecentTracks to=${cursor.toSec} page=${cursor.page}",
                        extractApiError = { it.error to it.message },
                    ) {
                        lastFmApi.getRecentTracks(
                            user = username,
                            apiKey = apiKey,
                            limit = PAGE_SIZE,
                            page = cursor.page,
                            extended = 0,
                            to = cursor.toSec,
                        )
                    }

                val response =
                    result.getOrElse { error ->
                        if (error is LastFmApiError && error.isFatal) {
                            Log.e(TAG, "Fatal Last.fm API error at cursor=$cursor: ${error.message}")
                            return ImportLoopOutcome(
                                result =
                                    ImportResult(
                                        success = false,
                                        eventsImported = eventsImported,
                                        tracksCreated = tracksCreated,
                                        artistsCreated = artistsCreated,
                                        scrobblesArchived = scrobblesArchived,
                                        duplicatesSkipped = duplicatesSkipped,
                                        totalProcessed = scrobblesProcessed,
                                        durationSeconds = (System.currentTimeMillis() - attemptStartMs) / 1000L,
                                        skippedPages = skippedPages,
                                        errorMessage = friendlyErrorMessage(error, username),
                                    ),
                                latestScrobbleMs = latestScrobbleMs,
                                isFatal = true,
                                error = error,
                            )
                        }

                        consecutiveErrors++
                        Log.w(TAG, "Transient failure at cursor=$cursor ($consecutiveErrors/$MAX_CONSECUTIVE_ERRORS)", error)

                        if (consecutiveErrors >= MAX_CONSECUTIVE_ERRORS) {
                            return ImportLoopOutcome(
                                result =
                                    ImportResult(
                                        success = false,
                                        eventsImported = eventsImported,
                                        tracksCreated = tracksCreated,
                                        artistsCreated = artistsCreated,
                                        scrobblesArchived = scrobblesArchived,
                                        duplicatesSkipped = duplicatesSkipped,
                                        totalProcessed = scrobblesProcessed,
                                        durationSeconds = (System.currentTimeMillis() - attemptStartMs) / 1000L,
                                        skippedPages = skippedPages,
                                        errorMessage = friendlyErrorMessage(error, username),
                                    ),
                                latestScrobbleMs = latestScrobbleMs,
                                isFatal = false,
                                error = error,
                            )
                        }

                        // Retry the exact same cursor so no window of history is silently skipped.
                        delay((RATE_LIMIT_BACKOFF_MS * consecutiveErrors).coerceAtMost(MAX_RETRY_AFTER_MS))
                        continue
                    }

                consecutiveErrors = 0
                pagesFetched++

                val recentTracks = response.recenttracks
                val scrobbles = recentTracks?.track ?: emptyList()
                val totalPagesForWindow = recentTracks?.attr?.getTotalPages() ?: 0

                if (scrobbles.isEmpty() &&
                    !restartedAfterEmptyLegacyResume &&
                    ImportResumePage.isPastEnd(requestedPage = cursor.page, reportedLastPage = totalPagesForWindow)
                ) {
                    Log.w(TAG, "Legacy resume page ${cursor.page} past end ($totalPagesForWindow); restarting from page 1")
                    restartedAfterEmptyLegacyResume = true
                    cursor = cursor.copy(page = 1)
                    delay(rateLimiter.currentDelayMs())
                    continue
                }

                if (scrobbles.isEmpty()) {
                    break
                }

                val pageTimestampsSec = ArrayList<Long>(scrobbles.size)

                for (scrobble in scrobbles) {
                    if (scrobble.isNowPlaying()) continue

                    val timestampSec = scrobble.getTimestampSec() ?: continue
                    val timestampMs = timestampSec * 1000L
                    pageTimestampsSec.add(timestampSec)

                    val trackTitle = scrobble.name?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                    val artistName = scrobble.artist?.getArtistName() ?: continue

                    if (earliestScrobbleMs == null || timestampMs < earliestScrobbleMs!!) {
                        earliestScrobbleMs = timestampMs
                    }
                    if (latestScrobbleMs == null || timestampMs > latestScrobbleMs!!) {
                        latestScrobbleMs = timestampMs
                    }

                    val normalizedKey = LastFmModelSanitizer.normalizedKey(artistName, trackTitle)
                    scrobblesProcessed++

                    val isInActiveSet = activeSetKeys.contains(normalizedKey)
                    val isRecent = timestampMs >= recentCutoffMs
                    val shouldBeActive = isInActiveSet || isRecent || tier.name == "EVERYTHING"

                    if (shouldBeActive) {
                        val prep = prepareScrobbleForActive(normalizedKey, scrobble, timestampMs, replayIndex)
                        when (prep) {
                            is ScrobblePrepareResult.Ready -> {
                                activeEventsBatch.add(prep.event)
                                replayIndex.record(prep.event.track_id, timestampMs)
                                if (prep.newTrack) {
                                    tracksCreated++
                                    knownEmptyTrackIds.add(prep.event.track_id)
                                }
                                if (prep.newArtist) artistsCreated++
                            }
                            is ScrobblePrepareResult.Duplicate -> duplicatesSkipped++
                            is ScrobblePrepareResult.Error -> Log.w(TAG, "Skipping scrobble: ${prep.message}")
                        }

                        if (activeEventsBatch.size >= EVENT_BATCH_SIZE) {
                            val batchResult = listeningEventDao.insertAllBatchedWithDedup(activeEventsBatch, knownEmptyTrackIds)
                            eventsImported += batchResult.inserted
                            duplicatesSkipped += batchResult.skipped
                            activeEventsBatch.clear()
                            knownEmptyTrackIds.clear()
                            replayIndex.clear()
                        }
                    } else {
                        val pending =
                            archiveBatch.getOrPut(normalizedKey) {
                                ArchivePendingTrack(
                                    trackTitle = trackTitle,
                                    artistName = artistName,
                                    albumName = scrobble.getCleanAlbumName(),
                                    musicbrainzId = scrobble.getCleanMbid(),
                                    albumArtUrl = scrobble.getBestImageUrl(),
                                    wasLoved = lovedTrackKeys.contains(normalizedKey),
                                    timestamps = CompactLongList(4),
                                )
                            }
                        pending.timestamps.add(timestampMs)
                    }
                }

                // Unconditional end-of-page flush BEFORE persisting progress cursor so crash/cancel
                // exposure is strictly bounded to at most one page and counters stay honest.
                if (activeEventsBatch.isNotEmpty()) {
                    val batchResult = listeningEventDao.insertAllBatchedWithDedup(activeEventsBatch, knownEmptyTrackIds)
                    eventsImported += batchResult.inserted
                    duplicatesSkipped += batchResult.skipped
                    activeEventsBatch.clear()
                    knownEmptyTrackIds.clear()
                    replayIndex.clear()
                }
                if (archiveBatch.isNotEmpty()) {
                    val archiveStats = saveArchiveBatch(archiveBatch, importId)
                    scrobblesArchived += archiveStats.newTimestamps
                    duplicatesSkipped += archiveStats.duplicateTimestamps
                    archiveBatch.clear()
                }
                flushPendingMetadata()

                // Periodic WAL checkpoint so multi-year imports (100K-500K+) never bloat the WAL.
                if (scrobblesProcessed - lastCheckpointProcessed >= WAL_CHECKPOINT_INTERVAL) {
                    checkpointWalSilently()
                    lastCheckpointProcessed = scrobblesProcessed
                }

                // Persist cursor & exact flushed counters at the end of every page.
                importMetadataDao.updateCursorProgress(
                    id = importId,
                    currentPage = pagesFetched,
                    totalPages = totalPagesForWindow,
                    earliestScrobble = earliestScrobbleMs,
                    latestScrobble = latestScrobbleMs,
                    scrobblesProcessed = scrobblesProcessed,
                    eventsImported = eventsImported,
                    tracksCreated = tracksCreated,
                    artistsCreated = artistsCreated,
                    scrobblesArchived = scrobblesArchived,
                    duplicatesSkipped = duplicatesSkipped,
                )

                _progress.value =
                    ImportProgress.Importing(
                        phase = "Importing scrobbles",
                        current = scrobblesProcessed,
                        total = maxOf(totalScrobbles, scrobblesProcessed),
                        eventsCreated = eventsImported,
                        tracksCreated = tracksCreated,
                        archived = scrobblesArchived,
                        tierName = tier.name,
                    )

                val nextStep =
                    LastFmBackwardCursor.advance(
                        current = cursor,
                        pageTimestampsSec = pageTimestampsSec,
                        reportedTotalPages = totalPagesForWindow,
                    )
                when (nextStep) {
                    is LastFmBackwardCursor.Step.Next -> cursor = nextStep.cursor
                    LastFmBackwardCursor.Step.Done -> break
                }

                if (pagesFetched >= MAX_IMPORT_PAGES) {
                    Log.e(TAG, "Import hit the $MAX_IMPORT_PAGES page cap")
                    skippedPages++
                    break
                }

                delay(rateLimiter.currentDelayMs())
            }

            val durationSeconds = (System.currentTimeMillis() - attemptStartMs) / 1000L

            importMetadataDao.updateResults(
                id = importId,
                eventsImported = eventsImported,
                tracksCreated = tracksCreated,
                artistsCreated = artistsCreated,
                scrobblesArchived = scrobblesArchived,
                duplicatesSkipped = duplicatesSkipped,
            )

            if (scrobblesProcessed == 0L) {
                val message =
                    if (skippedPages > 0) {
                        "$skippedPages page(s) of history could not be fetched from Last.fm; nothing was imported"
                    } else {
                        "Last.fm returned no scrobbles for '$username'"
                    }
                Log.w(TAG, "Import produced no scrobbles: $message")
                return ImportLoopOutcome(
                    result =
                        ImportResult(
                            success = false,
                            eventsImported = eventsImported,
                            tracksCreated = tracksCreated,
                            artistsCreated = artistsCreated,
                            scrobblesArchived = scrobblesArchived,
                            duplicatesSkipped = duplicatesSkipped,
                            totalProcessed = scrobblesProcessed,
                            durationSeconds = durationSeconds,
                            skippedPages = skippedPages,
                            errorMessage = message,
                        ),
                    latestScrobbleMs = latestScrobbleMs,
                    isFatal = skippedPages == 0,
                    error = IllegalStateException(message),
                )
            }

            return ImportLoopOutcome(
                result =
                    ImportResult(
                        success = true,
                        eventsImported = eventsImported,
                        tracksCreated = tracksCreated,
                        artistsCreated = artistsCreated,
                        scrobblesArchived = scrobblesArchived,
                        duplicatesSkipped = duplicatesSkipped,
                        totalProcessed = scrobblesProcessed,
                        durationSeconds = durationSeconds,
                        skippedPages = skippedPages,
                    ),
                latestScrobbleMs = latestScrobbleMs,
            )
        }

        // -----------------------------------------------------------------------------------------
        // Track Resolution, Artist Linking & Metadata Batching
        // -----------------------------------------------------------------------------------------

        private sealed class ScrobblePrepareResult {
            data class Ready(
                val event: ListeningEvent,
                val newTrack: Boolean,
                val newArtist: Boolean,
            ) : ScrobblePrepareResult()

            object Duplicate : ScrobblePrepareResult()

            data class Error(
                val message: String,
            ) : ScrobblePrepareResult()
        }

        private suspend fun prepareScrobbleForActive(
            normalizedKey: String,
            scrobble: LastFmScrobble,
            timestampMs: Long,
            replayIndex: BatchReplayIndex,
        ): ScrobblePrepareResult {
            val trackTitle =
                scrobble.name?.trim()?.takeIf { it.isNotEmpty() }
                    ?: return ScrobblePrepareResult.Error("No track name")
            val artistName =
                scrobble.artist?.getArtistName()
                    ?: return ScrobblePrepareResult.Error("No artist name")

            return prepareParsedScrobbleForActive(
                normalizedKey = normalizedKey,
                trackTitle = trackTitle,
                artistName = artistName,
                albumName = scrobble.getCleanAlbumName(),
                albumArtUrl = scrobble.getBestImageUrl(),
                trackMbid = scrobble.getCleanMbid(),
                artistMbid = scrobble.getCleanArtistMbid(),
                albumMbid = scrobble.getCleanAlbumMbid(),
                timestampMs = timestampMs,
                replayIndex = replayIndex,
            )
        }

        private suspend fun prepareParsedScrobbleForActive(
            normalizedKey: String,
            trackTitle: String,
            artistName: String,
            albumName: String?,
            albumArtUrl: String?,
            trackMbid: String?,
            artistMbid: String?,
            albumMbid: String?,
            timestampMs: Long,
            replayIndex: BatchReplayIndex,
        ): ScrobblePrepareResult {
            var track = trackCache[normalizedKey]
            var isNewTrack = false
            var isNewArtist = false

            if (track == null) {
                val resolution =
                    trackResolver.resolve(
                        TrackResolver.Query(
                            title = trackTitle,
                            artist = artistName,
                            album = albumName,
                            albumArtUrl = albumArtUrl,
                            musicbrainzId = trackMbid,
                            duration = knownDurations[normalizedKey],
                        ),
                    )
                track = resolution.track
                isNewTrack = resolution.isNewTrack
                if (isNewTrack) {
                    val cache = bulkArtistCache
                    track =
                        if (cache != null) {
                            linkArtistsBulkSafely(track, cache)
                        } else {
                            linkArtistsSafely(track)
                            track
                        }
                    queueEnrichedMetadata(
                        track = track,
                        artistName = artistName,
                        albumName = albumName,
                        albumArtUrl = albumArtUrl,
                        trackMbid = trackMbid,
                        artistMbid = artistMbid,
                        albumMbid = albumMbid,
                    )
                    val normArtist = artistName.lowercase(Locale.ROOT).trim()
                    if (seenArtistKeys.size < SEEN_ARTISTS_MAX_ENTRIES && seenArtistKeys.add(normArtist)) {
                        isNewArtist = true
                    }
                }
                trackCache[normalizedKey] = track
            }

            val finalTrack = track
            val isReplay = replayIndex.isReplay(finalTrack.id, timestampMs, REPLAY_THRESHOLD_MS)

            val knownDurationMs = knownDurations[normalizedKey] ?: finalTrack.duration?.takeIf { it > 0L }
            val playDurationMs = knownDurationMs ?: DEFAULT_DURATION_MS
            val event =
                ListeningEvent(
                    track_id = finalTrack.id,
                    timestamp = timestampMs,
                    playDuration = playDurationMs,
                    completionPercentage = DEFAULT_COMPLETION_PERCENTAGE,
                    source = IMPORT_SOURCE,
                    wasSkipped = false,
                    isReplay = isReplay,
                    estimatedDurationMs = knownDurationMs,
                    pauseCount = 0,
                    sessionId = null,
                    endTimestamp = knownDurationMs?.let { timestampMs + it },
                )

            return ScrobblePrepareResult.Ready(event, isNewTrack, isNewArtist)
        }

        private suspend fun linkArtistsBulkSafely(
            track: Track,
            artistCache: ArtistLinkingService.BulkArtistCache,
        ): Track =
            try {
                artistLinkingService.linkArtistsForNewTrackBulk(track, artistCache)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Failed bulk artist link for track ${track.id}", e)
                track
            }

        private suspend fun linkArtistsSafely(track: Track) {
            try {
                artistLinkingService.linkArtistsForTrack(track)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Failed to link artists for track ${track.id}", e)
            }
        }

        private fun buildEnrichedMetadata(
            track: Track,
            scrobble: LastFmScrobble,
        ): EnrichedMetadata {
            val albumArtUrl = scrobble.getBestImageUrl()
            return EnrichedMetadata(
                trackId = track.id,
                musicbrainzRecordingId = scrobble.getCleanMbid(),
                musicbrainzArtistId = scrobble.getCleanArtistMbid(),
                albumTitle = scrobble.getCleanAlbumName(),
                musicbrainzReleaseId = scrobble.getCleanAlbumMbid(),
                albumArtUrl = albumArtUrl,
                // Use LOCAL so Last.fm thumbnails can still be upgraded to hi-res art during enrichment.
                albumArtSource = if (albumArtUrl != null) AlbumArtSource.LOCAL else AlbumArtSource.NONE,
                artistName = scrobble.artist?.getArtistName(),
                enrichmentStatus = EnrichmentStatus.PENDING,
                cacheTimestamp = System.currentTimeMillis(),
            )
        }

        private suspend fun queueEnrichedMetadata(
            track: Track,
            artistName: String?,
            albumName: String?,
            albumArtUrl: String?,
            trackMbid: String?,
            artistMbid: String?,
            albumMbid: String?,
        ) {
            val metadata =
                EnrichedMetadata(
                    trackId = track.id,
                    musicbrainzRecordingId = trackMbid,
                    musicbrainzArtistId = artistMbid,
                    albumTitle = albumName,
                    musicbrainzReleaseId = albumMbid,
                    albumArtUrl = albumArtUrl,
                    // Mark Last.fm art as LOCAL priority so enrichment can upgrade it to Spotify/iTunes/MBZ.
                    albumArtSource = if (albumArtUrl != null) AlbumArtSource.LOCAL else AlbumArtSource.NONE,
                    artistName = artistName,
                    enrichmentStatus = EnrichmentStatus.PENDING,
                    cacheTimestamp = System.currentTimeMillis(),
                )
            pendingMetadata.add(metadata)
            if (pendingMetadata.size >= METADATA_BATCH_SIZE) {
                flushPendingMetadata()
            }
        }

        private suspend fun flushPendingMetadata() {
            if (pendingMetadata.isEmpty()) return
            val batch = ArrayList(pendingMetadata)
            pendingMetadata.clear()
            try {
                enrichedMetadataDao.upsertAllFromAutomaticEnrichment(batch)
                Log.d(TAG, "Flushed ${batch.size} pending metadata records")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Failed to flush ${batch.size} metadata records", e)
            }
        }

        private suspend fun saveArchiveBatch(
            batch: Map<String, ArchivePendingTrack>,
            importId: Long,
        ): ScrobbleArchiveDao.ArchiveMergeStats {
            val archives = ArrayList<ScrobbleArchive>(batch.size)
            for ((_, pending) in batch) {
                val uniqueCount = pending.timestamps.sortAndDeduplicateInPlace()
                if (uniqueCount == 0) continue
                val arr = pending.timestamps.rawArray()

                archives.add(
                    ScrobbleArchive(
                        trackHash = ScrobbleArchive.generateTrackHash(pending.artistName, pending.trackTitle),
                        trackTitle = pending.trackTitle,
                        artistName = pending.artistName,
                        artistNameNormalized = pending.artistName.lowercase(Locale.ROOT).trim(),
                        albumName = pending.albumName,
                        musicbrainzId = pending.musicbrainzId,
                        timestampsBlob = ArchiveTimestampCodec.compress(arr, uniqueCount),
                        playCount = uniqueCount,
                        firstScrobble = arr[0],
                        lastScrobble = arr[uniqueCount - 1],
                        albumArtUrl = pending.albumArtUrl,
                        wasLoved = pending.wasLoved,
                        importId = importId,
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

        private class ArchivePendingTrack(
            val trackTitle: String,
            val artistName: String,
            val albumName: String?,
            val musicbrainzId: String?,
            val albumArtUrl: String?,
            val wasLoved: Boolean,
            val timestamps: CompactLongList,
        )

        /**
         * Primitive `LongArray`-backed list eliminating boxed `Long` overhead for archive batches
         * and O(1) batch replay tracking.
         */
        private class CompactLongList(initialCapacity: Int = 4) {
            private var data = LongArray(initialCapacity.coerceAtLeast(1))
            var size: Int = 0
                private set

            fun add(value: Long) {
                if (size == data.size) {
                    data = data.copyOf(data.size * 2)
                }
                data[size++] = value
            }

            fun hasNearbyDifferent(
                timestampMs: Long,
                thresholdMs: Long,
            ): Boolean {
                for (i in 0 until size) {
                    val existing = data[i]
                    if (existing != timestampMs && kotlin.math.abs(existing - timestampMs) <= thresholdMs) {
                        return true
                    }
                }
                return false
            }

            fun sortAndDeduplicateInPlace(): Int {
                if (size <= 1) return size
                java.util.Arrays.sort(data, 0, size)
                var write = 1
                for (read in 1 until size) {
                    if (data[read] != data[write - 1]) {
                        data[write++] = data[read]
                    }
                }
                size = write
                return write
            }

            fun rawArray(): LongArray = data
        }

        /**
         * O(1) per-track replay index for the current active-event batch, replacing the O(B^2)
         * linear scan over `activeEventsBatch`.
         */
        private class BatchReplayIndex {
            private val byTrackId = HashMap<Long, CompactLongList>(128)

            fun isReplay(
                trackId: Long,
                timestampMs: Long,
                thresholdMs: Long,
            ): Boolean {
                val list = byTrackId[trackId] ?: return false
                return list.hasNearbyDifferent(timestampMs, thresholdMs)
            }

            fun record(
                trackId: Long,
                timestampMs: Long,
            ) {
                val list = byTrackId.getOrPut(trackId) { CompactLongList(2) }
                list.add(timestampMs)
            }

            fun clear() {
                byTrackId.clear()
            }
        }

        // -----------------------------------------------------------------------------------------
        // Lifecycle & State Helpers
        // -----------------------------------------------------------------------------------------

        /**
         * Reset UI progress immediately on user cancellation. Working caches are intentionally NOT
         * cleared here so an in-flight worker coroutine finishing its cancellation unwind does not
         * misclassify tracks against empty caches; its `finally` block clears them.
         */
        fun cancelImport() {
            _progress.value = ImportProgress.Idle
        }

        /**
         * Mark any active import row as CANCELLED in the database and drop its active-set cache,
         * so a user-cancelled import is not silently resumed on the next start.
         */
        suspend fun markActiveImportCancelled() =
            withContext(Dispatchers.IO) {
                runCatching {
                    val active = importMetadataDao.getActiveImport()
                    if (active != null) {
                        importMetadataDao.markCancelled(active.id, System.currentTimeMillis())
                        deleteActiveSetCache(active.id)
                    }
                }.onFailure { e ->
                    Log.w(TAG, "Could not mark active import cancelled", e)
                }
            }

        suspend fun getResumableImport(username: String? = null): LastFmImportMetadata? =
            withContext(Dispatchers.IO) {
                val row =
                    if (!username.isNullOrBlank()) {
                        importMetadataDao.getLatestForUsername(username.trim())
                    } else {
                        importMetadataDao.getActiveImport()
                    }
                row?.takeIf { it.isResumable && (it.earliestScrobble != null || it.currentPage > 0) }
            }

        fun reportFailed(message: String) {
            _progress.value = ImportProgress.Failed(message, isRecoverable = true)
        }

        fun resetProgress() {
            when (_progress.value) {
                is ImportProgress.Completed, is ImportProgress.Failed, ImportProgress.Idle -> {
                    _progress.value = ImportProgress.Idle
                }
                else -> Unit
            }
        }

        private fun clearWorkingCaches() {
            activeSetKeys.clear()
            lovedTrackKeys.clear()
            trackCache.clear()
            knownDurations.clear()
            seenArtistKeys.clear()
            bulkArtistCache?.clear()
            bulkArtistCache = null
            pendingMetadata.clear()
        }

        suspend fun hasActiveImport(): Boolean = importMetadataDao.getActiveImport() != null

        suspend fun getLastImport(username: String): LastFmImportMetadata? =
            importMetadataDao.getLatestCompletedForUsername(username.trim())

        // -----------------------------------------------------------------------------------------
        // Archive Query & Promotion Methods
        // -----------------------------------------------------------------------------------------

        data class UnifiedSearchResult(
            val title: String,
            val artist: String,
            val album: String?,
            val playCount: Int,
            val isFromArchive: Boolean,
            val archiveId: Long? = null,
            val trackId: Long? = null,
            val albumArtUrl: String? = null,
            val firstPlayed: Long? = null,
            val lastPlayed: Long? = null,
        )

        suspend fun searchUnified(
            query: String,
            limit: Int = 50,
        ): List<UnifiedSearchResult> {
            val activeTracks = trackRepository.searchTracks(query).take(limit)
            val summariesByTrackId =
                if (activeTracks.isEmpty()) {
                    emptyMap()
                } else {
                    val map = HashMap<Long, ListeningEventDao.TrackPlaySummary>(activeTracks.size)
                    activeTracks.map { it.id }.chunked(900).forEach { idChunk ->
                        for (summary in listeningEventDao.getTrackPlaySummaries(idChunk)) {
                            map[summary.trackId] = summary
                        }
                    }
                    map
                }

            val results = ArrayList<UnifiedSearchResult>(activeTracks.size + limit)
            val seenKeys = HashSet<String>(activeTracks.size)
            for (track in activeTracks) {
                val summary = summariesByTrackId[track.id]
                seenKeys.add(LastFmModelSanitizer.normalizedKey(track.artist, track.title))
                results.add(
                    UnifiedSearchResult(
                        title = track.title,
                        artist = track.artist,
                        album = track.album,
                        playCount = summary?.playCount ?: 0,
                        isFromArchive = false,
                        trackId = track.id,
                        albumArtUrl = track.albumArtUrl,
                        firstPlayed = summary?.firstPlayed,
                        lastPlayed = summary?.lastPlayed,
                    ),
                )
            }

            val archiveResults = scrobbleArchiveDao.search(query, limit)
            for (archive in archiveResults) {
                val key = LastFmModelSanitizer.normalizedKey(archive.artistName, archive.trackTitle)
                if (key !in seenKeys) {
                    results.add(
                        UnifiedSearchResult(
                            title = archive.trackTitle,
                            artist = archive.artistName,
                            album = archive.albumName,
                            playCount = archive.playCount,
                            isFromArchive = true,
                            archiveId = archive.id,
                            albumArtUrl = archive.albumArtUrl,
                            firstPlayed = archive.firstScrobble,
                            lastPlayed = archive.lastScrobble,
                        ),
                    )
                }
            }

            return results.sortedByDescending { it.playCount }.take(limit)
        }

        /** Promote an archived track to the active set, one event per archived timestamp. */
        suspend fun promoteFromArchive(archiveId: Long): Result<PromotionResult> =
            withContext(Dispatchers.IO) {
                try {
                    val archive =
                        scrobbleArchiveDao.getById(archiveId)
                            ?: return@withContext Result.failure(Exception("Archive entry not found"))

                    val resolution =
                        trackResolver.resolve(
                            TrackResolver.Query(
                                title = archive.trackTitle,
                                artist = archive.artistName,
                                album = archive.albumName,
                                albumArtUrl = archive.albumArtUrl,
                                musicbrainzId = archive.musicbrainzId,
                            ),
                        )
                    val track = resolution.track
                    val isNewTrack = resolution.isNewTrack

                    if (isNewTrack) {
                        linkArtistsSafely(track)
                    }

                    val timestamps = ArchiveTimestampCodec.decompress(archive.timestampsBlob).sorted()

                    val events = ArrayList<ListeningEvent>(timestamps.size)
                    var previousTimestamp: Long? = null

                    for (timestampMs in timestamps) {
                        val isReplay =
                            previousTimestamp != null &&
                                (timestampMs - previousTimestamp) <= REPLAY_THRESHOLD_MS

                        val knownDurationMs = track.duration?.takeIf { it > 0L }
                        val playDurationMs = knownDurationMs ?: DEFAULT_DURATION_MS
                        events.add(
                            ListeningEvent(
                                track_id = track.id,
                                timestamp = timestampMs,
                                playDuration = playDurationMs,
                                completionPercentage = DEFAULT_COMPLETION_PERCENTAGE,
                                // Keep IMPORT_SOURCE so StatsDao/HistoryScreen classify promoted plays
                                // as Last.fm history instead of live device listens.
                                source = IMPORT_SOURCE,
                                wasSkipped = false,
                                isReplay = isReplay,
                                estimatedDurationMs = knownDurationMs,
                                pauseCount = 0,
                                sessionId = null,
                                endTimestamp = knownDurationMs?.let { timestampMs + it },
                            ),
                        )

                        previousTimestamp = timestampMs
                    }

                    val insertResult = listeningEventDao.insertAllBatchedWithDedup(events)
                    scrobbleArchiveDao.deleteById(archiveId)
                    statsRepository.invalidateCache()

                    Log.i(
                        TAG,
                        "Promoted ${archive.trackTitle} - ${archive.artistName}: " +
                            "${insertResult.inserted} events created, ${insertResult.skipped} duplicates skipped",
                    )

                    Result.success(
                        PromotionResult(
                            trackId = track.id,
                            eventsCreated = insertResult.inserted,
                            duplicatesSkipped = insertResult.skipped,
                            isNewTrack = isNewTrack,
                        ),
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to promote from archive", e)
                    Result.failure(e)
                }
            }

        data class PromotionResult(
            val trackId: Long,
            val eventsCreated: Int,
            val duplicatesSkipped: Int,
            val isNewTrack: Boolean,
        )

        suspend fun getArchiveStats(): ArchiveStats =
            ArchiveStats(
                totalTracks = scrobbleArchiveDao.getTotalCount(),
                totalPlays = scrobbleArchiveDao.getTotalPlayCount(),
                storageBytes = scrobbleArchiveDao.getStorageSizeBytes(),
                uniqueArtists = scrobbleArchiveDao.getUniqueArtistCount(),
            )

        data class ArchiveStats(
            val totalTracks: Int,
            val totalPlays: Long,
            val storageBytes: Long,
            val uniqueArtists: Int,
        )

        data class ArchiveHistoryItem(
            val archiveId: Long,
            val trackTitle: String,
            val artistName: String,
            val albumName: String?,
            val timestamp: Long,
            val albumArtUrl: String?,
            val isFromArchive: Boolean = true,
        )

        /** Archived history items in [startTime]..[endTime] (epoch millis), newest first. */
        suspend fun getArchiveHistoryInRange(
            startTime: Long,
            endTime: Long,
            searchQuery: String? = null,
            limit: Int = 100,
        ): List<ArchiveHistoryItem> {
            val archiveLimit = (limit * 5).coerceAtLeast(100)
            val archives =
                if (searchQuery.isNullOrBlank()) {
                    scrobbleArchiveDao.getInDateRangeByRecency(startTime, endTime, archiveLimit)
                } else {
                    scrobbleArchiveDao.searchByTitle(searchQuery, archiveLimit).filter { archive ->
                        archive.firstScrobble <= endTime && archive.lastScrobble >= startTime
                    }
                }

            return newestArchivePlays(archives, startTime, endTime, limit)
        }

        private fun newestArchivePlays(
            archives: List<ScrobbleArchive>,
            startTime: Long,
            endTime: Long,
            limit: Int,
        ): List<ArchiveHistoryItem> {
            if (limit <= 0) return emptyList()
            val newest = java.util.PriorityQueue<ArchiveHistoryItem>(limit + 1, compareBy { it.timestamp })
            for (archive in archives) {
                ArchiveTimestampCodec.forEachTimestamp(archive.timestampsBlob) { ts ->
                    if (ts < startTime || ts > endTime) return@forEachTimestamp
                    val oldestKept = newest.peek()
                    if (oldestKept != null && newest.size >= limit && ts <= oldestKept.timestamp) return@forEachTimestamp
                    newest.add(
                        ArchiveHistoryItem(
                            archiveId = archive.id,
                            trackTitle = archive.trackTitle,
                            artistName = archive.artistName,
                            albumName = archive.albumName,
                            timestamp = ts,
                            albumArtUrl = archive.albumArtUrl,
                        ),
                    )
                    if (newest.size > limit) newest.poll()
                }
            }
            return newest.sortedByDescending { it.timestamp }
        }

        /**
         * Total archived plays in [startTime]..[endTime], keyset-paged across the full archive
         * using zero-allocation blob scanning so 10+ year histories are fast and untruncated.
         */
        suspend fun getArchivePlayCountInRange(
            startTime: Long,
            endTime: Long,
        ): Int {
            var totalCount = 0
            var afterId = 0L
            val pageSize = 1_000

            while (true) {
                val page = scrobbleArchiveDao.getInDateRangePage(startTime, endTime, afterId, pageSize)
                if (page.isEmpty()) break
                for (archive in page) {
                    totalCount +=
                        if (archive.firstScrobble >= startTime && archive.lastScrobble <= endTime) {
                            archive.playCount
                        } else {
                            ArchiveTimestampCodec.countInRange(archive.timestampsBlob, startTime, endTime)
                        }
                }
                afterId = page.last().id
                if (page.size < pageSize) break
            }

            return totalCount
        }

        suspend fun getArchiveHistoryForArtist(
            artistName: String,
            startTime: Long? = null,
            endTime: Long? = null,
            limit: Int = 100,
        ): List<ArchiveHistoryItem> {
            val archives = scrobbleArchiveDao.searchByArtist(artistName, limit * 2)

            return newestArchivePlays(
                archives = archives,
                startTime = startTime ?: Long.MIN_VALUE,
                endTime = endTime ?: Long.MAX_VALUE,
                limit = limit,
            )
        }

        suspend fun hasArchiveData(): Boolean = scrobbleArchiveDao.getTotalCount() > 0

        // -----------------------------------------------------------------------------------------
        // Database Maintenance
        // -----------------------------------------------------------------------------------------

        private suspend fun checkpointWalSilently() {
            runCatching {
                appDatabase.useWriterConnection { conn ->
                    conn.usePrepared("PRAGMA wal_checkpoint(PASSIVE)") { stmt ->
                        if (stmt.step()) {
                            Log.d(
                                TAG,
                                "Periodic WAL checkpoint: busy=${stmt.getInt(0)}, log=${stmt.getInt(1)}, checkpointed=${stmt.getInt(2)}",
                            )
                        }
                    }
                }
            }.onFailure { e ->
                Log.w(TAG, "Periodic WAL checkpoint failed", e)
            }
        }

        private suspend fun runPostImportOptimization() {
            withContext(Dispatchers.IO) {
                try {
                    Log.i(TAG, "Starting post-import optimization...")
                    appDatabase.useWriterConnection { conn ->
                        conn.execSQL("ANALYZE listening_events")
                        conn.execSQL("ANALYZE scrobbles_archive")
                        conn.execSQL("ANALYZE tracks")

                        val freeListCount =
                            conn.usePrepared("PRAGMA freelist_count") { stmt ->
                                if (stmt.step()) stmt.getInt(0) else 0
                            }
                        val pageCount =
                            conn.usePrepared("PRAGMA page_count") { stmt ->
                                if (stmt.step()) stmt.getInt(0).coerceAtLeast(1) else 1
                            }

                        val freeSpaceRatio = freeListCount.toFloat() / pageCount
                        val autoVacuum =
                            conn.usePrepared("PRAGMA auto_vacuum") { stmt ->
                                if (stmt.step()) stmt.getInt(0) else 0
                            }
                        if (autoVacuum == AUTO_VACUUM_INCREMENTAL && freeSpaceRatio > 0.10f) {
                            conn.usePrepared("PRAGMA incremental_vacuum(1000)") { stmt ->
                                if (stmt.step()) {
                                    Log.d(TAG, "Incremental VACUUM freed ${stmt.getInt(0)} pages")
                                }
                            }
                        }

                        conn.usePrepared("PRAGMA wal_checkpoint(PASSIVE)") { stmt ->
                            if (stmt.step()) {
                                Log.d(
                                    TAG,
                                    "WAL checkpoint result: busy=${stmt.getInt(0)}, log=${stmt.getInt(1)}, checkpointed=${stmt.getInt(2)}",
                                )
                            }
                        }
                    }

                    statsRepository.invalidateCache()
                    Log.i(TAG, "Post-import optimization complete")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Post-import optimization failed (non-critical)", e)
                }
            }
        }

        suspend fun prunePromotedArchives(): Int =
            withContext(Dispatchers.IO) {
                var pruned = 0

                try {
                    val candidates = scrobbleArchiveDao.getCandidatesForPromotion(minPlayCount = 1, limit = 500)
                    val matchedTracks = ArrayList<Pair<ScrobbleArchive, Long>>(candidates.size)

                    for (archive in candidates) {
                        val existingTrack =
                            trackRepository.findByTitleAndArtist(
                                title = archive.trackTitle,
                                artist = archive.artistName,
                            )
                        if (existingTrack != null) {
                            matchedTracks.add(archive to existingTrack.id)
                        }
                    }

                    if (matchedTracks.isNotEmpty()) {
                        val playCountsByTrackId = HashMap<Long, Int>(matchedTracks.size)
                        matchedTracks.map { it.second }.distinct().chunked(900).forEach { idChunk ->
                            for (summary in listeningEventDao.getTrackPlaySummaries(idChunk)) {
                                playCountsByTrackId[summary.trackId] = summary.playCount
                            }
                        }

                        val idsToDelete = ArrayList<Long>()
                        for ((archive, trackId) in matchedTracks) {
                            val activePlayCount = playCountsByTrackId[trackId] ?: 0
                            val threshold = (archive.playCount + 1) / 2
                            if (activePlayCount >= threshold) {
                                idsToDelete.add(archive.id)
                            }
                        }

                        if (idsToDelete.isNotEmpty()) {
                            idsToDelete.chunked(900).forEach { chunk ->
                                pruned += scrobbleArchiveDao.deleteByIds(chunk)
                            }
                        }
                    }

                    if (pruned > 0) {
                        Log.i(TAG, "Pruned $pruned redundant archives")
                        appDatabase.useWriterConnection { conn ->
                            conn.execSQL("ANALYZE scrobbles_archive")
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Archive pruning failed", e)
                }

                pruned
            }
    }

/**
 * Where the incremental-sync cursor is allowed to move to after a sync run.
 *
 * Last.fm's `user.getRecentTracks(from = currentCursor)` returns scrobbles **newest -> oldest**.
 * Therefore:
 * - On a clean full scan (`fullyScanned = true`), every page back to `currentCursor` was read, so
 *   the cursor advances to `maxProcessedMs / 1000`.
 * - On an early stop (`fullyScanned = false` — page cap reached or a page failed), the *older*
 *   unscanned pages sit between `currentCursor` and `minProcessedMs`. Advancing to `minProcessedMs`
 *   would skip that older gap permanently, so the cursor MUST stay at `currentCursor` until a run
 *   scans all the way back to it (dedup handles re-reading the already-imported newest pages).
 */
internal object SyncWatermark {
    fun nextCursor(
        currentCursor: Long,
        minProcessedMs: Long,
        maxProcessedMs: Long,
        fullyScanned: Boolean,
    ): Long {
        if (!fullyScanned) return currentCursor
        return maxOf(maxProcessedMs / 1000L, currentCursor)
    }
}

/**
 * Drift-free backwards timestamp cursor for full Last.fm history imports.
 *
 * Walks newest -> oldest by advancing the `to` Unix-second upper bound instead of deep page
 * offsets. Each window is fetched at `page = 1` unless >200 scrobbles share the exact same
 * second, in which case `page` increments within the fixed `to` until timestamps drop.
 */
internal object LastFmBackwardCursor {
    data class Cursor(
        val toSec: Long,
        val page: Int,
    )

    sealed class Step {
        data class Next(val cursor: Cursor) : Step()

        data object Done : Step()
    }

    fun initial(
        pinnedUpperBoundSec: Long,
        resumeFrom: LastFmImportMetadata?,
    ): Cursor {
        val safeUpper = pinnedUpperBoundSec.coerceAtLeast(2L)
        val savedEarliestMs = resumeFrom?.earliestScrobble
        if (savedEarliestMs != null && savedEarliestMs > 0L) {
            // +1s overlap absorbs `<` vs `<=` `to`-bound semantics and same-second siblings;
            // Layer 1 dedup & archive set merge drop the overlap.
            val resumeTo = ((savedEarliestMs / 1000L) + 1L).coerceIn(2L, safeUpper)
            return Cursor(toSec = resumeTo, page = 1)
        }
        val legacyPage = resumeFrom?.currentPage?.let { (it - 1).coerceAtLeast(1) } ?: 1
        return Cursor(toSec = safeUpper, page = legacyPage)
    }

    fun advance(
        current: Cursor,
        pageTimestampsSec: List<Long>,
        reportedTotalPages: Int,
    ): Step {
        if (reportedTotalPages in 1..current.page) {
            return Step.Done
        }

        val validTimestamps = pageTimestampsSec.filter { it > 0L }
        val oldestSec = validTimestamps.minOrNull()
            ?: return if (reportedTotalPages > current.page) {
                Step.Next(Cursor(toSec = current.toSec, page = current.page + 1))
            } else {
                Step.Done
            }

        // Never pass `to <= 1` to Last.fm (Last.fm treats `to=0` as unset and restarts from now).
        val candidateNextTo = oldestSec + 1L
        if (candidateNextTo <= 1L) {
            return Step.Done
        }

        return if (candidateNextTo < current.toSec) {
            Step.Next(Cursor(toSec = candidateNextTo, page = 1))
        } else {
            // All scrobbles on this page share the boundary second (or >= current.toSec):
            // paginate deeper within the same `toSec` so no same-second scrobbles are lost.
            Step.Next(Cursor(toSec = current.toSec, page = current.page + 1))
        }
    }
}

/**
 * Adaptive AIMD request pacer that respects Last.fm's ~5 req/sec ceiling while backing off
 * smoothly on HTTP 429 / Error 29 or backend slowdowns and recovering after consecutive successes.
 */
internal class LastFmRateLimiter(
    private val baseDelayMs: Long = 250L,
    private val maxDelayMs: Long = 5_000L,
) {
    @Volatile
    private var delayMs: Long = baseDelayMs

    @Volatile
    private var consecutiveSuccesses: Int = 0

    fun currentDelayMs(): Long = delayMs

    fun onSuccess() {
        consecutiveSuccesses++
        if (delayMs > baseDelayMs && consecutiveSuccesses >= 10) {
            delayMs = (delayMs - 100L).coerceAtLeast(baseDelayMs)
            consecutiveSuccesses = 0
        }
    }

    fun onRateLimited() {
        consecutiveSuccesses = 0
        delayMs = (delayMs * 2L).coerceIn(1_000L, maxDelayMs)
    }

    fun onTransientError() {
        consecutiveSuccesses = 0
        delayMs = (delayMs + 250L).coerceAtMost(maxDelayMs)
    }

    fun reset() {
        delayMs = baseDelayMs
        consecutiveSuccesses = 0
    }
}

/**
 * Whether a legacy page number restored from `lastfm_import_metadata` still exists in the history.
 */
internal object ImportResumePage {
    fun isPastEnd(
        requestedPage: Int,
        reportedLastPage: Int,
    ): Boolean = requestedPage > 1 && reportedLastPage >= 1 && requestedPage > reportedLastPage
}
