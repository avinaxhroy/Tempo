package me.avinas.tempo.data.local

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/**
 * Verifies every new GamificationDao @Query against in-memory SQLite using the exact SQL
 * parsed from GamificationDao.kt and LocalTimeSql constants.
 */
class GamificationChallengeSqlTest {
    private lateinit var connection: Connection

    private val dayStartMs = 1_700_006_400_000L // 2023-11-15T00:00:00Z
    private val recentDayMs = dayStartMs - (5L * 24 * 60 * 60 * 1000L) // 5 days ago
    private val dormantDayMs = dayStartMs - (45L * 24 * 60 * 60 * 1000L) // 45 days ago
    private val dormantCutoffMs = dayStartMs - (30L * 24 * 60 * 60 * 1000L)

    @Before
    fun setUp() {
        connection = DriverManager.getConnection("jdbc:sqlite::memory:")
        connection.createStatement().use { stmt ->
            stmt.execute("CREATE TABLE tracks (id INTEGER PRIMARY KEY, title TEXT, artist TEXT, album TEXT, album_art_url TEXT, primary_artist_id INTEGER)")
            stmt.execute("CREATE TABLE artists (id INTEGER PRIMARY KEY, name TEXT, normalized_name TEXT)")
            stmt.execute("CREATE TABLE track_artists (track_id INTEGER, artist_id INTEGER, role TEXT, credit_order INTEGER, PRIMARY KEY (track_id, artist_id))")
            stmt.execute("CREATE TABLE enriched_metadata (track_id INTEGER PRIMARY KEY, album_title TEXT, album_art_url TEXT, release_year INTEGER, genres TEXT, tags TEXT)")
            stmt.execute(
                """
                CREATE TABLE listening_events (
                    id INTEGER PRIMARY KEY,
                    track_id INTEGER,
                    playDuration INTEGER,
                    timestamp INTEGER,
                    completionPercentage INTEGER,
                    was_skipped INTEGER,
                    session_id TEXT,
                    end_timestamp INTEGER,
                    was_interrupted INTEGER,
                    volume_level INTEGER,
                    tz_offset_minutes INTEGER
                )
                """.trimIndent(),
            )
            stmt.execute(
                """
                CREATE TABLE daily_challenges (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    challenge_id TEXT,
                    date TEXT,
                    title TEXT,
                    description TEXT,
                    xp_reward INTEGER,
                    target_value INTEGER,
                    current_progress INTEGER,
                    is_completed INTEGER,
                    completed_at INTEGER,
                    category TEXT,
                    difficulty TEXT,
                    target_metadata TEXT
                )
                """.trimIndent(),
            )
        }

        // Artists
        insertArtist(1, "Current Artist")
        insertArtist(2, "Dormant Favorite")

        // Tracks
        insertTrack(1, "Today Track A", "Current Artist", "Album Alpha")
        insertTrack(2, "Today Track B", "Current Artist", "Album Alpha")
        insertTrack(3, "Brand New Track", "Current Artist", "Album Beta")
        insertTrack(4, "Vault Track", "Dormant Favorite", "Old Album")

        insertCredit(1, 1)
        insertCredit(2, 1)
        insertCredit(3, 1)
        insertCredit(4, 2)

        insertMetadata(1, "Album Alpha", 1995, "Rock", null)
        insertMetadata(2, "Album Alpha", 2004, "Rock", null)
        insertMetadata(3, "Album Beta", 2021, "Indie", null)
        insertMetadata(4, "Old Album", 1988, "Synthwave", null)

        // Historical dormant events (5+ plays of Dormant Favorite before dormantCutoffMs)
        for (i in 1..5) {
            insertEvent(i, trackId = 4, playDuration = 180_000L, timestamp = dormantDayMs + i * 200_000L, completion = 100, skipped = 0, sessionId = "old", volume = 1)
        }
        // Recent event 5 days ago (tracks 1 and 2 are NOT new today, track 3 and 4 were not played recently)
        insertEvent(6, trackId = 1, playDuration = 180_000L, timestamp = recentDayMs + 10_000L, completion = 100, skipped = 0, sessionId = "rec", volume = 1)
        insertEvent(7, trackId = 2, playDuration = 180_000L, timestamp = recentDayMs + 250_000L, completion = 100, skipped = 0, sessionId = "rec", volume = 1)

        // Today events (tz_offset_minutes = 0 -> UTC hours):
        // 06:00 (Morning), 13:00 (Afternoon), 19:00 (Evening)
        insertEvent(8, trackId = 1, playDuration = 200_000L, timestamp = dayStartMs + 6L * 3_600_000L, completion = 90, skipped = 0, sessionId = "s1", volume = 1)
        insertEvent(9, trackId = 2, playDuration = 200_000L, timestamp = dayStartMs + 13L * 3_600_000L, completion = 85, skipped = 0, sessionId = "s2", volume = 1)
        insertEvent(10, trackId = 3, playDuration = 200_000L, timestamp = dayStartMs + 19L * 3_600_000L, completion = 50, skipped = 1, sessionId = "s3", volume = 1)
        insertEvent(11, trackId = 4, playDuration = 200_000L, timestamp = dayStartMs + 19L * 3_600_000L + 300_000L, completion = 95, skipped = 0, sessionId = "s3", volume = 1)
        // Muted event (must be excluded everywhere)
        insertEvent(12, trackId = 3, playDuration = 999_000L, timestamp = dayStartMs + 22L * 3_600_000L, completion = 100, skipped = 0, sessionId = "s4", volume = 0)

        // Challenges: 1 sweep day before cutoff, 1 incomplete day before cutoff, 1 sweep day after cutoff
        insertChallenge("c1", "2025-01-01", 20, completed = 1)
        insertChallenge("c2", "2025-01-01", 40, completed = 1)
        insertChallenge("c3", "2025-01-01", 40, completed = 1)
        insertChallenge("c4", "2025-01-01", 80, completed = 1)

        insertChallenge("c1", "2025-01-02", 20, completed = 1)
        insertChallenge("c2", "2025-01-02", 40, completed = 0)
        insertChallenge("c3", "2025-01-02", 40, completed = 1)
        insertChallenge("c4", "2025-01-02", 80, completed = 1)

        insertChallenge("c1", "2025-06-01", 20, completed = 1)
        insertChallenge("c2", "2025-06-01", 40, completed = 1)
        insertChallenge("c3", "2025-06-01", 40, completed = 1)
        insertChallenge("c4", "2025-06-01", 80, completed = 1)
    }

    @After
    fun tearDown() {
        connection.close()
    }

    @Test
    fun `expanded today challenge progress queries execute and return exact values`() {
        assertEquals(4, queryInt("getTodayUniqueTrackCount", mapOf("startOfDayMs" to "$dayStartMs")))
        assertEquals(3, queryInt("getTodayFullPlayCount", mapOf("startOfDayMs" to "$dayStartMs")))
        assertEquals(2, queryInt("getTodayMaxTracksFromSameAlbum", mapOf("startOfDayMs" to "$dayStartMs")))
        assertEquals(2, queryInt("getTodayPlayCountForAlbum", mapOf("startOfDayMs" to "$dayStartMs", "albumTitle" to "'Album Alpha'")))
        assertEquals(4, queryInt("getTodayUniqueDecades", mapOf("startOfDayMs" to "$dayStartMs")))
        assertEquals(1, queryInt("getTodayNewTracks", mapOf("startOfDayMs" to "$dayStartMs")))
        assertEquals(1, queryInt("getTodayVaultRevisitTracks", mapOf("startOfDayMs" to "$dayStartMs", "dormantCutoffMs" to "$dormantCutoffMs")))
        assertEquals(3, queryInt("getTodayDistinctDayparts", mapOf("startOfDayMs" to "$dayStartMs")))
    }

    @Test
    fun `calibration and candidate pool queries execute and avoid join fan-out`() {
        val totalsSql =
            bind(
                daoQuery("getDailyAudibleTotals"),
                mapOf("startMs" to "$recentDayMs", "endMs" to "${dayStartMs + 24L * 3_600_000L}"),
            )
        val rows = mutableListOf<Pair<String, Int>>()
        connection.createStatement().executeQuery(totalsSql).use { rs ->
            while (rs.next()) {
                rows.add(rs.getString("listen_date") to rs.getInt("play_count"))
            }
        }
        assertEquals(2, rows.size) // Today (4 audible plays) and recentDay (2 plays)
        assertEquals(4, rows[0].second)
        assertEquals(2, rows[1].second)

        val artistCountsSql =
            bind(
                daoQuery("getDailyUniqueArtistCounts"),
                mapOf("startMs" to "$recentDayMs", "endMs" to "${dayStartMs + 24L * 3_600_000L}"),
            )
        val artistCounts = mutableListOf<Int>()
        connection.createStatement().executeQuery(artistCountsSql).use { rs ->
            while (rs.next()) {
                artistCounts.add(rs.getInt("unique_artists"))
            }
        }
        assertEquals(listOf(2, 1), artistCounts)

        // Dormant track count before dormantCutoffMs (track 4 was played today, >= dormantCutoffMs, so 0;
        // if we check cutoff = dayStartMs - 10 days, track 4 wasn't played in [cutoff, dayStartMs), wait:
        // getDormantTrackCount checks le.timestamp >= :dormantCutoffMs which includes today's play).
        assertEquals(0, queryInt("getDormantTrackCount", mapOf("dormantCutoffMs" to "$dormantCutoffMs")))
        assertEquals(4, queryInt("getAvailableDecadesCount", emptyMap()))
        assertEquals(2, queryInt("getCompletedSweepDayCount", emptyMap()))
        assertEquals(1, queryInt("getCompletedSweepDayCountBefore", mapOf("cutoffDate" to "'2025-03-01'")))
    }

    @Test
    fun `dormant favorite artists returns artists with 5+ historical plays and no recent plays`() {
        // Test with cutoff = dayStartMs - 10 days and NO today play for artist 2 by removing event 11
        connection.createStatement().execute("DELETE FROM listening_events WHERE id = 11")
        val sql = bind(daoQuery("getDormantFavoriteArtists"), mapOf("dormantCutoffMs" to "$dormantCutoffMs", "limit" to "10"))
        val artists = mutableListOf<String>()
        connection.createStatement().executeQuery(sql).use { rs ->
            while (rs.next()) {
                artists.add(rs.getString(1))
            }
        }
        assertEquals(listOf("Dormant Favorite"), artists)
        assertEquals(1, queryInt("getDormantTrackCount", mapOf("dormantCutoffMs" to "$dormantCutoffMs")))
    }

    @Test
    fun `timeline query orders audible plays ascending for focus helpers`() {
        val sql = bind(daoQuery("getTodayEventTimeline"), mapOf("startOfDayMs" to "$dayStartMs"))
        val timestamps = mutableListOf<Long>()
        connection.createStatement().executeQuery(sql).use { rs ->
            while (rs.next()) {
                timestamps.add(rs.getLong("timestamp"))
            }
        }
        assertEquals(4, timestamps.size)
        assertEquals(timestamps.sorted(), timestamps)
    }

    @Test
    fun `challenge inspection and quick-tag SQL queries execute accurately`() {
        fun queryTrackIds(funName: String, params: Map<String, String>): List<Long> {
            val sql = bind(daoQuery(funName), params)
            val ids = mutableListOf<Long>()
            connection.createStatement().executeQuery(sql).use { rs ->
                while (rs.next()) ids.add(rs.getLong("track_id"))
            }
            return ids
        }

        // Genre queries
        assertEquals(listOf(1L, 2L), queryTrackIds("getTodayTracksForGenre", mapOf("startOfDayMs" to "$dayStartMs", "genre" to "'Rock'", "limit" to "25")).sorted())
        assertEquals(listOf(1L, 2L), queryTrackIds("getHistoryTracksForGenre", mapOf("genre" to "'Rock'", "limit" to "25")).sorted())

        // Artist queries
        assertEquals(listOf(1L, 2L, 3L), queryTrackIds("getTodayTracksForArtist", mapOf("startOfDayMs" to "$dayStartMs", "artistName" to "'Current Artist'", "limit" to "25")).sorted())
        assertEquals(listOf(1L, 2L, 3L), queryTrackIds("getHistoryTracksForArtist", mapOf("artistName" to "'Current Artist'", "limit" to "25")).sorted())
        assertEquals(emptyList<Long>(), queryTrackIds("getHistoryDormantTracksForArtist", mapOf("artistName" to "'Dormant Favorite'", "dormantCutoffMs" to "$dormantCutoffMs", "limit" to "25")))

        // Album queries
        assertEquals(listOf(1L, 2L), queryTrackIds("getTodayTracksForAlbum", mapOf("startOfDayMs" to "$dayStartMs", "albumTitle" to "'Album Alpha'", "limit" to "25")).sorted())
        assertEquals(listOf(1L, 2L), queryTrackIds("getHistoryTracksForAlbum", mapOf("albumTitle" to "'Album Alpha'", "limit" to "25")).sorted())

        // Vault queries
        assertEquals(listOf(4L), queryTrackIds("getTodayVaultTracks", mapOf("startOfDayMs" to "$dayStartMs", "dormantCutoffMs" to "$dormantCutoffMs", "limit" to "25")))
        assertEquals(emptyList<Long>(), queryTrackIds("getHistoryVaultCandidates", mapOf("dormantCutoffMs" to "$dormantCutoffMs", "limit" to "25")))

        // Today / Full / New / Time / Decades / Dayparts / Tagging search
        assertEquals(4, queryTrackIds("getTodayPlayedTracksWithTags", mapOf("startOfDayMs" to "$dayStartMs", "limit" to "30")).size)
        assertEquals(listOf(1L, 2L, 4L), queryTrackIds("getTodayFullPlayTracks", mapOf("startOfDayMs" to "$dayStartMs", "limit" to "25")).sorted())
        assertEquals(listOf(3L), queryTrackIds("getTodayNewTrackItems", mapOf("startOfDayMs" to "$dayStartMs", "limit" to "25")))
        assertEquals(listOf(1L), queryTrackIds("getTodayTracksBetweenHours", mapOf("startOfDayMs" to "$dayStartMs", "startHour" to "5", "endHour" to "9", "limit" to "25")))
        assertEquals(4, queryTrackIds("getHistoryTracksWithDecade", mapOf("limit" to "60")).size)
        assertEquals(4, queryTrackIds("getHistoryTracksWithGenres", mapOf("limit" to "80")).size)
        assertEquals(listOf(3L), queryTrackIds("searchTracksForTagging", mapOf("query" to "'Brand'", "limit" to "25")))

        val decades = mutableListOf<Int>()
        connection.createStatement().executeQuery(bind(daoQuery("getTodayDistinctDecades"), mapOf("startOfDayMs" to "$dayStartMs"))).use { rs ->
            while (rs.next()) decades.add(rs.getInt(1))
        }
        assertEquals(listOf(1980, 1990, 2000, 2020), decades)

        val dayparts = mutableListOf<Int>()
        connection.createStatement().executeQuery(bind(daoQuery("getTodayDistinctDaypartIndices"), mapOf("startOfDayMs" to "$dayStartMs"))).use { rs ->
            while (rs.next()) dayparts.add(rs.getInt(1))
        }
        assertEquals(listOf(0, 1, 2), dayparts)
    }

    private fun daoQuery(funName: String): String {
        val source = File("src/main/java/me/avinas/tempo/data/local/dao/GamificationDao.kt")
        check(source.isFile) { "GamificationDao.kt not found at ${source.absolutePath}" }
        val regex =
            Regex(
                "@Query\\(\\s*\"\"\"(.*?)\"\"\"\\s*,?\\s*\\)\\s*(?:@\\w+(?:\\([^)]*\\))?\\s*)*(?:suspend\\s+)?fun\\s+(\\w+)",
                RegexOption.DOT_MATCHES_ALL,
            )
        val raw =
            regex
                .findAll(source.readText())
                .associate { it.groupValues[2] to it.groupValues[1] }[funName]
                ?: error("No @Query found for $funName")

        return raw
            .replace("\${LocalTimeSql.LOCAL_HOUR}", LocalTimeSql.LOCAL_HOUR)
            .replace("\${LocalTimeSql.LOCAL_DAY}", LocalTimeSql.LOCAL_DAY)
            .replace("\${LocalTimeSql.LOCAL_EPOCH_LE}", LocalTimeSql.LOCAL_EPOCH_LE)
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun bind(
        sql: String,
        params: Map<String, String>,
    ): String {
        var bound = sql
        for ((k, v) in params) bound = bound.replace(Regex(":$k\\b"), v)
        return bound
    }

    private fun queryInt(
        funName: String,
        params: Map<String, String>,
    ): Int {
        val bound = bind(daoQuery(funName), params)
        connection.createStatement().executeQuery(bound).use { rs ->
            check(rs.next()) { "No row returned for $funName" }
            return rs.getInt(1)
        }
    }

    private fun insertArtist(
        id: Int,
        name: String,
    ) {
        connection.prepareStatement("INSERT INTO artists VALUES (?,?,?)").use { ps ->
            ps.setInt(1, id)
            ps.setString(2, name)
            ps.setString(3, name.lowercase())
            ps.executeUpdate()
        }
    }

    private fun insertTrack(
        id: Int,
        title: String,
        artist: String,
        album: String,
    ) {
        connection.prepareStatement("INSERT INTO tracks VALUES (?,?,?,?,NULL,NULL)").use { ps ->
            ps.setInt(1, id)
            ps.setString(2, title)
            ps.setString(3, artist)
            ps.setString(4, album)
            ps.executeUpdate()
        }
    }

    private fun insertCredit(
        trackId: Int,
        artistId: Int,
    ) {
        connection.prepareStatement("INSERT INTO track_artists VALUES (?,?,'PRIMARY',0)").use { ps ->
            ps.setInt(1, trackId)
            ps.setInt(2, artistId)
            ps.executeUpdate()
        }
    }

    private fun insertMetadata(
        trackId: Int,
        albumTitle: String?,
        releaseYear: Int?,
        genres: String?,
        tags: String?,
    ) {
        connection.prepareStatement("INSERT INTO enriched_metadata VALUES (?,?,NULL,?,?,?)").use { ps ->
            ps.setInt(1, trackId)
            ps.setString(2, albumTitle)
            if (releaseYear != null) ps.setInt(3, releaseYear) else ps.setNull(3, java.sql.Types.INTEGER)
            ps.setString(4, genres)
            ps.setString(5, tags)
            ps.executeUpdate()
        }
    }

    private fun insertEvent(
        id: Int,
        trackId: Int,
        playDuration: Long,
        timestamp: Long,
        completion: Int,
        skipped: Int,
        sessionId: String?,
        volume: Int,
    ) {
        connection.prepareStatement("INSERT INTO listening_events VALUES (?,?,?,?,?,?,?,?,?,?,?)").use { ps ->
            ps.setInt(1, id)
            ps.setInt(2, trackId)
            ps.setLong(3, playDuration)
            ps.setLong(4, timestamp)
            ps.setInt(5, completion)
            ps.setInt(6, skipped)
            ps.setString(7, sessionId)
            ps.setLong(8, timestamp + playDuration)
            ps.setInt(9, 0)
            ps.setInt(10, volume)
            ps.setInt(11, 0)
            ps.executeUpdate()
        }
    }

    private fun insertChallenge(
        challengeId: String,
        date: String,
        xpReward: Int,
        completed: Int,
    ) {
        connection.prepareStatement("INSERT INTO daily_challenges (challenge_id, date, title, description, xp_reward, target_value, current_progress, is_completed, completed_at, category, difficulty, target_metadata) VALUES (?,?,?,?,?,?,?,?,?,?,?,NULL)").use { ps ->
            ps.setString(1, challengeId)
            ps.setString(2, date)
            ps.setString(3, challengeId)
            ps.setString(4, "desc")
            ps.setInt(5, xpReward)
            ps.setInt(6, 10)
            ps.setInt(7, if (completed == 1) 10 else 0)
            ps.setInt(8, completed)
            ps.setLong(9, 0L)
            ps.setString(10, "VOLUME")
            ps.setString(11, "EASY")
            ps.executeUpdate()
        }
    }
}
