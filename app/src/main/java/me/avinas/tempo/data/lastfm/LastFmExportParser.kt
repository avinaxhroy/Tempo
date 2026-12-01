package me.avinas.tempo.data.lastfm

import com.squareup.moshi.JsonReader
import kotlinx.coroutines.runBlocking
import me.avinas.tempo.data.remote.lastfm.LastFmModelSanitizer
import okio.BufferedSource
import okio.buffer
import okio.source
import java.io.BufferedReader
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.util.Locale
import java.util.PriorityQueue
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * Streaming parser for offline Last.fm scrobble exports (`.csv`, `.json`, `.jsonl`, `.ndjson`,
 * and `.zip` archives containing any of those).
 *
 * Optimized for 10+ year / 500K–1M+ scrobble histories on mobile memory budgets:
 * - Zero-exception shape-dispatched timestamp parsing (avoids throwing 500K parse exceptions).
 * - Reusable CSV line/cell buffers (eliminates ~1M temporary allocations on 500K-line CSVs).
 * - Unboxed scan counters (`IntCounter`) to avoid `Integer` autoboxing during Pass 1 ranking.
 * - Direct `suspend` chunk streaming (`streamFileChunks`) with zero extra threads or `Channel` copies.
 */
class LastFmExportParser {
    companion object {
        private const val MAX_ZIP_ENTRIES = 1_000
        private const val MAX_ENTRY_UNCOMPRESSED_BYTES = 256L * 1024 * 1024
        private const val MAX_TOTAL_UNCOMPRESSED_BYTES = 1024L * 1024 * 1024
        private const val MIN_BYTES_FOR_RATIO_CHECK = 10L * 1024 * 1024
        private const val MAX_COMPRESSION_RATIO = 100L
        private const val MAX_LINE_BYTES = 256 * 1024
        private const val MAX_TRACK_KEYS_IN_SCAN = 200_000
        private const val CANCELLATION_INTERVAL = 500L

        /** Earliest plausible scrobble timestamp (Jan 1, 2002 — Last.fm/Audioscrobbler launched in 2002). */
        const val MIN_VALID_TIMESTAMP_SEC = 1_009_843_200L

        /** Allow up to 24h clock skew into the future. */
        private const val MAX_FUTURE_SKEW_SEC = 24L * 60L * 60L

        private val FMT_LASTFM_SPACE_HM: DateTimeFormatter =
            DateTimeFormatterBuilder()
                .parseCaseInsensitive()
                .appendPattern("d MMM yyyy HH:mm")
                .toFormatter(Locale.ENGLISH)

        private val FMT_LASTFM_COMMA_HM: DateTimeFormatter =
            DateTimeFormatterBuilder()
                .parseCaseInsensitive()
                .appendPattern("d MMM yyyy, HH:mm")
                .toFormatter(Locale.ENGLISH)

        private val FMT_LASTFM_SPACE_HMS: DateTimeFormatter =
            DateTimeFormatterBuilder()
                .parseCaseInsensitive()
                .appendPattern("d MMM yyyy HH:mm:ss")
                .toFormatter(Locale.ENGLISH)

        private val FMT_LASTFM_COMMA_HMS: DateTimeFormatter =
            DateTimeFormatterBuilder()
                .parseCaseInsensitive()
                .appendPattern("d MMM yyyy, HH:mm:ss")
                .toFormatter(Locale.ENGLISH)

        private val FMT_ISO_SPACE_HMS: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT)

        private val FMT_ISO_SPACE_HM: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT)

        private val FMT_ISO_T_HMS: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT)
    }

    data class ParsedScrobble(
        val trackTitle: String,
        val artistName: String,
        val albumName: String?,
        val timestampSec: Long,
        val trackMbid: String? = null,
        val artistMbid: String? = null,
        val albumMbid: String? = null,
        val albumArtUrl: String? = null,
    )

    data class ScanSummary(
        val totalScrobbles: Long,
        val malformedCount: Long,
        val earliestTimestampSec: Long?,
        val latestTimestampSec: Long?,
        val topTrackKeysByPlayCount: List<String>,
    )

    data class StreamSummary(
        val totalProcessed: Long,
        val malformedCount: Long,
    )

    private class IntCounter(var value: Int = 1)

    fun scanFile(
        file: File,
        maxTopTracks: Int,
        nowMs: Long = System.currentTimeMillis(),
        cancellationCheck: () -> Unit = {},
    ): ScanSummary =
        runBlocking {
            scanFileSuspend(
                file = file,
                maxTopTracks = maxTopTracks,
                nowMs = nowMs,
                cancellationCheck = cancellationCheck,
            )
        }

    suspend fun scanFileSuspend(
        file: File,
        maxTopTracks: Int,
        nowMs: Long = System.currentTimeMillis(),
        cancellationCheck: () -> Unit = {},
    ): ScanSummary {
        var total = 0L
        var earliest: Long? = null
        var latest: Long? = null
        val trackCounts = HashMap<String, IntCounter>(4096)

        val streamSummary =
            streamFileSuspend(
                file = file,
                nowMs = nowMs,
                cancellationCheck = cancellationCheck,
            ) { scrobble ->
                total++
                val ts = scrobble.timestampSec
                if (earliest == null || ts < earliest!!) earliest = ts
                if (latest == null || ts > latest!!) latest = ts
                if (maxTopTracks > 0) {
                    val key = LastFmModelSanitizer.normalizedKey(scrobble.artistName, scrobble.trackTitle)
                    val existing = trackCounts[key]
                    if (existing != null) {
                        existing.value++
                    } else if (trackCounts.size < MAX_TRACK_KEYS_IN_SCAN) {
                        trackCounts[key] = IntCounter(1)
                    }
                }
            }

        val topKeys =
            if (maxTopTracks <= 0 || trackCounts.isEmpty()) {
                emptyList()
            } else {
                val heap = PriorityQueue<Map.Entry<String, IntCounter>>(maxTopTracks + 1, compareBy { it.value.value })
                for (entry in trackCounts.entries) {
                    if (heap.size < maxTopTracks) {
                        heap.add(entry)
                    } else if (entry.value.value > heap.peek()!!.value.value) {
                        heap.poll()
                        heap.add(entry)
                    }
                }
                heap.sortedByDescending { it.value.value }.map { it.key }
            }

        return ScanSummary(
            totalScrobbles = total,
            malformedCount = streamSummary.malformedCount,
            earliestTimestampSec = earliest,
            latestTimestampSec = latest,
            topTrackKeysByPlayCount = topKeys,
        )
    }

    fun streamFile(
        file: File,
        nowMs: Long = System.currentTimeMillis(),
        cancellationCheck: () -> Unit = {},
        onScrobble: (ParsedScrobble) -> Unit,
    ): StreamSummary =
        runBlocking {
            streamFileSuspend(
                file = file,
                nowMs = nowMs,
                cancellationCheck = cancellationCheck,
                onScrobble = onScrobble,
            )
        }

    /**
     * Stream [file] in bounded chunks directly on the caller's coroutine with zero extra threads,
     * channels, or list copies. The same backing list is cleared and reused between chunks; callers
     * must finish reading the chunk before returning.
     */
    suspend fun streamFileChunks(
        file: File,
        chunkSize: Int = 500,
        nowMs: Long = System.currentTimeMillis(),
        cancellationCheck: () -> Unit = {},
        onChunk: suspend (List<ParsedScrobble>) -> Unit,
    ): StreamSummary {
        val batch = ArrayList<ParsedScrobble>(chunkSize)
        val summary =
            streamFileSuspend(
                file = file,
                nowMs = nowMs,
                cancellationCheck = cancellationCheck,
            ) { scrobble ->
                batch.add(scrobble)
                if (batch.size >= chunkSize) {
                    onChunk(batch)
                    batch.clear()
                }
            }
        if (batch.isNotEmpty()) {
            onChunk(batch)
            batch.clear()
        }
        return summary
    }

    suspend fun streamFileSuspend(
        file: File,
        nowMs: Long = System.currentTimeMillis(),
        cancellationCheck: () -> Unit = {},
        onScrobble: suspend (ParsedScrobble) -> Unit,
    ): StreamSummary {
        var totalProcessed = 0L
        var malformedCount = 0L

        if (isZipFile(file)) {
            walkZip(file, cancellationCheck) { name, stream ->
                val summary =
                    streamByName(
                        entryName = name,
                        inputStream = stream,
                        nowMs = nowMs,
                        cancellationCheck = cancellationCheck,
                        onScrobble = onScrobble,
                    )
                totalProcessed += summary.totalProcessed
                malformedCount += summary.malformedCount
            }
        } else {
            file.inputStream().use { stream ->
                val summary =
                    streamByName(
                        entryName = file.name,
                        inputStream = stream,
                        nowMs = nowMs,
                        cancellationCheck = cancellationCheck,
                        onScrobble = onScrobble,
                    )
                totalProcessed += summary.totalProcessed
                malformedCount += summary.malformedCount
            }
        }

        return StreamSummary(totalProcessed = totalProcessed, malformedCount = malformedCount)
    }

    private suspend fun streamByName(
        entryName: String,
        inputStream: InputStream,
        nowMs: Long,
        cancellationCheck: () -> Unit,
        onScrobble: suspend (ParsedScrobble) -> Unit,
    ): StreamSummary {
        val buffered = inputStream.source().buffer()
        val lowerName = entryName.lowercase(Locale.ROOT)
        val firstChar = peekFirstNonWhitespaceByte(buffered)

        val looksJson =
            firstChar == '{'.code.toByte() ||
                firstChar == '['.code.toByte() ||
                lowerName.endsWith(".json") ||
                lowerName.endsWith(".jsonl") ||
                lowerName.endsWith(".ndjson")

        return if (looksJson && (firstChar == '{'.code.toByte() || firstChar == '['.code.toByte())) {
            parseJsonOrJsonlStream(buffered, nowMs, cancellationCheck, onScrobble)
        } else {
            parseCsvStream(buffered.inputStream(), nowMs, cancellationCheck, onScrobble)
        }
    }

    private fun peekFirstNonWhitespaceByte(source: BufferedSource): Byte? {
        val peek = source.peek()
        var skipped = 0
        if (peek.request(3) &&
            peek.buffer[0] == 0xEF.toByte() &&
            peek.buffer[1] == 0xBB.toByte() &&
            peek.buffer[2] == 0xBF.toByte()
        ) {
            peek.skip(3)
        }
        while (skipped < 256 && !peek.exhausted()) {
            val b = peek.readByte()
            skipped++
            val c = b.toInt().toChar()
            if (!c.isWhitespace()) return b
        }
        return null
    }

    // ---------------------------------------------------------------------------------------------
    // CSV Streaming Parser (Reusable Buffers)
    // ---------------------------------------------------------------------------------------------

    private data class CsvColumnMap(
        val artistIdx: Int,
        val albumIdx: Int,
        val trackIdx: Int,
        val utsIdx: Int,
        val dateIdx: Int,
        val trackMbidIdx: Int,
        val artistMbidIdx: Int,
        val albumMbidIdx: Int,
    )

    private suspend fun parseCsvStream(
        inputStream: InputStream,
        nowMs: Long,
        cancellationCheck: () -> Unit,
        onScrobble: suspend (ParsedScrobble) -> Unit,
    ): StreamSummary {
        var processed = 0L
        var malformed = 0L
        var lineCounter = 0L

        // Reused across every line to eliminate ~1M allocations on 500K-line CSV files
        val cols = ArrayList<String>(10)
        val cellBuf = StringBuilder(128)

        BufferedReader(InputStreamReader(inputStream, StandardCharsets.UTF_8), 64 * 1024).use { reader ->
            var colMap: CsvColumnMap? = null
            var isFirstLine = true

            while (true) {
                val rawLine = reader.readLine() ?: break
                lineCounter++
                if (lineCounter % CANCELLATION_INTERVAL == 0L) cancellationCheck()

                val line = if (isFirstLine) rawLine.removePrefix("\uFEFF") else rawLine
                if (line.isBlank()) continue
                if (line.length > MAX_LINE_BYTES) {
                    malformed++
                    isFirstLine = false
                    continue
                }

                parseCsvLineInto(line, cols, cellBuf)
                if (isFirstLine) {
                    isFirstLine = false
                    val detected = detectCsvHeader(cols)
                    if (detected != null) {
                        colMap = detected
                        continue
                    }
                    colMap =
                        CsvColumnMap(
                            artistIdx = 0,
                            albumIdx = 1,
                            trackIdx = 2,
                            utsIdx = -1,
                            dateIdx = 3,
                            trackMbidIdx = -1,
                            artistMbidIdx = -1,
                            albumMbidIdx = -1,
                        )
                }

                val map = colMap ?: continue
                val artist = cols.getOrNull(map.artistIdx)?.trim()?.takeIf { it.isNotEmpty() }
                val track = cols.getOrNull(map.trackIdx)?.trim()?.takeIf { it.isNotEmpty() }
                val album = if (map.albumIdx >= 0) cols.getOrNull(map.albumIdx)?.trim()?.takeIf { it.isNotEmpty() } else null
                val utsRaw = if (map.utsIdx >= 0) cols.getOrNull(map.utsIdx) else null
                val dateRaw = if (map.dateIdx >= 0) cols.getOrNull(map.dateIdx) else null
                val tsSec = parseTimestampSec(utsRaw, nowMs) ?: parseTimestampSec(dateRaw, nowMs)

                if (artist == null || track == null || tsSec == null) {
                    malformed++
                    continue
                }

                val trackMbid = if (map.trackMbidIdx >= 0) cols.getOrNull(map.trackMbidIdx)?.trim()?.takeIf { it.isNotEmpty() } else null
                val artistMbid = if (map.artistMbidIdx >= 0) cols.getOrNull(map.artistMbidIdx)?.trim()?.takeIf { it.isNotEmpty() } else null
                val albumMbid = if (map.albumMbidIdx >= 0) cols.getOrNull(map.albumMbidIdx)?.trim()?.takeIf { it.isNotEmpty() } else null

                onScrobble(
                    ParsedScrobble(
                        trackTitle = track,
                        artistName = artist,
                        albumName = album,
                        timestampSec = tsSec,
                        trackMbid = trackMbid,
                        artistMbid = artistMbid,
                        albumMbid = albumMbid,
                    ),
                )
                processed++
            }
        }

        return StreamSummary(totalProcessed = processed, malformedCount = malformed)
    }

    private fun detectCsvHeader(cols: List<String>): CsvColumnMap? {
        if (cols.size < 3) return null
        val norm = cols.map { it.trim().lowercase(Locale.ROOT).replace(" ", "_") }
        val artistIdx = norm.indexOfFirst { it in setOf("artist", "artist_name", "artistname") }
        val trackIdx = norm.indexOfFirst { it in setOf("track", "track_name", "trackname", "song", "title", "name") }
        if (artistIdx < 0 || trackIdx < 0) return null

        val albumIdx = norm.indexOfFirst { it in setOf("album", "album_name", "albumname", "release") }
        val utsIdx = norm.indexOfFirst { it in setOf("uts", "timestamp", "unix_timestamp", "listened_at", "date_uts") }
        val dateIdx = norm.indexOfFirst { it in setOf("utc_time", "date", "date_utc", "datetime", "played_at", "time") }
        val trackMbidIdx = norm.indexOfFirst { it in setOf("track_mbid", "mbid", "recording_mbid") }
        val artistMbidIdx = norm.indexOfFirst { it in setOf("artist_mbid") }
        val albumMbidIdx = norm.indexOfFirst { it in setOf("album_mbid", "release_mbid") }

        if (utsIdx < 0 && dateIdx < 0) return null

        return CsvColumnMap(
            artistIdx = artistIdx,
            albumIdx = albumIdx,
            trackIdx = trackIdx,
            utsIdx = utsIdx,
            dateIdx = dateIdx,
            trackMbidIdx = trackMbidIdx,
            artistMbidIdx = artistMbidIdx,
            albumMbidIdx = albumMbidIdx,
        )
    }

    internal fun parseCsvLine(line: String): List<String> {
        val result = ArrayList<String>(8)
        parseCsvLineInto(line, result, StringBuilder(64))
        return result
    }

    private fun parseCsvLineInto(
        line: String,
        out: ArrayList<String>,
        current: StringBuilder,
    ) {
        out.clear()
        current.setLength(0)
        var inQuotes = false
        var i = 0
        val len = line.length
        while (i < len) {
            val c = line[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < len && line[i + 1] == '"') {
                        current.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                } else {
                    current.append(c)
                }
            } else {
                when (c) {
                    '"' -> inQuotes = true
                    ',' -> {
                        out.add(current.toString())
                        current.setLength(0)
                    }
                    else -> current.append(c)
                }
            }
            i++
        }
        out.add(current.toString())
    }

    // ---------------------------------------------------------------------------------------------
    // JSON / JSONL Streaming Parser
    // ---------------------------------------------------------------------------------------------

    private suspend fun parseJsonOrJsonlStream(
        source: BufferedSource,
        nowMs: Long,
        cancellationCheck: () -> Unit,
        onScrobble: suspend (ParsedScrobble) -> Unit,
    ): StreamSummary {
        if (source.request(3) &&
            source.buffer[0] == 0xEF.toByte() &&
            source.buffer[1] == 0xBB.toByte() &&
            source.buffer[2] == 0xBF.toByte()
        ) {
            source.skip(3)
        }

        val firstByte = peekFirstNonWhitespaceByte(source) ?: return StreamSummary(0L, 0L)
        if (firstByte == '['.code.toByte()) {
            return parseJsonArray(source, nowMs, cancellationCheck, onScrobble)
        }

        val reader = JsonReader.of(source)
        reader.isLenient = true
        var processed = 0L
        var malformed = 0L
        var itemsSeen = 0L

        try {
            while (reader.peek() != JsonReader.Token.END_DOCUMENT) {
                itemsSeen++
                if (itemsSeen % CANCELLATION_INTERVAL == 0L) cancellationCheck()

                if (reader.peek() == JsonReader.Token.BEGIN_ARRAY) {
                    reader.beginArray()
                    while (reader.hasNext()) {
                        itemsSeen++
                        if (itemsSeen % CANCELLATION_INTERVAL == 0L) cancellationCheck()
                        if (reader.peek() == JsonReader.Token.BEGIN_OBJECT) {
                            val parsed = readScrobbleObject(reader, nowMs)
                            if (parsed != null) {
                                onScrobble(parsed)
                                processed++
                            } else {
                                malformed++
                            }
                        } else {
                            reader.skipValue()
                            malformed++
                        }
                    }
                    reader.endArray()
                } else if (reader.peek() == JsonReader.Token.BEGIN_OBJECT) {
                    val outcome = readObjectOrWrapper(reader, nowMs, cancellationCheck) { s ->
                        onScrobble(s)
                        processed++
                    }
                    malformed += outcome.malformedCount
                } else {
                    reader.skipValue()
                }
            }
        } catch (_: Exception) {
            malformed++
        }

        return StreamSummary(totalProcessed = processed, malformedCount = malformed)
    }

    private suspend fun parseJsonArray(
        source: BufferedSource,
        nowMs: Long,
        cancellationCheck: () -> Unit,
        onScrobble: suspend (ParsedScrobble) -> Unit,
    ): StreamSummary {
        val reader = JsonReader.of(source)
        reader.isLenient = true
        var processed = 0L
        var malformed = 0L
        var itemsSeen = 0L

        try {
            reader.beginArray()
            while (reader.hasNext()) {
                itemsSeen++
                if (itemsSeen % CANCELLATION_INTERVAL == 0L) cancellationCheck()
                if (reader.peek() == JsonReader.Token.BEGIN_OBJECT) {
                    val parsed = readScrobbleObject(reader, nowMs)
                    if (parsed != null) {
                        onScrobble(parsed)
                        processed++
                    } else {
                        malformed++
                    }
                } else {
                    reader.skipValue()
                    malformed++
                }
            }
            reader.endArray()
        } catch (_: Exception) {
            malformed++
        }

        return StreamSummary(totalProcessed = processed, malformedCount = malformed)
    }

    private suspend fun readObjectOrWrapper(
        reader: JsonReader,
        nowMs: Long,
        cancellationCheck: () -> Unit,
        onScrobble: suspend (ParsedScrobble) -> Unit,
    ): StreamSummary {
        var processed = 0L
        var malformed = 0L

        var trackTitle: String? = null
        var artistName: String? = null
        var albumName: String? = null
        var trackMbid: String? = null
        var artistMbid: String? = null
        var albumMbid: String? = null
        var albumArtUrl: String? = null
        var timestampSec: Long? = null
        var isNowPlaying = false
        var wasWrapper = false

        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "recenttracks" -> {
                    wasWrapper = true
                    if (reader.peek() == JsonReader.Token.BEGIN_OBJECT) {
                        val sub = readObjectOrWrapper(reader, nowMs, cancellationCheck, onScrobble)
                        processed += sub.totalProcessed
                        malformed += sub.malformedCount
                    } else {
                        reader.skipValue()
                    }
                }

                "scrobbles", "tracks", "listens" -> {
                    wasWrapper = true
                    if (reader.peek() == JsonReader.Token.BEGIN_ARRAY) {
                        val sub = readScrobbleArray(reader, nowMs, cancellationCheck, onScrobble)
                        processed += sub.totalProcessed
                        malformed += sub.malformedCount
                    } else {
                        reader.skipValue()
                    }
                }

                "track" -> {
                    when (reader.peek()) {
                        JsonReader.Token.BEGIN_ARRAY -> {
                            wasWrapper = true
                            val sub = readScrobbleArray(reader, nowMs, cancellationCheck, onScrobble)
                            processed += sub.totalProcessed
                            malformed += sub.malformedCount
                        }
                        JsonReader.Token.BEGIN_OBJECT -> {
                            wasWrapper = true
                            val s = readScrobbleObject(reader, nowMs)
                            if (s != null) {
                                onScrobble(s)
                                processed++
                            } else {
                                malformed++
                            }
                        }
                        JsonReader.Token.STRING -> {
                            trackTitle = reader.nextString().trim().takeIf { it.isNotEmpty() }
                        }
                        else -> reader.skipValue()
                    }
                }

                "name", "track_name", "title" -> {
                    trackTitle = readStringOrNull(reader) ?: trackTitle
                }

                "artist", "artist_name" -> {
                    when (reader.peek()) {
                        JsonReader.Token.STRING -> {
                            artistName = reader.nextString().trim().takeIf { it.isNotEmpty() }
                        }
                        JsonReader.Token.BEGIN_OBJECT -> {
                            val (name, mbid) = readNameMbidObject(reader)
                            if (name != null) artistName = name
                            if (mbid != null) artistMbid = mbid
                        }
                        else -> reader.skipValue()
                    }
                }

                "album", "album_name" -> {
                    when (reader.peek()) {
                        JsonReader.Token.STRING -> {
                            albumName = reader.nextString().trim().takeIf { it.isNotEmpty() }
                        }
                        JsonReader.Token.BEGIN_OBJECT -> {
                            val (name, mbid) = readNameMbidObject(reader)
                            if (name != null) albumName = name
                            if (mbid != null) albumMbid = mbid
                        }
                        else -> reader.skipValue()
                    }
                }

                "mbid", "track_mbid" -> {
                    trackMbid = readStringOrNull(reader) ?: trackMbid
                }

                "artist_mbid" -> {
                    artistMbid = readStringOrNull(reader) ?: artistMbid
                }

                "album_mbid" -> {
                    albumMbid = readStringOrNull(reader) ?: albumMbid
                }

                "date", "uts", "timestamp", "utc_time", "played_at", "listened_at" -> {
                    when (reader.peek()) {
                        JsonReader.Token.BEGIN_OBJECT -> {
                            timestampSec = readDateObjectSec(reader, nowMs) ?: timestampSec
                        }
                        JsonReader.Token.STRING, JsonReader.Token.NUMBER -> {
                            timestampSec = parseTimestampSec(reader.nextString(), nowMs) ?: timestampSec
                        }
                        else -> reader.skipValue()
                    }
                }

                "image" -> {
                    if (reader.peek() == JsonReader.Token.BEGIN_ARRAY) {
                        albumArtUrl = readBestImageFromArray(reader) ?: albumArtUrl
                    } else {
                        reader.skipValue()
                    }
                }

                "@attr" -> {
                    if (reader.peek() == JsonReader.Token.BEGIN_OBJECT) {
                        isNowPlaying = readIsNowPlayingAttr(reader)
                    } else {
                        reader.skipValue()
                    }
                }

                else -> reader.skipValue()
            }
        }
        reader.endObject()

        if (!wasWrapper && !isNowPlaying) {
            val t = trackTitle
            val a = artistName
            val ts = timestampSec
            if (t != null && a != null && ts != null) {
                onScrobble(
                    ParsedScrobble(
                        trackTitle = t,
                        artistName = a,
                        albumName = albumName,
                        timestampSec = ts,
                        trackMbid = trackMbid,
                        artistMbid = artistMbid,
                        albumMbid = albumMbid,
                        albumArtUrl = albumArtUrl,
                    ),
                )
                processed++
            } else {
                malformed++
            }
        }

        return StreamSummary(totalProcessed = processed, malformedCount = malformed)
    }

    private suspend fun readScrobbleArray(
        reader: JsonReader,
        nowMs: Long,
        cancellationCheck: () -> Unit,
        onScrobble: suspend (ParsedScrobble) -> Unit,
    ): StreamSummary {
        var processed = 0L
        var malformed = 0L
        var count = 0L
        reader.beginArray()
        while (reader.hasNext()) {
            count++
            if (count % CANCELLATION_INTERVAL == 0L) cancellationCheck()
            if (reader.peek() == JsonReader.Token.BEGIN_OBJECT) {
                val parsed = readScrobbleObject(reader, nowMs)
                if (parsed != null) {
                    onScrobble(parsed)
                    processed++
                } else {
                    malformed++
                }
            } else {
                reader.skipValue()
                malformed++
            }
        }
        reader.endArray()
        return StreamSummary(processed, malformed)
    }

    private suspend fun readScrobbleObject(
        reader: JsonReader,
        nowMs: Long,
    ): ParsedScrobble? {
        var result: ParsedScrobble? = null
        readObjectOrWrapper(reader, nowMs, {}) { result = it }
        return result
    }

    private fun readStringOrNull(reader: JsonReader): String? =
        when (reader.peek()) {
            JsonReader.Token.STRING, JsonReader.Token.NUMBER -> {
                reader.nextString().trim().takeIf { it.isNotEmpty() }
            }
            else -> {
                reader.skipValue()
                null
            }
        }

    private fun readNameMbidObject(reader: JsonReader): Pair<String?, String?> {
        var name: String? = null
        var text: String? = null
        var mbid: String? = null
        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "name" -> name = readStringOrNull(reader) ?: name
                "#text" -> text = readStringOrNull(reader) ?: text
                "mbid" -> mbid = readStringOrNull(reader) ?: mbid
                else -> reader.skipValue()
            }
        }
        reader.endObject()
        return (name ?: text) to mbid
    }

    private fun readDateObjectSec(
        reader: JsonReader,
        nowMs: Long,
    ): Long? {
        var uts: Long? = null
        var text: Long? = null
        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "uts" -> uts = parseTimestampSec(readStringOrNull(reader), nowMs) ?: uts
                "#text" -> text = parseTimestampSec(readStringOrNull(reader), nowMs) ?: text
                else -> reader.skipValue()
            }
        }
        reader.endObject()
        return uts ?: text
    }

    private fun readBestImageFromArray(reader: JsonReader): String? {
        var extralarge: String? = null
        var large: String? = null
        var medium: String? = null
        var fallback: String? = null
        reader.beginArray()
        while (reader.hasNext()) {
            if (reader.peek() != JsonReader.Token.BEGIN_OBJECT) {
                reader.skipValue()
                continue
            }
            var size: String? = null
            var url: String? = null
            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "size" -> size = readStringOrNull(reader)
                    "#text", "url" -> url = readStringOrNull(reader)
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
            val clean = LastFmModelSanitizer.sanitizeImageUrl(url) ?: continue
            when (size) {
                "extralarge" -> extralarge = clean
                "large" -> large = clean
                "medium" -> medium = clean
                else -> fallback = clean
            }
        }
        reader.endArray()
        return extralarge ?: large ?: medium ?: fallback
    }

    private fun readIsNowPlayingAttr(reader: JsonReader): Boolean {
        var nowPlaying = false
        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "nowplaying" -> {
                    val v = readStringOrNull(reader)
                    if (v.equals("true", ignoreCase = true)) nowPlaying = true
                }
                else -> reader.skipValue()
            }
        }
        reader.endObject()
        return nowPlaying
    }

    // ---------------------------------------------------------------------------------------------
    // Zero-Exception Shape-Dispatched Timestamp Parsing
    // ---------------------------------------------------------------------------------------------

    internal fun parseTimestampSec(
        raw: String?,
        nowMs: Long = System.currentTimeMillis(),
    ): Long? {
        val text = raw?.trim() ?: return null
        if (text.isEmpty()) return null
        val maxSec = (nowMs / 1000L) + MAX_FUTURE_SKEW_SEC

        // Fast path 1: all ASCII digits (Unix seconds or millis) — zero exceptions
        if (isAllAsciiDigits(text)) {
            val num = text.toLongOrNull() ?: return null
            val sec = if (num > 100_000_000_000L) num / 1000L else num
            return sec.takeIf { it in MIN_VALID_TIMESTAMP_SEC..maxSec }
        }

        // Fast path 2: ISO-8601 instant / date (starts with YYYY-MM-DD)
        if (text.length >= 16 && text[4] == '-' && text[7] == '-') {
            val hasT = text[10] == 'T' || text[10] == 't'
            if (hasT && (text.endsWith("Z") || text.endsWith("z") || text.indexOf('+', 11) > 0 || text.indexOf('-', 11) > 0)) {
                return try {
                    val sec = Instant.parse(text).epochSecond
                    sec.takeIf { it in MIN_VALID_TIMESTAMP_SEC..maxSec }
                } catch (_: Exception) {
                    null
                }
            }
            val fmt =
                when {
                    hasT -> FMT_ISO_T_HMS
                    text.count { it == ':' } >= 2 -> FMT_ISO_SPACE_HMS
                    else -> FMT_ISO_SPACE_HM
                }
            return try {
                val sec = LocalDateTime.parse(text, fmt).toEpochSecond(ZoneOffset.UTC)
                sec.takeIf { it in MIN_VALID_TIMESTAMP_SEC..maxSec }
            } catch (_: Exception) {
                null
            }
        }

        // Fast path 3: Last.fm UTC string ("20 Oct 2020 10:03" / "20 Oct 2020, 10:03:45")
        val normalized =
            when {
                text.endsWith(" UTC") -> text.substring(0, text.length - 4).trimEnd()
                text.endsWith(" GMT") -> text.substring(0, text.length - 4).trimEnd()
                else -> text
            }
        val hasComma = normalized.indexOf(',') >= 0
        var colons = 0
        for (i in normalized.indices) {
            if (normalized[i] == ':') colons++
        }
        val fmt =
            when {
                hasComma && colons >= 2 -> FMT_LASTFM_COMMA_HMS
                hasComma -> FMT_LASTFM_COMMA_HM
                colons >= 2 -> FMT_LASTFM_SPACE_HMS
                else -> FMT_LASTFM_SPACE_HM
            }
        return try {
            val sec = LocalDateTime.parse(normalized, fmt).toEpochSecond(ZoneOffset.UTC)
            sec.takeIf { it in MIN_VALID_TIMESTAMP_SEC..maxSec }
        } catch (_: Exception) {
            null
        }
    }

    private fun isAllAsciiDigits(s: String): Boolean {
        for (i in s.indices) {
            val c = s[i]
            if (c < '0' || c > '9') return false
        }
        return true
    }

    // ---------------------------------------------------------------------------------------------
    // Safe ZIP Streaming (no disk extraction, zip-bomb protected)
    // ---------------------------------------------------------------------------------------------

    private fun isZipFile(file: File): Boolean {
        if (!file.exists() || file.length() < 4L) return false
        return try {
            file.inputStream().use { input ->
                val magic = ByteArray(4)
                val read = input.read(magic)
                read == 4 &&
                    magic[0] == 0x50.toByte() &&
                    magic[1] == 0x4B.toByte() &&
                    (magic[2] == 0x03.toByte() || magic[2] == 0x05.toByte()) &&
                    (magic[3] == 0x04.toByte() || magic[3] == 0x06.toByte())
            }
        } catch (_: IOException) {
            false
        }
    }

    private suspend fun walkZip(
        file: File,
        cancellationCheck: () -> Unit,
        onEntry: suspend (String, InputStream) -> Unit,
    ) {
        ZipFile(file).use { zip ->
            var entryCount = 0
            var totalBytesRead = 0L
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                cancellationCheck()
                val entry = entries.nextElement()
                entryCount++
                if (entryCount > MAX_ZIP_ENTRIES) {
                    throw IOException("ZIP archive exceeds maximum entry limit ($MAX_ZIP_ENTRIES)")
                }
                if (entry.isDirectory) continue
                val name = entry.name
                if (name.contains("..") || name.startsWith("/") || name.startsWith("\\")) continue
                val lower = name.lowercase(Locale.ROOT)
                if (lower.startsWith("__macosx/")) continue
                if (!lower.endsWith(".csv") && !lower.endsWith(".json") && !lower.endsWith(".jsonl") && !lower.endsWith(".ndjson")) {
                    continue
                }
                if (entry.size > MAX_ENTRY_UNCOMPRESSED_BYTES) {
                    throw IOException("ZIP entry '$name' exceeds maximum allowed uncompressed size")
                }

                zip.getInputStream(entry).use { rawStream ->
                    val bounded =
                        BoundedZipEntryInputStream(
                            delegate = rawStream,
                            entry = entry,
                            maxEntryBytes = MAX_ENTRY_UNCOMPRESSED_BYTES,
                            onBytes = { delta ->
                                totalBytesRead += delta
                                if (totalBytesRead > MAX_TOTAL_UNCOMPRESSED_BYTES) {
                                    throw IOException("ZIP archive exceeds maximum total uncompressed size")
                                }
                            },
                        )
                    onEntry(name, bounded)
                }
            }
        }
    }

    private class BoundedZipEntryInputStream(
        delegate: InputStream,
        private val entry: ZipEntry,
        private val maxEntryBytes: Long,
        private val onBytes: (Long) -> Unit,
    ) : FilterInputStream(delegate) {
        private var readBytes = 0L

        override fun read(): Int {
            val b = super.read()
            if (b != -1) account(1L)
            return b
        }

        override fun read(
            b: ByteArray,
            off: Int,
            len: Int,
        ): Int {
            val n = super.read(b, off, len)
            if (n > 0) account(n.toLong())
            return n
        }

        private fun account(delta: Long) {
            readBytes += delta
            if (readBytes > maxEntryBytes) {
                throw IOException("ZIP entry '${entry.name}' exceeded size limit")
            }
            val compressed = entry.compressedSize
            if (compressed > 0L && readBytes > MIN_BYTES_FOR_RATIO_CHECK) {
                if (readBytes / compressed > MAX_COMPRESSION_RATIO) {
                    throw IOException("ZIP entry '${entry.name}' exceeded compression ratio limit")
                }
            }
            onBytes(delta)
        }
    }
}
