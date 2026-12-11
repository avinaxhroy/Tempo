package me.avinas.tempo.ui.spotlight

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import me.avinas.tempo.data.local.AppDatabase
import me.avinas.tempo.data.local.dao.GamificationDao
import me.avinas.tempo.data.repository.GamificationRepository
import me.avinas.tempo.data.repository.StatsRepository
import me.avinas.tempo.data.stats.DayOfWeekDistribution
import me.avinas.tempo.data.stats.DiscoveryStats
import me.avinas.tempo.data.stats.FirstListen
import me.avinas.tempo.data.stats.HourlyDistribution
import me.avinas.tempo.data.stats.ListeningOverview
import me.avinas.tempo.data.stats.PaginatedResult
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.data.stats.TopTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

/** What the Spotlight findings are built from: the right rows, honest numbers, no impossible cards. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SpotlightCardDataTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val day = 86_400_000L
    private val now = System.currentTimeMillis()
    private val db: AppDatabase = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()

    @After
    fun closeDb() = db.close()

    private inline fun <reified T : Any> proxy(crossinline handler: (String, Array<Any?>?) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args ->
            handler(method.name, args) ?: when (method.returnType) {
                List::class.java -> emptyList<Any>()
                Map::class.java -> emptyMap<Any, Any>()
                Flow::class.java -> emptyFlow<Any>()
                Int::class.javaPrimitiveType -> 0
                Long::class.javaPrimitiveType -> 0L
                Boolean::class.javaPrimitiveType -> false
                Double::class.javaPrimitiveType -> 0.0
                else -> null
            }
        } as T

    private fun track(id: Long, title: String, plays: Int, first: Long, last: Long) =
        TopTrack(trackId = id, title = title, artist = "Artist $id", album = null, albumArtUrl = null, playCount = plays, totalTimeMs = plays * 200_000L, firstPlayed = first, lastPlayed = last)

    private fun generator(
        periodTracks: List<TopTrack> = emptyList(),
        allTimeTracks: List<TopTrack> = emptyList(),
        firstListens: List<FirstListen> = emptyList(),
        playCounts: Map<String, Int> = emptyMap(),
        discovery: DiscoveryStats = DiscoveryStats(3, 12, 20, 0.2, 2.0, null, null),
        overview: ListeningOverview = ListeningOverview(36_000_000L, 200, 40, 20, 10, 1_800_000L, 3_600_000L, TimeRange.THIS_MONTH),
        hourly: List<HourlyDistribution> = (0 until 24).map { HourlyDistribution(it, if (it >= 18) 10 else 3, 600_000L) },
    ): InsightCardGenerator {
        val stats = proxy<StatsRepository> { name, args ->
            when (name) {
                "getListeningOverview" -> overview
                "getTopTracks" -> {
                    val items = if (args?.get(0) == TimeRange.ALL_TIME) allTimeTracks else periodTracks
                    PaginatedResult(items, items.size, 0, items.size, false)
                }
                "getHourlyDistribution" -> hourly
                "getDayOfWeekDistribution" -> (1..7).map { DayOfWeekDistribution(it, 10, 600_000L) }
                "getDiscoveryStats" -> discovery
                "getArtistFirstListens" -> firstListens
                "getArtistPlayCountsBatch" -> playCounts
                "getArtistImageUrlsBatch" -> emptyMap<String, String?>()
                "getArtistLoyalty" -> emptyList<me.avinas.tempo.data.stats.ArtistLoyalty>()
                "getTopGenres" -> emptyList<me.avinas.tempo.data.stats.TopGenre>()
                else -> null
            }
        }
        val gamificationDao = proxy<GamificationDao> { _, _ -> null }
        return InsightCardGenerator(context, stats, GamificationRepository(gamificationDao, db))
    }

    @Test
    fun `forgotten favorite comes from all-time plays, not the period's own top tracks`() = runTest {
        val periodStart = TimeRange.THIS_MONTH.getStartTimestamp()
        val forgotten = track(9, "Champakali", plays = 40, first = periodStart - 200 * day, last = periodStart - 60 * day)
        val cards = generator(
            periodTracks = listOf(track(1, "Played this month", 30, periodStart - 300 * day, now)),
            allTimeTracks = listOf(track(1, "Played this month", 90, periodStart - 300 * day, now), forgotten),
        ).generateCards(TimeRange.THIS_MONTH)
        val card = cards.filterIsInstance<SpotlightCardData.ForgottenFavorite>().single()
        assertEquals("Champakali", card.songTitle)
        assertTrue(card.daysSinceLastPlay >= 60)
    }

    @Test
    fun `new obsession and top find use the period's top new artist`() = runTest {
        val periodStart = TimeRange.THIS_MONTH.getStartTimestamp()
        val cards = generator(
            firstListens = listOf(
                FirstListen("Fresh Find", periodStart + day, "artist"),
                FirstListen("Minor Find", periodStart + 2 * day, "artist"),
            ),
            playCounts = mapOf("Fresh Find" to 30, "Minor Find" to 4),
            discovery = DiscoveryStats(2, 12, 20, 0.2, 2.0, "Fresh Find", null),
        ).generateCards(TimeRange.THIS_MONTH)
        val obsession = cards.filterIsInstance<SpotlightCardData.NewObsession>().single()
        assertEquals("Fresh Find", obsession.artistName)
        assertEquals(15, obsession.percentOfListening) // 30 of 200 plays
        assertEquals("Fresh Find", cards.filterIsInstance<SpotlightCardData.Discovery>().single().topNewArtist)
    }

    @Test
    fun `share of listening never passes 100 percent`() = runTest {
        val periodStart = TimeRange.THIS_MONTH.getStartTimestamp()
        val cards = generator(
            firstListens = listOf(FirstListen("Fresh Find", periodStart + day, "artist")),
            playCounts = mapOf("Fresh Find" to 500),
            discovery = DiscoveryStats(1, 12, 20, 0.2, 2.0, "Fresh Find", null),
        ).generateCards(TimeRange.THIS_MONTH)
        assertEquals(100, cards.filterIsInstance<SpotlightCardData.NewObsession>().single().percentOfListening)
    }

    @Test
    fun `discovery is the share of songs played that were new`() = runTest {
        val cards = generator(discovery = DiscoveryStats(3, 12, 30, 0.2, 2.0, null, null)).generateCards(TimeRange.THIS_MONTH)
        val discovery = cards.filterIsInstance<SpotlightCardData.Discovery>().single()
        assertEquals(30, discovery.newContentPercentage) // 12 new of 40 songs played
        assertNull(discovery.topNewArtist)
    }

    @Test
    fun `all time has no new obsession, no discovery split and no forgotten favorite`() = runTest {
        val cards = generator(
            firstListens = listOf(FirstListen("Anyone", 1_000L, "artist")),
            playCounts = mapOf("Anyone" to 500),
        ).generateCards(TimeRange.ALL_TIME)
        assertTrue(cards.none { it is SpotlightCardData.NewObsession || it is SpotlightCardData.Discovery || it is SpotlightCardData.ForgottenFavorite })
    }

    @Test
    fun `day and night always add up to 100`() = runTest {
        val hourly = (0 until 24).map { HourlyDistribution(it, if (it in 6..17) 1 else 2, 60_000L) } // 12 day, 24 night plays
        val clock = generator(hourly = hourly).generateCards(TimeRange.THIS_MONTH).filterIsInstance<SpotlightCardData.CosmicClock>().single()
        assertEquals(100, clock.dayPercentage + clock.nightPercentage)
        assertEquals(33, clock.dayPercentage)
    }
}
