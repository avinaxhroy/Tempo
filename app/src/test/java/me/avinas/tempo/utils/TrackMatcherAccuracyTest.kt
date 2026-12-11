package me.avinas.tempo.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for track identification accuracy:
 * - Distinct songs by the same artist (e.g. "Christmas Eve" vs "Christmas Love") never merge.
 * - Alternate versions (Original, Live, Remix, Acoustic, Remastered) stay separate when
 *   `strictMatching = true` regardless of title length, and merge when `strictMatching = false`.
 * - Delimited suffix/featuring/separator patterns never mangle real words inside titles or artists.
 */
class TrackMatcherAccuracyTest {

    // ---- Distinct songs by the same artist must never merge ----

    @Test
    fun `christmas eve and christmas love by justin bieber do not match`() {
        for (strict in listOf(false, true)) {
            val direct = TrackMatcher.matchTracks(
                "Christmas Love",
                "Justin Bieber",
                "Christmas Eve",
                "Justin Bieber",
                strictMatching = strict,
            )
            assertFalse("strict=$strict must not merge distinct songs", direct.isMatch)

            val candidateMatch = TrackMatcher.findBestMatch(
                targetTitle = "Christmas Love",
                targetArtist = "Justin Bieber",
                candidates = listOf(TrackCandidate(1L, "Christmas Eve", "Justin Bieber")),
                strictMatching = strict,
            )
            assertNull("strict=$strict findBestMatch must not merge Christmas Love into Christmas Eve", candidateMatch)
        }
    }

    @Test
    fun `similar titles by the same artist do not merge`() {
        val pairs = listOf(
            "Love Story" to "Love Song",
            "Song Part 1" to "Song Part 2",
            "Summer Nights" to "Summer Lights",
            "Stay" to "Sway",
            "After Hours" to "Afterglow",
        )
        for ((t1, t2) in pairs) {
            for (strict in listOf(false, true)) {
                assertFalse(
                    "'$t1' and '$t2' (strict=$strict) must not match",
                    TrackMatcher.matchTracks(t1, "Artist", t2, "Artist", strictMatching = strict).isMatch,
                )
                assertNull(
                    "'$t1' vs '$t2' (strict=$strict) findBestMatch must return null",
                    TrackMatcher.findBestMatch(
                        t1,
                        "Artist",
                        listOf(TrackCandidate(1L, t2, "Artist")),
                        strictMatching = strict,
                    ),
                )
            }
        }
    }

    @Test
    fun `similar but distinct artist names on the same title do not merge`() {
        val result = TrackMatcher.matchTracks("Hello", "Adele", "Hello", "Adel", strictMatching = false)
        assertFalse(result.isMatch)
        assertNull(
            TrackMatcher.findBestMatch(
                "Hello",
                "Adele",
                listOf(TrackCandidate(1L, "Hello", "Adel")),
                strictMatching = false,
            ),
        )
    }

    // ---- Version separation vs Smart merge toggle ----

    @Test
    fun `long titles with live or original or remix tags stay separate when strictMatching is true`() {
        val pairs = listOf(
            "Bohemian Rhapsody" to "Bohemian Rhapsody (Live)",
            "Bohemian Rhapsody (Original)" to "Bohemian Rhapsody (Live)",
            "Stairway to Heaven" to "Stairway to Heaven - Live at Wembley",
            "Hotel California" to "Hotel California (Live 2023)",
            "Hotel California" to "Hotel California (Live - Tokyo)",
            "Save Your Tears" to "Save Your Tears (Remix)",
            "Blinding Lights" to "Blinding Lights (Acoustic)",
        )
        for ((a, b) in pairs) {
            assertFalse(
                "strictMatching=true must keep '$a' and '$b' separate",
                TrackMatcher.matchTracks(a, "Artist", b, "Artist", strictMatching = true).isMatch,
            )
            assertNull(
                "strictMatching=true findBestMatch must keep '$a' and '$b' separate",
                TrackMatcher.findBestMatch(
                    b,
                    "Artist",
                    listOf(TrackCandidate(1L, a, "Artist")),
                    strictMatching = true,
                ),
            )
        }
    }

    @Test
    fun `version variants merge when strictMatching is false`() {
        val pairs = listOf(
            "Bohemian Rhapsody" to "Bohemian Rhapsody (Live)",
            "Bohemian Rhapsody (Original)" to "Bohemian Rhapsody (Live)",
            "Stairway to Heaven" to "Stairway to Heaven - Live at Wembley",
            "Hotel California" to "Hotel California (Live 2023)",
            "Hotel California" to "Hotel California (Live - Tokyo)",
            "Hotel California" to "Hotel California (Live, Unplugged)",
            "Save Your Tears" to "Save Your Tears (Remix)",
            "Blinding Lights" to "Blinding Lights (Acoustic)",
            "Dreams" to "Dreams (2004 Remaster)",
        )
        for ((a, b) in pairs) {
            assertTrue(
                "strictMatching=false must merge '$a' and '$b'",
                TrackMatcher.matchTracks(a, "Artist", b, "Artist", strictMatching = false).isMatch,
            )
            val best = TrackMatcher.findBestMatch(
                b,
                "Artist",
                listOf(TrackCandidate(1L, a, "Artist")),
                strictMatching = false,
            )
            assertNotNull("strictMatching=false findBestMatch must match '$b' to '$a'", best)
            assertEquals(1L, best!!.first.id)
        }
    }

    // ---- Substring-collision regressions in regex normalization ----

    @Test
    fun `real words containing suffix substrings are never mangled`() {
        assertEquals("after hours", TrackMatcher.normalizeTitle("After Hours", strictMatching = false))
        assertEquals("live forever", TrackMatcher.normalizeTitle("Live Forever", strictMatching = false))
        assertEquals("demons", TrackMatcher.normalizeTitle("Demons", strictMatching = false))
        assertEquals("recovery", TrackMatcher.normalizeTitle("Recovery", strictMatching = false))
        assertEquals("video games", TrackMatcher.normalizeTitle("Video Games", strictMatching = false))
        assertEquals("clean", TrackMatcher.normalizeTitle("Clean", strictMatching = false))
        assertEquals("original sin", TrackMatcher.normalizeTitle("Original Sin", strictMatching = false))

        assertEquals("daft punk", TrackMatcher.normalizeArtist("Daft Punk"))
        assertEquals("taylor swift", TrackMatcher.normalizeArtist("Taylor Swift"))
        assertEquals("within temptation", TrackMatcher.normalizeArtist("Within Temptation"))

        assertFalse(
            TrackMatcher.matchTracks("Live Forever", "Oasis", "Forever", "Oasis", strictMatching = false).isMatch,
        )
    }

    // ---- Legitimate variations must still match ----

    @Test
    fun `legitimate junk tags apostrophes and featuring variations still match`() {
        assertTrue(
            TrackMatcher.matchTracks(
                "The Night's Coming",
                "Djo",
                "The Night\u2019s Coming (Official Audio)",
                "Djo",
                strictMatching = true,
            ).isMatch,
        )
        assertTrue(
            TrackMatcher.matchTracks(
                "Cant Stop",
                "Red Hot Chili Peppers",
                "Can't Stop [Official Music Video]",
                "Red Hot Chili Peppers",
                strictMatching = true,
            ).isMatch,
        )
        assertTrue(
            TrackMatcher.matchTracks(
                "Stay (Explicit)",
                "The Kid LAROI",
                "Stay (feat. Justin Bieber)",
                "The Kid LAROI & Justin Bieber",
                strictMatching = true,
            ).isMatch,
        )
        assertTrue(
            TrackMatcher.matchTracks(
                "Starboy",
                "The Weeknd feat. Daft Punk",
                "Starboy feat. Daft Punk",
                "The Weeknd",
                strictMatching = true,
            ).isMatch,
        )
        assertTrue(
            TrackMatcher.matchTracks(
                "Run This Town",
                "Rihanna",
                "Run This Town feat. Jay-Z",
                "Rihanna feat. Jay-Z",
                strictMatching = true,
            ).isMatch,
        )
    }

    @Test
    fun `unbracketed featuring before live or remix suffix respects strictMatching`() {
        assertFalse(
            "strictMatching=true must not let unbracketed feat. eat trailing (Live)",
            TrackMatcher.matchTracks(
                "Song",
                "Main Artist",
                "Song feat. Guest (Live)",
                "Main Artist",
                strictMatching = true,
            ).isMatch,
        )
        assertFalse(
            "strictMatching=true must not let unbracketed feat. eat trailing - Live",
            TrackMatcher.matchTracks(
                "Song",
                "Main Artist",
                "Song feat. Guest - Live",
                "Main Artist",
                strictMatching = true,
            ).isMatch,
        )
        assertTrue(
            "strictMatching=false must merge Song feat. Guest (Live) with Song",
            TrackMatcher.matchTracks(
                "Song",
                "Main Artist",
                "Song feat. Guest (Live)",
                "Main Artist",
                strictMatching = false,
            ).isMatch,
        )
        assertTrue(
            "strictMatching=false must merge Song feat. Guest - Live with Song",
            TrackMatcher.matchTracks(
                "Song",
                "Main Artist",
                "Song feat. Guest - Live",
                "Main Artist",
                strictMatching = false,
            ).isMatch,
        )
        assertFalse(
            "strictMatching=true must keep Song - Tiesto Remix separate from Song",
            TrackMatcher.matchTracks(
                "Song",
                "Main Artist",
                "Song - Tiesto Remix",
                "Main Artist",
                strictMatching = true,
            ).isMatch,
        )
        assertTrue(
            "strictMatching=false must merge Song - Tiesto Remix with Song",
            TrackMatcher.matchTracks(
                "Song",
                "Main Artist",
                "Song - Tiesto Remix",
                "Main Artist",
                strictMatching = false,
            ).isMatch,
        )
    }
}
