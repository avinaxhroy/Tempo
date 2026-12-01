package me.avinas.tempo.data.local

import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Proxy
import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet
import java.sql.Statement

class Migration59To60Test {
    private lateinit var connection: Connection

    private val userPreferences59CreateSql =
        """
        CREATE TABLE IF NOT EXISTS `user_preferences` (
            `id` INTEGER NOT NULL,
            `theme` TEXT NOT NULL,
            `notifications` INTEGER NOT NULL,
            `spotifyLinked` INTEGER NOT NULL,
            `extendedAudioAnalysis` INTEGER NOT NULL,
            `mergeAlternateVersions` INTEGER NOT NULL,
            `filterPodcasts` INTEGER NOT NULL,
            `filterAudiobooks` INTEGER NOT NULL,
            `hasSeenHistoryCoachMark` INTEGER NOT NULL,
            `hasSeenSpotlightTutorial` INTEGER NOT NULL,
            `hasSeenStatsSortTutorial` INTEGER NOT NULL,
            `hasSeenStatsItemClickTutorial` INTEGER NOT NULL,
            `lastWeeklyReminderShown` TEXT,
            `lastMonthlyReminderShown` TEXT,
            `lastYearlyReminderShown` TEXT,
            `lastAllTimeReminderShown` TEXT,
            `spotifyApiOnlyMode` INTEGER NOT NULL,
            `spotifyImportCursor` TEXT,
            `lastSpotifyImportTimestamp` INTEGER,
            `lastfmUsername` TEXT,
            `lastfmConnected` INTEGER NOT NULL,
            `lastfmSyncFrequency` TEXT NOT NULL,
            `smartChallengeNotifHour` INTEGER,
            `smartChallengeNotifCalcTime` INTEGER,
            `isGamificationEnabled` INTEGER NOT NULL,
            `pauseTrackingOnLowBattery` INTEGER NOT NULL,
            `lastSpotlightStoryViewed` TEXT,
            `hideStreaks` INTEGER NOT NULL,
            PRIMARY KEY(`id`)
        )
        """.trimIndent()

    @Before
    fun setUp() {
        connection = DriverManager.getConnection("jdbc:sqlite::memory:")
        connection.createStatement().use { stmt ->
            stmt.execute("PRAGMA foreign_keys = OFF")
            stmt.execute(userPreferences59CreateSql)
        }
    }

    @After
    fun tearDown() {
        connection.close()
    }

    @Test
    fun `creates listenbrainz_import_metadata table and adds user_preferences columns`() {
        AppDatabase.MIGRATION_59_60.migrate(proxyDatabase())

        val tableCols = tableColumns("listenbrainz_import_metadata")
        assertTrue(
            tableCols.containsAll(
                listOf(
                    "id",
                    "listenbrainz_username",
                    "import_mode",
                    "import_tier",
                    "active_track_threshold",
                    "recent_months_included",
                    "total_listens_found",
                    "earliest_listen",
                    "latest_listen",
                    "status",
                    "current_max_ts",
                    "pages_fetched",
                    "listens_processed",
                    "events_imported",
                    "tracks_created",
                    "artists_created",
                    "listens_archived",
                    "duplicates_skipped",
                    "last_sync_cursor",
                    "last_sync_timestamp",
                    "import_started_at",
                    "import_completed_at",
                    "error_message",
                ),
            ),
        )

        val prefCols = tableColumns("user_preferences")
        assertTrue(prefCols.contains("listenbrainzUsername"))
        assertTrue(prefCols.contains("listenbrainzConnected"))
        assertTrue(prefCols.contains("listenbrainzSyncFrequency"))
    }

    @Test
    fun `migration is idempotent when re-entered`() {
        val db = proxyDatabase()
        AppDatabase.MIGRATION_59_60.migrate(db)
        val firstState =
            tableColumns("listenbrainz_import_metadata") to tableColumns("user_preferences")

        AppDatabase.MIGRATION_59_60.migrate(db)
        val secondState =
            tableColumns("listenbrainz_import_metadata") to tableColumns("user_preferences")

        assertEquals(firstState, secondState)
    }

    private fun tableColumns(table: String): List<String> {
        val columns = mutableListOf<String>()
        connection.createStatement().executeQuery("PRAGMA table_info($table)").use { rs ->
            while (rs.next()) columns.add(rs.getString("name"))
        }
        return columns
    }

    private fun proxyDatabase(): SupportSQLiteDatabase {
        val handler =
            InvocationHandler { _, method, args ->
                when (method.name) {
                    "execSQL" -> {
                        connection.createStatement().use { it.execute(args[0] as String) }
                        null
                    }
                    "query" -> {
                        val stmt = connection.createStatement()
                        val rs = stmt.executeQuery(args[0] as String)
                        cursorProxy(stmt, rs)
                    }
                    "inTransaction" -> false
                    "isDbLockedByCurrentThread" -> false
                    "isOpen" -> true
                    else -> throw UnsupportedOperationException("Unexpected call '${method.name}'")
                }
            }
        return Proxy.newProxyInstance(
            javaClass.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java),
            handler,
        ) as SupportSQLiteDatabase
    }

    private fun cursorProxy(
        stmt: Statement,
        rs: ResultSet,
    ): Cursor {
        val handler =
            InvocationHandler { _, method, args ->
                when (method.name) {
                    "moveToNext" -> rs.next()
                    "getString" -> rs.getString((args[0] as Int) + 1)
                    "getLong" -> rs.getLong((args[0] as Int) + 1)
                    "getInt" -> rs.getInt((args[0] as Int) + 1)
                    "getColumnIndex" -> rs.findColumn(args[0] as String) - 1
                    "getColumnCount" -> rs.metaData.columnCount
                    "close" -> {
                        rs.close()
                        stmt.close()
                        null
                    }
                    "isAfterLast" -> rs.isAfterLast
                    "isClosed" -> rs.isClosed
                    else -> throw UnsupportedOperationException("Unexpected call '${method.name}'")
                }
            }
        return Proxy.newProxyInstance(
            javaClass.classLoader,
            arrayOf(Cursor::class.java),
            handler,
        ) as Cursor
    }
}
