package me.avinas.tempo.ui.history

import me.avinas.tempo.data.local.dao.HistoryItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryEntriesTest {
    private fun item(id: Long) = HistoryItem(
        id = id, track_id = id, timestamp = 1_700_000_000_000L + id, playDuration = 180_000L, completionPercentage = 95,
        title = "Song $id", artist = "Artist", album = null, album_art_url = null,
    )

    private fun archive(id: Long) = ArchiveHistoryItem(id, 0L, "Archived $id", "Artist", null, null, playCount = 3)

    private val days = mapOf(
        HistoryDayKey.Today to listOf(item(1), item(2), item(3)),
        HistoryDayKey.Yesterday to listOf(item(4)),
    )

    private fun state(block: HistoryUiState.() -> HistoryUiState = { this }) =
        HistoryUiState(isLoading = false, groupedItems = days, hasMore = false, hasMoreLastFm = false).block()

    @Test
    fun unifiedListsEachDayHeaderThenItsPlays() {
        val entries = buildHistoryEntries(state())
        assertEquals(
            listOf("day", "play", "play", "play", "day", "play", "footer"),
            entries.map { it.contentType },
        )
    }

    @Test
    fun firstAndLastPlayOfADayCarryTheCardCorners() {
        val plays = buildHistoryEntries(state()).filterIsInstance<HistoryEntry.Play>()
        assertEquals(listOf(true, false, false, true), plays.map { it.isFirst })
        assertEquals(listOf(false, false, true, true), plays.map { it.isLast })
    }

    @Test
    fun keysAreUnique() {
        val s = state {
            copy(
                viewMode = HistoryViewMode.SEPARATED,
                lastFmGroupedItems = mapOf(HistoryDayKey.Date("May 1, 2020") to listOf(item(1), item(9))),
                archiveItems = listOf(archive(1), archive(2)),
                hasArchiveData = true,
                archiveTrackCount = 2,
                archiveTotalPlays = 6,
            )
        }
        val keys = buildHistoryEntries(s).map { it.key }
        assertEquals(keys.size, keys.toSet().size)
    }

    @Test
    fun splitAddsSourceHeadersAndOnlyForSourcesWithRows() {
        val onlyRecent = buildHistoryEntries(state { copy(viewMode = HistoryViewMode.SEPARATED) })
        assertEquals(1, onlyRecent.filterIsInstance<HistoryEntry.SourceHeader>().size)

        val both = buildHistoryEntries(
            state { copy(viewMode = HistoryViewMode.SEPARATED, lastFmGroupedItems = mapOf(HistoryDayKey.Yesterday to listOf(item(50)))) },
        )
        assertEquals(listOf(HistorySource.RECENT, HistorySource.LAST_FM), both.filterIsInstance<HistoryEntry.SourceHeader>().map { it.source })
    }

    @Test
    fun unifiedNeverShowsSourceHeaders() {
        val entries = buildHistoryEntries(state { copy(archiveItems = listOf(archive(1)), archiveTrackCount = 1) })
        assertTrue(entries.none { it is HistoryEntry.SourceHeader })
        assertTrue(entries.any { it is HistoryEntry.ArchiveHeader })
    }

    @Test
    fun pagingEntriesFollowTheirList() {
        val loading = buildHistoryEntries(state { copy(hasMore = true, isLoadingMore = true) })
        assertEquals(HistoryEntry.Loading(HistoryPaging.RECENT), loading.last())

        val manual = buildHistoryEntries(
            state { copy(archiveItems = listOf(archive(1)), archiveTrackCount = 9, hasMoreArchive = true) },
        )
        assertEquals(HistoryEntry.LoadMore(HistoryPaging.ARCHIVE), manual.last())
    }

    @Test
    fun footerOnlyWhenEverythingIsLoaded() {
        assertEquals(HistoryEntry.Footer, buildHistoryEntries(state()).last())
        assertTrue(buildHistoryEntries(state { copy(hasMore = true) }).none { it is HistoryEntry.Footer })
        assertTrue(buildHistoryEntries(HistoryUiState(isLoading = false, hasMore = false)).isEmpty())
    }
}
