package me.avinas.tempo.ui.history

import androidx.lifecycle.ViewModelStore
import java.lang.reflect.Proxy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.*
import me.avinas.tempo.data.local.dao.*
import me.avinas.tempo.data.local.DatabaseTransactionRunner
import me.avinas.tempo.data.local.entities.*
import me.avinas.tempo.data.repository.*
import me.avinas.tempo.data.analytics.NoOpAnalyticsTracker
import me.avinas.tempo.data.stats.PaginatedResult
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HistoryContentCorrectionTest {
    private val tracks = mutableMapOf<Long, Track>()
    private val events = mutableListOf<ListeningEvent>()
    private val marks = mutableListOf<ManualContentMark>()
    private val deletedPlays = mutableListOf<Long>()
    private val deletedTracks = mutableListOf<Long>()
    private var nextMarkId = 1L
    private var lastFmMetadata: LastFmImportMetadata? = null
    private val archiveRows = mutableListOf<ScrobbleArchive>()
    private var recentHistoryItems: List<HistoryItem> = emptyList()
    private var lastFmHistoryItems: List<HistoryItem> = emptyList()
    private var deleteByIdResult: Int = 1

    private inline fun <reified T> fake(crossinline call: (String, Array<out Any?>) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args ->
            call(method.name, args ?: emptyArray())
        } as T

    private fun track(id: Long, title: String = "Song", artist: String = "Artist") = Track(
        id = id, title = title, artist = artist, album = null, duration = null,
        albumArtUrl = null, spotifyId = null, musicbrainzId = null, contentType = "PODCAST"
    )

    private fun historyItem(id: Long, trackId: Long, source: String = "com.spotify.music") = HistoryItem(
        id = id,
        track_id = trackId,
        timestamp = 1_700_000_000_000L + id,
        playDuration = 180_000L,
        completionPercentage = 95,
        title = "Song $id",
        artist = "Artist",
        album = null,
        content_type = "MUSIC",
        album_art_url = null,
        source = source
    )

    private fun archiveRow(id: Long) = ScrobbleArchive(
        id = id,
        trackHash = "hash_$id",
        trackTitle = "Archive Track $id",
        artistName = "Archive Artist",
        artistNameNormalized = "archive artist",
        timestampsBlob = ByteArray(0),
        playCount = id.toInt(),
        firstScrobble = 1_600_000_000_000L,
        lastScrobble = 1_650_000_000_000L - id,
        importId = 1L
    )

    private fun viewModel() = HistoryViewModel(
        fake<StatsRepository> { name, _ -> when (name) {
            "observeListeningOverview" -> emptyFlow<Any>()
            "getHistory" -> PaginatedResult(recentHistoryItems + lastFmHistoryItems, 0, recentHistoryItems.size + lastFmHistoryItems.size, 20, false)
            "getHistoryExcludingLastFm" -> PaginatedResult(recentHistoryItems, 0, recentHistoryItems.size, 20, false)
            "getHistoryLastFmOnly" -> PaginatedResult(lastFmHistoryItems, 0, lastFmHistoryItems.size, 20, false)
            "invalidateCache" -> Unit
            else -> error(name)
        } },
        fake<ListeningRepository> { name, args -> when (name) {
            "recentEvents" -> emptyFlow<Any>()
            "deleteByTrackId" -> {
                val trackId = args[0] as Long
                deletedPlays.add(trackId)
                events.removeAll { it.track_id == trackId }
                Unit
            }
            "getEventsForTrack" -> events.filter { it.track_id == args[0] as Long }
            "insertAll" -> {
                @Suppress("UNCHECKED_CAST")
                val restored = args[0] as List<ListeningEvent>
                events.addAll(restored)
                restored.map { it.id }
            }
            "deleteById" -> {
                val eventId = args[0] as Long
                if (deleteByIdResult > 0) {
                    events.removeAll { it.id == eventId }
                }
                deleteByIdResult
            }
            else -> error(name)
        } },
        fake<TrackRepository> { name, args -> when (name) {
            "getById" -> flowOf(tracks[args[0]])
            "all" -> flowOf(tracks.values.toList())
            "update" -> { val track = args[0] as Track; tracks[track.id] = track; Unit }
            "deleteById" -> { deletedTracks.add(args[0] as Long); 1 }
            else -> error(name)
        } },
        fake<ManualContentMarkDao> { name, args -> when (name) {
            "getAllSync" -> marks.toList()
            "insertMark" -> {
                val raw = args[0] as ManualContentMark
                val assignedId = if (raw.id != 0L) raw.id else nextMarkId++
                marks.removeAll { it.id == assignedId }
                marks.add(raw.copy(id = assignedId, originalTitle = raw.originalTitle.trim(), originalArtist = raw.originalArtist.trim()))
                assignedId
            }
            "deleteMark" -> {
                val target = args[0] as ManualContentMark
                marks.removeAll { it.id == target.id }
                Unit
            }
            else -> error(name)
        } },
        fake<UserPreferencesDao> { name, _ -> when (name) {
            "getSync" -> UserPreferences()
            "upsert" -> Unit
            else -> error(name)
        } },
        fake<LastFmImportMetadataDao> { name, _ -> when (name) {
            "getLatestCompleted" -> lastFmMetadata
            else -> error(name)
        } },
        fake<ScrobbleArchiveDao> { name, args -> when (name) {
            "getTotalCount" -> archiveRows.size
            "getTotalPlayCount" -> archiveRows.sumOf { it.playCount.toLong() }
            "getArchivePaginated" -> {
                val limit = args[3] as Int
                val offset = args[4] as Int
                archiveRows.drop(offset).take(limit)
            }
            else -> error(name)
        } },
        RefreshCoordinator(),
        NoOpAnalyticsTracker(),
        object : DatabaseTransactionRunner {
            override suspend fun <T> run(block: suspend () -> T): T = block()
        }
    )

    private fun checkCorrection(block: suspend TestScope.(HistoryViewModel) -> Unit) = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val model = viewModel()
        val store = ViewModelStore().apply { put("history", model) }
        try {
            runCurrent()
            block(model)
            assertNull(model.uiState.value.error)
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    @Test fun `always music from history retains plays and fixes content type`() = checkCorrection { model ->
        tracks[1] = track(1)
        model.markContent(1, "ALWAYS_MUSIC", false)
        runCurrent()
        assertEquals("MUSIC", tracks[1]?.contentType)
        assertEquals("ALWAYS_MUSIC", marks.single().contentType)
        assertTrue(deletedPlays.isEmpty())
        assertTrue(deletedTracks.isEmpty())
        assertTrue(model.uiState.value.canUndoLastCorrection)
    }

    @Test fun `video correction removes all matching plays but keeps rule and track`() = checkCorrection { model ->
        tracks[1] = track(1)
        tracks[2] = track(2)
        tracks[3] = track(3, "Other")
        model.markContent(1, "NON_MUSIC", true)
        runCurrent()
        assertEquals(setOf(1L, 2L), deletedPlays.toSet())
        assertEquals("NON_MUSIC", marks.single().contentType)
        assertTrue(deletedTracks.isEmpty())
    }

    @Test fun `artist block preserves specific always music exception`() = checkCorrection { model ->
        tracks[1] = track(1)
        tracks[2] = track(2, "Other")
        marks.add(ManualContentMark(id = nextMarkId++, targetTrackId = 1, patternType = "TITLE_ARTIST",
            originalTitle = "Song", originalArtist = "Artist", patternValue = "Song", contentType = "ALWAYS_MUSIC"))
        model.markArtistContent(2, "NON_MUSIC", true)
        runCurrent()
        assertEquals(listOf(2L), deletedPlays)
        assertEquals("MUSIC", tracks[1]?.contentType)
        assertTrue(deletedTracks.isEmpty())
    }

    @Test fun `artist always music retains listening history`() = checkCorrection { model ->
        tracks[1] = track(1)
        tracks[2] = track(2, "Other")
        model.markArtistContent(1, "ALWAYS_MUSIC", false)
        runCurrent()
        assertTrue(tracks.values.all { it.contentType == "MUSIC" })
        assertTrue(deletedPlays.isEmpty())
    }

    @Test fun `undo last correction restores deleted plays and removes mark`() = checkCorrection { model ->
        tracks[1] = track(1, "Episode 1", "Podcast Host")
        events.add(ListeningEvent(id = 10L, track_id = 1L, timestamp = 1_700_000_000_000L, playDuration = 300_000L, completionPercentage = 100, source = "com.spotify.music"))
        model.markArtistContent(1L, "PODCAST", true)
        runCurrent()
        assertTrue(events.isEmpty())
        assertEquals(1, marks.size)
        assertTrue(model.uiState.value.canUndoLastCorrection)

        model.undoLastCorrection()
        runCurrent()
        assertEquals(1, events.size)
        assertEquals(10L, events.single().id)
        assertTrue(marks.isEmpty())
        assertFalse(model.uiState.value.canUndoLastCorrection)
        assertEquals("Undid last change", model.uiState.value.feedbackMessage)
    }

    @Test fun `delete listening event removes lastfm item in separated mode`() = checkCorrection { model ->
        lastFmMetadata = LastFmImportMetadata(
            id = 1L,
            lastfmUsername = "tester",
            importTier = "EVERYTHING",
            activeTrackThreshold = 100,
            recentMonthsIncluded = 12,
            totalScrobblesFound = 1,
            status = "COMPLETED",
            importStartedAt = 1_650_000_000_000L
        )
        lastFmHistoryItems = listOf(historyItem(id = 55L, trackId = 7L, source = "fm.last.import"))
        tracks[7L] = track(7L)

        val separatedModel = viewModel()
        val store = ViewModelStore().apply { put("sep", separatedModel) }
        try {
            runCurrent()
            assertEquals(HistoryViewMode.SEPARATED, separatedModel.uiState.value.viewMode)
            assertEquals(1, separatedModel.uiState.value.lastFmItems.size)

            separatedModel.deleteListeningEvent(55L)
            advanceTimeBy(600)
            runCurrent()

            assertTrue(separatedModel.uiState.value.lastFmItems.isEmpty())
            assertTrue(separatedModel.uiState.value.lastFmGroupedItems.isEmpty())
            assertFalse(separatedModel.uiState.value.feedbackIsError)
        } finally {
            store.clear()
        }
    }

    @Test fun `failed delete restores state and increments deleteResetTick`() = checkCorrection { model ->
        recentHistoryItems = listOf(historyItem(id = 42L, trackId = 9L))
        tracks[9L] = track(9L)
        deleteByIdResult = 0

        val testModel = viewModel()
        val store = ViewModelStore().apply { put("failDel", testModel) }
        try {
            runCurrent()
            val initialTick = testModel.uiState.value.deleteResetTick

            testModel.deleteListeningEvent(42L)
            runCurrent()

            assertEquals(1, testModel.uiState.value.rawItems.size)
            assertEquals(initialTick + 1, testModel.uiState.value.deleteResetTick)
            assertTrue(testModel.uiState.value.feedbackIsError)
            assertNotNull(testModel.uiState.value.feedbackMessage)
        } finally {
            store.clear()
        }
    }

    @Test fun `time range filter leaves endDate null so new plays stay visible`() = checkCorrection { model ->
        model.onFilterChanged(HistoryTimeRange.LAST_7_DAYS, showSkips = false)
        runCurrent()

        val state = model.uiState.value
        assertEquals(HistoryTimeRange.LAST_7_DAYS, state.timeRange)
        assertNotNull(state.startDate)
        assertNull(state.endDate)
        assertFalse(state.showSkips)
    }

    @Test fun `unified mode loads archive items and loadMoreArchive paginates`() = checkCorrection { _ ->
        lastFmMetadata = LastFmImportMetadata(
            id = 1L,
            lastfmUsername = "tester",
            importTier = "EVERYTHING",
            activeTrackThreshold = 100,
            recentMonthsIncluded = 12,
            totalScrobblesFound = 65,
            status = "COMPLETED",
            importStartedAt = 1_650_000_000_000L
        )
        repeat(65) { idx -> archiveRows.add(archiveRow(idx + 1L)) }

        val model = viewModel()
        val store = ViewModelStore().apply { put("arch", model) }
        try {
            runCurrent()
            assertEquals(50, model.uiState.value.archiveItems.size)
            assertTrue(model.uiState.value.hasMoreArchive)

            model.setViewMode(HistoryViewMode.UNIFIED)
            runCurrent()
            assertEquals(HistoryViewMode.UNIFIED, model.uiState.value.viewMode)
            assertEquals(50, model.uiState.value.archiveItems.size)
            assertTrue(model.uiState.value.hasMoreArchive)

            model.loadMoreArchive()
            runCurrent()
            assertEquals(65, model.uiState.value.archiveItems.size)
            assertFalse(model.uiState.value.hasMoreArchive)
        } finally {
            store.clear()
        }
    }
}
