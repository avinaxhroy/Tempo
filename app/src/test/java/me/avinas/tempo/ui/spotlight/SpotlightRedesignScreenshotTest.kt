package me.avinas.tempo.ui.spotlight

import android.app.Application
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import coil3.ColorImage
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.asImage
import coil3.test.FakeImageLoaderEngine
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.runBlocking
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.ui.design.RedesignAppearances
import me.avinas.tempo.ui.design.RedesignTestHost
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Spotlight as the sleeve of the period: story cover, findings, footer.
 * ./gradlew :app:recordRoborazziDebug --tests '*SpotlightRedesignScreenshotTest*'
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h5200dp-xxhdpi", application = Application::class)
class SpotlightRedesignScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    /** Stand-in artwork with real tone and shape, so photo-led scenes can be judged off-device. */
    private fun art(top: Int, bottom: Int, blob: Int): coil3.Image {
        val bmp = android.graphics.Bitmap.createBitmap(400, 400, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        paint.shader = android.graphics.LinearGradient(0f, 0f, 400f, 400f, top, bottom, android.graphics.Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 400f, 400f, paint)
        paint.shader = android.graphics.RadialGradient(250f, 170f, 150f, blob, 0x00000000, android.graphics.Shader.TileMode.CLAMP)
        canvas.drawCircle(250f, 170f, 150f, paint)
        paint.shader = null
        paint.color = 0x55000000
        canvas.drawCircle(160f, 300f, 70f, paint)
        return bmp.asImage()
    }

    @Before
    fun fakeArt() {
        val engine = FakeImageLoaderEngine.Builder()
            .intercept("file:///qa/cover.jpg", art(0xFFB8402E.toInt(), 0xFF2A1240.toInt(), 0xFFFFC069.toInt()))
            .intercept("file:///qa/artist.jpg", art(0xFF1F4E79.toInt(), 0xFF0B0F1C.toInt(), 0xFFE6D2B5.toInt()))
            .intercept("file:///qa/old.jpg", art(0xFF5C7A3A.toInt(), 0xFF1C2410.toInt(), 0xFFF2E3A0.toInt()))
            .default(ColorImage(0xFF222A2A.toInt()))
            .build()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        SingletonImageLoader.setSafe { ImageLoader.Builder(context).components { add(engine) }.build() }
    }

    private val cards = listOf(
        SpotlightCardData.Discovery(
            discoveryType = "The Orbiter", newContentPercentage = 38, varietyScore = 60, topNewArtist = "Karan Aujla",
            description = "Perfectly balanced. You explored new sounds like Karan Aujla while keeping 62% of your listening grounded in favorites.",
        ),
        SpotlightCardData.DeepDive(durationMinutes = 192, date = "Recently", timeOfDay = "The Zone", topArtist = null),
        SpotlightCardData.CosmicClock(
            dayPercentage = 34, nightPercentage = 66, dayTopGenre = "", nightTopGenre = "", sunListenerType = "Moon Owl",
            hourlyLevels = listOf(20, 10, 4, 0, 0, 0, 0, 6, 14, 18, 22, 26, 30, 24, 20, 28, 34, 40, 52, 64, 78, 100, 92, 60),
        ),
        SpotlightCardData.NewObsession(artistName = "Seedhe Maut", artistImageUrl = "file:///qa/artist.jpg", playCount = 46, daysKnown = 18, percentOfListening = 14),
        SpotlightCardData.EarlyAdopter(artistName = "Karan Aujla", artistImageUrl = "file:///qa/artist.jpg", discoveryDate = "2026-11-23", daysBeforeMainstream = 0),
        SpotlightCardData.ForgottenFavorite(songTitle = "Champakali", artistName = "Arpit Bala, Natiq", albumArtUrl = "file:///qa/old.jpg", peakDate = "", daysSinceLastPlay = 143),
        SpotlightCardData.WeekendWarrior(weekdayAverage = 18, weekendAverage = 31, warriorType = "Weekend Warrior", percentageDifference = 26),
        SpotlightCardData.ArtistLoyalty(artistName = "KR\$NA", artistImageUrl = "file:///qa/cover.jpg", uniqueTrackCount = 23, topTrackName = "", loyaltyScore = 0),
    )

    private val ready = SpotlightUiState(cards = cards, isLoading = false, storyLoading = false, selectedTimeRange = TimeRange.THIS_MONTH)

    private fun render(
        name: String,
        state: SpotlightUiState,
        countdown: StoryCountdown? = null,
        all: Boolean = false,
        scrollTo: Int? = null,
        art: String? = "file:///qa/cover.jpg",
    ) {
        val current = mutableStateOf(RedesignAppearances.first())
        val listState = LazyListState()
        compose.setContent {
            RedesignTestHost(current.value.second, "spotlight") {
                SpotlightContent(
                    state = state, periodLabel = "December", leadArtUrl = art,
                    onBack = {}, onPlayStory = {}, onRetryStory = {}, onPeriodSelected = {}, onShareCard = {}, onOpenArtist = {},
                    countdown = countdown, listState = listState,
                )
            }
        }
        compose.waitForIdle()
        if (scrollTo != null) {
            compose.runOnIdle { runBlocking { listState.scrollToItem(scrollTo) } }
            compose.waitForIdle()
        }
        (if (all) RedesignAppearances else RedesignAppearances.take(1)).forEach { entry ->
            current.value = entry
            compose.waitForIdle()
            compose.onNodeWithTag("spotlight").captureRoboImage("build/outputs/roborazzi/liner_spotlight_${name}_${entry.first}.png")
        }
    }

    @Test fun ready() = render("ready", ready, all = true)

    @Test fun locked() = render(
        "locked",
        ready.copy(isStoryLocked = true, storyLockMessage = "Your December Wrapped arrives on Dec 31"),
        countdown = StoryCountdown(progress = 10f / 30f, daysToGo = 20),
    )

    @Test fun composing() = render("composing", ready.copy(storyLoading = true, selectedTimeRange = TimeRange.THIS_WEEK))

    @Test fun storyFailed() = render("story_failed", ready.copy(storyError = true))

    @Test fun nothingYet() = render("empty", ready.copy(cards = emptyList(), storyError = true), art = null)

    @Test fun loading() = render("loading", ready.copy(isLoading = true))

    @Config(qualifiers = "w411dp-h915dp-xxhdpi")
    @Test fun scrolled() = render("scrolled", ready, scrollTo = 3)

    @Config(qualifiers = "w360dp-h5200dp-xxhdpi")
    @Test fun narrow() = render("narrow", ready)
}
