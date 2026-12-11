package me.avinas.tempo.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import me.avinas.tempo.data.local.AppDatabase
import me.avinas.tempo.data.local.entities.ArtistRole
import me.avinas.tempo.data.local.entities.Track
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
class TrackCreditRepositoryTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: TrackCreditRepository
    private var cacheInvalidations = 0
    private var metadataNotifications = 0

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries().build()

        cacheInvalidations = 0
        metadataNotifications = 0

        val statsProxy = Proxy.newProxyInstance(
            StatsRepository::class.java.classLoader,
            arrayOf(StatsRepository::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "invalidateCache" -> {
                    cacheInvalidations++
                    Unit
                }
                "notifyMetadataUpdate" -> {
                    metadataNotifications++
                    Unit
                }
                else -> null
            }
        } as StatsRepository

        val enrichedProxy = Proxy.newProxyInstance(
            EnrichedMetadataRepository::class.java.classLoader,
            arrayOf(EnrichedMetadataRepository::class.java),
        ) { _, _, _ -> null } as EnrichedMetadataRepository

        val linkingService = ArtistLinkingService(
            database.trackDao(),
            database.artistDao(),
            database.trackArtistDao(),
            database.artistAliasDao(),
        )

        val challengeRepository = ChallengeRepository(
            database.gamificationDao(),
            database.statsDao(),
            database,
            enrichedProxy,
            statsProxy,
        )

        repository = TrackCreditRepository(
            database = database,
            trackDao = database.trackDao(),
            artistDao = database.artistDao(),
            trackArtistDao = database.trackArtistDao(),
            trackAliasDao = database.trackAliasDao(),
            scrobbleArchiveDao = database.scrobbleArchiveDao(),
            artistLinkingService = linkingService,
            statsRepository = statsProxy,
            challengeRepository = challengeRepository,
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `formatTrackArtistDisplay handles single duet featured and remixer credits`() {
        assertEquals(
            "Arijit Singh",
            formatTrackArtistDisplay(listOf(EditableArtistCredit(1L, "Arijit Singh", ArtistRole.PRIMARY))),
        )
        assertEquals(
            "Arijit Singh, Shreya Ghoshal",
            formatTrackArtistDisplay(
                listOf(
                    EditableArtistCredit(1L, "Arijit Singh", ArtistRole.PRIMARY),
                    EditableArtistCredit(2L, "Shreya Ghoshal", ArtistRole.PRIMARY),
                ),
            ),
        )
        assertEquals(
            "Drake feat. 21 Savage",
            formatTrackArtistDisplay(
                listOf(
                    EditableArtistCredit(1L, "Drake", ArtistRole.PRIMARY),
                    EditableArtistCredit(2L, "21 Savage", ArtistRole.FEATURED),
                ),
            ),
        )
        assertEquals(
            "Dua Lipa, Kaytranada feat. DaBaby",
            formatTrackArtistDisplay(
                listOf(
                    EditableArtistCredit(1L, "Dua Lipa", ArtistRole.PRIMARY),
                    EditableArtistCredit(2L, "DaBaby", ArtistRole.FEATURED),
                    EditableArtistCredit(3L, "Kaytranada", ArtistRole.REMIXER),
                ),
            ),
        )
    }

    @Test
    fun `updateTrackArtists saves multi-artist credits creates alias and invalidates caches`() = runTest {
        val trackId = database.trackDao().insert(
            Track(
                title = "Midnight Duet",
                artist = "Artist A",
                album = "Singles",
                duration = 210_000L,
                albumArtUrl = null,
                spotifyId = null,
                musicbrainzId = null,
            ),
        )

        val result = repository.updateTrackArtists(
            trackId = trackId,
            rawCredits = listOf(
                EditableArtistCredit(null, "Artist A", ArtistRole.PRIMARY),
                EditableArtistCredit(null, "Artist B", ArtistRole.FEATURED),
                EditableArtistCredit(null, "DJ Remix", ArtistRole.REMIXER),
            ),
        )

        assertTrue(result.isSuccess)
        val outcome = result.getOrThrow()
        assertEquals("Artist A, DJ Remix feat. Artist B", outcome.updatedArtistDisplay)

        val updatedTrack = database.trackDao().getTrackById(trackId)
        assertNotNull(updatedTrack)
        assertEquals("Artist A, DJ Remix feat. Artist B", updatedTrack!!.artist)
        assertEquals(outcome.credits.first().id, updatedTrack.primaryArtistId)

        val relationships = database.trackArtistDao().getRelationshipsForTrack(trackId)
        assertEquals(3, relationships.size)
        assertEquals(listOf(ArtistRole.PRIMARY, ArtistRole.FEATURED, ArtistRole.REMIXER), relationships.map { it.role })
        assertEquals(listOf(0, 1, 2), relationships.map { it.creditOrder })

        // Old single-artist string is aliased to this track so future plays match it
        val alias = database.trackAliasDao().findAliasTargetTrack("Midnight Duet", "Artist A")
        assertEquals(trackId, alias?.id)

        assertTrue(cacheInvalidations >= 1)
        assertTrue(metadataNotifications >= 1)
    }

    @Test
    fun `updateTrackArtists deduplicates repeated artists and upgrades featured to primary`() = runTest {
        val trackId = database.trackDao().insert(
            Track(
                title = "Collab",
                artist = "Solo",
                album = null,
                duration = 180_000L,
                albumArtUrl = null,
                spotifyId = null,
                musicbrainzId = null,
            ),
        )

        val result = repository.updateTrackArtists(
            trackId = trackId,
            rawCredits = listOf(
                EditableArtistCredit(null, "Solo", ArtistRole.FEATURED),
                EditableArtistCredit(null, "Solo", ArtistRole.PRIMARY),
                EditableArtistCredit(null, "Partner", ArtistRole.PRIMARY),
            ),
        )

        assertTrue(result.isSuccess)
        val relationships = database.trackArtistDao().getRelationshipsForTrack(trackId)
        assertEquals(2, relationships.size)
        assertEquals(ArtistRole.PRIMARY, relationships[0].role)
        assertEquals(ArtistRole.PRIMARY, relationships[1].role)
    }
}
