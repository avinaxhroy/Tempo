package me.avinas.tempo.data.deezer

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.io.StringReader
import java.text.Normalizer
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.temporal.ChronoField
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import javax.xml.XMLConstants
import javax.xml.parsers.SAXParserFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler

/**
 * Streaming-friendly reader for the official Deezer personal-data XLSX export.
 *
 * Deezer stores listening history in the worksheet named "10_listeningHistory"
 * (and multi-sheet exports may continue in numbered sheets such as "10_listeningHistory_2").
 * Only the fields required by Tempo are read; IP address and device/platform
 * information are ignored.
 */
object DeezerXlsxParser {
    private const val HISTORY_SHEET = "10_listeningHistory"
    private const val MAX_METADATA_XML_BYTES = 256L * 1024 * 1024
    private const val MAX_STREAMING_XML_ENTRY_BYTES = 1_536L * 1024 * 1024
    private const val MAX_SHARED_STRINGS = 2_000_000
    private const val MAX_HISTORY_ROWS = 2_000_000
    private const val MAX_STRING_LENGTH = 500
    private const val MAX_CELL_TEXT_LENGTH = 100_000
    private const val MAX_COLUMNS_PER_ROW = 128
    private const val MIN_PARSE_MEMORY_BUDGET_BYTES = 16L * 1024 * 1024
    private const val MAX_PARSE_MEMORY_BUDGET_BYTES = 160L * 1024 * 1024
    private const val DEFAULT_SST_IN_MEMORY_LIMIT_BYTES = 16L * 1024 * 1024
    private const val SST_SPILL_LRU_CAPACITY = 8_192
    private const val SST_SCRATCH_BUFFER_BYTES = 4_096
    private const val XML_STREAM_BUFFER_BYTES = 64 * 1024
    private const val EXCEL_1900_EPOCH_MILLIS = -2209161600000L // 1899-12-30 00:00:00 UTC (Excel 1900 leap-year bug compensation)
    private const val EXCEL_1904_EPOCH_MILLIS = -2082844800000L // 1904-01-01 00:00:00 UTC
    private const val MILLIS_PER_DAY = 86_400_000.0
    private const val MAX_SAFE_EXCEL_SERIAL = 200_000.0 // Year ~2447, well before Double->Long saturation

    /**
     * Upper bound on the number of members in the export.
     *
     * `java.util.zip.ZipFile` materialises the whole central directory while it is being
     * constructed — a byte array for the directory, three ints per entry and a name String
     * per entry — before any limit in this parser can apply. A crafted XLSX holding millions
     * of empty members therefore costs heap proportional to the file size and can kill the
     * process while it is still being opened, so the entry count is read from the End Of
     * Central Directory record first: O(1), and no allocation. A real export has a few dozen
     * members; Tempo's own ZIP reader caps at 5_000, and this matches that precedent.
     */
    private const val MAX_ZIP_ENTRIES = 5_000L

    /** The declared central directory must stay small for the same reason. */
    private const val MAX_CENTRAL_DIRECTORY_BYTES = 8L * 1024 * 1024

    private const val EOCD_MIN_SIZE = 22
    private const val EOCD_SIGNATURE = 0x06054b50
    private const val ZIP64_EOCD_LOCATOR_SIGNATURE = 0x07064b50
    private const val ZIP64_EOCD_LOCATOR_SIZE = 20
    private const val ZIP64_EOCD_SIGNATURE = 0x06064b50
    private const val ZIP64_EOCD_MIN_SIZE = 56
    private const val EOCD_MAX_SEARCH_BYTES = EOCD_MIN_SIZE + 0xFFFF

    // 2007-01-01T00:00:00Z (Deezer launched in August 2007)
    internal const val DEEZER_MIN_EPOCH_MS = 1_167_609_600_000L

    /**
     * A play cannot have happened far in the future. Excel stores dates as unbounded doubles, so
     * a crafted serial saturates to `Long.MAX_VALUE`; without this guard that timestamp
     * reaches cross-source reconciliation, where `maxOf { timestamp } + RECONCILIATION_WINDOW_MS`
     * overflows to a negative bound and silently stops deduplicating that track.
     */
    private const val MAX_FUTURE_PLAY_SLACK_MS = 7L * 24 * 60 * 60 * 1000

    private val HISTORY_CONTINUATION_REGEX = Regex("^\\d+_listeninghistory_\\d+$", RegexOption.IGNORE_CASE)
    private val COMBINING_MARKS_REGEX = Regex("\\p{Mn}+")
    private val WHITESPACE_REGEX = Regex("\\s+")
    private val DURATION_UNIT_SUFFIX_REGEX = Regex("\\s*(?:secs?|seconds?|s)$", RegexOption.IGNORE_CASE)

    private val deezerSpaceDateTimeFormatter: DateTimeFormatter =
        DateTimeFormatterBuilder()
            .appendPattern("yyyy-MM-dd HH:mm")
            .optionalStart()
            .appendPattern(":ss")
            .optionalStart()
            .appendFraction(ChronoField.NANO_OF_SECOND, 1, 9, true)
            .optionalEnd()
            .optionalEnd()
            .parseDefaulting(ChronoField.SECOND_OF_MINUTE, 0)
            .toFormatter(Locale.ROOT)

    private val deezerIsoLocalDateTimeFormatter: DateTimeFormatter =
        DateTimeFormatterBuilder()
            .appendPattern("yyyy-MM-dd'T'HH:mm")
            .optionalStart()
            .appendPattern(":ss")
            .optionalStart()
            .appendFraction(ChronoField.NANO_OF_SECOND, 1, 9, true)
            .optionalEnd()
            .optionalEnd()
            .parseDefaulting(ChronoField.SECOND_OF_MINUTE, 0)
            .toFormatter(Locale.ROOT)

    private val deezerSlashDateTimeFormatter: DateTimeFormatter =
        DateTimeFormatterBuilder()
            .appendPattern("yyyy/MM/dd HH:mm")
            .optionalStart()
            .appendPattern(":ss")
            .optionalEnd()
            .parseDefaulting(ChronoField.SECOND_OF_MINUTE, 0)
            .toFormatter(Locale.ROOT)

    data class Entry(
        val trackName: String,
        val artistName: String,
        val albumName: String?,
        val isrc: String?,
        val listenedAtMillis: Long,
        val msPlayed: Long,
    )

    data class ParseResult(
        val entries: List<Entry>,
        val malformedRows: Int,
    )

    data class StreamSummary(
        val entriesEmitted: Int,
        val malformedRows: Int,
    )

    data class StreamBatch(
        val entries: List<Entry>,
        val bytesRead: Long,
        val totalBytes: Long,
        val validRowsSeen: Int,
    )

    internal data class WorkbookMetadata(
        val historySheetPaths: List<String>,
        val sharedStringsPath: String?,
        val is1904DateSystem: Boolean,
    )

    private data class HeaderColumns(
        val titleCol: Int,
        val artistCol: Int,
        val albumCol: Int,
        val isrcCol: Int,
        val dateCol: Int,
        val listeningTimeCol: Int,
    )

    /**
     * Reusable opened XLSX handle that parses workbook metadata and `xl/sharedStrings.xml`
     * (including any disk spill) exactly once across Pass 1 (ISRC scan) and Pass 2 (streaming import).
     */
    internal class WorkbookHandle internal constructor(
        private val zip: ZipFile,
        private val metadata: WorkbookMetadata,
        private val sheetEntries: List<ZipEntry>,
        private val totalUncompressedBytes: Long,
        private val sharedStrings: SharedStringStore,
        private val saxFactory: SAXParserFactory,
    ) : Closeable {
        val sharedStringsSpilled: Boolean get() = sharedStrings.isSpilled

        fun streamIsrcRows(
            cancellationCheck: (() -> Unit)? = null,
            onRow: (trackName: String, artistName: String, isrc: String, msPlayed: Long) -> Unit,
        ) {
            var totalRowCount = 0
            var foundAnyHeader = false
            for (sheetEntry in sheetEntries) {
                zip.getInputStream(sheetEntry).use { raw ->
                    val buffered = BufferedInputStream(raw, XML_STREAM_BUFFER_BYTES)
                    val limited = CountingLimitedInputStream(buffered, MAX_STREAMING_XML_ENTRY_BYTES)
                    val sheetFoundHeader =
                        streamSheetXml(
                            input = limited,
                            sharedStrings = sharedStrings,
                            saxFactory = saxFactory,
                            is1904DateSystem = metadata.is1904DateSystem,
                            initialRowCount = totalRowCount,
                            isrcScanOnly = true,
                            cancellationCheck = cancellationCheck,
                            onRowCountUpdated = { totalRowCount = it },
                            onMalformed = {},
                            onIsrcRow = onRow,
                            onEntry = null,
                        )
                    if (sheetFoundHeader) foundAnyHeader = true
                }
            }
            if (!foundAnyHeader) {
                throw IllegalArgumentException(
                    "Deezer listening-history columns were not found in $HISTORY_SHEET",
                )
            }
        }

        fun parseStreaming(
            batchSize: Int = 1_000,
            startRowIndex: Int = 0,
            cancellationCheck: (() -> Unit)? = null,
            onBatch: (entries: List<Entry>, bytesRead: Long, totalBytes: Long, validRowsSeen: Int) -> Unit,
        ): StreamSummary {
            val effectiveBatchSize = batchSize.coerceAtLeast(1)
            var completedSheetBytes = 0L
            var totalRowCount = 0
            var validRowsSeen = 0
            var entriesEmitted = 0
            var malformedRows = 0
            var foundAnyHeader = false
            var batch = ArrayList<Entry>(effectiveBatchSize)

            for (sheetEntry in sheetEntries) {
                zip.getInputStream(sheetEntry).use { raw ->
                    val buffered = BufferedInputStream(raw, XML_STREAM_BUFFER_BYTES)
                    val limited = CountingLimitedInputStream(buffered, MAX_STREAMING_XML_ENTRY_BYTES)
                    val sheetFoundHeader =
                        streamSheetXml(
                            input = limited,
                            sharedStrings = sharedStrings,
                            saxFactory = saxFactory,
                            is1904DateSystem = metadata.is1904DateSystem,
                            initialRowCount = totalRowCount,
                            isrcScanOnly = false,
                            cancellationCheck = cancellationCheck,
                            onRowCountUpdated = { totalRowCount = it },
                            onMalformed = { malformedRows++ },
                            onIsrcRow = null,
                            onEntry = { entry ->
                                validRowsSeen++
                                if (validRowsSeen <= startRowIndex) {
                                    return@streamSheetXml
                                }
                                batch.add(entry)
                                entriesEmitted++
                                if (batch.size >= effectiveBatchSize) {
                                    val toEmit = batch
                                    batch = ArrayList(effectiveBatchSize)
                                    onBatch(
                                        toEmit,
                                        completedSheetBytes + limited.bytesRead,
                                        totalUncompressedBytes,
                                        validRowsSeen,
                                    )
                                }
                            },
                        )
                    if (sheetFoundHeader) foundAnyHeader = true
                    completedSheetBytes += sheetEntry.size.coerceAtLeast(limited.bytesRead)
                }
            }

            if (!foundAnyHeader) {
                throw IllegalArgumentException(
                    "Deezer listening-history columns were not found in $HISTORY_SHEET",
                )
            }

            if (batch.isNotEmpty()) {
                onBatch(batch, completedSheetBytes, totalUncompressedBytes, validRowsSeen)
            }

            return StreamSummary(
                entriesEmitted = entriesEmitted,
                malformedRows = malformedRows,
            )
        }

        suspend fun parseStreamingSuspend(
            batchSize: Int = 1_000,
            startRowIndex: Int = 0,
            onBatch: suspend (StreamBatch) -> Unit,
        ): StreamSummary =
            coroutineScope {
                val channel = Channel<StreamBatch>(capacity = 2)
                var summary: StreamSummary? = null
                var producerFailure: Throwable? = null

                val producer =
                    launch(Dispatchers.IO) {
                        try {
                            summary =
                                parseStreaming(
                                    batchSize = batchSize,
                                    startRowIndex = startRowIndex,
                                    cancellationCheck = { coroutineContext.ensureActive() },
                                ) { entries, bytesRead, totalBytes, validRowsSeen ->
                                    coroutineContext.ensureActive()
                                    val sent =
                                        channel.trySendBlocking(
                                            StreamBatch(entries, bytesRead, totalBytes, validRowsSeen),
                                        )
                                    if (!sent.isSuccess) {
                                        throw CancellationException("Deezer stream consumer closed")
                                    }
                                }
                            channel.close()
                        } catch (e: CancellationException) {
                            channel.close(e)
                            throw e
                        } catch (e: Throwable) {
                            producerFailure = e
                            channel.close(e)
                        }
                    }

                try {
                    for (batch in channel) {
                        coroutineContext.ensureActive()
                        onBatch(batch)
                    }
                    producer.join()
                    producerFailure?.let { throw it }
                    summary ?: StreamSummary(entriesEmitted = 0, malformedRows = 0)
                } catch (failure: Throwable) {
                    channel.cancel(CancellationException("Deezer stream aborted", failure))
                    withContext(NonCancellable) {
                        producer.cancelAndJoin()
                    }
                    throw failure
                }
            }

        override fun close() {
            runCatching { sharedStrings.close() }
            runCatching { zip.close() }
        }
    }

    internal fun openWorkbook(
        file: File,
        spillDir: File? = null,
        cancellationCheck: (() -> Unit)? = null,
        sstInMemoryLimitBytes: Long = defaultSstInMemoryLimitBytes(),
    ): WorkbookHandle {
        assertArchiveWithinLimits(file)
        val zip = ZipFile(file)
        var sharedStrings: SharedStringStore? = null
        try {
            cancellationCheck?.invoke()
            val saxFactory = createSecureSaxFactory()
            val metadata = findWorkbookMetadata(zip, saxFactory)
            val sheetEntries =
                metadata.historySheetPaths.map { path ->
                    val entry = findZipEntry(zip, path)
                        ?: throw IllegalArgumentException("Deezer listening-history worksheet is missing")
                    validateEntrySize(entry.size, path, MAX_STREAMING_XML_ENTRY_BYTES)
                    entry
                }
            val totalUncompressedBytes =
                sheetEntries.sumOf { entry -> entry.size.coerceAtLeast(0L) }
            sharedStrings =
                readSharedStrings(
                    zip = zip,
                    sharedStringsPath = metadata.sharedStringsPath,
                    spillDir = spillDir,
                    inMemoryLimitBytes = sstInMemoryLimitBytes,
                    saxFactory = saxFactory,
                    cancellationCheck = cancellationCheck,
                )
            return WorkbookHandle(
                zip = zip,
                metadata = metadata,
                sheetEntries = sheetEntries,
                totalUncompressedBytes = totalUncompressedBytes,
                sharedStrings = sharedStrings,
                saxFactory = saxFactory,
            )
        } catch (failure: Throwable) {
            runCatching { sharedStrings?.close() }
            runCatching { zip.close() }
            throw failure
        }
    }

    /**
     * Parses a Deezer XLSX into an in-memory [ParseResult]. Kept for small exports and
     * existing unit tests; large imports should use [openWorkbook] + [WorkbookHandle.parseStreamingSuspend]
     * so heap stays O(1) with respect to row count.
     */
    fun parse(
        file: File,
        cancellationCheck: (() -> Unit)? = null,
    ): ParseResult {
        val entries = ArrayList<Entry>()
        val memoryBudgetBytes = parseMemoryBudgetBytes()
        var estimatedBytes = 0L
        val summary =
            parseStreaming(
                file = file,
                spillDir = file.parentFile,
                batchSize = 1_000,
                startRowIndex = 0,
                cancellationCheck = cancellationCheck,
            ) { batch, _, _, _ ->
                for (i in batch.indices) {
                    val entry = batch[i]
                    estimatedBytes += estimateEntryMemoryBytes(entry)
                    if (estimatedBytes > memoryBudgetBytes) {
                        throw IllegalArgumentException(
                            "Deezer listening history is too large to import safely on this device",
                        )
                    }
                    entries.add(entry)
                }
            }
        return ParseResult(entries, summary.malformedRows)
    }

    internal fun streamIsrcRows(
        file: File,
        spillDir: File? = null,
        cancellationCheck: (() -> Unit)? = null,
        sstInMemoryLimitBytes: Long = defaultSstInMemoryLimitBytes(),
        onRow: (trackName: String, artistName: String, isrc: String, msPlayed: Long) -> Unit,
    ) {
        openWorkbook(file, spillDir, cancellationCheck, sstInMemoryLimitBytes).use { handle ->
            handle.streamIsrcRows(cancellationCheck, onRow)
        }
    }

    fun parseStreaming(
        file: File,
        spillDir: File? = null,
        batchSize: Int = 1_000,
        startRowIndex: Int = 0,
        cancellationCheck: (() -> Unit)? = null,
        sstInMemoryLimitBytes: Long = defaultSstInMemoryLimitBytes(),
        onBatch: (entries: List<Entry>, bytesRead: Long, totalBytes: Long, validRowsSeen: Int) -> Unit,
    ): StreamSummary =
        openWorkbook(file, spillDir, cancellationCheck, sstInMemoryLimitBytes).use { handle ->
            handle.parseStreaming(batchSize, startRowIndex, cancellationCheck, onBatch)
        }

    suspend fun parseStreamingSuspend(
        file: File,
        spillDir: File? = null,
        batchSize: Int = 1_000,
        startRowIndex: Int = 0,
        sstInMemoryLimitBytes: Long = defaultSstInMemoryLimitBytes(),
        onBatch: suspend (StreamBatch) -> Unit,
    ): StreamSummary =
        openWorkbook(
            file = file,
            spillDir = spillDir,
            cancellationCheck = { /* checked inside parseStreamingSuspend */ },
            sstInMemoryLimitBytes = sstInMemoryLimitBytes,
        ).use { handle ->
            handle.parseStreamingSuspend(batchSize, startRowIndex, onBatch)
        }

    internal fun isListeningHistorySheetName(sheetName: String): Boolean {
        val trimmed = sheetName.trim()
        return trimmed.equals(HISTORY_SHEET, ignoreCase = true) ||
            trimmed.endsWith("_listeningHistory", ignoreCase = true) ||
            HISTORY_CONTINUATION_REGEX.matches(trimmed)
    }

    internal fun normalizeZipTarget(rawTarget: String): String {
        val decoded = decodePercentEncoded(rawTarget.trim()).replace('\\', '/')
        val rawSegments = decoded.split('/')
        if (rawSegments.any { it == ".." }) {
            throw IllegalArgumentException("Invalid XLSX worksheet path")
        }
        val cleaned = rawSegments.filter { it.isNotEmpty() && it != "." }
        if (cleaned.isEmpty()) {
            throw IllegalArgumentException("Invalid XLSX worksheet path")
        }
        val joined = cleaned.joinToString("/")
        return if (joined.startsWith("xl/", ignoreCase = true)) joined else "xl/$joined"
    }

    private fun decodePercentEncoded(value: String): String {
        if (!value.contains('%')) return value
        val out = java.io.ByteArrayOutputStream(value.length)
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            if (ch == '%' && i + 2 < value.length) {
                val hi = Character.digit(value[i + 1], 16)
                val lo = Character.digit(value[i + 2], 16)
                if (hi >= 0 && lo >= 0) {
                    out.write((hi shl 4) or lo)
                    i += 3
                    continue
                }
            }
            val bytes = ch.toString().toByteArray(Charsets.UTF_8)
            out.write(bytes, 0, bytes.size)
            i++
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    private fun findZipEntry(zip: ZipFile, path: String): ZipEntry? {
        zip.getEntry(path)?.let { return it }
        val entries = zip.entries()
        while (entries.hasMoreElements()) {
            val candidate = entries.nextElement()
            if (candidate.name.equals(path, ignoreCase = true)) {
                return candidate
            }
        }
        return null
    }

    private fun findWorkbookMetadata(
        zip: ZipFile,
        saxFactory: SAXParserFactory,
    ): WorkbookMetadata {
        val workbook = findZipEntry(zip, "xl/workbook.xml")
            ?: throw IllegalArgumentException("Invalid XLSX: workbook.xml is missing")
        validateEntrySize(workbook.size, workbook.name, MAX_METADATA_XML_BYTES)

        val matchedRelIds = ArrayList<String>(2)
        var is1904DateSystem = false
        zip.getInputStream(workbook).use { raw ->
            parseXml(
                CountingLimitedInputStream(BufferedInputStream(raw, 16 * 1024), MAX_METADATA_XML_BYTES),
                saxFactory,
                object : DefaultHandler() {
                    override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
                        val name = localName ?: qName
                        if (name == "workbookPr") {
                            val date1904Attr = attributes.getValue("date1904")
                            if (date1904Attr == "1" || date1904Attr.equals("true", ignoreCase = true)) {
                                is1904DateSystem = true
                            }
                        } else if (name == "sheet") {
                            val sheetName = attributes.getValue("name")?.trim().orEmpty()
                            val id =
                                attributes.getValue(
                                    "http://schemas.openxmlformats.org/officeDocument/2006/relationships",
                                    "id",
                                ) ?: attributes.getValue("r:id")

                            if (!id.isNullOrBlank() && isListeningHistorySheetName(sheetName)) {
                                matchedRelIds.add(id)
                            }
                        }
                    }
                },
            )
        }

        if (matchedRelIds.isEmpty()) {
            throw IllegalArgumentException(
                "This XLSX does not contain Deezer's $HISTORY_SHEET listening-history sheet",
            )
        }

        val rels = findZipEntry(zip, "xl/_rels/workbook.xml.rels")
            ?: throw IllegalArgumentException("Invalid XLSX: workbook relationships are missing")
        validateEntrySize(rels.size, rels.name, MAX_METADATA_XML_BYTES)

        val relIdSet = matchedRelIds.toHashSet()
        val targetsById = HashMap<String, String>(matchedRelIds.size)
        var sharedStringsTarget: String? = null

        zip.getInputStream(rels).use { raw ->
            parseXml(
                CountingLimitedInputStream(BufferedInputStream(raw, 16 * 1024), MAX_METADATA_XML_BYTES),
                saxFactory,
                object : DefaultHandler() {
                    override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
                        val name = localName ?: qName
                        if (name != "Relationship") return
                        val id = attributes.getValue("Id")
                        val target = attributes.getValue("Target")
                        val type = attributes.getValue("Type")
                        if (id != null && id in relIdSet && !target.isNullOrBlank()) {
                            targetsById[id] = target
                        }
                        if (sharedStringsTarget == null &&
                            type != null &&
                            type.endsWith("/sharedStrings", ignoreCase = true) &&
                            !target.isNullOrBlank()
                        ) {
                            sharedStringsTarget = target
                        }
                    }
                },
            )
        }

        val sheetPaths =
            matchedRelIds.map { relId ->
                val rawTarget = targetsById[relId]
                    ?: throw IllegalArgumentException("Invalid XLSX: listening-history relationship is missing")
                normalizeZipTarget(rawTarget)
            }
        val sharedStringsPath = sharedStringsTarget?.let(::normalizeZipTarget) ?: "xl/sharedStrings.xml"
        return WorkbookMetadata(
            historySheetPaths = sheetPaths,
            sharedStringsPath = sharedStringsPath,
            is1904DateSystem = is1904DateSystem,
        )
    }

    /**
     * Shared strings table that stays in memory for normal files and automatically spills
     * to a temporary random-access file with an LRU cache when workbook-wide `sharedStrings.xml`
     * (covering all 15 Deezer sheets) exceeds [inMemoryLimitBytes].
     */
    internal class SharedStringStore(
        private val spillDir: File?,
        private val inMemoryLimitBytes: Long,
    ) : Closeable {
        private var inMemory: ArrayList<String>? = ArrayList()
        private var estimatedMemoryBytes = 0L
        private var count = 0

        private var spillFile: File? = null
        private var spillOut: DataOutputStream? = null
        private var spillOffset = 0L
        private var offsets = LongArray(0)
        private var raf: RandomAccessFile? = null
        private var lruCache: LinkedHashMap<Int, String>? = null
        private var scratchHeader: ByteArray? = null
        private var scratchBuf: ByteArray? = null

        val isSpilled: Boolean get() = spillFile != null
        val size: Int get() = count

        fun add(value: String) {
            val mem = inMemory
            if (mem != null) {
                val entryBytes = estimateStringMemoryBytes(value)
                if (estimatedMemoryBytes + entryBytes <= inMemoryLimitBytes) {
                    mem.add(value)
                    estimatedMemoryBytes += entryBytes
                    count++
                    return
                }
                spillToDisk(mem)
            }
            writeSpillEntry(value)
        }

        private fun spillToDisk(existing: ArrayList<String>) {
            val dir = spillDir?.takeIf { it.isDirectory || it.mkdirs() }
            val temp =
                if (dir != null) {
                    File.createTempFile("tempo_deezer_sst_", ".bin", dir)
                } else {
                    File.createTempFile("tempo_deezer_sst_", ".bin")
                }
            spillFile = temp
            spillOut = DataOutputStream(BufferedOutputStream(FileOutputStream(temp), 64 * 1024))
            offsets = LongArray(maxOf(4_096, existing.size * 2))
            spillOffset = 0L
            count = 0
            for (i in existing.indices) {
                writeSpillEntry(existing[i])
            }
            existing.clear()
            inMemory = null
        }

        private fun writeSpillEntry(value: String) {
            val out = spillOut ?: throw IllegalStateException("SharedStringStore already finalized")
            if (count == offsets.size) {
                offsets = offsets.copyOf(offsets.size * 2)
            }
            val bytes = value.toByteArray(Charsets.UTF_8)
            offsets[count] = spillOffset
            out.writeInt(bytes.size)
            out.write(bytes)
            spillOffset += 4L + bytes.size.toLong()
            count++
        }

        fun finishWriting() {
            val out = spillOut ?: return
            out.flush()
            out.close()
            spillOut = null
            val file = spillFile ?: return
            raf = RandomAccessFile(file, "r")
            scratchHeader = ByteArray(4)
            scratchBuf = ByteArray(SST_SCRATCH_BUFFER_BYTES)
            lruCache =
                object : LinkedHashMap<Int, String>(1_024, 0.75f, true) {
                    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, String>?): Boolean =
                        size > SST_SPILL_LRU_CAPACITY
                }
        }

        fun getOrNull(index: Int): String? {
            if (index !in 0 until count) return null
            inMemory?.let { return it[index] }
            val cache = lruCache ?: return null
            cache[index]?.let { return it }
            val fileAccess = raf ?: return null
            val hdr = scratchHeader ?: return null
            fileAccess.seek(offsets[index])
            fileAccess.readFully(hdr, 0, 4)
            val byteLen =
                ((hdr[0].toInt() and 0xFF) shl 24) or
                    ((hdr[1].toInt() and 0xFF) shl 16) or
                    ((hdr[2].toInt() and 0xFF) shl 8) or
                    (hdr[3].toInt() and 0xFF)
            if (byteLen < 0 || byteLen > MAX_CELL_TEXT_LENGTH * 4) return null
            val decoded =
                if (byteLen == 0) {
                    ""
                } else {
                    val reusable = scratchBuf
                    if (reusable != null && byteLen <= reusable.size) {
                        fileAccess.readFully(reusable, 0, byteLen)
                        String(reusable, 0, byteLen, Charsets.UTF_8)
                    } else {
                        val bytes = ByteArray(byteLen)
                        fileAccess.readFully(bytes)
                        String(bytes, Charsets.UTF_8)
                    }
                }
            cache[index] = decoded
            return decoded
        }

        override fun close() {
            runCatching { spillOut?.close() }
            spillOut = null
            runCatching { raf?.close() }
            raf = null
            spillFile?.let { file -> runCatching { file.delete() } }
            spillFile = null
            inMemory?.clear()
            inMemory = null
            lruCache?.clear()
            lruCache = null
            scratchHeader = null
            scratchBuf = null
            offsets = LongArray(0)
        }
    }

    private fun readSharedStrings(
        zip: ZipFile,
        sharedStringsPath: String?,
        spillDir: File?,
        inMemoryLimitBytes: Long,
        saxFactory: SAXParserFactory,
        cancellationCheck: (() -> Unit)?,
    ): SharedStringStore {
        val store = SharedStringStore(spillDir, inMemoryLimitBytes)
        val path = sharedStringsPath ?: "xl/sharedStrings.xml"
        val entry = findZipEntry(zip, path) ?: return store
        validateEntrySize(entry.size, entry.name, MAX_STREAMING_XML_ENTRY_BYTES)

        try {
            zip.getInputStream(entry).use { raw ->
                var insideItem = false
                var insideText = false
                var phoneticDepth = 0
                val builder = StringBuilder(64)

                parseXml(
                    CountingLimitedInputStream(
                        BufferedInputStream(raw, XML_STREAM_BUFFER_BYTES),
                        MAX_STREAMING_XML_ENTRY_BYTES,
                    ),
                    saxFactory,
                    object : DefaultHandler() {
                        override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
                            when (localName ?: qName) {
                                "si" -> {
                                    if (store.size % 1_000 == 0) cancellationCheck?.invoke()
                                    if (store.size >= MAX_SHARED_STRINGS) {
                                        throw IllegalArgumentException("Deezer XLSX contains too many shared strings")
                                    }
                                    insideItem = true
                                    phoneticDepth = 0
                                    builder.setLength(0)
                                }
                                "rPh" -> if (insideItem) phoneticDepth++
                                "t" -> if (insideItem && phoneticDepth == 0) insideText = true
                            }
                        }

                        override fun characters(ch: CharArray, start: Int, length: Int) {
                            if (insideItem && insideText && phoneticDepth == 0) {
                                if (builder.length + length > MAX_CELL_TEXT_LENGTH) {
                                    throw IllegalArgumentException("XLSX text cell exceeds safe size limit")
                                }
                                builder.append(ch, start, length)
                            }
                        }

                        override fun endElement(uri: String?, localName: String?, qName: String?) {
                            when (localName ?: qName) {
                                "t" -> insideText = false
                                "rPh" -> if (phoneticDepth > 0) phoneticDepth--
                                "si" -> {
                                    store.add(builder.toString())
                                    builder.setLength(0)
                                    insideItem = false
                                    insideText = false
                                    phoneticDepth = 0
                                }
                            }
                        }
                    },
                )
            }
            store.finishWriting()
            return store
        } catch (failure: Throwable) {
            store.close()
            throw failure
        }
    }

    private fun streamSheetXml(
        input: InputStream,
        sharedStrings: SharedStringStore,
        saxFactory: SAXParserFactory,
        is1904DateSystem: Boolean,
        initialRowCount: Int,
        isrcScanOnly: Boolean,
        cancellationCheck: (() -> Unit)?,
        onRowCountUpdated: (Int) -> Unit,
        onMalformed: () -> Unit,
        onIsrcRow: ((trackName: String, artistName: String, isrc: String, msPlayed: Long) -> Unit)?,
        onEntry: ((Entry) -> Unit)?,
    ): Boolean {
        var headerColumns: HeaderColumns? = null
        var rowCount = initialRowCount
        val maxValidTimestampMs = System.currentTimeMillis() + MAX_FUTURE_PLAY_SLACK_MS

        // Used only for the first row(s) until headers are identified; cleared immediately after.
        val headerRow = LinkedHashMap<Int, String>(16)

        // Direct column fields for data rows: avoids HashMap/boxed-Int allocations and completely
        // skips unused columns (IP Address, Platform Name, Platform Model, etc.) on every row.
        var rowTitle: String? = null
        var rowArtist: String? = null
        var rowAlbum: String? = null
        var rowIsrc: String? = null
        var rowDate: String? = null
        var rowListeningTime: String? = null
        var rowHasAnyNonBlank = false

        // Active column role: 0=header, 1=title, 2=artist, 3=album, 4=isrc, 5=date, 6=listeningTime, -1=ignored
        var activeSlot = -1
        var currentCellColumn = -1
        var nextColumnIndex = 0
        var currentCellType: String? = null
        var collectingValue = false
        var insideSkippedCellText = false
        var phoneticDepth = 0
        val cellValue = StringBuilder(64)

        parseXml(input, saxFactory, object : DefaultHandler() {
            override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
                when (localName ?: qName) {
                    "row" -> {
                        rowCount++
                        onRowCountUpdated(rowCount)
                        if (rowCount % 256 == 0) cancellationCheck?.invoke()
                        if (rowCount > MAX_HISTORY_ROWS) {
                            throw IllegalArgumentException("Deezer listening history is too large")
                        }
                        nextColumnIndex = 0
                        if (headerColumns == null) {
                            headerRow.clear()
                        } else {
                            rowTitle = null
                            rowArtist = null
                            rowAlbum = null
                            rowIsrc = null
                            rowDate = null
                            rowListeningTime = null
                            rowHasAnyNonBlank = false
                        }
                    }
                    "c" -> {
                        val ref = attributes.getValue("r")
                        val column =
                            if (ref.isNullOrBlank()) {
                                nextColumnIndex
                            } else {
                                columnIndex(ref)
                            }
                        nextColumnIndex = if (column >= 0) column + 1 else nextColumnIndex + 1
                        currentCellColumn =
                            if (column in 0 until MAX_COLUMNS_PER_ROW) column else -1
                        currentCellType = attributes.getValue("t")
                        phoneticDepth = 0
                        cellValue.setLength(0)

                        val cols = headerColumns
                        activeSlot =
                            if (currentCellColumn < 0) {
                                -1
                            } else if (cols == null) {
                                0
                            } else {
                                when (currentCellColumn) {
                                    cols.titleCol -> 1
                                    cols.artistCol -> 2
                                    cols.albumCol -> if (isrcScanOnly) -1 else 3
                                    cols.isrcCol -> 4
                                    cols.dateCol -> 5
                                    cols.listeningTimeCol -> 6
                                    else -> -1
                                }
                            }
                    }
                    "rPh" -> if (currentCellColumn >= 0) phoneticDepth++
                    "v", "t" -> {
                        if (phoneticDepth == 0) {
                            if (activeSlot >= 0) {
                                collectingValue = true
                            } else if (!rowHasAnyNonBlank && currentCellColumn >= 0) {
                                insideSkippedCellText = true
                            }
                        }
                    }
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (phoneticDepth != 0) return
                if (collectingValue) {
                    if (cellValue.length + length > MAX_CELL_TEXT_LENGTH) {
                        throw IllegalArgumentException("XLSX text cell exceeds safe size limit")
                    }
                    cellValue.append(ch, start, length)
                } else if (insideSkippedCellText && !rowHasAnyNonBlank) {
                    if (hasNonWhitespace(ch, start, length)) {
                        rowHasAnyNonBlank = true
                    }
                }
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                when (localName ?: qName) {
                    "v", "t" -> {
                        collectingValue = false
                        insideSkippedCellText = false
                    }
                    "rPh" -> if (phoneticDepth > 0) phoneticDepth--
                    "c" -> {
                        if (activeSlot >= 0 && cellValue.isNotEmpty()) {
                            val decoded =
                                decodeCell(
                                    cellValue,
                                    currentCellType,
                                    sharedStrings,
                                )
                            if (activeSlot == 0) {
                                headerRow[currentCellColumn] = decoded
                            } else {
                                if (!rowHasAnyNonBlank && decoded.isNotBlank()) {
                                    rowHasAnyNonBlank = true
                                }
                                when (activeSlot) {
                                    1 -> rowTitle = decoded
                                    2 -> rowArtist = decoded
                                    3 -> rowAlbum = decoded
                                    4 -> rowIsrc = decoded
                                    5 -> rowDate = decoded
                                    6 -> rowListeningTime = decoded
                                }
                            }
                        }
                        activeSlot = -1
                        currentCellColumn = -1
                        currentCellType = null
                        collectingValue = false
                        insideSkippedCellText = false
                        phoneticDepth = 0
                    }
                    "row" -> {
                        val activeColumns = headerColumns
                        if (activeColumns == null) {
                            val candidate = HashMap<String, Int>(headerRow.size * 2)
                            for ((col, raw) in headerRow) {
                                val normalized = normalizeHeader(raw)
                                if (normalized.isNotEmpty() && normalized !in candidate) {
                                    candidate[normalized] = col
                                }
                            }
                            val resolved = resolveHeaderColumns(candidate)
                            if (resolved != null) {
                                headerColumns = resolved
                                headerRow.clear()
                            }
                        } else if (rowHasAnyNonBlank) {
                            if (isrcScanOnly) {
                                // Pass 1 fast path: skip rows without an ISRC before allocating Entry.
                                val rawIsrc = rowIsrc
                                if (!rawIsrc.isNullOrBlank()) {
                                    val isrc = normalizeIsrc(rawIsrc)
                                    if (isrc != null) {
                                        val title = sanitize(rowTitle.orEmpty())
                                        val artist = sanitize(rowArtist.orEmpty())
                                        if (title.isNotBlank() && artist.isNotBlank()) {
                                            val ts = parseDate(rowDate.orEmpty(), is1904DateSystem, maxValidTimestampMs)
                                            if (ts > 0L) {
                                                val msPlayed = parseNormalizedMsPlayed(rowListeningTime)
                                                if (msPlayed >= 0L) {
                                                    onIsrcRow?.invoke(title, artist, isrc, msPlayed)
                                                }
                                            }
                                        }
                                    }
                                }
                            } else {
                                val parsed =
                                    parseDataRowDirect(
                                        rawTitle = rowTitle,
                                        rawArtist = rowArtist,
                                        rawAlbum = rowAlbum,
                                        rawIsrc = rowIsrc,
                                        rawDate = rowDate,
                                        rawListeningTime = rowListeningTime,
                                        is1904DateSystem = is1904DateSystem,
                                        maxValidTimestampMs = maxValidTimestampMs,
                                    )
                                if (parsed != null) {
                                    onEntry?.invoke(parsed)
                                } else {
                                    onMalformed()
                                }
                            }
                        }
                    }
                }
            }
        })

        return headerColumns != null
    }

    private fun hasNonWhitespace(ch: CharArray, start: Int, length: Int): Boolean {
        val end = start + length
        for (i in start until end) {
            if (!ch[i].isWhitespace()) return true
        }
        return false
    }

    private fun resolveHeaderColumns(headers: Map<String, Int>): HeaderColumns? {
        fun findCol(aliases: List<String>): Int {
            for (i in aliases.indices) {
                headers[aliases[i]]?.let { return it }
            }
            return -1
        }

        val titleCol = findCol(TITLE_HEADER_ALIASES)
        val artistCol = findCol(ARTIST_HEADER_ALIASES)
        val listeningTimeCol = findCol(LISTENING_TIME_HEADER_ALIASES)
        val dateCol = findCol(DATE_HEADER_ALIASES)
        if (titleCol < 0 || artistCol < 0 || listeningTimeCol < 0 || dateCol < 0) {
            return null
        }
        return HeaderColumns(
            titleCol = titleCol,
            artistCol = artistCol,
            albumCol = findCol(ALBUM_HEADER_ALIASES),
            isrcCol = findCol(ISRC_HEADER_ALIASES),
            dateCol = dateCol,
            listeningTimeCol = listeningTimeCol,
        )
    }

    private fun parseDataRowDirect(
        rawTitle: String?,
        rawArtist: String?,
        rawAlbum: String?,
        rawIsrc: String?,
        rawDate: String?,
        rawListeningTime: String?,
        is1904DateSystem: Boolean,
        maxValidTimestampMs: Long,
    ): Entry? {
        val title = sanitize(rawTitle.orEmpty())
        val artist = sanitize(rawArtist.orEmpty())
        if (title.isBlank() || artist.isBlank()) return null

        val timestamp = parseDate(rawDate.orEmpty(), is1904DateSystem, maxValidTimestampMs)
        if (timestamp <= 0L) return null

        val msPlayed = parseNormalizedMsPlayed(rawListeningTime)
        if (msPlayed < 0L) return null

        val album =
            if (!rawAlbum.isNullOrBlank()) {
                sanitize(rawAlbum).takeIf { it.isNotBlank() }
            } else {
                null
            }
        val isrc = if (!rawIsrc.isNullOrBlank()) normalizeIsrc(rawIsrc) else null

        return Entry(
            trackName = title,
            artistName = artist,
            albumName = album,
            isrc = isrc,
            listenedAtMillis = timestamp,
            msPlayed = msPlayed,
        )
    }

    /** Returns normalized msPlayed (`>= 0L`), or `-1L` when the listening time is malformed. */
    private fun parseNormalizedMsPlayed(rawListeningTime: String?): Long {
        if (rawListeningTime.isNullOrBlank()) {
            // Real Deezer exports omit Listening Time on web-player plays. Treat blank
            // identically to the -1 sentinel so official web rows are not flagged malformed.
            return 0L
        }
        val listeningSeconds = parseListeningSeconds(rawListeningTime) ?: return -1L
        if (!listeningSeconds.isFinite()) return -1L
        val normalized =
            if (listeningSeconds == -1.0) {
                // Official Deezer exports use -1 when listening duration wasn't recorded.
                0.0
            } else {
                listeningSeconds
            }
        if (normalized < 0.0) return -1L
        return (normalized * 1000.0)
            .coerceAtMost(24.0 * 60.0 * 60.0 * 1000.0)
            .toLong()
    }

    private fun parseMemoryBudgetBytes(): Long {
        val heapFraction = Runtime.getRuntime().maxMemory() * 2L / 5L
        return heapFraction.coerceIn(
            MIN_PARSE_MEMORY_BUDGET_BYTES,
            MAX_PARSE_MEMORY_BUDGET_BYTES,
        )
    }

    private fun defaultSstInMemoryLimitBytes(): Long =
        minOf(DEFAULT_SST_IN_MEMORY_LIMIT_BYTES, parseMemoryBudgetBytes() / 4L)

    private fun estimateStringMemoryBytes(value: String): Long =
        48L + value.length.toLong() * 2L

    private fun estimateEntryMemoryBytes(entry: Entry): Long {
        val stringChars =
            entry.trackName.length +
                entry.artistName.length +
                (entry.albumName?.length ?: 0) +
                (entry.isrc?.length ?: 0)
        // Conservative estimate for the Entry object, ArrayList reference and
        // potentially materialized String slices.
        return 112L + stringChars.toLong() * 2L
    }

    internal fun parseListeningSeconds(value: String): Double? {
        // Zero-allocation fast path for plain ASCII integer/decimal seconds (99.9% of Deezer rows).
        var start = 0
        var end = value.length
        while (start < end && value[start] <= ' ') start++
        while (end > start && value[end - 1] <= ' ') end--
        if (start == end) return null

        parsePlainAsciiSecondsOrNull(value, start, end)?.let { return it }

        val trimmed = if (start == 0 && end == value.length) value else value.substring(start, end)
        val clean =
            DURATION_UNIT_SUFFIX_REGEX
                .replace(trimmed, "")
                .trim()
                .replace(',', '.')
        if (clean.isEmpty()) return null
        clean.toDoubleOrNull()?.let { return it }

        val parts = clean.split(':')
        if (parts.size in 2..3) {
            val numbers = DoubleArray(parts.size)
            for (i in parts.indices) {
                val n = parts[i].trim().toDoubleOrNull() ?: return null
                if (!n.isFinite() || n < 0.0) return null
                numbers[i] = n
            }
            return if (numbers.size == 3) {
                numbers[0] * 3600.0 + numbers[1] * 60.0 + numbers[2]
            } else {
                numbers[0] * 60.0 + numbers[1]
            }
        }
        return null
    }

    private fun parsePlainAsciiSecondsOrNull(s: String, start: Int, end: Int): Double? {
        var i = start
        var negative = false
        if (s[i] == '-') {
            negative = true
            i++
            if (i == end) return null
        }
        var intPart = 0L
        var digits = 0
        while (i < end) {
            val ch = s[i]
            if (ch in '0'..'9') {
                if (digits >= 12) return null
                intPart = intPart * 10L + (ch - '0')
                digits++
                i++
            } else {
                break
            }
        }
        if (i == end && digits > 0) {
            return if (negative) -intPart.toDouble() else intPart.toDouble()
        }
        if (i < end && (s[i] == '.' || s[i] == ',')) {
            i++
            var fracPart = 0L
            var fracScale = 1.0
            var fracDigits = 0
            while (i < end) {
                val ch = s[i]
                if (ch in '0'..'9') {
                    if (fracDigits < 9) {
                        fracPart = fracPart * 10L + (ch - '0')
                        fracScale *= 10.0
                    }
                    fracDigits++
                    i++
                } else {
                    return null
                }
            }
            if (digits == 0 && fracDigits == 0) return null
            val result = intPart.toDouble() + (fracPart.toDouble() / fracScale)
            return if (negative) -result else result
        }
        return null
    }

    /**
     * Parses a Deezer date cell, returning 0 for anything that is not a plausible play time.
     *
     * The range check matters as much as the parsing: an Excel serial is an unbounded double,
     * so a crafted cell saturates the result to `Long.MAX_VALUE`, and that value then overflows
     * the reconciliation window of the track it is attached to. See [MAX_FUTURE_PLAY_SLACK_MS].
     */
    internal fun parseDate(
        value: String,
        is1904DateSystem: Boolean = false,
        maxValidTimestampMs: Long = System.currentTimeMillis() + MAX_FUTURE_PLAY_SLACK_MS,
    ): Long {
        val parsed = parseDateUnclamped(value, is1904DateSystem)
        if (parsed < DEEZER_MIN_EPOCH_MS) return 0L
        return if (parsed > maxValidTimestampMs) 0L else parsed
    }

    private fun parseDateUnclamped(value: String, is1904DateSystem: Boolean): Long {
        var start = 0
        var end = value.length
        while (start < end && value[start] <= ' ') start++
        while (end > start && value[end - 1] <= ' ') end--
        if (start == end) return 0L

        // Zero-allocation fast path for standard Deezer UTC timestamps:
        // "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd'T'HH:mm:ss", optional ".SSS..." and trailing "Z".
        val fastEpoch = tryParseIsoUtcFast(value, start, end)
        if (fastEpoch != Long.MIN_VALUE) return fastEpoch

        val trimmed = if (start == 0 && end == value.length) value else value.substring(start, end)

        // Fast-path numeric Excel serial dates without throwing DateTimeParseException on every row.
        val hasDateSeparator = trimmed.indexOf('-') >= 0 || trimmed.indexOf('/') >= 0
        if (!hasDateSeparator) {
            val serial = trimmed.toDoubleOrNull()
            if (serial != null) {
                return parseExcelSerialDate(serial, is1904DateSystem)
            }
            return 0L
        }

        if (trimmed.indexOf('T') >= 0) {
            if (trimmed.endsWith("Z", ignoreCase = true)) {
                runCatching { return Instant.parse(trimmed).toEpochMilli() }
            }
            runCatching { return OffsetDateTime.parse(trimmed).toInstant().toEpochMilli() }
            runCatching {
                return LocalDateTime.parse(trimmed, deezerIsoLocalDateTimeFormatter)
                    .toInstant(ZoneOffset.UTC)
                    .toEpochMilli()
            }
        } else if (trimmed.indexOf('/') >= 0) {
            runCatching {
                return LocalDateTime.parse(trimmed, deezerSlashDateTimeFormatter)
                    .toInstant(ZoneOffset.UTC)
                    .toEpochMilli()
            }
        } else {
            runCatching {
                return LocalDateTime.parse(trimmed, deezerSpaceDateTimeFormatter)
                    .toInstant(ZoneOffset.UTC)
                    .toEpochMilli()
            }
            runCatching { return OffsetDateTime.parse(trimmed.replace(' ', 'T')).toInstant().toEpochMilli() }
        }

        return 0L
    }

    /**
     * Zero-allocation parser for `"yyyy-MM-dd[ |T]HH:mm:ss[.fraction][Z]"`.
     * Returns [Long.MIN_VALUE] if the string does not match this shape (e.g. has a numeric offset),
     * or `0L` if the calendar/clock values are invalid (e.g. Feb 30).
     */
    private fun tryParseIsoUtcFast(s: String, start: Int, end: Int): Long {
        val len = end - start
        if (len < 19) return Long.MIN_VALUE
        if (s[start + 4] != '-' || s[start + 7] != '-' || s[start + 13] != ':' || s[start + 16] != ':') {
            return Long.MIN_VALUE
        }
        val sep = s[start + 10]
        if (sep != ' ' && sep != 'T') return Long.MIN_VALUE

        val year = parseAsciiDigits(s, start, 4)
        val month = parseAsciiDigits(s, start + 5, 2)
        val day = parseAsciiDigits(s, start + 8, 2)
        val hour = parseAsciiDigits(s, start + 11, 2)
        val minute = parseAsciiDigits(s, start + 14, 2)
        val second = parseAsciiDigits(s, start + 17, 2)
        if (year < 0 || month < 0 || day < 0 || hour < 0 || minute < 0 || second < 0) {
            return Long.MIN_VALUE
        }

        var pos = start + 19
        var millis = 0
        if (pos < end && s[pos] == '.') {
            pos++
            var fracDigits = 0
            while (pos < end && s[pos] in '0'..'9') {
                val d = s[pos] - '0'
                when (fracDigits) {
                    0 -> millis += d * 100
                    1 -> millis += d * 10
                    2 -> millis += d
                }
                fracDigits++
                pos++
            }
            if (fracDigits == 0 || fracDigits > 9) return Long.MIN_VALUE
        }

        if (pos < end) {
            if (pos == end - 1 && (s[pos] == 'Z' || s[pos] == 'z')) {
                pos++
            } else {
                // Could be a timezone offset like +02:00 — let OffsetDateTime handle it.
                return Long.MIN_VALUE
            }
        }

        if (month !in 1..12 || hour !in 0..23 || minute !in 0..59 || second !in 0..59) return 0L
        if (day < 1 || day > daysInMonth(year, month)) return 0L

        val days = daysFromCivil(year, month, day)
        return days * 86_400_000L +
            hour * 3_600_000L +
            minute * 60_000L +
            second * 1_000L +
            millis.toLong()
    }

    private fun parseAsciiDigits(s: String, offset: Int, count: Int): Int {
        var result = 0
        for (i in 0 until count) {
            val ch = s[offset + i]
            if (ch !in '0'..'9') return -1
            result = result * 10 + (ch - '0')
        }
        return result
    }

    private fun daysInMonth(year: Int, month: Int): Int =
        when (month) {
            1, 3, 5, 7, 8, 10, 12 -> 31
            4, 6, 9, 11 -> 30
            2 -> if ((year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)) 29 else 28
            else -> 0
        }

    /** Howard Hinnant's exact civil-date to Unix epoch days algorithm. */
    private fun daysFromCivil(year: Int, month: Int, day: Int): Long {
        val yr = if (month <= 2) year - 1 else year
        val era = (if (yr >= 0) yr else yr - 399) / 400
        val yoe = yr - era * 400
        val doy = (153 * (month + if (month > 2) -3 else 9) + 2) / 5 + day - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era.toLong() * 146_097L + doe.toLong() - 719_468L
    }

    private fun parseExcelSerialDate(serial: Double, is1904DateSystem: Boolean): Long {
        if (!serial.isFinite() || serial <= 0.0 || serial > MAX_SAFE_EXCEL_SERIAL) return 0L
        val epochMillis = if (is1904DateSystem) {
            EXCEL_1904_EPOCH_MILLIS
        } else if (serial >= 61.0) {
            EXCEL_1900_EPOCH_MILLIS
        } else {
            -2209075200000L // 1899-12-31 00:00:00 UTC for pre-March 1900
        }
        return epochMillis + Math.round(serial * MILLIS_PER_DAY)
    }

    private fun decodeCell(
        rawBuilder: StringBuilder,
        cellType: String?,
        sharedStrings: SharedStringStore,
    ): String = when (cellType) {
        "s" -> {
            val idx = parseTrimmedIntOrNull(rawBuilder)
            if (idx != null) sharedStrings.getOrNull(idx).orEmpty() else ""
        }
        "e" -> ""
        else -> rawBuilder.toString()
    }

    private fun parseTrimmedIntOrNull(sb: StringBuilder): Int? {
        var start = 0
        var end = sb.length
        while (start < end && sb[start] <= ' ') start++
        while (end > start && sb[end - 1] <= ' ') end--
        if (start == end || end - start > 9) return null
        var value = 0
        for (i in start until end) {
            val ch = sb[i]
            if (ch !in '0'..'9') return null
            value = value * 10 + (ch - '0')
        }
        return value
    }

    private fun columnIndex(reference: String): Int {
        if (reference.isBlank()) return -1
        var result = 0
        var letters = 0
        for (char in reference) {
            if (!char.isLetter()) break
            letters++
            if (letters > 3) return -1 // XLSX maximum column is XFD.
            val upper = if (char in 'a'..'z') (char.code - 32).toChar() else char
            if (upper !in 'A'..'Z') return -1
            result = result * 26 + (upper - 'A' + 1)
        }
        return if (letters == 0) -1 else result - 1
    }

    internal fun normalizeHeader(value: String): String {
        val decomposed = Normalizer.normalize(value, Normalizer.Form.NFD)
        val withoutDiacritics = COMBINING_MARKS_REGEX.replace(decomposed, "")
        return withoutDiacritics
            .trim()
            .lowercase(Locale.ROOT)
            .replace('\u00a0', ' ')
            .replace(WHITESPACE_REGEX, " ")
    }

    private fun sanitize(value: String): String {
        if (value.isEmpty()) return ""
        val trimmed = if (value[0] <= ' ' || value[value.length - 1] <= ' ') value.trim() else value
        return if (trimmed.length <= MAX_STRING_LENGTH) trimmed else trimmed.substring(0, MAX_STRING_LENGTH)
    }

    internal fun normalizeIsrc(value: String): String? {
        // Zero-allocation fast path for already-normalized 12-char ASCII ISRCs (e.g. "GBAYE8800243").
        if (value.length == 12 && isNormalizedIsrc(value)) {
            return value
        }
        val out = CharArray(12)
        var pos = 0
        for (i in 0 until value.length) {
            val ch = value[i]
            if (ch == '-' || ch == ' ' || ch <= ' ') continue
            if (pos == 12) return null
            val upper = if (ch in 'a'..'z') (ch.code - 32).toChar() else ch
            val valid =
                when {
                    pos < 2 -> upper in 'A'..'Z'
                    pos < 5 -> (upper in 'A'..'Z') || (upper in '0'..'9')
                    else -> upper in '0'..'9'
                }
            if (!valid) return null
            out[pos++] = upper
        }
        return if (pos == 12) String(out) else null
    }

    private fun isNormalizedIsrc(s: String): Boolean {
        for (i in 0 until 12) {
            val ch = s[i]
            val ok =
                when {
                    i < 2 -> ch in 'A'..'Z'
                    i < 5 -> (ch in 'A'..'Z') || (ch in '0'..'9')
                    else -> ch in '0'..'9'
                }
            if (!ok) return false
        }
        return true
    }

    private fun validateEntrySize(size: Long, name: String, maxBytes: Long) {
        if (size > maxBytes) {
            throw IllegalArgumentException("XLSX entry is too large: $name")
        }
    }

    private fun assertArchiveWithinLimits(file: File) {
        val end = readEndOfCentralDirectory(file) ?: return
        if (end.entryCount > MAX_ZIP_ENTRIES || end.centralDirectoryBytes > MAX_CENTRAL_DIRECTORY_BYTES) {
            throw IllegalArgumentException(
                "Deezer XLSX is too large to import safely: too many entries",
            )
        }
    }

    private data class EndOfCentralDirectory(
        val entryCount: Long,
        val centralDirectoryBytes: Long,
    )

    private fun readEndOfCentralDirectory(file: File): EndOfCentralDirectory? {
        val length = file.length()
        if (length < EOCD_MIN_SIZE) return null

        val windowSize = minOf(length, EOCD_MAX_SEARCH_BYTES.toLong()).toInt()
        val windowStartOffset = length - windowSize
        val window = ByteArray(windowSize)
        return try {
            RandomAccessFile(file, "r").use { access ->
                access.seek(windowStartOffset)
                access.readFully(window)

                for (offset in window.size - EOCD_MIN_SIZE downTo 0) {
                    if (readLittleEndianInt(window, offset) != EOCD_SIGNATURE) continue
                    val commentLength = readLittleEndianShort(window, offset + 20)
                    if (offset + EOCD_MIN_SIZE + commentLength != window.size) continue

                    val entries = readLittleEndianShort(window, offset + 10).toLong()
                    val centralDirectoryBytes =
                        readLittleEndianInt(window, offset + 12).toLong() and 0xFFFFFFFFL

                    if (entries == 0xFFFFL || centralDirectoryBytes == 0xFFFFFFFFL) {
                        val eocdFileOffset = windowStartOffset + offset
                        return readZip64EndOfCentralDirectory(access, length, eocdFileOffset)
                            ?: EndOfCentralDirectory(Long.MAX_VALUE, Long.MAX_VALUE)
                    }
                    return EndOfCentralDirectory(entries, centralDirectoryBytes)
                }
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun readZip64EndOfCentralDirectory(
        access: RandomAccessFile,
        fileLength: Long,
        eocdFileOffset: Long,
    ): EndOfCentralDirectory? {
        val locatorOffset = eocdFileOffset - ZIP64_EOCD_LOCATOR_SIZE
        if (locatorOffset < 0L) return null
        val locator = ByteArray(ZIP64_EOCD_LOCATOR_SIZE)
        access.seek(locatorOffset)
        access.readFully(locator)
        if (readLittleEndianInt(locator, 0) != ZIP64_EOCD_LOCATOR_SIGNATURE) return null

        val zip64EocdOffset = readLittleEndianLong(locator, 8)
        if (zip64EocdOffset < 0L || zip64EocdOffset + ZIP64_EOCD_MIN_SIZE > fileLength) return null

        val record = ByteArray(ZIP64_EOCD_MIN_SIZE)
        access.seek(zip64EocdOffset)
        access.readFully(record)
        if (readLittleEndianInt(record, 0) != ZIP64_EOCD_SIGNATURE) return null

        val totalEntries = readLittleEndianLong(record, 32)
        val centralDirectoryBytes = readLittleEndianLong(record, 40)
        if (totalEntries < 0L || centralDirectoryBytes < 0L) return null
        return EndOfCentralDirectory(totalEntries, centralDirectoryBytes)
    }

    private fun readLittleEndianInt(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)

    private fun readLittleEndianLong(bytes: ByteArray, offset: Int): Long =
        (readLittleEndianInt(bytes, offset).toLong() and 0xFFFFFFFFL) or
            ((readLittleEndianInt(bytes, offset + 4).toLong() and 0xFFFFFFFFL) shl 32)

    private fun readLittleEndianShort(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)

    private fun createSecureSaxFactory(): SAXParserFactory =
        SAXParserFactory.newInstance().apply {
            isNamespaceAware = true
            runCatching { isXIncludeAware = false }
            runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        }

    private fun parseXml(
        input: InputStream,
        factory: SAXParserFactory,
        handler: DefaultHandler,
    ) {
        val reader = factory.newSAXParser().xmlReader
        reader.contentHandler = handler
        // Defense in depth: never resolve a system/public entity from a user-selected XLSX.
        reader.entityResolver = org.xml.sax.EntityResolver { _, _ ->
            InputSource(StringReader(""))
        }
        reader.parse(InputSource(input))
    }

    private class CountingLimitedInputStream(
        input: InputStream,
        private val maxBytes: Long,
    ) : FilterInputStream(input) {
        var bytesRead: Long = 0L
            private set

        private fun account(count: Int) {
            if (count <= 0) return
            bytesRead += count
            if (bytesRead > maxBytes) {
                throw IllegalArgumentException("XLSX XML entry exceeds safe size limit")
            }
        }

        override fun read(): Int = super.read().also { if (it >= 0) account(1) }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            super.read(buffer, offset, length).also(::account)
    }

    private val TITLE_HEADER_ALIASES =
        listOf(
            "Song Title",
            "Title",
            "Track Title",
            "Titre",
            "Titre du morceau",
            "Titre de la chanson",
            "Titel",
            "Titulo",
            "Titulo da musica",
            "Titulo de la cancion",
            "Brano",
        ).map(::normalizeHeader)

    private val ARTIST_HEADER_ALIASES =
        listOf(
            "Artist",
            "Artists",
            "Artiste",
            "Artistes",
            "Kunstler",
            "Künstler",
            "Artista",
            "Artistas",
        ).map(::normalizeHeader)

    private val LISTENING_TIME_HEADER_ALIASES =
        listOf(
            "Listening Time",
            "Temps d'écoute",
            "Durée d'écoute",
            "Écoute",
            "Hörzeit",
            "Wiedergabezeit",
            "Tiempo de escucha",
            "Tempo de reprodução",
            "Tempo di ascolto",
        ).map(::normalizeHeader)

    private val DATE_HEADER_ALIASES =
        listOf(
            "Date",
            "Date d'écoute",
            "Date de l'écoute",
            "Datum",
            "Fecha",
            "Data",
            "Data de reprodução",
        ).map(::normalizeHeader)

    private val ALBUM_HEADER_ALIASES =
        listOf(
            "Album Title",
            "Album",
            "Titre de l'album",
            "Albumtitel",
            "Titulo do album",
            "Titulo del album",
        ).map(::normalizeHeader)

    private val ISRC_HEADER_ALIASES =
        listOf(
            "ISRC",
            "Code ISRC",
        ).map(::normalizeHeader)
}
