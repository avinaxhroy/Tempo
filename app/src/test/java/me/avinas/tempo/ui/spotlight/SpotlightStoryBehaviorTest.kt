package me.avinas.tempo.ui.spotlight

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import coil3.ColorImage
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.test.FakeImageLoaderEngine
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.ui.theme.LevelTier
import me.avinas.tempo.ui.theme.TempoTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.max
import kotlin.math.min

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xxhdpi", application = android.app.Application::class)
class SpotlightStoryBehaviorTest {

    @get:Rule
    val compose = createComposeRule()

    @Before
    fun fakeArt() {
        val engine = FakeImageLoaderEngine.Builder()
            .default(ColorImage(0xFF334155.toInt()))
            .build()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        SingletonImageLoader.setSafe {
            ImageLoader.Builder(context).components { add(engine) }.build()
        }
    }

    private fun contrastRatio(fg: Color, bg: Color): Double {
        val l1 = fg.luminance().toDouble() + 0.05
        val l2 = bg.luminance().toDouble() + 0.05
        return max(l1, l2) / min(l1, l2)
    }

    private fun firstBounds(text: String): Rect {
        val nodes = compose.onAllNodesWithText(text).fetchSemanticsNodes()
        assertTrue("Expected text node '$text'", nodes.isNotEmpty())
        return nodes.first().boundsInRoot
    }

    @Test
    fun `filterVisibleStoryPages respects hideStreaks and isGamificationEnabled`() {
        val pages = listOf(
            SpotlightStoryPage.ListeningMinutes(conversationalText = "m", totalMinutes = 100, year = 2026),
            SpotlightStoryPage.ListeningStreak(conversationalText = "s", currentStreakDays = 5, longestStreakDays = 8, totalActiveDays = 20),
            SpotlightStoryPage.TopArtist(conversationalText = "a", topArtistName = "Mitski", topArtistImageUrl = null, topArtistPercentage = 20, topArtists = emptyList()),
            SpotlightStoryPage.BadgesEarned(conversationalText = "b", badges = emptyList(), totalEarned = 1, totalPossible = 10),
            SpotlightStoryPage.LevelUp(conversationalText = "l", currentLevel = 5, currentTitle = "Fan", totalXp = 1000, xpForNextLevel = 1500, levelProgress = 0.5f, xpEarnedThisPeriod = 100),
            SpotlightStoryPage.TitleEarned(conversationalText = "t", newTitle = "Fan", previousTitle = "Newcomer", currentLevel = 10, uniqueArtists = 50),
            SpotlightStoryPage.Conclusion(conversationalText = "c", totalMinutes = 100, personalityType = "Melophile", topArtists = emptyList(), topSongs = emptyList(), topGenres = emptyList()),
        )

        val noGamification = filterVisibleStoryPages(pages, hideStreaks = false, isGamificationEnabled = false)
        assertEquals(listOf("listening_minutes", "listening_streak", "top_artist", "conclusion"), noGamification.map { it.id })

        val noStreaksNoGamification = filterVisibleStoryPages(pages, hideStreaks = true, isGamificationEnabled = false)
        assertEquals(listOf("listening_minutes", "top_artist", "conclusion"), noStreaksNoGamification.map { it.id })
    }

    @Test
    fun `light StoryInk adaptiveAccent maintains WCAG AA contrast on cream paper`() {
        val creamPaper = Color(0xFFF2EDE4)
        val lightInk = StoryInk(
            ink = Color(0xFF1C1917),
            surface = Color.White.copy(alpha = 0.6f),
            border = Color(0xFF1C1917).copy(alpha = 0.12f),
            isDark = false,
        )
        val brightAccents = listOf(
            Color(0xFFFBBF24),
            Color(0xFFFFD060),
            Color(0xFFC4B5FD),
            Color(0xFF67E8F9),
            Color(0xFF34D399),
            Color(0xFF93C5FD),
            Color(0xFFF9A8D4),
            Color(0xFF5EEAD4),
        )
        brightAccents.forEach { bright ->
            val adapted = lightInk.adaptiveAccent(bright)
            val ratio = contrastRatio(adapted, creamPaper)
            assertTrue("Expected >= 4.5 contrast for $bright -> $adapted, was $ratio", ratio >= 4.5)
        }
    }

    @Test
    fun `listening minutes shows hours equivalence chip for sub-day totals`() {
        compose.setContent {
            TempoTheme {
                Box(Modifier.width(360.dp).height(800.dp)) {
                    ListeningMinutesPage(
                        SpotlightStoryPage.ListeningMinutes(
                            conversationalText = "Quality over quantity, always.",
                            totalMinutes = 420,
                            year = 2026,
                            timeRange = TimeRange.THIS_WEEK,
                        )
                    )
                }
            }
        }
        compose.mainClock.advanceTimeBy(2_500)
        compose.waitForIdle()
        compose.onNodeWithText("7 hours of music", substring = true).assertIsDisplayed()
    }

    @Test
    fun `top artist renders hero fallback placeholder when imageUrl is null`() {
        compose.setContent {
            TempoTheme {
                Box(Modifier.width(360.dp).height(800.dp)) {
                    TopArtistPage(
                        SpotlightStoryPage.TopArtist(
                            conversationalText = "They defined your sound this year.",
                            topArtistName = "Mitski",
                            topArtistImageUrl = null,
                            topArtistPercentage = 18,
                            topArtists = (1..10).map {
                                SpotlightStoryPage.TopArtist.ArtistEntry(it, "Artist $it", 40 - it, null)
                            },
                        )
                    )
                }
            }
        }
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        compose.onNodeWithTag("story_top_artist_hero_placeholder").assertIsDisplayed()
    }

    @Test
    fun `top genres center hero does not overlap secondary genre items`() {
        compose.setContent {
            TempoTheme {
                Box(Modifier.width(360.dp).height(640.dp)) {
                    TopGenresPage(
                        SpotlightStoryPage.TopGenres(
                            conversationalText = "This vibe was your home base.",
                            topGenre = "Indie Rock",
                            topGenrePercentage = 42,
                            genres = listOf(
                                SpotlightStoryPage.TopGenres.GenreEntry(1, "Indie Rock", 42),
                                SpotlightStoryPage.TopGenres.GenreEntry(2, "Dream Pop", 24),
                                SpotlightStoryPage.TopGenres.GenreEntry(3, "Shoegaze", 16),
                                SpotlightStoryPage.TopGenres.GenreEntry(4, "Synth Pop", 11),
                                SpotlightStoryPage.TopGenres.GenreEntry(5, "Chamber Folk", 7),
                            ),
                        )
                    )
                }
            }
        }
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()

        val hero = compose.onNodeWithTag("story_genre_hero").fetchSemanticsNode().boundsInRoot
        for (rank in 2..5) {
            val item = compose.onNodeWithTag("story_genre_item_$rank").fetchSemanticsNode().boundsInRoot
            assertFalse("Genre #$rank overlaps hero ($hero vs $item)", hero.overlaps(item))
        }
    }

    @Test
    fun `time of day vibes displays period names alongside bars`() {
        compose.setContent {
            TempoTheme {
                Box(Modifier.width(360.dp).height(800.dp)) {
                    TimeOfDayVibesPage(
                        SpotlightStoryPage.TimeOfDayVibes(
                            conversationalText = "Your best music moments happen as the sun sets.",
                            morningPercent = 14,
                            afternoonPercent = 24,
                            eveningPercent = 38,
                            nightPercent = 24,
                            dominantPeriod = "evening",
                        )
                    )
                }
            }
        }
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()

        listOf("Morning", "Afternoon", "Evening", "Night").forEach { label ->
            val nodes = compose.onAllNodesWithText(label, substring = true).fetchSemanticsNodes()
            assertTrue("Expected period label '$label' to be displayed", nodes.isNotEmpty())
        }
    }

    @Test
    fun `binge session formats sub-hour duration without leading zero hours`() {
        compose.setContent {
            TempoTheme {
                Box(Modifier.width(360.dp).height(800.dp)) {
                    BingeSessionPage(
                        SpotlightStoryPage.BingeSession(
                            conversationalText = "When you love an artist, you commit.",
                            artistName = "Phoebe Bridgers",
                            bingeCount = 12,
                            totalBingeMinutes = 45,
                        )
                    )
                }
            }
        }
        compose.mainClock.advanceTimeBy(2_500)
        compose.waitForIdle()

        compose.onNodeWithText("45m").assertIsDisplayed()
        assertTrue(compose.onAllNodesWithText("0h 45m").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `audio mood header stays anchored without layout jump during entrance`() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            TempoTheme {
                Box(Modifier.width(360.dp).height(800.dp)) {
                    AudioMoodPage(
                        SpotlightStoryPage.AudioMood(
                            conversationalText = "Your sound has real emotional depth.",
                            energyPercent = 72,
                            valencePercent = 48,
                            danceabilityPercent = 64,
                            acousticnessPercent = 31,
                            dominantMood = "Deeply Emotive",
                        )
                    )
                }
            }
        }
        compose.mainClock.advanceTimeByFrame()
        val initialTop = compose.onNodeWithTag("story_mood_header").fetchSemanticsNode().boundsInRoot.top

        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        val settledTop = compose.onNodeWithTag("story_mood_header").fetchSemanticsNode().boundsInRoot.top

        assertEquals("AudioMood header jumped vertically during entrance", initialTop, settledTop, 1f)
    }

    @Test
    fun `badges earned renders badge emblem and NEW indicator`() {
        compose.setContent {
            TempoTheme {
                Box(Modifier.width(360.dp).height(800.dp)) {
                    BadgesEarnedPage(
                        SpotlightStoryPage.BadgesEarned(
                            conversationalText = "Your trophy case is looking impressive.",
                            badges = listOf(
                                SpotlightStoryPage.BadgesEarned.BadgeEntry(
                                    name = "Grand Maestro",
                                    description = "Master 1,000 tracks",
                                    iconName = "star",
                                    category = "MILESTONE",
                                    stars = 4,
                                    isNewThisPeriod = true,
                                    badgeId = "plays_1000",
                                )
                            ),
                            totalEarned = 14,
                            totalPossible = 28,
                        )
                    )
                }
            }
        }
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        compose.onNodeWithTag("story_badge_emblem_0").assertIsDisplayed()
        compose.onNodeWithText("NEW").assertIsDisplayed()
    }

    @Test
    fun `title earned halo surrounds title box without colliding with stats cards`() {
        compose.setContent {
            TempoTheme {
                Box(Modifier.width(360.dp).height(800.dp)) {
                    TitleEarnedPage(
                        SpotlightStoryPage.TitleEarned(
                            conversationalText = "Music isn't just entertainment for you — it's a ritual.",
                            newTitle = "Dedicated Listener",
                            previousTitle = "Music Enthusiast",
                            currentLevel = 35,
                            uniqueArtists = 268,
                        )
                    )
                }
            }
        }
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()

        val halo = compose.onNodeWithTag("story_title_halo").fetchSemanticsNode().boundsInRoot
        val stats = firstBounds("Lv 35")
        assertFalse("Title halo overlaps stats row ($halo vs $stats)", halo.overlaps(stats))
        compose.onNodeWithText("Dedicated Listener").assertIsDisplayed()
    }

    @Test
    fun `conclusion renders top genres and hides empty songs column`() {
        compose.setContent {
            TempoTheme {
                Box(Modifier.width(360.dp).height(800.dp)) {
                    ConclusionPage(
                        SpotlightStoryPage.Conclusion(
                            conversationalText = "See you next time.",
                            totalMinutes = 24_860,
                            personalityType = "Indie Spirit",
                            personalityKey = "Indie Spirit",
                            topArtists = listOf(SpotlightStoryPage.Conclusion.ArtistEntry("Mitski", null)),
                            topSongs = emptyList(),
                            topGenres = listOf("Indie Rock", "Dream Pop", "Shoegaze"),
                            timeRange = TimeRange.THIS_YEAR,
                        ),
                        itemCount = 5,
                    )
                }
            }
        }
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()

        compose.onNodeWithText("Indie Rock").assertIsDisplayed()
        compose.onNodeWithText("Dream Pop").assertIsDisplayed()
        compose.onNodeWithText("Top Artists").assertIsDisplayed()
        assertTrue(compose.onAllNodesWithText("Top Songs").fetchSemanticsNodes().isEmpty())
    }

    @Test
    @Config(sdk = [35], qualifiers = "w320dp-h568dp-xxhdpi", application = android.app.Application::class)
    fun `compact small phone 320x568 fits dense top songs inside player chrome without clipping`() {
        val denseSongs = SpotlightStoryPage.TopSongs(
            conversationalText = "Stuck on repeat.",
            topSongTitle = "Nobody",
            topSongArtist = "Mitski",
            topSongImageUrl = null,
            playCount = 128,
            totalTimeMs = 6L * 60 * 60 * 1000,
            topSongs = (1..10).map { rank ->
                SpotlightStoryPage.TopSongs.SongEntry(rank, "Song Title $rank", "Artist $rank", 128 - rank, null)
            },
            previewUrl = null,
        )
        compose.setContent {
            TempoTheme {
                val pages = listOf(denseSongs)
                val pagerState = rememberPagerState(initialPage = 0, pageCount = { pages.size })
                Box(Modifier.width(320.dp).height(568.dp).testTag("small_root")) {
                    CompositionLocalProvider(LocalInCaptureContextCompat provides true) {
                        SpotlightStoryPlayerChrome(
                            storyPages = pages,
                            pagerState = pagerState,
                            seenPages = null,
                            currentProgress = { 0.5f },
                            storyColors = spotlightStoryColors(denseSongs),
                            isHoldPaused = false,
                            isDraggingToDismiss = false,
                            isSharing = false,
                            isMuted = false,
                            showMuteButton = true,
                            conclusionItemCount = 5,
                            onToggleMute = {},
                            onClose = {},
                            onShare = {},
                            onReplay = {},
                            onSelectPage = {},
                        )
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(2_500)
        compose.waitForIdle()

        val rootBounds = compose.onNodeWithTag("small_root").fetchSemanticsNode().boundsInRoot
        val rank10Bounds = firstBounds("Song Title 10")
        assertTrue(
            "Rank 10 clipped vertically on 320x568: rank10=$rank10Bounds root=$rootBounds",
            rank10Bounds.bottom <= rootBounds.bottom + 2f && rank10Bounds.height > 0f,
        )
    }

    @Test
    @Config(sdk = [35], qualifiers = "w800dp-h1100dp-xhdpi", application = android.app.Application::class)
    fun `large tablet 800x1100 centers slide stage cleanly within max editorial measure`() {
        compose.setContent {
            TempoTheme {
                Box(Modifier.width(800.dp).height(1100.dp)) {
                    DiscoveryCountPage(
                        SpotlightStoryPage.DiscoveryCount(
                            conversationalText = "Your universe.",
                            uniqueArtists = 184,
                            uniqueTracks = 1246,
                            newArtistsThisPeriod = 47,
                            timeRangeLabel = "this year",
                        )
                    )
                }
            }
        }
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()

        val artistsCard = firstBounds("184")
        val tracksCard = firstBounds("1,246")
        assertTrue(
            "Discovery split stretched too wide on 800dp tablet: left=$artistsCard right=$tracksCard",
            tracksCard.right - artistsCard.left < 560f * ApplicationProvider.getApplicationContext<android.content.Context>().resources.displayMetrics.density,
        )
    }

    @Test
    fun `player chrome displays pause control without slide counter on long decks`() {
        val sample = SpotlightStoryPage.ListeningMinutes(
            conversationalText = "Steady.",
            totalMinutes = 1_200,
            year = 2026,
            timeRange = TimeRange.THIS_YEAR,
        )
        val pages = List(7) { idx -> sample.copy(id = "slide_$idx") }
        var toggleCount = 0

        compose.setContent {
            TempoTheme {
                val pagerState = rememberPagerState(initialPage = 0, pageCount = { pages.size })
                Box(Modifier.width(360.dp).height(800.dp)) {
                    CompositionLocalProvider(LocalInCaptureContextCompat provides true) {
                        SpotlightStoryPlayerChrome(
                            storyPages = pages,
                            pagerState = pagerState,
                            seenPages = null,
                            currentProgress = { 0.4f },
                            storyColors = spotlightStoryColors(pages.first()),
                            isHoldPaused = false,
                            isDraggingToDismiss = false,
                            isSharing = false,
                            isMuted = false,
                            showMuteButton = true,
                            conclusionItemCount = 5,
                            onToggleMute = {},
                            onClose = {},
                            onShare = {},
                            onReplay = {},
                            onSelectPage = {},
                            isPaused = false,
                            onTogglePause = { toggleCount++ },
                        )
                    }
                }
            }
        }
        compose.waitForIdle()

        assertTrue(compose.onAllNodesWithText("1/7").fetchSemanticsNodes().isEmpty())
        compose.onNodeWithContentDescription("Pause story").performClick()
        assertEquals(1, toggleCount)
    }

    @Test
    fun `badges earned reveals description when badge card is tapped`() {
        compose.setContent {
            TempoTheme {
                Box(Modifier.width(360.dp).height(800.dp)) {
                    BadgesEarnedPage(
                        SpotlightStoryPage.BadgesEarned(
                            conversationalText = "Your trophy case is looking impressive.",
                            badges = listOf(
                                SpotlightStoryPage.BadgesEarned.BadgeEntry(
                                    name = "Grand Maestro",
                                    description = "Master 1,000 tracks",
                                    iconName = "star",
                                    category = "MILESTONE",
                                    stars = 4,
                                    isNewThisPeriod = true,
                                    badgeId = "plays_1000",
                                )
                            ),
                            totalEarned = 14,
                            totalPossible = 28,
                        )
                    )
                }
            }
        }
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()

        compose.onNodeWithContentDescription("Grand Maestro. Master 1,000 tracks").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Master 1,000 tracks").assertIsDisplayed()
    }

    @Test
    fun `dark StoryInk adaptiveAccent maintains WCAG AA contrast over dark glass`() {
        val darkGlassRef = lerp(StoryInk.Dark.backdropReference, Color.White, 0.14f)
        val deepAccents = listOf(
            LevelTier.ELECTRIC.accent,
            Color(0xFFDC2626),
            Color(0xFF4338CA),
            Color(0xFFEC4899),
            Color(0xFFBE123C),
            Color(0xFF059669),
        )
        deepAccents.forEach { accent ->
            val adapted = StoryInk.Dark.adaptiveAccent(accent)
            val ratio = contrastRatio(adapted, darkGlassRef)
            assertTrue("Expected >= 4.5 contrast for $accent -> $adapted on $darkGlassRef, was $ratio", ratio >= 4.5)
        }
    }

    @Test
    fun `solidBadgeColors guarantees WCAG AA contrast on both dark and light themes`() {
        val lightInk = StoryInk(
            ink = Color(0xFF1C1917),
            surface = Color.White.copy(alpha = 0.72f),
            border = Color(0xFF1C1917).copy(alpha = 0.12f),
            isDark = false,
            overScene = true,
        )
        val accents = listOf(
            Color(0xFFFBBF24),
            Color(0xFFF97316),
            Color(0xFFEC4899),
            Color(0xFF34D399),
            Color(0xFF22D3EE),
            Color(0xFF3B82F6),
            Color(0xFF4338CA),
            Color(0xFFDC2626),
        )
        listOf(StoryInk.Dark, lightInk).forEach { themeInk ->
            accents.forEach { accent ->
                val (bg, fg) = themeInk.solidBadgeColors(accent)
                val ratio = contrastRatio(fg, bg)
                assertTrue("Expected >= 4.5 badge contrast for $accent (isDark=${themeInk.isDark}), was $ratio", ratio >= 4.5)
            }
        }
    }

    @Test
    fun `inkWithAlpha enforces theme and scene readability floors for text`() {
        val calmLight = StoryInk(
            ink = Color(0xFF1C1917),
            surface = Color.White.copy(alpha = 0.72f),
            border = Color(0xFF1C1917).copy(alpha = 0.12f),
            isDark = false,
            overScene = false,
        )
        val busyLight = calmLight.copy(overScene = true)
        val busyDark = StoryInk.Dark.copy(overScene = true)

        assertTrue(calmLight.inkWithAlpha(0.62f).alpha >= 0.76f)
        assertTrue(busyLight.inkWithAlpha(0.62f).alpha >= 0.86f)
        assertTrue(busyDark.inkWithAlpha(0.62f).alpha >= 0.78f)
        // Decorative alphas below 0.45f remain translucent
        assertEquals(0.18f, busyDark.inkWithAlpha(0.18f).alpha, 0.01f)
    }
}

private val LocalInCaptureContextCompat = me.avinas.tempo.ui.components.LocalInCaptureContext
