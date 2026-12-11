package me.avinas.tempo.ui.design

import me.avinas.tempo.data.stats.HourlyDistribution
import me.avinas.tempo.data.stats.InsightCardData
import me.avinas.tempo.data.stats.InsightPayload
import me.avinas.tempo.data.stats.InsightType
import me.avinas.tempo.data.stats.ListeningOverview
import me.avinas.tempo.data.stats.PeriodComparison
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.data.stats.TopArtist
import me.avinas.tempo.data.stats.TopTrack

/** Shared fake data for the Liner Notes screenshot tests. No artwork: tests run offline. */
object LinerFixtures {
    fun track(id: Long, title: String, artist: String, plays: Int, minutes: Long) =
        TopTrack(trackId = id, title = title, artist = artist, album = null, albumArtUrl = null, playCount = plays, totalTimeMs = minutes * 60_000, firstPlayed = 0, lastPlayed = 0)

    val tracks = listOf(
        track(1, "80's Ke Songs", "Karma & Deep Kalsi", 61, 133),
        track(2, "Boom Shaka", "KR\$NA, Dhanda Nyoliwala", 41, 150),
        track(3, "Champakali", "Arpit Bala, Natiq", 33, 116),
        track(4, "Caramel Tax", "Dizlaw, Calm", 29, 94),
        track(5, "WDTBU", "Karma, Uptown Slick", 27, 128),
        track(6, "LOVE CITY", "MC Insane", 25, 122),
    )

    val artist = TopArtist(artistId = 7, artist = "Seedhe Maut", playCount = 596, totalTimeMs = 40 * 3_600_000L, uniqueTracks = 80, firstPlayed = 0, lastPlayed = 0)

    fun overview(range: TimeRange, ms: Long, plays: Int) = ListeningOverview(ms, plays, 120, 40, 30, 1_800_000, 7_200_000, range)

    val comparison = PeriodComparison(310, 280, 0, 0, 10.7, 12.4, "up")

    val hourly = (0 until 24).map { h -> HourlyDistribution(h, if (h in 8..23) (h - 6) * 2 else 0, (if (h in 8..23) (h - 6) * 240_000L else 0L) * if (h == 23) 2 else 1) }

    val insights = listOf(
        InsightCardData("Night owl", "You listen most around 11 PM, after the city goes quiet.", type = InsightType.PEAK_TIME, payload = InsightPayload.PeakTimeData(23, hourly)),
        InsightCardData("Discovery", "14 new artists this week, up from 9 last week.", type = InsightType.DISCOVERY, payload = InsightPayload.DiscoveryData(14, emptyList())),
        InsightCardData("On repeat", "You played Champakali 33 times, 11 of them on Friday.", type = InsightType.BINGE, payload = InsightPayload.BingeData("Arpit Bala", 33, 0)),
    )
}
