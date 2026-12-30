package darcy.veterinary.sqlite

import darcy.veterinary.application.AppRuntimeFactory
import darcy.veterinary.application.BillingService
import darcy.veterinary.application.SequenceIdGenerator
import darcy.veterinary.domain.exception.EntityNotFoundException
import darcy.veterinary.domain.exception.InvalidClinicOperationException
import darcy.veterinary.domain.model.Appointment
import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.Invoice
import darcy.veterinary.domain.model.InvoiceItem
import darcy.veterinary.domain.model.Money
import darcy.veterinary.domain.model.Owner
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.PaymentStatus
import darcy.veterinary.domain.model.Pet
import darcy.veterinary.domain.model.ServiceName
import darcy.veterinary.domain.model.toItem
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.infrastructure.database.DatabaseConnectionFactory
import darcy.veterinary.infrastructure.database.DatabaseMigrator
import darcy.veterinary.infrastructure.sqlite.SqliteAppointmentRepository
import darcy.veterinary.infrastructure.sqlite.SqliteInvoiceRepository
import darcy.veterinary.infrastructure.sqlite.SqliteOwnerRepository
import darcy.veterinary.infrastructure.sqlite.SqlitePetRepository
import java.nio.file.Path
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class SqliteInvoiceRepositoryTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `saves and reloads invoice with multiple line items`() {
        val fixture = fixture()
        val invoice = Invoice(
            id = "INV-0001",
            petId = "PET-0001",
            items = listOf(
                ClinicService.CONSULTATION.toItem(),
                ClinicService.VACCINATION.toItem().copy(price = 275_000)
            ),
            issuedAt = LocalDateTime.of(2026, 6, 20, 15, 0),
            paymentStatus = PaymentStatus.UNPAID
        )

        fixture.invoiceRepository.save(invoice)

        assertEquals(invoice, fixture.invoiceRepository.findById("INV-0001"))
        assertEquals(Money(375_000, Currency.IDR), fixture.invoiceRepository.findById("INV-0001")?.total())
    }

    @Test
    fun `updates invoice header and replaces line items transactionally`() {
        val fixture = fixture()
        val original = Invoice(
            id = "INV-0001",
            petId = "PET-0001",
            items = listOf(ClinicService.CONSULTATION.toItem(), ClinicService.BASIC_TREATMENT.toItem()),
            issuedAt = LocalDateTime.of(2026, 6, 20, 15, 0),
            paymentStatus = PaymentStatus.UNPAID
        )
        val updated = original.copy(
            items = listOf(ClinicService.EXTENDED_CARE.toItem().copy(price = 550_000)),
            paymentStatus = PaymentStatus.PAID
        )

        fixture.invoiceRepository.save(original)
        fixture.invoiceRepository.save(updated)

        assertEquals(updated, fixture.invoiceRepository.findById("INV-0001"))
        assertEquals(listOf(updated), fixture.invoiceRepository.findAll())
        assertEquals(Money(550_000, Currency.IDR), fixture.invoiceRepository.findById("INV-0001")?.total())
    }

    @Test
    fun `saves and reloads the appointment an invoice belongs to`() {
        val fixture = fixture()
        fixture.appointmentRepository.save(
            Appointment("APT-0001", "PET-0001", LocalDateTime.of(2026, 6, 20, 10, 30), "Wellness check")
        )
        val invoice = Invoice(
            id = "INV-0001",
            petId = "PET-0001",
            items = listOf(ClinicService.CONSULTATION.toItem()),
            issuedAt = LocalDateTime.of(2026, 6, 20, 15, 0),
            appointmentId = "APT-0001"
        )

        fixture.invoiceRepository.save(invoice)
        assertEquals(invoice, fixture.invoiceRepository.findById("INV-0001"))

        val paid = invoice.copy(paymentStatus = PaymentStatus.PAID)
        fixture.invoiceRepository.save(paid)
        assertEquals(listOf(paid), fixture.invoiceRepository.findByPetId("PET-0001"))
    }

    @Test
    fun `find all returns invoices in insertion order`() {
        val fixture = fixture()
        val first = Invoice(
            id = "INV-0001",
            petId = "PET-0001",
            items = listOf(ClinicService.CONSULTATION.toItem()),
            issuedAt = LocalDateTime.of(2026, 6, 20, 15, 0)
        )
        val second = Invoice(
            id = "INV-0002",
            petId = "PET-0001",
            items = listOf(ClinicService.GROOMING.toItem()),
            issuedAt = LocalDateTime.of(2026, 6, 21, 15, 0),
            paymentStatus = PaymentStatus.PAID
        )

        fixture.invoiceRepository.save(first)
        fixture.invoiceRepository.save(second)

        assertEquals(listOf(first, second), fixture.invoiceRepository.findAll())
    }

    @Test
    fun `find by pet id returns only matching invoices`() {
        val fixture = fixture()
        fixture.petRepository.save(Pet("PET-0002", "OWN-0001", "Luna", "Cat"))
        val first = Invoice("INV-0001", "PET-0001", listOf(ClinicService.CONSULTATION.toItem()), LocalDateTime.of(2026, 6, 20, 15, 0))
        val second = Invoice("INV-0002", "PET-0001", listOf(ClinicService.GROOMING.toItem()), LocalDateTime.of(2026, 6, 21, 15, 0))
        val third = Invoice("INV-0003", "PET-0002", listOf(ClinicService.VACCINATION.toItem()), LocalDateTime.of(2026, 6, 22, 15, 0))

        fixture.invoiceRepository.save(first)
        fixture.invoiceRepository.save(second)
        fixture.invoiceRepository.save(third)

        assertEquals(listOf(first, second), fixture.invoiceRepository.findByPetId("PET-0001"))
        assertEquals(listOf(third), fixture.invoiceRepository.findByPetId("PET-0002"))
    }

    @Test
    fun `find by appointment ids reads only the bills of those visits, however many are asked for`() {
        val fixture = fixture()
        val bills = listOf("APT-0001", "APT-0002", "APT-0003", null).mapIndexed { index, visit ->
            if (visit != null) {
                fixture.appointmentRepository.save(
                    Appointment(visit, "PET-0001", LocalDateTime.of(2026, 6, 20, 10, 30), "Check")
                )
            }
            fixture.invoiceRepository.save(
                Invoice(
                    id = "INV-000${index + 1}",
                    petId = "PET-0001",
                    items = listOf(ClinicService.CONSULTATION.toItem(), ClinicService.GROOMING.toItem(index + 1)),
                    issuedAt = LocalDateTime.of(2026, 6, 20, 15, 0),
                    appointmentId = visit
                )
            )
        }
        // One bill that can't be read, of a visit that is not asked for.
        DatabaseConnectionFactory(databaseConfig()).openConnection().use { connection ->
            connection.createStatement().use {
                it.execute("UPDATE invoices SET payment_status = 'BROKEN' WHERE id = 'INV-0002'")
                it.execute("UPDATE invoice_lines SET starter_code = 'BROKEN' WHERE invoice_id = 'INV-0002'")
            }
        }
        // More than one query takes, with the two visits that have bills at either end.
        val asked = listOf("APT-0003") + (1..1200).map { "APT-NONE-$it" } + "APT-0001"

        val found = fixture.invoiceRepository.findByAppointmentIds(asked)

        assertEquals(setOf(bills[0], bills[2]), found.toSet())
        assertEquals(2, found.size)
        assertEquals(emptyList(), fixture.invoiceRepository.findByAppointmentIds(emptyList()))
    }

    @Test
    fun `find by appointment ids keeps the bills of one visit in the order they were made`() {
        val fixture = fixture()
        fixture.appointmentRepository.save(
            Appointment("APT-0001", "PET-0001", LocalDateTime.of(2026, 6, 20, 10, 30), "Check")
        )
        val bills = listOf("INV-0002", "INV-0001").map { id ->
            fixture.invoiceRepository.save(
                Invoice(
                    id, "PET-0001", listOf(ClinicService.CONSULTATION.toItem()),
                    LocalDateTime.of(2026, 6, 20, 15, 0), appointmentId = "APT-0001"
                )
            )
        }

        assertEquals(bills, fixture.invoiceRepository.findByAppointmentIds(listOf("APT-0001")))
    }

    @Test
    fun `invoice persists after repository is reopened`() {
        val config = databaseConfig()
        val firstFixture = fixture(config)
        val invoice = Invoice(
            id = "INV-0001",
            petId = "PET-0001",
            items = listOf(
                ClinicService.CONSULTATION.toItem(),
                ClinicService.BASIC_TREATMENT.toItem().copy(price = 90_000)
            ),
            issuedAt = LocalDateTime.of(2026, 6, 20, 15, 0),
            paymentStatus = PaymentStatus.VOIDED
        )

        firstFixture.invoiceRepository.save(invoice)

        val reopenedFixture = fixture(config, seedDefaultPet = false)
        assertEquals(invoice, reopenedFixture.invoiceRepository.findById("INV-0001"))
    }

    @Test
    fun `saves and reloads typed names, changed prices, currency and payment`() {
        val fixture = fixture()
        val invoice = Invoice(
            id = "INV-0001",
            petId = "PET-0001",
            items = listOf(
                InvoiceItem("SRV-1", ServiceName.Typed("Operasi; besar"), normalPrice = 125_050, price = 0, quantity = 3),
                ClinicService.GROOMING.toItem(2)
            ),
            issuedAt = LocalDateTime.of(2026, 6, 20, 15, 0),
            paymentStatus = PaymentStatus.PAID,
            currency = Currency.USD,
            paymentMethod = PaymentMethod.QRIS,
            paidAt = LocalDateTime.of(2026, 6, 20, 15, 30, 12),
            receiptNumber = 42
        )

        fixture.invoiceRepository.save(invoice)
        assertEquals(invoice, fixture.invoiceRepository.findById("INV-0001"))

        val undone = invoice.copy(paymentStatus = PaymentStatus.UNPAID, paymentMethod = null, paidAt = null)
        fixture.invoiceRepository.save(undone)
        assertEquals(listOf(undone), fixture.invoiceRepository.findAll())
    }

    @Test
    fun `two bills cannot have the same receipt number`() {
        val fixture = fixture()
        val first = Invoice(
            id = "INV-0001",
            petId = "PET-0001",
            items = listOf(ClinicService.CONSULTATION.toItem()),
            issuedAt = LocalDateTime.of(2026, 6, 20, 15, 0),
            receiptNumber = 1
        )
        fixture.invoiceRepository.save(first)

        assertFailsWith<IllegalStateException> { fixture.invoiceRepository.save(first.copy(id = "INV-0002")) }

        assertEquals(listOf(first), fixture.invoiceRepository.findAll())
    }

    @Test
    fun `the highest receipt number counts voided bills, and is 0 when there is none`() {
        val fixture = fixture()
        assertEquals(0, fixture.invoiceRepository.highestReceiptNumber())
        val bill = Invoice(
            id = "INV-0001",
            petId = "PET-0001",
            items = listOf(ClinicService.CONSULTATION.toItem()),
            issuedAt = LocalDateTime.of(2026, 6, 20, 15, 0)
        )
        fixture.invoiceRepository.save(bill)
        assertEquals(0, fixture.invoiceRepository.highestReceiptNumber())

        fixture.invoiceRepository.save(bill.copy(receiptNumber = 3))
        fixture.invoiceRepository.save(
            bill.copy(id = "INV-0002", paymentStatus = PaymentStatus.VOIDED, receiptNumber = 9)
        )

        assertEquals(9, fixture.invoiceRepository.highestReceiptNumber())
    }

    @Test
    fun `the clock given to the app decides the time of a payment`() {
        fixture()
        val clock = Clock.fixed(Instant.parse("2026-12-24T09:00:00Z"), ZoneOffset.UTC)
        val billing = AppRuntimeFactory.sqlite(databaseConfig(), clock).billingService

        val created = billing.createInvoice("PET-0001", listOf(ClinicService.CONSULTATION.toItem()))
        val paid = billing.markAsPaid(created.id, PaymentMethod.CASH)

        assertEquals(LocalDateTime.of(2026, 12, 24, 9, 0), paid.paidAt)
    }

    @Test
    fun `returns null for missing invoice`() {
        val fixture = fixture()

        assertNull(fixture.invoiceRepository.findById("INV-MISSING"))
    }

    @Test
    fun `database foreign key rejects invoice for missing pet outside service layer`() {
        val fixture = fixture(seedDefaultPet = false)
        val invoice = Invoice(
            id = "INV-0001",
            petId = "PET-MISSING",
            items = listOf(ClinicService.CONSULTATION.toItem()),
            issuedAt = LocalDateTime.of(2026, 6, 20, 15, 0)
        )

        assertFailsWith<IllegalStateException> {
            fixture.invoiceRepository.save(invoice)
        }
    }

    @Test
    fun `billing service works with SQLite invoice repository`() {
        val fixture = fixture()
        val service = BillingService(
            invoiceRepository = fixture.invoiceRepository,
            petRepository = fixture.petRepository,
            idGenerator = SequenceIdGenerator()
        )

        val created = service.createInvoice(
            petId = "PET-0001",
            items = listOf(ClinicService.CONSULTATION.toItem(), ClinicService.GROOMING.toItem()),
            issuedAt = LocalDateTime.of(2026, 6, 20, 15, 0)
        )
        val paid = service.markAsPaid(created.id, PaymentMethod.CASH)

        assertEquals("INV-0001", created.id)
        assertEquals(PaymentStatus.UNPAID, created.paymentStatus)
        assertEquals(Money(250_000, Currency.IDR), created.total())
        assertEquals(PaymentStatus.PAID, paid.paymentStatus)
        assertEquals(created.items, paid.items)
        assertFailsWith<EntityNotFoundException> {
            service.createInvoice("PET-MISSING", listOf(ClinicService.CONSULTATION.toItem()))
        }
        assertFailsWith<InvalidClinicOperationException> {
            service.createInvoice("PET-0001", emptyList())
        }
    }

    private fun fixture(
        config: DatabaseConfig = databaseConfig(),
        seedDefaultPet: Boolean = true
    ): Fixture {
        val connectionFactory = DatabaseConnectionFactory(config)
        DatabaseMigrator(connectionFactory).migrate()
        val ownerRepository = SqliteOwnerRepository(connectionFactory)
        val petRepository = SqlitePetRepository(connectionFactory)
        val invoiceRepository = SqliteInvoiceRepository(connectionFactory)

        if (seedDefaultPet && ownerRepository.findById("OWN-0001") == null) {
            ownerRepository.save(Owner("OWN-0001", "Nadia Prasetyo", "0811111111", "nadia@example.com"))
        }
        if (seedDefaultPet && petRepository.findById("PET-0001") == null) {
            petRepository.save(Pet("PET-0001", "OWN-0001", "Milo", "Cat"))
        }

        return Fixture(petRepository, invoiceRepository, SqliteAppointmentRepository(connectionFactory))
    }

    private fun databaseConfig(): DatabaseConfig = DatabaseConfig(
        databasePath = tempDir.resolve("darcy-vet.db"),
        backupDirectory = tempDir.resolve("backups")
    )

    private data class Fixture(
        val petRepository: SqlitePetRepository,
        val invoiceRepository: SqliteInvoiceRepository,
        val appointmentRepository: SqliteAppointmentRepository
    )
}
