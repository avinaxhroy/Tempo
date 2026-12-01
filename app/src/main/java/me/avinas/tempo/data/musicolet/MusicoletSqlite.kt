package me.avinas.tempo.data.musicolet

import java.io.File
import java.util.Locale

/**
 * One table read out of a decrypted Musicolet database.
 *
 * Musicolet's databases each hold a single primary table (`TABLE_SONGS` in `DB_SONGS_LOG`,
 * and a play-count table with `COL_PATH`/`COL_NUM_PLAYED` in each `PCs_*` file), alongside
 * Android system metadata (`android_metadata`, `sqlite_sequence`). Column lookup is
 * case-insensitive because column names are not guaranteed to keep their documented casing.
 */
class MusicoletTable(
    val name: String,
    columns: List<String>,
    val rows: List<List<Any?>>,
) {
    private val index: Map<String, Int> =
        columns.withIndex().associate { (position, column) -> column.lowercase(Locale.ROOT) to position }

    fun has(column: String): Boolean = index.containsKey(column.lowercase(Locale.ROOT))

    private fun value(
        row: List<Any?>,
        column: String,
    ): Any? = index[column.lowercase(Locale.ROOT)]?.let { row.getOrNull(it) }

    /** Text value of [column], or null when absent or SQL NULL. */
    fun string(
        row: List<Any?>,
        column: String,
    ): String? = value(row, column)?.let { stringifyValue(it) }?.takeIf { it.isNotEmpty() }

    /** Integer value of [column], or null when absent, NULL, or not a number. */
    fun long(
        row: List<Any?>,
        column: String,
    ): Long? = parseLongValue(value(row, column))

    internal companion object {
        fun stringifyValue(raw: Any?): String =
            when (raw) {
                is ByteArray -> raw.toString(Charsets.UTF_8)
                is String -> raw
                null -> ""
                else -> raw.toString()
            }

        fun parseLongValue(raw: Any?): Long? =
            when (raw) {
                null -> null
                is Number -> raw.toLong()
                else -> stringifyValue(raw).trim().toLongOrNull()
            }
    }
}

/** Schema metadata for a table being streamed out of a Musicolet SQLite database. */
class MusicoletTableSchema(
    val name: String,
    columns: Collection<String>,
) {
    private val columnSet: Set<String> = columns.mapTo(HashSet()) { it.lowercase(Locale.ROOT) }

    fun has(column: String): Boolean = column.lowercase(Locale.ROOT) in columnSet
}

/** Cursor-backed view of one row during streaming table iteration (reused per row). */
interface MusicoletRowView {
    fun string(column: String): String?

    fun long(column: String): Long?
}

/**
 * Opens a decrypted Musicolet database file and reads its target table.
 *
 * This is the one seam that cannot run on a plain JVM: Android reads the file with
 * `android.database.sqlite.SQLiteDatabase`, while unit tests read it through the
 * bundled SQLite JDBC driver. Everything above it — period aggregation, path
 * joining, reconstruction — is pure and tested on both.
 */
fun interface MusicoletTableOpener {
    /** Returns the database's primary user table, or null when [dbFile] is missing or unreadable. */
    fun openSingleTable(dbFile: File): MusicoletTable?

    /**
     * Streams rows from the matching table in [dbFile] using column projection so large
     * libraries never materialize `SELECT *` into heap or trip Android's 2 MB CursorWindow cap.
     *
     * Returns the table schema when opened and streamed, or null when [dbFile] is unreadable
     * or contains no user tables.
     */
    fun streamTable(
        dbFile: File,
        preferredTableNames: List<String>,
        requiredAnyColumns: Set<String>,
        requestedColumns: List<String>,
        onSchema: (MusicoletTableSchema) -> Boolean,
        onRow: (MusicoletRowView) -> Unit,
    ): MusicoletTableSchema? {
        val table = openSingleTable(dbFile) ?: return null
        val schema =
            MusicoletTableSchema(
                name = table.name,
                columns = requestedColumns.filter { table.has(it) },
            )
        if (!onSchema(schema)) return schema
        for (row in table.rows) {
            onRow(
                object : MusicoletRowView {
                    override fun string(column: String): String? = table.string(row, column)

                    override fun long(column: String): Long? = table.long(row, column)
                },
            )
        }
        return schema
    }
}
