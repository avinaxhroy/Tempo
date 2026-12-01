package me.avinas.tempo.data.stats

import me.avinas.tempo.data.local.entities.DailyChallenge
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Generates daily challenges calibrated to recent listening metrics, with multi-day
 * cooldowns, same-day category diversity, and deterministic date-seeded variance.
 */
object ChallengeEngine {
    object Category {
        const val VOLUME = "VOLUME"
        const val FOCUS = "FOCUS"
        const val DISCOVERY = "DISCOVERY"
        const val EXPLORATION = "EXPLORATION"
        const val TIME = "TIME"
        const val VARIETY = "VARIETY"
    }

    object Difficulty {
        const val EASY = "EASY"
        const val MEDIUM = "MEDIUM"
        const val HARD = "HARD"
    }

    // Smart Limits (Safety Caps)
    private const val MAX_SONGS_PER_DAY = 50
    private const val MAX_MINUTES_PER_DAY = 180
    private const val MAX_UNIQUE_TRACKS_PER_DAY = 40
    private const val MAX_FULL_PLAYS_PER_DAY = 35
    private const val MAX_NO_SKIP_STREAK = 12
    private const val MIN_NO_SKIP_STREAK = 4
    private const val MAX_SESSION_MINUTES = 90
    private const val MIN_SESSION_MINUTES = 15

    private const val MAX_UNIQUE_ARTISTS = 20
    private const val MAX_VARIETY_GENRES = 10
    private const val MIN_VARIETY_GENRES = 3
    private const val MAX_VARIETY_ALBUMS = 6
    private const val MIN_VARIETY_ALBUMS = 2

    private const val MAX_NEW_TRACKS = 12
    private const val MIN_NEW_TRACKS = 3
    private const val MAX_NEW_ARTISTS = 5
    private const val MIN_NEW_ARTISTS = 2
    private const val MAX_NEW_GENRES = 3
    private const val MIN_NEW_GENRES = 1
    private const val MAX_VAULT_REVISITS = 8
    private const val MIN_VAULT_REVISITS = 2
    private const val MAX_EXPLORATION_SONGS = 10

    // Fallback Defaults (New Users)
    private const val DEFAULT_SONGS_EASY = 5
    private const val DEFAULT_SONGS_MEDIUM = 15
    private const val DEFAULT_SONGS_HARD = 25

    private const val DEFAULT_MINS_EASY = 15
    private const val DEFAULT_MINS_MEDIUM = 45
    private const val DEFAULT_MINS_HARD = 90

    // Personalized time-window challenge defaults (used when there's no usable history)
    private const val DEFAULT_WINDOW_START_HOUR = 7
    private const val DEFAULT_WINDOW_END_HOUR = 10

    // Absolute guardrails for any personalized listening window
    private const val EARLIEST_WINDOW_START_HOUR = 4
    private const val LATEST_WINDOW_END_HOUR = 23

    /** Songs required inside a personalized time-window challenge. */
    private const val TIME_WINDOW_TARGET_SONGS = 5

    data class AlbumCandidate(
        val title: String,
        val knownTracks: Int,
    )

    data class RecentChallengeRecord(
        val challengeId: String,
        val category: String,
        val targetMetadata: String? = null,
        val daysAgo: Int,
        val isCompleted: Boolean = false,
    )

    data class PlayFocusSample(
        val timestamp: Long,
        val playDurationMs: Long,
        val completionPercentage: Int,
        val wasSkipped: Boolean,
        val sessionId: String? = null,
    )

    /**
     * User's recent listening stats and candidate pools for challenge calibration.
     */
    data class UserHistoryMetrics(
        val avgSongsPerDay: Int,
        val avgMinutesPerDay: Int,
        val avgUniqueArtistsPerDay: Int,
        val topGenres: List<String>,
        val topArtists: List<String>,
        val typicalStartHour: Int? = null,
        val peakListeningHour: Int? = null,
        val activeDaysInWindow: Int = 7,
        val topAlbums: List<AlbumCandidate> = emptyList(),
        val dormantArtists: List<String> = emptyList(),
        val dormantTrackCount: Int = 0,
        val availableDecadesCount: Int = 0,
        val recentCompletionRate: Float? = null,
        val hasHistoricalBaseline: Boolean = true,
    )

    private enum class ChallengeType(
        val key: String,
        val category: String,
        val difficulties: Set<String>,
        val highEffort: Boolean = false,
    ) {
        VOLUME_SONGS("volume_songs", Category.VOLUME, setOf(Difficulty.EASY, Difficulty.MEDIUM, Difficulty.HARD)),
        VOLUME_MINS("volume_mins", Category.VOLUME, setOf(Difficulty.EASY, Difficulty.MEDIUM, Difficulty.HARD)),
        VOLUME_UNIQUE_TRACKS("volume_unique_tracks", Category.VOLUME, setOf(Difficulty.EASY, Difficulty.MEDIUM, Difficulty.HARD)),

        FOCUS_FULL_PLAYS("focus_full_plays", Category.FOCUS, setOf(Difficulty.EASY, Difficulty.MEDIUM, Difficulty.HARD)),
        FOCUS_NO_SKIP_STREAK("focus_no_skip_streak", Category.FOCUS, setOf(Difficulty.EASY, Difficulty.MEDIUM, Difficulty.HARD), highEffort = true),
        FOCUS_SESSION("focus_session", Category.FOCUS, setOf(Difficulty.EASY, Difficulty.MEDIUM, Difficulty.HARD)),

        VARIETY_ARTISTS("variety_artists", Category.VARIETY, setOf(Difficulty.EASY, Difficulty.MEDIUM, Difficulty.HARD)),
        VARIETY_GENRES("variety_genres", Category.VARIETY, setOf(Difficulty.EASY, Difficulty.MEDIUM, Difficulty.HARD)),
        VARIETY_ALBUMS("variety_albums", Category.VARIETY, setOf(Difficulty.EASY, Difficulty.MEDIUM, Difficulty.HARD)),
        VARIETY_DECADES("variety_decades", Category.VARIETY, setOf(Difficulty.MEDIUM, Difficulty.HARD), highEffort = true),

        DISCOVERY_TRACKS("discovery_tracks", Category.DISCOVERY, setOf(Difficulty.EASY, Difficulty.MEDIUM, Difficulty.HARD)),
        DISCOVERY_ARTISTS("discovery_artists", Category.DISCOVERY, setOf(Difficulty.MEDIUM, Difficulty.HARD), highEffort = true),
        DISCOVERY_GENRES("discovery_genres", Category.DISCOVERY, setOf(Difficulty.EASY, Difficulty.MEDIUM, Difficulty.HARD)),
        DISCOVERY_VAULT("discovery_vault", Category.DISCOVERY, setOf(Difficulty.EASY, Difficulty.MEDIUM, Difficulty.HARD)),

        EXPLORE_ARTIST("explore_artist", Category.EXPLORATION, setOf(Difficulty.MEDIUM, Difficulty.HARD)),
        EXPLORE_GENRE("explore_genre", Category.EXPLORATION, setOf(Difficulty.EASY, Difficulty.MEDIUM)),
        EXPLORE_ALBUM("explore_album", Category.EXPLORATION, setOf(Difficulty.MEDIUM, Difficulty.HARD)),
        EXPLORE_THROWBACK("explore_throwback", Category.EXPLORATION, setOf(Difficulty.MEDIUM, Difficulty.HARD), highEffort = true),

        TIME_WINDOW("time_window", Category.TIME, setOf(Difficulty.MEDIUM)),
        TIME_DAYPARTS("time_dayparts", Category.TIME, setOf(Difficulty.MEDIUM, Difficulty.HARD), highEffort = true),
    }

    /**
     * Canonical type key for any persisted [DailyChallenge.challengeId], used for cooldowns,
     * de-duplication, and progress dispatch.
     */
    fun typeKeyFor(challengeId: String): String =
        when {
            challengeId.startsWith("volume_songs") -> ChallengeType.VOLUME_SONGS.key
            challengeId.startsWith("volume_mins") -> ChallengeType.VOLUME_MINS.key
            challengeId.startsWith("volume_unique_tracks") -> ChallengeType.VOLUME_UNIQUE_TRACKS.key
            challengeId.startsWith("focus_full_plays") -> ChallengeType.FOCUS_FULL_PLAYS.key
            challengeId.startsWith("focus_no_skip_streak") -> ChallengeType.FOCUS_NO_SKIP_STREAK.key
            challengeId.startsWith("focus_session") -> ChallengeType.FOCUS_SESSION.key
            challengeId.startsWith("variety_artists") -> ChallengeType.VARIETY_ARTISTS.key
            challengeId.startsWith("variety_genres") -> ChallengeType.VARIETY_GENRES.key
            challengeId.startsWith("variety_albums") -> ChallengeType.VARIETY_ALBUMS.key
            challengeId.startsWith("variety_decades") -> ChallengeType.VARIETY_DECADES.key
            challengeId.startsWith("discovery_tracks") -> ChallengeType.DISCOVERY_TRACKS.key
            challengeId.startsWith("discovery_artists") -> ChallengeType.DISCOVERY_ARTISTS.key
            challengeId.startsWith("discovery_genres") -> ChallengeType.DISCOVERY_GENRES.key
            challengeId.startsWith("discovery_vault") -> ChallengeType.DISCOVERY_VAULT.key
            challengeId.startsWith("explore_artist") -> ChallengeType.EXPLORE_ARTIST.key
            challengeId.startsWith("explore_genre") -> ChallengeType.EXPLORE_GENRE.key
            challengeId.startsWith("explore_album") -> ChallengeType.EXPLORE_ALBUM.key
            challengeId.startsWith("explore_throwback") -> ChallengeType.EXPLORE_THROWBACK.key
            challengeId.startsWith("time_dayparts") -> ChallengeType.TIME_DAYPARTS.key
            challengeId.startsWith("time_") -> ChallengeType.TIME_WINDOW.key
            else -> challengeId.substringBeforeLast('_')
        }

    /**
     * Compute a trimmed mean (or median for small windows) across active-day metrics so a single
     * binge day or accidental 1-song day doesn't skew calibrated targets.
     */
    fun computeRobustBaseline(values: List<Int>): Int {
        val positive = values.filter { it > 0 }.sorted()
        if (positive.isEmpty()) return 0
        if (positive.size <= 2) {
            return positive.average().roundToInt().coerceAtLeast(1)
        }
        if (positive.size < 5) {
            val mid = positive.size / 2
            return if (positive.size % 2 == 1) {
                positive[mid]
            } else {
                ((positive[mid - 1] + positive[mid]) / 2.0).roundToInt().coerceAtLeast(1)
            }
        }
        val trimCount = (positive.size * 0.15).toInt().coerceAtLeast(1)
        val trimmed =
            if (positive.size - 2 * trimCount >= 1) {
                positive.subList(trimCount, positive.size - trimCount)
            } else {
                positive
            }
        return trimmed.average().roundToInt().coerceAtLeast(1)
    }

    /**
     * Gentle adaptive target multiplier based on the user's recent 14-day quest completion rate.
     */
    fun adaptiveMultiplier(recentCompletionRate: Float?): Float {
        if (recentCompletionRate == null) return 1.0f
        return when {
            recentCompletionRate >= 0.80f -> 1.12f
            recentCompletionRate >= 0.40f -> 1.00f
            recentCompletionRate >= 0.15f -> 0.88f
            else -> 0.80f
        }
    }

    /**
     * Longest contiguous run of full, non-skipped plays (>=80% completion and !wasSkipped).
     */
    fun computeMaxNoSkipStreak(events: List<PlayFocusSample>): Int {
        if (events.isEmpty()) return 0
        var best = 0
        var current = 0
        for (event in events.sortedBy { it.timestamp }) {
            if (!event.wasSkipped && event.completionPercentage >= 80) {
                current++
                if (current > best) best = current
            } else {
                current = 0
            }
        }
        return best
    }

    /**
     * Longest continuous listening session duration in whole minutes. Consecutive plays stay in
     * the same session when they share a non-null [PlayFocusSample.sessionId] or the gap after the
     * previous play ends is at most [maxGapMs].
     */
    fun computeLongestSessionMinutes(
        events: List<PlayFocusSample>,
        maxGapMs: Long = 15L * 60L * 1000L,
    ): Int {
        if (events.isEmpty()) return 0
        val sorted = events.sortedBy { it.timestamp }
        var maxSessionMs = 0L
        var currentSessionMs = sorted[0].playDurationMs.coerceAtLeast(0L)
        var prev = sorted[0]

        for (i in 1 until sorted.size) {
            val curr = sorted[i]
            val prevEnd = prev.timestamp + prev.playDurationMs.coerceAtLeast(0L)
            val sameNamedSession = prev.sessionId != null && prev.sessionId == curr.sessionId
            val withinGap = (curr.timestamp - prevEnd) <= maxGapMs
            if (sameNamedSession || withinGap) {
                currentSessionMs += curr.playDurationMs.coerceAtLeast(0L)
            } else {
                if (currentSessionMs > maxSessionMs) maxSessionMs = currentSessionMs
                currentSessionMs = curr.playDurationMs.coerceAtLeast(0L)
            }
            prev = curr
        }
        if (currentSessionMs > maxSessionMs) maxSessionMs = currentSessionMs
        return (maxSessionMs / 60_000L).toInt()
    }

    /**
     * Generate 4 challenges for today (1 EASY, 2 MEDIUM, 1 HARD). `dateString` is YYYY-MM-DD.
     *
     * `excludeTypes` holds type keys (or prefixes) served yesterday; `recentHistory` supplies up to
     * 14 days of prior quests for multi-day cooldowns, fatigue damping, and entity rotation.
     */
    fun generateChallenges(
        dateString: String,
        metrics: UserHistoryMetrics?,
        excludeTypes: Set<String> = emptySet(),
        recentHistory: List<RecentChallengeRecord> = emptyList(),
    ): List<DailyChallenge> {
        val rng = DeterministicRng(dateString)
        val dayOfWeek = parseDayOfWeek(dateString)
        val mult = adaptiveMultiplier(metrics?.recentCompletionRate)

        val baseSongs = if (metrics != null && metrics.avgSongsPerDay > 0) metrics.avgSongsPerDay else DEFAULT_SONGS_MEDIUM
        val baseMins = if (metrics != null && metrics.avgMinutesPerDay > 0) metrics.avgMinutesPerDay else DEFAULT_MINS_MEDIUM
        val baseArtists = if (metrics != null && metrics.avgUniqueArtistsPerDay > 0) metrics.avgUniqueArtistsPerDay else 5

        val combinedHistory = buildCombinedHistory(excludeTypes, recentHistory)
        val recentMetadata =
            combinedHistory
                .filter { it.daysAgo in 1..7 && !it.targetMetadata.isNullOrBlank() }
                .map { it.targetMetadata!!.trim().lowercase() }
                .toSet()

        val selected = mutableListOf<DailyChallenge>()
        val usedTypes = mutableSetOf<String>()
        val usedCategories = mutableSetOf<String>()

        // Pick HARD before MEDIUM so HARD gets first claim on high-value categories.
        val slotOrder =
            listOf(
                Difficulty.EASY,
                Difficulty.HARD,
                Difficulty.MEDIUM,
                Difficulty.MEDIUM,
            )

        for ((slotIdx, difficulty) in slotOrder.withIndex()) {
            val isFirstSlotForNewUser = metrics == null && slotIdx == 0
            val type =
                pickWeightedType(
                    difficulty = difficulty,
                    metrics = metrics,
                    dayOfWeek = dayOfWeek,
                    usedTypes = usedTypes,
                    usedCategories = usedCategories,
                    history = combinedHistory,
                    forceVolumeOnly = isFirstSlotForNewUser,
                    rng = rng,
                )
            usedTypes.add(type.key)
            usedCategories.add(type.category)

            val challenge =
                buildChallenge(
                    type = type,
                    difficulty = difficulty,
                    dateString = dateString,
                    baseSongs = baseSongs,
                    baseMins = baseMins,
                    baseArtists = baseArtists,
                    mult = mult,
                    metrics = metrics,
                    recentMetadata = recentMetadata,
                    rng = rng,
                )
            selected.add(challenge)
        }

        // Return in canonical display order: EASY, MEDIUM, MEDIUM, HARD
        return selected.sortedBy {
            when (it.difficulty) {
                Difficulty.EASY -> 0
                Difficulty.MEDIUM -> 1
                Difficulty.HARD -> 2
                else -> 3
            }
        }
    }

    private fun buildCombinedHistory(
        excludeTypes: Set<String>,
        recentHistory: List<RecentChallengeRecord>,
    ): List<RecentChallengeRecord> {
        if (excludeTypes.isEmpty()) return recentHistory
        val out = recentHistory.toMutableList()
        val existingYesterdayKeys =
            recentHistory
                .filter { it.daysAgo == 1 }
                .map { typeKeyFor(it.challengeId) }
                .toSet()
        for (raw in excludeTypes) {
            val key = typeKeyFor(raw)
            if (key !in existingYesterdayKeys) {
                out.add(
                    RecentChallengeRecord(
                        challengeId = raw,
                        category = categoryForTypeKey(key),
                        daysAgo = 1,
                        isCompleted = false,
                    ),
                )
            }
        }
        return out
    }

    private fun categoryForTypeKey(key: String): String =
        ChallengeType.entries.firstOrNull { it.key == key }?.category ?: Category.VOLUME

    private fun pickWeightedType(
        difficulty: String,
        metrics: UserHistoryMetrics?,
        dayOfWeek: DayOfWeek?,
        usedTypes: Set<String>,
        usedCategories: Set<String>,
        history: List<RecentChallengeRecord>,
        forceVolumeOnly: Boolean,
        rng: DeterministicRng,
    ): ChallengeType {
        val yesterdayKeys =
            history
                .filter { it.daysAgo == 1 }
                .map { typeKeyFor(it.challengeId) }
                .toSet()

        val eligible =
            ChallengeType.entries.filter { type ->
                difficulty in type.difficulties &&
                    type.key !in usedTypes &&
                    (!forceVolumeOnly || type.category == Category.VOLUME) &&
                    isEligibleForProfile(type, difficulty, metrics)
            }

        val categoryFresh = eligible.filter { it.category !in usedCategories }
        val categoryAndDayFresh = categoryFresh.filter { it.key !in yesterdayKeys }
        val dayFresh = eligible.filter { it.key !in yesterdayKeys }
        val pool =
            categoryAndDayFresh
                .ifEmpty { dayFresh }
                .ifEmpty { categoryFresh }
                .ifEmpty { eligible }

        if (pool.isEmpty()) {
            // Ultimate safety fallback if an unusual constraint exhausted everything
            return if (ChallengeType.VOLUME_SONGS.key !in usedTypes) {
                ChallengeType.VOLUME_SONGS
            } else {
                ChallengeType.VOLUME_MINS
            }
        }

        val weights =
            pool.map { type ->
                computeCandidateWeight(
                    type = type,
                    difficulty = difficulty,
                    dayOfWeek = dayOfWeek,
                    history = history,
                )
            }

        val totalWeight = weights.sum()
        if (totalWeight <= 0.0) {
            return pool[rng.nextInt(pool.size)]
        }

        var pick = rng.nextDouble() * totalWeight
        for (i in pool.indices) {
            pick -= weights[i]
            if (pick <= 0.0) {
                return pool[i]
            }
        }
        return pool.last()
    }

    private fun isEligibleForProfile(
        type: ChallengeType,
        difficulty: String,
        metrics: UserHistoryMetrics?,
    ): Boolean =
        when (type) {
            ChallengeType.VARIETY_GENRES -> {
                metrics == null || metrics.topGenres.isNotEmpty()
            }

            ChallengeType.VARIETY_DECADES -> {
                val needed = if (difficulty == Difficulty.HARD) 3 else 2
                metrics != null && metrics.availableDecadesCount >= needed
            }

            ChallengeType.DISCOVERY_TRACKS -> {
                metrics != null && metrics.hasHistoricalBaseline
            }

            ChallengeType.DISCOVERY_ARTISTS -> {
                metrics == null || metrics.hasHistoricalBaseline
            }

            ChallengeType.DISCOVERY_GENRES -> {
                metrics == null || metrics.topGenres.isNotEmpty()
            }

            ChallengeType.DISCOVERY_VAULT -> {
                metrics != null && metrics.dormantTrackCount >= 5
            }

            ChallengeType.EXPLORE_ARTIST -> {
                metrics != null && metrics.topArtists.isNotEmpty()
            }

            ChallengeType.EXPLORE_GENRE -> {
                metrics != null && metrics.topGenres.isNotEmpty()
            }

            ChallengeType.EXPLORE_ALBUM -> {
                metrics != null && metrics.topAlbums.any { it.knownTracks >= 2 }
            }

            ChallengeType.EXPLORE_THROWBACK -> {
                metrics != null && metrics.dormantArtists.isNotEmpty()
            }

            else -> {
                true
            }
        }

    private fun computeCandidateWeight(
        type: ChallengeType,
        difficulty: String,
        dayOfWeek: DayOfWeek?,
        history: List<RecentChallengeRecord>,
    ): Double {
        var weight = 1.0

        // Multi-day type cooldowns & same-tier category damping
        for (rec in history) {
            val recKey = typeKeyFor(rec.challengeId)
            if (recKey == type.key) {
                when (rec.daysAgo) {
                    1 -> weight *= 0.02
                    2 -> weight *= 0.20
                    3 -> weight *= 0.50
                }
            }
            if (rec.daysAgo == 1 && rec.category == type.category && rec.challengeId.endsWith("_$difficulty")) {
                weight *= 0.45
            }
        }

        // Fatigue damping when the user skipped/failed this challenge type twice in the last week
        val recentMissedCount =
            history.count { rec ->
                rec.daysAgo in 1..7 && !rec.isCompleted && typeKeyFor(rec.challengeId) == type.key
            }
        if (recentMissedCount >= 2) {
            weight *= 0.55
        }

        // Gentle weekday vs. weekend flavor
        if (dayOfWeek != null) {
            val isWeekend = dayOfWeek == DayOfWeek.SATURDAY || dayOfWeek == DayOfWeek.SUNDAY
            if (isWeekend) {
                if (type in setOf(
                        ChallengeType.FOCUS_SESSION,
                        ChallengeType.VARIETY_ALBUMS,
                        ChallengeType.EXPLORE_ALBUM,
                        ChallengeType.DISCOVERY_VAULT,
                        ChallengeType.TIME_DAYPARTS,
                    )
                ) {
                    weight *= 1.25
                }
            } else {
                if (type in setOf(
                        ChallengeType.TIME_WINDOW,
                        ChallengeType.FOCUS_NO_SKIP_STREAK,
                        ChallengeType.VOLUME_UNIQUE_TRACKS,
                        ChallengeType.VARIETY_ARTISTS,
                    )
                ) {
                    weight *= 1.15
                }
            }
        }

        return weight
    }

    private fun buildChallenge(
        type: ChallengeType,
        difficulty: String,
        dateString: String,
        baseSongs: Int,
        baseMins: Int,
        baseArtists: Int,
        mult: Float,
        metrics: UserHistoryMetrics?,
        recentMetadata: Set<String>,
        rng: DeterministicRng,
    ): DailyChallenge =
        when (type) {
            ChallengeType.VOLUME_SONGS -> {
                val target =
                    if (metrics == null) {
                        when (difficulty) {
                            Difficulty.EASY -> DEFAULT_SONGS_EASY
                            Difficulty.MEDIUM -> DEFAULT_SONGS_MEDIUM
                            else -> DEFAULT_SONGS_HARD
                        }
                    } else {
                        when (difficulty) {
                            Difficulty.EASY -> calibrate(baseSongs, 0.75f * mult, MAX_SONGS_PER_DAY).coerceAtLeast(5)
                            Difficulty.MEDIUM -> calibrate(baseSongs, 1.15f * mult, MAX_SONGS_PER_DAY).coerceAtLeast(10)
                            else -> calibrate(baseSongs, 1.50f * mult, MAX_SONGS_PER_DAY).coerceAtLeast(20)
                        }
                    }
                createVolumeSongsChallenge(dateString, difficulty, target)
            }

            ChallengeType.VOLUME_MINS -> {
                val target =
                    if (metrics == null) {
                        when (difficulty) {
                            Difficulty.EASY -> DEFAULT_MINS_EASY
                            Difficulty.MEDIUM -> DEFAULT_MINS_MEDIUM
                            else -> DEFAULT_MINS_HARD
                        }
                    } else {
                        val raw =
                            when (difficulty) {
                                Difficulty.EASY -> calibrate(baseMins, 0.75f * mult, MAX_MINUTES_PER_DAY).coerceAtLeast(10)
                                Difficulty.MEDIUM -> calibrate(baseMins, 1.15f * mult, MAX_MINUTES_PER_DAY).coerceAtLeast(30)
                                else -> calibrate(baseMins, 1.50f * mult, MAX_MINUTES_PER_DAY).coerceAtLeast(60)
                            }
                        roundToNearest5(raw).coerceIn(10, MAX_MINUTES_PER_DAY)
                    }
                createVolumeMinsChallenge(dateString, difficulty, target)
            }

            ChallengeType.VOLUME_UNIQUE_TRACKS -> {
                val target =
                    when (difficulty) {
                        Difficulty.EASY -> calibrate(baseSongs, 0.70f * mult, MAX_UNIQUE_TRACKS_PER_DAY).coerceAtLeast(5)
                        Difficulty.MEDIUM -> calibrate(baseSongs, 1.05f * mult, MAX_UNIQUE_TRACKS_PER_DAY).coerceAtLeast(10)
                        else -> calibrate(baseSongs, 1.40f * mult, MAX_UNIQUE_TRACKS_PER_DAY).coerceAtLeast(16)
                    }
                createVolumeUniqueTracksChallenge(dateString, difficulty, target)
            }

            ChallengeType.FOCUS_FULL_PLAYS -> {
                val target =
                    when (difficulty) {
                        Difficulty.EASY -> calibrate(baseSongs, 0.60f * mult, MAX_FULL_PLAYS_PER_DAY).coerceAtLeast(4)
                        Difficulty.MEDIUM -> calibrate(baseSongs, 0.95f * mult, MAX_FULL_PLAYS_PER_DAY).coerceAtLeast(8)
                        else -> calibrate(baseSongs, 1.30f * mult, MAX_FULL_PLAYS_PER_DAY).coerceAtLeast(14)
                    }
                createFocusFullPlaysChallenge(dateString, difficulty, target)
            }

            ChallengeType.FOCUS_NO_SKIP_STREAK -> {
                val target =
                    when (difficulty) {
                        Difficulty.EASY -> calibrate(baseSongs, 0.25f * mult, 5).coerceIn(MIN_NO_SKIP_STREAK, 5)
                        Difficulty.MEDIUM -> calibrate(baseSongs, 0.35f * mult, 8).coerceIn(5, 8)
                        else -> calibrate(baseSongs, 0.50f * mult, MAX_NO_SKIP_STREAK).coerceIn(8, MAX_NO_SKIP_STREAK)
                    }
                createFocusNoSkipStreakChallenge(dateString, difficulty, target)
            }

            ChallengeType.FOCUS_SESSION -> {
                val raw =
                    when (difficulty) {
                        Difficulty.EASY -> calibrate(baseMins, 0.55f * mult, 30).coerceIn(MIN_SESSION_MINUTES, 30)
                        Difficulty.MEDIUM -> calibrate(baseMins, 0.75f * mult, 50).coerceIn(25, 50)
                        else -> calibrate(baseMins, 1.05f * mult, MAX_SESSION_MINUTES).coerceIn(45, MAX_SESSION_MINUTES)
                    }
                val target = roundToNearest5(raw).coerceIn(MIN_SESSION_MINUTES, MAX_SESSION_MINUTES)
                createFocusSessionChallenge(dateString, difficulty, target)
            }

            ChallengeType.VARIETY_ARTISTS -> {
                val target =
                    when (difficulty) {
                        Difficulty.EASY -> calibrate(baseArtists, 0.75f * mult, MAX_UNIQUE_ARTISTS).coerceAtLeast(3)
                        Difficulty.MEDIUM -> calibrate(baseArtists, 1.15f * mult, MAX_UNIQUE_ARTISTS).coerceAtLeast(5)
                        else -> calibrate(baseArtists, 1.50f * mult, MAX_UNIQUE_ARTISTS).coerceAtLeast(8)
                    }
                createVarietyArtistsChallenge(dateString, difficulty, target)
            }

            ChallengeType.VARIETY_GENRES -> {
                val maxAvailable = (metrics?.topGenres?.size ?: 5).coerceAtLeast(MIN_VARIETY_GENRES)
                val target =
                    when (difficulty) {
                        Difficulty.EASY -> MIN_VARIETY_GENRES
                        Difficulty.MEDIUM -> calibrate(baseArtists, 0.45f * mult, minOf(6, maxAvailable)).coerceIn(3, 6)
                        else -> calibrate(baseArtists, 0.70f * mult, MAX_VARIETY_GENRES).coerceIn(5, MAX_VARIETY_GENRES)
                    }
                createVarietyGenresChallenge(dateString, difficulty, target)
            }

            ChallengeType.VARIETY_ALBUMS -> {
                val target =
                    when (difficulty) {
                        Difficulty.EASY -> MIN_VARIETY_ALBUMS
                        Difficulty.MEDIUM -> calibrate(baseSongs, 0.25f * mult, 4).coerceIn(3, 4)
                        else -> calibrate(baseSongs, 0.35f * mult, MAX_VARIETY_ALBUMS).coerceIn(4, MAX_VARIETY_ALBUMS)
                    }
                createVarietyAlbumsChallenge(dateString, difficulty, target)
            }

            ChallengeType.VARIETY_DECADES -> {
                val available = (metrics?.availableDecadesCount ?: 2).coerceAtLeast(2)
                val target =
                    if (difficulty == Difficulty.HARD) {
                        available.coerceIn(3, 4)
                    } else {
                        2
                    }
                createVarietyDecadesChallenge(dateString, difficulty, target)
            }

            ChallengeType.DISCOVERY_TRACKS -> {
                val target =
                    when (difficulty) {
                        Difficulty.EASY -> calibrate(baseSongs, 0.25f * mult, 4).coerceIn(MIN_NEW_TRACKS, 4)
                        Difficulty.MEDIUM -> calibrate(baseSongs, 0.35f * mult, 7).coerceIn(4, 7)
                        else -> calibrate(baseSongs, 0.50f * mult, MAX_NEW_TRACKS).coerceIn(6, MAX_NEW_TRACKS)
                    }
                createDiscoveryTracksChallenge(dateString, difficulty, target)
            }

            ChallengeType.DISCOVERY_ARTISTS -> {
                val target =
                    if (difficulty == Difficulty.MEDIUM) {
                        calibrate(baseArtists, 0.35f * mult, 4).coerceIn(MIN_NEW_ARTISTS, 4)
                    } else {
                        calibrate(baseArtists, 0.50f * mult, MAX_NEW_ARTISTS).coerceIn(MIN_NEW_ARTISTS, MAX_NEW_ARTISTS)
                    }
                createDiscoveryArtistsChallenge(dateString, difficulty, target)
            }

            ChallengeType.DISCOVERY_GENRES -> {
                val target =
                    when (difficulty) {
                        Difficulty.EASY -> MIN_NEW_GENRES
                        Difficulty.MEDIUM -> calibrate(baseArtists, 0.30f * mult, MAX_NEW_GENRES).coerceIn(MIN_NEW_GENRES, MAX_NEW_GENRES)
                        else -> calibrate(baseArtists, 0.45f * mult, MAX_NEW_GENRES).coerceIn(2, MAX_NEW_GENRES)
                    }
                createDiscoveryGenresChallenge(dateString, difficulty, target)
            }

            ChallengeType.DISCOVERY_VAULT -> {
                val cap = (metrics?.dormantTrackCount ?: MIN_VAULT_REVISITS).coerceAtMost(MAX_VAULT_REVISITS)
                val target =
                    when (difficulty) {
                        Difficulty.EASY -> MIN_VAULT_REVISITS.coerceAtMost(cap)
                        Difficulty.MEDIUM -> calibrate(baseSongs, 0.25f * mult, minOf(5, cap)).coerceIn(MIN_VAULT_REVISITS, minOf(5, cap).coerceAtLeast(MIN_VAULT_REVISITS))
                        else -> calibrate(baseSongs, 0.40f * mult, cap).coerceIn(minOf(4, cap), cap.coerceAtLeast(MIN_VAULT_REVISITS))
                    }
                createDiscoveryVaultChallenge(dateString, difficulty, target)
            }

            ChallengeType.EXPLORE_ARTIST -> {
                val artist = pickCandidate(metrics?.topArtists.orEmpty(), recentMetadata, rng) ?: "a favorite artist"
                val target =
                    if (difficulty == Difficulty.HARD) {
                        calibrate(baseSongs, 0.65f * mult, MAX_EXPLORATION_SONGS).coerceIn(5, MAX_EXPLORATION_SONGS)
                    } else {
                        calibrate(baseSongs, 0.45f * mult, 8).coerceIn(3, 8)
                    }
                createExplorationArtistChallenge(dateString, difficulty, target, artist)
            }

            ChallengeType.EXPLORE_GENRE -> {
                val genre = pickCandidate(metrics?.topGenres.orEmpty(), recentMetadata, rng) ?: "Indie"
                val target =
                    if (difficulty == Difficulty.EASY) {
                        calibrate(baseSongs, 0.35f * mult, 6).coerceIn(3, 6)
                    } else {
                        calibrate(baseSongs, 0.50f * mult, MAX_EXPLORATION_SONGS).coerceIn(4, MAX_EXPLORATION_SONGS)
                    }
                createExplorationGenreChallenge(dateString, difficulty, target, genre)
            }

            ChallengeType.EXPLORE_ALBUM -> {
                val albums = metrics?.topAlbums?.filter { it.knownTracks >= 2 }.orEmpty()
                val chosenTitle = pickCandidate(albums.map { it.title }, recentMetadata, rng)
                val chosen = albums.firstOrNull { it.title == chosenTitle } ?: AlbumCandidate(chosenTitle ?: "Album", 4)
                val maxTracks = chosen.knownTracks.coerceIn(2, MAX_EXPLORATION_SONGS)
                val desired =
                    if (difficulty == Difficulty.HARD) {
                        calibrate(baseSongs, 0.65f * mult, MAX_EXPLORATION_SONGS).coerceAtLeast(4)
                    } else {
                        calibrate(baseSongs, 0.45f * mult, 8).coerceAtLeast(3)
                    }
                val target = desired.coerceAtMost(maxTracks).coerceAtLeast(2)
                createExplorationAlbumChallenge(dateString, difficulty, target, chosen.title)
            }

            ChallengeType.EXPLORE_THROWBACK -> {
                val artist = pickCandidate(metrics?.dormantArtists.orEmpty(), recentMetadata, rng) ?: "an old favorite"
                val target =
                    if (difficulty == Difficulty.HARD) {
                        calibrate(baseSongs, 0.50f * mult, 8).coerceIn(4, 8)
                    } else {
                        calibrate(baseSongs, 0.35f * mult, 6).coerceIn(3, 6)
                    }
                createExplorationThrowbackChallenge(dateString, difficulty, target, artist)
            }

            ChallengeType.TIME_WINDOW -> {
                val anchorHour = pickWindowAnchorHour(metrics?.typicalStartHour, metrics?.peakListeningHour, rng)
                createTimeWindowChallenge(dateString, anchorHour)
            }

            ChallengeType.TIME_DAYPARTS -> {
                val target = if (difficulty == Difficulty.HARD) 3 else 2
                createTimeDaypartsChallenge(dateString, difficulty, target)
            }
        }

    private fun pickWindowAnchorHour(
        typicalStartHour: Int?,
        peakListeningHour: Int?,
        rng: DeterministicRng,
    ): Int? {
        if (typicalStartHour == null) return peakListeningHour
        if (peakListeningHour != null && abs(peakListeningHour - typicalStartHour) >= 3 && rng.nextDouble() < 0.40) {
            return peakListeningHour
        }
        return typicalStartHour
    }

    private fun pickCandidate(
        candidates: List<String>,
        recentMetadata: Set<String>,
        rng: DeterministicRng,
    ): String? {
        if (candidates.isEmpty()) return null
        val fresh = candidates.filter { it.trim().lowercase() !in recentMetadata }
        val pool = fresh.ifEmpty { candidates }
        val weights = pool.indices.map { idx -> 1.0 / (1.0 + 0.25 * idx) }
        val total = weights.sum()
        var roll = rng.nextDouble() * total
        for (i in pool.indices) {
            roll -= weights[i]
            if (roll <= 0.0) return pool[i]
        }
        return pool.last()
    }

    private fun calibrate(
        base: Int,
        multiplier: Float,
        maxCap: Int,
    ): Int = (base * multiplier).roundToInt().coerceAtMost(maxCap)

    private fun roundToNearest5(value: Int): Int = ((value + 2) / 5) * 5

    private fun parseDayOfWeek(dateString: String): DayOfWeek? =
        runCatching { LocalDate.parse(dateString).dayOfWeek }.getOrNull()

    // Challenge Factories

    /**
     * Deterministic XP reward per (date, challengeId) so regenerating the same day produces
     * identical rewards. High-effort challenge types bias toward the upper rewards of their tier.
     */
    private fun getReward(
        difficulty: String,
        dateString: String,
        challengeId: String,
        highEffort: Boolean = false,
    ): Int {
        val options =
            when (difficulty) {
                Difficulty.EASY -> listOf(15, 20, 25)
                Difficulty.MEDIUM -> listOf(30, 40, 50)
                Difficulty.HARD -> listOf(60, 80, 100)
                else -> return 20
            }
        val hash = fnv1a64("$dateString|$challengeId")
        return if (highEffort) {
            val upper = options.subList(1, options.size)
            upper[((hash ushr 1) % upper.size.toLong()).toInt()]
        } else {
            options[((hash ushr 1) % options.size.toLong()).toInt()]
        }
    }

    private fun createVolumeSongsChallenge(
        date: String,
        difficulty: String,
        target: Int,
    ): DailyChallenge {
        val id = "volume_songs_$difficulty"
        return DailyChallenge(
            challengeId = id,
            date = date,
            title = "$target-Song Sprint",
            description = "Listen to $target songs today.",
            xpReward = getReward(difficulty, date, id),
            targetValue = target,
            category = Category.VOLUME,
            difficulty = difficulty,
        )
    }

    private fun createVolumeMinsChallenge(
        date: String,
        difficulty: String,
        target: Int,
    ): DailyChallenge {
        val id = "volume_mins_$difficulty"
        return DailyChallenge(
            challengeId = id,
            date = date,
            title = "Audio Immersion",
            description = "Listen for a total of $target minutes today.",
            xpReward = getReward(difficulty, date, id),
            targetValue = target,
            category = Category.VOLUME,
            difficulty = difficulty,
        )
    }

    private fun createVolumeUniqueTracksChallenge(
        date: String,
        difficulty: String,
        target: Int,
    ): DailyChallenge {
        val id = "volume_unique_tracks_$difficulty"
        return DailyChallenge(
            challengeId = id,
            date = date,
            title = "Zero Repeats",
            description = "Play $target different songs today.",
            xpReward = getReward(difficulty, date, id),
            targetValue = target,
            category = Category.VOLUME,
            difficulty = difficulty,
        )
    }

    private fun createFocusFullPlaysChallenge(
        date: String,
        difficulty: String,
        target: Int,
    ): DailyChallenge {
        val id = "focus_full_plays_$difficulty"
        return DailyChallenge(
            challengeId = id,
            date = date,
            title = "Front to Back",
            description = "Finish $target songs from start to finish without skipping.",
            xpReward = getReward(difficulty, date, id),
            targetValue = target,
            category = Category.FOCUS,
            difficulty = difficulty,
        )
    }

    private fun createFocusNoSkipStreakChallenge(
        date: String,
        difficulty: String,
        target: Int,
    ): DailyChallenge {
        val id = "focus_no_skip_streak_$difficulty"
        return DailyChallenge(
            challengeId = id,
            date = date,
            title = "Unbroken Flow",
            description = "Complete $target full songs in a row with no skips.",
            xpReward = getReward(difficulty, date, id, highEffort = true),
            targetValue = target,
            category = Category.FOCUS,
            difficulty = difficulty,
        )
    }

    private fun createFocusSessionChallenge(
        date: String,
        difficulty: String,
        target: Int,
    ): DailyChallenge {
        val id = "focus_session_$difficulty"
        return DailyChallenge(
            challengeId = id,
            date = date,
            title = "Deep Session",
            description = "Stay locked in for a continuous $target-minute listening session.",
            xpReward = getReward(difficulty, date, id),
            targetValue = target,
            category = Category.FOCUS,
            difficulty = difficulty,
        )
    }

    private fun createVarietyArtistsChallenge(
        date: String,
        difficulty: String,
        target: Int,
    ): DailyChallenge {
        val id = "variety_artists_$difficulty"
        return DailyChallenge(
            challengeId = id,
            date = date,
            title = "Broad Horizons",
            description = "Listen to $target different artists today.",
            xpReward = getReward(difficulty, date, id),
            targetValue = target,
            category = Category.VARIETY,
            difficulty = difficulty,
        )
    }

    private fun createVarietyGenresChallenge(
        date: String,
        difficulty: String,
        target: Int,
    ): DailyChallenge {
        val id = "variety_genres_$difficulty"
        return DailyChallenge(
            challengeId = id,
            date = date,
            title = "Genre Mixer",
            description = "Listen across $target different genres today.",
            xpReward = getReward(difficulty, date, id),
            targetValue = target,
            category = Category.VARIETY,
            difficulty = difficulty,
        )
    }

    private fun createVarietyAlbumsChallenge(
        date: String,
        difficulty: String,
        target: Int,
    ): DailyChallenge {
        val id = "variety_albums_$difficulty"
        return DailyChallenge(
            challengeId = id,
            date = date,
            title = "Album Anchor",
            description = "Play $target different songs from the same album today.",
            xpReward = getReward(difficulty, date, id),
            targetValue = target,
            category = Category.VARIETY,
            difficulty = difficulty,
        )
    }

    private fun createVarietyDecadesChallenge(
        date: String,
        difficulty: String,
        target: Int,
    ): DailyChallenge {
        val id = "variety_decades_$difficulty"
        return DailyChallenge(
            challengeId = id,
            date = date,
            title = "Time Traveler",
            description = "Play music from $target different decades today.",
            xpReward = getReward(difficulty, date, id, highEffort = true),
            targetValue = target,
            category = Category.VARIETY,
            difficulty = difficulty,
        )
    }

    private fun createDiscoveryTracksChallenge(
        date: String,
        difficulty: String,
        target: Int,
    ): DailyChallenge {
        val id = "discovery_tracks_$difficulty"
        return DailyChallenge(
            challengeId = id,
            date = date,
            title = "Fresh Cuts",
            description = "Listen to $target songs you have never played before.",
            xpReward = getReward(difficulty, date, id),
            targetValue = target,
            category = Category.DISCOVERY,
            difficulty = difficulty,
        )
    }

    private fun createDiscoveryArtistsChallenge(
        date: String,
        difficulty: String,
        target: Int,
    ): DailyChallenge {
        val id = "discovery_artists_$difficulty"
        return DailyChallenge(
            challengeId = id,
            date = date,
            title = "Talent Scout",
            description = "Discover and listen to $target new artists.",
            xpReward = getReward(difficulty, date, id, highEffort = true),
            targetValue = target,
            category = Category.DISCOVERY,
            difficulty = difficulty,
        )
    }

    private fun createDiscoveryGenresChallenge(
        date: String,
        difficulty: String,
        target: Int,
    ): DailyChallenge {
        val id = "discovery_genres_$difficulty"
        val noun = if (target == 1) "genre" else "genres"
        return DailyChallenge(
            challengeId = id,
            date = date,
            title = "Sound Explorer",
            description = "Explore $target new $noun you haven't heard before.",
            xpReward = getReward(difficulty, date, id),
            targetValue = target,
            category = Category.DISCOVERY,
            difficulty = difficulty,
        )
    }

    private fun createDiscoveryVaultChallenge(
        date: String,
        difficulty: String,
        target: Int,
    ): DailyChallenge {
        val id = "discovery_vault_$difficulty"
        return DailyChallenge(
            challengeId = id,
            date = date,
            title = "Dust Off the Vault",
            description = "Revisit $target songs you haven't played in over 30 days.",
            xpReward = getReward(difficulty, date, id),
            targetValue = target,
            category = Category.DISCOVERY,
            difficulty = difficulty,
        )
    }

    private fun createExplorationArtistChallenge(
        date: String,
        difficulty: String,
        target: Int,
        artist: String,
    ): DailyChallenge {
        val id = "explore_artist_${slug(artist)}"
        return DailyChallenge(
            challengeId = id,
            date = date,
            title = "Deep Dive: $artist",
            description = "Listen to $target songs by $artist.",
            xpReward = getReward(difficulty, date, id),
            targetValue = target,
            category = Category.EXPLORATION,
            difficulty = difficulty,
            targetMetadata = artist,
        )
    }

    private fun createExplorationGenreChallenge(
        date: String,
        difficulty: String,
        target: Int,
        genre: String,
    ): DailyChallenge {
        val displayGenre = genre.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        val id = "explore_genre_${slug(genre)}"
        return DailyChallenge(
            challengeId = id,
            date = date,
            title = "Genre Focus: $displayGenre",
            description = "Vibe out to $target $displayGenre songs.",
            xpReward = getReward(difficulty, date, id),
            targetValue = target,
            category = Category.EXPLORATION,
            difficulty = difficulty,
            targetMetadata = genre,
        )
    }

    private fun createExplorationAlbumChallenge(
        date: String,
        difficulty: String,
        target: Int,
        albumTitle: String,
    ): DailyChallenge {
        val id = "explore_album_${slug(albumTitle)}"
        return DailyChallenge(
            challengeId = id,
            date = date,
            title = "Album Spotlight: $albumTitle",
            description = "Play $target different songs from $albumTitle.",
            xpReward = getReward(difficulty, date, id),
            targetValue = target,
            category = Category.EXPLORATION,
            difficulty = difficulty,
            targetMetadata = albumTitle,
        )
    }

    private fun createExplorationThrowbackChallenge(
        date: String,
        difficulty: String,
        target: Int,
        artist: String,
    ): DailyChallenge {
        val id = "explore_throwback_${slug(artist)}"
        return DailyChallenge(
            challengeId = id,
            date = date,
            title = "Throwback: $artist",
            description = "Reconnect with $target songs by $artist (unplayed in 30+ days).",
            xpReward = getReward(difficulty, date, id, highEffort = true),
            targetValue = target,
            category = Category.EXPLORATION,
            difficulty = difficulty,
            targetMetadata = artist,
        )
    }

    /**
     * Personalized 3-hour listening window challenge. Uses the user's typical start or peak
     * hour to pick an achievable window, falling back to 7-10 AM when there's no history.
     */
    private fun createTimeWindowChallenge(
        date: String,
        anchorHour: Int?,
    ): DailyChallenge {
        val start: Int
        val end: Int
        val id: String
        val title: String

        if (anchorHour != null && anchorHour in 0..23) {
            start = (anchorHour - 1).coerceIn(EARLIEST_WINDOW_START_HOUR, LATEST_WINDOW_END_HOUR - 2)
            end = (start + 3).coerceAtMost(LATEST_WINDOW_END_HOUR)
            when {
                end <= 12 -> {
                    id = "time_early_bird"
                    title = "Early Bird"
                }

                start >= 17 -> {
                    id = "time_night_owl"
                    title = "Night Owl"
                }

                else -> {
                    id = "time_prime_time"
                    title = "Prime Time"
                }
            }
        } else {
            start = DEFAULT_WINDOW_START_HOUR
            end = DEFAULT_WINDOW_END_HOUR
            id = "time_early_bird"
            title = "Early Bird"
        }

        return DailyChallenge(
            challengeId = id,
            date = date,
            title = title,
            description = "Listen to $TIME_WINDOW_TARGET_SONGS songs between ${formatHour(start)} and ${formatHour(end)}.",
            xpReward = getReward(Difficulty.MEDIUM, date, id),
            targetValue = TIME_WINDOW_TARGET_SONGS,
            category = Category.TIME,
            difficulty = Difficulty.MEDIUM,
            targetMetadata = "$start,$end",
        )
    }

    private fun createTimeDaypartsChallenge(
        date: String,
        difficulty: String,
        target: Int,
    ): DailyChallenge {
        val id = "time_dayparts_$difficulty"
        return DailyChallenge(
            challengeId = id,
            date = date,
            title = "All-Day Rhythm",
            description = "Listen during $target different parts of the day (morning, afternoon, evening, night).",
            xpReward = getReward(difficulty, date, id, highEffort = true),
            targetValue = target,
            category = Category.TIME,
            difficulty = difficulty,
        )
    }

    /** Stable, deterministic slug for challenge IDs - lowercase alphanumeric, no hash collisions. */
    private fun slug(value: String): String =
        value
            .lowercase()
            .map { if (it.isLetterOrDigit()) it else '_' }
            .joinToString("")
            .replace(Regex("_+"), "_")
            .trim('_')
            .ifEmpty { "x" }

    private fun formatHour(hour: Int): String {
        val h = hour % 24
        val suffix = if (h < 12) "AM" else "PM"
        val display =
            when {
                h == 0 -> 12
                h > 12 -> h - 12
                else -> h
            }
        return "$display $suffix"
    }

    private fun fnv1a64(input: String): Long {
        var hash = -0x340d631b7bdddcdbL // 14695981039346656037UL
        for (ch in input) {
            hash = hash xor ch.code.toLong()
            hash *= 0x100000001b3L
        }
        return hash
    }

    /**
     * Deterministic SplitMix64 PRNG seeded from [seedString] so consecutive days have independent
     * uniform draws while regenerating the same day stays 100% reproducible.
     */
    private class DeterministicRng(seedString: String) {
        private var state: Long = fnv1a64(seedString)

        fun nextLong(): Long {
            state += -0x61c8864680b583ebL // 0x9e3779b97f4a7c15UL
            var z = state
            z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L // 0xbf58476d1ce4e5b9UL
            z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L // 0x94d049bb133111ebUL
            return z xor (z ushr 31)
        }

        fun nextDouble(): Double {
            // 53-bit precision uniform [0.0, 1.0)
            val bits = nextLong() ushr 11
            return bits.toDouble() / (1L shl 53).toDouble()
        }

        fun nextInt(bound: Int): Int {
            require(bound > 0)
            return ((nextLong() ushr 1) % bound.toLong()).toInt()
        }
    }
}
