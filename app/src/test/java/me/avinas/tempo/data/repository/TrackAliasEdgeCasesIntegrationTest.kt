package me.avinas.tempo.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import me.avinas.tempo.data.analytics.NoOpAnalyticsTracker
import me.avinas.tempo.data.local.AppDatabase
import me.avinas.tempo.data.local.ArchiveTimestampCodec
import me.avinas.tempo.data.local.entities.Artist
import me.avinas.tempo.data.local.entities.ScrobbleArchive
import me.avinas.tempo.data.local.entities.Track
import me.avinas.tempo.data.local.entities.TrackAlias
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
class TrackAliasEdgeCasesIntegrationTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: TrackAliasRepository

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java
        ).allowMainThreadQueries().build()

        val linkingService = ArtistLinkingService(
            database.trackDao(),
            database.artistDao(),
            database.trackArtistDao(),
            database.artistAliasDao()
        )

        repository = TrackAliasRepository(
            database.trackAliasDao(),
            database.enrichedMetadataDao(),
            database.listeningEventDao(),
            database.trackDao(),
            database.scrobbleArchiveDao(),
            database,
            createStatsRepositoryProxy(),
            linkingService,
            NoOpAnalyticsTracker()
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `renaming or merging generic titles like untitled does not create track alias`() = runTest {
        val track1Id = database.trackDao().insert(track("Untitled ", "Drake"))
        val track2Id = database.trackDao().insert(track("Track 1", "Drake"))
        val targetId = database.trackDao().insert(track("Real Song", "Drake"))

        assertTrue(repository.renameTrack(track1Id, "Untitled ", "Fixed Song", "Drake"))
        assertTrue(repository.mergeTracks(track2Id, targetId))

        assertNull(database.trackAliasDao().findAlias("Untitled", "Drake"))
        assertNull(database.trackAliasDao().findAlias("Track 1", "Drake"))
        assertNull(database.trackAliasDao().findAliasTargetTrack("Untitled", "Drake"))
    }

    @Test
    fun `whitespace in track title or artist still matches trimmed alias`() = runTest {
        val trackId = database.trackDao().insert(track("Song With Space ", "Artist Name "))

        assertTrue(
            repository.renameTrack(
                trackId = trackId,
                previousTitle = "Song With Space ",
                newTitle = "Clean Song",
                artist = "Artist Name "
            )
        )

        assertEquals(trackId, database.trackAliasDao().findAliasTargetTrack("Song With Space", "Artist Name")?.id)
        assertEquals(trackId, database.trackAliasDao().findAliasTargetTrack("song with space ", "artist name")?.id)
    }

    @Test
    fun `reverse rename removes stale alias and casing rename avoids self alias`() = runTest {
        val trackId = database.trackDao().insert(track("Alpha", "Artist"))

        assertTrue(repository.renameTrack(trackId, "Alpha", "Beta", "Artist"))
        assertNotNull(database.trackAliasDao().findAlias("Alpha", "Artist"))

        // Reverse back to Alpha -> stale Alpha alias must be removed
        assertTrue(repository.renameTrack(trackId, "Beta", "Alpha", "Artist"))
        assertNull(database.trackAliasDao().findAlias("Alpha", "Artist"))
        assertNotNull(database.trackAliasDao().findAlias("Beta", "Artist"))

        // Casing-only rename Alpha -> alpha must not insert a self-alias
        assertTrue(repository.renameTrack(trackId, "Alpha", "alpha", "Artist"))
        assertNull(database.trackAliasDao().findAlias("alpha", "Artist"))
    }

    @Test
    fun `merging track copies spotifyId and youtubeId without unique constraint failure`() = runTest {
        val sourceId = database.trackDao().insert(
            track("Source", "Artist").copy(spotifyId = "sp-123", youtubeId = "yt-456")
        )
        val targetId = database.trackDao().insert(
            track("Target", "Artist").copy(spotifyId = null, youtubeId = null)
        )

        assertTrue(repository.mergeTracks(sourceId, targetId))

        val merged = database.trackDao().getTrackById(targetId)!!
        assertEquals("sp-123", merged.spotifyId)
        assertEquals("yt-456", merged.youtubeId)
        assertNull(database.trackDao().getTrackById(sourceId))
    }

    @Test
    fun `merging real artist into placeholder target rekeys archive onto real artist`() = runTest {
        val realArtistId = database.artistDao().insert(Artist(name = "Arijit Singh", imageUrl = null))
        val sourceId = database.trackDao().insert(
            track("Tum Hi Ho", "Arijit Singh").copy(primaryArtistId = realArtistId)
        )
        val targetId = database.trackDao().insert(
            track("Tum Hi Ho", "Release")
        )
        val timestamps = listOf(1_700_000_000_000L)
        database.scrobbleArchiveDao().insert(archive("Arijit Singh", "Tum Hi Ho", timestamps))

        assertTrue(repository.mergeTracks(sourceId, targetId))

        val surviving = database.trackDao().getTrackById(targetId)!!
        assertEquals("Arijit Singh", surviving.artist)

        val archived = database.scrobbleArchiveDao().getAll().single()
        assertEquals("Arijit Singh", archived.artistName)
        assertEquals(timestamps, ArchiveTimestampCodec.decompress(archived.timestampsBlob))
    }

    private fun track(title: String, artist: String) = Track(
        title = title,
        artist = artist,
        album = null,
        duration = null,
        albumArtUrl = null,
        spotifyId = null,
        musicbrainzId = null
    )

    private fun archive(artist: String, title: String, timestamps: List<Long>) = ScrobbleArchive(
        trackHash = ScrobbleArchive.generateTrackHash(artist, title),
        trackTitle = title,
        artistName = artist,
        artistNameNormalized = artist.lowercase().trim(),
        timestampsBlob = ArchiveTimestampCodec.compress(timestamps),
        playCount = timestamps.size,
        firstScrobble = timestamps.first(),
        lastScrobble = timestamps.last(),
        importId = 1L
    )

    private fun createStatsRepositoryProxy(): StatsRepository {
        return Proxy.newProxyInstance(
            StatsRepository::class.java.classLoader,
            arrayOf(StatsRepository::class.java)
        ) { _, method, _ ->
            when {
                method.name == "invalidateCache" || method.name == "notifyMetadataUpdate" -> Unit
                method.returnType == java.lang.Boolean.TYPE -> false
                method.returnType == java.lang.Integer.TYPE -> 0
                method.returnType == java.lang.Long.TYPE -> 0L
                method.returnType == List::class.java -> emptyList<Any>()
                else -> null
            }
        } as StatsRepository
    }
}
