package me.avinas.tempo.ui.spotlight

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.test.junit4.createComposeRule
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class SpotlightStoryTimerTest {

    @get:Rule
    val compose = createComposeRule()

    private object ZeroMotionDurationScale : MotionDurationScale {
        override val scaleFactor: Float = 0f
    }

    @Test
    fun `timer ignores zero motion duration scale and takes full 15 seconds`() {
        compose.mainClock.autoAdvance = false
        val progress = mutableFloatStateOf(0f)
        var done by mutableStateOf(false)

        compose.setContent {
            LaunchedEffect(Unit) {
                withContext(ZeroMotionDurationScale) {
                    runStorySlideTimer(progress)
                    done = true
                }
            }
        }

        compose.mainClock.advanceTimeByFrame()
        assertFalse(done)

        compose.mainClock.advanceTimeBy(1_000L)
        assertFalse(done)
        assertTrue("Expected progress ~0.067 after 1s, was ${progress.floatValue}", progress.floatValue in 0.04f..0.10f)

        compose.mainClock.advanceTimeBy(4_000L)
        assertFalse(done)
        assertTrue("Expected progress ~0.333 after 5s, was ${progress.floatValue}", progress.floatValue in 0.30f..0.38f)

        compose.mainClock.advanceTimeBy(9_000L)
        assertFalse(done)
        assertTrue("Expected progress ~0.933 after 14s, was ${progress.floatValue}", progress.floatValue in 0.90f..0.98f)

        compose.mainClock.advanceTimeBy(2_000L)
        assertTrue(done)
        assertEquals(1f, progress.floatValue, 0.001f)
    }

    @Test
    fun `pause and release under zero duration scale resumes remaining time without fast forwarding`() {
        compose.mainClock.autoAdvance = false
        val pageCount = 3
        val currentPage = mutableIntStateOf(0)
        val isPaused = mutableStateOf(false)
        val progress = mutableFloatStateOf(0f)
        var closed by mutableStateOf(false)

        compose.setContent {
            val timerPageIndex = remember { mutableIntStateOf(-1) }
            LaunchedEffect(currentPage.intValue, isPaused.value) {
                if (!isPaused.value && !closed) {
                    withContext(ZeroMotionDurationScale) {
                        if (timerPageIndex.intValue != currentPage.intValue) {
                            progress.floatValue = 0f
                            timerPageIndex.intValue = currentPage.intValue
                        }
                        runStorySlideTimer(progress)
                        if (currentPage.intValue < pageCount - 1) {
                            currentPage.intValue += 1
                        } else {
                            closed = true
                        }
                    }
                }
            }
        }

        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(5_000L)
        assertEquals(0, currentPage.intValue)
        assertFalse(closed)
        val progressAtPause = progress.floatValue
        assertTrue("Expected progress ~0.333 after 5s, was $progressAtPause", progressAtPause in 0.30f..0.38f)

        // Pause for longer than an entire slide duration; timer must stay frozen.
        isPaused.value = true
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(20_000L)
        assertEquals(0, currentPage.intValue)
        assertFalse(closed)
        assertEquals(progressAtPause, progress.floatValue, 0.02f)

        // Release pause; must resume remaining ~10s instead of fast-forwarding out.
        isPaused.value = false
        compose.waitForIdle()
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(2_000L)
        assertEquals(0, currentPage.intValue)
        assertFalse(closed)
        assertTrue("Expected progress ~0.467 after 2s resumed, was ${progress.floatValue}", progress.floatValue in 0.42f..0.52f)

        // Finish remaining ~8s on page 0 -> advances to page 1.
        compose.mainClock.advanceTimeBy(9_000L)
        assertEquals(1, currentPage.intValue)
        assertFalse(closed)

        // Full 15s on page 1 -> advances to page 2.
        compose.mainClock.advanceTimeBy(16_000L)
        assertEquals(2, currentPage.intValue)
        assertFalse(closed)

        // Full 15s on page 2 -> closes story.
        compose.mainClock.advanceTimeBy(16_000L)
        assertTrue(closed)
    }

    @Test
    fun `manual page change resets progress and restarts 15 second timer`() {
        compose.mainClock.autoAdvance = false
        val pageCount = 3
        val currentPage = mutableIntStateOf(0)
        val progress = mutableFloatStateOf(0f)
        var closed by mutableStateOf(false)

        compose.setContent {
            val timerPageIndex = remember { mutableIntStateOf(-1) }
            LaunchedEffect(currentPage.intValue) {
                if (!closed) {
                    withContext(ZeroMotionDurationScale) {
                        if (timerPageIndex.intValue != currentPage.intValue) {
                            progress.floatValue = 0f
                            timerPageIndex.intValue = currentPage.intValue
                        }
                        runStorySlideTimer(progress)
                        if (currentPage.intValue < pageCount - 1) {
                            currentPage.intValue += 1
                        } else {
                            closed = true
                        }
                    }
                }
            }
        }

        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(5_000L)
        assertEquals(0, currentPage.intValue)
        assertTrue(progress.floatValue in 0.30f..0.38f)

        // Simulate user tapping to advance manually to page 1.
        currentPage.intValue = 1
        compose.waitForIdle()
        compose.mainClock.advanceTimeByFrame()
        assertEquals(0f, progress.floatValue, 0.03f)

        // After 10s on page 1, should still be on page 1 (not using page 0's elapsed time).
        compose.mainClock.advanceTimeBy(10_000L)
        assertEquals(1, currentPage.intValue)
        assertFalse(closed)
        assertTrue("Expected progress ~0.667 after 10s on page 1, was ${progress.floatValue}", progress.floatValue in 0.62f..0.72f)

        // After 6s more (>15s total on page 1), advances to page 2.
        compose.mainClock.advanceTimeBy(6_000L)
        assertEquals(2, currentPage.intValue)
        assertFalse(closed)
    }

    @Test
    fun `empty story pages closes immediately without waiting 15 seconds`() {
        var closed by mutableStateOf(false)
        compose.setContent {
            SpotlightStoryScreen(
                storyPages = emptyList(),
                onClose = { closed = true },
            )
        }
        compose.waitForIdle()
        assertTrue(closed)
    }

    @Test
    fun `restarting slide 0 resets progress and runs another full 15 seconds`() {
        compose.mainClock.autoAdvance = false
        val progress = mutableFloatStateOf(0f)
        val restartToken = mutableIntStateOf(0)
        var completedCount by mutableIntStateOf(0)

        compose.setContent {
            var lastHandledRestartToken by remember { mutableIntStateOf(0) }
            LaunchedEffect(restartToken.intValue) {
                withContext(ZeroMotionDurationScale) {
                    if (lastHandledRestartToken != restartToken.intValue) {
                        progress.floatValue = 0f
                        lastHandledRestartToken = restartToken.intValue
                    }
                    runStorySlideTimer(progress)
                    completedCount += 1
                }
            }
        }

        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(8_000L)
        assertEquals(0, completedCount)
        assertTrue("Expected progress ~0.533 after 8s, was ${progress.floatValue}", progress.floatValue in 0.48f..0.58f)

        // Simulate tap-left / TalkBack previous on slide 0: reset progress and bump restart token.
        progress.floatValue = 0f
        restartToken.intValue += 1
        compose.waitForIdle()
        compose.mainClock.advanceTimeByFrame()

        // After 10s from restart (18s total), slide 0 must still be running, not completed.
        compose.mainClock.advanceTimeBy(10_000L)
        assertEquals(0, completedCount)
        assertTrue("Expected progress ~0.667 after 10s post-restart, was ${progress.floatValue}", progress.floatValue in 0.62f..0.72f)

        // After 6s more (>15s since restart), completes once.
        compose.mainClock.advanceTimeBy(6_000L)
        assertEquals(1, completedCount)
    }

    @Test
    fun `storyPageImageUrls extracts distinct non-blank artwork urls`() {
        val topArtistPage = SpotlightStoryPage.TopArtist(
            conversationalText = "Top artist",
            topArtistName = "Artist",
            topArtistImageUrl = "https://img/a1.jpg",
            topArtistPercentage = 1,
            topArtists = listOf(
                SpotlightStoryPage.TopArtist.ArtistEntry(1, "Artist", 10, "https://img/a1.jpg"),
                SpotlightStoryPage.TopArtist.ArtistEntry(2, "Artist 2", 5, ""),
                SpotlightStoryPage.TopArtist.ArtistEntry(3, "Artist 3", 3, "https://img/a3.jpg"),
            ),
        )
        assertEquals(listOf("https://img/a1.jpg", "https://img/a3.jpg"), storyPageImageUrls(topArtistPage))

        val conclusionPage = SpotlightStoryPage.Conclusion(
            conversationalText = "Done",
            totalMinutes = 100,
            personalityType = "Melophile",
            topArtists = listOf(SpotlightStoryPage.Conclusion.ArtistEntry("A", "https://img/c1.jpg")),
            topSongs = listOf(SpotlightStoryPage.Conclusion.SongEntry("S", null)),
            topGenres = listOf("Indie"),
        )
        assertEquals(listOf("https://img/c1.jpg"), storyPageImageUrls(conclusionPage))
        assertEquals(emptyList<String>(), storyPageImageUrls(null))
    }
}
