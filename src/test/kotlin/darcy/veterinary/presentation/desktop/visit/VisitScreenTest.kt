package darcy.veterinary.presentation.desktop.visit

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import darcy.veterinary.application.ReceiptService
import darcy.veterinary.domain.model.AppSettings
import darcy.veterinary.domain.model.AppointmentStatus
import darcy.veterinary.domain.model.ClinicDetails
import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.ClinicService.CONSULTATION
import darcy.veterinary.domain.model.ClinicService.GROOMING
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.PaymentStatus
import darcy.veterinary.domain.model.VisitType
import darcy.veterinary.domain.model.toItem
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.presentation.desktop.DesktopRuntimeFactory
import darcy.veterinary.presentation.desktop.TestScreen
import darcy.veterinary.presentation.desktop.shell.AppShell
import darcy.veterinary.presentation.desktop.shell.Screen
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.today.TodayFixture
import darcy.veterinary.presentation.print.FakeReceiptPrinter
import darcy.veterinary.presentation.print.ReceiptPrinting
import darcy.veterinary.repository.InvoiceRepository
import java.nio.file.Path
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

/** The real screen, worked with the mouse and the keyboard. */
class VisitScreenTest {
    @TempDir
    lateinit var tempDir: Path

    private val fixture = TodayFixture()
    private var left = 0
    private val printer = FakeReceiptPrinter()
    private val printing = ReceiptPrinting(
        ReceiptService(fixture.billing, fixture.patients, fixture.owners), printer,
        { AppSettings(clinic = ClinicDetails(name = "Klinik Melati"), printerName = "Kasir") },
        background = { it() }
    )

    private fun viewModel(status: AppointmentStatus) =
        VisitViewModel(fixture.visit("2026-12-24T08:00", status), fixture.visits, fixture.workspace, fixture.prices, fixture.clock)

    private fun screen(viewModel: VisitViewModel) = TestScreen(900, 700) { VisitScreen(viewModel, printing, {}) { left++ } }

    private fun payments() = fixture.billing.listInvoices().sumOf { bill ->
        fixture.billing.listStatusHistory(bill.id).count { it.toStatus == PaymentStatus.PAID }
    }

    private fun paid(at: String = "2026-12-24T08:00"): VisitViewModel {
        val id = fixture.visit(at, AppointmentStatus.AWAITING_PAYMENT)
        return VisitViewModel(id, fixture.visits, fixture.workspace, fixture.prices, fixture.clock).apply { payCash() }
    }

    private fun VisitViewModel.payCash() {
        add(CONSULTATION)
        chooseMethod(PaymentMethod.CASH)
        pay()
    }

    private val print = IndonesianStrings.printReceipt
    private val sent = IndonesianStrings.message(UiMessage.SENT_TO_PRINTER)

    @Test
    fun `it is on a finished paid visit, and prints that bill`() {
        screen(paid()).use {
            it.click(print)

            assertEquals(1, printer.sent.size)
            assertTrue(sent in it.texts())
            assertEquals(0, left)
        }
    }

    @Test
    fun `it is not on an unpaid, cancelled or free one`() {
        val unpaid = viewModel(AppointmentStatus.AWAITING_PAYMENT)
        unpaid.add(CONSULTATION)
        val cancelled = viewModel(AppointmentStatus.WAITING)
        cancelled.ask(VisitConfirm.CANCEL)
        cancelled.confirm()
        val free = viewModel(AppointmentStatus.WAITING)
        free.ask(VisitConfirm.CLOSE_FREE)
        free.confirm()
        // Paid, but the app closed before the visit was finished.
        val id = fixture.visit("2026-12-24T09:00", AppointmentStatus.AWAITING_PAYMENT)
        fixture.billing.markAsPaid(fixture.visits.saveBill(id, listOf(GROOMING.toItem())).id, PaymentMethod.CASH)
        val unfinished = VisitViewModel(id, fixture.visits, fixture.workspace, fixture.prices, fixture.clock)

        listOf(unpaid, cancelled, free, unfinished).forEach { viewModel ->
            screen(viewModel).use { assertFalse(print in it.texts(), "${viewModel.page}") }
        }
        screen(unfinished).use {
            it.click(it.mainButton())
            assertTrue(print in it.texts())
        }
    }

    @Test
    fun `nothing prints by itself after payment`() {
        val viewModel = viewModel(AppointmentStatus.AWAITING_PAYMENT)
        viewModel.add(CONSULTATION)
        screen(viewModel).use {
            it.click(IndonesianStrings.paymentMethod(PaymentMethod.CASH))
            it.click(IndonesianStrings.paid)

            assertTrue(print in it.texts())
            assertTrue(printer.sent.isEmpty())
            assertFalse(printing.busy)
        }
    }

    @Test
    fun `a failed print leaves the visit Selesai and the button there`() {
        val viewModel = paid()
        printer.failure = IllegalStateException("jam")
        screen(viewModel).use {
            it.click(print)

            assertTrue(IndonesianStrings.message(UiMessage.PRINT_FAILED) in it.texts())
            assertEquals(AppointmentStatus.COMPLETED, viewModel.visit?.appointment?.status)
            assertEquals(1, payments())

            printer.failure = null
            it.click(print)
            assertTrue(sent in it.texts())
        }
    }

    @Test
    fun `the message from an earlier print is gone when another visit opens`() {
        val first = paid()
        val second = paid("2026-12-24T09:00")
        screen(first).use { it.click(print) }

        screen(second).use {
            assertTrue(print in it.texts())
            assertFalse(sent in it.texts())
        }
    }

    @Test
    fun `after a payment is undone and made again, the earlier result is not shown`() {
        val viewModel = paid()
        screen(viewModel).use {
            it.click(print)
            it.click(IndonesianStrings.undoPayment)
            viewModel.changeUndoReason("salah harga")
            it.settle()
            it.click(IndonesianStrings.undoPayment)
            assertEquals(VisitPage.PAY, viewModel.page)
            assertEquals(null, viewModel.method)
            assertEquals(listOf(false), it.enabled(IndonesianStrings.paid))

            viewModel.chooseMethod(PaymentMethod.CASH)
            viewModel.pay()
            it.settle()

            assertTrue(print in it.texts())
            assertFalse(sent in it.texts())
        }
    }

    @Test
    fun `see all opens the history, is gone while that is open, and never closes it`() {
        val owner = fixture.milo.ownerId
        val allergic = fixture.patients.registerPet(
            owner, "Coco", "CAT", allergies = List(40) { "Alergi panjang sekali nomor $it" }
        )
        val viewModel = VisitViewModel(
            fixture.visit("2026-12-24T08:00", AppointmentStatus.WAITING, allergic.id),
            fixture.visits, fixture.workspace, fixture.prices, fixture.clock
        )
        screen(viewModel).use {
            it.pass(600)
            it.doubleClick(it.places(IndonesianStrings.showAll).single())

            assertTrue(viewModel.historyOpen)
            assertFalse(IndonesianStrings.showAll in it.texts())
            it.click(IndonesianStrings.close)
            assertTrue(IndonesianStrings.showAll in it.texts())
        }
    }

    @Test
    fun `a visit closed without charge is reopened, not unpaid`() {
        val viewModel = viewModel(AppointmentStatus.WAITING)
        viewModel.ask(VisitConfirm.CLOSE_FREE)
        viewModel.confirm()
        screen(viewModel).use {
            val strings = IndonesianStrings
            assertTrue(strings.reopenVisit in it.texts())
            assertFalse(strings.undoPayment in it.texts())

            it.click(strings.reopenVisit)

            assertTrue(strings.reopenTitle in it.texts())
            assertTrue(strings.reopenBody in it.texts())
            assertFalse(strings.undoTitle in it.texts())
        }
    }

    @Test
    fun `double-clicking plus on a service not yet on the bill adds that one service, once`() {
        val strings = IndonesianStrings
        // Each of them, since which row moves under the mouse depends on where in the list it was.
        ClinicService.entries.forEach { service ->
            val viewModel = viewModel(AppointmentStatus.AWAITING_PAYMENT)
            screen(viewModel).use {
                val plus = it.buttonDescribed(strings.addOne(strings.service(service)))
                it.pass(600)
                it.doubleClick(plus, draw = true)

                assertEquals(listOf(service.toItem()), viewModel.draft.items)
            }
        }
    }

    @Test
    fun `plus on a service that is on the bill counts every quick press`() {
        val viewModel = viewModel(AppointmentStatus.AWAITING_PAYMENT)
        viewModel.add(CONSULTATION)
        screen(viewModel).use {
            val plus = it.buttonDescribed(IndonesianStrings.addOne(IndonesianStrings.service(CONSULTATION)))
            it.pass(600)
            it.doubleClick(plus)
            it.pass(100)
            it.click(plus)

            assertEquals(4, viewModel.quantity(CONSULTATION))
        }
    }

    @Test
    fun `a price is changed in its own box, and double-clicking save changes it once`() {
        val viewModel = viewModel(AppointmentStatus.AWAITING_PAYMENT)
        viewModel.add(CONSULTATION)
        screen(viewModel).use {
            val strings = IndonesianStrings
            it.click(strings.changePrice)
            viewModel.changePriceText("90.000")
            it.settle()
            assertTrue(strings.priceReadAs("Rp 90.000") in it.texts())

            it.pass(600)
            it.doubleClick(it.mainButton())

            assertEquals(null, viewModel.priceChange)
            assertEquals(null, viewModel.pendingConfirm)
            assertTrue(strings.normalPrice("Rp 100.000") in it.texts())
        }
    }

    @Test
    fun `a clinic without a priced service is told where prices are set`() {
        fixture.prices.changeCurrency(Currency.USD)
        screen(viewModel(AppointmentStatus.AWAITING_PAYMENT)).use {
            assertTrue(IndonesianStrings.noPricedServices in it.texts())
            assertFalse(IndonesianStrings.serviceSearchLabel in it.texts())
        }
    }

    @Test
    fun `the only service on a saved bill can be put back though nothing has a price now`() {
        fixture.prices.changeCurrency(Currency.USD)
        val id = fixture.visit("2026-12-24T08:00", AppointmentStatus.AWAITING_PAYMENT)
        val line = CONSULTATION.toItem()
        fixture.visits.saveBill(id, listOf(line))
        val viewModel = VisitViewModel(id, fixture.visits, fixture.workspace, fixture.prices, fixture.clock)
        screen(viewModel).use {
            val name = IndonesianStrings.service(CONSULTATION)
            it.pass(600)
            it.click(it.buttonDescribed(IndonesianStrings.removeOne(name)))
            it.pass(600)
            it.click(it.buttonDescribed(IndonesianStrings.addOne(name)))

            assertEquals(listOf(line), viewModel.draft.items)
        }
    }

    @Test
    fun `a search that finds nothing says so`() {
        val viewModel = viewModel(AppointmentStatus.AWAITING_PAYMENT)
        viewModel.serviceSearch = "tidak ada ini"
        screen(viewModel).use {
            assertTrue(IndonesianStrings.noMatches in it.texts())
        }
    }

    @Test
    fun `a very long bill can still be paid`() {
        val added = (1..40).map { fixture.prices.add("Layanan tambahan $it", 25_000) }
        val viewModel = viewModel(AppointmentStatus.AWAITING_PAYMENT)
        added.forEach { viewModel.add(it.id) }
        screen(viewModel).use {
            it.click(IndonesianStrings.paymentMethod(PaymentMethod.CASH))
            it.click(IndonesianStrings.paid)

            assertEquals(VisitPage.DONE, viewModel.page)
        }
    }

    @Test
    fun `double-clicking through a payment pays once and stays on the finished visit`() {
        val viewModel = viewModel(AppointmentStatus.AWAITING_PAYMENT)
        viewModel.add(CONSULTATION)
        screen(viewModel).use {
            // Nothing is picked beforehand, so the button does nothing until a method is.
            it.pass(600)
            it.doubleClick(it.places(IndonesianStrings.paid).single())
            assertEquals(VisitPage.PAY, viewModel.page)
            assertEquals(null, viewModel.message)
            it.pass(600)
            it.doubleClick(it.places(IndonesianStrings.paymentMethod(PaymentMethod.QRIS)).single())
            assertEquals(PaymentMethod.QRIS, viewModel.method)
            assertEquals(0, payments())
            it.pass(600)
            it.doubleClick(it.mainButton())
            assertEquals(VisitPage.DONE, viewModel.page)
            assertTrue("Cara bayar: QRIS" in it.texts())
            assertEquals(1, payments())
            assertEquals(0, left)

            it.pass(600)
            it.click(it.mainButton())
            assertEquals(1, left)
        }
    }

    @Test
    fun `Sudah dibayar is off until a method is picked, and none is picked on opening`() {
        val id = fixture.visit("2026-12-24T08:00", AppointmentStatus.AWAITING_PAYMENT)
        fixture.visits.saveBill(id, listOf(CONSULTATION.toItem()))
        val viewModel = open(id)
        screen(viewModel).use {
            assertEquals(null, viewModel.method)
            assertEquals(listOf(false), it.enabled(strings.paid))
            assertTrue(strings.message(UiMessage.METHOD_REQUIRED) in it.texts())

            it.click(strings.paymentMethod(PaymentMethod.CARD))

            assertEquals(listOf(true), it.enabled(strings.paid))
            assertEquals(0, payments())
        }
    }

    @Test
    fun `the second half of a double-click never pays, also when the mouse has moved to the button`() {
        val viewModel = viewModel(AppointmentStatus.AWAITING_PAYMENT)
        viewModel.add(CONSULTATION)
        screen(viewModel).use {
            val pay = it.places(strings.paid).single()
            val plus = it.buttonDescribed(strings.addOne(strings.service(CONSULTATION)))
            val minus = it.buttonDescribed(strings.removeOne(strings.service(CONSULTATION)))
            val first = it.places(strings.paymentMethod(PaymentMethod.CASH)).single()
            val second = it.places(strings.paymentMethod(PaymentMethod.QRIS)).single()
            for (at in listOf(first, plus, minus, second)) for (draw in listOf(true, false)) {
                it.pass(600)
                it.click(at, draw)
                it.pass(150)
                it.click(pay)
                assertEquals(VisitPage.PAY, viewModel.page)
                assertEquals(0, payments())
            }
            it.pass(600)
            it.click(pay)
            assertEquals(1, payments())
        }
    }

    @Test
    fun `a method and then Sudah dibayar, as fast as a hand goes, pays once`() {
        for (millis in listOf(250L, 350L, 450L)) {
            val viewModel = viewModel(AppointmentStatus.AWAITING_PAYMENT)
            viewModel.add(CONSULTATION)
            val before = payments()
            screen(viewModel).use {
                it.pass(600)
                it.click(it.places(strings.paymentMethod(PaymentMethod.QRIS)).single())
                it.pass(millis - 60)
                it.click(it.places(strings.paid).single())
                assertEquals(before + 1, payments(), "$millis")
            }
        }
    }

    @Test
    fun `pressed too soon after a method, Sudah dibayar works at the next press`() {
        val viewModel = viewModel(AppointmentStatus.AWAITING_PAYMENT)
        viewModel.add(CONSULTATION)
        screen(viewModel).use {
            val pay = it.places(strings.paid).single()
            it.pass(600)
            it.click(it.places(strings.paymentMethod(PaymentMethod.QRIS)).single())
            it.pass(40)
            it.click(pay)
            assertEquals(0, payments())
            it.pass(240)
            it.click(pay)
            assertEquals(1, payments())
        }
    }

    @Test
    fun `after a changed price Sudah dibayar works again within half a second, however often it is pressed`() {
        val viewModel = viewModel(AppointmentStatus.AWAITING_PAYMENT)
        viewModel.add(CONSULTATION)
        viewModel.chooseMethod(PaymentMethod.CASH)
        screen(viewModel).use {
            val pay = it.places(strings.paid).single()
            it.click(strings.changePrice)
            it.pass(600)
            it.click(it.mainButton())
            repeat(3) { _ ->
                it.pass(190)
                it.click(pay)
            }
            assertEquals(1, payments())
        }
    }

    @Test
    fun `a double-click on a method that slips to the button below it pays nothing`() {
        val viewModel = viewModel(AppointmentStatus.AWAITING_PAYMENT)
        viewModel.add(CONSULTATION)
        screen(viewModel).use {
            val method = it.places(strings.paymentMethod(PaymentMethod.CARD)).single()
            it.pass(600)
            // The lowest of the method, 24 below its middle, and the top of the button 8 below that.
            it.click(method + Offset(0f, 22f))
            assertEquals(PaymentMethod.CARD, viewModel.method)
            it.pass(300)
            it.click(method + Offset(0f, 36f))
            assertEquals(0, payments())
        }
    }

    @Test
    fun `once the bill is paid three steps are behind it, also before the visit is finished`() {
        assertEquals(3, stepsDone(AppointmentStatus.AWAITING_PAYMENT, isPaid = true))
        assertEquals(2, stepsDone(AppointmentStatus.AWAITING_PAYMENT, isPaid = false))
        assertEquals(4, stepsDone(AppointmentStatus.COMPLETED, isPaid = true))
    }

    @Test
    fun `a double-click on Sudah dibayar pays once and presses nothing on the finished page`() {
        for (draw in listOf(true, false)) {
            val viewModel = viewModel(AppointmentStatus.AWAITING_PAYMENT)
            viewModel.add(CONSULTATION)
            viewModel.chooseMethod(PaymentMethod.CASH)
            val before = payments()
            screen(viewModel).use {
                val pay = it.places(strings.paid).single()
                it.pass(600)
                it.doubleClick(pay, draw)
                it.pass(150)
                it.click(pay)

                assertEquals(VisitPage.DONE, viewModel.page)
                assertEquals(before + 1, payments())
                assertEquals(null, viewModel.pendingConfirm)
                assertTrue(printer.sent.isEmpty())
                assertEquals(0, left)
            }
        }
    }

    @Test
    fun `when the stored bill has changed the page says so and nothing is paid`() {
        val viewModel = viewModel(AppointmentStatus.AWAITING_PAYMENT)
        viewModel.add(CONSULTATION)
        screen(viewModel).use {
            it.click(strings.paymentMethod(PaymentMethod.CASH))
            fixture.visits.saveBill(viewModel.visit!!.appointment.id, listOf(GROOMING.toItem()))
            it.click(strings.paid)

            assertEquals(0, payments())
            assertEquals(listOf(true), it.whole(strings.message(UiMessage.BILL_CHANGED)))
            assertEquals(listOf(false), it.enabled(strings.paid))
            assertTrue("Rp 150.000" in it.texts())
        }
    }

    private val strings = IndonesianStrings

    private fun open(id: String) =
        VisitViewModel(id, fixture.visits, fixture.workspace, fixture.prices, fixture.clock)

    /** With more to be careful about than fits. */
    private fun careful() = fixture.patients.registerPet(
        fixture.milo.ownerId, "Si Belang Kecil Kesayangan Keluarga Besar Hadiningrat", "CAT", breed = "Persia",
        allergies = List(12) { "Alergi panjang nomor $it" }, medicalConditions = listOf("Gagal ginjal")
    ).id

    /** What the menu leaves of the smallest window. */
    private fun smallest(viewModel: VisitViewModel) = TestScreen(798, 700) { VisitScreen(viewModel, printing, {}) { left++ } }

    @Test
    fun `the total, the methods and the buttons are visible at 1024 x 700 with 12 services on the bill`() {
        val added = (1..12).map { fixture.prices.add("Pembersihan karang gigi dan pemeriksaan mulut nomor $it", 1_000_000) }
        val viewModel = open(fixture.visit("2026-12-24T08:00", AppointmentStatus.AWAITING_PAYMENT, careful()))
        added.forEach { viewModel.add(it.id) }
        smallest(viewModel).use {
            fun check(state: String) {
                val seen = PaymentMethod.entries.map(strings::paymentMethod) +
                    listOf(strings.total, "Rp 12.000.000", strings.payLater, strings.paid)
                seen.forEach { text -> assertEquals(listOf(true), it.whole(text), "$text, $state") }
            }
            check("nothing picked")
            it.click(strings.paymentMethod(PaymentMethod.QRIS))
            check("picked")
            viewModel.startPriceChange(added.first().id)
            it.settle()
            check("price box open")
            viewModel.dismissPrice()
            // Someone else changed the bill: the longest message there is here.
            fixture.visits.saveBill(viewModel.visit!!.appointment.id, listOf(GROOMING.toItem()))
            viewModel.pay()
            added.forEach { service -> viewModel.add(service.id) }
            viewModel.remove(GROOMING)
            fixture.visits.saveBill(viewModel.visit!!.appointment.id, added.map { service -> service.toItem() })
            viewModel.chooseMethod(PaymentMethod.CASH)
            viewModel.pay()
            it.settle()
            assertTrue(strings.message(UiMessage.BILL_CHANGED) in it.texts())
            check("an error showing")
        }
    }

    @Test
    fun `the price box does not cover the bill at 1024 x 700`() {
        val viewModel = viewModel(AppointmentStatus.AWAITING_PAYMENT)
        viewModel.add(CONSULTATION)
        TestScreen(1024, 700) { VisitScreen(viewModel, printing, {}) {} }.use {
            it.click(strings.changePrice)
            val bill = 1024 - 412
            assertTrue(it.places(strings.save).single().x < bill)
            assertTrue(it.texts().contains(strings.changePriceBody))
            // The window itself holds the room beside the box, so what is in it is looked at.
            assertTrue(it.places(strings.changePriceBody).single().x < bill)
        }
    }

    @Test
    fun `a new line is scrolled to in the bill, in the order they were added`() {
        val viewModel = viewModel(AppointmentStatus.AWAITING_PAYMENT)
        val added = (12 downTo 1).map { fixture.prices.add("Layanan $it", 25_000 + it.toLong()) }
        val shown = open(viewModel.visit!!.appointment.id)
        smallest(shown).use {
            added.forEach { service ->
                shown.add(service.id)
                it.settle()
                // Its amount stands in the services too, further to the left.
                assertTrue(it.whole("Rp ${"%,d".format(java.util.Locale.GERMANY, service.price)}").any { whole -> whole })
            }
            val right = it.places(strings.changePrice).map { place -> place.y }
            assertEquals(right.sorted(), right)
            assertEquals(added.map { service -> service.id }, shown.lines.map { line -> line.serviceId })
        }
    }

    @Test
    fun `a total of Rp 999,999,999,999 is whole and on one line`() {
        for ((currency, text) in listOf(Currency.IDR to "Rp 999.999.999.999", Currency.USD to "$9,999,999,999.99")) {
            val clinic = TodayFixture()
            if (currency == Currency.USD) clinic.prices.changeCurrency(currency)
            val most = clinic.prices.add("Operasi", 1_000_000_000)
            val less = clinic.prices.add("Kontrol", 999_999_999)
            val id = clinic.visit("2026-12-24T08:00", AppointmentStatus.AWAITING_PAYMENT)
            clinic.visits.saveBill(id, listOf(most.toItem(999), less.toItem()))
            val viewModel = VisitViewModel(id, clinic.visits, clinic.workspace, clinic.prices, clinic.clock)
            fun check(screen: TestScreen) {
                assertEquals(listOf(true), screen.whole(text))
                assertEquals(1, screen.lines(text))
            }
            smallest(viewModel).use {
                check(it)
                viewModel.chooseMethod(PaymentMethod.CASH)
                assertTrue(viewModel.pay())
                it.settle()
                check(it)
            }
        }
    }

    @Test
    fun `allergies are in view in every step, and so are the four steps`() {
        val pet = fixture.patients.registerPet(fixture.milo.ownerId, "Coco", "CAT", allergies = listOf("Penisilin")).id
        AppointmentStatus.entries.forEach { status ->
            val viewModel = open(fixture.visit("2026-12-24T08:00", status, pet))
            smallest(viewModel).use {
                it.scrollDown()
                assertEquals(listOf(true), it.whole("Alergi: Penisilin"), "$status")
                assertEquals(listOf(true), it.whole("Coco"), "$status")
                assertEquals(status != AppointmentStatus.CANCELLED, strings.status(AppointmentStatus.COMPLETED) in it.texts())
                if (status == AppointmentStatus.CANCELLED) assertTrue(strings.status(status) in it.texts())
            }
        }
    }

    @Test
    fun `past records can be read while writing notes`() {
        fixture.records.createRecord(fixture.milo.id, "Radang telinga", "Salep", "")
        val viewModel = viewModel(AppointmentStatus.WAITING)
        smallest(viewModel).use {
            it.click(it.buttonDescribed(strings.diagnosis))
            it.type("Flu")
            it.click(strings.pastRecords)
            assertEquals(listOf(true), it.whole("Radang telinga"))
            assertEquals("Flu", it.box(strings.diagnosis))

            it.pass(600)
            it.click(it.buttonDescribed(strings.diagnosis))
            it.type(" berat")
            assertTrue("Radang telinga" in it.texts())
            it.click(strings.close)
            assertEquals("Flu berat", it.box(strings.diagnosis))
            assertFalse("Radang telinga" in it.texts())
        }
    }

    @Test
    fun `past records take the place of the services on Bayar, and the bill stays`() {
        fixture.records.createRecord(fixture.milo.id, "Radang telinga", "Salep", "")
        val viewModel = viewModel(AppointmentStatus.AWAITING_PAYMENT)
        viewModel.add(CONSULTATION)
        smallest(viewModel).use {
            // A double-click opens them once.
            it.pass(600)
            it.doubleClick(it.places(strings.pastRecords).single())
            assertTrue(viewModel.historyOpen)
            assertEquals(listOf(true), it.whole("Radang telinga"))
            assertEquals(listOf(true), it.whole(strings.paid))
            assertFalse(strings.services in it.texts())

            it.click(strings.close)
            assertTrue(strings.services in it.texts())
            assertEquals(1, viewModel.quantity(CONSULTATION))
        }
    }

    @Test
    fun `after a step the keyboard is at the start of the next one`() {
        val viewModel = viewModel(AppointmentStatus.SCHEDULED)
        screen(viewModel).use {
            while (it.focused()?.first != listOf(strings.arrive)) it.press(Key.Tab)
            it.press(Key.Enter)
            assertEquals(VisitPage.NOTES, viewModel.page)
            it.press(Key.Enter)
            it.press(Key.Tab)
            assertTrue(it.hasFocus(strings.diagnosis))

            viewModel.skipNotes()
            it.settle()
            it.press(Key.Tab)
            assertTrue(it.hasFocus(strings.serviceSearchLabel))
        }
    }

    @Test
    fun `Bayar nanti goes to Hari Ini, also from the pet page, and the saved bill is there afterwards`() {
        val runtime = DesktopRuntimeFactory.sqlite(
            DatabaseConfig(tempDir.resolve("darcy-vet.db"), tempDir.resolve("backups")), printer = FakeReceiptPrinter()
        )
        val (pet, id) = with(runtime.appRuntime) {
            val pet = patientService.registerPet(ownerService.registerOwner("Budi", "0812").id, "Milo", "CAT")
            val id = visitService.startNow(pet.id, "Batuk", VisitType.GENERAL, null).id
            visitService.skipNotes(id)
            pet.id to id
        }
        TestScreen(1024, 700) { AppShell(runtime) }.use {
            runtime.shell.open(Screen.PetDetail(pet))
            runtime.shell.open(Screen.VisitDetail(id))
            it.settle()
            it.click(it.buttonDescribed(strings.addOne(strings.service(CONSULTATION))))
            it.click(strings.paymentMethod(PaymentMethod.CASH))
            assertTrue(strings.pomeranianPay(methodChosen = true) in it.texts())
            it.click(strings.payLater)

            assertEquals(Screen.Today, runtime.shell.screen)
            assertTrue(runtime.appRuntime.visitService.get(id).appointment.payLater)

            runtime.shell.open(Screen.VisitDetail(id))
            it.settle()
            assertTrue(strings.changePrice in it.texts())
            assertTrue(strings.pomeranianPay(methodChosen = false) in it.texts())
            assertEquals(listOf(false), it.enabled(strings.paid))
        }
    }

    @Test
    fun `double-clicking an arrival stops at the notes`() {
        val viewModel = viewModel(AppointmentStatus.SCHEDULED)
        screen(viewModel).use {
            it.doubleClick(it.mainButton())

            assertEquals(VisitPage.NOTES, viewModel.page)
            assertEquals(null, viewModel.message)
        }
    }

    @Test
    fun `finishing a visit that was already paid takes one click`() {
        val id = fixture.visit("2026-12-24T08:00", AppointmentStatus.AWAITING_PAYMENT)
        fixture.billing.markAsPaid(fixture.visits.saveBill(id, listOf(GROOMING.toItem())).id, PaymentMethod.CASH)
        val viewModel = VisitViewModel(id, fixture.visits, fixture.workspace, fixture.prices, fixture.clock)
        screen(viewModel).use {
            assertTrue("Cara bayar: Tunai" in it.texts())
            it.click(it.mainButton())

            assertEquals(VisitPage.DONE, viewModel.page)
            assertEquals(1, payments())
        }
    }

    @Test
    fun `the undo of a payment asks for a printed receipt back, reopening a free visit does not`() {
        val paid = viewModel(AppointmentStatus.AWAITING_PAYMENT)
        paid.add(CONSULTATION)
        paid.chooseMethod(PaymentMethod.CASH)
        paid.pay()
        screen(paid).use {
            it.click(IndonesianStrings.undoPayment)
            assertTrue(it.texts().any { text -> IndonesianStrings.receiptTakeBack in text })
        }

        val free = viewModel(AppointmentStatus.WAITING)
        free.ask(VisitConfirm.CLOSE_FREE)
        free.confirm()
        screen(free).use {
            it.click(IndonesianStrings.reopenVisit)
            assertFalse(it.texts().any { text -> IndonesianStrings.receiptTakeBack in text })
        }
    }

    @Test
    fun `a payment can be made with the keyboard alone, and Enter by habit does not pay`() {
        val viewModel = viewModel(AppointmentStatus.AWAITING_PAYMENT)
        screen(viewModel).use {
            // The search box, then the first service that is offered.
            it.press(Key.Tab)
            it.press(Key.Tab)
            it.press(Key.Enter)
            assertEquals(1, viewModel.quantity(CONSULTATION))
            // Its row has moved to the bill, and the focus with it.
            it.press(Key.Enter)
            assertEquals(2, viewModel.quantity(CONSULTATION))

            // From the services to the bill, the methods and the button.
            val order = mutableListOf<String>()
            while (IndonesianStrings.paymentMethod(PaymentMethod.CASH) !in order) {
                it.press(Key.Tab)
                order += it.focused()!!.first
            }
            val strings = IndonesianStrings
            assertEquals(
                listOf(
                    strings.addOne(strings.service(GROOMING)), strings.closeFree, strings.back, strings.changePrice,
                    strings.paymentMethod(PaymentMethod.CASH)
                ),
                order.filter { text ->
                    text in listOf(
                        strings.addOne(strings.service(GROOMING)), strings.closeFree, strings.back, strings.changePrice,
                        strings.paymentMethod(PaymentMethod.CASH)
                    )
                }
            )

            // By habit, once too often, and held down.
            it.press(Key.Enter)
            it.press(Key.Enter)
            it.press(Key.Spacebar)
            it.hold(Key.Enter)
            it.hold(Key.Spacebar)
            assertEquals(PaymentMethod.CASH, viewModel.method)
            assertEquals(0, payments())

            repeat(4) { _ -> it.press(Key.Tab) }
            assertEquals(listOf(strings.paid), it.focused()!!.first)
            it.hold(Key.Enter)
            assertEquals(1, payments())

            // Once too often again: nothing on the finished page has the keyboard yet.
            it.press(Key.Enter)
            it.press(Key.Spacebar)
            assertEquals(VisitPage.DONE, viewModel.page)
            assertEquals(null, viewModel.pendingConfirm)
            assertTrue(printer.sent.isEmpty())
            assertEquals(0, left)
        }
    }

    @Test
    fun `opening a visit from the list lands on its step, and unsaved notes ask before leaving`() {
        val runtime = DesktopRuntimeFactory.sqlite(
            DatabaseConfig(tempDir.resolve("darcy-vet.db"), tempDir.resolve("backups")),
            printer = FakeReceiptPrinter()
        )
        val id = with(runtime.appRuntime) {
            val owner = ownerService.registerOwner("Budi", "0812")
            val pet = patientService.registerPet(owner.id, "Milo", "CAT")
            visitService.startNow(pet.id, "Batuk", VisitType.GENERAL, null).id
        }
        lateinit var viewModel: VisitViewModel
        TestScreen(1200, 760) {
            AppShell(runtime, visit = { visitId ->
                with(runtime.appRuntime) {
                    VisitViewModel(visitId, visitService, clinicWorkspaceFacade, priceListService)
                }.also { viewModel = it }
            })
        }.use {
            runtime.shell.open(Screen.VisitDetail(id))
            it.settle()
            assertEquals(VisitPage.NOTES, viewModel.page)
            assertFalse(runtime.shell.hasUnsavedChanges())

            viewModel.changeNotes(NotesForm(diagnosis = "Flu"))
            runtime.shell.open(Screen.Today)

            assertTrue(runtime.shell.pendingLeave)
            assertEquals(Screen.VisitDetail(id), runtime.shell.screen)
        }
    }

    /** A visit whose bill was paid before the app closed, so that it still has to be finished. */
    private fun paidButOpen(): VisitViewModel {
        val id = fixture.visit("2026-12-24T08:00", AppointmentStatus.AWAITING_PAYMENT)
        fixture.billing.markAsPaid(fixture.visits.saveBill(id, listOf(GROOMING.toItem())).id, PaymentMethod.CASH)
        return VisitViewModel(id, fixture.visits, fixture.workspace, fixture.prices, fixture.clock)
    }

    @Test
    fun `undoing a payment is offered on the day it was paid, not on the day the visit was finished`() {
        val today = paidButOpen()
        val yesterday = paidButOpen()
        val undo = IndonesianStrings.undoPayment
        screen(today).use {
            it.click(it.mainButton())
            assertTrue(undo in it.texts())
        }

        fixture.clock.set("2026-12-25T08:00")
        screen(yesterday).use {
            it.click(it.mainButton())
            assertEquals(VisitPage.DONE, yesterday.page)
            assertFalse(undo in it.texts())
        }
    }

    @Test
    fun `a paid bill without a method says so on the finished visit`() {
        lateinit var bills: InvoiceRepository
        val old = TodayFixture(wrapBills = { bills = it; it })
        val id = old.visit("2026-12-24T08:00", AppointmentStatus.AWAITING_PAYMENT)
        bills.save(old.visits.saveBill(id, listOf(GROOMING.toItem())).copy(paymentStatus = PaymentStatus.PAID))
        old.visits.finish(id)
        val viewModel = VisitViewModel(id, old.visits, old.workspace, old.prices, old.clock)

        screen(viewModel).use {
            assertEquals(VisitPage.DONE, viewModel.page)
            assertTrue("Cara bayar tidak dicatat" in it.texts())
        }
    }

    @Test
    fun `a service taken off a bill is offered with the normal price beside its changed one`() {
        val id = fixture.visit("2026-12-24T08:00", AppointmentStatus.AWAITING_PAYMENT)
        fixture.visits.saveBill(id, listOf(CONSULTATION.toItem().copy(price = 80_000)))
        val viewModel = VisitViewModel(id, fixture.visits, fixture.workspace, fixture.prices, fixture.clock)
        viewModel.remove(CONSULTATION)
        screen(viewModel).use {
            assertEquals(emptyList(), viewModel.draft.items)
            assertEquals(1, it.places("Rp 80.000").size)
            // Only there: the other services are at their normal price.
            assertEquals(1, it.places(IndonesianStrings.normalPrice("Rp 100.000")).size)
        }
    }

    @Test
    fun `the price box is ready to type over, and Enter in it does nothing`() {
        val viewModel = viewModel(AppointmentStatus.AWAITING_PAYMENT)
        viewModel.add(CONSULTATION)
        screen(viewModel).use {
            it.click(IndonesianStrings.changePrice)
            it.type("170000")
            assertEquals("170000", viewModel.priceChange?.text)

            it.press(Key.Enter)
            assertEquals("170000", viewModel.priceChange?.text)
            assertFalse(viewModel.pendingDiscard)
            assertEquals(listOf(CONSULTATION.toItem()), viewModel.draft.items)

            it.click(IndonesianStrings.save)
            assertEquals(170_000, viewModel.draft.items.single().price)
        }
    }

    @Test
    fun `the cursor stays in the search when a service that was taken off comes back`() {
        val viewModel = viewModel(AppointmentStatus.AWAITING_PAYMENT)
        viewModel.add(CONSULTATION)
        viewModel.serviceSearch = "vaksin"
        screen(viewModel).use {
            viewModel.remove(CONSULTATION)
            it.settle()

            it.click(it.buttonDescribed(IndonesianStrings.serviceSearchLabel))
            repeat("vaksin".length) { _ -> it.press(Key.Backspace) }
            assertEquals("", viewModel.serviceSearch)
            it.press(Key.Spacebar)
            it.type("kon")

            assertEquals("kon", viewModel.serviceSearch)
            assertEquals(emptyList(), viewModel.draft.items)
        }
    }

    @Test
    fun `taking off a service that is still offered moves the keyboard focus to its plus`() {
        val viewModel = viewModel(AppointmentStatus.AWAITING_PAYMENT)
        viewModel.add(CONSULTATION)
        screen(viewModel).use {
            it.press(Key.Tab)
            it.press(Key.Tab) // the search box, and "−"
            it.press(Key.Enter)
            assertEquals(emptyList(), viewModel.draft.items)

            it.press(Key.Enter) // "+"
            assertEquals(1, viewModel.quantity(CONSULTATION))
        }
    }

    @Test
    fun `a total of zero has the button it names beside it, also under a long list`() {
        repeat(30) { fixture.prices.add("Layanan tambahan $it", 25_000) }
        val viewModel = viewModel(AppointmentStatus.AWAITING_PAYMENT)
        viewModel.add(CONSULTATION)
        viewModel.startPriceChange(CONSULTATION.toItem().serviceId)
        viewModel.changePriceText("0")
        viewModel.savePrice()
        screen(viewModel).use {
            val closeFree = IndonesianStrings.closeFree
            assertEquals(1, it.places(closeFree).size)

            it.click(it.mainButton())

            val message = it.places(IndonesianStrings.message(UiMessage.TOTAL_ZERO)).single()
            val button = it.places(closeFree).single { place -> abs(place.y - message.y) < 30 }
            assertTrue(button.x > message.x)
            it.pass(600)
            it.click(button)
            assertEquals(VisitConfirm.CLOSE_FREE, viewModel.pendingConfirm)
        }
    }

    /** Tab, and at each stop the key, until [done]. */
    private fun TestScreen.reachByKeys(key: Key, done: () -> Boolean): Boolean {
        repeat(20) {
            if (done()) return true
            press(Key.Tab)
            press(key)
        }
        return done()
    }

    private val longNote = (1..60).joinToString("\n") { "Baris $it" }

    @Test
    fun `earlier records that are longer than the window scroll by keyboard`() {
        repeat(12) {
            fixture.records.createRecord(fixture.milo.id, "Catatan $it", "Istirahat", "", veterinarianName = null)
        }
        smallest(viewModel(AppointmentStatus.WAITING)).use { screen ->
            screen.click(strings.pastRecords)
            fun hidden() = (0..11).map { "Catatan $it" }.filter { screen.whole(it) != listOf(true) }
            val before = hidden()
            assertTrue(before.isNotEmpty())

            assertTrue(screen.reachByKeys(Key.MoveEnd) { hidden() != before })
        }
    }

    @Test
    fun `a cancelled visit with a long note scrolls by keyboard`() {
        val id = fixture.visit("2026-12-24T08:00", AppointmentStatus.WAITING)
        open(id).apply {
            changeNotes(notes.copy(diagnosis = "Flu", treatment = "Istirahat", notes = longNote))
            saveNotes()
        }
        fixture.visits.cancel(id)
        val viewModel = open(id)
        smallest(viewModel).use { screen ->
            fun place() = screen.places(longNote).single().y
            val start = place()

            assertTrue(screen.reachByKeys(Key.MoveEnd) { place() != start })
        }
    }

    @Test
    fun `a paid bill with more lines than fit scrolls by keyboard`() {
        val added = (1..14).map { fixture.prices.add("Layanan nomor $it", 1_000) }
        val viewModel = open(fixture.visit("2026-12-24T08:00", AppointmentStatus.AWAITING_PAYMENT))
        added.forEach { viewModel.add(it.id) }
        viewModel.chooseMethod(PaymentMethod.CASH)
        viewModel.pay()
        smallest(viewModel).use { screen ->
            fun last() = screen.whole("Layanan nomor 14") == listOf(true)
            assertFalse(last())

            assertTrue(screen.reachByKeys(Key.MoveEnd, ::last))
        }
    }
}
