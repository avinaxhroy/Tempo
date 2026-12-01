package me.avinas.tempo.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Tests for [ArtistNameReplacer], the Kotlin-side replacement used during
 * artist merge to rewrite multi-artist track strings. It replaced a fragile
 * LIKE-based SQL UPDATE that only understood ", " and treated '%' / '_' in
 * artist names as wildcards.
 */
class ArtistNameReplacerTest {

    @Test
    fun `replaces first segment`() {
        assertEquals(
            "NewArtist, OtherArtist",
            ArtistNameReplacer.replaceSegment("OldArtist, OtherArtist", "OldArtist", "NewArtist")
        )
    }

    @Test
    fun `replaces last segment`() {
        assertEquals(
            "OtherArtist, NewArtist",
            ArtistNameReplacer.replaceSegment("OtherArtist, OldArtist", "OldArtist", "NewArtist")
        )
    }

    @Test
    fun `replaces middle segment`() {
        assertEquals(
            "A, NewArtist, C",
            ArtistNameReplacer.replaceSegment("A, OldArtist, C", "OldArtist", "NewArtist")
        )
    }

    @Test
    fun `replacement is case insensitive`() {
        assertEquals(
            "NewArtist, B",
            ArtistNameReplacer.replaceSegment("OLDARTIST, B", "oldartist", "NewArtist")
        )
    }

    @Test
    fun `does not replace partial names`() {
        // "Art" must not match inside "Artie Shaw"
        assertNull(ArtistNameReplacer.replaceSegment("Artie Shaw, B", "Art", "NewArt"))
    }

    @Test
    fun `handles ampersand separator`() {
        assertEquals(
            "NewArtist & B",
            ArtistNameReplacer.replaceSegment("OldArtist & B", "OldArtist", "NewArtist")
        )
    }

    @Test
    fun `handles pipe separator`() {
        assertEquals(
            "A | NewArtist",
            ArtistNameReplacer.replaceSegment("A | OldArtist", "OldArtist", "NewArtist")
        )
    }

    @Test
    fun `handles slash separator`() {
        assertEquals(
            "NewArtist / B",
            ArtistNameReplacer.replaceSegment("OldArtist / B", "OldArtist", "NewArtist")
        )
    }

    @Test
    fun `handles featuring separator`() {
        assertEquals(
            "A feat. NewArtist",
            ArtistNameReplacer.replaceSegment("A feat. OldArtist", "OldArtist", "NewArtist")
        )
    }

    @Test
    fun `handles parenthesized featuring`() {
        assertEquals(
            "A (feat. NewArtist)",
            ArtistNameReplacer.replaceSegment("A (feat. OldArtist)", "OldArtist", "NewArtist")
        )
    }

    @Test
    fun `handles bracketed featuring`() {
        assertEquals(
            "A [ft. NewArtist]",
            ArtistNameReplacer.replaceSegment("A [ft. OldArtist]", "OldArtist", "NewArtist")
        )
    }

    @Test
    fun `names with percent and underscore are matched literally`() {
        // The old SQL LIKE treated these as wildcards and corrupted rows
        assertEquals(
            "New100%, B",
            ArtistNameReplacer.replaceSegment("100%, B", "100%", "New100%")
        )
        assertEquals(
            "A, _new",
            ArtistNameReplacer.replaceSegment("A, _old", "_old", "_new")
        )
    }

    @Test
    fun `replaces matching segments and collapses redundant duplicate credits`() {
        assertEquals(
            "NewArtist, B",
            ArtistNameReplacer.replaceSegment("OldArtist, B, OldArtist", "OldArtist", "NewArtist")
        )
    }

    @Test
    fun `returns null when nothing matches`() {
        assertNull(ArtistNameReplacer.replaceSegment("A, B", "C", "D"))
    }

    @Test
    fun `returns null for blank inputs`() {
        assertNull(ArtistNameReplacer.replaceSegment("", "A", "B"))
        assertNull(ArtistNameReplacer.replaceSegment("A, B", "", "B"))
    }

    @Test
    fun `word separator does not match inside a name`() {
        // "x" as a letter inside a name must not act as a separator
        assertNull(ArtistNameReplacer.replaceSegment("Maxwell, B", "well", "New"))
    }

    @Test
    fun `already correct complex target is idempotent`() {
        assertNull(
            ArtistNameReplacer.replaceSegment(
                "Echo & The Bunnymen",
                "Echo",
                "Echo & The Bunnymen"
            )
        )
    }

    @Test
    fun `merging a trailing fragment into a complex target collapses duplication`() {
        assertEquals(
            "Echo & The Bunnymen",
            ArtistNameReplacer.replaceSegment(
                "Echo & The Bunnymen & The Bunnymen",
                "The Bunnymen",
                "Echo & The Bunnymen"
            )
        )
    }

    @Test
    fun `previously duplicated corruption collapses instead of expanding again`() {
        assertEquals(
            "Echo & The Bunnymen",
            ArtistNameReplacer.replaceSegment(
                "Echo & Echo & The Bunnymen & Echo & The Bunnymen",
                "The Bunnymen",
                "Echo & The Bunnymen"
            )
        )
    }

    @Test
    fun `does not rewrite a fragment inside a known complex band`() {
        assertNull(
            ArtistNameReplacer.replaceSegment(
                "Echo & The Bunnymen, Other Artist",
                "Echo",
                "Unrelated Artist"
            )
        )
    }

    @Test
    fun `complex old name is replaced as one atomic segment`() {
        assertEquals(
            "New Artist, Other Artist",
            ArtistNameReplacer.replaceSegment(
                "Custom & Band, Other Artist",
                "Custom & Band",
                "New Artist"
            )
        )
    }

    @Test
    fun `duplicate credit collapse preserves unrelated middle artist`() {
        assertEquals(
            "Echo & The Bunnymen, Other Artist",
            ArtistNameReplacer.collapseDuplicateSegments(
                "Echo & The Bunnymen, Other Artist, Echo & The Bunnymen"
            )
        )
    }


    @Test
    fun `duplicate collapse preserves the same artist in distinct collaboration groups`() {
        assertEquals(
            "A & B, A & C",
            ArtistNameReplacer.collapseDuplicateSegments("A & B, A & C")
        )
    }

    @Test
    fun `duplicate collapse still removes a repeated standalone credit`() {
        assertEquals(
            "A, B",
            ArtistNameReplacer.collapseDuplicateSegments("A, B, A")
        )
    }

    @Test
    fun `comma-separated complex-band corruption collapses without eating distinct collaborators`() {
        assertEquals(
            "Tyler, The Creator",
            ArtistNameReplacer.collapseDuplicateSegments("Tyler, The Creator, Tyler")
        )
        assertEquals(
            "A & B, A & C",
            ArtistNameReplacer.collapseDuplicateSegments("A & B, A & C")
        )
    }

    @Test
    fun `soft-chain duplicate repair keeps distinct trailing collaborator`() {
        assertEquals(
            "A & B & C",
            ArtistNameReplacer.collapseDuplicateSegments("A & B & A & C")
        )
    }

    @Test
    fun `replacement keeps repeated artist in distinct collaboration groups`() {
        assertEquals(
            "X & B, X & C",
            ArtistNameReplacer.replaceSegment("A & B, A & C", "A", "X")
        )
    }

    @Test
    fun `legacy form-encoded corruption collapses after spaces are restored`() {
        val legacyRouteName = "Echo+&+Echo+&+The+Bunnymen+&+Echo+&+The+Bunnymen"
        val spacesRestored = legacyRouteName.replace('+', ' ')

        assertEquals(
            "Echo & The Bunnymen",
            ArtistNameReplacer.collapseDuplicateSegments(spacesRestored)
        )
    }

}
