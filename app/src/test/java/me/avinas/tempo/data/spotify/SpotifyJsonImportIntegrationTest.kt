package me.avinas.tempo.data.spotify

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import me.avinas.tempo.data.local.AppDatabase
import me.avinas.tempo.data.local.DatabaseOptimization
import me.avinas.tempo.data.local.RoomDatabaseTransactionRunner
import me.avinas.tempo.data.local.entities.Track
import me.avinas.tempo.data.repository.ArtistLinkingService
import me.avinas.tempo.data.repository.RoomTrackRepository
import me.avinas.tempo.data.repository.StatsRepository
import me.avinas.tempo.data.repository.TrackResolver
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SpotifyJsonImportIntegrationTest {
    private lateinit var context: Context
    private lateinit var database: AppDatabase
    private lateinit var service: SpotifyJsonImportService
    private lateinit var tempDir: File
    private val statsInvalidations = AtomicInteger(0)

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        tempDir = createTempDirectory("spotify-integration").toFile()
        statsInvalidations.set(0)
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
        val trackingStatsRepository =
            Proxy.newProxyInstance(
                StatsRepository::class.java.classLoader,
                arrayOf(StatsRepository::class.java),
            ) { _, method, _ ->
                if (method.name == "invalidateCache") {
                    statsInvalidations.incrementAndGet()
                }
                when (method.returnType) {
                    Boolean::class.javaPrimitiveType -> false
                    Int::class.javaPrimitiveType -> 0
                    Long::class.javaPrimitiveType -> 0L
                    else -> null
                }
            } as StatsRepository

        service =
            SpotifyJsonImportService(
                trackResolver = trackResolver,
                listeningEventDao = database.listeningEventDao(),
                artistLinkingService = artistLinkingService,
                enrichedMetadataDao = database.enrichedMetadataDao(),
                statsRepository = trackingStatsRepository,
                trackDao = database.trackDao(),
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

    private fun writeFile(name: String, content: String, withBom: Boolean = false): File {
        val file = File(tempDir, name)
        FileOutputStream(file).use { out ->
            if (withBom) {
                out.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))
            }
            out.write(content.toByteArray(Charsets.UTF_8))
        }
        return file
    }

    private fun writeZip(name: String, vararg entries: Pair<String, String>): File {
        val file = File(tempDir, name)
        ZipOutputStream(FileOutputStream(file)).use { zos ->
            for ((entryName, body) in entries) {
                zos.putNextEntry(ZipEntry(entryName))
                zos.write(body.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return file
    }

    @Test
    fun `extended history classifies music podcasts audiobooks null-metadata and invalidates stats`() = runTest {
        val json = """
            [
              {
                "ts": "2024-06-15T18:30:00Z",
                "platform": "android",
                "ms_played": 213400,
                "master_metadata_track_name": "Dreams",
                "master_metadata_album_artist_name": "Fleetwood Mac",
                "master_metadata_album_album_name": "Rumours",
                "spotify_track_uri": "spotify:track:0ofHAoxe9vBkTCp2UQIavz",
                "episode_name": null,
                "episode_show_name": null,
                "spotify_episode_uri": null,
                "audiobook_title": null,
                "audiobook_uri": null,
                "audiobook_chapter_uri": null,
                "audiobook_chapter_title": null,
                "reason_end": "trackdone",
                "skipped": false
              },
              {
                "ts": "2024-06-15T18:45:00Z",
                "platform": "android",
                "ms_played": 600000,
                "master_metadata_track_name": null,
                "master_metadata_album_artist_name": null,
                "master_metadata_album_album_name": null,
                "spotify_track_uri": null,
                "episode_name": "Episode 1",
                "episode_show_name": "Tech Show",
                "spotify_episode_uri": "spotify:episode:ep123",
                "reason_end": "trackdone",
                "skipped": false
              },
              {
                "ts": "2024-06-15T19:00:00Z",
                "platform": "android",
                "ms_played": 900000,
                "master_metadata_track_name": null,
                "master_metadata_album_artist_name": null,
                "master_metadata_album_album_name": null,
                "spotify_track_uri": null,
                "episode_name": null,
                "episode_show_name": null,
                "spotify_episode_uri": null,
                "audiobook_title": "Dune",
                "audiobook_uri": "spotify:show:book1",
                "audiobook_chapter_uri": "spotify:episode:chap1",
                "audiobook_chapter_title": "Chapter 1",
                "reason_end": "endplay",
                "skipped": false
              },
              {
                "ts": "2024-06-15T19:15:00Z",
                "platform": "android",
                "ms_played": 180000,
                "master_metadata_track_name": null,
                "master_metadata_album_artist_name": null,
                "master_metadata_album_album_name": null,
                "spotify_track_uri": "spotify:local:MyBand:MyAlbum:LocalSong:180",
                "episode_name": null,
                "episode_show_name": null,
                "spotify_episode_uri": null,
                "reason_end": "trackdone",
                "skipped": false
              },
              {
                "ts": "2024-06-15T19:20:00Z",
                "platform": "android",
                "ms_played": 12000,
                "master_metadata_track_name": "Short Skip",
                "master_metadata_album_artist_name": "Fleetwood Mac",
                "master_metadata_album_album_name": "Rumours",
                "spotify_track_uri": "spotify:track:1111111111111111111111",
                "reason_end": "fwdbtn",
                "skipped": true
              },
              {
                "ts": "2024-06-15T19:22:00Z",
                "platform": "android",
                "ms_played": 18000,
                "master_metadata_track_name": "Interlude",
                "master_metadata_album_artist_name": "Fleetwood Mac",
                "master_metadata_album_album_name": "Rumours",
                "spotify_track_uri": "spotify:track:2222222222222222222222",
                "reason_end": "trackdone",
                "skipped": false
              }
            ]
        """.trimIndent()

        val file = writeFile("Streaming_History_Audio_2024_0.json", json)
        val result = service.importFromUris(context, listOf(Uri.fromFile(file)))

        assertTrue(result.isSuccess)
        assertTrue("Expected zero warnings/errors, got: ${result.errors}", result.errors.isEmpty())
        assertEquals(2, result.tracksImported)
        assertEquals(2, result.eventsCreated)
        assertEquals(1, result.podcastsSkipped)
        assertEquals(2, result.nonMusicSkipped) // audiobook + local null-metadata row
        assertEquals(1, result.lowQualitySkipped) // 12s skip dropped; 18s trackdone kept
        assertTrue("Expected stats cache invalidation", statsInvalidations.get() >= 1)

        val dreams = database.trackDao().findBySpotifyId("0ofHAoxe9vBkTCp2UQIavz")
        assertNotNull(dreams)
        assertNotNull(dreams!!.primaryArtistId)
        val events = database.listeningEventDao().getEventsForTrack(dreams.id)
        assertEquals(1, events.size)
        assertEquals(100, events[0].completionPercentage)
        assertEquals(SpotifyJsonImportService.IMPORT_SOURCE, events[0].source)
        assertNotNull(events[0].contentFingerprint)
        assertNotNull(database.enrichedMetadataDao().forTrackSync(dreams.id))
    }

    @Test
    fun `cross-format reconciliation prevents double-counting between Account Data and Extended History`() = runTest {
        val basicJson = """
            [
              {
                "endTime": "2024-01-15 10:30",
                "artistName": "Fleetwood Mac",
                "trackName": "Dreams",
                "msPlayed": 213400
              }
            ]
        """.trimIndent()
        val extendedJson = """
            [
              {
                "ts": "2024-01-15T10:30:45Z",
                "ms_played": 213400,
                "master_metadata_track_name": "Dreams",
                "master_metadata_album_artist_name": "Fleetwood Mac",
                "master_metadata_album_album_name": "Rumours",
                "spotify_track_uri": "spotify:track:0ofHAoxe9vBkTCp2UQIavz",
                "reason_end": "trackdone",
                "skipped": false
              }
            ]
        """.trimIndent()

        // Step 1: Import Account Data first
        val basicFile = writeFile("StreamingHistory_music_0.json", basicJson)
        val basicResult = service.importFromUris(context, listOf(Uri.fromFile(basicFile)))
        assertTrue(basicResult.isSuccess)
        assertEquals(1, basicResult.eventsCreated)

        val tracksAfterBasic = database.trackDao().getAllSync()
        assertEquals(1, tracksAfterBasic.size)
        val eventsAfterBasic = database.listeningEventDao().getEventsForTrack(tracksAfterBasic[0].id)
        assertEquals(1, eventsAfterBasic.size)
        assertEquals(SpotifyJsonImportService.IMPORT_SOURCE_BASIC, eventsAfterBasic[0].source)

        // Step 2: Import Extended History covering the same play (45s precision diff)
        val extendedFile = writeFile("Streaming_History_Audio_2024_0.json", extendedJson)
        val extendedResult = service.importFromUris(context, listOf(Uri.fromFile(extendedFile)))
        assertTrue(extendedResult.isSuccess)

        // Extended (rank 70) must replace Basic (rank 65), NOT double-count, and backfill spotifyId/album
        val tracksAfterExtended = database.trackDao().getAllSync()
        assertEquals(1, tracksAfterExtended.size)
        assertEquals("0ofHAoxe9vBkTCp2UQIavz", tracksAfterExtended[0].spotifyId)
        assertEquals("Rumours", tracksAfterExtended[0].album)

        val eventsAfterExtended = database.listeningEventDao().getEventsForTrack(tracksAfterExtended[0].id)
        assertEquals(1, eventsAfterExtended.size)
        assertEquals(SpotifyJsonImportService.IMPORT_SOURCE, eventsAfterExtended[0].source)

        // Step 3: Re-importing Account Data after Extended must be skipped cleanly
        val reimportBasic = service.importFromUris(context, listOf(Uri.fromFile(basicFile)))
        assertTrue(reimportBasic.isSuccess)
        assertEquals(0, reimportBasic.eventsCreated)
        assertEquals(1, reimportBasic.duplicatesSkipped)
        assertEquals(1, database.listeningEventDao().getEventsForTrack(tracksAfterExtended[0].id).size)
    }

    @Test
    fun `malformed entries mid-array do not corrupt JsonReader or abort subsequent valid entries`() = runTest {
        val json = """
            [
              {
                "endTime": null,
                "artistName": "Broken Null Time",
                "trackName": "Bad 1",
                "msPlayed": 180000
              },
              "unexpected-string-element",
              {
                "endTime": "2024-03-01 12:00",
                "artistName": {"nested": "bad"},
                "trackName": "Bad 2",
                "msPlayed": "not-a-number"
              },
              {
                "endTime": "1999-01-01 00:00",
                "artistName": "Pre Spotify",
                "trackName": "Too Old",
                "msPlayed": 180000
              },
              {
                "endTime": "2024-03-01 12:05",
                "artistName": "Daft Punk",
                "trackName": "Around the World",
                "msPlayed": 240000.5
              },
              {
                "endTime": "2024-03-01 12:10",
                "artistName": "Daft Punk",
                "trackName": "Da Funk",
                "msPlayed": "195000"
              }
            ]
        """.trimIndent()

        val file = writeFile("StreamingHistory_music_0.json", json)
        val result = service.importFromUris(context, listOf(Uri.fromFile(file)))

        assertTrue(result.isSuccess)
        assertEquals(2, result.tracksImported)
        assertEquals(2, result.eventsCreated)
        assertTrue(result.errors.any { it.contains("malformed", ignoreCase = true) })

        // Re-importing the exact same file with malformed warnings must STILL report isSuccess = true
        val reimport = service.importFromUris(context, listOf(Uri.fromFile(file)))
        assertTrue("Re-import with only duplicates + malformed warning must succeed", reimport.isSuccess)
        assertEquals(0, reimport.eventsCreated)
        assertEquals(2, reimport.duplicatesSkipped)
    }

    @Test
    fun `empty spotify track URI does not collapse unrelated tracks into one cache entry`() = runTest {
        val json = """
            [
              {
                "ts": "2024-05-01T10:00:00Z",
                "ms_played": 180000,
                "master_metadata_track_name": "Song Alpha",
                "master_metadata_album_artist_name": "Artist One",
                "spotify_track_uri": "spotify:track:",
                "reason_end": "trackdone"
              },
              {
                "ts": "2024-05-01T10:05:00Z",
                "ms_played": 190000,
                "master_metadata_track_name": "Song Beta",
                "master_metadata_album_artist_name": "Artist Two",
                "spotify_track_uri": "spotify:track:",
                "reason_end": "trackdone"
              }
            ]
        """.trimIndent()

        val file = writeFile("Streaming_History_Audio_2024_0.json", json)
        val result = service.importFromUris(context, listOf(Uri.fromFile(file)))

        assertTrue(result.isSuccess)
        assertEquals(2, result.tracksImported)
        assertEquals(2, result.eventsCreated)
        assertEquals(2, database.trackDao().getAllSync().size)
    }

    @Test
    fun `handles UTF-8 BOM legacy NDJSON Account Data podcasts and skips non-history JSON files`() = runTest {
        val ndjson = listOf(
            """{"ts":"2023-08-10T14:00:00Z","ms_played":200000,"master_metadata_track_name":"Time","master_metadata_album_artist_name":"Pink Floyd","master_metadata_album_album_name":"The Dark Side of the Moon","spotify_track_uri":"spotify:track:3TO7bbrUKrOSPGRTB5MeCz","reason_end":"trackdone","skipped":false}""",
            """{"ts":"2023-08-10T14:07:00Z","ms_played":210000,"master_metadata_track_name":"Money","master_metadata_album_artist_name":"Pink Floyd","master_metadata_album_album_name":"The Dark Side of the Moon","spotify_track_uri":"spotify:track:0vFOzaXqZHahrZp6enQwQb","reason_end":"fwdbtn","skipped":false}""",
        ).joinToString("\n")
        val podcastBasicJson = """
            [
              {"endTime": "2024-02-01 09:00", "podcastName": "Science Vs", "episodeName": "Ep 1", "msPlayed": 1200000},
              {"endTime": "2024-02-02 09:00", "podcastName": "Science Vs", "episodeName": "Ep 2", "msPlayed": 1100000}
            ]
        """.trimIndent()
        val yourLibraryJson = """
            {
              "tracks": [
                {"artist": "Pink Floyd", "album": "Wish You Were Here", "track": "Shine On"}
              ]
            }
        """.trimIndent()

        val ndjsonFile = writeFile("endsong_0.json", ndjson, withBom = true)
        val podcastFile = writeFile("StreamingHistory_podcast_0.json", podcastBasicJson)
        val libraryFile = writeFile("YourLibrary.json", yourLibraryJson)

        val result = service.importFromUris(
            context,
            listOf(Uri.fromFile(libraryFile), Uri.fromFile(podcastFile), Uri.fromFile(ndjsonFile)),
        )

        assertTrue(result.isSuccess)
        assertEquals(2, result.tracksImported)
        assertEquals(2, result.eventsCreated)
        assertEquals(2, result.podcastsSkipped)

        val money = database.trackDao().findBySpotifyId("0vFOzaXqZHahrZp6enQwQb")
        assertNotNull(money)
        val moneyEvents = database.listeningEventDao().getEventsForTrack(money!!.id)
        assertEquals(1, moneyEvents.size)
        assertTrue("fwdbtn with skipped=false (2015-2022 Spotify bug) must still mark wasSkipped", moneyEvents[0].wasSkipped)
    }

    @Test
    fun `imports directly from Spotify export ZIP and prioritizes Extended over Account Data`() = runTest {
        val extendedAudio = """
            [
              {
                "ts": "2024-04-01T15:20:30Z",
                "ms_played": 205000,
                "master_metadata_track_name": "Nude",
                "master_metadata_album_artist_name": "Radiohead",
                "master_metadata_album_album_name": "In Rainbows",
                "spotify_track_uri": "spotify:track:35YyxFpE0ZOTyFx5b9iP2Q",
                "reason_end": "trackdone",
                "skipped": false
              }
            ]
        """.trimIndent()
        val basicMusic = """
            [
              {
                "endTime": "2024-04-01 15:20",
                "artistName": "Radiohead",
                "trackName": "Nude",
                "msPlayed": 205000
              },
              {
                "endTime": "2024-04-02 16:00",
                "artistName": "Radiohead",
                "trackName": "Reckoner",
                "msPlayed": 290000
              }
            ]
        """.trimIndent()
        val basicPodcast = """
            [
              {"endTime": "2024-04-02 17:00", "podcastName": "Pod", "episodeName": "Ep", "msPlayed": 300000}
            ]
        """.trimIndent()

        val zipFile = writeZip(
            "my_spotify_data.zip",
            "__MACOSX/Spotify Extended Streaming History/._Streaming_History_Audio_2024_0.json" to "garbage",
            "Spotify Extended Streaming History/ReadMeFirst_ExtendedStreamingHistory.pdf" to "%PDF-1.4",
            "Spotify Account Data/YourLibrary.json" to """{"tracks":[]}""",
            "Spotify Account Data/StreamingHistory_music_0.json" to basicMusic,
            "Spotify Account Data/StreamingHistory_podcast_0.json" to basicPodcast,
            "Spotify Extended Streaming History/Streaming_History_Audio_2024_0.json" to extendedAudio,
        )

        val result = service.importFromUris(context, listOf(Uri.fromFile(zipFile)))

        assertTrue("Expected ZIP import to succeed, errors=${result.errors}", result.isSuccess)
        assertEquals(2, result.tracksImported)
        assertEquals(2, result.eventsCreated) // Nude (deduped!) + Reckoner
        assertEquals(1, result.duplicatesSkipped)
        assertEquals(1, result.podcastsSkipped)

        val nude = database.trackDao().findBySpotifyId("35YyxFpE0ZOTyFx5b9iP2Q")
        assertNotNull(nude)
        val nudeEvents = database.listeningEventDao().getEventsForTrack(nude!!.id)
        assertEquals(1, nudeEvents.size)
        assertEquals(SpotifyJsonImportService.IMPORT_SOURCE, nudeEvents[0].source)
    }

    @Test
    fun `handles multi-year multi-thousand entry manifest import across chunk boundaries`() = runTest {
        val totalPlays = 2_400
        val uniqueTracks = 120
        val filesPerYear = 3
        val playsPerFile = totalPlays / filesPerYear
        val baseEpoch = Instant.parse("2018-01-01T12:00:00Z")

        val uris = (0 until filesPerYear).map { fileIdx ->
            val sb = StringBuilder(playsPerFile * 220)
            sb.append('[')
            for (i in 0 until playsPerFile) {
                if (i > 0) sb.append(',')
                val globalIdx = fileIdx * playsPerFile + i
                val trackIdx = globalIdx % uniqueTracks
                val ts = baseEpoch.plusSeconds(globalIdx.toLong() * 300L).toString()
                sb.append(
                    """{"ts":"$ts","ms_played":185000,"master_metadata_track_name":"Track $trackIdx","master_metadata_album_artist_name":"Artist ${trackIdx % 25}","master_metadata_album_album_name":"Album ${trackIdx % 40}","spotify_track_uri":"spotify:track:trackid${trackIdx.toString().padStart(15, '0')}","reason_end":"trackdone","skipped":false}""",
                )
            }
            sb.append(']')
            Uri.fromFile(writeFile("Streaming_History_Audio_${2018 + fileIdx}_$fileIdx.json", sb.toString()))
        }

        val manifest = service.writeImportManifest(context, uris)
        assertTrue(manifest.exists())

        val result = service.importFromManifest(context, manifest.absolutePath)

        assertTrue(result.isSuccess)
        assertTrue("Unexpected errors: ${result.errors}", result.errors.isEmpty())
        assertEquals(uniqueTracks, result.tracksImported)
        assertEquals(totalPlays, result.eventsCreated)
        assertEquals(0, result.duplicatesSkipped)
        assertEquals(filesPerYear, result.filesProcessed)
        assertFalse("Manifest should be cleaned up after completion", manifest.exists())
        assertEquals(uniqueTracks, database.trackDao().getCount())
    }

    @Test
    fun `backfills missing spotifyId album and primaryArtistId on existing track and clamps extreme ms_played offset`() = runTest {
        val preExistingId = database.trackDao().insert(
            Track(
                title = "Paranoid Android",
                artist = "Radiohead",
                album = null,
                duration = 383_000L,
                albumArtUrl = null,
                spotifyId = null,
                youtubeId = null,
                musicbrainzId = null,
                primaryArtistId = null,
                contentType = "MUSIC",
            ),
        )

        val endIso = "2024-09-10T20:00:00Z"
        val endMillis = Instant.parse(endIso).toEpochMilli()
        val json = """
            [
              {
                "ts": "$endIso",
                "ms_played": 86400000,
                "master_metadata_track_name": "Paranoid Android",
                "master_metadata_album_artist_name": "Radiohead",
                "master_metadata_album_album_name": "OK Computer",
                "spotify_track_uri": "spotify:track:6LgJvl0Xdtc73RJ1mmpotq",
                "reason_end": "trackdone",
                "skipped": false
              }
            ]
        """.trimIndent()

        val file = writeFile("Streaming_History_Audio_2024_0.json", json)
        val result = service.importFromUris(context, listOf(Uri.fromFile(file)))

        assertTrue(result.isSuccess)
        assertEquals(0, result.tracksImported)
        assertEquals(1, result.eventsCreated)

        val updated = database.trackDao().getTrackById(preExistingId)
        assertNotNull(updated)
        assertEquals("6LgJvl0Xdtc73RJ1mmpotq", updated!!.spotifyId)
        assertEquals("OK Computer", updated.album)
        assertNotNull(updated.primaryArtistId)

        val events = database.listeningEventDao().getEventsForTrack(preExistingId)
        assertEquals(1, events.size)
        // Start timestamp offset clamped to <= 4 hours (not shifted 24h back to previous day)
        assertEquals(endMillis - 4L * 60 * 60 * 1000L, events[0].timestamp)
        assertEquals(endMillis, events[0].endTimestamp)
    }

    @Test
    fun `truncated JSON preserves already parsed valid entries and reports a warning`() = runTest {
        val truncated = """
            [
              {
                "ts": "2024-07-01T10:00:00Z",
                "ms_played": 180000,
                "master_metadata_track_name": "Valid Before Cut",
                "master_metadata_album_artist_name": "Artist Cut",
                "spotify_track_uri": "spotify:track:validcuttrack000000001",
                "reason_end": "trackdone"
              },
              {
                "ts": "2024-07-01T10:05:00Z",
                "ms_played": 180000,
                "master_metadata_track_name": "Truncated
        """.trimIndent()

        val file = writeFile("Streaming_History_Audio_2024_0.json", truncated)
        val result = service.importFromUris(context, listOf(Uri.fromFile(file)))

        assertTrue("Valid entries before truncation should succeed with warning", result.isSuccess)
        assertEquals(1, result.tracksImported)
        assertEquals(1, result.eventsCreated)
        assertTrue(result.errors.isNotEmpty())
    }

    @Test
    fun `selecting only non-history files reports failure with clear message`() = runTest {
        val libraryFile = writeFile("YourLibrary.json", """{"tracks":[{"artist":"A","track":"B"}]}""")
        val searchFile = writeFile("SearchQueries.json", """[{"platform":"ANDROID","searchTime":"2024-01-01T00:00:00Z","searchQuery":"rock"}]""")

        val result = service.importFromUris(context, listOf(Uri.fromFile(libraryFile), Uri.fromFile(searchFile)))

        assertFalse(result.isSuccess)
        assertEquals(0, result.tracksImported)
        assertEquals(0, result.eventsCreated)
        assertTrue(result.errors.isNotEmpty())
    }

    @Test
    fun `format detection handles BOM empty arrays and renamed files`() {
        val bomExtended = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) +
            """[{"ts":"2024-01-01T00:00:00Z","ms_played":60000}]""".toByteArray(Charsets.UTF_8)
        assertEquals(
            SpotifyJsonImportService.SpotifyFileFormat.EXTENDED_ARRAY,
            service.detectSpotifyFileFormatFromBytes(bomExtended, "renamed_export.json"),
        )

        val basicMusic = """[{"endTime":"2024-01-01 10:00","artistName":"A","trackName":"B","msPlayed":60000}]"""
            .toByteArray(Charsets.UTF_8)
        assertEquals(
            SpotifyJsonImportService.SpotifyFileFormat.BASIC_MUSIC_ARRAY,
            service.detectSpotifyFileFormatFromBytes(basicMusic, "my_music.json"),
        )

        val basicPodcast = """[{"endTime":"2024-01-01 10:00","podcastName":"Show","episodeName":"Ep","msPlayed":60000}]"""
            .toByteArray(Charsets.UTF_8)
        assertEquals(
            SpotifyJsonImportService.SpotifyFileFormat.BASIC_PODCAST_ARRAY,
            service.detectSpotifyFileFormatFromBytes(basicPodcast, "renamed.json"),
        )

        val prettyObject = "{\n  \"tracks\": []\n}".toByteArray(Charsets.UTF_8)
        assertEquals(
            SpotifyJsonImportService.SpotifyFileFormat.UNSUPPORTED,
            service.detectSpotifyFileFormatFromBytes(prettyObject, "YourLibrary.json"),
        )
    }

    @Test
    fun `track alias resolution works with compact SpotifyTrackIndex and preserves manual artwork on backfill`() = runTest {
        val canonicalId = database.trackDao().insert(
            Track(
                title = "Bohemian Rhapsody",
                artist = "Queen",
                album = null,
                duration = 354_000L,
                albumArtUrl = "https://example.com/manual-cover.jpg",
                spotifyId = null,
                youtubeId = null,
                musicbrainzId = null,
                primaryArtistId = null,
                contentType = "MUSIC",
            ),
        )
        database.enrichedMetadataDao().setUserSelectedArtwork(
            trackId = canonicalId,
            albumArtUrl = "https://example.com/manual-cover.jpg",
            albumArtUrlSmall = "https://example.com/manual-cover.jpg",
            albumArtUrlLarge = "https://example.com/manual-cover.jpg",
            timestamp = 1_700_000_000_000L,
        )
        database.trackAliasDao().insertAlias(
            me.avinas.tempo.data.local.entities.TrackAlias(
                originalTitle = "Bohemian Rhapsody - Remastered 2011",
                originalArtist = "Queen",
                targetTrackId = canonicalId,
            ),
        )

        val json = """
            [
              {
                "ts": "2024-08-01T18:00:00Z",
                "ms_played": 354000,
                "master_metadata_track_name": "Bohemian Rhapsody - Remastered 2011",
                "master_metadata_album_artist_name": "Queen",
                "master_metadata_album_album_name": "A Night at the Opera",
                "spotify_track_uri": "spotify:track:7tFiyTwD0nx5a1eklYtX2J",
                "reason_end": "trackdone",
                "skipped": false
              }
            ]
        """.trimIndent()

        val file = writeFile("Streaming_History_Audio_2024_0.json", json)
        val result = service.importFromUris(context, listOf(Uri.fromFile(file)))

        assertTrue(result.isSuccess)
        assertEquals(0, result.tracksImported)
        assertEquals(1, result.eventsCreated)
        assertEquals(1, database.trackDao().getCount())

        val updated = database.trackDao().getTrackById(canonicalId)!!
        assertEquals("7tFiyTwD0nx5a1eklYtX2J", updated.spotifyId)
        assertEquals("A Night at the Opera", updated.album)
        assertEquals("https://example.com/manual-cover.jpg", updated.albumArtUrl)
        val meta = database.enrichedMetadataDao().forTrackSync(canonicalId)!!
        assertEquals(me.avinas.tempo.data.local.entities.AlbumArtSource.USER_SELECTED, meta.albumArtSource)
        assertEquals("https://example.com/manual-cover.jpg", meta.albumArtUrl)
    }

    @Test
    fun `10k-play multi-year scale import completes rapidly with exact track and event counts`() = runTest {
        val totalPlays = 10_000
        val uniqueTracks = 400
        val baseEpoch = Instant.parse("2016-01-01T00:00:00Z")
        val sb = StringBuilder(totalPlays * 230)
        sb.append('[')
        for (i in 0 until totalPlays) {
            if (i > 0) sb.append(',')
            val trackIdx = i % uniqueTracks
            val ts = baseEpoch.plusSeconds(i.toLong() * 240L).toString()
            sb.append(
                """{"ts":"$ts","platform":"android","conn_country":"US","ip_addr":"127.0.0.1","ms_played":200000,"master_metadata_track_name":"Scale Song $trackIdx","master_metadata_album_artist_name":"Scale Artist ${trackIdx % 60}","master_metadata_album_album_name":"Scale Album ${trackIdx % 100}","spotify_track_uri":"spotify:track:scale${trackIdx.toString().padStart(17, '0')}","episode_name":null,"episode_show_name":null,"spotify_episode_uri":null,"reason_start":"trackdone","reason_end":"trackdone","shuffle":true,"skipped":false,"offline":false,"incognito_mode":false}""",
            )
        }
        sb.append(']')

        val file = writeFile("Streaming_History_Audio_2016-2025_0.json", sb.toString())
        val result = service.importFromUris(context, listOf(Uri.fromFile(file)))

        assertTrue(result.isSuccess)
        assertTrue("Unexpected errors: ${result.errors}", result.errors.isEmpty())
        assertEquals(uniqueTracks, result.tracksImported)
        assertEquals(totalPlays, result.eventsCreated)
        assertEquals(uniqueTracks, database.trackDao().getCount())
    }
}
