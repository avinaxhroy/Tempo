package me.avinas.tempo.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import me.avinas.tempo.data.analytics.NoOpAnalyticsTracker
import me.avinas.tempo.data.local.AppDatabase
import me.avinas.tempo.data.local.entities.Album
import me.avinas.tempo.data.local.entities.Artist
import me.avinas.tempo.data.local.entities.ArtistRole
import me.avinas.tempo.data.local.entities.ListeningEvent
import me.avinas.tempo.data.local.entities.Track
import me.avinas.tempo.data.local.entities.TrackArtist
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
class LibraryEditRepositoryTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: LibraryEditRepository

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries().build()

        val stats = Proxy.newProxyInstance(
            StatsRepository::class.java.classLoader,
            arrayOf(StatsRepository::class.java),
        ) { _, method, _ -> if (method.returnType == Void.TYPE) Unit else null } as StatsRepository
        val enriched = Proxy.newProxyInstance(
            EnrichedMetadataRepository::class.java.classLoader,
            arrayOf(EnrichedMetadataRepository::class.java),
        ) { _, _, _ -> null } as EnrichedMetadataRepository
        val linking = ArtistLinkingService(database.trackDao(), database.artistDao(), database.trackArtistDao(), database.artistAliasDao())
        val credits = TrackCreditRepository(
            database = database,
            trackDao = database.trackDao(),
            artistDao = database.artistDao(),
            trackArtistDao = database.trackArtistDao(),
            trackAliasDao = database.trackAliasDao(),
            scrobbleArchiveDao = database.scrobbleArchiveDao(),
            artistLinkingService = linking,
            statsRepository = stats,
            challengeRepository = ChallengeRepository(database.gamificationDao(), database.statsDao(), database, enriched, stats),
        )
        val aliases = TrackAliasRepository(
            database.trackAliasDao(),
            database.enrichedMetadataDao(),
            database.listeningEventDao(),
            database.trackDao(),
            database.scrobbleArchiveDao(),
            database,
            stats,
            linking,
            NoOpAnalyticsTracker(),
        )
        repository = LibraryEditRepository(
            database.trackDao(),
            database.artistDao(),
            database.albumDao(),
            database.trackArtistDao(),
            credits,
            aliases,
            stats,
            AlbumMergeRepository(
                database.albumDao(),
                database.artistDao(),
                database.trackDao(),
                database.trackArtistDao(),
                aliases,
                database.scrobbleArchiveDao(),
                database,
                stats,
            ),
        )
    }

    @After
    fun tearDown() = database.close()

    private suspend fun artist(name: String) = database.artistDao().insert(Artist(name = name, imageUrl = null))

    private suspend fun track(title: String, artistName: String, artistId: Long, album: String? = null): Long {
        val id = database.trackDao().insert(
            Track(
                title = title, artist = artistName, album = album, duration = null, albumArtUrl = null,
                spotifyId = null, musicbrainzId = null, primaryArtistId = artistId,
            )
        )
        database.trackArtistDao().insert(TrackArtist(trackId = id, artistId = artistId, role = ArtistRole.PRIMARY))
        return id
    }

    private suspend fun play(trackId: Long, at: Long) {
        database.listeningEventDao().insert(
            ListeningEvent(track_id = trackId, timestamp = at, playDuration = 180_000, completionPercentage = 100, source = "test")
        )
    }

    @Test
    fun `moving placeholder songs credits the new artist, merges exact duplicates and removes the emptied placeholder`() = runTest {
        val release = artist("Release")
        val adele = artist("Adele")
        val original = track("Hello", "Adele", adele)
        val stray = track("Hello", "Release", release)
        val other = track("Someone Like You", "Release", release)
        play(original, 1 * 86_400_000L)
        play(stray, 2 * 86_400_000L)

        val result = repository.moveTracksToArtist(
            listOf(stray, other),
            fromArtistId = release,
            target = LibraryEditRepository.ArtistTarget(adele, "Adele"),
        )

        assertEquals(2, result.moved)
        assertEquals(1, result.mergedDuplicates)
        assertTrue(result.sourceArtistDeleted)
        assertNull(database.artistDao().getArtistById(release))
        assertNull(database.trackDao().getTrackById(stray))
        assertEquals(2, database.listeningEventDao().getEventsForTrack(original).size)
        val moved = database.trackDao().getTrackById(other)
        assertEquals("Adele", moved?.artist)
        assertEquals(adele, moved?.primaryArtistId)
    }

    @Test
    fun `moving to a new name creates the artist`() = runTest {
        val release = artist("Release")
        val song = track("Live at the Hall", "Release", release)

        val result = repository.moveTracksToArtist(listOf(song), release, LibraryEditRepository.ArtistTarget(null, "Nils Frahm"))

        assertEquals(1, result.moved)
        val created = database.artistDao().getArtistByName("Nils Frahm")
        assertNotNull(created)
        assertEquals(created!!.id, database.trackDao().getTrackById(song)?.primaryArtistId)
    }

    @Test
    fun `custom album is created once, holds the songs and is marked custom`() = runTest {
        val artistId = artist("Hozier")
        val a = track("Take Me to Church (Live)", "Hozier", artistId)
        val b = track("Cherry Wine (Live)", "Hozier", artistId)

        val album = repository.createAlbum("Live sessions", artistId)
        val again = repository.createAlbum("live sessions", artistId)
        val changed = repository.addTracksToAlbum(listOf(a, b), album.id)

        assertEquals(album.id, again.id)
        assertEquals(Album.RELEASE_TYPE_CUSTOM, album.releaseType)
        assertEquals(2, changed)
        assertEquals("Live sessions", database.trackDao().getTrackById(a)?.album)
        assertTrue(database.albumDao().isCustomAlbum("Live sessions", artistId))
    }

    @Test
    fun `merging songs keeps the chosen one and moves every play to it`() = runTest {
        val artistId = artist("Daft Punk")
        val keep = track("One More Time", "Daft Punk", artistId)
        val dup1 = track("One More Time (Radio Edit)", "Daft Punk", artistId)
        val dup2 = track("One more time - Remastered", "Daft Punk", artistId)
        play(keep, 1 * 86_400_000L)
        play(dup1, 2 * 86_400_000L)
        play(dup2, 3 * 86_400_000L)

        val merged = repository.mergeTracks(keep, listOf(keep, dup1, dup2))

        assertEquals(2, merged)
        assertNull(database.trackDao().getTrackById(dup1))
        assertEquals(3, database.listeningEventDao().getEventsForTrack(keep).size)
    }
}
