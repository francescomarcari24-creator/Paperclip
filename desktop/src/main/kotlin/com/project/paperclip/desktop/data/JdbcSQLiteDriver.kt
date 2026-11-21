package com.project.paperclip.desktop.data

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteException
import androidx.sqlite.SQLiteStatement
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.SQLException
import java.sql.Connection as JdbcConnection

/**
 * Room's SQLite driver over sqlite-jdbc (xerial). androidx.sqlite's bundled driver has no
 * Windows ARM64 library, sqlite-jdbc does. Adapts the JDBC model (execute, then a ResultSet)
 * to the step model of [SQLiteStatement]: binding is 1-based like JDBC, columns 0-based.
 */
class JdbcSQLiteDriver : SQLiteDriver {
    override fun open(fileName: String): SQLiteConnection = try {
        Connection(DriverManager.getConnection("jdbc:sqlite:$fileName"))
    } catch (e: SQLException) {
        throw SQLiteException("Impossibile aprire $fileName: ${e.message}")
    }

    private class Connection(private val jdbc: JdbcConnection) : SQLiteConnection {
        // Room runs BEGIN/END/ROLLBACK/SAVEPOINT as statements: JDBC's autocommit flag doesn't see
        // them, so the transaction state is tracked from the SQL
        private var transaction = false
        private val savepoints = ArrayDeque<String>()
        private var savepointOpenedTransaction = false

        override fun inTransaction(): Boolean = transaction

        override fun prepare(sql: String): SQLiteStatement = try {
            Statement(jdbc.prepareStatement(sql), sql) { track(it) }
        } catch (e: SQLException) {
            throw SQLiteException("${e.message} in: $sql")
        }

        private fun track(sql: String) {
            val words = sql.trim().split(Regex("\\s+")).map { it.uppercase() }
            when (words.firstOrNull()) {
                "BEGIN" -> transaction = true
                "COMMIT", "END" -> { transaction = false; savepoints.clear() }
                "ROLLBACK" -> if (words.getOrNull(1) != "TO" && words.getOrNull(2) != "TO") {
                    transaction = false
                    savepoints.clear()
                }
                "SAVEPOINT" -> {
                    if (!transaction) {
                        transaction = true
                        savepointOpenedTransaction = savepoints.isEmpty()
                    }
                    savepoints.addLast(words.getOrElse(1) { "" })
                }
                "RELEASE" -> {
                    val name = words.last()
                    val index = savepoints.lastIndexOf(name)
                    if (index >= 0) while (savepoints.size > index) savepoints.removeLast()
                    if (savepoints.isEmpty() && savepointOpenedTransaction) {
                        transaction = false
                        savepointOpenedTransaction = false
                    }
                }
            }
        }

        override fun close() {
            jdbc.close()
        }
    }

    private class Statement(
        private val statement: PreparedStatement,
        private val sql: String,
        private val onExecuted: (String) -> Unit
    ) : SQLiteStatement {
        private var executed = false
        private var resultSet: ResultSet? = null
        private var hasRow = false

        private inline fun <T> wrap(block: () -> T): T = try {
            block()
        } catch (e: SQLException) {
            throw SQLiteException("${e.message} in: $sql")
        }

        override fun bindBlob(index: Int, value: ByteArray) = wrap { statement.setBytes(index, value) }
        override fun bindDouble(index: Int, value: Double) = wrap { statement.setDouble(index, value) }
        override fun bindLong(index: Int, value: Long) = wrap { statement.setLong(index, value) }
        override fun bindText(index: Int, value: String) = wrap { statement.setString(index, value) }
        override fun bindNull(index: Int) = wrap { statement.setNull(index, java.sql.Types.NULL) }

        private fun row(): ResultSet = resultSet?.takeIf { hasRow }
            ?: throw SQLiteException("Nessuna riga disponibile in: $sql")

        override fun getBlob(index: Int): ByteArray = wrap { row().getBytes(index + 1) ?: ByteArray(0) }
        override fun getDouble(index: Int): Double = wrap { row().getDouble(index + 1) }
        override fun getLong(index: Int): Long = wrap { row().getLong(index + 1) }
        override fun getText(index: Int): String = wrap { row().getString(index + 1) ?: "" }
        override fun isNull(index: Int): Boolean = wrap { row().getObject(index + 1) == null }

        override fun getColumnType(index: Int): Int = wrap {
            when (row().getObject(index + 1)) {
                null -> SQLITE_NULL
                is Long, is Int, is Short, is Byte -> SQLITE_INTEGER
                is Double, is Float -> SQLITE_FLOAT
                is ByteArray -> SQLITE_BLOB
                else -> SQLITE_TEXT
            }
        }

        // Room reads the column names before the first step and sometimes after the last one.
        // The prepared statement's metadata has them without running the query; read once,
        // because sqlite-jdbc invalidates a ResultSet's metadata when its rows run out.
        private val names: List<String> by lazy {
            wrap {
                val meta = statement.metaData ?: return@wrap emptyList()
                (1..meta.columnCount).map { meta.getColumnLabel(it) }
            }
        }

        override fun getColumnCount(): Int = names.size

        override fun getColumnName(index: Int): String = names.getOrNull(index)
            ?: throw SQLiteException("Colonna $index assente in: $sql")

        override fun step(): Boolean = wrap {
            if (!executed) {
                executed = true
                val producesRows = statement.execute()
                onExecuted(sql)
                if (!producesRows) return@wrap false
                resultSet = statement.resultSet
            }
            hasRow = resultSet?.next() == true
            hasRow
        }

        override fun reset() = wrap {
            resultSet?.close()
            resultSet = null
            hasRow = false
            executed = false
        }

        override fun clearBindings() = wrap { statement.clearParameters() }

        override fun close() = wrap {
            resultSet?.close()
            statement.close()
        }
    }

    private companion object {
        // androidx.sqlite.SQLITE_DATA_* values
        const val SQLITE_INTEGER = 1
        const val SQLITE_FLOAT = 2
        const val SQLITE_TEXT = 3
        const val SQLITE_BLOB = 4
        const val SQLITE_NULL = 5
    }
}
