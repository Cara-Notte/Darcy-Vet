package darcy.veterinary.presentation.desktop.visit

import darcy.veterinary.domain.model.Appointment
import darcy.veterinary.domain.model.AppointmentStatus
import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.ClinicService.CONSULTATION
import darcy.veterinary.domain.model.ClinicService.GROOMING
import darcy.veterinary.domain.model.ClinicService.VACCINATION
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.Invoice
import darcy.veterinary.domain.model.Money
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.PaymentStatus
import darcy.veterinary.domain.model.ServiceName
import darcy.veterinary.domain.model.VisitType
import darcy.veterinary.domain.model.toItem
import darcy.veterinary.presentation.desktop.shell.PageFacts
import darcy.veterinary.presentation.desktop.text.EnglishStrings
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.desktop.text.Strings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.today.TodayFixture
import darcy.veterinary.repository.AppointmentRepository
import darcy.veterinary.repository.InvoiceRepository
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Refuses the saves that [refuses] picks. */
private class FaultyVisits(private val real: AppointmentRepository) : AppointmentRepository by real {
    var refuses: (Appointment) -> Boolean = { false }
    override fun save(appointment: Appointment): Appointment {
        check(!refuses(appointment)) { "disk full" }
        return real.save(appointment)
    }
}

private class FaultyBills(private val real: InvoiceRepository) : InvoiceRepository by real {
    var refuses: (Invoice) -> Boolean = { false }
    override fun save(invoice: Invoice): Invoice {
        check(!refuses(invoice)) { "disk full" }
        return real.save(invoice)
    }
}

class VisitViewModelTest {
    private lateinit var storedVisits: FaultyVisits
    private lateinit var storedBills: FaultyBills
    private val fixture = TodayFixture(
        wrapBills = { real -> FaultyBills(real).also { storedBills = it } },
        wrap = { real -> FaultyVisits(real).also { storedVisits = it } }
    )

    private fun visit(status: AppointmentStatus, at: String = "2026-12-24T08:00") = fixture.visit(at, status)

    private fun open(id: String) = VisitViewModel(id, fixture.visits, fixture.workspace, fixture.prices, fixture.clock)

    private fun waiting() = open(visit(AppointmentStatus.WAITING))

    private fun toPay() = open(visit(AppointmentStatus.AWAITING_PAYMENT))

    private fun VisitViewModel.status() = fixture.stored.findById(id())!!.status

    private fun VisitViewModel.id() = visit!!.appointment.id

    private fun VisitViewModel.write(diagnosis: String = "Flu", treatment: String = "Istirahat", vet: String = "") =
        changeNotes(NotesForm(diagnosis, treatment, "", vet))

    private fun bills() = fixture.billing.listInvoices()

    private fun payments() = bills().sumOf { bill ->
        fixture.billing.listStatusHistory(bill.id).count { it.toStatus == PaymentStatus.PAID }
    }

    // Opening

    @Test
    fun `a visit opens on the step it has reached`() {
        val expected = mapOf(
            AppointmentStatus.SCHEDULED to VisitPage.ARRIVE,
            AppointmentStatus.WAITING to VisitPage.NOTES,
            AppointmentStatus.AWAITING_PAYMENT to VisitPage.PAY,
            AppointmentStatus.COMPLETED to VisitPage.DONE,
            AppointmentStatus.CANCELLED to VisitPage.CANCELLED
        )
        assertEquals(expected, AppointmentStatus.entries.associateWith { open(visit(it)).page })
    }

    @Test
    fun `a visit that cannot be opened says so`() {
        val viewModel = open("APT-gone")

        assertNull(viewModel.page)
        assertEquals(UiMessage.LOAD_FAILED, viewModel.message)
        assertFalse(viewModel.hasUnsavedChanges)
    }

    @Test
    fun `past records leave out the visit's own`() {
        fixture.records.createRecord(fixture.milo.id, "Batuk", "Obat", "")
        val viewModel = waiting()
        viewModel.write()
        viewModel.saveNotes()

        assertEquals(listOf("Batuk"), viewModel.pastRecords.map { it.diagnosis })
    }

    // Arriving and moving a booking

    @Test
    fun `arriving before the booked day asks first, since the booked time is replaced`() {
        val viewModel = open(visit(AppointmentStatus.SCHEDULED, at = "2026-12-26T10:00"))

        viewModel.arrive()
        assertEquals(VisitConfirm.ARRIVE_EARLY, viewModel.pendingConfirm)
        assertEquals(VisitPage.ARRIVE, viewModel.page)

        viewModel.dismiss()
        assertEquals(LocalDateTime.parse("2026-12-26T10:00"), viewModel.visit!!.appointment.scheduledAt)
        assertEquals(AppointmentStatus.SCHEDULED, viewModel.status())

        viewModel.arrive()
        viewModel.confirm()
        assertEquals(VisitPage.NOTES, viewModel.page)
        assertEquals(LocalDateTime.parse("2026-12-24T08:00"), viewModel.visit!!.appointment.scheduledAt)
    }

    @Test
    fun `a booking can be moved, with the same time rules as a new one`() {
        val other = fixture.visit("2026-12-26T10:00")
        val viewModel = open(visit(AppointmentStatus.SCHEDULED, at = "2026-12-25T09:00"))
        viewModel.startReschedule()
        val time = viewModel.newTime!!
        assertEquals(LocalDate.of(2026, 12, 25), time.date)
        assertEquals("09:00", time.text)
        assertNull(viewModel.warning, "The visit is not in its own way")
        assertFalse(viewModel.hasUnsavedChanges)

        fun refused(text: String, expected: UiMessage) {
            viewModel.changeTime(text)
            viewModel.saveReschedule()
            assertEquals(expected, viewModel.message)
            assertEquals(VisitPage.RESCHEDULE, viewModel.page)
        }
        refused("", UiMessage.TIME_REQUIRED)
        refused("25:00", UiMessage.TIME_INVALID)
        viewModel.changeDate(LocalDate.of(2026, 12, 24))
        refused("07:45", UiMessage.TIME_PASSED)
        assertEquals(LocalTime.of(8, 0), time.choices.first())

        viewModel.changeDate(LocalDate.of(2026, 12, 26))
        viewModel.changeTime("10.00")
        assertEquals(UiMessage.TIME_TAKEN_WARNING, viewModel.warning)
        assertTrue(viewModel.hasUnsavedChanges)
        viewModel.saveReschedule()

        assertEquals(VisitPage.ARRIVE, viewModel.page)
        assertEquals(UiMessage.SAVED, viewModel.message)
        assertEquals(LocalDateTime.parse("2026-12-26T10:00"), viewModel.visit!!.appointment.scheduledAt)
        assertEquals(LocalDateTime.parse("2026-12-26T10:00"), fixture.visits.get(other).appointment.scheduledAt)
        assertFalse(viewModel.hasUnsavedChanges)
    }

    @Test
    fun `the booked time is shown the way the language writes it, which is not a change`() {
        val viewModel = open(visit(AppointmentStatus.SCHEDULED, at = "2026-12-25T09:00"))
        viewModel.startReschedule()
        val time = viewModel.newTime!!

        assertEquals("09.00", time.shownText(IndonesianStrings))
        assertEquals("09:00", time.shownText(EnglishStrings))
        viewModel.changeTime("09.0")
        assertEquals("09.0", time.shownText(IndonesianStrings))
        assertTrue(viewModel.hasUnsavedChanges)
        viewModel.changeTime("09.00")
        assertFalse(viewModel.hasUnsavedChanges)
        viewModel.changeTime("16.30")
        assertEquals(LocalDateTime.parse("2026-12-25T16:30"), time.at)
    }

    @Test
    fun `an overdue booking cannot be kept in the past`() {
        val viewModel = open(visit(AppointmentStatus.SCHEDULED, at = "2026-11-20T09:00"))
        viewModel.startReschedule()

        viewModel.saveReschedule()

        assertEquals(UiMessage.TIME_PASSED, viewModel.message)
    }

    // Notes

    @Test
    fun `diagnosis and treatment are required`() {
        val viewModel = waiting()

        viewModel.write(diagnosis = " ")
        viewModel.saveNotes()
        assertEquals(UiMessage.DIAGNOSIS_REQUIRED, viewModel.message)

        viewModel.write(treatment = "")
        viewModel.saveNotes()
        assertEquals(UiMessage.TREATMENT_REQUIRED, viewModel.message)

        assertEquals(AppointmentStatus.WAITING, viewModel.status())
        assertTrue(fixture.records.listRecords().isEmpty())
    }

    @Test
    fun `saving the notes leads to payment`() {
        val viewModel = waiting()
        viewModel.write(vet = "drh. Andi")

        viewModel.saveNotes()
        viewModel.saveNotes() // a second press before the screen has changed

        assertEquals(VisitPage.PAY, viewModel.page)
        assertEquals(AppointmentStatus.AWAITING_PAYMENT, viewModel.status())
        assertEquals("drh. Andi", fixture.records.listRecords().single().veterinarianName)
        assertFalse(viewModel.hasUnsavedChanges)
    }

    @Test
    fun `arriving on the booked day or later needs no question`() {
        listOf("2026-12-24T10:00", "2026-12-23T10:00").forEach { at ->
            val viewModel = open(visit(AppointmentStatus.SCHEDULED, at = at))

            viewModel.arrive()

            assertNull(viewModel.pendingConfirm, at)
            assertEquals(VisitPage.NOTES, viewModel.page, at)
        }
    }

    @Test
    fun `saving notes without a change keeps no earlier version`() {
        val viewModel = waiting()
        viewModel.write()
        viewModel.saveNotes()
        viewModel.editNotes()

        viewModel.saveNotes()

        assertEquals(VisitPage.PAY, viewModel.page)
        assertNull(viewModel.message)
        assertTrue(fixture.records.listRevisions(viewModel.visit!!.record!!.id).isEmpty())
    }

    @Test
    fun `skipping the notes leads to payment without a record`() {
        val viewModel = waiting()

        viewModel.skipNotes()

        assertEquals(VisitPage.PAY, viewModel.page)
        assertTrue(fixture.records.listRecords().isEmpty())
    }

    @Test
    fun `skipping asks before typed notes are lost`() {
        val viewModel = waiting()
        viewModel.write()

        viewModel.skipNotes()
        assertTrue(viewModel.pendingDiscard)
        assertEquals(AppointmentStatus.WAITING, viewModel.status())

        viewModel.keepTyping()
        assertEquals("Flu", viewModel.notes.diagnosis)
        assertEquals(VisitPage.NOTES, viewModel.page)

        viewModel.skipNotes()
        viewModel.discard()
        assertFalse(viewModel.pendingDiscard)
        assertEquals(VisitPage.PAY, viewModel.page)
    }

    @Test
    fun `typed notes count as unsaved until they are saved`() {
        val viewModel = waiting()
        assertFalse(viewModel.hasUnsavedChanges)

        viewModel.write()
        assertTrue(viewModel.hasUnsavedChanges)

        viewModel.saveNotes()
        assertFalse(viewModel.hasUnsavedChanges)
    }

    @Test
    fun `the vet of the booking is filled in and is not a change`() {
        val id = fixture.visits.startNow(
            fixture.milo.id, "Batuk", VisitType.GENERAL, "drh. Sari"
        ).id
        val viewModel = open(id)

        assertEquals("drh. Sari", viewModel.notes.vet)
        assertFalse(viewModel.hasUnsavedChanges)
        assertEquals(listOf("drh. Sari"), viewModel.knownVets)
    }

    @Test
    fun `notes can be added after a visit without them is done`() {
        val viewModel = waiting()
        viewModel.skipNotes()
        viewModel.ask(VisitConfirm.CLOSE_FREE)
        viewModel.confirm()
        assertEquals(VisitPage.DONE, viewModel.page)
        assertNull(viewModel.visit!!.record)

        viewModel.editNotes()
        assertEquals(VisitPage.EDIT_NOTES, viewModel.page)
        viewModel.write()
        viewModel.saveNotes()

        assertEquals(VisitPage.DONE, viewModel.page)
        assertEquals("Flu", viewModel.visit!!.record!!.diagnosis)
        assertEquals(UiMessage.SAVED, viewModel.message)
    }

    @Test
    fun `correcting notes keeps a changed bill, and going back asks first`() {
        val viewModel = waiting()
        viewModel.write()
        viewModel.saveNotes()
        viewModel.add(CONSULTATION)

        viewModel.editNotes()
        assertEquals("Flu", viewModel.notes.diagnosis)
        viewModel.write(diagnosis = "Pilek")
        viewModel.closeForm()
        assertTrue(viewModel.pendingDiscard)
        viewModel.discard()
        assertEquals(VisitPage.PAY, viewModel.page)
        assertEquals("Flu", viewModel.visit!!.record!!.diagnosis)

        viewModel.editNotes()
        assertEquals("Flu", viewModel.notes.diagnosis)
        viewModel.write(diagnosis = "Pilek")
        viewModel.saveNotes()
        assertEquals("Pilek", fixture.records.listRecords().single().diagnosis)
        assertEquals(1, viewModel.quantity(CONSULTATION))
        assertTrue(viewModel.hasUnsavedChanges, "The bill is still not saved")
    }

    @Test
    fun `a vet name cleared while correcting notes is gone from the record`() {
        val viewModel = waiting()
        viewModel.write(vet = "drh. Salah")
        viewModel.saveNotes()

        viewModel.editNotes()
        viewModel.write(vet = "")
        viewModel.saveNotes()

        assertEquals(UiMessage.SAVED, viewModel.message)
        assertNull(fixture.records.listRecords().single().veterinarianName)
        assertEquals("", viewModel.notes.vet)
        assertFalse(viewModel.hasUnsavedChanges)
    }

    @Test
    fun `a vet name cleared before trying a failed save again is gone from the record`() {
        val viewModel = waiting()
        viewModel.write(vet = "drh. Salah")
        storedVisits.refuses = { true }
        viewModel.saveNotes()
        assertEquals("drh. Salah", fixture.records.listRecords().single().veterinarianName)

        storedVisits.refuses = { false }
        viewModel.write(vet = "")
        viewModel.saveNotes()

        assertEquals(VisitPage.PAY, viewModel.page)
        assertNull(fixture.records.listRecords().single().veterinarianName)
    }

    // The bill

    @Test
    fun `adding a service twice doubles its line and removing it updates the total`() {
        val viewModel = toPay()
        viewModel.add(CONSULTATION)
        viewModel.add(GROOMING)
        viewModel.add(CONSULTATION)

        assertEquals(
            listOf(CONSULTATION.toItem(2), GROOMING.toItem()),
            viewModel.lines
        )
        assertEquals(Money(350_000, Currency.IDR), viewModel.total)

        viewModel.remove(CONSULTATION)
        viewModel.remove(GROOMING)
        viewModel.remove(GROOMING)

        assertEquals(listOf(CONSULTATION.toItem()), viewModel.lines)
        assertEquals(Money(100_000, Currency.IDR), viewModel.total)
        assertTrue(bills().isEmpty(), "Nothing is saved while choosing")
    }

    @Test
    fun `paying later needs a service, and saves the bill`() {
        val viewModel = toPay()

        assertFalse(viewModel.payLater())
        assertEquals(UiMessage.SERVICE_REQUIRED, viewModel.message)

        viewModel.add(CONSULTATION)
        assertTrue(viewModel.hasUnsavedChanges)
        assertTrue(viewModel.payLater())

        assertEquals(AppointmentStatus.AWAITING_PAYMENT, viewModel.status())
        assertEquals(PaymentStatus.UNPAID, bills().single().paymentStatus)
        assertFalse(viewModel.hasUnsavedChanges)
        assertEquals(1, open(viewModel.id()).quantity(CONSULTATION))
    }

    @Test
    fun `Bayar nanti marks the visit, but not when the bill can't be saved`() {
        val viewModel = toPay()
        fun marked() = fixture.visits.get(viewModel.id()).appointment.payLater

        assertFalse(viewModel.payLater())
        assertFalse(marked(), "Without a service")

        viewModel.add(CONSULTATION)
        storedBills.refuses = { true }
        assertFalse(viewModel.payLater())
        assertFalse(marked(), "Without a saved bill")

        storedBills.refuses = { false }
        assertTrue(viewModel.payLater())
        assertTrue(marked())
    }

    @Test
    fun `picking how it was paid saves nothing and does not mark Bayar nanti`() {
        val viewModel = toPay()
        viewModel.add(CONSULTATION)

        viewModel.chooseMethod(PaymentMethod.CASH)

        assertEquals(emptyList(), bills())
        assertFalse(fixture.visits.get(viewModel.id()).appointment.payLater)
    }

    @Test
    fun `an unsaved change is only a real difference from the saved bill`() {
        val viewModel = toPay()
        viewModel.add(CONSULTATION)
        viewModel.payLater()

        viewModel.add(GROOMING)
        assertTrue(viewModel.hasUnsavedChanges)
        viewModel.remove(GROOMING)
        assertFalse(viewModel.hasUnsavedChanges)
        viewModel.remove(CONSULTATION)
        assertTrue(viewModel.hasUnsavedChanges)
    }

    @Test
    fun `an unpaid bill opened again is left as it was, whatever the price list says now`() {
        val typed = fixture.prices.add("Potong kuku", 40_000)
        val id = visit(AppointmentStatus.AWAITING_PAYMENT)
        val lines = listOf(typed.toItem(2), CONSULTATION.toItem().copy(price = 90_000))
        val saved = fixture.visits.saveBill(id, lines)
        fixture.prices.change("SRV-CONSULTATION", ServiceName.Starter(CONSULTATION), 500_000)
        fixture.prices.change(typed.id, ServiceName.Typed("Kuku"), 1)
        fixture.prices.setHidden(typed.id, true)

        val viewModel = open(id)

        assertFalse(viewModel.hasUnsavedChanges)
        assertEquals(lines, viewModel.lines)
        assertEquals(Money(170_000, Currency.IDR), viewModel.total)
        assertEquals(lines, viewModel.draft.items, "What is on the bill can be seen where services are picked")
        assertTrue(viewModel.payLater())
        assertEquals(listOf(saved), bills())

        // A misclick, taken back.
        viewModel.remove(CONSULTATION)
        viewModel.add(CONSULTATION)
        assertFalse(viewModel.hasUnsavedChanges)
        viewModel.chooseMethod(PaymentMethod.CASH)
        assertTrue(viewModel.pay())
        assertEquals(saved.id, bills().single().id)
        assertEquals(lines, bills().single().items)
    }

    @Test
    fun `adding a service leaves the saved prices of the others alone`() {
        val id = visit(AppointmentStatus.AWAITING_PAYMENT)
        fixture.visits.saveBill(id, listOf(CONSULTATION.toItem().copy(price = 90_000)))
        fixture.prices.change("SRV-GROOMING", ServiceName.Starter(GROOMING), 175_000)
        val viewModel = open(id)

        viewModel.add(GROOMING)
        viewModel.payLater()

        assertEquals(
            listOf(90_000L, 175_000L),
            bills().single { it.paymentStatus == PaymentStatus.UNPAID }.items.map { it.price }
        )
    }

    @Test
    fun `only services with a price that are not hidden are offered`() {
        fixture.prices.changeCurrency(Currency.USD)
        val surgery = fixture.prices.add("Operasi", 12_550)
        val checkup = fixture.prices.add("Kontrol", 1_000)
        fixture.prices.setHidden(checkup.id, true)
        val viewModel = toPay()

        assertEquals(listOf(surgery), viewModel.offered(IndonesianStrings))
        viewModel.add(checkup.id)
        viewModel.add("SRV-GROOMING")
        assertEquals(emptyList(), viewModel.lines)

        viewModel.add(surgery.id)
        assertEquals(Money(12_550, Currency.USD), viewModel.total)
        assertTrue(viewModel.payLater())
        assertEquals(Currency.USD, bills().single().currency)
    }

    @Test
    fun `a hidden service on the bill can still be raised`() {
        val typed = fixture.prices.add("Potong kuku", 40_000)
        val id = visit(AppointmentStatus.AWAITING_PAYMENT)
        fixture.visits.saveBill(id, listOf(typed.toItem()))
        fixture.prices.setHidden(typed.id, true)
        val viewModel = open(id)

        viewModel.add(typed.id)

        assertEquals(listOf(typed.toItem(2)), viewModel.lines)
        assertTrue(viewModel.offered(IndonesianStrings).none { it.id == typed.id })
    }

    @Test
    fun `a hidden service taken to zero is still offered, and comes back as saved`() {
        val typed = fixture.prices.add("Potong kuku", 40_000)
        val id = visit(AppointmentStatus.AWAITING_PAYMENT)
        val lines = listOf(typed.toItem().copy(price = 30_000))
        val saved = fixture.visits.saveBill(id, lines)
        fixture.prices.change(typed.id, ServiceName.Typed("Kuku"), 50_000)
        fixture.prices.setHidden(typed.id, true)
        val viewModel = open(id)

        viewModel.remove(typed.id)
        val offered = viewModel.offered(IndonesianStrings).single { it.id == typed.id }
        assertEquals(ServiceName.Typed("Potong kuku") to 30_000L, offered.name to offered.price)
        viewModel.add(typed.id)

        assertEquals(lines, viewModel.draft.items)
        assertFalse(viewModel.hasUnsavedChanges)
        assertTrue(viewModel.payLater())
        assertEquals(listOf(saved), bills())
    }

    @Test
    fun `a service with no price now, taken to zero, is still offered and comes back as saved`() {
        // Changing the currency clears every price.
        fixture.prices.changeCurrency(Currency.USD)
        val id = visit(AppointmentStatus.AWAITING_PAYMENT)
        val lines = listOf(CONSULTATION.toItem().copy(price = 90_000))
        val saved = fixture.visits.saveBill(id, lines)
        val viewModel = open(id)
        val serviceId = lines.single().serviceId

        viewModel.remove(serviceId)
        assertEquals(listOf(serviceId), viewModel.offered(IndonesianStrings).map { it.id })
        viewModel.add(serviceId)

        assertEquals(lines, viewModel.draft.items)
        assertFalse(viewModel.hasUnsavedChanges)
        assertTrue(viewModel.payLater())
        assertEquals(listOf(saved), bills())
    }

    @Test
    fun `unpriced services are not offered`() {
        fixture.prices.changeCurrency(Currency.USD)
        val surgery = fixture.prices.add("Operasi", 12_550)

        assertEquals(listOf(surgery), toPay().offered(IndonesianStrings))
    }

    @Test
    fun `what is offered is not on the bill and is sorted by the shown name`() {
        fixture.prices.add("anestesi", 40_000)
        val viewModel = toPay()
        viewModel.add(CONSULTATION)

        val shown = viewModel.offered(IndonesianStrings).map { IndonesianStrings.serviceName(it.name) }

        assertEquals(shown.sortedBy { it.lowercase() }, shown)
        assertEquals("anestesi", shown.first())
        assertFalse(IndonesianStrings.service(CONSULTATION) in shown)
    }

    @Test
    fun `search matches the shown name in the current language`() {
        val viewModel = toPay()
        fun found(strings: Strings) = viewModel.offered(strings).map { it.name }

        viewModel.serviceSearch = " VAKSIN "

        assertEquals(listOf<ServiceName>(ServiceName.Starter(VACCINATION)), found(IndonesianStrings))
        assertEquals(emptyList(), found(EnglishStrings))
        viewModel.serviceSearch = "vaccin"
        assertEquals(listOf<ServiceName>(ServiceName.Starter(VACCINATION)), found(EnglishStrings))
        assertFalse(viewModel.hasUnsavedChanges, "Searching changes nothing")
    }

    private fun VisitViewModel.charge(service: ClinicService, text: String) {
        startPriceChange(service.toItem().serviceId)
        changePriceText(text)
        savePrice()
    }

    @Test
    fun `a changed price counts as unsaved`() {
        val viewModel = toPay()
        viewModel.add(CONSULTATION)
        viewModel.payLater()

        viewModel.charge(CONSULTATION, "90.000")

        assertNull(viewModel.priceChange)
        assertTrue(viewModel.hasUnsavedChanges)
        assertEquals(Money(90_000, Currency.IDR), viewModel.total)
        viewModel.useNormalPrice(CONSULTATION.toItem().serviceId)
        assertFalse(viewModel.hasUnsavedChanges)
    }

    @Test
    fun `a price on a bill can be zero or raised, but not above the largest`() {
        val viewModel = toPay()
        viewModel.add(CONSULTATION)

        viewModel.startPriceChange(CONSULTATION.toItem().serviceId)
        assertEquals("100.000", viewModel.priceChange!!.text)
        listOf("", "-5", "1.000.000.001", "abc").forEach { text ->
            viewModel.changePriceText(text)
            assertNull(viewModel.pricePreview, text)
            viewModel.savePrice()
            assertEquals(UiMessage.BILL_PRICE_INVALID, viewModel.message, text)
            assertNotNull(viewModel.priceChange, text)
        }
        viewModel.changePriceText("0")
        assertNull(viewModel.message)
        assertEquals(Money(0, Currency.IDR), viewModel.pricePreview)
        viewModel.savePrice()
        viewModel.savePrice() // a second press
        assertEquals(Money(0, Currency.IDR), viewModel.total)

        viewModel.charge(CONSULTATION, "1.000.000.000")
        assertEquals(Money(1_000_000_000, Currency.IDR), viewModel.total)
    }

    @Test
    fun `leaving the price box with typing in it asks first`() {
        val viewModel = toPay()
        viewModel.add(CONSULTATION)
        viewModel.payLater()
        val id = CONSULTATION.toItem().serviceId

        viewModel.startPriceChange(id)
        viewModel.dismissPrice()
        assertNull(viewModel.priceChange)

        viewModel.startPriceChange(id)
        viewModel.changePriceText("5")
        assertTrue(viewModel.hasUnsavedChanges)
        viewModel.dismissPrice()
        assertTrue(viewModel.pendingDiscard)
        viewModel.keepTyping()
        assertEquals("5", viewModel.priceChange!!.text)
        viewModel.dismissPrice()
        viewModel.discard()

        assertNull(viewModel.priceChange)
        assertEquals(Money(100_000, Currency.IDR), viewModel.total)
        assertFalse(viewModel.hasUnsavedChanges)
    }

    @Test
    fun `a bill with two lines for one service opens and saves unchanged`() {
        val id = visit(AppointmentStatus.AWAITING_PAYMENT)
        val lines = listOf(CONSULTATION.toItem(), CONSULTATION.toItem().copy(price = 90_000))
        val saved = fixture.visits.saveBill(id, lines)
        val viewModel = open(id)
        assertEquals(lines, viewModel.draft.items)

        // Looking at a price and pressing save without typing must not even them out.
        viewModel.startPriceChange(lines.first().serviceId)
        viewModel.savePrice()

        assertFalse(viewModel.hasUnsavedChanges)
        assertTrue(viewModel.payLater())
        assertEquals(listOf(saved), bills())
    }

    @Test
    fun `a zero total can be saved for later but paying gives TOTAL_ZERO`() {
        val viewModel = toPay()
        viewModel.add(CONSULTATION)
        viewModel.charge(CONSULTATION, "0")

        // No method is asked for nothing, and one that was picked changes nothing.
        assertFalse(viewModel.pay())
        assertEquals(UiMessage.TOTAL_ZERO, viewModel.message)
        viewModel.chooseMethod(PaymentMethod.CASH)
        assertFalse(viewModel.pay())

        assertEquals(UiMessage.TOTAL_ZERO, viewModel.message)
        assertTrue(viewModel.hasUnsavedChanges, "Nothing is lost")
        assertTrue(bills().isEmpty())
        assertTrue(IndonesianStrings.closeFree in IndonesianStrings.message(UiMessage.TOTAL_ZERO))
        assertTrue(EnglishStrings.closeFree in EnglishStrings.message(UiMessage.TOTAL_ZERO))
        assertTrue(viewModel.payLater())
        assertEquals(0, bills().single().total().amount)
    }

    // Paying

    @Test
    fun `picking a method pays nothing, and paying twice pays once`() {
        val viewModel = toPay()
        viewModel.chooseMethod(PaymentMethod.CASH)
        assertFalse(viewModel.pay())
        assertEquals(UiMessage.SERVICE_REQUIRED, viewModel.message)

        viewModel.add(CONSULTATION)
        viewModel.chooseMethod(PaymentMethod.CASH)
        viewModel.chooseMethod(PaymentMethod.CASH)
        assertEquals(AppointmentStatus.AWAITING_PAYMENT, viewModel.status())
        assertEquals(0, payments())

        assertTrue(viewModel.pay())
        assertFalse(viewModel.pay())

        assertEquals(VisitPage.DONE, viewModel.page)
        assertNull(viewModel.message)
        assertEquals(1, payments())
        assertEquals(PaymentStatus.PAID, bills().single().paymentStatus)
    }

    @Test
    fun `changing the bill after picking keeps the method, and the amount paid is the one shown`() {
        val viewModel = toPay()
        viewModel.add(CONSULTATION)
        viewModel.payLater()
        viewModel.chooseMethod(PaymentMethod.QRIS)
        viewModel.add(VACCINATION)
        viewModel.add(VACCINATION)

        assertEquals(PaymentMethod.QRIS, viewModel.method)
        assertEquals(Money(600_000, Currency.IDR), viewModel.total)

        assertTrue(viewModel.pay())
        val paid = bills().single { it.paymentStatus == PaymentStatus.PAID }
        assertEquals(listOf(CONSULTATION.toItem(), VACCINATION.toItem(2)), paid.items)
        assertEquals(Money(600_000, Currency.IDR), paid.total())
        assertEquals(PaymentMethod.QRIS, paid.paymentMethod)
        assertEquals(1, bills().count { it.paymentStatus == PaymentStatus.VOIDED })
    }

    @Test
    fun `a bill replaced behind the page is not paid, and the page says so and shows it`() {
        // Whether or not something was changed on the page itself.
        listOf<(VisitViewModel) -> Unit>({}, { it.add(VACCINATION) }).forEach { change ->
            val viewModel = toPay()
            viewModel.add(CONSULTATION)
            viewModel.payLater()
            change(viewModel)
            viewModel.chooseMethod(PaymentMethod.CASH)
            fixture.visits.saveBill(viewModel.id(), listOf(GROOMING.toItem()))

            assertFalse(viewModel.pay())

            assertEquals(0, payments())
            assertEquals(VisitPage.PAY, viewModel.page)
            assertEquals(UiMessage.BILL_CHANGED, viewModel.message)
            assertEquals(listOf(GROOMING.toItem()), viewModel.lines)
            assertNull(viewModel.method, "It was picked for the other amount")
            assertFalse(viewModel.hasUnsavedChanges)
        }
    }

    @Test
    fun `a bill made meanwhile, where the page had none yet, is not paid either`() {
        val viewModel = toPay()
        viewModel.add(CONSULTATION)
        viewModel.chooseMethod(PaymentMethod.CASH)
        fixture.visits.saveBill(viewModel.id(), listOf(GROOMING.toItem()))

        assertFalse(viewModel.pay())

        assertEquals(0, payments())
        assertEquals(listOf(listOf(GROOMING.toItem())), bills().map { it.items })
        assertEquals(UiMessage.BILL_CHANGED, viewModel.message)
    }

    @Test
    fun `a bill paid meanwhile is not paid twice, and the page does not say that it was not paid`() {
        val viewModel = toPay()
        viewModel.add(CONSULTATION)
        viewModel.payLater()
        viewModel.chooseMethod(PaymentMethod.CASH)
        fixture.visits.pay(viewModel.id(), PaymentMethod.CARD)

        assertFalse(viewModel.pay())

        assertEquals(1, payments())
        assertEquals(VisitPage.DONE, viewModel.page)
        assertEquals(UiMessage.UNEXPECTED, viewModel.message)
        assertEquals(PaymentMethod.CARD, bills().single().paymentMethod)
    }

    @Test
    fun `a payment that could not be saved keeps the bill and the method, and can be tried again`() {
        val viewModel = toPay()
        viewModel.add(CONSULTATION)
        viewModel.payLater()
        viewModel.add(GROOMING)
        viewModel.chooseMethod(PaymentMethod.QRIS)
        // First the new bill can't be saved, then its payment can't.
        for (refused in listOf(PaymentStatus.UNPAID, PaymentStatus.PAID)) {
            storedBills.refuses = { it.paymentStatus == refused }
            assertFalse(viewModel.pay())
            assertEquals(UiMessage.UNEXPECTED, viewModel.message)
            assertEquals(Money(250_000, Currency.IDR), viewModel.total)
            assertEquals(PaymentMethod.QRIS, viewModel.method)
            assertEquals(refused == PaymentStatus.UNPAID, viewModel.hasUnsavedChanges)
            assertEquals(0, payments())
        }

        storedBills.refuses = { false }
        assertTrue(viewModel.pay())
        assertEquals(1, payments())
        assertEquals(Money(250_000, Currency.IDR), viewModel.visit!!.bill!!.total())
    }

    @Test
    fun `leaving with a picked method but no other change asks nothing`() {
        val viewModel = toPay()
        viewModel.chooseMethod(PaymentMethod.CASH)
        assertFalse(viewModel.hasUnsavedChanges)
        viewModel.add(CONSULTATION)
        viewModel.payLater()
        viewModel.chooseMethod(PaymentMethod.CASH)
        assertFalse(viewModel.hasUnsavedChanges)
    }

    @Test
    fun `Bayar nanti marks the visit, and coming back shows the saved bill with no method picked`() {
        val viewModel = toPay()
        viewModel.add(VACCINATION)
        viewModel.add(CONSULTATION)
        viewModel.chooseMethod(PaymentMethod.CASH)

        assertTrue(viewModel.payLater())

        assertTrue(fixture.visits.get(viewModel.id()).appointment.payLater)
        val back = open(viewModel.id())
        assertEquals(VisitPage.PAY, back.page)
        assertEquals(listOf(VACCINATION.toItem(), CONSULTATION.toItem()), back.lines)
        assertNull(back.method)
        assertEquals(0, payments())
    }

    @Test
    fun `a visit left halfway through paying shows as paid and can only be finished`() {
        val id = visit(AppointmentStatus.AWAITING_PAYMENT)
        fixture.billing.markAsPaid(fixture.visits.saveBill(id, listOf(CONSULTATION.toItem())).id, PaymentMethod.CASH)
        val viewModel = open(id)

        assertEquals(VisitPage.FINISH, viewModel.page)
        viewModel.add(GROOMING)
        viewModel.remove(CONSULTATION)
        assertFalse(viewModel.payLater())
        VisitConfirm.entries.forEach { viewModel.ask(it) }
        assertNull(viewModel.pendingConfirm)
        assertEquals(listOf(CONSULTATION.toItem()), viewModel.lines)
        assertFalse(viewModel.hasUnsavedChanges)

        viewModel.finish()

        assertEquals(VisitPage.DONE, viewModel.page)
        assertEquals(1, payments())
        assertEquals(1, bills().size)
        assertFalse(viewModel.pay())
        assertEquals(1, payments())
    }

    @Test
    fun `finishing a paid visit keeps how it was paid`() {
        val id = visit(AppointmentStatus.AWAITING_PAYMENT)
        fixture.billing.markAsPaid(fixture.visits.saveBill(id, listOf(CONSULTATION.toItem())).id, PaymentMethod.CARD)
        val viewModel = open(id)

        viewModel.finish()

        assertEquals(VisitPage.DONE, viewModel.page)
        assertEquals(PaymentMethod.CARD, viewModel.visit?.bill?.paymentMethod)
        assertEquals(PaymentMethod.CARD, bills().single().paymentMethod)
    }

    @Test
    fun `a payment that stops halfway leads to finishing it`() {
        val viewModel = toPay()
        viewModel.add(CONSULTATION)
        viewModel.chooseMethod(PaymentMethod.CASH)
        storedVisits.refuses = { true }

        assertFalse(viewModel.pay())
        assertEquals(VisitPage.FINISH, viewModel.page)
        assertEquals(UiMessage.UNEXPECTED, viewModel.message)

        storedVisits.refuses = { false }
        viewModel.finish()
        assertEquals(VisitPage.DONE, viewModel.page)
        assertEquals(1, payments())
    }

    @Test
    fun `services stay chosen when saving the bill fails halfway`() {
        val viewModel = toPay()
        viewModel.add(CONSULTATION)
        viewModel.payLater()
        viewModel.add(GROOMING)
        storedBills.refuses = { it.paymentStatus == PaymentStatus.UNPAID }

        assertFalse(viewModel.payLater())
        assertEquals(UiMessage.UNEXPECTED, viewModel.message)
        assertEquals(Money(250_000, Currency.IDR), viewModel.total)
        assertTrue(viewModel.hasUnsavedChanges)

        storedBills.refuses = { false }
        assertTrue(viewModel.payLater())
        assertEquals(Money(250_000, Currency.IDR), bills().single { it.paymentStatus == PaymentStatus.UNPAID }.total())
    }

    // How it was paid

    @Test
    fun `no method is picked on opening, after an undone payment or after correcting the notes`() {
        val viewModel = toPay()
        viewModel.add(CONSULTATION)
        assertNull(viewModel.method)
        viewModel.chooseMethod(PaymentMethod.QRIS)
        assertEquals(PaymentMethod.QRIS, viewModel.method)

        viewModel.editNotes()
        viewModel.closeForm()
        assertNull(viewModel.method)

        viewModel.chooseMethod(PaymentMethod.QRIS)
        viewModel.pay()
        viewModel.chooseMethod(PaymentMethod.CARD)
        assertNull(viewModel.method, "It is paid")
        viewModel.ask(VisitConfirm.UNDO)
        viewModel.changeUndoReason("Salah pilih")
        viewModel.confirm()
        assertEquals(VisitPage.PAY, viewModel.page)
        assertNull(viewModel.method)
    }

    @Test
    fun `a total that becomes zero forgets the method`() {
        val viewModel = toPay()
        viewModel.add(CONSULTATION)
        viewModel.chooseMethod(PaymentMethod.QRIS)
        viewModel.charge(CONSULTATION, "0")
        assertNull(viewModel.method)
        viewModel.useNormalPrice(CONSULTATION.toItem().serviceId)
        assertNull(viewModel.method)

        viewModel.chooseMethod(PaymentMethod.QRIS)
        viewModel.remove(CONSULTATION)
        viewModel.add(GROOMING)
        assertNull(viewModel.method)
    }

    @Test
    fun `paying without a method pays nothing and gives METHOD_REQUIRED`() {
        val viewModel = toPay()
        viewModel.add(CONSULTATION)

        assertFalse(viewModel.pay())

        assertEquals(UiMessage.METHOD_REQUIRED, viewModel.message)
        assertEquals(0, payments())
        assertTrue(bills().isEmpty())
        viewModel.chooseMethod(PaymentMethod.CASH)
        assertNull(viewModel.message)
    }

    @Test
    fun `paying stores the chosen method`() {
        PaymentMethod.entries.forEach { method ->
            val viewModel = toPay()
            viewModel.add(CONSULTATION)
            viewModel.chooseMethod(method)

            viewModel.pay()

            assertEquals(method, viewModel.visit!!.bill!!.paymentMethod)
            assertNull(viewModel.method)
        }
    }

    @Test
    fun `the Pomeranian follows the bill, and is silent when it can't be paid or something went wrong`() {
        val viewModel = toPay()
        fun payable() = viewModel.facts?.payable
        assertEquals(false, payable())
        viewModel.add(CONSULTATION)
        assertEquals(PageFacts.Pay(methodChosen = false, payable = true), viewModel.facts)
        viewModel.chooseMethod(PaymentMethod.CASH)
        assertEquals(PageFacts.Pay(methodChosen = true, payable = true), viewModel.facts)
        viewModel.charge(CONSULTATION, "0")
        assertEquals(false, payable())
        viewModel.charge(CONSULTATION, "5000")
        assertEquals(true, payable())

        storedBills.refuses = { true }
        viewModel.pay()
        assertNull(viewModel.facts)
        storedBills.refuses = { false }
        viewModel.pay()
        assertNull(viewModel.facts, "It is paid")
        assertNull(waiting().facts)
    }

    // Closing, cancelling and undoing

    @Test
    fun `closing without charge and cancelling wait for confirmation`() {
        val outcomes = mapOf(
            VisitConfirm.CLOSE_FREE to AppointmentStatus.COMPLETED,
            VisitConfirm.CANCEL to AppointmentStatus.CANCELLED
        )
        outcomes.forEach { (question, outcome) ->
            val viewModel = toPay()
            viewModel.add(CONSULTATION)
            viewModel.payLater()

            viewModel.ask(question)
            assertEquals(AppointmentStatus.AWAITING_PAYMENT, viewModel.status())
            viewModel.dismiss()
            assertEquals(AppointmentStatus.AWAITING_PAYMENT, viewModel.status())

            viewModel.ask(question)
            viewModel.confirm()
            assertEquals(outcome, viewModel.status())
            assertFalse(viewModel.hasUnsavedChanges)
        }
        assertTrue(bills().all { it.paymentStatus == PaymentStatus.VOIDED })
    }

    @Test
    fun `each question is asked only where it applies`() {
        val allowed = AppointmentStatus.entries.associateWith { status ->
            VisitConfirm.entries.filter { question ->
                val viewModel = open(visit(status))
                viewModel.add(CONSULTATION)
                viewModel.ask(question)
                viewModel.pendingConfirm == question
            }
        }
        assertEquals(
            mapOf(
                AppointmentStatus.SCHEDULED to listOf(VisitConfirm.CANCEL),
                AppointmentStatus.WAITING to listOf(VisitConfirm.CLOSE_FREE, VisitConfirm.CANCEL),
                AppointmentStatus.AWAITING_PAYMENT to listOf(VisitConfirm.CLOSE_FREE, VisitConfirm.CANCEL),
                AppointmentStatus.COMPLETED to emptyList(), // closed on an unknown day
                AppointmentStatus.CANCELLED to emptyList()
            ),
            allowed
        )
    }

    @Test
    fun `a payment can be undone with a reason, on the same day only`() {
        val viewModel = toPay()
        viewModel.add(CONSULTATION)
        viewModel.chooseMethod(PaymentMethod.CASH)
        viewModel.pay()
        assertTrue(viewModel.canUndoClose)

        viewModel.ask(VisitConfirm.UNDO)
        viewModel.confirm()
        assertEquals(UiMessage.UNDO_REASON_REQUIRED, viewModel.message)
        assertEquals(VisitConfirm.UNDO, viewModel.pendingConfirm)
        assertEquals(AppointmentStatus.COMPLETED, viewModel.status())

        viewModel.changeUndoReason("Salah pilih")
        viewModel.confirm()
        assertEquals(VisitPage.PAY, viewModel.page)
        assertEquals("Salah pilih", viewModel.visit!!.appointment.lastChangeReason)
        assertEquals(1, viewModel.quantity(CONSULTATION))
        assertEquals("", viewModel.undoReason)

        viewModel.chooseMethod(PaymentMethod.CASH)
        viewModel.pay()
        fixture.clock.set("2026-12-25T08:00")
        val nextDay = open(viewModel.id())
        assertFalse(nextDay.canUndoClose)
        nextDay.ask(VisitConfirm.UNDO)
        assertNull(nextDay.pendingConfirm)
    }

    // Failures

    @Test
    fun `reopening a visit closed without charge asks for its reason in its own words`() {
        val viewModel = waiting()
        viewModel.ask(VisitConfirm.CLOSE_FREE)
        viewModel.confirm()
        assertTrue(viewModel.closedFree)
        viewModel.ask(VisitConfirm.UNDO)

        viewModel.confirm()

        assertEquals(UiMessage.REOPEN_REASON_REQUIRED, viewModel.message)
    }

    @Test
    fun `a typed undo reason asks before it is dropped`() {
        val viewModel = toPay()
        viewModel.add(CONSULTATION)
        viewModel.chooseMethod(PaymentMethod.CASH)
        viewModel.pay()
        viewModel.ask(VisitConfirm.UNDO)
        viewModel.changeUndoReason("Salah tekan")
        assertTrue(viewModel.hasUnsavedChanges)

        viewModel.dismiss()
        assertTrue(viewModel.pendingDiscard)
        viewModel.keepTyping()
        assertEquals(VisitConfirm.UNDO, viewModel.pendingConfirm)
        assertEquals("Salah tekan", viewModel.undoReason)

        viewModel.dismiss()
        viewModel.discard()
        assertNull(viewModel.pendingConfirm)
        assertEquals("", viewModel.undoReason)
        assertFalse(viewModel.hasUnsavedChanges)
    }

    @Test
    fun `an action on a visit that changed meanwhile reloads it and says so`() {
        val viewModel = open(visit(AppointmentStatus.SCHEDULED))
        fixture.visits.cancel(viewModel.id())

        viewModel.arrive()

        assertEquals(UiMessage.UNEXPECTED, viewModel.message)
        assertEquals(VisitPage.CANCELLED, viewModel.page)
        assertFalse(viewModel.hasUnsavedChanges)
    }

    @Test
    fun `typed notes survive a failed save`() {
        val viewModel = waiting()
        viewModel.write()
        storedVisits.refuses = { true }

        viewModel.saveNotes()
        assertEquals(UiMessage.UNEXPECTED, viewModel.message)
        assertEquals(VisitPage.NOTES, viewModel.page)
        assertEquals("Flu", viewModel.notes.diagnosis)

        storedVisits.refuses = { false }
        viewModel.saveNotes()
        assertEquals(VisitPage.PAY, viewModel.page)
        assertEquals(1, fixture.records.listRecords().size)
    }
}
