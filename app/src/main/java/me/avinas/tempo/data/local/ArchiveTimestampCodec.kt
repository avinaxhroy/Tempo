package me.avinas.tempo.data.local

import java.nio.ByteBuffer

/**
 * Delta-encoded timestamp blob codec for `scrobbles_archive.timestamps_blob`.
 *
 * Wire format (big-endian):
 *  - base timestamp: Long (milliseconds)
 *  - count: Int
 *  - count-1 deltas: Int each, in **seconds**, relative to the previous timestamp
 *
 * Uses direct exact-size [ByteBuffer] encoding/decoding with zero intermediate stream wrappers
 * or buffer resizing, and provides zero-allocation traversal helpers for range queries.
 */
object ArchiveTimestampCodec {
    /** Long base timestamp + Int count, i.e. the bytes before the first delta. */
    @PublishedApi
    internal const val HEADER_BYTES = 12

    /** Each delta is one Int. */
    @PublishedApi
    internal const val DELTA_BYTES = 4

    /**
     * Compress timestamps using delta encoding.
     * Timestamps are assumed to be sorted ascending.
     */
    fun compress(timestamps: List<Long>): ByteArray {
        val count = timestamps.size
        if (count == 0) return ByteArray(0)

        val bytes = ByteArray(HEADER_BYTES + (count - 1) * DELTA_BYTES)
        val buf = ByteBuffer.wrap(bytes)

        val first = timestamps[0]
        buf.putLong(first)
        buf.putInt(count)

        // Deltas are seconds to save space. Clamp to 0..Int.MAX_VALUE so an extreme span
        // (>68 years, e.g. from a bad-clock 1970 or far-future scrobble) can never wrap into a
        // negative Int that causes decompress() to reject the entire track's history.
        var prev = first
        for (i in 1 until count) {
            val rawDeltaSec = (timestamps[i] - prev) / 1000L
            val delta = rawDeltaSec.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
            buf.putInt(delta)
            prev += delta * 1000L
        }

        return bytes
    }

    /**
     * Primitive-array overload of [compress] that avoids boxing [Long] timestamps during bulk
     * archive imports. Expects `timestamps[0 until count]` to be sorted ascending.
     */
    fun compress(
        timestamps: LongArray,
        count: Int = timestamps.size,
    ): ByteArray {
        if (count <= 0) return ByteArray(0)

        val bytes = ByteArray(HEADER_BYTES + (count - 1) * DELTA_BYTES)
        val buf = ByteBuffer.wrap(bytes)

        val first = timestamps[0]
        buf.putLong(first)
        buf.putInt(count)

        var prev = first
        for (i in 1 until count) {
            val rawDeltaSec = (timestamps[i] - prev) / 1000L
            val delta = rawDeltaSec.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
            buf.putInt(delta)
            prev += delta * 1000L
        }

        return bytes
    }

    /**
     * Decompress timestamps from an archive blob.
     * Returns an empty list for empty or malformed blobs (never throws).
     *
     * Blobs are not necessarily ours: they also arrive inside user-supplied backup files
     * (`ImportExportManager.replayStagedArchive`), so the header is not taken on faith.
     */
    fun decompress(blob: ByteArray): List<Long> {
        if (blob.size < HEADER_BYTES) return emptyList()
        val buf = ByteBuffer.wrap(blob)
        val baseTimestamp = buf.long
        val count = buf.int

        if (count <= 0) return emptyList()
        if (count == 1) return listOf(baseTimestamp)

        // A valid blob carries DELTA_BYTES per delta, so `count` cannot exceed what the
        // payload can hold.
        if (count - 1 > (blob.size - HEADER_BYTES) / DELTA_BYTES) return emptyList()

        val timestamps = ArrayList<Long>(count)
        timestamps.add(baseTimestamp)
        var current = baseTimestamp

        for (i in 1 until count) {
            val deltaSec = buf.int
            // Every producer sorts ascending before compressing, so a negative delta can
            // only come from corruption or tampering.
            if (deltaSec < 0) return emptyList()
            current += deltaSec * 1000L
            timestamps.add(current)
        }

        return timestamps
    }

    /**
     * Visit every timestamp in [blob] in ascending order without allocating a [List].
     * Validates structural integrity upfront (including negative-delta scan) so corrupted blobs
     * never emit partial timestamps.
     */
    inline fun forEachTimestamp(
        blob: ByteArray,
        action: (Long) -> Unit,
    ) {
        if (blob.size < HEADER_BYTES) return
        val buf = ByteBuffer.wrap(blob)
        val baseTimestamp = buf.long
        val count = buf.int

        if (count <= 0) return
        if (count == 1) {
            action(baseTimestamp)
            return
        }
        if (count - 1 > (blob.size - HEADER_BYTES) / DELTA_BYTES) return

        // Validate deltas first so a corrupt negative delta mid-blob emits nothing, matching decompress().
        val startPos = buf.position()
        for (i in 1 until count) {
            if (buf.int < 0) return
        }
        buf.position(startPos)

        action(baseTimestamp)
        var current = baseTimestamp
        for (i in 1 until count) {
            current += buf.int * 1000L
            action(current)
        }
    }

    /**
     * Count how many timestamps in [blob] fall within `[startTime, endTime]` without allocating
     * any list or boxed [Long]s.
     */
    fun countInRange(
        blob: ByteArray,
        startTime: Long,
        endTime: Long,
    ): Int {
        if (blob.size < HEADER_BYTES) return 0
        val buf = ByteBuffer.wrap(blob)
        val baseTimestamp = buf.long
        val count = buf.int

        if (count <= 0) return 0
        if (count == 1) return if (baseTimestamp in startTime..endTime) 1 else 0
        if (count - 1 > (blob.size - HEADER_BYTES) / DELTA_BYTES) return 0

        var matches = if (baseTimestamp in startTime..endTime) 1 else 0
        var current = baseTimestamp
        for (i in 1 until count) {
            val deltaSec = buf.int
            if (deltaSec < 0) return 0
            current += deltaSec * 1000L
            if (current in startTime..endTime) {
                matches++
            } else if (current > endTime) {
                // Remaining deltas must still be validated for negative corruption only if needed,
                // but timestamps are monotonically non-decreasing so we just validate sign.
                for (j in i + 1 until count) {
                    if (buf.int < 0) return 0
                }
                break
            }
        }
        return matches
    }
}
