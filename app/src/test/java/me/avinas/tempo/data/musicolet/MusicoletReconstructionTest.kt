package me.avinas.tempo.data.musicolet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Musicolet's files overlap: a month's plays are inside its year and inside its weeks.
 * Using more than one layer would multiply the listener's history, so these tests pin
 * which layer wins and what happens to the plays no layer accounts for.
 */
class MusicoletReconstructionTest {
    private val zone: ZoneId = ZoneOffset.UTC

    private fun instant(text: String): Long = Instant.parse(text).toEpochMilli()

    private val now = instant("2026-10-15T12:00:00Z")

    private fun song(
        totalPlays: Long,
        lastPlayedMs: Long? = null,
    ) = MusicoletSong(
        title = "Song",
        artist = "Artist",
        album = null,
        durationMs = 180_000L,
        totalPlays = totalPlays,
        lastPlayedMs = lastPlayedMs,
    )

    private fun month(
        songIndex: Int = 0,
        year: Int,
        month: Int,
        plays: Long,
    ) = MusicoletPeriodPlays(songIndex, MusicoletPeriodKind.MONTH, year, month, plays)

    private fun year(
        songIndex: Int = 0,
        year: Int,
        plays: Long,
    ) = MusicoletPeriodPlays(songIndex, MusicoletPeriodKind.YEAR, year, null, plays)

    private fun week(
        songIndex: Int = 0,
        year: Int,
        week: Int,
        plays: Long,
    ) = MusicoletPeriodPlays(songIndex, MusicoletPeriodKind.WEEK, year, week, plays)

    private fun plan(
        songs: List<MusicoletSong>,
        periods: List<MusicoletPeriodPlays>,
        includeUndated: Boolean = false,
    ): MusicoletReconstruction.Plan =
        MusicoletReconstruction.plan(
            backup =
                MusicoletParsedBackup(
                    songs = songs,
                    periodPlays = periods,
                    periodFilesRead = periods.size,
                    unmatchedPeriodPlays = 0,
                    warnings = emptyList(),
                ),
            options = MusicoletReconstruction.Options(includeUndatedPlays = includeUndated),
            nowMs = now,
            zone = zone,
        )

    @Test
    fun `each month's plays land inside that month`() {
        val result =
            plan(
                listOf(song(totalPlays = 5)),
                listOf(month(year = 2026, month = 6, plays = 3), month(year = 2026, month = 7, plays = 2)),
            )

        val plays = result.songPlays.single().timestamps
        assertEquals(5, plays.size)
        assertEquals(3, plays.count { it in instant("2026-06-01T00:00:00Z") until instant("2026-07-01T00:00:00Z") })
        assertEquals(2, plays.count { it in instant("2026-07-01T00:00:00Z") until instant("2026-08-01T00:00:00Z") })
        assertEquals(0L, result.undatedPlays)
        assertFalse(result.truncated)
    }

    /** A year file describes the same plays its months do. Counting both would double them. */
    @Test
    fun `a year file is ignored for a year that has monthly files`() {
        val result =
            plan(
                listOf(song(totalPlays = 3)),
                listOf(month(year = 2026, month = 6, plays = 3), year(year = 2026, plays = 40)),
            )

        assertEquals(3, result.songPlays.single().timestamps.size)
        assertEquals(0L, result.undatedPlays)
    }

    /** But a year with no monthly file is the only coverage there is. */
    @Test
    fun `a year file is used for a year with no monthly files`() {
        val result = plan(listOf(song(totalPlays = 4)), listOf(year(year = 2019, plays = 4)))

        val plays = result.songPlays.single().timestamps
        assertEquals(4, plays.size)
        assertTrue(plays.all { it in instant("2019-01-01T00:00:00Z") until instant("2020-01-01T00:00:00Z") })
    }

    @Test
    fun `a month file with no month in its name is treated as a year`() {
        val result =
            plan(
                listOf(song(totalPlays = 3)),
                listOf(MusicoletPeriodPlays(0, MusicoletPeriodKind.MONTH, 2019, null, 3)),
            )

        val plays = result.songPlays.single().timestamps
        assertEquals(3, plays.size)
        assertTrue(plays.all { it in instant("2019-01-01T00:00:00Z") until instant("2020-01-01T00:00:00Z") })
    }

    /** A backup holding nothing but weekly files still imports. */
    @Test
    fun `weekly files are used when there is nothing coarser`() {
        val result = plan(listOf(song(totalPlays = 2)), listOf(week(year = 2026, week = 10, plays = 2)))

        val plays = result.songPlays.single().timestamps
        assertEquals(2, plays.size)
        // ISO week 10 of 2026 is 2–8 March.
        assertTrue(plays.all { it in instant("2026-03-01T00:00:00Z") until instant("2026-03-09T00:00:00Z") })
    }

    /** Weeks are redundant once months exist, for the same reason years are. */
    @Test
    fun `weekly files are ignored when months exist`() {
        val result =
            plan(
                listOf(song(totalPlays = 3)),
                listOf(month(year = 2026, month = 3, plays = 3), week(year = 2026, week = 10, plays = 9)),
            )

        assertEquals(3, result.songPlays.single().timestamps.size)
    }

    /**
     * The one exact timestamp Musicolet keeps: when its period already covers that
     * moment, the estimate for the final play becomes the real time and no play is added.
     */
    @Test
    fun `last played inside a covered month pins the final play without adding one`() {
        val lastPlayed = instant("2026-06-20T21:30:00Z")
        val result =
            plan(
                listOf(song(totalPlays = 3, lastPlayedMs = lastPlayed)),
                listOf(month(year = 2026, month = 6, plays = 3)),
            )

        val plays = result.songPlays.single().timestamps
        assertEquals(3, plays.size)
        assertEquals(lastPlayed, plays.last())
        assertEquals(0L, result.lastPlayedAnchors)
    }

    /** A play since the last period file was written is a play of its own. */
    @Test
    fun `last played outside every period is added as an extra play`() {
        val lastPlayed = instant("2026-09-02T08:15:00Z")
        val result =
            plan(
                listOf(song(totalPlays = 2, lastPlayedMs = lastPlayed)),
                listOf(month(year = 2026, month = 6, plays = 2)),
            )

        val plays = result.songPlays.single().timestamps
        assertEquals(3, plays.size)
        assertEquals(lastPlayed, plays.last())
        assertEquals(1L, result.lastPlayedAnchors)
    }

    /** A song with no period files at all still contributes its exact last-played time. */
    @Test
    fun `a song with only a last-played time still imports`() {
        val lastPlayed = instant("2026-09-02T08:15:00Z")
        val result = plan(listOf(song(totalPlays = 9, lastPlayedMs = lastPlayed)), emptyList())

        assertEquals(listOf(lastPlayed), result.songPlays.single().timestamps)
        assertEquals(1L, result.lastPlayedAnchors)
        // Nothing could place the rest, and that is reported rather than hidden.
        assertEquals(9L, result.undatedPlays)
    }

    /**
     * Plays from before Musicolet kept period files have no date. By default they are
     * reported and left out; the timeline stays truthful.
     */
    @Test
    fun `undated plays are reported and left out by default`() {
        val result =
            plan(
                listOf(song(totalPlays = 8)),
                listOf(month(year = 2026, month = 6, plays = 5)),
            )

        assertEquals(5, result.songPlays.single().timestamps.size)
        assertEquals(3L, result.undatedPlays)
        assertEquals(0L, result.anchoredUndatedPlays)
    }

    /** Opting in places them at the start of the song's history so totals match Musicolet. */
    @Test
    fun `undated plays are anchored to the earliest period when opted in`() {
        val result =
            plan(
                listOf(song(totalPlays = 8)),
                listOf(month(year = 2026, month = 6, plays = 5), month(year = 2026, month = 7, plays = 1)),
                includeUndated = true,
            )

        val plays = result.songPlays.single().timestamps
        assertEquals(8, plays.size)
        // 8 counted minus the 6 the two month files account for.
        assertEquals(2L, result.anchoredUndatedPlays)
        assertEquals(2L, result.undatedPlays)
        // Anchored to June, not spread into July.
        assertEquals(7, plays.count { it in instant("2026-06-01T00:00:00Z") until instant("2026-07-01T00:00:00Z") })
        assertEquals(1, plays.count { it in instant("2026-07-01T00:00:00Z") until instant("2026-08-01T00:00:00Z") })
    }

    /** Period files can be stale relative to the lifetime count; a negative residual is not a thing. */
    @Test
    fun `a total below the period sum is not treated as undated plays`() {
        val result = plan(listOf(song(totalPlays = 1)), listOf(month(year = 2026, month = 6, plays = 5)))

        assertEquals(5, result.songPlays.single().timestamps.size)
        assertEquals(0L, result.undatedPlays)
    }

    @Test
    fun `no play is ever dated after now`() {
        val result =
            plan(
                listOf(song(totalPlays = 6)),
                listOf(
                    month(year = 2026, month = 6, plays = 2),
                    // The current, incomplete month.
                    month(year = 2026, month = 10, plays = 4),
                ),
            )

        for (timestamp in result.songPlays.single().timestamps) {
            assertTrue("$timestamp is in the future", timestamp <= now)
        }
    }

    /** A stamp ahead of this device's clock is not a play that happened. */
    @Test
    fun `a last played time in the future is ignored`() {
        val result =
            plan(
                listOf(song(totalPlays = 2, lastPlayedMs = instant("2027-01-01T00:00:00Z"))),
                listOf(month(year = 2026, month = 6, plays = 2)),
            )

        val plays = result.songPlays.single().timestamps
        assertEquals(2, plays.size)
        assertEquals(0L, result.lastPlayedAnchors)
        assertTrue(plays.all { it <= now })
    }

    @Test
    fun `songs are independent and ordered`() {
        val result =
            plan(
                listOf(song(totalPlays = 1), song(totalPlays = 2)),
                listOf(
                    MusicoletPeriodPlays(0, MusicoletPeriodKind.MONTH, 2026, 6, 1),
                    MusicoletPeriodPlays(1, MusicoletPeriodKind.MONTH, 2019, 2, 2),
                ),
            )

        assertEquals(2, result.songPlays.size)
        assertEquals(1, result.songPlays[0].timestamps.size)
        assertEquals(2, result.songPlays[1].timestamps.size)
        assertTrue(
            result.songPlays.all { songPlays ->
                songPlays.timestamps.zipWithNext().all { (a, b) -> a < b }
            },
        )
    }

    /** Nothing to import is a valid outcome, and must not fabricate a play. */
    @Test
    fun `a song with no plays and no last-played time produces nothing`() {
        val result = plan(listOf(song(totalPlays = 0)), emptyList())

        assertTrue(result.songPlays.isEmpty())
        assertEquals(0L, result.totalPlays)
    }

    @Test
    fun `tightly spaced plays at exact MIN_SPACING_MS are not dropped by normalize`() {
        // 60 seconds window holds 10 plays at exact 6,000ms spacing.
        val tightNow = instant("2026-10-01T00:01:00Z")
        val result =
            MusicoletReconstruction.plan(
                backup =
                    MusicoletParsedBackup(
                        songs = listOf(song(totalPlays = 10)),
                        periodPlays = listOf(month(year = 2026, month = 10, plays = 10)),
                        periodFilesRead = 1,
                        unmatchedPeriodPlays = 0,
                        warnings = emptyList(),
                    ),
                options = MusicoletReconstruction.Options(),
                nowMs = tightNow,
                zone = zone,
            )

        assertEquals(10, result.songPlays.single().timestamps.size)
        assertEquals(0L, result.droppedPlays)
    }

    @Test
    fun `out-of-range week numbers are ignored without throwing`() {
        val result =
            plan(
                listOf(song(totalPlays = 5)),
                listOf(
                    week(year = 2026, week = 0, plays = 2),
                    week(year = 2026, week = 999_999_999, plays = 3),
                ),
            )

        assertTrue(result.songPlays.isEmpty())
    }

    @Test
    fun `early-month lastPlayed bounds all plays in that month and pins the final play`() {
        val june5 = instant("2026-06-05T10:00:00Z")
        val result =
            plan(
                listOf(song(totalPlays = 5, lastPlayedMs = june5)),
                listOf(month(year = 2026, month = 6, plays = 5)),
            )

        val plays = result.songPlays.single().timestamps
        assertEquals(5, plays.size)
        assertEquals(june5, plays.last())
        assertTrue(plays.all { it <= june5 })
    }

    @Test
    fun `includeUndatedPlays anchors plays on bare DB_SONGS_LOG using dateAdded and lastPlayed`() {
        val added = instant("2024-01-01T00:00:00Z")
        val last = instant("2026-06-10T18:00:00Z")
        val bareSong =
            MusicoletSong(
                title = "Bare Song",
                artist = "Artist",
                album = null,
                durationMs = 180_000L,
                totalPlays = 6,
                lastPlayedMs = last,
                dateAddedMs = added,
            )

        val result = plan(listOf(bareSong), emptyList(), includeUndated = true)

        val plays = result.songPlays.single().timestamps
        assertEquals(6, plays.size)
        assertEquals(6L, result.anchoredUndatedPlays)
        assertEquals(last, plays.last())
        assertTrue(plays.all { it in added..last })
    }

    @Test
    fun `mergeDuplicateSongs sums moved copies so plays do not collide`() {
        val raw =
            MusicoletParsedBackup(
                songs =
                    listOf(
                        MusicoletSong("Same Song", "Artist", null, 180_000L, 3, instant("2026-06-10T10:00:00Z")),
                        MusicoletSong("same song", "artist", "Album", 180_000L, 4, instant("2026-06-20T10:00:00Z")),
                    ),
                periodPlays =
                    listOf(
                        month(songIndex = 0, year = 2026, month = 6, plays = 3),
                        month(songIndex = 1, year = 2026, month = 6, plays = 4),
                    ),
                periodFilesRead = 1,
                unmatchedPeriodPlays = 0,
                warnings = emptyList(),
            )

        val merged = MusicoletReconstruction.mergeDuplicateSongs(raw, combinePlaysByMax = false)
        assertEquals(1, merged.songs.size)
        assertEquals(7L, merged.songs.single().totalPlays)
        assertEquals("Album", merged.songs.single().album)

        val result = MusicoletReconstruction.plan(merged, MusicoletReconstruction.Options(), now, zone)
        assertEquals(7, result.songPlays.single().timestamps.size)
    }

    @Test
    fun `deriveBackupSnapshotMs keeps current-month timestamps identical across re-imports`() {
        val snapshot = instant("2026-10-15T12:00:00Z")
        val songs = listOf(song(totalPlays = 5, lastPlayedMs = snapshot))
        val backup =
            MusicoletParsedBackup(
                songs = songs,
                periodPlays = listOf(month(year = 2026, month = 10, plays = 5)),
                periodFilesRead = 1,
                unmatchedPeriodPlays = 0,
                warnings = emptyList(),
            )

        val snapRun1 = MusicoletReconstruction.deriveBackupSnapshotMs(songs, instant("2026-10-15T12:05:00Z"))
        val snapRun2 = MusicoletReconstruction.deriveBackupSnapshotMs(songs, instant("2026-10-25T20:00:00Z"))
        assertEquals(snapRun1, snapRun2)

        val run1 = MusicoletReconstruction.plan(backup, MusicoletReconstruction.Options(), snapRun1, zone)
        val run2 = MusicoletReconstruction.plan(backup, MusicoletReconstruction.Options(), snapRun2, zone)
        assertEquals(run1.songPlays.single().timestamps, run2.songPlays.single().timestamps)
    }

    @Test
    fun `streamPlan handles multi-year high-volume backup cleanly`() {
        // 10 years x 12 months across 500 songs = 60,000 period entries, 120,000 plays.
        val songCount = 500
        val songs = List(songCount) { i -> song(totalPlays = 240L).copy(title = "Track $i") }
        val periods = ArrayList<MusicoletPeriodPlays>(songCount * 120)
        for (s in 0 until songCount) {
            for (y in 2016..2025) {
                for (m in 1..12) {
                    periods.add(month(songIndex = s, year = y, month = m, plays = 2))
                }
            }
        }
        val backup = MusicoletParsedBackup(songs, periods, periodFilesRead = 120, unmatchedPeriodPlays = 0, warnings = emptyList())

        var streamedSongs = 0
        var streamedEvents = 0L
        val summary =
            MusicoletReconstruction.streamPlan(
                backup = backup,
                options = MusicoletReconstruction.Options(),
                nowMs = now,
                zone = zone,
            ) { streamed ->
                streamedSongs++
                streamedEvents += streamed.timestamps.size
            }

        assertEquals(songCount, streamedSongs)
        assertEquals(120_000L, streamedEvents)
        assertEquals(120_000L, summary.totalPlays)
        assertFalse(summary.truncated)
    }
}
