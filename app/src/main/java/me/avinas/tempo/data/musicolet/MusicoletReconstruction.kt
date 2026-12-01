package me.avinas.tempo.data.musicolet

import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.WeekFields
import java.util.Locale

/**
 * Decides which plays to create from a parsed Musicolet backup, and when.
 *
 * Musicolet's coverage is layered, and the layers overlap: a month's plays are also
 * inside that month's year, and inside each of its weeks. Summing every file would
 * multiply the listener's history, so exactly one layer is used as the source of
 * truth per song:
 *
 *  1. **Months** (`PCs_M_<year>.<month>`) — the finest granularity that never
 *     overlaps, and therefore the spine of the reconstruction.
 *  2. **Years** (`PCs_Y_<year>`, and `PCs_M_<year>` with no month in its name) — used
 *     only for years that have no monthly file at all.
 *  3. **Weeks** (`PCs_W_<year>.<week>`) — used only for a song that has neither
 *     month nor year coverage, so a backup holding nothing else still imports.
 *
 * `COL_LAST_PLAYED` is the one exact timestamp Musicolet stores, and it is treated as
 * one: when the song's newest period already covers that moment, that period's plays
 * are bounded at `COL_LAST_PLAYED` and its final estimate is replaced by the real time,
 * and no play is added; when it does not (a play since the last period file was
 * written), it is added as a play of its own. `COL_NUM_PLAYED` counts plays from before
 * Musicolet began keeping period files; those are reported as [Plan.undatedPlays] and
 * only placed when the caller asks for them.
 */
internal object MusicoletReconstruction {
    /** Ceiling on created events across an import; supports 10+ years of heavy listening. */
    const val MAX_TOTAL_EVENTS = 2_500_000

    private const val UNDATED_FALLBACK_SPAN_MS = 30L * 24L * 3_600_000L

    data class Options(
        /**
         * When true, plays Musicolet counted but never dated are placed in the song's
         * earliest known period (or between `COL_DATE_ADDED` and `COL_LAST_PLAYED` when
         * no period files exist) so lifetime totals match Musicolet. When false they are
         * left out of the timeline and only reported.
         */
        val includeUndatedPlays: Boolean = false,
    )

    /** Reconstructed plays inside one period bucket, used for per-bucket reconciliation. */
    data class BucketPlays(
        val window: MusicoletPlaySynthesizer.Bucket,
        val timestamps: LongArray,
    )

    /** Every play to create for one song, ascending. */
    data class SongPlays(
        val songIndex: Int,
        val timestamps: List<Long>,
    )

    /** Streamed reconstruction payload for one song, discarded immediately after DB write. */
    data class StreamedSongPlays(
        val songIndex: Int,
        val song: MusicoletSong,
        val buckets: List<BucketPlays>,
        val timestamps: LongArray,
    )

    /** Aggregate counters emitted after streaming all songs. */
    data class Summary(
        val songsWithPlays: Int,
        val totalPlays: Long,
        val datedPlays: Long,
        val undatedPlays: Long,
        val anchoredUndatedPlays: Long,
        val droppedPlays: Long,
        val lastPlayedAnchors: Long,
        val truncated: Boolean,
    )

    data class Plan(
        val songPlays: List<SongPlays>,
        /** Plays placed from period files. */
        val datedPlays: Long,
        /** Plays Musicolet counted but never dated (before its oldest period file). */
        val undatedPlays: Long,
        /** How many of [undatedPlays] were placed anyway, by anchoring them. */
        val anchoredUndatedPlays: Long,
        /** Plays that could not be placed without colliding or landing in the future. */
        val droppedPlays: Long,
        /** Plays added from an exact `COL_LAST_PLAYED` outside the reconstructed periods. */
        val lastPlayedAnchors: Long,
        /** True when [MAX_TOTAL_EVENTS] was reached and later songs were skipped. */
        val truncated: Boolean,
    ) {
        val totalPlays: Long get() = songPlays.sumOf { it.timestamps.size.toLong() }
    }

    /**
     * Computes a deterministic upper-bound instant derived from the backup itself
     * (`max(COL_LAST_PLAYED)` clamped to `<= fallbackNowMs`), so re-importing the same
     * backup minutes or months later yields identical timestamps for in-progress periods.
     */
    fun deriveBackupSnapshotMs(
        songs: List<MusicoletSong>,
        fallbackNowMs: Long,
    ): Long {
        var maxLastPlayed = 0L
        for (song in songs) {
            val lp = song.lastPlayedMs ?: continue
            if (lp in (maxLastPlayed + 1)..fallbackNowMs) {
                maxLastPlayed = lp
            }
        }
        return if (maxLastPlayed > 0L) maxLastPlayed else fallbackNowMs
    }

    /**
     * Merges duplicate `(title, artist)` rows (e.g., moved files or MP3 + FLAC copies in
     * one library) before timeline synthesis so both copies combine play counts instead
     * of generating identical timestamps that collapse during DB dedup.
     */
    fun mergeDuplicateSongs(
        backup: MusicoletParsedBackup,
        combinePlaysByMax: Boolean = false,
    ): MusicoletParsedBackup {
        if (backup.songs.size <= 1) return backup

        val byKey = LinkedHashMap<String, Int>(backup.songs.size)
        val mergedSongs = ArrayList<MusicoletSong>(backup.songs.size)
        val remap = IntArray(backup.songs.size)
        var anyMerged = false

        for (i in backup.songs.indices) {
            val song = backup.songs[i]
            val key = "${song.title.trim().lowercase(Locale.ROOT)}\u0000${song.artist.trim().lowercase(Locale.ROOT)}"
            val existingIdx = byKey[key]
            if (existingIdx == null) {
                val newIdx = mergedSongs.size
                byKey[key] = newIdx
                mergedSongs.add(song)
                remap[i] = newIdx
            } else {
                anyMerged = true
                remap[i] = existingIdx
                val prev = mergedSongs[existingIdx]
                mergedSongs[existingIdx] =
                    prev.copy(
                        album = prev.album ?: song.album,
                        durationMs = prev.durationMs ?: song.durationMs,
                        totalPlays =
                            if (combinePlaysByMax) {
                                maxOf(prev.totalPlays, song.totalPlays)
                            } else {
                                prev.totalPlays + song.totalPlays
                            },
                        lastPlayedMs =
                            when {
                                prev.lastPlayedMs == null -> song.lastPlayedMs
                                song.lastPlayedMs == null -> prev.lastPlayedMs
                                else -> maxOf(prev.lastPlayedMs, song.lastPlayedMs)
                            },
                        dateAddedMs =
                            when {
                                prev.dateAddedMs == null -> song.dateAddedMs
                                song.dateAddedMs == null -> prev.dateAddedMs
                                else -> minOf(prev.dateAddedMs, song.dateAddedMs)
                            },
                    )
            }
        }

        if (!anyMerged) return backup

        data class MergedPeriodKey(
            val songIndex: Int,
            val kind: MusicoletPeriodKind,
            val year: Int,
            val bucket: Int?,
        )
        val mergedPeriods = LinkedHashMap<MergedPeriodKey, Long>(backup.periodPlays.size)
        for (p in backup.periodPlays) {
            val targetIdx = remap[p.songIndex]
            val key = MergedPeriodKey(targetIdx, p.kind, p.year, p.bucket)
            val prev = mergedPeriods[key]
            mergedPeriods[key] =
                when {
                    prev == null -> p.plays
                    combinePlaysByMax -> maxOf(prev, p.plays)
                    else -> prev + p.plays
                }
        }

        return backup.copy(
            songs = mergedSongs,
            periodPlays =
                mergedPeriods.map { (k, plays) ->
                    MusicoletPeriodPlays(k.songIndex, k.kind, k.year, k.bucket, plays)
                },
        )
    }

    /** Materialized plan used by tests and small callers; delegates to [streamPlan]. */
    fun plan(
        backup: MusicoletParsedBackup,
        options: Options,
        nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        maxTotalEvents: Int = MAX_TOTAL_EVENTS,
    ): Plan {
        val songPlays = ArrayList<SongPlays>(backup.songs.size)
        val summary =
            streamPlan(
                backup = backup,
                options = options,
                nowMs = nowMs,
                zone = zone,
                maxTotalEvents = maxTotalEvents,
            ) { streamed ->
                songPlays.add(SongPlays(streamed.songIndex, streamed.timestamps.toList()))
            }
        return Plan(
            songPlays = songPlays,
            datedPlays = summary.datedPlays,
            undatedPlays = summary.undatedPlays,
            anchoredUndatedPlays = summary.anchoredUndatedPlays,
            droppedPlays = summary.droppedPlays,
            lastPlayedAnchors = summary.lastPlayedAnchors,
            truncated = summary.truncated,
        )
    }

    /**
     * Reconstructs plays one song at a time and passes each song's timestamps to [onSong],
     * keeping peak memory O(single song) regardless of how many years or millions of plays
     * the backup spans.
     */
    inline fun streamPlan(
        backup: MusicoletParsedBackup,
        options: Options,
        nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        maxTotalEvents: Int = MAX_TOTAL_EVENTS,
        onSong: (StreamedSongPlays) -> Unit,
    ): Summary {
        val bySong = groupPeriodsBySong(backup.songs.size, backup.periodPlays)
        var songsWithPlays = 0
        var totalPlays = 0L
        var dated = 0L
        var undated = 0L
        var anchored = 0L
        var dropped = 0L
        var lastPlayedAnchors = 0L
        var truncated = false
        var budget = maxTotalEvents.toLong()

        for (songIndex in backup.songs.indices) {
            if (budget <= 0L) {
                truncated = true
                break
            }
            val song = backup.songs[songIndex]
            val periods = bySong[songIndex].orEmpty()
            // Free per-song period list as soon as we process it.
            bySong[songIndex] = null

            val chosen = choosePeriods(periods, zone)
            val bucketTotal = chosen.sumOf { it.plays }

            // Plays Musicolet counted that no period file accounts for.
            val residual = (song.totalPlays - bucketTotal).coerceAtLeast(0L)
            undated += residual

            // The one exact timestamp Musicolet keeps. A stamp ahead of this device's own
            // clock is not a play that happened, so it is not used to pin anything.
            val lastPlayed = song.lastPlayedMs?.takeIf { it <= nowMs }

            if (options.includeUndatedPlays && residual > 0L) {
                if (chosen.isNotEmpty()) {
                    // Anchor to the earliest period this song has: the plays clearly
                    // predate everything Musicolet still keeps, so they belong at the
                    // start of its history rather than spread across it.
                    chosen[0] = chosen[0].copy(plays = chosen[0].plays + residual)
                    anchored += residual
                } else if (lastPlayed != null) {
                    // Bare DB_SONGS_LOG or pre-period song with a real last-played time:
                    // anchor plays into [dateAdded (or 30d prior), lastPlayed].
                    val anchorStart =
                        song.dateAddedMs
                            ?.takeIf { it < lastPlayed - MusicoletPlaySynthesizer.MIN_SPACING_MS }
                            ?: (lastPlayed - UNDATED_FALLBACK_SPAN_MS).coerceAtLeast(0L)
                    chosen.add(
                        Period(
                            window = MusicoletPlaySynthesizer.Bucket(anchorStart, lastPlayed + 1L),
                            plays = residual,
                        ),
                    )
                    anchored += residual
                }
            }

            val ownerIndex =
                if (lastPlayed != null) {
                    chosen.indexOfFirst { lastPlayed >= it.window.startMs && lastPlayed < it.window.endMs }
                } else {
                    -1
                }

            val perBucketWindows = ArrayList<MusicoletPlaySynthesizer.Bucket>(chosen.size + 1)
            val perBucketTimestamps = ArrayList<MutableList<Long>>(chosen.size + 1)

            for (i in chosen.indices) {
                val period = chosen[i]
                // When lastPlayed falls in the song's newest period, bound that period at
                // lastPlayed so no synthesized play is dated after the song was last played.
                val bucketNotAfter =
                    if (lastPlayed != null && i == ownerIndex && i == chosen.lastIndex) {
                        minOf(nowMs, lastPlayed + 1L)
                    } else {
                        nowMs
                    }
                val placement =
                    MusicoletPlaySynthesizer.spread(
                        bucket = period.window,
                        requested = period.plays.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                        notAfterMs = bucketNotAfter,
                        zone = zone,
                    )
                dropped += placement.dropped
                perBucketWindows.add(period.window)
                perBucketTimestamps.add(placement.timestamps.toMutableList())
            }

            if (lastPlayed != null) {
                if (ownerIndex >= 0) {
                    val wasEmpty = perBucketTimestamps[ownerIndex].isEmpty()
                    pinLatest(perBucketTimestamps[ownerIndex], lastPlayed)
                    if (wasEmpty && perBucketTimestamps[ownerIndex].isNotEmpty() && dropped > 0L) {
                        dropped--
                    }
                } else {
                    perBucketWindows.add(
                        MusicoletPlaySynthesizer.Bucket(
                            startMs = lastPlayed,
                            endMs = lastPlayed + 1L,
                        ),
                    )
                    perBucketTimestamps.add(mutableListOf(lastPlayed))
                    lastPlayedAnchors++
                }
            }

            val normalized = normalizeBuckets(perBucketWindows, perBucketTimestamps, nowMs)
            dropped += normalized.dropped
            if (normalized.allTimestamps.isEmpty()) continue

            val totalForSong = normalized.allTimestamps.size
            val take = minOf(totalForSong.toLong(), budget).toInt()
            if (take < totalForSong) truncated = true

            val keptTimestamps =
                if (take == totalForSong) {
                    normalized.allTimestamps
                } else {
                    normalized.allTimestamps.copyOf(take)
                }
            val keptBuckets =
                if (take == totalForSong) {
                    normalized.buckets
                } else {
                    trimBuckets(normalized.buckets, take)
                }

            budget -= keptTimestamps.size
            dated += keptTimestamps.size
            totalPlays += keptTimestamps.size
            songsWithPlays++
            onSong(StreamedSongPlays(songIndex, song, keptBuckets, keptTimestamps))
        }

        return Summary(
            songsWithPlays = songsWithPlays,
            totalPlays = totalPlays,
            datedPlays = dated,
            undatedPlays = undated,
            anchoredUndatedPlays = anchored,
            droppedPlays = dropped,
            lastPlayedAnchors = lastPlayedAnchors,
            truncated = truncated,
        )
    }

    @PublishedApi
    internal data class Period(
        val window: MusicoletPlaySynthesizer.Bucket,
        val plays: Long,
    )

    @PublishedApi
    internal data class NormalizedBuckets(
        val buckets: List<BucketPlays>,
        val allTimestamps: LongArray,
        val dropped: Long,
    )

    @PublishedApi
    internal fun groupPeriodsBySong(
        songCount: Int,
        periodPlays: List<MusicoletPeriodPlays>,
    ): Array<MutableList<MusicoletPeriodPlays>?> {
        val grouped = arrayOfNulls<MutableList<MusicoletPeriodPlays>>(songCount)
        for (p in periodPlays) {
            val idx = p.songIndex
            if (idx !in 0 until songCount) continue
            var list = grouped[idx]
            if (list == null) {
                list = ArrayList(4)
                grouped[idx] = list
            }
            list.add(p)
        }
        return grouped
    }

    /**
     * Picks exactly one coverage layer per song, finest first, and never mixes layers
     * that describe the same plays.
     */
    @PublishedApi
    internal fun choosePeriods(
        periods: List<MusicoletPeriodPlays>,
        zone: ZoneId,
    ): MutableList<Period> {
        val months = LinkedHashMap<YearMonth, Long>()
        val years = LinkedHashMap<Int, Long>()
        val weeks = LinkedHashMap<Pair<Int, Int>, Long>()

        for (period in periods) {
            if (period.plays <= 0) continue
            when {
                period.kind == MusicoletPeriodKind.MONTH && period.bucket != null &&
                    period.bucket in 1..12 && period.year in PLAUSIBLE_YEARS ->
                    months.merge(YearMonth.of(period.year, period.bucket), period.plays, Long::plus)

                period.kind == MusicoletPeriodKind.YEAR && period.year in PLAUSIBLE_YEARS ->
                    years.merge(period.year, period.plays, Long::plus)

                // `PCs_M_2026` with no month in the name: monthly counts for a whole
                // year, which is only placeable at year granularity.
                period.kind == MusicoletPeriodKind.MONTH && period.bucket == null &&
                    period.year in PLAUSIBLE_YEARS ->
                    years.merge(period.year, period.plays, Long::plus)

                period.kind == MusicoletPeriodKind.WEEK && period.bucket != null &&
                    period.bucket in 1..53 && period.year in PLAUSIBLE_YEARS ->
                    weeks.merge(period.year to period.bucket, period.plays, Long::plus)

                else -> Unit
            }
        }

        val chosen = mutableListOf<Period>()
        months.forEach { (month, plays) ->
            chosen.add(Period(monthWindow(month, zone), plays))
        }
        // A year file only speaks for years no month file covers; otherwise it is the
        // same plays counted twice.
        val yearsWithMonths = months.keys.map { it.year }.toSet()
        years.forEach { (year, plays) ->
            if (year !in yearsWithMonths) chosen.add(Period(yearWindow(year, zone), plays))
        }
        if (chosen.isEmpty()) {
            weeks.forEach { (yearAndWeek, plays) ->
                chosen.add(Period(weekWindow(yearAndWeek.first, yearAndWeek.second, zone), plays))
            }
        }

        chosen.sortBy { it.window.startMs }
        return chosen
    }

    /**
     * Replaces the last estimate in [timestamps] with the exact [lastPlayed] time, when
     * that keeps the sequence ascending and collision-free. Otherwise the estimate stands.
     */
    @PublishedApi
    internal fun pinLatest(
        timestamps: MutableList<Long>,
        lastPlayed: Long,
    ) {
        if (timestamps.isEmpty()) {
            timestamps.add(lastPlayed)
            return
        }
        val secondLast = if (timestamps.size >= 2) timestamps[timestamps.size - 2] else Long.MIN_VALUE
        if (secondLast == Long.MIN_VALUE || lastPlayed >= secondLast + MusicoletPlaySynthesizer.MIN_SPACING_MS) {
            timestamps[timestamps.size - 1] = lastPlayed
        }
    }

    /**
     * Flattens per-period lists into one ascending, collision-free sequence while retaining
     * bucket attribution for per-period DB reconciliation. Uses strict `<` on `MIN_SPACING_MS`
     * so plays placed at exact `MIN_SPACING_MS` (6000ms > 5000ms dedup tolerance) survive.
     */
    @PublishedApi
    internal fun normalizeBuckets(
        windows: List<MusicoletPlaySynthesizer.Bucket>,
        perBucket: List<MutableList<Long>>,
        nowMs: Long,
    ): NormalizedBuckets {
        // Order buckets chronologically so timestamps arrive sorted across buckets.
        val order = windows.indices.sortedBy { windows[it].startMs }
        var totalSize = 0
        for (i in order) totalSize += perBucket[i].size

        val allKept = LongArray(totalSize)
        var allCount = 0
        val outBuckets = ArrayList<BucketPlays>(order.size)
        var previous = Long.MIN_VALUE
        var dropped = 0L

        for (i in order) {
            val raw = perBucket[i]
            if (raw.isEmpty()) continue
            if (raw.size > 1) raw.sort()
            val bucketKept = LongArray(raw.size)
            var bucketCount = 0
            for (timestamp in raw) {
                val tooClose =
                    previous != Long.MIN_VALUE && timestamp < previous + MusicoletPlaySynthesizer.MIN_SPACING_MS
                if (tooClose || timestamp > nowMs) {
                    dropped++
                    continue
                }
                bucketKept[bucketCount++] = timestamp
                allKept[allCount++] = timestamp
                previous = timestamp
            }
            if (bucketCount > 0) {
                val trimmed = if (bucketCount == bucketKept.size) bucketKept else bucketKept.copyOf(bucketCount)
                outBuckets.add(BucketPlays(windows[i], trimmed))
            }
        }

        val finalAll = if (allCount == allKept.size) allKept else allKept.copyOf(allCount)
        return NormalizedBuckets(outBuckets, finalAll, dropped)
    }

    @PublishedApi
    internal fun trimBuckets(
        buckets: List<BucketPlays>,
        limit: Int,
    ): List<BucketPlays> {
        val result = ArrayList<BucketPlays>(buckets.size)
        var remaining = limit
        for (bucket in buckets) {
            if (remaining <= 0) break
            if (bucket.timestamps.size <= remaining) {
                result.add(bucket)
                remaining -= bucket.timestamps.size
            } else {
                result.add(BucketPlays(bucket.window, bucket.timestamps.copyOf(remaining)))
                remaining = 0
            }
        }
        return result
    }

    private val PLAUSIBLE_YEARS = 2000..2100

    private fun monthWindow(
        month: YearMonth,
        zone: ZoneId,
    ): MusicoletPlaySynthesizer.Bucket =
        MusicoletPlaySynthesizer.Bucket(
            startMs = month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli(),
            endMs = month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli(),
        )

    private fun yearWindow(
        year: Int,
        zone: ZoneId,
    ): MusicoletPlaySynthesizer.Bucket =
        MusicoletPlaySynthesizer.Bucket(
            startMs = LocalDate.of(year, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli(),
            endMs = LocalDate.of(year + 1, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli(),
        )

    /** Weeks are bucketed by ISO week number, the convention `PCs_W_<year>.<week>` uses. */
    private fun weekWindow(
        year: Int,
        week: Int,
        zone: ZoneId,
    ): MusicoletPlaySynthesizer.Bucket {
        val monday =
            LocalDate
                .of(year, 1, 4)
                .with(WeekFields.ISO.dayOfWeek(), 1)
                .plusWeeks((week - 1).toLong())
        return MusicoletPlaySynthesizer.Bucket(
            startMs = monday.atStartOfDay(zone).toInstant().toEpochMilli(),
            endMs = monday.plusWeeks(1).atStartOfDay(zone).toInstant().toEpochMilli(),
        )
    }
}
