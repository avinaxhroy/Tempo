package me.avinas.tempo.data.deezer

import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.util.Locale
import java.util.concurrent.CancellationException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeezerXlsxParserTest {

    @Test
    fun parsesOfficialListeningHistoryShape() {
        val file = createWorkbook(includeHistory = true)
        try {
            val result = DeezerXlsxParser.parse(file)

            assertEquals(1, result.entries.size)
            assertEquals(0, result.malformedRows)

            val entry = result.entries.single()
            assertEquals("Never Gonna Give You Up", entry.trackName)
            assertEquals("Rick Astley", entry.artistName)
            assertEquals("Whenever You Need Somebody", entry.albumName)
            assertEquals("GBAYE8800243", entry.isrc)
            assertEquals(213_000L, entry.msPlayed)
            assertEquals(
                Instant.parse("2024-10-24T23:00:00Z").toEpochMilli(),
                entry.listenedAtMillis,
            )
        } finally {
            file.delete()
        }
    }

    @Test
    fun findsListeningHistoryBySheetNameNotPosition() {
        val file = createWorkbook(includeHistory = true, putHistorySecond = true)
        try {
            val result = DeezerXlsxParser.parse(file)
            assertEquals(1, result.entries.size)
        } finally {
            file.delete()
        }
    }

    @Test
    fun acceptsRenumberedListeningHistorySheet() {
        val file = createWorkbook(
            includeHistory = true,
            historySheetName = "11_listeningHistory",
        )
        try {
            val result = DeezerXlsxParser.parse(file)
            assertEquals(1, result.entries.size)
        } finally {
            file.delete()
        }
    }

    @Test
    fun rejectsSheetThatOnlyContainsListeningHistoryInItsName() {
        val file = createWorkbook(
            includeHistory = true,
            historySheetName = "10_listeningHistory_backup",
        )
        try {
            val error = runCatching { DeezerXlsxParser.parse(file) }.exceptionOrNull()
            assertTrue(error is IllegalArgumentException)
            assertTrue(error?.message.orEmpty().contains("10_listeningHistory"))
        } finally {
            file.delete()
        }
    }

    @Test
    fun acceptsFrenchListeningHistoryHeaders() {
        val file = createWorkbook(
            includeHistory = true,
            frenchHeaders = true,
        )
        try {
            val result = DeezerXlsxParser.parse(file)
            assertEquals(1, result.entries.size)
            assertEquals("Never Gonna Give You Up", result.entries.single().trackName)
        } finally {
            file.delete()
        }
    }

    @Test
    fun parsesActualDeezerInlineStringsAtSheet10Path() {
        val file = createWorkbook(
            includeHistory = true,
            inlineStrings = true,
            absoluteWorksheetTargets = true,
            officialLayout = true,
        )
        try {
            val result = DeezerXlsxParser.parse(file)
            assertEquals(1, result.entries.size)
            val entry = result.entries.single()
            assertEquals("Never Gonna Give You Up", entry.trackName)
            assertEquals("Rick Astley", entry.artistName)
            assertEquals("GBAYE8800243", entry.isrc)
            assertEquals(213_000L, entry.msPlayed)
        } finally {
            file.delete()
        }
    }

    @Test
    fun acceptsOfficialNegativeListeningTimeSentinel() {
        val file = createWorkbook(
            includeHistory = true,
            inlineStrings = true,
            absoluteWorksheetTargets = true,
            officialLayout = true,
            listeningTime = "-1",
        )
        try {
            val result = DeezerXlsxParser.parse(file)
            assertEquals(1, result.entries.size)
            assertEquals(0, result.malformedRows)
            assertEquals(0L, result.entries.single().msPlayed)
        } finally {
            file.delete()
        }
    }

    @Test
    fun acceptsUnaccentedFrenchListeningHistoryHeaders() {
        val file = createWorkbook(
            includeHistory = true,
            frenchHeaders = true,
            unaccentedHeaders = true,
        )
        try {
            val result = DeezerXlsxParser.parse(file)
            assertEquals(1, result.entries.size)
            assertEquals(0, result.malformedRows)
            assertEquals("Never Gonna Give You Up", result.entries.single().trackName)
        } finally {
            file.delete()
        }
    }

    @Test
    fun parsesColonDurationWithCommaDecimals() {
        val file = createWorkbook(
            includeHistory = true,
            inlineStrings = true,
            listeningTime = "03:33,5",
        )
        try {
            val result = DeezerXlsxParser.parse(file)
            assertEquals(1, result.entries.size)
            assertEquals(0, result.malformedRows)
            assertEquals(213_500L, result.entries.single().msPlayed)
        } finally {
            file.delete()
        }
    }

    @Test
    fun normalizesIsrcFormats() {
        assertEquals("GBAYE8800243", DeezerXlsxParser.normalizeIsrc("GB-AYE-88-00243"))
        assertEquals("GBAYE8800243", DeezerXlsxParser.normalizeIsrc("  gbaye8800243  "))
        assertEquals("GBAYE8800243", DeezerXlsxParser.normalizeIsrc("gb aye 8800243"))
        assertEquals(null, DeezerXlsxParser.normalizeIsrc("INVALID_ISRC"))
        assertEquals(null, DeezerXlsxParser.normalizeIsrc(""))
    }

    @Test
    fun parsesExcel1900NumericSerialDate() {
        val expected = Instant.parse("2024-10-24T23:00:00Z").toEpochMilli()
        assertEquals(expected, DeezerXlsxParser.parseDate("45589.958333333336", is1904DateSystem = false))

        val file = createWorkbook(
            includeHistory = true,
            inlineStrings = true,
            dateValue = "45589.958333333336",
        )
        try {
            val result = DeezerXlsxParser.parse(file)
            assertEquals(1, result.entries.size)
            assertEquals(expected, result.entries.single().listenedAtMillis)
        } finally {
            file.delete()
        }
    }

    @Test
    fun parsesExcel1904NumericSerialDate() {
        val expected = Instant.parse("2024-10-24T23:00:00Z").toEpochMilli()
        assertEquals(expected, DeezerXlsxParser.parseDate("44127.958333333336", is1904DateSystem = true))

        val file = createWorkbook(
            includeHistory = true,
            inlineStrings = true,
            date1904 = true,
            dateValue = "44127.958333333336",
        )
        try {
            val result = DeezerXlsxParser.parse(file)
            assertEquals(1, result.entries.size)
            assertEquals(expected, result.entries.single().listenedAtMillis)
        } finally {
            file.delete()
        }
    }

    @Test
    fun ignoresTrailingBlankRowsWithoutIncrementingMalformedCount() {
        val file = createWorkbook(
            includeHistory = true,
            inlineStrings = true,
            includeEmptyRow = true,
        )
        try {
            val result = DeezerXlsxParser.parse(file)
            assertEquals(1, result.entries.size)
            assertEquals(0, result.malformedRows)
        } finally {
            file.delete()
        }
    }

    @Test
    fun propagatesCancellationCheck() {
        val file = createWorkbook(includeHistory = true)
        try {
            val error = runCatching {
                DeezerXlsxParser.parse(file) {
                    throw CancellationException("cancelled")
                }
            }.exceptionOrNull()
            assertTrue(error is CancellationException)
        } finally {
            file.delete()
        }
    }

    @Test
    fun rejectsWorkbookWithoutDeezerListeningHistorySheet() {
        val file = createWorkbook(includeHistory = false)
        try {
            val error = runCatching { DeezerXlsxParser.parse(file) }.exceptionOrNull()
            assertTrue(error is IllegalArgumentException)
            assertTrue(error?.message.orEmpty().contains("10_listeningHistory"))
        } finally {
            file.delete()
        }
    }

    @Test
    fun rejectsArchiveWithTooManyMembersBeforeItIsOpened() {
        // ZipFile materialises the entire central directory while it is being constructed,
        // before any parser limit can apply, so the member count must be bounded first or a
        // crafted export can exhaust the heap during open. This archive is never parsed.
        val file = kotlin.io.path.createTempFile("deezer-many-members-", ".xlsx").toFile()
        try {
            ZipOutputStream(FileOutputStream(file)).use { zip ->
                repeat(5_001) { index ->
                    zip.putNextEntry(ZipEntry("member-$index"))
                    zip.closeEntry()
                }
            }

            val error = runCatching { DeezerXlsxParser.parse(file) }.exceptionOrNull()
            assertTrue("expected a rejection, got $error", error is IllegalArgumentException)
            assertTrue(error?.message.orEmpty().contains("too large", ignoreCase = true))
        } finally {
            file.delete()
        }
    }

    @Test
    fun treatsSaturatedExcelSerialAsAnInvalidDate() {
        // Excel serials are unbounded doubles, so a crafted cell overflows the conversion to
        // Long.MAX_VALUE. That value would then overflow the reconciliation window of the
        // track it is attached to, so it has to be refused here.
        assertEquals(0L, DeezerXlsxParser.parseDate("1e300"))
        assertEquals(0L, DeezerXlsxParser.parseDate("1E+300", is1904DateSystem = true))
    }

    @Test
    fun acceptsPastDatesButRejectsDatesImplausiblyFarAhead() {
        val past = Instant.parse("2024-10-24T23:00:00Z").toEpochMilli()
        assertEquals(past, DeezerXlsxParser.parseDate("2024-10-24 23:00:00"))

        val farFuture = Instant.now().plusSeconds(400L * 24 * 60 * 60).toString()
        assertEquals(0L, DeezerXlsxParser.parseDate(farFuture))
    }

    @Test
    fun dropsRowsDatedImplausiblyFarInTheFuture() {
        val file = createWorkbook(
            includeHistory = true,
            inlineStrings = true,
            dateValue = "1e300",
        )
        try {
            val result = DeezerXlsxParser.parse(file)
            assertEquals(0, result.entries.size)
            assertEquals(1, result.malformedRows)
        } finally {
            file.delete()
        }
    }

    @Test
    fun ignoresPhoneticRubyRunsInSharedAndInlineStrings() {
        val file = kotlin.io.path.createTempFile("deezer-rph-", ".xlsx").toFile()
        try {
            ZipOutputStream(FileOutputStream(file)).use { zip ->
                writeEntry(
                    zip,
                    "xl/workbook.xml",
                    """
                    <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                        xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                        <sheets><sheet name="10_listeningHistory" sheetId="1" r:id="rId1"/></sheets>
                    </workbook>
                    """.trimIndent(),
                )
                writeEntry(
                    zip,
                    "xl/_rels/workbook.xml.rels",
                    """
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                        <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="./worksheets/sheet1.xml"/>
                        <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/sharedStrings" Target="./SharedStrings.xml"/>
                    </Relationships>
                    """.trimIndent(),
                )
                writeEntry(
                    zip,
                    "xl/SharedStrings.xml",
                    """
                    <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                        <si><t>Song Title</t></si>
                        <si><t>Artist</t></si>
                        <si><t>Album Title</t></si>
                        <si><t>Listening Time</t></si>
                        <si><t>Date</t></si>
                        <si><r><t>東京</t></r><rPh sb="0" eb="2"><t>トウキョウ</t></rPh></si>
                    </sst>
                    """.trimIndent(),
                )
                writeEntry(
                    zip,
                    "xl/worksheets/sheet1.xml",
                    """
                    <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                      <sheetData>
                        <row>
                          <c t="s"><v>0</v></c>
                          <c t="s"><v>1</v></c>
                          <c t="s"><v>2</v></c>
                          <c t="s"><v>3</v></c>
                          <c t="s"><v>4</v></c>
                        </row>
                        <row>
                          <c t="s"><v>5</v></c>
                          <c t="inlineStr"><is><r><t>星野源</t></r><rPh sb="0" eb="3"><t>ホシノゲン</t></rPh></is></c>
                          <c t="e"><v>#N/A</v></c>
                          <c><v>180</v></c>
                          <c t="inlineStr"><is><t>2024-10-24T23:00:00</t></is></c>
                        </row>
                      </sheetData>
                    </worksheet>
                    """.trimIndent(),
                )
            }

            val result = DeezerXlsxParser.parse(file)
            assertEquals(1, result.entries.size)
            assertEquals(0, result.malformedRows)
            val entry = result.entries.single()
            assertEquals("東京", entry.trackName)
            assertEquals("星野源", entry.artistName)
            assertNull(entry.albumName)
            assertEquals(180_000L, entry.msPlayed)
            assertEquals(Instant.parse("2024-10-24T23:00:00Z").toEpochMilli(), entry.listenedAtMillis)
        } finally {
            file.delete()
        }
    }

    @Test
    fun normalizesIsrcSafelyUnderTurkishLocale() {
        val original = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            assertEquals("GBAYI8800243", DeezerXlsxParser.normalizeIsrc("gb-ayi-88-00243"))
            assertEquals("song title", DeezerXlsxParser.normalizeHeader("SONG TITLE"))
            assertEquals("isrc", DeezerXlsxParser.normalizeHeader("ISRC"))
        } finally {
            Locale.setDefault(original)
        }
    }

    @Test
    fun acceptsBlankWebPlayerListeningTimeWithoutMarkingMalformed() {
        val file = createWorkbook(
            includeHistory = true,
            inlineStrings = true,
            listeningTime = "",
        )
        try {
            val result = DeezerXlsxParser.parse(file)
            assertEquals(1, result.entries.size)
            assertEquals(0, result.malformedRows)
            assertEquals(0L, result.entries.single().msPlayed)
        } finally {
            file.delete()
        }
    }

    @Test
    fun parsesAdditionalDateFormatsAndRejectsPreDeezerAndNegativeDurations() {
        val expected = Instant.parse("2024-10-24T23:00:00Z").toEpochMilli()
        assertEquals(expected, DeezerXlsxParser.parseDate("2024-10-24T23:00:00"))
        assertEquals(expected, DeezerXlsxParser.parseDate("2024-10-24 23:00"))
        assertEquals(expected, DeezerXlsxParser.parseDate("2024/10/24 23:00:00"))
        assertEquals(
            Instant.parse("2024-10-24T23:00:00.500Z").toEpochMilli(),
            DeezerXlsxParser.parseDate("2024-10-24 23:00:00.500"),
        )
        assertEquals(0L, DeezerXlsxParser.parseDate("1999-01-01 00:00:00"))
        assertEquals(0L, DeezerXlsxParser.parseDate("1"))
        assertNull(DeezerXlsxParser.parseListeningSeconds("01:-30"))
        assertEquals(213.0, DeezerXlsxParser.parseListeningSeconds("213s")!!, 0.001)
    }

    @Test
    fun normalizesRelativeAndPercentEncodedTargetsAndRejectsTraversal() {
        assertEquals("xl/worksheets/sheet10.xml", DeezerXlsxParser.normalizeZipTarget("./worksheets/sheet10.xml"))
        assertEquals("xl/worksheets/sheet 10.xml", DeezerXlsxParser.normalizeZipTarget("/xl/worksheets/sheet%2010.xml"))
        val err = runCatching { DeezerXlsxParser.normalizeZipTarget("../secret.xml") }.exceptionOrNull()
        assertTrue(err is IllegalArgumentException)
    }

    @Test
    fun readsMultiSheetHistoryAndSupportsStreamingResumeAndSpilledSharedStrings() = runTest {
        val file = kotlin.io.path.createTempFile("deezer-multi-stream-", ".xlsx").toFile()
        val spillDir = kotlin.io.path.createTempDirectory("deezer-spill-").toFile()
        try {
            ZipOutputStream(FileOutputStream(file)).use { zip ->
                writeEntry(
                    zip,
                    "xl/workbook.xml",
                    """
                    <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                        xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                        <sheets>
                            <sheet name="10_listeningHistory" sheetId="1" r:id="rId1"/>
                            <sheet name="10_listeningHistory_2" sheetId="2" r:id="rId2"/>
                        </sheets>
                    </workbook>
                    """.trimIndent(),
                )
                writeEntry(
                    zip,
                    "xl/_rels/workbook.xml.rels",
                    """
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                        <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
                        <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet2.xml"/>
                    </Relationships>
                    """.trimIndent(),
                )
                val sst = buildString {
                    append("<sst xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">")
                    listOf("Song Title", "Artist", "ISRC", "Listening Time", "Date").forEach {
                        append("<si><t>$it</t></si>")
                    }
                    for (i in 1..6) {
                        append("<si><t>Track $i</t></si>")
                        append("<si><t>Artist $i</t></si>")
                        append("<si><t>USABC260000$i</t></si>")
                        append("<si><t>2024-10-24 23:00:0$i</t></si>")
                    }
                    append("</sst>")
                }
                writeEntry(zip, "xl/sharedStrings.xml", sst)

                fun sheetXml(range: IntRange): String = buildString {
                    append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>")
                    append("<row><c t=\"s\"><v>0</v></c><c t=\"s\"><v>1</v></c><c t=\"s\"><v>2</v></c><c t=\"s\"><v>3</v></c><c t=\"s\"><v>4</v></c></row>")
                    for (i in range) {
                        val base = 5 + (i - 1) * 4
                        append("<row>")
                        append("<c t=\"s\"><v>$base</v></c>")
                        append("<c t=\"s\"><v>${base + 1}</v></c>")
                        append("<c t=\"s\"><v>${base + 2}</v></c>")
                        append("<c><v>120</v></c>")
                        append("<c t=\"s\"><v>${base + 3}</v></c>")
                        append("</row>")
                    }
                    append("</sheetData></worksheet>")
                }
                writeEntry(zip, "xl/worksheets/sheet1.xml", sheetXml(1..3))
                writeEntry(zip, "xl/worksheets/sheet2.xml", sheetXml(4..6))
            }

            // Force disk spill with tiny 128-byte in-memory sharedStrings limit.
            val streamed = mutableListOf<DeezerXlsxParser.Entry>()
            val summary =
                DeezerXlsxParser.parseStreamingSuspend(
                    file = file,
                    spillDir = spillDir,
                    batchSize = 2,
                    startRowIndex = 0,
                    sstInMemoryLimitBytes = 128L,
                ) { batch ->
                    streamed.addAll(batch.entries)
                }
            assertEquals(6, summary.entriesEmitted)
            assertEquals(6, streamed.size)
            assertEquals((1..6).map { "Track $it" }, streamed.map { it.trackName })
            // Spill temp file must be cleaned up automatically.
            assertTrue(spillDir.listFiles().orEmpty().isEmpty())

            // Verify checkpoint resume skips the first 4 valid rows across sheets.
            val resumed = mutableListOf<DeezerXlsxParser.Entry>()
            val resumeSummary =
                DeezerXlsxParser.parseStreamingSuspend(
                    file = file,
                    spillDir = spillDir,
                    batchSize = 2,
                    startRowIndex = 4,
                    sstInMemoryLimitBytes = 128L,
                ) { batch ->
                    resumed.addAll(batch.entries)
                }
            assertEquals(2, resumeSummary.entriesEmitted)
            assertEquals(listOf("Track 5", "Track 6"), resumed.map { it.trackName })

            // Verify Pass-1 lightweight ISRC scanner sees all 6 rows.
            val isrcs = mutableListOf<String>()
            DeezerXlsxParser.streamIsrcRows(file = file, spillDir = spillDir, sstInMemoryLimitBytes = 128L) { _, _, isrc, _ ->
                isrcs.add(isrc)
            }
            assertEquals(6, isrcs.size)
            assertFalse(isrcs.isEmpty())

            // Verify reusable WorkbookHandle shares spilled SharedStringStore across Pass 1 & Pass 2.
            DeezerXlsxParser.openWorkbook(file = file, spillDir = spillDir, sstInMemoryLimitBytes = 128L).use { handle ->
                assertTrue(handle.sharedStringsSpilled)
                var pass1Count = 0
                handle.streamIsrcRows { _, _, _, _ -> pass1Count++ }
                assertEquals(6, pass1Count)

                var pass2Count = 0
                handle.parseStreamingSuspend(batchSize = 2) { batch ->
                    pass2Count += batch.entries.size
                }
                assertEquals(6, pass2Count)
            }
            assertTrue(spillDir.listFiles().orEmpty().isEmpty())
        } finally {
            file.delete()
            spillDir.deleteRecursively()
        }
    }

    @Test
    fun fastPathDateDurationAndIsrcHandleLeapYearsOffsetsAndInvalidDates() {
        assertEquals(
            Instant.parse("2024-02-29T12:34:56Z").toEpochMilli(),
            DeezerXlsxParser.parseDate("2024-02-29 12:34:56"),
        )
        assertEquals(
            Instant.parse("2024-02-29T12:34:56.789Z").toEpochMilli(),
            DeezerXlsxParser.parseDate("2024-02-29T12:34:56.789123Z"),
        )
        assertEquals(
            Instant.parse("2024-10-24T21:00:00Z").toEpochMilli(),
            DeezerXlsxParser.parseDate("2024-10-24T23:00:00+02:00"),
        )
        // Invalid calendar dates must be rejected by fast path.
        assertEquals(0L, DeezerXlsxParser.parseDate("2024-02-30 12:00:00"))
        assertEquals(0L, DeezerXlsxParser.parseDate("2023-02-29 12:00:00"))
        assertEquals(0L, DeezerXlsxParser.parseDate("2024-13-01 12:00:00"))

        assertEquals(-1.0, DeezerXlsxParser.parseListeningSeconds("-1")!!, 0.0001)
        assertEquals(0.0, DeezerXlsxParser.parseListeningSeconds("0")!!, 0.0001)
        assertEquals(213.5, DeezerXlsxParser.parseListeningSeconds("213,5")!!, 0.0001)
        assertEquals(3723.0, DeezerXlsxParser.parseListeningSeconds("01:02:03")!!, 0.0001)

        val cleanIsrc = "GBAYE8800243"
        assertTrue(DeezerXlsxParser.normalizeIsrc(cleanIsrc) === cleanIsrc)
    }

    @Test
    fun streamsLarge20kRowInlineWorkbookInConstantRowMemory() = runTest {
        val rowCount = 20_000
        val file = kotlin.io.path.createTempFile("deezer-20k-", ".xlsx").toFile()
        try {
            ZipOutputStream(FileOutputStream(file)).use { zip ->
                writeEntry(
                    zip,
                    "xl/workbook.xml",
                    """
                    <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                        xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                        <sheets><sheet name="10_listeningHistory" sheetId="1" r:id="rId1"/></sheets>
                    </workbook>
                    """.trimIndent(),
                )
                writeEntry(
                    zip,
                    "xl/_rels/workbook.xml.rels",
                    """
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                        <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
                    </Relationships>
                    """.trimIndent(),
                )
                zip.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
                val writer = zip.bufferedWriter(Charsets.UTF_8)
                writer.write("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>")
                writer.write(
                    "<row r=\"1\">" +
                        "<c r=\"A1\" t=\"inlineStr\"><is><t>Song Title</t></is></c>" +
                        "<c r=\"B1\" t=\"inlineStr\"><is><t>Artist</t></is></c>" +
                        "<c r=\"C1\" t=\"inlineStr\"><is><t>ISRC</t></is></c>" +
                        "<c r=\"D1\" t=\"inlineStr\"><is><t>Album Title</t></is></c>" +
                        "<c r=\"E1\" t=\"inlineStr\"><is><t>IP Address</t></is></c>" +
                        "<c r=\"F1\" t=\"inlineStr\"><is><t>Listening Time</t></is></c>" +
                        "<c r=\"G1\" t=\"inlineStr\"><is><t>Platform Name</t></is></c>" +
                        "<c r=\"H1\" t=\"inlineStr\"><is><t>Platform Model</t></is></c>" +
                        "<c r=\"I1\" t=\"inlineStr\"><is><t>Date</t></is></c>" +
                        "</row>",
                )
                for (i in 1..rowCount) {
                    val trackNum = i % 500
                    val sec = i % 60
                    val min = (i / 60) % 60
                    val hr = (i / 3600) % 24
                    val secStr = sec.toString().padStart(2, '0')
                    val minStr = min.toString().padStart(2, '0')
                    val hrStr = hr.toString().padStart(2, '0')
                    val isrcSuffix = trackNum.toString().padStart(5, '0')
                    writer.write(
                        "<row r=\"${i + 1}\">" +
                            "<c r=\"A${i + 1}\" t=\"inlineStr\"><is><t>Track $trackNum</t></is></c>" +
                            "<c r=\"B${i + 1}\" t=\"inlineStr\"><is><t>Artist $trackNum</t></is></c>" +
                            "<c r=\"C${i + 1}\" t=\"inlineStr\"><is><t>USABC26$isrcSuffix</t></is></c>" +
                            "<c r=\"D${i + 1}\" t=\"inlineStr\"><is><t>Album $trackNum</t></is></c>" +
                            "<c r=\"E${i + 1}\" t=\"inlineStr\"><is><t>192.0.2.${i % 255}</t></is></c>" +
                            "<c r=\"F${i + 1}\" t=\"inlineStr\"><is><t>180</t></is></c>" +
                            "<c r=\"G${i + 1}\" t=\"inlineStr\"><is><t>android</t></is></c>" +
                            "<c r=\"H${i + 1}\" t=\"inlineStr\"><is><t>Pixel 9</t></is></c>" +
                            "<c r=\"I${i + 1}\" t=\"inlineStr\"><is><t>2024-10-24 $hrStr:$minStr:$secStr</t></is></c>" +
                            "</row>",
                    )
                }
                writer.write("</sheetData></worksheet>")
                writer.flush()
                zip.closeEntry()
            }

            DeezerXlsxParser.openWorkbook(file).use { handle ->
                val detector = DeezerDataImportService.AmbiguousIsrcDetector()
                var pass1Rows = 0
                handle.streamIsrcRows { title, artist, isrc, ms ->
                    pass1Rows++
                    detector.observe(title, artist, isrc, ms)
                }
                assertEquals(rowCount, pass1Rows)
                assertTrue(detector.build().isEmpty())

                var maxBatchSeen = 0
                var totalStreamed = 0
                val summary =
                    handle.parseStreamingSuspend(batchSize = 1_000) { batch ->
                        if (batch.entries.size > maxBatchSeen) maxBatchSeen = batch.entries.size
                        totalStreamed += batch.entries.size
                    }
                assertEquals(rowCount, summary.entriesEmitted)
                assertEquals(0, summary.malformedRows)
                assertEquals(rowCount, totalStreamed)
                assertEquals(1_000, maxBatchSeen)
            }
        } finally {
            file.delete()
        }
    }

    private fun createWorkbook(
        includeHistory: Boolean,
        putHistorySecond: Boolean = false,
        historySheetName: String = "10_listeningHistory",
        frenchHeaders: Boolean = false,
        unaccentedHeaders: Boolean = false,
        inlineStrings: Boolean = false,
        absoluteWorksheetTargets: Boolean = false,
        officialLayout: Boolean = false,
        listeningTime: String = "213",
        includeEmptyRow: Boolean = false,
        date1904: Boolean = false,
        dateValue: String = "2024-10-24 23:00:00",
    ): File {
        val file = kotlin.io.path.createTempFile("deezer-test-", ".xlsx").toFile()

        val sheets =
            if (officialLayout && includeHistory) {
                listOf(
                    "1_creationData",
                    "2_customizationData",
                    "3_setupData",
                    "4_favoriteArtist",
                    "5_favoriteAlbum",
                    "6_favoritePodcast",
                    "7_favoritePlaylist",
                    "8_favoriteSong",
                    "9_dislikedTracks",
                    historySheetName,
                    "11_playlistCreated",
                    "12_businessData",
                    "13_navigationData",
                    "14_tracking",
                ).mapIndexed { index, name -> name to "rId" + (index + 1) }
            } else if (includeHistory && putHistorySecond) {
                listOf("00_userProfile" to "rId1", historySheetName to "rId2")
            } else if (includeHistory) {
                listOf(historySheetName to "rId1")
            } else {
                listOf("00_userProfile" to "rId1")
            }

        val workbookSheets = sheets.mapIndexed { index, pair ->
            "<sheet name=\"" + pair.first + "\" sheetId=\"" + (index + 1) + "\" r:id=\"" + pair.second + "\"/>"
        }.joinToString("")

        val relationships = sheets.mapIndexed { index, pair ->
            val targetPrefix = if (absoluteWorksheetTargets) "/xl/worksheets/" else "worksheets/"
            "<Relationship Id=\"" + pair.second + "\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"" +
                targetPrefix + "sheet" + (index + 1) + ".xml\"/>"
        }.joinToString("")

        ZipOutputStream(FileOutputStream(file)).use { zip ->
            val workbookPr = if (date1904) """<workbookPr date1904="1"/>""" else ""
            writeEntry(
                zip,
                "xl/workbook.xml",
                """
                <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                    xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                    $workbookPr
                    <sheets>""" + workbookSheets + """</sheets>
                </workbook>
                """.trimIndent(),
            )
            writeEntry(
                zip,
                "xl/_rels/workbook.xml.rels",
                """
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                    """ + relationships + """
                </Relationships>
                """.trimIndent(),
            )

            val headers =
                if (frenchHeaders && unaccentedHeaders) {
                    listOf(
                        "Titre du morceau",
                        "Artiste",
                        "ISRC",
                        "Titre de l'album",
                        "Adresse IP",
                        "Duree d'ecoute",
                        "Plateforme",
                        "Modele",
                        "Date d'ecoute",
                    )
                } else if (frenchHeaders) {
                    listOf(
                        "Titre du morceau",
                        "Artiste",
                        "ISRC",
                        "Titre de l'album",
                        "Adresse IP",
                        "Durée d'écoute",
                        "Plateforme",
                        "Modèle",
                        "Date d'écoute",
                    )
                } else {
                    listOf(
                        "Song Title",
                        "Artist",
                        "ISRC",
                        "Album Title",
                        "IP Address",
                        "Listening Time",
                        "Platform Name",
                        "Platform Model",
                        "Date",
                    )
                }
            val shared = headers + listOf(
                "Never Gonna Give You Up",
                "Rick Astley",
                "GBAYE8800243",
                "Whenever You Need Somebody",
                "2024-10-24 23:00:00",
            )
            if (!inlineStrings) {
                writeEntry(
                    zip,
                    "xl/sharedStrings.xml",
                    buildString {
                        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
                        append("<sst xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">")
                        shared.forEach { value ->
                            append("<si><t>")
                            append(value)
                            append("</t></si>")
                        }
                        append("</sst>")
                    },
                )
            }

            sheets.forEachIndexed { index, pair ->
                val xml =
                    if (pair.first.contains("listeningHistory", ignoreCase = true)) {
                        val emptyRowXml = if (includeEmptyRow) """<row r="3"><c r="A3"/></row>""" else ""
                        if (inlineStrings) {
                            """
                            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                              <sheetData>
                                <row r="1">
                                  <c r="A1" t="inlineStr"><is><t>${headers[0]}</t></is></c>
                                  <c r="B1" t="inlineStr"><is><t>${headers[1]}</t></is></c>
                                  <c r="C1" t="inlineStr"><is><t>${headers[2]}</t></is></c>
                                  <c r="D1" t="inlineStr"><is><t>${headers[3]}</t></is></c>
                                  <c r="E1" t="inlineStr"><is><t>${headers[4]}</t></is></c>
                                  <c r="F1" t="inlineStr"><is><t>${headers[5]}</t></is></c>
                                  <c r="G1" t="inlineStr"><is><t>${headers[6]}</t></is></c>
                                  <c r="H1" t="inlineStr"><is><t>${headers[7]}</t></is></c>
                                  <c r="I1" t="inlineStr"><is><t>${headers[8]}</t></is></c>
                                </row>
                                <row r="2">
                                  <c r="A2" t="inlineStr"><is><t>Never Gonna Give You Up</t></is></c>
                                  <c r="B2" t="inlineStr"><is><t>Rick Astley</t></is></c>
                                  <c r="C2" t="inlineStr"><is><t>GBAYE8800243</t></is></c>
                                  <c r="D2" t="inlineStr"><is><t>Whenever You Need Somebody</t></is></c>
                                  <c r="F2" t="inlineStr"><is><t>$listeningTime</t></is></c>
                                  <c r="I2" t="inlineStr"><is><t>$dateValue</t></is></c>
                                </row>
                                $emptyRowXml
                              </sheetData>
                            </worksheet>
                            """.trimIndent()
                        } else {
                            """
                            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                              <sheetData>
                                <row r="1">
                                  <c r="A1" t="s"><v>0</v></c>
                                  <c r="B1" t="s"><v>1</v></c>
                                  <c r="C1" t="s"><v>2</v></c>
                                  <c r="D1" t="s"><v>3</v></c>
                                  <c r="E1" t="s"><v>4</v></c>
                                  <c r="F1" t="s"><v>5</v></c>
                                  <c r="G1" t="s"><v>6</v></c>
                                  <c r="H1" t="s"><v>7</v></c>
                                  <c r="I1" t="s"><v>8</v></c>
                                </row>
                                <row r="2">
                                  <c r="A2" t="s"><v>9</v></c>
                                  <c r="B2" t="s"><v>10</v></c>
                                  <c r="C2" t="s"><v>11</v></c>
                                  <c r="D2" t="s"><v>12</v></c>
                                  <c r="F2"><v>$listeningTime</v></c>
                                  <c r="I2" t="s"><v>13</v></c>
                                </row>
                                $emptyRowXml
                              </sheetData>
                            </worksheet>
                            """.trimIndent()
                        }
                    } else {
                        """
                                <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                          <sheetData/>
                        </worksheet>
                        """.trimIndent()
                    }
                writeEntry(zip, "xl/worksheets/sheet" + (index + 1) + ".xml", xml)
            }
        }

        return file
    }

    private fun writeEntry(zip: ZipOutputStream, path: String, content: String) {
        zip.putNextEntry(ZipEntry(path))
        zip.write(content.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }
}
