package me.avinas.tempo.ui.stats

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.flow.emptyFlow
import me.avinas.tempo.data.local.dao.UserPreferencesDao
import me.avinas.tempo.data.local.entities.UserPreferences
import me.avinas.tempo.data.repository.RefreshCoordinator
import me.avinas.tempo.data.repository.StatsRepository
import me.avinas.tempo.data.stats.AudioFeaturesStats
import me.avinas.tempo.data.stats.DayOfWeekDistribution
import me.avinas.tempo.data.stats.DiscoveryStats
import me.avinas.tempo.data.stats.PaginatedResult
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.data.stats.TopGenre
import me.avinas.tempo.ui.components.LocalWalkthroughController
import me.avinas.tempo.ui.components.WalkthroughController
import me.avinas.tempo.ui.design.LinerFixtures
import me.avinas.tempo.ui.design.RedesignAppearances
import me.avinas.tempo.ui.design.RedesignTestHost
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.lang.reflect.Proxy

/** Stats (DESIGN.md §7.2), Charts and Patterns, rendered through the real screen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h1500dp-xxhdpi", application = Application::class)
class StatsRedesignScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private fun walkthrough(): WalkthroughController {
        val prefs = UserPreferences(hasSeenSpotlightTutorial = true, hasSeenStatsSortTutorial = true, hasSeenStatsItemClickTutorial = true, hasSeenHistoryCoachMark = true)
        val dao = Proxy.newProxyInstance(UserPreferencesDao::class.java.classLoader, arrayOf(UserPreferencesDao::class.java)) { _, m, _ ->
            when (m.name) {
                "preferences" -> emptyFlow<UserPreferences?>()
                "getSync" -> prefs
                else -> Unit
            }
        } as UserPreferencesDao
        return WalkthroughController(dao)
    }

    private fun repo(): StatsRepository = Proxy.newProxyInstance(StatsRepository::class.java.classLoader, arrayOf(StatsRepository::class.java)) { _, m, args ->
        when (m.name) {
            "observeListeningOverview" -> emptyFlow<Any>()
            "observeMetadataUpdates" -> emptyFlow<Unit>()
            "invalidateCache" -> Unit
            "getListeningOverview" -> LinerFixtures.overview(args!![0] as TimeRange, 1002 * 60_000L, 310)
            "getTopTracks" -> PaginatedResult(LinerFixtures.tracks, 6, 0, 20, false)
            "getHourlyDistribution" -> LinerFixtures.hourly
            "getDayOfWeekDistribution" -> (1..7).map { DayOfWeekDistribution(it, 20, listOf(95L, 140, 60, 210, 250, 180, 120)[it - 1] * 60_000) }
            "getDiscoveryStats" -> DiscoveryStats(14, 63, 102, 0.38, 3.2, "Karan Aujla", "Softly")
            "getTopGenres" -> listOf(TopGenre("hip-hop", 120, 41 * 3_600_000L, 12), TopGenre("punjabi", 80, 22 * 3_600_000L, 8), TopGenre("desi pop", 40, 9 * 3_600_000L, 6))
            "getAudioFeaturesStats" -> AudioFeaturesStats(0.78f, 0.66f, 0.52f, 124f, 0.18f, 0.02f, 0.1f, -6f, 120, "Upbeat", "stable")
            "getInsights" -> LinerFixtures.insights
            else -> error("Unexpected call ${m.name}")
        }
    } as StatsRepository

    private fun render(name: String, patterns: Boolean) {
        val current = androidx.compose.runtime.mutableStateOf(RedesignAppearances.first())
        val vm = StatsViewModel(repo(), RefreshCoordinator())
        val controller = walkthrough()
        compose.setContent {
            RedesignTestHost(current.value.second, "stats") {
                CompositionLocalProvider(LocalWalkthroughController provides controller) {
                    StatsScreen(viewModel = vm, onNavigateToTrack = {}, onNavigateToArtist = {}, onNavigateToAlbum = { _, _ -> true }, onNavigateToSupportedApps = {})
                }
            }
        }
        compose.waitForIdle()
        val appearances = RedesignAppearances
        appearances.forEach { entry ->
            current.value = entry
            compose.waitForIdle()
            compose.onNodeWithTag("stats").captureRoboImage("build/outputs/roborazzi/liner_stats_${name}_${entry.first}.png")
        }
    }

    @Test fun charts() = render("charts", patterns = false)

    @Test
    fun patterns() {
        val r = repo()
        val data = kotlinx.coroutines.runBlocking {
            me.avinas.tempo.ui.patterns.PatternsData(
                r.getHourlyDistribution(TimeRange.THIS_WEEK),
                r.getDayOfWeekDistribution(TimeRange.THIS_WEEK),
                r.getDiscoveryStats(TimeRange.THIS_WEEK, false),
                r.getTopGenres(TimeRange.THIS_WEEK, 5),
                r.getAudioFeaturesStats(TimeRange.THIS_WEEK, false),
                r.getInsights(TimeRange.THIS_WEEK, false),
            )
        }
        compose.setContent {
            RedesignTestHost(RedesignAppearances.first().second, "patterns") {
                me.avinas.tempo.ui.patterns.PatternsScreenContent(
                    state = me.avinas.tempo.ui.patterns.PatternsUiState(TimeRange.THIS_WEEK, data),
                    onBack = {}, onPeriodSelected = {}, onCheckSupportedApps = {},
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("patterns").captureRoboImage("build/outputs/roborazzi/liner_patterns_ink_brass.png")
    }
}
