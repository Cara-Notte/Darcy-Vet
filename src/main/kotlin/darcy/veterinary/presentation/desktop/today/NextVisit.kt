package darcy.veterinary.presentation.desktop.today

import darcy.veterinary.application.VisitBoard
import darcy.veterinary.application.VisitRow
import darcy.veterinary.domain.model.AppointmentStatus
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime

/** A booking this many minutes late still counts as next. After that it only keeps its row. */
private const val LATEST_MINUTES = 30L

/**
 * The visit to help next, or null: who has waited longest, then the oldest that came to paying, then the next
 * booking. Only who is expected on the day of [now], or came on it, counts.
 */
fun nextVisit(board: VisitBoard, now: LocalDateTime): VisitRow? {
    val today = now.toLocalDate()
    val visits = (board.unfinishedEarlier + board.visits).sortedBy { it.at }
    return waitingToday(board, today).firstOrNull()
        // After "Bayar nanti" the customer has left.
        ?: visits.firstOrNull { it.status == AppointmentStatus.AWAITING_PAYMENT && !it.payLater && it.cameOn(today) }
        ?: visits.firstOrNull {
            it.status == AppointmentStatus.SCHEDULED && it.at.toLocalDate() == today &&
                Duration.between(it.at, now).toMinutes() <= LATEST_MINUTES
        }
}

/**
 * Who is here and waiting on [today], the one who has waited longest first. A visit counts from its saved arrival,
 * which must be of today, or without one from its booked time, which then must be. One that was left waiting on an
 * earlier day is not here any more.
 */
internal fun waitingToday(board: VisitBoard, today: LocalDate): List<VisitRow> =
    (board.unfinishedEarlier + board.visits)
        .filter { it.status == AppointmentStatus.WAITING && it.cameOn(today) }
        .sortedBy { it.waitingSince }

private val VisitRow.waitingSince get() = arrivedAt ?: at

private fun VisitRow.cameOn(day: LocalDate) = waitingSince.toLocalDate() == day
