package darcy.veterinary.infrastructure.database

import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager
import java.sql.SQLException
import java.util.Properties

enum class DataFileState { MISSING, WHOLE, DAMAGED, NEWER }

/**
 * Reads only, and creates no file. Throws when the state can't be told, such as a file in use.
 *
 * The one exception to reading only: after a power cut in the middle of a change, SQLite first has
 * to undo that change, as it would on any opening.
 */
fun checkDataFile(path: Path): DataFileState {
    if (isEmptyOrMissing(path)) return DataFileState.MISSING
    return try {
        try {
            inspect(path)
        } catch (error: SQLException) {
            if (!isUnfinishedChange(path, error)) throw error
            undoUnfinishedChange(path)
            // Undoing the very first change leaves nothing behind.
            if (isEmptyOrMissing(path)) DataFileState.MISSING else inspect(path)
        }
    } catch (error: SQLException) {
        if (!isDamageCode(error.errorCode)) throw error
        DataFileState.DAMAGED
    }
}

/** A connection that can't change the file. */
fun openReadOnly(path: Path): Connection {
    Class.forName("org.sqlite.JDBC")
    val properties = Properties().apply { setProperty("open_mode", SQLITE_OPEN_READONLY) }
    return DriverManager.getConnection("jdbc:sqlite:$path", properties)
}

/** Only a file that is surely not there counts as missing: any other failure to look is thrown on. */
private fun isEmptyOrMissing(path: Path): Boolean =
    try {
        Files.size(path) == 0L
    } catch (_: NoSuchFileException) {
        true
    }

private fun inspect(path: Path): DataFileState =
    openReadOnly(path).use { connection ->
        val newestVersion = DatabaseMigrator(DatabaseConnectionFactory(DatabaseConfig(path))).newestVersion
        // Asked first, so data from a newer version is never offered an older copy in its place.
        when {
            appliedVersion(connection) > newestVersion -> DataFileState.NEWER
            integrityState(connection) == DataFileState.WHOLE -> DataFileState.WHOLE
            else -> {
                // A read that failed for a moment can look like damage. Reading it all throws if it
                // still fails, and checking again clears it if it has passed.
                readToTheEnd(path)
                integrityState(connection)
            }
        }
    }

/** Whether the content is whole, whatever version it is from. */
internal fun integrityState(connection: Connection): DataFileState =
    stateFromCheck(checkNotNull(firstRow(connection, "PRAGMA integrity_check(1)")))

/**
 * What a row of integrity_check says. It reports some failures to read a page as a row rather
 * than an error, and those say nothing about the data, so they are thrown.
 */
internal fun stateFromCheck(row: String): DataFileState {
    if (row == "ok") return DataFileState.WHOLE
    val code = ERROR_CODE.find(row)?.groupValues?.get(1)?.toInt()
    if (code != null && !isDamageCode(code)) throw SQLException(row, null, code)
    return DataFileState.DAMAGED
}

private fun readToTheEnd(path: Path) {
    Files.newInputStream(path).use { it.transferTo(OutputStream.nullOutputStream()) }
}

/** The highest upgrade step the database has had, or 0. */
internal fun appliedVersion(connection: Connection): Int {
    val table = "SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'schema_migrations'"
    if (firstRow(connection, table) == null) return 0
    return firstRow(connection, "SELECT MAX(version) FROM schema_migrations")?.toInt() ?: 0
}

private fun firstRow(connection: Connection, sql: String): String? =
    connection.createStatement().use { statement ->
        statement.executeQuery(sql).use { result -> if (result.next()) result.getString(1) else null }
    }

/** A read-only connection refuses to open a database whose journal still has a change to undo. */
private fun isUnfinishedChange(path: Path, error: SQLException): Boolean =
    primaryCode(error.errorCode) == SQLITE_READONLY && Files.exists(path.resolveSibling("${path.fileName}-journal"))

/** SQLite undoes the change the first time a connection that may write reads the database. */
private fun undoUnfinishedChange(path: Path) {
    DriverManager.getConnection("jdbc:sqlite:$path").use { connection ->
        firstRow(connection, "SELECT COUNT(*) FROM sqlite_master")
    }
}

/** The low byte of a SQLite code is its kind; the rest only says more about it. */
private fun primaryCode(code: Int): Int = code and 0xff

private fun isDamageCode(code: Int): Boolean = primaryCode(code) == SQLITE_CORRUPT || primaryCode(code) == SQLITE_NOTADB

private const val SQLITE_OPEN_READONLY = "1"
private const val SQLITE_READONLY = 8
private const val SQLITE_CORRUPT = 11
private const val SQLITE_NOTADB = 26
private val ERROR_CODE = Regex("""error code=(\d+)""")
