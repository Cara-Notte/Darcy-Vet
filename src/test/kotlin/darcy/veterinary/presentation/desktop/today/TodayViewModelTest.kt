package darcy.veterinary.presentation.desktop.today

import darcy.veterinary.domain.model.Appointment
import darcy.veterinary.domain.model.AppointmentStatus
import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.Invoice
import darcy.veterinary.domain.model.Money
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.toItem
import darcy.veterinary.presentation.desktop.shell.PageFacts
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.repository.AppointmentRepository
import darcy.veterinary.repository.InvoiceRepository
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TodayViewModelTest {
    private var failLoad = false
    private var failSave = false
    private val fixture = TodayFixture { real ->
        object : AppointmentRepository by real {
            override fun findByDay(day: LocalDate): List<Appointment> =
                if (failLoad) error("Failed to read.") else real.findByDay(day)
            override fun save(appointment: Appointment): Appointment =
                if (failSave) error("Failed to write.") else real.save(appointment)
        }
    }
    private val clock = fixture.clock
    private val vm by lazy { fixture.viewModel() }
    private val today = LocalDate.of(2026, 12, 24)

    private fun shownIds() = vm.board.visits.map { it.visitId }

    @Test
    fun `today follows the clock past midnight`() {
        val waitingVisitId = fixture.visit("2026-12-24T21:00", AppointmentStatus.WAITING)
        clock.set("2026-12-24T22:00"); vm.refresh()
        clock.set("2026-12-25T07:00"); vm.refresh()

        assertEquals(LocalDate.of(2026, 12, 25), vm.date)
        assertEquals(LocalDate.of(2026, 12, 25), vm.today)
        assertEquals(listOf(waitingVisitId), vm.board.unfinishedEarlier.map { it.visitId })
    }

    @Test
    fun `a day chosen by the user stays selected on refresh`() {
        val later = fixture.visit("2026-12-28T09:00")
        vm.showDate(LocalDate.of(2026, 12, 28))
        clock.set("2026-12-25T07:00"); vm.refresh()

        assertEquals(LocalDate.of(2026, 12, 28), vm.date)
        assertEquals(listOf(later), shownIds())
    }

    @Test
    fun `choosing today again follows the clock again`() {
        vm.nextDay()
        vm.previousDay()
        clock.set("2026-12-25T07:00"); vm.refresh()

        assertEquals(LocalDate.of(2026, 12, 25), vm.date)
    }

    @Test
    fun `a chosen day that becomes today follows the clock again`() {
        vm.nextDay()
        clock.set("2026-12-25T07:00"); vm.refresh()
        clock.set("2026-12-26T07:00"); vm.refresh()

        assertEquals(LocalDate.of(2026, 12, 26), vm.date)
    }

    @Test
    fun `the arrows move one day and back to today returns`() {
        val yesterday = fixture.visit("2026-12-23T09:00", AppointmentStatus.COMPLETED)

        vm.previousDay()
        assertEquals(today.minusDays(1), vm.date)
        assertEquals(listOf(yesterday), shownIds())

        vm.nextDay()
        vm.nextDay()
        assertEquals(today.plusDays(1), vm.date)

        vm.backToToday()
        assertEquals(today, vm.date)
    }

    @Test
    fun `arrive moves the row to waiting`() {
        val id = fixture.visit("2026-12-24T09:00")
        vm.refresh()

        vm.arrive(id)

        assertEquals(listOf(AppointmentStatus.WAITING), vm.board.visits.map { it.status })
        assertNull(vm.message)
    }

    @Test
    fun `a failed load says so and shows no rows from another day`() {
        fixture.visit("2026-12-24T09:00")
        vm.refresh()
        failLoad = true

        vm.nextDay()

        assertEquals(UiMessage.LOAD_FAILED, vm.message)
        assertEquals(emptyList(), shownIds())

        failLoad = false
        vm.refresh()
        assertNull(vm.message)
    }

    @Test
    fun `an arrival error stays through refreshes until the next action`() {
        val id = fixture.visit("2026-12-24T09:00")
        vm.refresh()
        failSave = true
        vm.arrive(id)

        vm.refresh()
        assertEquals(UiMessage.UNEXPECTED, vm.message)

        vm.nextDay()
        assertNull(vm.message)

        vm.backToToday()
        vm.arrive(id)
        vm.leave()
        assertNull(vm.message)

        vm.arrive(id)
        failSave = false
        vm.arrive(id)
        assertNull(vm.message)
    }

    @Test
    fun `a failed arrival says so and keeps the list`() {
        val id = fixture.visit("2026-12-24T09:00")
        vm.refresh()
        failSave = true

        vm.arrive(id)

        assertEquals(UiMessage.UNEXPECTED, vm.message)
        assertEquals(listOf(AppointmentStatus.SCHEDULED), vm.board.visits.map { it.status })
    }

    @Test
    fun `the Pomeranian hears who has waited longest, and the minutes move on with the board`() {
        val clinic = TodayFixture()
        val coco = clinic.patients.registerPet(clinic.milo.ownerId, "Coco", "RABBIT")
        val first = clinic.visit("2026-12-24T09:00")
        val second = clinic.visit("2026-12-24T07:30", petId = coco.id)
        clinic.clock.set("2026-12-24T09:00")
        clinic.visits.markArrived(first)
        clinic.clock.set("2026-12-24T09:10")
        clinic.visits.markArrived(second)
        val viewModel = clinic.viewModel()

        viewModel.refresh()
        assertEquals(PageFacts.Today("Milo", 10, open = 2, finished = 0), viewModel.facts)

        clinic.clock.set("2026-12-24T10:20")
        viewModel.refresh()
        assertEquals(PageFacts.Today("Milo", 80, open = 2, finished = 0), viewModel.facts)

        viewModel.nextDay()
        assertNull(viewModel.facts, "only today")
    }

    @Test
    fun `a wait without a saved arrival has no time, and finished visits are counted`() {
        val clinic = TodayFixture()
        clinic.visit("2026-12-24T07:00", AppointmentStatus.WAITING)
        clinic.visit("2026-12-24T07:30", AppointmentStatus.COMPLETED)
        clinic.visit("2026-12-24T07:40", AppointmentStatus.CANCELLED)
        val viewModel = clinic.viewModel()

        viewModel.refresh()

        assertEquals(PageFacts.Today("Milo", null, open = 1, finished = 1), viewModel.facts)
    }

    @Test
    fun `nothing is known for the Pomeranian after a failed action`() {
        val viewModel = TodayFixture().viewModel()
        viewModel.arrive("no such visit")

        assertNull(viewModel.facts)
    }

    @Test
    fun `a visit forgotten on an earlier day doesn't count as waiting, but is still to be finished`() {
        val clinic = TodayFixture()
        val arrivedYesterday = clinic.visit("2026-12-23T09:00")
        clinic.clock.set("2026-12-23T09:00")
        clinic.visits.markArrived(arrivedYesterday)
        clinic.visit("2026-12-22T09:00", AppointmentStatus.WAITING)
        clinic.clock.set("2026-12-24T10:00")
        val viewModel = clinic.viewModel()

        viewModel.refresh()

        assertEquals(PageFacts.Today(null, null, open = 2, finished = 0), viewModel.facts)
    }

    @Test
    fun `the visit on top isn't repeated below`() {
        val clinic = TodayFixture()
        val yesterday = clinic.visit("2026-12-23T09:00")
        val left = clinic.visit("2026-12-22T09:00", AppointmentStatus.AWAITING_PAYMENT)
        val first = clinic.visit("2026-12-24T09:00")
        val second = clinic.visit("2026-12-24T10:00")
        val viewModel = clinic.viewModel()

        viewModel.refresh()
        assertEquals(first, viewModel.next?.visitId)
        assertEquals(listOf(second), viewModel.rows.map { it.visitId })
        assertEquals(listOf(left, yesterday), viewModel.earlier.map { it.visitId })

        viewModel.arrive(yesterday)
        assertEquals(yesterday, viewModel.next?.visitId)
        assertEquals(listOf(first, second), viewModel.rows.map { it.visitId })
        assertEquals(listOf(left), viewModel.earlier.map { it.visitId })
        assertEquals(viewModel.next?.petName, viewModel.facts?.waiting)
    }

    @Test
    fun `unfinished by time, then finished and cancelled`() {
        val clinic = TodayFixture()
        val done = clinic.visit("2026-12-24T08:30", AppointmentStatus.COMPLETED)
        val cancelled = clinic.visit("2026-12-24T07:30", AppointmentStatus.CANCELLED)
        val later = clinic.visit("2026-12-24T11:00")
        val toPay = clinic.visit("2026-12-24T10:00", AppointmentStatus.AWAITING_PAYMENT)
        clinic.visit("2026-12-24T07:00", AppointmentStatus.WAITING)
        val viewModel = clinic.viewModel()

        viewModel.refresh()

        assertEquals(listOf(toPay, later, cancelled, done), viewModel.rows.map { it.visitId })
    }

    @Test
    fun `on another day there is none on top, also when one of its visits came in today`() {
        val clinic = TodayFixture()
        val yesterday = clinic.visit("2026-12-23T09:00")
        clinic.visits.markArrived(yesterday)
        val viewModel = clinic.viewModel()

        viewModel.refresh()
        assertEquals(yesterday, viewModel.next?.visitId)

        viewModel.previousDay()
        assertNull(viewModel.next)
        assertEquals(listOf(yesterday), viewModel.rows.map { it.visitId })
    }

    @Test
    fun `a booking gives up its place on top by itself when it is too late`() {
        val clinic = TodayFixture()
        val late = clinic.visit("2026-12-24T09:00")
        val viewModel = clinic.viewModel()
        clinic.clock.set("2026-12-24T09:30")
        viewModel.refresh()
        assertEquals(late, viewModel.next?.visitId)

        clinic.clock.set("2026-12-24T09:31")
        viewModel.refresh()

        assertNull(viewModel.next)
        assertEquals(listOf(late), viewModel.rows.map { it.visitId })
        assertFalse(viewModel.justArrived)
    }

    @Test
    fun `a day is only empty when that is known`() {
        assertFalse(vm.isEmptyDay, "not read yet")
        vm.refresh()
        assertTrue(vm.isEmptyDay)

        failLoad = true
        vm.refresh()
        assertFalse(vm.isEmptyDay)

        failLoad = false
        fixture.visit("2026-12-24T09:00")
        vm.refresh()
        assertFalse(vm.isEmptyDay)
    }

    @Test
    fun `Diterima shows only for today, and is left out when it can't be read`() {
        var fails = false
        val clinic = TodayFixture(wrapBills = { real ->
            object : InvoiceRepository by real {
                override fun findPaidOn(day: LocalDate): List<Invoice> =
                    if (fails) error("Failed to read.") else real.findPaidOn(day)
            }
        })
        val shown = clinic.visit("2026-12-24T09:00")
        fun pay() = clinic.billing.markAsPaid(
            clinic.billing.createInvoice(clinic.milo.id, listOf(ClinicService.CONSULTATION.toItem())).id, PaymentMethod.CASH
        )
        clinic.clock.set("2026-12-23T10:00")
        pay()
        clinic.clock.set("2026-12-24T08:00")
        val viewModel = clinic.viewModel()

        viewModel.refresh()
        assertEquals(Money.zero(Currency.IDR), viewModel.receivedToday)

        pay()
        viewModel.refresh()
        assertEquals(Money(100_000, Currency.IDR), viewModel.receivedToday)
        assertEquals(clinic.reports.generateOverview(today).receivedTodayTotal, viewModel.receivedToday)

        viewModel.previousDay()
        assertNull(viewModel.receivedToday)

        fails = true
        viewModel.backToToday()
        assertNull(viewModel.receivedToday)
        assertNull(viewModel.message)
        assertEquals(shown, viewModel.next?.visitId)
    }

    @Test
    fun `one booked for an earlier day who came in today counts from the arrival`() {
        val clinic = TodayFixture()
        val booked = clinic.visit("2026-12-23T09:00")
        clinic.clock.set("2026-12-24T09:00")
        clinic.visits.markArrived(booked)
        clinic.clock.set("2026-12-24T09:30")
        val viewModel = clinic.viewModel()

        viewModel.refresh()

        assertEquals(PageFacts.Today("Milo", 30, open = 1, finished = 0), viewModel.facts)
    }
}
