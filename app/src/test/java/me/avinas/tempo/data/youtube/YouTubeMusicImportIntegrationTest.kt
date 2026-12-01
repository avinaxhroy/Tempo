package me.avinas.tempo.data.youtube

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import me.avinas.tempo.data.local.AppDatabase
import me.avinas.tempo.data.local.DatabaseOptimization
import me.avinas.tempo.data.local.EventFingerprint
import me.avinas.tempo.data.local.RoomDatabaseTransactionRunner
import me.avinas.tempo.data.local.entities.ListeningEvent
import me.avinas.tempo.data.local.entities.Track
import me.avinas.tempo.data.repository.ArtistLinkingService
import me.avinas.tempo.data.repository.RoomTrackRepository
import me.avinas.tempo.data.repository.StatsRepository
import me.avinas.tempo.data.repository.TrackAliasRepository
import me.avinas.tempo.data.repository.TrackResolver
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.lang.reflect.Proxy
import java.time.Instant
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class YouTubeMusicImportIntegrationTest {
    private lateinit var context: Context
    private lateinit var database: AppDatabase
    private lateinit var service: YouTubeMusicImportService
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        tempDir = createTempDirectory("ytm-integration").toFile()
        database =
            Room
                .inMemoryDatabaseBuilder(context, AppDatabase::class.java)
                .allowMainThreadQueries()
                .build()

        val trackRepository =
            RoomTrackRepository(
                context = context,
                dao = database.trackDao(),
                trackArtistDao = database.trackArtistDao(),
                manualContentMarkDao = database.manualContentMarkDao(),
                enrichedMetadataDao = database.enrichedMetadataDao(),
            )
        val trackResolver = TrackResolver(trackRepository, database.trackAliasDao())
        val artistLinkingService =
            ArtistLinkingService(
                trackDao = database.trackDao(),
                artistDao = database.artistDao(),
                trackArtistDao = database.trackArtistDao(),
                artistAliasDao = database.artistAliasDao(),
            )
        val noOpStatsRepository =
            Proxy.newProxyInstance(
                StatsRepository::class.java.classLoader,
                arrayOf(StatsRepository::class.java),
            ) { _, method, _ ->
                when (method.returnType) {
                    Boolean::class.javaPrimitiveType -> false
                    Int::class.javaPrimitiveType -> 0
                    Long::class.javaPrimitiveType -> 0L
                    else -> null
                }
            } as StatsRepository
        val trackAliasRepository =
            TrackAliasRepository(
                trackAliasDao = database.trackAliasDao(),
                enrichedMetadataDao = database.enrichedMetadataDao(),
                listeningEventDao = database.listeningEventDao(),
                trackDao = database.trackDao(),
                scrobbleArchiveDao = database.scrobbleArchiveDao(),
                database = database,
                statsRepository = noOpStatsRepository,
                artistLinkingService = artistLinkingService,
                tracker = me.avinas.tempo.data.analytics.NoOpAnalyticsTracker(),
            )

        service =
            YouTubeMusicImportService(
                trackResolver = trackResolver,
                listeningEventDao = database.listeningEventDao(),
                artistLinkingService = artistLinkingService,
                enrichedMetadataDao = database.enrichedMetadataDao(),
                statsRepository = noOpStatsRepository,
                trackDao = database.trackDao(),
                trackAliasRepository = trackAliasRepository,
                trackAliasDao = database.trackAliasDao(),
                transactionRunner = RoomDatabaseTransactionRunner(database),
                databaseOptimization = DatabaseOptimization(database),
            )
    }

    @After
    fun tearDown() {
        database.close()
        tempDir.deleteRecursively()
    }

    private fun writeZip(
        name: String,
        vararg entries: Pair<String, String>,
    ): File {
        val file = File(tempDir, name)
        ZipOutputStream(FileOutputStream(file)).use { zos ->
            entries.forEach { (entryName, content) ->
                zos.putNextEntry(ZipEntry(entryName))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return file
    }

    @Test
    fun `split zip import with non-history part succeeds cleanly and re-import deduplicates without failing`() =
        runTest {
            val part1 =
                writeZip(
                    "takeout-001.zip",
                    "Takeout/YouTube and YouTube Music/playlists/playlists.json" to """[{"snippet":{"title":"Mix"}}]""",
                )
            val part2 =
                writeZip(
                    "takeout-002.zip",
                    "Takeout/YouTube and YouTube Music/history/watch-history.json" to
                        """
                        [
                          {"header": "YouTube Music",
                           "title": "Watched Split Song",
                           "titleUrl": "https://music.youtube.com/watch?v=abcdefghijk",
                           "time": "2025-01-10T10:00:00Z",
                           "subtitles": [{"name": "Split Artist - Topic", "url": "https://www.youtube.com/channel/UCsplit"}]}
                        ]
                        """.trimIndent(),
                )

            val manifest1 = service.writeImportManifest(context, listOf(Uri.fromFile(part1), Uri.fromFile(part2)))
            val first = service.importFromManifest(context, manifest1.absolutePath)
            assertTrue("Expected success on split ZIP import: ${first.errors}", first.isSuccess)
            assertTrue("Non-history split parts should not surface errors when history was found: ${first.errors}", first.errors.isEmpty())
            assertEquals(1, first.tracksImported)
            assertEquals(1, first.eventsCreated)
            assertEquals(0, first.duplicatesSkipped)

            // Re-importing the same split ZIPs must still succeed with 0 new tracks and 1 duplicate skipped.
            val manifest2 = service.writeImportManifest(context, listOf(Uri.fromFile(part1), Uri.fromFile(part2)))
            val second = service.importFromManifest(context, manifest2.absolutePath)
            assertTrue("Re-import should succeed: ${second.errors}", second.isSuccess)
            assertEquals(0, second.tracksImported)
            assertEquals(0, second.eventsCreated)
            assertEquals(1, second.duplicatesSkipped)
        }

    @Test
    fun `re-importing deduplicates against legacy 210s-shifted Takeout rows while keeping back-to-back replays`() =
        runTest {
            val startT1 = Instant.parse("2025-01-15T12:00:00Z").toEpochMilli()
            val startT2 = startT1 + 210_000L // Back-to-back replay exactly 3.5 minutes later

            val trackId =
                database.trackDao().insert(
                    Track(
                        title = "Replay Song",
                        artist = "Replay Artist",
                        album = null,
                        duration = null,
                        albumArtUrl = null,
                        spotifyId = null,
                        youtubeId = "abcdefghijk",
                        musicbrainzId = null,
                        primaryArtistId = null,
                    ),
                )

            // Pre-insert a legacy shifted Takeout event for T1 (old builds stored timestamp = T1 - 210s, endTimestamp = T1).
            val legacyEvent =
                ListeningEvent(
                    track_id = trackId,
                    timestamp = startT1 - 210_000L,
                    playDuration = 210_000L,
                    completionPercentage = 80,
                    source = YouTubeMusicImportService.IMPORT_SOURCE,
                    endTimestamp = startT1,
                ).let { it.copy(contentFingerprint = EventFingerprint.compute(it)) }
            database.listeningEventDao().insert(legacyEvent)

            val historyJson =
                """
                [
                  {"header": "YouTube Music",
                   "title": "Watched Replay Song",
                   "titleUrl": "https://music.youtube.com/watch?v=abcdefghijk",
                   "time": "2025-01-15T12:00:00Z",
                   "subtitles": [{"name": "Replay Artist - Topic", "url": "https://www.youtube.com/channel/UCrep"}]},
                  {"header": "YouTube Music",
                   "title": "Watched Replay Song",
                   "titleUrl": "https://music.youtube.com/watch?v=abcdefghijk",
                   "time": "2025-01-15T12:03:30Z",
                   "subtitles": [{"name": "Replay Artist - Topic", "url": "https://www.youtube.com/channel/UCrep"}]}
                ]
                """.trimIndent()
            val jsonFile = File(tempDir, "watch-history.json").apply { writeText(historyJson) }

            val result = service.importFromUris(context, listOf(Uri.fromFile(jsonFile)))
            assertTrue(result.isSuccess)
            // T1 deduplicated against legacy shifted row; T2 back-to-back replay imported!
            assertEquals(1, result.duplicatesSkipped)
            assertEquals(1, result.eventsCreated)

            val events = database.listeningEventDao().getEventsForTrack(trackId)
            assertEquals(2, events.size)
            assertTrue(events.any { it.timestamp == startT2 })
        }

    @Test
    fun `start-aligned Takeout play reconciles against live-tracked YouTube Music play without double counting`() =
        runTest {
            val playStart = Instant.parse("2025-02-01T18:00:00Z").toEpochMilli()
            val trackId =
                database.trackDao().insert(
                    Track(
                        title = "Live Song",
                        artist = "Live Artist",
                        album = null,
                        duration = 200_000L,
                        albumArtUrl = null,
                        spotifyId = null,
                        youtubeId = "live1234567",
                        musicbrainzId = null,
                        primaryArtistId = null,
                    ),
                )
            // Live-tracked play started 12 seconds after Takeout's server log timestamp.
            database.listeningEventDao().insert(
                ListeningEvent(
                    track_id = trackId,
                    timestamp = playStart + 12_000L,
                    playDuration = 200_000L,
                    completionPercentage = 100,
                    source = "com.google.android.apps.youtube.music",
                    endTimestamp = playStart + 212_000L,
                ),
            )

            val historyJson =
                """
                [
                  {"header": "YouTube Music",
                   "title": "Watched Live Song",
                   "titleUrl": "https://music.youtube.com/watch?v=live1234567",
                   "time": "2025-02-01T18:00:00Z",
                   "subtitles": [{"name": "Live Artist - Topic", "url": "https://www.youtube.com/channel/UClive"}]}
                ]
                """.trimIndent()
            val jsonFile = File(tempDir, "live-overlap.json").apply { writeText(historyJson) }

            val result = service.importFromUris(context, listOf(Uri.fromFile(jsonFile)))
            assertTrue(result.isSuccess)
            assertEquals(0, result.eventsCreated)
            assertEquals(1, result.duplicatesSkipped)

            val events = database.listeningEventDao().getEventsForTrack(trackId)
            assertEquals(1, events.size)
            assertEquals("com.google.android.apps.youtube.music", events[0].source)
        }

    @Test
    fun `repairing placeholder artist artifact merges into twin track and evicts stale cache without FK errors`() =
        runTest {
            val artifactId =
                database.trackDao().insert(
                    Track(
                        title = "Artifact Song",
                        artist = "Release",
                        album = null,
                        duration = null,
                        albumArtUrl = null,
                        spotifyId = null,
                        youtubeId = "artifact123",
                        musicbrainzId = null,
                        primaryArtistId = null,
                    ),
                )
            val twinId =
                database.trackDao().insert(
                    Track(
                        title = "Artifact Song",
                        artist = "Real Artist",
                        album = "Real Album",
                        duration = null,
                        albumArtUrl = null,
                        spotifyId = null,
                        youtubeId = null,
                        musicbrainzId = null,
                        primaryArtistId = null,
                    ),
                )

            // Two plays of the same song: first triggers artifact merge into twinId,
            // second must hit the updated index pointing at twinId (not deleted artifactId).
            val historyJson =
                """
                [
                  {"header": "YouTube Music",
                   "title": "Watched Artifact Song",
                   "titleUrl": "https://music.youtube.com/watch?v=artifact123",
                   "time": "2025-02-01T10:00:00Z",
                   "subtitles": [
                     {"name": "Release", "url": "https://music.youtube.com/playlist?list=OLAK5uy_1"},
                     {"name": "Real Artist - Topic", "url": "https://www.youtube.com/channel/UCreal"}
                   ]},
                  {"header": "YouTube Music",
                   "title": "Watched Artifact Song",
                   "titleUrl": "https://music.youtube.com/watch?v=artifact123",
                   "time": "2025-02-01T11:00:00Z",
                   "subtitles": [
                     {"name": "Release", "url": "https://music.youtube.com/playlist?list=OLAK5uy_1"},
                     {"name": "Real Artist - Topic", "url": "https://www.youtube.com/channel/UCreal"}
                   ]}
                ]
                """.trimIndent()
            val jsonFile = File(tempDir, "repair.json").apply { writeText(historyJson) }

            val result = service.importFromUris(context, listOf(Uri.fromFile(jsonFile)))
            assertTrue("Repair import should succeed: ${result.errors}", result.isSuccess)
            assertTrue(result.errors.isEmpty())
            assertEquals(1, result.tracksRepaired)
            assertEquals(2, result.eventsCreated)

            assertEquals(null, database.trackDao().getTrackById(artifactId))
            assertEquals(2, database.listeningEventDao().getEventsForTrack(twinId).size)
        }

    @Test
    fun `tgz archive reports clear user-facing error instead of cryptic json failure`() =
        runTest {
            val tgzFile = File(tempDir, "takeout.tgz")
            GZIPOutputStream(FileOutputStream(tgzFile)).use { gos ->
                gos.write("not-a-zip".toByteArray(Charsets.UTF_8))
            }

            val result = service.importFromUris(context, listOf(Uri.fromFile(tgzFile)))
            assertFalse(result.isSuccess)
            assertTrue(
                "Expected .tgz guidance, got: ${result.errors}",
                result.errors.any { it.contains(".tgz", ignoreCase = true) && it.contains(".zip", ignoreCase = true) },
            )
        }

    @Test
    fun `multi-year bulk streaming import across multiple flush chunks inserts all tracks, artists, events, and metadata`() =
        runTest {
            val totalPlays = 2_400
            val uniqueTracks = 40
            val base = Instant.parse("2020-01-01T00:00:00Z")

            val sb = StringBuilder(totalPlays * 220)
            sb.append("[")
            for (i in 0 until totalPlays) {
                if (i > 0) sb.append(',')
                val trackNum = i % uniqueTracks
                val ts = base.plusSeconds(i * 600L).toString()
                sb.append(
                    """{"header":"YouTube Music","title":"Watched Song $trackNum","titleUrl":"https://music.youtube.com/watch?v=${String.format("vid%08d", trackNum)}","time":"$ts","subtitles":[{"name":"Artist ${trackNum % 10} - Topic","url":"https://www.youtube.com/channel/UC${trackNum % 10}"}]}""",
                )
            }
            sb.append("]")

            val zipFile = writeZip("multi-year.zip", "Takeout/YouTube and YouTube Music/history/watch-history.json" to sb.toString())
            val result = service.importFromUris(context, listOf(Uri.fromFile(zipFile)))

            assertTrue("Expected bulk import success: ${result.errors}", result.isSuccess)
            assertTrue(result.errors.isEmpty())
            assertEquals(uniqueTracks, result.tracksImported)
            assertEquals(totalPlays, result.eventsCreated)
            assertEquals(0, result.duplicatesSkipped)
            assertEquals(uniqueTracks, database.trackDao().getCount())
            assertEquals(10, database.artistDao().getCount())

            // Re-import the exact same 2,400-play archive: all 2,400 skipped cleanly via Layer 1 + NOT EXISTS requeue!
            val reimport = service.importFromUris(context, listOf(Uri.fromFile(zipFile)))
            assertTrue(reimport.isSuccess)
            assertEquals(0, reimport.tracksImported)
            assertEquals(0, reimport.eventsCreated)
            assertEquals(totalPlays, reimport.duplicatesSkipped)
        }

    @Test
    fun `same-title tracks by different artists and merged artist aliases resolve accurately via compact index and preloaded artist cache`() =
        runTest {
            val canonicalArtistId =
                database.artistDao().insert(
                    me.avinas.tempo.data.local.entities.Artist(
                        name = "Canonical Artist",
                        normalizedName = "canonical artist",
                        imageUrl = null,
                        genres = emptyList(),
                        musicbrainzId = null,
                        spotifyId = null,
                    ),
                )
            database.artistAliasDao().insertAlias(
                me.avinas.tempo.data.local.entities.ArtistAlias(
                    originalName = "Old Alias Name",
                    originalNameNormalized = "old alias name",
                    targetArtistId = canonicalArtistId,
                ),
            )

            // Two different tracks sharing the exact same title ("Home") by two different artists,
            // plus a track whose artist was previously merged into Canonical Artist.
            val historyJson =
                """
                [
                  {"header": "YouTube Music",
                   "title": "Watched Home",
                   "titleUrl": "https://music.youtube.com/watch?v=home0000001",
                   "time": "2024-03-01T10:00:00Z",
                   "subtitles": [{"name": "Artist One - Topic", "url": "https://www.youtube.com/channel/UCone"}]},
                  {"header": "YouTube Music",
                   "title": "Watched Home",
                   "titleUrl": "https://music.youtube.com/watch?v=home0000002",
                   "time": "2024-03-01T10:10:00Z",
                   "subtitles": [{"name": "Artist Two - Topic", "url": "https://www.youtube.com/channel/UCtwo"}]},
                  {"header": "YouTube Music",
                   "title": "Watched Home",
                   "titleUrl": "https://music.youtube.com/watch?v=home0000001",
                   "time": "2024-03-01T10:20:00Z",
                   "subtitles": [{"name": "Artist One - Topic", "url": "https://www.youtube.com/channel/UCone"}]},
                  {"header": "YouTube Music",
                   "title": "Watched Aliased Song",
                   "titleUrl": "https://music.youtube.com/watch?v=alias000001",
                   "time": "2024-03-01T10:30:00Z",
                   "subtitles": [{"name": "Old Alias Name - Topic", "url": "https://www.youtube.com/channel/UCalias"}]}
                ]
                """.trimIndent()
            val jsonFile = File(tempDir, "collisions-and-alias.json").apply { writeText(historyJson) }

            val result = service.importFromUris(context, listOf(Uri.fromFile(jsonFile)))
            assertTrue("Expected success: ${result.errors}", result.isSuccess)
            assertEquals(3, result.tracksImported)
            assertEquals(4, result.eventsCreated)

            val aliasedTrack = database.trackDao().findByYoutubeId("alias000001")
            assertEquals(canonicalArtistId, aliasedTrack?.primaryArtistId)
            assertEquals("Canonical Artist", aliasedTrack?.artist)
        }
}
