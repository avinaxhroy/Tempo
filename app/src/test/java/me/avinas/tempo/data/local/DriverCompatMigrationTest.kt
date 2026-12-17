package me.avinas.tempo.data.local

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.db.SimpleSQLiteQuery
import com.squareup.moshi.Moshi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Types

class DriverCompatMigrationTest {

    @Test
    fun `DriverCompatMigration bridges non-SupportSQLite SQLiteConnection`() {
        val jdbcConn = DriverManager.getConnection("jdbc:sqlite::memory:")
        try {
            jdbcConn.createStatement().use { stmt ->
                stmt.execute(
                    """
                    CREATE TABLE daily_challenges (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        challenge_id TEXT NOT NULL,
                        date TEXT NOT NULL,
                        title TEXT NOT NULL,
                        description TEXT NOT NULL,
                        category TEXT NOT NULL,
                        difficulty TEXT NOT NULL,
                        target_value INTEGER NOT NULL,
                        current_progress INTEGER NOT NULL,
                        is_completed INTEGER NOT NULL,
                        xp_reward INTEGER NOT NULL,
                        completed_at INTEGER NOT NULL DEFAULT 0,
                        target_metadata TEXT
                    )
                    """.trimIndent(),
                )
                stmt.execute("CREATE TABLE user_level (id INTEGER PRIMARY KEY NOT NULL, total_xp INTEGER NOT NULL)")
                stmt.execute(
                    """
                    INSERT INTO daily_challenges
                    (challenge_id, date, title, description, category, difficulty, target_value, current_progress, is_completed, xp_reward)
                    VALUES ('c1', '2026-01-01', 'T1', 'D1', 'VOLUME', 'EASY', 5, 2, 0, 25),
                           ('c1', '2026-01-01', 'T1', 'D1', 'VOLUME', 'EASY', 5, 5, 1, 25)
                    """.trimIndent(),
                )
            }

            val sqliteConnection = JdbcSQLiteConnection(jdbcConn)
            // MIGRATION_53_54 uses both execSQL and db.query("PRAGMA table_info(user_level)")
            AppDatabase.MIGRATION_53_54.migrate(sqliteConnection)

            jdbcConn.createStatement().use { stmt ->
                stmt.executeQuery("SELECT COUNT(*) FROM daily_challenges").use { rs ->
                    assertTrue(rs.next())
                    assertEquals(1, rs.getInt(1))
                }
                stmt.executeQuery("PRAGMA table_info(user_level)").use { rs ->
                    val cols = mutableSetOf<String>()
                    while (rs.next()) cols.add(rs.getString("name"))
                    assertTrue("banked_challenge_xp" in cols)
                }
            }

            // Re-running must be idempotent through the same bridge
            AppDatabase.MIGRATION_53_54.migrate(sqliteConnection)
            assertFalse(sqliteConnection.inTransaction())
        } finally {
            jdbcConn.close()
        }
    }

    @Test
    fun `SupportSQLiteQuery bridge binds args through asSupportSQLiteDatabase`() {
        val jdbcConn = DriverManager.getConnection("jdbc:sqlite::memory:")
        try {
            jdbcConn.createStatement().use { it.execute("CREATE TABLE items (id INTEGER, name TEXT)") }
            jdbcConn.createStatement().use { it.execute("INSERT INTO items VALUES (1, 'alpha'), (2, 'beta')") }
            val db = JdbcSQLiteConnection(jdbcConn).asSupportSQLiteDatabase()
            db.query(SimpleSQLiteQuery("SELECT name FROM items WHERE id = ?", arrayOf(2L))).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("beta", cursor.getString(0))
            }
        } finally {
            jdbcConn.close()
        }
    }

    @Test
    fun `full migration chain from schema 43 to 61 runs via SQLiteConnection and matches 61 schema`() {
        val schemaDir = File("schemas/me.avinas.tempo.data.local.AppDatabase")
        assertTrue("Schema dir not found at ${schemaDir.absolutePath}", schemaDir.isDirectory)

        val moshi = Moshi.Builder().build()
        val adapter = moshi.adapter<Map<String, Any>>(Map::class.java)

        @Suppress("UNCHECKED_CAST")
        fun loadEntities(version: Int): List<Map<String, Any>> {
            val json = File(schemaDir, "$version.json").readText()
            val root = adapter.fromJson(json)!!
            val db = root["database"] as Map<String, Any>
            return db["entities"] as List<Map<String, Any>>
        }

        val entities43 = loadEntities(43)
        val entities61 = loadEntities(61)

        val jdbcConn = DriverManager.getConnection("jdbc:sqlite::memory:")
        try {
            jdbcConn.createStatement().use { stmt ->
                for (entity in entities43) {
                    val tableName = entity["tableName"] as String
                    val createSql = (entity["createSql"] as String).replace("\${TABLE_NAME}", tableName)
                    stmt.execute(createSql)
                    @Suppress("UNCHECKED_CAST")
                    val indices = entity["indices"] as? List<Map<String, Any>> ?: emptyList()
                    for (index in indices) {
                        val idxSql = (index["createSql"] as String).replace("\${TABLE_NAME}", tableName)
                        stmt.execute(idxSql)
                    }
                }
                // Seed realistic old user rows that must survive the 43 -> 61 upgrade
                stmt.execute("INSERT INTO artists (id, name, normalized_name, genres) VALUES (1, 'Daft Punk', 'daft punk', '[]')")
                stmt.execute(
                    "INSERT INTO tracks (id, title, artist, primary_artist_id, content_type) " +
                        "VALUES (10, 'Around the World', 'Daft Punk', 1, 'MUSIC')",
                )
                stmt.execute(
                    "INSERT INTO listening_events (id, track_id, timestamp, playDuration, completionPercentage, source) " +
                        "VALUES (100, 10, 1700000000000, 240000, 100, 'com.spotify.music')",
                )
                stmt.execute(
                    "INSERT INTO user_preferences (id, theme, notifications, spotifyLinked, extendedAudioAnalysis, " +
                        "mergeAlternateVersions, filterPodcasts, filterAudiobooks, hasSeenHistoryCoachMark, " +
                        "hasSeenSpotlightTutorial, hasSeenStatsSortTutorial, hasSeenStatsItemClickTutorial, " +
                        "spotifyApiOnlyMode, lastfmConnected, lastfmSyncFrequency, isGamificationEnabled) " +
                        "VALUES (1, 'dark', 1, 0, 0, 0, 1, 1, 0, 0, 0, 0, 0, 0, 'NONE', 1)",
                )
            }

            val sqliteConnection = JdbcSQLiteConnection(jdbcConn)
            val migrationsFrom43 = AppDatabase.ALL_MIGRATIONS.filter { it.startVersion >= 43 }
            assertTrue("Expected migrations from 43 to 61", migrationsFrom43.isNotEmpty())
            for (migration in migrationsFrom43) {
                migration.migrate(sqliteConnection)
            }

            // Verify every table, column (name + notNull), and index from 61.json exists
            jdbcConn.createStatement().use { stmt ->
                for (entity in entities61) {
                    val tableName = entity["tableName"] as String
                    val actualCols = mutableMapOf<String, Boolean>()
                    stmt.executeQuery("PRAGMA table_info(`$tableName`)").use { rs ->
                        while (rs.next()) {
                            actualCols[rs.getString("name")] = rs.getInt("notnull") == 1 || rs.getInt("pk") > 0
                        }
                    }
                    assertTrue("Missing table $tableName after migration 43->61", actualCols.isNotEmpty())

                    @Suppress("UNCHECKED_CAST")
                    val expectedFields = entity["fields"] as List<Map<String, Any>>
                    for (field in expectedFields) {
                        val colName = field["columnName"] as String
                        assertTrue("Missing column $tableName.$colName after 43->61", colName in actualCols)
                    }

                    val actualIndices = mutableSetOf<String>()
                    stmt.executeQuery("PRAGMA index_list(`$tableName`)").use { rs ->
                        while (rs.next()) {
                            actualIndices.add(rs.getString("name"))
                        }
                    }
                    @Suppress("UNCHECKED_CAST")
                    val expectedIndices = entity["indices"] as? List<Map<String, Any>> ?: emptyList()
                    for (idx in expectedIndices) {
                        val idxName = idx["name"] as String
                        assertTrue("Missing index $idxName on $tableName after 43->61", idxName in actualIndices)
                    }
                }

                // Verify user data survived intact
                stmt.executeQuery("SELECT title, artist FROM tracks WHERE id = 10").use { rs ->
                    assertTrue(rs.next())
                    assertEquals("Around the World", rs.getString("title"))
                    assertEquals("Daft Punk", rs.getString("artist"))
                }
                stmt.executeQuery("SELECT track_id, tz_offset_minutes FROM listening_events WHERE id = 100").use { rs ->
                    assertTrue(rs.next())
                    assertEquals(10L, rs.getLong("track_id"))
                }
            }
        } finally {
            jdbcConn.close()
        }
    }

    private class JdbcSQLiteConnection(
        private val conn: java.sql.Connection,
    ) : SQLiteConnection {
        override fun prepare(sql: String): SQLiteStatement = JdbcSQLiteStatement(conn, sql)
        override fun inTransaction(): Boolean = !conn.autoCommit
        override fun close() = conn.close()
    }

    private class JdbcSQLiteStatement(
        private val conn: java.sql.Connection,
        private val sql: String,
    ) : SQLiteStatement {
        private var ps: PreparedStatement? = null
        private var rs: ResultSet? = null
        private val bindings = mutableMapOf<Int, Any?>()
        private var executed = false

        override fun bindBlob(index: Int, value: ByteArray) { bindings[index] = value }
        override fun bindDouble(index: Int, value: Double) { bindings[index] = value }
        override fun bindLong(index: Int, value: Long) { bindings[index] = value }
        override fun bindText(index: Int, value: String) { bindings[index] = value }
        override fun bindNull(index: Int) { bindings[index] = null }

        override fun step(): Boolean {
            if (!executed) {
                executed = true
                val prepared = conn.prepareStatement(sql)
                ps = prepared
                for ((idx, v) in bindings) {
                    when (v) {
                        null -> prepared.setNull(idx, Types.NULL)
                        is ByteArray -> prepared.setBytes(idx, v)
                        is Double -> prepared.setDouble(idx, v)
                        is Long -> prepared.setLong(idx, v)
                        else -> prepared.setString(idx, v.toString())
                    }
                }
                val hasResult = prepared.execute()
                if (hasResult) {
                    rs = prepared.resultSet
                } else {
                    return false
                }
            }
            return rs?.next() == true
        }

        override fun getBlob(index: Int): ByteArray = rs!!.getBytes(index + 1)
        override fun getDouble(index: Int): Double = rs!!.getDouble(index + 1)
        override fun getLong(index: Int): Long = rs!!.getLong(index + 1)
        override fun getText(index: Int): String = rs!!.getString(index + 1)
        override fun isNull(index: Int): Boolean = rs!!.getObject(index + 1) == null
        override fun getColumnCount(): Int = rs?.metaData?.columnCount ?: 0
        override fun getColumnName(index: Int): String = rs!!.metaData.getColumnName(index + 1)
        override fun getColumnType(index: Int): Int {
            val obj = rs!!.getObject(index + 1) ?: return 5
            return when (obj) {
                is Number -> if (obj is Double || obj is Float) 2 else 1
                is ByteArray -> 4
                else -> 3
            }
        }
        override fun reset() {
            rs?.close()
            rs = null
            ps?.close()
            ps = null
            executed = false
        }
        override fun clearBindings() { bindings.clear() }
        override fun close() {
            rs?.close()
            ps?.close()
        }
    }
}
