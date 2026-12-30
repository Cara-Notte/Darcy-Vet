package darcy.veterinary.presentation.desktop.today

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import darcy.veterinary.application.ClinicReportService
import darcy.veterinary.application.VisitBoard
import darcy.veterinary.application.VisitBoardFacade
import darcy.veterinary.application.VisitRow
import darcy.veterinary.application.VisitService
import darcy.veterinary.domain.model.AppointmentStatus
import darcy.veterinary.domain.model.Money
import darcy.veterinary.infrastructure.diagnostics.Errors
import darcy.veterinary.presentation.desktop.shell.PageFacts
import darcy.veterinary.presentation.desktop.text.UiMessage
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime

/** The visits of one day. It shows today, and follows the clock, until another day is chosen. */
class TodayViewModel(
    private val boardFacade: VisitBoardFacade,
    private val visits: VisitService,
    private val reports: ClinicReportService,
    private val clock: Clock = Clock.systemDefaultZone()
) {
    /** The day the user picked, or null while the screen follows today. */
    private var chosen: LocalDate? = null

    var today: LocalDate by mutableStateOf(LocalDate.now(clock))
        private set

    var date: LocalDate by mutableStateOf(today)
        private set

    var board: VisitBoard by mutableStateOf(NO_VISITS)
        private set

    /** When [board] was last read, so that what counts minutes moves on with it. */
    private var readAt: LocalDateTime by mutableStateOf(LocalDateTime.now(clock))

    /** The visit on top, which is not among [earlier] or [rows]. Null on another day than today. */
    val next: VisitRow? get() = if (date == today) nextVisit(board, readAt) else null

    /** Visits left unfinished on earlier days. */
    val earlier: List<VisitRow> get() = board.unfinishedEarlier.withoutNext()

    /** The day's other visits: unfinished ones by time, then finished and cancelled ones by time. */
    val rows: List<VisitRow>
        get() = board.visits.withoutNext().partition { it.status !in DONE }.let { it.first + it.second }

    private fun List<VisitRow>.withoutNext(): List<VisitRow> {
        val onTop = next?.visitId
        return filter { it.visitId != onTop }
    }

    /** False until the board is read, and when it can't be: then nothing is known about the day. */
    val isEmptyDay: Boolean
        get() = isRead && message != UiMessage.LOAD_FAILED && board.unfinishedEarlier.isEmpty() && board.visits.isEmpty()

    private var isRead: Boolean by mutableStateOf(false)

    /** The money of today. Null on another day, and when it can't be read. */
    var receivedToday: Money? by mutableStateOf(null)
        private set

    /** How often "Datang" was pressed, whether or not it worked. A press can move things under the mouse. */
    var arrivals: Int by mutableIntStateOf(0)
        private set

    /** Whether the board is as it is because "Datang" was just pressed, and not by itself or for another day. */
    var justArrived: Boolean by mutableStateOf(false)
        private set

    var message: UiMessage? by mutableStateOf(null)
        private set

    /** For the Pomeranian. Null on another day, and while something went wrong. */
    val facts: PageFacts.Today?
        get() {
            if (date != today || message != null) return null
            val visits = board.unfinishedEarlier + board.visits
            val longest = waitingToday(board, today).firstOrNull()
            return PageFacts.Today(
                waiting = longest?.petName,
                waitingMinutes = longest?.arrivedAt?.let { Duration.between(it, readAt).toMinutes() },
                open = visits.count { it.status !in DONE },
                finished = visits.count { it.status == AppointmentStatus.COMPLETED }
            )
        }

    fun refresh() = read(justArrived = false)

    private fun read(justArrived: Boolean) {
        this.justArrived = justArrived
        readAt = LocalDateTime.now(clock)
        today = readAt.toLocalDate()
        // A chosen day that has arrived is today's list again, and moves on with the clock.
        if (chosen == today) chosen = null
        date = chosen ?: today
        try {
            board = boardFacade.board(date, today)
            // An error from an action stays: this also runs every minute, unasked.
            if (message == UiMessage.LOAD_FAILED) message = null
        } catch (error: Exception) {
            Errors.note(error)
            // Emptied, so that another day's rows are never shown under this date.
            board = NO_VISITS
            message = UiMessage.LOAD_FAILED
        }
        isRead = true
        receivedToday = if (date == today) readReceived() else null
    }

    private fun readReceived(): Money? = try {
        reports.receivedOn(today)
    } catch (error: Exception) {
        // The rest of the page is as useful without it.
        Errors.note(error)
        null
    }

    fun showDate(day: LocalDate) {
        chosen = day.takeIf { it != LocalDate.now(clock) }
        message = null
        refresh()
    }

    fun previousDay() = showDate(date.minusDays(1))

    fun nextDay() = showDate(date.plusDays(1))

    fun backToToday() = showDate(LocalDate.now(clock))

    fun arrive(visitId: String) {
        message = null
        val failed = runCatching { visits.markArrived(visitId) }.onFailure { Errors.note(it) }.isFailure
        arrivals++
        read(justArrived = true)
        if (failed && message == null) message = UiMessage.UNEXPECTED
    }

    /** The screen is being left, which is the user's doing, so an old error goes with it. */
    fun leave() {
        message = null
    }

    private companion object {
        val NO_VISITS = VisitBoard(emptyList(), emptyList())
        val DONE = setOf(AppointmentStatus.COMPLETED, AppointmentStatus.CANCELLED)
    }
}
