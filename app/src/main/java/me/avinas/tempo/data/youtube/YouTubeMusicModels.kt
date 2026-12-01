package me.avinas.tempo.data.youtube

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

@JsonClass(generateAdapter = true)
data class YouTubeWatchHistoryEntry(
    @Json(name = "header") val header: String?,
    @Json(name = "title") val title: String?,
    @Json(name = "titleUrl") val titleUrl: String?,
    @Json(name = "subtitles") val subtitles: List<YouTubeSubtitle>?,
    @Json(name = "time") val time: String?,
    @Json(name = "products") val products: List<String>?,
    @Json(name = "activityControls") val activityControls: List<String>?,
    @Json(name = "description") val description: String?,
) {
    val isYouTubeMusic: Boolean
        get() =
            header?.contains("YouTube Music", ignoreCase = true) == true ||
                products?.any { it.contains("YouTube Music", ignoreCase = true) } == true ||
                titleUrl?.contains("music.youtube.com") == true

    val timestampMillis: Long
        get() = parseYouTubeTimestamp(time)
}

@JsonClass(generateAdapter = true)
data class YouTubeSubtitle(
    @Json(name = "name") val name: String?,
    @Json(name = "url") val url: String?,
)

private val LOCAL_SPACE_TIMESTAMP_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

internal fun parseYouTubeTimestamp(value: String?): Long {
    if (value.isNullOrBlank()) return 0L
    val trimmed = value.trim()

    try {
        return Instant.parse(trimmed).toEpochMilli()
    } catch (_: DateTimeParseException) {
    }

    try {
        return OffsetDateTime
            .parse(trimmed, DateTimeFormatter.ISO_OFFSET_DATE_TIME)
            .toInstant()
            .toEpochMilli()
    } catch (_: DateTimeParseException) {
    }

    try {
        return LocalDateTime
            .parse(trimmed, DateTimeFormatter.ISO_LOCAL_DATE_TIME)
            .toInstant(ZoneOffset.UTC)
            .toEpochMilli()
    } catch (_: DateTimeParseException) {
    }

    try {
        return LocalDateTime
            .parse(trimmed, LOCAL_SPACE_TIMESTAMP_FORMATTER)
            .toInstant(ZoneOffset.UTC)
            .toEpochMilli()
    } catch (_: DateTimeParseException) {
    }

    return 0L
}

private val HTML_ENTITY_REGEX = Regex("&(#x[0-9a-fA-F]+|#[0-9]+|[a-zA-Z]+);")

internal fun unescapeHtmlEntities(text: String): String {
    if (!text.contains('&')) return text
    return HTML_ENTITY_REGEX.replace(text) { match ->
        val token = match.groupValues[1]
        when {
            token.startsWith("#x", ignoreCase = true) -> {
                val cp = token.substring(2).toIntOrNull(16)
                if (cp != null && Character.isValidCodePoint(cp)) String(Character.toChars(cp)) else match.value
            }

            token.startsWith("#") -> {
                val cp = token.substring(1).toIntOrNull()
                if (cp != null && Character.isValidCodePoint(cp)) String(Character.toChars(cp)) else match.value
            }

            else -> {
                when (token.lowercase()) {
                    "amp" -> "&"
                    "lt" -> "<"
                    "gt" -> ">"
                    "quot" -> "\""
                    "apos" -> "'"
                    "nbsp" -> " "
                    "ensp", "emsp", "thinsp" -> " "
                    "ndash" -> "\u2013"
                    "mdash" -> "\u2014"
                    "lsquo" -> "\u2018"
                    "rsquo" -> "\u2019"
                    "ldquo" -> "\u201C"
                    "rdquo" -> "\u201D"
                    "hellip" -> "\u2026"
                    else -> match.value
                }
            }
        }
    }
}

/**
 * Random-access ZIP Central Directory reader over a seekable [FileChannel].
 *
 * Google Takeout archives are often multi-gigabyte ZIPs (sometimes ZIP64) containing
 * thousands of non-history files (Photos, Drive, YouTube videos/playlists) alphabetically
 * ahead of `YouTube and YouTube Music/history/watch-history.json`. Reading the Central
 * Directory lets us locate and inflate ONLY watch-history entries without decompressing
 * gigabytes of unrelated files.
 *
 * Returns null from [open] for non-seekable channels or unsupported/corrupt structures so
 * callers can seamlessly fall back to sequential `ZipInputStream`.
 */
internal class SeekableZipReader private constructor(
    private val channel: FileChannel,
    private val fileSize: Long,
    val entries: List<Entry>,
) {
    data class Entry(
        val name: String,
        val method: Int,
        val compressedSize: Long,
        val uncompressedSize: Long,
        val localHeaderOffset: Long,
        val isDirectory: Boolean,
        val isEncrypted: Boolean,
    )

    fun openEntry(entry: Entry): InputStream {
        if (entry.isEncrypted) {
            throw IOException("Encrypted ZIP entries are not supported: ${entry.name}")
        }
        if (entry.method != METHOD_STORED && entry.method != METHOD_DEFLATED) {
            throw IOException("Unsupported ZIP compression method ${entry.method} for ${entry.name}")
        }
        val headerBuf = ByteArray(30)
        readFullyAt(channel, entry.localHeaderOffset, headerBuf)
        val bb = ByteBuffer.wrap(headerBuf).order(ByteOrder.LITTLE_ENDIAN)
        if (bb.getInt(0) != SIG_LOCAL_FILE_HEADER) {
            throw IOException("Invalid local file header for ${entry.name}")
        }
        val localNameLen = bb.getShort(26).toInt() and 0xFFFF
        val localExtraLen = bb.getShort(28).toInt() and 0xFFFF
        val dataOffset = entry.localHeaderOffset + 30L + localNameLen + localExtraLen
        if (dataOffset < 0 || entry.compressedSize < 0 || dataOffset + entry.compressedSize > fileSize) {
            throw IOException("Entry data out of bounds for ${entry.name}")
        }

        val slice = ChannelSliceInputStream(channel, dataOffset, entry.compressedSize)
        return when (entry.method) {
            METHOD_STORED -> slice
            METHOD_DEFLATED -> {
                val inflater = Inflater(true)
                object : InflaterInputStream(slice, inflater, 32 * 1024) {
                    private var isClosed = false

                    override fun close() {
                        if (!isClosed) {
                            isClosed = true
                            try {
                                super.close()
                            } finally {
                                inflater.end()
                            }
                        }
                    }
                }
            }
            else -> throw IOException("Unsupported ZIP compression method ${entry.method}")
        }
    }

    private class ChannelSliceInputStream(
        private val channel: FileChannel,
        startOffset: Long,
        length: Long,
    ) : InputStream() {
        private var position = startOffset
        private var remaining = length
        private val singleByte = ByteArray(1)

        override fun read(): Int {
            val n = read(singleByte, 0, 1)
            return if (n == -1) -1 else singleByte[0].toInt() and 0xFF
        }

        override fun read(
            b: ByteArray,
            off: Int,
            len: Int,
        ): Int {
            if (len == 0) return 0
            if (remaining <= 0) return -1
            val toRead = minOf(len.toLong(), remaining).toInt()
            val buf = ByteBuffer.wrap(b, off, toRead)
            val n = channel.read(buf, position)
            if (n <= 0) return -1
            position += n
            remaining -= n
            return n
        }

        override fun close() {
            // Caller owns the FileChannel lifecycle.
        }
    }

    companion object {
        private const val SIG_LOCAL_FILE_HEADER = 0x04034B50
        private const val SIG_CENTRAL_DIR_HEADER = 0x02014B50
        private const val SIG_EOCD = 0x06054B50
        private const val SIG_ZIP64_EOCD_LOCATOR = 0x07064B50
        private const val SIG_ZIP64_EOCD = 0x06064B50
        private const val EXTRA_ZIP64_ID = 0x0001
        private const val METHOD_STORED = 0
        private const val METHOD_DEFLATED = 8
        private const val MAX_EOCD_SEARCH = 22 + 65_535
        private const val MAX_CD_BYTES = 64L * 1024 * 1024
        private const val MAX_ENTRIES = 200_000

        fun open(channel: FileChannel): SeekableZipReader? {
            val size =
                try {
                    channel.size()
                } catch (_: Exception) {
                    return null
                }
            if (size < 22L) return null

            val tailLen = minOf(size, MAX_EOCD_SEARCH.toLong()).toInt()
            val tailStart = size - tailLen
            val tail = ByteArray(tailLen)
            try {
                readFullyAt(channel, tailStart, tail)
            } catch (_: Exception) {
                return null
            }

            val tailBb = ByteBuffer.wrap(tail).order(ByteOrder.LITTLE_ENDIAN)
            var eocdLocalPos = -1
            for (pos in tailLen - 22 downTo 0) {
                if (tailBb.getInt(pos) == SIG_EOCD) {
                    val commentLen = tailBb.getShort(pos + 20).toInt() and 0xFFFF
                    if (pos + 22 + commentLen == tailLen) {
                        eocdLocalPos = pos
                        break
                    }
                }
            }
            if (eocdLocalPos < 0) return null

            var totalEntries = (tailBb.getShort(eocdLocalPos + 10).toInt() and 0xFFFF).toLong()
            var cdSize = tailBb.getInt(eocdLocalPos + 12).toLong() and 0xFFFFFFFFL
            var cdOffset = tailBb.getInt(eocdLocalPos + 16).toLong() and 0xFFFFFFFFL
            val eocdAbsolutePos = tailStart + eocdLocalPos

            // Resolve ZIP64 End of Central Directory when any 32-bit/16-bit field overflows.
            if (totalEntries == 0xFFFFL || cdSize == 0xFFFFFFFFL || cdOffset == 0xFFFFFFFFL) {
                if (eocdAbsolutePos < 20L) return null
                val locator = ByteArray(20)
                try {
                    readFullyAt(channel, eocdAbsolutePos - 20L, locator)
                } catch (_: Exception) {
                    return null
                }
                val locBb = ByteBuffer.wrap(locator).order(ByteOrder.LITTLE_ENDIAN)
                if (locBb.getInt(0) != SIG_ZIP64_EOCD_LOCATOR) return null
                val zip64EocdOffset = locBb.getLong(8)
                if (zip64EocdOffset < 0 || zip64EocdOffset + 56L > size) return null

                val z64 = ByteArray(56)
                try {
                    readFullyAt(channel, zip64EocdOffset, z64)
                } catch (_: Exception) {
                    return null
                }
                val z64Bb = ByteBuffer.wrap(z64).order(ByteOrder.LITTLE_ENDIAN)
                if (z64Bb.getInt(0) != SIG_ZIP64_EOCD) return null
                totalEntries = z64Bb.getLong(32)
                cdSize = z64Bb.getLong(40)
                cdOffset = z64Bb.getLong(48)
            }

            if (totalEntries < 0 || totalEntries > MAX_ENTRIES) return null
            if (cdOffset < 0 || cdSize < 0 || cdSize > MAX_CD_BYTES || cdOffset + cdSize > size) return null

            val cdBytes = ByteArray(cdSize.toInt())
            try {
                readFullyAt(channel, cdOffset, cdBytes)
            } catch (_: Exception) {
                return null
            }

            val cdBb = ByteBuffer.wrap(cdBytes).order(ByteOrder.LITTLE_ENDIAN)
            val entries = ArrayList<Entry>(minOf(totalEntries.toInt(), 4096))
            var offset = 0
            while (offset + 46 <= cdBytes.size && entries.size < MAX_ENTRIES) {
                if (cdBb.getInt(offset) != SIG_CENTRAL_DIR_HEADER) return null
                val flags = cdBb.getShort(offset + 8).toInt() and 0xFFFF
                val method = cdBb.getShort(offset + 10).toInt() and 0xFFFF
                var compSize = cdBb.getInt(offset + 20).toLong() and 0xFFFFFFFFL
                var uncompSize = cdBb.getInt(offset + 24).toLong() and 0xFFFFFFFFL
                val nameLen = cdBb.getShort(offset + 28).toInt() and 0xFFFF
                val extraLen = cdBb.getShort(offset + 30).toInt() and 0xFFFF
                val commentLen = cdBb.getShort(offset + 32).toInt() and 0xFFFF
                var localHeaderOff = cdBb.getInt(offset + 42).toLong() and 0xFFFFFFFFL

                val nameStart = offset + 46
                val extraStart = nameStart + nameLen
                val nextOffset = extraStart + extraLen + commentLen
                if (nextOffset > cdBytes.size) return null

                val name = String(cdBytes, nameStart, nameLen, Charsets.UTF_8)

                if (uncompSize == 0xFFFFFFFFL || compSize == 0xFFFFFFFFL || localHeaderOff == 0xFFFFFFFFL) {
                    var ep = extraStart
                    val extraEnd = extraStart + extraLen
                    while (ep + 4 <= extraEnd) {
                        val headerId = cdBb.getShort(ep).toInt() and 0xFFFF
                        val dataSize = cdBb.getShort(ep + 2).toInt() and 0xFFFF
                        ep += 4
                        if (ep + dataSize > extraEnd) break
                        if (headerId == EXTRA_ZIP64_ID) {
                            var zp = ep
                            val zEnd = ep + dataSize
                            if (uncompSize == 0xFFFFFFFFL && zp + 8 <= zEnd) {
                                uncompSize = cdBb.getLong(zp)
                                zp += 8
                            }
                            if (compSize == 0xFFFFFFFFL && zp + 8 <= zEnd) {
                                compSize = cdBb.getLong(zp)
                                zp += 8
                            }
                            if (localHeaderOff == 0xFFFFFFFFL && zp + 8 <= zEnd) {
                                localHeaderOff = cdBb.getLong(zp)
                            }
                            break
                        }
                        ep += dataSize
                    }
                }

                entries.add(
                    Entry(
                        name = name,
                        method = method,
                        compressedSize = compSize,
                        uncompressedSize = uncompSize,
                        localHeaderOffset = localHeaderOff,
                        isDirectory = name.endsWith("/"),
                        isEncrypted = (flags and 0x0001) != 0,
                    ),
                )
                offset = nextOffset
            }

            return SeekableZipReader(channel, size, entries)
        }

        private fun readFullyAt(
            channel: FileChannel,
            startPos: Long,
            dest: ByteArray,
        ) {
            val bb = ByteBuffer.wrap(dest)
            var pos = startPos
            while (bb.hasRemaining()) {
                val n = channel.read(bb, pos)
                if (n <= 0) throw IOException("Unexpected EOF at $pos")
                pos += n
            }
        }
    }
}
