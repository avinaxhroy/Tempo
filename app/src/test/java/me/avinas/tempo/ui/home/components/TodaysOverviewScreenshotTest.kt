package me.avinas.tempo.ui.home.components

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.provider.Settings
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.asImage
import coil3.test.FakeImageLoaderEngine
import com.github.takahirom.roborazzi.captureRoboImage
import me.avinas.tempo.data.repository.SortBy
import me.avinas.tempo.data.stats.HourlyDistribution
import me.avinas.tempo.data.stats.ListeningOverview
import me.avinas.tempo.data.stats.PeriodComparison
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.data.stats.TopArtist
import me.avinas.tempo.data.stats.TopTrack
import me.avinas.tempo.ui.home.TodaysOverviewUiState
import me.avinas.tempo.ui.theme.TempoTheme
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * Off-device Roborazzi screenshot suite for [TodaysOverviewContent] covering
 * regular phone, compact 1.3x font scale, dark saturated accent contrast +
 * zero-yesterday baseline, scrolled header collapse, expanded tablet two-column
 * layout, and empty-day fallback.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = Application::class)
class TodaysOverviewScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val tag = "todays_overview_capture"
    private val fixedDate = LocalDate.of(2026, 12, 5)

    @Before
    fun setupCoverArtLoader() {
        val builder = FakeImageLoaderEngine.Builder()
        COVER_URLS.forEachIndexed { index, url ->
            builder.intercept(url, createCoverBitmap(index).asImage())
        }
        val engine = builder.build()
        val context = ApplicationProvider.getApplicationContext<Application>()
        SingletonImageLoader.setUnsafe(
            ImageLoader.Builder(context)
                .components { add(engine) }
                .build(),
        )
    }

    private fun sampleTracks(count: Int = 5, withArt: Boolean = true): List<TopTrack> =
        listOf(
            TopTrack(1L, "Midnight City Echoes", "M83 & Synthetic Horizons", "Hurry Up, We're Dreaming", if (withArt) COVER_URLS[0] else null, 8, 32 * 60_000L, 1_000L, 2_000L),
            TopTrack(2L, "Everything In Its Right Place", "Radiohead", "Kid A", if (withArt) COVER_URLS[1] else null, 6, 25 * 60_000L, 1_000L, 2_000L),
            TopTrack(3L, "Chamber of Reflection", "Mac DeMarco", "Salad Days", if (withArt) COVER_URLS[2] else null, 5, 19 * 60_000L, 1_000L, 2_000L),
            TopTrack(4L, "Glimpse of Us (Live Acoustic Session)", "Joji", "SMITHEREENS", if (withArt) COVER_URLS[3] else null, 4, 15 * 60_000L, 1_000L, 2_000L),
            TopTrack(5L, "Veridis Quo", "Daft Punk", "Discovery", if (withArt) COVER_URLS[4] else null, 3, 17 * 60_000L, 1_000L, 2_000L),
        ).take(count)

    private fun sampleArtists(count: Int = 5, withArt: Boolean = true): List<TopArtist> =
        listOf(
            TopArtist(101L, "M83", 9, 36 * 60_000L, 2, 1_000L, 2_000L, imageUrl = if (withArt) COVER_URLS[0] else null),
            TopArtist(102L, "Radiohead", 8, 41 * 60_000L, 3, 1_000L, 2_000L, imageUrl = if (withArt) COVER_URLS[1] else null),
            TopArtist(103L, "Daft Punk", 6, 33 * 60_000L, 4, 1_000L, 2_000L, imageUrl = if (withArt) COVER_URLS[4] else null),
            TopArtist(104L, "Mac DeMarco", 5, 19 * 60_000L, 1, 1_000L, 2_000L, imageUrl = if (withArt) COVER_URLS[2] else null),
            TopArtist(105L, "Khruangbin", 4, 22 * 60_000L, 2, 1_000L, 2_000L, imageUrl = if (withArt) COVER_URLS[3] else null),
        ).take(count)

    private fun sampleHourly(): List<HourlyDistribution> =
        listOf(
            HourlyDistribution(0, 1, 4 * 60_000L),
            HourlyDistribution(7, 3, 12 * 60_000L),
            HourlyDistribution(8, 5, 19 * 60_000L),
            HourlyDistribution(9, 4, 15 * 60_000L),
            HourlyDistribution(10, 3, 11 * 60_000L),
            HourlyDistribution(13, 6, 24 * 60_000L),
            HourlyDistribution(14, 2, 8 * 60_000L),
            HourlyDistribution(18, 4, 16 * 60_000L),
            HourlyDistribution(21, 9, 36 * 60_000L),
        )

    private fun richState(
        sortBy: SortBy = SortBy.PLAY_COUNT,
        previousMs: Long = 112 * 60_000L,
        timeChangePercent: Double = 43.8,
        totalTimeMs: Long = 161 * 60_000L,
        withArt: Boolean = true,
    ): TodaysOverviewUiState =
        TodaysOverviewUiState(
            overview = ListeningOverview(
                totalListeningTimeMs = totalTimeMs,
                totalPlayCount = 37,
                uniqueTracksCount = 19,
                uniqueArtistsCount = 11,
                uniqueAlbumsCount = 7,
                averageSessionDurationMs = 28 * 60_000L,
                longestSessionMs = 54 * 60_000L,
                timeRange = TimeRange.TODAY,
            ),
            topTracks = sampleTracks(withArt = withArt),
            totalTracksCount = 19,
            topArtists = sampleArtists(withArt = withArt),
            totalArtistsCount = 11,
            hourlyDistribution = sampleHourly(),
            periodComparison = PeriodComparison(
                currentPeriodPlayCount = 37,
                previousPeriodPlayCount = if (previousMs > 0L) 26 else 0,
                currentPeriodTimeMs = totalTimeMs,
                previousPeriodTimeMs = previousMs,
                playCountChangePercent = if (previousMs > 0L) 42.3 else 0.0,
                timeChangePercent = timeChangePercent,
                trending = "up",
            ),
            sortBy = sortBy,
        )

    private fun capture(
        filename: String,
        uiState: TodaysOverviewUiState,
        currentHour: Int = 10,
        initialAccent: Color? = null,
        scrollToPx: Int = 0,
    ) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        val scrollState = ScrollState(initial = scrollToPx)
        try {
            compose.setContent {
                TempoTheme {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag(tag),
                    ) {
                        TodaysOverviewContent(
                            uiState = uiState,
                            onNavigateBack = {},
                            onViewAllStats = {},
                            onNavigateToTrack = {},
                            onNavigateToArtist = {},
                            onRefresh = {},
                            onSortBySelected = {},
                            onToggleShowAllTracks = {},
                            onToggleShowAllArtists = {},
                            currentDate = fixedDate,
                            currentHour = currentHour,
                            initialAccent = initialAccent,
                            scrollState = scrollState,
                        )
                    }
                }
            }
            repeat(15) {
                compose.waitForIdle()
                Thread.sleep(60L)
            }
            compose.waitForIdle()
            compose.onNodeWithTag(tag).captureRoboImage("build/outputs/roborazzi/$filename")
        } finally {
            Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }
    }

    @Test
    fun phoneNormal() {
        capture(
            filename = "today_overview_phone_normal.png",
            uiState = richState(),
        )
    }

    @Test
    fun noCoverArtFallback() {
        capture(
            filename = "today_overview_no_cover_fallback.png",
            uiState = richState(withArt = false),
        )
    }

    @Test
    @Config(qualifiers = "w360dp-h740dp-xxhdpi", fontScale = 1.3f)
    fun compactLargeFont() {
        capture(
            filename = "today_overview_compact_fontscale.png",
            uiState = richState(
                sortBy = SortBy.TOTAL_TIME,
                totalTimeMs = 768 * 60_000L, // 12h 48m stress-test
            ),
        )
    }

    @Test
    @Config(qualifiers = "w360dp-h740dp-xxhdpi", fontScale = 1.3f)
    fun compactLargeFontQuadrants() {
        capture(
            filename = "today_overview_compact_fontscale_quadrants.png",
            uiState = richState(
                sortBy = SortBy.TOTAL_TIME,
                totalTimeMs = 768 * 60_000L,
            ),
            scrollToPx = 780,
        )
    }

    @Test
    fun darkAccentAndZeroYesterday() {
        // Simulates a dark indigo album swatch (V=0.52, S=0.72) with 1 track and 0m yesterday
        capture(
            filename = "today_overview_dark_accent_zero_yesterday.png",
            uiState = richState(
                previousMs = 0L,
                timeChangePercent = 0.0,
                withArt = false,
            ).copy(
                topTracks = sampleTracks(1, withArt = false),
                totalTracksCount = 1,
                topArtists = sampleArtists(1, withArt = false),
                totalArtistsCount = 1,
            ),
            initialAccent = Color(0xFF252585),
        )
    }

    @Test
    fun darkAccentBottomAndCta() {
        capture(
            filename = "today_overview_dark_accent_bottom.png",
            uiState = richState(
                previousMs = 0L,
                timeChangePercent = 0.0,
                withArt = false,
            ).copy(
                topTracks = sampleTracks(1, withArt = false),
                totalTracksCount = 1,
                topArtists = sampleArtists(1, withArt = false),
                totalArtistsCount = 1,
            ),
            initialAccent = Color(0xFF252585),
            scrollToPx = 1100,
        )
    }

    @Test
    fun scrolledState() {
        capture(
            filename = "today_overview_scrolled.png",
            uiState = richState(),
            scrollToPx = 1200,
        )
    }

    @Test
    fun phoneBottomArtistsAndCta() {
        capture(
            filename = "today_overview_phone_bottom.png",
            uiState = richState(),
            scrollToPx = 2800,
        )
    }

    @Test
    @Config(qualifiers = "w960dp-h700dp-xhdpi")
    fun tabletExpanded() {
        capture(
            filename = "today_overview_tablet.png",
            uiState = richState(),
        )
    }

    @Test
    fun emptyDay() {
        capture(
            filename = "today_overview_empty.png",
            uiState = TodaysOverviewUiState(
                overview = ListeningOverview(
                    totalListeningTimeMs = 0L,
                    totalPlayCount = 0,
                    uniqueTracksCount = 0,
                    uniqueArtistsCount = 0,
                    uniqueAlbumsCount = 0,
                    averageSessionDurationMs = 0L,
                    longestSessionMs = 0L,
                    timeRange = TimeRange.TODAY,
                ),
            ),
        )
    }

    companion object {
        private val COVER_URLS = (0 until 5).map { "file:///qa/today_cover_$it.jpg" }
        private val COVER_PALETTES = listOf(
            0xFF38BDF8.toInt() to 0xFF1E3A8A.toInt(), // Deep sky cyan / cobalt (#1 cover)
            0xFF34D399.toInt() to 0xFF065F46.toInt(),
            0xFFF59E0B.toInt() to 0xFFB91C1C.toInt(),
            0xFF818CF8.toInt() to 0xFF1E1B4B.toInt(),
            0xFFF43F5E.toInt() to 0xFF6D28D9.toInt(),
        )

        private fun createCoverBitmap(index: Int): Bitmap {
            val size = 256
            val (top, bottom) = COVER_PALETTES[index % COVER_PALETTES.size]
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), top, bottom, Shader.TileMode.CLAMP)
            }
            canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)
            paint.shader = null
            paint.color = 0x55FFFFFF
            canvas.drawCircle(size * 0.35f, size * 0.35f, size * 0.24f, paint)
            paint.color = 0x44000000
            canvas.drawCircle(size * 0.72f, size * 0.68f, size * 0.28f, paint)
            return bmp
        }
    }
}
