package darcy.veterinary.application

import darcy.veterinary.domain.exception.InvalidClinicOperationException
import darcy.veterinary.domain.model.Appointment
import darcy.veterinary.domain.model.AppointmentStatus
import darcy.veterinary.domain.model.AppointmentStatus.AWAITING_PAYMENT
import darcy.veterinary.domain.model.AppointmentStatus.CANCELLED
import darcy.veterinary.domain.model.AppointmentStatus.COMPLETED
import darcy.veterinary.domain.model.AppointmentStatus.SCHEDULED
import darcy.veterinary.domain.model.AppointmentStatus.WAITING
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.Invoice
import darcy.veterinary.domain.model.InvoiceItem
import darcy.veterinary.domain.model.MedicalRecord
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.PaymentStatus
import darcy.veterinary.domain.model.VisitType
import darcy.veterinary.domain.model.sameLinesAs
import darcy.veterinary.repository.AppointmentRepository
import java.time.Clock
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/** A visit with its notes and its current bill: the newest one that isn't voided. */
data class Visit(val appointment: Appointment, val record: MedicalRecord?, val bill: Invoice?)

/**
 * Every rule for moving a visit from booking to payment.
 *
 * Changes that touch both a bill and a visit are not atomic, so each is ordered
 * to leave a state the same screens can finish if the app closes halfway.
 */
class VisitService(
    private val appointmentRepository: AppointmentRepository,
    private val appointmentService: AppointmentService,
    private val recordService: MedicalRecordService,
    private val billingService: BillingService,
    /** The clinic's currency, which new bills are made in. */
    private val currency: () -> Currency,
    private val clock: Clock = Clock.systemDefaultZone()
) {
    fun get(visitId: String): Visit {
        val appointment = appointmentService.getAppointment(visitId)
        return Visit(appointment, recordOf(appointment), billOf(appointment))
    }

    fun book(petId: String, at: LocalDateTime, reason: String, type: VisitType, vet: String?): Appointment =
        appointmentService.scheduleAppointment(petId, at, reason, type, vet)

    /** One save, so a failure can't leave a booking nobody made. */
    fun startNow(petId: String, reason: String, type: VisitType, vet: String?): Appointment {
        val now = now()
        // Booked times are whole minutes, so walk-ins are too and the two can be compared.
        return appointmentService.scheduleAppointment(
            petId, now.truncatedTo(ChronoUnit.MINUTES), reason, type, vet,
            status = WAITING, arrivedAt = now.truncatedTo(ChronoUnit.SECONDS)
        )
    }

    fun reschedule(visitId: String, at: LocalDateTime): Appointment =
        save(require(visitId, SCHEDULED).copy(scheduledAt = at))

    fun hasOtherVisitAt(at: LocalDateTime, exceptVisitId: String? = null): Boolean =
        appointmentService.listAppointments().any {
            it.id != exceptVisitId && it.status != CANCELLED && it.scheduledAt == at
        }

    /** Someone who arrives before their booked day is moved to now, so they are on today's list. */
    fun markArrived(visitId: String): Appointment {
        val booking = require(visitId, SCHEDULED)
        val now = now()
        val early = booking.scheduledAt.toLocalDate() > now.toLocalDate()
        return save(
            booking.copy(
                status = WAITING,
                arrivedAt = now.truncatedTo(ChronoUnit.SECONDS),
                scheduledAt = if (early) now.truncatedTo(ChronoUnit.MINUTES) else booking.scheduledAt
            )
        )
    }

    /** On notes that exist already, null [vet] keeps the name and a blank one clears it. */
    fun saveNotes(visitId: String, diagnosis: String, treatment: String, notes: String, vet: String?): MedicalRecord {
        val appointment = require(visitId, WAITING, AWAITING_PAYMENT, COMPLETED)
        val existing = recordOf(appointment)
        val record = if (existing != null) {
            recordService.updateRecord(existing.id, diagnosis, treatment, notes, vet)
        } else {
            recordService.createRecord(
                petId = appointment.petId,
                diagnosis = diagnosis,
                treatment = treatment,
                notes = notes,
                appointmentId = appointment.id,
                recordedAt = if (appointment.status == WAITING) now() else appointment.scheduledAt,
                veterinarianName = vet
            )
        }
        if (appointment.status == WAITING) save(appointment.copy(status = AWAITING_PAYMENT))
        return record
    }

    fun skipNotes(visitId: String): Appointment = save(require(visitId, WAITING).copy(status = AWAITING_PAYMENT))

    fun saveBill(visitId: String, items: List<InvoiceItem>): Invoice {
        val appointment = require(visitId, AWAITING_PAYMENT)
        val billCurrency = currency()
        // Checked before voiding, so a refused bill doesn't cost the visit its current one.
        billingService.checkItems(items, billCurrency)

        val current = unpaidBillOf(appointment)
        if (current != null) {
            if (current.items.sameLinesAs(items)) return current
            // Its saved prices would be read as amounts in the other currency.
            if (current.currency != billCurrency) {
                throw InvalidClinicOperationException("A ${current.currency} bill cannot be changed in $billCurrency.")
            }
            // Void before creating, so a crash can't leave two unpaid bills.
            billingService.voidInvoice(current.id)
        }
        return billingService.createInvoice(appointment.petId, items, now(), appointment.id, billCurrency)
    }

    /** For a customer who leaves before paying. The visit stays to be paid. */
    fun markPayLater(visitId: String): Appointment = save(require(visitId, AWAITING_PAYMENT).copy(payLater = true))

    fun pay(visitId: String, method: PaymentMethod): Appointment {
        val appointment = require(visitId, AWAITING_PAYMENT)
        val bill = billOf(appointment)
            ?: throw InvalidClinicOperationException("A visit needs a bill before it can be paid.")
        billingService.markAsPaid(bill.id, method)
        return close(appointment)
    }

    /** For a bill that is paid while its visit is still open: the app closed between the two. */
    fun finish(visitId: String): Appointment {
        val appointment = require(visitId, AWAITING_PAYMENT)
        if (billOf(appointment)?.paymentStatus != PaymentStatus.PAID) {
            throw InvalidClinicOperationException("Only a visit whose bill is paid can be finished.")
        }
        return close(appointment)
    }

    fun closeWithoutCharge(visitId: String): Appointment {
        val appointment = require(visitId, WAITING, AWAITING_PAYMENT)
        voidUnpaidBill(appointment)
        return close(appointment)
    }

    fun canUndoClose(visitId: String): Boolean = isUndoable(appointmentService.getAppointment(visitId))

    fun undoClose(visitId: String, reason: String): Appointment {
        require(reason.isNotBlank()) { "Undo reason cannot be blank." }
        val appointment = appointmentService.getAppointment(visitId)
        if (!isUndoable(appointment)) {
            throw InvalidClinicOperationException(
                "A visit can only be reopened on the day it was closed, and on the day it was paid."
            )
        }
        val bill = billOf(appointment)

        // The visit goes first: if the app closes here, finish() can still finish it on any day. The payment then
        // stays, and can only be undone again on the day it was made.
        val reopened = save(
            appointment.copy(
                status = AWAITING_PAYMENT, closedAt = null, lastChangeReason = reason.trim(), payLater = false
            )
        )
        if (bill?.paymentStatus == PaymentStatus.PAID) billingService.undoPayment(bill.id, reason)
        return reopened
    }

    fun cancel(visitId: String): Appointment {
        val appointment = require(visitId, SCHEDULED, WAITING, AWAITING_PAYMENT)
        voidUnpaidBill(appointment)
        return save(appointment.copy(status = CANCELLED, payLater = false))
    }

    fun knownVets(): List<String> {
        val names = appointmentService.listAppointments().map { it.veterinarianName } +
            recordService.listRecords().map { it.veterinarianName }
        return names.filterNotNull()
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
            .sortedWith(String.CASE_INSENSITIVE_ORDER)
    }

    private fun require(visitId: String, vararg allowed: AppointmentStatus): Appointment {
        val appointment = appointmentService.getAppointment(visitId)
        if (appointment.status !in allowed) {
            throw InvalidClinicOperationException("This action is not allowed for a ${appointment.status} visit.")
        }
        return appointment
    }

    private fun recordOf(appointment: Appointment): MedicalRecord? =
        recordService.listRecordsByPet(appointment.petId).lastOrNull { it.appointmentId == appointment.id }

    private fun billOf(appointment: Appointment): Invoice? =
        billingService.listInvoicesByPet(appointment.petId)
            .lastOrNull { it.appointmentId == appointment.id && it.paymentStatus != PaymentStatus.VOIDED }

    /** The current bill, refusing when it is paid so that recorded money is never replaced or hidden. */
    private fun unpaidBillOf(appointment: Appointment): Invoice? {
        val bill = billOf(appointment)
        if (bill?.paymentStatus == PaymentStatus.PAID) {
            throw InvalidClinicOperationException("This visit's bill is already paid.")
        }
        return bill
    }

    private fun voidUnpaidBill(appointment: Appointment) {
        unpaidBillOf(appointment)?.let { billingService.voidInvoice(it.id) }
    }

    /** A paid visit can be finished on a later day than it was paid, when that day's money is already counted. */
    private fun isUndoable(appointment: Appointment): Boolean {
        val today = now().toLocalDate()
        if (appointment.status != COMPLETED || appointment.closedAt?.toLocalDate() != today) return false
        val bill = billOf(appointment)
        return bill?.paymentStatus != PaymentStatus.PAID || bill.paidAt?.toLocalDate() == today
    }

    private fun close(appointment: Appointment): Appointment =
        save(appointment.copy(status = COMPLETED, closedAt = now(), payLater = false))

    private fun save(appointment: Appointment): Appointment = appointmentRepository.save(appointment)

    private fun now(): LocalDateTime = LocalDateTime.now(clock)
}
