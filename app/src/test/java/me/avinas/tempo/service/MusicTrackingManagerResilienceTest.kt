package me.avinas.tempo.service

import java.lang.reflect.Proxy
import kotlinx.coroutines.test.runTest
import me.avinas.tempo.data.local.entities.ListeningEvent
import me.avinas.tempo.data.repository.ListeningRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicTrackingManagerResilienceTest {

    private fun event(
        sessionId: String? = "sess-1",
        trackId: Long = 10L,
        timestamp: Long = 1_700_000_000_000L,
    ) = ListeningEvent(
        track_id = trackId,
        timestamp = timestamp,
        playDuration = 120_000L,
        completionPercentage = 75,
        source = "com.spotify.music",
        wasSkipped = false,
        isReplay = false,
        sessionId = sessionId,
    )

    @Test
    fun `filterSessionDuplicates keeps deduplicating other sessions when one session lookup fails`() = runTest {
        val inserted = mutableListOf(event(sessionId = "ok-sess", trackId = 20L))
        @Suppress("UNCHECKED_CAST")
        val repo = Proxy.newProxyInstance(
            ListeningRepository::class.java.classLoader,
            arrayOf(ListeningRepository::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getEventsBySessionId" -> {
                    val sid = args[0] as String
                    if (sid == "boom-sess") throw RuntimeException("transient read error")
                    inserted.filter { it.sessionId == sid }
                }
                "shouldPersist" -> true
                else -> emptyList<Any>()
            }
        } as ListeningRepository

        val manager = MusicTrackingManager(repo, backgroundScope)
        val candidates = listOf(
            PendingEvent(event(sessionId = "boom-sess", trackId = 10L), "boom-sess", 0L, 0),
            PendingEvent(event(sessionId = "boom-sess", trackId = 10L), "boom-sess", 0L, 0),
            PendingEvent(event(sessionId = "ok-sess", trackId = 20L), "ok-sess", 0L, 0),
            PendingEvent(event(sessionId = "fresh-sess", trackId = 30L), "fresh-sess", 0L, 0),
        )

        val survivors = manager.filterSessionDuplicates(candidates)
        assertEquals(2, survivors.size)
        assertEquals(setOf("boom-sess", "fresh-sess"), survivors.map { it.sessionId }.toSet())
    }

    @Test
    fun `saveEventImmediate invokes onEventsPersisted once on insert and not on duplicate`() = runTest {
        val inserted = mutableListOf<ListeningEvent>()
        val persistedTimestamps = mutableListOf<Long>()

        @Suppress("UNCHECKED_CAST")
        val repo = Proxy.newProxyInstance(
            ListeningRepository::class.java.classLoader,
            arrayOf(ListeningRepository::class.java),
        ) { _, method, args ->
            when (method.name) {
                "insert" -> {
                    inserted.add(args[0] as ListeningEvent)
                    inserted.size.toLong()
                }
                "getEventsBySessionId" -> inserted.filter { it.sessionId == args[0] }
                "shouldPersist" -> true
                else -> emptyList<Any>()
            }
        } as ListeningRepository

        val manager = MusicTrackingManager(
            listeningRepository = repo,
            scope = backgroundScope,
            onEventsPersisted = { persistedTimestamps.add(it) },
        )

        val ev = event(sessionId = "imm-1", timestamp = 1_700_000_050_000L)
        assertTrue(manager.saveEventImmediate(ev).getOrThrow() > 0L)
        assertEquals(0L, manager.saveEventImmediate(ev.copy()).getOrThrow())
        assertEquals(listOf(1_700_000_050_000L), persistedTimestamps)
    }

    @Test
    fun `flushAll processes offline queue without waiting on retry backoff delays`() = runTest {
        val inserted = mutableListOf<ListeningEvent>()
        var failBatch = true

        @Suppress("UNCHECKED_CAST")
        val repo = Proxy.newProxyInstance(
            ListeningRepository::class.java.classLoader,
            arrayOf(ListeningRepository::class.java),
        ) { _, method, args ->
            when (method.name) {
                "insertAll" -> {
                    if (failBatch) throw RuntimeException("DB locked")
                    val events = args[0] as List<ListeningEvent>
                    inserted.addAll(events)
                    events.map { inserted.size.toLong() }
                }
                "insert" -> {
                    inserted.add(args[0] as ListeningEvent)
                    inserted.size.toLong()
                }
                "getEventsBySessionId" -> inserted.filter { it.sessionId == args[0] }
                "shouldPersist" -> true
                else -> emptyList<Any>()
            }
        } as ListeningRepository

        val manager = MusicTrackingManager(repo, backgroundScope)
        // Trigger offline queueing by failing batch insert, then recover DB before flushAll()
        assertTrue(manager.queueEvent(event(sessionId = "off-1"), "off-1"))
        failBatch = false
        manager.flushAll()

        assertEquals(1, inserted.size)
        assertEquals("off-1", inserted.single().sessionId)
    }

    @Test
    fun `SmartDurationEstimator preserves metadata duration and computes valid artist confidence`() = runTest {
        val estimator = SmartDurationEstimator()
        estimator.recordKnownDuration("Song", "Artist", 200_000L)
        estimator.recordObservedDuration("Song", "Artist", 240_000L, wasFullPlay = true)

        val trackEstimate = estimator.estimateDuration("Song", "Artist")
        assertEquals(EstimationSource.METADATA, trackEstimate.source)
        assertEquals(200_000L, trackEstimate.durationMs)

        // Add more samples for artist average confidence check
        estimator.recordObservedDuration("Song 2", "Artist", 210_000L, wasFullPlay = true)
        estimator.recordObservedDuration("Song 3", "Artist", 220_000L, wasFullPlay = true)
        estimator.recordObservedDuration("Song 4", "Artist", 190_000L, wasFullPlay = true)

        val artistEstimate = estimator.estimateDuration("Unseen Song", "Artist")
        assertEquals(EstimationSource.ARTIST_AVERAGE, artistEstimate.source)
        // With stdDev ~ 21s on ~215s mean (~10% CV), confidence should be well above the 0.3 floor * 0.4 = 0.12
        assertTrue("Artist confidence should reflect CV rather than clamping to floor", artistEstimate.confidence > 0.25f)
    }

    @Test
    fun `saveEventImmediate queues failed event into offline queue for recovery`() = runTest {
        @Suppress("UNCHECKED_CAST")
        val failingRepo = Proxy.newProxyInstance(
            ListeningRepository::class.java.classLoader,
            arrayOf(ListeningRepository::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "insert" -> throw RuntimeException("SQLITE_BUSY")
                "getEventsBySessionId" -> emptyList<ListeningEvent>()
                "shouldPersist" -> true
                else -> emptyList<Any>()
            }
        } as ListeningRepository

        val manager = MusicTrackingManager(failingRepo, backgroundScope)
        val result = manager.saveEventImmediate(event(sessionId = "imm-fail"))

        assertTrue(result.isFailure)
        assertEquals(1, manager.getMetrics().eventsInOfflineQueue)
    }

    @Test
    fun `queueEvent after idle still persists promptly on flushAll`() = runTest {
        val inserted = mutableListOf<ListeningEvent>()

        @Suppress("UNCHECKED_CAST")
        val repo = Proxy.newProxyInstance(
            ListeningRepository::class.java.classLoader,
            arrayOf(ListeningRepository::class.java),
        ) { _, method, args ->
            when (method.name) {
                "insertAll" -> {
                    val events = args[0] as List<ListeningEvent>
                    inserted.addAll(events)
                    events.map { inserted.size.toLong() }
                }
                "getEventsBySessionId" -> inserted.filter { it.sessionId == args[0] }
                "shouldPersist" -> true
                else -> emptyList<Any>()
            }
        } as ListeningRepository

        val manager = MusicTrackingManager(repo, backgroundScope)
        // Queue a single event after idle and flush without waiting on any periodic timer.
        assertTrue(manager.queueEvent(event(sessionId = "idle-1"), "idle-1"))
        manager.flushAll()

        assertEquals(1, inserted.size)
        assertEquals("idle-1", inserted.single().sessionId)
    }
}
