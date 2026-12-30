package darcy.veterinary.domain.model

import java.time.LocalDateTime

data class Appointment(
    val id: String,
    val petId: String,
    val scheduledAt: LocalDateTime,
    val reason: String,
    val status: AppointmentStatus = AppointmentStatus.SCHEDULED,
    val visitType: VisitType = VisitType.GENERAL,
    val veterinarianName: String? = null,
    val closedAt: LocalDateTime? = null,
    val lastChangeReason: String? = null,
    /** When "Datang" was pressed, or a walk-in was taken in. Null for visits from before this was saved. */
    val arrivedAt: LocalDateTime? = null,
    /** "Bayar nanti" was chosen: the customer has left, and the visit is still to be paid. */
    val payLater: Boolean = false
)
