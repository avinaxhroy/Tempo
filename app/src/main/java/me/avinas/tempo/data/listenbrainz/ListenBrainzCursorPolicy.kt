package me.avinas.tempo.data.listenbrainz

/**
 * Pure pagination, sync-cursor, and adaptive rate-limit policies for the ListenBrainz API.
 *
 * ListenBrainz returns listens in strictly descending `listened_at` order and treats `max_ts` as
 * exclusive (`listened_at < max_ts`).
 */
object ListenBrainzCursorPolicy {
    private const val MIN_DELAY_MS = 1_000L
    private const val MAX_DELAY_MS = 60_000L
    private const val COURTESY_DELAY_MS = 250L
    private const val LOW_REMAINING_DELAY_MS = 750L
    private const val BASE_BACKOFF_MS = 2_000L

    /**
     * Computes the next `max_ts` value for backwards pagination.
     *
     * Enforces strict monotonic decrease: if an entire page shares [currentMaxTs] or a later
     * timestamp, forces `currentMaxTs - 1` so pagination can never stall in an infinite loop.
     */
    fun nextBackwardMaxTs(
        currentMaxTs: Long?,
        pageTimestampsSec: List<Long>,
    ): Long? {
        if (pageTimestampsSec.isEmpty()) return null
        val minTs = pageTimestampsSec.min()
        val next =
            if (currentMaxTs != null && minTs >= currentMaxTs) {
                currentMaxTs - 1L
            } else {
                minTs
            }
        return next.takeIf { it > 0L }
    }

    /**
     * Resolves the incremental sync cursor after a forward catch-up walk.
     *
     * Only advances to [newestObservedTs] when the walk actually reached [previousCursor]
     * (i.e. [reachedPreviousCursor] == true). If the sync stopped early due to a page ceiling,
     * keeping [previousCursor] prevents permanently skipping an unsynced gap.
     */
    fun resolveNextSyncCursor(
        previousCursor: Long?,
        newestObservedTs: Long?,
        reachedPreviousCursor: Boolean,
    ): Long? {
        if (!reachedPreviousCursor) return previousCursor
        if (newestObservedTs == null) return previousCursor
        return if (previousCursor == null || newestObservedTs > previousCursor) {
            newestObservedTs
        } else {
            previousCursor
        }
    }

    /**
     * Computes adaptive delay in milliseconds from ListenBrainz rate-limit headers.
     */
    fun computeRateLimitDelayMs(
        remainingHeader: String?,
        resetInSecHeader: String?,
        retryAfterSecHeader: String?,
        statusCode: Int,
        attempt: Int = 0,
    ): Long {
        if (statusCode == 429) {
            val headerSec =
                retryAfterSecHeader?.trim()?.toLongOrNull()
                    ?: resetInSecHeader?.trim()?.toLongOrNull()
            if (headerSec != null && headerSec > 0L) {
                return (headerSec * 1_000L + 250L).coerceIn(MIN_DELAY_MS, MAX_DELAY_MS)
            }
            val shift = attempt.coerceIn(0, 5)
            return (BASE_BACKOFF_MS shl shift).coerceIn(MIN_DELAY_MS, MAX_DELAY_MS)
        }

        val remaining = remainingHeader?.trim()?.toIntOrNull()
        val resetInSec = resetInSecHeader?.trim()?.toLongOrNull()
        return when {
            remaining != null && remaining <= 1 -> {
                val waitSec = (resetInSec ?: 1L).coerceAtLeast(1L)
                (waitSec * 1_000L + 250L).coerceIn(MIN_DELAY_MS, MAX_DELAY_MS)
            }
            remaining != null && remaining <= 3 -> LOW_REMAINING_DELAY_MS
            else -> COURTESY_DELAY_MS
        }
    }
}
