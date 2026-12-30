package darcy.veterinary

import darcy.veterinary.application.BillingService
import darcy.veterinary.application.OwnerService
import darcy.veterinary.application.PatientService
import darcy.veterinary.application.SequenceIdGenerator
import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.Invoice
import darcy.veterinary.domain.model.InvoiceItem
import darcy.veterinary.domain.model.Money
import darcy.veterinary.domain.model.ServiceName
import darcy.veterinary.domain.model.toItem
import darcy.veterinary.infrastructure.memory.InMemoryAppointmentRepository
import darcy.veterinary.infrastructure.memory.InMemoryInvoiceRepository
import darcy.veterinary.infrastructure.memory.InMemoryMedicalRecordRepository
import darcy.veterinary.infrastructure.memory.InMemoryOwnerRepository
import darcy.veterinary.infrastructure.memory.InMemoryPetRepository
import darcy.veterinary.infrastructure.storage.CsvClinicStorage
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDateTime
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class CsvClinicStorageTest {
    @Test
    fun `storage saves and reloads owners pets and invoices`() {
        val directory = Files.createTempDirectory("darcy-storage-test")
        val ids = SequenceIdGenerator()

        val ownerRepository = InMemoryOwnerRepository()
        val petRepository = InMemoryPetRepository()
        val appointmentRepository = InMemoryAppointmentRepository()
        val medicalRecordRepository = InMemoryMedicalRecordRepository()
        val invoiceRepository = InMemoryInvoiceRepository()

        val ownerService = OwnerService(ownerRepository, ids)
        val patientService = PatientService(petRepository, ownerRepository, ids)
        val billingService = BillingService(invoiceRepository, petRepository, ids)

        val owner = ownerService.registerOwner("Raka Wijaya", "0844444444")
        val pet = patientService.registerPet(owner.id, "Luna", "Cat")
        billingService.createInvoice(pet.id, listOf(ClinicService.GROOMING.toItem(), ClinicService.BASIC_TREATMENT.toItem()))

        CsvClinicStorage(directory).saveAll(
            ownerRepository,
            petRepository,
            appointmentRepository,
            medicalRecordRepository,
            invoiceRepository,
            null,
            null
        )

        val loadedOwners = InMemoryOwnerRepository()
        val loadedPets = InMemoryPetRepository()
        val loadedAppointments = InMemoryAppointmentRepository()
        val loadedRecords = InMemoryMedicalRecordRepository()
        val loadedInvoices = InMemoryInvoiceRepository()

        CsvClinicStorage(directory).loadAll(
            loadedOwners,
            loadedPets,
            loadedAppointments,
            loadedRecords,
            loadedInvoices,
            null,
            null
        )

        assertEquals(1, loadedOwners.findAll().size)
        assertEquals("Raka Wijaya", loadedOwners.findAll().first().fullName)
        assertEquals(1, loadedPets.findAll().size)
        assertEquals("Luna", loadedPets.findAll().first().name)
        assertEquals(Money(225_000, Currency.IDR), loadedInvoices.findAll().first().total())
    }

    @Test
    fun `saving a bill the file cannot hold fails instead of writing a wrong amount`() {
        val normal = Invoice("INV-1", "PET-1", listOf(ClinicService.GROOMING.toItem(2)), LocalDateTime.of(2026, 6, 20, 15, 0))
        val typed = InvoiceItem("SRV-1", ServiceName.Typed("Operasi"), 150_000)
        val directory = Files.createTempDirectory("darcy-storage-test")
        save(directory, normal)
        val file = directory.resolve("invoices.csv")
        val before = Files.readString(file)
        assertTrue("GROOMING|GROOMING" in before)

        listOf(
            normal.copy(items = listOf(typed)),
            normal.copy(items = listOf(ClinicService.GROOMING.toItem().copy(price = 1))),
            normal.copy(items = listOf(ClinicService.GROOMING.toItem().copy(normalPrice = 200_000, price = 200_000))),
            normal.copy(currency = Currency.USD)
        ).forEach { bill ->
            assertFailsWith<IllegalStateException> { save(directory, bill) }
        }

        assertEquals(before, Files.readString(file))
    }

    private fun save(directory: Path, bill: Invoice) = CsvClinicStorage(directory).saveAll(
        InMemoryOwnerRepository(),
        InMemoryPetRepository(),
        InMemoryAppointmentRepository(),
        InMemoryMedicalRecordRepository(),
        InMemoryInvoiceRepository().apply { save(bill) }
    )
}
