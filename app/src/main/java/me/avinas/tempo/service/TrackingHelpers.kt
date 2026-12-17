package me.avinas.tempo.service

import android.app.Notification
import android.media.session.PlaybackState
import android.os.SystemClock
import me.avinas.tempo.utils.ArtistParser

/**
 * Classifies posted/removed notifications so non-playback notifications from allowed apps
 * (promos, downloads, recommendations, group summaries) neither start bogus sessions nor kill
 * real playing sessions.
 */
internal object NotificationMediaClassifier {

    private val NON_PLAYBACK_CATEGORIES = setOf(
        Notification.CATEGORY_PROMO,
        Notification.CATEGORY_RECOMMENDATION,
        Notification.CATEGORY_SOCIAL,
        Notification.CATEGORY_MESSAGE,
        Notification.CATEGORY_EMAIL,
        Notification.CATEGORY_EVENT,
        Notification.CATEGORY_REMINDER,
        Notification.CATEGORY_ALARM,
        Notification.CATEGORY_CALL,
        Notification.CATEGORY_PROGRESS,
        Notification.CATEGORY_ERROR,
        Notification.CATEGORY_SYSTEM,
        Notification.CATEGORY_STATUS,
        Notification.CATEGORY_NAVIGATION,
    )

    fun isDefinitelyNonPlayback(
        category: String?,
        flags: Int,
    ): Boolean {
        if ((flags and Notification.FLAG_GROUP_SUMMARY) != 0) return true
        return category != null && category in NON_PLAYBACK_CATEGORIES
    }

    fun isPlaybackNotification(
        category: String?,
        flags: Int,
        hasMediaSessionExtra: Boolean,
        template: String?,
        hasProgressBar: Boolean,
    ): Boolean {
        if (isDefinitelyNonPlayback(category, flags)) return false
        if (hasProgressBar && !hasMediaSessionExtra) return false

        val isMediaTemplate =
            template?.let {
                it.endsWith("MediaStyle") || it.endsWith("DecoratedMediaCustomViewStyle")
            } == true
        val isTransport = category == Notification.CATEGORY_TRANSPORT

        return hasMediaSessionExtra || isMediaTemplate || isTransport
    }

    fun looksLikeUnrecognizedMedia(
        category: String?,
        flags: Int,
        hasMediaSessionExtra: Boolean,
        template: String?,
    ): Boolean {
        if ((flags and Notification.FLAG_GROUP_SUMMARY) != 0) return false
        if (category != null && category in NON_PLAYBACK_CATEGORIES) return false

        val isMediaTemplate =
            template?.let {
                it.endsWith("MediaStyle") || it.endsWith("DecoratedMediaCustomViewStyle")
            } == true

        return hasMediaSessionExtra &&
            (
                category == Notification.CATEGORY_TRANSPORT ||
                    category == Notification.CATEGORY_SERVICE ||
                    isMediaTemplate
            )
    }

    private val PAUSE_ACTION_TOKENS = setOf(
        "pause",
        "pausar",
        "pausieren",
        "pausa",
        "пауза",
        "一時停止",
        "暂停",
        "暫停",
        "일시중지",
        "duraklat",
        "रोकें",
    )

    private val PLAY_ACTION_TOKENS = setOf(
        "play",
        "resume",
        "reproducir",
        "lecture",
        "wiedergabe",
        "riproduci",
        "reproduzir",
        "воспроизвести",
        "再生",
        "播放",
        "재생",
        "oynat",
        "चलाएं",
    )

    fun inferPlayingStateFromActions(actionTitles: Collection<CharSequence?>): Boolean? {
        val titles = actionTitles
            .mapNotNull { it?.toString()?.trim()?.lowercase() }
            .filter { it.isNotEmpty() }
        if (titles.isEmpty()) return null

        val hasPause = titles.any { title ->
            PAUSE_ACTION_TOKENS.any { token ->
                title == token || title.startsWith("$token ") || title.endsWith(" $token")
            }
        }
        val hasPlay = titles.any { title ->
            PLAY_ACTION_TOKENS.any { token ->
                title == token || title.startsWith("$token ") || title.endsWith(" $token")
            }
        }

        return when {
            hasPause && !hasPlay -> true
            hasPlay && !hasPause -> false
            else -> null
        }
    }

    fun shouldIgnoreNotificationRemoval(
        sessionNotificationKey: String?,
        removedNotificationKey: String?,
        hasLivePlayingController: Boolean,
    ): Boolean {
        if (sessionNotificationKey != null &&
            removedNotificationKey != null &&
            sessionNotificationKey != removedNotificationKey
        ) {
            return true
        }
        return hasLivePlayingController
    }
}

/**
 * Resolves live playback position from [PlaybackState] by extrapolating from
 * [PlaybackState.getLastPositionUpdateTime] while playing.
 */
internal object PlaybackPositionResolver {

    private const val MAX_EXTRAPOLATION_WITHOUT_DURATION_MS = 30 * 60 * 1000L
    private const val MAX_TRUSTED_UPDATE_AGE_MS = 12 * 60 * 60 * 1000L

    fun resolveCurrentPositionMs(
        rawPositionMs: Long,
        playbackState: Int,
        playbackSpeed: Float,
        lastPositionUpdateElapsedMs: Long,
        nowElapsedRealtimeMs: Long,
        estimatedDurationMs: Long? = null,
    ): Long {
        if (rawPositionMs < 0L) return -1L
        if (playbackState == PlaybackState.STATE_PLAYING &&
            rawPositionMs == 0L &&
            lastPositionUpdateElapsedMs <= 0L
        ) {
            return -1L
        }
        if (playbackState != PlaybackState.STATE_PLAYING || lastPositionUpdateElapsedMs <= 0L) {
            return rawPositionMs
        }
        if (lastPositionUpdateElapsedMs > nowElapsedRealtimeMs) {
            return rawPositionMs
        }

        val rawElapsed = nowElapsedRealtimeMs - lastPositionUpdateElapsedMs
        if (rawElapsed > MAX_TRUSTED_UPDATE_AGE_MS) {
            return rawPositionMs
        }

        val speed =
            if (playbackSpeed.isFinite() && playbackSpeed > 0f) {
                playbackSpeed.coerceIn(0.25f, 4.0f)
            } else {
                1.0f
            }
        val effectiveElapsed =
            if (estimatedDurationMs == null || estimatedDurationMs <= 0L) {
                rawElapsed.coerceAtMost(MAX_EXTRAPOLATION_WITHOUT_DURATION_MS)
            } else {
                rawElapsed
            }
        val interpolated = rawPositionMs + (effectiveElapsed * speed).toLong()

        if (estimatedDurationMs != null && estimatedDurationMs > 0L && rawPositionMs <= estimatedDurationMs) {
            return interpolated.coerceAtMost(estimatedDurationMs)
        }
        return interpolated
    }

    fun resolveCurrentPositionMs(
        state: PlaybackState,
        estimatedDurationMs: Long? = null,
        nowElapsedRealtimeMs: Long = SystemClock.elapsedRealtime(),
    ): Long =
        resolveCurrentPositionMs(
            rawPositionMs = state.position,
            playbackState = state.state,
            playbackSpeed = state.playbackSpeed,
            lastPositionUpdateElapsedMs = state.lastPositionUpdateTime,
            nowElapsedRealtimeMs = nowElapsedRealtimeMs,
            estimatedDurationMs = estimatedDurationMs,
        )
}

/**
 * Single source of truth for advertisement detection across MediaSession metadata and
 * notification metadata.
 */
internal object MediaAdDetector {

    private val EXACT_AD_TITLES = setOf(
        "advertisement",
        "ad",
        "ad break",
        "sponsored message",
        "sponsored content",
        "commercial break",
        "audio ad",
    )

    private val AMBIGUOUS_AD_TITLES = setOf(
        "sponsored",
        "commercial",
    )

    private val PHRASE_AD_TITLES = listOf(
        "advertisement",
        "ad break",
        "sponsored by",
        "sponsored message",
        "sponsored content",
        "spotify premium",
        "upgrade to premium",
        "subscribe to",
        "try premium",
    )

    fun isLikelyAdvertisement(
        title: String,
        artist: String,
        album: String?,
        packageName: String?,
        durationMs: Long? = null,
        hasAlbumArt: Boolean = true,
    ): Boolean {
        val lowerTitle = title.trim().lowercase()
        val lowerArtist = artist.trim().lowercase()
        val lowerAlbum = album?.trim()?.lowercase()

        if (lowerTitle in EXACT_AD_TITLES) return true
        if (lowerTitle in AMBIGUOUS_AD_TITLES &&
            (ArtistParser.isUnknownArtist(artist) ||
                (lowerAlbum.isNullOrBlank() && (durationMs == null || durationMs < 90_000L)))
        ) {
            return true
        }
        if (PHRASE_AD_TITLES.any { lowerTitle.contains(it) }) return true

        if (packageName == "com.spotify.music") {
            if (lowerTitle == "spotify") return true
            if (lowerArtist == "spotify" &&
                (lowerAlbum.isNullOrBlank() || lowerAlbum == "spotify" || lowerTitle.contains("spotify"))
            ) {
                return true
            }
            if (lowerAlbum == "spotify" && lowerArtist == "spotify") return true
        }

        if (packageName == "com.google.android.apps.youtube.music") {
            if ((lowerArtist == "youtube" || lowerArtist == "youtube music") && lowerAlbum.isNullOrBlank()) {
                return true
            }
            if (!hasAlbumArt && durationMs != null && durationMs in 1..29_999L && lowerAlbum.isNullOrBlank()) {
                return true
            }
        }

        if (durationMs != null && durationMs in 1..9_999L && lowerAlbum.isNullOrBlank()) {
            return true
        }

        if (lowerArtist == "advertisement" ||
            lowerArtist == "commercial" ||
            lowerArtist.startsWith("advertisement ") ||
            lowerArtist.startsWith("sponsored ")
        ) {
            return true
        }

        if (lowerArtist == "ad" &&
            lowerAlbum.isNullOrBlank() &&
            (durationMs == null || durationMs < 60_000L)
        ) {
            return true
        }

        return false
    }
}

/**
 * Splits combined `"Title - Artist"` strings consistently and compares track identities across
 * notification and MediaSession updates.
 */
internal object TrackTitleArtistMatcher {

    val TITLE_ARTIST_PATTERNS = listOf(
        Regex("""^(.+?)\s*[-–—]\s*(.+)$"""),
        Regex("""^(.+?)\s*\|\s*(.+)$"""),
        Regex("""^(.+?)\s+by\s+(.+)$""", RegexOption.IGNORE_CASE),
    )

    fun splitTitleAndArtist(
        rawTitle: String,
        isPlaceholder: (String) -> Boolean,
    ): Pair<String, String>? {
        val trimmed = rawTitle.trim()
        if (trimmed.isEmpty()) return null
        for (pattern in TITLE_ARTIST_PATTERNS) {
            val match = pattern.find(trimmed) ?: continue
            val cleanTitle = match.groupValues[1].trim()
            val potentialArtist = match.groupValues[2].trim()
            if (cleanTitle.isNotEmpty() &&
                potentialArtist.length in 1..50 &&
                !potentialArtist.all { it.isDigit() } &&
                !isPlaceholder(potentialArtist)
            ) {
                return cleanTitle to potentialArtist
            }
        }
        return null
    }

    private val NOTIFICATION_ARTIST_ALBUM_SEPARATORS = listOf(" • ", " · ", " — ", " – ")

    fun splitArtistAndAlbumFromNotificationText(rawText: String): Pair<String, String?> {
        val trimmed = rawText.trim()
        for (sep in NOTIFICATION_ARTIST_ALBUM_SEPARATORS) {
            if (trimmed.contains(sep)) {
                val left = trimmed.substringBefore(sep).trim()
                val right = trimmed.substringAfter(sep).trim()
                if (left.isNotEmpty() && right.isNotEmpty()) {
                    return left to right
                }
            }
        }
        return trimmed to null
    }

    fun isSameTrack(
        existingTitle: String,
        existingArtist: String,
        newTitle: String,
        newArtist: String,
    ): Boolean {
        if (!existingTitle.trim().equals(newTitle.trim(), ignoreCase = true)) return false

        val a1 = splitArtistAndAlbumFromNotificationText(existingArtist).first
        val a2 = splitArtistAndAlbumFromNotificationText(newArtist).first
        return a1.equals(a2, ignoreCase = true) ||
            ArtistParser.isUnknownArtist(a1) ||
            ArtistParser.isUnknownArtist(a2) ||
            ArtistParser.hasAnyMatchingArtist(a1, a2)
    }
}

/**
 * Classifies [PlaybackState] transitions and replay-split boundaries safely across buffering,
 * extended tracks, and short tracks.
 */
internal object PlaybackStateClassifier {

    fun isTransientState(state: Int?): Boolean =
        state == PlaybackState.STATE_BUFFERING ||
            state == PlaybackState.STATE_CONNECTING ||
            state == PlaybackState.STATE_SKIPPING_TO_NEXT ||
            state == PlaybackState.STATE_SKIPPING_TO_PREVIOUS ||
            state == PlaybackState.STATE_FAST_FORWARDING ||
            state == PlaybackState.STATE_REWINDING

    fun isStoppedState(state: Int?): Boolean =
        state == PlaybackState.STATE_STOPPED ||
            state == PlaybackState.STATE_NONE ||
            state == PlaybackState.STATE_ERROR

    fun shouldSplitOnExceededDuration(
        playedMs: Long,
        estimatedDurationMs: Long?,
        currentPositionMs: Long,
        hasSegmentReplays: Boolean = false,
    ): Boolean {
        if (hasSegmentReplays) return false
        if (estimatedDurationMs == null || estimatedDurationMs <= 0L) return false
        if (currentPositionMs >= 0L && currentPositionMs >= estimatedDurationMs) return false
        return playedMs > estimatedDurationMs + 10_000L
    }

    fun minPlayedForReplayMs(estimatedDurationMs: Long?): Long {
        if (estimatedDurationMs != null && estimatedDurationMs in 1..59_999L) {
            return (estimatedDurationMs * 0.7f).toLong().coerceAtLeast(10_000L)
        }
        return 30_000L
    }
}

/**
 * Adaptive battery-conscious MediaSession polling intervals.
 *
 * State transitions (play, pause, skip, track change) arrive immediately via
 * [android.media.session.MediaController.Callback], and live position is extrapolated via
 * [PlaybackPositionResolver]. Polling is therefore only a backstop for repeat-one loops and
 * periodic progress snapshots, and scales down by 1.5x when the screen is off.
 */
internal object PollingIntervalPolicy {
    const val POLL_INTERVAL_SONG_START_MS = 10_000L
    const val POLL_INTERVAL_SONG_MIDDLE_MS = 20_000L
    const val POLL_INTERVAL_SONG_END_MS = 8_000L
    const val POLL_INTERVAL_SHORT_TRACK_MS = 10_000L
    const val POLL_INTERVAL_UNKNOWN_DURATION_MS = 15_000L

    const val SONG_START_PHASE_MS = 30_000L
    const val SONG_END_PHASE_MS = 30_000L
    const val SHORT_TRACK_THRESHOLD_MS = 90_000L

    fun computeIntervalMs(
        estimatedDurationMs: Long?,
        currentPositionMs: Long,
        isScreenInteractive: Boolean,
    ): Long {
        val baseIntervalMs =
            when {
                estimatedDurationMs == null || estimatedDurationMs <= 0L -> POLL_INTERVAL_UNKNOWN_DURATION_MS
                estimatedDurationMs < SHORT_TRACK_THRESHOLD_MS -> POLL_INTERVAL_SHORT_TRACK_MS
                currentPositionMs < SONG_START_PHASE_MS -> POLL_INTERVAL_SONG_START_MS
                (estimatedDurationMs - currentPositionMs) in 1 until SONG_END_PHASE_MS -> POLL_INTERVAL_SONG_END_MS
                else -> POLL_INTERVAL_SONG_MIDDLE_MS
            }
        return if (isScreenInteractive) baseIntervalMs else (baseIntervalMs * 3L) / 2L
    }
}

/**
 * Bounds for crediting playback missed between samples (poll gaps or OEM background freezes
 * such as Tecno/Infinix HiOS). Never credits past the track's end or the replacing track's start.
 */
internal object UnobservedPlaybackRules {
    /** Longer than the slowest position poll (20 s mid-song, x1.5 with the screen off). */
    const val UNOBSERVED_GAP_MS = 45_000L

    /** With no known duration, credit at most about one poll interval after the last sample. */
    const val UNKNOWN_DURATION_TAIL_CAP_MS = 30_000L

    /** A pause this close before a track change is the player's own transition, not the listener's. */
    const val TRANSITION_PAUSE_GRACE_MS = 3_000L

    /**
     * Position-time a playing session advanced after its last sample.
     *
     * @param elapsedSinceSampleMs wall time from the last sample to the moment the track ended
     * @param lastPositionMs position at the last sample
     * @param durationMs track length, or null when unknown
     */
    fun tailCreditMs(
        elapsedSinceSampleMs: Long,
        lastPositionMs: Long,
        durationMs: Long?,
        playbackSpeed: Float,
    ): Long {
        if (elapsedSinceSampleMs <= 0L) return 0L
        val advanced = (elapsedSinceSampleMs * normalizedSpeed(playbackSpeed)).toLong()
        val bound =
            if (durationMs != null && durationMs > 0L) {
                (durationMs - lastPositionMs.coerceAtLeast(0L)).coerceAtLeast(0L)
            } else {
                UNKNOWN_DURATION_TAIL_CAP_MS
            }
        return advanced.coerceIn(0L, bound)
    }

    /**
     * Head position of a replacing track to credit after a gap >= [UNOBSERVED_GAP_MS],
     * capped to the portion of [gapMs] not already credited to the previous track.
     * Returns 0 outside a dark gap (mid-track starts normally indicate seek/resume).
     */
    fun headCreditMs(
        gapMs: Long,
        previousTailWallMs: Long,
        replacingPositionMs: Long,
        playbackSpeed: Float,
    ): Long {
        if (gapMs < UNOBSERVED_GAP_MS || replacingPositionMs <= 0L) return 0L
        val unattributedWallMs = (gapMs - previousTailWallMs.coerceAtLeast(0L)).coerceAtLeast(0L)
        val unattributedPositionMs = (unattributedWallMs * normalizedSpeed(playbackSpeed)).toLong()
        return minOf(replacingPositionMs, unattributedPositionMs)
    }

    /** Wall time a position delta took at [playbackSpeed]. */
    fun wallMs(
        positionMs: Long,
        playbackSpeed: Float,
    ): Long = (positionMs / normalizedSpeed(playbackSpeed)).toLong()

    fun normalizedSpeed(speed: Float): Float =
        if (speed.isFinite() && speed > 0f) speed.coerceIn(0.25f, 4.0f) else 1.0f
}

/**
 * Decides when a poll should call `MediaController.getMetadata()` to confirm the active track.
 * Metadata copies album art over binder, so check only on state/position anomalies or every
 * [PERIODIC_CHECK_MS].
 */
internal object TrackIdentityCheckPolicy {
    const val PERIODIC_CHECK_MS = 60_000L
    private const val BACKWARD_TOLERANCE_MS = 1_000L
    private const val PAST_END_TOLERANCE_MS = 5_000L
    private const val FORWARD_SLACK_MS = 2_000L

    /** `MediaSession.QueueItem.UNKNOWN_ID`, what players without a queue report. */
    private const val UNKNOWN_QUEUE_ID = -1L

    fun shouldCheck(
        positionMs: Long,
        lastRecordedPositionMs: Long,
        hasReceivedInitialPosition: Boolean,
        durationMs: Long?,
        elapsedSinceSampleMs: Long,
        playbackSpeed: Float,
        queueItemId: Long,
        lastQueueItemId: Long?,
        sinceLastCheckMs: Long,
    ): Boolean {
        if (sinceLastCheckMs >= PERIODIC_CHECK_MS) return true
        if (lastQueueItemId != null &&
            queueItemId != UNKNOWN_QUEUE_ID &&
            lastQueueItemId != UNKNOWN_QUEUE_ID &&
            queueItemId != lastQueueItemId
        ) {
            return true
        }
        if (positionMs < 0L || !hasReceivedInitialPosition) return false
        if (positionMs + BACKWARD_TOLERANCE_MS < lastRecordedPositionMs) return true
        if (durationMs != null && durationMs > 0L && positionMs > durationMs + PAST_END_TOLERANCE_MS) return true
        val plausibleAdvance =
            (elapsedSinceSampleMs.coerceAtLeast(0L) * UnobservedPlaybackRules.normalizedSpeed(playbackSpeed)).toLong() +
                FORWARD_SLACK_MS
        return positionMs - lastRecordedPositionMs > plausibleAdvance
    }
}

/**
 * Snapshot of tracking-relevant [PlaybackState] fields, used to drop progress-only
 * state republishes (some players emit every second) at the callback.
 */
internal data class PlaybackStateSnapshot(
    val state: Int,
    val positionMs: Long,
    val updateTimeElapsedMs: Long,
    val speed: Float,
    val queueItemId: Long,
) {
    /**
     * True when this state says nothing new compared with [previous]: same state, speed and queue
     * item, and a position consistent with where [previous] would have extrapolated to.
     */
    fun isRepublishOf(previous: PlaybackStateSnapshot): Boolean {
        if (state != previous.state || speed != previous.speed || queueItemId != previous.queueItemId) return false
        if (state != PlaybackState.STATE_PLAYING) return positionMs == previous.positionMs
        if (previous.updateTimeElapsedMs <= 0L || updateTimeElapsedMs < previous.updateTimeElapsedMs) return false
        val expected =
            previous.positionMs +
                ((updateTimeElapsedMs - previous.updateTimeElapsedMs) * UnobservedPlaybackRules.normalizedSpeed(speed)).toLong()
        return kotlin.math.abs(positionMs - expected) <= POSITION_TOLERANCE_MS
    }

    companion object {
        private const val POSITION_TOLERANCE_MS = 2_000L

        fun of(state: PlaybackState) =
            PlaybackStateSnapshot(
                state = state.state,
                positionMs = state.position,
                updateTimeElapsedMs = state.lastPositionUpdateTime,
                speed = state.playbackSpeed,
                queueItemId = state.activeQueueItemId,
            )
    }
}
