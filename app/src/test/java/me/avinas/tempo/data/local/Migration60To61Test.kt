package me.avinas.tempo.data.local

import androidx.sqlite.db.SupportSQLiteDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Proxy
import java.sql.Connection
import java.sql.DriverManager

class Migration60To61Test {
    private lateinit var dbFile: File
    private lateinit var connection: Connection

    @Before
    fun setUp() {
        dbFile = File.createTempFile("tempo_migration_60_61_", ".db")
        connection = DriverManager.getConnection("jdbc:sqlite:${dbFile.absolutePath}")
        connection.createStatement().use { stmt ->
            stmt.execute("PRAGMA foreign_keys=ON")
            stmt.execute(
                """
                CREATE TABLE tracks (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    title TEXT NOT NULL,
                    artist_id INTEGER NOT NULL,
                    album_id INTEGER,
                    duration_ms INTEGER NOT NULL DEFAULT 0,
                    normalized_key TEXT NOT NULL
                )
                """.trimIndent(),
            )
            stmt.execute(
                "CREATE INDEX IF NOT EXISTS `index_tracks_title_lower` ON `tracks` (`title` COLLATE NOCASE)",
            )
            stmt.execute(
                "INSERT INTO tracks (id, title, artist_id, duration_ms, normalized_key) VALUES (1, 'Track A', 1, 200000, 'a')",
            )
        }
    }

    @After
    fun tearDown() {
        connection.close()
        dbFile.delete()
    }

    @Test
    fun `migration 60 to 61 creates dynamic track_segment_replays table, indices, and cascade delete`() {
        val db = proxyDatabase()
        AppDatabase.MIGRATION_60_61.migrate(db)

        val columns = mutableListOf<String>()
        connection.createStatement().use { stmt ->
            stmt.executeQuery("PRAGMA table_info(`track_segment_replays`)").use { rs ->
                while (rs.next()) {
                    columns.add(rs.getString("name"))
                }
            }
        }
        assertEquals(
            listOf(
                "id",
                "track_id",
                "start_ms",
                "end_ms",
                "replay_count",
                "session_count",
                "last_replayed_at",
            ),
            columns,
        )

        val indices = mutableSetOf<String>()
        connection.createStatement().use { stmt ->
            stmt.executeQuery("PRAGMA index_list(`track_segment_replays`)").use { rs ->
                while (rs.next()) {
                    indices.add(rs.getString("name"))
                }
            }
        }
        assertTrue(indices.contains("index_track_segment_replays_track_id"))
        assertTrue(indices.contains("index_track_segment_replays_track_id_replay_count"))

        val trackIndices = mutableSetOf<String>()
        connection.createStatement().use { stmt ->
            stmt.executeQuery("PRAGMA index_list(`tracks`)").use { rs ->
                while (rs.next()) {
                    trackIndices.add(rs.getString("name"))
                }
            }
        }
        assertFalse(trackIndices.contains("index_tracks_title_lower"))

        // Foreign key ON DELETE CASCADE cleans up segments when track is deleted
        connection.createStatement().use { stmt ->
            stmt.execute(
                "INSERT INTO track_segment_replays (track_id, start_ms, end_ms, replay_count, session_count, last_replayed_at) " +
                    "VALUES (1, 42000, 71000, 3, 2, 123456)",
            )
            stmt.execute("DELETE FROM tracks WHERE id = 1")
            stmt.executeQuery("SELECT COUNT(*) FROM track_segment_replays").use { rs ->
                rs.next()
                assertEquals(0, rs.getInt(1))
            }
        }
    }

    @Test
    fun `migration 60 to 61 is idempotent when re-entered`() {
        val db = proxyDatabase()
        AppDatabase.MIGRATION_60_61.migrate(db)
        AppDatabase.MIGRATION_60_61.migrate(db)

        val columns = mutableListOf<String>()
        connection.createStatement().use { stmt ->
            stmt.executeQuery("PRAGMA table_info(`track_segment_replays`)").use { rs ->
                while (rs.next()) {
                    columns.add(rs.getString("name"))
                }
            }
        }
        assertEquals(7, columns.size)
    }

    private fun proxyDatabase(): SupportSQLiteDatabase {
        val handler =
            InvocationHandler { _, method, args ->
                when (method.name) {
                    "execSQL" -> {
                        connection.createStatement().use { it.execute(args[0] as String) }
                        null
                    }
                    "inTransaction" -> false
                    "isDbLockedByCurrentThread" -> false
                    "isOpen" -> !connection.isClosed
                    else -> throw UnsupportedOperationException("Unexpected call '${method.name}'")
                }
            }
        return Proxy.newProxyInstance(
            javaClass.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java),
            handler,
        ) as SupportSQLiteDatabase
    }
}
