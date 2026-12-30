package darcy.veterinary.sqlite

import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.Invoice
import darcy.veterinary.domain.model.Owner
import darcy.veterinary.domain.model.PaymentStatus
import darcy.veterinary.domain.model.Pet
import darcy.veterinary.domain.model.toItem
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.infrastructure.database.DatabaseConnectionFactory
import darcy.veterinary.infrastructure.database.DatabaseMigrator
import darcy.veterinary.infrastructure.sqlite.SqliteInvoiceRepository
import darcy.veterinary.infrastructure.sqlite.SqliteOwnerRepository
import darcy.veterinary.infrastructure.sqlite.SqlitePetRepository
import java.nio.file.Path
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/** What is read in several queries is read as it was at one moment, also while something else is being saved. */
class SnapshotReadsTest {
    @TempDir
    lateinit var tempDir: Path

    private val connections by lazy {
        DatabaseConnectionFactory(DatabaseConfig(tempDir.resolve("darcy-vet.db"), tempDir.resolve("backups")))
            .also { DatabaseMigrator(it).migrate() }
    }
    private val pets by lazy { SqlitePetRepository(connections) }
    private val bills by lazy { SqliteInvoiceRepository(connections) }
    private val day = LocalDate.of(2026, 12, 28)

    private fun pet(id: String) = Pet(id, "OWN", "Milo", "CAT", allergies = listOf("Penisilin"), medicalConditions = listOf("Asma"))

    /** Runs [read] again and again while [write] saves one thing after another, which must never fail for it. */
    private fun whileWriting(write: (Int) -> Unit, read: () -> Unit) {
        SqliteOwnerRepository(connections).save(Owner("OWN", "Budi", "0812", null))
        pets.save(pet("PET"))
        val stop = AtomicBoolean()
        val written = AtomicInteger()
        val failure = AtomicReference<Throwable?>()
        val writer = thread {
            try {
                while (!stop.get()) write(written.getAndIncrement())
            } catch (error: Throwable) {
                failure.set(error)
            }
        }
        try {
            repeat(READS) { read() }
        } finally {
            stop.set(true)
            writer.join()
        }
        assertNull(failure.get(), "a read kept something from being saved: ${failure.get()}")
        assertTrue(written.get() > 1, "nothing was saved meanwhile")
    }

    @Test
    fun `a bill is never read without its lines`() {
        val reads = listOf<Pair<String, () -> List<Invoice>>>(
            "all" to { bills.findAll() },
            "of a pet" to { bills.findByPetId("PET") },
            "paid on a day" to { bills.findPaidOn(day) }
        )
        val empty = mutableListOf<String>()
        whileWriting({ number ->
            bills.save(
                Invoice(
                    "INV-$number", "PET", listOf(ClinicService.CONSULTATION.toItem()), day.atTime(9, 0),
                    PaymentStatus.PAID, paidAt = day.atTime(9, 5)
                )
            )
        }) {
            for ((name, read) in reads) if (read().any { it.items.isEmpty() }) empty += name
        }
        assertEquals(emptyList(), empty)
    }

    @Test
    fun `a pet is never read without its allergies and illnesses`() {
        val ids = (0 until 2_000).map { "PET-$it" }
        val reads = listOf<Pair<String, () -> List<Pet>>>("all" to pets::findAll, "some" to { pets.findByIds(ids) })
        val bare = mutableListOf<String>()
        whileWriting({ pets.save(pet("PET-$it")) }) {
            for ((name, read) in reads) if (read().any { it.allergies.isEmpty() || it.medicalConditions.isEmpty() }) bare += name
        }
        assertEquals(emptyList(), bare)
    }

    private companion object {
        const val READS = 100
    }
}
