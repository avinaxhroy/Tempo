package me.avinas.tempo.ui.spotlight

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import me.avinas.tempo.data.analytics.AnalyticsTracker
import me.avinas.tempo.data.enrichment.ITunesEnrichmentService
import me.avinas.tempo.data.enrichment.SpotifyEnrichmentService
import me.avinas.tempo.data.lastfm.LastFmImportService
import me.avinas.tempo.data.local.AppDatabase
import me.avinas.tempo.data.local.dao.AlbumDao
import me.avinas.tempo.data.local.dao.ArtistAliasDao
import me.avinas.tempo.data.local.dao.ArtistDao
import me.avinas.tempo.data.local.dao.EnrichedMetadataDao
import me.avinas.tempo.data.local.dao.GamificationDao
import me.avinas.tempo.data.local.dao.LastFmImportMetadataDao
import me.avinas.tempo.data.local.dao.ListeningEventDao
import me.avinas.tempo.data.local.dao.ScrobbleArchiveDao
import me.avinas.tempo.data.local.dao.StatsDao
import me.avinas.tempo.data.local.dao.TrackDao
import me.avinas.tempo.data.local.dao.UserPreferencesDao
import me.avinas.tempo.data.local.entities.Badge
import me.avinas.tempo.data.local.entities.UserLevel
import me.avinas.tempo.data.local.entities.UserPreferences
import me.avinas.tempo.data.remote.lastfm.LastFmApi
import me.avinas.tempo.data.remote.lastfm.LastFmApiKeyStorage
import me.avinas.tempo.data.remote.spotify.SpotifyApi
import me.avinas.tempo.data.remote.spotify.SpotifyAuthManager
import me.avinas.tempo.data.repository.ArtistLinkingService
import me.avinas.tempo.data.repository.GamificationRepository
import me.avinas.tempo.data.repository.ListeningRepository
import me.avinas.tempo.data.repository.PreferencesRepository
import me.avinas.tempo.data.repository.RoomStatsRepository
import me.avinas.tempo.data.repository.StatsRepository
import me.avinas.tempo.data.repository.TrackRepository
import me.avinas.tempo.data.repository.TrackResolver
import me.avinas.tempo.data.spotify.SpotifyHistoryReconstructionService
import me.avinas.tempo.data.stats.AudioFeaturesStats
import me.avinas.tempo.data.stats.DayOfWeekDistribution
import me.avinas.tempo.data.stats.DiscoveryStats
import me.avinas.tempo.data.stats.HourlyDistribution
import me.avinas.tempo.data.stats.ListeningOverview
import me.avinas.tempo.data.stats.ListeningStreak
import me.avinas.tempo.data.stats.MoodRawData
import me.avinas.tempo.data.stats.PaginatedResult
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.data.stats.TopAlbum
import me.avinas.tempo.data.stats.TopArtist
import me.avinas.tempo.data.stats.TopGenre
import me.avinas.tempo.data.stats.TopTrack
import me.avinas.tempo.domain.insights.InsightGenerator
import me.avinas.tempo.ui.onboarding.dataStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class DynamicSpotlightStoryTest {

    private lateinit var context: Context
    private lateinit var appDatabase: AppDatabase

    @Before
    fun setUp() = runTest {
        context = ApplicationProvider.getApplicationContext()
        context.dataStore.edit { it.clear() }
        appDatabase = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        appDatabase.close()
    }

    private inline fun <reified T : Any> createProxy(
        crossinline handler: (methodName: String, args: Array<Any?>?) -> Any?
    ): T {
        return Proxy.newProxyInstance(
            T::class.java.classLoader,
            arrayOf(T::class.java),
        ) { _, method, args ->
            val custom = handler(method.name, args)
            if (custom != null) {
                custom
            } else {
                when (method.returnType) {
                    List::class.java -> emptyList<Any>()
                    Map::class.java -> emptyMap<Any, Any>()
                    Set::class.java -> emptySet<Any>()
                    Flow::class.java -> emptyFlow<Any>()
                    Int::class.javaPrimitiveType -> 0
                    Long::class.javaPrimitiveType -> 0L
                    Double::class.javaPrimitiveType -> 0.0
                    Float::class.javaPrimitiveType -> 0f
                    Boolean::class.javaPrimitiveType -> false
                    else -> null
                }
            }
        } as T
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> allocateInstance(clazz: Class<T>): T {
        val unsafeField = sun.misc.Unsafe::class.java.getDeclaredField("theUnsafe")
        unsafeField.isAccessible = true
        val unsafe = unsafeField.get(null) as sun.misc.Unsafe
        return unsafe.allocateInstance(clazz) as T
    }

    private fun buildStatsRepositoryProxy(
        overview: ListeningOverview = defaultOverview(),
        topTracks: List<TopTrack> = defaultTopTracks(),
        topArtists: List<TopArtist> = defaultTopArtists(),
        topAlbums: List<TopAlbum> = defaultTopAlbums(),
        topGenres: List<TopGenre> = listOf(TopGenre("Indie Rock", 50, 3_600_000L, 4)),
        hourlyDist: List<HourlyDistribution> = defaultHourlyDist(),
        dayOfWeekDist: List<DayOfWeekDistribution> = defaultDayOfWeekDist(),
        discoveryStats: DiscoveryStats = DiscoveryStats(12, 40, 20, 0.5, 2.5, "New Artist", "New Track"),
        streak: ListeningStreak = ListeningStreak(7, 14, null, null, null, 20),
        audioFeatures: AudioFeaturesStats? = defaultAudioFeatures(),
        earliestTimestamp: Long? = null,
    ): StatsRepository = createProxy { method, _ ->
        when (method) {
            "observeListeningOverview" -> MutableStateFlow(overview)
            "getListeningOverview" -> overview
            "getTopTracks" -> PaginatedResult(topTracks, topTracks.size, 0, topTracks.size, false)
            "getTopArtists" -> PaginatedResult(topArtists, topArtists.size, 0, topArtists.size, false)
            "getTopAlbums" -> PaginatedResult(topAlbums, topAlbums.size, 0, topAlbums.size, false)
            "getTopGenres" -> topGenres
            "getHourlyDistribution" -> hourlyDist
            "getDayOfWeekDistribution" -> dayOfWeekDist
            "getDiscoveryStats" -> discoveryStats
            "getListeningStreak" -> streak
            "getAudioFeaturesStats" -> audioFeatures
            "getEarliestDataTimestamp" -> earliestTimestamp
            "getArtistFirstListens" -> emptyList<me.avinas.tempo.data.stats.FirstListen>()
            "getArtistLoyalty" -> emptyList<me.avinas.tempo.data.stats.ArtistLoyalty>()
            "getArtistPlayCountsBatch" -> emptyMap<String, Int>()
            "getArtistImageUrlsBatch" -> emptyMap<String, String?>()
            "getDailyListening" -> emptyList<me.avinas.tempo.data.stats.DailyListening>()
            "getHistory" -> PaginatedResult(emptyList<me.avinas.tempo.data.local.dao.HistoryItem>(), 0, 0, 0, false)
            else -> null
        }
    }

    private fun buildGenerator(
        overview: ListeningOverview = defaultOverview(),
        topTracks: List<TopTrack> = defaultTopTracks(),
        topArtists: List<TopArtist> = defaultTopArtists(),
        topAlbums: List<TopAlbum> = defaultTopAlbums(),
        topGenres: List<TopGenre> = listOf(TopGenre("Indie Rock", 50, 3_600_000L, 4)),
        hourlyDist: List<HourlyDistribution> = defaultHourlyDist(),
        dayOfWeekDist: List<DayOfWeekDistribution> = defaultDayOfWeekDist(),
        discoveryStats: DiscoveryStats = DiscoveryStats(12, 40, 20, 0.5, 2.5, "New Artist", "New Track"),
        streak: ListeningStreak = ListeningStreak(7, 14, null, null, null, 20),
        audioFeatures: AudioFeaturesStats? = defaultAudioFeatures(),
        earliestTimestamp: Long? = null,
        userLevel: UserLevel = UserLevel(currentLevel = 12, totalXp = 2500L),
        badges: List<Badge> = emptyList(),
        uniqueArtists: Int = 60,
    ): InsightCardGenerator {
        val statsRepo = buildStatsRepositoryProxy(
            overview = overview,
            topTracks = topTracks,
            topArtists = topArtists,
            topAlbums = topAlbums,
            topGenres = topGenres,
            hourlyDist = hourlyDist,
            dayOfWeekDist = dayOfWeekDist,
            discoveryStats = discoveryStats,
            streak = streak,
            audioFeatures = audioFeatures,
            earliestTimestamp = earliestTimestamp,
        )
        val gamificationDao = createProxy<GamificationDao> { method, _ ->
            when (method) {
                "getUserLevel" -> userLevel
                "getAllBadges" -> badges
                "getUniqueArtistCount" -> uniqueArtists
                else -> null
            }
        }
        val gamificationRepo = GamificationRepository(
            gamificationDao = gamificationDao,
            appDatabase = appDatabase,
        )
        return InsightCardGenerator(context, statsRepo, gamificationRepo)
    }

    private fun defaultOverview(
        timeRange: TimeRange = TimeRange.THIS_YEAR,
        playCount: Int = 120,
        totalTimeMs: Long = 36_000_000L,
    ) = ListeningOverview(
        totalListeningTimeMs = totalTimeMs,
        totalPlayCount = playCount,
        uniqueTracksCount = 45,
        uniqueArtistsCount = 18,
        uniqueAlbumsCount = 12,
        averageSessionDurationMs = 1_800_000L,
        longestSessionMs = 5_400_000L,
        timeRange = timeRange,
    )

    private fun defaultTopTracks(): List<TopTrack> = listOf(
        TopTrack(1L, "Top Song", "Artist One", "Album One", null, 50, 9_000_000L, 1000L, 5000L, "https://itunes.apple.com/preview/top1.m4a"),
        TopTrack(2L, "Second Song", "Artist One", "Album One", null, 35, 6_000_000L, 1000L, 5000L, "https://itunes.apple.com/preview/top2.m4a"),
        TopTrack(3L, "Third Song", "Artist Two", "Album Two", null, 25, 4_500_000L, 1000L, 5000L, "https://itunes.apple.com/preview/top3.m4a"),
        TopTrack(4L, "Fourth Song", "Artist Three", "Album Three", null, 20, 3_600_000L, 1000L, 5000L, "https://itunes.apple.com/preview/top4.m4a"),
        TopTrack(5L, "Fifth Song", "Artist Four", "Album Four", null, 15, 2_700_000L, 1000L, 5000L, "https://itunes.apple.com/preview/top5.m4a"),
        TopTrack(6L, "Sixth Song", "Artist Five", "Album Five", null, 10, 1_800_000L, 1000L, 5000L, "https://itunes.apple.com/preview/top6.m4a"),
    )

    private fun defaultTopArtists(): List<TopArtist> = listOf(
        TopArtist(artist = "Artist One", playCount = 85, totalTimeMs = 15_000_000L, uniqueTracks = 4, firstPlayed = 1000L, lastPlayed = 5000L),
        TopArtist(artist = "Artist Two", playCount = 25, totalTimeMs = 4_500_000L, uniqueTracks = 2, firstPlayed = 1000L, lastPlayed = 5000L),
    )

    private fun defaultTopAlbums(): List<TopAlbum> = listOf(
        TopAlbum("Album One", "Artist One", null, 60, 10_000_000L, 3),
    )

    private fun defaultHourlyDist(): List<HourlyDistribution> = (0..23).map { h ->
        HourlyDistribution(hour = h, playCount = if (h == 21) 40 else 4, totalTimeMs = if (h == 21) 7_200_000L else 600_000L)
    }

    private fun defaultDayOfWeekDist(): List<DayOfWeekDistribution> = (1..7).map { d ->
        DayOfWeekDistribution(dayOfWeek = d, playCount = 15, totalTimeMs = 3_600_000L)
    }

    private fun defaultAudioFeatures() = AudioFeaturesStats(
        averageEnergy = 0.72f,
        averageDanceability = 0.68f,
        averageValence = 0.66f,
        averageTempo = 122f,
        averageAcousticness = 0.2f,
        averageInstrumentalness = 0.05f,
        averageSpeechiness = 0.05f,
        averageLoudness = -6f,
        tracksWithFeatures = 12,
        dominantMood = "Upbeat & Happy",
        energyTrend = "stable",
    )

    @Test
    fun `mergeOptionalIntoStory never drops slides when top_genres or top_artist is missing`() {
        val generator = buildGenerator()
        val permanentPages = mutableListOf<SpotlightStoryPage>(
            SpotlightStoryPage.ListeningMinutes(conversationalText = "m", totalMinutes = 200, year = 2026),
            SpotlightStoryPage.Personality(conversationalText = "p", personalityType = "Indie Spirit", description = "d"),
            SpotlightStoryPage.Conclusion(conversationalText = "c", totalMinutes = 200, personalityType = "Indie Spirit", topArtists = emptyList(), topSongs = emptyList(), topGenres = emptyList()),
        )
        val optional = listOf(
            SpotlightStoryPage.TopAlbum(conversationalText = "a", albumName = "Album", artistName = "Artist", albumArtUrl = null, playCount = 10, totalTimeMs = 600_000L, uniqueTracksPlayed = 3),
            SpotlightStoryPage.DiscoveryCount(conversationalText = "d", uniqueArtists = 10, uniqueTracks = 20, newArtistsThisPeriod = 5, timeRangeLabel = "this week"),
            SpotlightStoryPage.TimeOfDayVibes(conversationalText = "v", morningPercent = 20, afternoonPercent = 30, eveningPercent = 40, nightPercent = 10, dominantPeriod = "evening"),
            SpotlightStoryPage.AudioMood(conversationalText = "am", energyPercent = 70, valencePercent = 65, danceabilityPercent = 68, acousticnessPercent = 20, dominantMood = "Euphoric"),
        )

        generator.mergeOptionalIntoStory(permanentPages, optional)

        val ids = permanentPages.map { it.id }
        assertTrue("TopAlbum should be inserted even without top_artist", "top_album" in ids)
        assertTrue("DiscoveryCount should be inserted even without top_genres", "discovery_count" in ids)
        assertTrue("TimeOfDayVibes should be inserted even without top_genres", "time_of_day_vibes" in ids)
        assertTrue("AudioMood should be inserted even without top_genres", "audio_mood" in ids)
        assertEquals("conclusion", ids.last())
    }

    @Test
    fun `story seed stays identical across 3-day leeway and avoids ISO year collisions`() {
        val generator = buildGenerator()

        // Weekly: Sunday Nov 29, 2026 and Mon-Wed Nov 30..Dec 2, 2026 share the same period
        val sundaySeed = generator.computeStorySeed(TimeRange.THIS_WEEK, LocalDate.of(2026, 11, 29))
        val mondaySeed = generator.computeStorySeed(TimeRange.THIS_WEEK, LocalDate.of(2026, 11, 30))
        val tuesdaySeed = generator.computeStorySeed(TimeRange.THIS_WEEK, LocalDate.of(2026, 12, 1))
        val wednesdaySeed = generator.computeStorySeed(TimeRange.THIS_WEEK, LocalDate.of(2026, 12, 2))
        val nextSundaySeed = generator.computeStorySeed(TimeRange.THIS_WEEK, LocalDate.of(2026, 12, 6))
        assertEquals(sundaySeed, mondaySeed)
        assertEquals(sundaySeed, tuesdaySeed)
        assertEquals(sundaySeed, wednesdaySeed)
        assertNotEquals(sundaySeed, nextSundaySeed)

        // ISO year boundary: 2024-12-30 (Mon) with leeway is week 52 of 2024, must NOT collide with 2024-01-01
        val dec30Seed = generator.computeStorySeed(TimeRange.THIS_WEEK, LocalDate.of(2024, 12, 30))
        val jan1Seed = generator.computeStorySeed(TimeRange.THIS_WEEK, LocalDate.of(2024, 1, 1))
        val dec29Seed = generator.computeStorySeed(TimeRange.THIS_WEEK, LocalDate.of(2024, 12, 29))
        val jan1NextSeed = generator.computeStorySeed(TimeRange.THIS_WEEK, LocalDate.of(2025, 1, 1))
        assertNotEquals(dec30Seed, jan1Seed)
        assertEquals(dec29Seed, dec30Seed)
        assertEquals(dec29Seed, jan1NextSeed)

        // Monthly: Nov 30 and Dec 1..3 share November's seed; Dec 31 rolls over to December
        val nov30Seed = generator.computeStorySeed(TimeRange.THIS_MONTH, LocalDate.of(2026, 11, 30))
        val dec1Seed = generator.computeStorySeed(TimeRange.THIS_MONTH, LocalDate.of(2026, 12, 1))
        val dec3Seed = generator.computeStorySeed(TimeRange.THIS_MONTH, LocalDate.of(2026, 12, 3))
        val dec31Seed = generator.computeStorySeed(TimeRange.THIS_MONTH, LocalDate.of(2026, 12, 31))
        assertEquals(nov30Seed, dec1Seed)
        assertEquals(nov30Seed, dec3Seed)
        assertNotEquals(nov30Seed, dec31Seed)

        // ALL_TIME rotates across months and never collides with THIS_MONTH
        val allTimeJune = generator.computeStorySeed(TimeRange.ALL_TIME, LocalDate.of(2026, 6, 15))
        val allTimeJuly = generator.computeStorySeed(TimeRange.ALL_TIME, LocalDate.of(2026, 7, 15))
        val monthJune = generator.computeStorySeed(TimeRange.THIS_MONTH, LocalDate.of(2026, 6, 15))
        assertNotEquals(allTimeJune, allTimeJuly)
        assertNotEquals(allTimeJune, monthJune)
    }

    @Test
    fun `hidden streaks and disabled gamification do not shrink dynamic optional page count`() = runTest {
        val badges = listOf(
            Badge(badgeId = "plays_100", name = "Century", description = "100 plays", iconName = "star", category = "MILESTONE", isEarned = true, earnedAt = System.currentTimeMillis()),
        )
        // Seed last-seen level so LevelUp would trigger if gamification were enabled
        context.dataStore.edit {
            it[intPreferencesKey("spotlight_last_level")] = 5
            it[stringPreferencesKey("spotlight_last_title")] = "Newcomer"
        }
        val generator = buildGenerator(badges = badges)
        val permanentIds = setOf(
            "listening_minutes", "top_artist", "top_track_setup", "top_songs",
            "top_genres", "personality", "conclusion",
        )

        for (day in 1..10) {
            val pages = generator.generateStory(
                timeRange = TimeRange.THIS_MONTH,
                hideStreaks = true,
                isGamificationEnabled = false,
                now = LocalDate.of(2026, day, 15),
            )
            val ids = pages.map { it.id }
            assertFalse("listening_streak should be excluded", "listening_streak" in ids)
            assertFalse("badges_earned should be excluded", "badges_earned" in ids)
            assertFalse("level_up should be excluded", "level_up" in ids)
            assertFalse("title_earned should be excluded", "title_earned" in ids)

            val optionalCount = ids.count { it !in permanentIds }
            assertTrue("Expected 2..4 visible optional pages for month $day, got $optionalCount ($ids)", optionalCount in 2..4)
        }
    }

    @Test
    fun `assignPreviewUrlsDynamically protects #1 track from TopArtist and TopAlbum`() {
        val generator = buildGenerator()
        val top1 = TopTrack(1L, "Reveal Song", "Main Artist", "Top Album", null, 90, 9_000_000L, 1000L, 5000L, "https://itunes.apple.com/reveal.m4a")
        val artistAlt = TopTrack(2L, "Other Song By Main", "Main Artist", "Earlier Album", null, 50, 5_000_000L, 1000L, 5000L, "https://itunes.apple.com/alt.m4a")
        val albumTrack = TopTrack(3L, "Album Deep Cut", "Main Artist", "Top Album", null, 40, 4_000_000L, 1000L, 5000L, "https://itunes.apple.com/albumcut.m4a")
        val sameTitleDiffArtist = TopTrack(4L, "Reveal Song", "Other Artist", "Other Album", null, 30, 3_000_000L, 1000L, 5000L, "https://itunes.apple.com/other_same_title.m4a")
        val normalTrack = TopTrack(5L, "General Vibes", "Third Artist", "Third Album", null, 20, 2_000_000L, 1000L, 5000L, "https://itunes.apple.com/general.m4a")
        val blankUrlTrack = TopTrack(6L, "Blank Preview", "Main Artist", "Top Album", null, 80, 8_000_000L, 1000L, 5000L, "   ")

        val pool = listOf(blankUrlTrack, top1, artistAlt, albumTrack, sameTitleDiffArtist, normalTrack)
        val pages = mutableListOf<SpotlightStoryPage>(
            SpotlightStoryPage.ListeningMinutes(conversationalText = "m", totalMinutes = 500, year = 2026),
            SpotlightStoryPage.TopArtist(conversationalText = "a", topArtistName = "Main Artist", topArtistImageUrl = null, topArtistPercentage = 40, topArtists = emptyList()),
            SpotlightStoryPage.TopAlbum(conversationalText = "al", albumName = "Top Album", artistName = "Main Artist", albumArtUrl = null, playCount = 40, totalTimeMs = 4_000_000L, uniqueTracksPlayed = 2),
            SpotlightStoryPage.TopTrackSetup(conversationalText = "ts", topSongTitle = "Reveal Song", topSongArtist = "Main Artist", topSongImageUrl = null, timeRange = TimeRange.THIS_YEAR, previewUrl = null),
            SpotlightStoryPage.TopSongs(conversationalText = "s", topSongTitle = "Reveal Song", topSongArtist = "Main Artist", topSongImageUrl = null, playCount = 90, topSongs = emptyList(), previewUrl = null),
            SpotlightStoryPage.TopGenres(conversationalText = "g", topGenre = "Rock", topGenrePercentage = 50, genres = emptyList()),
            SpotlightStoryPage.Personality(conversationalText = "p", personalityType = "Rock Star", description = "d"),
            SpotlightStoryPage.Conclusion(conversationalText = "c", totalMinutes = 500, personalityType = "Rock Star", topArtists = emptyList(), topSongs = emptyList(), topGenres = emptyList()),
        )

        generator.assignPreviewUrlsDynamically(pages, pool, top1, pool)

        val byId = pages.associateBy { it.id }
        assertEquals("https://itunes.apple.com/reveal.m4a", byId["top_track_setup"]?.previewUrl)
        assertEquals("https://itunes.apple.com/reveal.m4a", byId["top_songs"]?.previewUrl)
        assertNotEquals("TopArtist must not spoil #1 reveal", "https://itunes.apple.com/reveal.m4a", byId["top_artist"]?.previewUrl)
        assertEquals("https://itunes.apple.com/alt.m4a", byId["top_artist"]?.previewUrl)
        assertEquals("TopAlbum should prefer a non-#1 track from that album", "https://itunes.apple.com/albumcut.m4a", byId["top_album"]?.previewUrl)
        assertNotEquals("Normal slides must not play reveal track", "https://itunes.apple.com/reveal.m4a", byId["listening_minutes"]?.previewUrl)
        assertNotEquals("Normal runs split by special slides should not share a restarted song", byId["listening_minutes"]?.previewUrl, byId["top_genres"]?.previewUrl)
        // Same-title track by different artist must remain eligible in generalPool
        val usedNormalUrls = listOfNotNull(byId["listening_minutes"]?.previewUrl, byId["top_genres"]?.previewUrl, byId["conclusion"]?.previewUrl)
        assertTrue("Same-title track from another artist should stay in generalPool", "https://itunes.apple.com/other_same_title.m4a" in usedNormalUrls)
    }

    @Test
    fun `TopAlbum and TopArtist do not fall back to reveal track when general pool has other tracks`() {
        val generator = buildGenerator()
        val top1 = TopTrack(1L, "Reveal Song", "Solo Artist", "Solo Album", null, 90, 9_000_000L, 1000L, 5000L, "https://itunes.apple.com/reveal.m4a")
        val otherArtistTrack = TopTrack(2L, "Backup Song", "Other Artist", "Other Album", null, 20, 2_000_000L, 1000L, 5000L, "https://itunes.apple.com/backup.m4a")
        val pool = listOf(top1, otherArtistTrack)

        val pages = mutableListOf<SpotlightStoryPage>(
            SpotlightStoryPage.TopArtist(conversationalText = "a", topArtistName = "Solo Artist", topArtistImageUrl = null, topArtistPercentage = 70, topArtists = emptyList()),
            SpotlightStoryPage.TopAlbum(conversationalText = "al", albumName = "Solo Album", artistName = "Solo Artist", albumArtUrl = null, playCount = 90, totalTimeMs = 9_000_000L, uniqueTracksPlayed = 2),
            SpotlightStoryPage.TopTrackSetup(conversationalText = "ts", topSongTitle = "Reveal Song", topSongArtist = "Solo Artist", topSongImageUrl = null, timeRange = TimeRange.THIS_YEAR, previewUrl = null),
            SpotlightStoryPage.TopSongs(conversationalText = "s", topSongTitle = "Reveal Song", topSongArtist = "Solo Artist", topSongImageUrl = null, playCount = 90, topSongs = emptyList(), previewUrl = null),
        )

        generator.assignPreviewUrlsDynamically(pages, pool, top1, pool)

        val byId = pages.associateBy { it.id }
        assertNotEquals("TopArtist should use backup song instead of #1 reveal", "https://itunes.apple.com/reveal.m4a", byId["top_artist"]?.previewUrl)
        assertNotEquals("TopAlbum should use backup song instead of #1 reveal", "https://itunes.apple.com/reveal.m4a", byId["top_album"]?.previewUrl)
        assertEquals("https://itunes.apple.com/reveal.m4a", byId["top_track_setup"]?.previewUrl)
    }

    @Test
    fun `WeekdayVsWeekend computes true daily averages over multi-week periods`() = runTest {
        var found: SpotlightStoryPage.WeekdayVsWeekend? = null
        for (year in 2020..2040) {
            val now = LocalDate.of(year, 12, 1)
            val counts = countDaysByDayOfWeek(LocalDate.of(year, 1, 1), now)
            val weekdayDays = (1..5).sumOf { counts[it] }
            val weekendDays = (6..7).sumOf { counts[it] }
            val dist = (1..7).map { d ->
                val minsPerDay = if (d in 1..5) 60L else 30L
                DayOfWeekDistribution(
                    dayOfWeek = d,
                    playCount = counts[d] * 10,
                    totalTimeMs = counts[d] * minsPerDay * 60_000L,
                )
            }
            val generator = buildGenerator(
                dayOfWeekDist = dist,
                earliestTimestamp = LocalDateTime.of(year - 1, 6, 1, 0, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
            )
            val pages = generator.generateStory(
                timeRange = TimeRange.THIS_YEAR,
                hideStreaks = true,
                isGamificationEnabled = false,
                now = now,
            )
            found = pages.filterIsInstance<SpotlightStoryPage.WeekdayVsWeekend>().firstOrNull()
            if (found != null) {
                val totalWeekdayMins = (1..5).sumOf { counts[it] * 60L }
                val totalWeekendMins = (6..7).sumOf { counts[it] * 30L }
                assertTrue(weekdayDays > 200 && weekendDays > 80)
                assertEquals((totalWeekdayMins / weekdayDays).toInt(), found.weekdayAvgMinutes)
                assertEquals((totalWeekendMins / weekendDays).toInt(), found.weekendAvgMinutes)
                assertTrue("Expected realistic single-day avg (<200 min/day), got ${found.weekdayAvgMinutes}", found.weekdayAvgMinutes < 200)
                assertEquals("weekday", found.dominantSide)
                break
            }
        }
        assertNotNull("Expected WeekdayVsWeekend to be selected in at least one test seed", found)
    }

    @Test
    fun `BadgesEarned marks only badges earned in the current period as NEW`() = runTest {
        val now = LocalDate.of(2022, 12, 1)
        val zone = ZoneId.systemDefault()
        val recentEarnedAt = LocalDateTime.of(2022, 12, 1, 10, 0).atZone(zone).toInstant().toEpochMilli()
        val oldEarnedAt = LocalDateTime.of(2020, 5, 1, 10, 0).atZone(zone).toInstant().toEpochMilli()

        val badges = listOf(
            Badge(badgeId = "plays_100", name = "Recent", description = "Earned this year", iconName = "star", category = "MILESTONE", isEarned = true, earnedAt = recentEarnedAt),
            Badge(badgeId = "first_play", name = "Old", description = "Earned long ago", iconName = "star", category = "MILESTONE", isEarned = true, earnedAt = oldEarnedAt),
        )
        val generator = buildGenerator(
            badges = badges,
            // Reduce optional pool so BadgesEarned is guaranteed in 2..4 picks
            topAlbums = emptyList(),
            hourlyDist = emptyList(),
            dayOfWeekDist = emptyList(),
            audioFeatures = null,
            discoveryStats = DiscoveryStats(0, 0, 0, 0.0, 0.0, null, null),
            overview = defaultOverview(playCount = 50, totalTimeMs = 5_000_000L).copy(uniqueArtistsCount = 0, uniqueTracksCount = 0),
        )

        val pages = generator.generateStory(
            timeRange = TimeRange.THIS_YEAR,
            hideStreaks = true,
            isGamificationEnabled = true,
            now = now,
        )
        val badgePage = pages.filterIsInstance<SpotlightStoryPage.BadgesEarned>().firstOrNull()
        assertNotNull("BadgesEarned should be present when it is in the small optional pool", badgePage)
        val entriesByName = badgePage!!.badges.associateBy { it.name }
        assertEquals(true, entriesByName["Recent"]?.isNewThisPeriod)
        assertEquals(false, entriesByName["Old"]?.isNewThisPeriod)
    }

    @Test
    fun `RoomStatsRepository getAudioFeaturesStats computes tag-based mood aggregates`() = runTest {
        val rawMood = listOf(
            MoodRawData(json = null, tags = "happy|||upbeat", genres = "pop"),
            MoodRawData(json = null, tags = "energetic|||dance", genres = "electronic"),
            MoodRawData(json = null, tags = "cheerful|||party", genres = "pop"),
        )
        val statsDao = createProxy<StatsDao> { method, _ ->
            when (method) {
                "getMoodRawData" -> rawMood
                else -> null
            }
        }
        val repo = RoomStatsRepository(
            statsDao = statsDao,
            listeningEventDao = createProxy<ListeningEventDao> { _, _ -> null },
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

        val stats = repo.getAudioFeaturesStats(TimeRange.THIS_YEAR, withLeeway = true)
        assertNotNull("Expected non-null AudioFeaturesStats from tag/JSON mood aggregates", stats)
        assertEquals(3, stats!!.tracksWithFeatures)
        assertTrue(stats.averageEnergy > 0f)
        assertTrue(stats.averageValence > 0f)
    }

    @Test
    fun `empty listening overview produces empty story list`() = runTest {
        val generator = buildGenerator(
            overview = defaultOverview(playCount = 0, totalTimeMs = 0L).copy(uniqueArtistsCount = 0, uniqueTracksCount = 0),
            topTracks = emptyList(),
            topArtists = emptyList(),
            topAlbums = emptyList(),
            topGenres = emptyList(),
            hourlyDist = emptyList(),
            dayOfWeekDist = emptyList(),
        )

        val pages = generator.generateStory(TimeRange.THIS_WEEK)
        assertTrue("Expected empty story when overview has 0 plays and 0 ms", pages.isEmpty())
    }

    @Test
    fun `milestones are not marked seen during generateStory and only update on explicit mark`() = runTest {
        val generator = buildGenerator(
            userLevel = UserLevel(currentLevel = 25, totalXp = 9000L),
            uniqueArtists = 150,
        )
        generator.generateStory(
            timeRange = TimeRange.THIS_YEAR,
            hideStreaks = true,
            isGamificationEnabled = true,
            now = LocalDate.of(2022, 12, 1),
        )
        val afterGenerate = context.dataStore.data.first()
        assertEquals(null, afterGenerate[intPreferencesKey("spotlight_last_level")])
        assertEquals(null, afterGenerate[stringPreferencesKey("spotlight_last_title")])

        generator.markStoryMilestonesSeen()
        val updatedData = context.dataStore.data.first()
        assertEquals(25, updatedData[intPreferencesKey("spotlight_last_level")])
        assertEquals("Music Enthusiast", updatedData[stringPreferencesKey("spotlight_last_title")])
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `SpotlightViewModel sets storyLoading on visibility toggle and guards markMilestones`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val viewModelStore = ViewModelStore()
        try {
            val prefsFlow = MutableStateFlow<UserPreferences?>(
                UserPreferences(hideStreaks = true, isGamificationEnabled = false)
            )
            val prefsRepo = createProxy<PreferencesRepository> { method, _ ->
                if (method == "preferences") prefsFlow else null
            }
            val spotifyRecon = SpotifyHistoryReconstructionService(
                spotifyApi = createProxy<SpotifyApi> { _, _ -> null },
                authManager = allocateInstance(SpotifyAuthManager::class.java),
                artistDao = createProxy<ArtistDao> { _, _ -> null },
                trackRepository = createProxy<TrackRepository> { _, _ -> null },
                trackResolver = allocateInstance(TrackResolver::class.java),
                artistLinkingService = allocateInstance(ArtistLinkingService::class.java),
                enrichedMetadataDao = createProxy<EnrichedMetadataDao> { _, _ -> null },
                listeningEventDao = createProxy<ListeningEventDao> { _, _ -> null },
            )
            val statsRepo = buildStatsRepositoryProxy(overview = defaultOverview(timeRange = TimeRange.THIS_MONTH))
            val lastFmService = LastFmImportService(
                context = context,
                lastFmApi = createProxy<LastFmApi> { _, _ -> null },
                apiKeyStorage = LastFmApiKeyStorage.forTesting(
                    context.getSharedPreferences("spotlight_lastfm_test", Context.MODE_PRIVATE),
                ),
                trackRepository = createProxy<TrackRepository> { _, _ -> null },
                trackResolver = allocateInstance(TrackResolver::class.java),
                listeningRepository = createProxy<ListeningRepository> { _, _ -> null },
                artistLinkingService = allocateInstance(ArtistLinkingService::class.java),
                enrichedMetadataDao = createProxy<EnrichedMetadataDao> { _, _ -> null },
                userPreferencesDao = createProxy<UserPreferencesDao> { _, _ -> null },
                importMetadataDao = createProxy<LastFmImportMetadataDao> { _, _ -> null },
                scrobbleArchiveDao = createProxy<ScrobbleArchiveDao> { _, _ -> null },
                listeningEventDao = createProxy<ListeningEventDao> { _, _ -> null },
                appDatabase = appDatabase,
                statsRepository = statsRepo,
            )
            val gamificationDao = createProxy<GamificationDao> { method, _ ->
                when (method) {
                    "getUserLevel" -> UserLevel(currentLevel = 25, totalXp = 9000L)
                    "getAllBadges" -> listOf(
                        Badge(badgeId = "plays_100", name = "Century", description = "100 plays", iconName = "star", category = "MILESTONE", isEarned = true, earnedAt = 1_000L)
                    )
                    "getUniqueArtistCount" -> 150
                    else -> null
                }
            }
            val generator = InsightCardGenerator(
                context = context,
                repository = statsRepo,
                gamificationRepository = GamificationRepository(gamificationDao, appDatabase),
            )
            val vm = SpotlightViewModel(
                cardGenerator = generator,
                statsRepository = statsRepo,
                imageLoader = ImageLoader.Builder(context).build(),
                preferencesRepository = prefsRepo,
                spotifyReconstructionService = spotifyRecon,
                lastFmImportService = lastFmService,
                tracker = createProxy<AnalyticsTracker> { _, _ -> null },
                context = context,
            )
            viewModelStore.put("spotlight_vm", vm)

            advanceTimeBy(300)
            advanceUntilIdle()
            assertFalse(vm.uiState.value.storyLoading)
            assertTrue("Expected generated story pages", vm.uiState.value.storyPages.isNotEmpty())
            val initialIds = vm.uiState.value.storyPages.map { it.id }
            assertFalse("listening_streak should be excluded initially", "listening_streak" in initialIds)
            assertFalse("badges_earned should be excluded initially", "badges_earned" in initialIds)

            // Opening story with gamification disabled must not persist milestones
            vm.trackStoryOpened(markMilestones = false)
            advanceUntilIdle()
            assertEquals(null, context.dataStore.data.first()[intPreferencesKey("spotlight_last_level")])

            // Switching visibility settings emits storyLoading=true while regenerating
            val loadingHistory = mutableListOf<Boolean>()
            val collectorJob = launch(UnconfinedTestDispatcher(testScheduler)) {
                vm.uiState.map { it.storyLoading }.distinctUntilChanged().collect { loadingHistory.add(it) }
            }
            try {
                prefsFlow.value = UserPreferences(hideStreaks = false, isGamificationEnabled = true)
                advanceUntilIdle()
                withContext(Dispatchers.Default) {
                    withTimeout(5_000) {
                        while (vm.uiState.value.storyLoading) {
                            advanceUntilIdle()
                            delay(10)
                        }
                    }
                }
            } finally {
                collectorJob.cancel()
            }
            assertEquals(listOf(false, true, false), loadingHistory)
            assertFalse(vm.uiState.value.storyLoading)
            assertTrue(vm.uiState.value.isGamificationEnabled)
            assertFalse(vm.uiState.value.hideStreaks)
            assertTrue("Expected regenerated story pages", vm.uiState.value.storyPages.isNotEmpty())

            vm.trackStoryOpened(markMilestones = true)
            advanceUntilIdle()
            val savedLevel = withContext(Dispatchers.Default) {
                withTimeout(5_000) {
                    var level: Int? = null
                    while (level == null) {
                        level = context.dataStore.data.first()[intPreferencesKey("spotlight_last_level")]
                        if (level == null) delay(10)
                    }
                    level
                }
            }
            assertEquals(25, savedLevel)
        } finally {
            viewModelStore.clear()
            Dispatchers.resetMain()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `SpotlightAudioController handles muted fadeOutAndStop race and ramp cancellation cleanly`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val controller = SpotlightAudioController(context = context, scope = this)
        var errorCount = 0
        controller.onPlaybackError = { errorCount++ }

        try {
            controller.playHighlight("https://example.com/a.m4a")
            // Cancel an active ramp via pause() — must not throw or trigger error callback
            controller.pause()
            advanceUntilIdle()
            assertEquals(0, errorCount)

            // Start fadeOutAndStop, then immediately mute and start a new track before 500ms elapses
            controller.playHighlight("https://example.com/b.m4a")
            controller.fadeOutAndStop()
            controller.toggleMute()
            controller.preloadNext("https://example.com/c.m4a")
            controller.playHighlight("https://example.com/c.m4a")
            advanceTimeBy(600)
            advanceUntilIdle()

            // Verify the new track was NOT killed by the stale fadeOutAndStop coroutine
            assertTrue(controller.isMuted.value)
            assertEquals(0, errorCount)
            // Calling resume() only works if isPlayingState remained true
            controller.resume()
            assertEquals(0, errorCount)
        } finally {
            controller.release()
        }
    }

    @Test
    fun `AudioMood and DiscoveryCount still render in generateStory even when topGenres is empty`() = runTest {
        val generator = buildGenerator(
            topGenres = emptyList(),
            topAlbums = emptyList(),
            dayOfWeekDist = emptyList(),
            hourlyDist = emptyList(),
        )
        val pages = generator.generateStory(
            timeRange = TimeRange.THIS_YEAR,
            hideStreaks = true,
            isGamificationEnabled = false,
            now = LocalDate.of(2026, 12, 1),
        )
        val ids = pages.map { it.id }
        assertFalse("top_genres should be absent", "top_genres" in ids)
        assertTrue("discovery_count should be present despite missing top_genres", "discovery_count" in ids)
        assertTrue("audio_mood should be present despite missing top_genres", "audio_mood" in ids)
    }
}
