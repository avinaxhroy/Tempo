package me.avinas.tempo.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import me.avinas.tempo.data.local.AppDatabase
import me.avinas.tempo.data.local.entities.Artist
import me.avinas.tempo.data.local.entities.ArtistAlias
import me.avinas.tempo.data.local.entities.Track
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Live tracking looks a track up by the artist string the player sends, but linking rewrites
 * `tracks.artist` right after insert. [ArtistLinkingService.canonicalArtistString] must predict
 * that rewrite exactly, otherwise a repeated song never finds its own row and is inserted again
 * on every play (the "200 entries, one play each" report).
 */
@RunWith(RobolectricTestRunner::class)
class ArtistLinkingCanonicalStringTest {

    private lateinit var database: AppDatabase
    private lateinit var linking: ArtistLinkingService

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries().build()
        linking = ArtistLinkingService(
            database.trackDao(),
            database.artistDao(),
            database.trackArtistDao(),
            database.artistAliasDao(),
        )
    }

    @After
    fun tearDown() = database.close()

    private suspend fun linkedArtist(raw: String): String {
        val id = database.trackDao().insert(track(raw))
        return linking.linkArtistsForTrack(database.trackDao().getTrackById(id)!!).artist
    }

    private suspend fun assertPredicted(raw: String) {
        val predicted = linking.canonicalArtistString(raw)
        assertEquals("canonical string for '$raw'", predicted, linkedArtist(raw))
    }

    @Test
    fun `artist merged into another artist is predicted as the target`() = runTest {
        val djo = database.artistDao().insert(Artist(name = "Djo", normalizedName = Artist.normalizeName("Djo"), imageUrl = null))
        database.artistAliasDao().insertAlias(ArtistAlias.create("Justice", djo))

        assertEquals("Djo", linking.canonicalArtistString("Justice"))
        assertPredicted("Justice")
    }

    @Test
    fun `respelled artist is predicted as the existing artist row name`() = runTest {
        database.artistDao().insert(Artist(name = "Djo", normalizedName = Artist.normalizeName("Djo"), imageUrl = null))

        assertEquals("Djo", linking.canonicalArtistString("D.J.O"))
        assertEquals("Djo", linking.canonicalArtistString("DJO"))
        assertPredicted("D.J.O")
    }

    @Test
    fun `multi artist separators are predicted`() = runTest {
        database.artistDao().insert(Artist(name = "Djo", normalizedName = Artist.normalizeName("Djo"), imageUrl = null))

        listOf(
            "Justice & Djo",
            "Justice | Djo",
            "Justice x Djo",
            "Justice, Djo feat. Guest",
            "The Night's Coming | GTA VI Trailer 3 Soundtrack",
        ).forEach { assertPredicted(it) }
    }

    @Test
    fun `unknown and blank artists are left alone`() = runTest {
        assertEquals("Unknown Artist", linking.canonicalArtistString("Unknown Artist"))
        assertEquals("", linking.canonicalArtistString(""))
    }

    @Test
    fun `canonical string creates no rows`() = runTest {
        linking.canonicalArtistString("Brand New Artist & Friend")

        assertEquals(0, database.artistDao().getAllArtistsSync().size)
    }

    private fun track(artist: String) = Track(
        title = "The Night's Coming",
        artist = artist,
        album = null,
        duration = null,
        albumArtUrl = null,
        spotifyId = null,
        musicbrainzId = null,
    )
}
