package darcy.veterinary.presentation.desktop.settings

import androidx.compose.runtime.remember
import darcy.veterinary.domain.model.AppAppearance
import darcy.veterinary.domain.model.AppLanguage
import darcy.veterinary.domain.model.ClinicDetails
import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.ServiceName
import darcy.veterinary.domain.model.toItem
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.infrastructure.diagnostics.ErrorLog
import darcy.veterinary.infrastructure.diagnostics.ProblemReport
import darcy.veterinary.presentation.desktop.DesktopRuntime
import darcy.veterinary.presentation.desktop.DesktopRuntimeFactory
import darcy.veterinary.presentation.desktop.SlowWork
import darcy.veterinary.presentation.desktop.assertDialogOpaque
import darcy.veterinary.presentation.desktop.renderGallery
import darcy.veterinary.presentation.desktop.shell.AppShell
import darcy.veterinary.presentation.desktop.shell.Screen
import darcy.veterinary.presentation.desktop.text.EnglishStrings
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.text.stringsFor
import darcy.veterinary.presentation.desktop.theme.DarcyTheme
import darcy.veterinary.presentation.desktop.theme.DarkPalette
import darcy.veterinary.presentation.print.FakeReceiptPrinter
import darcy.veterinary.presentation.print.ReceiptPrinting
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import org.junit.jupiter.api.io.TempDir

private const val LONG_NAME = "Perawatan gigi lengkap dengan pembersihan karang dan pemeriksaan gusi untuk anjing besar"

/** Pengaturan and the price list inside the shell, in a small window. */
class SettingsGalleryTest {
    @TempDir
    lateinit var tempDir: Path

    private fun runtime(name: String = "darcy-vet") =
        DesktopRuntimeFactory.sqlite(
            DatabaseConfig(tempDir.resolve("$name.db"), tempDir.resolve("backups")),
            printer = FakeReceiptPrinter()
        )

    private fun inShell(
        runtime: DesktopRuntime,
        name: String,
        screen: Screen,
        priceList: () -> PriceListViewModel = { PriceListViewModel(runtime.appRuntime.priceListService) },
        height: Int = 650,
        receiptSettings: ((UiMessage?) -> ReceiptSettingsViewModel)? = null,
        prepare: () -> Unit = {}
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
                runtime.shell.openFromMenu(screen)
                prepare()
            }
            if (receiptSettings == null) {
                AppShell(runtime, priceList = priceList)
            } else {
                AppShell(runtime, priceList = priceList, receiptSettings = receiptSettings)
            }
        }
    }

    /** The printer list is read at once, so that it is in the picture. */
    private fun receiptPage(
        runtime: DesktopRuntime,
        printer: FakeReceiptPrinter,
        printing: ReceiptPrinting = runtime.printing,
        prepare: ReceiptSettingsViewModel.() -> Unit = {}
    ): (UiMessage?) -> ReceiptSettingsViewModel = { notice ->
        ReceiptSettingsViewModel(
            runtime.appRuntime.settingsRepository, printer, printing, { Currency.IDR }, notice,
            background = { it() }
        ).apply(prepare)
    }

    private fun save(runtime: DesktopRuntime, printerName: String) {
        val repository = runtime.appRuntime.settingsRepository
        repository.save(
            repository.load().copy(
                clinic = ClinicDetails(
                    "Klinik Hewan Melati", "Jl. Melati No. 12, Kemang\nJakarta Selatan 12730", "021-555-0123"
                ),
                printerName = printerName
            )
        )
    }

    private val printers = FakeReceiptPrinter(listOf("EPSON TM-T82 Receipt", "Microsoft Print to PDF"))

    @Test
    fun `the receipt settings filled in`() {
        val runtime = runtime()
        save(runtime, "EPSON TM-T82 Receipt")
        val page = receiptPage(runtime, printers)

        inShell(runtime, "receipt-settings", Screen.ReceiptSettings(), receiptSettings = page)
        inShell(runtime, "receipt-settings-whole", Screen.ReceiptSettings(), height = 1150, receiptSettings = page)
    }

    @Test
    fun `the receipt settings after saving without a name`() {
        val runtime = runtime()
        val page = receiptPage(runtime, printers) { save() }
        inShell(runtime, "receipt-settings-no-name", Screen.ReceiptSettings(), receiptSettings = page)
    }

    @Test
    fun `the receipt settings with a notice`() {
        val runtime = runtime()

        inShell(
            runtime, "receipt-settings-notice", Screen.ReceiptSettings(UiMessage.CLINIC_NAME_MISSING),
            receiptSettings = receiptPage(runtime, printers)
        )
    }

    @Test
    fun `the receipt settings with no printers found`() {
        val runtime = runtime()

        inShell(
            runtime, "receipt-settings-no-printers", Screen.ReceiptSettings(), height = 1150,
            receiptSettings = receiptPage(runtime, FakeReceiptPrinter(emptyList()))
        )
    }

    @Test
    fun `the receipt settings with the chosen printer missing`() {
        val runtime = runtime()
        save(runtime, "Printer kasir lama di meja depan (USB002)")

        inShell(
            runtime, "receipt-settings-printer-missing", Screen.ReceiptSettings(), height = 1150,
            receiptSettings = receiptPage(runtime, printers) { save() }
        )
    }

    @Test
    fun `the receipt settings after a sample that failed`() {
        val runtime = runtime()
        save(runtime, "Printer lama")
        // Sent at once, so that the result is in the picture.
        val printing = ReceiptPrinting(
            runtime.appRuntime.receiptService, printers, runtime.appRuntime.settingsRepository::load,
            background = { it() }
        )
        val page = receiptPage(runtime, printers, printing) {
            printSample(stringsFor(runtime.settings.settings.language))
            save()
        }

        inShell(
            runtime, "receipt-settings-sample-failed", Screen.ReceiptSettings(), height = 1150, receiptSettings = page
        )
    }

    @Test
    fun `the receipt settings while a receipt is being sent`() {
        val runtime = runtime()
        save(runtime, "EPSON TM-T82 Receipt")
        val app = runtime.appRuntime
        val pet = app.patientService.registerPet(
            app.ownerService.registerOwner("Budi Santoso", "0812345678").id, "Milo", "CAT"
        ).id
        val bill = app.billingService.createInvoice(pet, listOf(ClinicService.CONSULTATION.toItem())).id
        app.billingService.markAsPaid(bill, PaymentMethod.CASH)
        // Never finishes, so that it is still out in the picture.
        val printing = ReceiptPrinting(
            app.receiptService, printers, app.settingsRepository::load, background = {}
        )
        printing.print(bill, stringsFor(AppLanguage.INDONESIAN))

        inShell(
            runtime, "receipt-settings-other", Screen.ReceiptSettings(), height = 1150,
            receiptSettings = receiptPage(runtime, printers, printing)
        )
    }

    @Test
    fun `the price list`() {
        val runtime = runtime()
        inShell(runtime, "price-list", Screen.PriceList)
    }

    @Test
    fun `unpriced and hidden services with a long name`() {
        val runtime = runtime()
        val prices = runtime.appRuntime.priceListService
        prices.changeCurrency(Currency.USD)
        prices.add(LONG_NAME, 125_000)
        prices.change("SRV-CONSULTATION", ServiceName.Starter(ClinicService.CONSULTATION), 5)
        prices.setHidden("SRV-GROOMING", true)

        inShell(runtime, "price-list-hidden", Screen.PriceList, priceList = {
            PriceListViewModel(prices).apply { showHidden = true }
        })
    }

    @Test
    fun `a form with an error`() {
        val runtime = runtime()
        val prices = runtime.appRuntime.priceListService

        inShell(runtime, "price-list-form", Screen.PriceList, priceList = {
            PriceListViewModel(prices).apply {
                startEdit("SRV-GROOMING", stringsFor(runtime.settings.settings.language))
                change(form!!.copy(price = "150rb"))
                save()
            }
        })
    }

    @Test
    fun `a form that reads the typed price`() {
        val runtime = runtime()
        val prices = runtime.appRuntime.priceListService

        inShell(runtime, "price-list-preview", Screen.PriceList, priceList = {
            PriceListViewModel(prices).apply {
                startAdd()
                change(ServiceForm("Scaling", "150000"))
            }
        })
    }

    @Test
    fun `the currency question`() {
        val runtime = runtime()

        renderGallery("settings-currency-question", width = 1000, height = 650) {
            val language = if (LocalStrings.current == EnglishStrings) AppLanguage.ENGLISH else AppLanguage.INDONESIAN
            val appearance = if (DarcyTheme.colors == DarkPalette) AppAppearance.DARK else AppAppearance.LIGHT
            remember {
                runtime.settings.setLanguage(language)
                runtime.settings.setAppearance(appearance)
                runtime.settings.askCurrency(Currency.USD)
            }
            PriceListScreen(remember { PriceListViewModel(runtime.appRuntime.priceListService) }, runtime.settings) {}
        }
        assertDialogOpaque("settings-currency-question")
    }

    @Test
    fun `Bantuan before saving a report, after it, and when neither the report nor the folder worked`() {
        val runtime = runtime()
        val log = ErrorLog(tempDir.resolve("logs"))
        val direct = SlowWork({ it() }, { it() })
        val desktop = Files.createDirectories(tempDir.resolve("desktop"))
        fun help(folder: Path, open: (Path) -> Unit = {}) =
            HelpViewModel(ProblemReport(log, { folder }) { emptyList() }, open, direct)
        fun picture(name: String, height: Int = 700, make: () -> HelpViewModel) =
            renderGallery(name, width = 798, height = height) {
                val help = remember(make)
                HelpScreen(help) {}
            }

        picture("settings-help") { help(desktop) }
        picture("settings-help-saved") { help(desktop).apply { save() } }
        picture("settings-help-failed") { help(tempDir.resolve("gone")).apply { save() } }
        picture("settings-help-folder-failed") {
            help(desktop) { throw IOException() }.apply {
                save()
                openFolder()
            }
        }
    }

    @Test
    fun `the locked currency`() {
        val runtime = runtime()
        val app = runtime.appRuntime
        val owner = app.ownerService.registerOwner("Budi Santoso", "0812345678").id
        val pet = app.patientService.registerPet(owner, "Milo", "CAT").id
        app.billingService.createInvoice(pet, listOf(ClinicService.CONSULTATION.toItem()))

        inShell(runtime, "settings-currency-locked", Screen.PriceList)
    }

    @Test
    fun `Pengaturan and its pages in the smallest window`() {
        val runtime = runtime()
        save(runtime, "EPSON TM-T82 Receipt")
        runtime.settings.reload()
        fun page(name: String, screen: Screen) =
            renderGallery(name, width = 1024, height = 700) {
                val english = LocalStrings.current == EnglishStrings
                val dark = DarcyTheme.colors == DarkPalette
                remember {
                    runtime.settings.setLanguage(if (english) AppLanguage.ENGLISH else AppLanguage.INDONESIAN)
                    runtime.settings.setAppearance(if (dark) AppAppearance.DARK else AppAppearance.LIGHT)
                    runtime.shell.openFromMenu(screen)
                }
                AppShell(runtime)
            }

        page("settings-rows", Screen.Settings)
        page("settings-appearance", Screen.Appearance)
        page("settings-security", Screen.Security)
        page("settings-help-shell", Screen.Help)
        page("settings-backup-shell", Screen.Backup)
        page("settings-prices-shell", Screen.PriceList)
    }
}
