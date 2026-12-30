package darcy.veterinary.presentation.desktop.components

import androidx.compose.foundation.layout.Column
import darcy.veterinary.application.ReceiptService
import darcy.veterinary.domain.model.AppSettings
import darcy.veterinary.domain.model.AppointmentStatus
import darcy.veterinary.domain.model.ClinicDetails
import darcy.veterinary.domain.model.ClinicService.CONSULTATION
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.VisitType
import darcy.veterinary.domain.model.toItem
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.infrastructure.memory.InMemorySettingsRepository
import darcy.veterinary.presentation.desktop.DesktopRuntimeFactory
import darcy.veterinary.presentation.desktop.TestScreen
import darcy.veterinary.presentation.desktop.pets.PetDetailScreen
import darcy.veterinary.presentation.desktop.pets.PetDetailViewModel
import darcy.veterinary.presentation.desktop.settings.ReceiptSettingsScreen
import darcy.veterinary.presentation.desktop.settings.ReceiptSettingsViewModel
import darcy.veterinary.presentation.desktop.pets.PetTab
import darcy.veterinary.presentation.desktop.shell.AppShell
import darcy.veterinary.presentation.desktop.shell.Screen
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.today.TodayFixture
import darcy.veterinary.presentation.desktop.visit.VisitScreen
import darcy.veterinary.presentation.desktop.visit.VisitViewModel
import darcy.veterinary.presentation.print.FakeReceiptPrinter
import darcy.veterinary.presentation.print.ReceiptPrinting
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.io.TempDir

class PrintReceiptButtonTest {
    @TempDir
    lateinit var tempDir: Path

    private val fixture = TodayFixture()
    private val printer = FakeReceiptPrinter()
    private var settings = AppSettings(clinic = ClinicDetails(name = "Klinik Melati"), printerName = "Kasir")

    /** Set to keep jobs in [jobs] until the test runs them. */
    private var held = false
    private val jobs = mutableListOf<() -> Unit>()
    private val printing = ReceiptPrinting(
        ReceiptService(fixture.billing, fixture.patients, fixture.owners), printer, { settings },
        background = { if (held) jobs += it else it() }
    )
    private val setups = mutableListOf<UiMessage>()
    private val print = IndonesianStrings.printReceipt
    private val sent = IndonesianStrings.message(UiMessage.SENT_TO_PRINTER)

    private fun paidBill(): String {
        val bill = fixture.billing.createInvoice(fixture.milo.id, listOf(CONSULTATION.toItem()))
        return fixture.billing.markAsPaid(bill.id, PaymentMethod.CASH).id
    }

    private fun screen(vararg bills: String) = TestScreen(600, 400) {
        Column {
            bills.forEach {
                PrintReceiptButton(it, printing) { notice -> setups += notice }
                PrintStatus(it, printing)
            }
        }
    }

    @Test
    fun `a double click prints once`() {
        screen(paidBill()).use {
            val button = it.places(print).single()
            it.pass(600)
            it.doubleClick(button)

            assertEquals(1, printer.sent.size)

            // A later click is meant, and prints again.
            it.pass(600)
            it.click(button)
            assertEquals(2, printer.sent.size)
        }
    }

    @Test
    fun `with something left to set up it sends the user there and prints nothing`() {
        settings = settings.copy(printerName = null)
        screen(paidBill()).use {
            it.click(print)

            assertEquals(listOf(UiMessage.PRINTER_NOT_CHOSEN), setups)
            assertTrue(printer.sent.isEmpty())
        }
    }

    @Test
    fun `while a job is out every button is locked, and only its bill says so`() {
        held = true
        screen(paidBill(), paidBill()).use {
            it.click(print)

            assertEquals(listOf(false, false), it.enabled(print))
            val (first, second) = it.places(print)
            val busy = it.places(IndonesianStrings.sendingToPrinter).single()
            assertTrue(busy.y > first.y && busy.y < second.y)

            jobs.single()()
            it.settle()
            assertEquals(listOf(true, true), it.enabled(print))
            val result = it.places(sent).single()
            assertTrue(result.y > it.places(print)[0].y && result.y < it.places(print)[1].y)
        }
    }

    @Test
    @Timeout(60)
    fun `it opens the settings page with the notice, and Kembali returns to the visit`() {
        val runtime = DesktopRuntimeFactory.sqlite(
            DatabaseConfig(tempDir.resolve("darcy-vet.db"), tempDir.resolve("backups")),
            printer = printer
        )
        val visitId = with(runtime.appRuntime) {
            val owner = ownerService.registerOwner("Budi", "0812")
            val pet = patientService.registerPet(owner.id, "Milo", "CAT")
            val id = visitService.startNow(pet.id, "Batuk", VisitType.GENERAL, null).id
            visitService.skipNotes(id)
            visitService.saveBill(id, listOf(CONSULTATION.toItem()))
            visitService.pay(id, PaymentMethod.CASH)
            id
        }
        runtime.shell.open(Screen.VisitDetail(visitId))
        lateinit var page: ReceiptSettingsViewModel
        TestScreen(1000, 650) {
            AppShell(runtime, receiptSettings = { notice ->
                ReceiptSettingsViewModel(
                    runtime.appRuntime.settingsRepository, printer, runtime.printing,
                    { runtime.appRuntime.priceListService.currency }, notice, background = { it() }
                ).also { page = it }
            })
        }.use {
            it.click(print)

            assertEquals(Screen.ReceiptSettings(UiMessage.CLINIC_NAME_MISSING), runtime.shell.screen)
            assertTrue(IndonesianStrings.message(UiMessage.CLINIC_NAME_MISSING) in it.texts())

            page.change(page.form!!.copy(name = "Klinik Melati", printerName = "Kasir"))
            page.save()
            it.settle()
            it.click(IndonesianStrings.back)
            assertEquals(Screen.VisitDetail(visitId), runtime.shell.screen)

            it.click(print)
            while (runtime.printing.busy) Thread.sleep(10)
            it.settle()
            assertEquals(1, printer.sent.size)
            assertTrue(sent in it.texts())
        }
    }

    private val another = IndonesianStrings.sendingAnotherReceipt

    @Test
    fun `a finished visit says that another receipt is still being sent, until it is`() {
        val visitId = fixture.visit("2026-12-24T08:00", AppointmentStatus.AWAITING_PAYMENT)
        fixture.visits.saveBill(visitId, listOf(CONSULTATION.toItem()))
        fixture.visits.pay(visitId, PaymentMethod.CASH)
        val viewModel = VisitViewModel(visitId, fixture.visits, fixture.workspace, fixture.prices, fixture.clock)
        held = true
        printing.print(paidBill(), IndonesianStrings)
        TestScreen(900, 700) { VisitScreen(viewModel, printing, {}) {} }.use {
            assertEquals(listOf(false), it.enabled(print))
            assertTrue(another in it.texts())

            jobs.removeLast()()
            it.settle()
            assertEquals(listOf(true), it.enabled(print))
            assertFalse(another in it.texts())
            assertFalse(sent in it.texts())

            // Its own receipt is not another one.
            it.click(print)
            assertTrue(IndonesianStrings.sendingToPrinter in it.texts())
            assertFalse(another in it.texts())
        }
    }

    private fun petPage() = PetDetailViewModel(
        fixture.milo.id, fixture.workspace, fixture.owners, fixture.patients, fixture.records, fixture.billing,
        fixture.visits, fixture.clock
    )

    private fun petScreen() = petPage().apply { showTab(PetTab.BILLS) }.let { page -> TestScreen(900, 1400) { PetDetailScreen(page, printing) {} } }

    @Test
    fun `a pet page with several bills says once that another receipt is still being sent`() {
        val bills = List(3) { paidBill() }
        held = true
        printing.print(bills.first(), IndonesianStrings)
        petScreen().use {
            assertEquals(listOf(false, false, false), it.enabled(print))
            assertEquals(1, it.places(another).size)
            assertEquals(1, it.places(IndonesianStrings.sendingToPrinter).size)

            jobs.removeLast()()
            it.settle()
            assertFalse(another in it.texts())
            assertEquals(1, it.places(sent).size)
        }
    }

    @Test
    fun `a pet page without a locked button of another bill says nothing about it`() {
        val bill = paidBill()
        held = true
        printing.print(bill, IndonesianStrings)
        petScreen().use {
            assertTrue(IndonesianStrings.sendingToPrinter in it.texts())
            assertFalse(another in it.texts())
        }
    }

    @Test
    fun `the sample button says that a receipt is still being sent`() {
        held = true
        printing.print(paidBill(), IndonesianStrings)
        val page = ReceiptSettingsViewModel(
            InMemorySettingsRepository().apply { save(settings) }, printer, printing, { Currency.IDR },
            background = { it() }
        )
        TestScreen(900, 1200) { ReceiptSettingsScreen(page) {} }.use {
            assertEquals(listOf(false), it.enabled(IndonesianStrings.printSample))
            assertTrue(another in it.texts())

            jobs.removeLast()()
            it.settle()
            assertFalse(another in it.texts())

            it.click(IndonesianStrings.printSample)
            assertTrue(IndonesianStrings.sendingToPrinter in it.texts())
            assertFalse(another in it.texts())
        }
    }

    @Test
    fun `undoing a payment on the pet page clears what was said about its receipt`() {
        paidBill()
        val page = petPage().apply { showTab(PetTab.BILLS) }
        TestScreen(900, 1000) { PetDetailScreen(page, printing) {} }.use {
            it.click(print)
            assertTrue(sent in it.texts())

            it.click(IndonesianStrings.moreActions)
            it.click(IndonesianStrings.undoPayment)
            page.changeUndoReason("salah harga")
            it.settle()
            it.click(IndonesianStrings.undoPayment)
            assertFalse(sent in it.texts())

            it.click(IndonesianStrings.pay)
            it.click(IndonesianStrings.paymentMethod(PaymentMethod.CASH))
            it.click(IndonesianStrings.payConfirm)
            assertTrue(print in it.texts())
            assertFalse(sent in it.texts())
        }
    }

    @Test
    @Timeout(60)
    fun `on the pet page it leads to the settings page too, and Kembali returns to the pet`() {
        val runtime = DesktopRuntimeFactory.sqlite(
            DatabaseConfig(tempDir.resolve("darcy-vet.db"), tempDir.resolve("backups")),
            printer = printer
        )
        val petId = with(runtime.appRuntime) {
            val owner = ownerService.registerOwner("Budi", "0812")
            val pet = patientService.registerPet(owner.id, "Milo", "CAT")
            billingService.markAsPaid(
                billingService.createInvoice(pet.id, listOf(CONSULTATION.toItem())).id, PaymentMethod.CASH
            )
            pet.id
        }
        runtime.shell.open(Screen.PetDetail(petId))
        TestScreen(1000, 1200) {
            AppShell(runtime, receiptSettings = { notice ->
                ReceiptSettingsViewModel(
                    runtime.appRuntime.settingsRepository, printer, runtime.printing,
                    { runtime.appRuntime.priceListService.currency }, notice, background = { it() }
                )
            })
        }.use {
            it.click(IndonesianStrings.billsTab(0))
            it.click(print)

            assertEquals(Screen.ReceiptSettings(UiMessage.CLINIC_NAME_MISSING), runtime.shell.screen)
            assertTrue(IndonesianStrings.message(UiMessage.CLINIC_NAME_MISSING) in it.texts())
            assertTrue(printer.sent.isEmpty())

            it.click(IndonesianStrings.back)
            assertEquals(Screen.PetDetail(petId), runtime.shell.screen)
            assertTrue(print in it.texts())
        }
    }
}
