package me.avinas.tempo.data.musicolet

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import java.io.File
import java.util.Locale

/**
 * Reads a decrypted Musicolet database with Android's own SQLite implementation.
 *
 * Databases are opened read-only with `NO_LOCALIZED_COLLATORS` so missing or foreign
 * `android_metadata` tables never cause errors. Streaming queries project only the
 * columns needed by the parser (never `SELECT *`), keeping memory O(1) per row and
 * avoiding `SQLiteBlobTooBigException` on unrelated columns.
 */
internal class AndroidMusicoletTableOpener : MusicoletTableOpener {
    override fun openSingleTable(dbFile: File): MusicoletTable? {
        if (!dbFile.exists() || !dbFile.canRead()) return null
        MusicoletCrypto.normalizeWalHeader(dbFile)
        return try {
            SQLiteDatabase
                .openDatabase(
                    dbFile.absolutePath,
                    null,
                    SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS,
                ).use { database -> readFirstUserTable(database) }
        } catch (e: Exception) {
            // A truncated, half-decrypted or foreign file lands here; the caller treats
            // an unreadable database as "nothing to import", never as a crash.
            Log.w(TAG, "Could not read Musicolet database ${dbFile.name}", e)
            null
        }
    }

    override fun streamTable(
        dbFile: File,
        preferredTableNames: List<String>,
        requiredAnyColumns: Set<String>,
        requestedColumns: List<String>,
        onSchema: (MusicoletTableSchema) -> Boolean,
        onRow: (MusicoletRowView) -> Unit,
    ): MusicoletTableSchema? {
        if (!dbFile.exists() || !dbFile.canRead()) return null
        MusicoletCrypto.normalizeWalHeader(dbFile)
        return try {
            SQLiteDatabase
                .openDatabase(
                    dbFile.absolutePath,
                    null,
                    SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS,
                ).use { database ->
                    val (tableName, actualColumns) =
                        selectTable(database, preferredTableNames, requiredAnyColumns) ?: return@use null
                    val actualByLower = actualColumns.associateBy { it.lowercase(Locale.ROOT) }
                    val schema = MusicoletTableSchema(tableName, actualColumns)
                    if (!onSchema(schema)) return@use schema

                    val projected =
                        if (requestedColumns.isEmpty()) {
                            actualColumns
                        } else {
                            requestedColumns
                                .mapNotNull { actualByLower[it.lowercase(Locale.ROOT)] }
                                .distinct()
                        }
                    if (projected.isEmpty()) return@use schema

                    val selectClause = projected.joinToString(", ") { quoteIdent(it) }
                    val colIndex =
                        projected.withIndex().associate { (pos, col) -> col.lowercase(Locale.ROOT) to pos }

                    database.rawQuery("SELECT $selectClause FROM ${quoteIdent(tableName)}", null).use { cursor ->
                        val rowView =
                            object : MusicoletRowView {
                                override fun string(column: String): String? {
                                    val pos = colIndex[column.lowercase(Locale.ROOT)] ?: return null
                                    val raw = readValue(cursor, pos) ?: return null
                                    return MusicoletTable.stringifyValue(raw).takeIf { it.isNotEmpty() }
                                }

                                override fun long(column: String): Long? {
                                    val pos = colIndex[column.lowercase(Locale.ROOT)] ?: return null
                                    return MusicoletTable.parseLongValue(readValue(cursor, pos))
                                }
                            }
                        while (cursor.moveToNext()) {
                            onRow(rowView)
                        }
                    }
                    schema
                }
        } catch (e: Exception) {
            Log.w(TAG, "Could not stream Musicolet database ${dbFile.name}", e)
            null
        }
    }

    private fun readFirstUserTable(database: SQLiteDatabase): MusicoletTable? {
        val (tableName, _) = selectTable(database, emptyList(), emptySet()) ?: return null
        val quoted = quoteIdent(tableName)
        database.rawQuery("SELECT * FROM $quoted", null).use { cursor ->
            val columns = cursor.columnNames.toList()
            val rows = ArrayList<List<Any?>>()
            while (cursor.moveToNext()) {
                val row = ArrayList<Any?>(columns.size)
                for (position in columns.indices) {
                    row.add(readValue(cursor, position))
                }
                rows.add(row)
            }
            return MusicoletTable(tableName, columns, rows)
        }
    }

    private fun selectTable(
        database: SQLiteDatabase,
        preferredTableNames: List<String>,
        requiredAnyColumns: Set<String>,
    ): Pair<String, List<String>>? {
        val tables = listUserTables(database)
        if (tables.isEmpty()) return null

        for (preferred in preferredTableNames) {
            val match = tables.firstOrNull { it.equals(preferred, ignoreCase = true) }
            if (match != null) {
                return match to readColumnNames(database, match)
            }
        }

        if (requiredAnyColumns.isNotEmpty()) {
            val lowerRequired = requiredAnyColumns.mapTo(HashSet()) { it.lowercase(Locale.ROOT) }
            for (table in tables) {
                val cols = readColumnNames(database, table)
                if (cols.any { it.lowercase(Locale.ROOT) in lowerRequired }) {
                    return table to cols
                }
            }
        }

        val first = tables.first()
        return first to readColumnNames(database, first)
    }

    private fun listUserTables(database: SQLiteDatabase): List<String> {
        val result = mutableListOf<String>()
        database
            .rawQuery(
                "SELECT name FROM sqlite_master WHERE type='table' " +
                    "AND name NOT LIKE 'sqlite_%' AND lower(name) != 'android_metadata' " +
                    "ORDER BY name",
                null,
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    cursor.getString(0)?.let { result.add(it) }
                }
            }
        return result
    }

    private fun readColumnNames(
        database: SQLiteDatabase,
        tableName: String,
    ): List<String> {
        val columns = mutableListOf<String>()
        database.rawQuery("PRAGMA table_info(${quoteIdent(tableName)})", null).use { cursor ->
            val nameIdx = cursor.getColumnIndex("name").takeIf { it >= 0 } ?: 1
            while (cursor.moveToNext()) {
                cursor.getString(nameIdx)?.let { columns.add(it) }
            }
        }
        return columns
    }

    private fun quoteIdent(name: String): String = "\"" + name.replace("\"", "\"\"") + "\""

    private fun readValue(
        cursor: Cursor,
        position: Int,
    ): Any? =
        when (cursor.getType(position)) {
            Cursor.FIELD_TYPE_NULL -> null
            Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(position)
            Cursor.FIELD_TYPE_FLOAT -> cursor.getDouble(position)
            Cursor.FIELD_TYPE_BLOB -> cursor.getBlob(position)
            else -> cursor.getString(position)
        }

    private companion object {
        const val TAG = "MusicoletSqlite"
    }
}
