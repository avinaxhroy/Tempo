package me.avinas.tempo.data.repository

import android.util.Log
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import me.avinas.tempo.data.local.AppDatabase
import me.avinas.tempo.data.local.Converters
import me.avinas.tempo.data.local.withWriteTransaction
import me.avinas.tempo.data.local.dao.ChallengeTrackItem
import me.avinas.tempo.data.local.dao.GamificationDao
import me.avinas.tempo.data.local.dao.StatsDao
import me.avinas.tempo.data.local.dao.TodayPlaySnapshot
import me.avinas.tempo.data.local.entities.DailyChallenge
import me.avinas.tempo.data.stats.ChallengeEngine
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton

@Immutable
data class ChallengeTrackPreview(
    val trackId: Long,
    val title: String,
    val artist: String,
    val album: String?,
    val albumArtUrl: String?,
    val playCount: Int,
    val tags: List<String>,
    val releaseYear: Int? = null,
    val matchesTargetGenre: Boolean = false,
)

@Immutable
data class ChallengeInspection(
    val challenge: DailyChallenge,
    val typeKey: String,
    val targetGenre: String? = null,
    val targetArtist: String? = null,
    val targetAlbum: String? = null,
    val countedTodayTracks: List<ChallengeTrackPreview> = emptyList(),
    val historyExampleTracks: List<ChallengeTrackPreview> = emptyList(),
    val todayTagChips: List<String> = emptyList(),
    val todayDaypartIndices: List<Int> = emptyList(),
    val todayPlayedForTagging: List<ChallengeTrackPreview> = emptyList(),
    val supportsGenreTagging: Boolean = false,
)

@Singleton
class ChallengeRepository
    @Inject
    constructor(
        private val gamificationDao: GamificationDao,
        private val statsDao: StatsDao,
        private val appDatabase: AppDatabase,
        private val enrichedMetadataRepository: EnrichedMetadataRepository,
        private val statsRepository: StatsRepository,
    ) {
        companion object {
            private const val TAG = "ChallengeRepo"
            private const val CALIBRATION_DAYS = 14L
            private const val CANDIDATE_POOL_DAYS = 30L
            private const val TIME_WINDOW_DAYS = 28L
            private const val HISTORY_LOOKBACK_DAYS = 14L
            private const val MS_PER_DAY = 24L * 60 * 60 * 1000L
        }

        fun observeTodayChallenges(): Flow<List<DailyChallenge>> =
            observeChallengesForDate(LocalDate.now().toString())

        fun observeChallengesForDate(dateStr: String): Flow<List<DailyChallenge>> =
            gamificationDao.observeChallengesForDate(dateStr).map { challenges ->
                challenges.sortedWith(
                    compareBy<DailyChallenge> { it.isCompleted }
                        .thenBy {
                            when (it.difficulty) {
                                ChallengeEngine.Difficulty.EASY -> 0
                                ChallengeEngine.Difficulty.MEDIUM -> 1
                                ChallengeEngine.Difficulty.HARD -> 2
                                else -> 3
                            }
                        },
                )
            }

        suspend fun generateDailyChallengesIfNeeded() {
            val today = LocalDate.now()
            val todayStr = today.toString()

            // Fast path: avoid unnecessary calibration queries when today's quests already exist.
            if (gamificationDao.getChallengesForDate(todayStr).isNotEmpty()) {
                return
            }

            // Gather metrics OUTSIDE the transaction (read-only, no lock needed).
            val endMs = System.currentTimeMillis()
            val calibrationStartMs = endMs - (CALIBRATION_DAYS * MS_PER_DAY)
            val candidateStartMs = endMs - (CANDIDATE_POOL_DAYS * MS_PER_DAY)
            val timeWindowStartMs = endMs - (TIME_WINDOW_DAYS * MS_PER_DAY)

            val dailyTotals = gamificationDao.getDailyAudibleTotals(calibrationStartMs, endMs)
            val recentRows =
                gamificationDao
                    .getChallengesSince(today.minusDays(HISTORY_LOOKBACK_DAYS).toString())
                    .filter { it.date != todayStr }

            val recentHistory =
                recentRows.mapNotNull { row ->
                    val parsedDate = runCatching { LocalDate.parse(row.date) }.getOrNull() ?: return@mapNotNull null
                    val daysAgo = ChronoUnit.DAYS.between(parsedDate, today).toInt().coerceAtLeast(1)
                    ChallengeEngine.RecentChallengeRecord(
                        challengeId = row.challengeId,
                        category = row.category,
                        targetMetadata = row.targetMetadata,
                        daysAgo = daysAgo,
                        isCompleted = row.isCompleted,
                    )
                }

            val yesterdayTypes =
                recentHistory
                    .filter { it.daysAgo == 1 }
                    .map { ChallengeEngine.typeKeyFor(it.challengeId) }
                    .toSet()

            val metrics: ChallengeEngine.UserHistoryMetrics? =
                if (dailyTotals.isEmpty()) {
                    null
                } else {
                    val artistByDate =
                        gamificationDao
                            .getDailyUniqueArtistCounts(calibrationStartMs, endMs)
                            .associateBy({ it.listenDate }, { it.uniqueArtists })

                    val avgSongs =
                        ChallengeEngine
                            .computeRobustBaseline(dailyTotals.map { it.playCount })
                            .coerceAtLeast(1)
                    val avgMins =
                        ChallengeEngine
                            .computeRobustBaseline(dailyTotals.map { (it.totalTimeMs / 60_000L).toInt() })
                            .coerceAtLeast(1)
                    val avgArtists =
                        ChallengeEngine
                            .computeRobustBaseline(dailyTotals.mapNotNull { artistByDate[it.listenDate] })
                            .coerceAtLeast(1)

                    val topArtists = statsDao.getTopArtistsByPlayCount(candidateStartMs, endMs, 15, 0).map { it.artist }
                    val topGenres =
                        statsDao
                            .getTopGenresRaw(candidateStartMs, endMs, 12)
                            .flatMap { Converters.repairListColumnValue(it.genre) }
                            .distinctBy { it.lowercase() }
                    val topAlbums =
                        statsDao
                            .getTopAlbums(candidateStartMs, endMs, 10, 0)
                            .map { ChallengeEngine.AlbumCandidate(title = it.album, knownTracks = it.uniqueTracks) }

                    val dormantArtists = gamificationDao.getDormantFavoriteArtists(candidateStartMs, 10)
                    val dormantTrackCount = gamificationDao.getDormantTrackCount(candidateStartMs)
                    val availableDecadesCount = gamificationDao.getAvailableDecadesCount()

                    val typicalStartHour: Int? =
                        try {
                            statsDao.getTypicalStartHour(timeWindowStartMs, endMs)?.hour
                        } catch (e: Exception) {
                            Log.w(TAG, "Could not query typical start hour for challenges", e)
                            null
                        }
                    val peakListeningHour: Int? =
                        try {
                            statsDao.getMostActiveHour(timeWindowStartMs, endMs)?.hour
                        } catch (e: Exception) {
                            Log.w(TAG, "Could not query peak listening hour for challenges", e)
                            null
                        }

                    val recentCompletionRate =
                        if (recentRows.size >= 8) {
                            recentRows.count { it.isCompleted }.toFloat() / recentRows.size.toFloat()
                        } else {
                            null
                        }

                    val totalAudiblePlays = gamificationDao.getTotalPlayCount()
                    val windowPlays = dailyTotals.sumOf { it.playCount }
                    val hasHistoricalBaseline = dailyTotals.size >= 3 || totalAudiblePlays > windowPlays

                    ChallengeEngine.UserHistoryMetrics(
                        avgSongsPerDay = avgSongs,
                        avgMinutesPerDay = avgMins,
                        avgUniqueArtistsPerDay = avgArtists,
                        topGenres = topGenres,
                        topArtists = topArtists,
                        typicalStartHour = typicalStartHour,
                        peakListeningHour = peakListeningHour,
                        activeDaysInWindow = dailyTotals.size,
                        topAlbums = topAlbums,
                        dormantArtists = dormantArtists,
                        dormantTrackCount = dormantTrackCount,
                        availableDecadesCount = availableDecadesCount,
                        recentCompletionRate = recentCompletionRate,
                        hasHistoricalBaseline = hasHistoricalBaseline,
                    )
                }

            Log.d(
                TAG,
                "Calibration metrics: songs=${metrics?.avgSongsPerDay}, mins=${metrics?.avgMinutesPerDay}, " +
                    "artists=${metrics?.avgUniqueArtistsPerDay}, activeDays=${metrics?.activeDaysInWindow}, " +
                    "startHour=${metrics?.typicalStartHour}, peakHour=${metrics?.peakListeningHour}",
            )

            // Check-then-insert MUST be atomic: ChallengeWorker (12:05 AM) and the Profile
            // screen can both reach here simultaneously. The unique (challenge_id, date) index
            // plus INSERT OR IGNORE makes generation idempotent even under that race.
            appDatabase.withWriteTransaction {
                val existing = gamificationDao.getChallengesForDate(todayStr)
                if (existing.isNotEmpty()) {
                    Log.d(TAG, "Challenges for $todayStr already exist. Skipping generation.")
                    return@withWriteTransaction
                }

                Log.i(TAG, "Generating new daily challenges for $todayStr")
                val newChallenges =
                    ChallengeEngine.generateChallenges(
                        dateString = todayStr,
                        metrics = metrics,
                        excludeTypes = yesterdayTypes,
                        recentHistory = recentHistory,
                    )
                gamificationDao.insertChallengesIgnore(newChallenges)
                Log.i(TAG, "Generated ${newChallenges.size} challenges (yesterdayTypes=$yesterdayTypes).")
            }
        }

        suspend fun refreshChallengeProgress() {
            val today = LocalDate.now()
            val todayStr = today.toString()
            var challenges = gamificationDao.getChallengesForDate(todayStr)

            if (challenges.isEmpty()) {
                generateDailyChallengesIfNeeded()
                challenges = gamificationDao.getChallengesForDate(todayStr)
                if (challenges.isEmpty()) return
            }

            val startOfDayMs =
                today
                    .atStartOfDay(ZoneId.systemDefault())
                    .toInstant()
                    .toEpochMilli()
            val dormantCutoffMs = startOfDayMs - (CANDIDATE_POOL_DAYS * MS_PER_DAY)

            var cachedTimeline: List<TodayPlaySnapshot>? = null
            suspend fun getTimelineSamples(): List<ChallengeEngine.PlayFocusSample> {
                val rows = cachedTimeline ?: gamificationDao.getTodayEventTimeline(startOfDayMs).also { cachedTimeline = it }
                return rows.map {
                    ChallengeEngine.PlayFocusSample(
                        timestamp = it.timestamp,
                        playDurationMs = it.playDuration,
                        completionPercentage = it.completionPercentage,
                        wasSkipped = it.wasSkipped,
                        sessionId = it.sessionId,
                    )
                }
            }

            // Wrap the whole refresh in a transaction so per-challenge updates are atomic
            // and a mid-loop failure can't leave a half-updated set.
            appDatabase.withWriteTransaction {
                for (challenge in challenges) {
                    if (challenge.isCompleted) continue

                    val currentProgress =
                        when (ChallengeEngine.typeKeyFor(challenge.challengeId)) {
                            "volume_songs" -> {
                                gamificationDao.getTodayPlayCount(startOfDayMs)
                            }

                            "volume_mins" -> {
                                (gamificationDao.getTodayListeningTimeMs(startOfDayMs) / 1000 / 60).toInt()
                            }

                            "volume_unique_tracks" -> {
                                gamificationDao.getTodayUniqueTrackCount(startOfDayMs)
                            }

                            "focus_full_plays" -> {
                                gamificationDao.getTodayFullPlayCount(startOfDayMs)
                            }

                            "focus_no_skip_streak" -> {
                                ChallengeEngine.computeMaxNoSkipStreak(getTimelineSamples())
                            }

                            "focus_session" -> {
                                ChallengeEngine.computeLongestSessionMinutes(getTimelineSamples())
                            }

                            "variety_artists" -> {
                                gamificationDao.getTodayUniqueArtists(startOfDayMs)
                            }

                            "variety_genres" -> {
                                gamificationDao.getTodayUniqueGenres(startOfDayMs)
                            }

                            "variety_albums" -> {
                                gamificationDao.getTodayMaxTracksFromSameAlbum(startOfDayMs)
                            }

                            "variety_decades" -> {
                                gamificationDao.getTodayUniqueDecades(startOfDayMs)
                            }

                            "discovery_tracks" -> {
                                gamificationDao.getTodayNewTracks(startOfDayMs)
                            }

                            "discovery_artists" -> {
                                gamificationDao.getTodayNewArtists(startOfDayMs)
                            }

                            "discovery_genres" -> {
                                gamificationDao.getTodayNewGenres(startOfDayMs)
                            }

                            "discovery_vault" -> {
                                gamificationDao.getTodayVaultRevisitTracks(startOfDayMs, dormantCutoffMs)
                            }

                            "explore_artist", "explore_throwback" -> {
                                val metadata = challenge.targetMetadata ?: ""
                                if (metadata.isBlank()) 0 else gamificationDao.getTodayPlayCountForArtist(startOfDayMs, metadata)
                            }

                            "explore_genre" -> {
                                val metadata = challenge.targetMetadata ?: ""
                                if (metadata.isBlank()) 0 else gamificationDao.getTodayPlayCountForGenre(startOfDayMs, metadata)
                            }

                            "explore_album" -> {
                                val metadata = challenge.targetMetadata ?: ""
                                if (metadata.isBlank()) 0 else gamificationDao.getTodayPlayCountForAlbum(startOfDayMs, metadata)
                            }

                            "time_window" -> {
                                val (winStart, winEnd) = parseTimeWindow(challenge.targetMetadata)
                                gamificationDao.getTodayPlayCountBetweenHours(startOfDayMs, winStart, winEnd)
                            }

                            "time_dayparts" -> {
                                gamificationDao.getTodayDistinctDayparts(startOfDayMs)
                            }

                            else -> {
                                0
                            }
                        }

                    if (currentProgress != challenge.currentProgress) {
                        val isNowCompleted = currentProgress >= challenge.targetValue

                        val updated =
                            challenge.copy(
                                currentProgress = currentProgress.coerceAtMost(challenge.targetValue),
                                isCompleted = isNowCompleted,
                                completedAt = if (isNowCompleted) System.currentTimeMillis() else 0,
                            )

                        gamificationDao.upsertChallenge(updated)
                        Log.d(TAG, "Updated progress: ${challenge.title} -> $currentProgress / ${challenge.targetValue}")
                    }
                }
            }
        }

        /**
         * Parse the "start,end" hour window stored in a TIME challenge's targetMetadata.
         * Defaults to the legacy Early Bird window (5-9 AM) when absent or malformed.
         */
        private fun parseTimeWindow(metadata: String?): Pair<Int, Int> {
            if (metadata.isNullOrBlank()) return 5 to 9
            return try {
                val parts = metadata.split(",")
                val start = parts[0].trim().toInt().coerceIn(0, 23)
                val end = parts[1].trim().toInt().coerceIn(0, 23)
                if (end > start) start to end else 5 to 9
            } catch (e: Exception) {
                5 to 9
            }
        }

        suspend fun inspectChallenge(challenge: DailyChallenge): ChallengeInspection {
            val today = LocalDate.now()
            val startOfDayMs = today.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val dormantCutoffMs = startOfDayMs - (CANDIDATE_POOL_DAYS * MS_PER_DAY)
            val typeKey = ChallengeEngine.typeKeyFor(challenge.challengeId)

            return when (typeKey) {
                "explore_genre" -> {
                    val targetGenre = challenge.targetMetadata?.takeIf { it.isNotBlank() }
                    if (targetGenre == null) {
                        ChallengeInspection(challenge = challenge, typeKey = typeKey)
                    } else {
                        val counted = gamificationDao.getTodayTracksForGenre(startOfDayMs, targetGenre)
                            .map { it.toPreview(targetGenre) }
                        val countedIds = counted.mapTo(mutableSetOf()) { it.trackId }
                        val allHistory = gamificationDao.getHistoryTracksForGenre(targetGenre)
                            .map { it.toPreview(targetGenre) }
                        val history = allHistory.filterNot { it.trackId in countedIds }.ifEmpty { allHistory }
                        val todayPlayed = gamificationDao.getTodayPlayedTracksWithTags(startOfDayMs)
                            .map { it.toPreview(targetGenre) }
                        ChallengeInspection(
                            challenge = challenge,
                            typeKey = typeKey,
                            targetGenre = targetGenre,
                            countedTodayTracks = counted,
                            historyExampleTracks = history,
                            todayPlayedForTagging = todayPlayed,
                            supportsGenreTagging = true,
                        )
                    }
                }

                "variety_genres", "discovery_genres" -> {
                    val todayPlayed = gamificationDao.getTodayPlayedTracksWithTags(startOfDayMs)
                        .map { it.toPreview(null) }
                    val todayTags = buildList {
                        val seen = HashSet<String>()
                        for (track in todayPlayed) {
                            for (tag in track.tags) {
                                if (seen.add(tag.lowercase())) add(tag)
                            }
                        }
                    }
                    val seenLower = todayTags.mapTo(mutableSetOf()) { it.lowercase() }
                    val historyExamples = if (typeKey == "variety_genres") {
                        gamificationDao.getHistoryTracksWithGenres()
                            .map { it.toPreview(null) }
                            .filter { track -> track.tags.any { it.lowercase() !in seenLower } }
                            .take(20)
                    } else {
                        emptyList()
                    }
                    ChallengeInspection(
                        challenge = challenge,
                        typeKey = typeKey,
                        countedTodayTracks = todayPlayed,
                        historyExampleTracks = historyExamples,
                        todayTagChips = todayTags,
                        todayPlayedForTagging = todayPlayed,
                        supportsGenreTagging = true,
                    )
                }

                "explore_artist", "explore_throwback" -> {
                    val targetArtist = challenge.targetMetadata?.takeIf { it.isNotBlank() }
                    if (targetArtist == null) {
                        ChallengeInspection(challenge = challenge, typeKey = typeKey)
                    } else {
                        val counted = gamificationDao.getTodayTracksForArtist(startOfDayMs, targetArtist)
                            .map { it.toPreview(null) }
                        val countedIds = counted.mapTo(mutableSetOf()) { it.trackId }
                        val rawHistory = if (typeKey == "explore_throwback") {
                            gamificationDao.getHistoryDormantTracksForArtist(targetArtist, dormantCutoffMs)
                                .ifEmpty { gamificationDao.getHistoryTracksForArtist(targetArtist) }
                        } else {
                            gamificationDao.getHistoryTracksForArtist(targetArtist)
                        }.map { it.toPreview(null) }
                        val history = rawHistory.filterNot { it.trackId in countedIds }.ifEmpty { rawHistory }
                        ChallengeInspection(
                            challenge = challenge,
                            typeKey = typeKey,
                            targetArtist = targetArtist,
                            countedTodayTracks = counted,
                            historyExampleTracks = history,
                        )
                    }
                }

                "explore_album" -> {
                    val targetAlbum = challenge.targetMetadata?.takeIf { it.isNotBlank() }
                    if (targetAlbum == null) {
                        ChallengeInspection(challenge = challenge, typeKey = typeKey)
                    } else {
                        val counted = gamificationDao.getTodayTracksForAlbum(startOfDayMs, targetAlbum)
                            .map { it.toPreview(null) }
                        val countedIds = counted.mapTo(mutableSetOf()) { it.trackId }
                        val allAlbum = gamificationDao.getHistoryTracksForAlbum(targetAlbum)
                            .map { it.toPreview(null) }
                        val history = allAlbum.filterNot { it.trackId in countedIds }.ifEmpty { allAlbum }
                        ChallengeInspection(
                            challenge = challenge,
                            typeKey = typeKey,
                            targetAlbum = targetAlbum,
                            countedTodayTracks = counted,
                            historyExampleTracks = history,
                        )
                    }
                }

                "discovery_vault" -> {
                    val counted = gamificationDao.getTodayVaultTracks(startOfDayMs, dormantCutoffMs)
                        .map { it.toPreview(null) }
                    val countedIds = counted.mapTo(mutableSetOf()) { it.trackId }
                    val history = gamificationDao.getHistoryVaultCandidates(dormantCutoffMs)
                        .map { it.toPreview(null) }
                        .filterNot { it.trackId in countedIds }
                    ChallengeInspection(
                        challenge = challenge,
                        typeKey = typeKey,
                        countedTodayTracks = counted,
                        historyExampleTracks = history,
                    )
                }

                "variety_decades" -> {
                    val todayDecades = gamificationDao.getTodayDistinctDecades(startOfDayMs)
                    val todayDecadeSet = todayDecades.toSet()
                    val counted = gamificationDao.getTodayPlayedTracksWithTags(startOfDayMs)
                        .filter { it.releaseYear != null && it.releaseYear in 1900..2100 }
                        .map { it.toPreview(null) }
                    val history = gamificationDao.getHistoryTracksWithDecade()
                        .filter { item ->
                            val y = item.releaseYear ?: return@filter false
                            ((y / 10) * 10) !in todayDecadeSet
                        }
                        .distinctBy { ((it.releaseYear ?: 0) / 10) * 10 }
                        .take(15)
                        .map { it.toPreview(null) }
                    ChallengeInspection(
                        challenge = challenge,
                        typeKey = typeKey,
                        countedTodayTracks = counted,
                        historyExampleTracks = history,
                        todayTagChips = todayDecades.map { "${it}s" },
                    )
                }

                "focus_full_plays", "focus_no_skip_streak" -> {
                    val counted = gamificationDao.getTodayFullPlayTracks(startOfDayMs)
                        .map { it.toPreview(null) }
                    ChallengeInspection(
                        challenge = challenge,
                        typeKey = typeKey,
                        countedTodayTracks = counted,
                    )
                }

                "discovery_tracks" -> {
                    val counted = gamificationDao.getTodayNewTrackItems(startOfDayMs)
                        .map { it.toPreview(null) }
                    ChallengeInspection(
                        challenge = challenge,
                        typeKey = typeKey,
                        countedTodayTracks = counted,
                    )
                }

                "time_window" -> {
                    val (winStart, winEnd) = parseTimeWindow(challenge.targetMetadata)
                    val counted = gamificationDao.getTodayTracksBetweenHours(startOfDayMs, winStart, winEnd)
                        .map { it.toPreview(null) }
                    ChallengeInspection(
                        challenge = challenge,
                        typeKey = typeKey,
                        countedTodayTracks = counted,
                    )
                }

                "time_dayparts" -> {
                    val dayparts = gamificationDao.getTodayDistinctDaypartIndices(startOfDayMs)
                    val counted = gamificationDao.getTodayPlayedTracksWithTags(startOfDayMs, 20)
                        .map { it.toPreview(null) }
                    ChallengeInspection(
                        challenge = challenge,
                        typeKey = typeKey,
                        countedTodayTracks = counted,
                        todayDaypartIndices = dayparts,
                    )
                }

                else -> {
                    val counted = gamificationDao.getTodayPlayedTracksWithTags(startOfDayMs, 20)
                        .map { it.toPreview(null) }
                    ChallengeInspection(
                        challenge = challenge,
                        typeKey = typeKey,
                        countedTodayTracks = counted,
                    )
                }
            }
        }

        suspend fun searchTracksForTagging(
            query: String,
            targetGenre: String?,
        ): List<ChallengeTrackPreview> {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return emptyList()
            return gamificationDao.searchTracksForTagging(trimmed)
                .map { it.toPreview(targetGenre) }
        }

        suspend fun toggleGenreTagForTrack(
            trackId: Long,
            genre: String,
            add: Boolean,
        ): Boolean {
            val cleanGenre = genre.trim()
            if (cleanGenre.isEmpty()) return false

            val existing = enrichedMetadataRepository.forTrackSync(trackId)
            val currentCombined = mergeGenreAndTagLists(
                existing?.genres.orEmpty(),
                existing?.tags.orEmpty(),
            )

            val updated = if (add) {
                if (currentCombined.any { it.equals(cleanGenre, ignoreCase = true) }) {
                    currentCombined
                } else {
                    currentCombined + cleanGenre
                }
            } else {
                currentCombined.filterNot { it.equals(cleanGenre, ignoreCase = true) }
            }

            enrichedMetadataRepository.setUserSelectedGenres(trackId, updated)
            statsRepository.invalidateCache()
            statsRepository.notifyMetadataUpdate()
            refreshChallengeProgress()
            return true
        }

        private fun ChallengeTrackItem.toPreview(targetGenre: String?): ChallengeTrackPreview {
            val parsedGenres = genres?.let { Converters.repairListColumnValue(it) }.orEmpty()
            val parsedTags = tags?.let { Converters.repairListColumnValue(it) }.orEmpty()
            val merged = mergeGenreAndTagLists(parsedGenres, parsedTags)
            val matches = targetGenre != null &&
                merged.any { it.equals(targetGenre.trim(), ignoreCase = true) }
            return ChallengeTrackPreview(
                trackId = trackId,
                title = title,
                artist = artist,
                album = album,
                albumArtUrl = albumArtUrl,
                playCount = playCount,
                tags = merged,
                releaseYear = releaseYear,
                matchesTargetGenre = matches,
            )
        }

        private fun mergeGenreAndTagLists(
            genres: List<String>,
            tags: List<String>,
        ): List<String> {
            val seen = HashSet<String>()
            val result = ArrayList<String>(genres.size + tags.size)
            for (raw in (genres + tags)) {
                val trimmed = raw.trim()
                if (trimmed.isNotEmpty() && seen.add(trimmed.lowercase())) {
                    result.add(trimmed)
                }
            }
            return result
        }
    }
