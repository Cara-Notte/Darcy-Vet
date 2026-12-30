package darcy.veterinary.application

import darcy.veterinary.domain.exception.InvalidClinicOperationException
import darcy.veterinary.domain.model.Appointment
import darcy.veterinary.domain.model.AppointmentStatus
import darcy.veterinary.domain.model.ClinicService.CONSULTATION
import darcy.veterinary.domain.model.ClinicService.GROOMING
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.MAX_PRICE
import darcy.veterinary.domain.model.Money
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.PaymentMethod.CASH
import darcy.veterinary.domain.model.PaymentMethod.QRIS
import darcy.veterinary.domain.model.PaymentStatus
import darcy.veterinary.domain.model.VisitType
import darcy.veterinary.domain.model.toItem
import darcy.veterinary.infrastructure.memory.InMemoryAppointmentRepository
import darcy.veterinary.infrastructure.memory.InMemoryInvoiceRepository
import darcy.veterinary.infrastructure.memory.InMemoryInvoiceStatusHistoryRepository
import darcy.veterinary.infrastructure.memory.InMemoryMedicalRecordRepository
import darcy.veterinary.infrastructure.memory.InMemoryMedicalRecordRevisionRepository
import darcy.veterinary.infrastructure.memory.InMemoryOwnerRepository
import darcy.veterinary.infrastructure.memory.InMemoryPetRepository
import darcy.veterinary.repository.AppointmentRepository
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VisitServiceTest {
    private val clock = SettableClock("2026-12-24T09:00")
    private val ids = SequenceIdGenerator()
    private var currency = Currency.IDR
    private val ownerRepository = InMemoryOwnerRepository()
    private val petRepository = InMemoryPetRepository()
    private val appointmentRepository = InMemoryAppointmentRepository()
    private val recordRepository = InMemoryMedicalRecordRepository()
    private val invoiceRepository = InMemoryInvoiceRepository()

    private val appointments = AppointmentService(appointmentRepository, petRepository, ids)
    private val records = MedicalRecordService(
        recordRepository,
        petRepository,
        appointmentRepository,
        ids,
        InMemoryMedicalRecordRevisionRepository()
    )
    private val billing =
        BillingService(invoiceRepository, petRepository, ids, InMemoryInvoiceStatusHistoryRepository(), clock)
    private val reportService =
        ClinicReportService(ownerRepository, petRepository, appointmentRepository, invoiceRepository) { currency }
    private val visits = VisitService(appointmentRepository, appointments, records, billing, { currency }, clock)

    private val petId = PatientService(petRepository, ownerRepository, ids).registerPet(
        OwnerService(ownerRepository, ids).registerOwner("Visit Owner", "0812000000").id,
        "Momo",
        "Cat"
    ).id

    private val later = LocalDateTime.parse("2026-12-26T10:00")

    private fun booked(at: LocalDateTime = later, vet: String? = null): String =
        visits.book(petId, at, "Checkup", VisitType.GENERAL, vet).id

    private fun waiting(): String = visits.startNow(petId, "Walk-in", VisitType.GENERAL, null).id

    private fun toPay(): String = waiting().also { visits.skipNotes(it) }

    private fun billed(): Pair<String, String> {
        val id = toPay()
        return id to visits.saveBill(id, listOf(CONSULTATION.toItem())).id
    }

    private fun paid(): Pair<String, String> = billed().also { visits.pay(it.first, CASH) }

    private fun cancelled(): String = booked().also { visits.cancel(it) }

    private fun status(id: String) = visits.get(id).appointment.status

    private fun paidEntries(billId: String) =
        billing.listStatusHistory(billId).count { it.toStatus == PaymentStatus.PAID }

    private fun refused(block: () -> Unit) {
        assertFailsWith<InvalidClinicOperationException> { block() }
    }

    @Test
    fun `booking and starting now set the status and time`() {
        val booking = visits.book(petId, later, "Checkup", VisitType.VACCINATION, "drh. Sari")
        clock.set("2026-12-24T09:07:45")
        val walkIn = visits.startNow(petId, "Cough", VisitType.GENERAL, null)

        assertEquals(AppointmentStatus.SCHEDULED, booking.status)
        assertEquals(later, booking.scheduledAt)
        assertEquals(AppointmentStatus.WAITING, walkIn.status)
        assertEquals(LocalDateTime.parse("2026-12-24T09:07"), walkIn.scheduledAt)
        assertEquals(walkIn, visits.get(walkIn.id).appointment)
    }

    /** Counts saves, and refuses those that [refuses] picks. */
    private class PickySaves(
        private val real: AppointmentRepository,
        private val refuses: (Appointment) -> Boolean = { false }
    ) : AppointmentRepository by real {
        var saves = 0
        override fun save(appointment: Appointment): Appointment {
            check(!refuses(appointment)) { "disk full" }
            saves++
            return real.save(appointment)
        }
    }

    private fun visitsOn(repository: AppointmentRepository) =
        VisitService(repository, AppointmentService(repository, petRepository, ids), records, billing, { currency }, clock)

    @Test
    fun `starting now is one save`() {
        val repository = PickySaves(appointmentRepository)

        visitsOn(repository).startNow(petId, "Cough", VisitType.GENERAL, null)

        assertEquals(1, repository.saves)
    }

    @Test
    fun `starting now that fails leaves no booking behind`() {
        val failing = visitsOn(PickySaves(appointmentRepository) { it.status == AppointmentStatus.WAITING })

        assertFailsWith<IllegalStateException> { failing.startNow(petId, "Cough", VisitType.GENERAL, null) }

        assertTrue(appointmentRepository.findAll().isEmpty())
    }

    @Test
    fun `a booked visit can be rescheduled`() {
        val moved = visits.reschedule(booked(), later.plusDays(1))

        assertEquals(later.plusDays(1), moved.scheduledAt)
        assertEquals(AppointmentStatus.SCHEDULED, moved.status)
    }

    @Test
    fun `only a booked visit can be rescheduled`() {
        val id = waiting()
        refused { visits.reschedule(id, later) }
    }

    @Test
    fun `arriving puts a booked visit in the waiting room`() {
        assertEquals(AppointmentStatus.WAITING, visits.markArrived(booked()).status)
    }

    @Test
    fun `arriving before the booked day moves the visit to now`() {
        val id = booked()
        clock.set("2026-12-24T09:07:45")

        val arrived = visits.markArrived(id)

        assertEquals(LocalDateTime.parse("2026-12-24T09:07"), arrived.scheduledAt)
        assertEquals(arrived, visits.get(id).appointment)
    }

    @Test
    fun `arriving on the booked day keeps the booked time`() {
        val at = LocalDateTime.parse("2026-12-24T16:30")

        assertEquals(at, visits.markArrived(booked(at)).scheduledAt)
    }

    @Test
    fun `arriving after the booked day keeps the booked time`() {
        val at = LocalDateTime.parse("2026-12-22T10:00")

        assertEquals(at, visits.markArrived(booked(at)).scheduledAt)
    }

    @Test
    fun `only a booked visit can arrive`() {
        val id = waiting()
        refused { visits.markArrived(id) }
    }

    @Test
    fun `Datang and a walk-in save the time of arrival`() {
        val id = booked(LocalDateTime.parse("2026-12-24T16:30"))
        clock.set("2026-12-24T09:07:45.900")

        assertNull(visits.get(id).appointment.arrivedAt)
        assertEquals(LocalDateTime.parse("2026-12-24T09:07:45"), visits.markArrived(id).arrivedAt)
        assertEquals(LocalDateTime.parse("2026-12-24T09:07:45"), visits.get(waiting()).appointment.arrivedAt)
    }

    @Test
    fun `a pet booked for yesterday keeps its date and gets today's arrival`() {
        val yesterday = LocalDateTime.parse("2026-12-23T10:00")

        val arrived = visits.markArrived(booked(yesterday))

        assertEquals(yesterday, arrived.scheduledAt)
        assertEquals(clock.now(), arrived.arrivedAt)
    }

    @Test
    fun `the time of arrival stays through the visit`() {
        val id = waiting()
        val arrivedAt = clock.now()
        clock.set("2026-12-24T11:00")

        visits.skipNotes(id)
        visits.saveBill(id, listOf(CONSULTATION.toItem()))
        visits.markPayLater(id)
        visits.pay(id, CASH)
        visits.undoClose(id, "Wrong method")

        assertEquals(arrivedAt, visits.get(id).appointment.arrivedAt)
    }

    @Test
    fun `Bayar nanti sets the mark, paying or undoing clears it`() {
        val (id, _) = billed()
        assertFalse(visits.get(id).appointment.payLater)

        assertTrue(visits.markPayLater(id).payLater)
        assertTrue(visits.get(id).appointment.payLater)

        assertFalse(visits.pay(id, CASH).payLater)
        assertFalse(visits.undoClose(id, "Wrong method").payLater)
    }

    @Test
    fun `finishing, closing free and cancelling clear Bayar nanti`() {
        fun marked(): Pair<String, String> = billed().also { visits.markPayLater(it.first) }

        val (finished, bill) = marked()
        billing.markAsPaid(bill, CASH)
        assertFalse(visits.finish(finished).payLater)
        assertFalse(visits.closeWithoutCharge(marked().first).payLater)
        assertFalse(visits.cancel(marked().first).payLater)
    }

    @Test
    fun `undoing a payment clears a mark that was left`() {
        val (id, _) = paid()
        appointmentRepository.save(visits.get(id).appointment.copy(payLater = true))

        assertFalse(visits.undoClose(id, "Wrong method").payLater)
    }

    @Test
    fun `only a visit that is paying can be paid later`() {
        listOf(booked(), waiting(), paid().first, cancelled()).forEach { refused { visits.markPayLater(it) } }
    }

    @Test
    fun `another visit at the same time is noticed`() {
        val id = booked()

        assertTrue(visits.hasOtherVisitAt(later))
        assertFalse(visits.hasOtherVisitAt(later, exceptVisitId = id))
        assertFalse(visits.hasOtherVisitAt(later.plusMinutes(15)))
        visits.cancel(id)
        assertFalse(visits.hasOtherVisitAt(later))
    }

    @Test
    fun `notes move a waiting visit to payment and are dated now`() {
        val id = waiting()
        clock.set("2026-12-24T10:30")

        val record = visits.saveNotes(id, "Flu", "Rest", "", "drh. Sari")

        assertEquals(LocalDateTime.parse("2026-12-24T10:30"), record.recordedAt)
        assertEquals(AppointmentStatus.AWAITING_PAYMENT, status(id))
        assertEquals(record, visits.get(id).record)
    }

    @Test
    fun `notes already stored for a waiting visit are not duplicated`() {
        val id = waiting()
        records.createRecord(petId, "Flu", "Rest", "", appointmentId = id) // app closed before the status changed

        visits.saveNotes(id, "Cold", "Rest", "", null)

        assertEquals("Cold", records.listRecords().single().diagnosis)
        assertEquals(AppointmentStatus.AWAITING_PAYMENT, status(id))
    }

    @Test
    fun `notes can be corrected while waiting for payment and after it`() {
        val id = waiting()
        val first = visits.saveNotes(id, "Flu", "Rest", "", null)

        visits.saveNotes(id, "Cold", "Rest", "", null)
        assertEquals(AppointmentStatus.AWAITING_PAYMENT, status(id))
        visits.saveBill(id, listOf(CONSULTATION.toItem()))
        visits.pay(id, CASH)
        val corrected = visits.saveNotes(id, "Allergy", "Diet", "", null)

        assertEquals(first.id, corrected.id)
        assertEquals("Allergy", records.listRecords().single().diagnosis)
        assertEquals(AppointmentStatus.COMPLETED, status(id))
    }

    @Test
    fun `a blank vet name clears the one on the notes and null keeps it`() {
        val id = waiting()
        val record = visits.saveNotes(id, "Flu", "Rest", "", "drh. Sari")

        visits.saveNotes(id, "Flu", "Rest", "", null)
        assertEquals("drh. Sari", records.getRecord(record.id).veterinarianName)

        visits.saveNotes(id, "Flu", "Rest", "", " ")
        assertNull(records.getRecord(record.id).veterinarianName)
    }

    @Test
    fun `late notes are dated to the visit`() {
        val id = toPay()
        val visitTime = visits.get(id).appointment.scheduledAt
        visits.closeWithoutCharge(id)
        clock.set("2026-12-27T15:00")

        val record = visits.saveNotes(id, "Flu", "Rest", "", null)

        assertEquals(visitTime, record.recordedAt)
        assertEquals(AppointmentStatus.COMPLETED, status(id))
    }

    @Test
    fun `notes are refused before arrival and after cancelling`() {
        val id = booked()
        refused { visits.saveNotes(id, "Flu", "Rest", "", null) }
        visits.cancel(id)
        refused { visits.saveNotes(id, "Flu", "Rest", "", null) }
        assertTrue(records.listRecords().isEmpty())
    }

    @Test
    fun `skipping notes moves a waiting visit to payment`() {
        assertEquals(AppointmentStatus.AWAITING_PAYMENT, visits.skipNotes(waiting()).status)
    }

    @Test
    fun `only a waiting visit can skip notes`() {
        val id = booked()
        refused { visits.skipNotes(id) }
    }

    @Test
    fun `saving a bill links it to the visit without finishing it`() {
        val id = toPay()
        clock.set("2026-12-24T11:00")

        val bill = visits.saveBill(id, listOf(CONSULTATION.toItem()))

        assertEquals(id, bill.appointmentId)
        assertEquals(LocalDateTime.parse("2026-12-24T11:00"), bill.issuedAt)
        assertEquals(bill, visits.get(id).bill)
        assertEquals(AppointmentStatus.AWAITING_PAYMENT, status(id))
    }

    @Test
    fun `a bill is refused before payment is due`() {
        val id = waiting()
        refused { visits.saveBill(id, listOf(CONSULTATION.toItem())) }
    }

    @Test
    fun `changing an unpaid bill voids the old one`() {
        val id = toPay()
        val old = visits.saveBill(id, listOf(CONSULTATION.toItem()))
        val new = visits.saveBill(id, listOf(CONSULTATION.toItem(), GROOMING.toItem(2)))
        assertEquals(PaymentStatus.VOIDED, billing.getInvoice(old.id).paymentStatus)
        assertEquals(Money(400_000, Currency.IDR), new.total())
        assertEquals(new.id, visits.get(id).bill!!.id)
    }

    @Test
    fun `saving the same services keeps the bill`() {
        val id = toPay()
        val old = visits.saveBill(id, listOf(CONSULTATION.toItem(), GROOMING.toItem()))

        val same = visits.saveBill(id, listOf(GROOMING.toItem(), CONSULTATION.toItem()))

        assertEquals(old.id, same.id)
        assertEquals(1, billing.listInvoices().size)
    }

    @Test
    fun `changing only a price voids the old bill and saves a new one`() {
        val id = toPay()
        val old = visits.saveBill(id, listOf(CONSULTATION.toItem()))

        val new = visits.saveBill(id, listOf(CONSULTATION.toItem().copy(price = 80_000)))

        assertEquals(PaymentStatus.VOIDED, billing.getInvoice(old.id).paymentStatus)
        assertEquals(Money(100_000, Currency.IDR), billing.getInvoice(old.id).total())
        assertEquals(Money(80_000, Currency.IDR), new.total())
        assertEquals(new, visits.get(id).bill)
    }

    @Test
    fun `saving the same lines in another order keeps the bill`() {
        val id = toPay()
        val lines = listOf(CONSULTATION.toItem(2), GROOMING.toItem().copy(price = 0))
        val old = visits.saveBill(id, lines)

        assertEquals(old, visits.saveBill(id, lines.reversed()))

        assertEquals(listOf(old), billing.listInvoices())
    }

    @Test
    fun `a negative price, a quantity of zero or a normal price of zero is refused and the current bill is kept`() {
        val (id, billId) = billed()
        val current = billing.getInvoice(billId)
        val line = GROOMING.toItem()

        listOf(
            line.copy(price = -1),
            line.copy(quantity = 0),
            line.copy(quantity = -1),
            line.copy(normalPrice = 0),
            line.copy(price = MAX_PRICE + 1),
            line.copy(normalPrice = MAX_PRICE + 1)
        ).forEach { bad ->
            refused { visits.saveBill(id, listOf(CONSULTATION.toItem(), bad)) }
        }

        assertEquals(listOf(current), billing.listInvoices())
    }

    @Test
    fun `a total too large to be exact is refused and the current bill is kept`() {
        val (id, billId) = billed()
        val current = billing.getInvoice(billId)
        val huge = GROOMING.toItem(Int.MAX_VALUE).copy(price = MAX_PRICE)

        assertFailsWith<ArithmeticException> { visits.saveBill(id, List(5) { huge }) }

        assertEquals(listOf(current), billing.listInvoices())
    }

    @Test
    fun `a new bill is in the clinic's currency`() {
        currency = Currency.USD
        val bill = visits.saveBill(toPay(), listOf(CONSULTATION.toItem()))

        assertEquals(Money(100_000, Currency.USD), bill.total())
    }

    @Test
    fun `a bill in another currency can be kept but not changed`() {
        val (id, billId) = billed()
        val current = billing.getInvoice(billId)
        currency = Currency.USD

        assertEquals(current, visits.saveBill(id, current.items))
        refused { visits.saveBill(id, listOf(GROOMING.toItem())) }

        assertEquals(listOf(current), billing.listInvoices())
    }

    @Test
    fun `an empty bill leaves the current one alone`() {
        val (id, billId) = billed()

        refused { visits.saveBill(id, emptyList()) }

        assertEquals(PaymentStatus.UNPAID, billing.getInvoice(billId).paymentStatus)
    }

    @Test
    fun `a paid bill cannot be replaced or hidden`() {
        val (id, billId) = billed()
        billing.markAsPaid(billId, CASH)

        refused { visits.saveBill(id, listOf(GROOMING.toItem())) }
        refused { visits.saveBill(id, listOf(CONSULTATION.toItem())) }
        refused { visits.closeWithoutCharge(id) }
        refused { visits.cancel(id) }

        assertEquals(billId, billing.listInvoices().single().id)
        assertEquals(AppointmentStatus.AWAITING_PAYMENT, status(id))
    }

    @Test
    fun `paying finishes the visit`() {
        val (id, billId) = billed()
        clock.set("2026-12-24T12:00")

        val done = visits.pay(id, CASH)

        assertEquals(AppointmentStatus.COMPLETED, done.status)
        assertEquals(LocalDateTime.parse("2026-12-24T12:00"), done.closedAt)
        assertEquals(PaymentStatus.PAID, billing.getInvoice(billId).paymentStatus)
    }

    @Test
    fun `paying twice records one payment`() {
        val (id, billId) = billed()
        visits.pay(id, CASH)
        assertFailsWith<InvalidClinicOperationException> { visits.pay(id, CASH) }
        assertEquals(1, paidEntries(billId))
    }

    @Test
    fun `paying finishes a visit whose bill was already marked paid`() {
        val (id, billId) = billed()
        billing.markAsPaid(billId, CASH)              // app closed before the visit was finished
        assertEquals(AppointmentStatus.COMPLETED, visits.pay(id, CASH).status)
        assertEquals(1, paidEntries(billId))
    }

    @Test
    fun `finish after a crash keeps the method already saved`() {
        val (id, billId) = billed()
        val paid = billing.markAsPaid(billId, QRIS)      // app closed before the visit was finished
        clock.set("2026-12-24T12:00")

        val done = visits.finish(id)

        assertEquals(AppointmentStatus.COMPLETED, done.status)
        assertEquals(LocalDateTime.parse("2026-12-24T12:00"), done.closedAt)
        assertEquals(paid, billing.getInvoice(billId))
        assertEquals(1, paidEntries(billId))
    }

    @Test
    fun `finish refuses an unpaid bill`() {
        val (id, billId) = billed()

        refused { visits.finish(id) }

        assertEquals(AppointmentStatus.AWAITING_PAYMENT, status(id))
        assertEquals(PaymentStatus.UNPAID, billing.getInvoice(billId).paymentStatus)
        refused { visits.finish(toPay()) }
    }

    @Test
    fun `pay without a bill is refused`() {
        val id = toPay()
        refused { visits.pay(id, CASH) }
        assertEquals(AppointmentStatus.AWAITING_PAYMENT, status(id))
    }

    @Test
    fun `paying is refused before payment is due`() {
        val id = waiting()
        refused { visits.pay(id, CASH) }
    }

    @Test
    fun `closing without charge finishes a waiting visit`() {
        val done = visits.closeWithoutCharge(waiting())

        assertEquals(AppointmentStatus.COMPLETED, done.status)
        assertEquals(clock.now(), done.closedAt)
    }

    @Test
    fun `closing without charge voids the unpaid bill`() {
        val (id, billId) = billed()

        visits.closeWithoutCharge(id)

        assertEquals(PaymentStatus.VOIDED, billing.getInvoice(billId).paymentStatus)
        assertNull(visits.get(id).bill)
        assertEquals(AppointmentStatus.COMPLETED, status(id))
    }

    @Test
    fun `a booked visit cannot be closed without charge`() {
        val id = booked()
        refused { visits.closeWithoutCharge(id) }
    }

    @Test
    fun `undoing a payment reopens the visit and keeps the reason`() {
        val (id, billId) = paid()

        val reopened = visits.undoClose(id, "  Salah tagihan ")

        assertEquals(AppointmentStatus.AWAITING_PAYMENT, reopened.status)
        assertNull(reopened.closedAt)
        assertEquals("Salah tagihan", reopened.lastChangeReason)
        assertEquals(PaymentStatus.UNPAID, visits.get(id).bill!!.paymentStatus)
        val entry = billing.listStatusHistory(billId).last()
        assertEquals(PaymentStatus.PAID, entry.fromStatus)
        assertEquals(PaymentStatus.UNPAID, entry.toStatus)
        assertEquals("Salah tagihan", entry.reason)
    }

    @Test
    fun `undoing a close without charge only changes the visit`() {
        val (id, billId) = billed()
        visits.closeWithoutCharge(id)

        val reopened = visits.undoClose(id, "Harus bayar")

        assertEquals(AppointmentStatus.AWAITING_PAYMENT, reopened.status)
        assertNull(reopened.closedAt)
        assertEquals("Harus bayar", reopened.lastChangeReason)
        assertEquals(PaymentStatus.VOIDED, billing.getInvoice(billId).paymentStatus)
        assertNull(visits.get(id).bill)
    }

    @Test
    fun `payment can be undone on the same day only`() {
        val (id, _) = billed()
        visits.pay(id, CASH); clock.set("2026-12-24T23:59"); assertTrue(visits.canUndoClose(id))
        clock.set("2026-12-25T00:00"); assertFalse(visits.canUndoClose(id))
        assertFailsWith<InvalidClinicOperationException> { visits.undoClose(id, "Salah tagihan") }
        assertNotNull(visits.get(id).appointment.closedAt)
    }

    @Test
    fun `undone payment leaves money received`() {
        val (id, _) = paid()
        assertEquals(Money(100_000, Currency.IDR), reportService.generateOverview().paidRevenue)

        visits.undoClose(id, "Salah tagihan")

        assertEquals(Money(0, Currency.IDR), reportService.generateOverview().paidRevenue)
    }

    @Test
    fun `billing only undoes a paid invoice`() {
        val (_, billId) = billed()
        refused { billing.undoPayment(billId, "Salah tagihan") }
    }

    @Test
    fun `undo needs a reason`() {
        val (id, billId) = paid()
        assertFailsWith<IllegalArgumentException> { visits.undoClose(id, "  ") }
        assertEquals(PaymentStatus.PAID, billing.getInvoice(billId).paymentStatus)
        assertEquals(AppointmentStatus.COMPLETED, status(id))
    }

    @Test
    fun `only a closed visit can be undone`() {
        val id = toPay()
        assertFalse(visits.canUndoClose(id))
        refused { visits.undoClose(id, "Salah tagihan") }
    }

    @Test
    fun `old completed appointment without closedAt cannot be undone`() {
        val id = booked()
        appointments.completeAppointment(id)

        assertFalse(visits.canUndoClose(id))
        refused { visits.undoClose(id, "Salah tagihan") }
    }

    @Test
    fun `booked, waiting and unpaid visits can be cancelled`() {
        val (unpaid, billId) = billed()

        listOf(booked(), waiting(), unpaid).forEach {
            assertEquals(AppointmentStatus.CANCELLED, visits.cancel(it).status)
        }

        assertEquals(PaymentStatus.VOIDED, billing.getInvoice(billId).paymentStatus)
    }

    @Test
    fun `finished and cancelled visits cannot be cancelled`() {
        val (done, _) = paid()
        refused { visits.cancel(done) }
        val gone = cancelled()
        refused { visits.cancel(gone) }
    }

    @Test
    fun `known vets come from visits and notes without repeats`() {
        booked(vet = "drh. Sari")
        booked(vet = "DRH. SARI")
        booked()
        visits.saveNotes(waiting(), "Flu", "Rest", "", "drh. Budi")

        assertEquals(listOf("drh. Budi", "drh. Sari"), visits.knownVets())
    }

    private class SettableClock(start: String) : Clock() {
        private var instant = Instant.EPOCH

        init {
            set(start)
        }

        fun set(time: String) {
            instant = LocalDateTime.parse(time).toInstant(ZoneOffset.UTC)
        }

        fun now(): LocalDateTime = LocalDateTime.ofInstant(instant, ZoneOffset.UTC)

        override fun instant(): Instant = instant

        override fun getZone(): ZoneId = ZoneOffset.UTC

        override fun withZone(zone: ZoneId): Clock = this
    }

    /** The app closed after the bill was paid and before the visit was finished. */
    private fun paidButOpen(): Pair<String, String> = billed().also { billing.markAsPaid(it.second, QRIS) }

    @Test
    fun `a payment from an earlier day stays, though the visit was finished today`() {
        val (id, billId) = paidButOpen()
        clock.set("2026-12-25T08:00")
        visits.finish(id)

        assertFalse(visits.canUndoClose(id))
        refused { visits.undoClose(id, "Salah tagihan") }
        assertEquals(PaymentStatus.PAID, billing.getInvoice(billId).paymentStatus)
        assertEquals(AppointmentStatus.COMPLETED, status(id))
    }

    @Test
    fun `a payment from today can be undone when the visit was finished later that day`() {
        val (id, billId) = paidButOpen()
        clock.set("2026-12-24T17:00")
        visits.finish(id)

        assertTrue(visits.canUndoClose(id))
        visits.undoClose(id, "Salah tagihan")
        assertEquals(PaymentStatus.UNPAID, billing.getInvoice(billId).paymentStatus)
    }

    @Test
    fun `a payment without a recorded time cannot be undone`() {
        val (id, billId) = paidButOpen()
        invoiceRepository.save(billing.getInvoice(billId).copy(paidAt = null))
        visits.finish(id)

        assertFalse(visits.canUndoClose(id))
        refused { visits.undoClose(id, "Salah tagihan") }
    }
}
