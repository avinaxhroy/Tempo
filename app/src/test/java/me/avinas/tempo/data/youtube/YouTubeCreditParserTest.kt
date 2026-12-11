package me.avinas.tempo.data.youtube

import me.avinas.tempo.data.youtube.YouTubeArtistLookup.VideoInfo
import me.avinas.tempo.data.youtube.YouTubeCreditParser.Confidence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YouTubeCreditParserTest {

    @Test
    fun `topic channel is the artist with high confidence`() {
        val s = YouTubeCreditParser.suggest(VideoInfo("Blinding Lights", "The Weeknd - Topic"), "Blinding Lights")
        assertEquals("The Weeknd", s?.artist)
        assertEquals(Confidence.HIGH, s?.confidence)
    }

    @Test
    fun `localized topic suffix is recognised`() {
        assertEquals("Кино", YouTubeCreditParser.topicArtist("Кино - Тема"))
    }

    @Test
    fun `artist dash title on a label channel uses the title`() {
        val s = YouTubeCreditParser.suggest(
            VideoInfo("Dua Lipa - Levitating (Official Music Video)", "Warner Records"),
            "Levitating",
        )
        assertEquals("Dua Lipa", s?.artist)
        assertEquals(Confidence.MEDIUM, s?.confidence)
    }

    @Test
    fun `vevo channel without a usable title falls back to the uploader with low confidence`() {
        val s = YouTubeCreditParser.suggest(VideoInfo("Something else entirely", "AdeleVEVO"), "Hello")
        assertEquals("Adele", s?.artist)
        assertEquals(Confidence.LOW, s?.confidence)
    }

    @Test
    fun `a title whose right side is a different song does not count`() {
        assertNull(YouTubeCreditParser.artistFromTitle("Some Channel - Weekly Mix", "Hello"))
    }

    @Test
    fun `placeholder channel names are never suggested`() {
        assertNull(YouTubeCreditParser.suggest(VideoInfo("Hello", "Release"), "Hello"))
    }
}
