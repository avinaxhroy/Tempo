package me.avinas.tempo.data.local.dao

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import me.avinas.tempo.data.local.AppDatabase
import me.avinas.tempo.data.local.entities.Artist
import me.avinas.tempo.data.local.entities.ListeningEvent
import me.avinas.tempo.data.local.entities.Track
import me.avinas.tempo.data.local.entities.TrackArtist
import me.avinas.tempo.data.stats.TimeRange
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Artist-level discovery queries group by the linked artist, not the raw artist text, so a joint
 * credit ("A, B") counts for A and for B and never as a third artist "A, B".
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ArtistDiscoveryQueriesTest {
    private lateinit var db: AppDatabase
    private lateinit var stats: StatsDao
    private val day = 86_400_000L
    private val start = TimeRange.THIS_MONTH.getStartTimestamp()
    private val end = TimeRange.THIS_MONTH.getEndTimestamp()

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).allowMainThreadQueries().build()
        stats = db.statsDao()
    }

    @After
    fun tearDown() = db.close()

    private suspend fun artist(name: String) = db.artistDao().insert(Artist(name = name, imageUrl = null))

    private suspend fun track(title: String, credit: String, vararg artistIds: Long): Long {
        val id = db.trackDao().insert(Track(title = title, artist = credit, album = null, duration = 200_000L, albumArtUrl = null, spotifyId = null, musicbrainzId = null))
        artistIds.forEachIndexed { i, a -> db.trackArtistDao().insert(TrackArtist(trackId = id, artistId = a, creditOrder = i)) }
        return id
    }

    private suspend fun play(trackId: Long, at: Long, times: Int = 1) = repeat(times) { i ->
        db.listeningEventDao().insert(ListeningEvent(track_id = trackId, timestamp = at + i * 60_000L, playDuration = 180_000L, completionPercentage = 95, source = "test"))
    }

    @Test
    fun `a joint credit counts for each artist, never as its own artist`() = runTest {
        val krsna = artist("KR\$NA")
        val dhanda = artist("Dhanda Nyoliwala")
        val solo = track("Solo", "KR\$NA", krsna)
        val collab = track("Collab", "KR\$NA, Dhanda Nyoliwala", krsna, dhanda)
        play(solo, start - 400 * day)
        play(collab, start + day, times = 12)

        val names = stats.getArtistFirstListens().map { it.name }
        assertTrue("KR\$NA" in names && "Dhanda Nyoliwala" in names)
        assertTrue(names.none { it.contains(",") })
        // KR$NA is old; Dhanda was first heard this month.
        assertEquals(1, stats.getNewArtistsCount(start, end))
        assertEquals("Dhanda Nyoliwala", stats.getTopNewArtist(start, end))
    }

    @Test
    fun `top new artist is the most played of the artists first heard in range`() = runTest {
        val old = artist("Old Favourite")
        val fresh = artist("Fresh Find")
        val minor = artist("Minor Find")
        play(track("Hit", "Old Favourite", old), start - 900 * day)
        play(track("Hit", "Old Favourite", old).let { it }, start + day, times = 50)
        play(track("New", "Fresh Find", fresh), start + 2 * day, times = 20)
        play(track("Other", "Minor Find", minor), start + 3 * day, times = 3)
        assertEquals("Fresh Find", stats.getTopNewArtist(start, end))
    }

    @Test
    fun `no new artist when everyone was heard before`() = runTest {
        val old = artist("Old Favourite")
        val t = track("Hit", "Old Favourite", old)
        play(t, start - 30 * day)
        play(t, start + day, times = 10)
        assertNull(stats.getTopNewArtist(start, end))
        assertEquals(0, stats.getNewArtistsCount(start, end))
    }

    @Test
    fun `unlinked tracks fall back to their artist text`() = runTest {
        val t = track("Unlinked", "Someone New")
        play(t, start + day, times = 4)
        assertEquals("Someone New", stats.getTopNewArtist(start, end))
        assertTrue(stats.getArtistFirstListens().any { it.name == "Someone New" })
    }

    @Test
    fun `loyalty counts songs per linked artist, including joint credits`() = runTest {
        val krsna = artist("KR\$NA")
        val dhanda = artist("Dhanda Nyoliwala")
        repeat(6) { i -> play(track("Solo $i", "KR\$NA", krsna), start + day, times = 2) }
        play(track("Collab", "KR\$NA, Dhanda Nyoliwala", krsna, dhanda), start + 2 * day, times = 2)
        val loyalty = stats.getArtistLoyalty(start, end, minPlays = 1, limit = 10)
        val k = loyalty.single { it.artist == "KR\$NA" }
        assertEquals(7, k.uniqueTracksPlayed)
        assertEquals(14, k.totalPlays)
        assertEquals(1, loyalty.single { it.artist == "Dhanda Nyoliwala" }.uniqueTracksPlayed)
        assertTrue(loyalty.none { it.artist.contains(",") })
    }

    @Test
    fun `early in the week the week is last week, start to end`() {
        val tuesday = java.time.LocalDateTime.of(2026, 12, 8, 10, 0)
        val zone = java.time.ZoneId.systemDefault()
        val s = TimeRange.THIS_WEEK.getStartTimestamp(tuesday, zone)
        val e = TimeRange.THIS_WEEK.getEndTimestamp(tuesday, zone)
        assertEquals(java.time.LocalDate.of(2026, 11, 30).atStartOfDay(zone).toInstant().toEpochMilli(), s)
        assertEquals(java.time.LocalDate.of(2026, 12, 7).atStartOfDay(zone).toInstant().toEpochMilli() - 1, e)
        assertEquals(java.time.LocalDate.of(2026, 11, 30), me.avinas.tempo.ui.spotlight.SpotlightPeriodFormatter.effectivePeriodStart(TimeRange.THIS_WEEK, tuesday.toLocalDate()))
    }
}
