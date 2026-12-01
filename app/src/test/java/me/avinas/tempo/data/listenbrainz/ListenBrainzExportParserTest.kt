package me.avinas.tempo.data.listenbrainz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ListenBrainzExportParserTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val parser = ListenBrainzExportParser()

    private fun sampleListenJson(
        ts: Long,
        artist: String,
        track: String,
        album: String = "Test Album",
        durationMs: Long = 200_000L,
        mbid: String = "11111111-1111-1111-1111-111111111111",
    ): String =
        """{"listened_at":$ts,"track_metadata":{"artist_name":"$artist","track_name":"$track","release_name":"$album","additional_info":{"duration_ms":$durationMs,"recording_mbid":"$mbid","spotify_id":"https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC"},"mbid_mapping":{"recording_mbid":"$mbid","caa_id":42,"caa_release_mbid":"22222222-2222-2222-2222-222222222222"}}}"""

    @Test
    fun `parses official ListenBrainz ZIP layout with listens and feedback`() {
        val zipFile = tempFolder.newFile("lb-export.zip")
        ZipOutputStream(zipFile.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("__MACOSX/._1.jsonl"))
            zos.write("junk".toByteArray())
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("user.json"))
            zos.write("""{"user_name":"tester"}""".toByteArray())
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("listens/2016/1.jsonl"))
            zos.write(
                (
                    sampleListenJson(1_451_606_400L, "Artist A", "Track One") + "\n" +
                        "not-valid-json\n" +
                        sampleListenJson(1_451_606_700L, "Artist A", "Track One") + "\n"
                ).toByteArray(),
            )
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("listens/2025/12.jsonl"))
            zos.write((sampleListenJson(1_764_547_200L, "Artist B", "Track Two") + "\n").toByteArray())
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("feedback/feedback.jsonl"))
            zos.write(
                (
                    """{"score":1,"recording_mbid":"33333333-3333-3333-3333-333333333333","track_metadata":{"artist_name":"Artist B","track_name":"Track Two"}}""" + "\n" +
                        """{"score":-1,"recording_mbid":"44444444-4444-4444-4444-444444444444","track_metadata":{"artist_name":"Artist C","track_name":"Hated"}}""" + "\n"
                ).toByteArray(),
            )
            zos.closeEntry()
        }

        val scan = parser.scanFile(zipFile, maxTopTracks = 1)
        assertEquals(3L, scan.totalListens)
        assertEquals(1L, scan.malformedCount)
        assertEquals(1_451_606_400L, scan.earliestTimestampSec)
        assertEquals(1_764_547_200L, scan.latestTimestampSec)
        assertEquals(listOf("artist a|track one"), scan.topTrackKeysByPlayCount)
        assertTrue(scan.lovedTrackKeys.contains("artist b|track two"))
        assertTrue(scan.lovedRecordingMbids.contains("33333333-3333-3333-3333-333333333333"))
        assertTrue(!scan.lovedTrackKeys.contains("artist c|hated"))

        val streamed = mutableListOf<ListenBrainzExportParser.ParsedListen>()
        val streamSummary =
            kotlinx.coroutines.runBlocking {
                parser.streamFile(zipFile) { streamed.add(it) }
            }
        assertEquals(3L, streamSummary.totalProcessed)
        assertEquals(1L, streamSummary.malformedCount)
        assertEquals(3, streamed.size)
        assertEquals("4uLU6hMCjMI75M1A2tKUQC", streamed.first().spotifyTrackId)
        assertEquals(
            "https://coverartarchive.org/release/22222222-2222-2222-2222-222222222222/front-500",
            streamed.first().coverArtUrl,
        )
    }

    @Test
    fun `parses JSON array and API payload wrapper formats`() {
        val arrayFile = tempFolder.newFile("listens.json")
        arrayFile.writeText(
            "[${sampleListenJson(1_700_000_000L, "Artist X", "Song X")},${sampleListenJson(1_700_000_300L, "Artist Y", "Song Y")}]",
        )
        val arrayScan = parser.scanFile(arrayFile, maxTopTracks = 10)
        assertEquals(2L, arrayScan.totalListens)

        val payloadFile = tempFolder.newFile("payload.json")
        payloadFile.writeText(
            """{"payload":{"count":1,"listens":[${sampleListenJson(1_700_001_000L, "Artist Z", "Song Z")}]}}""",
        )
        val payloadScan = parser.scanFile(payloadFile, maxTopTracks = 10)
        assertEquals(1L, payloadScan.totalListens)
    }

    @Test(expected = IOException::class)
    fun `rejects oversized single JSONL line to prevent OOM`() {
        val hostile: File = tempFolder.newFile("oversized.jsonl")
        val hugePayload = "a".repeat(300 * 1024)
        hostile.writeText("""{"listened_at":1700000000,"track_metadata":{"artist_name":"$hugePayload","track_name":"Song"}}""")
        parser.scanFile(hostile, maxTopTracks = 10)
    }

    @Test
    fun `strips UTF-8 BOM and extracts artist_mbid from mbid_mapping artists`() {
        val bomFile = tempFolder.newFile("bom.jsonl")
        val jsonLine =
            """{"listened_at":1700002000,"track_metadata":{"artist_name":"Artist BOM","track_name":"Track BOM","mbid_mapping":{"recording_mbid":"55555555-5555-5555-5555-555555555555","artists":[{"artist_mbid":"66666666-6666-6666-6666-666666666666","artist_credit_name":"Artist BOM"}]}}}"""
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + jsonLine.toByteArray(Charsets.UTF_8)
        bomFile.writeBytes(bytes)

        val scan = parser.scanFile(bomFile, maxTopTracks = 10)
        assertEquals(1L, scan.totalListens)
        assertEquals(0L, scan.malformedCount)

        val streamed = mutableListOf<ListenBrainzExportParser.ParsedListen>()
        kotlinx.coroutines.runBlocking {
            parser.streamFile(bomFile) { streamed.add(it) }
        }
        assertEquals(1, streamed.size)
        assertEquals("66666666-6666-6666-6666-666666666666", streamed.first().artistMbid)
        assertEquals("55555555-5555-5555-5555-555555555555", streamed.first().recordingMbid)
    }
}
