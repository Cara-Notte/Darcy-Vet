package darcy.veterinary.infrastructure.database

import darcy.veterinary.domain.model.Species
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class DatabaseMigratorTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `connection factory creates database parent directory and opens SQLite connection`() {
        val databasePath = tempDir.resolve("nested").resolve("darcy-vet.db")
        val config = DatabaseConfig(databasePath = databasePath, backupDirectory = tempDir.resolve("backups"))

        DatabaseConnectionFactory(config).openConnection().use { connection ->
            assertTrue(connection.isValid(2))
            assertEquals(1, connection.foreignKeyStatus())
        }

        assertTrue(databasePath.parent.toFile().exists())
    }

    @Test
    fun `migration runner creates required Stage 2 tables and indexes`() {
        val databasePath = tempDir.resolve("darcy-vet.db")
        val config = DatabaseConfig(databasePath = databasePath, backupDirectory = tempDir.resolve("backups"))
        val connectionFactory = DatabaseConnectionFactory(config)

        DatabaseMigrator(connectionFactory).migrate()

        connectionFactory.openConnection().use { connection ->
            val tables = connection.objectNames("table")
            val indexes = connection.objectNames("index")

            assertTrue(tables.containsAll(REQUIRED_TABLES), "Missing required tables: ${REQUIRED_TABLES - tables}")
            assertTrue(indexes.containsAll(REQUIRED_INDEXES), "Missing required indexes: ${REQUIRED_INDEXES - indexes}")
            assertEquals(listOf(1, 2, 3, 4, 5, 6, 7), connection.appliedMigrationVersions())
        }
    }

    @Test
    fun `migration runner is idempotent`() {
        val databasePath = tempDir.resolve("darcy-vet.db")
        val config = DatabaseConfig(databasePath = databasePath, backupDirectory = tempDir.resolve("backups"))
        val connectionFactory = DatabaseConnectionFactory(config)
        val migrator = DatabaseMigrator(connectionFactory)

        migrator.migrate()
        migrator.migrate()

        connectionFactory.openConnection().use { connection ->
            assertEquals(listOf(1, 2, 3, 4, 5, 6, 7), connection.appliedMigrationVersions())
        }
    }

    @Test
    fun `pending migrations are reported until they are applied`() {
        val config = DatabaseConfig(databasePath = tempDir.resolve("darcy-vet.db"), backupDirectory = tempDir.resolve("backups"))
        val connectionFactory = DatabaseConnectionFactory(config)
        val versionTwo = DatabaseMigrator(connectionFactory, DatabaseMigrator.MIGRATIONS.filter { it.version <= 2 })
        val current = DatabaseMigrator(connectionFactory)

        assertTrue(current.hasPendingMigrations())
        connectionFactory.openConnection().use { connection ->
            assertEquals(emptySet(), connection.objectNames("table"), "Asking must not change the database")
        }

        versionTwo.migrate()
        assertFalse(versionTwo.hasPendingMigrations())
        assertTrue(current.hasPendingMigrations())

        current.migrate()
        assertFalse(current.hasPendingMigrations())
    }

    @Test
    fun `every database gets its own clinic ID, and keeps it`() {
        val ids = listOf("one.db", "two.db").map { name ->
            val connectionFactory = DatabaseConnectionFactory(DatabaseConfig(databasePath = tempDir.resolve(name)))
            DatabaseMigrator(connectionFactory).migrate()
            val id = connectionFactory.openConnection().use { it.clinicId() }

            DatabaseMigrator(connectionFactory).migrate()

            assertEquals(id, connectionFactory.openConnection().use { it.clinicId() })
            id
        }

        ids.forEach { id -> assertTrue(Regex("[0-9a-f]{16}").matches(id), id) }
        assertEquals(2, ids.toSet().size)
    }

    @Test
    fun `typed kinds that are now a choice become their code, and nothing else about a pet changes`() {
        val connectionFactory = DatabaseConnectionFactory(DatabaseConfig(databasePath = tempDir.resolve("darcy-vet.db")))
        DatabaseMigrator(connectionFactory, DatabaseMigrator.MIGRATIONS.filter { it.version <= 6 }).migrate()
        val expected = mapOf(
            "Hamster" to "HAMSTER",
            "hamster" to "HAMSTER",
            "  Kura-kura " to "TURTLE",
            "kura kura" to "TURTLE",
            "Lizard" to "LIZARD",
            "Iguana" to "Iguana",
            "Gecko" to "Gecko",
            "TOKEK" to "TOKEK",
            "landak" to "landak",
            "Tortoise" to "Tortoise",
            "Cat" to "CAT",
            "landak mini" to "HEDGEHOG",
            "DOG" to "DOG",
            "Kucing Persia" to "Kucing Persia",
            "anjing kampung" to "anjing kampung",
            "Ferret" to "Ferret",
            " Kuda " to " Kuda "
        )
        val typed = expected.keys.toList()
        val before = connectionFactory.openConnection().use { connection ->
            connection.run("INSERT INTO owners VALUES ('OWN-1', 'Budi', '0812', NULL, 'c', 'u')")
            typed.forEachIndexed { index, species ->
                connection.prepareStatement(
                    "INSERT INTO pets VALUES (?, 'OWN-1', 'Hamster', ?, 'Hamster', 2, 'MALE', '2024-01-02', 1.5, 'c', 'u')"
                ).use { statement ->
                    statement.setString(1, "PET-%02d".format(index))
                    statement.setString(2, species)
                    statement.executeUpdate()
                }
            }
            connection.pets()
        }

        DatabaseMigrator(connectionFactory).migrate()

        val after = connectionFactory.openConnection().use { it.pets() }
        assertEquals(typed.map(expected::getValue), after.map { it.getValue("species") })
        assertEquals(before.map { it - "species" }, after.map { it - "species" })
    }

    @Test
    fun `the update and the app agree on which words mean a kind`() {
        val sql = DatabaseMigrator.MIGRATIONS.single { it.version == 7 }.sql
        val update = Regex("UPDATE pets SET species = '([A-Z_]+)' WHERE lower\\(trim\\(species\\)\\) IN \\(([^)]*)\\)")

        val inUpdate = update.findAll(sql).associate { match ->
            match.groupValues[1] to Regex("'([^']*)'").findAll(match.groupValues[2]).map { it.groupValues[1] }.toSet()
        }

        // Equal in both directions, so that a word or a kind added to only one of the two fails here.
        assertEquals(Species.entries.associate { it.name to it.words.toSet() }, inUpdate)
        assertEquals(Species.entries.size, Regex("UPDATE ").findAll(sql).count())
    }

    private fun Connection.run(sql: String) {
        createStatement().use { it.execute(sql) }
    }

    private fun Connection.pets(): List<Map<String, String?>> =
        createStatement().use { statement ->
            statement.executeQuery("SELECT * FROM pets ORDER BY id").use { result ->
                val columns = (1..result.metaData.columnCount).map(result.metaData::getColumnName)
                buildList {
                    while (result.next()) add(columns.associateWith { result.getString(it) })
                }
            }
        }

    private fun Connection.clinicId(): String =
        createStatement().use { statement ->
            statement.executeQuery("SELECT value FROM app_settings WHERE key = 'clinic_id'").use { result ->
                result.next()
                result.getString(1)
            }
        }

    private fun Connection.foreignKeyStatus(): Int =
        createStatement().use { statement ->
            statement.executeQuery("PRAGMA foreign_keys").use { result ->
                result.next()
                result.getInt(1)
            }
        }

    private fun Connection.objectNames(type: String): Set<String> =
        prepareStatement("SELECT name FROM sqlite_master WHERE type = ?").use { statement ->
            statement.setString(1, type)
            statement.executeQuery().use { result ->
                buildSet {
                    while (result.next()) {
                        add(result.getString("name"))
                    }
                }
            }
        }

    private fun Connection.appliedMigrationVersions(): List<Int> =
        createStatement().use { statement ->
            statement.executeQuery("SELECT version FROM schema_migrations ORDER BY version").use { result ->
                buildList {
                    while (result.next()) {
                        add(result.getInt("version"))
                    }
                }
            }
        }

    private companion object {
        val REQUIRED_TABLES = setOf(
            "schema_migrations",
            "owners",
            "pets",
            "pet_allergies",
            "pet_medical_conditions",
            "appointments",
            "medical_records",
            "medical_record_revisions",
            "invoices",
            "invoice_lines",
            "invoice_status_history",
            "app_settings",
            "services"
        )

        val REQUIRED_INDEXES = setOf(
            "idx_pets_owner_id",
            "idx_pets_name",
            "idx_appointments_pet_id",
            "idx_appointments_scheduled_at",
            "idx_appointments_status",
            "idx_medical_records_pet_id",
            "idx_medical_records_recorded_at",
            "idx_invoices_pet_id",
            "idx_invoices_issued_at",
            "idx_invoices_payment_status",
            "idx_invoice_lines_invoice_id",
            "idx_invoices_receipt_number",
            "idx_record_revisions_record_id",
            "idx_invoice_history_invoice_id",
            "idx_invoices_appointment_id"
        )
    }
}
