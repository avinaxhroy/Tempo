package me.avinas.tempo.service

/**
 * Snapshot of a playback session that stopped/closed mid-song so a subsequent
 * resume from that saved position continues the same listening session instead of
 * counting a second play.
 */
data class InterruptedSessionState(
    val sessionId: String,
    val packageName: String,
    val trackId: Long?,
    val title: String,
    val artist: String,
    val album: String?,
    val startTimestamp: Long,
    val endedAtTimestamp: Long,
    val playbackStartPositionMs: Long,
    val stopPositionMs: Long,
    val accumulatedPlayMs: Long,
    val estimatedDurationMs: Long?,
    val pauseCount: Int,
    val totalPauseDurationMs: Long,
    val seekCount: Int,
    val positionUpdatesCount: Int,
    val wasSaved: Boolean,
    val wasReplay: Boolean = false,
)

/**
 * Pure policy governing when an ended playback session qualifies as a mid-song
 * interruption and when a newly started session is a continuation of it.
 */
internal object InterruptedSessionPolicy {
    const val MIN_MID_SONG_POSITION_MS = 5_000L
    const val END_OF_TRACK_MARGIN_MS = 10_000L
    const val MAX_MID_SONG_RATIO = 0.92
    const val RESUME_BACKWARD_TOLERANCE_MS = 15_000L
    const val RESUME_FORWARD_TOLERANCE_MS = 35_000L
    const val MAX_RESUME_WINDOW_MS = 24 * 60 * 60 * 1000L
    const val EARLY_RESTORE_WINDOW_MS = 3_000L

    fun shouldRecord(
        stopPositionMs: Long,
        accumulatedPlayMs: Long,
        estimatedDurationMs: Long?,
        hasReceivedInitialPosition: Boolean,
    ): Boolean {
        if (!hasReceivedInitialPosition) return false
        if (stopPositionMs < MIN_MID_SONG_POSITION_MS) return false
        if (accumulatedPlayMs <= 0L) return false

        if (estimatedDurationMs != null && estimatedDurationMs > 0L) {
            if (stopPositionMs >= estimatedDurationMs - END_OF_TRACK_MARGIN_MS) return false
            if (stopPositionMs >= (estimatedDurationMs * MAX_MID_SONG_RATIO).toLong()) return false
            if (accumulatedPlayMs >= (estimatedDurationMs * MAX_MID_SONG_RATIO).toLong()) return false
        }

        return true
    }

    fun canResume(
        interrupted: InterruptedSessionState,
        title: String,
        artist: String,
        incomingPositionMs: Long,
        incomingDurationMs: Long?,
        now: Long,
    ): Boolean {
        if (!TrackTitleArtistMatcher.isSameTrack(interrupted.title, interrupted.artist, title, artist)) {
            return false
        }

        val elapsed = now - interrupted.endedAtTimestamp
        if (elapsed !in -60_000L..MAX_RESUME_WINDOW_MS) {
            return false
        }

        if (incomingPositionMs < MIN_MID_SONG_POSITION_MS) {
            return false
        }

        val duration = incomingDurationMs?.takeIf { it > 0L }
            ?: interrupted.estimatedDurationMs?.takeIf { it > 0L }
        if (duration != null) {
            if (interrupted.stopPositionMs >= duration - END_OF_TRACK_MARGIN_MS) return false
            if (interrupted.stopPositionMs >= (duration * MAX_MID_SONG_RATIO).toLong()) return false
            if (interrupted.accumulatedPlayMs >= (duration * MAX_MID_SONG_RATIO).toLong()) return false
            if (incomingPositionMs >= duration - 3_000L) return false
        }

        val lower = (interrupted.stopPositionMs - RESUME_BACKWARD_TOLERANCE_MS)
            .coerceAtLeast(MIN_MID_SONG_POSITION_MS)
        val upper = interrupted.stopPositionMs + RESUME_FORWARD_TOLERANCE_MS
        return incomingPositionMs in lower..upper
    }

    /**
     * Infers the session's effective start/resume position for mid-song continuation matching,
     * distinguishing true mid-song resumes from normal playback progressing past 5s or
     * notification-first restarts where MediaSession attaches several seconds after 0:00.
     */
    fun resolveResumeCandidatePositionMs(
        hasReceivedInitialPosition: Boolean,
        currentPositionMs: Long,
        playbackStartPositionMs: Long,
        lastRecordedPositionMs: Long,
        lastPositionUpdateTimeMs: Long,
        sessionStartTimestampMs: Long,
        currentPlayDurationMs: Long,
        now: Long,
    ): Long? {
        if (currentPositionMs < MIN_MID_SONG_POSITION_MS) return null

        // Case 1: Notification created the session before MediaSession attached.
        // Subtract elapsed wall-clock play time to recover where the track actually started
        // so a genuine 0:00 restart that attaches 10s later yields 0ms (not 10_000ms).
        if (!hasReceivedInitialPosition) {
            return (currentPositionMs - currentPlayDurationMs).coerceAtLeast(0L)
        }

        // Case 2: Session already attached while PAUSED at a mid-song position (e.g. 90s)
        // and only now transitions to PLAYING with < 3s of accumulated play time.
        if (currentPlayDurationMs < EARLY_RESTORE_WINDOW_MS &&
            playbackStartPositionMs >= MIN_MID_SONG_POSITION_MS
        ) {
            return playbackStartPositionMs
        }

        // Case 3: Player briefly emitted pos ~= 0 on startup and jumped to its saved mid-song
        // position within 5s. Require a true position jump (delta > elapsed + 2s) so normal
        // 1x playback reaching 10s on the first 10s poll is never mistaken for a resume jump.
        if (currentPlayDurationMs < EARLY_RESTORE_WINDOW_MS &&
            (now - sessionStartTimestampMs) in 0L..5_000L &&
            lastRecordedPositionMs < MIN_MID_SONG_POSITION_MS
        ) {
            val elapsed = (now - lastPositionUpdateTimeMs).coerceAtLeast(0L)
            val delta = currentPositionMs - lastRecordedPositionMs
            if (delta > elapsed + 2_000L) {
                return currentPositionMs
            }
        }

        return null
    }
}
