package darcy.veterinary.infrastructure.database

import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import java.sql.SQLException
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir

class DataFileCheckTest {
    @TempDir
    lateinit var tempDir: Path

    private val database by lazy { tempDir.resolve("darcy-vet.db") }
    private val journal by lazy { tempDir.resolve("darcy-vet.db-journal") }
    private val migrator by lazy { DatabaseMigrator(DatabaseConnectionFactory(DatabaseConfig(databasePath = database))) }

    @Test
    fun `no file and a 0-byte file are MISSING`() {
        assertEquals(DataFileState.MISSING, checkDataFile(database))
        assertTrue(Files.notExists(database), "Checking must not create the file")

        Files.createFile(database)

        assertEquals(DataFileState.MISSING, checkDataFile(database))
        assertEquals(listOf("darcy-vet.db"), namesIn(tempDir))
        assertEquals(0, Files.size(database))
    }

    @Test
    fun `a migrated database is WHOLE`() {
        migrator.migrate()

        assertEquals(DataFileState.WHOLE, checkDataFile(database))
    }

    @Test
    fun `text in place of a database is DAMAGED`() {
        Files.writeString(database, "this is not a database, just some text that SQLite cannot read")

        assertEquals(DataFileState.DAMAGED, checkDataFile(database))
    }

    @Test
    fun `a database with overwritten pages in the middle is DAMAGED`() {
        migrator.migrate()
        addFillerPages(database)
        overwriteFillerPages(database)

        assertEquals(DataFileState.DAMAGED, checkDataFile(database))
    }

    @Test
    fun `a cut-off database is DAMAGED`() {
        migrator.migrate()
        addFillerPages(database)
        RandomAccessFile(database.toFile(), "rw").use { it.setLength(it.length() / 2) }

        assertEquals(DataFileState.DAMAGED, checkDataFile(database))
    }

    @Test
    fun `an applied migration above newestVersion is NEWER`() {
        migrator.migrate()
        execute(
            "INSERT INTO schema_migrations (version, name, applied_at) " +
                "VALUES (${migrator.newestVersion + 1}, 'later', '2026-12-25T00:00:00Z')"
        )

        assertEquals(DataFileState.NEWER, checkDataFile(database))
    }

    @Test
    fun `checking leaves the file's bytes and the folder's contents the same`() {
        migrator.migrate()
        val damaged = tempDir.resolve("damaged.db")
        Files.writeString(damaged, "not a database, only some text that SQLite cannot read")
        val names = namesIn(tempDir)

        listOf(database, damaged).forEach { file ->
            val before = Files.readAllBytes(file)

            checkDataFile(file)

            assertContentEquals(before, Files.readAllBytes(file))
        }
        assertEquals(names, namesIn(tempDir))
    }

    @Test
    fun `a change cut off by a power cut is undone by SQLite, not called damage`() {
        leaveHalfWrittenChange()

        assertEquals(DataFileState.WHOLE, checkDataFile(database))

        assertFalse(Files.exists(journal))
        assertEquals(0, count("SELECT COUNT(*) FROM filler WHERE content LIKE 'y%'"))
        assertEquals(400, count("SELECT COUNT(*) FROM filler"))
    }

    @Test
    fun `a file another program is writing to is not judged`() {
        migrator.migrate()
        DriverManager.getConnection("jdbc:sqlite:$database").use { other ->
            other.createStatement().use { it.execute("BEGIN EXCLUSIVE") }

            assertFailsWith<SQLException> { checkDataFile(database) }
        }
    }

    @Test
    fun `only a report of damage in the data makes it DAMAGED`() {
        assertEquals(DataFileState.WHOLE, stateFromCheck("ok"))
        assertEquals(DataFileState.DAMAGED, stateFromCheck("row 3 missing from index idx_pets_name"))
        assertEquals(DataFileState.DAMAGED, stateFromCheck("Tree 2 page 83: unable to get the page. error code=11"))
        // An extended code, here SQLITE_CORRUPT_VTAB.
        assertEquals(DataFileState.DAMAGED, stateFromCheck("unable to get the page. error code=267"))
        assertEquals(DataFileState.DAMAGED, stateFromCheck("unable to get the page. error code=26"))

        // SQLITE_IOERR_READ: the page couldn't be read, so nothing is known about it.
        val error = assertFailsWith<SQLException> {
            stateFromCheck("Tree 2 page 83: unable to get the page. error code=266")
        }
        assertEquals(266, error.errorCode)
    }

    @Test
    @EnabledOnOs(OS.WINDOWS) // Elsewhere a lock doesn't stop others from reading.
    fun `a page that can't be read for the moment is not called damage`() {
        migrator.migrate()
        addFillerPages(database)

        RandomAccessFile(database.toFile(), "rw").use { file ->
            file.channel.lock(file.length() / 2 / 4096 * 4096, 4096, false).use {
                assertFails { checkDataFile(database) }
            }
        }

        assertEquals(DataFileState.WHOLE, checkDataFile(database))
    }

    @Test
    fun `a read-only connection can't change the file`() {
        migrator.migrate()

        openReadOnly(database).use { connection ->
            connection.createStatement().use { statement ->
                assertFailsWith<SQLException> { statement.execute("CREATE TABLE more (id INTEGER)") }
            }
        }
    }

    /** The database and journal as they are on disk in the middle of a large change. */
    private fun leaveHalfWrittenChange() {
        val source = tempDir.resolve("source")
        Files.createDirectories(source)
        val original = source.resolve("darcy-vet.db")
        addFillerPages(original)
        DriverManager.getConnection("jdbc:sqlite:$original").use { connection ->
            connection.createStatement().use { statement ->
                // A tiny cache, so changed pages reach the file before the change is finished.
                statement.execute("PRAGMA cache_size = 1")
                statement.execute("BEGIN")
                statement.execute("UPDATE filler SET content = printf('%.900c', 'y')")
                Files.copy(original, database)
                Files.copy(source.resolve("darcy-vet.db-journal"), journal)
                statement.execute("ROLLBACK")
            }
        }
    }

    private fun execute(sql: String) {
        DriverManager.getConnection("jdbc:sqlite:$database").use { connection ->
            connection.createStatement().use { it.execute(sql) }
        }
    }

    private fun count(sql: String): Int =
        openReadOnly(database).use { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery(sql).use { result ->
                    result.next()
                    result.getInt(1)
                }
            }
        }

    private fun namesIn(directory: Path): List<String> =
        Files.list(directory).use { paths -> paths.toList().map { it.fileName.toString() }.sorted() }
}
