package me.avinas.tempo.data.local.dao

import androidx.room.*
import kotlinx.coroutines.flow.Flow
import me.avinas.tempo.data.local.LocalTimeSql
import me.avinas.tempo.data.local.entities.Badge
import me.avinas.tempo.data.local.entities.DailyChallenge
import me.avinas.tempo.data.local.entities.UserLevel

data class TodayPlaySnapshot(
    val timestamp: Long,
    val playDuration: Long,
    val completionPercentage: Int,
    @ColumnInfo(name = "was_skipped") val wasSkipped: Boolean,
    @ColumnInfo(name = "session_id") val sessionId: String?,
)

data class DailyAudibleTotal(
    @ColumnInfo(name = "listen_date") val listenDate: String,
    @ColumnInfo(name = "play_count") val playCount: Int,
    @ColumnInfo(name = "total_time_ms") val totalTimeMs: Long,
)

data class DailyArtistCount(
    @ColumnInfo(name = "listen_date") val listenDate: String,
    @ColumnInfo(name = "unique_artists") val uniqueArtists: Int,
)

data class ChallengeTrackItem(
    @ColumnInfo(name = "track_id") val trackId: Long,
    val title: String,
    val artist: String,
    val album: String?,
    @ColumnInfo(name = "album_art_url") val albumArtUrl: String?,
    @ColumnInfo(name = "play_count") val playCount: Int,
    val genres: String? = null,
    val tags: String? = null,
    @ColumnInfo(name = "release_year") val releaseYear: Int? = null,
)

@Dao
interface GamificationDao {
    // UserLevel
    @Query("SELECT * FROM user_level WHERE id = 1")
    suspend fun getUserLevel(): UserLevel?

    @Query("SELECT * FROM user_level WHERE id = 1")
    fun observeUserLevel(): Flow<UserLevel?>

    @Upsert
    suspend fun upsertUserLevel(userLevel: UserLevel)

    // Badges
    @Query("SELECT * FROM badges ORDER BY earned_at DESC")
    suspend fun getAllBadges(): List<Badge>

    @Query("SELECT * FROM badges WHERE is_earned = 1 ORDER BY earned_at DESC")
    suspend fun getEarnedBadges(): List<Badge>

    @Query("SELECT * FROM badges ORDER BY is_earned DESC, stars DESC, category ASC, max_progress ASC")
    fun observeAllBadges(): Flow<List<Badge>>

    @Query("SELECT * FROM badges WHERE is_earned = 1 ORDER BY earned_at DESC")
    fun observeEarnedBadges(): Flow<List<Badge>>

    @Query("SELECT * FROM badges WHERE is_earned = 1 AND is_acknowledged = 0 ORDER BY earned_at DESC")
    fun observeUnacknowledgedBadges(): Flow<List<Badge>>

    @Query("UPDATE badges SET is_acknowledged = 1 WHERE badge_id IN (:badgeIds)")
    suspend fun markBadgesAsAcknowledged(badgeIds: List<String>)

    @Query("SELECT * FROM badges WHERE is_earned = 1 ORDER BY earned_at DESC LIMIT :limit")
    fun observeRecentBadges(limit: Int = 3): Flow<List<Badge>>

    @Query("SELECT * FROM badges WHERE badge_id = :badgeId")
    suspend fun getBadgeById(badgeId: String): Badge?

    @Upsert
    suspend fun upsertBadge(badge: Badge)

    @Upsert
    suspend fun upsertBadges(badges: List<Badge>)

    @Query("SELECT COUNT(*) FROM badges WHERE is_earned = 1")
    suspend fun getEarnedBadgeCount(): Int

    @Query("SELECT COUNT(*) FROM badges")
    suspend fun getTotalBadgeCount(): Int

    // XP Calculation helpers (queries against listening_events)

    /**
     * Count XP-eligible full plays (≥80% completion).
     *
     * Anti-gaming rules applied:
     *  1. Muted plays (volume_level = 0) are excluded — NULL is treated as audible (legacy rows).
     *  2. The same track is capped at MAX_XP_PLAYS_PER_TRACK_PER_DAY full plays per calendar day.
     *     Additional plays of the same song are still recorded but contribute 0 XP.
     */
    @Query(
        """
        SELECT COALESCE(SUM(capped), 0) FROM (
            SELECT MIN(COUNT(*), 3) AS capped
            FROM listening_events
            WHERE completionPercentage >= 80
              AND (volume_level IS NULL OR volume_level > 0)
            GROUP BY track_id, ${LocalTimeSql.LOCAL_DAY}
        )
    """,
    )
    suspend fun getFullPlayCount(): Int

    /**
     * Count XP-eligible partial plays (30–79% completion).
     *
     * Anti-gaming rules applied:
     *  1. Muted plays (volume_level = 0) are excluded.
     *  2. Same track capped at 3 partial plays per calendar day for XP purposes.
     */
    @Query(
        """
        SELECT COALESCE(SUM(capped), 0) FROM (
            SELECT MIN(COUNT(*), 3) AS capped
            FROM listening_events
            WHERE completionPercentage >= 30 AND completionPercentage < 80
              AND (volume_level IS NULL OR volume_level > 0)
            GROUP BY track_id, ${LocalTimeSql.LOCAL_DAY}
        )
    """,
    )
    suspend fun getPartialPlayCount(): Int

    /** Total listening time in milliseconds (excluding muted plays). */
    @Query("SELECT COALESCE(SUM(playDuration), 0) FROM listening_events WHERE (volume_level IS NULL OR volume_level > 0)")
    suspend fun getTotalListeningTimeMs(): Long

    /** Total audible play count */
    @Query("SELECT COUNT(*) FROM listening_events WHERE (volume_level IS NULL OR volume_level > 0)")
    suspend fun getTotalPlayCount(): Int

    /**
     * Count unique artists across all listening history.
     *
     * Attribution goes through the track_artists junction, matching
     * StatsDao.getTopArtistsByPlayCount. Counting the raw tracks.artist display string
     * instead treated a duet ("A, B") as one extra, distinct artist and never credited
     * the individual collaborators.
     *
     * Feeds XP, level, badges and the profile's artist total, so correcting it re-bases
     * those numbers for existing users on the next recompute.
     */
    @Query(
        """
        SELECT COUNT(DISTINCT ta.artist_id)
        FROM listening_events le
        INNER JOIN track_artists ta ON ta.track_id = le.track_id
        WHERE (le.volume_level IS NULL OR le.volume_level > 0)
    """,
    )
    suspend fun getUniqueArtistCount(): Int

    /** Count unique individual genres listened to (expanding '|||'-delimited combos and tags). */
    @Query(
        """
        SELECT COUNT(DISTINCT LOWER(TRIM(seg.value)))
        FROM listening_events le
        INNER JOIN tracks t ON le.track_id = t.id
        LEFT JOIN enriched_metadata em ON em.track_id = t.id
        JOIN json_each(
            '["' || REPLACE(
                REPLACE(
                    REPLACE(
                        REPLACE(
                            REPLACE(
                                REPLACE(
                                    REPLACE(
                                        COALESCE(NULLIF(NULLIF(em.genres, ''), '[]'), NULLIF(NULLIF(em.tags, ''), '[]')),
                                        '\', ''
                                    ),
                                    '"', ''
                                ),
                                char(10), ' '
                            ),
                            char(13), ' '
                        ),
                        char(9), ' '
                    ),
                    ' |||', '|||'
                ),
                '|||', '","'
            ) || '"]'
        ) AS seg
        WHERE (le.volume_level IS NULL OR le.volume_level > 0)
          AND COALESCE(NULLIF(NULLIF(em.genres, ''), '[]'), NULLIF(NULLIF(em.tags, ''), '[]')) IS NOT NULL
          AND TRIM(seg.value) != ''
    """,
    )
    suspend fun getUniqueGenreCount(): Int

    /** Count audible plays between specific hours (for Night Owl / Early Bird) using local time */
    @Query(
        """
        SELECT COUNT(*) FROM listening_events 
        WHERE (volume_level IS NULL OR volume_level > 0)
        AND ${LocalTimeSql.LOCAL_HOUR} >= :startHour 
        AND ${LocalTimeSql.LOCAL_HOUR} < :endHour
    """,
    )
    suspend fun getPlayCountBetweenHours(
        startHour: Int,
        endHour: Int,
    ): Int

    /** Get all distinct listening dates for streak calculation */
    @Query(
        """
        SELECT DISTINCT ${LocalTimeSql.LOCAL_DAY} as listen_date 
        FROM listening_events 
        ORDER BY listen_date DESC
    """,
    )
    suspend fun getDistinctListeningDates(): List<String>

    /**
     * Timezone offset of the most recent play, used to anchor "today" for streaks.
     *
     * Counting against the device's date alone drops the newest day when a traveller's recorded
     * day is ahead of the phone's (flying west) and can skip one when it is behind (flying east).
     * Indexed by `index_listening_events_timestamp_track_id`, so this is a single-row lookup.
     */
    @Query("SELECT tz_offset_minutes FROM listening_events ORDER BY timestamp DESC LIMIT 1")
    suspend fun getLatestListeningOffsetMinutes(): Int?

    @Query(LocalTimeSql.STREAK_DAYS_QUERY)
    suspend fun getStreakDayRecords(): List<StreakDayRecord>

    @Query(LocalTimeSql.LATEST_VALID_OFFSET_QUERY)
    suspend fun getLatestValidListeningOffsetMinutes(maxTimestampMs: Long): Int?

    /** Get longest listening session duration in milliseconds */
    @Query(
        """
        SELECT COALESCE(MAX(session_total), 0) FROM (
            SELECT session_id, SUM(playDuration) as session_total 
            FROM listening_events 
            WHERE session_id IS NOT NULL 
            GROUP BY session_id
        )
    """,
    )
    suspend fun getLongestSessionMs(): Long

    /**
     * Count distinct audible listening sessions that lasted 3+ hours (a "marathon").
     * A session is grouped by session_id; its total play duration must reach
     * 10,800,000 ms (3 hours). Used by the Marathon badge.
     */
    @Query(
        """
        SELECT COUNT(*) FROM (
            SELECT session_id
            FROM listening_events
            WHERE session_id IS NOT NULL
              AND (volume_level IS NULL OR volume_level > 0)
            GROUP BY session_id
            HAVING SUM(playDuration) >= 10800000
        )
    """,
    )
    suspend fun getMarathonSessionCount(): Int

    // Daily Challenges
    @Query("SELECT * FROM daily_challenges WHERE date = :date ORDER BY difficulty ASC")
    fun observeChallengesForDate(date: String): Flow<List<DailyChallenge>>

    @Query("SELECT * FROM daily_challenges WHERE date = :date ORDER BY difficulty ASC")
    suspend fun getChallengesForDate(date: String): List<DailyChallenge>

    @Upsert
    suspend fun upsertChallenge(challenge: DailyChallenge)

    @Upsert
    suspend fun upsertChallenges(challenges: List<DailyChallenge>)

    /**
     * Insert freshly generated challenges, silently ignoring any whose (challenge_id, date)
     * already exists. Backed by the unique index added in schema 54, this makes generation
     * idempotent even if ChallengeWorker and the Profile screen race at midnight.
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertChallengesIgnore(challenges: List<DailyChallenge>): LongArray

    /** Delete challenges older than [cutoffDate] (YYYY-MM-DD). See prune in GamificationWorker. */
    @Query("DELETE FROM daily_challenges WHERE date < :cutoffDate")
    suspend fun deleteChallengesOlderThan(cutoffDate: String): Int

    /** Total xp_reward of completed challenges older than [cutoffDate] (about to be pruned). */
    @Query("SELECT COALESCE(SUM(xp_reward), 0) FROM daily_challenges WHERE is_completed = 1 AND date < :cutoffDate")
    suspend fun sumCompletedXpBefore(cutoffDate: String): Long

    /** Add [xp] to the banked (pruned-challenge) XP offset carried in user_level. */
    @Query("UPDATE user_level SET banked_challenge_xp = COALESCE(banked_challenge_xp, 0) + :xp WHERE id = 1")
    suspend fun addBankedChallengeXp(xp: Long)

    /** Wipe the challenge table. Only used by migration 53->54 to dedupe before the unique index. */
    @Query("DELETE FROM daily_challenges")
    suspend fun deleteAllChallenges()

    @Query("SELECT COUNT(*) FROM daily_challenges WHERE date = :date AND is_completed = 1")
    suspend fun getCompletedChallengeCount(date: String): Int

    @Query("SELECT * FROM daily_challenges WHERE is_completed = 1")
    suspend fun getAllCompletedChallenges(): List<DailyChallenge>

    @Query("SELECT * FROM daily_challenges WHERE date >= :sinceDate ORDER BY date DESC, difficulty ASC")
    suspend fun getChallengesSince(sinceDate: String): List<DailyChallenge>

    /** Count days where all >=4 daily challenges were completed (full-sweep bonus). */
    @Query(
        """
        SELECT COUNT(*) FROM (
            SELECT date FROM daily_challenges
            GROUP BY date
            HAVING COUNT(*) >= 4 AND SUM(CASE WHEN is_completed = 1 THEN 1 ELSE 0 END) = COUNT(*)
        )
    """,
    )
    suspend fun getCompletedSweepDayCount(): Int

    /** Count full-sweep days older than [cutoffDate] so sweep bonus XP is preserved on prune. */
    @Query(
        """
        SELECT COUNT(*) FROM (
            SELECT date FROM daily_challenges
            WHERE date < :cutoffDate
            GROUP BY date
            HAVING COUNT(*) >= 4 AND SUM(CASE WHEN is_completed = 1 THEN 1 ELSE 0 END) = COUNT(*)
        )
    """,
    )
    suspend fun getCompletedSweepDayCountBefore(cutoffDate: String): Int

    // Challenge Progress Trackers (since start of day)

    @Query(
        """
                SELECT COUNT(*) FROM listening_events
                WHERE timestamp >= :startOfDayMs
                    AND (volume_level IS NULL OR volume_level > 0)
        """,
    )
    suspend fun getTodayPlayCount(startOfDayMs: Long): Int

    /**
     * Count distinct artists heard today ("Broad Horizons" / variety_artists challenge).
     *
     * Attribution goes through the canonical track_artists junction, so a collaboration
     * (e.g. "Arijit Singh, Shreya Ghoshal") counts as two artists rather than one raw string.
     * All roles count, matching how StatsDao.getTopArtistsByPlayCount ranks artists.
     */
    @Query(
        """
        SELECT COUNT(DISTINCT ta.artist_id)
        FROM listening_events le
        INNER JOIN track_artists ta ON ta.track_id = le.track_id
        WHERE le.timestamp >= :startOfDayMs
          AND (le.volume_level IS NULL OR le.volume_level > 0)
    """,
    )
    suspend fun getTodayUniqueArtists(startOfDayMs: Long): Int

    @Query(
        """
        SELECT COALESCE(SUM(playDuration), 0) FROM listening_events
        WHERE timestamp >= :startOfDayMs
          AND (volume_level IS NULL OR volume_level > 0)
    """,
    )
    suspend fun getTodayListeningTimeMs(startOfDayMs: Long): Long

    /**
     * Count distinct individual genres heard today (variety/discovery genre tracking).
     *
     * Genres are stored as '|||'-delimited strings (e.g. "rock|||pop|||indie") and the
     * generation side (ChallengeRepository) splits combos into individual genres via
     * Converters.repairListColumnValue. This query expands each combo into its segments and
     * counts distinct values, so progress matches what the user actually explored rather than
     * counting only a track's primary genre. Falls back to `tags` when `genres` is empty -
     * the same COALESCE getTopGenresRaw uses to pick a target.
     */
    @Query(
        """
        SELECT COUNT(DISTINCT LOWER(TRIM(seg.value)))
        FROM listening_events le
        LEFT JOIN enriched_metadata em ON em.track_id = le.track_id
        JOIN json_each(
            '["' || REPLACE(
                REPLACE(
                    REPLACE(
                        REPLACE(
                            REPLACE(
                                REPLACE(
                                    REPLACE(
                                        COALESCE(NULLIF(NULLIF(em.genres, ''), '[]'), NULLIF(NULLIF(em.tags, ''), '[]')),
                                        '\', ''
                                    ),
                                    '"', ''
                                ),
                                char(10), ' '
                            ),
                            char(13), ' '
                        ),
                        char(9), ' '
                    ),
                    ' |||', '|||'
                ),
                '|||', '","'
            ) || '"]'
        ) AS seg
        WHERE le.timestamp >= :startOfDayMs
          AND (le.volume_level IS NULL OR le.volume_level > 0)
          AND COALESCE(NULLIF(NULLIF(em.genres, ''), '[]'), NULLIF(NULLIF(em.tags, ''), '[]')) IS NOT NULL
          AND TRIM(seg.value) != ''
    """,
    )
    suspend fun getTodayUniqueGenres(startOfDayMs: Long): Int

    /**
     * Count distinct individual genres heard today that the user had never heard before today
     * ("Sound Explorer" / discovery_genres challenge) - the genre analogue of getTodayNewArtists.
     *
     * A genre counts only if every track tagged with it (in genres or tags) has no listening
     * event before today, so replaying familiar genres never completes the challenge. Quotes,
     * backslashes, and control whitespace are stripped on both sides so json_each never fails.
     */
    @Query(
        """
        SELECT COUNT(DISTINCT g.genre) FROM (
            SELECT LOWER(TRIM(seg.value)) AS genre
            FROM listening_events le
            LEFT JOIN enriched_metadata em ON em.track_id = le.track_id
            JOIN json_each(
                '["' || REPLACE(
                    REPLACE(
                        REPLACE(
                            REPLACE(
                                REPLACE(
                                    REPLACE(
                                        REPLACE(
                                            COALESCE(NULLIF(NULLIF(em.genres, ''), '[]'), NULLIF(NULLIF(em.tags, ''), '[]')),
                                            '\', ''
                                        ),
                                        '"', ''
                                    ),
                                    char(10), ' '
                                ),
                                char(13), ' '
                            ),
                            char(9), ' '
                        ),
                        ' |||', '|||'
                    ),
                    '|||', '","'
                ) || '"]'
            ) AS seg
            WHERE le.timestamp >= :startOfDayMs
              AND (le.volume_level IS NULL OR le.volume_level > 0)
              AND COALESCE(NULLIF(NULLIF(em.genres, ''), '[]'), NULLIF(NULLIF(em.tags, ''), '[]')) IS NOT NULL
              AND TRIM(seg.value) != ''
        ) AS g
        WHERE g.genre NOT IN (
            SELECT LOWER(TRIM(seg2.value))
            FROM listening_events le2
            LEFT JOIN enriched_metadata em2 ON em2.track_id = le2.track_id
            JOIN json_each(
                '["' || REPLACE(
                    REPLACE(
                        REPLACE(
                            REPLACE(
                                REPLACE(
                                    REPLACE(
                                        REPLACE(
                                            COALESCE(NULLIF(NULLIF(em2.genres, ''), '[]'), NULLIF(NULLIF(em2.tags, ''), '[]')),
                                            '\', ''
                                        ),
                                        '"', ''
                                    ),
                                    char(10), ' '
                                ),
                                char(13), ' '
                            ),
                            char(9), ' '
                        ),
                        ' |||', '|||'
                    ),
                    '|||', '","'
                ) || '"]'
            ) AS seg2
            WHERE le2.timestamp < :startOfDayMs
              AND COALESCE(NULLIF(NULLIF(em2.genres, ''), '[]'), NULLIF(NULLIF(em2.tags, ''), '[]')) IS NOT NULL
              AND TRIM(seg2.value) != ''
        )
    """,
    )
    suspend fun getTodayNewGenres(startOfDayMs: Long): Int

    /**
     * Count artists heard today for the first time ever (never heard before today).
     * Used by the "Talent Scout" / discovery_artists challenge.
     *
     * Attribution goes through track_artists, so an artist who only appears on a
     * collaboration today still counts as newly discovered.
     */
    @Query(
        """
        SELECT COUNT(DISTINCT ta.artist_id)
        FROM listening_events le
        INNER JOIN track_artists ta ON ta.track_id = le.track_id
        WHERE le.timestamp >= :startOfDayMs
          AND (le.volume_level IS NULL OR le.volume_level > 0)
          AND ta.artist_id NOT IN (
              SELECT DISTINCT ta2.artist_id
              FROM listening_events le2
              INNER JOIN track_artists ta2 ON ta2.track_id = le2.track_id
              WHERE le2.timestamp < :startOfDayMs
          )
    """,
    )
    suspend fun getTodayNewArtists(startOfDayMs: Long): Int

    /**
     * Count today's plays of tracks crediting [artistName] ("Deep Dive" / explore_artist challenge).
     *
     * [artistName] is the challenge target, sourced from StatsDao.getTopArtistsByPlayCount,
     * which resolves individual artists through the track_artists junction. This query must use
     * the same junction: matching the raw tracks.artist display string meant a duet such as
     * "Arijit Singh, Shreya Ghoshal" counted for neither artist, making the challenge
     * unachievable for anyone who listens mostly to collaborations.
     * All roles count, matching getTopArtistsByPlayCount.
     */
    @Query(
        """
        SELECT COUNT(*)
        FROM listening_events le
        INNER JOIN track_artists ta ON ta.track_id = le.track_id
        INNER JOIN artists a ON a.id = ta.artist_id
        WHERE le.timestamp >= :startOfDayMs
          AND (le.volume_level IS NULL OR le.volume_level > 0)
          AND LOWER(TRIM(a.name)) = LOWER(TRIM(:artistName))
    """,
    )
    suspend fun getTodayPlayCountForArtist(
        startOfDayMs: Long,
        artistName: String,
    ): Int

    /**
     * Count today's plays of tracks tagged with [genre] ("Genre Focus" / explore_genre challenge).
     *
     * [genre] is the challenge target, sourced from StatsDao.getTopGenresRaw, whose `genre`
     * column is a whole '|||'-delimited combo (e.g. "Pop|||dance pop"). Matching that combo
     * verbatim against em.genres found nothing, and the target rendered as
     * "Genre Focus: Pop|||dance pop", so the challenge was unachievable. [genre] is now a
     * single genre (see ChallengeRepository), matched as one whole '|||'-delimited segment:
     * padding both sides with the delimiter and using LIKE stops "pop" matching "k-pop"
     * or "dance pop".
     *
     * The COALESCE mirrors getTopGenresRaw exactly, so a genre it sourced from tags stays
     * countable, and the two REPLACEs tolerate the legacy " jazz ||| pop " padding that
     * Converters.repairListColumnValue strips on the Kotlin side.
     */
    @Query(
        """
        SELECT COUNT(*)
        FROM listening_events le
        LEFT JOIN enriched_metadata em ON em.track_id = le.track_id
        WHERE le.timestamp >= :startOfDayMs
          AND (le.volume_level IS NULL OR le.volume_level > 0)
          AND (
              REPLACE(
                  REPLACE(
                      '|||' || LOWER(COALESCE(NULLIF(NULLIF(em.genres, ''), '[]'), '')) || '|||',
                      ' |||', '|||'
                  ),
                  '||| ', '|||'
              ) LIKE '%|||' || LOWER(TRIM(:genre)) || '|||%'
              OR REPLACE(
                  REPLACE(
                      '|||' || LOWER(COALESCE(NULLIF(NULLIF(em.tags, ''), '[]'), '')) || '|||',
                      ' |||', '|||'
                  ),
                  '||| ', '|||'
              ) LIKE '%|||' || LOWER(TRIM(:genre)) || '|||%'
          )
    """,
    )
    suspend fun getTodayPlayCountForGenre(
        startOfDayMs: Long,
        genre: String,
    ): Int

    /** Count plays today between specific hours (for Early Bird / Night Owl challenges) */
    @Query(
        """
        SELECT COUNT(*) FROM listening_events 
        WHERE timestamp >= :startOfDayMs
        AND (volume_level IS NULL OR volume_level > 0)
        AND ${LocalTimeSql.LOCAL_HOUR} >= :startHour 
        AND ${LocalTimeSql.LOCAL_HOUR} < :endHour
    """,
    )
    suspend fun getTodayPlayCountBetweenHours(
        startOfDayMs: Long,
        startHour: Int,
        endHour: Int,
    ): Int

    // Calibration & Candidate Pool Queries

    @Query(
        """
        SELECT
            ${LocalTimeSql.LOCAL_DAY} AS listen_date,
            COUNT(*) AS play_count,
            COALESCE(SUM(playDuration), 0) AS total_time_ms
        FROM listening_events
        WHERE timestamp >= :startMs AND timestamp <= :endMs
          AND (volume_level IS NULL OR volume_level > 0)
        GROUP BY listen_date
        ORDER BY listen_date DESC
    """,
    )
    suspend fun getDailyAudibleTotals(
        startMs: Long,
        endMs: Long,
    ): List<DailyAudibleTotal>

    @Query(
        """
        SELECT
            date(${LocalTimeSql.LOCAL_EPOCH_LE}, 'unixepoch') AS listen_date,
            COUNT(DISTINCT ta.artist_id) AS unique_artists
        FROM listening_events le
        INNER JOIN track_artists ta ON ta.track_id = le.track_id
        WHERE le.timestamp >= :startMs AND le.timestamp <= :endMs
          AND (le.volume_level IS NULL OR le.volume_level > 0)
        GROUP BY listen_date
        ORDER BY listen_date DESC
    """,
    )
    suspend fun getDailyUniqueArtistCounts(
        startMs: Long,
        endMs: Long,
    ): List<DailyArtistCount>

    @Query(
        """
        SELECT a.name
        FROM listening_events le
        INNER JOIN track_artists ta ON ta.track_id = le.track_id
        INNER JOIN artists a ON a.id = ta.artist_id
        WHERE le.timestamp < :dormantCutoffMs
          AND (le.volume_level IS NULL OR le.volume_level > 0)
          AND ta.artist_id NOT IN (
              SELECT DISTINCT ta2.artist_id
              FROM listening_events le2
              INNER JOIN track_artists ta2 ON ta2.track_id = le2.track_id
              WHERE le2.timestamp >= :dormantCutoffMs
          )
        GROUP BY ta.artist_id, a.name
        HAVING COUNT(DISTINCT le.id) >= 5
        ORDER BY COUNT(DISTINCT le.id) DESC
        LIMIT :limit
    """,
    )
    suspend fun getDormantFavoriteArtists(
        dormantCutoffMs: Long,
        limit: Int,
    ): List<String>

    @Query(
        """
        SELECT COUNT(DISTINCT le.track_id)
        FROM listening_events le
        WHERE le.timestamp < :dormantCutoffMs
          AND (le.volume_level IS NULL OR le.volume_level > 0)
          AND le.track_id NOT IN (
              SELECT DISTINCT le2.track_id
              FROM listening_events le2
              WHERE le2.timestamp >= :dormantCutoffMs
          )
    """,
    )
    suspend fun getDormantTrackCount(dormantCutoffMs: Long): Int

    @Query(
        """
        SELECT COUNT(DISTINCT (em.release_year / 10) * 10)
        FROM listening_events le
        INNER JOIN enriched_metadata em ON em.track_id = le.track_id
        WHERE (le.volume_level IS NULL OR le.volume_level > 0)
          AND em.release_year BETWEEN 1900 AND 2100
    """,
    )
    suspend fun getAvailableDecadesCount(): Int

    // Expanded Challenge Progress Trackers

    @Query(
        """
        SELECT COUNT(DISTINCT track_id) FROM listening_events
        WHERE timestamp >= :startOfDayMs
          AND (volume_level IS NULL OR volume_level > 0)
    """,
    )
    suspend fun getTodayUniqueTrackCount(startOfDayMs: Long): Int

    @Query(
        """
        SELECT COUNT(*) FROM listening_events
        WHERE timestamp >= :startOfDayMs
          AND (volume_level IS NULL OR volume_level > 0)
          AND completionPercentage >= 80
          AND was_skipped = 0
    """,
    )
    suspend fun getTodayFullPlayCount(startOfDayMs: Long): Int

    @Query(
        """
        SELECT timestamp, playDuration, completionPercentage, was_skipped, session_id
        FROM listening_events
        WHERE timestamp >= :startOfDayMs
          AND (volume_level IS NULL OR volume_level > 0)
        ORDER BY timestamp ASC
    """,
    )
    suspend fun getTodayEventTimeline(startOfDayMs: Long): List<TodayPlaySnapshot>

    @Query(
        """
        SELECT COALESCE(MAX(track_cnt), 0) FROM (
            SELECT COUNT(DISTINCT le.track_id) AS track_cnt
            FROM listening_events le
            INNER JOIN tracks t ON t.id = le.track_id
            LEFT JOIN enriched_metadata em ON em.track_id = le.track_id
            WHERE le.timestamp >= :startOfDayMs
              AND (le.volume_level IS NULL OR le.volume_level > 0)
              AND COALESCE(NULLIF(TRIM(t.album), ''), NULLIF(TRIM(em.album_title), '')) IS NOT NULL
            GROUP BY LOWER(COALESCE(NULLIF(TRIM(t.album), ''), NULLIF(TRIM(em.album_title), '')))
        )
    """,
    )
    suspend fun getTodayMaxTracksFromSameAlbum(startOfDayMs: Long): Int

    @Query(
        """
        SELECT COUNT(DISTINCT le.track_id)
        FROM listening_events le
        INNER JOIN tracks t ON t.id = le.track_id
        LEFT JOIN enriched_metadata em ON em.track_id = le.track_id
        WHERE le.timestamp >= :startOfDayMs
          AND (le.volume_level IS NULL OR le.volume_level > 0)
          AND (
              LOWER(TRIM(COALESCE(t.album, ''))) = LOWER(TRIM(:albumTitle))
              OR LOWER(TRIM(COALESCE(em.album_title, ''))) = LOWER(TRIM(:albumTitle))
          )
    """,
    )
    suspend fun getTodayPlayCountForAlbum(
        startOfDayMs: Long,
        albumTitle: String,
    ): Int

    @Query(
        """
        SELECT COUNT(DISTINCT (em.release_year / 10) * 10)
        FROM listening_events le
        INNER JOIN enriched_metadata em ON em.track_id = le.track_id
        WHERE le.timestamp >= :startOfDayMs
          AND (le.volume_level IS NULL OR le.volume_level > 0)
          AND em.release_year BETWEEN 1900 AND 2100
    """,
    )
    suspend fun getTodayUniqueDecades(startOfDayMs: Long): Int

    @Query(
        """
        SELECT COUNT(DISTINCT le.track_id)
        FROM listening_events le
        WHERE le.timestamp >= :startOfDayMs
          AND (le.volume_level IS NULL OR le.volume_level > 0)
          AND le.track_id NOT IN (
              SELECT DISTINCT le2.track_id
              FROM listening_events le2
              WHERE le2.timestamp < :startOfDayMs
          )
    """,
    )
    suspend fun getTodayNewTracks(startOfDayMs: Long): Int

    @Query(
        """
        SELECT COUNT(DISTINCT le.track_id)
        FROM listening_events le
        WHERE le.timestamp >= :startOfDayMs
          AND (le.volume_level IS NULL OR le.volume_level > 0)
          AND le.track_id IN (
              SELECT DISTINCT le_old.track_id
              FROM listening_events le_old
              WHERE le_old.timestamp < :dormantCutoffMs
                AND (le_old.volume_level IS NULL OR le_old.volume_level > 0)
          )
          AND le.track_id NOT IN (
              SELECT DISTINCT le_recent.track_id
              FROM listening_events le_recent
              WHERE le_recent.timestamp >= :dormantCutoffMs
                AND le_recent.timestamp < :startOfDayMs
          )
    """,
    )
    suspend fun getTodayVaultRevisitTracks(
        startOfDayMs: Long,
        dormantCutoffMs: Long,
    ): Int

    @Query(
        """
        SELECT COUNT(DISTINCT
            CASE
                WHEN ${LocalTimeSql.LOCAL_HOUR} BETWEEN 5 AND 11 THEN 'MORNING'
                WHEN ${LocalTimeSql.LOCAL_HOUR} BETWEEN 12 AND 16 THEN 'AFTERNOON'
                WHEN ${LocalTimeSql.LOCAL_HOUR} BETWEEN 17 AND 21 THEN 'EVENING'
                ELSE 'LATE_NIGHT'
            END
        )
        FROM listening_events
        WHERE timestamp >= :startOfDayMs
          AND (volume_level IS NULL OR volume_level > 0)
    """,
    )
    suspend fun getTodayDistinctDayparts(startOfDayMs: Long): Int

    // Challenge Inspection & Qualifying Song Queries

    @Query(
        """
        SELECT
            t.id AS track_id,
            t.title,
            t.artist,
            t.album,
            COALESCE(NULLIF(em.album_art_url, ''), NULLIF(t.album_art_url, '')) AS album_art_url,
            COUNT(le.id) AS play_count,
            em.genres,
            em.tags,
            em.release_year
        FROM listening_events le
        INNER JOIN tracks t ON t.id = le.track_id
        LEFT JOIN enriched_metadata em ON em.track_id = t.id
        WHERE le.timestamp >= :startOfDayMs
          AND (le.volume_level IS NULL OR le.volume_level > 0)
          AND (
              REPLACE(
                  REPLACE(
                      '|||' || LOWER(COALESCE(NULLIF(NULLIF(em.genres, ''), '[]'), '')) || '|||',
                      ' |||', '|||'
                  ),
                  '||| ', '|||'
              ) LIKE '%|||' || LOWER(TRIM(:genre)) || '|||%'
              OR REPLACE(
                  REPLACE(
                      '|||' || LOWER(COALESCE(NULLIF(NULLIF(em.tags, ''), '[]'), '')) || '|||',
                      ' |||', '|||'
                  ),
                  '||| ', '|||'
              ) LIKE '%|||' || LOWER(TRIM(:genre)) || '|||%'
          )
        GROUP BY t.id
        ORDER BY play_count DESC, MAX(le.timestamp) DESC
        LIMIT :limit
    """,
    )
    suspend fun getTodayTracksForGenre(
        startOfDayMs: Long,
        genre: String,
        limit: Int = 25,
    ): List<ChallengeTrackItem>

    @Query(
        """
        SELECT
            t.id AS track_id,
            t.title,
            t.artist,
            t.album,
            COALESCE(NULLIF(em.album_art_url, ''), NULLIF(t.album_art_url, '')) AS album_art_url,
            COUNT(le.id) AS play_count,
            em.genres,
            em.tags,
            em.release_year
        FROM listening_events le
        INNER JOIN tracks t ON t.id = le.track_id
        LEFT JOIN enriched_metadata em ON em.track_id = t.id
        WHERE (le.volume_level IS NULL OR le.volume_level > 0)
          AND (
              REPLACE(
                  REPLACE(
                      '|||' || LOWER(COALESCE(NULLIF(NULLIF(em.genres, ''), '[]'), '')) || '|||',
                      ' |||', '|||'
                  ),
                  '||| ', '|||'
              ) LIKE '%|||' || LOWER(TRIM(:genre)) || '|||%'
              OR REPLACE(
                  REPLACE(
                      '|||' || LOWER(COALESCE(NULLIF(NULLIF(em.tags, ''), '[]'), '')) || '|||',
                      ' |||', '|||'
                  ),
                  '||| ', '|||'
              ) LIKE '%|||' || LOWER(TRIM(:genre)) || '|||%'
          )
        GROUP BY t.id
        ORDER BY play_count DESC, MAX(le.timestamp) DESC
        LIMIT :limit
    """,
    )
    suspend fun getHistoryTracksForGenre(
        genre: String,
        limit: Int = 25,
    ): List<ChallengeTrackItem>

    @Query(
        """
        SELECT
            t.id AS track_id,
            t.title,
            t.artist,
            t.album,
            COALESCE(NULLIF(em.album_art_url, ''), NULLIF(t.album_art_url, '')) AS album_art_url,
            COUNT(le.id) AS play_count,
            em.genres,
            em.tags,
            em.release_year
        FROM listening_events le
        INNER JOIN tracks t ON t.id = le.track_id
        INNER JOIN track_artists ta ON ta.track_id = t.id
        INNER JOIN artists a ON a.id = ta.artist_id
        LEFT JOIN enriched_metadata em ON em.track_id = t.id
        WHERE le.timestamp >= :startOfDayMs
          AND (le.volume_level IS NULL OR le.volume_level > 0)
          AND LOWER(TRIM(a.name)) = LOWER(TRIM(:artistName))
        GROUP BY t.id
        ORDER BY play_count DESC, MAX(le.timestamp) DESC
        LIMIT :limit
    """,
    )
    suspend fun getTodayTracksForArtist(
        startOfDayMs: Long,
        artistName: String,
        limit: Int = 25,
    ): List<ChallengeTrackItem>

    @Query(
        """
        SELECT
            t.id AS track_id,
            t.title,
            t.artist,
            t.album,
            COALESCE(NULLIF(em.album_art_url, ''), NULLIF(t.album_art_url, '')) AS album_art_url,
            COUNT(le.id) AS play_count,
            em.genres,
            em.tags,
            em.release_year
        FROM listening_events le
        INNER JOIN tracks t ON t.id = le.track_id
        INNER JOIN track_artists ta ON ta.track_id = t.id
        INNER JOIN artists a ON a.id = ta.artist_id
        LEFT JOIN enriched_metadata em ON em.track_id = t.id
        WHERE (le.volume_level IS NULL OR le.volume_level > 0)
          AND LOWER(TRIM(a.name)) = LOWER(TRIM(:artistName))
        GROUP BY t.id
        ORDER BY play_count DESC, MAX(le.timestamp) DESC
        LIMIT :limit
    """,
    )
    suspend fun getHistoryTracksForArtist(
        artistName: String,
        limit: Int = 25,
    ): List<ChallengeTrackItem>

    @Query(
        """
        SELECT
            t.id AS track_id,
            t.title,
            t.artist,
            t.album,
            COALESCE(NULLIF(em.album_art_url, ''), NULLIF(t.album_art_url, '')) AS album_art_url,
            COUNT(le.id) AS play_count,
            em.genres,
            em.tags,
            em.release_year
        FROM listening_events le
        INNER JOIN tracks t ON t.id = le.track_id
        INNER JOIN track_artists ta ON ta.track_id = t.id
        INNER JOIN artists a ON a.id = ta.artist_id
        LEFT JOIN enriched_metadata em ON em.track_id = t.id
        WHERE le.timestamp < :dormantCutoffMs
          AND (le.volume_level IS NULL OR le.volume_level > 0)
          AND LOWER(TRIM(a.name)) = LOWER(TRIM(:artistName))
          AND t.id NOT IN (
              SELECT DISTINCT le_recent.track_id
              FROM listening_events le_recent
              WHERE le_recent.timestamp >= :dormantCutoffMs
                AND (le_recent.volume_level IS NULL OR le_recent.volume_level > 0)
          )
        GROUP BY t.id
        ORDER BY play_count DESC
        LIMIT :limit
    """,
    )
    suspend fun getHistoryDormantTracksForArtist(
        artistName: String,
        dormantCutoffMs: Long,
        limit: Int = 25,
    ): List<ChallengeTrackItem>

    @Query(
        """
        SELECT
            t.id AS track_id,
            t.title,
            t.artist,
            t.album,
            COALESCE(NULLIF(em.album_art_url, ''), NULLIF(t.album_art_url, '')) AS album_art_url,
            COUNT(le.id) AS play_count,
            em.genres,
            em.tags,
            em.release_year
        FROM listening_events le
        INNER JOIN tracks t ON t.id = le.track_id
        LEFT JOIN enriched_metadata em ON em.track_id = t.id
        WHERE le.timestamp >= :startOfDayMs
          AND (le.volume_level IS NULL OR le.volume_level > 0)
          AND (
              LOWER(TRIM(COALESCE(t.album, ''))) = LOWER(TRIM(:albumTitle))
              OR LOWER(TRIM(COALESCE(em.album_title, ''))) = LOWER(TRIM(:albumTitle))
          )
        GROUP BY t.id
        ORDER BY play_count DESC, MAX(le.timestamp) DESC
        LIMIT :limit
    """,
    )
    suspend fun getTodayTracksForAlbum(
        startOfDayMs: Long,
        albumTitle: String,
        limit: Int = 25,
    ): List<ChallengeTrackItem>

    @Query(
        """
        SELECT
            t.id AS track_id,
            t.title,
            t.artist,
            t.album,
            COALESCE(NULLIF(em.album_art_url, ''), NULLIF(t.album_art_url, '')) AS album_art_url,
            COUNT(le.id) AS play_count,
            em.genres,
            em.tags,
            em.release_year
        FROM listening_events le
        INNER JOIN tracks t ON t.id = le.track_id
        LEFT JOIN enriched_metadata em ON em.track_id = t.id
        WHERE (le.volume_level IS NULL OR le.volume_level > 0)
          AND (
              LOWER(TRIM(COALESCE(t.album, ''))) = LOWER(TRIM(:albumTitle))
              OR LOWER(TRIM(COALESCE(em.album_title, ''))) = LOWER(TRIM(:albumTitle))
          )
        GROUP BY t.id
        ORDER BY play_count DESC, t.title ASC
        LIMIT :limit
    """,
    )
    suspend fun getHistoryTracksForAlbum(
        albumTitle: String,
        limit: Int = 30,
    ): List<ChallengeTrackItem>

    @Query(
        """
        SELECT
            t.id AS track_id,
            t.title,
            t.artist,
            t.album,
            COALESCE(NULLIF(em.album_art_url, ''), NULLIF(t.album_art_url, '')) AS album_art_url,
            COUNT(le.id) AS play_count,
            em.genres,
            em.tags,
            em.release_year
        FROM listening_events le
        INNER JOIN tracks t ON t.id = le.track_id
        LEFT JOIN enriched_metadata em ON em.track_id = t.id
        WHERE le.timestamp >= :startOfDayMs
          AND (le.volume_level IS NULL OR le.volume_level > 0)
          AND le.track_id IN (
              SELECT DISTINCT le_old.track_id
              FROM listening_events le_old
              WHERE le_old.timestamp < :dormantCutoffMs
                AND (le_old.volume_level IS NULL OR le_old.volume_level > 0)
          )
          AND le.track_id NOT IN (
              SELECT DISTINCT le_recent.track_id
              FROM listening_events le_recent
              WHERE le_recent.timestamp >= :dormantCutoffMs
                AND le_recent.timestamp < :startOfDayMs
          )
        GROUP BY t.id
        ORDER BY play_count DESC
        LIMIT :limit
    """,
    )
    suspend fun getTodayVaultTracks(
        startOfDayMs: Long,
        dormantCutoffMs: Long,
        limit: Int = 25,
    ): List<ChallengeTrackItem>

    @Query(
        """
        SELECT
            t.id AS track_id,
            t.title,
            t.artist,
            t.album,
            COALESCE(NULLIF(em.album_art_url, ''), NULLIF(t.album_art_url, '')) AS album_art_url,
            COUNT(le.id) AS play_count,
            em.genres,
            em.tags,
            em.release_year
        FROM listening_events le
        INNER JOIN tracks t ON t.id = le.track_id
        LEFT JOIN enriched_metadata em ON em.track_id = t.id
        WHERE le.timestamp < :dormantCutoffMs
          AND (le.volume_level IS NULL OR le.volume_level > 0)
          AND le.track_id NOT IN (
              SELECT DISTINCT le_recent.track_id
              FROM listening_events le_recent
              WHERE le_recent.timestamp >= :dormantCutoffMs
          )
        GROUP BY t.id
        ORDER BY play_count DESC, MAX(le.timestamp) DESC
        LIMIT :limit
    """,
    )
    suspend fun getHistoryVaultCandidates(
        dormantCutoffMs: Long,
        limit: Int = 25,
    ): List<ChallengeTrackItem>

    @Query(
        """
        SELECT
            t.id AS track_id,
            t.title,
            t.artist,
            t.album,
            COALESCE(NULLIF(em.album_art_url, ''), NULLIF(t.album_art_url, '')) AS album_art_url,
            COUNT(le.id) AS play_count,
            em.genres,
            em.tags,
            em.release_year
        FROM listening_events le
        INNER JOIN tracks t ON t.id = le.track_id
        LEFT JOIN enriched_metadata em ON em.track_id = t.id
        WHERE le.timestamp >= :startOfDayMs
          AND (le.volume_level IS NULL OR le.volume_level > 0)
        GROUP BY t.id
        ORDER BY MAX(le.timestamp) DESC
        LIMIT :limit
    """,
    )
    suspend fun getTodayPlayedTracksWithTags(
        startOfDayMs: Long,
        limit: Int = 30,
    ): List<ChallengeTrackItem>

    @Query(
        """
        SELECT
            t.id AS track_id,
            t.title,
            t.artist,
            t.album,
            COALESCE(NULLIF(em.album_art_url, ''), NULLIF(t.album_art_url, '')) AS album_art_url,
            COUNT(le.id) AS play_count,
            em.genres,
            em.tags,
            em.release_year
        FROM listening_events le
        INNER JOIN tracks t ON t.id = le.track_id
        LEFT JOIN enriched_metadata em ON em.track_id = t.id
        WHERE le.timestamp >= :startOfDayMs
          AND (le.volume_level IS NULL OR le.volume_level > 0)
          AND le.completionPercentage >= 80
          AND le.was_skipped = 0
        GROUP BY t.id
        ORDER BY play_count DESC, MAX(le.timestamp) DESC
        LIMIT :limit
    """,
    )
    suspend fun getTodayFullPlayTracks(
        startOfDayMs: Long,
        limit: Int = 25,
    ): List<ChallengeTrackItem>

    @Query(
        """
        SELECT
            t.id AS track_id,
            t.title,
            t.artist,
            t.album,
            COALESCE(NULLIF(em.album_art_url, ''), NULLIF(t.album_art_url, '')) AS album_art_url,
            COUNT(le.id) AS play_count,
            em.genres,
            em.tags,
            em.release_year
        FROM listening_events le
        INNER JOIN tracks t ON t.id = le.track_id
        LEFT JOIN enriched_metadata em ON em.track_id = t.id
        WHERE le.timestamp >= :startOfDayMs
          AND (le.volume_level IS NULL OR le.volume_level > 0)
          AND le.track_id NOT IN (
              SELECT DISTINCT le2.track_id
              FROM listening_events le2
              WHERE le2.timestamp < :startOfDayMs
          )
        GROUP BY t.id
        ORDER BY MAX(le.timestamp) DESC
        LIMIT :limit
    """,
    )
    suspend fun getTodayNewTrackItems(
        startOfDayMs: Long,
        limit: Int = 25,
    ): List<ChallengeTrackItem>

    @Query(
        """
        SELECT
            t.id AS track_id,
            t.title,
            t.artist,
            t.album,
            COALESCE(NULLIF(em.album_art_url, ''), NULLIF(t.album_art_url, '')) AS album_art_url,
            COUNT(le.id) AS play_count,
            em.genres,
            em.tags,
            em.release_year
        FROM listening_events le
        INNER JOIN tracks t ON t.id = le.track_id
        LEFT JOIN enriched_metadata em ON em.track_id = t.id
        WHERE le.timestamp >= :startOfDayMs
          AND (le.volume_level IS NULL OR le.volume_level > 0)
          AND ${LocalTimeSql.LOCAL_HOUR} >= :startHour
          AND ${LocalTimeSql.LOCAL_HOUR} < :endHour
        GROUP BY t.id
        ORDER BY MAX(le.timestamp) DESC
        LIMIT :limit
    """,
    )
    suspend fun getTodayTracksBetweenHours(
        startOfDayMs: Long,
        startHour: Int,
        endHour: Int,
        limit: Int = 25,
    ): List<ChallengeTrackItem>

    @Query(
        """
        SELECT DISTINCT (em.release_year / 10) * 10
        FROM listening_events le
        INNER JOIN enriched_metadata em ON em.track_id = le.track_id
        WHERE le.timestamp >= :startOfDayMs
          AND (le.volume_level IS NULL OR le.volume_level > 0)
          AND em.release_year BETWEEN 1900 AND 2100
        ORDER BY 1 ASC
    """,
    )
    suspend fun getTodayDistinctDecades(startOfDayMs: Long): List<Int>

    @Query(
        """
        SELECT
            t.id AS track_id,
            t.title,
            t.artist,
            t.album,
            COALESCE(NULLIF(em.album_art_url, ''), NULLIF(t.album_art_url, '')) AS album_art_url,
            COUNT(le.id) AS play_count,
            em.genres,
            em.tags,
            em.release_year
        FROM listening_events le
        INNER JOIN tracks t ON t.id = le.track_id
        INNER JOIN enriched_metadata em ON em.track_id = t.id
        WHERE (le.volume_level IS NULL OR le.volume_level > 0)
          AND em.release_year BETWEEN 1900 AND 2100
        GROUP BY t.id
        ORDER BY play_count DESC
        LIMIT :limit
    """,
    )
    suspend fun getHistoryTracksWithDecade(limit: Int = 60): List<ChallengeTrackItem>

    @Query(
        """
        SELECT
            t.id AS track_id,
            t.title,
            t.artist,
            t.album,
            COALESCE(NULLIF(em.album_art_url, ''), NULLIF(t.album_art_url, '')) AS album_art_url,
            COUNT(le.id) AS play_count,
            em.genres,
            em.tags,
            em.release_year
        FROM listening_events le
        INNER JOIN tracks t ON t.id = le.track_id
        INNER JOIN enriched_metadata em ON em.track_id = t.id
        WHERE (le.volume_level IS NULL OR le.volume_level > 0)
          AND (
              (em.genres IS NOT NULL AND em.genres != '' AND em.genres != '[]')
              OR (em.tags IS NOT NULL AND em.tags != '' AND em.tags != '[]')
          )
        GROUP BY t.id
        ORDER BY play_count DESC
        LIMIT :limit
    """,
    )
    suspend fun getHistoryTracksWithGenres(limit: Int = 80): List<ChallengeTrackItem>

    @Query(
        """
        SELECT DISTINCT
            CASE
                WHEN ${LocalTimeSql.LOCAL_HOUR} BETWEEN 5 AND 11 THEN 0
                WHEN ${LocalTimeSql.LOCAL_HOUR} BETWEEN 12 AND 16 THEN 1
                WHEN ${LocalTimeSql.LOCAL_HOUR} BETWEEN 17 AND 21 THEN 2
                ELSE 3
            END AS daypart_idx
        FROM listening_events
        WHERE timestamp >= :startOfDayMs
          AND (volume_level IS NULL OR volume_level > 0)
        ORDER BY daypart_idx ASC
    """,
    )
    suspend fun getTodayDistinctDaypartIndices(startOfDayMs: Long): List<Int>

    @Query(
        """
        SELECT
            t.id AS track_id,
            t.title,
            t.artist,
            t.album,
            COALESCE(NULLIF(em.album_art_url, ''), NULLIF(t.album_art_url, '')) AS album_art_url,
            COUNT(le.id) AS play_count,
            em.genres,
            em.tags,
            em.release_year
        FROM tracks t
        LEFT JOIN enriched_metadata em ON em.track_id = t.id
        LEFT JOIN listening_events le ON le.track_id = t.id AND (le.volume_level IS NULL OR le.volume_level > 0)
        WHERE LOWER(t.title) LIKE '%' || LOWER(TRIM(:query)) || '%'
           OR LOWER(t.artist) LIKE '%' || LOWER(TRIM(:query)) || '%'
        GROUP BY t.id
        ORDER BY play_count DESC, t.title ASC
        LIMIT :limit
    """,
    )
    suspend fun searchTracksForTagging(
        query: String,
        limit: Int = 25,
    ): List<ChallengeTrackItem>
}
