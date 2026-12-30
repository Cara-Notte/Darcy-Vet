package darcy.veterinary.presentation.desktop.today

import darcy.veterinary.application.VisitBoard
import darcy.veterinary.application.VisitRow
import darcy.veterinary.domain.model.AppointmentStatus
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

class NextVisitTest {
    private val today = LocalDate.parse("2026-12-24")

    private fun row(
        id: String, at: String, arrivedAt: String? = null, status: AppointmentStatus = AppointmentStatus.WAITING,
        payLater: Boolean = false
    ) = VisitRow(
        visitId = id, at = LocalDateTime.parse(at), status = status, petName = id, species = "CAT",
        ownerName = "Budi", breed = null, reason = "", payLater = payLater, amount = null, paymentMethod = null,
        arrivedAt = arrivedAt?.let(LocalDateTime::parse), allergies = emptyList(), conditions = emptyList()
    )

    private fun waiting(earlier: List<VisitRow> = emptyList(), ofToday: List<VisitRow> = emptyList()) =
        waitingToday(VisitBoard(earlier, ofToday), today).map { it.visitId }

    @Test
    fun `who has waited longest comes first, by the arrival or without one by the booked time`() {
        val ofToday = listOf(
            row("arrived at nine", "2026-12-24T07:00", "2026-12-24T09:00"),
            row("booked at eight, no arrival", "2026-12-24T08:00"),
            row("arrived at half past seven", "2026-12-24T10:00", "2026-12-24T07:30")
        )

        assertEquals(
            listOf("arrived at half past seven", "booked at eight, no arrival", "arrived at nine"),
            waiting(ofToday = ofToday)
        )
    }

    @Test
    fun `from earlier days only those who came in today`() {
        val earlier = listOf(
            row("forgotten since yesterday", "2026-12-23T09:00", "2026-12-23T09:05"),
            row("old, no arrival", "2026-12-20T09:00"),
            row("came in today", "2026-12-23T11:00", "2026-12-24T08:00")
        )

        assertEquals(listOf("came in today"), waiting(earlier = earlier))
    }

    @Test
    fun `only those who are waiting`() {
        val others = AppointmentStatus.entries.filter { it != AppointmentStatus.WAITING }
            .map { row(it.name, "2026-12-24T08:00", "2026-12-24T08:00", it) }

        assertEquals(emptyList(), waiting(ofToday = others))
    }

    private val toPay = AppointmentStatus.AWAITING_PAYMENT
    private val booked = AppointmentStatus.SCHEDULED

    private fun next(vararg ofToday: VisitRow, earlier: List<VisitRow> = emptyList(), now: String = "2026-12-24T09:30") =
        nextVisit(VisitBoard(earlier, ofToday.toList()), LocalDateTime.parse(now))?.visitId

    @Test
    fun `the longest waiting since Datang, also one booked for yesterday`() {
        val yesterday = row("yesterday's", "2026-12-23T15:00", "2026-12-24T08:10")
        val early = row("booked early", "2026-12-24T08:00", "2026-12-24T08:20")

        assertEquals("yesterday's", next(early, row("paying", "2026-12-24T07:00", null, toPay), earlier = listOf(yesterday)))
        assertEquals("booked early", next(early, earlier = listOf(yesterday.copy(arrivedAt = LocalDateTime.parse("2026-12-24T08:30")))))
        assertEquals("booked early", next(early, earlier = listOf(row("forgotten", "2026-12-23T08:00", "2026-12-23T08:00"))))
    }

    @Test
    fun `a waiting visit without a known arrival counts from its booked time`() {
        assertEquals("no arrival", next(row("late", "2026-12-24T07:00", "2026-12-24T09:00"), row("no arrival", "2026-12-24T08:00")))
    }

    @Test
    fun `then the oldest that came to paying today`() {
        val visits = arrayOf(
            row("booked", "2026-12-24T09:30", null, booked), row("second", "2026-12-24T09:00", "2026-12-24T08:00", toPay),
            row("first", "2026-12-24T08:30", "2026-12-24T08:35", toPay)
        )

        assertEquals("first", next(*visits))
        // One booked for yesterday whose customer came in today stands at the desk as well.
        assertEquals("came today", next(*visits, earlier = listOf(row("came today", "2026-12-23T15:00", "2026-12-24T09:00", toPay))))
    }

    @Test
    fun `not after Bayar nanti`() {
        val left = row("left", "2026-12-24T08:00", "2026-12-24T08:00", toPay, payLater = true)

        assertEquals("booked", next(left, row("booked", "2026-12-24T11:00", null, booked)))
        assertEquals(null, next(left))
    }

    @Test
    fun `not an unpaid one from yesterday`() {
        val unpaid = listOf(
            row("known arrival", "2026-12-23T08:00", "2026-12-23T08:00", toPay), row("no arrival", "2026-12-23T09:00", null, toPay)
        )

        assertEquals(null, next(earlier = unpaid))
    }

    @Test
    fun `then the next booking, but not one of an earlier day`() {
        val today = arrayOf(
            row("later", "2026-12-24T11:00", null, booked), row("next", "2026-12-24T10:00", null, booked),
            row("done", "2026-12-24T09:40", null, AppointmentStatus.COMPLETED),
            row("cancelled", "2026-12-24T09:45", null, AppointmentStatus.CANCELLED)
        )

        assertEquals("next", next(*today, earlier = listOf(row("missed", "2026-12-23T23:50", null, booked))))
        assertEquals(null, next(now = "2026-12-24T00:05", earlier = listOf(row("missed", "2026-12-23T23:50", null, booked))))
    }

    @Test
    fun `31 minutes late no longer counts, 30 still does`() {
        val late = row("late", "2026-12-24T09:00", null, booked)

        assertEquals("late", next(late, now = "2026-12-24T09:30"))
        assertEquals("late", next(late, now = "2026-12-24T09:30:59"))
        assertEquals(null, next(late, now = "2026-12-24T09:31"))
        assertEquals("on time", next(late, row("on time", "2026-12-24T12:00", null, booked), now = "2026-12-24T09:31"))
    }

    @Test
    fun `none on another day`() {
        val tomorrow = arrayOf(row("tomorrow's", "2026-12-25T09:00", null, booked))
        val yesterday = AppointmentStatus.entries.map { row(it.name, "2026-12-23T09:00", "2026-12-23T09:00", it) }

        assertEquals(null, next(*tomorrow))
        assertEquals(null, next(*yesterday.toTypedArray()))
    }
}
