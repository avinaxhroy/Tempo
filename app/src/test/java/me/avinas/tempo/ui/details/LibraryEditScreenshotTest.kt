package me.avinas.tempo.ui.details

import android.app.Application
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import me.avinas.tempo.data.analytics.NoOpAnalyticsTracker
import me.avinas.tempo.data.local.AppDatabase
import me.avinas.tempo.data.local.entities.Artist
import me.avinas.tempo.data.repository.ArtistMergeRepository
import me.avinas.tempo.data.stats.TopTrack
import me.avinas.tempo.ui.design.RedesignAppearances
import me.avinas.tempo.ui.design.RedesignTestHost
import androidx.compose.ui.graphics.Color
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.lang.reflect.Proxy

/** Library editing sheets: song multi-select and multi-artist merge. */
@OptIn(ExperimentalRoborazziApi::class, ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h900dp-xhdpi", application = Application::class)
class LibraryEditScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @OptIn(DelicateCoilApi::class)
    @After
    fun tearDown() {
        Dispatchers.resetMain()
        // Other screenshot tests install their own Coil loader and fail if one already exists.
        SingletonImageLoader.reset()
    }

    private val songs = listOf("Hello", "Hello (AI cover)", "Rolling in the Deep", "Skyfall", "Easy On Me").mapIndexed { i, title ->
        TopTrack(
            trackId = i + 1L, title = title, artist = "Release", album = if (i == 2) "21" else null,
            albumArtUrl = null, playCount = 40 - i * 7, totalTimeMs = (40 - i * 7) * 200_000L,
            firstPlayed = 0, lastPlayed = 0,
        )
    }

    @Test
    fun songSelection() {
        val appearance = RedesignAppearances.first().second
        compose.setContent {
            RedesignTestHost(appearance, "host") {
                ArtistAllSongsContent(
                    artistName = "Release", songs = songs, isLoading = false, error = null, searchQuery = "",
                    sort = ArtistSongsSort.PLAYS, accent = Color(0xFFE0B060), onSearchQueryChange = {}, onSortSelected = {},
                    onRetry = {}, onSelectSong = {}, onNavigateBack = {}, onEditSelection = { _, _ -> },
                )
            }
        }
        compose.onAllNodesWithText("Select").onFirst().performClick()
        compose.onAllNodesWithText("Hello").onFirst().performClick()
        compose.onAllNodesWithText("Hello (AI cover)").onFirst().performClick()
        compose.waitForIdle()
        captureScreenRoboImage("build/outputs/roborazzi/library_edit_song_selection.png")
    }

    @Test
    fun mergeArtists() {
        val source = Artist(id = 1, name = "Drake - Topic", imageUrl = null)
        val results = listOf(Artist(id = 2, name = "Drake", imageUrl = null), Artist(id = 3, name = "drake.", imageUrl = null), Artist(id = 4, name = "Drake & Future", imageUrl = null))
        val viewModel = MergeArtistViewModel(fakeMergeRepo(results))
        compose.setContent {
            RedesignTestHost(RedesignAppearances.first().second, "host") {
                ArtistMergeSearchDialog(source = source, onDismiss = {}, onMergeComplete = { _, _ -> }, viewModel = viewModel)
            }
        }
        compose.waitForIdle()
        dispatcher.scheduler.advanceUntilIdle()
        viewModel.onQueryChange("drake")
        dispatcher.scheduler.advanceUntilIdle()
        compose.waitForIdle()
        compose.onAllNodesWithText("Drake").onFirst().performClick()
        compose.onAllNodesWithText("drake.").onFirst().performClick()
        dispatcher.scheduler.advanceUntilIdle()
        compose.waitForIdle()
        captureScreenRoboImage("build/outputs/roborazzi/library_edit_merge_artists.png")
        viewModel.openConfirm()
        compose.waitForIdle()
        captureScreenRoboImage("build/outputs/roborazzi/library_edit_merge_keep.png")
    }

    private fun fakeMergeRepo(results: List<Artist>): ArtistMergeRepository {
        fun <T : Any> proxy(type: Class<T>): T =
            Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, m, _ -> if (m.returnType == List::class.java) emptyList<Any>() else null } as T
        val db = sun.misc.Unsafe::class.java.getDeclaredField("theUnsafe").let { f ->
            f.isAccessible = true
            (f.get(null) as sun.misc.Unsafe).allocateInstance(Class.forName("me.avinas.tempo.data.local.AppDatabase_Impl")) as AppDatabase
        }
        return object : ArtistMergeRepository(
            proxy(me.avinas.tempo.data.local.dao.ArtistAliasDao::class.java),
            proxy(me.avinas.tempo.data.local.dao.ArtistDao::class.java),
            proxy(me.avinas.tempo.data.local.dao.TrackArtistDao::class.java),
            proxy(me.avinas.tempo.data.local.dao.TrackDao::class.java),
            proxy(me.avinas.tempo.data.local.dao.AlbumDao::class.java),
            proxy(me.avinas.tempo.data.local.dao.ScrobbleArchiveDao::class.java),
            db,
            proxy(me.avinas.tempo.data.repository.StatsRepository::class.java),
            NoOpAnalyticsTracker(),
        ) {
            override suspend fun searchArtists(query: String, excludeArtistId: Long?) = results
            override suspend fun getPlayCounts(artistIds: List<Long>) = mapOf(1L to 12, 2L to 940, 3L to 3, 4L to 61).filterKeys { it in artistIds }
        }
    }
}
