package me.avinas.tempo.ui.history

import androidx.compose.runtime.Immutable
import me.avinas.tempo.data.local.dao.HistoryItem

/**
 * The History list as one flat, ordered model, rendered one entry per lazy item. Pure Kotlin:
 * unit-tested on Linux.
 */
enum class HistorySource { RECENT, LAST_FM }

/** The three paged lists a History screen can grow. */
enum class HistoryPaging { RECENT, LAST_FM, ARCHIVE }

@Immutable
sealed interface HistoryEntry {
    val key: String
    val contentType: String

    /** "Recent activity" / "Last.fm history": only in the split layout. */
    data class SourceHeader(val source: HistorySource, val hasArchive: Boolean, val archivePlays: Long, val archiveTracks: Int) : HistoryEntry {
        override val key get() = "source_$source"
        override val contentType get() = "source"
    }

    data class DayHeader(val source: HistorySource, val day: HistoryDayKey, val plays: Int) : HistoryEntry {
        override val key get() = "day_${source}_$day"
        override val contentType get() = "day"
    }

    /** One play. [isFirst]/[isLast] say where it sits in its day's card. */
    data class Play(val source: HistorySource, val day: HistoryDayKey, val item: HistoryItem, val isFirst: Boolean, val isLast: Boolean) : HistoryEntry {
        override val key get() = if (source == HistorySource.LAST_FM) "lfm_${item.id}" else "play_${item.id}"
        override val contentType get() = "play"
    }

    data class ArchiveHeader(val shown: Int, val total: Int) : HistoryEntry {
        override val key get() = "archive_header"
        override val contentType get() = "archive_header"
    }

    data class ArchivePlay(val item: ArchiveHistoryItem, val isFirst: Boolean, val isLast: Boolean) : HistoryEntry {
        override val key get() = "archive_${item.archiveId}"
        override val contentType get() = "archive_play"
    }

    data class Loading(val list: HistoryPaging) : HistoryEntry {
        override val key get() = "loading_$list"
        override val contentType get() = "loading"
    }

    /** A manual "load more" action (imported and archived plays page on request, recent plays on scroll). */
    data class LoadMore(val list: HistoryPaging) : HistoryEntry {
        override val key get() = "more_$list"
        override val contentType get() = "more"
    }

    data object Footer : HistoryEntry {
        override val key get() = "footer"
        override val contentType get() = "footer"
    }
}

fun buildHistoryEntries(state: HistoryUiState): List<HistoryEntry> = buildList {
    val split = state.viewMode == HistoryViewMode.SEPARATED
    val recentShown = state.groupedItems.isNotEmpty()
    val importedShown = state.lastFmGroupedItems.isNotEmpty() || state.archiveItems.isNotEmpty()

    fun days(source: HistorySource, grouped: Map<HistoryDayKey, List<HistoryItem>>) {
        grouped.forEach { (day, items) ->
            add(HistoryEntry.DayHeader(source, day, items.size))
            items.forEachIndexed { i, item -> add(HistoryEntry.Play(source, day, item, isFirst = i == 0, isLast = i == items.lastIndex)) }
        }
    }

    fun archive() {
        if (state.archiveItems.isEmpty()) return
        add(HistoryEntry.ArchiveHeader(state.archiveItems.size, state.archiveTrackCount))
        state.archiveItems.forEachIndexed { i, item -> add(HistoryEntry.ArchivePlay(item, isFirst = i == 0, isLast = i == state.archiveItems.lastIndex)) }
        when {
            state.isLoadingMoreArchive -> add(HistoryEntry.Loading(HistoryPaging.ARCHIVE))
            state.hasMoreArchive -> add(HistoryEntry.LoadMore(HistoryPaging.ARCHIVE))
        }
    }

    if (split && recentShown) add(HistoryEntry.SourceHeader(HistorySource.RECENT, false, 0, 0))
    days(HistorySource.RECENT, state.groupedItems)
    if (state.isLoadingMore) add(HistoryEntry.Loading(HistoryPaging.RECENT))

    if (split) {
        if (importedShown) {
            add(HistoryEntry.SourceHeader(HistorySource.LAST_FM, state.hasArchiveData, state.archiveTotalPlays, state.archiveTrackCount))
            days(HistorySource.LAST_FM, state.lastFmGroupedItems)
            when {
                state.isLoadingMoreLastFm -> add(HistoryEntry.Loading(HistoryPaging.LAST_FM))
                state.hasMoreLastFm && state.lastFmGroupedItems.isNotEmpty() -> add(HistoryEntry.LoadMore(HistoryPaging.LAST_FM))
            }
            archive()
        }
    } else {
        archive()
    }

    val allLoaded = !state.hasMore && !state.hasMoreArchive && (!split || !state.hasMoreLastFm) &&
        !state.isLoadingMore && !state.isLoadingMoreArchive && !state.isLoadingMoreLastFm
    if (isNotEmpty() && allLoaded) add(HistoryEntry.Footer)
}
