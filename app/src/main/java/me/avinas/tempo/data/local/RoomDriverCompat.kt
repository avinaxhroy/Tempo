package me.avinas.tempo.data.local

import android.database.Cursor
import androidx.room.RoomDatabase
import androidx.room.immediateTransaction
import androidx.room.migration.Migration
import androidx.room.useWriterConnection
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteProgram
import androidx.sqlite.db.SupportSQLiteQuery
import androidx.sqlite.driver.SupportSQLiteConnection
import androidx.sqlite.execSQL
import java.lang.reflect.Proxy

/**
 * Runs [block] inside an immediate write transaction using Room's driver-compatible
 * [useWriterConnection] API.
 *
 * Unlike `RoomDatabase.withTransaction`, which calls `openHelper.writableDatabase` and throws
 * `IllegalStateException` when a [androidx.sqlite.SQLiteDriver] (such as `BundledSQLiteDriver`)
 * is configured, this works both with `BundledSQLiteDriver` in production and with
 * `SupportSQLiteOpenHelper` in compatibility mode (e.g. `inMemoryDatabaseBuilder` unit tests).
 */
suspend fun <R> RoomDatabase.withWriteTransaction(block: suspend () -> R): R =
    useWriterConnection { transactor ->
        transactor.immediateTransaction { block() }
    }

/**
 * Base [Migration] that bridges Room's driver-mode `migrate(SQLiteConnection)` to existing
 * `migrate(SupportSQLiteDatabase)` implementations.
 *
 * Room 2.8+ throws [NotImplementedError] from [Migration.migrate] when a [androidx.sqlite.SQLiteDriver]
 * is configured unless `migrate(SQLiteConnection)` is overridden.
 */
abstract class DriverCompatMigration(
    startVersion: Int,
    endVersion: Int,
) : Migration(startVersion, endVersion) {
    final override fun migrate(connection: SQLiteConnection) {
        if (connection is SupportSQLiteConnection) {
            migrate(connection.db)
        } else {
            migrate(connection.asSupportSQLiteDatabase())
        }
    }
}

private const val SQLITE_TYPE_INTEGER = 1
private const val SQLITE_TYPE_FLOAT = 2
private const val SQLITE_TYPE_TEXT = 3
private const val SQLITE_TYPE_BLOB = 4
private const val SQLITE_TYPE_NULL = 5

internal fun SQLiteConnection.asSupportSQLiteDatabase(): SupportSQLiteDatabase {
    val conn = this
    return Proxy.newProxyInstance(
        SupportSQLiteDatabase::class.java.classLoader,
        arrayOf(SupportSQLiteDatabase::class.java),
    ) { _, method, args ->
        when (method.name) {
            "execSQL" -> {
                val sql = args[0] as String
                if (args.size == 1) {
                    conn.execSQL(sql)
                } else {
                    @Suppress("UNCHECKED_CAST")
                    val bindArgs = args[1] as? Array<out Any?>
                    conn.prepare(sql).use { stmt ->
                        bindArgs?.let { stmt.bindArguments(it) }
                        stmt.step()
                    }
                }
                Unit
            }

            "query" -> {
                when (val first = args[0]) {
                    is String -> {
                        @Suppress("UNCHECKED_CAST")
                        val bindArgs = if (args.size > 1) args[1] as? Array<out Any?> else null
                        queryToCursor(conn, first, bindArgs)
                    }
                    is SupportSQLiteQuery -> {
                        val bound = mutableMapOf<Int, Any?>()
                        first.bindTo(createProgramProxy(bound))
                        val maxIdx = bound.keys.maxOrNull() ?: 0
                        val bindArgs = if (maxIdx > 0) Array<Any?>(maxIdx) { idx -> bound[idx + 1] } else null
                        queryToCursor(conn, first.sql, bindArgs)
                    }
                    else -> throw UnsupportedOperationException("Unsupported query arg: ${first?.javaClass}")
                }
            }

            "inTransaction" -> conn.inTransaction()
            "isOpen" -> true
            "close" -> Unit
            else -> throw UnsupportedOperationException(
                "SupportSQLiteDatabase.${method.name} is not supported in DriverCompatMigration",
            )
        }
    } as SupportSQLiteDatabase
}

private fun createProgramProxy(bound: MutableMap<Int, Any?>): SupportSQLiteProgram =
    Proxy.newProxyInstance(
        SupportSQLiteProgram::class.java.classLoader,
        arrayOf(SupportSQLiteProgram::class.java),
    ) { _, method, args ->
        when (method.name) {
            "bindNull" -> bound[args[0] as Int] = null
            "bindLong" -> bound[args[0] as Int] = args[1] as Long
            "bindDouble" -> bound[args[0] as Int] = args[1] as Double
            "bindString" -> bound[args[0] as Int] = args[1] as String
            "bindBlob" -> bound[args[0] as Int] = args[1] as ByteArray
            "clearBindings" -> bound.clear()
            "close" -> Unit
            else -> throw UnsupportedOperationException("SupportSQLiteProgram.${method.name} is not supported")
        }
        Unit
    } as SupportSQLiteProgram

private fun SQLiteStatement.bindArguments(args: Array<out Any?>) {
    args.forEachIndexed { index, value ->
        val bindIndex = index + 1
        when (value) {
            null -> bindNull(bindIndex)
            is ByteArray -> bindBlob(bindIndex, value)
            is Float -> bindDouble(bindIndex, value.toDouble())
            is Double -> bindDouble(bindIndex, value)
            is Number -> bindLong(bindIndex, value.toLong())
            is Boolean -> bindLong(bindIndex, if (value) 1L else 0L)
            else -> bindText(bindIndex, value.toString())
        }
    }
}

private fun queryToCursor(
    connection: SQLiteConnection,
    sql: String,
    bindArgs: Array<out Any?>?,
): Cursor {
    var columnNames: List<String>? = null
    val rows = ArrayList<Array<Any?>>()
    connection.prepare(sql).use { stmt ->
        bindArgs?.let { stmt.bindArguments(it) }
        while (stmt.step()) {
            val cols = columnNames ?: List(stmt.getColumnCount()) { idx -> stmt.getColumnName(idx) }
                .also { columnNames = it }
            val row = Array<Any?>(cols.size) { col ->
                when (stmt.getColumnType(col)) {
                    SQLITE_TYPE_NULL -> null
                    SQLITE_TYPE_INTEGER -> stmt.getLong(col)
                    SQLITE_TYPE_FLOAT -> stmt.getDouble(col)
                    SQLITE_TYPE_TEXT -> stmt.getText(col)
                    SQLITE_TYPE_BLOB -> stmt.getBlob(col)
                    else -> if (stmt.isNull(col)) null else stmt.getText(col)
                }
            }
            rows.add(row)
        }
        if (columnNames == null) {
            columnNames = List(stmt.getColumnCount()) { idx -> stmt.getColumnName(idx) }
        }
    }

    var pos = -1
    var closed = false
    val colNamesArray = columnNames.orEmpty().toTypedArray()

    return Proxy.newProxyInstance(
        Cursor::class.java.classLoader,
        arrayOf(Cursor::class.java),
    ) { _, method, args ->
        when (method.name) {
            "getCount" -> rows.size
            "getPosition" -> pos
            "moveToFirst" -> {
                pos = if (rows.isNotEmpty()) 0 else -1
                rows.isNotEmpty()
            }
            "moveToLast" -> {
                pos = rows.size - 1
                rows.isNotEmpty()
            }
            "moveToNext" -> {
                if (pos + 1 < rows.size) {
                    pos++
                    true
                } else {
                    pos = rows.size
                    false
                }
            }
            "moveToPrevious" -> {
                if (pos - 1 >= 0) {
                    pos--
                    true
                } else {
                    pos = -1
                    false
                }
            }
            "moveToPosition" -> {
                val target = args[0] as Int
                when {
                    target < 0 -> {
                        pos = -1
                        false
                    }
                    target >= rows.size -> {
                        pos = rows.size
                        false
                    }
                    else -> {
                        pos = target
                        true
                    }
                }
            }
            "isBeforeFirst" -> rows.isEmpty() || pos < 0
            "isAfterLast" -> rows.isEmpty() || pos >= rows.size
            "isFirst" -> rows.isNotEmpty() && pos == 0
            "isLast" -> rows.isNotEmpty() && pos == rows.size - 1
            "getColumnCount" -> colNamesArray.size
            "getColumnName" -> colNamesArray[args[0] as Int]
            "getColumnNames" -> colNamesArray.clone()
            "getColumnIndex" -> {
                val name = args[0] as String
                colNamesArray.indexOfFirst { it.equals(name, ignoreCase = true) }
            }
            "getColumnIndexOrThrow" -> {
                val name = args[0] as String
                val idx = colNamesArray.indexOfFirst { it.equals(name, ignoreCase = true) }
                if (idx < 0) throw IllegalArgumentException("column '$name' does not exist")
                idx
            }
            "isNull" -> rows[pos][args[0] as Int] == null
            "getType" -> when (rows[pos][args[0] as Int]) {
                null -> Cursor.FIELD_TYPE_NULL
                is Long, is Int, is Short, is Byte -> Cursor.FIELD_TYPE_INTEGER
                is Double, is Float -> Cursor.FIELD_TYPE_FLOAT
                is ByteArray -> Cursor.FIELD_TYPE_BLOB
                else -> Cursor.FIELD_TYPE_STRING
            }
            "getString" -> rows[pos][args[0] as Int]?.toString()
            "getLong" -> when (val v = rows[pos][args[0] as Int]) {
                is Number -> v.toLong()
                is String -> v.toLongOrNull() ?: 0L
                else -> 0L
            }
            "getInt" -> when (val v = rows[pos][args[0] as Int]) {
                is Number -> v.toInt()
                is String -> v.toIntOrNull() ?: 0
                else -> 0
            }
            "getShort" -> when (val v = rows[pos][args[0] as Int]) {
                is Number -> v.toShort()
                is String -> v.toShortOrNull() ?: 0.toShort()
                else -> 0.toShort()
            }
            "getFloat" -> when (val v = rows[pos][args[0] as Int]) {
                is Number -> v.toFloat()
                is String -> v.toFloatOrNull() ?: 0f
                else -> 0f
            }
            "getDouble" -> when (val v = rows[pos][args[0] as Int]) {
                is Number -> v.toDouble()
                is String -> v.toDoubleOrNull() ?: 0.0
                else -> 0.0
            }
            "getBlob" -> rows[pos][args[0] as Int] as? ByteArray
            "close" -> {
                closed = true
                Unit
            }
            "isClosed" -> closed
            else -> throw UnsupportedOperationException(
                "Cursor.${method.name} is not supported in DriverCompatMigration",
            )
        }
    } as Cursor
}
