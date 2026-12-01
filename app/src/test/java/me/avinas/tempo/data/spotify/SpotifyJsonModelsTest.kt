package me.avinas.tempo.data.spotify

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class SpotifyJsonModelsTest {

    private fun expectedEpochMillis(
        year: Int, month: Int, day: Int,
        hour: Int, minute: Int, second: Int = 0
    ): Long = LocalDateTime.of(year, month, day, hour, minute, second)
        .toInstant(ZoneOffset.UTC)
        .toEpochMilli()

    @Test
    fun `parses ISO-8601 instant from extended export ts field`() {
        // Extended streaming history ("Streaming_History_Audio_*.json" / endsong)
        assertEquals(
            expectedEpochMillis(2024, 1, 15, 10, 30, 45),
            parseSpotifyTimestamp("2024-01-15T10:30:45Z")
        )
    }

    @Test
    fun `parses ISO local date-time without offset`() {
        assertEquals(
            expectedEpochMillis(2024, 1, 15, 10, 30, 45),
            parseSpotifyTimestamp("2024-01-15T10:30:45")
        )
    }

    @Test
    fun `parses legacy format with seconds`() {
        assertEquals(
            expectedEpochMillis(2024, 1, 15, 10, 30, 45),
            parseSpotifyTimestamp("2024-01-15 10:30:45")
        )
    }

    @Test
    fun `parses legacy StreamingHistory format without seconds`() {
        // Regression test: Spotify's basic account-data export
        // (StreamingHistory0.json / StreamingHistory_music_0.json) writes
        // minute-precision endTime values. These used to parse as 0, which made
        // the import report every entry as a skipped duplicate.
        assertEquals(
            expectedEpochMillis(2024, 1, 15, 10, 30, 0),
            parseSpotifyTimestamp("2024-01-15 10:30")
        )
    }

    @Test
    fun `legacy and extended formats of the same play are close in time`() {
        // Same wall-clock play recorded by both export types must land within
        // the duplicate-tolerance window so cross-file dedup still works.
        val legacy = parseSpotifyTimestamp("2024-01-15 10:30")
        val extended = parseSpotifyTimestamp("2024-01-15T10:30:45Z")
        assertEquals(45_000L, extended - legacy)
    }

    @Test
    fun `returns 0 for null blank or unparseable values`() {
        assertEquals(0L, parseSpotifyTimestamp(null))
        assertEquals(0L, parseSpotifyTimestamp(""))
        assertEquals(0L, parseSpotifyTimestamp("   "))
        assertEquals(0L, parseSpotifyTimestamp("not a timestamp"))
        assertEquals(0L, parseSpotifyTimestamp("15/01/2024 10:30"))
    }

    @Test
    fun `parses ISO-8601 timestamps with explicit offsets fractional seconds and whitespace`() {
        assertEquals(
            expectedEpochMillis(2024, 1, 15, 10, 30, 45),
            parseSpotifyTimestamp("  2024-01-15T10:30:45+00:00  ")
        )
        assertEquals(
            expectedEpochMillis(2024, 1, 15, 10, 30, 45),
            parseSpotifyTimestamp("2024-01-15T05:30:45-05:00")
        )
        assertEquals(
            expectedEpochMillis(2024, 1, 15, 10, 30, 45) + 250L,
            parseSpotifyTimestamp("2024-01-15T10:30:45.250Z")
        )
    }

    @Test
    fun `extractSpotifyTrackId rejects empty and non-track URIs`() {
        assertEquals("0ofHAoxe9vBkTCp2UQIavz", extractSpotifyTrackId("spotify:track:0ofHAoxe9vBkTCp2UQIavz"))
        assertEquals("0ofHAoxe9vBkTCp2UQIavz", extractSpotifyTrackId("  spotify:track:0ofHAoxe9vBkTCp2UQIavz  "))
        assertEquals(null, extractSpotifyTrackId("spotify:track:"))
        assertEquals(null, extractSpotifyTrackId("spotify:track:   "))
        assertEquals(null, extractSpotifyTrackId("spotify:episode:abc123"))
        assertEquals(null, extractSpotifyTrackId("spotify:local:Artist:Album:Track:180"))
        assertEquals(null, extractSpotifyTrackId(null))
    }

    @Test
    fun `detects audiobook and podcast entries on SpotifyEndsongEntry`() {
        val audiobook = SpotifyEndsongEntry(
            timestamp = "2025-02-01T12:00:00Z",
            platform = "android",
            msPlayed = 120_000L,
            connCountry = "US",
            trackName = null,
            artistName = null,
            albumName = null,
            trackUri = null,
            episodeName = null,
            episodeShowName = null,
            episodeUri = null,
            audiobookTitle = "Dune",
            audiobookUri = "spotify:show:123",
            audiobookChapterUri = "spotify:episode:456",
            audiobookChapterTitle = "Chapter 1",
        )
        assertEquals(true, audiobook.isAudiobook)
        assertEquals(false, audiobook.isPodcast)
    }

    @Test
    fun `fast-path ASCII timestamp parser matches java time across leap years century boundaries and rejects invalid calendar dates`() {
        val validDates = listOf(
            "2006-04-23T00:00:00Z" to expectedEpochMillis(2006, 4, 23, 0, 0, 0),
            "2008-02-29T23:59:59Z" to expectedEpochMillis(2008, 2, 29, 23, 59, 59),
            "2016-02-29 12:34" to expectedEpochMillis(2016, 2, 29, 12, 34, 0),
            "2020-12-31T23:59:59Z" to expectedEpochMillis(2020, 12, 31, 23, 59, 59),
            "2024-02-29T00:00:00Z" to expectedEpochMillis(2024, 2, 29, 0, 0, 0),
            "2024-03-01 00:00:00" to expectedEpochMillis(2024, 3, 1, 0, 0, 0),
            "2026-11-28T05:15:30Z" to expectedEpochMillis(2026, 11, 28, 5, 15, 30),
        )
        for ((raw, expected) in validDates) {
            assertEquals("Mismatch for $raw", expected, parseSpotifyTimestamp(raw))
        }

        // Invalid calendar dates must NOT produce a fabricated timestamp
        assertEquals(0L, parseSpotifyTimestamp("2023-02-29T12:00:00Z"))
        assertEquals(0L, parseSpotifyTimestamp("2023-02-29 12:00"))
        assertEquals(0L, parseSpotifyTimestamp("2024-04-31T12:00:00Z"))
        assertEquals(0L, parseSpotifyTimestamp("2024-13-01T12:00:00Z"))
        assertEquals(0L, parseSpotifyTimestamp("2024-01-01T25:00:00Z"))
    }
}
