package me.avinas.tempo.di

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Fails the build if the production database is ever opened without the bundled SQLite driver.
 *
 * This exists because the framework SQLite shipped with Android 8–13 (API 26–33) is compiled
 * without JSON1 — verified against the AOSP build flags, where `SQLITE_ENABLE_JSON1` never
 * appears and SQLite only gained built-in JSON in 3.38 (first shipped in Android 14). DAO
 * queries use `json_each` (GamificationDao genre counts feeding XP, badges and daily
 * challenges) and `json_extract` (StatsDao audio-feature stats), so on those devices every
 * gamification recompute died at query-compile time with "no such table: json_each", the
 * profile screen showed the raw SQLite error, and XP/badges/challenges silently froze.
 *
 * Unit tests never caught it because they execute the same SQL against xerial sqlite-jdbc,
 * a modern bundled build where JSON is always present — the test environment diverges from
 * the device environment, which is exactly what the bundled driver eliminates.
 *
 * A reference check rather than a runtime one: whether the fix is wired is a property of the
 * source, and a Robolectric or JVM test would open the database through whatever SQLite the
 * host provides, proving nothing about what production devices run.
 */
class SqliteDriverGuardTest {

    @Test
    fun `production database builder wires the bundled SQLite driver`() {
        val source = File("src/main/java/me/avinas/tempo/di/DatabaseModule.kt")
        assertTrue(
            "DatabaseModule.kt not found at ${source.absolutePath} (unit tests run from the app module dir)",
            source.isFile,
        )
        val text = source.readText()

        assertTrue(
            "DatabaseModule must install BundledSQLiteDriver: the DAOs depend on JSON " +
                "functions (json_each/json_extract) that the framework SQLite on API 26-33 " +
                "does not provide. Removing .setDriver(BundledSQLiteDriver()) re-breaks " +
                "gamification and audio-feature stats on Android 8-13.",
            text.contains("setDriver(BundledSQLiteDriver())"),
        )
        assertTrue(
            "DatabaseModule must import androidx.sqlite.driver.bundled.BundledSQLiteDriver",
            text.contains("import androidx.sqlite.driver.bundled.BundledSQLiteDriver"),
        )
    }

    @Test
    fun `DAO queries still rely on JSON functions, so the driver is load-bearing`() {
        // This test documents the coupling in both directions: as long as any DAO SQL uses
        // json_* functions, the driver above is not optional. If every json_* usage is one
        // day rewritten into portable SQL, this test starts failing — that is the signal to
        // re-evaluate whether the bundled driver is still needed, not to delete the driver
        // blindly.
        val daoDir = File("src/main/java/me/avinas/tempo/data/local/dao")
        assertTrue("DAO directory not found at ${daoDir.absolutePath}", daoDir.isDirectory)
        val jsonUsage =
            daoDir.listFiles { f -> f.extension == "kt" }
                .orEmpty()
                .flatMap { f ->
                    Regex("json_(each|tree|extract|object|array|type|valid|quote|group_array|group_object|patch|remove|replace|set|insert)")
                        .findAll(f.readText())
                        .map { "${f.name}: ${it.value}" }
                        .toList()
                }

        assertTrue(
            "no json_* usage found in DAO SQL — if the queries were rewritten to portable " +
                "SQL, re-evaluate whether BundledSQLiteDriver is still required instead of " +
                "deleting this test; if they were not, the scan itself is broken",
            jsonUsage.isNotEmpty(),
        )
    }
}
