package me.avinas.tempo.data.repository

import me.avinas.tempo.data.local.entities.Artist
import org.junit.Assert.assertEquals
import org.junit.Test

class ArtistLinkingServiceTest {

    @Test
    fun `merged fragments resolving to same canonical artist are not duplicated`() {
        val target = artist(id = 10, name = "Echo & The Bunnymen")

        val (primary, featured) = dedupeResolvedArtistCredits(
            primaryArtists = listOf(target, target),
            featuredArtists = emptyList()
        )

        assertEquals(listOf(target), primary)
        assertEquals(emptyList<Artist>(), featured)
    }

    @Test
    fun `primary credit wins when same canonical artist is also featured`() {
        val target = artist(id = 10, name = "Echo & The Bunnymen")
        val other = artist(id = 11, name = "Other Artist")

        val (primary, featured) = dedupeResolvedArtistCredits(
            primaryArtists = listOf(target),
            featuredArtists = listOf(target, other, other)
        )

        assertEquals(listOf(target), primary)
        assertEquals(listOf(other), featured)
    }

    private fun artist(id: Long, name: String) = Artist(
        id = id,
        name = name,
        imageUrl = null
    )
}
