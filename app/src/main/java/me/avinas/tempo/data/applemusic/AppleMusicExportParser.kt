package me.avinas.tempo.data.applemusic

import com.squareup.moshi.JsonReader
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.zip.ZipException
import java.util.zip.ZipFile
import okio.buffer
import okio.source

/**
 * Reader for the Apple Music privacy export (privacy.apple.com → "Apple Media Services information").
 *
 * Layout Apple actually ships, verified against real exports and independent importers:
 *
 * ```
 * Apple Media Services information.zip          (outer; may appear as "- Part 1 of N.zip")
 * └── Apple_Media_Services.zip
 *     └── Apple Music Activity/
 *         ├── Apple Music Play Activity.csv                    <- the playback log
 *         ├── Apple Music - Track Play History.csv             <- "Artist - Track" strings
 *         └── Apple Music Library Tracks.json                  <- Title/Artist/Album objects
 * ```
 *
 * Nesting depth and part count both vary, so [extractSources] walks ZIPs recursively and every
 * matching leaf is parsed and concatenated.
 *
 * ## Why artist recovery is a join, not a column
 *
 * `Container Artist Name` is present in the play-activity header but is ALWAYS empty in real
 * exports (confirmed by Gudsfile/tracksy, which hardcodes `'Unknown Artist'`, and by
 * srevinsaju/apple-music-scrobble-importer, which joins sibling files to recover ~97%).
 * So an artist is recovered from the sibling files when possible and left as
 * [UNKNOWN_ARTIST] otherwise, for the enrichment pipeline to fill in by play count.
 */
class AppleMusicExportParser {

    companion object {
        const val UNKNOWN_ARTIST = "Unknown Artist"

        /**
         * Titles are compared case- and whitespace-insensitively across Apple's own files.
         *
         * Zero-regex single-pass implementation: avoids compiling a fresh `Regex` on every row
         * and returns the input unchanged when it is already normalised ASCII.
         */
        internal fun normaliseKey(raw: String): String {
            val len = raw.length
            var start = 0
            while (start < len && raw[start].isWhitespace()) start++
            var end = len
            while (end > start && raw[end - 1].isWhitespace()) end--
            if (start == end) return ""

            var alreadyNormal = (start == 0 && end == len)
            var hasNonAscii = false
            var prevSpace = false
            for (i in start until end) {
                val ch = raw[i]
                val code = ch.code
                if (code >= 128) {
                    hasNonAscii = true
                    alreadyNormal = false
                    break
                }
                if (ch in 'A'..'Z') {
                    alreadyNormal = false
                } else if (ch == ' ') {
                    if (prevSpace) alreadyNormal = false
                    prevSpace = true
                } else if (ch.isWhitespace()) {
                    alreadyNormal = false
                    prevSpace = true
                } else {
                    prevSpace = false
                }
            }
            if (alreadyNormal) return raw

            val source = if (hasNonAscii) raw.substring(start, end).lowercase() else raw
            val from = if (hasNonAscii) 0 else start
            val to = if (hasNonAscii) source.length else end
            val sb = StringBuilder(to - from)
            var inSpace = false
            for (i in from until to) {
                val ch = source[i]
                if (ch.isWhitespace()) {
                    if (!inSpace && sb.isNotEmpty()) {
                        sb.append(' ')
                        inSpace = true
                    }
                } else {
                    inSpace = false
                    sb.append(if (!hasNonAscii && ch in 'A'..'Z') (ch.code + 32).toChar() else ch)
                }
            }
            if (sb.isNotEmpty() && sb[sb.length - 1] == ' ') {
                sb.setLength(sb.length - 1)
            }
            return sb.toString()
        }

        /** Normalises dash variants (en/em dash) and whitespace when matching Apple's filenames. */
        private fun normaliseFileName(name: String): String {
            val replaced =
                if (name.indexOf('\u2013') >= 0 || name.indexOf('\u2014') >= 0) {
                    name.replace('\u2013', '-').replace('\u2014', '-')
                } else {
                    name
                }
            return normaliseKey(replaced)
        }

        private const val IO_BUFFER_SIZE = 64 * 1024
        private const val STREAM_BATCH_SIZE = 500

        // Real file names inside "Apple Music Activity/".
        internal const val PLAY_ACTIVITY_CSV = "Apple Music Play Activity.csv"
        internal const val TRACK_HISTORY_CSV = "Apple Music - Track Play History.csv"
        internal const val DAILY_TRACKS_CSV = "Apple Music - Play History Daily Tracks.csv"
        internal const val RECENTLY_PLAYED_CSV = "Apple Music - Recently Played Tracks.csv"
        internal const val LIBRARY_JSON = "Apple Music Library Tracks.json"

        private val PLAY_ACTIVITY_NORM = normaliseFileName(PLAY_ACTIVITY_CSV)
        private val LIBRARY_JSON_NORM = normaliseFileName(LIBRARY_JSON)
        private val COMPANION_HISTORY_CSVS_NORM = setOf(
            normaliseFileName(TRACK_HISTORY_CSV),
            normaliseFileName(DAILY_TRACKS_CSV),
            normaliseFileName(RECENTLY_PLAYED_CSV),
        )

        // Column headers as Apple emits them across export generations. Matched case/space-insensitively.
        private const val COL_SONG = "song name"
        private const val COL_CONTENT_NAME = "content name"
        private const val COL_ALBUM = "album name"
        private const val COL_CONTAINER_ALBUM = "container album name"
        private const val COL_ARTIST_NAME = "artist name"
        private const val COL_CONTAINER_ARTIST = "container artist name"
        private const val COL_MEDIA_TYPE = "media type"
        private const val COL_EVENT_TYPE = "event type"
        private const val COL_PLAY_DURATION = "play duration milliseconds"
        private const val COL_MEDIA_DURATION = "media duration in milliseconds"
        private const val COL_START = "event start timestamp"
        private const val COL_END = "event end timestamp"
        private const val COL_ORIGIN = "container origin type"
        private const val COL_TRACK_NAME = "track name"
        private const val COL_TRACK_DESCRIPTION = "track description"

        private const val AUDIO_MEDIA_TYPE = "AUDIO"
        private const val STREAM_RADIO_ORIGIN = "STREAM_RADIO_STATION"

        private const val MAX_ZIP_DEPTH = 4
        private const val MAX_NESTED_ZIP_BYTES = 1024L * 1024 * 1024
        private const val MAX_LEAF_BYTES = 512L * 1024 * 1024
        private const val MAX_TOTAL_EXTRACTED_BYTES = 1536L * 1024 * 1024
        private const val JSON_CANCEL_CHECK_INTERVAL = 500

        /** Guards against a hostile timestamp reaching cross-source reconciliation. */
        private const val MAX_FUTURE_SLACK_MS = 365L * 24 * 60 * 60 * 1000

        /** Nothing was played on Apple Music before the iTunes Store existed: older rows are junk. */
        private val MIN_TIMESTAMP_MS = LocalDate.of(2001, 1, 1)
            .atStartOfDay(ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli()

        /** A "song" longer than a day means the duration column is not what this build expects. */
        private const val MAX_MEDIA_DURATION_MS = 24L * 60 * 60 * 1000

        /**
         * Distinct strings worth canonicalising while reading plays. Past this the pool costs
         * more than the copies it saves, so later rows keep their own.
         */
        private const val MAX_INTERNED_STRINGS = 50_000

        private val LOCAL_TIMESTAMP_FORMATTERS = listOf(
            DateTimeFormatter.ISO_LOCAL_DATE_TIME,
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
        )
    }

    /** One play-activity row, after validation and artist recovery. */
    data class Entry(
        val trackName: String,
        val artistName: String,
        val albumName: String?,
        val playedAtMillis: Long,
        val msPlayed: Long,
        /** Track length reported by the export, when this build of Apple's export carries it. */
        val mediaDurationMs: Long?,
    )

    data class ParseResult(
        val entries: List<Entry>,
        val malformedRows: Int,
        val skippedNonAudioRows: Int,
        /** Rows whose artist came from a sibling file rather than the (always empty) column. */
        val artistRecoveredRows: Int,
    )

    data class StreamSummary(
        val entriesEmitted: Int,
        val malformedRows: Int,
        val skippedNonAudioRows: Int,
        val artistRecoveredRows: Int,
    )

    private data class Source(
        val name: String,
        val file: File,
        val ownedTempFile: Boolean,
    )

    private class ExtractionBudget(var remainingBytes: Long)

    private data class PreparedSources(
        val playActivitySources: List<Source>,
        val companionSources: List<Source>,
    )

    private fun prepareSources(
        input: File,
        tempDir: File,
        originalFileName: String?,
        cancellationCheck: () -> Unit,
    ): PreparedSources {
        val effectiveName = originalFileName?.takeIf { it.isNotBlank() } ?: input.name
        val inputIsZip = isZip(input)
        if (!inputIsZip && effectiveName.endsWith(".zip", ignoreCase = true)) {
            throw ZipException("The selected file is not a valid Apple Music export ZIP")
        }

        val budget = ExtractionBudget(MAX_TOTAL_EXTRACTED_BYTES)
        val sources =
            if (inputIsZip) {
                extractSources(input, 0, tempDir, budget, cancellationCheck)
            } else {
                listOf(Source(effectiveName, input, ownedTempFile = false))
            }

        val playActivityCsvs = sources.filter { normaliseFileName(it.name) == PLAY_ACTIVITY_NORM }
        // A user may hand over a bare CSV that was renamed by their browser or mail client.
        val resolvedPlayActivity =
            playActivityCsvs.ifEmpty {
                sources.filter { source ->
                    val norm = normaliseFileName(source.name)
                    if (norm in COMPANION_HISTORY_CSVS_NORM || norm == LIBRARY_JSON_NORM) return@filter false
                    source.name.endsWith(".csv", ignoreCase = true) ||
                        (!inputIsZip && !isLikelyBinary(source.file))
                }
            }
        if (resolvedPlayActivity.isEmpty()) {
            throw IllegalArgumentException("This file does not contain Apple Music play activity")
        }

        val playActivityFiles = resolvedPlayActivity.mapTo(HashSet()) { it.file }
        val companions = sources.filter { it.file !in playActivityFiles }
        return PreparedSources(resolvedPlayActivity, companions)
    }

    /**
     * Parses [input] into an in-memory [ParseResult], extracting intermediate files into [tempDir].
     *
     * Prefer [parseStreaming] for production imports so multi-hundred-thousand-row exports stay
     * bounded in heap memory.
     *
     * @param originalFileName Optional user-facing file name when [input] is a staged copy whose
     *   temp file name does not reflect the original extension.
     * @throws IllegalArgumentException when the archive carries no play-activity CSV at all.
     */
    fun parse(
        input: File,
        tempDir: File,
        originalFileName: String? = null,
        cancellationCheck: () -> Unit = {},
    ): ParseResult {
        val prepared = prepareSources(input, tempDir, originalFileName, cancellationCheck)
        val artistIndex = buildArtistIndex(prepared.companionSources, cancellationCheck)
        deleteOwnedTempFiles(prepared.companionSources)

        val entries = ArrayList<Entry>()
        val parser = PlayActivityRowParser(
            artistIndex = artistIndex,
            maxTimestampMs = System.currentTimeMillis() + MAX_FUTURE_SLACK_MS,
            internStrings = true,
        )
        prepared.playActivitySources.forEach { source ->
            try {
                readPlayActivityFile(source.file, parser, cancellationCheck) { entry, _ ->
                    entries += entry
                }
            } finally {
                if (source.ownedTempFile) runCatching { source.file.delete() }
            }
        }
        if (!parser.sawPlayActivityHeader) {
            throw IllegalArgumentException(
                "The Apple Music play-activity columns in this export are not supported",
            )
        }
        return ParseResult(
            entries = entries,
            malformedRows = parser.malformedRows,
            skippedNonAudioRows = parser.skippedNonAudio,
            artistRecoveredRows = parser.artistRecovered,
        )
    }

    /**
     * Streams plays from [input] in bounded batches so peak memory stays O(batch) even on
     * exports with hundreds of thousands of rows.
     *
     * Companion temp files are deleted as soon as the artist index is built, and each extracted
     * play-activity CSV is deleted as soon as it finishes streaming.
     */
    suspend fun parseStreaming(
        input: File,
        tempDir: File,
        originalFileName: String? = null,
        cancellationCheck: () -> Unit = {},
        onBatch: suspend (entries: List<Entry>, bytesRead: Long, totalBytes: Long) -> Unit,
    ): StreamSummary {
        val prepared = prepareSources(input, tempDir, originalFileName, cancellationCheck)
        val artistIndex = buildArtistIndex(prepared.companionSources, cancellationCheck)
        deleteOwnedTempFiles(prepared.companionSources)

        val totalBytes = prepared.playActivitySources.sumOf { it.file.length().coerceAtLeast(0L) }
        var completedFilesBytes = 0L
        var emitted = 0
        val batch = ArrayList<Entry>(STREAM_BATCH_SIZE)
        val parser = PlayActivityRowParser(
            artistIndex = artistIndex,
            maxTimestampMs = System.currentTimeMillis() + MAX_FUTURE_SLACK_MS,
            internStrings = false,
        )

        prepared.playActivitySources.forEach { source ->
            val fileLength = source.file.length().coerceAtLeast(0L)
            try {
                readPlayActivityFile(source.file, parser, cancellationCheck) { entry, fileBytesRead ->
                    batch.add(entry)
                    emitted++
                    if (batch.size >= STREAM_BATCH_SIZE) {
                        onBatch(batch, completedFilesBytes + fileBytesRead, totalBytes)
                        batch.clear()
                    }
                }
            } finally {
                completedFilesBytes += fileLength
                if (source.ownedTempFile) runCatching { source.file.delete() }
            }
        }

        if (batch.isNotEmpty()) {
            onBatch(batch, totalBytes, totalBytes)
            batch.clear()
        }

        if (!parser.sawPlayActivityHeader) {
            throw IllegalArgumentException(
                "The Apple Music play-activity columns in this export are not supported",
            )
        }

        return StreamSummary(
            entriesEmitted = emitted,
            malformedRows = parser.malformedRows,
            skippedNonAudioRows = parser.skippedNonAudio,
            artistRecoveredRows = parser.artistRecovered,
        )
    }

    private fun deleteOwnedTempFiles(sources: List<Source>) {
        for (source in sources) {
            if (source.ownedTempFile) runCatching { source.file.delete() }
        }
    }

    // ---------------------------------------------------------------------------------
    // Archive walking
    // ---------------------------------------------------------------------------------

    /**
     * Flattens [input] into the CSV/JSON leaves it contains, recursing through nested ZIPs.
     *
     * Everything is materialised on disk rather than held in memory: a real export can be well
     * over 100 MB, and Apple wraps a whole archive inside another one.
     */
    private fun extractSources(
        input: File,
        depth: Int,
        tempDir: File,
        budget: ExtractionBudget,
        cancellationCheck: () -> Unit,
    ): List<Source> {
        cancellationCheck()
        if (depth > MAX_ZIP_DEPTH) return emptyList()

        if (!isZip(input)) {
            return listOf(Source(input.name, input, ownedTempFile = false))
        }

        val collected = ArrayList<Source>()
        val zip =
            try {
                ZipFile(input)
            } catch (e: ZipException) {
                if (depth == 0) throw e
                return emptyList()
            }
        zip.use { archive ->
            val entries = archive.entries()
            while (entries.hasMoreElements()) {
                cancellationCheck()
                val entry = entries.nextElement()
                if (entry.isDirectory) continue

                val entryPath = entry.name.replace('\\', '/')
                if (entryPath.startsWith("__MACOSX/", ignoreCase = true) ||
                    entryPath.contains("/__MACOSX/", ignoreCase = true)
                ) {
                    continue
                }
                val name = entryPath.substringAfterLast('/').ifEmpty { entryPath }
                if (name.startsWith("._")) continue

                val lower = name.lowercase()
                when {
                    lower.endsWith(".zip") -> {
                        val nested = File.createTempFile("apple_nested_", ".zip", tempDir)
                        try {
                            copyLimited(archive.getInputStream(entry), nested, MAX_NESTED_ZIP_BYTES, budget, cancellationCheck)
                            collected += extractSources(nested, depth + 1, tempDir, budget, cancellationCheck)
                        } catch (e: ZipException) {
                            // Ignore corrupt unrelated nested archives inside the outer export.
                        } finally {
                            if (!nested.delete()) nested.deleteOnExit()
                        }
                    }

                    lower.endsWith(".csv") || lower.endsWith(".json") -> {
                        // Only the files the importer can actually use are materialised, so a
                        // multi-hundred-MB export does not get copied wholesale.
                        if (!isRelevantLeaf(name)) continue
                        val leaf = File.createTempFile(
                            "apple_leaf_",
                            ".${if (lower.endsWith(".csv")) "csv" else "json"}",
                            tempDir,
                        )
                        copyLimited(archive.getInputStream(entry), leaf, MAX_LEAF_BYTES, budget, cancellationCheck)
                        collected += Source(name, leaf, ownedTempFile = true)
                    }
                }
            }
        }
        return collected
    }

    private fun isRelevantLeaf(name: String): Boolean {
        val norm = normaliseFileName(name)
        return norm == PLAY_ACTIVITY_NORM ||
            norm == LIBRARY_JSON_NORM ||
            norm in COMPANION_HISTORY_CSVS_NORM
    }

    private fun isZip(file: File): Boolean =
        try {
            file.inputStream().use { stream ->
                val signature = ByteArray(4)
                if (stream.read(signature) < 4) return false
                // "PK\x03\x04" (local header), "PK\x05\x06" (empty archive), or "PK\x07\x08" (spanned).
                signature[0] == 'P'.code.toByte() &&
                    signature[1] == 'K'.code.toByte() &&
                    (
                        (signature[2] == 3.toByte() && signature[3] == 4.toByte()) ||
                            (signature[2] == 5.toByte() && signature[3] == 6.toByte()) ||
                            (signature[2] == 7.toByte() && signature[3] == 8.toByte())
                    )
            }
        } catch (e: IOException) {
            false
        }

    private fun isLikelyBinary(file: File): Boolean =
        try {
            file.inputStream().use { stream ->
                val sample = ByteArray(4096)
                val read = stream.read(sample)
                if (read <= 0) return false
                for (i in 0 until read) {
                    if (sample[i] == 0.toByte()) return true
                }
                false
            }
        } catch (e: IOException) {
            true
        }

    private fun copyLimited(
        source: InputStream,
        destination: File,
        limitBytes: Long,
        budget: ExtractionBudget,
        cancellationCheck: () -> Unit,
    ) {
        source.use { input ->
            FileOutputStream(destination).use { output ->
                val buffer = ByteArray(IO_BUFFER_SIZE)
                var total = 0L
                while (true) {
                    cancellationCheck()
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    budget.remainingBytes -= read
                    if (total > limitBytes || budget.remainingBytes < 0L) {
                        throw IOException("This Apple Music export contains an oversized file")
                    }
                    output.write(buffer, 0, read)
                }
            }
        }
    }

    // ---------------------------------------------------------------------------------
    // Artist recovery
    // ---------------------------------------------------------------------------------

    /**
     * Artist/album lookup recovered from the sibling files, keyed by normalised title.
     *
     * A title is not an identity: "Intro", "Interlude" and "Home" live on thousands of albums, and
     * the play-activity CSV never says which artist a row belongs to. When the sibling files
     * disagree about who owns a title it is dropped rather than resolved to a winner, because a
     * wrong artist both mislabels the play and makes `TrackResolver` merge two different songs
     * into one track, while [UNKNOWN_ARTIST] is repaired later by enrichment.
     */
    private class ArtistIndex {
        private val historyArtist = TitleValues()
        private val libraryArtist = TitleValues()
        private val libraryArtistByTitleAndAlbum = TitleValues()
        private val libraryAlbum = TitleValues()
        private val libraryDuration = TitleLongValues()
        private val libraryDurationByTitleAndAlbum = TitleLongValues()
        // Share identical artist/album strings across thousands of library tracks.
        private val valuePool = HashMap<String, String>()

        private fun internValue(value: String): String {
            val clean = value.trim()
            if (clean.isEmpty()) return ""
            return if (valuePool.size >= MAX_INTERNED_STRINGS) clean else valuePool.getOrPut(clean) { clean }
        }

        private fun titleAlbumKey(normalisedTitle: String, normalisedAlbum: String): String =
            "$normalisedTitle\u0000$normalisedAlbum"

        /**
         * Library metadata outranks the play-history strings.
         *
         * When the play row carries an album, `(title, album)` disambiguates shared titles
         * like "Intro" before falling back to title-only lookup. A library conflict never
         * falls back to history strings.
         */
        fun artistFor(normalisedTitle: String, normalisedAlbum: String? = null): String? {
            if (normalisedAlbum != null) {
                libraryArtistByTitleAndAlbum.value(titleAlbumKey(normalisedTitle, normalisedAlbum))
                    ?.let { return it }
            }
            if (libraryArtist.isConflicting(normalisedTitle)) return null
            return libraryArtist.value(normalisedTitle) ?: historyArtist.value(normalisedTitle)
        }

        fun albumFor(normalisedTitle: String): String? {
            if (libraryArtist.isConflicting(normalisedTitle)) return null
            return libraryAlbum.value(normalisedTitle)
        }

        fun durationFor(normalisedTitle: String, normalisedAlbum: String? = null): Long? {
            if (normalisedAlbum != null) {
                libraryDurationByTitleAndAlbum.value(titleAlbumKey(normalisedTitle, normalisedAlbum))
                    ?.let { return it }
            }
            if (libraryArtist.isConflicting(normalisedTitle)) return null
            return libraryDuration.value(normalisedTitle)
        }

        fun addHistoryArtist(title: String, artist: String) {
            val pooledArtist = internValue(artist)
            if (pooledArtist.isEmpty()) return
            historyArtist.put(normaliseKey(title), pooledArtist)
        }

        fun addLibraryTrack(
            title: String,
            artist: String?,
            album: String?,
            durationMs: Long? = null,
        ) {
            val titleKey = normaliseKey(title)
            val pooledArtist = artist?.let(::internValue)?.takeIf { it.isNotEmpty() }
            val pooledAlbum = album?.let(::internValue)?.takeIf { it.isNotEmpty() }
            val albumKey = pooledAlbum?.let(::normaliseKey)
            if (pooledArtist != null) {
                libraryArtist.put(titleKey, pooledArtist)
                if (albumKey != null) {
                    libraryArtistByTitleAndAlbum.put(titleAlbumKey(titleKey, albumKey), pooledArtist)
                }
            }
            if (pooledAlbum != null) {
                libraryAlbum.put(titleKey, pooledAlbum)
            }
            if (durationMs != null && durationMs in 1..MAX_MEDIA_DURATION_MS) {
                libraryDuration.put(titleKey, durationMs)
                if (albumKey != null) {
                    libraryDurationByTitleAndAlbum.put(titleAlbumKey(titleKey, albumKey), durationMs)
                }
            }
        }
    }

    /** Remembers the first value a key maps to and forgets the key once a value differs. */
    private class TitleValues {
        private val values = HashMap<String, String>()
        private val conflicting = HashSet<String>()

        fun put(normalisedKey: String, cleanValue: String) {
            if (cleanValue.isEmpty() || normalisedKey in conflicting) return
            val existing = values[normalisedKey]
            when {
                existing == null -> values[normalisedKey] = cleanValue
                existing === cleanValue || existing.equals(cleanValue, ignoreCase = true) -> Unit
                else -> {
                    values.remove(normalisedKey)
                    conflicting += normalisedKey
                }
            }
        }

        fun isConflicting(normalisedKey: String): Boolean = normalisedKey in conflicting

        fun value(normalisedKey: String): String? = values[normalisedKey]
    }

    private class TitleLongValues {
        private val values = HashMap<String, Long>()
        private val conflicting = HashSet<String>()

        fun put(normalisedKey: String, value: Long) {
            if (normalisedKey in conflicting) return
            val existing = values[normalisedKey]
            when {
                existing == null -> values[normalisedKey] = value
                existing == value -> Unit
                else -> {
                    values.remove(normalisedKey)
                    conflicting += normalisedKey
                }
            }
        }

        fun value(normalisedKey: String): Long? = values[normalisedKey]
    }

    private fun buildArtistIndex(
        sources: List<Source>,
        cancellationCheck: () -> Unit,
    ): ArtistIndex {
        val index = ArtistIndex()

        // "Artist - Track" strings across Track Play History, Play History Daily Tracks, and
        // Recently Played Tracks. Lower priority than the library JSON but far wider coverage.
        sources
            .filter { normaliseFileName(it.name) in COMPANION_HISTORY_CSVS_NORM }
            .forEach { source ->
                var trackColumn = -1
                source.file.inputStream().use { raw ->
                    BufferedInputStream(raw, IO_BUFFER_SIZE).use { buffered ->
                        CsvReader.read(
                            input = buffered,
                            cancellationCheck = cancellationCheck,
                            onHeader = { cells ->
                                val header = Header(cells)
                                trackColumn = header.firstIndexOf(COL_TRACK_DESCRIPTION, COL_TRACK_NAME)
                                if (trackColumn < 0) {
                                    null // Skip the rest of the file immediately.
                                } else {
                                    BooleanArray(trackColumn + 1).apply { this[trackColumn] = true }
                                }
                            },
                            onRow = { row ->
                                val combined = row.getOrNull(trackColumn)?.trim().orEmpty()
                                if (combined.isEmpty()) return@read
                                // Split on the FIRST " - " only: track titles legitimately contain " - ".
                                val separator = combined.indexOf(" - ")
                                if (separator <= 0) return@read
                                val artist = combined.substring(0, separator).trim()
                                val title = combined.substring(separator + 3).trim()
                                if (artist.isEmpty() || title.isEmpty()) return@read
                                index.addHistoryArtist(title, artist)
                            },
                        )
                    }
                }
            }

        sources
            .filter { normaliseFileName(it.name) == LIBRARY_JSON_NORM }
            .forEach { source -> readLibraryJson(source.file, index, cancellationCheck) }

        return index
    }

    /**
     * Streams [file] one library entry at a time using Moshi's [JsonReader], avoiding both
     * loading a large library JSON wholly into heap and `org.json`'s `"null"` coercion.
     */
    private fun readLibraryJson(
        file: File,
        index: ArtistIndex,
        cancellationCheck: () -> Unit,
    ) {
        try {
            file.source().buffer().use { buffered ->
                // Strip an optional UTF-8 BOM before handing the stream to Moshi's JsonReader.
                if (buffered.request(3) &&
                    buffered.buffer[0] == 0xEF.toByte() &&
                    buffered.buffer[1] == 0xBB.toByte() &&
                    buffered.buffer[2] == 0xBF.toByte()
                ) {
                    buffered.skip(3)
                }
                val reader = JsonReader.of(buffered).apply { isLenient = true }
                if (reader.peek() != JsonReader.Token.BEGIN_ARRAY) return
                reader.beginArray()
                var count = 0
                while (reader.hasNext()) {
                    if (++count % JSON_CANCEL_CHECK_INTERVAL == 0) cancellationCheck()
                    if (reader.peek() != JsonReader.Token.BEGIN_OBJECT) {
                        reader.skipValue()
                        continue
                    }
                    var title: String? = null
                    var artist: String? = null
                    var albumArtist: String? = null
                    var album: String? = null
                    var durationMs: Long? = null

                    reader.beginObject()
                    while (reader.hasNext()) {
                        when (reader.nextName()) {
                            "Title" -> title = readOptionalString(reader)
                            "Artist" -> artist = readOptionalString(reader)
                            "Album Artist" -> albumArtist = readOptionalString(reader)
                            "Album" -> album = readOptionalString(reader)
                            "Track Duration" -> durationMs = readOptionalPositiveLong(reader)
                            else -> reader.skipValue()
                        }
                    }
                    reader.endObject()

                    val cleanTitle = title?.trim().orEmpty()
                    if (cleanTitle.isEmpty()) continue
                    index.addLibraryTrack(
                        title = cleanTitle,
                        artist = artist ?: albumArtist,
                        album = album,
                        durationMs = durationMs,
                    )
                }
                reader.endArray()
            }
        } catch (e: Exception) {
            // Re-throw coroutine cancellation; a malformed library file must not sink the import.
            if (e is kotlinx.coroutines.CancellationException) throw e
            return
        }
    }

    private fun readOptionalString(reader: JsonReader): String? =
        when (reader.peek()) {
            JsonReader.Token.NULL -> {
                reader.nextNull<Unit>()
                null
            }
            JsonReader.Token.STRING ->
                reader.nextString()
                    .trim()
                    .takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
            else -> {
                reader.skipValue()
                null
            }
        }

    private fun readOptionalPositiveLong(reader: JsonReader): Long? =
        when (reader.peek()) {
            JsonReader.Token.NUMBER -> {
                val value = reader.nextDouble()
                if (value.isFinite() && value > 0.0) value.toLong() else null
            }
            JsonReader.Token.STRING -> {
                val value = reader.nextString().trim().toDoubleOrNull()
                if (value != null && value.isFinite() && value > 0.0) value.toLong() else null
            }
            JsonReader.Token.NULL -> {
                reader.nextNull<Unit>()
                null
            }
            else -> {
                reader.skipValue()
                null
            }
        }

    private fun normaliseKey(title: String): String = Companion.normaliseKey(title)

    // ---------------------------------------------------------------------------------
    // Play activity
    // ---------------------------------------------------------------------------------

    private class PlayActivityColumns(
        val song: Int,
        val start: Int,
        val end: Int,
        val duration: Int,
        val eventType: Int,
        val mediaType: Int,
        val origin: Int,
        val album: Int,
        val artistName: Int,
        val containerArtist: Int,
        val mediaDuration: Int,
    ) {
        fun keepMask(): BooleanArray {
            val maxCol = maxOf(
                song, start, end, duration, eventType, mediaType,
                origin, album, artistName, containerArtist, mediaDuration,
            )
            val mask = BooleanArray(maxCol + 1)
            if (song >= 0) mask[song] = true
            if (start >= 0) mask[start] = true
            if (end >= 0) mask[end] = true
            if (duration >= 0) mask[duration] = true
            if (eventType >= 0) mask[eventType] = true
            if (mediaType >= 0) mask[mediaType] = true
            if (origin >= 0) mask[origin] = true
            if (album >= 0) mask[album] = true
            if (artistName >= 0) mask[artistName] = true
            if (containerArtist >= 0) mask[containerArtist] = true
            if (mediaDuration >= 0) mask[mediaDuration] = true
            return mask
        }
    }

    private inner class PlayActivityRowParser(
        private val artistIndex: ArtistIndex,
        private val maxTimestampMs: Long,
        internStrings: Boolean,
    ) {
        // Only needed when building an in-memory List<Entry>; streaming mode discards each
        // batch after flushing so an intern pool would only waste heap.
        private val interned: HashMap<String, String>? = if (internStrings) HashMap() else null
        var malformedRows = 0
        var skippedNonAudio = 0
        var artistRecovered = 0
        var sawPlayActivityHeader = false

        private fun intern(value: String): String {
            val pool = interned ?: return value
            return if (pool.size >= MAX_INTERNED_STRINGS) value else pool.getOrPut(value) { value }
        }

        fun resolveColumns(headerCells: List<String>): PlayActivityColumns? {
            val header = Header(headerCells)
            val song = header.firstIndexOf(COL_SONG, COL_CONTENT_NAME)
            val start = header.indexOf(COL_START)
            val end = header.indexOf(COL_END)
            val duration = header.indexOf(COL_PLAY_DURATION)
            if (song < 0 || (start < 0 && end < 0) || duration < 0) {
                return null
            }
            sawPlayActivityHeader = true
            return PlayActivityColumns(
                song = song,
                start = start,
                end = end,
                duration = duration,
                eventType = header.indexOf(COL_EVENT_TYPE),
                mediaType = header.indexOf(COL_MEDIA_TYPE),
                origin = header.indexOf(COL_ORIGIN),
                album = header.firstIndexOf(COL_ALBUM, COL_CONTAINER_ALBUM),
                artistName = header.indexOf(COL_ARTIST_NAME),
                containerArtist = header.indexOf(COL_CONTAINER_ARTIST),
                mediaDuration = header.indexOf(COL_MEDIA_DURATION),
            )
        }

        fun parseRow(cols: PlayActivityColumns, row: List<String>): Entry? {
            if (cols.eventType >= 0) {
                val eventType = row.getOrNull(cols.eventType)?.trim().orEmpty()
                if (eventType.isNotEmpty() && isNonPlayEventType(eventType)) {
                    skippedNonAudio++
                    return null
                }
            }

            if (cols.mediaType >= 0) {
                val mediaType = row.getOrNull(cols.mediaType)?.trim().orEmpty()
                if (mediaType.isNotEmpty() && !mediaType.equals(AUDIO_MEDIA_TYPE, ignoreCase = true)) {
                    skippedNonAudio++
                    return null
                }
            }

            if (cols.origin >= 0) {
                val origin = row.getOrNull(cols.origin)?.trim().orEmpty()
                if (origin.equals(STREAM_RADIO_ORIGIN, ignoreCase = true)) {
                    skippedNonAudio++
                    return null
                }
            }

            // Apple logs a negative duration for some scrubs and interruptions. Reject
            // non-finite or >24h values as malformed instead of clamping to 24h (which would
            // fabricate a full day of listening time and risk overflowing endTimestamp).
            val rawMsPlayed = parseDoubleCell(cols.duration, row)
            if (rawMsPlayed != null && (!rawMsPlayed.isFinite() || rawMsPlayed > MAX_MEDIA_DURATION_MS)) {
                malformedRows++
                return null
            }
            val msPlayed = rawMsPlayed?.toLong()?.coerceAtLeast(0L) ?: 0L

            val title = row.getOrNull(cols.song)?.trim().orEmpty()
            val playedAt =
                cols.start.takeIf { it >= 0 }?.let { row.getOrNull(it)?.let { raw -> parseTimestamp(raw, maxTimestampMs) } }
                    ?: cols.end.takeIf { it >= 0 }?.let { col ->
                        row.getOrNull(col)?.let { raw -> parseTimestamp(raw, maxTimestampMs) }?.let { endMs ->
                            (endMs - msPlayed).takeIf { it >= MIN_TIMESTAMP_MS }
                        }
                    }
            if (title.isEmpty() || playedAt == null) {
                malformedRows++
                return null
            }

            val key = normaliseKey(title)
            val csvAlbum = cleanCell(cols.album, row)
            val normalisedAlbum = csvAlbum?.let(::normaliseKey)
            val columnArtist = cleanCell(cols.artistName, row) ?: cleanCell(cols.containerArtist, row)
            val recoveredArtist = if (columnArtist == null) artistIndex.artistFor(key, normalisedAlbum) else null
            val artist = columnArtist ?: recoveredArtist
            if (recoveredArtist != null) artistRecovered++

            val csvMediaDurationMs = parseDoubleCell(cols.mediaDuration, row)
                ?.takeIf { it.isFinite() }
                ?.toLong()
                // A bogus length would make a completed listen look like a skip and would
                // bake a nonsense duration into the track row.
                ?.takeIf { it in 1..MAX_MEDIA_DURATION_MS }
            val mediaDurationMs = csvMediaDurationMs ?: artistIndex.durationFor(key, normalisedAlbum)

            val album = csvAlbum ?: artistIndex.albumFor(key)

            return Entry(
                trackName = intern(title),
                artistName = intern(artist ?: UNKNOWN_ARTIST),
                albumName = album?.let { intern(it) },
                playedAtMillis = playedAt,
                msPlayed = msPlayed,
                mediaDurationMs = mediaDurationMs,
            )
        }
    }

    private inline fun readPlayActivityFile(
        file: File,
        rowParser: PlayActivityRowParser,
        noinline cancellationCheck: () -> Unit,
        onEntry: (Entry, Long) -> Unit,
    ) {
        var cols: PlayActivityColumns? = null
        file.inputStream().use { raw ->
            val counting = CountingInputStream(raw)
            BufferedInputStream(counting, IO_BUFFER_SIZE).use { buffered ->
                CsvReader.read(
                    input = buffered,
                    cancellationCheck = cancellationCheck,
                    onHeader = { cells ->
                        cols = rowParser.resolveColumns(cells)
                        cols?.keepMask()
                    },
                    onRow = { row ->
                        val resolved = cols ?: return@read
                        val entry = rowParser.parseRow(resolved, row) ?: return@read
                        onEntry(entry, counting.bytesRead)
                    },
                )
            }
        }
    }

    private fun isNonPlayEventType(value: String): Boolean =
        value.equals("LYRIC_DISPLAY", ignoreCase = true) ||
            value.equals("PLAY_START", ignoreCase = true)

    private fun parseDoubleCell(columnIndex: Int, row: List<String>): Double? {
        if (columnIndex < 0) return null
        val cell = row.getOrNull(columnIndex)?.trim() ?: return null
        if (cell.isEmpty()) return null
        return cell.toDoubleOrNull()
    }

    private fun cleanCell(columnIndex: Int, row: List<String>): String? {
        if (columnIndex < 0) return null
        return row.getOrNull(columnIndex)
            ?.trim()
            ?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
    }

    /** Accepts the ISO-8601 instants Apple writes (`2025-03-11T00:40:20.139Z`) and near misses. */
    internal fun parseTimestamp(raw: String): Long? =
        parseTimestamp(raw, System.currentTimeMillis() + MAX_FUTURE_SLACK_MS)

    internal fun parseTimestamp(raw: String, maxTimestampMs: Long): Long? {
        val value = raw.trim()
        if (value.isEmpty()) return null

        val millis = parseUtcIsoMillis(value)
            ?: runCatching { Instant.parse(value).toEpochMilli() }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(value, DateTimeFormatter.ISO_OFFSET_DATE_TIME).toInstant().toEpochMilli() }.getOrNull()
            ?: LOCAL_TIMESTAMP_FORMATTERS.firstNotNullOfOrNull { formatter ->
                runCatching { LocalDateTime.parse(value, formatter).toInstant(ZoneOffset.UTC).toEpochMilli() }
                    .getOrNull()
            }
            ?: value.toLongOrNull()?.takeIf { it > 1_000_000_000_000L }
            ?: return null

        // Reject absurd values instead of letting them poison cross-source dedup: a row stamped
        // 1970 (or before) would otherwise become the "first play" of the whole library.
        return millis.takeIf { it in MIN_TIMESTAMP_MS..maxTimestampMs }
    }

    /**
     * Allocation-free fast path for standard UTC ISO-8601 timestamps (`YYYY-MM-DDTHH:MM:SS(.fff)?Z`),
     * which account for >99% of Apple Music Play Activity rows.
     */
    private fun parseUtcIsoMillis(s: String): Long? {
        val len = s.length
        if (len < 20 || len > 30) return null
        val last = s[len - 1]
        if (last != 'Z' && last != 'z') return null
        if (s[4] != '-' || s[7] != '-' || (s[10] != 'T' && s[10] != 't') || s[13] != ':' || s[16] != ':') {
            return null
        }

        val year = parseDigits(s, 0, 4)
        val month = parseDigits(s, 5, 2)
        val day = parseDigits(s, 8, 2)
        val hour = parseDigits(s, 11, 2)
        val minute = parseDigits(s, 14, 2)
        val second = parseDigits(s, 17, 2)
        if (year < 0 || month !in 1..12 || day < 1 || hour !in 0..23 || minute !in 0..59 || second !in 0..59) {
            return null
        }
        val maxDay = when (month) {
            2 -> if (year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)) 29 else 28
            4, 6, 9, 11 -> 30
            else -> 31
        }
        if (day > maxDay) return null

        var millis = 0
        if (len > 20) {
            if (s[19] != '.') return null
            val fracLen = len - 21
            if (fracLen !in 1..9) return null
            var scale = 100
            for (i in 20 until len - 1) {
                val d = s[i] - '0'
                if (d !in 0..9) return null
                if (scale > 0) {
                    millis += d * scale
                    scale /= 10
                }
            }
        }

        val epochDay = daysFromCivil(year.toLong(), month.toLong(), day.toLong())
        return epochDay * 86_400_000L +
            hour * 3_600_000L +
            minute * 60_000L +
            second * 1_000L +
            millis
    }

    private fun parseDigits(s: String, offset: Int, count: Int): Int {
        var result = 0
        for (i in offset until offset + count) {
            val d = s[i] - '0'
            if (d !in 0..9) return -1
            result = result * 10 + d
        }
        return result
    }

    /** Howard Hinnant's civil-date → Unix epoch day algorithm (exact for all Gregorian dates). */
    private fun daysFromCivil(year: Long, month: Long, day: Long): Long {
        val y = if (month <= 2) year - 1 else year
        val era = (if (y >= 0) y else y - 399) / 400
        val yoe = y - era * 400
        val doy = (153 * (month + (if (month > 2) -3 else 9)) + 2) / 5 + day - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146_097 + doe - 719_468
    }

    private class CountingInputStream(input: InputStream) : FilterInputStream(input) {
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

    // ---------------------------------------------------------------------------------
    // CSV
    // ---------------------------------------------------------------------------------

    /** Column-name → index, with a small cache so every row does not re-normalise headers. */
    internal class Header(names: List<String>) {
        private val indexByName: Map<String, Int> = buildMap {
            names.forEachIndexed { position, raw ->
                val key = normalise(raw)
                if (key.isNotEmpty()) putIfAbsent(key, position)
            }
        }

        private val resolved = HashMap<String, Int>()

        fun indexOf(name: String): Int = resolved.getOrPut(name) { indexByName[normalise(name)] ?: -1 }

        fun firstIndexOf(first: String, second: String): Int {
            val idx = indexOf(first)
            return if (idx >= 0) idx else indexOf(second)
        }

        private companion object {
            fun normalise(raw: String): String =
                AppleMusicExportParser.normaliseKey(raw.removePrefix("\uFEFF"))
        }
    }
}

/**
 * Streaming RFC 4180 reader.
 *
 * Reads chunks into a 64 KB `CharArray` (eliminating per-character synchronized `read()` calls),
 * reuses its row list across rows, and supports column projection via [onHeader] so the ~25
 * unused columns in Apple's Play Activity CSV never allocate `String`s.
 */
internal object CsvReader {

    inline fun read(
        input: InputStream,
        noinline cancellationCheck: () -> Unit,
        onHeader: (List<String>) -> BooleanArray?,
        onRow: (List<String>) -> Unit,
    ) {
        val reader = InputStreamReader(input, Charsets.UTF_8)
        val charBuf = CharArray(64 * 1024)
        val field = StringBuilder(128)
        val row = ArrayList<String>(40)
        var inQuotes = false
        var quotePending = false
        var skipNextLineFeed = false
        var atStart = true
        var fieldHasChars = false
        var rowHasContent = false
        var colIndex = 0
        var headerParsed = false
        var keepMask: BooleanArray? = null
        var keepCurrent = true

        while (true) {
            cancellationCheck()
            val count = reader.read(charBuf)
            if (count < 0) break

            var i = 0
            while (i < count) {
                val ch = charBuf[i++]

                if (atStart) {
                    atStart = false
                    if (ch == '\uFEFF') continue
                }

                if (inQuotes) {
                    if (quotePending) {
                        quotePending = false
                        if (ch == '"') {
                            if (keepCurrent) field.append('"')
                            fieldHasChars = true
                            continue
                        }
                        inQuotes = false
                        // Fall through: the character that closed the quote must still be handled.
                    } else if (ch == '"') {
                        quotePending = true
                        continue
                    } else {
                        if (keepCurrent) field.append(ch)
                        fieldHasChars = true
                        continue
                    }
                }

                if (ch != '\n') {
                    skipNextLineFeed = false
                }

                when (ch) {
                    '"' -> {
                        if (!fieldHasChars) {
                            inQuotes = true
                        } else {
                            if (keepCurrent) field.append(ch)
                        }
                    }
                    ',' -> {
                        if (keepCurrent) {
                            row.add(if (field.isEmpty()) "" else field.toString())
                            field.setLength(0)
                        } else {
                            row.add("")
                        }
                        if (fieldHasChars) rowHasContent = true
                        fieldHasChars = false
                        colIndex++
                        val mask = keepMask
                        keepCurrent = mask == null || (colIndex < mask.size && mask[colIndex])
                    }
                    '\r', '\n' -> {
                        if (ch == '\n' && skipNextLineFeed) {
                            skipNextLineFeed = false
                        } else {
                            if (keepCurrent) {
                                row.add(if (field.isEmpty()) "" else field.toString())
                                field.setLength(0)
                            } else {
                                row.add("")
                            }
                            if (fieldHasChars) rowHasContent = true
                            fieldHasChars = false
                            if (row.size > 1 || rowHasContent) {
                                if (!headerParsed) {
                                    headerParsed = true
                                    keepMask = onHeader(row)
                                    if (keepMask == null) return
                                } else {
                                    onRow(row)
                                }
                            }
                            row.clear()
                            colIndex = 0
                            rowHasContent = false
                            val mask = keepMask
                            keepCurrent = mask == null || (mask.isNotEmpty() && mask[0])
                            if (ch == '\r') skipNextLineFeed = true
                        }
                    }
                    else -> {
                        if (keepCurrent) field.append(ch)
                        fieldHasChars = true
                    }
                }
            }
        }

        if (fieldHasChars || row.isNotEmpty()) {
            if (keepCurrent) {
                row.add(if (field.isEmpty()) "" else field.toString())
                field.setLength(0)
            } else {
                row.add("")
            }
            if (fieldHasChars) rowHasContent = true
            if (row.size > 1 || rowHasContent) {
                if (!headerParsed) {
                    onHeader(row)
                } else {
                    onRow(row)
                }
            }
        }
    }
}
