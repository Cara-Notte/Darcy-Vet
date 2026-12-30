package darcy.veterinary.presentation.desktop.pets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import darcy.veterinary.domain.model.AppAppearance
import darcy.veterinary.domain.model.AppLanguage
import darcy.veterinary.domain.model.ClinicDetails
import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.PetSex
import darcy.veterinary.domain.model.VisitType
import darcy.veterinary.domain.model.toItem
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.presentation.desktop.DesktopRuntimeFactory
import darcy.veterinary.presentation.desktop.TestScreen
import darcy.veterinary.presentation.desktop.assertDialogOpaque
import darcy.veterinary.presentation.desktop.newvisit.PetFormState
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

/** Both screens at the usual window size, and inside the shell in a small one. */
class PetsGalleryTest {
    @TempDir
    lateinit var tempDir: Path

    private val runtime by lazy {
        DesktopRuntimeFactory.sqlite(
            DatabaseConfig(tempDir.resolve("darcy-vet.db"), tempDir.resolve("backups")),
            printer = FakeReceiptPrinter()
        )
    }

    private val app get() = runtime.appRuntime

    private val longOwner = "Raden Ajeng Kusumawardhani Prameswari Hadiningrat Putri"
    private val longPet = "Si Belang Kecil Kesayangan Keluarga Besar Hadiningrat Jaya"

    private val milo by lazy {
        val owner = app.ownerService.registerOwner("Budi Santoso", "0812345678").id
        app.patientService.registerPet(owner, "Milo", "CAT").id
    }

    /** Names, warnings and history that are all too long to fit. */
    private val crowded by lazy {
        val owner = app.ownerService.registerOwner(longOwner, "081299998888", "kusumawardhani@contoh.id").id
        app.patientService.registerPet(owner, "Coco", "Sugar glider")
        app.patientService.registerPet(owner, "Bruno Si Anjing Penjaga Rumah Yang Sangat Setia", "DOG")
        val pet = app.patientService.registerPet(
            owner, longPet, "CAT", breed = "Persia campuran kampung", sex = PetSex.FEMALE,
            dateOfBirth = LocalDate.now().minusYears(3), weightKg = 4.5,
            allergies = listOf(
                "Penisilin", "Amoksisilin", "Sefaleksin", "Ayam", "Daging sapi", "Gandum", "Ikan laut",
                "Obat kutu berbahan fipronil", "Vaksin rabies", "Debu", "Serbuk bunga", "Sampo beraroma"
            ),
            medicalConditions = listOf("Diabetes", "Gagal ginjal kronis stadium dua", "Epilepsi", "Radang sendi")
        ).id
        repeat(5) {
            val visit = app.visitService.startNow(pet, "Batuk sejak tiga hari", VisitType.GENERAL, "drh. Andi").id
            app.visitService.saveNotes(visit, "Flu kucing", "Antibiotik lima hari", "Minum yang banyak", "drh. Andi")
            app.visitService.saveBill(visit, listOf(ClinicService.CONSULTATION.toItem(), ClinicService.VACCINATION.toItem()))
        }
        val record = app.medicalRecordService.listRecordsByPet(pet).last()
        app.medicalRecordService.updateRecord(record.id, "Pilek", "Istirahat", "", "drh. Andi")
        app.billingService.createInvoice(
            pet, listOf(ClinicService.GROOMING.toItem(2), ClinicService.EXTENDED_CARE.toItem())
        )
        pet
    }

    private fun search(query: String = "") =
        PetsViewModel(app.petFinder, app.ownerService, app.patientService).apply { changeQuery(query) }

    private fun open(petId: String) = PetDetailViewModel(
        petId, app.clinicWorkspaceFacade, app.ownerService, app.patientService, app.medicalRecordService,
        app.billingService, app.visitService
    )

    private fun inShell(
        name: String,
        screen: Screen,
        height: Int = 650,
        content: @androidx.compose.runtime.Composable () -> Unit
    ) {
        renderGallery(name, width = 1000, height = height) {
            val english = LocalStrings.current == EnglishStrings
            val dark = DarcyTheme.colors == DarkPalette
            remember {
                runtime.settings.setLanguage(if (english) AppLanguage.ENGLISH else AppLanguage.INDONESIAN)
                runtime.settings.setAppearance(if (dark) AppAppearance.DARK else AppAppearance.LIGHT)
                // The pictures share one runtime, so start each from a clean shell.
                runtime.shell.stay()
                runtime.shell.hasUnsavedChanges = { false }
                runtime.shell.open(screen)
            }
            content()
        }
    }

    private fun drawSearch(name: String, viewModel: PetsViewModel) {
        renderGallery("pets-$name") { PetsScreen(viewModel) {} }
        inShell("pets-$name-shell", Screen.Pets) { AppShell(runtime, pets = { viewModel }) }
    }

    private fun drawPet(name: String, viewModel: PetDetailViewModel) {
        renderGallery("pet-$name") { PetDetailScreen(viewModel, runtime.printing) {} }
        inShell("pet-$name-shell", Screen.PetDetail(viewModel.chart!!.patient.id)) {
            AppShell(runtime, petDetail = { viewModel })
        }
    }

    @Test
    fun `the search`() {
        crowded
        milo
        app.ownerService.registerOwner("$longOwner Tanpa Hewan", "081377776666")
        drawSearch("empty", search())
        drawSearch("results", search("hadiningrat"))
        drawSearch("nothing", search("zzz"))
        val adding = search("tanpa").apply { startPetFor(results.ownersWithoutPets.single()) }
        drawSearch("add", adding)
        adding.changePet(PetFormState(name = "Kiki", weight = "x", showDetails = true))
        adding.save()
        drawSearch("add-invalid", adding)
        val editing = search("tanpa").apply { editOwner(results.ownersWithoutPets.single()) }
        drawSearch("edit-owner", editing)
        editing.changeOwner(editing.ownerForm.copy(phone = "0812345678"))
        editing.saveOwner()
        drawSearch("edit-owner-taken", editing)
    }

    @Test
    fun `the pet page`() {
        drawPet("empty-history", open(milo))
        drawPet("long", open(crowded))
        // Tall enough to show what is otherwise below the fold.
        for (tab in PetTab.entries) {
            val whole = open(crowded).apply { showTab(tab) }
            val name = tab.name.lowercase()
            renderGallery("pet-long-whole-$name", height = 1600) { PetDetailScreen(whole, runtime.printing) {} }
            drawPet("long-$name", whole)
            val empty = open(milo).apply { showTab(tab) }
            drawPet("empty-$name", empty)
        }
    }

    /** A pet as a clinic mostly has them, in the smallest window, on each tab and with each menu open. */
    @Test
    fun `an ordinary pet in the smallest window`() {
        val owner = app.ownerService.registerOwner("Rina Lestari", "0812-9999-8888").id
        app.patientService.registerPet(owner, "Bolu", "CAT")
        val coco = app.patientService.registerPet(
            owner, "Coco", "RABBIT", breed = "Rex", sex = PetSex.FEMALE, weightKg = 1.8,
            dateOfBirth = LocalDate.now().minusYears(2), allergies = listOf("penisilin")
        ).id
        repeat(3) {
            val visit = app.visitService.startNow(coco, "Telinga gatal", VisitType.GENERAL, "drh. Putu Ayu").id
            app.visitService.saveNotes(visit, "Tungau telinga", "Tetes telinga dua kali sehari.", "", "drh. Putu Ayu")
            app.visitService.saveBill(visit, listOf(ClinicService.CONSULTATION.toItem()))
            if (it < 2) app.visitService.pay(visit, PaymentMethod.CASH)
        }
        app.billingService.createInvoice(coco, listOf(ClinicService.GROOMING.toItem()))
        for (dark in listOf(false, true)) {
            runtime.settings.setLanguage(AppLanguage.INDONESIAN)
            val mode = if (dark) AppAppearance.DARK else AppAppearance.LIGHT
            runtime.settings.setAppearance(mode)
            for (tab in PetTab.entries) {
                val viewModel = open(coco).apply { showTab(tab) }
                runtime.shell.open(Screen.PetDetail(coco))
                TestScreen(1024, 700, appearance = mode) {
                    Box(Modifier.fillMaxSize().background(DarcyTheme.colors.background)) {
                        AppShell(runtime, petDetail = { viewModel })
                    }
                }.use {
                    val suffix = "${tab.name.lowercase()}-${mode.name.lowercase()}"
                    it.save("pet-coco-$suffix")
                    val menu = when (tab) {
                        PetTab.NOTES -> IndonesianStrings.editData
                        PetTab.VISITS -> "${IndonesianStrings.otherPets} (1)"
                        PetTab.BILLS -> IndonesianStrings.moreActions
                    }
                    it.click(menu)
                    it.save("pet-coco-menu-$suffix")
                }
            }
        }
    }

    @Test
    fun `the forms`() {
        drawPet("edit-owner", open(crowded).apply { editOwner() })
        drawPet("edit-pet", open(crowded).apply { editPet() })
        val record = open(crowded)
        record.correct(record.chart!!.records.first().id)
        drawPet("edit-record", record)
    }

    @Test
    fun `the bill questions`() {
        for (action in listOf(BillAction.PAY, BillAction.VOID)) {
            val viewModel = open(crowded).apply { showTab(PetTab.BILLS) }
            viewModel.ask(viewModel.chart!!.invoices.single { it.appointmentId == null }.id, action)
            val name = "pet-ask-${action.name.lowercase()}"
            inShell(name, Screen.PetDetail(crowded)) { AppShell(runtime, petDetail = { viewModel }) }
            assertDialogOpaque(name)
        }
    }

    @Test
    fun `a paid old bill and the question to undo it`() {
        val pet = crowded
        // As long as the starting services can make it, so the question is at its tallest.
        val id = app.billingService.createInvoice(pet, ClinicService.entries.map { it.toItem(2) }).id
        val viewModel = open(pet).apply { showTab(PetTab.BILLS) }
        viewModel.ask(id, BillAction.PAY)
        viewModel.chooseMethod(PaymentMethod.QRIS)
        inShell("pet-ask-pay-chosen", Screen.PetDetail(crowded)) { AppShell(runtime, petDetail = { viewModel }) }
        assertDialogOpaque("pet-ask-pay-chosen")
        viewModel.confirm()
        // Tall enough to reach the bills.
        renderGallery("pet-paid-bill-whole", height = 3400) { PetDetailScreen(viewModel, runtime.printing) {} }

        viewModel.ask(id, BillAction.UNDO)
        viewModel.confirm() // with no reason yet
        inShell("pet-ask-undo", Screen.PetDetail(crowded)) { AppShell(runtime, petDetail = { viewModel }) }
        assertDialogOpaque("pet-ask-undo")
    }

    @Test
    fun `paid bills with their receipts`() {
        app.settingsRepository.save(
            app.settingsRepository.load()
                .copy(clinic = ClinicDetails(name = "Klinik Melati"), printerName = "Kasir")
        )
        val pet = milo
        val bills = (1..2).map {
            val lines = listOf(ClinicService.GROOMING.toItem(2).copy(price = 120_000), ClinicService.VACCINATION.toItem())
            val id = app.billingService.createInvoice(pet, lines).id
            app.billingService.markAsPaid(id, PaymentMethod.CASH).id
        }
        val viewModel = open(pet).apply { showTab(PetTab.BILLS) }
        runtime.printing.print(bills.first(), IndonesianStrings)
        while (runtime.printing.busy) Thread.sleep(10)
        // Tall enough to reach the bills.
        inShell("pet-receipt-shell", Screen.PetDetail(pet), height = 1300) {
            AppShell(runtime, petDetail = { viewModel })
        }

        // Never finishes, so that it is still out in the picture.
        val printing = ReceiptPrinting(
            app.receiptService, FakeReceiptPrinter(), app.settingsRepository::load, background = {}
        )
        printing.print(bills.first(), IndonesianStrings)
        // The width that the menu leaves in the smallest window.
        renderGallery("pet-receipt-other", width = 780, height = 650) { PetDetailScreen(viewModel, printing) {} }
        renderGallery("pet-receipt-other-whole", width = 780, height = 1300) {
            PetDetailScreen(viewModel, printing) {}
        }
    }
}
