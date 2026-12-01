package me.avinas.tempo.data.repository

import android.util.Log
import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import me.avinas.tempo.data.local.AppDatabase
import me.avinas.tempo.data.local.Converters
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

@Singleton
class ChallengeRepository
    @Inject
    constructor(
        private val gamificationDao: GamificationDao,
        private val statsDao: StatsDao,
        private val appDatabase: AppDatabase,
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
            appDatabase.withTransaction {
                val existing = gamificationDao.getChallengesForDate(todayStr)
                if (existing.isNotEmpty()) {
                    Log.d(TAG, "Challenges for $todayStr already exist. Skipping generation.")
                    return@withTransaction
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
            appDatabase.withTransaction {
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
    }
