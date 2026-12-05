package me.avinas.tempo.ui.stats

import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import me.avinas.tempo.data.repository.RefreshCoordinator
import me.avinas.tempo.data.repository.SortBy
import me.avinas.tempo.data.repository.StatsRepository
import me.avinas.tempo.data.stats.ListeningOverview
import me.avinas.tempo.data.stats.PaginatedResult
import me.avinas.tempo.data.stats.TimeRange
import me.avinas.tempo.data.stats.TopArtist
import me.avinas.tempo.data.stats.TopTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

@OptIn(ExperimentalCoroutinesApi::class)
class StatsViewModelTest {

    private fun track(id: Long, title: String = "Track $id") =
        TopTrack(
            trackId = id,
            title = title,
            artist = "Artist $id",
            album = "Album $id",
            albumArtUrl = null,
            playCount = 10,
            totalTimeMs = 120_000L,
            firstPlayed = 1_000L,
            lastPlayed = 2_000L,
        )

    private fun artist(id: Long, name: String = "Artist $id") =
        TopArtist(
            artistId = id,
            artist = name,
            playCount = 20,
            totalTimeMs = 240_000L,
            uniqueTracks = 4,
            firstPlayed = 1_000L,
            lastPlayed = 2_000L,
        )

    private fun overview(range: TimeRange) =
        ListeningOverview(
            totalListeningTimeMs = 600_000L,
            totalPlayCount = 20,
            uniqueTracksCount = 5,
            uniqueArtistsCount = 3,
            uniqueAlbumsCount = 2,
            averageSessionDurationMs = 120_000L,
            longestSessionMs = 240_000L,
            timeRange = range,
        )

    private fun fakeStatsRepository(
        onGetTopTracks: suspend (TimeRange, SortBy, Int) -> PaginatedResult<TopTrack> = { _, _, page ->
            PaginatedResult(
                items = listOf(track(page.toLong() + 1L)),
                totalCount = 1,
                page = page,
                pageSize = 20,
                hasMore = false,
            )
        },
        onGetTopArtists: suspend (TimeRange, SortBy, Int) -> PaginatedResult<TopArtist> = { _, _, page ->
            PaginatedResult(
                items = listOf(artist(page.toLong() + 1L)),
                totalCount = 1,
                page = page,
                pageSize = 20,
                hasMore = false,
            )
        },
    ): StatsRepository =
        Proxy.newProxyInstance(
            StatsRepository::class.java.classLoader,
            arrayOf(StatsRepository::class.java),
        ) { _, method, args ->
            val actualArgs = args ?: emptyArray()
            when (method.name) {
                "observeListeningOverview" -> emptyFlow<ListeningOverview>()
                "observeMetadataUpdates" -> emptyFlow<Unit>()
                "invalidateCache" -> Unit
                "getListeningOverview" -> overview(actualArgs[0] as TimeRange)
                "getTopTracks" -> {
                    val continuation = actualArgs.last() as kotlin.coroutines.Continuation<PaginatedResult<TopTrack>>
                    @Suppress("UNCHECKED_CAST")
                    val fn: suspend () -> PaginatedResult<TopTrack> = {
                        onGetTopTracks(actualArgs[0] as TimeRange, actualArgs[1] as SortBy, actualArgs[2] as Int)
                    }
                    (fn as Function1<kotlin.coroutines.Continuation<PaginatedResult<TopTrack>>, Any?>).invoke(continuation)
                }
                "getTopArtists" -> {
                    val continuation = actualArgs.last() as kotlin.coroutines.Continuation<PaginatedResult<TopArtist>>
                    @Suppress("UNCHECKED_CAST")
                    val fn: suspend () -> PaginatedResult<TopArtist> = {
                        onGetTopArtists(actualArgs[0] as TimeRange, actualArgs[1] as SortBy, actualArgs[2] as Int)
                    }
                    (fn as Function1<kotlin.coroutines.Continuation<PaginatedResult<TopArtist>>, Any?>).invoke(continuation)
                }
                else -> error("Unexpected StatsRepository call: ${method.name}")
            }
        } as StatsRepository

    private fun withViewModel(
        repo: StatsRepository,
        block: suspend TestScope.(StatsViewModel) -> Unit,
    ) = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val vm = StatsViewModel(repo, RefreshCoordinator())
        val store = ViewModelStore().apply { put("stats", vm) }
        try {
            runCurrent()
            block(vm)
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `initial load respects PaginatedResult hasMore even when items non-empty`() =
        withViewModel(
            fakeStatsRepository(
                onGetTopTracks = { _, _, page ->
                    PaginatedResult(
                        items = listOf(track(1L), track(2L)),
                        totalCount = 2,
                        page = page,
                        pageSize = 20,
                        hasMore = false,
                    )
                },
            ),
        ) { vm ->
            val state = vm.uiState.value
            assertFalse(state.isLoading)
            assertEquals(2, state.items.size)
            assertFalse(state.hasMore)
        }

    @Test
    fun `switching tab preserves previous items while loading instead of wiping to blank`() {
        val gate = CompletableDeferred<PaginatedResult<TopArtist>>()
        val repo =
            fakeStatsRepository(
                onGetTopTracks = { _, _, page ->
                    PaginatedResult(listOf(track(1L)), totalCount = 1, page = page, pageSize = 20, hasMore = false)
                },
                onGetTopArtists = { _, _, _ -> gate.await() },
            )

        withViewModel(repo) { vm ->
            assertEquals(1, vm.uiState.value.items.size)

            vm.onTabSelected(StatsTab.TOP_ARTISTS)
            runCurrent()

            // While the artist query is in-flight, previous tracks remain visible (dimmed in UI)
            assertTrue(vm.uiState.value.isLoading)
            assertEquals(1, vm.uiState.value.items.size)
            assertEquals(StatsTab.TOP_ARTISTS, vm.uiState.value.selectedTab)

            gate.complete(PaginatedResult(listOf(artist(10L)), totalCount = 1, page = 0, pageSize = 20, hasMore = false))
            runCurrent()

            assertFalse(vm.uiState.value.isLoading)
            assertTrue(vm.uiState.value.items.single() is TopArtist)
        }
    }

    @Test
    fun `pull to refresh keeps isLoading false and preserves items during refresh`() {
        val gate = CompletableDeferred<PaginatedResult<TopTrack>>()
        var callCount = 0
        val repo =
            fakeStatsRepository(
                onGetTopTracks = { _, _, page ->
                    callCount++
                    if (callCount == 1) {
                        PaginatedResult(listOf(track(1L)), totalCount = 1, page = page, pageSize = 20, hasMore = false)
                    } else {
                        gate.await()
                    }
                },
            )

        withViewModel(repo) { vm ->
            val job = launch { vm.refresh() }
            runCurrent()

            assertTrue(vm.uiState.value.isRefreshing)
            assertFalse(vm.uiState.value.isLoading)
            assertEquals(1, vm.uiState.value.items.size)

            gate.complete(PaginatedResult(listOf(track(2L)), totalCount = 1, page = 0, pageSize = 20, hasMore = false))
            advanceTimeBy(700)
            runCurrent()
            job.join()

            assertFalse(vm.uiState.value.isRefreshing)
            assertFalse(vm.uiState.value.isLoading)
            assertEquals(2L, (vm.uiState.value.items.single() as TopTrack).trackId)
        }
    }

    @Test
    fun `loadMore appends next page and clears hasMore when finished`() =
        withViewModel(
            fakeStatsRepository(
                onGetTopTracks = { _, _, page ->
                    when (page) {
                        0 -> PaginatedResult(listOf(track(1L)), totalCount = 2, page = 0, pageSize = 1, hasMore = true)
                        else -> PaginatedResult(listOf(track(2L)), totalCount = 2, page = 1, pageSize = 1, hasMore = false)
                    }
                },
            ),
        ) { vm ->
            assertTrue(vm.uiState.value.hasMore)
            vm.loadMore()
            runCurrent()

            assertEquals(listOf(1L, 2L), vm.uiState.value.items.map { (it as TopTrack).trackId })
            assertFalse(vm.uiState.value.hasMore)
            assertEquals(1, vm.uiState.value.page)
        }
}
