package me.avinas.tempo.data.musicolet

import java.time.Instant
import java.time.ZoneId

/**
 * Places a period's play count onto a timeline.
 *
 * Musicolet counts plays per period and never records when a play happened, so every
 * timestamp this produces is an estimate. Two properties make that acceptable:
 *
 *  * **Deterministic.** The same backup always yields the same timestamps, so the
 *    content fingerprint of each event is stable and re-importing is a no-op rather
 *    than a second copy of the listener's history.
 *  * **Bounded and ordered.** Plays are spread evenly across the period, kept at
 *    least [MIN_SPACING_MS] apart, and never placed after [Bucket]'s end or the
 *    "not after" instant an import supplies. A play that will not fit is reported as
 *    dropped instead of being stacked on top of another or pushed into the future.
 *
 * Plays land between 07:00 and midnight local time whenever the window overlaps waking
 * hours. Musicolet cannot know the hour either, and a uniform spread over the whole
 * day would invent overnight listening that never happened, inflating night-owl
 * statistics and the hour histogram.
 */
internal object MusicoletPlaySynthesizer {
    /** Floor on the gap between two plays, matching the DAO's same-source tolerance. */
    const val MIN_SPACING_MS = 6_000L

    /** A period's window, half-open: `[startMs, endMs)`. */
    data class Bucket(
        val startMs: Long,
        val endMs: Long,
    )

    /** Placed timestamps in ascending order, and how many could not be placed. */
    data class Placement(
        val timestamps: List<Long>,
        val dropped: Long,
    )

    /** Upper bound on plays for one song in one period; far beyond real listening. */
    const val MAX_PLAYS_PER_BUCKET = 20_000

    private const val WAKING_START_MS = 7L * 3_600_000L
    private const val MIN_WAKING_WINDOW_MS = 3_600_000L

    /**
     * Spreads [requested] plays across [bucket], stopping at [notAfterMs].
     *
     * [notAfterMs] is normally the backup's snapshot time or "now", so a period still
     * in progress (the current month) never receives plays dated in its own future.
     */
    fun spread(
        bucket: Bucket,
        requested: Int,
        notAfterMs: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Placement {
        val windowEnd = minOf(bucket.endMs, notAfterMs)
        val windowStart = bucket.startMs
        val windowMillis = windowEnd - windowStart
        if (requested <= 0 || windowMillis < MIN_SPACING_MS) {
            return Placement(emptyList(), requested.coerceAtLeast(0).toLong())
        }

        // Never mint more plays than the window can hold distinctly.
        val capacity = (windowMillis / MIN_SPACING_MS).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val count = minOf(requested, capacity, MAX_PLAYS_PER_BUCKET)
        if (count <= 0) return Placement(emptyList(), requested.toLong())

        val placed = ArrayList<Long>(count)
        var previous = Long.MIN_VALUE
        val step = windowMillis.toDouble() / count.toDouble()
        for (index in 0 until count) {
            // Centre of this play's slot across the window: even, ordered, overflow-safe,
            // and free of randomness that would make the result differ between imports.
            val slotCentre =
                (windowStart + ((index + 0.5) * step).toLong()).coerceIn(windowStart, windowEnd - 1L)
            val snapped = snapIntoWakingHours(slotCentre, windowStart, windowEnd, zone)
            val timestamp =
                if (previous == Long.MIN_VALUE) snapped else maxOf(snapped, previous + MIN_SPACING_MS)
            if (timestamp > windowEnd - 1L) break
            placed.add(timestamp)
            previous = timestamp
        }

        return Placement(placed, (requested - placed.size).toLong())
    }

    /**
     * Moves an instant to the same fraction of its own local day, but inside the
     * waking window (07:00–23:59) intersected with `[windowStart, windowEnd)`.
     *
     * Using the actual day boundaries keeps 23-hour DST spring-forward days from
     * spilling past midnight, and falling back to the un-snapped instant when a
     * partial day ends before 07:00 prevents plays from piling up at `windowEnd - 1`.
     */
    private fun snapIntoWakingHours(
        epochMillis: Long,
        windowStart: Long,
        windowEnd: Long,
        zone: ZoneId,
    ): Long {
        val local = Instant.ofEpochMilli(epochMillis).atZone(zone)
        val dayStart = local.toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
        val dayEnd = local.toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val dayLength = (dayEnd - dayStart).coerceAtLeast(1L)

        val dayClippedStart = maxOf(dayStart, windowStart)
        val dayClippedEnd = minOf(dayEnd, windowEnd)
        if (dayClippedEnd <= dayClippedStart) {
            return epochMillis.coerceIn(windowStart, windowEnd - 1L)
        }

        val wakingStart = maxOf(minOf(dayStart + WAKING_START_MS, dayEnd), dayClippedStart)
        val wakingEnd = dayClippedEnd
        if (wakingEnd - wakingStart < MIN_WAKING_WINDOW_MS) {
            // Partial day ending before ~08:00 local time: keep the ordered slot within the
            // available morning window instead of cramming plays into a sliver past 07:00.
            return epochMillis.coerceIn(dayClippedStart, dayClippedEnd - 1L)
        }

        val fraction = ((epochMillis - dayStart).toDouble() / dayLength).coerceIn(0.0, 1.0)
        val wakingSpan = (wakingEnd - wakingStart - 1L).coerceAtLeast(0L)
        return (wakingStart + (fraction * wakingSpan).toLong()).coerceIn(wakingStart, wakingEnd - 1L)
    }
}
