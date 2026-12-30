package darcy.veterinary.presentation.desktop.visit

import androidx.compose.runtime.remember
import darcy.veterinary.domain.model.AppAppearance
import darcy.veterinary.domain.model.AppLanguage
import darcy.veterinary.domain.model.AppSettings
import darcy.veterinary.domain.model.ClinicDetails
import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.PricedService
import darcy.veterinary.domain.model.ServiceName
import darcy.veterinary.domain.model.toItem
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.VisitType
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.presentation.desktop.DesktopRuntimeFactory
import darcy.veterinary.presentation.desktop.assertDialogOpaque
import darcy.veterinary.presentation.desktop.renderGallery
import darcy.veterinary.presentation.desktop.shell.AppShell
import darcy.veterinary.presentation.desktop.shell.Screen
import darcy.veterinary.presentation.desktop.text.EnglishStrings
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.theme.DarcyTheme
import darcy.veterinary.presentation.desktop.theme.DarkPalette
import darcy.veterinary.presentation.print.FakeReceiptPrinter
import darcy.veterinary.presentation.print.ReceiptPrinting
import java.nio.file.Path
import java.time.LocalDate
import kotlin.test.Test
import org.junit.jupiter.api.io.TempDir

/** Every status at the usual window size, and the crowded steps inside the shell in a small one. */
class VisitGalleryTest {
    @TempDir
    lateinit var tempDir: Path

    private val printer = FakeReceiptPrinter()

    private val runtime by lazy {
        DesktopRuntimeFactory.sqlite(
            DatabaseConfig(tempDir.resolve("darcy-vet.db"), tempDir.resolve("backups")),
            printer = printer
        )
    }

    private val visits get() = runtime.appRuntime.visitService

    private val milo by lazy { pet("Milo", "Budi Santoso", listOf("Penisilin"), emptyList()) }

    /** Names, warnings and records that are all too long to fit. */
    private val crowded by lazy {
        pet(
            "Si Belang Kecil Kesayangan Keluarga Besar Hadiningrat Jaya",
            "Raden Ajeng Kusumawardhani Prameswari Hadiningrat Putri",
            listOf(
                "Penisilin", "Amoksisilin", "Sefaleksin", "Ayam", "Daging sapi", "Gandum", "Ikan laut",
                "Obat kutu berbahan fipronil", "Vaksin rabies", "Debu", "Serbuk bunga", "Sampo beraroma"
            ),
            listOf("Diabetes", "Gagal ginjal kronis stadium dua", "Epilepsi", "Radang sendi di kedua kaki belakang")
        ).also { petId ->
            repeat(4) {
                runtime.appRuntime.medicalRecordService.createRecord(
                    petId, "Infeksi telinga kiri", "Tetes telinga dua kali sehari selama satu minggu",
                    "Kontrol lagi kalau masih gatal", veterinarianName = "drh. Andi"
                )
            }
        }
    }

    private fun pet(name: String, owner: String, allergies: List<String>, conditions: List<String>): String =
        with(runtime.appRuntime) {
            val ownerId = ownerService.registerOwner(owner, "0812${name.length}345678").id
            patientService.registerPet(
                ownerId, name, "CAT", allergies = allergies, medicalConditions = conditions
            ).id
        }

    private fun open(visitId: String) = VisitViewModel(visitId, visits, runtime.appRuntime.clinicWorkspaceFacade, runtime.appRuntime.priceListService)

    private fun booked(petId: String = milo) = open(
        visits.book(petId, LocalDate.now().plusDays(2).atTime(16, 30), "Batuk", VisitType.GENERAL, "drh. Andi").id
    )

    private fun waiting(petId: String = milo) =
        open(visits.startNow(petId, "Batuk sejak tiga hari", VisitType.GENERAL, "drh. Andi").id)

    private fun withNotes(petId: String = milo) = waiting(petId).apply {
        changeNotes(NotesForm("Flu kucing", "Antibiotik lima hari", "Minum yang banyak", "drh. Andi"))
        saveNotes()
    }

    private fun toPay(petId: String = milo) = withNotes(petId).apply {
        add(ClinicService.CONSULTATION)
        add(ClinicService.VACCINATION)
        add(ClinicService.VACCINATION)
    }

    private fun paid() = toPay().apply {
        chooseMethod(PaymentMethod.CASH)
        pay()
    }

    private fun draw(name: String, viewModel: VisitViewModel) =
        renderGallery("visit-$name") { VisitScreen(viewModel, runtime.printing, {}) {} }

    private fun drawInShell(name: String, viewModel: VisitViewModel, width: Int = 1000, height: Int = 650, density: Float = 1f) {
        renderGallery("visit-$name-shell", width, height, density) {
            val english = LocalStrings.current == EnglishStrings
            val dark = DarcyTheme.colors == DarkPalette
            remember {
                runtime.settings.setLanguage(if (english) AppLanguage.ENGLISH else AppLanguage.INDONESIAN)
                runtime.settings.setAppearance(if (dark) AppAppearance.DARK else AppAppearance.LIGHT)
                // The pictures share one runtime, so start each from a clean shell.
                runtime.shell.stay()
                runtime.shell.hasUnsavedChanges = { false }
                runtime.shell.open(Screen.VisitDetail(viewModel.visit!!.appointment.id))
            }
            AppShell(runtime, visit = { viewModel })
        }
    }

    @Test
    fun `every status`() {
        draw("scheduled", booked())
        draw("waiting", waiting())
        draw("to-pay", toPay())
        draw("done", paid())
        draw(
            "done-free",
            waiting().apply {
                skipNotes()
                ask(VisitConfirm.CLOSE_FREE)
                confirm()
            }
        )
        draw(
            "cancelled",
            withNotes().apply {
                ask(VisitConfirm.CANCEL)
                confirm()
            }
        )
        val stopped = toPay().apply { payLater() }.visit!!
        runtime.appRuntime.billingService.markAsPaid(stopped.bill!!.id, PaymentMethod.CASH)
        draw("already-paid", open(stopped.appointment.id))
        draw("not-found", open("APT-gone"))
    }

    @Test
    fun `the forms opened from a step`() {
        val moving = booked().apply { startReschedule() }
        draw("reschedule", moving)
        drawInShell("reschedule", moving)
        draw("edit-notes", paid().apply { editNotes() })
        draw("notes-missing", waiting().apply { saveNotes() })
    }

    @Test
    fun `the crowded steps in a small window`() {
        drawInShell("scheduled-long", booked(crowded))
        drawInShell("waiting-long", waiting(crowded).apply { saveNotes() })
        drawInShell("to-pay-long", toPay(crowded))
        drawInShell("waiting-history-long", waiting(crowded).apply { historyOpen = true })
        drawInShell("to-pay-history-long", toPay(crowded).apply { historyOpen = true })
        drawInShell("to-pay-empty-long", withNotes(crowded).apply { payLater() })
    }

    /** Fills the price list up to 40 services, one of them with a name of 60 characters. */
    private fun longPriceList(): PricedService {
        val prices = runtime.appRuntime.priceListService
        val long = prices.add("Pembersihan karang gigi dan pemeriksaan mulut anjing besar!!", 1_000_000_000)
        check((long.name as ServiceName.Typed).text.length == 60)
        repeat(40 - prices.billable().size) { prices.add("Layanan tambahan ${it + 1}", 25_000) }
        return long
    }

    private fun VisitViewModel.changedAndTwice() = apply {
        add(ClinicService.GROOMING)
        add(ClinicService.GROOMING)
        startPriceChange(ClinicService.GROOMING.toItem().serviceId)
        changePriceText("120.000")
        savePrice()
    }

    @Test
    fun `a bill with a changed price, two of a service and a long price list`() {
        val long = longPriceList()
        val changed = withNotes().changedAndTwice().apply { add(long.id) }
        draw("bill-changed", changed)
        drawInShell("bill-changed", changed, width = 1024, height = 700)
        drawInShell("bill-empty", withNotes(), width = 1024, height = 700)
        drawInShell("bill-search-none", withNotes().apply { serviceSearch = "tidak ada ini" }, 1024, 700)
        val zero = withNotes().apply {
            add(ClinicService.CONSULTATION)
            startPriceChange(ClinicService.CONSULTATION.toItem().serviceId)
            changePriceText("0")
            savePrice()
            pay()
        }
        drawInShell("bill-zero", zero, width = 1024, height = 700)
        drawInShell("bill-zero-small", zero)
        val takenOff = withNotes().changedAndTwice().apply {
            payLater()
            repeat(2) { remove(ClinicService.GROOMING) }
            // Finds it by its name in either language.
            serviceSearch = "r"
        }
        drawInShell("bill-taken-off", takenOff, width = 1024, height = 700)
        val done = withNotes().changedAndTwice().apply {
            add(long.id)
            chooseMethod(PaymentMethod.CASH)
        }
        drawInShell("bill-method", done, width = 1024, height = 700)
        done.pay()
        drawInShell("bill-done", done, width = 1024, height = 700)
        draw("bill-done", done)
        val everything = withNotes().apply {
            runtime.appRuntime.priceListService.billable().forEach { add(it.id) }
            chooseMethod(PaymentMethod.CASH)
        }
        drawInShell("bill-everything", everything, width = 1024, height = 700)
        everything.pay()
        drawInShell("bill-everything-done", everything, width = 1024, height = 700)

        val typing = withNotes().changedAndTwice().apply {
            startPriceChange(ClinicService.GROOMING.toItem().serviceId)
            changePriceText("1.000.000.001")
            savePrice()
        }
        drawInShell("bill-price-box-wrong", typing, width = 1024, height = 700)
        assertDialogOpaque("visit-bill-price-box-wrong-shell")
        typing.changePriceText("175000")
        drawInShell("bill-price-box", typing, width = 1024, height = 700)
    }

    /** The same visit as in piksel-bayar.png, and what else can be on that page. */
    @Test
    fun `Bayar as it was drawn, at every size and with the most there can be`() {
        val prices = runtime.appRuntime.priceListService
        runtime.appRuntime.settingsRepository.run {
            save(load().copy(clinic = ClinicDetails(name = "Klinik Hewan Melati")))
        }
        runtime.settings.reload()
        prices.add("Potong kuku", 40_000)
        val bruno = with(runtime.appRuntime) {
            patientService.registerPet(ownerService.registerOwner("Sari Dewi", "0813-2222-1111").id, "Bruno", "DOG", "Beagle").id
        }
        val drawn = waiting(bruno).apply {
            skipNotes()
            add(ClinicService.CONSULTATION)
            add(ClinicService.VACCINATION)
            startPriceChange(ClinicService.VACCINATION.toItem().serviceId)
            changePriceText("200.000")
            savePrice()
        }
        drawInShell("bayar-unpicked", drawn, 1024, 700)
        drawn.chooseMethod(PaymentMethod.QRIS)
        drawInShell("bayar-drawing", drawn, 1200, 760)
        drawInShell("bayar-drawing-1024", drawn, 1024, 700)
        drawInShell("bayar-drawing-125", drawn, 1024, 700, density = 1.25f)
        drawInShell("bayar-drawing-150", drawn, 1024, 700, density = 1.5f)
        // Someone else changed it meanwhile.
        visits.saveBill(drawn.visit!!.appointment.id, listOf(ClinicService.GROOMING.toItem()))
        drawn.pay()
        drawInShell("bayar-changed", drawn, 1024, 700)
        drawn.chooseMethod(PaymentMethod.QRIS)
        drawn.pay()
        drawInShell("bayar-done", drawn, 1200, 760)
        drawInShell("bayar-done-1024", drawn, 1024, 700)

        val long = prices.add("Pembersihan karang gigi dan pemeriksaan mulut anjing besar!!", 1_000_000_000)
        val others = List(12) { prices.add("Layanan tambahan ${it + 1}", 25_000) }
        val most = withNotes(crowded).apply {
            others.forEach { add(it.id) }
            repeat(999) { add(long.id) }
            startPriceChange(long.id)
            changePriceText("999999999")
            savePrice()
        }
        drawInShell("bayar-most", most, 1024, 700)
        most.startPriceChange(most.lines.first().serviceId)
        drawInShell("bayar-most-price", most, 1024, 700)
        most.dismissPrice()
        most.historyOpen = true
        drawInShell("bayar-most-history", most, 1024, 700)
    }

    /** Prints with the real print thread, and waits for what became of it. */
    private fun print(viewModel: VisitViewModel) {
        val app = runtime.appRuntime
        app.settingsRepository.save(
            app.settingsRepository.load()
                .copy(clinic = ClinicDetails(name = "Klinik Melati"), printerName = "Kasir")
        )
        runtime.printing.print(viewModel.visit!!.bill!!.id, IndonesianStrings)
        while (runtime.printing.busy) Thread.sleep(10)
    }

    @Test
    fun `the finished visit with its receipt`() {
        val done = paid()
        for ((width, height) in listOf(1024 to 700, 1000 to 650)) {
            print(done)
            drawInShell("receipt-sent-${width}x$height", done, width, height)
            printer.names = emptyList()
            print(done)
            // The longest thing that can be said, together with what saving the notes says.
            drawInShell("receipt-missing-${width}x$height", done, width, height)
            printer.names = listOf("Kasir")
        }
        done.editNotes()
        done.changeNotes(done.notes.copy(notes = "Kontrol minggu depan"))
        done.saveNotes()
        printer.names = emptyList()
        print(done)
        drawInShell("receipt-missing-saved", done)
    }

    @Test
    fun `the finished visit while another receipt is being sent`() {
        val done = paid()
        val other = paid()
        // Never finishes, so that it is still out in the picture.
        val printing = ReceiptPrinting(
            runtime.appRuntime.receiptService, printer,
            { AppSettings(clinic = ClinicDetails(name = "Klinik Melati"), printerName = "Kasir") },
            background = {}
        )
        printing.print(other.visit!!.bill!!.id, IndonesianStrings)
        // The width that the menu leaves in the smallest window.
        renderGallery("visit-receipt-other", width = 780, height = 650) { VisitScreen(done, printing, {}) {} }
    }

    @Test
    fun `no priced service`() {
        runtime.appRuntime.priceListService.changeCurrency(Currency.USD)
        drawInShell("bill-no-prices", withNotes(), width = 1024, height = 700)
    }

    @Test
    fun `the questions`() {
        fun question(name: String, viewModel: VisitViewModel, question: VisitConfirm) {
            viewModel.ask(question)
            if (question == VisitConfirm.UNDO) viewModel.confirm() // with no reason yet
            drawInShell("ask-$name", viewModel)
            assertDialogOpaque("visit-ask-$name-shell")
        }
        question("close-free", toPay(), VisitConfirm.CLOSE_FREE)
        question("cancel", booked(), VisitConfirm.CANCEL)
        question("undo", paid(), VisitConfirm.UNDO)
        question("arrive-early", booked(), VisitConfirm.ARRIVE_EARLY)
    }
}
