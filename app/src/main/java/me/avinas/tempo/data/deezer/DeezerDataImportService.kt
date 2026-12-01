package me.avinas.tempo.data.deezer

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipFile
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.avinas.tempo.data.local.DatabaseOptimization
import me.avinas.tempo.data.local.DatabaseTransactionRunner
import me.avinas.tempo.data.local.DeviceTimeZone
import me.avinas.tempo.data.local.dao.EnrichedMetadataDao
import me.avinas.tempo.data.local.dao.ListeningEventDao
import me.avinas.tempo.data.local.dao.TrackAliasDao
import me.avinas.tempo.data.local.dao.TrackArtistDao
import me.avinas.tempo.data.local.dao.TrackDao
import me.avinas.tempo.data.local.entities.ArtistRole
import me.avinas.tempo.data.local.entities.EnrichedMetadata
import me.avinas.tempo.data.local.entities.EnrichmentStatus
import me.avinas.tempo.data.local.entities.ListeningEvent
import me.avinas.tempo.data.local.entities.Track
import me.avinas.tempo.data.local.entities.TrackArtist
import me.avinas.tempo.data.preferences.TrackingRulesPreferences
import me.avinas.tempo.data.repository.ArtistLinkingService
import me.avinas.tempo.data.repository.StatsRepository
import me.avinas.tempo.data.repository.TrackRepository
import me.avinas.tempo.data.repository.TrackResolver
import me.avinas.tempo.utils.ArtistParser
import me.avinas.tempo.worker.EnrichmentWorker

@Singleton
class DeezerDataImportService @Inject constructor(
    private val trackResolver: TrackResolver,
    private val listeningEventDao: ListeningEventDao,
    private val trackArtistDao: TrackArtistDao,
    private val artistLinkingService: ArtistLinkingService,
    private val enrichedMetadataDao: EnrichedMetadataDao,
    private val trackRepository: TrackRepository,
    private val statsRepository: StatsRepository,
    private val trackDao: TrackDao,
    private val trackAliasDao: TrackAliasDao,
    private val transactionRunner: DatabaseTransactionRunner,
    private val databaseOptimization: DatabaseOptimization,
) {
    companion object {
        private const val TAG = "DeezerDataImport"
        private const val MAX_FILE_SIZE_BYTES = 512L * 1024 * 1024
        private const val MAX_TOTAL_STAGED_BYTES = 1024L * 1024 * 1024
        private const val MIN_FREE_DISK_HEADROOM_BYTES = 64L * 1024 * 1024
        private const val MAX_XLSX_FILES_IN_ZIP = 50
        private const val MAX_OUTER_ZIP_ENTRIES = 5_000
        private const val SKIP_PLAY_DURATION_MS = 30_000L
        private const val FALLBACK_SKIP_TRACK_DURATION_MS = 180_000L
        private const val FLUSH_BATCH_SIZE = 1_000
        private const val METADATA_UPSERT_BATCH = 500
        private const val TRACK_INDEX_PAGE_SIZE = 2_000
        private const val MAX_INDEXED_TRACKS = 100_000
        private const val MAX_CACHE_SIZE = 50_000
        private const val MAX_ERRORS = 20
        private const val DEFAULT_COMPLETION_PERCENTAGE = 80
        private const val PROGRESS_EMIT_INTERVAL_MS = 250L
        private const val IO_BUFFER_SIZE = 64 * 1024
        private const val TEMP_FILE_PREFIX = "tempo_deezer_"
        private const val TEMP_DIR_NAME = "deezer_temp"
        private const val MAX_DISPLAY_NAME_LENGTH = 200
        private const val STAGED_IMPORT_DIR = "deezer_imports"
        private const val STAGED_IMPORT_PREFIX = "deezer-import-"
        private const val STAGED_MANIFEST_PREFIX = "deezer-manifest-"
        private const val STAGED_IMPORT_MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000
        const val IMPORT_SOURCE = "com.deezer.music.import.xlsx"

        private val ALLOWED_STAGED_SUFFIXES = listOf(".xlsx", ".zip")
        private val CONTROL_CHARS_REGEX = Regex("[\\r\\n\\t\\u0000-\\u001F\\u007F]+")

        private fun caseInsensitiveTrimmedHash(value: String): Int {
            var start = 0
            var end = value.length
            while (start < end && value[start] <= ' ') start++
            while (end > start && value[end - 1] <= ' ') end--
            var h = 0
            for (i in start until end) {
                val ch = value[i]
                val lower = if (ch in 'A'..'Z') ch.code + 32 else ch.lowercaseChar().code
                h = 31 * h + lower
            }
            return h
        }

        private fun equalsTrimmedIgnoreCase(a: String, b: String): Boolean {
            if (a === b) return true
            var aStart = 0
            var aEnd = a.length
            while (aStart < aEnd && a[aStart] <= ' ') aStart++
            while (aEnd > aStart && a[aEnd - 1] <= ' ') aEnd--
            var bStart = 0
            var bEnd = b.length
            while (bStart < bEnd && b[bStart] <= ' ') bStart++
            while (bEnd > bStart && b[bEnd - 1] <= ' ') bEnd--
            val len = aEnd - aStart
            if (len != bEnd - bStart) return false
            return a.regionMatches(aStart, b, bStart, len, ignoreCase = true)
        }

        private fun isPlaceholderArtistName(value: String): Boolean =
            ArtistParser.isUnknownArtist(value) || ArtistParser.isPlaceholderArtistName(value)

        private fun isSingleDeezerArtistEntity(value: String): Boolean {
            val parsed = ArtistParser.getAllArtists(value)
            return parsed.size == 1 &&
                ArtistParser.isStrictSameArtist(parsed.single(), value)
        }

        private fun looksLikeCommaBearingArtistEntity(value: String): Boolean {
            val parts = value.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.size != 2) return false

            // A comma is also part of legitimate stage/entity names (for example
            // "Tyler, the Creator"). For previously unseen names, preserve common
            // article/suffix forms instead of inventing two Artist rows solely
            // because Deezer also uses commas as credit separators.
            val second = parts[1]
            val firstWord = second.substringBefore(' ').trim().trimEnd('.').lowercase(Locale.ROOT)
            return firstWord in setOf(
                "the", "le", "la", "les", "el", "los", "las",
                "der", "die", "das", "de", "het",
                "jr", "sr", "ii", "iii", "iv",
            )
        }

        /**
         * Longest run of comma-separated pieces still worth testing as a single artist.
         *
         * The longest entity Tempo knows ("Crosby, Stills, Nash & Young") spans three, and the
         * two-piece heuristic handles the rest, so this leaves ample room for user-defined names
         * while keeping the greedy scan below linear in the number of pieces rather than
         * quadratic. An entity spanning more pieces than this is not protected and its commas
         * are read as credit separators.
         */
        private const val MAX_PROTECTED_CREDIT_PARTS = 8

        /** The name ArtistParser drops before it counts how many artists a string held. */
        private const val UNKNOWN_ARTIST_NAME = "Unknown Artist"

        private fun couldBeSingleCreditEntity(
            candidate: String,
            normalizedParts: List<String>,
            start: Int,
            endExclusive: Int,
        ): Boolean {
            if (ArtistParser.isKnownBand(candidate)) return true
            for (i in start until endExclusive) {
                if (normalizedParts[i] != UNKNOWN_ARTIST_NAME) return false
            }
            return true
        }

        internal fun deezerArtistCredits(value: String): List<String> {
            val cleaned = value.trim()
            if (cleaned.isEmpty()) return emptyList()

            if (
                !cleaned.contains(',') ||
                isSingleDeezerArtistEntity(cleaned) ||
                looksLikeCommaBearingArtistEntity(cleaned)
            ) {
                return listOf(cleaned)
            }

            val parts =
                cleaned
                    .split(',')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
            if (parts.isEmpty()) return emptyList()

            val normalizedParts = parts.map { ArtistParser.normalizeArtistName(it) }
            val credits = ArrayList<String>(parts.size)
            var index = 0
            while (index < parts.size) {
                var protectedArtist: String? = null
                var nextIndex = index + 1

                val lastEnd = minOf(parts.size, index + MAX_PROTECTED_CREDIT_PARTS)
                for (endExclusive in lastEnd downTo index + 2) {
                    val candidate = parts.subList(index, endExclusive).joinToString(", ")
                    val heuristicMatch =
                        endExclusive == index + 2 && looksLikeCommaBearingArtistEntity(candidate)
                    val parserMatch =
                        couldBeSingleCreditEntity(candidate, normalizedParts, index, endExclusive) &&
                            isSingleDeezerArtistEntity(candidate)
                    if (heuristicMatch || parserMatch) {
                        protectedArtist = candidate
                        nextIndex = endExclusive
                        break
                    }
                }

                if (protectedArtist != null) {
                    credits.add(protectedArtist)
                    index = nextIndex
                } else {
                    credits.add(parts[index])
                    index++
                }
            }

            return credits.distinctBy { ArtistParser.normalizeForSearch(it) }
        }

        internal fun albumsCompatibleForIsrcCandidate(
            existingAlbum: String?,
            incomingAlbum: String?,
        ): Boolean {
            val existing = existingAlbum?.trim()?.takeIf { it.isNotEmpty() }
            val incoming = incomingAlbum?.trim()?.takeIf { it.isNotEmpty() }
            return existing == null || incoming == null || existing.equals(incoming, ignoreCase = true)
        }

        internal fun shouldImportDeezerPlay(
            msPlayed: Long,
            minimumPlayDurationMs: Long = TrackingRulesPreferences.DEFAULT_MIN_PLAY_DURATION_MS,
        ): Boolean = msPlayed >= minimumPlayDurationMs

        internal fun isDeezerSkip(
            msPlayed: Long,
            completionPercentage: Int,
        ): Boolean =
            msPlayed < SKIP_PLAY_DURATION_MS || completionPercentage < 30

        internal fun computeDeezerCompletionPercentage(
            msPlayed: Long,
            knownDurationMs: Long?,
        ): Int =
            when {
                knownDurationMs != null && knownDurationMs > 0L ->
                    ((msPlayed * 100L) / knownDurationMs).coerceIn(0L, 100L).toInt()
                msPlayed < SKIP_PLAY_DURATION_MS ->
                    ((msPlayed * 100L) / FALLBACK_SKIP_TRACK_DURATION_MS).coerceIn(1L, 29L).toInt()
                else -> DEFAULT_COMPLETION_PERCENTAGE
            }

        internal fun titlesCompatibleForIsrc(title1: String, title2: String): Boolean {
            val t1 = title1.trim()
            val t2 = title2.trim()
            if (t1.isEmpty() || t2.isEmpty()) return false
            if (t1.equals(t2, ignoreCase = true)) return true
            val norm1 = ArtistParser.normalizeForSearch(t1)
            val norm2 = ArtistParser.normalizeForSearch(t2)
            return norm1.isNotEmpty() && norm1 == norm2
        }

        internal fun findIncomingAmbiguousIsrcs(
            entries: List<DeezerXlsxParser.Entry>,
            minimumPlayDurationMs: Long = TrackingRulesPreferences.DEFAULT_MIN_PLAY_DURATION_MS,
            cancellationCheck: (() -> Unit)? = null,
        ): Set<String> {
            val detector = AmbiguousIsrcDetector(minimumPlayDurationMs)
            entries.forEachIndexed { index, entry ->
                if (index % 256 == 0) cancellationCheck?.invoke()
                detector.observe(
                    trackName = entry.trackName,
                    artistName = entry.artistName,
                    isrc = entry.isrc,
                    msPlayed = entry.msPlayed,
                )
            }
            return detector.build()
        }

        internal fun sanitizeDisplayName(value: String): String =
            value
                .replace(CONTROL_CHARS_REGEX, " ")
                .trim()
                .take(MAX_DISPLAY_NAME_LENGTH)
                .ifBlank { "deezer-data.xlsx" }

        internal fun stagedExtensionFor(displayName: String?): String =
            if (!displayName.isNullOrBlank() && displayName.endsWith(".zip", ignoreCase = true)) {
                ".zip"
            } else {
                ".xlsx"
            }

        internal fun localFileOrNull(uri: Uri): File? {
            if (uri.scheme != "file") return null
            val path = uri.path ?: return null
            return File(path).takeIf { it.isFile && it.canRead() }
        }

        internal suspend fun <T> runWithOrphanCleanupOnAbort(
            createdTrackIds: Set<Long>,
            cleanup: suspend (Set<Long>) -> Unit,
            block: suspend () -> T,
        ): T =
            try {
                block()
            } catch (failure: Throwable) {
                try {
                    withContext(NonCancellable) {
                        cleanup(createdTrackIds)
                    }
                } catch (cleanupFailure: Throwable) {
                    if (cleanupFailure !== failure) {
                        runCatching { failure.addSuppressed(cleanupFailure) }
                    }
                }
                throw failure
            }

        internal fun orphanedCreatedTrackIds(
            createdTrackIds: Set<Long>,
            trackIdsWithEvents: Set<Long>,
        ): Set<Long> = createdTrackIds.filterTo(LinkedHashSet()) { it !in trackIdsWithEvents }

        internal fun userFacingError(error: Exception): String {
            val message = error.message.orEmpty()
            return when {
                message.contains("listening-history columns were not found", ignoreCase = true) ->
                    "The Deezer listening-history columns in this export are not supported"
                message.contains("does not contain Deezer's 10_listeningHistory", ignoreCase = true) ||
                    message.contains("listening-history worksheet is missing", ignoreCase = true) ->
                    "This file does not contain Deezer listening history (10_listeningHistory)"
                message.contains("No valid Deezer listening history entries", ignoreCase = true) ->
                    "No Deezer listening-history entries were found in this export"
                message.contains("too large", ignoreCase = true) ||
                    message.contains("safe size limit", ignoreCase = true) ->
                    "This Deezer export is too large to import safely on this device"
                message.contains("XLSX", ignoreCase = true) ||
                    error is java.util.zip.ZipException ||
                    error is org.xml.sax.SAXException ->
                    "The selected file is not a valid Deezer XLSX export"
                else -> "Deezer import failed"
            }
        }
    }

    internal class AmbiguousIsrcDetector(
        private val minimumPlayDurationMs: Long = TrackingRulesPreferences.DEFAULT_MIN_PLAY_DURATION_MS,
    ) {
        private class IsrcObservation(
            val title: String,
            val firstRawArtist: String,
            var credits: MutableList<String>? = null,
            var firstArtistChecked: Boolean = false,
        )

        private val observations = HashMap<String, IsrcObservation>()
        private val ambiguous = HashSet<String>()

        private fun usableArtists(rawArtist: String): List<String> =
            deezerArtistCredits(rawArtist).filterNot(::isPlaceholderArtistName)

        fun observe(
            trackName: String,
            artistName: String,
            isrc: String?,
            msPlayed: Long,
        ) {
            if (!shouldImportDeezerPlay(msPlayed, minimumPlayDurationMs)) return
            val validIsrc = isrc ?: return
            if (validIsrc in ambiguous) return

            val existing = observations[validIsrc]
            if (existing == null) {
                // Defer ArtistParser work until a second distinct artist string appears for this ISRC.
                observations[validIsrc] = IsrcObservation(trackName, artistName)
                return
            }

            if (!titlesCompatibleForIsrc(existing.title, trackName)) {
                ambiguous.add(validIsrc)
                observations.remove(validIsrc)
                return
            }

            // Fast path: identical artist string (94%+ of repeat plays) needs zero regex parsing.
            if (equalsTrimmedIgnoreCase(existing.firstRawArtist, artistName)) {
                return
            }

            val incomingArtists = usableArtists(artistName)
            if (incomingArtists.isEmpty()) return

            if (!existing.firstArtistChecked) {
                existing.firstArtistChecked = true
                val firstCredits = usableArtists(existing.firstRawArtist)
                if (firstCredits.isNotEmpty()) {
                    existing.credits = firstCredits.toMutableList()
                }
            }

            val previous = existing.credits
            if (previous == null) {
                existing.credits = incomingArtists.toMutableList()
                return
            }

            val sharesStrictArtist =
                previous.any { previousArtist ->
                    incomingArtists.any { incomingArtist ->
                        ArtistParser.isStrictSameArtist(previousArtist, incomingArtist)
                    }
                }
            if (!sharesStrictArtist) {
                ambiguous.add(validIsrc)
                observations.remove(validIsrc)
                return
            }

            for (incomingArtist in incomingArtists) {
                if (previous.none { ArtistParser.isStrictSameArtist(it, incomingArtist) }) {
                    previous.add(incomingArtist)
                }
            }
        }

        fun build(): Set<String> {
            observations.clear()
            return ambiguous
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
        val errors: List<String>,
    ) {
        val isSuccess: Boolean
            get() = when {
                eventsCreated > 0 -> true
                duplicatesSkipped > 0 || shortPlaysSkipped > 0 -> true
                errors.isNotEmpty() -> false
                else -> false
            }
    }

    data class StagedInput(
        val file: File,
        val displayName: String,
    )

    private data class ImportCheckpoint(
        val sourceIndex: Int,
        val validRowsProcessed: Int,
    )

    private class CaseInsensitiveKey(
        private val value: String,
    ) {
        private val hash: Int = caseInsensitiveTrimmedHash(value)

        override fun hashCode(): Int = hash

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is CaseInsensitiveKey) return false
            return hash == other.hash && equalsTrimmedIgnoreCase(value, other.value)
        }
    }

    private class TrackArtistKey(
        private val trackId: Long,
        private val artist: String,
    ) {
        private val hash: Int = 31 * trackId.hashCode() + caseInsensitiveTrimmedHash(artist)

        override fun hashCode(): Int = hash

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is TrackArtistKey) return false
            return trackId == other.trackId &&
                hash == other.hash &&
                equalsTrimmedIgnoreCase(artist, other.artist)
        }
    }

    private data class WorkbookSource(
        val file: File,
        val displayName: String,
    )

    private class IndexedTrack(
        val id: Long,
        val title: String,
        val artist: String,
        val album: String?,
        val hasPrimaryArtist: Boolean,
        val isPlaceholderArtist: Boolean,
        val durationMs: Long,
        val isrc: String?,
        var baseArtistLinked: Boolean = false,
        var metadataSynced: Boolean = false,
    ) {
        val durationOrNull: Long? get() = if (durationMs > 0L) durationMs else null

        fun copyWith(
            artist: String = this.artist,
            album: String? = this.album,
            hasPrimaryArtist: Boolean = this.hasPrimaryArtist,
            isPlaceholderArtist: Boolean = this.isPlaceholderArtist,
            durationMs: Long = this.durationMs,
            isrc: String? = this.isrc,
            baseArtistLinked: Boolean = this.baseArtistLinked,
            metadataSynced: Boolean = this.metadataSynced,
        ): IndexedTrack =
            IndexedTrack(
                id = id,
                title = title,
                artist = artist,
                album = album,
                hasPrimaryArtist = hasPrimaryArtist,
                isPlaceholderArtist = isPlaceholderArtist,
                durationMs = durationMs,
                isrc = isrc,
                baseArtistLinked = baseArtistLinked,
                metadataSynced = metadataSynced,
            )
    }

    private class DeezerTrackIndex(
        var isComplete: Boolean = true,
    ) {
        private var indexedCount = 0
        val byId = HashMap<Long, IndexedTrack>(2048)
        val byIsrc = HashMap<String, Long>(2048)
        val byTitle = HashMap<CaseInsensitiveKey, Any>(2048)
        val aliases = HashMap<String, Long>(64)

        fun aliasKey(title: String, artist: String): String =
            "${title.trim().lowercase(Locale.ROOT)}|${artist.trim().lowercase(Locale.ROOT)}"

        fun put(track: IndexedTrack) {
            val previous = byId[track.id]
            if (previous == null && indexedCount >= MAX_INDEXED_TRACKS) {
                isComplete = false
                return
            }
            byId[track.id] = track
            if (previous == null) {
                indexedCount++
            }
            addToTitleBucket(track)
        }

        fun update(updated: IndexedTrack) {
            val existing = byId[updated.id]
            if (existing === updated) return
            if (existing != null) {
                byId[updated.id] = updated
                addToTitleBucket(updated)
            } else {
                put(updated)
            }
        }

        @Suppress("UNCHECKED_CAST")
        private fun addToTitleBucket(track: IndexedTrack) {
            val key = CaseInsensitiveKey(track.title)
            when (val existing = byTitle[key]) {
                null -> byTitle[key] = track
                is IndexedTrack -> {
                    if (existing.id == track.id) {
                        byTitle[key] = track
                    } else {
                        byTitle[key] = arrayListOf(existing, track)
                    }
                }
                is MutableList<*> -> {
                    val list = existing as MutableList<IndexedTrack>
                    val idx = list.indexOfFirst { it.id == track.id }
                    if (idx >= 0) list[idx] = track else list.add(track)
                }
            }
        }

        @Suppress("UNCHECKED_CAST")
        fun candidatesByTitle(title: String): List<IndexedTrack> {
            val bucket = byTitle[CaseInsensitiveKey(title)] ?: return emptyList()
            return when (bucket) {
                is IndexedTrack -> listOf(bucket)
                is List<*> -> bucket as List<IndexedTrack>
                else -> emptyList()
            }
        }

        fun clear() {
            indexedCount = 0
            byId.clear()
            byIsrc.clear()
            byTitle.clear()
            aliases.clear()
        }
    }

    private data class ResolvedTrack(
        val trackId: Long,
        val isNewTrack: Boolean,
        val indexed: IndexedTrack,
    )

    private val importMutex = Mutex()

    private val _importState = MutableStateFlow<ImportState>(ImportState.Idle)
    val importState: StateFlow<ImportState> = _importState.asStateFlow()

    /**
     * Copies the selected SAF document into app-private storage before WorkManager
     * takes ownership of the import. This removes any dependency on a provider's
     * persistable-URI support: the worker can restart after process death and still
     * read the exact file the user selected.
     */
    suspend fun stageImportFile(
        context: Context,
        uri: Uri,
    ): File = stageImportFileWithName(context, uri).file

    suspend fun stageImportFileWithName(
        context: Context,
        uri: Uri,
    ): StagedInput =
        withContext(Dispatchers.IO) {
            val appContext = context.applicationContext
            val directory = ensureStagingDir(appContext)
            cleanupStaleStagedFiles(directory)

            val rawName = getFileName(appContext, uri)
            val displayName = sanitizeDisplayName(rawName ?: "deezer-data.xlsx")
            val suffix = stagedExtensionFor(rawName)
            val staged = File.createTempFile(STAGED_IMPORT_PREFIX, suffix, directory)
            try {
                copyUriWithLimit(appContext, uri, staged, MAX_FILE_SIZE_BYTES, directory)
                StagedInput(staged, displayName)
            } catch (failure: Throwable) {
                runCatching { staged.delete() }
                throw failure
            }
        }

    suspend fun stageImportFiles(
        context: Context,
        uris: List<Uri>,
    ): List<StagedInput> =
        withContext(Dispatchers.IO) {
            val appContext = context.applicationContext
            val directory = ensureStagingDir(appContext)
            cleanupStaleStagedFiles(directory)

            val staged = ArrayList<StagedInput>(uris.size)
            var totalBytes = 0L
            try {
                for (uri in uris) {
                    coroutineContext.ensureActive()
                    val remaining = (MAX_TOTAL_STAGED_BYTES - totalBytes).coerceAtLeast(0L)
                    if (remaining <= 0L) {
                        throw IOException("This Deezer export is too large to import safely on this device")
                    }
                    val rawName = getFileName(appContext, uri)
                    val displayName = sanitizeDisplayName(rawName ?: "deezer-data.xlsx")
                    val suffix = stagedExtensionFor(rawName)
                    val file = File.createTempFile(STAGED_IMPORT_PREFIX, suffix, directory)
                    try {
                        val copied =
                            copyUriWithLimit(
                                context = appContext,
                                uri = uri,
                                destination = file,
                                maxBytes = minOf(MAX_FILE_SIZE_BYTES, remaining),
                                diskCheckDir = directory,
                            )
                        totalBytes += copied
                        staged.add(StagedInput(file, displayName))
                    } catch (failure: Throwable) {
                        runCatching { file.delete() }
                        throw failure
                    }
                }
                staged
            } catch (failure: Throwable) {
                staged.forEach { input -> runCatching { input.file.delete() } }
                throw failure
            }
        }

    fun writeImportManifest(
        context: Context,
        inputs: List<StagedInput>,
    ): File {
        val dir = ensureStagingDir(context.applicationContext)
        val runId = UUID.randomUUID().toString()
        val manifest = File(dir, "$STAGED_MANIFEST_PREFIX$runId.txt")
        manifest.writeText(
            inputs.joinToString("\n") { "${it.file.absolutePath}\t${sanitizeDisplayName(it.displayName)}" },
            Charsets.UTF_8,
        )
        return manifest
    }

    fun cleanupImportManifest(
        context: Context,
        manifestPath: String?,
    ) {
        if (manifestPath.isNullOrBlank()) return
        val directory = File(context.applicationContext.filesDir, STAGED_IMPORT_DIR)
        val canonicalDirectory = runCatching { directory.canonicalFile }.getOrNull() ?: return
        val manifest = runCatching { File(manifestPath).canonicalFile }.getOrNull() ?: return
        val owned =
            manifest.parentFile == canonicalDirectory &&
                manifest.name.startsWith(STAGED_MANIFEST_PREFIX) &&
                manifest.name.endsWith(".txt", ignoreCase = true)
        if (!owned) return

        val referenced =
            runCatching {
                manifest.readLines(Charsets.UTF_8).mapNotNull { line ->
                    line.substringBefore('\t').takeIf { it.isNotBlank() }
                }
            }.getOrDefault(emptyList())
        referenced.forEach { path -> deleteStagedImportFile(context, path) }
        runCatching { checkpointFileFor(manifest).delete() }
        if (manifest.exists() && !manifest.delete()) {
            Log.w(TAG, "Could not delete Deezer import manifest")
        }
    }

    fun deleteStagedImportFile(
        context: Context,
        filePath: String?,
    ) {
        if (filePath.isNullOrBlank()) return
        val directory = File(context.applicationContext.filesDir, STAGED_IMPORT_DIR)
        val canonicalDirectory = runCatching { directory.canonicalFile }.getOrNull() ?: return
        val file = runCatching { File(filePath).canonicalFile }.getOrNull() ?: return

        val owned =
            file.parentFile == canonicalDirectory &&
                file.name.startsWith(STAGED_IMPORT_PREFIX) &&
                ALLOWED_STAGED_SUFFIXES.any { file.name.endsWith(it, ignoreCase = true) }
        if (owned) {
            runCatching { checkpointFileFor(file).delete() }
            if (file.exists() && !file.delete()) {
                Log.w(TAG, "Could not delete staged Deezer import file")
            }
        }
    }

    suspend fun importFromManifest(
        context: Context,
        manifestPath: String,
    ): ImportResult =
        importMutex.withLock {
            withContext(Dispatchers.IO) {
                val appContext = context.applicationContext
                val manifestFile = File(manifestPath)
                if (!manifestFile.isFile || !manifestFile.canRead()) {
                    val msg = "Deezer import failed"
                    _importState.value = ImportState.Error(msg)
                    return@withContext ImportResult(0, 0, 0, 0, 0, 0, listOf(msg))
                }
                val inputs =
                    manifestFile.readLines(Charsets.UTF_8).mapNotNull { line ->
                        val parts = line.split('\t')
                        val path = parts.firstOrNull()?.trim().orEmpty()
                        if (path.isEmpty()) return@mapNotNull null
                        val file = File(path)
                        if (!file.isFile || !file.canRead()) return@mapNotNull null
                        val label = sanitizeDisplayName(parts.getOrNull(1) ?: file.name)
                        StagedInput(file, label)
                    }
                if (inputs.isEmpty()) {
                    val msg = "No Deezer listening-history entries were found in this export"
                    _importState.value = ImportState.Error(msg)
                    return@withContext ImportResult(0, 0, 0, 0, 0, 0, listOf(msg))
                }
                importLocalFilesInternal(
                    appContext = appContext,
                    inputs = inputs,
                    checkpointFile = checkpointFileFor(manifestFile),
                )
            }
        }

    suspend fun importFromUri(
        context: Context,
        uri: Uri,
        displayNameOverride: String? = null,
    ): ImportResult =
        importMutex.withLock {
            withContext(Dispatchers.IO) {
                val appContext = context.applicationContext
                cleanupStaleTempFiles(appContext.cacheDir)

                val resolvedName =
                    sanitizeDisplayName(
                        displayNameOverride
                            ?: getFileName(appContext, uri)
                            ?: "deezer-data.xlsx",
                    )
                _importState.value = ImportState.Parsing(resolvedName)

                val localStaged = localFileOrNull(uri)
                if (localStaged != null) {
                    if (localStaged.length() > MAX_FILE_SIZE_BYTES) {
                        val result =
                            ImportResult(
                                0, 0, 0, 0, 0, 0,
                                listOf("This Deezer export is too large to import safely on this device"),
                            )
                        _importState.value = ImportState.Error(result.errors.first())
                        return@withContext result
                    }
                    return@withContext importLocalFilesInternal(
                        appContext = appContext,
                        inputs = listOf(StagedInput(localStaged, resolvedName)),
                        checkpointFile = checkpointFileFor(localStaged),
                    )
                }

                val declaredSize = getFileSize(appContext, uri)
                if (declaredSize != null && declaredSize > MAX_FILE_SIZE_BYTES) {
                    val result =
                        ImportResult(
                            0, 0, 0, 0, 0, 0,
                            listOf("This Deezer export is too large to import safely on this device"),
                        )
                    _importState.value = ImportState.Error(result.errors.first())
                    return@withContext result
                }

                var tempFile: File? = null
                try {
                    val suffix = stagedExtensionFor(resolvedName)
                    tempFile = File.createTempFile(TEMP_FILE_PREFIX, suffix, appContext.cacheDir)
                    copyUriWithLimit(appContext, uri, tempFile, MAX_FILE_SIZE_BYTES, appContext.cacheDir)
                    importLocalFilesInternal(
                        appContext = appContext,
                        inputs = listOf(StagedInput(tempFile, resolvedName)),
                        checkpointFile = null,
                    )
                } catch (e: CancellationException) {
                    _importState.value = ImportState.Idle
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Deezer import failed", e)
                    val msg = userFacingError(e)
                    val result = ImportResult(0, 0, 0, 0, 0, 0, listOf(msg))
                    _importState.value = ImportState.Error(msg)
                    result
                } finally {
                    tempFile?.let { file ->
                        if (file.exists() && !file.delete()) {
                            Log.w(TAG, "Could not delete temporary Deezer import file")
                        }
                    }
                }
            }
        }

    private suspend fun importLocalFilesInternal(
        appContext: Context,
        inputs: List<StagedInput>,
        checkpointFile: File?,
    ): ImportResult {
        val tempDir = File(appContext.cacheDir, "$TEMP_DIR_NAME-${UUID.randomUUID()}")
        val errors = mutableListOf<String>()
        var importStarted = false
        try {
            if (!tempDir.exists() && !tempDir.mkdirs()) {
                throw IOException("Could not prepare Deezer import workspace")
            }

            val firstLabel = inputs.first().displayName
            _importState.value = ImportState.Parsing(firstLabel)

            // Expand any outer .zip containers into runnable .xlsx workbooks.
            val workbooks = ArrayList<WorkbookSource>()
            var totalExtractedBytes = 0L
            for (input in inputs) {
                coroutineContext.ensureActive()
                val expanded =
                    expandWorkbookSources(
                        input = input,
                        tempDir = tempDir,
                        remainingBudget = { (MAX_TOTAL_STAGED_BYTES - totalExtractedBytes).coerceAtLeast(0L) },
                        onBytesExtracted = { totalExtractedBytes += it },
                    )
                workbooks.addAll(expanded)
            }
            if (workbooks.isEmpty()) {
                throw IllegalArgumentException(
                    "This XLSX does not contain Deezer's 10_listeningHistory listening-history sheet",
                )
            }

            val minimumPlayDurationMs =
                TrackingRulesPreferences(appContext).minimumPlayDurationMs

            // Pass 1: lightweight streaming scan across all workbooks to detect incoming
            // ambiguous ISRCs without retaining Entry lists in RAM. When there is a single
            // workbook (the common case), keep its opened handle alive so Pass 2 reuses the
            // already-parsed (and potentially disk-spilled) sharedStrings table without re-reading it.
            val detector = AmbiguousIsrcDetector(minimumPlayDurationMs)
            val pass1Context = coroutineContext
            var singleWorkbookHandle: DeezerXlsxParser.WorkbookHandle? = null
            val result =
                try {
                    if (workbooks.size == 1) {
                        val wb = workbooks.single()
                        _importState.value = ImportState.Parsing(wb.displayName)
                        val handle =
                            DeezerXlsxParser.openWorkbook(
                                file = wb.file,
                                spillDir = tempDir,
                                cancellationCheck = { pass1Context.ensureActive() },
                            )
                        singleWorkbookHandle = handle
                        handle.streamIsrcRows(cancellationCheck = { pass1Context.ensureActive() }) { trackName, artistName, isrc, msPlayed ->
                            detector.observe(trackName, artistName, isrc, msPlayed)
                        }
                    } else {
                        for (workbook in workbooks) {
                            pass1Context.ensureActive()
                            _importState.value = ImportState.Parsing(workbook.displayName)
                            DeezerXlsxParser.streamIsrcRows(
                                file = workbook.file,
                                spillDir = tempDir,
                                cancellationCheck = { pass1Context.ensureActive() },
                            ) { trackName, artistName, isrc, msPlayed ->
                                detector.observe(trackName, artistName, isrc, msPlayed)
                            }
                        }
                    }
                    val incomingAmbiguousIsrcs = detector.build()

                    importStarted = true
                    importWorkbooksStreaming(
                        workbooks = workbooks,
                        reusedSingleHandle = singleWorkbookHandle,
                        spillDir = tempDir,
                        incomingAmbiguousIsrcs = incomingAmbiguousIsrcs,
                        errors = errors,
                        minimumPlayDurationMs = minimumPlayDurationMs,
                        checkpointFile = checkpointFile,
                    )
                } finally {
                    runCatching { singleWorkbookHandle?.close() }
                }

            if (result.totalEntries == 0) {
                throw IllegalArgumentException("No valid Deezer listening history entries found")
            }

            if (result.eventsCreated >= 5_000 || result.tracksImported >= 1_000) {
                runCatching {
                    databaseOptimization.checkpointWal()
                    databaseOptimization.analyzeDatabase()
                }
            }

            if (result.tracksImported > 0 || result.eventsCreated > 0 || result.duplicatesSkipped > 0) {
                try {
                    EnrichmentWorker.schedulePostImportEnrichment(
                        appContext,
                        result.tracksImported.toLong(),
                    )
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to schedule post-import enrichment", e)
                }
            }

            checkpointFile?.let { runCatching { it.delete() } }
            _importState.value = ImportState.Completed(result)
            return result
        } catch (e: CancellationException) {
            _importState.value = ImportState.Idle
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Deezer import failed", e)
            addCappedError(errors, userFacingError(e))
            val result = ImportResult(0, 0, 0, 0, 0, 0, errors.toList())
            _importState.value = ImportState.Error(errors.firstOrNull() ?: "Deezer import failed")
            return result
        } finally {
            if (importStarted) {
                try {
                    statsRepository.invalidateCache()
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to invalidate stats after Deezer import", e)
                }
            }
            runCatching { tempDir.deleteRecursively() }
        }
    }

    private suspend fun expandWorkbookSources(
        input: StagedInput,
        tempDir: File,
        remainingBudget: () -> Long,
        onBytesExtracted: (Long) -> Unit,
    ): List<WorkbookSource> {
        val file = input.file
        val extracted = ArrayList<WorkbookSource>()
        var zipEntryCount = 0

        val isZip =
            try {
                ZipFile(file).use { zip ->
                    if (zip.getEntry("xl/workbook.xml") != null) {
                        return listOf(WorkbookSource(file, input.displayName))
                    }
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        coroutineContext.ensureActive()
                        val entry = entries.nextElement()
                        zipEntryCount++
                        if (zipEntryCount > MAX_OUTER_ZIP_ENTRIES) {
                            throw IllegalArgumentException(
                                "Deezer XLSX is too large to import safely: too many entries",
                            )
                        }
                        if (entry.name.equals("xl/workbook.xml", ignoreCase = true)) {
                            // Direct XLSX with non-standard casing; delete any partially extracted files.
                            extracted.forEach { runCatching { it.file.delete() } }
                            return listOf(WorkbookSource(file, input.displayName))
                        }
                        if (entry.isDirectory) continue
                        val normalized = entry.name.replace('\\', '/')
                        if (normalized.split('/').any { it == ".." }) continue
                        if (normalized.lowercase(Locale.ROOT).contains("__macosx/")) continue
                        val base = normalized.substringAfterLast('/')
                        if (base.startsWith("._") || base.startsWith(".")) continue
                        if (!base.endsWith(".xlsx", ignoreCase = true)) continue

                        if (extracted.size >= MAX_XLSX_FILES_IN_ZIP) break
                        val cap = minOf(MAX_FILE_SIZE_BYTES, remainingBudget())
                        if (cap <= 0L) {
                            throw IOException("This Deezer export is too large to import safely on this device")
                        }
                        val outFile = File(tempDir, "nested_${extracted.size}.xlsx")
                        try {
                            val written =
                                zip.getInputStream(entry).use { entryStream ->
                                    copyStreamWithLimit(entryStream, outFile, cap, tempDir)
                                }
                            onBytesExtracted(written)
                            extracted.add(WorkbookSource(outFile, sanitizeDisplayName(base)))
                        } catch (failure: Throwable) {
                            runCatching { outFile.delete() }
                            throw failure
                        }
                    }
                }
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalArgumentException) {
                throw e
            } catch (e: IOException) {
                if (e.message?.contains("too large", ignoreCase = true) == true) throw e
                false
            }

        if (!isZip || extracted.isEmpty()) {
            // Non-ZIP or ZIP without nested .xlsx: let XLSX parser report the exact user-facing error.
            return listOf(WorkbookSource(file, input.displayName))
        }
        return extracted
    }

    private suspend fun importWorkbooksStreaming(
        workbooks: List<WorkbookSource>,
        reusedSingleHandle: DeezerXlsxParser.WorkbookHandle?,
        spillDir: File,
        incomingAmbiguousIsrcs: Set<String>,
        errors: MutableList<String>,
        minimumPlayDurationMs: Long,
        checkpointFile: File?,
    ): ImportResult {
        val ambiguousIsrcs = incomingAmbiguousIsrcs.toHashSet()
        val trackIndex = buildImportTrackIndex(ambiguousIsrcs)
        val artistCache = artistLinkingService.preloadBulkArtistCache()
        val session =
            StreamingImportSession(
                trackIndex = trackIndex,
                initialArtistCache = artistCache,
                ambiguousIsrcs = ambiguousIsrcs,
                errors = errors,
                minimumPlayDurationMs = minimumPlayDurationMs,
                knownTotalEntries = 0,
            )

        val checkpoint = checkpointFile?.let(::readCheckpoint)
        val totalWorkbookBytes = workbooks.sumOf { it.file.length().coerceAtLeast(1L) }.coerceAtLeast(1L)
        var completedWorkbookBytes = 0L
        var totalMalformedRows = 0
        var totalEntriesSeen = 0
        var lastProgressEmitAt = 0L

        try {
            for ((workbookIndex, workbook) in workbooks.withIndex()) {
                coroutineContext.ensureActive()
                val workbookSize = workbook.file.length().coerceAtLeast(1L)
                if (checkpoint != null && workbookIndex < checkpoint.sourceIndex) {
                    completedWorkbookBytes += workbookSize
                    continue
                }
                val startRowIndex =
                    if (checkpoint != null && workbookIndex == checkpoint.sourceIndex) {
                        checkpoint.validRowsProcessed
                    } else {
                        0
                    }

                val onBatch: suspend (DeezerXlsxParser.StreamBatch) -> Unit = { batch ->
                    session.ingestChunk(batch.entries)
                    checkpointFile?.let { writeCheckpoint(it, workbookIndex, batch.validRowsSeen) }

                    val now = System.currentTimeMillis()
                    if (now - lastProgressEmitAt >= PROGRESS_EMIT_INTERVAL_MS) {
                        lastProgressEmitAt = now
                        val withinFileFrac =
                            if (batch.totalBytes > 0L) {
                                (batch.bytesRead.toFloat() / batch.totalBytes.toFloat()).coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                        val overallFrac =
                            ((completedWorkbookBytes.toFloat() + workbookSize.toFloat() * withinFileFrac) /
                                totalWorkbookBytes.toFloat()).coerceIn(0f, 1f)
                        _importState.value =
                            ImportState.Importing(
                                current = session.processedEntries,
                                total = 0,
                                tracksImported = session.tracksImported,
                                eventsCreated = session.eventsCreated,
                                progressFraction = overallFrac,
                            )
                    }
                }

                val summary =
                    if (reusedSingleHandle != null && workbooks.size == 1) {
                        reusedSingleHandle.parseStreamingSuspend(
                            batchSize = FLUSH_BATCH_SIZE,
                            startRowIndex = startRowIndex,
                            onBatch = onBatch,
                        )
                    } else {
                        DeezerXlsxParser.parseStreamingSuspend(
                            file = workbook.file,
                            spillDir = spillDir,
                            batchSize = FLUSH_BATCH_SIZE,
                            startRowIndex = startRowIndex,
                            onBatch = onBatch,
                        )
                    }

                totalMalformedRows += summary.malformedRows
                totalEntriesSeen += summary.entriesEmitted + startRowIndex
                completedWorkbookBytes += workbookSize
                checkpointFile?.let { writeCheckpoint(it, workbookIndex + 1, 0) }
            }

            return session.finish(
                malformedRows = totalMalformedRows,
                totalValidEntries = totalEntriesSeen,
            )
        } finally {
            session.releaseCaches()
            trackIndex.clear()
            artistCache.clear()
            ambiguousIsrcs.clear()
        }
    }

    internal suspend fun importEntries(
        parsed: DeezerXlsxParser.ParseResult,
        errors: MutableList<String>,
        minimumPlayDurationMs: Long,
    ): ImportResult {
        val importContext = coroutineContext
        val ambiguousIsrcs =
            findIncomingAmbiguousIsrcs(
                parsed.entries,
                minimumPlayDurationMs = minimumPlayDurationMs,
            ) {
                importContext.ensureActive()
            }.toHashSet()

        val trackIndex = buildImportTrackIndex(ambiguousIsrcs)
        val artistCache = artistLinkingService.preloadBulkArtistCache()
        val session =
            StreamingImportSession(
                trackIndex = trackIndex,
                initialArtistCache = artistCache,
                ambiguousIsrcs = ambiguousIsrcs,
                errors = errors,
                minimumPlayDurationMs = minimumPlayDurationMs,
                knownTotalEntries = parsed.entries.size,
            )

        try {
            val total = parsed.entries.size
            var offset = 0
            while (offset < total) {
                coroutineContext.ensureActive()
                val end = minOf(offset + FLUSH_BATCH_SIZE, total)
                val chunk = parsed.entries.subList(offset, end)
                _importState.value =
                    ImportState.Importing(
                        current = offset,
                        total = total,
                        tracksImported = session.tracksImported,
                        eventsCreated = session.eventsCreated,
                        progressFraction = if (total > 0) offset.toFloat() / total.toFloat() else null,
                    )
                session.ingestChunk(chunk)
                offset = end
            }
            return session.finish(
                malformedRows = parsed.malformedRows,
                totalValidEntries = parsed.entries.size,
            )
        } finally {
            session.releaseCaches()
            trackIndex.clear()
            artistCache.clear()
            ambiguousIsrcs.clear()
        }
    }

    private suspend fun buildImportTrackIndex(
        ambiguousIsrcs: MutableSet<String>,
    ): DeezerTrackIndex {
        val index = DeezerTrackIndex(isComplete = true)
        val isrcByTrackId = HashMap<Long, String>()

        // Keyset-paginated ISRC preload prevents CursorWindow overflow on large libraries.
        try {
            var afterTrackId = 0L
            while (true) {
                coroutineContext.ensureActive()
                val page = enrichedMetadataDao.getTrackIsrcRefsAfter(afterTrackId, TRACK_INDEX_PAGE_SIZE)
                if (page.isEmpty()) break
                for (ref in page) {
                    val normalized = DeezerXlsxParser.normalizeIsrc(ref.isrc) ?: continue
                    isrcByTrackId.putIfAbsent(ref.trackId, normalized)
                    if (normalized in ambiguousIsrcs) continue
                    val existingTrackId = index.byIsrc[normalized]
                    when {
                        existingTrackId == null -> index.byIsrc[normalized] = ref.trackId
                        existingTrackId != ref.trackId -> {
                            index.byIsrc.remove(normalized)
                            ambiguousIsrcs.add(normalized)
                        }
                    }
                }
                afterTrackId = page.last().trackId
                if (page.size < TRACK_INDEX_PAGE_SIZE) break
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to preload ISRC index; falling back to incremental lookups", e)
            index.isComplete = false
        }

        // Keyset-paginated track preload avoids O(T^2) COLLATE NOCASE full table scans.
        try {
            var afterId = 0L
            var loaded = 0
            while (loaded < MAX_INDEXED_TRACKS) {
                coroutineContext.ensureActive()
                val page = trackDao.getImportTrackRowsAfter(afterId, TRACK_INDEX_PAGE_SIZE)
                if (page.isEmpty()) break
                for (row in page) {
                    val trimmedArtist = row.artist.trim()
                    index.put(
                        IndexedTrack(
                            id = row.id,
                            title = row.title,
                            artist = trimmedArtist,
                            album = row.album?.trim()?.takeIf { it.isNotEmpty() },
                            hasPrimaryArtist = row.primaryArtistId != null,
                            isPlaceholderArtist = isPlaceholderArtistName(trimmedArtist),
                            durationMs = row.duration ?: -1L,
                            isrc = isrcByTrackId[row.id],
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
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to preload Deezer track index; falling back to incremental lookups", e)
            index.isComplete = false
        }

        // Preload track aliases so renamed/merged tracks are respected even on ISRC rows.
        try {
            val rawAliases = trackAliasDao.getAllSync()
            for (alias in rawAliases) {
                index.aliases[index.aliasKey(alias.originalTitle, alias.originalArtist)] = alias.targetTrackId
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to preload track aliases", e)
        }

        return index
    }

    private inner class StreamingImportSession(
        private val trackIndex: DeezerTrackIndex,
        initialArtistCache: ArtistLinkingService.BulkArtistCache,
        private val ambiguousIsrcs: MutableSet<String>,
        private val errors: MutableList<String>,
        private val minimumPlayDurationMs: Long,
        private val knownTotalEntries: Int,
    ) {
        private var artistCache = initialArtistCache
        private val extraArtistCreditsPrepared = HashSet<TrackArtistKey>()
        private val fallbackCreatedTrackIds = LinkedHashSet<Long>()

        // Reusable per-chunk buffers eliminate 5 collection allocations per 1,000-row batch.
        private val eligibleBuffer = ArrayList<DeezerXlsxParser.Entry>(FLUSH_BATCH_SIZE)
        private val chunkEvents = ArrayList<ListeningEvent>(FLUSH_BATCH_SIZE)
        private val chunkNewTrackIds = HashSet<Long>(FLUSH_BATCH_SIZE)
        private val chunkNewMetadata = ArrayList<EnrichedMetadata>(FLUSH_BATCH_SIZE)
        private val chunkMetadataBackfills = LinkedHashMap<Long, DeezerXlsxParser.Entry>(64)

        private val deviceZone = ZoneId.systemDefault()
        private val fixedTzOffsetMinutes: Int? =
            if (deviceZone.rules.isFixedOffset) {
                deviceZone.rules.getOffset(Instant.EPOCH).totalSeconds / 60
            } else {
                null
            }

        var processedEntries = 0
            private set
        var tracksImported = 0
            private set
        var eventsCreated = 0
            private set
        var duplicatesSkipped = 0
            private set
        var shortPlaysSkipped = 0
            private set

        fun releaseCaches() {
            extraArtistCreditsPrepared.clear()
            fallbackCreatedTrackIds.clear()
            eligibleBuffer.clear()
            chunkEvents.clear()
            chunkNewTrackIds.clear()
            chunkNewMetadata.clear()
            chunkMetadataBackfills.clear()
            artistCache.clear()
        }

        suspend fun ingestChunk(entries: List<DeezerXlsxParser.Entry>) {
            if (entries.isEmpty()) return

            eligibleBuffer.clear()
            for (i in entries.indices) {
                val entry = entries[i]
                processedEntries++
                if (!shouldImportDeezerPlay(entry.msPlayed, minimumPlayDurationMs)) {
                    shortPlaysSkipped++
                } else {
                    eligibleBuffer.add(entry)
                }
            }
            if (eligibleBuffer.isEmpty()) return

            val chunkNow = System.currentTimeMillis()
            chunkEvents.clear()
            chunkNewTrackIds.clear()
            chunkNewMetadata.clear()
            chunkMetadataBackfills.clear()

            try {
                var chunkTracksCreated = 0
                var chunkEventsInserted = 0
                var chunkEventsSkipped = 0

                transactionRunner.run {
                    for (i in eligibleBuffer.indices) {
                        if (i % 100 == 0) coroutineContext.ensureActive()
                        val entry = eligibleBuffer[i]
                        val safeIsrc = entry.isrc?.takeIf { it !in ambiguousIsrcs }

                        val resolved =
                            resolveTrackIndexed(
                                entry = entry,
                                safeIsrc = safeIsrc,
                            )
                        var currentIndexed = resolved.indexed

                        if (resolved.isNewTrack) {
                            chunkTracksCreated++
                            chunkNewTrackIds.add(resolved.trackId)
                            currentIndexed =
                                linkDeezerArtistsForNewTrackBulk(currentIndexed, artistCache)
                            currentIndexed.baseArtistLinked = true
                            currentIndexed.metadataSynced = true
                            trackIndex.update(currentIndexed)

                            chunkNewMetadata.add(
                                EnrichedMetadata(
                                    trackId = resolved.trackId,
                                    albumTitle = entry.albumName,
                                    artistName = entry.artistName,
                                    isrc = safeIsrc,
                                    enrichmentStatus = EnrichmentStatus.PENDING,
                                    cacheTimestamp = chunkNow,
                                ),
                            )
                            if (safeIsrc != null) {
                                trackIndex.byIsrc.putIfAbsent(safeIsrc, resolved.trackId)
                            }
                        } else {
                            // Fast path: when base artist is already linked and matches this row's
                            // artist string, skip all HashSet/String/ArtistParser work completely.
                            val sameBaseArtist =
                                currentIndexed.baseArtistLinked &&
                                    equalsTrimmedIgnoreCase(currentIndexed.artist, entry.artistName)
                            if (!sameBaseArtist) {
                                val artistKey = TrackArtistKey(resolved.trackId, entry.artistName)
                                if (artistKey !in extraArtistCreditsPrepared) {
                                    try {
                                        val linked =
                                            preserveAdditionalDeezerArtistCreditsBulk(
                                                indexed = currentIndexed,
                                                rawArtistName = entry.artistName,
                                                artistCache = artistCache,
                                            )
                                        if (linked !== currentIndexed) {
                                            currentIndexed = linked
                                            trackIndex.update(currentIndexed)
                                        }
                                        if (equalsTrimmedIgnoreCase(currentIndexed.artist, entry.artistName)) {
                                            currentIndexed.baseArtistLinked = true
                                        } else {
                                            extraArtistCreditsPrepared.add(artistKey)
                                        }
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        Log.w(TAG, "Failed to preserve an additional Deezer artist credit", e)
                                        addCappedError(errors, "An additional artist credit could not be saved")
                                    }
                                }
                            }

                            val hasNewIsrc = currentIndexed.isrc == null && safeIsrc != null
                            val hasNewAlbum = currentIndexed.album == null && entry.albumName != null
                            if (!currentIndexed.metadataSynced || hasNewIsrc || hasNewAlbum) {
                                chunkMetadataBackfills[resolved.trackId] = entry
                                currentIndexed.metadataSynced = true
                                if (hasNewIsrc || hasNewAlbum) {
                                    currentIndexed =
                                        currentIndexed.copyWith(
                                            isrc = currentIndexed.isrc ?: safeIsrc,
                                            album = currentIndexed.album ?: entry.albumName,
                                            metadataSynced = true,
                                        )
                                    trackIndex.update(currentIndexed)
                                }
                                if (safeIsrc != null) {
                                    trackIndex.byIsrc.putIfAbsent(safeIsrc, resolved.trackId)
                                }
                            }
                        }

                        chunkEvents.add(
                            buildListeningEvent(
                                trackId = resolved.trackId,
                                knownDurationMs = currentIndexed.durationOrNull,
                                entry = entry,
                            ),
                        )
                        if (extraArtistCreditsPrepared.size > MAX_CACHE_SIZE) {
                            extraArtistCreditsPrepared.clear()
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
                        chunkNewMetadata.chunked(METADATA_UPSERT_BATCH).forEach { rows ->
                            try {
                                enrichedMetadataDao.insertAllIfAbsent(rows)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Log.w(TAG, "Failed to batch-insert Deezer enriched metadata", e)
                                addCappedError(errors, "Metadata for a Deezer track could not be saved")
                            }
                        }
                    }

                    if (chunkMetadataBackfills.isNotEmpty()) {
                        try {
                            applyMetadataBackfillsBatch(chunkMetadataBackfills, chunkNow)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.w(TAG, "Failed to backfill Deezer metadata batch", e)
                            addCappedError(errors, "Metadata for a Deezer track could not be saved")
                        }
                    }
                }

                tracksImported += chunkTracksCreated
                eventsCreated += chunkEventsInserted
                duplicatesSkipped += chunkEventsSkipped
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Chunk transaction failed (${eligibleBuffer.size} entries), falling back per-entry", e)
                // The rolled-back transaction may have inserted tracks/artists into in-memory
                // caches whose rows no longer exist in SQLite. Reset caches before fallback.
                trackIndex.clear()
                trackIndex.isComplete = false
                artistCache = ArtistLinkingService.BulkArtistCache(isComplete = false)
                extraArtistCreditsPrepared.clear()

                ingestChunkFallbackPerEntry(eligibleBuffer, chunkNow)
            } finally {
                eligibleBuffer.clear()
                chunkEvents.clear()
                chunkNewTrackIds.clear()
                chunkNewMetadata.clear()
                chunkMetadataBackfills.clear()
            }
        }

        private suspend fun ingestChunkFallbackPerEntry(
            eligible: List<DeezerXlsxParser.Entry>,
            nowMs: Long,
        ) {
            runWithOrphanCleanupOnAbort(
                createdTrackIds = fallbackCreatedTrackIds,
                cleanup = { ids -> cleanupOrphanedCreatedTracks(ids) },
            ) {
                for (entry in eligible) {
                    coroutineContext.ensureActive()
                    try {
                        val safeIsrc = entry.isrc?.takeIf { it !in ambiguousIsrcs }
                        val resolved = resolveTrackFromDb(entry, safeIsrc)
                        var currentIndexed = resolved.indexed
                        if (resolved.isNewTrack) {
                            fallbackCreatedTrackIds.add(resolved.trackId)
                            tracksImported++
                            currentIndexed =
                                linkDeezerArtistsForNewTrackBulk(currentIndexed, artistCache)
                        } else {
                            try {
                                currentIndexed =
                                    preserveAdditionalDeezerArtistCreditsBulk(
                                        indexed = currentIndexed,
                                        rawArtistName = entry.artistName,
                                        artistCache = artistCache,
                                    )
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Log.w(TAG, "Failed to preserve an additional Deezer artist credit", e)
                                addCappedError(errors, "An additional artist credit could not be saved")
                            }
                        }

                        try {
                            applyMetadataBackfillsBatch(mapOf(resolved.trackId to entry), nowMs)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.w(TAG, "Failed to preserve Deezer metadata for track ${resolved.trackId}", e)
                            addCappedError(errors, "Metadata for a Deezer track could not be saved")
                        }

                        val event =
                            buildListeningEvent(
                                trackId = resolved.trackId,
                                knownDurationMs = currentIndexed.durationOrNull,
                                entry = entry,
                            )
                        val singleResult = listeningEventDao.insertAllBatchedWithDedup(listOf(event))
                        eventsCreated += singleResult.inserted
                        duplicatesSkipped += singleResult.skipped
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to import a Deezer history row", e)
                        addCappedError(errors, "A listening-history row could not be imported")
                    }
                }
            }
        }

        suspend fun finish(
            malformedRows: Int,
            totalValidEntries: Int,
        ): ImportResult {
            if (errors.isNotEmpty() && fallbackCreatedTrackIds.isNotEmpty()) {
                val removed = cleanupOrphanedCreatedTracks(fallbackCreatedTrackIds)
                tracksImported = (tracksImported - removed).coerceAtLeast(0)
            }
            val finalTotal = if (knownTotalEntries > 0) knownTotalEntries else totalValidEntries
            _importState.value =
                ImportState.Importing(
                    current = finalTotal,
                    total = finalTotal,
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
                totalEntries = totalValidEntries + malformedRows,
                errors = errors.toList(),
            )
        }

        private fun buildListeningEvent(
            trackId: Long,
            knownDurationMs: Long?,
            entry: DeezerXlsxParser.Entry,
        ): ListeningEvent {
            val endTimestamp = entry.listenedAtMillis
            val startTimestamp = (endTimestamp - entry.msPlayed).coerceAtLeast(0L)
            val completionPercentage =
                computeDeezerCompletionPercentage(
                    msPlayed = entry.msPlayed,
                    knownDurationMs = knownDurationMs,
                )
            val tzOffset =
                fixedTzOffsetMinutes ?: DeviceTimeZone.offsetMinutesAt(startTimestamp, deviceZone)
            return ListeningEvent(
                track_id = trackId,
                timestamp = startTimestamp,
                playDuration = entry.msPlayed,
                completionPercentage = completionPercentage,
                source = IMPORT_SOURCE,
                wasSkipped = isDeezerSkip(entry.msPlayed, completionPercentage),
                isReplay = false,
                estimatedDurationMs = knownDurationMs,
                pauseCount = 0,
                sessionId = null,
                endTimestamp = endTimestamp,
                tzOffsetMinutes = tzOffset,
            )
        }

        private suspend fun resolveTrackIndexed(
            entry: DeezerXlsxParser.Entry,
            safeIsrc: String?,
        ): ResolvedTrack {
            // 1. Authoritative non-ambiguous ISRC lookup
            if (safeIsrc != null) {
                trackIndex.byIsrc[safeIsrc]?.let { trackId ->
                    val existing =
                        trackIndex.byId[trackId]
                            ?: trackDao.getTrackById(trackId)?.let { toIndexedTrack(it, safeIsrc) }
                    if (existing != null && titlesCompatibleForIsrc(existing.title, entry.trackName)) {
                        val updated = backfillExistingTrack(existing, entry.artistName, entry.albumName)
                        trackIndex.update(updated)
                        return ResolvedTrack(updated.id, isNewTrack = false, indexed = updated)
                    }
                }
            }

            // 2. When the in-memory index is complete, resolve in O(1) without DB scans.
            if (trackIndex.isComplete) {
                val sameTitleCandidates = trackIndex.candidatesByTitle(entry.trackName)
                val incomingIsrc = entry.isrc

                if (incomingIsrc != null) {
                    val compatibleCandidates =
                        sameTitleCandidates.filter { candidate ->
                            candidate.isrc == null || candidate.isrc == incomingIsrc
                        }
                    val matched =
                        matchIndexedIsrcCandidate(
                            entry = entry,
                            compatibleCandidates = compatibleCandidates,
                        )
                    if (matched != null) {
                        val updated = backfillExistingTrack(matched, entry.artistName, entry.albumName)
                        trackIndex.update(updated)
                        return ResolvedTrack(updated.id, isNewTrack = false, indexed = updated)
                    }

                    // Check user rename/merge alias before creating a new row.
                    val aliasTarget = resolveIndexedAlias(entry.trackName, entry.artistName, incomingIsrc)
                    if (aliasTarget != null) {
                        val updated = backfillExistingTrack(aliasTarget, entry.artistName, entry.albumName)
                        trackIndex.update(updated)
                        return ResolvedTrack(updated.id, isNewTrack = false, indexed = updated)
                    }

                    return createDeezerTrackIndexed(entry, safeIsrc)
                }

                // Rows without ISRC: exact title+artist -> alias -> fuzzy artist -> create
                val exactMatch =
                    sameTitleCandidates.firstOrNull { candidate ->
                        candidate.artist.equals(entry.artistName, ignoreCase = true)
                    }
                if (exactMatch != null) {
                    val updated = backfillExistingTrack(exactMatch, entry.artistName, entry.albumName)
                    trackIndex.update(updated)
                    return ResolvedTrack(updated.id, isNewTrack = false, indexed = updated)
                }

                val aliasTarget = resolveIndexedAlias(entry.trackName, entry.artistName, requiredIsrc = null)
                if (aliasTarget != null) {
                    val updated = backfillExistingTrack(aliasTarget, entry.artistName, entry.albumName)
                    trackIndex.update(updated)
                    return ResolvedTrack(updated.id, isNewTrack = false, indexed = updated)
                }

                val incomingArtist = entry.artistName
                if (incomingArtist.isNotEmpty()) {
                    val fuzzyMatch =
                        sameTitleCandidates.firstOrNull { candidate ->
                            candidate.artist.isNotEmpty() &&
                                (candidate.artist.contains(incomingArtist, ignoreCase = true) ||
                                    incomingArtist.contains(candidate.artist, ignoreCase = true))
                        }
                    if (fuzzyMatch != null) {
                        val updated = backfillExistingTrack(fuzzyMatch, entry.artistName, entry.albumName)
                        trackIndex.update(updated)
                        return ResolvedTrack(updated.id, isNewTrack = false, indexed = updated)
                    }
                }

                return createDeezerTrackIndexed(entry, safeIsrc = null)
            }

            // 3. Fallback to DB when library exceeds MAX_INDEXED_TRACKS or index failed to preload.
            val dbResolved = resolveTrackFromDb(entry, safeIsrc)
            trackIndex.put(dbResolved.indexed)
            return dbResolved
        }

        private fun matchIndexedIsrcCandidate(
            entry: DeezerXlsxParser.Entry,
            compatibleCandidates: List<IndexedTrack>,
        ): IndexedTrack? {
            if (compatibleCandidates.isEmpty()) return null

            fun chooseByAlbum(candidates: List<IndexedTrack>): IndexedTrack? {
                if (candidates.isEmpty()) return null
                if (candidates.size == 1) {
                    return candidates.single().takeIf { candidate ->
                        albumsCompatibleForIsrcCandidate(candidate.album, entry.albumName)
                    }
                }
                val album = entry.albumName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
                return candidates
                    .filter { candidate ->
                        candidate.album?.trim()?.equals(album, ignoreCase = true) == true
                    }
                    .singleOrNull()
            }

            // 1. Complete artist string strictly equal
            val exactArtistCandidates =
                compatibleCandidates.filter { candidate ->
                    ArtistParser.isStrictSameArtist(candidate.artist, entry.artistName)
                }
            chooseByAlbum(exactArtistCandidates)?.let { return it }

            // 2. Placeholder / Unknown Artist promotion
            val placeholderCandidates =
                compatibleCandidates.filter { candidate ->
                    ArtistParser.isUnknownArtist(candidate.artist) ||
                        ArtistParser.isPlaceholderArtistName(candidate.artist)
                }
            chooseByAlbum(placeholderCandidates)?.let { return it }

            // 3. Individual credited artist strict match
            val incomingArtists = deezerArtistCredits(entry.artistName)
            val individualArtistCandidates =
                compatibleCandidates.filter { candidate ->
                    comparableArtistCredits(candidate.artist).any { candidateArtist ->
                        incomingArtists.any { incomingArtist ->
                            ArtistParser.isStrictSameArtist(candidateArtist, incomingArtist)
                        }
                    }
                }
            return chooseByAlbum(individualArtistCandidates)
        }

        private fun resolveIndexedAlias(
            title: String,
            artist: String,
            requiredIsrc: String?,
        ): IndexedTrack? {
            if (trackIndex.aliases.isEmpty()) return null
            val targetId = trackIndex.aliases[trackIndex.aliasKey(title, artist)] ?: return null
            val target = trackIndex.byId[targetId] ?: return null
            if (requiredIsrc != null && target.isrc != null && target.isrc != requiredIsrc) {
                return null
            }
            return target
        }

        private suspend fun resolveTrackFromDb(
            entry: DeezerXlsxParser.Entry,
            safeIsrc: String?,
        ): ResolvedTrack {
            entry.isrc?.let { isrc ->
                if (safeIsrc != null) {
                    trackIndex.byIsrc[safeIsrc]?.let { trackId ->
                        trackRepository.getById(trackId).first()?.let { existingTrack ->
                            if (titlesCompatibleForIsrc(existingTrack.title, entry.trackName)) {
                                val updated =
                                    backfillExistingTrack(
                                        toIndexedTrack(existingTrack, safeIsrc),
                                        entry.artistName,
                                        entry.albumName,
                                    )
                                return ResolvedTrack(updated.id, isNewTrack = false, indexed = updated)
                            }
                        }
                    }
                }

                val sameTitleCandidates = trackRepository.findCandidatesByTitle(entry.trackName)
                val compatibleCandidates = ArrayList<IndexedTrack>(sameTitleCandidates.size)
                for (candidate in sameTitleCandidates) {
                    val candidateIsrc =
                        enrichedMetadataDao.forTrackSync(candidate.id)?.isrc
                            ?.let(DeezerXlsxParser::normalizeIsrc)
                    if (candidateIsrc == null || candidateIsrc == isrc) {
                        compatibleCandidates.add(toIndexedTrack(candidate, candidateIsrc))
                    }
                }

                matchIndexedIsrcCandidate(entry, compatibleCandidates)?.let { matched ->
                    val updated = backfillExistingTrack(matched, entry.artistName, entry.albumName)
                    return ResolvedTrack(updated.id, isNewTrack = false, indexed = updated)
                }

                // Check alias table before creating a new track on DB fallback path.
                trackAliasDao.findAliasTargetTrack(entry.trackName, entry.artistName)?.let { target ->
                    val targetIsrc =
                        enrichedMetadataDao.forTrackSync(target.id)?.isrc
                            ?.let(DeezerXlsxParser::normalizeIsrc)
                    if (targetIsrc == null || targetIsrc == isrc) {
                        val updated =
                            backfillExistingTrack(
                                toIndexedTrack(target, targetIsrc),
                                entry.artistName,
                                entry.albumName,
                            )
                        return ResolvedTrack(updated.id, isNewTrack = false, indexed = updated)
                    }
                }

                return createDeezerTrackIndexed(entry, safeIsrc)
            }

            val resolution =
                trackResolver.resolve(
                    TrackResolver.Query(
                        title = entry.trackName,
                        artist = entry.artistName,
                        album = entry.albumName,
                    ),
                )
            val indexed = toIndexedTrack(resolution.track, isrc = null)
            return ResolvedTrack(resolution.trackId, resolution.isNewTrack, indexed)
        }

        private suspend fun createDeezerTrackIndexed(
            entry: DeezerXlsxParser.Entry,
            safeIsrc: String?,
        ): ResolvedTrack {
            val track =
                Track(
                    title = entry.trackName,
                    artist = entry.artistName,
                    album = entry.albumName,
                    duration = null,
                    albumArtUrl = null,
                    spotifyId = null,
                    youtubeId = null,
                    musicbrainzId = null,
                    primaryArtistId = null,
                    contentType = "MUSIC",
                )
            val id = trackRepository.insert(track)
            val trimmedArtist = track.artist.trim()
            val indexed =
                IndexedTrack(
                    id = id,
                    title = track.title,
                    artist = trimmedArtist,
                    album = track.album?.trim()?.takeIf { it.isNotEmpty() },
                    hasPrimaryArtist = false,
                    isPlaceholderArtist = isPlaceholderArtistName(trimmedArtist),
                    durationMs = -1L,
                    isrc = safeIsrc,
                )
            trackIndex.put(indexed)
            return ResolvedTrack(id, isNewTrack = true, indexed = indexed)
        }

        private suspend fun backfillExistingTrack(
            existing: IndexedTrack,
            incomingArtist: String,
            incomingAlbum: String?,
        ): IndexedTrack {
            // Fast path: 99%+ of existing tracks already have a real artist and either
            // already have an album or the incoming row has no album to fill.
            val needsAlbum = existing.album == null && !incomingAlbum.isNullOrBlank()
            if (!existing.isPlaceholderArtist && !needsAlbum) {
                return existing
            }

            var current = existing

            if (current.isPlaceholderArtist && !isPlaceholderArtistName(incomingArtist)) {
                val cleanArtist = incomingArtist.trim()
                try {
                    trackDao.updateArtistString(current.id, cleanArtist)
                    trackDao.updatePrimaryArtistId(current.id, null)
                    current =
                        current.copyWith(
                            artist = cleanArtist,
                            hasPrimaryArtist = false,
                            isPlaceholderArtist = false,
                            baseArtistLinked = false,
                        )
                    current = relinkPromotedDeezerArtists(current, artistCache)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to replace an unknown artist from Deezer metadata", e)
                }
            }

            if (current.album == null && !incomingAlbum.isNullOrBlank()) {
                val cleanAlbum = incomingAlbum.trim()
                if (cleanAlbum.isNotEmpty()) {
                    try {
                        trackDao.setTrackAlbum(current.id, cleanAlbum)
                        current = current.copyWith(album = cleanAlbum)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to fill a missing album from Deezer metadata", e)
                    }
                }
            }

            return current
        }

        private suspend fun applyMetadataBackfillsBatch(
            entriesByTrackId: Map<Long, DeezerXlsxParser.Entry>,
            nowMs: Long,
        ) {
            if (entriesByTrackId.isEmpty()) return
            val existingByTrackId = HashMap<Long, EnrichedMetadata>(entriesByTrackId.size)
            entriesByTrackId.keys.toList().chunked(900).forEach { chunk ->
                enrichedMetadataDao.forTracksSync(chunk).forEach { row ->
                    existingByTrackId[row.trackId] = row
                }
            }

            val toInsert = ArrayList<EnrichedMetadata>()
            for ((trackId, entry) in entriesByTrackId) {
                val safeIsrc = entry.isrc?.takeIf { it !in ambiguousIsrcs }
                val existing = existingByTrackId[trackId]
                if (existing == null) {
                    toInsert.add(
                        EnrichedMetadata(
                            trackId = trackId,
                            albumTitle = entry.albumName,
                            artistName = entry.artistName,
                            isrc = safeIsrc,
                            enrichmentStatus = EnrichmentStatus.PENDING,
                            cacheTimestamp = nowMs,
                        ),
                    )
                    continue
                }

                var updated = existing
                var changed = false
                val storedIsrc = updated.isrc?.let(DeezerXlsxParser::normalizeIsrc)
                if (storedIsrc == null && safeIsrc != null) {
                    updated = updated.copy(isrc = safeIsrc)
                    changed = true
                }
                if (updated.albumTitle.isNullOrBlank() && !entry.albumName.isNullOrBlank()) {
                    updated = updated.copy(albumTitle = entry.albumName)
                    changed = true
                }
                if (
                    updated.artistName.isNullOrBlank() ||
                    ArtistParser.isUnknownArtist(updated.artistName.orEmpty()) ||
                    ArtistParser.isPlaceholderArtistName(updated.artistName.orEmpty())
                ) {
                    updated = updated.copy(artistName = entry.artistName)
                    changed = true
                }
                if (changed) {
                    enrichedMetadataDao.update(updated)
                }
            }

            if (toInsert.isNotEmpty()) {
                toInsert.chunked(METADATA_UPSERT_BATCH).forEach { batch ->
                    enrichedMetadataDao.insertAllIfAbsent(batch)
                }
            }
        }
    }

    private fun toIndexedTrack(track: Track, isrc: String?): IndexedTrack {
        val trimmedArtist = track.artist.trim()
        return IndexedTrack(
            id = track.id,
            title = track.title,
            artist = trimmedArtist,
            album = track.album?.trim()?.takeIf { it.isNotEmpty() },
            hasPrimaryArtist = track.primaryArtistId != null,
            isPlaceholderArtist = isPlaceholderArtistName(trimmedArtist),
            durationMs = track.duration ?: -1L,
            isrc = isrc,
        )
    }

    private suspend fun linkDeezerArtistsForNewTrackBulk(
        indexed: IndexedTrack,
        artistCache: ArtistLinkingService.BulkArtistCache,
    ): IndexedTrack {
        return try {
            val credits =
                deezerArtistCredits(indexed.artist)
                    .filterNot(::isPlaceholderArtistName)
            if (credits.isEmpty()) return indexed

            if (credits.size == 1) {
                val artist = artistLinkingService.getOrCreateArtistCached(credits[0], artistCache)
                trackArtistDao.insert(
                    TrackArtist(
                        trackId = indexed.id,
                        artistId = artist.id,
                        role = ArtistRole.PRIMARY,
                        creditOrder = 0,
                    ),
                )
                trackDao.updatePrimaryArtistId(indexed.id, artist.id)
                return indexed.copyWith(hasPrimaryArtist = true)
            }

            val artists =
                credits
                    .map { artistLinkingService.getOrCreateArtistCached(it, artistCache) }
                    .distinctBy { it.id }
            if (artists.isEmpty()) return indexed

            val junctions =
                artists.mapIndexed { index, artist ->
                    TrackArtist(
                        trackId = indexed.id,
                        artistId = artist.id,
                        role = if (index == 0) ArtistRole.PRIMARY else ArtistRole.PERFORMER,
                        creditOrder = index,
                    )
                }
            trackArtistDao.insertAll(junctions)
            trackDao.updatePrimaryArtistId(indexed.id, artists.first().id)
            indexed.copyWith(hasPrimaryArtist = true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to link artists for Deezer track ${indexed.id}", e)
            indexed
        }
    }

    private suspend fun relinkPromotedDeezerArtists(
        indexed: IndexedTrack,
        artistCache: ArtistLinkingService.BulkArtistCache,
    ): IndexedTrack {
        return try {
            val artists =
                deezerArtistCredits(indexed.artist)
                    .filterNot { artist ->
                        ArtistParser.isUnknownArtist(artist) ||
                            ArtistParser.isPlaceholderArtistName(artist)
                    }
                    .map { artistLinkingService.getOrCreateArtistCached(it, artistCache) }
                    .distinctBy { it.id }

            if (artists.isEmpty()) return indexed

            trackArtistDao.deleteAllForTrack(indexed.id)
            val junctions =
                artists.mapIndexed { index, artist ->
                    TrackArtist(
                        trackId = indexed.id,
                        artistId = artist.id,
                        role = if (index == 0) ArtistRole.PRIMARY else ArtistRole.PERFORMER,
                        creditOrder = index,
                    )
                }
            trackArtistDao.insertAll(junctions)
            trackDao.updatePrimaryArtistId(indexed.id, artists.first().id)
            indexed.copyWith(hasPrimaryArtist = true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to relink the promoted Deezer artist", e)
            indexed
        }
    }

    private suspend fun preserveAdditionalDeezerArtistCreditsBulk(
        indexed: IndexedTrack,
        rawArtistName: String,
        artistCache: ArtistLinkingService.BulkArtistCache,
    ): IndexedTrack {
        val credits =
            deezerArtistCredits(rawArtistName)
                .map { it.trim() }
                .filter { credited ->
                    credited.isNotBlank() &&
                        !ArtistParser.isUnknownArtist(credited) &&
                        !ArtistParser.isPlaceholderArtistName(credited)
                }
        if (credits.isEmpty()) return indexed

        val resolvedArtists =
            credits
                .map { artistLinkingService.getOrCreateArtistCached(it, artistCache) }
                .distinctBy { it.id }
        if (resolvedArtists.isEmpty()) return indexed

        val existingRelationships = trackArtistDao.getRelationshipsForTrack(indexed.id)
        val existingArtistIds = existingRelationships.mapTo(HashSet()) { it.artistId }
        var nextOrder = (existingRelationships.maxOfOrNull { it.creditOrder } ?: -1) + 1

        val newJunctions = ArrayList<TrackArtist>()
        resolvedArtists.forEachIndexed { index, artist ->
            if (artist.id !in existingArtistIds) {
                newJunctions.add(
                    TrackArtist(
                        trackId = indexed.id,
                        artistId = artist.id,
                        role = if (index == 0) ArtistRole.PRIMARY else ArtistRole.PERFORMER,
                        creditOrder = nextOrder++,
                    ),
                )
            }
        }
        if (newJunctions.isNotEmpty()) {
            trackArtistDao.insertAll(newJunctions)
        }

        if (!indexed.hasPrimaryArtist) {
            trackDao.updatePrimaryArtistId(indexed.id, resolvedArtists.first().id)
            return indexed.copyWith(hasPrimaryArtist = true)
        }
        return indexed
    }

    private suspend fun cleanupOrphanedCreatedTracks(
        createdTrackIds: Set<Long>,
    ): Int {
        if (createdTrackIds.isEmpty()) return 0

        val trackIdsWithEvents = HashSet<Long>()
        createdTrackIds.toList().chunked(900).forEach { chunk ->
            trackIdsWithEvents.addAll(listeningEventDao.getTrackIdsWithEvents(chunk))
        }

        val orphanedTrackIds = orphanedCreatedTrackIds(createdTrackIds, trackIdsWithEvents)
        var removed = 0
        for (trackId in orphanedTrackIds) {
            val result = trackRepository.deleteTrackWithAllData(trackId)
            if (result.success) removed++
        }
        if (removed > 0) {
            Log.i(TAG, "Removed $removed orphaned tracks left by an interrupted Deezer import")
        }
        return removed
    }

    private fun comparableArtistCredits(value: String): List<String> =
        buildList {
            val cleaned = value.trim()
            if (cleaned.isNotEmpty()) add(cleaned)
            addAll(deezerArtistCredits(value))
            addAll(ArtistParser.getAllArtists(value))
        }.distinctBy { ArtistParser.normalizeForSearch(it) }

    private fun ensureStagingDir(appContext: Context): File {
        val directory = File(appContext.filesDir, STAGED_IMPORT_DIR)
        if (!directory.exists() && !directory.mkdirs()) {
            throw IOException("Could not prepare Deezer import storage")
        }
        return directory
    }

    private fun checkpointFileFor(ownerFile: File): File =
        File(ownerFile.parentFile, "${ownerFile.name}.checkpoint")

    private fun readCheckpoint(file: File): ImportCheckpoint? {
        if (!file.isFile) return null
        return runCatching {
            val parts = file.readText(Charsets.UTF_8).trim().split('\t')
            if (parts.size < 2) null else ImportCheckpoint(parts[0].toInt(), parts[1].toInt())
        }.getOrNull()
    }

    private fun writeCheckpoint(file: File, sourceIndex: Int, validRowsProcessed: Int) {
        runCatching {
            file.writeText("$sourceIndex\t$validRowsProcessed", Charsets.UTF_8)
        }
    }

    private suspend fun copyUriWithLimit(
        context: Context,
        uri: Uri,
        destination: File,
        maxBytes: Long,
        diskCheckDir: File,
    ): Long {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("Could not open Deezer export")
        return input.use { source ->
            copyStreamWithLimit(source, destination, maxBytes, diskCheckDir)
        }
    }

    private suspend fun copyStreamWithLimit(
        source: InputStream,
        destination: File,
        maxBytes: Long,
        diskCheckDir: File,
    ): Long {
        if (diskCheckDir.usableSpace in 1L until MIN_FREE_DISK_HEADROOM_BYTES) {
            throw IOException("This Deezer export is too large to import safely on this device")
        }
        var total = 0L
        FileOutputStream(destination).use { output ->
            val buffer = ByteArray(IO_BUFFER_SIZE)
            while (true) {
                coroutineContext.ensureActive()
                val count = source.read(buffer)
                if (count < 0) break
                total += count
                if (total > maxBytes) {
                    throw IOException("This Deezer export is too large to import safely on this device")
                }
                output.write(buffer, 0, count)
            }
        }
        return total
    }

    private fun cleanupStaleStagedFiles(directory: File) {
        val cutoff = System.currentTimeMillis() - STAGED_IMPORT_MAX_AGE_MS
        directory.listFiles()
            ?.asSequence()
            ?.filter { file ->
                file.isFile &&
                    (file.name.startsWith(STAGED_IMPORT_PREFIX) || file.name.startsWith(STAGED_MANIFEST_PREFIX)) &&
                    file.lastModified() < cutoff
            }
            ?.forEach { file ->
                if (!file.delete()) {
                    Log.w(TAG, "Could not delete stale staged Deezer import file")
                }
            }
    }

    private fun cleanupStaleTempFiles(cacheDir: File) {
        cacheDir.listFiles()
            ?.asSequence()
            ?.filter { file ->
                (file.isFile && file.name.startsWith(TEMP_FILE_PREFIX)) ||
                    (file.isDirectory && file.name.startsWith(TEMP_DIR_NAME))
            }
            ?.forEach { file ->
                if (!file.deleteRecursively()) {
                    Log.w(TAG, "Could not delete stale Deezer import temp file")
                }
            }
    }

    private fun getFileSize(context: Context, uri: Uri): Long? {
        if (uri.scheme == "file") {
            return uri.path?.let { File(it) }?.takeIf { it.isFile }?.length()
        }
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val index = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (index >= 0 && !cursor.isNull(index)) cursor.getLong(index) else null
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to read Deezer export size", e)
            null
        }
    }

    private fun getFileName(context: Context, uri: Uri): String? {
        if (uri.scheme == "file") {
            return uri.path?.let { File(it).name }
        }
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) cursor.getString(index) else null
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to read Deezer export name", e)
            null
        }
    }

    private fun addCappedError(errors: MutableList<String>, message: String) {
        if (errors.size < MAX_ERRORS) errors.add(message)
        else if (errors.size == MAX_ERRORS) errors.add("…and more errors")
    }

    fun resetState() {
        _importState.value = ImportState.Idle
    }
}
