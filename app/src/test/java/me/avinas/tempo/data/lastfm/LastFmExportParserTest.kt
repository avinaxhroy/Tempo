package me.avinas.tempo.data.lastfm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class LastFmExportParserTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val parser = LastFmExportParser()
    private val nowMs = 1_760_000_000_000L // ~2025

    @Test
    fun `parses headerless benjaminbenben CSV with quoted commas and BOM`() {
        val csv =
            "\uFEFF" +
                """
                "Tyler, The Creator","IGOR","EARFQUAKE","14 Nov 2023 18:22"
                Radiohead,In Rainbows,"Reckoner, Live","20 Oct 2020 10:03"
                BadArtist,BadAlbum,BadTrack,not-a-date
                """.trimIndent()
        val file = writeTemp("benben.csv", csv)

        val items = mutableListOf<LastFmExportParser.ParsedScrobble>()
        val summary = parser.streamFile(file, nowMs = nowMs) { items.add(it) }

        assertEquals(2L, summary.totalProcessed)
        assertEquals(1L, summary.malformedCount)
        assertEquals("Tyler, The Creator", items[0].artistName)
        assertEquals("IGOR", items[0].albumName)
        assertEquals("EARFQUAKE", items[0].trackTitle)
        assertEquals(1_700_000_520L - 14_400L, items[0].timestampSec) // 2023-11-14T18:22:00Z = 1699986120
        assertEquals("Reckoner, Live", items[1].trackTitle)
    }

    @Test
    fun `parses headered ghan CSV with uts and mbids and ranks top tracks`() {
        val csv =
            """
            uts,utc_time,artist,artist_mbid,album,album_mbid,track,track_mbid
            1700000100,14 Nov 2023 22:15,Daft Punk,art-1,Discovery,alb-1,Digital Love,trk-1
            1700000200,14 Nov 2023 22:16,Daft Punk,art-1,Discovery,alb-1,Digital Love,trk-1
            1700000300,14 Nov 2023 22:18,Boards of Canada,,Geogaddi,,Music Is Math,
            0,01 Jan 1970 00:00,OldArtist,,OldAlbum,,OldTrack,
            """.trimIndent()
        val file = writeTemp("ghan.csv", csv)

        val scan = parser.scanFile(file, maxTopTracks = 1, nowMs = nowMs)
        assertEquals(3L, scan.totalScrobbles)
        assertEquals(1L, scan.malformedCount)
        assertEquals(1_700_000_100L, scan.earliestTimestampSec)
        assertEquals(1_700_000_300L, scan.latestTimestampSec)
        assertEquals(listOf("daft punk|digital love"), scan.topTrackKeysByPlayCount)
    }

    @Test
    fun `parses JSON array, recenttracks wrapper, and NDJSON`() {
        val jsonArray =
            """
            [
              {"artist": {"#text": "Burial"}, "album": {"#text": "Untrue"}, "name": "Archangel", "date": {"uts": "1650000000"}},
              {"artist": "Aphex Twin", "track": "Avril 14th", "uts": 1650000500}
            ]
            """.trimIndent()
        val arrayItems = mutableListOf<LastFmExportParser.ParsedScrobble>()
        parser.streamFile(writeTemp("scrobbles.json", jsonArray), nowMs = nowMs) { arrayItems.add(it) }
        assertEquals(2, arrayItems.size)
        assertEquals("Burial", arrayItems[0].artistName)
        assertEquals("Aphex Twin", arrayItems[1].artistName)

        val ndjson =
            """
            {"artist":"Four Tet","track":"Lush","uts":1660000000}
            {"artist":"Floating Points","track":"LesAlpx","uts":1660000600}
            """.trimIndent()
        val ndItems = mutableListOf<LastFmExportParser.ParsedScrobble>()
        parser.streamFile(writeTemp("scrobbles.jsonl", ndjson), nowMs = nowMs) { ndItems.add(it) }
        assertEquals(2, ndItems.size)
        assertEquals("Four Tet", ndItems[0].artistName)
        assertEquals("Floating Points", ndItems[1].artistName)
    }

    @Test
    fun `streams ZIP archive safely and ignores path-traversal entries`() {
        val zipFile = tempFolder.newFile("export.zip")
        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            zos.putNextEntry(ZipEntry("../evil.csv"))
            zos.write("Evil,Album,Track,1700000000\n".toByteArray())
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("scrobbles_2023.csv"))
            zos.write("artist,album,track,uts\nJamie xx,In Colour,Gosh,1700000000\n".toByteArray())
            zos.closeEntry()
        }

        val items = mutableListOf<LastFmExportParser.ParsedScrobble>()
        val summary = parser.streamFile(zipFile, nowMs = nowMs) { items.add(it) }
        assertEquals(1L, summary.totalProcessed)
        assertEquals("Jamie xx", items.single().artistName)
    }

    @Test
    fun `timestamp parser handles seconds, millis, ISO-8601, LastFm UTC patterns, and rejects invalid ranges`() {
        assertEquals(1_700_000_000L, parser.parseTimestampSec("1700000000", nowMs))
        assertEquals(1_700_000_000L, parser.parseTimestampSec("1700000000000", nowMs))
        assertEquals(1_699_986_120L, parser.parseTimestampSec("2023-11-14T18:22:00Z", nowMs))
        assertEquals(1_699_986_120L, parser.parseTimestampSec("2023-11-14 18:22:00", nowMs))
        assertEquals(1_699_986_120L, parser.parseTimestampSec("14 Nov 2023, 18:22", nowMs))
        assertEquals(1_699_986_120L, parser.parseTimestampSec("14 Nov 2023 18:22:00 UTC", nowMs))
        assertNull(parser.parseTimestampSec("0", nowMs))
        assertNull(parser.parseTimestampSec("99999999999", nowMs))
    }

    @Test
    fun `streamFileChunks streams in bounded chunks matching streamFile`() {
        val lines =
            (0 until 12).joinToString("\n") { i ->
                "Artist $i,Album $i,Track $i,${1_700_000_000L + i * 60L}"
            }
        val file = writeTemp("chunked.csv", lines)
        val chunkSizes = mutableListOf<Int>()
        var total = 0
        kotlinx.coroutines.runBlocking {
            parser.streamFileChunks(file, chunkSize = 5, nowMs = nowMs) { chunk ->
                chunkSizes.add(chunk.size)
                total += chunk.size
            }
        }
        assertEquals(12, total)
        assertEquals(listOf(5, 5, 2), chunkSizes)
    }

    private fun writeTemp(
        name: String,
        content: String,
    ): File = tempFolder.newFile(name).apply { writeText(content) }
}
