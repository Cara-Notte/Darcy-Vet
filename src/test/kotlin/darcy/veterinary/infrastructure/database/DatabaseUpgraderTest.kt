package darcy.veterinary.infrastructure.database

import darcy.veterinary.application.AppRuntimeFactory
import darcy.veterinary.domain.model.AppointmentStatus
import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.Currency.IDR
import darcy.veterinary.domain.model.Money
import darcy.veterinary.domain.model.PaymentStatus
import darcy.veterinary.domain.model.toItem
import darcy.veterinary.infrastructure.sqlite.SqliteAppointmentRepository
import darcy.veterinary.infrastructure.sqlite.SqliteInvoiceRepository
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class DatabaseUpgraderTest {
    @TempDir
    lateinit var tempDir: Path

    private val config by lazy {
        DatabaseConfig(databasePath = tempDir.resolve("darcy-vet.db"), backupDirectory = tempDir.resolve("backups"))
    }
    private val connectionFactory by lazy { DatabaseConnectionFactory(config) }
    private val clock = Clock.fixed(Instant.parse("2026-06-21T15:30:00Z"), ZoneOffset.UTC)

    @Test
    fun `new database is created without a copy`() {
        assertNull(DatabaseUpgrader(config).upgrade())

        assertTrue(Files.exists(config.databasePath))
        assertTrue(Files.notExists(config.backupDirectory))
        assertEquals(false, DatabaseMigrator(connectionFactory).hasPendingMigrations())
    }

    @Test
    fun `version 2 database is copied then upgraded with rows intact`() {
        seedVersionTwo()

        val copy = assertNotNull(DatabaseUpgrader(config, clock).upgrade())

        assertEquals(config.backupDirectory.resolve("darcy-vet-20260621-153000.db"), copy)
        assertTrue(Files.exists(copy))
        val appointment = SqliteAppointmentRepository(connectionFactory).findById("APT-1")!!
        assertEquals(AppointmentStatus.COMPLETED, appointment.status)
        assertNull(appointment.closedAt)
        assertNull(appointment.lastChangeReason)
        assertNull(SqliteInvoiceRepository(connectionFactory).findById("INV-1")!!.appointmentId)
        val revisionColumns = query(config.databasePath, "SELECT name FROM pragma_table_info('medical_record_revisions')")
        assertTrue("veterinarian_name" in revisionColumns)
        assertEquals(listOf(1, 2), versionsIn(copy), "The copy must hold the database as it was before")
    }

    @Test
    fun `second upgrade makes no copy`() {
        seedVersionTwo()
        DatabaseUpgrader(config).upgrade()

        assertNull(DatabaseUpgrader(config).upgrade())

        assertEquals(1, Files.list(config.backupDirectory).use { it.count() })
    }

    @Test
    fun `failed upgrade leaves version 2 data readable and reports the copy`() {
        seedVersionTwo()
        val broken = DatabaseMigration(version = 5, name = "broken", sql = "CREATE TABLE broken (")
        val upgrader = DatabaseUpgrader(
            config,
            clock,
            DatabaseMigrator(connectionFactory, DatabaseMigrator.MIGRATIONS.filter { it.version <= 2 } + broken)
        )

        val error = assertFailsWith<DatabaseUpgradeException> { upgrader.upgrade() }

        assertTrue(Files.exists(error.backupPath!!))
        assertEquals("COMPLETED", rawStatusOf("APT-1"))
        assertEquals(listOf(1, 2), versionsIn(config.databasePath))

        // Trying again needs no other copy, unless the data has changed since.
        assertEquals(error.backupPath, assertFailsWith<DatabaseUpgradeException> { upgrader.upgrade() }.backupPath)
        connectionFactory.openConnection().use { connection ->
            connection.createStatement().use { it.execute("UPDATE owners SET full_name = 'Nadya'") }
        }
        assertNotEquals(error.backupPath, assertFailsWith<DatabaseUpgradeException> { upgrader.upgrade() }.backupPath)
        assertEquals(2, Files.list(config.backupDirectory).use { it.count() })
    }

    @Test
    fun `failure inside the visit migration rolls back the whole step`() {
        seedVersionTwo()
        val visitFlow = DatabaseMigrator.MIGRATIONS.single { it.version == 3 }
        val halfBroken = visitFlow.copy(sql = visitFlow.sql + "\nCREATE TABLE broken (")
        val upgrader = DatabaseUpgrader(
            config,
            clock,
            DatabaseMigrator(connectionFactory, DatabaseMigrator.MIGRATIONS.filter { it.version <= 2 } + halfBroken)
        )

        assertFailsWith<DatabaseUpgradeException> { upgrader.upgrade() }

        val columns = query(config.databasePath, "SELECT name FROM pragma_table_info('appointments')")
        assertTrue("closed_at" !in columns)
        assertNotNull(DatabaseUpgrader(config, clock).upgrade(), "A later attempt can still upgrade")
    }

    @Test
    fun `a second start that loses the race to upgrade still opens`() {
        seedVersionTwo()
        val migrator = DatabaseMigrator(connectionFactory)
        // The other start finishes the upgrade, so this one's own attempt finds the columns there already.
        val upgrader = DatabaseUpgrader(config, clock, migrator) {
            migrator.migrate()
            error("duplicate column name: closed_at")
        }

        upgrader.upgrade()

        assertEquals(listOf(1, 2, 3, 4, 5, 6, 7), versionsIn(config.databasePath))
    }

    @Test
    fun `unreadable database is reported without a copy and left untouched`() {
        Files.writeString(config.databasePath, "this is not a database, just some text that SQLite cannot read")
        val before = Files.readAllBytes(config.databasePath)

        val error = assertFailsWith<DatabaseUpgradeException> { DatabaseUpgrader(config).upgrade() }

        assertNull(error.backupPath)
        assertTrue(before.contentEquals(Files.readAllBytes(config.databasePath)))
    }

    @Test
    fun `starting the app copies a version 2 database before upgrading it`() {
        seedVersionTwo()

        AppRuntimeFactory.sqlite(config)

        assertEquals(1, Files.list(config.backupDirectory).use { it.count() })
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 7), versionsIn(config.databasePath))
    }

    @Test
    fun `version 3 bills keep their services, amounts, status and paid time`() {
        seedVersionThreeBills()

        DatabaseUpgrader(config, clock).upgrade()

        val bills = SqliteInvoiceRepository(connectionFactory)
        val inv1 = bills.findById("INV-1")!!
        val inv2 = bills.findById("INV-2")!!
        assertEquals(
            listOf("SRV-CONSULTATION" to 2, "SRV-GROOMING" to 1),
            inv1.items.map { it.serviceId to it.quantity }
        )
        assertEquals(listOf(ClinicService.CONSULTATION.toItem(2), ClinicService.GROOMING.toItem()), inv1.items)
        assertEquals(Money(350_000, IDR), inv1.total())
        assertEquals(PaymentStatus.PAID, inv1.paymentStatus)
        assertEquals(LocalDateTime.parse("2026-06-02T09:00:30"), inv1.paidAt)
        assertEquals(PaymentStatus.PAID, inv2.paymentStatus)
        assertNull(inv2.paidAt)
        assertNull(inv1.paymentMethod)
        assertNull(inv1.receiptNumber)
    }

    @Test
    fun `no old bill is lost, and each costs what it did`() {
        seedVersionThreeBills()
        val before = query(config.databasePath, billTotals("invoice_items", "ROUND(SUM(l.price))"))

        DatabaseUpgrader(config, clock).upgrade()

        val after = query(config.databasePath, billTotals("invoice_lines", "SUM(l.price * l.quantity)"))
        assertEquals(
            listOf("INV-1 PAID 350000", "INV-2 PAID 75000", "INV-3 UNPAID 490000", "INV-4 VOIDED 250000", "INV-5 UNPAID 0"),
            before
        )
        assertEquals(before, after)
        val bills = SqliteInvoiceRepository(connectionFactory).findAll().associateBy { it.id }
        assertEquals(before, bills.values.map { "${it.id} ${it.paymentStatus} ${it.total().amount}" })
        assertNull(bills.getValue("INV-3").paidAt, "Its payment was undone")
        // One service at two prices is two lines, so neither price is lost.
        assertEquals(listOf(250_000L, 240_000L), bills.getValue("INV-3").items.map { it.price })
        assertEquals("4", query(config.databasePath, "SELECT COUNT(*) FROM invoice_status_history").single())
    }

    @Test
    fun `failure inside the bill migration leaves the old bills untouched`() {
        seedVersionThreeBills()
        val before = query(config.databasePath, billTotals("invoice_items", "ROUND(SUM(l.price))"))
        val billLines = DatabaseMigrator.MIGRATIONS.single { it.version == 5 }
        val halfBroken = billLines.copy(sql = billLines.sql + "\nCREATE TABLE broken (")
        val upgrader = DatabaseUpgrader(
            config,
            clock,
            DatabaseMigrator(connectionFactory, DatabaseMigrator.MIGRATIONS.filter { it.version <= 4 } + halfBroken)
        )

        assertFailsWith<DatabaseUpgradeException> { upgrader.upgrade() }

        assertEquals(before, query(config.databasePath, billTotals("invoice_items", "ROUND(SUM(l.price))")))
        assertEquals(listOf(1, 2, 3, 4), versionsIn(config.databasePath))
        DatabaseUpgrader(config, clock).upgrade()
        assertEquals(5, SqliteInvoiceRepository(connectionFactory).findAll().size, "A later attempt can still upgrade")
    }

    private fun billTotals(table: String, sum: String) =
        "SELECT i.id || ' ' || i.payment_status || ' ' || CAST(COALESCE($sum, 0) AS INTEGER) " +
            "FROM invoices i LEFT JOIN $table l ON l.invoice_id = i.id GROUP BY i.id ORDER BY i.id"

    private fun seedVersionThreeBills() {
        seedVersionTwo()
        DatabaseMigrator(connectionFactory, DatabaseMigrator.MIGRATIONS.filter { it.version <= 3 }).migrate()

        fun bill(id: String, status: String) =
            "INSERT INTO invoices (id, pet_id, issued_at, payment_status, created_at, updated_at) " +
                "VALUES ('$id', 'PET-1', '2026-06-01T10:00', '$status', '2026-06-01T00:00:00Z', '2026-06-01T00:00:00Z')"

        fun item(bill: String, service: String, price: Int) =
            "INSERT INTO invoice_items (invoice_id, service_code, service_display_name, price) " +
                "VALUES ('$bill', '$service', '$service', $price.0)"

        fun change(id: String, bill: String, status: String, at: String) =
            "INSERT INTO invoice_status_history VALUES ('$id', '$bill', NULL, '$status', '$at', 'Test')"

        connectionFactory.openConnection().use { connection ->
            connection.createStatement().use { statement ->
                listOf(
                    "UPDATE invoices SET payment_status = 'PAID' WHERE id = 'INV-1'",
                    item("INV-1", "CONSULTATION", 100_000),
                    item("INV-1", "GROOMING", 150_000),
                    item("INV-1", "CONSULTATION", 100_000),
                    change("HIS-1", "INV-1", "PAID", "2026-06-01T10:15"),
                    change("HIS-2", "INV-1", "UNPAID", "2026-06-01T10:20"),
                    change("HIS-3", "INV-1", "PAID", "2026-06-02T09:00:30"),
                    bill("INV-2", "PAID"),
                    item("INV-2", "BASIC_TREATMENT", 75_000),
                    bill("INV-3", "UNPAID"),
                    item("INV-3", "VACCINATION", 250_000),
                    item("INV-3", "VACCINATION", 240_000),
                    change("HIS-4", "INV-3", "PAID", "2026-06-03T10:00"),
                    bill("INV-4", "VOIDED"),
                    item("INV-4", "VACCINATION", 250_000),
                    bill("INV-5", "UNPAID")
                ).forEach(statement::execute)
            }
        }
    }

    private fun seedVersionTwo() {
        DatabaseMigrator(connectionFactory, DatabaseMigrator.MIGRATIONS.filter { it.version <= 2 }).migrate()

        connectionFactory.openConnection().use { connection ->
            connection.createStatement().use { statement ->
                statement.execute(
                    "INSERT INTO owners VALUES ('OWN-1', 'Nadia', '0811111111', NULL, '2026-06-01T00:00:00Z', '2026-06-01T00:00:00Z')"
                )
                statement.execute(
                    "INSERT INTO pets (id, owner_id, name, species, created_at, updated_at) " +
                        "VALUES ('PET-1', 'OWN-1', 'Milo', 'Cat', '2026-06-01T00:00:00Z', '2026-06-01T00:00:00Z')"
                )
                statement.execute(
                    "INSERT INTO appointments (id, pet_id, scheduled_at, reason, status, visit_type, created_at, updated_at) " +
                        "VALUES ('APT-1', 'PET-1', '2026-06-20T10:30', 'Check', 'COMPLETED', 'GENERAL', " +
                        "'2026-06-01T00:00:00Z', '2026-06-01T00:00:00Z')"
                )
                statement.execute(
                    "INSERT INTO invoices VALUES ('INV-1', 'PET-1', '2026-06-20T11:00', 'UNPAID', " +
                        "'2026-06-01T00:00:00Z', '2026-06-01T00:00:00Z')"
                )
            }
        }
    }

    private fun rawStatusOf(appointmentId: String): String =
        query(config.databasePath, "SELECT status FROM appointments WHERE id = '$appointmentId'").single()

    private fun versionsIn(database: Path): List<Int> =
        query(database, "SELECT version FROM schema_migrations ORDER BY version").map(String::toInt)

    private fun query(database: Path, sql: String): List<String> =
        DatabaseConnectionFactory(config.copy(databasePath = database)).openConnection().use { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery(sql).use { result ->
                    buildList {
                        while (result.next()) add(result.getString(1))
                    }
                }
            }
        }
}
