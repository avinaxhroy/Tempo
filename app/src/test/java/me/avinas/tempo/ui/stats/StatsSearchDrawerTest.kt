package me.avinas.tempo.ui.stats

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import kotlinx.coroutines.flow.emptyFlow
import me.avinas.tempo.data.local.dao.UserPreferencesDao
import me.avinas.tempo.data.local.entities.UserPreferences
import me.avinas.tempo.data.repository.RefreshCoordinator
import me.avinas.tempo.data.repository.StatsRepository
import me.avinas.tempo.data.stats.ListeningOverview
import me.avinas.tempo.data.stats.PaginatedResult
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.data.stats.TopTrack
import me.avinas.tempo.ui.components.LocalWalkthroughController
import me.avinas.tempo.ui.components.WalkthroughController
import me.avinas.tempo.ui.theme.TempoTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = Application::class)
class StatsSearchDrawerTest {

    @get:Rule
    val compose = createComposeRule()

    private fun fakeWalkthroughController(): WalkthroughController {
        val prefs = UserPreferences(
            hasSeenSpotlightTutorial = true,
            hasSeenStatsSortTutorial = true,
            hasSeenStatsItemClickTutorial = true,
            hasSeenHistoryCoachMark = true,
        )
        val dao = Proxy.newProxyInstance(
            UserPreferencesDao::class.java.classLoader,
            arrayOf(UserPreferencesDao::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "preferences" -> emptyFlow<UserPreferences?>()
                "getSync" -> prefs
                "upsert" -> Unit
                else -> null
            }
        } as UserPreferencesDao
        return WalkthroughController(dao)
    }

    private fun fakeStatsRepository(): StatsRepository {
        val sampleTrack = TopTrack(
            trackId = 1L,
            title = "Midnight City",
            artist = "M83",
            album = "Hurry Up, We're Dreaming",
            albumArtUrl = null,
            playCount = 12,
            totalTimeMs = 240_000L,
            firstPlayed = 1_000L,
            lastPlayed = 2_000L,
        )
        val overview = ListeningOverview(
            totalListeningTimeMs = 240_000L,
            totalPlayCount = 12,
            uniqueTracksCount = 1,
            uniqueArtistsCount = 1,
            uniqueAlbumsCount = 1,
            averageSessionDurationMs = 240_000L,
            longestSessionMs = 240_000L,
            timeRange = TimeRange.THIS_WEEK,
        )
        return Proxy.newProxyInstance(
            StatsRepository::class.java.classLoader,
            arrayOf(StatsRepository::class.java),
        ) { _, method, args ->
            val actualArgs = args ?: emptyArray()
            when (method.name) {
                "observeListeningOverview" -> emptyFlow<ListeningOverview>()
                "observeMetadataUpdates" -> emptyFlow<Unit>()
                "invalidateCache" -> Unit
                "getListeningOverview" -> overview.copy(timeRange = actualArgs[0] as TimeRange)
                "getTopTracks" -> PaginatedResult(
                    items = listOf(sampleTrack),
                    totalCount = 1,
                    page = 0,
                    pageSize = 20,
                    hasMore = false,
                )
                "searchTopTracks" -> listOf(sampleTrack)
                else -> error("Unexpected StatsRepository call: ${method.name}")
            }
        } as StatsRepository
    }

    @Test
    fun clickingSearchIconOpensFloatingSearchDrawerAndAcceptsInput() {
        val viewModel = StatsViewModel(fakeStatsRepository(), RefreshCoordinator())
        compose.setContent {
            TempoTheme {
                CompositionLocalProvider(LocalWalkthroughController provides fakeWalkthroughController()) {
                    StatsScreen(
                        viewModel = viewModel,
                        onNavigateToTrack = {},
                        onNavigateToArtist = {},
                        onNavigateToAlbum = { _, _ -> true },
                        onNavigateToSupportedApps = {},
                    )
                }
            }
        }

        compose.waitForIdle()

        // Search bar pill is hidden initially at scroll top.
        compose.onNodeWithText("Search songs, artists, albums…").assertDoesNotExist()

        // Tap the search icon in StatsInlineHeader.
        compose.onNodeWithContentDescription("Search").performClick()

        // Allow slide-in delay (120ms) and enter animation to settle; pill must remain open and focused.
        compose.mainClock.advanceTimeBy(300)
        compose.waitForIdle()

        compose.onNodeWithText("Search songs, artists, albums…").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).assertIsFocused()

        // Typing updates the search query.
        compose.onNode(hasSetTextAction()).performTextInput("Midnight")
        compose.waitForIdle()
        assertEquals("Midnight", viewModel.uiState.value.searchQuery)

        // Submitting search via IME clears focus and closes the floating drawer when at scroll top,
        // leaving the active search chip visible in the header.
        compose.onNode(hasSetTextAction()).performImeAction()
        compose.mainClock.advanceTimeBy(250)
        compose.waitForIdle()

        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        compose.onNodeWithText("Search: Midnight").assertIsDisplayed()
    }

    @Test
    fun clickingBackButtonInsideDrawerClosesSearchDrawer() {
        val viewModel = StatsViewModel(fakeStatsRepository(), RefreshCoordinator())
        compose.setContent {
            TempoTheme {
                CompositionLocalProvider(LocalWalkthroughController provides fakeWalkthroughController()) {
                    StatsScreen(
                        viewModel = viewModel,
                        onNavigateToTrack = {},
                        onNavigateToArtist = {},
                        onNavigateToAlbum = { _, _ -> true },
                        onNavigateToSupportedApps = {},
                    )
                }
            }
        }

        compose.waitForIdle()
        compose.onNodeWithContentDescription("Search").performClick()
        compose.mainClock.advanceTimeBy(300)
        compose.waitForIdle()

        compose.onNodeWithContentDescription("Close search").assertIsDisplayed().performClick()
        compose.mainClock.advanceTimeBy(300)
        compose.waitForIdle()

        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        compose.onNodeWithContentDescription("Search").assertIsDisplayed()
    }

    @Test
    fun clickingOutsideDrawerOnEmptyScreenClosesSearchDrawer() {
        val viewModel = StatsViewModel(fakeStatsRepository(), RefreshCoordinator())
        compose.setContent {
            TempoTheme {
                CompositionLocalProvider(LocalWalkthroughController provides fakeWalkthroughController()) {
                    StatsScreen(
                        viewModel = viewModel,
                        onNavigateToTrack = {},
                        onNavigateToArtist = {},
                        onNavigateToAlbum = { _, _ -> true },
                        onNavigateToSupportedApps = {},
                    )
                }
            }
        }

        compose.waitForIdle()
        compose.onNodeWithContentDescription("Search").performClick()
        compose.mainClock.advanceTimeBy(300)
        compose.waitForIdle()

        compose.onNode(hasSetTextAction()).assertIsDisplayed()

        // Tap on empty space below the list items.
        compose.onRoot().performTouchInput {
            click(Offset(centerX, height * 0.7f))
        }
        compose.mainClock.advanceTimeBy(300)
        compose.waitForIdle()

        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        compose.onNodeWithContentDescription("Search").assertIsDisplayed()
    }
}
