package darcy.veterinary.sqlite

import darcy.veterinary.application.AppRuntimeFactory
import darcy.veterinary.application.Attempt
import darcy.veterinary.domain.model.AccessState
import darcy.veterinary.infrastructure.backup.isThisPcKey
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.infrastructure.database.DatabaseConnectionFactory
import darcy.veterinary.infrastructure.sqlite.SqliteAccessRepository
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SqliteAccessRepositoryTest {
    @TempDir
    lateinit var tempDir: Path

    private val database by lazy { tempDir.resolve("access.db") }
    private val config by lazy { DatabaseConfig(database) }

    private fun runtime() = AppRuntimeFactory.sqlite(config)

    private fun repository(): SqliteAccessRepository {
        runtime()
        return SqliteAccessRepository(DatabaseConnectionFactory(config))
    }

    private val full = AccessState(
        password = "hash-of-password",
        code = "hash-of-code",
        codeConfirmed = true,
        lockMinutes = 30,
        failures = 6,
        lastFailure = LocalDateTime.of(2026, 12, 25, 9, 30, 15, 250_000_000),
        passwordOfCopy = LocalDateTime.of(2026, 12, 24, 17, 45)
    )

    private fun rows(): Map<String, String> = DatabaseConnectionFactory(config).openConnection().use { connection ->
        connection.createStatement().use { statement ->
            statement.executeQuery("SELECT key, value FROM app_settings").use { result ->
                buildMap { while (result.next()) put(result.getString(1), result.getString(2)) }
                    // The database has its own ID from the start.
                    .minus("clinic_id")
            }
        }
    }

    private fun execute(sql: String) = DatabaseConnectionFactory(config).openConnection().use { connection ->
        connection.createStatement().use { it.executeUpdate(sql) }
    }

    @Test
    fun `an empty table has no password and locks after 15 minutes`() {
        assertEquals(AccessState(), repository().load())
    }

    @Test
    fun `what is saved loads back after a restart`() {
        repository().save(full)

        assertEquals(full, repository().load())
    }

    @Test
    fun `every key belongs to this PC`() {
        repository().save(full)

        assertEquals(7, rows().size)
        assertTrue(rows().keys.all { it.startsWith("access_") && isThisPcKey(it) })
    }

    @Test
    fun `saving the start state again leaves no rows and keeps other settings`() {
        val repository = repository()
        execute("INSERT INTO app_settings (key, value) VALUES ('language', 'ENGLISH')")
        repository.save(full)

        repository.save(AccessState())

        assertEquals(mapOf("language" to "ENGLISH"), rows())
    }

    @Test
    fun `an unchanged state writes nothing to the file`() {
        val repository = repository()
        val untouched = Files.readAllBytes(database)
        repository.save(AccessState())
        assertContentEquals(untouched, Files.readAllBytes(database))

        repository.save(full)
        val saved = Files.readAllBytes(database)
        repository.save(full)

        assertContentEquals(saved, Files.readAllBytes(database))
    }

    @Test
    fun `unreadable values load as the start values`() {
        val repository = repository()
        repository.save(full)
        execute("UPDATE app_settings SET value = '7' WHERE key = 'access_lock_minutes'")
        execute("UPDATE app_settings SET value = 'many' WHERE key = 'access_failures'")
        execute("UPDATE app_settings SET value = 'yesterday' WHERE key = 'access_last_failure'")

        assertEquals(full.copy(lockMinutes = 15, failures = 0, lastFailure = null), repository.load())
    }

    @Test
    fun `the app keeps only hashes, and a damaged one matches nothing`() {
        val service = runtime().accessService
        service.setPassword("Rahasia-123")
        val code = service.newCode()

        for (value in rows().values) {
            assertFalse("Rahasia-123" in value)
            assertFalse(code in value || code.replace("-", "") in value)
        }
        assertEquals(Attempt.Right, runtime().accessService.tryPassword("Rahasia-123"))

        execute("UPDATE app_settings SET value = 'broken' WHERE key = 'access_password'")

        assertTrue(runtime().accessService.hasPassword)
        assertEquals(Attempt.Wrong, runtime().accessService.tryPassword("Rahasia-123"))
    }
}
