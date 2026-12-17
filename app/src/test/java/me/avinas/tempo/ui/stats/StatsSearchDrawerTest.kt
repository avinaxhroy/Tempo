package me.avinas.tempo.ui.stats

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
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

    private fun fakeStatsRepository(itemCount: Int = 15): StatsRepository {
        val sampleTracks = (1..itemCount).map { idx ->
            TopTrack(
                trackId = idx.toLong(),
                title = if (idx == 1) "Midnight City" else "Track $idx",
                artist = "M83",
                album = "Hurry Up, We're Dreaming",
                albumArtUrl = null,
                playCount = 30 - idx,
                totalTimeMs = 240_000L,
                firstPlayed = 1_000L,
                lastPlayed = 2_000L,
            )
        }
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
                    items = sampleTracks,
                    totalCount = sampleTracks.size,
                    page = 0,
                    pageSize = 20,
                    hasMore = false,
                )
                "searchTopTracks" -> sampleTracks.take(1)
                else -> error("Unexpected StatsRepository call: ${method.name}")
            }
        } as StatsRepository
    }

    @Test
    fun inlineSearchFieldIsVisibleAtTopAndAcceptsInput() {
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

        // Inline SearchField is visible right below the masthead, uniform with History.
        compose.onNodeWithText("Search songs, artists, albums…").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performClick()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).assertIsFocused()

        compose.onNode(hasSetTextAction()).performTextInput("Midnight")
        compose.waitForIdle()
        assertEquals("Midnight", viewModel.uiState.value.searchQuery)

        // Submitting search via IME clears focus while keeping the query in the inline SearchField.
        compose.onNode(hasSetTextAction()).performImeAction()
        compose.waitForIdle()
        compose.onNodeWithText("Midnight").assertIsDisplayed()

        // Clear button resets the query.
        compose.onNodeWithContentDescription("Clear search").assertIsDisplayed().performClick()
        compose.waitForIdle()
        assertEquals("", viewModel.uiState.value.searchQuery)
    }

    @Test
    fun scrolledStickyPillSearchStaysFocusedWhileTyping() {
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

        // Scroll past the masthead and inline search row so StickyPillBar appears.
        compose.onRoot().performTouchInput {
            swipeUp(startY = height * 0.8f, endY = height * 0.2f)
        }
        compose.mainClock.advanceTimeBy(300)
        compose.waitForIdle()

        compose.onNodeWithText("Search songs, artists, albums…").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performClick()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).assertIsFocused()

        // Typing resets scroll to 0, yet the StickyPillBar must stay open and focused.
        compose.onNode(hasSetTextAction()).performTextInput("Midnight")
        compose.mainClock.advanceTimeBy(400)
        compose.waitForIdle()
        assertEquals("Midnight", viewModel.uiState.value.searchQuery)
        compose.onNode(hasSetTextAction() and isFocused()).assertIsDisplayed()
        compose.onAllNodesWithContentDescription("Share").onFirst().assertIsDisplayed()
    }

    @Test
    fun clickingOutsideClearsSearchFocus() {
        val viewModel = StatsViewModel(fakeStatsRepository(itemCount = 1), RefreshCoordinator())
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
        compose.onNode(hasSetTextAction()).performClick()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).assertIsFocused()

        // Tap on empty space below the single list item.
        compose.onRoot().performTouchInput {
            click(Offset(centerX, height * 0.7f))
        }
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).assertIsNotFocused()
    }
}
