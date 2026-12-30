package darcy.veterinary.application

import darcy.veterinary.domain.exception.EntityNotFoundException
import darcy.veterinary.domain.model.Appointment
import darcy.veterinary.domain.model.AppointmentStatus
import darcy.veterinary.domain.model.Invoice
import darcy.veterinary.domain.model.Money
import darcy.veterinary.domain.model.Owner
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.PaymentStatus
import darcy.veterinary.domain.model.Pet
import java.time.LocalDate
import java.time.LocalDateTime

class VisitBoardFacade(
    private val ownerService: OwnerService,
    private val patientService: PatientService,
    private val appointmentService: AppointmentService,
    private val billingService: BillingService
) {
    /** Visits of [date]. Unfinished visits from before [today] are added only when [date] is [today]. */
    fun board(date: LocalDate, today: LocalDate): VisitBoard {
        // Only what is shown is read, so that the board stays quick however many years of visits there are, and a
        // record that can't be read keeps no other day from showing.
        val unfinishedEarlier =
            if (date == today) appointmentService.listAppointmentsBefore(today, UNFINISHED).sortedBy { it.scheduledAt }
            else emptyList()
        val ofDate = appointmentService.listAppointmentsOn(date).sortedBy { it.scheduledAt }
        val shown = unfinishedEarlier + ofDate

        val pets = patientService.listPetsByIds(shown.map { it.petId }).associateBy { it.id }
        val owners = ownerService.listOwnersByIds(pets.values.map { it.ownerId }).associateBy { it.id }
        // A visit's current bill is the newest one that isn't voided, so a later one takes the place of an earlier one.
        val bills = billingService.listInvoicesByAppointments(shown.map { it.id })
            .filter { it.paymentStatus != PaymentStatus.VOIDED }
            .associateBy { it.appointmentId }

        fun Appointment.row(): VisitRow {
            val pet = pets[petId] ?: throw EntityNotFoundException("Pet with ID $petId was not found.")
            val owner = owners[pet.ownerId]
                ?: throw EntityNotFoundException("Owner with ID ${pet.ownerId} was not found.")
            return toRow(pet, owner, bills[id])
        }
        return VisitBoard(unfinishedEarlier.map { it.row() }, ofDate.map { it.row() })
    }

    private fun Appointment.toRow(pet: Pet, owner: Owner, bill: Invoice?): VisitRow =
        VisitRow(
            visitId = id,
            at = scheduledAt,
            status = status,
            petName = pet.name,
            species = pet.species,
            ownerName = owner.fullName,
            breed = pet.breed,
            reason = reason,
            arrivedAt = arrivedAt,
            payLater = payLater,
            amount = bill?.total(),
            isPaid = bill?.paymentStatus == PaymentStatus.PAID,
            paymentMethod = bill?.paymentMethod,
            allergies = pet.allergies,
            conditions = pet.medicalConditions
        )

    private companion object {
        val UNFINISHED = setOf(
            AppointmentStatus.SCHEDULED,
            AppointmentStatus.WAITING,
            AppointmentStatus.AWAITING_PAYMENT
        )
    }
}

data class VisitBoard(
    val unfinishedEarlier: List<VisitRow>,
    val visits: List<VisitRow>
)

data class VisitRow(
    val visitId: String,
    val at: LocalDateTime,
    val status: AppointmentStatus,
    val petName: String,
    val species: String,
    val ownerName: String,
    val breed: String?,
    val reason: String,
    val arrivedAt: LocalDateTime?,
    val payLater: Boolean,
    /** The total of the visit's open or paid bill. Null without one. */
    val amount: Money?,
    /** How that bill was paid. Null while it isn't, and when it was not recorded. */
    val paymentMethod: PaymentMethod?,
    /** As typed. */
    val allergies: List<String>,
    val conditions: List<String>,
    /** Whether that bill is paid, which a visit can be before it is finished. */
    val isPaid: Boolean = false
)
