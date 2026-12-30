package darcy.veterinary.presentation.cli

import darcy.veterinary.application.AppointmentService
import darcy.veterinary.application.MedicalRecordService
import darcy.veterinary.application.OwnerService
import darcy.veterinary.application.PatientService
import darcy.veterinary.domain.model.MedicalRecord
import darcy.veterinary.infrastructure.memory.InMemoryAppointmentRepository
import darcy.veterinary.infrastructure.memory.InMemoryMedicalRecordRepository
import darcy.veterinary.infrastructure.memory.InMemoryOwnerRepository
import darcy.veterinary.infrastructure.memory.InMemoryPetRepository
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import kotlin.test.Test
import kotlin.test.assertEquals

class MedicalRecordMenuTest {
    private val ownerRepository = InMemoryOwnerRepository()
    private val petRepository = InMemoryPetRepository()
    private val appointmentRepository = InMemoryAppointmentRepository()
    private val patients = PatientService(petRepository, ownerRepository)
    private val records =
        MedicalRecordService(InMemoryMedicalRecordRepository(), petRepository, appointmentRepository)
    private val menu = MedicalRecordMenu(
        records, patients, AppointmentService(appointmentRepository, petRepository), InputReader()
    )
    private val petId = patients.registerPet(
        OwnerService(ownerRepository).registerOwner("Budi", "0812000000").id, "Milo", "Cat"
    ).id
    private val record = records.createRecord(petId, "Flu", "Rest", "Drink", veterinarianName = "drh. Sari")

    /** Picks "edit" and the only record, then answers diagnosis, treatment, notes and veterinarian. */
    private fun edit(vararg answers: String): MedicalRecord {
        val input = System.`in`
        val output = System.out
        try {
            System.setIn((listOf("2", "1") + answers).joinToString("\n", postfix = "\n").byteInputStream())
            System.setOut(PrintStream(ByteArrayOutputStream()))
            menu.show()
        } finally {
            System.setIn(input)
            System.setOut(output)
        }
        return records.getRecord(record.id)
    }

    @Test
    fun `leaving every answer blank keeps the record as it was`() {
        assertEquals(record, edit("", "", "", ""))
    }

    @Test
    fun `a typed vet name replaces the old one`() {
        assertEquals(record.copy(veterinarianName = "drh. Andi"), edit("", "", "", "drh. Andi"))
    }
}
