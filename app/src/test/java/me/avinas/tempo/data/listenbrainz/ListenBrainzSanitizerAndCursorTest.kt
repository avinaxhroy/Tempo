package me.avinas.tempo.data.listenbrainz

import me.avinas.tempo.data.remote.listenbrainz.ListenBrainzSanitizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ListenBrainzSanitizerAndCursorTest {
    @Test
    fun `sanitizeUsername accepts valid usernames and rejects injection`() {
        assertEquals("avinash_roy", ListenBrainzSanitizer.sanitizeUsername("  avinash_roy "))
        assertEquals("user.name-1", ListenBrainzSanitizer.sanitizeUsername("user.name-1"))

        assertNull(ListenBrainzSanitizer.sanitizeUsername(""))
        assertNull(ListenBrainzSanitizer.sanitizeUsername("   "))
        assertNull(ListenBrainzSanitizer.sanitizeUsername("user/../../etc"))
        assertNull(ListenBrainzSanitizer.sanitizeUsername("user?count=1"))
        assertNull(ListenBrainzSanitizer.sanitizeUsername("user#frag"))
        assertNull(ListenBrainzSanitizer.sanitizeUsername("user%2Fadmin"))
        assertNull(ListenBrainzSanitizer.sanitizeUsername("user\nnewline"))
        assertNull(ListenBrainzSanitizer.sanitizeUsername("a".repeat(65)))
    }

    @Test
    fun `sanitizeToken rejects blank, whitespace, and header-injection characters`() {
        val validToken = "123e4567-e89b-12d3-a456-426614174000"
        assertEquals(validToken, ListenBrainzSanitizer.sanitizeToken(" $validToken "))

        assertNull(ListenBrainzSanitizer.sanitizeToken(null))
        assertNull(ListenBrainzSanitizer.sanitizeToken(""))
        assertNull(ListenBrainzSanitizer.sanitizeToken("short"))
        assertNull(ListenBrainzSanitizer.sanitizeToken("$validToken\r\nX-Injected: 1"))
        assertNull(ListenBrainzSanitizer.sanitizeToken("token with spaces 123456789"))
    }

    @Test
    fun `uuid, spotify id, and cover art url validation prevent untrusted injection`() {
        val uuid = "BF9E91EA-8029-4A04-A26A-224E00A83266"
        assertEquals("bf9e91ea-8029-4a04-a26a-224e00a83266", ListenBrainzSanitizer.sanitizeUuid(uuid))
        assertNull(ListenBrainzSanitizer.sanitizeUuid("not-a-uuid"))
        assertNull(ListenBrainzSanitizer.sanitizeUuid("../etc/passwd"))

        assertEquals(
            "4uLU6hMCjMI75M1A2tKUQC",
            ListenBrainzSanitizer.extractSpotifyTrackId("https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC?si=abc"),
        )
        assertEquals(
            "4uLU6hMCjMI75M1A2tKUQC",
            ListenBrainzSanitizer.extractSpotifyTrackId("spotify:track:4uLU6hMCjMI75M1A2tKUQC"),
        )
        assertEquals(
            "4uLU6hMCjMI75M1A2tKUQC",
            ListenBrainzSanitizer.extractSpotifyTrackId("4uLU6hMCjMI75M1A2tKUQC"),
        )
        assertNull(ListenBrainzSanitizer.extractSpotifyTrackId("https://evil.example/track/4uLU6hMCjMI75M1A2tKUQC"))

        assertEquals(
            "https://coverartarchive.org/release/bf9e91ea-8029-4a04-a26a-224e00a83266/front-500",
            ListenBrainzSanitizer.buildCoverArtUrl(uuid, 12345L),
        )
        assertNull(ListenBrainzSanitizer.buildCoverArtUrl("https://evil.com/img.png", 12345L))
        assertNull(ListenBrainzSanitizer.buildCoverArtUrl(uuid, -1L))
    }

    @Test
    fun `timestamp and duration sanitization enforce safe bounds`() {
        val nowMs = 1_750_000_000_000L // ~2025
        assertNull(ListenBrainzSanitizer.sanitizeTimestampSec(0L, nowMs))
        assertNull(ListenBrainzSanitizer.sanitizeTimestampSec(900_000_000L, nowMs)) // 1998
        assertNull(ListenBrainzSanitizer.sanitizeTimestampSec(1_900_000_000L, nowMs)) // far future
        assertEquals(1_700_000_000L, ListenBrainzSanitizer.sanitizeTimestampSec(1_700_000_000L, nowMs))

        assertEquals(210_000L, ListenBrainzSanitizer.sanitizeDurationMs(210_000L, 180L))
        assertEquals(180_000L, ListenBrainzSanitizer.sanitizeDurationMs(null, 180L))
        assertNull(ListenBrainzSanitizer.sanitizeDurationMs(500L, null)) // < 1s noise
        assertEquals(86_400_000L, ListenBrainzSanitizer.sanitizeDurationMs(999_999_999L, null))
    }

    @Test
    fun `nextBackwardMaxTs advances strictly backwards even on timestamp collisions`() {
        assertNull(ListenBrainzCursorPolicy.nextBackwardMaxTs(1_700_000_000L, emptyList()))
        assertEquals(
            1_699_999_500L,
            ListenBrainzCursorPolicy.nextBackwardMaxTs(1_700_000_000L, listOf(1_699_999_900L, 1_699_999_500L)),
        )
        // Collision: all timestamps >= currentMaxTs -> forces decrement by 1
        assertEquals(
            1_699_999_999L,
            ListenBrainzCursorPolicy.nextBackwardMaxTs(1_700_000_000L, listOf(1_700_000_000L, 1_700_000_000L)),
        )
        assertNull(ListenBrainzCursorPolicy.nextBackwardMaxTs(1L, listOf(1L)))
    }

    @Test
    fun `resolveNextSyncCursor only advances when previous cursor was reached`() {
        assertEquals(
            1_700_000_500L,
            ListenBrainzCursorPolicy.resolveNextSyncCursor(
                previousCursor = 1_700_000_000L,
                newestObservedTs = 1_700_000_500L,
                reachedPreviousCursor = true,
            ),
        )
        // Page ceiling hit before reaching previous cursor: hold cursor to avoid missing gap
        assertEquals(
            1_700_000_000L,
            ListenBrainzCursorPolicy.resolveNextSyncCursor(
                previousCursor = 1_700_000_000L,
                newestObservedTs = 1_700_000_500L,
                reachedPreviousCursor = false,
            ),
        )
    }

    @Test
    fun `computeRateLimitDelayMs respects 429 and X-RateLimit headers`() {
        assertEquals(
            5_250L,
            ListenBrainzCursorPolicy.computeRateLimitDelayMs(
                remainingHeader = "0",
                resetInSecHeader = "5",
                retryAfterSecHeader = null,
                statusCode = 429,
                attempt = 0,
            ),
        )
        assertEquals(
            3_250L,
            ListenBrainzCursorPolicy.computeRateLimitDelayMs(
                remainingHeader = "1",
                resetInSecHeader = "3",
                retryAfterSecHeader = null,
                statusCode = 200,
                attempt = 0,
            ),
        )
        assertEquals(
            250L,
            ListenBrainzCursorPolicy.computeRateLimitDelayMs(
                remainingHeader = "20",
                resetInSecHeader = "1",
                retryAfterSecHeader = null,
                statusCode = 200,
                attempt = 0,
            ),
        )
    }
}
