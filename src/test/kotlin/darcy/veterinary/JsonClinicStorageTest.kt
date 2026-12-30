package darcy.veterinary

import darcy.veterinary.application.AppointmentService
import darcy.veterinary.application.MedicalRecordService
import darcy.veterinary.application.OwnerService
import darcy.veterinary.application.PatientService
import darcy.veterinary.application.SequenceIdGenerator
import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.Invoice
import darcy.veterinary.domain.model.InvoiceItem
import darcy.veterinary.domain.model.Money
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.PaymentStatus
import darcy.veterinary.domain.model.ServiceName
import darcy.veterinary.domain.model.toItem
import darcy.veterinary.infrastructure.memory.InMemoryAppointmentRepository
import darcy.veterinary.infrastructure.memory.InMemoryInvoiceRepository
import darcy.veterinary.infrastructure.memory.InMemoryMedicalRecordRepository
import darcy.veterinary.infrastructure.memory.InMemoryOwnerRepository
import darcy.veterinary.infrastructure.memory.InMemoryPetRepository
import darcy.veterinary.infrastructure.storage.JsonClinicStorage
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDateTime
import kotlin.test.assertNull
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class JsonClinicStorageTest {
    @Test
    fun `json storage preserves separators and multiline text`() {
        val directory = Files.createTempDirectory("darcy-json-storage-test")
        val ids = SequenceIdGenerator()

        val ownerRepository = InMemoryOwnerRepository()
        val petRepository = InMemoryPetRepository()
        val appointmentRepository = InMemoryAppointmentRepository()
        val medicalRecordRepository = InMemoryMedicalRecordRepository()
        val invoiceRepository = InMemoryInvoiceRepository()

        val ownerService = OwnerService(ownerRepository, ids)
        val patientService = PatientService(petRepository, ownerRepository, ids)
        val appointmentService = AppointmentService(appointmentRepository, petRepository, ids)
        val medicalRecordService = MedicalRecordService(medicalRecordRepository, petRepository, appointmentRepository, ids)

        val owner = ownerService.registerOwner("Rani; Santoso", "0855555555", "rani@example.com")
        val pet = patientService.registerPet(owner.id, "Mochi", "Cat", "Domestic; short hair", 4)
        val appointment = appointmentService.scheduleAppointment(
            pet.id,
            LocalDateTime.of(2026, 6, 18, 9, 30),
            "Skin check; recurring itch"
        )
        val notes = "First line; still part of notes\nSecond line with comma, semicolon; and pipe | symbols"
        medicalRecordService.createRecord(
            petId = pet.id,
            appointmentId = appointment.id,
            diagnosis = "Mild allergy; seasonal",
            treatment = "Antihistamine, topical care",
            notes = notes,
            recordedAt = LocalDateTime.of(2026, 6, 18, 10, 15)
        )

        JsonClinicStorage(directory).saveAll(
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

        JsonClinicStorage(directory).loadAll(
            loadedOwners,
            loadedPets,
            loadedAppointments,
            loadedRecords,
            loadedInvoices,
            null,
            null
        )

        assertEquals("Rani; Santoso", loadedOwners.findAll().first().fullName)
        assertEquals("Domestic; short hair", loadedPets.findAll().first().breed)
        assertEquals("Skin check; recurring itch", loadedAppointments.findAll().first().reason)
        assertEquals(notes, loadedRecords.findAll().first().notes)
    }

    @Test
    fun `bills keep typed names, changed prices, currency and payment`() {
        val directory = Files.createTempDirectory("darcy-json-storage-test")
        val bill = Invoice(
            id = "INV-1",
            petId = "PET-1",
            items = listOf(
                InvoiceItem("SRV-1", ServiceName.Typed("Operasi besar"), normalPrice = 125_050, price = 100_025, quantity = 2),
                ClinicService.GROOMING.toItem().copy(price = 0)
            ),
            issuedAt = LocalDateTime.of(2026, 6, 18, 11, 0),
            paymentStatus = PaymentStatus.PAID,
            currency = Currency.USD,
            paymentMethod = PaymentMethod.TRANSFER,
            paidAt = LocalDateTime.of(2026, 6, 18, 11, 5, 30),
            receiptNumber = 7
        )
        val unpaid = Invoice("INV-2", "PET-1", listOf(ClinicService.CONSULTATION.toItem()), bill.issuedAt)
        val invoices = InMemoryInvoiceRepository().apply {
            save(bill)
            save(unpaid)
        }

        JsonClinicStorage(directory).saveAll(
            InMemoryOwnerRepository(),
            InMemoryPetRepository(),
            InMemoryAppointmentRepository(),
            InMemoryMedicalRecordRepository(),
            invoices
        )

        assertEquals(listOf(bill, unpaid), load(directory).findAll())
    }

    @Test
    fun `an old file that only names services still loads at the prices of that time`() {
        val directory = Files.createTempDirectory("darcy-json-storage-test")
        Files.writeString(
            directory.resolve("clinic-data.json"),
            """
            {"invoices": [{"id": "INV-1", "petId": "PET-1", "issuedAt": "2026-06-20T12:30", "paymentStatus": "PAID",
              "services": ["GROOMING", "CONSULTATION", "GROOMING"]}]}
            """.trimIndent()
        )

        val bill = load(directory).findAll().single()

        assertEquals(listOf(ClinicService.GROOMING.toItem(2), ClinicService.CONSULTATION.toItem()), bill.items)
        assertEquals(Money(400_000, Currency.IDR), bill.total())
        assertNull(bill.paymentMethod)
        assertNull(bill.paidAt)
        assertNull(bill.receiptNumber)
    }

    private fun load(directory: Path): InMemoryInvoiceRepository = InMemoryInvoiceRepository().also { invoices ->
        JsonClinicStorage(directory).loadAll(
            InMemoryOwnerRepository(),
            InMemoryPetRepository(),
            InMemoryAppointmentRepository(),
            InMemoryMedicalRecordRepository(),
            invoices
        )
    }
}
