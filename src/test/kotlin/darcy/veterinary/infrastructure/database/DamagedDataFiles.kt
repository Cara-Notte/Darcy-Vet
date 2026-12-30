package darcy.veterinary.infrastructure.database

import java.io.RandomAccessFile
import java.nio.file.Path

/** Adds a table the app never reads, big enough to spread over more than 50 pages. */
internal fun addFillerPages(database: Path) {
    DatabaseConnectionFactory(DatabaseConfig(databasePath = database)).openConnection().use { connection ->
        connection.createStatement().use { statement ->
            statement.execute("CREATE TABLE filler (content TEXT)")
            statement.execute(
                "WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < 400) " +
                    "INSERT INTO filler SELECT printf('%.900c', 'x') FROM n"
            )
        }
    }
}

/** Writes rubbish over 10 pages of the filler, so the rest of the database can still be read. */
internal fun overwriteFillerPages(database: Path) {
    RandomAccessFile(database.toFile(), "rw").use { file ->
        val pageSize = 4096
        check(file.length() >= 50 * pageSize) { "The filler should make at least 50 pages" }
        file.seek(file.length() - 20 * pageSize)
        file.write(ByteArray(10 * pageSize) { 0x5A })
    }
}
