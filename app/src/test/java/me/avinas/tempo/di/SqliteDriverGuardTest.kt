package me.avinas.tempo.di

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Ensures the production database stays wired to `BundledSQLiteDriver`.
 *
 * Framework SQLite on API 26-33 lacks JSON1 (built-in JSON arrived in SQLite 3.38 / Android 14),
 * so `json_each` and `json_extract` queries in GamificationDao/StatsDao fail at runtime there.
 * Checked statically because JVM/Robolectric tests run on xerial sqlite-jdbc, which always has JSON.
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
