package me.avinas.tempo.ui.stats

import android.app.Application
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import me.avinas.tempo.data.stats.TopArtist
import me.avinas.tempo.data.stats.TopTrack
import me.avinas.tempo.ui.design.RedesignAppearances
import me.avinas.tempo.ui.design.RedesignTestHost
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Stats multi-select: ticked rows and the selection bar in place of the period pill. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h900dp-xhdpi", application = Application::class)
class StatsSelectionScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    // Other screenshot tests install their own Coil loader and fail if one already exists.
    @OptIn(DelicateCoilApi::class)
    @After
    fun resetImageLoader() = SingletonImageLoader.reset()

    @Test
    fun artistsSelected() {
        val artists = listOf("Drake", "Drake - Topic", "drake.", "Future").mapIndexed { i, name ->
            TopArtist(artistId = i + 1L, artist = name, playCount = 900 - i * 200, totalTimeMs = (900 - i * 200) * 200_000L, uniqueTracks = 40 - i * 9, firstPlayed = 0, lastPlayed = 0)
        }
        compose.setContent {
            RedesignTestHost(RedesignAppearances.first().second, "host") {
                Column(Modifier.padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
                    HeroStatItem(item = artists[0], onClick = {}, selected = true)
                    artists.drop(1).forEachIndexed { i, a ->
                        RankedStatItem(rank = i + 2, item = a, onClick = {}, selected = i < 2, isFirst = i == 0, isLast = i == 2)
                    }
                }
                Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.BottomCenter) {
                    StatsSelectionBar(tab = StatsTab.TOP_ARTISTS, count = 3, onDone = {}, onAction = {})
                }
            }
        }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/library_edit_stats_artists.png")
    }

    @Test
    fun songsBar() {
        val song = TopTrack(1, "Hello", "Release", null, null, 40, 8_000_000, 0, 0)
        compose.setContent {
            RedesignTestHost(RedesignAppearances.first().second, "host") {
                Column(Modifier.padding(top = 24.dp)) {
                    RankedStatItem(rank = 2, item = song, onClick = {}, selected = true, isFirst = true, isLast = true)
                }
                Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.BottomCenter) {
                    StatsSelectionBar(tab = StatsTab.TOP_SONGS, count = 2, onDone = {}, onAction = {})
                }
            }
        }
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/library_edit_stats_songs.png")
    }
}
