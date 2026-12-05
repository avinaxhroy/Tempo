package me.avinas.tempo.ui.spotlight

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.asImage
import coil3.test.FakeImageLoaderEngine
import com.github.takahirom.roborazzi.captureRoboImage
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.ui.components.LocalInCaptureContext
import me.avinas.tempo.ui.components.ShareTheme
import me.avinas.tempo.ui.components.share.CardChoice
import me.avinas.tempo.ui.components.share.ShareCardTheme
import me.avinas.tempo.ui.components.share.SharePage
import me.avinas.tempo.ui.components.share.ShareThemeId
import me.avinas.tempo.ui.theme.TempoTheme
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders the Spotlight story slides (both share-card aspect and playback viewports)
 * so layout, type, contrast, and spacing regressions are visible without a device.
 *
 * ./gradlew :app:testDebugUnitTest --tests "*StoryPageScreenshotTest*" \
 *     -Proborazzi.test.record=true
 *
 * Output lands in app/build/outputs/roborazzi/ as story_<frame>.png.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xxhdpi", application = android.app.Application::class)
class StoryPageScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    /** Tag on the box that holds the slide, so the capture is the slide alone. */
    private val caseTag = "story_page_case"
    private val playbackTag = "story_playback_case"

    private val frame = mutableStateOf(Frame.SONGS)
    private val playbackFrame = mutableStateOf(PlaybackFrame.MINUTES)

    /**
     * Ink of a light share-card theme.
     */
    private val lightInk = StoryInk(
        ink = Color(0xFF1C1917),
        surface = Color.White.copy(alpha = 0.6f),
        border = Color(0xFF1C1917).copy(alpha = 0.12f),
    )

    @OptIn(coil3.annotation.DelicateCoilApi::class)
    @Before
    fun fakeArt() {
        val builder = FakeImageLoaderEngine.Builder()
        COVER_URLS.forEachIndexed { index, url -> builder.intercept(url, coverArt(index).asImage()) }
        val engine = builder.default(coverArt(COVER_URLS.size).asImage()).build()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        SingletonImageLoader.setUnsafe {
            ImageLoader.Builder(context).components { add(engine) }.build()
        }
    }

    @Test
    fun storyPage() {
        compose.setContent {
            TempoTheme {
                val spec = frame.value
                Box(
                    Modifier
                        .width(CARD_WIDTH_DP.dp)
                        .height(CARD_HEIGHT_DP.dp)
                        .background(if (spec.light) Color(0xFFF2EDE4) else Color(0xFF12100E))
                        .testTag(caseTag)
                ) {
                    CompositionLocalProvider(
                        LocalInCaptureContext provides true,
                        LocalStoryCardFrame provides StoryCardFrame(top = 52.dp, bottom = 56.dp),
                        LocalStoryInk provides if (spec.light) lightInk else StoryInk.Dark,
                    ) {
                        SpotlightStoryPageContent(
                            page = spec.page,
                            showWatermark = true,
                            conclusionItemCount = spec.count,
                        )
                    }
                }
            }
        }
        Frame.entries.forEach { spec ->
            if (spec != frame.value) compose.runOnIdle { frame.value = spec }
            compose.waitForIdle()
            compose.onNodeWithTag(caseTag).captureRoboImage("build/outputs/roborazzi/story_${spec.slug}.png")
        }
    }

    @Test
    fun storyPlaybackAllSlides() {
        compose.setContent {
            TempoTheme {
                val spec = playbackFrame.value
                val colors = spotlightStoryColors(spec.page)
                Box(
                    Modifier
                        .width(360.dp)
                        .height(800.dp)
                        .testTag(playbackTag)
                ) {
                    SpotlightStoryBackground(
                        primaryColor = colors.primary,
                        secondaryColor = colors.secondary,
                        tertiaryColor = colors.tertiary,
                    ) {
                        CompositionLocalProvider(
                            LocalInCaptureContext provides true,
                        ) {
                            SpotlightStoryPageContent(
                                page = spec.page,
                                showWatermark = false,
                                conclusionItemCount = 5,
                            )
                        }
                        StoryWatermark(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 16.dp)
                        )
                    }
                }
            }
        }
        PlaybackFrame.entries.forEach { spec ->
            if (spec != playbackFrame.value) compose.runOnIdle { playbackFrame.value = spec }
            compose.waitForIdle()
            compose.onNodeWithTag(playbackTag).captureRoboImage("build/outputs/roborazzi/story_${spec.slug}.png")
        }
    }

    @Test
    fun storyPlayerChrome() {
        val chromePages = listOf(
            listeningMinutesPage(),
            topArtistsPage().copy(
                previewUrl = "https://example.com/preview.mp3",
                previewTrackLabel = "Nobody · Mitski",
            ),
            topSongsPage(),
            conclusionPage(),
        )
        val chromeIndex = mutableStateOf(1)
        val chromeTag = "story_player_chrome_case"

        compose.setContent {
            TempoTheme {
                val targetIndex = chromeIndex.value
                val pagerState = rememberPagerState(initialPage = 1, pageCount = { chromePages.size })
                androidx.compose.runtime.LaunchedEffect(targetIndex) {
                    if (pagerState.currentPage != targetIndex) {
                        pagerState.scrollToPage(targetIndex)
                    }
                }
                Box(
                    Modifier
                        .width(360.dp)
                        .height(800.dp)
                        .testTag(chromeTag)
                ) {
                    CompositionLocalProvider(LocalInCaptureContext provides true) {
                        SpotlightStoryPlayerChrome(
                            storyPages = chromePages,
                            pagerState = pagerState,
                            seenPages = null,
                            currentProgress = { if (targetIndex == 1) 0.58f else 0.85f },
                            storyColors = spotlightStoryColors(chromePages[targetIndex]),
                            isHoldPaused = false,
                            isDraggingToDismiss = false,
                            isSharing = false,
                            isMuted = false,
                            showMuteButton = targetIndex == 1,
                            conclusionItemCount = 5,
                            onToggleMute = {},
                            onClose = {},
                            onShare = {},
                            onReplay = {},
                            onSelectPage = {},
                            onTogglePause = {},
                        )
                    }
                }
            }
        }

        compose.waitForIdle()
        compose.onNodeWithTag(chromeTag).captureRoboImage("build/outputs/roborazzi/story_player_chrome.png")

        compose.runOnIdle { chromeIndex.value = chromePages.lastIndex }
        compose.waitForIdle()
        compose.onNodeWithTag(chromeTag).captureRoboImage("build/outputs/roborazzi/story_player_chrome_conclusion.png")
    }

    @Test
    @Config(sdk = [35], qualifiers = "w320dp-h568dp-xhdpi", application = android.app.Application::class)
    fun storySmallPhoneResponsive() {
        val pages = listOf(topSongsPage(), badgesEarnedPage(), listeningClockPage())
        val activeIndex = mutableStateOf(0)
        val tag = "story_small_phone"

        compose.setContent {
            TempoTheme {
                val idx = activeIndex.value
                val pagerState = rememberPagerState(initialPage = 0, pageCount = { pages.size })
                androidx.compose.runtime.LaunchedEffect(idx) {
                    if (pagerState.currentPage != idx) pagerState.scrollToPage(idx)
                }
                Box(Modifier.width(320.dp).height(568.dp).testTag(tag)) {
                    CompositionLocalProvider(LocalInCaptureContext provides true) {
                        SpotlightStoryPlayerChrome(
                            storyPages = pages,
                            pagerState = pagerState,
                            seenPages = null,
                            currentProgress = { 0.6f },
                            storyColors = spotlightStoryColors(pages[idx]),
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

        val slugs = listOf("small_phone_top_songs", "small_phone_badges", "small_phone_clock")
        slugs.forEachIndexed { index, slug ->
            if (activeIndex.value != index) compose.runOnIdle { activeIndex.value = index }
            compose.waitForIdle()
            compose.onNodeWithTag(tag).captureRoboImage("build/outputs/roborazzi/story_$slug.png")
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w800dp-h1100dp-xhdpi", application = android.app.Application::class)
    fun storyTabletResponsive() {
        val pages = listOf(topSongsPage(), discoveryCountPage(), conclusionPage())
        val activeIndex = mutableStateOf(0)
        val tag = "story_tablet"

        compose.setContent {
            TempoTheme {
                val idx = activeIndex.value
                val pagerState = rememberPagerState(initialPage = 0, pageCount = { pages.size })
                androidx.compose.runtime.LaunchedEffect(idx) {
                    if (pagerState.currentPage != idx) pagerState.scrollToPage(idx)
                }
                Box(Modifier.width(800.dp).height(1100.dp).testTag(tag)) {
                    CompositionLocalProvider(LocalInCaptureContext provides true) {
                        SpotlightStoryPlayerChrome(
                            storyPages = pages,
                            pagerState = pagerState,
                            seenPages = null,
                            currentProgress = { 0.6f },
                            storyColors = spotlightStoryColors(pages[idx]),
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

        val slugs = listOf("tablet_top_songs", "tablet_discovery", "tablet_conclusion")
        slugs.forEachIndexed { index, slug ->
            if (activeIndex.value != index) compose.runOnIdle { activeIndex.value = index }
            compose.waitForIdle()
            compose.onNodeWithTag(tag).captureRoboImage("build/outputs/roborazzi/story_$slug.png")
        }
    }

    @Test
    fun storyShareThemes() {
        data class ThemeSlide(
            val slug: String,
            val theme: ShareTheme,
            val slide: SpotlightStoryPage,
        )
        val cases = listOf(
            ThemeSlide("midnight_discovery", ShareTheme.MIDNIGHT, discoveryCountPage()),
            ThemeSlide("midnight_conclusion", ShareTheme.MIDNIGHT, conclusionPage()),
            ThemeSlide("glass_discovery", ShareTheme.GLASS, discoveryCountPage()),
            ThemeSlide("glass_conclusion", ShareTheme.GLASS, conclusionPage()),
            ThemeSlide("ascii_discovery", ShareTheme.ASCII, discoveryCountPage()),
            ThemeSlide("ascii_conclusion", ShareTheme.ASCII, conclusionPage()),
            ThemeSlide("minimum_discovery", ShareTheme.MINIMUM, discoveryCountPage()),
            ThemeSlide("minimum_conclusion", ShareTheme.MINIMUM, conclusionPage()),
            ThemeSlide("daylight_discovery", ShareTheme.DAYLIGHT, discoveryCountPage()),
            ThemeSlide("daylight_conclusion", ShareTheme.DAYLIGHT, conclusionPage()),
            ThemeSlide("dither_discovery", ShareTheme.DITHER, discoveryCountPage()),
            ThemeSlide("dither_conclusion", ShareTheme.DITHER, conclusionPage()),
        )
        val activeCase = mutableStateOf(cases.first())
        val themeTag = "story_share_theme_case"

        compose.setContent {
            TempoTheme {
                val spec = activeCase.value
                val themeId = ShareThemeId.Still(spec.theme)
                val sharePage = SharePage(
                    choice = CardChoice(themeId),
                    card = ShareCardTheme(id = themeId),
                )
                Box(
                    Modifier
                        .width(CARD_WIDTH_DP.dp)
                        .height(CARD_HEIGHT_DP.dp)
                        .testTag(themeTag)
                ) {
                    CompositionLocalProvider(LocalInCaptureContext provides true) {
                        StorySharePage(
                            storyPage = spec.slide,
                            colors = spotlightStoryColors(spec.slide),
                            conclusionItemCount = 5,
                            page = sharePage,
                        )
                    }
                }
            }
        }

        cases.forEach { spec ->
            if (activeCase.value != spec) compose.runOnIdle { activeCase.value = spec }
            compose.waitForIdle()
            compose.onNodeWithTag(themeTag).captureRoboImage("build/outputs/roborazzi/story_theme_${spec.slug}.png")
        }
    }

    private enum class Frame(
        val slug: String,
        val page: SpotlightStoryPage,
        val count: Int = 5,
        val light: Boolean = false,
    ) {
        ARTISTS("top_artists", topArtistsPage()),
        SONGS("top_songs", topSongsPage()),
        CONCLUSION_3("conclusion_three", conclusionPage(), 3),
        CONCLUSION_5("conclusion_five", conclusionPage(), 5),
        CONCLUSION_10("conclusion_ten", conclusionPage(), 10),
        CONCLUSION_LIGHT("conclusion_light", conclusionPage(), 10, light = true),
        LIGHT_MINUTES("light_minutes", listeningMinutesPage(), light = true),
        LIGHT_STREAK("light_streak", listeningStreakPage(), light = true),
        LIGHT_CLOCK("light_clock", listeningClockPage(), light = true),
        LIGHT_ALBUM("light_album", topAlbumPage(), light = true),
        LIGHT_GENRES("light_genres", topGenresPage(), light = true),
        LIGHT_DISCOVERY("light_discovery", discoveryCountPage(), light = true),
        LIGHT_WEEKEND("light_weekday_weekend", weekdayVsWeekendPage(), light = true),
        LIGHT_TIME_OF_DAY("light_time_of_day", timeOfDayVibesPage(), light = true),
        LIGHT_MOOD("light_audio_mood", audioMoodPage(), light = true),
        LIGHT_PERSONALITY("light_personality", personalityPage(), light = true),
        LIGHT_BADGES("light_badges", badgesEarnedPage(), light = true),
        LIGHT_LEVEL_UP("light_level_up", levelUpPage(), light = true),
        LIGHT_TITLE("light_title_earned", titleEarnedPage(), light = true),
    }

    private enum class PlaybackFrame(
        val slug: String,
        val page: SpotlightStoryPage,
    ) {
        MINUTES("play_01_listening_minutes", listeningMinutesPage()),
        STREAK("play_02_listening_streak", listeningStreakPage()),
        CLOCK("play_03_listening_clock", listeningClockPage()),
        TOP_ARTIST("play_04_top_artist", topArtistsPage()),
        TOP_ALBUM("play_05_top_album", topAlbumPage()),
        TRACK_SETUP("play_06_top_track_setup", topTrackSetupPage()),
        TOP_SONGS("play_07_top_songs", topSongsPage()),
        TOP_GENRES("play_08_top_genres", topGenresPage()),
        DISCOVERY("play_09_discovery_count", discoveryCountPage()),
        WEEKDAY_WEEKEND("play_10_weekday_vs_weekend", weekdayVsWeekendPage()),
        BINGE("play_11_binge_session", bingeSessionPage()),
        TIME_OF_DAY("play_12_time_of_day_vibes", timeOfDayVibesPage()),
        AUDIO_MOOD("play_13_audio_mood", audioMoodPage()),
        PERSONALITY("play_14_personality", personalityPage()),
        BADGES("play_15_badges_earned", badgesEarnedPage()),
        LEVEL_UP("play_16_level_up", levelUpPage()),
        TITLE_EARNED("play_17_title_earned", titleEarnedPage()),
        CONCLUSION("play_18_conclusion", conclusionPage()),
    }

    companion object {
        private const val CARD_WIDTH_DP = 360
        private const val CARD_HEIGHT_DP = 640
        private const val COVER_SIZE = 256

        private val COVER_URLS = (0 until 10).map { "file:///qa/story_cover$it.jpg" }

        private val COVER_PALETTES =
            listOf(
                0xFFF43F5E.toInt() to 0xFF6D28D9.toInt(),
                0xFF22D3EE.toInt() to 0xFF1E3A8A.toInt(),
                0xFFF59E0B.toInt() to 0xFFB91C1C.toInt(),
                0xFF34D399.toInt() to 0xFF065F46.toInt(),
                0xFF818CF8.toInt() to 0xFF1E1B4B.toInt(),
                0xFFFB7185.toInt() to 0xFF7C2D12.toInt(),
                0xFFA3E635.toInt() to 0xFF15803D.toInt(),
                0xFF06B6D4.toInt() to 0xFF312E81.toInt(),
                0xFFF97316.toInt() to 0xFF7E22CE.toInt(),
                0xFFEAB308.toInt() to 0xFF0F766E.toInt(),
            )

        private val ARTIST_NAMES =
            listOf(
                "Mitski", "Phoebe Bridgers", "Alex G", "Angel Olsen", "Big Thief",
                "Japanese Breakfast", "Snail Mail", "Lucy Dacus", "Weyes Blood", "Caroline Polachek",
            )

        private val SONG_TITLES =
            listOf(
                "Nobody", "Motion Sickness", "Sarah", "Shut Up Kiss Me", "Paul",
                "Be Sweet", "Pristine", "Night Shift", "Movies", "So Hot You're Hurting My Feelings",
            )

        private fun coverArt(index: Int): Bitmap {
            val (top, bottom) = COVER_PALETTES[index % COVER_PALETTES.size]
            val size = COVER_SIZE.toFloat()
            val bitmap = Bitmap.createBitmap(COVER_SIZE, COVER_SIZE, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.shader = LinearGradient(0f, 0f, 0f, size, top, bottom, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, size, size, paint)
            paint.shader = null
            paint.color = 0x33FFFFFF
            canvas.drawCircle(size * 0.3f, size * 0.35f, size * 0.22f, paint)
            canvas.drawCircle(size * 0.72f, size * 0.7f, size * 0.14f, paint)
            return bitmap
        }

        private fun listeningMinutesPage(): SpotlightStoryPage.ListeningMinutes =
            SpotlightStoryPage.ListeningMinutes(
                conversationalText = "A steady rhythm, not background noise.",
                totalMinutes = 24_860,
                userName = "Avinash",
                year = 2026,
                timeRange = TimeRange.THIS_YEAR,
                comparativeText = "More than 90% of listeners",
            )

        private fun listeningStreakPage(): SpotlightStoryPage.ListeningStreak =
            SpotlightStoryPage.ListeningStreak(
                conversationalText = "Two weeks strong — the habit has formed.",
                currentStreakDays = 18,
                longestStreakDays = 24,
                totalActiveDays = 192,
                comparativeText = "Longer streak than 85% of users",
            )

        private fun listeningClockPage(): SpotlightStoryPage.ListeningClock =
            SpotlightStoryPage.ListeningClock(
                conversationalText = "You come alive when the world sleeps.",
                hourlyLevels = listOf(88, 64, 32, 12, 5, 8, 18, 30, 42, 48, 52, 58, 60, 54, 48, 55, 62, 70, 78, 84, 92, 96, 100, 94),
                peakHour = 22,
                peakHourLabel = "10 PM",
                listenerType = "Night Owl",
                listenerKey = "night_owl",
            )

        private fun topArtistsPage(): SpotlightStoryPage.TopArtist =
            SpotlightStoryPage.TopArtist(
                conversationalText = "They defined your sound this year.",
                topArtistName = ARTIST_NAMES.first(),
                topArtistImageUrl = COVER_URLS.first(),
                topArtistPercentage = 18,
                topArtists = ARTIST_NAMES.mapIndexed { index, name ->
                    SpotlightStoryPage.TopArtist.ArtistEntry(
                        rank = index + 1,
                        name = name,
                        hoursListened = 40 - index * 3,
                        imageUrl = COVER_URLS[index],
                    )
                },
            )

        private fun topAlbumPage(): SpotlightStoryPage.TopAlbum =
            SpotlightStoryPage.TopAlbum(
                conversationalText = "You lived inside this album.",
                albumName = "Be the Cowboy",
                artistName = "Mitski",
                albumArtUrl = COVER_URLS[1],
                playCount = 142,
                totalTimeMs = 4L * 60 * 60 * 1000 + 28L * 60 * 1000,
                uniqueTracksPlayed = 14,
            )

        private fun topTrackSetupPage(): SpotlightStoryPage.TopTrackSetup =
            SpotlightStoryPage.TopTrackSetup(
                conversationalText = "But one song set the tone.",
                topSongTitle = SONG_TITLES.first(),
                topSongArtist = ARTIST_NAMES.first(),
                topSongImageUrl = COVER_URLS.first(),
                timeRange = TimeRange.THIS_YEAR,
                previewUrl = null,
            )

        private fun topSongsPage(): SpotlightStoryPage.TopSongs =
            SpotlightStoryPage.TopSongs(
                conversationalText = "The track that stuck with you.",
                topSongTitle = SONG_TITLES.first(),
                topSongArtist = ARTIST_NAMES.first(),
                topSongImageUrl = COVER_URLS.first(),
                playCount = 128,
                totalTimeMs = 6L * 60 * 60 * 1000,
                topSongs = SONG_TITLES.mapIndexed { index, title ->
                    SpotlightStoryPage.TopSongs.SongEntry(
                        rank = index + 1,
                        title = title,
                        artist = ARTIST_NAMES[index],
                        playCount = 128 - index * 9,
                        imageUrl = COVER_URLS[index],
                    )
                },
                previewUrl = null,
            )

        private fun topGenresPage(): SpotlightStoryPage.TopGenres =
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

        private fun discoveryCountPage(): SpotlightStoryPage.DiscoveryCount =
            SpotlightStoryPage.DiscoveryCount(
                conversationalText = "You've built quite a universe.",
                uniqueArtists = 184,
                uniqueTracks = 1_246,
                newArtistsThisPeriod = 47,
                timeRangeLabel = "this year",
                comparativeText = "More diverse than 85% of listeners",
            )

        private fun weekdayVsWeekendPage(): SpotlightStoryPage.WeekdayVsWeekend =
            SpotlightStoryPage.WeekdayVsWeekend(
                conversationalText = "Weekends are your real listening sessions.",
                weekdayAvgMinutes = 52,
                weekendAvgMinutes = 98,
                weekdayLabel = "Work Soundtrack",
                weekendLabel = "Weekend Binger",
                dominantSide = "weekend",
                dailyIntensity = listOf(45, 58, 50, 62, 74, 100, 88),
            )

        private fun bingeSessionPage(): SpotlightStoryPage.BingeSession =
            SpotlightStoryPage.BingeSession(
                conversationalText = "You found your groove and stayed there.",
                artistName = "Phoebe Bridgers",
                bingeCount = 24,
                totalBingeMinutes = 94,
            )

        private fun timeOfDayVibesPage(): SpotlightStoryPage.TimeOfDayVibes =
            SpotlightStoryPage.TimeOfDayVibes(
                conversationalText = "Your best music moments happen as the sun sets.",
                morningPercent = 14,
                afternoonPercent = 24,
                eveningPercent = 38,
                nightPercent = 24,
                dominantPeriod = "evening",
            )

        private fun audioMoodPage(): SpotlightStoryPage.AudioMood =
            SpotlightStoryPage.AudioMood(
                conversationalText = "Your sound has real emotional depth.",
                energyPercent = 72,
                valencePercent = 48,
                danceabilityPercent = 64,
                acousticnessPercent = 31,
                dominantMood = "Deeply Emotive",
            )

        private fun personalityPage(): SpotlightStoryPage.Personality =
            SpotlightStoryPage.Personality(
                conversationalText = "You find magic off the beaten path.",
                personalityType = "Indie Spirit",
                personalityKey = "Indie Spirit",
                description = "You gravitate toward raw authenticity, poetic lyrics, and independent voices.",
            )

        private fun badgesEarnedPage(): SpotlightStoryPage.BadgesEarned =
            SpotlightStoryPage.BadgesEarned(
                conversationalText = "Your trophy case is looking impressive.",
                badges = listOf(
                    SpotlightStoryPage.BadgesEarned.BadgeEntry("Grand Maestro", "Master 1,000 tracks", "star", "MILESTONE", 4, true),
                    SpotlightStoryPage.BadgesEarned.BadgeEntry("Centurion", "100 hours of listening", "hourglass_full", "TIME", 3, false),
                    SpotlightStoryPage.BadgesEarned.BadgeEntry("Monthly Maven", "30-day listening streak", "whatshot", "STREAK", 2, true),
                    SpotlightStoryPage.BadgesEarned.BadgeEntry("Connoisseur", "Discover 100 unique artists", "public", "DISCOVERY", 5, false),
                    SpotlightStoryPage.BadgesEarned.BadgeEntry("Night Owl", "Late-night plays (12–5 AM)", "nightlight", "ENGAGEMENT", 3, true),
                    SpotlightStoryPage.BadgesEarned.BadgeEntry("Quarter Century", "Reach Level 25", "military_tech", "LEVEL", 2, false),
                ),
                totalEarned = 14,
                totalPossible = 28,
            )

        private fun levelUpPage(): SpotlightStoryPage.LevelUp =
            SpotlightStoryPage.LevelUp(
                conversationalText = "Quarter century of levels. You're dedicated.",
                currentLevel = 26,
                currentTitle = "Music Enthusiast",
                totalXp = 17_450,
                xpForNextLevel = 18_300,
                levelProgress = 0.68f,
                xpEarnedThisPeriod = 1_420,
            )

        private fun titleEarnedPage(): SpotlightStoryPage.TitleEarned =
            SpotlightStoryPage.TitleEarned(
                conversationalText = "Music isn't just entertainment for you — it's a ritual.",
                newTitle = "Dedicated Listener",
                previousTitle = "Music Enthusiast",
                currentLevel = 35,
                uniqueArtists = 268,
            )

        private fun conclusionPage(): SpotlightStoryPage.Conclusion =
            SpotlightStoryPage.Conclusion(
                conversationalText = "See you next time.",
                totalMinutes = 24_860,
                personalityType = "Indie Spirit",
                personalityKey = "Indie Spirit",
                topArtists = ARTIST_NAMES.mapIndexed { index, name ->
                    SpotlightStoryPage.Conclusion.ArtistEntry(name, COVER_URLS[index])
                },
                topSongs = SONG_TITLES.mapIndexed { index, title ->
                    SpotlightStoryPage.Conclusion.SongEntry(title, COVER_URLS[index])
                },
                topGenres = listOf("Indie Rock", "Dream Pop", "Shoegaze"),
                timeRange = TimeRange.THIS_YEAR,
            )
    }
}
