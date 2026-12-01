package me.avinas.tempo.utils

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests for [ArtistParser.isPlaceholderArtistName] — the guard that keeps
 * Google Takeout's structural subtitle labels ("Release", "Song", ...) from
 * ever being stored as an artist.
 */
class ArtistParserPlaceholderTest {

    @Test
    fun `structural takeout labels are placeholders`() {
        assertTrue(ArtistParser.isPlaceholderArtistName("Release"))
        assertTrue(ArtistParser.isPlaceholderArtistName("release"))
        assertTrue(ArtistParser.isPlaceholderArtistName("  Release  "))
        assertTrue(ArtistParser.isPlaceholderArtistName("Song"))
        assertTrue(ArtistParser.isPlaceholderArtistName("Video"))
        assertTrue(ArtistParser.isPlaceholderArtistName("Album"))
        assertTrue(ArtistParser.isPlaceholderArtistName("Playlist"))
        assertTrue(ArtistParser.isPlaceholderArtistName("Topic"))
        assertTrue(ArtistParser.isPlaceholderArtistName("Single"))
        assertTrue(ArtistParser.isPlaceholderArtistName("Channel"))
    }

    @Test
    fun `blank names are placeholders`() {
        assertTrue(ArtistParser.isPlaceholderArtistName(""))
        assertTrue(ArtistParser.isPlaceholderArtistName("   "))
    }

    @Test
    fun `real artist names are never placeholders`() {
        assertFalse(ArtistParser.isPlaceholderArtistName("Radiohead"))
        assertFalse(ArtistParser.isPlaceholderArtistName("The Beatles"))
        assertFalse(ArtistParser.isPlaceholderArtistName("BTS"))
        assertFalse(ArtistParser.isPlaceholderArtistName("Release Theory"))
        assertFalse(ArtistParser.isPlaceholderArtistName("The Releases"))
        assertFalse(ArtistParser.isPlaceholderArtistName(" Kendrick Lamar "))
        // Names that merely *contain* a structural word must not match.
        assertFalse(ArtistParser.isPlaceholderArtistName("Playlist Club"))
        assertFalse(ArtistParser.isPlaceholderArtistName("Video Kids"))
    }

    @Test
    fun `unsafe artist alias names include untitled and unknown variants`() {
        assertTrue(ArtistParser.isUnsafeArtistAliasName("Untitled"))
        assertTrue(ArtistParser.isUnsafeArtistAliasName("untitled "))
        assertTrue(ArtistParser.isUnsafeArtistAliasName("Unknown"))
        assertTrue(ArtistParser.isUnsafeArtistAliasName("Unknown Artist"))
        assertTrue(ArtistParser.isUnsafeArtistAliasName("Various Artists"))
        assertTrue(ArtistParser.isUnsafeArtistAliasName("Release"))
        assertTrue(ArtistParser.isUnsafeArtistAliasName("  "))

        assertFalse(ArtistParser.isUnsafeArtistAliasName("Radiohead"))
        assertFalse(ArtistParser.isUnsafeArtistAliasName("Untitled Band"))
    }

    @Test
    fun `generic track titles and unsafe track aliases are rejected`() {
        assertTrue(ArtistParser.isGenericTrackTitle("Untitled"))
        assertTrue(ArtistParser.isGenericTrackTitle("  Unknown  "))
        assertTrue(ArtistParser.isGenericTrackTitle("Track 01"))
        assertTrue(ArtistParser.isGenericTrackTitle("Track #3"))

        assertTrue(ArtistParser.isUnsafeTrackAlias("Untitled", "Drake"))
        assertTrue(ArtistParser.isUnsafeTrackAlias("A", "Unknown Artist"))
        assertFalse(ArtistParser.isUnsafeTrackAlias("Track 1000 Miles", "Vanessa Carlton"))
        assertFalse(ArtistParser.isUnsafeTrackAlias("Untitled #1 (Vaka)", "Sigur Ros"))
    }

    @Test
    fun `user known band persistence skips generic names and featuring credits`() {
        assertTrue(ArtistParser.shouldPersistAsUserKnownBand("Echo & The Bunnymen"))
        assertTrue(ArtistParser.shouldPersistAsUserKnownBand("Tyler, The Creator"))
        assertFalse(ArtistParser.shouldPersistAsUserKnownBand("Drake"))
        assertFalse(ArtistParser.shouldPersistAsUserKnownBand("Untitled"))
        assertFalse(ArtistParser.shouldPersistAsUserKnownBand("Travis Scott feat. Drake"))
    }
}
