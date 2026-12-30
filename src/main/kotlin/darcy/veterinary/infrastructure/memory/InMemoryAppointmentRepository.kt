package darcy.veterinary.infrastructure.memory

import darcy.veterinary.domain.model.Appointment
import darcy.veterinary.domain.model.AppointmentStatus
import darcy.veterinary.repository.AppointmentRepository
import java.time.LocalDate

class InMemoryAppointmentRepository : AppointmentRepository {
    private val appointments = linkedMapOf<String, Appointment>()

    override fun save(appointment: Appointment): Appointment {
        appointments[appointment.id] = appointment
        return appointment
    }

    override fun findById(id: String): Appointment? = appointments[id]

    override fun findAll(): List<Appointment> = appointments.values.toList()

    override fun findByPetId(petId: String): List<Appointment> = appointments.values.filter { it.petId == petId }

    override fun findByDay(day: LocalDate): List<Appointment> =
        appointments.values.filter { it.scheduledAt.toLocalDate() == day }

    override fun findBefore(day: LocalDate, statuses: Set<AppointmentStatus>): List<Appointment> =
        appointments.values.filter { it.scheduledAt.toLocalDate() < day && it.status in statuses }
}
