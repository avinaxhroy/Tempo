package me.avinas.tempo.data.local.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Single-row table tracking the user's XP and level.
 *
 * XP is computed deterministically from listening history:
 * - Full play (≥80% completion): 10 XP
 * - Partial play (30-79%): 3 XP
 * - Skipped (<30%): 0 XP
 *
 * Level uses an exponential curve: xpForLevel(n) = floor(130 * n^1.5)
 * This means no hardcoded cap. Levels continue infinitely.
 */
@Entity(tableName = "user_level")
data class UserLevel(
    @PrimaryKey val id: Int = 1, // Always 1 (single-row)
    @ColumnInfo(name = "total_xp") val totalXp: Long = 0,
    @ColumnInfo(name = "current_level") val currentLevel: Int = 0,
    @ColumnInfo(name = "xp_for_current_level") val xpForCurrentLevel: Long = 0,
    @ColumnInfo(name = "xp_for_next_level") val xpForNextLevel: Long = 130,
    @ColumnInfo(name = "last_xp_awarded_at") val lastXpAwardedAt: Long = 0,
    @ColumnInfo(name = "current_streak") val currentStreak: Int = 0,
    @ColumnInfo(name = "longest_streak") val longestStreak: Int = 0,
    @ColumnInfo(name = "last_streak_date") val lastStreakDate: String = "",
    /**
     * XP carried forward from daily challenges that were pruned (deleted) for storage hygiene.
     * recomputeXpAndLevel() sums xpReward only from live challenge rows, so pruned rows' XP is
     * banked here and added back on every recompute to keep total XP invariant.
     */
    @ColumnInfo(name = "banked_challenge_xp") val bankedChallengeXp: Long = 0,
) {
    /** Progress percentage toward next level (0.0 to 1.0) */
    val levelProgress: Float
        get() {
            val range = xpForNextLevel - xpForCurrentLevel
            if (range <= 0) return 0f
            val progress = totalXp - xpForCurrentLevel
            return (progress.toFloat() / range.toFloat()).coerceIn(0f, 1f)
        }

    /** XP remaining to reach next level */
    val xpRemaining: Long
        get() = (xpForNextLevel - totalXp).coerceAtLeast(0)

    /** User title based on level */
    val title: String
        get() =
            when {
                currentLevel < 5 -> "Newcomer"
                currentLevel < 10 -> "Casual Listener"
                currentLevel < 20 -> "Music Fan"
                currentLevel < 35 -> "Music Enthusiast"
                currentLevel < 50 -> "Dedicated Listener"
                currentLevel < 75 -> "Music Connoisseur"
                currentLevel < 100 -> "Music Legend"
                currentLevel < 150 -> "Audiophile"
                else -> "Sound God"
            }
}

/**
 * Represents a badge (earned or locked) in the gamification system.
 *
 * Badges are awarded for milestones: play counts, listening time,
 * streaks, discovery, engagement patterns, and reaching specific levels.
 */
@Entity(
    tableName = "badges",
    indices = [
        Index(value = ["badge_id"], unique = true),
        Index(value = ["category"]),
        Index(value = ["is_earned"]),
    ],
)
data class Badge(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "badge_id") val badgeId: String,
    val name: String,
    val description: String,
    @ColumnInfo(name = "icon_name") val iconName: String,
    val category: String, // MILESTONE, TIME, STREAK, DISCOVERY, ENGAGEMENT, LEVEL
    @ColumnInfo(name = "earned_at") val earnedAt: Long = 0,
    val progress: Int = 0, // Current progress toward next star
    @ColumnInfo(name = "max_progress") val maxProgress: Int = 1, // Threshold for next star
    @ColumnInfo(name = "is_earned") val isEarned: Boolean = false,
    val stars: Int = 0, // Star count: 0=locked, 1-5=earned stars
    @ColumnInfo(name = "is_acknowledged") val isAcknowledged: Boolean = false, // Track if the user has seen the new star tier
) {
    /** Progress toward next star as a fraction 0.0 to 1.0 */
    val progressFraction: Float
        get() = if (maxProgress > 0) (progress.toFloat() / maxProgress).coerceIn(0f, 1f) else 0f

    /** Whether this badge is fully maxed at 5 stars */
    val isMaxed: Boolean get() = stars >= 5

    /** Star label like "★★★☆☆" */
    val starLabel: String
        get() = "★".repeat(stars) + "☆".repeat((5 - stars).coerceAtLeast(0))
}

/**
 * Represents a daily challenge for gamification.
 */
@Entity(
    tableName = "daily_challenges",
    indices = [
        Index(value = ["date"]),
        Index(value = ["date", "is_completed"]),
        // One row per challenge per day: makes generation idempotent (INSERT OR IGNORE) and
        // prevents the midnight worker/UI race from creating duplicate rows that double-count XP.
        Index(value = ["challenge_id", "date"], unique = true),
    ],
)
data class DailyChallenge(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "challenge_id") val challengeId: String,
    val date: String,
    val title: String,
    val description: String,
    @ColumnInfo(name = "xp_reward") val xpReward: Int,
    @ColumnInfo(name = "target_value") val targetValue: Int,
    @ColumnInfo(name = "current_progress") val currentProgress: Int = 0,
    @ColumnInfo(name = "is_completed") val isCompleted: Boolean = false,
    @ColumnInfo(name = "completed_at") val completedAt: Long = 0,
    val category: String,
    val difficulty: String,
    @ColumnInfo(name = "target_metadata") val targetMetadata: String? = null,
) {
    val progressFraction: Float
        get() = if (targetValue > 0) (currentProgress.toFloat() / targetValue).coerceIn(0f, 1f) else 0f
}
