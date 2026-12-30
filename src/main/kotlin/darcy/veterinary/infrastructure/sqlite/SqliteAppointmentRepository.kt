package darcy.veterinary.infrastructure.sqlite

import darcy.veterinary.domain.model.Appointment
import darcy.veterinary.domain.model.AppointmentStatus
import darcy.veterinary.domain.model.VisitType
import darcy.veterinary.infrastructure.database.DatabaseConnectionFactory
import darcy.veterinary.repository.AppointmentRepository
import java.sql.ResultSet
import java.sql.SQLException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

class SqliteAppointmentRepository(
    private val connectionFactory: DatabaseConnectionFactory
) : AppointmentRepository {
    override fun save(appointment: Appointment): Appointment {
        val now = Instant.now().toString()

        try {
            connectionFactory.openConnection().use { connection ->
                connection.prepareStatement(SAVE_SQL).use { statement ->
                    statement.setString(1, appointment.id)
                    statement.setString(2, appointment.petId)
                    statement.setString(3, appointment.scheduledAt.toString())
                    statement.setString(4, appointment.reason)
                    statement.setString(5, appointment.status.name)
                    statement.setString(6, appointment.visitType.name)
                    statement.setString(7, appointment.veterinarianName)
                    statement.setString(8, appointment.closedAt?.toString())
                    statement.setString(9, appointment.lastChangeReason)
                    statement.setString(10, appointment.arrivedAt?.toString())
                    statement.setBoolean(11, appointment.payLater)
                    statement.setString(12, now)
                    statement.setString(13, now)
                    statement.setString(14, appointment.petId)
                    statement.setString(15, appointment.scheduledAt.toString())
                    statement.setString(16, appointment.reason)
                    statement.setString(17, appointment.status.name)
                    statement.setString(18, appointment.visitType.name)
                    statement.setString(19, appointment.veterinarianName)
                    statement.setString(20, appointment.closedAt?.toString())
                    statement.setString(21, appointment.lastChangeReason)
                    statement.setString(22, appointment.arrivedAt?.toString())
                    statement.setBoolean(23, appointment.payLater)
                    statement.setString(24, now)
                    statement.executeUpdate()
                }
            }
        } catch (error: SQLException) {
            throw IllegalStateException("Failed to save appointment ${appointment.id}.", error)
        }

        return appointment
    }

    override fun findById(id: String): Appointment? =
        connectionFactory.openConnection().use { connection ->
            connection.prepareStatement(FIND_BY_ID_SQL).use { statement ->
                statement.setString(1, id)
                statement.executeQuery().use { result ->
                    if (result.next()) result.toAppointment() else null
                }
            }
        }

    override fun findAll(): List<Appointment> =
        connectionFactory.openConnection().use { connection ->
            connection.prepareStatement(FIND_ALL_SQL).use { statement ->
                statement.executeQuery().use { result ->
                    result.toAppointmentList()
                }
            }
        }

    override fun findByPetId(petId: String): List<Appointment> =
        connectionFactory.openConnection().use { connection ->
            connection.prepareStatement(FIND_BY_PET_ID_SQL).use { statement ->
                statement.setString(1, petId)
                statement.executeQuery().use { result ->
                    result.toAppointmentList()
                }
            }
        }

    // A stored time begins with its day, so the times of a day are those from that text up to the next day's.
    override fun findByDay(day: LocalDate): List<Appointment> =
        find(FIND_BY_DAY_SQL, listOf(day.toString(), day.plusDays(1).toString()))

    override fun findBefore(day: LocalDate, statuses: Set<AppointmentStatus>): List<Appointment> {
        if (statuses.isEmpty()) return emptyList()
        val sql = FIND_BEFORE_SQL.replace("(?)", "(${statuses.joinToString { "?" }})")
        return find(sql, listOf(day.toString()) + statuses.map { it.name })
    }

    private fun find(sql: String, values: List<String>): List<Appointment> =
        connectionFactory.openConnection().use { connection ->
            connection.prepareStatement(sql).use { statement ->
                values.forEachIndexed { index, value -> statement.setString(index + 1, value) }
                statement.executeQuery().use { result ->
                    result.toAppointmentList()
                }
            }
        }

    private fun ResultSet.toAppointment(): Appointment = Appointment(
        id = getString("id"),
        petId = getString("pet_id"),
        scheduledAt = LocalDateTime.parse(getString("scheduled_at")),
        reason = getString("reason"),
        status = AppointmentStatus.valueOf(getString("status")),
        visitType = VisitType.valueOf(getString("visit_type")),
        veterinarianName = getString("veterinarian_name"),
        closedAt = getString("closed_at")?.let(LocalDateTime::parse),
        lastChangeReason = getString("last_change_reason"),
        arrivedAt = getString("arrived_at")?.let(LocalDateTime::parse),
        payLater = getBoolean("pay_later")
    )

    private fun ResultSet.toAppointmentList(): List<Appointment> = buildList {
        while (next()) {
            add(toAppointment())
        }
    }

    private companion object {
        private const val SAVE_SQL = """
            INSERT INTO appointments (id, pet_id, scheduled_at, reason, status, visit_type, veterinarian_name, closed_at, last_change_reason, arrived_at, pay_later, created_at, updated_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(id) DO UPDATE SET
                pet_id = ?,
                scheduled_at = ?,
                reason = ?,
                status = ?,
                visit_type = ?,
                veterinarian_name = ?,
                closed_at = ?,
                last_change_reason = ?,
                arrived_at = ?,
                pay_later = ?,
                updated_at = ?
        """

        private const val FIND_BY_ID_SQL = """
            SELECT id, pet_id, scheduled_at, reason, status, visit_type, veterinarian_name, closed_at, last_change_reason, arrived_at, pay_later
            FROM appointments
            WHERE id = ?
        """

        private const val FIND_ALL_SQL = """
            SELECT id, pet_id, scheduled_at, reason, status, visit_type, veterinarian_name, closed_at, last_change_reason, arrived_at, pay_later
            FROM appointments
            ORDER BY rowid
        """

        private const val FIND_BY_PET_ID_SQL = """
            SELECT id, pet_id, scheduled_at, reason, status, visit_type, veterinarian_name, closed_at, last_change_reason, arrived_at, pay_later
            FROM appointments
            WHERE pet_id = ?
            ORDER BY rowid
        """

        private const val FIND_BY_DAY_SQL = """
            SELECT id, pet_id, scheduled_at, reason, status, visit_type, veterinarian_name, closed_at, last_change_reason, arrived_at, pay_later
            FROM appointments
            WHERE scheduled_at >= ? AND scheduled_at < ?
            ORDER BY rowid
        """

        private const val FIND_BEFORE_SQL = """
            SELECT id, pet_id, scheduled_at, reason, status, visit_type, veterinarian_name, closed_at, last_change_reason, arrived_at, pay_later
            FROM appointments
            WHERE scheduled_at < ? AND status IN (?)
            ORDER BY rowid
        """
    }
}
