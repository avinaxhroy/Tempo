package me.avinas.tempo.data.stats

import me.avinas.tempo.data.local.LocalTimeSql
import me.avinas.tempo.data.local.dao.StreakDayRecord
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlin.math.floor
import kotlin.math.pow

/**
 * Core engine for the gamification system.
 * 
 * Handles XP calculation, level computation, and badge definitions.
 * All logic is deterministic. XP can always be recomputed from listening history.
 * 
 * Level formula: xpForLevel(n) = floor(130 * n^1.5)
 * This creates an exponential curve with no cap:
 *   Level 10 = 4,110 XP       Level 50 = 45,961 XP
 *   Level 25 = 16,250 XP      Level 100 = 130,000 XP
 */
object GamificationEngine {

    // XP Constants
    const val XP_FULL_PLAY = 10L    // ≥80% completion
    const val XP_PARTIAL_PLAY = 3L  // 30-79% completion
    const val XP_SKIPPED = 0L       // <30% completion

    // Anti-gaming: max plays of the *same track* per calendar day that contribute XP.
    // Additional plays are still recorded (stats stay accurate) but earn 0 XP.
    const val MAX_XP_PLAYS_PER_TRACK_PER_DAY = 3

    // Discovery
    const val XP_NEW_ARTIST = 20L

    // Daily Challenge Full-Sweep Bonus (awarded per day where all >=4 daily challenges are completed)
    const val DAILY_SWEEP_BONUS_XP = 50L

    private const val MAX_COMPUTABLE_LEVEL = 1_000_000
    
    // Level Computation
    
    /**
     * Cumulative XP required to reach a given level.
     * Uses formula: floor(130 * level^1.5)
     */
    fun cumulativeXpForLevel(level: Int): Long {
        if (level <= 0) return 0
        val clamped = level.coerceAtMost(MAX_COMPUTABLE_LEVEL)
        val raw = floor(130.0 * clamped.toDouble().pow(1.5))
        return if (raw >= Long.MAX_VALUE.toDouble()) Long.MAX_VALUE else raw.toLong()
    }
    
    /**
     * Compute the current level for a given total XP.
     * Returns level number (0 = haven't reached level 1 yet).
     */
    fun computeLevel(totalXp: Long): Int {
        if (totalXp <= 0) return 0
        var level = floor((totalXp.toDouble() / 130.0).pow(2.0 / 3.0))
            .toInt()
            .coerceIn(0, MAX_COMPUTABLE_LEVEL)
        while (level > 0 && cumulativeXpForLevel(level) > totalXp) {
            level--
        }
        while (level < MAX_COMPUTABLE_LEVEL && cumulativeXpForLevel(level + 1) <= totalXp) {
            level++
        }
        return level
    }
    
    /**
     * Given total XP, compute full level state.
     */
    fun computeLevelState(totalXp: Long): LevelState {
        val level = computeLevel(totalXp)
        val xpForCurrent = cumulativeXpForLevel(level)
        val xpForNext = cumulativeXpForLevel(level + 1)
        return LevelState(
            level = level,
            totalXp = totalXp,
            xpForCurrentLevel = xpForCurrent,
            xpForNextLevel = xpForNext
        )
    }
    
    /**
     * Calculate total XP from play counts and discovery.
     */
    fun calculateXp(fullPlayCount: Int, partialPlayCount: Int, uniqueArtistCount: Int = 0): Long {
        return (fullPlayCount * XP_FULL_PLAY) + 
               (partialPlayCount * XP_PARTIAL_PLAY) +
               (uniqueArtistCount * XP_NEW_ARTIST)
    }
    
    const val MAX_TIMEZONE_SKIP_ELAPSED_MS = 36L * 60L * 60L * 1000L
    const val LATEST_OFFSET_FUTURE_TOLERANCE_MS = 24L * 60L * 60L * 1000L
    const val MIN_EASTWARD_JUMP_MINUTES = 180

    /**
     * Calculate the current and longest listening streak from a descending list of local dates
     * (YYYY-MM-DD), as produced by the timezone-aware date queries.
     *
     * Delegates to [calculateStreakDetails] so all streak consumers share identical rules for
     * westward-travel tolerance (`today + 1`) and future-date filtering.
     */
    fun calculateStreak(
        dates: List<String>,
        today: LocalDate = LocalDate.now(),
    ): StreakInfo {
        if (dates.isEmpty()) return StreakInfo(0, 0)
        val days = dates.mapNotNull { raw ->
            runCatching { LocalDate.parse(raw) }.getOrNull()?.let { StreakDay(date = it) }
        }
        val details = calculateStreakDetails(days, today)
        return StreakInfo(
            currentStreak = details.currentStreak,
            longestStreak = details.longestStreak,
        )
    }

    fun calculateStreakFromRecords(
        records: List<StreakDayRecord>,
        today: LocalDate = LocalDate.now(),
    ): DetailedStreakResult {
        if (records.isEmpty()) return DetailedStreakResult()
        val days = records.mapNotNull { rec ->
            val parsedDate = runCatching { LocalDate.parse(rec.listenDate) }.getOrNull()
                ?: return@mapNotNull null
            StreakDay(
                date = parsedDate,
                minTimestampMs = rec.minTimestamp,
                maxTimestampMs = rec.maxTimestamp,
                firstOffsetMinutes = rec.firstOffsetMinutes,
                lastOffsetMinutes = rec.lastOffsetMinutes,
            )
        }
        return calculateStreakDetails(days, today)
    }

    fun calculateStreakDetails(
        days: List<StreakDay>,
        today: LocalDate = LocalDate.now(),
    ): DetailedStreakResult {
        if (days.isEmpty()) return DetailedStreakResult()

        val mergedByDate = LinkedHashMap<LocalDate, StreakDay>()
        for (day in days) {
            val existing = mergedByDate[day.date]
            if (existing == null) {
                mergedByDate[day.date] = day
            } else {
                val newMinTs = minOfNullable(existing.minTimestampMs, day.minTimestampMs)
                val firstOffset = pickFirstOffset(existing, day)
                val newMaxTs = maxOfNullable(existing.maxTimestampMs, day.maxTimestampMs)
                val lastOffset = pickLastOffset(existing, day)
                mergedByDate[day.date] = StreakDay(
                    date = day.date,
                    minTimestampMs = newMinTs,
                    maxTimestampMs = newMaxTs,
                    firstOffsetMinutes = firstOffset,
                    lastOffsetMinutes = lastOffset,
                )
            }
        }

        val maxAllowedDate = today.plusDays(1)
        val validDays = mergedByDate.values
            .filter { !it.date.isAfter(maxAllowedDate) }
            .sortedByDescending { it.date }

        if (validDays.isEmpty()) return DetailedStreakResult()

        val newest = validDays.first()
        var currentStreak = 0
        var currentStreakStart: LocalDate? = null
        if (!newest.date.isBefore(today.minusDays(1))) {
            currentStreak = 1
            currentStreakStart = newest.date
            for (i in 1 until validDays.size) {
                if (areConsecutive(validDays[i - 1], validDays[i])) {
                    currentStreak++
                    currentStreakStart = validDays[i].date
                } else {
                    break
                }
            }
        }

        var longestStreak = 1
        var longestStart = newest.date
        var longestEnd = newest.date
        var runLength = 1
        var runEnd = newest.date
        var runStart = newest.date

        for (i in 1 until validDays.size) {
            if (areConsecutive(validDays[i - 1], validDays[i])) {
                runLength++
                runStart = validDays[i].date
            } else {
                if (runLength > longestStreak) {
                    longestStreak = runLength
                    longestStart = runStart
                    longestEnd = runEnd
                }
                runLength = 1
                runEnd = validDays[i].date
                runStart = validDays[i].date
            }
        }
        if (runLength > longestStreak) {
            longestStreak = runLength
            longestStart = runStart
            longestEnd = runEnd
        }

        return DetailedStreakResult(
            currentStreak = currentStreak,
            longestStreak = longestStreak,
            currentStreakStartDate = currentStreakStart,
            longestStreakStartDate = longestStart,
            longestStreakEndDate = longestEnd,
            lastStreakDate = newest.date,
            totalActiveDays = validDays.size,
        )
    }

    private fun areConsecutive(newer: StreakDay, older: StreakDay): Boolean {
        val gap = ChronoUnit.DAYS.between(older.date, newer.date)
        if (gap == 1L) return true
        if (gap != 2L) return false

        val olderMaxTs = older.maxTimestampMs ?: return false
        val newerMinTs = newer.minTimestampMs ?: return false
        if (olderMaxTs <= 0L || newerMinTs <= 0L) return false
        val olderOffset = older.lastOffsetMinutes ?: return false
        val newerOffset = newer.firstOffsetMinutes ?: return false

        if (olderOffset !in LocalTimeSql.MIN_VALID_OFFSET_MINUTES..LocalTimeSql.MAX_VALID_OFFSET_MINUTES) return false
        if (newerOffset !in LocalTimeSql.MIN_VALID_OFFSET_MINUTES..LocalTimeSql.MAX_VALID_OFFSET_MINUTES) return false
        if (newerOffset - olderOffset < MIN_EASTWARD_JUMP_MINUTES) return false

        val elapsed = newerMinTs - olderMaxTs
        if (elapsed < 0L || elapsed > MAX_TIMEZONE_SKIP_ELAPSED_MS) return false

        val olderInNewerZone = Instant.ofEpochMilli(olderMaxTs)
            .atOffset(ZoneOffset.ofTotalSeconds(newerOffset * 60))
            .toLocalDate()
        val newerInOlderZone = Instant.ofEpochMilli(newerMinTs)
            .atOffset(ZoneOffset.ofTotalSeconds(olderOffset * 60))
            .toLocalDate()

        return ChronoUnit.DAYS.between(olderInNewerZone, newer.date) <= 1L ||
            ChronoUnit.DAYS.between(older.date, newerInOlderZone) <= 1L
    }

    private fun pickFirstOffset(a: StreakDay, b: StreakDay): Int? {
        val aTs = a.minTimestampMs
        val bTs = b.minTimestampMs
        return when {
            aTs != null && bTs != null -> when {
                aTs < bTs -> a.firstOffsetMinutes ?: b.firstOffsetMinutes
                bTs < aTs -> b.firstOffsetMinutes ?: a.firstOffsetMinutes
                else -> a.firstOffsetMinutes ?: b.firstOffsetMinutes
            }
            aTs != null -> a.firstOffsetMinutes ?: b.firstOffsetMinutes
            bTs != null -> b.firstOffsetMinutes ?: a.firstOffsetMinutes
            else -> a.firstOffsetMinutes ?: b.firstOffsetMinutes
        }
    }

    private fun pickLastOffset(a: StreakDay, b: StreakDay): Int? {
        val aTs = a.maxTimestampMs
        val bTs = b.maxTimestampMs
        return when {
            aTs != null && bTs != null -> when {
                aTs > bTs -> a.lastOffsetMinutes ?: b.lastOffsetMinutes
                bTs > aTs -> b.lastOffsetMinutes ?: a.lastOffsetMinutes
                else -> a.lastOffsetMinutes ?: b.lastOffsetMinutes
            }
            aTs != null -> a.lastOffsetMinutes ?: b.lastOffsetMinutes
            bTs != null -> b.lastOffsetMinutes ?: a.lastOffsetMinutes
            else -> a.lastOffsetMinutes ?: b.lastOffsetMinutes
        }
    }

    private fun minOfNullable(a: Long?, b: Long?): Long? = when {
        a == null -> b
        b == null -> a
        else -> minOf(a, b)
    }

    private fun maxOfNullable(a: Long?, b: Long?): Long? = when {
        a == null -> b
        b == null -> a
        else -> maxOf(a, b)
    }
    
    // Titles
    fun computeTitle(level: Int, uniqueArtists: Int): String {
        return when {
            level >= 150 && uniqueArtists >= 2000 -> "Sound God"
            level >= 100 && uniqueArtists >= 1000 -> "Audiophile"
            level >= 75 && uniqueArtists >= 750 -> "Music Legend"
            level >= 50 && uniqueArtists >= 500 -> "Music Connoisseur"
            level >= 35 && uniqueArtists >= 250 -> "Dedicated Listener"
            level >= 20 && uniqueArtists >= 100 -> "Music Enthusiast"
            level >= 10 && uniqueArtists >= 50 -> "Music Fan"
            level >= 5 && uniqueArtists >= 10 -> "Casual Listener"
            else -> "Newcomer"
        }
    }

    // Badge Rarity
    enum class BadgeRarity(val label: String, val xpPerStar: Int, val sortWeight: Int) {
        COMMON("Common", 25, 0),
        RARE("Rare", 75, 1),
        EPIC("Epic", 200, 2),
        LEGENDARY("Legendary", 500, 3),
        MYTHIC("Mythic", 1500, 4)
    }

    val BADGE_RARITY: Map<String, BadgeRarity> = mapOf(
        // Milestones
        "first_play"     to BadgeRarity.COMMON,
        "plays_100"      to BadgeRarity.COMMON,
        "plays_500"      to BadgeRarity.RARE,
        "plays_1000"     to BadgeRarity.RARE,
        "plays_5000"     to BadgeRarity.EPIC,
        "plays_10000"    to BadgeRarity.LEGENDARY,
        // Time
        "time_1h"        to BadgeRarity.COMMON,
        "time_24h"       to BadgeRarity.COMMON,
        "time_100h"      to BadgeRarity.RARE,
        "time_500h"      to BadgeRarity.EPIC,
        // Streaks
        "streak_7"       to BadgeRarity.COMMON,
        "streak_30"      to BadgeRarity.RARE,
        "streak_100"     to BadgeRarity.EPIC,
        "streak_365"     to BadgeRarity.MYTHIC,
        // Discovery
        "artists_10"     to BadgeRarity.COMMON,
        "artists_50"     to BadgeRarity.RARE,
        "artists_100"    to BadgeRarity.RARE,
        "genres_10"      to BadgeRarity.COMMON,
        "genres_25"      to BadgeRarity.RARE,
        // Engagement
        "night_owl"      to BadgeRarity.RARE,
        "early_bird"     to BadgeRarity.RARE,
        "marathon"       to BadgeRarity.EPIC,
        // Level
        "level_5"        to BadgeRarity.COMMON,
        "level_10"       to BadgeRarity.COMMON,
        "level_25"       to BadgeRarity.RARE,
        "level_50"       to BadgeRarity.EPIC,
        "level_75"       to BadgeRarity.EPIC,
        "level_100"      to BadgeRarity.MYTHIC
    )

    fun getRarity(badgeId: String): BadgeRarity = BADGE_RARITY[badgeId] ?: BadgeRarity.COMMON

    fun getBadgeXpContribution(badgeId: String, stars: Int): Long =
        getRarity(badgeId).xpPerStar.toLong() * stars.coerceAtLeast(0)

    // Badge Definitions
    //
    // Each badge carries an explicit [fiveStarThreshold] — the raw progress needed for ★5.
    // Tiers ★2–★4 are interpolated geometrically between the ★1 unlock ([threshold]) and this
    // target (see [starThresholds]). We do not scale a single global multiplier
    // across all badges: a uniform ladder multiplies the base, so a large-base badge such as
    // plays_10000 (10,000 plays) would demand 500,000 plays (≈45 years) for ★5, and the LEVEL
    // badges would demand thousands of levels (level_100 ★5 → level 5,000 ≈ 400 years).
    // Instead every badge now tops out at a reachable ceiling (≤ ~5 years of
    // dedicated listening for the very hardest MYTHIC badge), so stars stay aspirational
    // without becoming impossible.
    val ALL_BADGE_DEFINITIONS: List<BadgeDefinition> = listOf(
        // Milestones
        BadgeDefinition("first_play", "First Note", "Your musical journey begins", "music_note", "MILESTONE", 1, 1, BadgeRarity.COMMON),
        BadgeDefinition("plays_100", "Century", "Play 100 songs", "century", "MILESTONE", 100, 2_000, BadgeRarity.COMMON),
        BadgeDefinition("plays_500", "Sound Pilgrim", "Journey through 500 tracks", "star_half", "MILESTONE", 500, 6_000, BadgeRarity.RARE),
        BadgeDefinition("plays_1000", "Grand Maestro", "Master 1,000 tracks", "star", "MILESTONE", 1_000, 12_000, BadgeRarity.RARE),
        BadgeDefinition("plays_5000", "Virtuoso", "Conquer 5,000 tracks", "diamond", "MILESTONE", 5_000, 25_000, BadgeRarity.EPIC),
        BadgeDefinition("plays_10000", "Legendary", "Transcend 10,000 tracks", "emoji_events", "MILESTONE", 10_000, 35_000, BadgeRarity.LEGENDARY),

        // Time
        BadgeDefinition("time_1h", "First Hour", "Your first hour of music", "timer", "TIME", 1, 1, BadgeRarity.COMMON),
        BadgeDefinition("time_24h", "Day Tripper", "A full day's worth of music", "schedule", "TIME", 24, 500, BadgeRarity.COMMON),
        BadgeDefinition("time_100h", "Centurion", "100 hours of listening", "hourglass_full", "TIME", 100, 1_500, BadgeRarity.RARE),
        BadgeDefinition("time_500h", "Sound Sage", "500 hours of listening", "headphones", "TIME", 500, 2_500, BadgeRarity.EPIC),

        // Streaks
        BadgeDefinition("streak_7", "Week Warrior", "7-day listening streak", "local_fire_department", "STREAK", 7, 60, BadgeRarity.COMMON),
        BadgeDefinition("streak_30", "Monthly Maven", "30-day listening streak", "whatshot", "STREAK", 30, 180, BadgeRarity.RARE),
        BadgeDefinition("streak_100", "Ironclad", "100-day listening streak", "military_tech", "STREAK", 100, 365, BadgeRarity.EPIC),
        BadgeDefinition("streak_365", "Year-Round", "365-day listening streak", "auto_awesome", "STREAK", 365, 730, BadgeRarity.MYTHIC),

        // Discovery
        BadgeDefinition("artists_10", "Explorer", "Discover unique artists", "explore", "DISCOVERY", 10, 100, BadgeRarity.COMMON),
        BadgeDefinition("artists_50", "Curator", "Discover 50 unique artists", "collections", "DISCOVERY", 50, 300, BadgeRarity.RARE),
        BadgeDefinition("artists_100", "Connoisseur", "Discover 100 unique artists", "public", "DISCOVERY", 100, 400, BadgeRarity.RARE),
        BadgeDefinition("genres_10", "Genre Hopper", "Explore different genres", "category", "DISCOVERY", 10, 60, BadgeRarity.COMMON),
        BadgeDefinition("genres_25", "Eclectic", "Explore 25+ genres", "palette", "DISCOVERY", 25, 100, BadgeRarity.RARE),

        // Engagement
        BadgeDefinition("night_owl", "Night Owl", "Late-night plays (12–5 AM)", "nightlight", "ENGAGEMENT", 100, 600, BadgeRarity.RARE),
        BadgeDefinition("early_bird", "Early Bird", "Early morning plays (5–8 AM)", "wb_sunny", "ENGAGEMENT", 100, 600, BadgeRarity.RARE),
        BadgeDefinition("marathon", "Marathon", "Complete marathon listening sessions (3+ hours each)", "directions_run", "ENGAGEMENT", 5, 40, BadgeRarity.EPIC),

        // Level Milestones
        BadgeDefinition("level_5", "Rising Star", "Reach Level 5", "grade", "LEVEL", 5, 25, BadgeRarity.COMMON),
        BadgeDefinition("level_10", "Double Digits", "Reach Level 10", "looks_one", "LEVEL", 10, 50, BadgeRarity.COMMON),
        BadgeDefinition("level_25", "Quarter Century", "Reach Level 25", "military_tech", "LEVEL", 25, 100, BadgeRarity.RARE),
        BadgeDefinition("level_50", "Halfway There", "Reach Level 50", "workspace_premium", "LEVEL", 50, 150, BadgeRarity.EPIC),
        BadgeDefinition("level_75", "Elite Listener", "Reach Level 75", "shield", "LEVEL", 75, 200, BadgeRarity.EPIC),
        BadgeDefinition("level_100", "The Centennial", "Reach Level 100", "emoji_events", "LEVEL", 100, 250, BadgeRarity.MYTHIC)
    )

    data class BadgeDefinition(
        val badgeId: String,
        val name: String,
        val description: String,
        val iconName: String,
        val category: String,
        /** Raw progress required to unlock the badge (★1). */
        val threshold: Int,
        /**
         * Raw progress required for ★5. Tiers ★2–★4 are interpolated geometrically between
         * [threshold] and this value. Kept per-badge so a large base can't blow the ladder up.
         */
        val fiveStarThreshold: Int,
        val rarity: BadgeRarity = BadgeRarity.COMMON
    )

    // Star Tiers

    /**
     * Beginner / introductory badges that cap at 1 star.
     * These are participation trophies for onboarding — they should not inflate the star total.
     * In the UI they are shown as "Unlocked" rather than with a 5-star display.
     */
    val BEGINNER_BADGES = setOf("first_play", "time_1h")

    const val MAX_STARS = 5

    /**
     * Compute the five star-tier thresholds for a badge.
     *
     * ★1 is the badge's base [BadgeDefinition.threshold]; ★5 is its explicit
     * [BadgeDefinition.fiveStarThreshold]; ★2–★4 are interpolated geometrically so the curve
     * is smooth and strictly increasing regardless of how large the base is.
     */
    fun starThresholds(def: BadgeDefinition): IntArray {
        val base = def.threshold
        val top = maxOf(def.fiveStarThreshold, base)
        if (top <= base) return IntArray(MAX_STARS) { base }

        val ratio = top.toDouble() / base.toDouble()
        val thresholds = IntArray(MAX_STARS)
        var previous = 0
        for (i in 0 until MAX_STARS) {
            var value = Math.round(base * ratio.pow(i / (MAX_STARS - 1).toDouble())).toInt()
            // Guard against rounding collapses on very tight ladders — tiers must strictly rise.
            if (value <= previous) value = previous + 1
            thresholds[i] = value
            previous = value
        }
        // Anchor the final tier exactly on the declared target.
        thresholds[MAX_STARS - 1] = top
        return thresholds
    }

    /**
     * The threshold for a star tier, `star` being 1-5.
     */
    fun getStarThreshold(def: BadgeDefinition, star: Int): Int {
        val thresholds = starThresholds(def)
        return thresholds[(star - 1).coerceIn(0, MAX_STARS - 1)]
    }

    /**
     * Stars earned for `rawProgress`, 0-5. Beginner badges cap at 1 star.
     */
    fun computeStars(rawProgress: Int, def: BadgeDefinition): Int {
        if (def.badgeId in BEGINNER_BADGES) {
            return if (rawProgress >= def.threshold) 1 else 0
        }
        val thresholds = starThresholds(def)
        var stars = 0
        for (threshold in thresholds) {
            if (rawProgress >= threshold) {
                stars++
            } else {
                break
            }
        }
        return stars.coerceIn(0, MAX_STARS)
    }

    /**
     * Get the threshold for the next star, or the max star threshold if already maxed.
     */
    fun getNextStarThreshold(def: BadgeDefinition, currentStars: Int): Int {
        val nextStar = (currentStars + 1).coerceAtMost(MAX_STARS)
        return getStarThreshold(def, nextStar)
    }

    /**
     * Get star-tier description suffix (e.g., "★★★☆☆").
     */
    fun starLabel(stars: Int): String {
        return "★".repeat(stars) + "☆".repeat((MAX_STARS - stars).coerceAtLeast(0))
    }

    data class LevelState(
        val level: Int,
        val totalXp: Long,
        val xpForCurrentLevel: Long,
        val xpForNextLevel: Long
    )
    
    data class StreakInfo(
        val currentStreak: Int,
        val longestStreak: Int
    )

    data class StreakDay(
        val date: LocalDate,
        val minTimestampMs: Long? = null,
        val maxTimestampMs: Long? = null,
        val firstOffsetMinutes: Int? = null,
        val lastOffsetMinutes: Int? = null,
    )

    data class DetailedStreakResult(
        val currentStreak: Int = 0,
        val longestStreak: Int = 0,
        val currentStreakStartDate: LocalDate? = null,
        val longestStreakStartDate: LocalDate? = null,
        val longestStreakEndDate: LocalDate? = null,
        val lastStreakDate: LocalDate? = null,
        val totalActiveDays: Int = 0,
    )
}
