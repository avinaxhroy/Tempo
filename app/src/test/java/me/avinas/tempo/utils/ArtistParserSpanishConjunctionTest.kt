package me.avinas.tempo.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for YouTube Music's localized Spanish artist lists, where the
 * final collaborators are joined with "y": `Artist A, Artist B y Artist C`.
 */
class ArtistParserSpanishConjunctionTest {

    @Test
    fun `splits two artists joined by spanish y`() {
        assertEquals(
            listOf("Artist A", "Artist B"),
            ArtistParser.getAllArtists("Artist A y Artist B")
        )
    }

    @Test
    fun `splits final pair in comma separated spanish artist list`() {
        assertEquals(
            listOf("Artist A", "Artist B", "Artist C"),
            ArtistParser.getAllArtists("Artist A, Artist B y Artist C")
        )
    }

    @Test
    fun `splits spanish collaborators in primary and featured sections`() {
        val parsed = ArtistParser.parse("Artist A y Artist B feat. Artist C y Artist D")

        assertEquals(listOf("Artist A", "Artist B"), parsed.primaryArtists)
        assertEquals(listOf("Artist C", "Artist D"), parsed.featuredArtists)
    }

    @Test
    fun `preserves atomic spanish and latin acts containing y`() {
        val atomicActs = listOf(
            "Andy y Lucas",
            "Fito y Fitipaldis",
            "Platero y Tú",
            "Jesse y Joy",
            "Chino y Nacho",
            "Mau y Ricky",
            "Wisin y Yandel",
            "Zion y Lennox",
            "Yahritza y su Esencia"
        )

        atomicActs.forEach { act ->
            assertEquals(listOf(act), ArtistParser.getAllArtists(act))
        }
    }

    @Test
    fun `splits every lowercase y when no known atomic act is present`() {
        assertEquals(
            listOf("Artist A", "Artist B", "Artist C"),
            ArtistParser.getAllArtists("Artist A y Artist B y Artist C")
        )
    }

    @Test
    fun `keeps a known latin duo intact when it collaborates with another artist`() {
        assertEquals(
            listOf("Mau y Ricky", "Camilo"),
            ArtistParser.getAllArtists("Mau y Ricky y Camilo")
        )
        assertEquals(
            listOf("Camilo", "Mau y Ricky"),
            ArtistParser.getAllArtists("Camilo y Mau y Ricky")
        )
    }

    @Test
    fun `mixed separators do not break atomic acts containing their own separator`() {
        assertEquals(
            listOf("Wisin & Yandel", "Daddy Yankee"),
            ArtistParser.getAllArtists("Wisin & Yandel y Daddy Yankee")
        )
        assertEquals(
            listOf("Mau y Ricky", "Camilo"),
            ArtistParser.getAllArtists("Mau y Ricky & Camilo")
        )
    }

    @Test
    fun `preserves a known spanish act when metadata omits accents`() {
        assertEquals(
            listOf("Platero y Tu"),
            ArtistParser.getAllArtists("Platero y Tu")
        )
    }

    @Test
    fun `preserves a known latin act with repeated whitespace`() {
        assertEquals(
            listOf("Mau y Ricky"),
            ArtistParser.getAllArtists("Mau   y\tRicky")
        )
    }

    @Test
    fun `user taught atomic act containing y is preserved`() {
        try {
            ArtistParser.loadUserKnownBands(setOf("Custom y Band"))

            assertEquals(
                listOf("Custom y Band"),
                ArtistParser.getAllArtists("Custom y Band")
            )
            assertEquals(
                listOf("Custom y Band", "Camilo"),
                ArtistParser.getAllArtists("Custom y Band y Camilo")
            )
        } finally {
            ArtistParser.loadUserKnownBands(emptySet())
        }
    }

    @Test
    fun `english separator behavior is unchanged`() {
        assertEquals(
            listOf("Ariana Grande", "Justin Bieber"),
            ArtistParser.getAllArtists("Ariana Grande & Justin Bieber")
        )
        assertEquals(
            listOf("Dead & Company"),
            ArtistParser.getAllArtists("Dead & Company")
        )
        assertEquals(
            listOf("Artist A", "Artist B"),
            ArtistParser.getAllArtists("Artist A and Artist B")
        )
    }

    @Test
    fun `english atomic acts survive spanish localized collaborations`() {
        assertEquals(
            listOf("Tyler, The Creator", "Bad Bunny"),
            ArtistParser.getAllArtists("Tyler, The Creator y Bad Bunny")
        )
        assertEquals(
            listOf("Florence and the Machine", "Foo Fighters"),
            ArtistParser.getAllArtists("Florence and the Machine y Foo Fighters")
        )
    }

    @Test
    fun `does not split uppercase stylized y`() {
        assertEquals(
            listOf("Alpha Y Omega"),
            ArtistParser.getAllArtists("Alpha Y Omega")
        )
    }

    @Test
    fun `does not split a leading y in an artist name`() {
        assertEquals(
            listOf("Y La Bamba"),
            ArtistParser.getAllArtists("Y La Bamba")
        )
    }

    @Test
    fun `spanish y remains mechanically detectable for rename repair`() {
        assertEquals(
            listOf("Foo", "Bar"),
            ArtistParser.splitMechanicallyForRenameDetection("Foo y Bar")
        )
        assertTrue(ArtistParser.shouldPersistAsUserKnownBand("Foo y Bar"))
    }
}
