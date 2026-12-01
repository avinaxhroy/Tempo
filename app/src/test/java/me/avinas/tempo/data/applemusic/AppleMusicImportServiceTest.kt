package me.avinas.tempo.data.applemusic

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.lang.reflect.Proxy
import java.time.Instant
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.test.runTest
import me.avinas.tempo.data.local.AppDatabase
import me.avinas.tempo.data.local.entities.EnrichmentStatus
import me.avinas.tempo.data.local.entities.Track
import me.avinas.tempo.data.repository.ArtistLinkingService
import me.avinas.tempo.data.repository.RoomTrackRepository
import me.avinas.tempo.data.repository.StatsRepository
import me.avinas.tempo.data.repository.TrackResolver
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AppleMusicImportServiceTest {

    private val tempDir = createTempDirectory("apple-import-service").toFile()
    private lateinit var context: Context
    private lateinit var database: AppDatabase
    private lateinit var service: AppleMusicImportService

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val trackRepository = RoomTrackRepository(
            context = context,
            dao = database.trackDao(),
            trackArtistDao = database.trackArtistDao(),
            manualContentMarkDao = database.manualContentMarkDao(),
            enrichedMetadataDao = database.enrichedMetadataDao(),
        )
        val trackResolver = TrackResolver(trackRepository, database.trackAliasDao())
        val artistLinkingService = ArtistLinkingService(
            trackDao = database.trackDao(),
            artistDao = database.artistDao(),
            trackArtistDao = database.trackArtistDao(),
            artistAliasDao = database.artistAliasDao(),
        )
        val noopStats = Proxy.newProxyInstance(
            StatsRepository::class.java.classLoader,
            arrayOf(StatsRepository::class.java),
        ) { _, _, _ -> Unit } as StatsRepository

        service = AppleMusicImportService(
            trackResolver = trackResolver,
            listeningEventDao = database.listeningEventDao(),
            trackRepository = trackRepository,
            artistLinkingService = artistLinkingService,
            enrichedMetadataDao = database.enrichedMetadataDao(),
            statsRepository = noopStats,
        )
    }

    @After
    fun tearDown() {
        database.close()
        tempDir.deleteRecursively()
    }

    @Test
    fun `staged file uri is imported in place`() {
        val staged = File(tempDir, "apple-music-import-1.zip").apply { writeText("payload") }

        val resolved = AppleMusicImportService.localFileOrNull(Uri.fromFile(staged))

        assertEquals(staged, resolved)
    }

    @Test
    fun `content uri still goes through the copying path`() {
        assertNull(AppleMusicImportService.localFileOrNull(Uri.parse("content://downloads/all/42")))
    }

    @Test
    fun `missing or unparsable local path falls back to copying`() {
        assertNull(AppleMusicImportService.localFileOrNull(Uri.fromFile(File(tempDir, "absent.zip"))))
        assertNull(AppleMusicImportService.localFileOrNull(Uri.parse("file:///dev/null/nope.zip")))
    }

    @Test
    fun `play duration below the tracking minimum is skipped`() {
        assertTrue(AppleMusicImportService.shouldImportApplePlay(25_000L))
        assertEquals(false, AppleMusicImportService.shouldImportApplePlay(24_999L))
    }

    @Test
    fun `userFacingError preserves empty-history and unreadable-uri messages`() {
        assertEquals(
            "No valid Apple Music listening history entries found",
            AppleMusicImportService.userFacingError(
                IllegalArgumentException("No valid Apple Music listening history entries found"),
            ),
        )
        assertEquals(
            "Invalid file URI",
            AppleMusicImportService.userFacingError(SecurityException("revoked")),
        )
    }

    @Test
    fun `repeated plays of a new track count tracksImported once and queue enrichment plus artist links`() = runTest {
        val baseTs = Instant.parse("2025-03-11T10:00:00Z").toEpochMilli()
        val parsed = AppleMusicExportParser.ParseResult(
            entries = listOf(
                AppleMusicExportParser.Entry("Sunflower", "Post Malone", "Spider-Verse", baseTs, 180_000L, 190_000L),
                AppleMusicExportParser.Entry("Sunflower", "Post Malone", "Spider-Verse", baseTs + 300_000L, 185_000L, 190_000L),
                AppleMusicExportParser.Entry("Sunflower", "Post Malone", "Spider-Verse", baseTs + 600_000L, 190_000L, 190_000L),
                AppleMusicExportParser.Entry("Mystery", AppleMusicExportParser.UNKNOWN_ARTIST, null, baseTs + 900_000L, 120_000L, null),
            ),
            malformedRows = 0,
            skippedNonAudioRows = 0,
            artistRecoveredRows = 3,
        )

        val result = service.importEntries(parsed, mutableListOf(), minimumPlayDurationMs = 25_000L)

        assertEquals(2, result.tracksImported)
        assertEquals(4, result.eventsCreated)
        assertEquals(0, result.duplicatesSkipped)

        val sunflower = database.trackDao().findByTitleAndArtist("Sunflower", "Post Malone")
        assertNotNull(sunflower)
        assertNotNull("Primary artist must be linked during import", sunflower!!.primaryArtistId)
        assertTrue(
            "track_artists junction must be populated during import",
            database.trackArtistDao().getRelationshipsForTrack(sunflower.id).isNotEmpty(),
        )

        val sunflowerMeta = database.enrichedMetadataDao().forTrackSync(sunflower.id)
        assertNotNull("Known-artist track must get an EnrichedMetadata row", sunflowerMeta)
        assertEquals(EnrichmentStatus.PENDING, sunflowerMeta!!.enrichmentStatus)

        val mystery = database.trackDao().findByTitleAndArtist("Mystery", AppleMusicExportParser.UNKNOWN_ARTIST)
        assertNotNull(mystery)
        val mysteryMeta = database.enrichedMetadataDao().forTrackSync(mystery!!.id)
        assertNotNull(mysteryMeta)
        assertEquals(EnrichmentStatus.SKIPPED, mysteryMeta!!.enrichmentStatus)

        // Re-importing the exact same entries is idempotent.
        val second = service.importEntries(parsed, mutableListOf(), minimumPlayDurationMs = 25_000L)
        assertEquals(0, second.tracksImported)
        assertEquals(0, second.eventsCreated)
        assertEquals(4, second.duplicatesSkipped)
    }

    @Test
    fun `scrub-split rows sharing Event Start Timestamp keep the longest play`() = runTest {
        val ts = Instant.parse("2025-03-11T10:00:00Z").toEpochMilli()
        val parsed = AppleMusicExportParser.ParseResult(
            entries = listOf(
                AppleMusicExportParser.Entry("Bohemian Rhapsody", "Queen", "A Night at the Opera", ts, 26_000L, 354_000L),
                AppleMusicExportParser.Entry("Bohemian Rhapsody", "Queen", "A Night at the Opera", ts, 350_000L, 354_000L),
                AppleMusicExportParser.Entry("Bohemian Rhapsody", "Queen", "A Night at the Opera", ts, 45_000L, 354_000L),
            ),
            malformedRows = 0,
            skippedNonAudioRows = 0,
            artistRecoveredRows = 0,
        )

        val result = service.importEntries(parsed, mutableListOf(), minimumPlayDurationMs = 25_000L)

        assertEquals(1, result.eventsCreated)
        assertEquals(2, result.duplicatesSkipped)
        val track = database.trackDao().findByTitleAndArtist("Bohemian Rhapsody", "Queen")!!
        val events = database.listeningEventDao().getEventsForTrack(track.id)
        assertEquals(1, events.size)
        assertEquals(350_000L, events.single().playDuration)
        assertEquals(false, events.single().wasSkipped)
    }

    @Test
    fun `unknown artist entry matches unambiguous existing Tempo track unless album contradicts`() = runTest {
        val existingId = database.trackDao().insert(
            Track(
                title = "Intro",
                artist = "The xx",
                album = "xx",
                duration = 127_000L,
                albumArtUrl = null,
                spotifyId = null,
                musicbrainzId = null,
            ),
        )
        val ts = Instant.parse("2025-03-11T10:00:00Z").toEpochMilli()
        val parsed = AppleMusicExportParser.ParseResult(
            entries = listOf(
                // Same album -> matches existing "The xx" track.
                AppleMusicExportParser.Entry("Intro", AppleMusicExportParser.UNKNOWN_ARTIST, "xx", ts, 120_000L, null),
                // Contradicting album -> must NOT merge into "The xx" track.
                AppleMusicExportParser.Entry("Intro", AppleMusicExportParser.UNKNOWN_ARTIST, "Mylo Xyloto", ts + 300_000L, 120_000L, null),
            ),
            malformedRows = 0,
            skippedNonAudioRows = 0,
            artistRecoveredRows = 0,
        )

        val result = service.importEntries(parsed, mutableListOf(), minimumPlayDurationMs = 25_000L)

        assertEquals(1, result.tracksImported)
        assertEquals(2, result.eventsCreated)
        assertEquals(1, database.listeningEventDao().getEventsForTrack(existingId).size)
        val separateUnknown = database.trackDao().findByTitleAndArtist("Intro", AppleMusicExportParser.UNKNOWN_ARTIST)
        assertNotNull(separateUnknown)
        assertEquals("Mylo Xyloto", separateUnknown!!.album)
    }

    @Test
    fun `streaming importFromUri handles multi-batch export beyond coalescing window`() = runTest {
        val csv = buildString {
            appendLine("Event Start Timestamp,Song Name,Artist Name,Media Type,Play Duration Milliseconds")
            val start = Instant.parse("2025-01-01T00:00:00Z").toEpochMilli()
            for (i in 0 until 1_200) {
                val ts = Instant.ofEpochMilli(start + i * 120_000L).toString()
                appendLine("$ts,Track ${i % 25},Artist ${i % 5},AUDIO,180000")
            }
            // Add an adjacent scrub-split pair at the end (short fragment followed by full listen).
            val scrubTs = Instant.ofEpochMilli(start + 1_300 * 120_000L).toString()
            appendLine("$scrubTs,Scrub Track,Scrub Artist,AUDIO,26000")
            appendLine("$scrubTs,Scrub Track,Scrub Artist,AUDIO,210000")
        }
        val staged = File(tempDir, "apple-music-import-stream.csv").apply { writeText(csv) }

        val result = service.importFromUri(context, Uri.fromFile(staged))

        assertEquals(26, result.tracksImported)
        assertEquals(1_201, result.eventsCreated)
        assertEquals(1, result.duplicatesSkipped)
        val scrubTrack = database.trackDao().findByTitleAndArtist("Scrub Track", "Scrub Artist")!!
        assertEquals(210_000L, database.listeningEventDao().getEventsForTrack(scrubTrack.id).single().playDuration)
    }
}
