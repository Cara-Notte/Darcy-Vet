package darcy.veterinary.infrastructure.backup

import darcy.veterinary.infrastructure.database.openReadOnly
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager

/** Every row of every table, as text. */
internal fun allRows(database: Path): Map<String, List<String>> =
    query(database, "SELECT name FROM sqlite_master WHERE type = 'table' ORDER BY name").associateWith { table ->
        val columns = query(database, "SELECT name FROM pragma_table_info('$table')")
        query(database, "SELECT ${columns.joinToString(" || '|' || ") { "quote($it)" }} FROM $table ORDER BY 1")
    }

/** The first column of every row. */
internal fun query(database: Path, sql: String): List<String> =
    openReadOnly(database).use { connection ->
        connection.createStatement().use { statement ->
            statement.executeQuery(sql).use { result -> buildList { while (result.next()) add(result.getString(1)) } }
        }
    }

internal fun execute(database: Path, vararg statements: String) {
    DriverManager.getConnection("jdbc:sqlite:$database").use { connection ->
        connection.createStatement().use { statement -> statements.forEach(statement::execute) }
    }
}

internal fun addOwner(database: Path, number: Int) = execute(
    database,
    "INSERT INTO owners VALUES ('OWN-$number', 'Owner $number', '081100000$number', NULL, '2026-12-25', '2026-12-25')"
)

internal fun ownersIn(database: Path): List<String> = query(database, "SELECT id FROM owners ORDER BY id")

internal fun settingsIn(database: Path): Map<String, String> =
    query(database, "SELECT key FROM app_settings").associateWith { key ->
        query(database, "SELECT value FROM app_settings WHERE key = '$key'").single()
    }

internal fun setSetting(database: Path, key: String, value: String) =
    execute(database, "INSERT OR REPLACE INTO app_settings VALUES ('$key', '$value')")

internal fun namesIn(folder: Path): List<String> =
    Files.list(folder).use { paths -> paths.toList().map { it.fileName.toString() }.sorted() }

/** The whole list, with every copy read. [folder] is one the user picked. */
internal fun RestoreService.copies(folder: Path? = null): List<RestorableCopy> =
    asOneList(onPc().read(), inPlace().read(), folder?.let(::inFolder).orEmpty().read())

internal fun List<UnreadCopy>.read(): List<RestorableCopy> = mapNotNull { it() }
