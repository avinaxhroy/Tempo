package me.avinas.tempo.service

import kotlin.math.max
import kotlin.math.min

/**
 * Represents a dynamically detected playback interval `[startMs, endMs]` within a track that the
 * user rewound and replayed, without rounding into fixed-size buckets.
 */
data class ReplayedSegment(
    val startMs: Long,
    val endMs: Long,
    val replayCount: Int = 1,
) {
    init {
        require(startMs >= 0L) { "startMs must be non-negative: $startMs" }
        require(endMs >= startMs) { "endMs ($endMs) must be >= startMs ($startMs)" }
        require(replayCount >= 1) { "replayCount must be >= 1: $replayCount" }
    }

    val durationMs: Long
        get() = endMs - startMs
}

/**
 * Pure clustering utilities for matching and merging dynamic `[startMs, endMs]` segments whose
 * boundaries jitter slightly across passes or sessions (e.g., `[42s, 71s]` vs `[44s, 69s]`).
 */
object SegmentReplayClusterer {
    const val MIN_IOU_TO_MERGE = 0.45f
    const val MIN_CONTAINMENT_OVERLAP_RATIO = 0.60f
    const val MAX_LENGTH_RATIO_FOR_CONTAINMENT = 2.0f
    const val MAX_SEGMENTS_PER_TRACK = 25

    /**
     * Returns true when two intervals likely refer to the same favorite part of a track:
     * - Their Intersection-over-Union (IoU) is at least [MIN_IOU_TO_MERGE] (0.45), OR
     * - At least [MIN_CONTAINMENT_OVERLAP_RATIO] (0.60) of the shorter interval overlaps the
     *   longer interval AND the longer interval is at most [MAX_LENGTH_RATIO_FOR_CONTAINMENT] (2x)
     *   the length of the shorter one (preventing a tiny 5s snippet from swallowing a 90s section).
     */
    fun shouldMerge(
        aStartMs: Long,
        aEndMs: Long,
        bStartMs: Long,
        bEndMs: Long,
    ): Boolean {
        val lenA = (aEndMs - aStartMs).coerceAtLeast(0L)
        val lenB = (bEndMs - bStartMs).coerceAtLeast(0L)
        if (lenA == 0L || lenB == 0L) return false

        val intersection = (min(aEndMs, bEndMs) - max(aStartMs, bStartMs)).coerceAtLeast(0L)
        if (intersection == 0L) return false

        val union = max(aEndMs, bEndMs) - min(aStartMs, bStartMs)
        val iou = intersection.toFloat() / union.toFloat()
        if (iou >= MIN_IOU_TO_MERGE) return true

        val minLen = min(lenA, lenB)
        val maxLen = max(lenA, lenB)
        val containment = intersection.toFloat() / minLen.toFloat()
        val lengthRatio = maxLen.toFloat() / minLen.toFloat()
        return containment >= MIN_CONTAINMENT_OVERLAP_RATIO &&
            lengthRatio <= MAX_LENGTH_RATIO_FOR_CONTAINMENT
    }

    /**
     * Computes a similarity score in `[0f, 1f]` for ranking candidate cluster matches.
     * Higher scores indicate closer boundary alignment.
     */
    fun mergeScore(
        aStartMs: Long,
        aEndMs: Long,
        bStartMs: Long,
        bEndMs: Long,
    ): Float {
        if (!shouldMerge(aStartMs, aEndMs, bStartMs, bEndMs)) return 0f
        val intersection = (min(aEndMs, bEndMs) - max(aStartMs, bStartMs)).coerceAtLeast(0L)
        val union = (max(aEndMs, bEndMs) - min(aStartMs, bStartMs)).coerceAtLeast(1L)
        return intersection.toFloat() / union.toFloat()
    }

    /**
     * Weighted average of two intervals so stabilized replay boundaries drift less from outliers.
     */
    fun weightedMerge(
        existingStartMs: Long,
        existingEndMs: Long,
        existingWeight: Int,
        incomingStartMs: Long,
        incomingEndMs: Long,
        incomingWeight: Int,
    ): Pair<Long, Long> {
        val w1 = existingWeight.coerceAtLeast(1).toLong()
        val w2 = incomingWeight.coerceAtLeast(1).toLong()
        val total = w1 + w2

        val mergedStart = ((existingStartMs * w1) + (incomingStartMs * w2)) / total
        val mergedEnd = ((existingEndMs * w1) + (incomingEndMs * w2)) / total
        return mergedStart.coerceAtLeast(0L) to max(mergedEnd, mergedStart + 1L)
    }

    /**
     * Clusters compatible [ReplayedSegment] entries within a single session using greedy best-IoU
     * matching and trims any tail beyond [MAX_SEGMENTS_PER_TRACK].
     */
    fun clusterSegments(segments: List<ReplayedSegment>): List<ReplayedSegment> {
        if (segments.isEmpty()) return emptyList()

        val sorted = segments.sortedByDescending { it.replayCount }
        val clusters = mutableListOf<ReplayedSegment>()

        for (segment in sorted) {
            var bestIndex = -1
            var bestScore = 0f

            for (i in clusters.indices) {
                val candidate = clusters[i]
                val score =
                    mergeScore(
                        candidate.startMs,
                        candidate.endMs,
                        segment.startMs,
                        segment.endMs,
                    )
                if (score > bestScore) {
                    bestScore = score
                    bestIndex = i
                }
            }

            if (bestIndex >= 0) {
                val existing = clusters[bestIndex]
                val (mergedStart, mergedEnd) =
                    weightedMerge(
                        existingStartMs = existing.startMs,
                        existingEndMs = existing.endMs,
                        existingWeight = existing.replayCount,
                        incomingStartMs = segment.startMs,
                        incomingEndMs = segment.endMs,
                        incomingWeight = segment.replayCount,
                    )
                clusters[bestIndex] =
                    ReplayedSegment(
                        startMs = mergedStart,
                        endMs = mergedEnd,
                        replayCount = existing.replayCount + segment.replayCount,
                    )
            } else {
                clusters.add(segment)
            }
        }

        return clusters
            .sortedWith(
                compareByDescending<ReplayedSegment> { it.replayCount }
                    .thenBy { it.startMs },
            )
            .take(MAX_SEGMENTS_PER_TRACK)
    }
}

/**
 * Tracks exact playback progress intervals and dynamically inferred favorite segments within a
 * single playback session.
 *
 * Unlike fixed-size time buckets, segments are learned directly from the user's rewind/replay
 * behavior (`[rewindLandingMs, pointUserStopsOrMovesOnMs]`) and fuzzy-clustered across passes.
 *
 * Also tracks unique timeline coverage so [isFullSongReplay] can distinguish looping an intro/chorus
 * from a genuine full-song replay (even when the user taps Replay at 80–95%).
 */
class SegmentReplayTracker {
    companion object {
        const val MIN_REWIND_MS = 3_000L
        const val MIN_SEGMENT_DURATION_MS = 4_000L
        const val CONTIGUOUS_EXTENSION_GAP_MS = 2_000L
        const val MAX_PLAYED_INTERVALS = 64
        const val UNKNOWN_DURATION_MIN_UNIQUE_PLAYED_MS = 45_000L
        const val KNOWN_DURATION_MIN_REPLAY_RATIO = 0.80f
        const val KNOWN_DURATION_MIN_UNIQUE_COVERAGE_RATIO = 0.75f
        const val REPLAY_LANDING_MAX_RATIO = 0.15f
        const val REPLAY_LANDING_MIN_CAP_MS = 5_000L
        const val REPLAY_LANDING_MAX_CAP_MS = 15_000L
        const val UNKNOWN_DURATION_REPLAY_LANDING_MS = 10_000L
    }

    private data class Interval(val startMs: Long, val endMs: Long) {
        val lengthMs: Long get() = (endMs - startMs).coerceAtLeast(0L)
    }

    private val playedIntervals = mutableListOf<Interval>()
    private val completedReplays = mutableListOf<ReplayedSegment>()

    private var isReplayArmed = false
    private var hasActiveProgress = false
    private var activeReplayStartMs = 0L
    private var activeReplayEndMs = 0L

    /**
     * Records initial baseline position when starting mid-track without counting prior timeline
     * before [positionMs] as played.
     */
    fun initializeBaseline(positionMs: Long) {
        if (positionMs < 0L) return
        if (playedIntervals.isEmpty()) {
            addPlayedInterval(positionMs, positionMs)
        }
    }

    /**
     * Restores previously heard timeline coverage `[startMs, endMs]` when continuing an
     * interrupted mid-song session so looping to 0:00 after finishing still triggers full replay.
     */
    fun restorePlayedRange(startMs: Long, endMs: Long) {
        if (startMs >= 0L && endMs > startMs) {
            addPlayedInterval(startMs, endMs)
        }
    }

    /**
     * Records normal forward playback `[fromMs, toMs]`. Extends the active replay segment if the
     * user previously rewound into already-played territory.
     */
    fun recordForwardPlayback(fromMs: Long, toMs: Long) {
        if (toMs <= fromMs || toMs < 0L) return
        val clampedFrom = fromMs.coerceAtLeast(0L)

        if (isReplayArmed) {
            if (!hasActiveProgress) {
                activeReplayStartMs = min(activeReplayStartMs, clampedFrom)
                activeReplayEndMs = toMs
                hasActiveProgress = true
            } else if (
                clampedFrom <= activeReplayEndMs + CONTIGUOUS_EXTENSION_GAP_MS &&
                clampedFrom >= activeReplayStartMs - CONTIGUOUS_EXTENSION_GAP_MS
            ) {
                activeReplayStartMs = min(activeReplayStartMs, clampedFrom)
                activeReplayEndMs = max(activeReplayEndMs, toMs)
            } else {
                finalizeCurrentSegment()
            }
        }

        addPlayedInterval(clampedFrom, toMs)
    }

    /**
     * Records a deliberate forward seek; closes any currently active replay segment without
     * merging across the skipped region.
     */
    fun recordForwardSeek(newPositionMs: Long) {
        if (newPositionMs < 0L) return
        finalizeCurrentSegment()
    }

    /**
     * Records a backward position jump `[fromMs -> toMs]` that is not a full-song replay.
     * If the rewind is at least [MIN_REWIND_MS] and lands within previously heard playback, any
     * prior active replay segment is finalized and a new segment replay pass is armed at [toMs].
     */
    fun recordBackwardMove(fromMs: Long, toMs: Long) {
        val clampedTo = toMs.coerceAtLeast(0L)
        val delta = fromMs - clampedTo
        if (delta < MIN_REWIND_MS) return

        finalizeCurrentSegment()

        if (hasOverlapOrNearbyPlayed(clampedTo)) {
            isReplayArmed = true
            hasActiveProgress = false
            activeReplayStartMs = clampedTo
            activeReplayEndMs = clampedTo
        }
    }

    /**
     * Determines whether a backward jump from [previousPosMs] to [newPosMs] represents a genuine
     * full-song replay rather than looping a favorite segment or scrubbing back early in the track.
     */
    fun isFullSongReplay(
        previousPosMs: Long,
        newPosMs: Long,
        accumulatedPlayMs: Long,
        estimatedDurationMs: Long?,
    ): Boolean {
        if (newPosMs < 0L || previousPosMs <= newPosMs) return false

        val minPlayed = PlaybackStateClassifier.minPlayedForReplayMs(estimatedDurationMs)
        if (accumulatedPlayMs < minPlayed) return false

        val uniquePlayed = uniquePlayedMs()
        if (estimatedDurationMs != null && estimatedDurationMs > 0L) {
            val landingThreshold =
                (estimatedDurationMs * REPLAY_LANDING_MAX_RATIO)
                    .toLong()
                    .coerceIn(REPLAY_LANDING_MIN_CAP_MS, REPLAY_LANDING_MAX_CAP_MS)
            if (newPosMs > landingThreshold) return false

            val reachedNearEnd =
                previousPosMs >= (estimatedDurationMs * KNOWN_DURATION_MIN_REPLAY_RATIO).toLong()
            val coveredMostOfSong =
                uniquePlayed >= (estimatedDurationMs * KNOWN_DURATION_MIN_UNIQUE_COVERAGE_RATIO).toLong()
            return reachedNearEnd || coveredMostOfSong
        }

        return newPosMs <= UNKNOWN_DURATION_REPLAY_LANDING_MS &&
            previousPosMs >= UNKNOWN_DURATION_MIN_UNIQUE_PLAYED_MS &&
            uniquePlayed >= UNKNOWN_DURATION_MIN_UNIQUE_PLAYED_MS
    }

    /**
     * Total deduplicated milliseconds of unique timeline covered during this session.
     */
    fun uniquePlayedMs(): Long = playedIntervals.sumOf { it.lengthMs }

    /**
     * Returns true if at least one dynamic segment replay >= [MIN_SEGMENT_DURATION_MS] was
     * observed in this session (either completed or currently in progress).
     */
    fun hasSegmentReplays(): Boolean {
        if (completedReplays.isNotEmpty()) return true
        return isReplayArmed &&
            hasActiveProgress &&
            (activeReplayEndMs - activeReplayStartMs) >= MIN_SEGMENT_DURATION_MS
    }

    /**
     * Returns the clustered list of dynamic segments replayed in this session, including any
     * valid in-progress segment, without mutating internal tracking state.
     */
    fun getReplayedSegments(): List<ReplayedSegment> {
        val allSegments =
            if (isReplayArmed && hasActiveProgress) {
                val duration = activeReplayEndMs - activeReplayStartMs
                if (duration >= MIN_SEGMENT_DURATION_MS) {
                    completedReplays +
                        ReplayedSegment(
                            startMs = activeReplayStartMs,
                            endMs = activeReplayEndMs,
                            replayCount = 1,
                        )
                } else {
                    completedReplays.toList()
                }
            } else {
                completedReplays.toList()
            }

        return SegmentReplayClusterer.clusterSegments(allSegments)
    }

    private fun finalizeCurrentSegment() {
        if (isReplayArmed && hasActiveProgress) {
            val duration = activeReplayEndMs - activeReplayStartMs
            if (duration >= MIN_SEGMENT_DURATION_MS) {
                completedReplays.add(
                    ReplayedSegment(
                        startMs = activeReplayStartMs,
                        endMs = activeReplayEndMs,
                        replayCount = 1,
                    ),
                )
            }
        }
        isReplayArmed = false
        hasActiveProgress = false
        activeReplayStartMs = 0L
        activeReplayEndMs = 0L
    }

    private fun hasOverlapOrNearbyPlayed(positionMs: Long): Boolean {
        return playedIntervals.any { interval ->
            positionMs <= interval.endMs + CONTIGUOUS_EXTENSION_GAP_MS &&
                interval.endMs - interval.startMs >= 0L &&
                positionMs >= interval.startMs - CONTIGUOUS_EXTENSION_GAP_MS
        } || playedIntervals.any { it.endMs > positionMs }
    }

    private fun addPlayedInterval(startMs: Long, endMs: Long) {
        if (endMs < startMs) return
        val newInterval = Interval(startMs, endMs)
        playedIntervals.add(newInterval)
        playedIntervals.sortBy { it.startMs }

        val merged = mutableListOf<Interval>()
        for (current in playedIntervals) {
            if (merged.isEmpty()) {
                merged.add(current)
            } else {
                val last = merged.last()
                if (current.startMs <= last.endMs + CONTIGUOUS_EXTENSION_GAP_MS) {
                    merged[merged.lastIndex] = Interval(last.startMs, max(last.endMs, current.endMs))
                } else {
                    merged.add(current)
                }
            }
        }

        while (merged.size > MAX_PLAYED_INTERVALS) {
            // Merge the two closest adjacent intervals to stay bounded
            var bestIdx = 0
            var minGap = Long.MAX_VALUE
            for (i in 0 until merged.size - 1) {
                val gap = merged[i + 1].startMs - merged[i].endMs
                if (gap < minGap) {
                    minGap = gap
                    bestIdx = i
                }
            }
            val combined = Interval(merged[bestIdx].startMs, max(merged[bestIdx].endMs, merged[bestIdx + 1].endMs))
            merged[bestIdx] = combined
            merged.removeAt(bestIdx + 1)
        }

        playedIntervals.clear()
        playedIntervals.addAll(merged)
    }
}
