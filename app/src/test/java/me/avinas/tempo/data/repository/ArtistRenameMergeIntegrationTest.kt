package me.avinas.tempo.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import me.avinas.tempo.data.analytics.NoOpAnalyticsTracker
import me.avinas.tempo.data.local.AppDatabase
import me.avinas.tempo.data.local.ArchiveTimestampCodec
import me.avinas.tempo.data.local.entities.Album
import me.avinas.tempo.data.local.entities.AlbumArtSource
import me.avinas.tempo.data.local.entities.Artist
import me.avinas.tempo.data.local.entities.ArtistAlias
import me.avinas.tempo.data.local.entities.ScrobbleArchive
import me.avinas.tempo.data.local.entities.Track
import me.avinas.tempo.data.local.entities.TrackAlias
import me.avinas.tempo.data.local.entities.TrackArtist
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
class ArtistRenameMergeIntegrationTest {

    private lateinit var database: AppDatabase
    private lateinit var mergeRepository: ArtistMergeRepository
    private lateinit var renameRepository: ArtistRenameRepository
    private lateinit var linkingService: ArtistLinkingService

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java
        ).allowMainThreadQueries().build()

        val statsRepository = createStatsRepositoryProxy()
        val tracker = NoOpAnalyticsTracker()
        mergeRepository = ArtistMergeRepository(
            database.artistAliasDao(),
            database.artistDao(),
            database.trackArtistDao(),
            database.trackDao(),
            database.albumDao(),
            database.scrobbleArchiveDao(),
            database,
            statsRepository,
            tracker
        )
        renameRepository = ArtistRenameRepository(
            database.artistDao(),
            database.userKnownArtistDao(),
            mergeRepository,
            database.trackDao(),
            statsRepository,
            database,
            tracker
        )
        linkingService = ArtistLinkingService(
            database.trackDao(),
            database.artistDao(),
            database.trackArtistDao(),
            database.artistAliasDao()
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `rename with split merge is idempotent after repeated canonical linking`() = runTest {
        val echoId = database.artistDao().insert(artist("Echo"))
        val bunnymenId = database.artistDao().insert(artist("The Bunnymen"))
        val targetName = "Echo & The Bunnymen"
        val track1Id = database.trackDao().insert(track("Song One", "Echo", echoId))
        val track2Id = database.trackDao().insert(track("Song Two", "The Bunnymen", bunnymenId))

        val resultArtistId = renameRepository.renameAndMerge(
            artistId = echoId,
            newName = targetName,
            mergeArtistIds = listOf(bunnymenId)
        )

        assertEquals(echoId, resultArtistId)
        assertEquals(targetName, database.artistDao().getArtistById(echoId)?.name)
        assertNull(database.artistDao().getArtistById(bunnymenId))
        assertNotNull(database.userKnownArtistDao().findByNormalizedName(targetName.trim().lowercase()))

        repeat(3) {
            linkingService.linkArtistsForTrack(database.trackDao().getTrackById(track1Id)!!)
            linkingService.linkArtistsForTrack(database.trackDao().getTrackById(track2Id)!!)
        }

        assertEquals(targetName, database.trackDao().getTrackById(track1Id)?.artist)
        assertEquals(targetName, database.trackDao().getTrackById(track2Id)?.artist)
        assertEquals(
            1,
            database.trackArtistDao().getRelationshipsForTrack(track1Id)
                .count { it.artistId == echoId }
        )
    }

    @Test
    fun `pure rename rewrites archived scrobbles and preserves timestamps`() = runTest {
        val sourceId = database.artistDao().insert(artist("Old Name"))
        val timestamps = listOf(1_700_000_000_000L, 1_700_000_600_000L)
        database.scrobbleArchiveDao().insert(
            archive(artistName = "Old Name", trackTitle = "Archived Song", timestamps = timestamps)
        )
        database.scrobbleArchiveDao().insert(
            archive(
                artistName = "Old Name, Other Artist",
                trackTitle = "Archived Collaboration",
                timestamps = timestamps
            )
        )

        val resultArtistId = renameRepository.renameAndMerge(
            artistId = sourceId,
            newName = "New Name",
            mergeArtistIds = emptyList()
        )

        assertEquals(sourceId, resultArtistId)
        val rows = database.scrobbleArchiveDao().getAll()
        assertEquals(2, rows.size)
        val renamedSolo = rows.single { it.trackTitle == "Archived Song" }
        assertEquals("New Name", renamedSolo.artistName)
        assertEquals(
            ScrobbleArchive.generateTrackHash("New Name", "Archived Song"),
            renamedSolo.trackHash
        )
        assertEquals(timestamps, ArchiveTimestampCodec.decompress(renamedSolo.timestampsBlob))
        assertEquals(timestamps.size, renamedSolo.playCount)
        val renamedCollaboration = rows.single { it.trackTitle == "Archived Collaboration" }
        assertEquals("New Name, Other Artist", renamedCollaboration.artistName)
    }

    @Test
    fun `merged fragments resolve to one canonical artist even when parser splits target`() = runTest {
        val targetId = database.artistDao().insert(artist("Quantum & Buttons"))
        val quantumId = database.artistDao().insert(artist("Quantum"))
        val buttonsId = database.artistDao().insert(artist("Buttons"))
        val trackId = database.trackDao().insert(track("Song One", "Quantum & Buttons", quantumId))

        assertTrue(mergeRepository.mergeArtists(quantumId, targetId))
        assertTrue(mergeRepository.mergeArtists(buttonsId, targetId))

        repeat(3) {
            linkingService.linkArtistsForTrack(database.trackDao().getTrackById(trackId)!!)
        }

        val linkedTrack = database.trackDao().getTrackById(trackId)
        assertEquals("Quantum & Buttons", linkedTrack?.artist)
        assertEquals(targetId, linkedTrack?.primaryArtistId)
        assertEquals(
            listOf(targetId),
            database.trackArtistDao().getRelationshipsForTrack(trackId).map { it.artistId }.distinct()
        )
    }

    @Test
    fun `rename to existing target merges into canonical target and preserves history`() = runTest {
        val malformedName = "Echo & Echo & The Bunnymen"
        val targetName = "Echo & The Bunnymen"
        val malformedId = database.artistDao().insert(artist(malformedName))
        val targetId = database.artistDao().insert(artist(targetName))
        val trackId = database.trackDao().insert(track("Song One", malformedName, malformedId))
        val timestamps = listOf(1_700_000_000_000L)
        database.scrobbleArchiveDao().insert(
            archive(artistName = malformedName, trackTitle = "Archived Song", timestamps = timestamps)
        )

        val resultArtistId = renameRepository.renameAndMerge(
            artistId = malformedId,
            newName = targetName,
            mergeArtistIds = emptyList()
        )

        assertEquals(targetId, resultArtistId)
        assertNull(database.artistDao().getArtistById(malformedId))
        val updatedTrack = database.trackDao().getTrackById(trackId)
        assertEquals(targetName, updatedTrack?.artist)
        assertEquals(targetId, updatedTrack?.primaryArtistId)
        assertEquals(
            targetId,
            database.artistAliasDao()
                .findAlias(Artist.normalizeName(malformedName))
                ?.targetArtistId
        )
        val archiveRow = database.scrobbleArchiveDao().getAll().single { it.trackTitle == "Archived Song" }
        assertEquals(targetName, archiveRow.artistName)
        assertEquals(timestamps, ArchiveTimestampCodec.decompress(archiveRow.timestampsBlob))
    }

    @Test
    fun `repair collapses malformed artist row into canonical target and relinks track`() = runTest {
        val malformedName = "Echo & Echo & The Bunnymen"
        val targetName = "Echo & The Bunnymen"
        val malformedId = database.artistDao().insert(artist(malformedName))
        val targetId = database.artistDao().insert(artist(targetName))
        val trackId = database.trackDao().insert(track("Song One", malformedName, malformedId))
        database.trackArtistDao().insert(TrackArtist(trackId = trackId, artistId = malformedId))
        val repairService = ArtistRepairService(
            ApplicationProvider.getApplicationContext(),
            database.artistDao(),
            database.artistAliasDao(),
            database.trackDao(),
            database.trackArtistDao(),
            linkingService,
            mergeRepository,
            createStatsRepositoryProxy()
        )

        repairService.runRepairIfNeeded()

        assertNull(database.artistDao().getArtistById(malformedId))
        val repairedTrack = database.trackDao().getTrackById(trackId)
        assertEquals(targetName, repairedTrack?.artist)
        assertEquals(targetId, repairedTrack?.primaryArtistId)
        assertEquals(
            listOf(targetId),
            database.trackArtistDao().getRelationshipsForTrack(trackId).map { it.artistId }.distinct()
        )
    }

    @Test
    fun `failed split merge rolls back rename and denormalized track update`() = runTest {
        val sourceId = database.artistDao().insert(artist("Echo"))
        val targetId = database.artistDao().insert(artist("Echo & The Bunnymen"))
        val trackId = database.trackDao().insert(track("Song One", "Echo", sourceId))

        val result = renameRepository.renameAndMerge(
            artistId = sourceId,
            newName = "Echo & The Bunnymen",
            mergeArtistIds = listOf(999_999L)
        )

        assertNull(result)
        assertEquals("Echo", database.artistDao().getArtistById(sourceId)?.name)
        assertEquals(targetId, database.artistDao().getArtistById(targetId)?.id)
        assertEquals("Echo", database.trackDao().getTrackById(trackId)?.artist)
        assertNull(
            database.userKnownArtistDao().findByNormalizedName(
                "Echo & The Bunnymen".trim().lowercase()
            )
        )
    }

    @Test
    fun `merging untitled or unknown artists into real artist never creates alias`() = runTest {
        val targetId = database.artistDao().insert(artist("Drake"))
        val untitledId = database.artistDao().insert(artist("Untitled "))
        val unknownId = database.artistDao().insert(artist("Unknown"))
        val releaseId = database.artistDao().insert(artist("Release"))

        assertTrue(mergeRepository.mergeArtists(untitledId, targetId))
        assertTrue(mergeRepository.mergeArtists(unknownId, targetId))
        assertTrue(mergeRepository.mergeArtists(releaseId, targetId))

        assertNull(database.artistAliasDao().findAlias("untitled"))
        assertNull(database.artistAliasDao().findAlias("unknown"))
        assertNull(database.artistAliasDao().findAlias("release"))

        // A future unrelated song credited to "Untitled" must NOT resolve to Drake
        val newUntitled = linkingService.getOrCreateArtist("Untitled")
        assertTrue(newUntitled.id != targetId)
        assertEquals("Untitled", newUntitled.name)
    }

    @Test
    fun `pure artist rename creates alias for safe names and clears stale alias on target`() = runTest {
        val cId = database.artistDao().insert(artist("Canonical C"))
        database.artistAliasDao().insertAlias(ArtistAlias.create("Target B", cId))

        val topicId = database.artistDao().insert(artist("Some Artist - Topic"))
        val renamedId = renameRepository.renameAndMerge(topicId, "Target B")
        assertEquals(topicId, renamedId)

        // Stale alias "target b -> C" was removed so "Target B" stays independent
        assertNull(database.artistAliasDao().findAlias("target b"))
        val resolvedTarget = linkingService.getOrCreateArtist("Target B")
        assertEquals(topicId, resolvedTarget.id)

        // Old name "Some Artist - Topic" now aliases to the renamed artist
        assertEquals(topicId, database.artistAliasDao().findAlias("some artist topic")?.targetArtistId)
        val resolvedOld = linkingService.getOrCreateArtist("Some Artist - Topic")
        assertEquals(topicId, resolvedOld.id)

        // Renaming away from "Untitled" must NOT create an alias for "untitled"
        val untitledId = database.artistDao().insert(artist("Untitled"))
        renameRepository.renameAndMerge(untitledId, "Real Artist")
        assertNull(database.artistAliasDao().findAlias("untitled"))
    }

    @Test
    fun `rename auto-merge updates existing artist tracks and archive on casing change`() = runTest {
        val sourceId = database.artistDao().insert(artist("drake_dup"))
        val existingId = database.artistDao().insert(artist("drake"))
        val existingTrackId = database.trackDao().insert(track("One Dance", "drake", existingId))
        database.scrobbleArchiveDao().insert(
            archive(artistName = "drake", trackTitle = "Old Hit", timestamps = listOf(1_700_000_000_000L))
        )

        val resultId = renameRepository.renameAndMerge(sourceId, "Drake")
        assertEquals(existingId, resultId)
        assertEquals("Drake", database.artistDao().getArtistById(existingId)?.name)
        assertEquals("Drake", database.trackDao().getTrackById(existingTrackId)?.artist)
        assertEquals("Drake", database.scrobbleArchiveDao().getAll().single().artistName)
    }

    @Test
    fun `artist merge respects USER_RESET and USER_SELECTED artwork and deduplicates albums`() = runTest {
        val sourceId = database.artistDao().insert(
            Artist(
                name = "Source",
                imageUrl = "https://example.com/source.jpg",
                imageArtSource = AlbumArtSource.USER_SELECTED
            )
        )
        val targetResetId = database.artistDao().insert(
            Artist(
                name = "Target Reset",
                imageUrl = null,
                imageArtSource = AlbumArtSource.USER_RESET
            )
        )
        database.albumDao().insert(
            Album(title = "Greatest Hits", artistId = sourceId, releaseYear = 2020, artworkUrl = null, musicbrainzId = "mb-album-1")
        )
        database.albumDao().insert(
            Album(title = "Greatest Hits", artistId = targetResetId, releaseYear = null, artworkUrl = null, musicbrainzId = null)
        )
        database.albumDao().insert(
            Album(title = "Unique Album", artistId = sourceId, releaseYear = 2021, artworkUrl = null)
        )

        assertTrue(mergeRepository.mergeArtists(sourceId, targetResetId))

        val mergedTarget = database.artistDao().getArtistById(targetResetId)!!
        assertNull(mergedTarget.imageUrl)
        assertEquals(AlbumArtSource.USER_RESET, mergedTarget.imageArtSource)

        val targetAlbums = database.albumDao().getAlbumsForArtistSync(targetResetId)
        assertEquals(2, targetAlbums.size)
        val deduped = targetAlbums.single { it.title == "Greatest Hits" }
        assertEquals(2020, deduped.releaseYear)
        assertEquals("mb-album-1", deduped.musicbrainzId)
    }

    @Test
    fun `artist rename skips user_known_artists for untitled and featuring credits`() = runTest {
        val id1 = database.artistDao().insert(artist("Temp1"))
        val id2 = database.artistDao().insert(artist("Temp2"))

        renameRepository.renameAndMerge(id1, "Untitled")
        renameRepository.renameAndMerge(id2, "Travis Scott feat. Drake")

        assertNull(database.userKnownArtistDao().findByNormalizedName("untitled"))
        assertNull(database.userKnownArtistDao().findByNormalizedName("travis scott feat. drake"))
    }

    @Test
    fun `track aliases remain resolvable after artist rename`() = runTest {
        val artistId = database.artistDao().insert(artist("Old Artist"))
        val trackId = database.trackDao().insert(track("New Song Title", "Old Artist", artistId))
        database.trackAliasDao().insertAlias(
            TrackAlias(targetTrackId = trackId, originalTitle = "Old Song Title", originalArtist = "Old Artist")
        )

        renameRepository.renameAndMerge(artistId, "New Artist")

        assertNotNull(database.trackAliasDao().findAliasTargetTrack("Old Song Title", "Old Artist"))
        assertEquals(trackId, database.trackAliasDao().findAliasTargetTrack("Old Song Title", "New Artist")?.id)
    }

    private fun artist(name: String) = Artist(
        name = name,
        imageUrl = null
    )

    private fun archive(artistName: String, trackTitle: String, timestamps: List<Long>): ScrobbleArchive {
        val sortedTimestamps = timestamps.sorted()
        return ScrobbleArchive(
            trackHash = ScrobbleArchive.generateTrackHash(artistName, trackTitle),
            trackTitle = trackTitle,
            artistName = artistName,
            artistNameNormalized = artistName.lowercase().trim(),
            timestampsBlob = ArchiveTimestampCodec.compress(sortedTimestamps),
            playCount = sortedTimestamps.size,
            firstScrobble = sortedTimestamps.first(),
            lastScrobble = sortedTimestamps.last(),
            importId = 1L
        )
    }

    private fun track(title: String, artistName: String, primaryArtistId: Long) = Track(
        title = title,
        artist = artistName,
        album = null,
        duration = null,
        albumArtUrl = null,
        spotifyId = null,
        musicbrainzId = null,
        primaryArtistId = primaryArtistId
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
