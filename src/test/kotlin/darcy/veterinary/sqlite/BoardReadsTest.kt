package darcy.veterinary.sqlite

import darcy.veterinary.application.AppointmentService
import darcy.veterinary.application.BillingService
import darcy.veterinary.application.ClinicReportService
import darcy.veterinary.application.OwnerService
import darcy.veterinary.application.PatientService
import darcy.veterinary.application.VisitBoardFacade
import darcy.veterinary.domain.model.Appointment
import darcy.veterinary.domain.model.AppointmentStatus
import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.Invoice
import darcy.veterinary.domain.model.Owner
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.PaymentStatus
import darcy.veterinary.domain.model.Pet
import darcy.veterinary.domain.model.toItem
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.infrastructure.database.DatabaseConnectionFactory
import darcy.veterinary.infrastructure.database.DatabaseMigrator
import darcy.veterinary.infrastructure.memory.InMemoryAppointmentRepository
import darcy.veterinary.infrastructure.memory.InMemoryInvoiceRepository
import darcy.veterinary.infrastructure.memory.InMemoryOwnerRepository
import darcy.veterinary.infrastructure.memory.InMemoryPetRepository
import darcy.veterinary.infrastructure.sqlite.SqliteAppointmentRepository
import darcy.veterinary.infrastructure.sqlite.SqliteInvoiceRepository
import darcy.veterinary.infrastructure.sqlite.SqliteOwnerRepository
import darcy.veterinary.infrastructure.sqlite.SqlitePetRepository
import darcy.veterinary.repository.AppointmentRepository
import darcy.veterinary.repository.InvoiceRepository
import darcy.veterinary.repository.OwnerRepository
import darcy.veterinary.repository.PetRepository
import java.nio.file.Path
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/** What Hari Ini reads gives the same in both stores, and the same as picking it out of everything. */
class BoardReadsTest {
    @TempDir
    lateinit var tempDir: Path

    private class Store(
        val owners: OwnerRepository,
        val pets: PetRepository,
        val visits: AppointmentRepository,
        val bills: InvoiceRepository
    ) {
        private val appointments = AppointmentService(visits, pets)
        val board = VisitBoardFacade(
            OwnerService(owners), PatientService(pets, owners), appointments, BillingService(bills, pets)
        )
        val reports = ClinicReportService(owners, pets, visits, bills) { Currency.IDR }
    }

    private val today = LocalDate.of(2026, 12, 28)

    /** At the very edges of days, over the end of a year, and made in another order than they are booked for. */
    private val times = listOf(
        "2026-12-28T23:59", "2026-12-27T23:59:59.999", "2026-12-28T00:00", "2026-12-29T00:00", "2026-12-28T09:30",
        "2026-12-28T09:00:30", "2026-12-28T09:00", "2027-01-01T00:00", "2025-12-28T10:00", "2026-12-27T08:00"
    ).map(LocalDateTime::parse)

    private fun stores(): List<Store> {
        val config = DatabaseConfig(tempDir.resolve("darcy-vet.db"), tempDir.resolve("backups"))
        val connections = DatabaseConnectionFactory(config)
        DatabaseMigrator(connections).migrate()
        val sqlite = Store(
            SqliteOwnerRepository(connections), SqlitePetRepository(connections),
            SqliteAppointmentRepository(connections), SqliteInvoiceRepository(connections)
        )
        val memory = Store(
            InMemoryOwnerRepository(), InMemoryPetRepository(), InMemoryAppointmentRepository(), InMemoryInvoiceRepository()
        )
        return listOf(sqlite, memory).onEach(::fill)
    }

    private fun fill(store: Store) {
        repeat(3) { store.owners.save(Owner("O$it", "Pemilik $it", "08$it", null)) }
        repeat(5) {
            store.pets.save(
                Pet(
                    "P$it", "O${it % 3}", "Hewan $it", "CAT",
                    allergies = List(it) { n -> "alergi $n" }, medicalConditions = List(it % 2) { "asma" }
                )
            )
        }
        var number = 0
        for (status in AppointmentStatus.entries) {
            for (at in times) {
                val id = "A${number++}"
                store.visits.save(Appointment(id, "P${number % 5}", at, "Periksa", status))
                val payment = PaymentStatus.entries[number % 3]
                val bill = Invoice("I$number", "P${number % 5}", listOf(ClinicService.CONSULTATION.toItem()), at, payment, id)
                // Paid on another day than the visit, for some of them.
                val paidAt = times[(number + 3) % times.size]
                store.bills.save(
                    if (payment == PaymentStatus.PAID) bill.copy(paidAt = paidAt, paymentMethod = PaymentMethod.QRIS) else bill
                )
            }
        }
        // As from before payments were dated.
        store.bills.save(
            Invoice("old", "P1", listOf(ClinicService.CONSULTATION.toItem()), times[0], PaymentStatus.PAID, null)
        )
    }

    @Test
    fun `each read is the same as picking it out of everything`() {
        val statuses = setOf(AppointmentStatus.WAITING, AppointmentStatus.SCHEDULED)
        for (store in stores()) {
            for (day in times.map { it.toLocalDate() }.distinct() + today.plusDays(9)) {
                val all = store.visits.findAll()
                assertEquals(all.filter { it.scheduledAt.toLocalDate() == day }, store.visits.findByDay(day))
                assertEquals(
                    all.filter { it.scheduledAt.toLocalDate() < day && it.status in statuses },
                    store.visits.findBefore(day, statuses)
                )
                assertEquals(emptyList(), store.visits.findBefore(day, emptySet()))
                assertEquals(store.bills.findAll().filter { it.paidAt?.toLocalDate() == day }, store.bills.findPaidOn(day))
                assertEquals(store.reports.generateOverview(day).receivedTodayTotal, store.reports.receivedOn(day))
            }
            assertTrue(store.reports.receivedOn(today).amount > 0)
        }
    }

    @Test
    fun `all the bills at once are each bill as it is read on its own, in the order they were made`() {
        for (store in stores()) {
            val all = store.bills.findAll()
            assertEquals((1..times.size * AppointmentStatus.entries.size).map { "I$it" } + "old", all.map { it.id })
            assertEquals(all.map { store.bills.findById(it.id) }, all)
        }
    }

    @Test
    fun `pets and owners are read by their IDs, however many are asked for`() {
        for (store in stores()) {
            val asked = List(1200) { "nobody $it" } + listOf("P4", "P1", "P4", "O2", "O0", "O2")
            assertEquals(
                store.pets.findAll().filter { it.id in asked }.toSet(), store.pets.findByIds(asked).also { assertEquals(2, it.size) }.toSet()
            )
            assertEquals(
                store.owners.findAll().filter { it.id in asked }.toSet(), store.owners.findByIds(asked).also { assertEquals(2, it.size) }.toSet()
            )
            assertEquals(emptyList(), store.pets.findByIds(emptyList()))
            assertEquals(emptyList(), store.owners.findByIds(emptyList()))
        }
    }

    @Test
    fun `both stores give the same breeds of a kind`() {
        val stores = stores()
        stores.forEach { store ->
            val owner = store.pets.findAll().first().ownerId
            listOf("Kuda " to "Sumba", "kuda" to "sumba", "KUDA" to "Flores", "Sapi" to "Bali", "Kuda" to " ")
                .forEachIndexed { index, (kind, breed) -> store.pets.save(Pet("BREED-$index", owner, "Jaka", kind, breed)) }
        }
        stores.forEach { assertEquals(listOf("Sumba", "sumba", "Flores", " "), it.pets.findBreeds("kuda")) }
    }

    @Test
    fun `both stores give the same board`() {
        val (sqlite, memory) = stores()
        for (day in listOf(today, today.minusDays(1), today.plusDays(1))) {
            assertEquals(memory.board.board(day, today), sqlite.board.board(day, today), "$day")
        }
        val board = sqlite.board.board(today, today)
        assertEquals(25, board.visits.size)
        assertEquals(9, board.unfinishedEarlier.size)
    }
}
