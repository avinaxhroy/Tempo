package me.avinas.tempo.data.lastfm

import com.squareup.moshi.Moshi
import me.avinas.tempo.data.remote.lastfm.LastFmModelSanitizer
import me.avinas.tempo.data.remote.lastfm.LastFmRecentTracksResponse
import me.avinas.tempo.data.remote.lastfm.LastFmSingleOrListAdapterFactory
import me.avinas.tempo.data.remote.lastfm.LastFmTopTracksResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LastFmModelsAndAdapterTest {
    private val moshi: Moshi =
        Moshi
            .Builder()
            .add(LastFmSingleOrListAdapterFactory())
            .build()

    @Test
    fun `single track JSON object deserializes into 1-element list without crashing`() {
        val json =
            """
            {
              "recenttracks": {
                "@attr": {"page": "1", "totalPages": "1", "total": "1"},
                "track": {
                  "name": "Paranoid Android",
                  "mbid": "",
                  "artist": {"#text": "Radiohead", "mbid": ""},
                  "album": {"#text": "OK Computer", "mbid": ""},
                  "date": {"uts": "1700000000", "#text": "14 Nov 2023, 22:13"},
                  "image": [
                    {"size": "extralarge", "#text": "https://lastfm.freetls.fastly.net/i/u/300x300/realart123.jpg"}
                  ]
                }
              }
            }
            """.trimIndent()

        val parsed = moshi.adapter(LastFmRecentTracksResponse::class.java).fromJson(json)
        assertNotNull(parsed)
        val tracks = parsed!!.recenttracks!!.track!!
        assertEquals(1, tracks.size)
        val scrobble = tracks.first()
        assertEquals("Paranoid Android", scrobble.name)
        assertEquals("Radiohead", scrobble.artist?.getArtistName())
        assertEquals("OK Computer", scrobble.getCleanAlbumName())
        assertNull(scrobble.getCleanMbid())
        assertEquals(1_700_000_000_000L, scrobble.getTimestampMs())
        assertEquals("https://lastfm.freetls.fastly.net/i/u/300x300/realart123.jpg", scrobble.getBestImageUrl())
    }

    @Test
    fun `empty string track container deserializes as empty list`() {
        val json = """{"toptracks": {"@attr": {"total": "0"}, "track": ""}}"""
        val parsed = moshi.adapter(LastFmTopTracksResponse::class.java).fromJson(json)
        assertNotNull(parsed)
        assertTrue(parsed!!.toptracks!!.track!!.isEmpty())
    }

    @Test
    fun `grey star placeholder artwork is rejected and blank artist name falls back to #text`() {
        val json =
            """
            {
              "recenttracks": {
                "track": [
                  {
                    "name": "Nude",
                    "artist": {"name": "   ", "#text": "Radiohead"},
                    "album": {"#text": "   "},
                    "date": {"uts": "0"},
                    "image": [
                      {"size": "extralarge", "#text": "https://lastfm.freetls.fastly.net/i/u/300x300/2a96cbd8b46e442fc41c2b86b821562f.png"}
                    ]
                  }
                ]
              }
            }
            """.trimIndent()

        val parsed = moshi.adapter(LastFmRecentTracksResponse::class.java).fromJson(json)!!
        val scrobble = parsed.recenttracks!!.track!!.first()
        assertEquals("Radiohead", scrobble.artist?.getArtistName())
        assertNull(scrobble.getCleanAlbumName())
        assertNull(scrobble.getBestImageUrl())
        assertNull(scrobble.getTimestampMs())
    }

    @Test
    fun `sanitizer rejects non-http URLs and normalizes keys locale-independently`() {
        assertNull(LastFmModelSanitizer.sanitizeImageUrl("javascript:alert(1)"))
        assertNull(LastFmModelSanitizer.sanitizeImageUrl("https://lastfm.freetls.fastly.net/i/u/300x300/2a96cbd8b46e442fc41c2b86b821562f.png"))
        assertEquals(
            "https://lastfm.freetls.fastly.net/i/u/300x300/abc.jpg",
            LastFmModelSanitizer.sanitizeImageUrl("  https://lastfm.freetls.fastly.net/i/u/300x300/abc.jpg "),
        )
        assertEquals("radiohead|idioteque", LastFmModelSanitizer.normalizedKey("  Radiohead ", "IDIOTEQUE"))
    }
}
