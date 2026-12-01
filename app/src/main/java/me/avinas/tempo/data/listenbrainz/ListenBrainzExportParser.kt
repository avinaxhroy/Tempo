package me.avinas.tempo.data.listenbrainz

import com.squareup.moshi.JsonReader
import me.avinas.tempo.data.remote.listenbrainz.ListenBrainzSanitizer
import okio.Buffer
import okio.BufferedSource
import okio.buffer
import okio.source
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import java.util.PriorityQueue
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * Streaming parser for ListenBrainz exports (`.zip` archives from `listenbrainz.org/settings/export`
 * as well as standalone `.jsonl`, `.ndjson`, and `.json` files).
 *
 * Designed for 10+ year histories (500K+ listens) on mobile RAM budgets:
 * - Never extracts ZIP entries to disk (eliminates Zip-Slip and duplicate storage usage).
 * - Never materializes the parsed listen list in memory (`streamFile` emits one listen at a time).
 * - Uses bounded `okio` line reads + Moshi streaming `JsonReader` with a reusable `Buffer`.
 * - Enforces ZIP bomb, entry count, uncompressed byte, compression ratio, and line length limits.
 */
class ListenBrainzExportParser {
    companion object {
        private const val MAX_ZIP_ENTRIES = 2_000
        private const val MAX_ENTRY_UNCOMPRESSED_BYTES = 256L * 1024 * 1024
        private const val MAX_TOTAL_UNCOMPRESSED_BYTES = 1024L * 1024 * 1024 // 1 GB
        private const val MIN_BYTES_FOR_RATIO_CHECK = 10L * 1024 * 1024 // 10 MB
        private const val MAX_COMPRESSION_RATIO = 100L
        private const val MAX_LINE_BYTES = 256 * 1024 // 256 KB
        private const val MAX_TRACK_KEYS_IN_SCAN = 150_000
        private const val MAX_LOVED_ITEMS = 50_000
        private const val CANCELLATION_INTERVAL = 500L
    }

    data class ParsedListen(
        val trackName: String,
        val artistName: String,
        val albumName: String?,
        val listenedAtSec: Long,
        val durationMs: Long?,
        val recordingMbid: String?,
        val releaseMbid: String?,
        val artistMbid: String?,
        val spotifyTrackId: String?,
        val coverArtUrl: String?,
    )

    data class ScanSummary(
        val totalListens: Long,
        val malformedCount: Long,
        val earliestTimestampSec: Long?,
        val latestTimestampSec: Long?,
        val topTrackKeysByPlayCount: List<String>,
        val lovedTrackKeys: Set<String>,
        val lovedRecordingMbids: Set<String>,
    )

    data class StreamSummary(
        val totalProcessed: Long,
        val malformedCount: Long,
    )

    fun scanFile(
        file: File,
        maxTopTracks: Int,
        cancellationCheck: () -> Unit = {},
    ): ScanSummary {
        var totalListens = 0L
        var malformedCount = 0L
        var earliestSec: Long? = null
        var latestSec: Long? = null
        val trackCounts = HashMap<String, Int>(4096)
        val lovedTrackKeys = HashSet<String>()
        val lovedMbids = HashSet<String>()

        if (isZipFile(file)) {
            walkZip(file, cancellationCheck) { kind, stream ->
                when (kind) {
                    ZipEntryKind.FEEDBACK -> {
                        parseFeedbackStream(
                            source = stream.source().buffer(),
                            lovedTrackKeys = lovedTrackKeys,
                            lovedMbids = lovedMbids,
                            cancellationCheck = cancellationCheck,
                        )
                    }
                    ZipEntryKind.LISTENS -> {
                        val stats =
                            parseListensStream(
                                source = stream.source().buffer(),
                                cancellationCheck = cancellationCheck,
                            ) { listen ->
                                totalListens++
                                val ts = listen.listenedAtSec
                                if (earliestSec == null || ts < earliestSec!!) earliestSec = ts
                                if (latestSec == null || ts > latestSec!!) latestSec = ts
                                if (maxTopTracks > 0) {
                                    val key =
                                        ListenBrainzSanitizer.normalizedTrackKey(
                                            listen.artistName,
                                            listen.trackName,
                                        )
                                    val existing = trackCounts[key]
                                    if (existing != null) {
                                        trackCounts[key] = existing + 1
                                    } else if (trackCounts.size < MAX_TRACK_KEYS_IN_SCAN) {
                                        trackCounts[key] = 1
                                    }
                                }
                            }
                        malformedCount += stats.malformedCount
                    }
                }
            }
        } else {
            file.inputStream().buffered().use { raw ->
                BoundedInputStream(raw, MAX_ENTRY_UNCOMPRESSED_BYTES).use { bounded ->
                    val stats =
                        parseListensStream(
                            source = bounded.source().buffer(),
                            cancellationCheck = cancellationCheck,
                        ) { listen ->
                            totalListens++
                            val ts = listen.listenedAtSec
                            if (earliestSec == null || ts < earliestSec!!) earliestSec = ts
                            if (latestSec == null || ts > latestSec!!) latestSec = ts
                            if (maxTopTracks > 0) {
                                val key =
                                    ListenBrainzSanitizer.normalizedTrackKey(
                                        listen.artistName,
                                        listen.trackName,
                                    )
                                val existing = trackCounts[key]
                                if (existing != null) {
                                    trackCounts[key] = existing + 1
                                } else if (trackCounts.size < MAX_TRACK_KEYS_IN_SCAN) {
                                    trackCounts[key] = 1
                                }
                            }
                        }
                    malformedCount += stats.malformedCount
                }
            }
        }

        val topKeys = selectTopKeys(trackCounts, maxTopTracks)
        return ScanSummary(
            totalListens = totalListens,
            malformedCount = malformedCount,
            earliestTimestampSec = earliestSec,
            latestTimestampSec = latestSec,
            topTrackKeysByPlayCount = topKeys,
            lovedTrackKeys = lovedTrackKeys,
            lovedRecordingMbids = lovedMbids,
        )
    }

    suspend fun streamFile(
        file: File,
        cancellationCheck: () -> Unit = {},
        onListen: suspend (ParsedListen) -> Unit,
    ): StreamSummary {
        var totalProcessed = 0L
        var malformedCount = 0L

        if (isZipFile(file)) {
            walkZipSuspend(file, cancellationCheck) { kind, stream ->
                if (kind == ZipEntryKind.LISTENS) {
                    val stats =
                        parseListensStreamSuspend(
                            source = stream.source().buffer(),
                            cancellationCheck = cancellationCheck,
                        ) { listen ->
                            totalProcessed++
                            onListen(listen)
                        }
                    malformedCount += stats.malformedCount
                }
            }
        } else {
            file.inputStream().buffered().use { raw ->
                BoundedInputStream(raw, MAX_ENTRY_UNCOMPRESSED_BYTES).use { bounded ->
                    val stats =
                        parseListensStreamSuspend(
                            source = bounded.source().buffer(),
                            cancellationCheck = cancellationCheck,
                        ) { listen ->
                            totalProcessed++
                            onListen(listen)
                        }
                    malformedCount += stats.malformedCount
                }
            }
        }

        return StreamSummary(totalProcessed = totalProcessed, malformedCount = malformedCount)
    }

    private fun selectTopKeys(
        counts: Map<String, Int>,
        limit: Int,
    ): List<String> {
        if (limit <= 0 || counts.isEmpty()) return emptyList()
        val heap = PriorityQueue<Map.Entry<String, Int>>(minOf(limit, counts.size), compareBy { it.value })
        for (entry in counts.entries) {
            if (heap.size < limit) {
                heap.offer(entry)
            } else if (entry.value > heap.peek()!!.value) {
                heap.poll()
                heap.offer(entry)
            }
        }
        return heap.sortedByDescending { it.value }.map { it.key }
    }

    private enum class ZipEntryKind {
        LISTENS,
        FEEDBACK,
    }

    private fun classifyZipEntry(rawName: String): ZipEntryKind? {
        val normalized = rawName.replace('\\', '/').trimStart('/')
        if (normalized.isEmpty()) return null
        val lower = normalized.lowercase(Locale.ROOT)
        val fileName = lower.substringAfterLast('/')
        if (lower.startsWith("__macosx/") || fileName.startsWith("._")) return null

        val isSupportedExt =
            fileName.endsWith(".jsonl") || fileName.endsWith(".ndjson") || fileName.endsWith(".json")
        if (!isSupportedExt) return null

        if (lower.startsWith("feedback/") || fileName.startsWith("feedback.")) {
            return ZipEntryKind.FEEDBACK
        }
        if (fileName == "user.json" ||
            fileName.startsWith("pinned") ||
            fileName.startsWith("playlist") ||
            lower.startsWith("playlists/")
        ) {
            return null
        }
        return ZipEntryKind.LISTENS
    }

    private fun walkZip(
        file: File,
        cancellationCheck: () -> Unit,
        consumer: (ZipEntryKind, InputStream) -> Unit,
    ) {
        val totalCounter = TotalByteBudget(MAX_TOTAL_UNCOMPRESSED_BYTES)
        ZipFile(file).use { zip ->
            val entries = zip.entries()
            var entryCount = 0
            while (entries.hasMoreElements()) {
                cancellationCheck()
                entryCount++
                if (entryCount > MAX_ZIP_ENTRIES) {
                    throw IOException("ZIP archive contains too many entries (limit $MAX_ZIP_ENTRIES)")
                }
                val entry = entries.nextElement()
                if (entry.isDirectory) continue
                val kind = classifyZipEntry(entry.name) ?: continue
                zip.getInputStream(entry).use { raw ->
                    ZipEntryGuardedStream(raw, entry, totalCounter).use { guarded ->
                        consumer(kind, guarded)
                    }
                }
            }
        }
    }

    private suspend fun walkZipSuspend(
        file: File,
        cancellationCheck: () -> Unit,
        consumer: suspend (ZipEntryKind, InputStream) -> Unit,
    ) {
        val totalCounter = TotalByteBudget(MAX_TOTAL_UNCOMPRESSED_BYTES)
        ZipFile(file).use { zip ->
            val entries = zip.entries()
            var entryCount = 0
            while (entries.hasMoreElements()) {
                cancellationCheck()
                entryCount++
                if (entryCount > MAX_ZIP_ENTRIES) {
                    throw IOException("ZIP archive contains too many entries (limit $MAX_ZIP_ENTRIES)")
                }
                val entry = entries.nextElement()
                if (entry.isDirectory) continue
                val kind = classifyZipEntry(entry.name) ?: continue
                zip.getInputStream(entry).use { raw ->
                    ZipEntryGuardedStream(raw, entry, totalCounter).use { guarded ->
                        consumer(kind, guarded)
                    }
                }
            }
        }
    }

    private data class ParseStats(val malformedCount: Long)

    private fun parseListensStream(
        source: BufferedSource,
        cancellationCheck: () -> Unit,
        onListen: (ParsedListen) -> Unit,
    ): ParseStats {
        consumeUtf8BomIfPresent(source)
        val firstNonWs = peekFirstNonWhitespaceByte(source) ?: return ParseStats(0L)
        var malformed = 0L
        var counter = 0L

        if (firstNonWs == '['.code) {
            val reader = JsonReader.of(source)
            reader.beginArray()
            while (reader.hasNext()) {
                if (counter++ % CANCELLATION_INTERVAL == 0L) cancellationCheck()
                val parsed =
                    try {
                        readListenObject(reader)
                    } catch (_: Exception) {
                        skipQuietly(reader)
                        null
                    }
                if (parsed != null) onListen(parsed) else malformed++
            }
            reader.endArray()
            return ParseStats(malformed)
        }

        if (firstNonWs == '{'.code && looksLikePayloadWrapper(source.peek())) {
            val reader = JsonReader.of(source)
            reader.beginObject()
            while (reader.hasNext()) {
                if (reader.nextName() == "payload") {
                    reader.beginObject()
                    while (reader.hasNext()) {
                        if (reader.nextName() == "listens") {
                            reader.beginArray()
                            while (reader.hasNext()) {
                                if (counter++ % CANCELLATION_INTERVAL == 0L) cancellationCheck()
                                val parsed =
                                    try {
                                        readListenObject(reader)
                                    } catch (_: Exception) {
                                        skipQuietly(reader)
                                        null
                                    }
                                if (parsed != null) onListen(parsed) else malformed++
                            }
                            reader.endArray()
                        } else {
                            reader.skipValue()
                        }
                    }
                    reader.endObject()
                } else {
                    reader.skipValue()
                }
            }
            reader.endObject()
            return ParseStats(malformed)
        }

        // JSONL / NDJSON: one listen JSON object per line
        val lineBuffer = Buffer()
        while (!source.exhausted()) {
            if (counter++ % CANCELLATION_INTERVAL == 0L) cancellationCheck()
            val line = readUtf8LineBounded(source, MAX_LINE_BYTES) ?: break
            if (line.isBlank()) continue
            lineBuffer.clear()
            lineBuffer.writeUtf8(line)
            val parsed =
                try {
                    val reader = JsonReader.of(lineBuffer)
                    readListenObject(reader)
                } catch (_: Exception) {
                    null
                }
            if (parsed != null) onListen(parsed) else malformed++
        }
        return ParseStats(malformed)
    }

    private suspend fun parseListensStreamSuspend(
        source: BufferedSource,
        cancellationCheck: () -> Unit,
        onListen: suspend (ParsedListen) -> Unit,
    ): ParseStats {
        consumeUtf8BomIfPresent(source)
        val firstNonWs = peekFirstNonWhitespaceByte(source) ?: return ParseStats(0L)
        var malformed = 0L
        var counter = 0L

        if (firstNonWs == '['.code) {
            val reader = JsonReader.of(source)
            reader.beginArray()
            while (reader.hasNext()) {
                if (counter++ % CANCELLATION_INTERVAL == 0L) cancellationCheck()
                val parsed =
                    try {
                        readListenObject(reader)
                    } catch (_: Exception) {
                        skipQuietly(reader)
                        null
                    }
                if (parsed != null) onListen(parsed) else malformed++
            }
            reader.endArray()
            return ParseStats(malformed)
        }

        if (firstNonWs == '{'.code && looksLikePayloadWrapper(source.peek())) {
            val reader = JsonReader.of(source)
            reader.beginObject()
            while (reader.hasNext()) {
                if (reader.nextName() == "payload") {
                    reader.beginObject()
                    while (reader.hasNext()) {
                        if (reader.nextName() == "listens") {
                            reader.beginArray()
                            while (reader.hasNext()) {
                                if (counter++ % CANCELLATION_INTERVAL == 0L) cancellationCheck()
                                val parsed =
                                    try {
                                        readListenObject(reader)
                                    } catch (_: Exception) {
                                        skipQuietly(reader)
                                        null
                                    }
                                if (parsed != null) onListen(parsed) else malformed++
                            }
                            reader.endArray()
                        } else {
                            reader.skipValue()
                        }
                    }
                    reader.endObject()
                } else {
                    reader.skipValue()
                }
            }
            reader.endObject()
            return ParseStats(malformed)
        }

        val lineBuffer = Buffer()
        while (!source.exhausted()) {
            if (counter++ % CANCELLATION_INTERVAL == 0L) cancellationCheck()
            val line = readUtf8LineBounded(source, MAX_LINE_BYTES) ?: break
            if (line.isBlank()) continue
            lineBuffer.clear()
            lineBuffer.writeUtf8(line)
            val parsed =
                try {
                    val reader = JsonReader.of(lineBuffer)
                    readListenObject(reader)
                } catch (_: Exception) {
                    null
                }
            if (parsed != null) onListen(parsed) else malformed++
        }
        return ParseStats(malformed)
    }

    private fun parseFeedbackStream(
        source: BufferedSource,
        lovedTrackKeys: MutableSet<String>,
        lovedMbids: MutableSet<String>,
        cancellationCheck: () -> Unit,
    ) {
        consumeUtf8BomIfPresent(source)
        val firstNonWs = peekFirstNonWhitespaceByte(source) ?: return
        var counter = 0L

        if (firstNonWs == '['.code) {
            val reader = JsonReader.of(source)
            reader.beginArray()
            while (reader.hasNext()) {
                if (counter++ % CANCELLATION_INTERVAL == 0L) cancellationCheck()
                try {
                    readFeedbackObject(reader, lovedTrackKeys, lovedMbids)
                } catch (_: Exception) {
                    skipQuietly(reader)
                }
            }
            reader.endArray()
            return
        }

        val lineBuffer = Buffer()
        while (!source.exhausted()) {
            if (counter++ % CANCELLATION_INTERVAL == 0L) cancellationCheck()
            val line = readUtf8LineBounded(source, MAX_LINE_BYTES) ?: break
            if (line.isBlank()) continue
            lineBuffer.clear()
            lineBuffer.writeUtf8(line)
            try {
                readFeedbackObject(JsonReader.of(lineBuffer), lovedTrackKeys, lovedMbids)
            } catch (_: Exception) {
                // Skip malformed feedback line
            }
        }
    }

    private fun readFeedbackObject(
        reader: JsonReader,
        lovedTrackKeys: MutableSet<String>,
        lovedMbids: MutableSet<String>,
    ) {
        if (reader.peek() != JsonReader.Token.BEGIN_OBJECT) {
            reader.skipValue()
            return
        }
        var score: Int? = null
        var recordingMbid: String? = null
        var artistName: String? = null
        var trackName: String? = null

        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "score" -> score = reader.nextIntOrNull()
                "recording_mbid" -> recordingMbid = reader.nextStringOrNull()
                "track_metadata" -> {
                    if (reader.peek() == JsonReader.Token.BEGIN_OBJECT) {
                        reader.beginObject()
                        while (reader.hasNext()) {
                            when (reader.nextName()) {
                                "artist_name" -> artistName = reader.nextStringOrNull()
                                "track_name" -> trackName = reader.nextStringOrNull()
                                else -> reader.skipValue()
                            }
                        }
                        reader.endObject()
                    } else {
                        reader.skipValue()
                    }
                }
                else -> reader.skipValue()
            }
        }
        reader.endObject()

        if (score != 1) return
        ListenBrainzSanitizer.sanitizeUuid(recordingMbid)?.let { uuid ->
            if (lovedMbids.size < MAX_LOVED_ITEMS) lovedMbids.add(uuid)
        }
        val cleanArtist = ListenBrainzSanitizer.sanitizeText(artistName)
        val cleanTrack = ListenBrainzSanitizer.sanitizeText(trackName)
        if (cleanArtist != null && cleanTrack != null && lovedTrackKeys.size < MAX_LOVED_ITEMS) {
            lovedTrackKeys.add(ListenBrainzSanitizer.normalizedTrackKey(cleanArtist, cleanTrack))
        }
    }

    private fun readListenObject(reader: JsonReader): ParsedListen? {
        if (reader.peek() != JsonReader.Token.BEGIN_OBJECT) {
            reader.skipValue()
            return null
        }

        var listenedAt: Long? = null
        var artistName: String? = null
        var trackName: String? = null
        var releaseName: String? = null
        var durationMs: Long? = null
        var durationSec: Long? = null
        var infoRecordingMbid: String? = null
        var infoReleaseMbid: String? = null
        var infoArtistMbid: String? = null
        var spotifyRaw: String? = null
        var mapRecordingMbid: String? = null
        var mapReleaseMbid: String? = null
        var mapArtistMbid: String? = null
        var caaId: Long? = null
        var caaReleaseMbid: String? = null

        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "listened_at" -> listenedAt = reader.nextLongOrNull()
                "track_metadata" -> {
                    if (reader.peek() == JsonReader.Token.BEGIN_OBJECT) {
                        reader.beginObject()
                        while (reader.hasNext()) {
                            when (reader.nextName()) {
                                "artist_name" -> artistName = reader.nextStringOrNull()
                                "track_name" -> trackName = reader.nextStringOrNull()
                                "release_name" -> releaseName = reader.nextStringOrNull()
                                "additional_info" -> {
                                    if (reader.peek() == JsonReader.Token.BEGIN_OBJECT) {
                                        reader.beginObject()
                                        while (reader.hasNext()) {
                                            when (reader.nextName()) {
                                                "duration_ms" -> durationMs = reader.nextLongOrNull()
                                                "duration" -> durationSec = reader.nextLongOrNull()
                                                "recording_mbid" -> infoRecordingMbid = reader.nextStringOrNull()
                                                "release_mbid" -> infoReleaseMbid = reader.nextStringOrNull()
                                                "artist_mbids" -> infoArtistMbid = readFirstStringFromArray(reader)
                                                "spotify_id" -> spotifyRaw = reader.nextStringOrNull()
                                                else -> reader.skipValue()
                                            }
                                        }
                                        reader.endObject()
                                    } else {
                                        reader.skipValue()
                                    }
                                }
                                "mbid_mapping" -> {
                                    if (reader.peek() == JsonReader.Token.BEGIN_OBJECT) {
                                        reader.beginObject()
                                        while (reader.hasNext()) {
                                            when (reader.nextName()) {
                                                "recording_mbid" -> mapRecordingMbid = reader.nextStringOrNull()
                                                "release_mbid" -> mapReleaseMbid = reader.nextStringOrNull()
                                                "artist_mbids" -> mapArtistMbid = mapArtistMbid ?: readFirstStringFromArray(reader)
                                                "artists" -> mapArtistMbid = mapArtistMbid ?: readFirstArtistMbidFromMappedArtists(reader)
                                                "caa_id" -> caaId = reader.nextLongOrNull()
                                                "caa_release_mbid" -> caaReleaseMbid = reader.nextStringOrNull()
                                                else -> reader.skipValue()
                                            }
                                        }
                                        reader.endObject()
                                    } else {
                                        reader.skipValue()
                                    }
                                }
                                else -> reader.skipValue()
                            }
                        }
                        reader.endObject()
                    } else {
                        reader.skipValue()
                    }
                }
                else -> reader.skipValue()
            }
        }
        reader.endObject()

        val validTs = ListenBrainzSanitizer.sanitizeTimestampSec(listenedAt) ?: return null
        val cleanTrack = ListenBrainzSanitizer.sanitizeText(trackName) ?: return null
        val cleanArtist = ListenBrainzSanitizer.sanitizeText(artistName) ?: return null
        val cleanAlbum = ListenBrainzSanitizer.sanitizeText(releaseName)

        return ParsedListen(
            trackName = cleanTrack,
            artistName = cleanArtist,
            albumName = cleanAlbum,
            listenedAtSec = validTs,
            durationMs = ListenBrainzSanitizer.sanitizeDurationMs(durationMs, durationSec),
            recordingMbid =
                ListenBrainzSanitizer.sanitizeUuid(mapRecordingMbid)
                    ?: ListenBrainzSanitizer.sanitizeUuid(infoRecordingMbid),
            releaseMbid =
                ListenBrainzSanitizer.sanitizeUuid(mapReleaseMbid)
                    ?: ListenBrainzSanitizer.sanitizeUuid(infoReleaseMbid),
            artistMbid =
                ListenBrainzSanitizer.sanitizeUuid(mapArtistMbid)
                    ?: ListenBrainzSanitizer.sanitizeUuid(infoArtistMbid),
            spotifyTrackId = ListenBrainzSanitizer.extractSpotifyTrackId(spotifyRaw),
            coverArtUrl = ListenBrainzSanitizer.buildCoverArtUrl(caaReleaseMbid, caaId),
        )
    }

    private fun readFirstStringFromArray(reader: JsonReader): String? {
        if (reader.peek() != JsonReader.Token.BEGIN_ARRAY) {
            reader.skipValue()
            return null
        }
        var first: String? = null
        reader.beginArray()
        while (reader.hasNext()) {
            if (first == null) {
                first = reader.nextStringOrNull()
            } else {
                reader.skipValue()
            }
        }
        reader.endArray()
        return first
    }

    private fun readFirstArtistMbidFromMappedArtists(reader: JsonReader): String? {
        if (reader.peek() != JsonReader.Token.BEGIN_ARRAY) {
            reader.skipValue()
            return null
        }
        var first: String? = null
        reader.beginArray()
        while (reader.hasNext()) {
            if (reader.peek() == JsonReader.Token.BEGIN_OBJECT) {
                reader.beginObject()
                while (reader.hasNext()) {
                    if (reader.nextName() == "artist_mbid") {
                        val candidate = reader.nextStringOrNull()
                        if (first == null && !candidate.isNullOrBlank()) {
                            first = candidate
                        }
                    } else {
                        reader.skipValue()
                    }
                }
                reader.endObject()
            } else {
                reader.skipValue()
            }
        }
        reader.endArray()
        return first
    }

    private fun consumeUtf8BomIfPresent(source: BufferedSource) {
        val peek = source.peek()
        if (peek.request(3L)) {
            val b0 = peek.readByte().toInt() and 0xFF
            val b1 = peek.readByte().toInt() and 0xFF
            val b2 = peek.readByte().toInt() and 0xFF
            if (b0 == 0xEF && b1 == 0xBB && b2 == 0xBF) {
                source.skip(3L)
            }
        }
    }

    private fun looksLikePayloadWrapper(peekSource: BufferedSource): Boolean =
        try {
            val reader = JsonReader.of(peekSource)
            reader.beginObject()
            var hasPayload = false
            while (reader.hasNext()) {
                if (reader.nextName() == "payload") {
                    hasPayload = true
                    break
                }
                reader.skipValue()
            }
            hasPayload
        } catch (_: Exception) {
            false
        }

    private fun peekFirstNonWhitespaceByte(source: BufferedSource): Int? {
        val peek = source.peek()
        while (!peek.exhausted()) {
            val b = peek.readByte().toInt() and 0xFF
            if (!b.toChar().isWhitespace()) return b
        }
        return null
    }

    private fun readUtf8LineBounded(
        source: BufferedSource,
        maxLineBytes: Int,
    ): String? {
        if (source.exhausted()) return null
        val newlineIdx = source.indexOf('\n'.code.toByte(), 0L, maxLineBytes.toLong())
        if (newlineIdx >= 0L) {
            val line = source.readUtf8(newlineIdx)
            source.skip(1L)
            return if (line.endsWith('\r')) line.dropLast(1) else line
        }
        if (source.request(maxLineBytes.toLong() + 1L)) {
            throw IOException("Export line exceeds ${maxLineBytes / 1024}KB safety limit")
        }
        val remaining = source.readUtf8()
        return if (remaining.endsWith('\r')) remaining.dropLast(1) else remaining
    }

    private fun skipQuietly(reader: JsonReader) {
        try {
            reader.skipValue()
        } catch (_: Exception) {
            // Stream positioned badly; caller loop will terminate cleanly
        }
    }

    private fun isZipFile(file: File): Boolean {
        if (file.name.endsWith(".zip", ignoreCase = true)) return true
        return try {
            file.inputStream().use { stream ->
                val sig = ByteArray(4)
                if (stream.read(sig) < 4) return false
                sig[0] == 'P'.code.toByte() &&
                    sig[1] == 'K'.code.toByte() &&
                    (sig[2] == 3.toByte() || sig[2] == 5.toByte())
            }
        } catch (_: IOException) {
            false
        }
    }

    private class TotalByteBudget(private val maxTotalBytes: Long) {
        var totalRead = 0L
            private set

        fun record(bytes: Long) {
            totalRead += bytes
            if (totalRead > maxTotalBytes) {
                throw IOException("Archive total uncompressed size exceeds ${maxTotalBytes / (1024 * 1024)}MB limit")
            }
        }
    }

    private class BoundedInputStream(
        stream: InputStream,
        private val maxBytes: Long,
    ) : FilterInputStream(stream) {
        private var readSoFar = 0L

        private fun check(n: Int) {
            if (n <= 0) return
            readSoFar += n
            if (readSoFar > maxBytes) {
                throw IOException("File exceeds ${maxBytes / (1024 * 1024)}MB safety limit")
            }
        }

        override fun read(): Int = super.read().also { if (it >= 0) check(1) }

        override fun read(
            b: ByteArray,
            off: Int,
            len: Int,
        ): Int = super.read(b, off, len).also { check(it) }
    }

    private class ZipEntryGuardedStream(
        stream: InputStream,
        private val entry: ZipEntry,
        private val totalBudget: TotalByteBudget,
    ) : FilterInputStream(stream) {
        private var entryRead = 0L

        private fun check(n: Int) {
            if (n <= 0) return
            entryRead += n
            if (entryRead > MAX_ENTRY_UNCOMPRESSED_BYTES) {
                throw IOException("ZIP entry exceeds ${MAX_ENTRY_UNCOMPRESSED_BYTES / (1024 * 1024)}MB safety limit")
            }
            totalBudget.record(n.toLong())
            val compressed = entry.compressedSize
            if (compressed > 0L && entryRead > MIN_BYTES_FOR_RATIO_CHECK && entryRead / compressed > MAX_COMPRESSION_RATIO) {
                throw IOException("ZIP entry compression ratio exceeds safety limit")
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

private fun JsonReader.nextStringOrNull(): String? =
    if (peek() == JsonReader.Token.NULL) {
        nextNull<Unit>()
        null
    } else {
        nextString()
    }

private fun JsonReader.nextLongOrNull(): Long? =
    when (peek()) {
        JsonReader.Token.NULL -> {
            nextNull<Unit>()
            null
        }
        JsonReader.Token.NUMBER -> nextLong()
        JsonReader.Token.STRING -> nextString().toLongOrNull()
        else -> {
            skipValue()
            null
        }
    }

private fun JsonReader.nextIntOrNull(): Int? =
    when (peek()) {
        JsonReader.Token.NULL -> {
            nextNull<Unit>()
            null
        }
        JsonReader.Token.NUMBER -> nextInt()
        JsonReader.Token.STRING -> nextString().toIntOrNull()
        else -> {
            skipValue()
            null
        }
    }
