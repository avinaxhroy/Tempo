package me.avinas.tempo.data.musicolet

import me.avinas.tempo.data.youtube.SeekableZipReader
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * The play-count databases Musicolet keeps alongside `DB_SONGS_LOG`.
 *
 * Musicolet does not store a timestamp per play. It stores a *count* per song per
 * period, in one SQLite file per period: `PCs_M_<year>.<month>` for months,
 * `PCs_W_<year>.<week>` for weeks and `PCs_Y_<year>` for years. Those period files
 * are what makes a dated reconstruction possible at all.
 */
internal enum class MusicoletPeriodKind { MONTH, WEEK, YEAR }

/** One decrypted `PCs_*` play-count database, plus the period it covers. */
internal data class MusicoletPeriodFile(
    val file: File,
    val kind: MusicoletPeriodKind,
    val year: Int,
    /** Month 1–12 or week number; null when the file name carries no bucket. */
    val bucket: Int?,
)

/** What a Musicolet backup (or a bare database file) yielded. */
internal data class MusicoletArchive(
    val songLog: File?,
    val periodFiles: List<MusicoletPeriodFile>,
    val entriesSeen: Int,
    val periodFilesSkipped: Int,
    val warnings: List<String> = emptyList(),
)

/**
 * Extracts the listening databases from a Musicolet backup.
 *
 * Musicolet writes a ZIP whose members are Blowfish-encrypted databases (see
 * [MusicoletCrypto]). A user may instead hand us a single member they already
 * pulled out of the ZIP — the `DB_SONGS_LOG` file on its own — so both shapes are
 * accepted and distinguished by content, not by extension.
 *
 * Entry names are never used to build a path. Only a strict allow-list of names is
 * written, and each is written to a name this class composes, so a hostile or
 * merely odd backup cannot escape the temporary directory.
 */
internal object MusicoletArchiveReader {
    /** `DB_SONGS_LOG` — the per-song totals, ratings and last-played times. */
    const val SONG_DB_NAME = "DB_SONGS_LOG"

    /** A backup carries one file per week/month/year; 10,000 covers decades of backups. */
    private const val MAX_ENTRIES = 10_000

    /** Per-member cap: a large library's song database is a few MB. */
    private const val MAX_MEMBER_BYTES = 256L * 1024 * 1024

    /** Total decompressed cap, so a zip bomb cannot fill the cache directory. */
    private const val MAX_TOTAL_BYTES = 1024L * 1024 * 1024

    /** Keep at least 64 MB free on disk before writing decrypted temp files. */
    private const val MIN_FREE_DISK_HEADROOM_BYTES = 64L * 1024 * 1024

    private val PERIOD_NAME = Regex("^PCs_([MWY])_(\\d{4})(?:\\.(\\d+))?$", RegexOption.IGNORE_CASE)

    /** `PCs_M_2026.6`, `PCs_W_2026.23`, `PCs_Y_2026`, `PCs_M_2019` (no bucket). */
    fun parsePeriodName(name: String): MusicoletPeriodFile? {
        val match = PERIOD_NAME.matchEntire(name.trim()) ?: return null
        val (code, year, bucket) = match.destructured
        return MusicoletPeriodFile(
            file = File(name),
            kind =
                when (code.uppercase(Locale.ROOT)) {
                    "M" -> MusicoletPeriodKind.MONTH
                    "W" -> MusicoletPeriodKind.WEEK
                    else -> MusicoletPeriodKind.YEAR
                },
            year = year.toIntOrNull() ?: return null,
            bucket = bucket.toIntOrNull(),
        )
    }

    /**
     * Reads a seekable local [file] into [workDir], skipping redundant weekly/yearly
     * period files before decrypting a single byte when the ZIP central directory is readable.
     */
    fun readFile(
        file: File,
        fileName: String,
        workDir: File,
        onProgress: ((processed: Int, total: Int) -> Unit)? = null,
    ): MusicoletArchive {
        workDir.mkdirs()
        tryReadSeekableZip(file, workDir, onProgress)?.let { return it }
        return FileInputStream(file).use { stream ->
            read(stream, fileName, workDir, onProgress)
        }
    }

    /**
     * Reads [stream] into [workDir], decrypting every listening database it holds.
     *
     * Shape (ZIP vs bare SQLite database) is decided by content magic bytes, not file
     * extension, so a `.zip`/`.backup` that is actually a bare database and a ZIP with
     * no extension both work.
     */
    fun read(
        stream: InputStream,
        fileName: String,
        workDir: File,
        onProgress: ((processed: Int, total: Int) -> Unit)? = null,
    ): MusicoletArchive {
        workDir.mkdirs()
        val buffered = BufferedInputStream(stream, 64 * 1024)
        buffered.mark(8)
        val magic = ByteArray(4)
        val read = readUpTo(buffered, magic)
        buffered.reset()
        return if (isZipMagic(magic, read)) {
            readZip(buffered, workDir, onProgress)
        } else {
            readBareDatabase(buffered, workDir)
        }
    }

    private fun tryReadSeekableZip(
        file: File,
        workDir: File,
        onProgress: ((processed: Int, total: Int) -> Unit)?,
    ): MusicoletArchive? {
        return try {
            FileInputStream(file).use { fis ->
                val channel = fis.channel
                val magicBuf = ByteBuffer.allocate(4)
                val read = channel.read(magicBuf, 0L)
                if (!isZipMagic(magicBuf.array(), read)) return null

                val reader = SeekableZipReader.open(channel) ?: return null
                val warnings = mutableListOf<String>()
                val nonDirEntries = reader.entries.filter { !it.isDirectory }
                val limitedEntries =
                    if (nonDirEntries.size > MAX_ENTRIES) {
                        warnings.add("Backup contains more than $MAX_ENTRIES entries; later entries were skipped.")
                        nonDirEntries.take(MAX_ENTRIES)
                    } else {
                        nonDirEntries
                    }

                // Pass 1: inventory entries before decrypting anything so multi-year backups
                // skip hundreds of redundant weekly/yearly databases without touching them.
                val songCandidates = mutableListOf<SeekableZipReader.Entry>()
                val periodCandidates = mutableListOf<Pair<SeekableZipReader.Entry, MusicoletPeriodFile>>()

                for (entry in limitedEntries) {
                    if (isIgnoredMetadataEntry(entry.name)) continue
                    val baseName = baseNameOf(entry.name)
                    if (baseName.equals(SONG_DB_NAME, ignoreCase = true)) {
                        songCandidates.add(entry)
                    } else {
                        val period = parsePeriodName(baseName)
                        if (period != null) {
                            periodCandidates.add(entry to period)
                        }
                    }
                }

                // Prefer shallowest path (ZIP root over nested copy), then largest entry.
                val orderedSongCandidates =
                    songCandidates.sortedWith(
                        compareBy<SeekableZipReader.Entry> { pathDepth(it.name) }
                            .thenByDescending { it.uncompressedSize },
                    )

                // Determine which years already have monthly/yearly coverage so we can skip
                // hundreds of weekly files (and full-12-month redundant yearly files) up front.
                val monthsByYear = HashMap<Int, HashSet<Int>>()
                val yearsWithYearFile = HashSet<Int>()
                for ((_, period) in periodCandidates) {
                    when {
                        period.kind == MusicoletPeriodKind.MONTH && period.bucket != null && period.bucket in 1..12 ->
                            monthsByYear.getOrPut(period.year) { HashSet() }.add(period.bucket)

                        period.kind == MusicoletPeriodKind.YEAR ||
                            (period.kind == MusicoletPeriodKind.MONTH && period.bucket == null) ->
                            yearsWithYearFile.add(period.year)
                    }
                }

                val selectedPeriods =
                    periodCandidates.filter { (_, period) ->
                        when (period.kind) {
                            MusicoletPeriodKind.MONTH -> true
                            MusicoletPeriodKind.YEAR -> (monthsByYear[period.year]?.size ?: 0) < 12
                            MusicoletPeriodKind.WEEK ->
                                period.year !in monthsByYear && period.year !in yearsWithYearFile
                        }
                    }

                var songLog: File? = null
                val periods = mutableListOf<MusicoletPeriodFile>()
                var skipped = 0
                var totalBytes = 0L
                var uniqueIndex = 0
                val totalWork = (if (orderedSongCandidates.isNotEmpty()) 1 else 0) + selectedPeriods.size
                var doneWork = 0

                for (entry in orderedSongCandidates) {
                    if (!hasDiskHeadroom(workDir)) {
                        warnings.add("Low storage space while extracting backup.")
                        break
                    }
                    val remaining = MAX_TOTAL_BYTES - totalBytes
                    if (remaining <= 0L) {
                        warnings.add("Backup exceeded the maximum decompressed size limit.")
                        break
                    }
                    val target = File(workDir, SONG_DB_NAME)
                    val written =
                        try {
                            reader.openEntry(entry).use { entryIn ->
                                MusicoletCrypto.decryptSqliteToFile(
                                    entryIn,
                                    target,
                                    minOf(MAX_MEMBER_BYTES, remaining),
                                )
                            }
                        } catch (_: Exception) {
                            target.delete()
                            null
                        }
                    if (written != null) {
                        totalBytes += written
                        songLog = target
                        break
                    } else {
                        skipped++
                    }
                }
                if (orderedSongCandidates.isNotEmpty()) {
                    doneWork++
                    onProgress?.invoke(doneWork, totalWork)
                }

                for ((entry, period) in selectedPeriods) {
                    if (!hasDiskHeadroom(workDir)) {
                        warnings.add("Low storage space while extracting backup; some months were skipped.")
                        break
                    }
                    val remaining = MAX_TOTAL_BYTES - totalBytes
                    if (remaining <= 0L) {
                        warnings.add("Backup exceeded the maximum decompressed size limit; some months were skipped.")
                        break
                    }
                    val safeName = "${periodFileName(period)}_${uniqueIndex++}.db"
                    val target = File(workDir, safeName)
                    val written =
                        try {
                            reader.openEntry(entry).use { entryIn ->
                                MusicoletCrypto.decryptSqliteToFile(
                                    entryIn,
                                    target,
                                    minOf(MAX_MEMBER_BYTES, remaining),
                                )
                            }
                        } catch (_: Exception) {
                            target.delete()
                            null
                        }
                    if (written != null) {
                        totalBytes += written
                        periods.add(period.copy(file = target))
                    } else {
                        skipped++
                    }
                    doneWork++
                    onProgress?.invoke(doneWork, totalWork)
                }

                MusicoletArchive(
                    songLog = songLog,
                    periodFiles = periods,
                    entriesSeen = limitedEntries.size,
                    periodFilesSkipped = skipped,
                    warnings = warnings,
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun readBareDatabase(
        stream: InputStream,
        workDir: File,
    ): MusicoletArchive {
        if (!hasDiskHeadroom(workDir)) {
            return MusicoletArchive(
                songLog = null,
                periodFiles = emptyList(),
                entriesSeen = 0,
                periodFilesSkipped = 0,
                warnings = listOf("Not enough free storage space to read this database."),
            )
        }
        val target = File(workDir, SONG_DB_NAME)
        val written = MusicoletCrypto.decryptSqliteToFile(stream, target, MAX_MEMBER_BYTES)
        if (written == null) {
            target.delete()
            return MusicoletArchive(null, emptyList(), 1, 0)
        }
        return MusicoletArchive(
            songLog = target,
            periodFiles = emptyList(),
            entriesSeen = 1,
            periodFilesSkipped = 0,
        )
    }

    private fun readZip(
        stream: InputStream,
        workDir: File,
        onProgress: ((processed: Int, total: Int) -> Unit)?,
    ): MusicoletArchive {
        var songLog: File? = null
        var songLogDepth = Int.MAX_VALUE
        val periods = mutableListOf<MusicoletPeriodFile>()
        val warnings = mutableListOf<String>()
        var entriesSeen = 0
        var skipped = 0
        var totalBytes = 0L
        var uniqueIndex = 0

        ZipInputStream(stream).use { zip ->
            while (true) {
                val entry =
                    try {
                        zip.nextEntry
                    } catch (_: Exception) {
                        warnings.add("Some entries in the backup ZIP could not be read.")
                        break
                    } ?: break

                if (entry.isDirectory) {
                    runCatching { zip.closeEntry() }
                    continue
                }
                entriesSeen++
                if (entriesSeen > MAX_ENTRIES) {
                    warnings.add("Backup contains more than $MAX_ENTRIES entries; later entries were skipped.")
                    runCatching { zip.closeEntry() }
                    break
                }

                if (isIgnoredMetadataEntry(entry.name)) {
                    runCatching { zip.closeEntry() }
                    continue
                }

                // Only the base name matters: Musicolet writes at the ZIP root, but a
                // user-rezipped backup may nest the members.
                val baseName = baseNameOf(entry.name)
                val period = parsePeriodName(baseName)
                val isSongLog = baseName.equals(SONG_DB_NAME, ignoreCase = true)
                if (!isSongLog && period == null) {
                    runCatching { zip.closeEntry() }
                    continue
                }

                if (!hasDiskHeadroom(workDir)) {
                    warnings.add("Low storage space while extracting backup.")
                    runCatching { zip.closeEntry() }
                    break
                }

                val remaining = MAX_TOTAL_BYTES - totalBytes
                if (remaining <= 0L) {
                    warnings.add("Backup exceeded the maximum decompressed size limit.")
                    runCatching { zip.closeEntry() }
                    break
                }

                val limit = minOf(MAX_MEMBER_BYTES, remaining)
                if (isSongLog) {
                    val depth = pathDepth(entry.name)
                    if (songLog != null && depth > songLogDepth) {
                        runCatching { zip.closeEntry() }
                        continue
                    }
                    val tempTarget = File(workDir, "${SONG_DB_NAME}_${uniqueIndex++}.db")
                    val written =
                        try {
                            MusicoletCrypto.decryptSqliteToFile(NonClosingInputStream(zip), tempTarget, limit)
                        } catch (_: Exception) {
                            tempTarget.delete()
                            null
                        }
                    if (written != null) {
                        totalBytes += written
                        val finalTarget = File(workDir, SONG_DB_NAME)
                        if (finalTarget.exists()) finalTarget.delete()
                        if (tempTarget.renameTo(finalTarget)) {
                            songLog = finalTarget
                        } else {
                            songLog = tempTarget
                        }
                        songLogDepth = depth
                    } else {
                        tempTarget.delete()
                        skipped++
                    }
                } else if (period != null) {
                    // The written name is composed from the parsed period plus a unique suffix
                    // so duplicate period entries in one ZIP never overwrite each other and
                    // hostile entry names can never escape workDir.
                    val safeName = "${periodFileName(period)}_${uniqueIndex++}.db"
                    val target = File(workDir, safeName)
                    val written =
                        try {
                            MusicoletCrypto.decryptSqliteToFile(NonClosingInputStream(zip), target, limit)
                        } catch (_: Exception) {
                            target.delete()
                            null
                        }
                    if (written != null) {
                        totalBytes += written
                        periods.add(period.copy(file = target))
                    } else {
                        target.delete()
                        skipped++
                    }
                }
                runCatching { zip.closeEntry() }
                onProgress?.invoke(periods.size + if (songLog != null) 1 else 0, 0)
            }
        }

        return MusicoletArchive(
            songLog = songLog,
            periodFiles = periods,
            entriesSeen = entriesSeen,
            periodFilesSkipped = skipped,
            warnings = warnings,
        )
    }

    private fun isZipMagic(
        magic: ByteArray,
        len: Int,
    ): Boolean =
        len >= 4 &&
            magic[0] == 0x50.toByte() &&
            magic[1] == 0x4B.toByte() &&
            (
                (magic[2] == 0x03.toByte() && magic[3] == 0x04.toByte()) ||
                    (magic[2] == 0x05.toByte() && magic[3] == 0x06.toByte()) ||
                    (magic[2] == 0x07.toByte() && magic[3] == 0x08.toByte())
            )

    private fun isIgnoredMetadataEntry(name: String): Boolean {
        val normalized = name.replace('\\', '/').lowercase(Locale.ROOT)
        if (normalized.contains("__macosx/")) return true
        val base = normalized.substringAfterLast('/')
        return base.startsWith("._")
    }

    private fun baseNameOf(name: String): String =
        name.substringAfterLast('/').substringAfterLast('\\')

    private fun pathDepth(name: String): Int =
        name.replace('\\', '/').trim('/').count { it == '/' }

    private fun hasDiskHeadroom(dir: File): Boolean {
        val usable = dir.usableSpace
        return usable <= 0L || usable >= MIN_FREE_DISK_HEADROOM_BYTES
    }

    private fun periodFileName(period: MusicoletPeriodFile): String {
        val code =
            when (period.kind) {
                MusicoletPeriodKind.MONTH -> "M"
                MusicoletPeriodKind.WEEK -> "W"
                MusicoletPeriodKind.YEAR -> "Y"
            }
        val bucket = period.bucket?.let { ".$it" } ?: ""
        return "PCs_${code}_${period.year}$bucket"
    }

    private fun readUpTo(
        stream: InputStream,
        buf: ByteArray,
    ): Int {
        var total = 0
        while (total < buf.size) {
            val n = stream.read(buf, total, buf.size - total)
            if (n < 0) break
            total += n
        }
        return total
    }

    private class NonClosingInputStream(
        private val delegate: InputStream,
    ) : InputStream() {
        override fun read(): Int = delegate.read()

        override fun read(
            b: ByteArray,
            off: Int,
            len: Int,
        ): Int = delegate.read(b, off, len)

        override fun close() {
            // ZipInputStream lifecycle is owned by caller.
        }
    }
}
