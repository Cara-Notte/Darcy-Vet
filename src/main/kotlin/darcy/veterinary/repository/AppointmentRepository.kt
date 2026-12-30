package darcy.veterinary.repository

import darcy.veterinary.domain.model.Appointment
import darcy.veterinary.domain.model.AppointmentStatus
import java.time.LocalDate

interface AppointmentRepository {
    fun save(appointment: Appointment): Appointment
    fun findById(id: String): Appointment?
    fun findAll(): List<Appointment>
    fun findByPetId(petId: String): List<Appointment>

    /** The visits booked for [day], in the order they were made. No other visit is read. */
    fun findByDay(day: LocalDate): List<Appointment>

    /** The visits booked for before [day] that have one of [statuses], in the order they were made. */
    fun findBefore(day: LocalDate, statuses: Set<AppointmentStatus>): List<Appointment>
}
