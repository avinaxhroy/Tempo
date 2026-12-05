package me.avinas.tempo.data.stats

import kotlinx.coroutines.test.runTest
import me.avinas.tempo.data.enrichment.ITunesEnrichmentService
import me.avinas.tempo.data.enrichment.SpotifyEnrichmentService
import me.avinas.tempo.data.local.dao.AlbumDao
import me.avinas.tempo.data.local.dao.ArtistAliasDao
import me.avinas.tempo.data.local.dao.ArtistDao
import me.avinas.tempo.data.local.dao.EnrichedMetadataDao
import me.avinas.tempo.data.local.dao.ListeningEventDao
import me.avinas.tempo.data.local.dao.StatsDao
import me.avinas.tempo.data.local.dao.TrackDao
import me.avinas.tempo.data.local.dao.UserPreferencesDao
import me.avinas.tempo.data.local.entities.UserPreferences
import me.avinas.tempo.data.repository.RoomStatsRepository
import me.avinas.tempo.data.repository.computeComparisonBounds
import me.avinas.tempo.data.repository.computeSessionStats
import me.avinas.tempo.domain.insights.InsightGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy
import java.time.LocalDateTime
import java.time.ZoneId

class TodayStatsLogicTest {

    private inline fun <reified T : Any> createProxy(crossinline handler: (methodName: String, args: Array<Any?>?) -> Any?): T =
        Proxy.newProxyInstance(
            T::class.java.classLoader,
            arrayOf(T::class.java),
        ) { _, method, args ->
            val custom = handler(method.name, args)
            when {
                custom != null -> custom
                method.returnType == List::class.java -> emptyList<Any>()
                method.returnType == Int::class.javaPrimitiveType -> 0
                method.returnType == Long::class.javaPrimitiveType -> 0L
                else -> null
            }
        } as T

    private fun <T> allocateInstance(clazz: Class<T>): T {
        val unsafeField = sun.misc.Unsafe::class.java.getDeclaredField("theUnsafe")
        unsafeField.isAccessible = true
        val unsafe = unsafeField.get(null) as sun.misc.Unsafe
        @Suppress("UNCHECKED_CAST")
        return unsafe.allocateInstance(clazz) as T
    }

    @Test
    fun `computeSessionStats returns zeroes when points are empty`() {
        val stats = computeSessionStats(emptyList())
        assertEquals(0L, stats.averageSessionMs)
        assertEquals(0L, stats.longestSessionMs)
    }

    @Test
    fun `computeSessionStats splits sessions on gaps over 20 minutes and averages them`() {
        val t0 = 1_700_000_000_000L
        val min = 60_000L
        val points = listOf(
            // Session 1: 10m wall-clock (starts at 0m, ends at 10m)
            SessionPoint(timestamp = t0, playDuration = 3 * min),
            SessionPoint(timestamp = t0 + 7 * min, playDuration = 3 * min),
            // 30m gap -> new session
            // Session 2: 30m wall-clock (starts at 40m, ends at 70m)
            SessionPoint(timestamp = t0 + 40 * min, playDuration = 4 * min),
            SessionPoint(timestamp = t0 + 55 * min, playDuration = 5 * min),
            SessionPoint(timestamp = t0 + 66 * min, playDuration = 4 * min),
        )

        val stats = computeSessionStats(points)
        assertEquals(20 * min, stats.averageSessionMs)
        assertEquals(30 * min, stats.longestSessionMs)
    }

    @Test
    fun `computeComparisonBounds for TODAY compares midnight-to-now against same hours yesterday`() {
        val zone = ZoneId.of("Asia/Kolkata")
        val now = LocalDateTime.of(2026, 12, 5, 9, 30, 0)

        val bounds = computeComparisonBounds(
            timeRange = TimeRange.TODAY,
            now = now,
            zone = zone,
            withLeeway = false,
        )

        val expectedCurrentStart = LocalDateTime.of(2026, 12, 5, 0, 0, 0).atZone(zone).toInstant().toEpochMilli()
        val expectedCurrentEnd = now.atZone(zone).toInstant().toEpochMilli()
        val expectedPrevStart = LocalDateTime.of(2026, 12, 4, 0, 0, 0).atZone(zone).toInstant().toEpochMilli()
        val expectedPrevEnd = LocalDateTime.of(2026, 12, 4, 9, 30, 0).atZone(zone).toInstant().toEpochMilli()

        assertEquals(expectedCurrentStart, bounds.currentStart)
        assertEquals(expectedCurrentEnd, bounds.currentEnd)
        assertEquals(expectedPrevStart, bounds.previousStart)
        assertEquals(expectedPrevEnd, bounds.previousEnd)
    }

    @Test
    fun `getListeningOverview uses true average session duration instead of total time divided by active days`() = runTest {
        val min = 60_000L
        val t0 = System.currentTimeMillis() - 60 * min
        val sessionPoints = listOf(
            SessionPoint(timestamp = t0, playDuration = 3 * min),
            SessionPoint(timestamp = t0 + 7 * min, playDuration = 3 * min), // 10m session
            SessionPoint(timestamp = t0 + 35 * min, playDuration = 20 * min), // 20m session
        )
        val combined = CombinedBasicStats(
            totalTimeMs = 26 * min,
            playCount = 3,
            uniqueTracks = 3,
            uniqueArtists = 2,
            uniqueAlbums = 1,
        )

        val repo = RoomStatsRepository(
            statsDao = createProxy<StatsDao> { method, _ ->
                when (method) {
                    "getCombinedBasicStatsFiltered" -> combined
                    "getActiveDaysCount" -> 1
                    else -> null
                }
            },
            listeningEventDao = createProxy<ListeningEventDao> { method, _ ->
                when (method) {
                    "getSessionPointsInRange", "getSessionPointsInRangeFiltered" -> sessionPoints
                    else -> null
                }
            },
            trackDao = createProxy<TrackDao> { _, _ -> null },
            artistDao = createProxy<ArtistDao> { _, _ -> null },
            insightGenerator = InsightGenerator(),
            albumDao = createProxy<AlbumDao> { _, _ -> null },
            enrichedMetadataDao = createProxy<EnrichedMetadataDao> { _, _ -> null },
            spotifyEnrichmentService = allocateInstance(SpotifyEnrichmentService::class.java),
            iTunesEnrichmentService = allocateInstance(ITunesEnrichmentService::class.java),
            userPreferencesDao = createProxy<UserPreferencesDao> { method, _ ->
                if (method == "getSync") UserPreferences() else null
            },
            artistAliasDao = createProxy<ArtistAliasDao> { _, _ -> null },
        )

        val overview = repo.getListeningOverview(TimeRange.TODAY, withLeeway = false)
        assertEquals(15 * min, overview.averageSessionDurationMs)
        assertEquals(20 * min, overview.longestSessionMs)
    }

    @Test
    fun `getPeriodComparison uses filtered stats when podcast filter is enabled`() = runTest {
        var filteredCalls = 0
        var unfilteredCalls = 0
        val curFiltered = CombinedBasicStats(totalTimeMs = 1_200_000L, playCount = 4, uniqueTracks = 3, uniqueArtists = 2, uniqueAlbums = 1)
        val prevFiltered = CombinedBasicStats(totalTimeMs = 600_000L, playCount = 2, uniqueTracks = 2, uniqueArtists = 1, uniqueAlbums = 1)

        val repo = RoomStatsRepository(
            statsDao = createProxy<StatsDao> { method, _ ->
                when (method) {
                    "getCombinedBasicStatsFiltered" -> {
                        filteredCalls++
                        if (filteredCalls == 1) curFiltered else prevFiltered
                    }
                    "getTotalPlayCount", "getTotalListeningTime" -> {
                        unfilteredCalls++
                        0
                    }
                    else -> null
                }
            },
            listeningEventDao = createProxy<ListeningEventDao> { _, _ -> null },
            trackDao = createProxy<TrackDao> { _, _ -> null },
            artistDao = createProxy<ArtistDao> { _, _ -> null },
            insightGenerator = InsightGenerator(),
            albumDao = createProxy<AlbumDao> { _, _ -> null },
            enrichedMetadataDao = createProxy<EnrichedMetadataDao> { _, _ -> null },
            spotifyEnrichmentService = allocateInstance(SpotifyEnrichmentService::class.java),
            iTunesEnrichmentService = allocateInstance(ITunesEnrichmentService::class.java),
            userPreferencesDao = createProxy<UserPreferencesDao> { method, _ ->
                if (method == "getSync") UserPreferences(filterPodcasts = true, filterAudiobooks = false) else null
            },
            artistAliasDao = createProxy<ArtistAliasDao> { _, _ -> null },
        )

        val comparison = repo.getPeriodComparison(TimeRange.TODAY, withLeeway = false)
        assertEquals(2, filteredCalls)
        assertEquals(0, unfilteredCalls)
        assertEquals(1_200_000L, comparison.currentPeriodTimeMs)
        assertEquals(600_000L, comparison.previousPeriodTimeMs)
        assertEquals(100.0, comparison.timeChangePercent, 0.01)
    }
}
