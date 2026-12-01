package me.avinas.tempo.utils

import org.junit.Assert.assertEquals
import org.junit.Test

class ArtistParserRenameDetectionTest {

    @Test
    fun `mechanical rename detection sees fragments inside hardcoded complex band`() {
        assertEquals(
            listOf("Echo", "The Bunnymen"),
            ArtistParser.splitMechanicallyForRenameDetection("Echo & The Bunnymen")
        )
    }

    @Test
    fun `mechanical rename detection sees comma-separated fragments`() {
        assertEquals(
            listOf("Tyler", "The Creator"),
            ArtistParser.splitMechanicallyForRenameDetection("Tyler, The Creator")
        )
    }

    @Test
    fun `mechanical rename detection includes featuring collaborators`() {
        assertEquals(
            listOf("Ariana Grande", "The Weeknd"),
            ArtistParser.splitMechanicallyForRenameDetection("Ariana Grande feat. The Weeknd")
        )
    }
}
