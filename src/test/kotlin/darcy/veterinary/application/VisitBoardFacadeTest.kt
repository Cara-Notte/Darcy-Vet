package darcy.veterinary.application

import darcy.veterinary.domain.exception.EntityNotFoundException
import darcy.veterinary.domain.model.Appointment
import darcy.veterinary.domain.model.AppointmentStatus
import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.Invoice
import darcy.veterinary.domain.model.InvoiceItem
import darcy.veterinary.domain.model.Money
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.Pet
import darcy.veterinary.domain.model.toItem
import darcy.veterinary.infrastructure.memory.InMemoryInvoiceRepository
import darcy.veterinary.infrastructure.memory.InMemoryAppointmentRepository
import darcy.veterinary.infrastructure.memory.InMemoryOwnerRepository
import darcy.veterinary.infrastructure.memory.InMemoryPetRepository
import darcy.veterinary.repository.InvoiceRepository
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test

class VisitBoardFacadeTest {
    private val ids = SequenceIdGenerator()
    private val ownerRepository = InMemoryOwnerRepository()
    private val petRepository = InMemoryPetRepository()
    private val appointmentRepository = InMemoryAppointmentRepository()
    private val owners = OwnerService(ownerRepository, ids)
    private val patients = PatientService(petRepository, ownerRepository, ids)
    private val appointments = AppointmentService(appointmentRepository, petRepository, ids)
    private val billRepository = CountingBills(InMemoryInvoiceRepository())
    private val billing = BillingService(billRepository, petRepository, ids)
    private val facade = VisitBoardFacade(owners, patients, appointments, billing)

    private val today = LocalDate.of(2026, 12, 24)
    private val owner = owners.registerOwner("Budi Santoso", "0812345678")
    private val milo = patients.registerPet(owner.id, "Milo", "Cat")

    private fun visit(at: String, status: AppointmentStatus = AppointmentStatus.SCHEDULED, petId: String = milo.id): String {
        val appointment = appointments.scheduleAppointment(petId, LocalDateTime.parse(at), "Check")
        appointmentRepository.save(appointment.copy(status = status))
        return appointment.id
    }

    @Test
    fun `visits of the day are sorted by time and include every status`() {
        val late = visit("2026-12-24T16:30", AppointmentStatus.CANCELLED)
        val early = visit("2026-12-24T09:00", AppointmentStatus.COMPLETED)
        val middle = visit("2026-12-24T11:00", AppointmentStatus.WAITING)
        visit("2026-12-25T08:00")

        val board = facade.board(today, today)

        assertEquals(listOf(early, middle, late), board.visits.map { it.visitId })
    }

    @Test
    fun `a row carries the pet, the owner and what to watch out for`() {
        val coco = patients.registerPet(owner.id, "Coco", "Dog", medicalConditions = listOf("Asthma"))
        val luna = patients.registerPet(owner.id, "Luna", "Rabbit", allergies = listOf("Hay"))
        val first = visit("2026-12-24T09:00", AppointmentStatus.WAITING)
        visit("2026-12-24T10:00", petId = coco.id)
        visit("2026-12-24T11:00", petId = luna.id)

        val rows = facade.board(today, today).visits

        assertEquals(
            VisitRow(
                visitId = first,
                at = LocalDateTime.of(2026, 12, 24, 9, 0),
                status = AppointmentStatus.WAITING,
                petName = "Milo",
                species = "Cat",
                ownerName = "Budi Santoso",
                breed = null,
                reason = "Check",
                arrivedAt = null,
                payLater = false,
                amount = null,
                paymentMethod = null,
                allergies = emptyList(),
                conditions = emptyList()
            ),
            rows.first()
        )
        assertEquals(listOf("Asthma"), rows[1].conditions)
        assertEquals(listOf("Hay"), rows[2].allergies)
    }

    @Test
    fun `a row carries the breed, the reason, the arrival, the mark, and allergies apart from conditions`() {
        val coco = patients.registerPet(
            owner.id, "Coco", "DOG", "Beagle",
            allergies = listOf("Ayam", "Penisilin"), medicalConditions = listOf("Asma")
        )
        val id = visit("2026-12-24T09:00", AppointmentStatus.AWAITING_PAYMENT, coco.id)
        val arrivedAt = LocalDateTime.parse("2026-12-24T08:55:10")
        appointmentRepository.save(appointments.getAppointment(id).copy(arrivedAt = arrivedAt, payLater = true))

        val row = facade.board(today, today).visits.single()

        assertEquals("Beagle", row.breed)
        assertEquals("Check", row.reason)
        assertEquals(arrivedAt, row.arrivedAt)
        assertTrue(row.payLater)
        assertEquals(listOf("Ayam", "Penisilin"), row.allergies)
        assertEquals(listOf("Asma"), row.conditions)
    }

    @Test
    fun `VisitRow has the total of the open or paid bill, and none without a bill`() {
        val open = visit("2026-12-24T09:00", AppointmentStatus.AWAITING_PAYMENT)
        val paid = visit("2026-12-24T10:00", AppointmentStatus.COMPLETED)
        val voided = visit("2026-12-24T11:00", AppointmentStatus.CANCELLED)
        visit("2026-12-24T12:00")
        val earlier = visit("2026-12-23T12:00", AppointmentStatus.AWAITING_PAYMENT)

        fun bill(visitId: String, vararg items: InvoiceItem) =
            billing.createInvoice(milo.id, items.toList(), appointmentId = visitId).id

        billing.voidInvoice(bill(open, ClinicService.GROOMING.toItem()))
        bill(open, ClinicService.CONSULTATION.toItem(), ClinicService.VACCINATION.toItem())
        billing.markAsPaid(bill(paid, ClinicService.GROOMING.toItem()), PaymentMethod.CASH)
        billing.voidInvoice(bill(voided, ClinicService.GROOMING.toItem()))
        bill(earlier, ClinicService.CONSULTATION.toItem())
        // A bill from the pet page belongs to no visit.
        billing.createInvoice(milo.id, listOf(ClinicService.EXTENDED_CARE.toItem()))
        billRepository.asked.clear()
        billRepository.otherReads = 0

        val board = facade.board(today, today)

        assertEquals(
            listOf(Money(350_000, Currency.IDR), Money(150_000, Currency.IDR), null, null),
            board.visits.map { it.amount }
        )
        assertEquals(listOf(null, PaymentMethod.CASH, null, null), board.visits.map { it.paymentMethod })
        assertEquals(listOf(false, true, false, false), board.visits.map { it.isPaid })
        assertEquals(Money(100_000, Currency.IDR), board.unfinishedEarlier.single().amount)
        val shown = (board.unfinishedEarlier + board.visits).map { it.visitId }.toSet()
        assertEquals(listOf(shown), billRepository.asked, "One read, of the bills of the visits shown")
        assertEquals(0, billRepository.otherReads)
    }

    private class CountingBills(private val real: InvoiceRepository) : InvoiceRepository by real {
        val asked = mutableListOf<Set<String>>()
        var otherReads = 0

        override fun findByAppointmentIds(appointmentIds: Collection<String>): List<Invoice> {
            asked += appointmentIds.toSet()
            return real.findByAppointmentIds(appointmentIds)
        }

        override fun findAll(): List<Invoice> = real.findAll().also { otherReads++ }
        override fun findById(id: String): Invoice? = real.findById(id).also { otherReads++ }
        override fun findByPetId(petId: String): List<Invoice> = real.findByPetId(petId).also { otherReads++ }
    }

    @Test
    fun `a shown visit whose pet or owner is missing is an error, and one of another day is not in the way`() {
        val lost = Pet("lost", "nobody", "Lost", "Cat")
        petRepository.save(lost)
        visit("2026-12-24T09:00")
        appointmentRepository.save(Appointment("no pet", "gone", LocalDateTime.parse("2026-12-25T09:00"), "Check"))
        appointmentRepository.save(Appointment("no owner", lost.id, LocalDateTime.parse("2026-12-26T09:00"), "Check"))

        assertEquals(1, facade.board(today, today).visits.size)
        assertFailsWith<EntityNotFoundException> { facade.board(today.plusDays(1), today) }
        assertFailsWith<EntityNotFoundException> { facade.board(today.plusDays(2), today) }
    }

    @Test
    fun `unfinished earlier visits are listed oldest first`() {
        val paying = visit("2026-12-23T15:00", AppointmentStatus.AWAITING_PAYMENT)
        val booked = visit("2026-12-20T10:00", AppointmentStatus.SCHEDULED)
        val waiting = visit("2026-12-22T09:00", AppointmentStatus.WAITING)
        visit("2026-12-21T09:00", AppointmentStatus.COMPLETED)
        visit("2026-12-21T10:00", AppointmentStatus.CANCELLED)
        visit("2026-12-24T09:00")
        visit("2026-12-25T09:00")

        val board = facade.board(today, today)

        assertEquals(listOf(booked, waiting, paying), board.unfinishedEarlier.map { it.visitId })
    }

    @Test
    fun `unfinished earlier visits are empty when another day is shown`() {
        visit("2026-12-20T10:00")
        val yesterday = visit("2026-12-23T10:00")

        val board = facade.board(today.minusDays(1), today)

        assertEquals(emptyList(), board.unfinishedEarlier)
        assertEquals(listOf(yesterday), board.visits.map { it.visitId })
    }
}
