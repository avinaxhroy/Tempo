package me.avinas.tempo.data.musicolet

import me.avinas.tempo.utils.ArtistParser
import java.util.Locale

/** A song as Musicolet recorded it. Path keys are dropped once the join is done. */
internal data class MusicoletSong(
    val title: String,
    val artist: String,
    val album: String?,
    val durationMs: Long?,
    val totalPlays: Long,
    val lastPlayedMs: Long?,
    val dateAddedMs: Long? = null,
)

/** Plays Musicolet counted for one song in one period. */
internal data class MusicoletPeriodPlays(
    val songIndex: Int,
    val kind: MusicoletPeriodKind,
    val year: Int,
    val bucket: Int?,
    val plays: Long,
)

/** Everything a decrypted backup contributes to an import. */
internal data class MusicoletParsedBackup(
    val songs: List<MusicoletSong>,
    val periodPlays: List<MusicoletPeriodPlays>,
    val periodFilesRead: Int,
    /** Plays whose song is no longer in `DB_SONGS_LOG`; counted, never guessed at. */
    val unmatchedPeriodPlays: Long,
    val warnings: List<String>,
)

/**
 * Turns a decrypted Musicolet backup into songs and per-period play counts.
 *
 * The two halves of the data live in different files and are joined on the audio
 * file path: `DB_SONGS_LOG.TABLE_SONGS` carries `COL_LOGPATH`/`COL_PATH` along with
 * the lifetime count and the last-played time, while each `PCs_*` database carries
 * `COL_PATH` (or `COL_LOGPATH`) -> `COL_NUM_PLAYED` for one period. A play in a period
 * file whose path is no longer in `DB_SONGS_LOG` (the song was deleted from the device)
 * cannot be attributed to a track and is counted, not guessed at.
 */
internal class MusicoletBackupParser(
    private val opener: MusicoletTableOpener,
) {
    fun parse(
        archive: MusicoletArchive,
        maxSongs: Int = Int.MAX_VALUE,
        deletePeriodFilesAfterRead: Boolean = false,
        onPeriodFileRead: ((read: Int, total: Int) -> Unit)? = null,
    ): MusicoletParsedBackup {
        val warnings = mutableListOf<String>()
        archive.warnings.forEach { if (it !in warnings) warnings.add(it) }

        val songLog = archive.songLog
        if (songLog == null) {
            warnings.add(
                "No $SONG_DB_NAME database found. In Musicolet, use Settings → " +
                    "Backup and restore → Backup now, then import the ZIP it creates.",
            )
            return MusicoletParsedBackup(
                songs = emptyList(),
                periodPlays = emptyList(),
                periodFilesRead = 0,
                unmatchedPeriodPlays = 0,
                warnings = warnings,
            )
        }

        var totalColumnPresent = false
        var pathColumnPresent = false
        var sawAnyRow = false

        // Exact path -> song index, plus case-folded fallback for FAT32/exFAT SD cards.
        // The first song claiming a path wins; duplicate paths are a Musicolet quirk.
        val pathIndex = HashMap<String, Int>()
        val lowerPathIndex = HashMap<String, Int>()
        val songs = ArrayList<MusicoletSong>()
        var hitSongCap = false

        val songSchema =
            opener.streamTable(
                dbFile = songLog,
                preferredTableNames = listOf(TABLE_SONGS),
                requiredAnyColumns = setOf(COL_TITLE, COL_PATH, COL_LOGPATH),
                requestedColumns = SONG_COLUMNS,
                onSchema = { schema ->
                    totalColumnPresent = schema.has(COL_NUM_PLAYED)
                    pathColumnPresent = schema.has(COL_LOGPATH) || schema.has(COL_PATH)
                    true
                },
                onRow = { row ->
                    sawAnyRow = true
                    if (songs.size >= maxSongs) {
                        hitSongCap = true
                        return@streamTable
                    }
                    val title = row.string(COL_TITLE)?.trim()
                    if (title.isNullOrEmpty()) return@streamTable
                    val artist = primaryArtist(row.string(COL_ARTIST))

                    val index = songs.size
                    songs.add(
                        MusicoletSong(
                            title = title,
                            artist = artist,
                            album = row.string(COL_ALBUM)?.trim()?.takeIf { it.isNotEmpty() },
                            durationMs = row.long(COL_DURATION)?.takeIf { it > 0 },
                            totalPlays = row.long(COL_NUM_PLAYED)?.coerceAtLeast(0) ?: 0L,
                            lastPlayedMs = normalizeTimestamp(row.long(COL_LAST_PLAYED)),
                            dateAddedMs = normalizeTimestamp(row.long(COL_DATE_ADDED)),
                        ),
                    )
                    if (pathColumnPresent) {
                        for (column in PATH_COLUMNS) {
                            val raw = row.string(column) ?: continue
                            for (key in pathKeys(raw)) {
                                pathIndex.putIfAbsent(key, index)
                                lowerPathIndex.putIfAbsent(key.lowercase(Locale.ROOT), index)
                            }
                        }
                    }
                },
            )

        if (songSchema == null) {
            warnings.add("$SONG_DB_NAME could not be read.")
            return MusicoletParsedBackup(
                songs = emptyList(),
                periodPlays = emptyList(),
                periodFilesRead = 0,
                unmatchedPeriodPlays = 0,
                warnings = warnings,
            )
        }
        if (!sawAnyRow) {
            warnings.add("$SONG_DB_NAME contains no songs yet.")
            return MusicoletParsedBackup(
                songs = emptyList(),
                periodPlays = emptyList(),
                periodFilesRead = 0,
                unmatchedPeriodPlays = 0,
                warnings = warnings,
            )
        }
        if (hitSongCap) {
            warnings.add("Stopped reading songs after $maxSongs entries.")
        }
        if (!totalColumnPresent) {
            warnings.add("Play totals were read from the period files only.")
        }
        if (!pathColumnPresent) {
            warnings.add(
                "This database has no file paths, so per-month play counts could not be " +
                    "matched to songs; only each song's last-played time was used.",
            )
        }

        // Packed (songIndex, periodCode) -> plays to avoid millions of boxed PeriodKey objects.
        // Duplicate period members inside one backup are summed rather than overwriting each other.
        val merged = LinkedHashMap<Long, Long>()
        var periodFilesRead = 0
        var unmatchedPlays = 0L
        val totalPeriodFiles = archive.periodFiles.size

        for ((fileIdx, periodFile) in archive.periodFiles.withIndex()) {
            val packedPeriod = packPeriod(periodFile.kind, periodFile.year, periodFile.bucket)
            if (packedPeriod >= 0L && pathColumnPresent) {
                var periodHasPath = false
                var periodHasLogPath = false
                var validPeriodTable = false

                opener.streamTable(
                    dbFile = periodFile.file,
                    preferredTableNames = listOf(TABLE_PLAY_COUNTS),
                    requiredAnyColumns = setOf(COL_NUM_PLAYED, COL_PATH, COL_LOGPATH),
                    requestedColumns = PERIOD_COLUMNS,
                    onSchema = { schema ->
                        periodHasPath = schema.has(COL_PATH)
                        periodHasLogPath = schema.has(COL_LOGPATH)
                        validPeriodTable = (periodHasPath || periodHasLogPath) && schema.has(COL_NUM_PLAYED)
                        if (validPeriodTable) periodFilesRead++
                        validPeriodTable
                    },
                    onRow = { row ->
                        val plays = row.long(COL_NUM_PLAYED) ?: 0L
                        if (plays <= 0) return@streamTable
                        val rawPath =
                            (if (periodHasPath) row.string(COL_PATH) else null)
                                ?: (if (periodHasLogPath) row.string(COL_LOGPATH) else null)
                                ?: return@streamTable

                        val keys = pathKeys(rawPath)
                        val songIndex =
                            keys.firstNotNullOfOrNull { pathIndex[it] }
                                ?: keys.firstNotNullOfOrNull { lowerPathIndex[it.lowercase(Locale.ROOT)] }
                        if (songIndex == null) {
                            unmatchedPlays += plays
                            return@streamTable
                        }
                        val key = (songIndex.toLong() shl 32) or (packedPeriod and 0xFFFF_FFFFL)
                        merged[key] = (merged[key] ?: 0L) + plays
                    },
                )
            }

            if (deletePeriodFilesAfterRead) {
                runCatching { periodFile.file.delete() }
            }
            onPeriodFileRead?.invoke(fileIdx + 1, totalPeriodFiles)
        }

        val periodPlays = ArrayList<MusicoletPeriodPlays>(merged.size)
        for ((packedKey, plays) in merged) {
            val songIndex = (packedKey ushr 32).toInt()
            val packedPeriod = (packedKey and 0xFFFF_FFFFL).toInt()
            val kind = unpackKind(packedPeriod)
            val year = unpackYear(packedPeriod)
            val bucket = unpackBucket(packedPeriod)
            periodPlays.add(MusicoletPeriodPlays(songIndex, kind, year, bucket, plays))
        }

        // A database without a lifetime column still knows how many plays each period
        // held, so the total is the sum of what it does know.
        val resolvedSongs =
            if (totalColumnPresent) {
                songs
            } else {
                val totals = LongArray(songs.size)
                for (play in periodPlays) totals[play.songIndex] += play.plays
                songs.mapIndexed { index, song -> song.copy(totalPlays = totals[index]) }
            }

        return MusicoletParsedBackup(
            songs = resolvedSongs,
            periodPlays = periodPlays,
            periodFilesRead = periodFilesRead,
            unmatchedPeriodPlays = unmatchedPlays,
            warnings = warnings,
        )
    }

    companion object {
        const val SONG_DB_NAME = MusicoletArchiveReader.SONG_DB_NAME
        const val TABLE_SONGS = "TABLE_SONGS"
        const val TABLE_PLAY_COUNTS = "PLAY_COUNTS"

        // Documented Musicolet column names.
        const val COL_TITLE = "COL_TITLE"
        const val COL_ARTIST = "COL_ARTIST"
        const val COL_ALBUM = "COL_ALBUM"
        const val COL_DURATION = "COL_DURATION"
        const val COL_NUM_PLAYED = "COL_NUM_PLAYED"
        const val COL_LAST_PLAYED = "COL_LAST_PLAYED"
        const val COL_DATE_ADDED = "COL_DATE_ADDED"
        const val COL_LOGPATH = "COL_LOGPATH"
        const val COL_PATH = "COL_PATH"

        private val SONG_COLUMNS =
            listOf(
                COL_TITLE,
                COL_ARTIST,
                COL_ALBUM,
                COL_DURATION,
                COL_NUM_PLAYED,
                COL_LAST_PLAYED,
                COL_DATE_ADDED,
                COL_LOGPATH,
                COL_PATH,
            )
        private val PATH_COLUMNS = listOf(COL_LOGPATH, COL_PATH)
        private val PERIOD_COLUMNS = listOf(COL_PATH, COL_LOGPATH, COL_NUM_PLAYED)

        /** `Storage/primary/...` and `Storage/<UUID>/...` are Musicolet's internal volume forms. */
        private const val INTERNAL_STORAGE_ROOT = "Storage/"
        private const val PRIMARY_VOLUME = "primary"
        private const val PRIMARY_STORAGE_PREFIX = "/storage/emulated/0/"

        private val PRIMARY_ALIASES =
            listOf(
                "/storage/self/primary/",
                "/sdcard/",
                "/mnt/sdcard/",
                "/storage/sdcard0/",
                "storage/emulated/0/",
            )

        private val DUPLICATE_SLASHES = Regex("/+")

        /**
         * Musicolet 6+ stores multiple artists slash-separated in one field
         * (`COL_ARTIST`), the same convention its own UI splits on. Use Tempo's
         * [ArtistParser] so known slash bands like `AC/DC` stay intact while true
         * multi-artist credits resolve to their primary artist.
         */
        fun primaryArtist(raw: String?): String {
            val value = raw?.trim().orEmpty()
            if (value.isEmpty()) return UNKNOWN_ARTIST
            val parsed = ArtistParser.parse(value).primaryArtist.trim()
            return parsed.ifEmpty { UNKNOWN_ARTIST }
        }

        const val UNKNOWN_ARTIST = "Unknown Artist"

        /**
         * Every canonical key a stored path may be looked up under, so a period row joins
         * its song across internal storage (`Storage/primary/` <-> `/storage/emulated/0/`),
         * external SD cards (`Storage/<UUID>/` <-> `/storage/<UUID>/`), and legacy Android
         * mount aliases (`/sdcard/`, `/storage/self/primary/`).
         */
        fun pathKeys(raw: String): List<String> {
            val collapsed = raw.trim().replace('\\', '/').replace(DUPLICATE_SLASHES, "/")
            if (collapsed.isEmpty()) return emptyList()

            val keys = LinkedHashSet<String>(4)
            keys.add(collapsed)

            // Handle both `Storage/<vol>/...` and `/Storage/<vol>/...`.
            val withoutLeadingSlash = collapsed.removePrefix("/")
            if (withoutLeadingSlash.startsWith(INTERNAL_STORAGE_ROOT, ignoreCase = true)) {
                val afterStorage = withoutLeadingSlash.substring(INTERNAL_STORAGE_ROOT.length)
                val slashIdx = afterStorage.indexOf('/')
                if (slashIdx > 0) {
                    val volume = afterStorage.substring(0, slashIdx)
                    val relative = afterStorage.substring(slashIdx + 1)
                    if (volume.equals(PRIMARY_VOLUME, ignoreCase = true)) {
                        keys.add(PRIMARY_STORAGE_PREFIX + relative)
                    } else {
                        keys.add("/storage/$volume/$relative")
                    }
                    keys.add("Storage/$volume/$relative")
                }
            } else if (collapsed.startsWith(PRIMARY_STORAGE_PREFIX, ignoreCase = true)) {
                val relative = collapsed.substring(PRIMARY_STORAGE_PREFIX.length)
                keys.add("Storage/$PRIMARY_VOLUME/$relative")
            } else if (collapsed.startsWith("/storage/", ignoreCase = true)) {
                val afterStorage = collapsed.substring("/storage/".length)
                val slashIdx = afterStorage.indexOf('/')
                if (slashIdx > 0) {
                    val volume = afterStorage.substring(0, slashIdx)
                    if (!volume.equals("emulated", ignoreCase = true) && !volume.equals("self", ignoreCase = true)) {
                        val relative = afterStorage.substring(slashIdx + 1)
                        keys.add("Storage/$volume/$relative")
                    }
                }
            }

            for (alias in PRIMARY_ALIASES) {
                if (collapsed.startsWith(alias, ignoreCase = true)) {
                    val relative = collapsed.substring(alias.length)
                    keys.add(PRIMARY_STORAGE_PREFIX + relative)
                    keys.add("Storage/$PRIMARY_VOLUME/$relative")
                }
            }

            return keys.toList()
        }

        /**
         * Last-played and date-added are milliseconds since the epoch, but a value small
         * enough to be seconds is scaled rather than silently read as 1970. Values that
         * are zero, negative or absurd are treated as "no timestamp".
         */
        fun normalizeTimestamp(raw: Long?): Long? {
            val value = raw ?: return null
            if (value <= 0) return null
            val millis = if (value < SECONDS_UPPER_BOUND) value * 1000 else value
            return millis.takeIf { it in MIN_PLAUSIBLE_MS..MAX_PLAUSIBLE_MS }
        }

        private const val BUCKET_NULL = 0x7FF

        private fun packPeriod(
            kind: MusicoletPeriodKind,
            year: Int,
            bucket: Int?,
        ): Long {
            if (year !in 0..9999) return -1L
            val kindBits =
                when (kind) {
                    MusicoletPeriodKind.MONTH -> 0
                    MusicoletPeriodKind.YEAR -> 1
                    MusicoletPeriodKind.WEEK -> 2
                }
            val bucketBits =
                if (bucket == null) {
                    BUCKET_NULL
                } else if (bucket in 0 until BUCKET_NULL) {
                    bucket
                } else {
                    return -1L
                }
            return ((kindBits.toLong() shl 25) or (year.toLong() shl 11) or bucketBits.toLong())
        }

        private fun unpackKind(packed: Int): MusicoletPeriodKind =
            when ((packed ushr 25) and 0x3) {
                0 -> MusicoletPeriodKind.MONTH
                1 -> MusicoletPeriodKind.YEAR
                else -> MusicoletPeriodKind.WEEK
            }

        private fun unpackYear(packed: Int): Int = (packed ushr 11) and 0x3FFF

        private fun unpackBucket(packed: Int): Int? {
            val b = packed and BUCKET_NULL
            return if (b == BUCKET_NULL) null else b
        }

        /** Anything below this is seconds, not milliseconds (1973-03-03 in ms). */
        private const val SECONDS_UPPER_BOUND = 100_000_000_000L

        /** Musicolet shipped well after this; earlier stamps are corrupt. */
        private const val MIN_PLAUSIBLE_MS = 1_262_304_000_000L // 2010-01-01

        /** A stamp far past today is a broken clock, not listening. */
        private const val MAX_PLAUSIBLE_MS = 4_102_444_800_000L // 2100-01-01
    }
}
