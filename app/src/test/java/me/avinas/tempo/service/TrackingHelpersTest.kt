package me.avinas.tempo.service

import android.app.Notification
import android.media.session.PlaybackState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackingHelpersTest {

    // ---- NotificationMediaClassifier ----

    @Test
    fun `rejects promo, recommendation, progress, and group summary notifications even from allowed apps`() {
        assertFalse(
            NotificationMediaClassifier.isPlaybackNotification(
                category = Notification.CATEGORY_PROMO,
                flags = 0,
                hasMediaSessionExtra = false,
                template = null,
                hasProgressBar = false,
            ),
        )
        assertFalse(
            NotificationMediaClassifier.isPlaybackNotification(
                category = Notification.CATEGORY_RECOMMENDATION,
                flags = 0,
                hasMediaSessionExtra = true,
                template = "android.app.Notification\$MediaStyle",
                hasProgressBar = false,
            ),
        )
        assertFalse(
            NotificationMediaClassifier.isPlaybackNotification(
                category = Notification.CATEGORY_PROGRESS,
                flags = 0,
                hasMediaSessionExtra = false,
                template = null,
                hasProgressBar = true,
            ),
        )
        assertFalse(
            NotificationMediaClassifier.isPlaybackNotification(
                category = Notification.CATEGORY_TRANSPORT,
                flags = Notification.FLAG_GROUP_SUMMARY,
                hasMediaSessionExtra = true,
                template = "android.app.Notification\$MediaStyle",
                hasProgressBar = false,
            ),
        )
        assertFalse(
            "Generic non-media alert without MediaSession or MediaStyle must be rejected",
            NotificationMediaClassifier.isPlaybackNotification(
                category = Notification.CATEGORY_SERVICE,
                flags = 0,
                hasMediaSessionExtra = false,
                template = null,
                hasProgressBar = true,
            ),
        )
    }

    @Test
    fun `accepts playback notifications with media session, media template, or transport category`() {
        assertTrue(
            NotificationMediaClassifier.isPlaybackNotification(
                category = Notification.CATEGORY_TRANSPORT,
                flags = 0,
                hasMediaSessionExtra = true,
                template = "android.app.Notification\$MediaStyle",
                hasProgressBar = false,
            ),
        )
        assertTrue(
            NotificationMediaClassifier.isPlaybackNotification(
                category = null,
                flags = 0,
                hasMediaSessionExtra = false,
                template = "androidx.media.app.NotificationCompat\$DecoratedMediaCustomViewStyle",
                hasProgressBar = false,
            ),
        )
        assertTrue(
            NotificationMediaClassifier.isPlaybackNotification(
                category = Notification.CATEGORY_TRANSPORT,
                flags = 0,
                hasMediaSessionExtra = false,
                template = null,
                hasProgressBar = false,
            ),
        )
    }

    @Test
    fun `infers playing state from notification actions including localized strings`() {
        assertEquals(true, NotificationMediaClassifier.inferPlayingStateFromActions(listOf("Previous", "Pause", "Next")))
        assertEquals(false, NotificationMediaClassifier.inferPlayingStateFromActions(listOf("Previous", "Play", "Next")))
        assertEquals(false, NotificationMediaClassifier.inferPlayingStateFromActions(listOf("Resume")))
        assertEquals(true, NotificationMediaClassifier.inferPlayingStateFromActions(listOf("Pausar")))
        assertEquals(false, NotificationMediaClassifier.inferPlayingStateFromActions(listOf("Wiedergabe")))
        assertEquals(true, NotificationMediaClassifier.inferPlayingStateFromActions(listOf("一時停止")))
        assertEquals(false, NotificationMediaClassifier.inferPlayingStateFromActions(listOf("चलाएं")))
        assertNull(NotificationMediaClassifier.inferPlayingStateFromActions(listOf("Like", "Next")))
    }

    @Test
    fun `ignores notification removal for unrelated notification key or live playing controller`() {
        assertTrue(
            "Dismissing a promo notification with a different key must not end the music session",
            NotificationMediaClassifier.shouldIgnoreNotificationRemoval(
                sessionNotificationKey = "0|com.spotify.music|1|null|1001",
                removedNotificationKey = "0|com.spotify.music|99|promo|1001",
                hasLivePlayingController = false,
            ),
        )
        assertTrue(
            "Swiping notification while MediaController is still STATE_PLAYING must not end session",
            NotificationMediaClassifier.shouldIgnoreNotificationRemoval(
                sessionNotificationKey = "0|com.spotify.music|1|null|1001",
                removedNotificationKey = "0|com.spotify.music|1|null|1001",
                hasLivePlayingController = true,
            ),
        )
        assertFalse(
            NotificationMediaClassifier.shouldIgnoreNotificationRemoval(
                sessionNotificationKey = "0|com.spotify.music|1|null|1001",
                removedNotificationKey = "0|com.spotify.music|1|null|1001",
                hasLivePlayingController = false,
            ),
        )
    }

    // ---- PlaybackPositionResolver ----

    @Test
    fun `interpolates playing position using playback speed and caps at duration`() {
        val pos1x = PlaybackPositionResolver.resolveCurrentPositionMs(
            rawPositionMs = 10_000L,
            playbackState = PlaybackState.STATE_PLAYING,
            playbackSpeed = 1.0f,
            lastPositionUpdateElapsedMs = 1_000L,
            nowElapsedRealtimeMs = 6_000L,
            estimatedDurationMs = 180_000L,
        )
        assertEquals(15_000L, pos1x)

        val pos15x = PlaybackPositionResolver.resolveCurrentPositionMs(
            rawPositionMs = 10_000L,
            playbackState = PlaybackState.STATE_PLAYING,
            playbackSpeed = 1.5f,
            lastPositionUpdateElapsedMs = 1_000L,
            nowElapsedRealtimeMs = 11_000L,
            estimatedDurationMs = 180_000L,
        )
        assertEquals(25_000L, pos15x)

        val capped = PlaybackPositionResolver.resolveCurrentPositionMs(
            rawPositionMs = 175_000L,
            playbackState = PlaybackState.STATE_PLAYING,
            playbackSpeed = 1.0f,
            lastPositionUpdateElapsedMs = 1_000L,
            nowElapsedRealtimeMs = 21_000L,
            estimatedDurationMs = 180_000L,
        )
        assertEquals(180_000L, capped)
    }

    @Test
    fun `does not interpolate when paused or position unknown or timestamps invalid`() {
        assertEquals(
            42_000L,
            PlaybackPositionResolver.resolveCurrentPositionMs(
                rawPositionMs = 42_000L,
                playbackState = PlaybackState.STATE_PAUSED,
                playbackSpeed = 1.0f,
                lastPositionUpdateElapsedMs = 1_000L,
                nowElapsedRealtimeMs = 60_000L,
            ),
        )
        assertEquals(
            -1L,
            PlaybackPositionResolver.resolveCurrentPositionMs(
                rawPositionMs = PlaybackState.PLAYBACK_POSITION_UNKNOWN,
                playbackState = PlaybackState.STATE_PLAYING,
                playbackSpeed = 1.0f,
                lastPositionUpdateElapsedMs = 1_000L,
                nowElapsedRealtimeMs = 60_000L,
            ),
        )
        assertEquals(
            "Dummy (0, 0) while STATE_PLAYING should return -1L to enable wall-clock fallback",
            -1L,
            PlaybackPositionResolver.resolveCurrentPositionMs(
                rawPositionMs = 0L,
                playbackState = PlaybackState.STATE_PLAYING,
                playbackSpeed = 1.0f,
                lastPositionUpdateElapsedMs = 0L,
                nowElapsedRealtimeMs = 60_000L,
            ),
        )
        assertEquals(
            "Future/wall-clock lastPositionUpdateElapsedMs must not crash or extrapolate wildly",
            30_000L,
            PlaybackPositionResolver.resolveCurrentPositionMs(
                rawPositionMs = 30_000L,
                playbackState = PlaybackState.STATE_PLAYING,
                playbackSpeed = Float.NaN,
                lastPositionUpdateElapsedMs = 1_700_000_000_000L,
                nowElapsedRealtimeMs = 60_000L,
            ),
        )
        assertEquals(
            "Positive infinity speed must fall back to 1.0x and extrapolation without duration must cap at 30 min",
            10_000L + 30 * 60 * 1000L,
            PlaybackPositionResolver.resolveCurrentPositionMs(
                rawPositionMs = 10_000L,
                playbackState = PlaybackState.STATE_PLAYING,
                playbackSpeed = Float.POSITIVE_INFINITY,
                lastPositionUpdateElapsedMs = 1_000L,
                nowElapsedRealtimeMs = 2 * 60 * 60 * 1000L,
                estimatedDurationMs = null,
            ),
        )
    }

    // ---- MediaAdDetector ----

    @Test
    fun `detects real ads including unknown artist and platform ads`() {
        assertTrue(
            MediaAdDetector.isLikelyAdvertisement(
                title = "Advertisement",
                artist = "Unknown Artist",
                album = null,
                packageName = "com.spotify.music",
            ),
        )
        assertTrue(
            MediaAdDetector.isLikelyAdvertisement(
                title = "Upgrade to Premium",
                artist = "Spotify",
                album = null,
                packageName = "com.spotify.music",
            ),
        )
        assertTrue(
            MediaAdDetector.isLikelyAdvertisement(
                title = "Short Ad",
                artist = "YouTube",
                album = null,
                packageName = "com.google.android.apps.youtube.music",
                durationMs = 15_000L,
                hasAlbumArt = false,
            ),
        )
    }

    @Test
    fun `does not falsely flag legitimate tracks as ads`() {
        assertFalse(
            MediaAdDetector.isLikelyAdvertisement(
                title = "Upgrade U",
                artist = "Beyoncé",
                album = "B'Day",
                packageName = "com.spotify.music",
                durationMs = 272_000L,
            ),
        )
        assertFalse(
            MediaAdDetector.isLikelyAdvertisement(
                title = "Promotion",
                artist = "Lil Yachty",
                album = "Lil Boat 3",
                packageName = "com.spotify.music",
                durationMs = 160_000L,
            ),
        )
        assertFalse(
            MediaAdDetector.isLikelyAdvertisement(
                title = "Commercial",
                artist = "Daft Punk",
                album = "Homework",
                packageName = "com.spotify.music",
                durationMs = 200_000L,
            ),
        )
        assertFalse(
            "Spotify Singles album releases must not be rejected as ads",
            MediaAdDetector.isLikelyAdvertisement(
                title = "Fast Car",
                artist = "Black Pumas",
                album = "Spotify Singles",
                packageName = "com.spotify.music",
                durationMs = 240_000L,
            ),
        )
        assertFalse(
            "Artist named AD with a real album and normal duration must not be rejected",
            MediaAdDetector.isLikelyAdvertisement(
                title = "Way Up",
                artist = "AD",
                album = "By the Way",
                packageName = "com.spotify.music",
                durationMs = 195_000L,
            ),
        )
    }

    // ---- TrackTitleArtistMatcher ----

    @Test
    fun `splitTitleAndArtist preserves by-phrases inside hyphenated titles`() {
        val split = TrackTitleArtistMatcher.splitTitleAndArtist("Stand by Me - Ben E. King") { false }
        assertEquals("Stand by Me" to "Ben E. King", split)
    }

    @Test
    fun `isSameTrack matches case-insensitively and across unknown artist updates`() {
        assertTrue(TrackTitleArtistMatcher.isSameTrack("Bohemian Rhapsody", "Queen", "bohemian rhapsody", "queen"))
        assertTrue(TrackTitleArtistMatcher.isSameTrack("Bohemian Rhapsody", "Unknown Artist", "Bohemian Rhapsody", "Queen"))
        assertTrue(TrackTitleArtistMatcher.isSameTrack("Bohemian Rhapsody", "Queen", "Bohemian Rhapsody", "Unknown Artist"))
        assertTrue(TrackTitleArtistMatcher.isSameTrack("Blinding Lights", "The Weeknd • After Hours", "Blinding Lights", "The Weeknd"))
        assertFalse(TrackTitleArtistMatcher.isSameTrack("Bohemian Rhapsody", "Queen", "Killer Queen", "Queen"))
    }

    @Test
    fun `splitArtistAndAlbumFromNotificationText handles bullet and em-dash without breaking hyphenated artists`() {
        assertEquals("The Weeknd" to "After Hours", TrackTitleArtistMatcher.splitArtistAndAlbumFromNotificationText("The Weeknd • After Hours"))
        assertEquals("Taylor Swift" to "Midnights", TrackTitleArtistMatcher.splitArtistAndAlbumFromNotificationText("Taylor Swift — Midnights"))
        assertEquals("Jay-Z" to null, TrackTitleArtistMatcher.splitArtistAndAlbumFromNotificationText("Jay-Z"))
        assertEquals("Blink-182" to null, TrackTitleArtistMatcher.splitArtistAndAlbumFromNotificationText("Blink-182"))
    }

    @Test
    fun `PlaybackStateClassifier distinguishes extended tracks from loops and scales short-track threshold`() {
        assertFalse(
            "Monotonic position past estimated duration is an extended track, not a replay",
            PlaybackStateClassifier.shouldSplitOnExceededDuration(
                playedMs = 215_000L,
                estimatedDurationMs = 200_000L,
                currentPositionMs = 215_000L,
            ),
        )
        assertTrue(
            "Played past duration while current position is back near start is a replay",
            PlaybackStateClassifier.shouldSplitOnExceededDuration(
                playedMs = 215_000L,
                estimatedDurationMs = 200_000L,
                currentPositionMs = 15_000L,
            ),
        )
        assertEquals(19_600L, PlaybackStateClassifier.minPlayedForReplayMs(28_000L))
        assertEquals(30_000L, PlaybackStateClassifier.minPlayedForReplayMs(180_000L))
    }

    @Test
    fun `isDefinitelyNonPlayback filters summaries and non-playback categories before extras unparcel`() {
        assertTrue(NotificationMediaClassifier.isDefinitelyNonPlayback(null, Notification.FLAG_GROUP_SUMMARY))
        assertTrue(NotificationMediaClassifier.isDefinitelyNonPlayback(Notification.CATEGORY_PROMO, 0))
        assertTrue(NotificationMediaClassifier.isDefinitelyNonPlayback(Notification.CATEGORY_MESSAGE, 0))
        assertFalse(NotificationMediaClassifier.isDefinitelyNonPlayback(Notification.CATEGORY_TRANSPORT, 0))
        assertFalse(NotificationMediaClassifier.isDefinitelyNonPlayback(Notification.CATEGORY_SERVICE, 0))
        assertFalse(NotificationMediaClassifier.isDefinitelyNonPlayback(null, 0))
    }

    @Test
    fun `PollingIntervalPolicy adapts by track phase and scales up 1_5x when screen is off`() {
        // Screen ON
        assertEquals(
            PollingIntervalPolicy.POLL_INTERVAL_UNKNOWN_DURATION_MS,
            PollingIntervalPolicy.computeIntervalMs(null, 10_000L, isScreenInteractive = true),
        )
        assertEquals(
            PollingIntervalPolicy.POLL_INTERVAL_SHORT_TRACK_MS,
            PollingIntervalPolicy.computeIntervalMs(60_000L, 10_000L, isScreenInteractive = true),
        )
        assertEquals(
            PollingIntervalPolicy.POLL_INTERVAL_SONG_START_MS,
            PollingIntervalPolicy.computeIntervalMs(200_000L, 10_000L, isScreenInteractive = true),
        )
        assertEquals(
            PollingIntervalPolicy.POLL_INTERVAL_SONG_MIDDLE_MS,
            PollingIntervalPolicy.computeIntervalMs(200_000L, 100_000L, isScreenInteractive = true),
        )
        assertEquals(
            PollingIntervalPolicy.POLL_INTERVAL_SONG_END_MS,
            PollingIntervalPolicy.computeIntervalMs(200_000L, 185_000L, isScreenInteractive = true),
        )

        // Screen OFF -> 1.5x intervals
        assertEquals(
            30_000L,
            PollingIntervalPolicy.computeIntervalMs(200_000L, 100_000L, isScreenInteractive = false),
        )
        assertEquals(
            12_000L,
            PollingIntervalPolicy.computeIntervalMs(200_000L, 185_000L, isScreenInteractive = false),
        )
        assertEquals(
            15_000L,
            PollingIntervalPolicy.computeIntervalMs(60_000L, 10_000L, isScreenInteractive = false),
        )
    }
}
