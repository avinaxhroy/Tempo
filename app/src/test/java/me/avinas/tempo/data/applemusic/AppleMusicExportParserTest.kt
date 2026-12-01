package me.avinas.tempo.data.applemusic

import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Covers the shape Apple actually ships: an archive inside an archive, with the artist column
 * empty and the artist recoverable only from sibling files.
 *
 * Robolectric is needed for the real `org.json` implementation; plain JVM tests get the stubbed
 * Android one, which silently parses every JSON document as empty.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AppleMusicExportParserTest {

    private val parser = AppleMusicExportParser()
    private val root: File = newDir("apple-parse-test")

    @After
    fun cleanUp() {
        root.deleteRecursively()
    }

    @Test
    fun parsesNestedExportAndRecoversArtistFromLibrary() {
        val export = createExport(
            playActivity = """
                Event Start Timestamp,Song Name,Album Name,Container Artist Name,Media Type,Play Duration Milliseconds,Container Origin Type
                2025-03-11T00:40:20.139Z,Sunflower,,,AUDIO,215000,USER_LIBRARY
            """.trimIndent(),
            libraryJson = """
                [{"Title":"Sunflower","Artist":"Post Malone","Album":"Spider-Man: Into the Spider-Verse"}]
            """.trimIndent(),
        )

        val result = parser.parse(export, dir("temp"))

        assertEquals(1, result.entries.size)
        val entry = result.entries.single()
        assertEquals("Sunflower", entry.trackName)
        assertEquals("Post Malone", entry.artistName)
        assertEquals("Spider-Man: Into the Spider-Verse", entry.albumName)
        assertEquals(215_000L, entry.msPlayed)
        assertEquals(Instant.parse("2025-03-11T00:40:20.139Z").toEpochMilli(), entry.playedAtMillis)
        assertEquals(1, result.artistRecoveredRows)
    }

    @Test
    fun splitsArtistFromCombinedTrackHistoryString() {
        val export = createExport(
            playActivity = """
                Event Start Timestamp,Song Name,Media Type,Play Duration Milliseconds
                2025-03-11T00:40:20.000Z,Heroes,AUDIO,180000
                2025-03-11T00:44:20.000Z,Missing,AUDIO,180000
            """.trimIndent(),
            trackHistory = """
                Track Name,Last Played Date
                David Bowie - Heroes,03/11/2025 00:40
            """.trimIndent(),
        )

        val result = parser.parse(export, dir("temp"))

        assertEquals(2, result.entries.size)
        val heroes = result.entries.first { it.trackName == "Heroes" }
        assertEquals("David Bowie", heroes.artistName)
        assertEquals(AppleMusicExportParser.UNKNOWN_ARTIST, result.entries.first { it.trackName == "Missing" }.artistName)
        assertEquals(1, result.artistRecoveredRows)
    }

    @Test
    fun filtersNonAudioAndRadioAndClampsNegativeDuration() {
        val export = createExport(
            playActivity = """
                Event Start Timestamp,Song Name,Media Type,Play Duration Milliseconds,Container Origin Type
                2025-03-11T00:40:20.000Z,Scrubbed Song,AUDIO,-4500,USER_LIBRARY
                2025-03-11T00:45:20.000Z,Music Video,VIDEO,200000,USER_LIBRARY
                2025-03-11T00:50:20.000Z,Radio Song,AUDIO,120000,STREAM_RADIO_STATION
            """.trimIndent(),
        )

        val result = parser.parse(export, dir("temp"))

        assertEquals(1, result.entries.size)
        assertEquals(0L, result.entries.single().msPlayed)
        assertEquals(2, result.skippedNonAudioRows)
        assertEquals(0, result.malformedRows)
    }

    @Test
    fun countsMalformedRowsWithoutFailingTheImport() {
        val export = createExport(
            playActivity = """
                Event Start Timestamp,Song Name,Media Type,Play Duration Milliseconds
                not-a-timestamp,Broken,AUDIO,1000
                2025-03-11T00:40:20.000Z,,AUDIO,1000
                2025-03-11T00:41:20.000Z,Good,AUDIO,1000
            """.trimIndent(),
        )

        val result = parser.parse(export, dir("temp"))

        assertEquals(1, result.entries.size)
        assertEquals("Good", result.entries.single().trackName)
        assertEquals(2, result.malformedRows)
    }

    @Test
    fun rejectsArchiveWithoutPlayActivity() {
        val export = createExport(
            playActivity = null,
            libraryJson = """[{"Title":"Only In Library","Artist":"Someone"}]""",
        )

        try {
            parser.parse(export, dir("temp"))
            fail("Expected the parser to reject an archive with no play activity")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("does not contain Apple Music play activity"))
        }
    }

    @Test
    fun parsesTimestampsAppleActuallyWrites() {
        assertEquals(
            Instant.parse("2025-03-11T00:40:20.139Z").toEpochMilli(),
            parser.parseTimestamp("2025-03-11T00:40:20.139Z"),
        )
        // Some builds drop the milliseconds or the trailing Z.
        assertEquals(
            Instant.parse("2025-03-11T00:40:20Z").toEpochMilli(),
            parser.parseTimestamp("2025-03-11T00:40:20Z"),
        )
        assertNull(parser.parseTimestamp(""))
        assertNull(parser.parseTimestamp("11/03/2025 00:40"))
        // A date past the allowed future slack is junk, not a play.
        assertNull(parser.parseTimestamp("2999-01-01T00:00:00Z"))
    }

    @Test
    fun leavesAmbiguousTitlesForEnrichment() {
        // "Intro" exists on thousands of albums and the play-activity rows do not say which one.
        // Picking a winner would mislabel one song and merge both into a single track.
        val export = createExport(
            playActivity = """
                Event Start Timestamp,Song Name,Media Type,Play Duration Milliseconds
                2025-03-11T00:40:20.000Z,Intro,AUDIO,180000
            """.trimIndent(),
            trackHistory = """
                Track Name,Last Played Date
                Artist Alpha - Intro,03/11/2025 00:40
                Artist Beta - Intro,03/11/2025 00:41
            """.trimIndent(),
        )

        val result = parser.parse(export, dir("temp"))

        assertEquals(AppleMusicExportParser.UNKNOWN_ARTIST, result.entries.single().artistName)
        assertEquals(0, result.artistRecoveredRows)
    }

    @Test
    fun keepsSingleOwnerTitlesFromTheSameTwoSources() {
        // Disagreement is dropped, but a title both files agree on stays attributed.
        val export = createExport(
            playActivity = """
                Event Start Timestamp,Song Name,Media Type,Play Duration Milliseconds
                2025-03-11T00:40:20.000Z,Sunflower,AUDIO,180000
            """.trimIndent(),
            trackHistory = """
                Track Name,Last Played Date
                Post Malone - Sunflower,03/11/2025 00:40
            """.trimIndent(),
            libraryJson = """[{"Title":"Sunflower","Artist":"Post Malone","Album":"Into the Spider-Verse"}]""",
        )

        val result = parser.parse(export, dir("temp"))

        assertEquals("Post Malone", result.entries.single().artistName)
        assertEquals(1, result.artistRecoveredRows)
    }

    @Test
    fun rejectsTimestampsBeforeAppleMusicExisted() {
        val export = createExport(
            playActivity = """
                Event Start Timestamp,Song Name,Media Type,Play Duration Milliseconds
                1970-01-01T00:00:00.000Z,Epoch,AUDIO,180000
                0001-01-01T00:00:00.000Z,Year One,AUDIO,180000
                2025-03-11T00:40:20.000Z,Real,AUDIO,180000
            """.trimIndent(),
        )

        val result = parser.parse(export, dir("temp"))

        assertEquals(listOf("Real"), result.entries.map { it.trackName })
        assertEquals(2, result.malformedRows)
    }

    @Test
    fun ignoresAbsurdMediaDuration() {
        val export = createExport(
            playActivity = """
                Event Start Timestamp,Song Name,Media Type,Play Duration Milliseconds,Media Duration In Milliseconds
                2025-03-11T00:40:20.000Z,Sane,AUDIO,180000,215000
                2025-03-11T00:45:20.000Z,Bogus,AUDIO,180000,999999999999
            """.trimIndent(),
        )

        val result = parser.parse(export, dir("temp"))

        assertEquals(215_000L, result.entries.first { it.trackName == "Sane" }.mediaDurationMs)
        assertNull(result.entries.first { it.trackName == "Bogus" }.mediaDurationMs)
    }

    @Test
    fun treatsHeaderOnlyExportAsEmptyInsteadOfUnsupported() {
        val export = createExport(
            playActivity = """
                Event Start Timestamp,Song Name,Media Type,Play Duration Milliseconds
            """.trimIndent(),
        )

        // An account with no plays is empty history, not a broken export format.
        val result = parser.parse(export, dir("temp"))

        assertTrue(result.entries.isEmpty())
        assertEquals(0, result.malformedRows)
    }

    @Test
    fun readsLibraryJsonWithWhitespaceBetweenEntries() {
        val export = createExport(
            playActivity = """
                Event Start Timestamp,Song Name,Media Type,Play Duration Milliseconds
                2025-03-11T00:40:20.000Z,Sunflower,AUDIO,180000
            """.trimIndent(),
            // The library file is read one entry at a time, so the walker has to step over the
            // separators instead of expecting a single-line array.
            libraryJson = """
                [
                  {
                    "Title": "Sunflower",
                    "Artist": "Post Malone",
                    "Album": "Spider-Man: Into the Spider-Verse"
                  }
                ]
            """.trimIndent(),
        )

        val result = parser.parse(export, dir("temp"))

        assertEquals("Post Malone", result.entries.single().artistName)
        assertEquals("Spider-Man: Into the Spider-Verse", result.entries.single().albumName)
    }

    @Test
    fun treatsEmptyLibraryJsonAsNoArtistSource() {
        val export = createExport(
            playActivity = """
                Event Start Timestamp,Song Name,Media Type,Play Duration Milliseconds
                2025-03-11T00:40:20.000Z,Sunflower,AUDIO,180000
            """.trimIndent(),
            libraryJson = "[]",
        )

        val result = parser.parse(export, dir("temp"))

        assertEquals(AppleMusicExportParser.UNKNOWN_ARTIST, result.entries.single().artistName)
        assertEquals(0, result.artistRecoveredRows)
    }

    @Test
    fun sharesOneTitleStringBetweenRepeatedPlays() {
        val export = createExport(
            playActivity = """
                Event Start Timestamp,Song Name,Media Type,Play Duration Milliseconds
                2025-03-11T00:40:20.000Z,Sunflower,AUDIO,180000
                2025-03-11T01:40:20.000Z,Sunflower,AUDIO,180000
            """.trimIndent(),
        )

        val result = parser.parse(export, dir("temp"))

        assertEquals(2, result.entries.size)
        // One copy per distinct title, not one per play: this is what keeps a large export's
        // row list from holding a duplicate string for every replay.
        assertSame(result.entries[0].trackName, result.entries[1].trackName)
    }

    @Test
    fun readsAllTracksFromMultiEntryLibraryJsonAndIgnoresNullLiterals() {
        val export = createExport(
            playActivity = """
                Event Start Timestamp,Song Name,Album Name,Media Type,Play Duration Milliseconds
                2025-03-11T00:40:20.000Z,Track One,,AUDIO,180000
                2025-03-11T00:45:20.000Z,Track Two,,AUDIO,180000
                2025-03-11T00:50:20.000Z,Track Three,null,AUDIO,180000
                2025-03-11T00:55:20.000Z,Track Four,,AUDIO,180000
            """.trimIndent(),
            libraryJson = "\uFEFF" + """
                [
                  {"Title": "Track One", "Artist": "Artist One", "Album": "Album One", "Track Duration": 200000, "Nested": {"a": [1, 2]}},
                  {"Title": "Track Two", "Artist": "Artist Two", "Album": null, "Track Duration": 210000},
                  {"Title": "Track Three", "Artist": null, "Album Artist": "Fallback Album Artist", "Album": null},
                  {"Title": "Track Four", "Artist": null, "Album": "null"}
                ]
            """.trimIndent(),
        )

        val result = parser.parse(export, dir("temp"))

        assertEquals(4, result.entries.size)
        val one = result.entries.first { it.trackName == "Track One" }
        assertEquals("Artist One", one.artistName)
        assertEquals("Album One", one.albumName)
        assertEquals(200_000L, one.mediaDurationMs)

        val two = result.entries.first { it.trackName == "Track Two" }
        assertEquals("Artist Two", two.artistName)
        assertNull("JSON null album must not become literal \"null\"", two.albumName)
        assertEquals(210_000L, two.mediaDurationMs)

        val three = result.entries.first { it.trackName == "Track Three" }
        assertEquals("Fallback Album Artist", three.artistName)
        assertNull(three.albumName)

        val four = result.entries.first { it.trackName == "Track Four" }
        assertEquals(AppleMusicExportParser.UNKNOWN_ARTIST, four.artistName)
        assertNull(four.albumName)
    }

    @Test
    fun recoversArtistsFromDailyTracksAndRecentlyPlayedCompanionCsvs() {
        val export = createExport(
            playActivity = """
                Event Start Timestamp,Song Name,Media Type,Play Duration Milliseconds
                2025-03-11T00:40:20.000Z,Daily Song,AUDIO,180000
                2025-03-11T00:45:20.000Z,Recent Song,AUDIO,180000
            """.trimIndent(),
            extraActivityFiles = mapOf(
                AppleMusicExportParser.DAILY_TRACKS_CSV to """
                    Track Description,Date Played,Play Count,Play Duration Milliseconds
                    Daily Artist - Daily Song,20250311,2,360000
                """.trimIndent(),
                "Apple Music \u2013 Recently Played Tracks.csv" to """
                    Track Description,Last Played Date
                    Recent Artist - Recent Song,2025-03-11T00:45:20Z
                """.trimIndent(),
            ),
        )

        val result = parser.parse(export, dir("temp"))

        assertEquals("Daily Artist", result.entries.first { it.trackName == "Daily Song" }.artistName)
        assertEquals("Recent Artist", result.entries.first { it.trackName == "Recent Song" }.artistName)
        assertEquals(2, result.artistRecoveredRows)
    }

    @Test
    fun disambiguatesSharedTitlesByAlbumAndDoesNotFallbackOnLibraryConflict() {
        val export = createExport(
            playActivity = """
                Event Start Timestamp,Song Name,Album Name,Media Type,Play Duration Milliseconds
                2025-03-11T00:40:20.000Z,Intro,Mylo Xyloto,AUDIO,180000
                2025-03-11T00:45:20.000Z,Intro,xx,AUDIO,180000
                2025-03-11T00:50:20.000Z,Intro,,AUDIO,180000
            """.trimIndent(),
            trackHistory = """
                Track Name,Last Played Date
                The xx - Intro,03/11/2025 00:45
            """.trimIndent(),
            libraryJson = """
                [
                  {"Title": "Intro", "Artist": "Coldplay", "Album": "Mylo Xyloto"},
                  {"Title": "Intro", "Artist": "The xx", "Album": "xx"}
                ]
            """.trimIndent(),
        )

        val result = parser.parse(export, dir("temp"))

        assertEquals("Coldplay", result.entries[0].artistName)
        assertEquals("The xx", result.entries[1].artistName)
        // Without an album, library conflict must NOT fall back to historyArtist or leak an album.
        assertEquals(AppleMusicExportParser.UNKNOWN_ARTIST, result.entries[2].artistName)
        assertNull(result.entries[2].albumName)
    }

    @Test
    fun supportsLegacyColumnsEventEndTimestampFallbackAndFiltersNonPlayEvents() {
        val export = createExport(
            playActivity = """
                Event Start Timestamp,Event End Timestamp,Content Name,Artist Name,Container Album Name,Event Type,Media Type,Play Duration Milliseconds
                2025-03-11T00:40:20.000Z,2025-03-11T00:43:20.000Z,Old Song,Legacy Artist,Legacy Album,PLAY_END,AUDIO,180000
                ,2025-03-11T00:48:20.000Z,End Only Song,Legacy Artist,Legacy Album,PLAY_END,AUDIO,120000
                2025-03-11T00:50:00.000Z,,Lyrics View,Legacy Artist,Legacy Album,LYRIC_DISPLAY,AUDIO,60000
                2025-03-11T00:51:00.000Z,,Start Marker,Legacy Artist,Legacy Album,PLAY_START,AUDIO,0
            """.trimIndent(),
        )

        val result = parser.parse(export, dir("temp"))

        assertEquals(2, result.entries.size)
        assertEquals(2, result.skippedNonAudioRows)
        assertEquals("Old Song", result.entries[0].trackName)
        assertEquals("Legacy Artist", result.entries[0].artistName)
        assertEquals("Legacy Album", result.entries[0].albumName)
        assertEquals(
            Instant.parse("2025-03-11T00:46:20.000Z").toEpochMilli(),
            result.entries[1].playedAtMillis,
        )
    }

    @Test
    fun rejectsUnboundedOrInfinitePlayDurationAsMalformed() {
        val export = createExport(
            playActivity = """
                Event Start Timestamp,Song Name,Media Type,Play Duration Milliseconds
                2025-03-11T00:40:20.000Z,Infinite Song,AUDIO,Infinity
                2025-03-11T00:45:20.000Z,Huge Song,AUDIO,999999999999
                2025-03-11T00:50:20.000Z,Normal Song,AUDIO,180000
            """.trimIndent(),
        )

        val result = parser.parse(export, dir("temp"))

        assertEquals(listOf("Normal Song"), result.entries.map { it.trackName })
        assertEquals(2, result.malformedRows)
    }

    @Test
    fun parsesBareCsvEvenWhenStagedWithoutCsvExtensionAndRejectsCorruptZip() {
        val csvContent = """
            Event Start Timestamp,Song Name,Artist Name,Media Type,Play Duration Milliseconds
            2025-03-11T00:40:20.000Z,Bare Track,Bare Artist,AUDIO,180000
        """.trimIndent()
        val stagedNoExt = File(root, "apple-music-import-123.import").apply { writeText(csvContent) }

        val result = parser.parse(stagedNoExt, dir("temp-bare"), originalFileName = "my_export")

        assertEquals(1, result.entries.size)
        assertEquals("Bare Track", result.entries.single().trackName)
        assertEquals("Bare Artist", result.entries.single().artistName)

        // A corrupt file explicitly named .zip must fail with ZipException.
        val fakeZip = File(root, "corrupt.zip").apply { writeText("not a zip archive") }
        try {
            parser.parse(fakeZip, dir("temp-fake-zip"))
            fail("Expected ZipException for invalid .zip file")
        } catch (_: java.util.zip.ZipException) {
            // Expected
        }
    }

    @Test
    fun skipsMacOsResourceForksAndReadsNestedLibraryJsonZip() {
        val libraryZip = File(root, "Apple Music Library Tracks.json.zip")
        ZipOutputStream(FileOutputStream(libraryZip)).use { out ->
            out.putNextEntry(ZipEntry(AppleMusicExportParser.LIBRARY_JSON))
            out.write("""[{"Title":"Nested Song","Artist":"Nested Artist"}]""".toByteArray())
            out.closeEntry()
        }

        val inner = File(root, "Apple_Media_Services.zip")
        ZipOutputStream(FileOutputStream(inner)).use { out ->
            out.putNextEntry(ZipEntry("Apple Music Activity/${AppleMusicExportParser.PLAY_ACTIVITY_CSV}"))
            out.write(
                """
                Event Start Timestamp,Song Name,Media Type,Play Duration Milliseconds
                2025-03-11T00:40:20.000Z,Nested Song,AUDIO,180000
                """.trimIndent().toByteArray(),
            )
            out.closeEntry()
            out.putNextEntry(ZipEntry("Apple Music Activity/Apple Music Library Tracks.json.zip"))
            libraryZip.inputStream().use { it.copyTo(out) }
            out.closeEntry()
            out.putNextEntry(ZipEntry("__MACOSX/Apple Music Activity/._Apple_Media_Services.zip"))
            out.write("not a zip".toByteArray())
            out.closeEntry()
            out.putNextEntry(ZipEntry("App Store/corrupt_unrelated.zip"))
            out.write("corrupt nested zip".toByteArray())
            out.closeEntry()
        }

        val result = parser.parse(inner, dir("temp-nested-json"))

        assertEquals(1, result.entries.size)
        assertEquals("Nested Artist", result.entries.single().artistName)
    }

    @Test
    fun csvReaderHandlesMidFieldQuotesAndBareCarriageReturns() {
        val csv = "Event Start Timestamp,Song Name,Artist Name,Media Type,Play Duration Milliseconds\r" +
            "2025-03-11T00:40:20.000Z,12\" Remix,DJ Test,AUDIO,180000\r" +
            "\"2025-03-11T00:45:20.000Z\",\"Hello, \"\"World\"\"\",Artist B,AUDIO,190000"
        val file = File(root, "edge.csv").apply { writeText(csv) }

        val result = parser.parse(file, dir("temp-csv"))

        assertEquals(2, result.entries.size)
        assertEquals("12\" Remix", result.entries[0].trackName)
        assertEquals("Hello, \"World\"", result.entries[1].trackName)
    }

    @Test
    fun fastPathTimestampParserMatchesJavaTimeAcrossLeapYearsAndFractions() {
        val samples = listOf(
            "2024-02-29T23:59:59.999Z",
            "2025-03-11T00:40:20.1Z",
            "2025-03-11T00:40:20.13Z",
            "2025-03-11T00:40:20.139Z",
            "2025-03-11T00:40:20.139987Z",
            "2025-03-11T00:40:20Z",
            "2001-01-01T00:00:00Z",
        )
        for (sample in samples) {
            assertEquals("Mismatch for $sample", Instant.parse(sample).toEpochMilli(), parser.parseTimestamp(sample))
        }
        // Non-leap Feb 29 must be rejected, not silently rolled into March 1.
        assertNull(parser.parseTimestamp("2025-02-29T12:00:00Z"))
        assertNull(parser.parseTimestamp("2025-04-31T12:00:00Z"))
        // Offset fallback still works.
        assertEquals(
            Instant.parse("2025-03-11T00:00:00Z").toEpochMilli(),
            parser.parseTimestamp("2025-03-11T05:30:00+05:30"),
        )
    }

    @Test
    fun normaliseKeyZeroAllocFastPathAndUnicodeParity() {
        val alreadyClean = "hello world"
        assertSame(alreadyClean, AppleMusicExportParser.normaliseKey(alreadyClean))
        assertEquals("hello world", AppleMusicExportParser.normaliseKey("  Hello   \t World \n "))
        assertEquals("café élan", AppleMusicExportParser.normaliseKey("  CAFÉ   ÉLAN "))
        assertEquals("", AppleMusicExportParser.normaliseKey("   \t\r\n "))
    }

    @Test
    fun columnProjectionSkipsUnusedQuotedMultilineColumnsWithoutDesync() {
        val csv =
            "Client IP Address,Device Identifier,Event Start Timestamp,Feature Name,Song Name,Album Name,Media Type,Play Duration Milliseconds,Unused Tail\n" +
                "\"192.168.1.1, proxy\",\"device \"\"alpha\"\"\nline2\",2025-03-11T00:40:20.000Z,\"ignored, \"\"quoted\"\" col\",Projected Song,Projected Album,AUDIO,180000,\"tail, value\""
        val file = File(root, "wide.csv").apply { writeText(csv) }

        val result = parser.parse(file, dir("temp-wide"))

        assertEquals(1, result.entries.size)
        val entry = result.entries.single()
        assertEquals("Projected Song", entry.trackName)
        assertEquals("Projected Album", entry.albumName)
        assertEquals(180_000L, entry.msPlayed)
    }

    @Test
    fun parseStreamingEmitsBatchesWithMonotonicBytesAndCleansTempLeaves() = runTest {
        val rows = buildString {
            appendLine("Event Start Timestamp,Song Name,Media Type,Play Duration Milliseconds")
            val start = Instant.parse("2025-01-01T00:00:00Z").toEpochMilli()
            for (i in 0 until 1_250) {
                val ts = Instant.ofEpochMilli(start + i * 60_000L).toString()
                appendLine("$ts,Song ${i % 10},AUDIO,180000")
            }
        }
        val export = createExport(
            playActivity = rows,
            libraryJson = """[{"Title":"Song 0","Artist":"Artist Zero"}]""",
        )

        val tempDir = dir("temp-stream")
        var batchCount = 0
        var lastBytes = 0L
        val streamed = ArrayList<AppleMusicExportParser.Entry>()

        val summary = parser.parseStreaming(export, tempDir) { batch, bytesRead, totalBytes ->
            batchCount++
            assertTrue("bytesRead ($bytesRead) must be monotonic >= $lastBytes", bytesRead >= lastBytes)
            assertTrue("bytesRead ($bytesRead) must not exceed totalBytes ($totalBytes)", bytesRead <= totalBytes)
            lastBytes = bytesRead
            streamed.addAll(batch)
        }

        assertEquals(1_250, summary.entriesEmitted)
        assertEquals(1_250, streamed.size)
        assertTrue("Expected multiple streaming batches, got $batchCount", batchCount >= 3)
        assertEquals(125, summary.artistRecoveredRows)
        assertTrue(
            "Extracted leaf files should be deleted immediately after streaming",
            tempDir.listFiles().orEmpty().isEmpty(),
        )
    }

    // ---------------------------------------------------------------------------------
    // Fixtures
    // ---------------------------------------------------------------------------------

    /** Writes outer.zip -> Apple_Media_Services.zip -> "Apple Music Activity" files, like a real export. */
    private fun createExport(
        playActivity: String?,
        trackHistory: String? = null,
        libraryJson: String? = null,
        extraActivityFiles: Map<String, String> = emptyMap(),
    ): File {
        val activity = dir("activity")
        playActivity?.let { File(activity, AppleMusicExportParser.PLAY_ACTIVITY_CSV).writeText(it) }
        trackHistory?.let { File(activity, AppleMusicExportParser.TRACK_HISTORY_CSV).writeText(it) }
        libraryJson?.let { File(activity, AppleMusicExportParser.LIBRARY_JSON).writeText(it) }
        extraActivityFiles.forEach { (name, content) ->
            File(activity, name).writeText(content)
        }

        val inner = File(root, "Apple_Media_Services.zip")
        ZipOutputStream(FileOutputStream(inner)).use { out ->
            activity.listFiles()!!.forEach { file ->
                out.putNextEntry(ZipEntry("Apple Music Activity/${file.name}"))
                file.inputStream().use { it.copyTo(out) }
                out.closeEntry()
            }
        }

        val outer = File(root, "Apple Media Services information - Part 1 of 1.zip")
        ZipOutputStream(FileOutputStream(outer)).use { out ->
            out.putNextEntry(ZipEntry("Apple_Media_Services.zip"))
            inner.inputStream().use { it.copyTo(out) }
            out.closeEntry()
        }
        return outer
    }

    private fun dir(name: String): File = File(root, name).apply { mkdirs() }

    private fun newDir(prefix: String): File =
        File.createTempFile(prefix, "").let { probe ->
            probe.delete()
            probe.mkdirs()
            probe
        }
}
