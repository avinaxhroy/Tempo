package me.avinas.tempo.ui.history

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.background
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.runBlocking
import me.avinas.tempo.data.local.dao.HistoryItem
import me.avinas.tempo.ui.design.RedesignAppearances
import me.avinas.tempo.ui.design.RedesignTestHost
import me.avinas.tempo.ui.theme.Tempo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** History (DESIGN.md §7.8): the log as day cards under one pinned search bar. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h1500dp-xxhdpi", application = Application::class)
class HistoryRedesignScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val now = System.currentTimeMillis()
    private val minute = 60_000L

    private fun play(
        id: Long, title: String, artist: String, minutesAgo: Long,
        completion: Int = 96, type: String = "MUSIC", source: String = "com.spotify.music",
    ) = HistoryItem(
        id = id, track_id = id, timestamp = now - minutesAgo * minute, playDuration = 180_000L, completionPercentage = completion,
        title = title, artist = artist, album = null, content_type = type, album_art_url = null, source = source,
    )

    private val today = listOf(
        play(1, "Champakali", "Arpit Bala, Natiq", 4),
        play(2, "Boom Shaka", "KR\$NA, Dhanda Nyoliwala", 90, completion = 12),
        play(3, "The Daily: What the new budget means for rent", "The New York Times", 140, type = "PODCAST"),
        play(4, "80's Ke Songs", "Karma & Deep Kalsi", 200, source = "desktop:mac"),
    )
    private val yesterday = listOf(
        play(5, "Caramel Tax", "Dizlaw, Calm", 1_700),
        play(6, "WDTBU", "Karma, Uptown Slick", 1_760),
    )
    private val older = listOf(
        play(7, "LOVE CITY", "MC Insane", 4_300),
        play(8, "Softly", "Karan Aujla", 4_350),
        play(9, "A very long track title that should end in an ellipsis rather than wrap onto a second line", "An equally long artist name, Another Artist", 4_400),
    )

    private val populated = HistoryUiState(
        isLoading = false,
        groupedItems = mapOf(HistoryDayKey.Today to today, HistoryDayKey.Yesterday to yesterday, HistoryDayKey.Date("December 8, 2026") to older),
        hasMore = false,
        hasMoreLastFm = false,
    )

    private fun render(name: String, state: HistoryUiState, all: Boolean = false, listState: LazyListState = LazyListState(), scrollTo: Int? = null) {
        val current = mutableStateOf(RedesignAppearances.first())
        compose.setContent {
            RedesignTestHost(current.value.second, "history") {
                HistoryContent(state = state, contentBottomPadding = 96.dp, listState = listState)
            }
        }
        compose.waitForIdle()
        if (scrollTo != null) {
            compose.runOnIdle { runBlocking { listState.scrollToItem(scrollTo) } }
            compose.waitForIdle()
        }
        val appearances = if (all) RedesignAppearances else RedesignAppearances.take(1)
        appearances.forEach { entry ->
            current.value = entry
            compose.waitForIdle()
            compose.onNodeWithTag("history").captureRoboImage("build/outputs/roborazzi/liner_history_${name}_${entry.first}.png")
        }
    }

    @Test fun populated() = render("populated", populated, all = true)

    @Test
    fun withFiltersAndSearch() = render(
        "filtered",
        populated.copy(timeRange = HistoryTimeRange.LAST_7_DAYS, showSkips = false, searchQuery = "ka"),
    )

    @Test
    fun split() = render(
        "split",
        populated.copy(
            viewMode = HistoryViewMode.SEPARATED,
            recentBoundaryDate = now,
            hasArchiveData = true,
            archiveTrackCount = 2_300,
            archiveTotalPlays = 18_400,
            lastFmGroupedItems = mapOf(HistoryDayKey.Date("May 3, 2021") to listOf(play(20, "Softly", "Karan Aujla", 800_000, source = "fm.last.import"), play(21, "Tauba Tauba", "Karan Aujla", 800_010, source = "fm.last.import"))),
            hasMoreLastFm = true,
            archiveItems = listOf(
                ArchiveHistoryItem(1, 0L, "Fireflies", "Owl City", null, null, 212),
                ArchiveHistoryItem(2, 0L, "Mr. Brightside", "The Killers", null, null, 188),
            ),
            hasMoreArchive = true,
        ),
    )

    @Test fun loading() = render("loading", HistoryUiState(isLoading = true))

    @Test fun empty() = render("empty", HistoryUiState(isLoading = false, hasMore = false))

    @Test fun noMatches() = render("no_matches", HistoryUiState(isLoading = false, searchQuery = "zzzz", hasMore = false))

    @Test fun error() = render("error", HistoryUiState(isLoading = false, error = "Something went wrong while loading your listening history."))

    @Test
    @Config(qualifiers = "w411dp-h760dp-xxhdpi")
    fun scrolled() {
        val listState = LazyListState()
        render("scrolled", populated, listState = listState, scrollTo = 6)
    }

    @Test
    @Config(qualifiers = "w360dp-h1500dp-xxhdpi", fontScale = 1.3f)
    fun smallScreenLargeFont() = render("360_font130", populated)

    @Test
    fun sheets() {
        compose.setContent {
            RedesignTestHost(RedesignAppearances.first().second, "history") {
                Box(Modifier.fillMaxWidth().background(Tempo.colors.surface1).navigationBarsPadding()) {
                    androidx.compose.foundation.layout.Column {
                        HistoryFilterSheetContent(currentShowSkips = false, currentTimeRange = HistoryTimeRange.LAST_7_DAYS, onApply = { _, _ -> }, onReset = {})
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("history").captureRoboImage("build/outputs/roborazzi/liner_history_filter_sheet.png")
    }
}
