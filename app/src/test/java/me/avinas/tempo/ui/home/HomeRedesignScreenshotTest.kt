package me.avinas.tempo.ui.home

import android.app.Application
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.ui.design.LinerFixtures
import me.avinas.tempo.ui.design.RedesignAppearances
import me.avinas.tempo.ui.design.RedesignTestHost
import me.avinas.tempo.ui.theme.Appearance
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/** Home (DESIGN.md §7.1) in each test appearance and state. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h1600dp-xxhdpi", application = Application::class)
class HomeRedesignScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private fun populated(range: TimeRange = TimeRange.THIS_WEEK): HomeUiState {
        val today = LocalDate.now()
        val monday = today.minusDays(today.dayOfWeek.value - 1L)
        val minutes = listOf(95L, 140, 60, 210, 250, 180, 120)
        val daily = minutes.mapIndexedNotNull { i, m ->
            val d = monday.plusDays(i.toLong())
            if (d.isAfter(today)) null else me.avinas.tempo.data.stats.DailyListening(d.toString(), 20, m * 60_000, 15, 8)
        }
        return HomeUiState(
            selectedTimeRange = range,
            hasData = true,
            userName = "Avinash",
            listeningOverview = LinerFixtures.overview(range, 1002 * 60_000L, 310),
            periodComparison = LinerFixtures.comparison,
            dailyAvgMinutes = 143, activeDaysCount = today.dayOfWeek.value, totalDaysCount = today.dayOfWeek.value, peakDayMinutes = 250,
            topTrack = LinerFixtures.tracks.first(),
            topTracks = LinerFixtures.tracks.take(5),
            topArtist = LinerFixtures.artist,
            bars = PeriodBuckets.build(range, daily, today, today.minusMonths(3)),
            todayOverview = LinerFixtures.overview(TimeRange.TODAY, 72 * 60_000L, 18),
            todayTopTrack = LinerFixtures.tracks[2],
            todayHourlyDistribution = LinerFixtures.hourly,
        )
    }

    private fun render(name: String, state: HomeUiState, appearances: List<Pair<String, Appearance>> = RedesignAppearances.take(1), loading: Boolean = false) {
        val current = mutableStateOf(appearances.first())
        compose.setContent {
            RedesignTestHost(current.value.second, "home") {
                HomeContent(
                    state = state,
                    insights = LinerFixtures.insights,
                    isLoading = loading,
                    level = HomeLevel(24, 0.64f),
                    storyAvailable = true,
                    storyViewed = false,
                    contentBottomPadding = 24.dp,
                    listState = LazyListState(),
                    onPeriodSelected = {}, onOpenProfile = {}, onOpenStats = {}, onOpenSpotlight = {},
                    onOpenTrack = {}, onOpenArtist = {}, onOpenToday = {}, onOpenSupportedApps = {}, onRetry = {},
                )
            }
        }
        appearances.forEach { entry ->
            current.value = entry
            compose.waitForIdle()
            compose.onNodeWithTag("home").captureRoboImage("build/outputs/roborazzi/liner_home_${name}_${entry.first}.png")
        }
    }

    @Test fun populatedInEveryAppearance() = render("week", populated(), RedesignAppearances)

    @Test fun year() = render("year", populated(TimeRange.THIS_YEAR))

    @Test fun loading() = render("loading", HomeUiState(), loading = true)

    @Test fun newUser() = render("new_user", HomeUiState(isNewUser = true))

    @Test fun emptyPeriod() = render("empty", HomeUiState(selectedTimeRange = TimeRange.THIS_MONTH))

    @Test
    @Config(qualifiers = "w360dp-h1400dp-xxhdpi")
    fun smallPhoneLargeText() {
        org.robolectric.RuntimeEnvironment.setFontScale(1.3f)
        render("360_font130", populated())
    }

    private fun cover(name: String, colors: IntArray): String {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>()
        val file = java.io.File(context.cacheDir, "$name.png")
        val bmp = android.graphics.Bitmap.createBitmap(160, 160, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        val paint = android.graphics.Paint().apply {
            shader = android.graphics.LinearGradient(0f, 0f, 160f, 160f, colors, null, android.graphics.Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, 160f, 160f, paint)
        // A few shapes so the blur has structure, like a real cover.
        val dot = android.graphics.Paint().apply { color = 0xFFFFE0A0.toInt() }
        canvas.drawCircle(50f, 60f, 22f, dot)
        dot.color = 0xFF101010.toInt()
        canvas.drawRect(90f, 90f, 150f, 150f, dot)
        file.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        return "file://${file.absolutePath}"
    }

    @Test
    fun withArtwork() {
        val trackArt = cover("liner_track", intArrayOf(0xFFB23A1E.toInt(), 0xFFE8A33A.toInt(), 0xFF3B1E14.toInt()))
        val artistArt = cover("liner_artist", intArrayOf(0xFF0E0E0E.toInt(), 0xFFC62828.toInt(), 0xFF2A0A0A.toInt()))
        val base = populated()
        val state = base.copy(
            topTracks = base.topTracks.mapIndexed { i, t -> if (i == 0) t.copy(albumArtUrl = trackArt) else t },
            topArtist = base.topArtist?.copy(imageUrl = artistArt),
            spotlightTopTrack = base.topTracks.first().copy(albumArtUrl = trackArt),
        )
        compose.setContent {
            RedesignTestHost(RedesignAppearances.first().second, "home") {
                HomeContent(
                    state = state, insights = LinerFixtures.insights, isLoading = false, level = HomeLevel(24, 0.64f),
                    storyAvailable = true, storyViewed = false, contentBottomPadding = 24.dp, listState = LazyListState(),
                    onPeriodSelected = {}, onOpenProfile = {}, onOpenStats = {}, onOpenSpotlight = {},
                    onOpenTrack = {}, onOpenArtist = {}, onOpenToday = {}, onOpenSupportedApps = {}, onRetry = {},
                )
            }
        }
        repeat(4) {
            Thread.sleep(250)
            compose.mainClock.advanceTimeBy(600)
            compose.waitForIdle()
        }
        compose.onNodeWithTag("home").captureRoboImage("build/outputs/roborazzi/liner_home_artwork.png")
    }
}
