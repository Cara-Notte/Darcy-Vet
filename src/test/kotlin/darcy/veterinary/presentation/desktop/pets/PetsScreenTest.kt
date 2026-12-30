package darcy.veterinary.presentation.desktop.pets

import java.time.LocalDate
import darcy.veterinary.domain.model.AppointmentStatus
import darcy.veterinary.presentation.desktop.newvisit.NewVisitViewModel
import darcy.veterinary.presentation.desktop.newvisit.NewVisitStep
import darcy.veterinary.presentation.desktop.newvisit.NewVisitScreen
import darcy.veterinary.presentation.desktop.SlowWork
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import darcy.veterinary.presentation.desktop.access.LockedContent
import darcy.veterinary.application.PetFinder
import darcy.veterinary.application.ReceiptService
import darcy.veterinary.domain.model.AppSettings
import darcy.veterinary.domain.model.ClinicDetails
import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.PaymentStatus
import darcy.veterinary.domain.model.toItem
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.presentation.desktop.DesktopRuntimeFactory
import darcy.veterinary.presentation.desktop.TestScreen
import darcy.veterinary.presentation.desktop.newvisit.PetFormState
import darcy.veterinary.presentation.desktop.shell.AppShell
import darcy.veterinary.presentation.desktop.shell.Screen
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.today.TodayFixture
import darcy.veterinary.presentation.desktop.visit.allergyList
import darcy.veterinary.presentation.print.FakeReceiptPrinter
import darcy.veterinary.presentation.print.ReceiptPrinting
import darcy.veterinary.repository.InvoiceRepository
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

/** The real screens inside the shell, worked with the mouse. */
class PetsScreenTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `saving a new pet lands on its page without asking about unsaved typing`() {
        val runtime = DesktopRuntimeFactory.sqlite(
            DatabaseConfig(tempDir.resolve("darcy-vet.db"), tempDir.resolve("backups")),
            printer = FakeReceiptPrinter()
        )
        val app = runtime.appRuntime
        val owner = app.ownerService.registerOwner("Sari Dewi", "0813999888")
        val viewModel = PetsViewModel(
            PetFinder(app.ownerService, app.patientService), app.ownerService, app.patientService
        )
        viewModel.startPetFor(owner)
        viewModel.changePet(PetFormState(name = "Coco", species = "CAT"))
        runtime.shell.open(Screen.Pets)

        TestScreen(1000, 650) { AppShell(runtime, pets = { viewModel }) }.use {
            it.doubleClick(it.mainButton())

            val pet = app.patientService.listPets().single()
            assertEquals(Screen.PetDetail(pet.id), runtime.shell.screen)
            assertFalse(runtime.shell.pendingLeave)
        }
    }

    @Test
    fun `it is on every paid bill, and the result stands with the one that was printed`() {
        val printer = FakeReceiptPrinter()
        val runtime = DesktopRuntimeFactory.sqlite(
            DatabaseConfig(tempDir.resolve("darcy-vet.db"), tempDir.resolve("backups")),
            printer = printer
        )
        val app = runtime.appRuntime
        app.settingsRepository.save(
            app.settingsRepository.load().copy(clinic = ClinicDetails(name = "Klinik Melati"), printerName = "Kasir")
        )
        val owner = app.ownerService.registerOwner("Sari Dewi", "0813999888")
        val pet = app.patientService.registerPet(owner.id, "Coco", "CAT").id
        fun bill() = app.billingService.createInvoice(pet, listOf(ClinicService.CONSULTATION.toItem())).id
        repeat(2) { app.billingService.markAsPaid(bill(), PaymentMethod.CASH) }
        bill()
        app.billingService.voidInvoice(bill())
        runtime.shell.open(Screen.PetDetail(pet))

        val print = IndonesianStrings.printReceipt
        val sent = IndonesianStrings.message(UiMessage.SENT_TO_PRINTER)
        TestScreen(1000, 1600) { AppShell(runtime) }.use {
            it.click(IndonesianStrings.billsTab(1))
            assertEquals(2, it.places(print).size)

            it.click(print)
            while (runtime.printing.busy) Thread.sleep(10)
            it.settle()

            assertEquals(1, printer.sent.size)
            val (first, second) = it.places(print)
            val result = it.places(sent).single()
            assertTrue(result.y > first.y && result.y < second.y)
        }
    }

    private val strings = IndonesianStrings

    private class Page(val fixture: TodayFixture, val viewModel: PetDetailViewModel, val printer: FakeReceiptPrinter) {
        val printing = ReceiptPrinting(
            ReceiptService(fixture.billing, fixture.patients, fixture.owners), printer,
            { AppSettings(clinic = ClinicDetails(name = "Klinik Melati"), printerName = "Kasir") }
        )
        val opened = mutableListOf<Screen>()
        var back = 0

        fun screen(height: Int = 700) =
            TestScreen(800, height) { PetDetailScreen(viewModel, printing, onBack = { back++ }) { opened += it } }
    }

    private fun pageOf(fixture: TodayFixture) = Page(
        fixture,
        PetDetailViewModel(
            fixture.milo.id, fixture.workspace, fixture.owners, fixture.patients, fixture.records, fixture.billing,
            fixture.visits, fixture.clock
        ),
        FakeReceiptPrinter()
    )

    private fun TodayFixture.bill() = billing.createInvoice(milo.id, listOf(ClinicService.CONSULTATION.toItem())).id

    private fun TodayFixture.record() =
        records.createRecord(milo.id, "Flu", "Istirahat", "", veterinarianName = "drh. Andi").id

    /** The tab's own button, which says its name and nothing of what is in the list. */
    private fun TestScreen.openBills(unpaid: Int = 0) = click(strings.billsTab(unpaid))

    @Test
    fun `the page opens on Catatan dokter`() {
        val fixture = TodayFixture()
        fixture.record()
        fixture.bill()
        pageOf(fixture).screen().use {
            assertTrue("Flu" in it.texts())
            assertFalse(strings.pay in it.texts())
        }
    }

    @Test
    fun `warnings too long for the top are in view in full at the top of each list`() {
        val fixture = TodayFixture()
        val many = (1..30).map { "Obat nomor $it" }
        repeat(5) { fixture.record() }
        val page = pageOf(fixture)
        page.screen().use {
            // Added while the list is already there.
            page.viewModel.editPet()
            page.viewModel.changePet(page.viewModel.petForm.copy(allergies = many.joinToString(", ")))
            page.viewModel.save()
            it.settle()
            // Said at the top, shortened, and in full as the first of the list.
            val places = it.places(strings.allergyList(many))
            assertEquals(2, places.size)
            assertEquals(listOf(true, true), it.whole(strings.allergyList(many)))
        }
    }

    @Test
    fun `Tagihan says how many are unpaid`() {
        val fixture = TodayFixture()
        val paid = fixture.bill()
        fixture.bill()
        fixture.bill()
        fixture.billing.markAsPaid(paid, PaymentMethod.CASH)
        pageOf(fixture).screen().use {
            assertTrue("Tagihan (2 belum dibayar)" in it.texts())
        }
        val none = TodayFixture()
        pageOf(none).screen().use {
            assertTrue("Tagihan" in it.texts())
        }
    }

    @Test
    fun `the tab stays after a payment, a correction and a print`() {
        val fixture = TodayFixture()
        fixture.record()
        fixture.bill()
        val page = pageOf(fixture)
        page.screen().use {
            it.openBills(1)
            it.click(strings.pay)
            it.click(strings.paymentMethod(PaymentMethod.CASH))
            it.pass(600)
            it.click(it.mainButton())
            assertEquals(PetTab.BILLS, page.viewModel.tab)

            it.click(strings.printReceipt)
            while (page.printing.busy) Thread.sleep(10)
            it.settle()
            assertEquals(1, page.printer.sent.size)
            assertEquals(PetTab.BILLS, page.viewModel.tab)
            assertTrue(strings.printReceipt in it.texts())

            it.click(strings.vetNotes)
            it.click(strings.correctRecord)
            it.click(strings.back)
            assertEquals(PetTab.NOTES, page.viewModel.tab)
        }
    }

    @Test
    fun `every action of today's page is still there and works`() {
        val fixture = TodayFixture()
        val coco = fixture.patients.registerPet(fixture.milo.ownerId, "Coco", "CAT")
        val recordId = fixture.record()
        fixture.records.updateRecord(recordId, "Pilek", "Istirahat", "", "drh. Andi")
        fixture.visit("2026-12-24T09:00")
        val paid = fixture.bill()
        fixture.billing.markAsPaid(paid, PaymentMethod.CASH)
        val page = pageOf(fixture)
        val viewModel = page.viewModel
        page.screen().use {
            // Edit the pet and the owner, both behind "Ubah data".
            it.click(strings.editData)
            it.click(strings.editPet)
            assertEquals(PetPage.EDIT_PET, viewModel.page)
            it.click(strings.back)
            it.click(strings.editData)
            it.click(strings.editOwner)
            assertEquals(PetPage.EDIT_OWNER, viewModel.page)
            it.click(strings.back)

            it.click(strings.newVisit)
            it.click(strings.addPetTitle)
            it.click("${strings.otherPets} (1)")
            it.click("Coco (${strings.species("CAT")})")

            it.click(strings.showPreviousVersions)
            assertTrue("Flu" in it.texts())
            it.click(strings.correctRecord)
            assertEquals(PetPage.EDIT_RECORD, viewModel.page)
            it.click(strings.back)

            it.click(strings.visitsTitle)
            it.click(strings.openVisit)

            it.openBills()
            it.click(strings.printReceipt)
            while (page.printing.busy) Thread.sleep(10)
            it.settle()
            assertEquals(1, page.printer.sent.size)
            it.click(strings.moreActions)
            it.click(strings.undoPayment)
            assertEquals(BillAction.UNDO, viewModel.question?.action)
            it.click(strings.back)

            viewModel.ask(paid, BillAction.UNDO)
            viewModel.changeUndoReason("Salah pilih")
            viewModel.confirm()
            it.settle()
            it.click(strings.pay)
            assertEquals(BillAction.PAY, viewModel.question?.action)
            it.click(strings.payDismiss)
            it.click(strings.moreActions)
            it.click(strings.voidBill)
            assertEquals(BillAction.VOID, viewModel.question?.action)
            it.click(strings.back)

            it.click(strings.back)
            assertEquals(1, page.back)
            assertEquals(
                listOf(
                    Screen.NewVisit(fixture.milo.id), Screen.AddPet(fixture.milo.ownerId), Screen.PetDetail(coco.id),
                    Screen.VisitDetail(viewModel.chart!!.appointments.single().id)
                ),
                page.opened
            )
        }
    }

    @Test
    fun `rare actions are under Lainnya and still ask first`() {
        val fixture = TodayFixture()
        val unpaid = fixture.bill()
        val page = pageOf(fixture)
        page.screen().use {
            it.openBills(1)
            assertFalse(strings.voidBill in it.texts())

            val more = it.places(strings.moreActions).single()
            it.pass(600)
            it.doubleClick(more)
            assertEquals(PaymentStatus.UNPAID, fixture.billing.getInvoice(unpaid).paymentStatus)
            assertEquals(null, page.viewModel.question)

            assertTrue(strings.voidBill in it.texts(), "the double-click leaves the menu open")
            val void = it.places(strings.voidBill).single()
            it.pass(600)
            it.doubleClick(void)
            assertEquals(BillAction.VOID, page.viewModel.question?.action)
            assertEquals(PaymentStatus.UNPAID, fixture.billing.getInvoice(unpaid).paymentStatus)

            it.pass(600)
            it.click(it.mainButton())
            assertEquals(PaymentStatus.VOIDED, fixture.billing.getInvoice(unpaid).paymentStatus)
        }
    }

    @Test
    fun `an old bill's payment still asks with the method, and a double-click never pays`() {
        val fixture = TodayFixture()
        val bill = fixture.bill()
        val page = pageOf(fixture)
        page.screen().use {
            it.openBills(1)
            val pay = it.places(strings.pay).single()
            it.pass(600)
            it.doubleClick(pay)

            assertEquals(BillAction.PAY, page.viewModel.question?.action)
            assertEquals(null, page.viewModel.method)
            assertEquals(listOf(false), it.enabled(strings.payConfirm))
            assertEquals(PaymentStatus.UNPAID, fixture.billing.getInvoice(bill).paymentStatus)

            it.click(strings.paymentMethod(PaymentMethod.QRIS))
            it.pass(600)
            it.doubleClick(it.mainButton())
            assertEquals(PaymentStatus.PAID, fixture.billing.getInvoice(bill).paymentStatus)
            // The second click did not reach what took the place of "Bayar".
            assertEquals(0, page.printer.sent.size)
            assertEquals(null, page.viewModel.question)
        }
    }

    @Test
    fun `tabs work by keyboard`() {
        val fixture = TodayFixture()
        val page = pageOf(fixture)
        page.screen().use {
            fun focused() = it.focused()?.first.orEmpty()
            var presses = 0
            while (strings.vetNotes !in focused() && presses++ < 20) it.press(Key.Tab)

            it.press(Key.DirectionRight)
            assertEquals(PetTab.VISITS, page.viewModel.tab)
            assertTrue(strings.visitsTitle in focused())
            it.press(Key.DirectionRight)
            it.press(Key.DirectionRight)
            assertEquals(PetTab.BILLS, page.viewModel.tab)
            it.press(Key.DirectionLeft)
            assertEquals(PetTab.VISITS, page.viewModel.tab)

            // Tab leaves the row of tabs as a whole.
            it.press(Key.Tab)
            assertFalse(strings.vetNotes in focused() || strings.billsTab(0) in focused())
            assertEquals(PetTab.VISITS, page.viewModel.tab)
        }
    }

    @Test
    fun `the tab and the place in the list survive a payment and locking`() {
        val fixture = TodayFixture()
        repeat(30) { fixture.bill() }
        val page = pageOf(fixture)
        var locked by mutableStateOf(false)
        TestScreen(800, 700) { LockedContent(locked) { PetDetailScreen(page.viewModel, page.printing) {} } }.use {
            it.openBills(30)
            it.scrollDown(40f, Offset(400f, 500f))
            fun place() = page.viewModel.place.scroll.getValue(PetTab.BILLS)
                .let { list -> list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset }
            val before = place()
            assertTrue(before.first > 0)

            locked = true
            it.settle()
            locked = false
            it.settle()
            assertEquals(PetTab.BILLS, page.viewModel.tab)
            assertEquals(before, place())

            // One that is in view, in the middle of the list.
            it.pass(600)
            it.click(it.places(strings.pay).first { place -> place.y in 380f..560f })
            it.click(strings.paymentMethod(PaymentMethod.CASH))
            it.pass(600)
            it.click(it.mainButton())
            assertEquals(before.first, place().first)
        }
    }

    @Test
    fun `back returns to the tab that was open, and opening a pet anew starts on Catatan dokter`() {
        val runtime = DesktopRuntimeFactory.sqlite(
            DatabaseConfig(tempDir.resolve("darcy-vet.db"), tempDir.resolve("backups")),
            printer = FakeReceiptPrinter()
        )
        val app = runtime.appRuntime
        val owner = app.ownerService.registerOwner("Sari Dewi", "0813999888")
        val coco = app.patientService.registerPet(owner.id, "Coco", "CAT").id
        runtime.shell.openFromMenu(Screen.Pets)
        runtime.shell.open(Screen.PetDetail(coco))

        TestScreen(1000, 700) { AppShell(runtime) }.use {
            it.click(strings.billsTab(0))
            assertTrue(strings.noBills in it.texts())
            // The next useful button of an empty list.
            runtime.shell.open(Screen.NewVisit(coco))
            it.settle()
            runtime.shell.back()
            it.settle()
            assertTrue(strings.noBills in it.texts())

            runtime.shell.openFromMenu(Screen.Pets)
            it.settle()
            runtime.shell.open(Screen.PetDetail(coco))
            it.settle()
            assertTrue(strings.noNotes in it.texts())
        }
    }

    @Test
    fun `a bill shows the price of each, the line's total and the normal price beside a changed one`() {
        val fixture = TodayFixture()
        fixture.billing.createInvoice(
            fixture.milo.id, listOf(ClinicService.CONSULTATION.toItem(2).copy(price = 80_000))
        )
        pageOf(fixture).screen().use {
            it.openBills(1)
            assertTrue("2 x Rp 80.000" in it.texts())
            // Of the line, and of the whole bill.
            assertEquals(2, it.places("Rp 160.000").size)
            assertTrue(IndonesianStrings.normalPrice("Rp 100.000") in it.texts())
        }
    }

    @Test
    fun `a paid bill without a method says so`() {
        lateinit var bills: InvoiceRepository
        val fixture = TodayFixture(wrapBills = { bills = it; it })
        val bill = fixture.billing.createInvoice(fixture.milo.id, listOf(ClinicService.CONSULTATION.toItem()))
        bills.save(bill.copy(paymentStatus = PaymentStatus.PAID))
        pageOf(fixture).screen().use {
            it.openBills()
            assertTrue("Cara bayar tidak dicatat" in it.texts())
        }
    }

    /** The search with answers that wait to be let through. */
    private class HeldSearch(val fixture: TodayFixture) {
        val held = mutableListOf<() -> Unit>()
        val work = SlowWork({ held += it }, { it() })
        fun answer() = held.removeAll { it(); true }
    }

    @Test
    fun `while a search is out the old rows open nothing, and they work once the answer is there`() {
        val fixture = TodayFixture()
        val coco = fixture.patients.registerPet(fixture.milo.ownerId, "Coco", "CAT")
        val search = HeldSearch(fixture)
        val viewModel = PetsViewModel(
            PetFinder(fixture.owners, fixture.patients), fixture.owners, fixture.patients, fixture.clock, search.work
        )
        val opened = mutableListOf<Screen>()
        viewModel.changeQuery("milo")
        search.answer()

        TestScreen(800, 700) { PetsScreen(viewModel) { opened += it } }.use {
            viewModel.changeQuery("coco")
            it.settle()

            it.click("Milo")
            var presses = 0
            while ("Milo" !in it.focused()?.first.orEmpty() && presses++ < 20) it.press(Key.Tab)
            it.press(Key.Enter)
            assertEquals(emptyList(), opened)

            search.answer()
            it.settle()
            it.click("Coco")
            assertEquals(listOf<Screen>(Screen.PetDetail(coco.id)), opened)
        }
    }

    @Test
    fun `a new visit picks no pet while a search is out`() {
        val fixture = TodayFixture()
        fixture.patients.registerPet(fixture.milo.ownerId, "Coco", "CAT")
        val search = HeldSearch(fixture)
        val viewModel = NewVisitViewModel(
            PetFinder(fixture.owners, fixture.patients), fixture.owners, fixture.patients, fixture.visits, null,
            fixture.clock, search.work
        )
        viewModel.changeQuery("milo")
        search.answer()

        TestScreen(900, 700) { NewVisitScreen(viewModel, {}, { _, _ -> }) }.use {
            viewModel.changeQuery("coco")
            it.settle()

            it.click("Milo")
            var presses = 0
            while ("Milo" !in it.focused()?.first.orEmpty() && presses++ < 20) it.press(Key.Tab)
            it.press(Key.Enter)
            assertEquals(NewVisitStep.PET, viewModel.step)

            search.answer()
            it.settle()
            it.click("Coco")
            assertEquals(NewVisitStep.WHEN, viewModel.step)
            assertEquals("Coco", viewModel.chosenPet?.petName)
        }
    }

    @Test
    fun `notes have their button at the right, and several are in view in the smallest window`() {
        val fixture = TodayFixture()
        repeat(4) { fixture.record() }
        TestScreen(798, 700) { PetDetailScreen(pageOf(fixture).viewModel, pageOf(fixture).printing) {} }.use {
            val button = it.places(strings.correctRecord).first()
            val note = it.places("Flu").first()
            assertTrue(button.x > note.x + 300, "$button beside $note")
            assertTrue(button.y < note.y + 60)
            assertTrue(it.whole("Flu").count { whole -> whole } >= 3)
        }
    }

    @Test
    fun `a clicked tab has the keyboard, so the arrows go on from it`() {
        val page = pageOf(TodayFixture())
        page.screen().use {
            it.click(strings.visitsTitle)
            assertTrue(strings.visitsTitle in it.focused()?.first.orEmpty())
            it.press(Key.DirectionRight)
            assertEquals(PetTab.BILLS, page.viewModel.tab)
        }
    }

    @Test
    fun `that another receipt is being sent is said on Tagihan only`() {
        val fixture = TodayFixture()
        val paid = fixture.bill()
        fixture.billing.markAsPaid(paid, PaymentMethod.CASH)
        val other = fixture.patients.registerPet(fixture.milo.ownerId, "Coco", "CAT").id
        val elsewhere = fixture.billing.createInvoice(other, listOf(ClinicService.CONSULTATION.toItem())).id
        fixture.billing.markAsPaid(elsewhere, PaymentMethod.CASH)
        val page = pageOf(fixture)
        // Never finishes.
        val printing = ReceiptPrinting(
            ReceiptService(fixture.billing, fixture.patients, fixture.owners), FakeReceiptPrinter(),
            { AppSettings(clinic = ClinicDetails(name = "Klinik Melati"), printerName = "Kasir") }, background = {}
        )
        printing.print(elsewhere, strings)
        TestScreen(800, 700) { PetDetailScreen(page.viewModel, printing) {} }.use {
            assertFalse(strings.sendingAnotherReceipt in it.texts())
            it.click(strings.billsTab(0))
            assertTrue(strings.sendingAnotherReceipt in it.texts())
        }
    }

    @Test
    fun `the date of birth is never broken in two`() {
        val fixture = TodayFixture()
        fixture.patients.updatePet(fixture.milo.id, "Milo", "CAT", dateOfBirth = LocalDate.of(2024, 5, 3))
        pageOf(fixture).screen().use {
            assertTrue(it.texts().any { text -> "lahir 3\u00A0Mei\u00A02024" in text })
        }
    }

    @Test
    fun `a cut name or email is in full in a tooltip, and one that fits has none`() {
        val long = "Si Belang Kecil Kesayangan Keluarga Besar Hadiningrat Jaya Sekali"
        val owner = "Raden Ajeng Kusumawardhani Prameswari Hadiningrat Putri Sekali Lagi"
        val email = "raden.ajeng.kusumawardhani.prameswari.hadiningrat@contoh-yang-panjang.id"
        val fixture = TodayFixture()
        fixture.patients.updatePet(fixture.milo.id, long, "CAT")
        fixture.owners.updateOwner(fixture.milo.ownerId, owner, "0812345678", email)
        pageOf(fixture).screen().use {
            for (text in listOf(long, owner, email)) {
                it.rest(it.places(text).single())
                assertEquals(2, it.places(text).size, text)
                it.rest(Offset(5f, 690f))
            }
        }
        val short = TodayFixture()
        pageOf(short).screen().use {
            it.rest(it.places("Milo").single())
            assertEquals(1, it.places("Milo").size)
        }
    }

    @Test
    fun `an empty tab has only its sentence, as the button is at the top`() {
        pageOf(TodayFixture()).screen().use {
            assertTrue(strings.noNotes in it.texts())
            assertEquals(1, it.places(strings.newVisit).size)
        }
    }

    @Test
    fun `a paid visit that is not finished shows three blocks and says Lunas, as on Hari Ini`() {
        val fixture = TodayFixture()
        val paid = fixture.visit("2026-12-24T09:00", AppointmentStatus.AWAITING_PAYMENT)
        fixture.billing.markAsPaid(fixture.visits.saveBill(paid, listOf(ClinicService.GROOMING.toItem())).id, PaymentMethod.CASH)
        fixture.visit("2026-12-23T09:00", AppointmentStatus.AWAITING_PAYMENT)
        val page = pageOf(fixture)
        page.viewModel.showTab(PetTab.VISITS)
        page.screen().use {
            assertEquals(listOf(3, 2), it.filledSteps())
            assertEquals(listOf(1, 1), listOf("Lunas", "Belum bayar").map { state -> it.places(state).size })
        }
    }

    @Test
    fun `an age is not parted from its unit at the end of a line`() {
        val fixture = TodayFixture()
        fixture.patients.updatePet(
            fixture.milo.id, "Milo", "CAT", dateOfBirth = fixture.clock.instant().atZone(fixture.clock.zone).toLocalDate().minusYears(3)
        )
        pageOf(fixture).screen().use { screen ->
            assertTrue(screen.texts().any { "3\u00A0tahun" in it }, screen.texts().toString())
        }
    }

    @Test
    fun `the keys on a note's button leave it in view`() {
        val fixture = TodayFixture()
        repeat(15) { fixture.records.createRecord(fixture.milo.id, "Catatan $it", "Istirahat", "", veterinarianName = null) }
        pageOf(fixture).screen().use { screen ->
            var presses = 0
            while (screen.focused()?.first != listOf(strings.correctRecord) && presses++ < 10) screen.press(Key.Tab)
            val button = checkNotNull(screen.focused())

            for (key in listOf(Key.DirectionDown, Key.DirectionUp, Key.MoveEnd)) {
                screen.press(key)
                assertEquals(button, screen.focused(), key.toString())
            }
        }
    }

    @Test
    fun `cancelled bills, with nothing on them to press, scroll by keyboard`() {
        val fixture = TodayFixture()
        repeat(15) { fixture.billing.voidInvoice(fixture.bill()) }
        pageOf(fixture).screen().use { screen ->
            screen.openBills()
            val status = strings.billStatus(PaymentStatus.VOIDED)
            fun places() = screen.places(status).map { it.y }
            val start = places()

            var presses = 0
            while (places() == start && presses++ < 10) {
                screen.press(Key.Tab)
                screen.press(Key.MoveEnd)
            }

            assertTrue(places() != start, "no key moved the list")
        }
    }
}
