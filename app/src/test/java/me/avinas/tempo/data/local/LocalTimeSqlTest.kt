package me.avinas.tempo.data.local

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager
import java.time.Instant

/**
 * Verifies the query fragments in [LocalTimeSql] bucket a play by the zone it was recorded in.
 *
 * These run against in-memory SQLite so the exact SQL the DAOs ship is what gets exercised. The
 * assertions use explicitly stored offsets rather than the machine's timezone, so they hold on any
 * build host and cannot pass by accident on a box that happens to sit in the zone under test.
 */
class LocalTimeSqlTest {
    private lateinit var connection: Connection

    /** 2024-01-15T22:30:00Z -- 22:30 in the UK, 05:30 the next morning in Bangkok. */
    private val eveningInTheUk = 1_705_357_800_000L

    /** 2024-01-31T20:00:00Z -- January in the UK, February in Bangkok. */
    private val endOfJanuaryInTheUk = 1_706_731_200_000L

    @Before
    fun setUp() {
        connection = DriverManager.getConnection("jdbc:sqlite::memory:")
        connection.createStatement().use { stmt ->
            stmt.execute(
                "CREATE TABLE listening_events (" +
                    "id INTEGER PRIMARY KEY, " +
                    "track_id INTEGER, " +
                    "timestamp INTEGER, " +
                    "playDuration INTEGER NOT NULL DEFAULT 0, " +
                    "was_interrupted INTEGER NOT NULL DEFAULT 0, " +
                    "end_timestamp INTEGER DEFAULT NULL, " +
                    "tz_offset_minutes INTEGER DEFAULT NULL" +
                    ")",
            )
            stmt.execute("CREATE TABLE tracks (id INTEGER PRIMARY KEY, artist TEXT)")
        }
    }

    @After
    fun tearDown() {
        connection.close()
    }

    @Test
    fun `the same play renders in the offset it was recorded in, not the device zone`() {
        // The reported trip, in one row: a UK evening play read as 05:30 the next morning in
        // Thailand is what collapsed a 110-day streak into 40.
        insertEvent(timestamp = eveningInTheUk, offsetMinutes = 0)
        insertEvent(timestamp = eveningInTheUk, offsetMinutes = 420)

        assertEquals(listOf("2024-01-15", "2024-01-16"), strings("SELECT ${LocalTimeSql.LOCAL_DAY} FROM listening_events ORDER BY tz_offset_minutes"))
        assertEquals(listOf("22", "05"), strings("SELECT strftime('%H', ${LocalTimeSql.LOCAL_EPOCH}, 'unixepoch') FROM listening_events ORDER BY tz_offset_minutes"))
    }

    @Test
    fun `a row without an offset still lands on a day instead of dropping out`() {
        // NULL must fall back to the device offset (the pre-57 behaviour), never poison the
        // arithmetic -- a dropped row would silently shrink every day-based statistic.
        val now = System.currentTimeMillis()
        insertEvent(timestamp = now, offsetMinutes = null)

        val deviceDay = strings("SELECT date(${now / 1000}, 'unixepoch', 'localtime')").single()
        assertEquals(listOf(deviceDay), strings("SELECT ${LocalTimeSql.LOCAL_DAY} FROM listening_events"))
    }

    @Test
    fun `an implausible stored offset cannot shift a row out of its local day`() {
        // Out-of-range offsets (outside +/-1080 minutes) must fall back to the row's localtime
        // rather than shifting the timestamp decades or weeks into the future.
        insertEvent(timestamp = eveningInTheUk, offsetMinutes = 99_999)
        insertEvent(timestamp = eveningInTheUk, offsetMinutes = -99_999)

        val expectedDeviceDay = strings("SELECT date(${eveningInTheUk / 1000}, 'unixepoch', 'localtime')").single()
        assertEquals(listOf(expectedDeviceDay, expectedDeviceDay), strings("SELECT ${LocalTimeSql.LOCAL_DAY} FROM listening_events"))
    }

    @Test
    fun `streak days query credits midnight-spanning play but excludes interrupted recovery and 12h+ spans`() {
        // 23:55 UTC to 00:05 UTC (uninterrupted, 10m): credits both 2024-03-01 and 2024-03-02
        val startMidnight = Instant.parse("2024-03-01T23:55:00Z").toEpochMilli()
        val endMidnight = Instant.parse("2024-03-02T00:05:00Z").toEpochMilli()
        insertFullEvent(timestamp = startMidnight, playDuration = 600_000L, wasInterrupted = 0, endTimestamp = endMidnight, offsetMinutes = 0)

        // Interrupted recovery session crossing midnight: only start day counts
        val startInterrupted = Instant.parse("2024-03-05T23:50:00Z").toEpochMilli()
        val endInterrupted = Instant.parse("2024-03-06T09:00:00Z").toEpochMilli()
        insertFullEvent(timestamp = startInterrupted, playDuration = 300_000L, wasInterrupted = 1, endTimestamp = endInterrupted, offsetMinutes = 0)

        // Uninterrupted span > 12h: only start day counts
        val startLongSpan = Instant.parse("2024-03-10T10:00:00Z").toEpochMilli()
        val endLongSpan = Instant.parse("2024-03-11T01:00:00Z").toEpochMilli()
        insertFullEvent(timestamp = startLongSpan, playDuration = 100_000L, wasInterrupted = 0, endTimestamp = endLongSpan, offsetMinutes = 0)

        // Epoch <= 0 is ignored
        insertFullEvent(timestamp = 0L, playDuration = 100_000L, wasInterrupted = 0, endTimestamp = null, offsetMinutes = 0)

        val days = strings(LocalTimeSql.STREAK_DAYS_QUERY)
        assertEquals(listOf("2024-03-10", "2024-03-05", "2024-03-02", "2024-03-01"), days)
    }

    @Test
    fun `streak days query correlates first and last offsets with min and max timestamps`() {
        val early = Instant.parse("2024-03-03T01:00:00Z").toEpochMilli() // 10:00 in +540
        val middleNull = Instant.parse("2024-03-03T12:00:00Z").toEpochMilli()
        val late = Instant.parse("2024-03-03T20:00:00Z").toEpochMilli() // 12:00 in -480
        insertEvent(timestamp = early, offsetMinutes = 540)
        insertEvent(timestamp = middleNull, offsetMinutes = null)
        insertEvent(timestamp = late, offsetMinutes = -480)

        connection.createStatement().executeQuery(LocalTimeSql.STREAK_DAYS_QUERY).use { rs ->
            val rows = mutableListOf<Triple<String, Int?, Int?>>()
            while (rs.next()) {
                val first = rs.getObject("first_offset")?.let { (it as Number).toInt() }
                val last = rs.getObject("last_offset")?.let { (it as Number).toInt() }
                rows.add(Triple(rs.getString("listen_date"), first, last))
            }
            val march3 = rows.firstOrNull { it.first == "2024-03-03" }
            assertEquals(Triple("2024-03-03", 540, -480), march3)
        }
    }

    @Test
    fun `latest valid offset query reads only the newest non-future row and returns null on invalid or missing offset`() {
        val now = Instant.parse("2024-03-10T12:00:00Z").toEpochMilli()
        insertEvent(timestamp = now - 10_000L, offsetMinutes = 330)
        insertEvent(timestamp = now, offsetMinutes = 99_999) // newest non-future has corrupt offset
        insertEvent(timestamp = now + 86_400_000L * 10, offsetMinutes = 540) // far future

        val maxTs = now + 86_400_000L
        val query = LocalTimeSql.LATEST_VALID_OFFSET_QUERY.replace(":maxTimestampMs", maxTs.toString())
        val corruptResult = connection.createStatement().executeQuery(query).use { rs ->
            if (rs.next()) rs.getObject(1)?.let { (it as Number).toInt() } else null
        }
        // Must return NULL (fall back to device zone) rather than walking back to the stale +330 trip
        assertNull(corruptResult)

        // When the newest non-future row is valid, return it while still ignoring the far-future row
        insertEvent(timestamp = now + 1_000L, offsetMinutes = -480)
        val validResult = connection.createStatement().executeQuery(query).use { rs ->
            if (rs.next()) rs.getObject(1)?.let { (it as Number).toInt() } else null
        }
        assertEquals(-480, validResult)

        val emptyQuery = LocalTimeSql.LATEST_VALID_OFFSET_QUERY.replace(":maxTimestampMs", (now - 20_000L).toString())
        val none = connection.createStatement().executeQuery(emptyQuery).use { rs ->
            if (rs.next()) rs.getObject(1)?.let { (it as Number).toInt() } else null
        }
        assertNull(none)
    }

    @Test
    fun `discovery month follows the first listen's own offset, not a later play's`() {
        // First listen is 20:00 on 31 January in the UK (offset 0); the next play by the same
        // artist is in Bangkok (offset +420). The discovery bucket belongs to January because the
        // *first* play is the one that counts, even though the group holds two different offsets.
        connection.createStatement().use { it.execute("INSERT INTO tracks (id, artist) VALUES (1, 'Four Tet')") }
        insertEvent(timestamp = endOfJanuaryInTheUk, offsetMinutes = 0, trackId = 1)
        insertEvent(timestamp = endOfJanuaryInTheUk + 86_400_000L, offsetMinutes = 420, trackId = 1)

        val months =
            strings(
                """
                SELECT ${LocalTimeSql.LOCAL_DISCOVERY_MONTH} as month
                FROM (
                    SELECT t.artist, MIN(le.timestamp) as first_listen, le.tz_offset_minutes
                    FROM listening_events le
                    INNER JOIN tracks t ON le.track_id = t.id
                    GROUP BY t.artist
                ) min_timestamps
                GROUP BY month
                ORDER BY month DESC
                """.trimIndent(),
            )

        assertEquals(listOf("2024-01"), months)
    }

    // ---- Helpers -----------------------------------------------------------

    private fun insertEvent(
        timestamp: Long,
        offsetMinutes: Int?,
        trackId: Long = 1,
    ) {
        insertFullEvent(
            timestamp = timestamp,
            playDuration = 1000L,
            wasInterrupted = 0,
            endTimestamp = null,
            offsetMinutes = offsetMinutes,
            trackId = trackId,
        )
    }

    private fun insertFullEvent(
        timestamp: Long,
        playDuration: Long,
        wasInterrupted: Int,
        endTimestamp: Long?,
        offsetMinutes: Int?,
        trackId: Long = 1,
    ) {
        connection
            .prepareStatement(
                "INSERT INTO listening_events (track_id, timestamp, playDuration, was_interrupted, end_timestamp, tz_offset_minutes) VALUES (?, ?, ?, ?, ?, ?)",
            ).use { ps ->
                ps.setLong(1, trackId)
                ps.setLong(2, timestamp)
                ps.setLong(3, playDuration)
                ps.setInt(4, wasInterrupted)
                if (endTimestamp == null) ps.setNull(5, java.sql.Types.INTEGER) else ps.setLong(5, endTimestamp)
                if (offsetMinutes == null) ps.setNull(6, java.sql.Types.INTEGER) else ps.setInt(6, offsetMinutes)
                ps.executeUpdate()
            }
    }

    private fun strings(sql: String): List<String> {
        val values = mutableListOf<String>()
        connection.createStatement().executeQuery(sql).use { rs ->
            while (rs.next()) values.add(rs.getString(1))
        }
        return values
    }
}
