package me.avinas.tempo.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import me.avinas.tempo.data.local.entities.DailyChallenge
import me.avinas.tempo.data.local.entities.EnrichedMetadata
import me.avinas.tempo.data.local.entities.ListeningEvent
import me.avinas.tempo.data.local.entities.Track
import me.avinas.tempo.data.repository.EnrichedMetadataRepository
import me.avinas.tempo.data.repository.GamificationRepository
import me.avinas.tempo.data.repository.StatsRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
class RoomDriverCompatTest {

    private lateinit var database: AppDatabase

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `production code does not call openHelper or Room withTransaction`() {
        val mainSrc = File("src/main/java")
        assertTrue("src/main/java not found at ${mainSrc.absolutePath}", mainSrc.isDirectory)

        val violations = mutableListOf<String>()
        mainSrc.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                file.readLines().forEachIndexed { idx, line ->
                    val code = line.substringBefore("//").trim()
                    if (code.isEmpty() || code.startsWith("*")) return@forEachIndexed
                    if (Regex("""\bopenHelper\b""").containsMatchIn(code)) {
                        violations += "${file.relativeTo(mainSrc)}:${idx + 1}: $code"
                    }
                    if (code.contains("import androidx.room.withTransaction") ||
                        Regex("""\.\s*withTransaction\b""").containsMatchIn(code)
                    ) {
                        violations += "${file.relativeTo(mainSrc)}:${idx + 1}: $code"
                    }
                }
            }

        assertTrue(
            "Found SupportSQLite-only APIs that throw when BundledSQLiteDriver is active:\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
    }

    private fun testTrack(title: String, artist: String) = Track(
        title = title,
        artist = artist,
        album = null,
        duration = null,
        albumArtUrl = null,
        spotifyId = null,
        musicbrainzId = null,
    )

    @Test
    fun `withWriteTransaction commits on success and rolls back on failure`() = runTest {
        database.withWriteTransaction {
            database.trackDao().insert(testTrack("Committed", "Artist A"))
        }
        assertNotNull(database.trackDao().findByTitleAndArtist("Committed", "Artist A"))

        val error = runCatching {
            database.withWriteTransaction {
                database.trackDao().insert(testTrack("RolledBack", "Artist B"))
                error("abort transaction")
            }
        }.exceptionOrNull()

        assertEquals("abort transaction", error?.message)
        assertNull(database.trackDao().findByTitleAndArtist("RolledBack", "Artist B"))
    }

    @Test
    fun `withWriteTransaction supports nested transactions`() = runTest {
        database.withWriteTransaction {
            database.trackDao().insert(testTrack("Outer", "Artist A"))
            database.withWriteTransaction {
                database.trackDao().insert(testTrack("Inner", "Artist B"))
            }
        }

        assertNotNull(database.trackDao().findByTitleAndArtist("Outer", "Artist A"))
        assertNotNull(database.trackDao().findByTitleAndArtist("Inner", "Artist B"))
    }

    @Test
    fun `ChallengeRepository and GamificationRepository refresh without openHelper`() = runTest {
        val statsProxy = Proxy.newProxyInstance(
            StatsRepository::class.java.classLoader,
            arrayOf(StatsRepository::class.java),
        ) { _, _, _ -> null } as StatsRepository
        val enrichedProxy = Proxy.newProxyInstance(
            EnrichedMetadataRepository::class.java.classLoader,
            arrayOf(EnrichedMetadataRepository::class.java),
        ) { _, _, _ -> null } as EnrichedMetadataRepository

        val challengeRepo = me.avinas.tempo.data.repository.ChallengeRepository(
            gamificationDao = database.gamificationDao(),
            statsDao = database.statsDao(),
            appDatabase = database,
            enrichedMetadataRepository = enrichedProxy,
            statsRepository = statsProxy,
        )
        val gamificationRepo = GamificationRepository(
            gamificationDao = database.gamificationDao(),
            appDatabase = database,
        )

        challengeRepo.generateDailyChallengesIfNeeded()
        challengeRepo.refreshChallengeProgress()
        val result = gamificationRepo.fullRefresh()
        assertTrue(result.levelUpResult.totalXp >= 0)

        // Verify pruneChallengesPreservingXp also works under withWriteTransaction
        database.gamificationDao().insertChallengesIgnore(
            listOf(
                DailyChallenge(
                    challengeId = "old_challenge",
                    date = "2020-01-01",
                    title = "Old",
                    description = "Old",
                    category = "VOLUME",
                    difficulty = "EASY",
                    targetValue = 1,
                    currentProgress = 1,
                    isCompleted = true,
                    xpReward = 50,
                ),
            ),
        )
        val pruned = gamificationRepo.pruneChallengesPreservingXp("2025-01-01")
        assertEquals(1, pruned)
    }

    @Test
    fun `DatabaseOptimization operations succeed without openHelper`() = runTest {
        val optimization = DatabaseOptimization(database)
        optimization.analyzeDatabase()
        optimization.checkpointWal()
        assertTrue(optimization.integrityCheck())
        val diagnostics = optimization.getDiagnostics()
        assertTrue(diagnostics.integrityOk)
        assertTrue(diagnostics.tableStats.isNotEmpty())
    }

    @Test
    fun `JSON queries ignore malformed audio_features_json and control characters in genres`() = runTest {
        val trackId = database.trackDao().insert(testTrack("Corrupt Meta", "Artist Z"))
        database.listeningEventDao().insert(
            ListeningEvent(
                track_id = trackId,
                timestamp = 1_700_000_000_000L,
                playDuration = 180_000L,
                completionPercentage = 100,
                source = "com.spotify.music",
            ),
        )
        database.enrichedMetadataDao().upsert(
            EnrichedMetadata(
                trackId = trackId,
                genres = listOf("rock\u000Bpop", "jazz"),
                tags = listOf("indie\u0001"),
                audioFeaturesJson = "{not-valid-json",
            ),
        )

        // Neither query may throw SQLiteException: malformed JSON
        val genresCount = database.gamificationDao().getUniqueGenreCount()
        assertTrue(genresCount >= 0)

        val avgFeatures = database.statsDao().getAverageAudioFeatures(0L, Long.MAX_VALUE)
        assertEquals(0, avgFeatures?.tracks_count ?: 0)
    }
}
