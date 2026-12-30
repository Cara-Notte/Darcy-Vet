package darcy.veterinary.presentation.desktop.settings

import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import darcy.veterinary.domain.model.AppAppearance
import darcy.veterinary.domain.model.AppLanguage
import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.ServiceName
import darcy.veterinary.domain.model.toItem
import darcy.veterinary.infrastructure.backup.LocalState
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.infrastructure.diagnostics.APP_VERSION
import darcy.veterinary.presentation.desktop.DesktopRuntime
import darcy.veterinary.presentation.desktop.DesktopRuntimeFactory
import darcy.veterinary.presentation.desktop.TestScreen
import darcy.veterinary.presentation.desktop.backup.BackupFixture
import darcy.veterinary.presentation.desktop.backup.BackupNotice
import darcy.veterinary.presentation.desktop.opened
import darcy.veterinary.presentation.desktop.shell.AppShell
import darcy.veterinary.presentation.desktop.shell.Screen
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.theme.LightPalette
import darcy.veterinary.presentation.print.FakeReceiptPrinter
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

class SettingsNavigationTest {
    @TempDir
    lateinit var tempDir: Path

    private val config by lazy { DatabaseConfig(tempDir.resolve("darcy-vet.db"), tempDir.resolve("backups")) }

    private var opened: DesktopRuntime? = null

    private var runtime: DesktopRuntime
        get() = opened ?: DesktopRuntimeFactory.sqlite(config, printer = FakeReceiptPrinter()).also { opened = it }
        set(value) {
            opened = value
        }

    private val strings = IndonesianStrings

    private val app get() = runtime.appRuntime

    private val rows = listOf(
        strings.receiptSettingsTitle to Screen.ReceiptSettings(),
        strings.pricesTitle to Screen.PriceList,
        strings.languageTitle to Screen.Appearance,
        strings.securityTitle to Screen.Security,
        strings.backupTitle to Screen.Backup,
        strings.helpTitle to Screen.Help
    )

    private fun pengaturan(height: Int = 700, test: (TestScreen) -> Unit) {
        runtime.shell.openFromMenu(Screen.Settings)
        TestScreen(1024, height) { AppShell(runtime) }.use(test)
    }

    @Test
    fun `each of the six rows shows its present state and opens its page`() {
        runtime.settings.saveClinicName("Klinik Hewan Melati")
        val services = app.priceListService.all().count { !it.hidden }

        pengaturan { screen ->
            val states = listOf(
                "Klinik Hewan Melati",
                "${strings.serviceCount(services)}, ${strings.currencyName(Currency.IDR)}",
                "${strings.languageName(AppLanguage.INDONESIAN)}, ${strings.appearanceName(AppAppearance.LIGHT)}",
                strings.lockState(app.accessService.lockMinutes),
                strings.noBackupYet,
                strings.versionState(APP_VERSION)
            )
            rows.zip(states).forEach { (row, state) ->
                assertTrue(state in screen.texts(), "$state in ${screen.texts()}")
                assertTrue(screen.whole(row.first).all { it }, "${row.first} is in view")
            }
            assertFalse(screen.texts().any { "Darcy Vet" in it }, "Only Bantuan says it")

            rows.forEach { (title, page) ->
                screen.click(title)
                assertEquals(page, runtime.shell.screen, title)
                assertEquals(page == Screen.Help, screen.texts().any { "Darcy Vet" in it }, title)

                screen.click(strings.back)

                assertEquals(Screen.Settings, runtime.shell.screen, title)
                val focused = screen.focused()?.first.orEmpty()
                assertTrue(title in focused, "Kembali leads back to the row of $title, not $focused")
            }
        }
    }

    @Test
    fun `a row is opened by keyboard, and Kembali by keyboard returns to it`() {
        pengaturan { screen ->
            var presses = 0
            while (strings.securityTitle !in screen.focused()?.first.orEmpty()) {
                screen.press(Key.Tab)
                check(presses++ < 20) { "Tab never reaches Keamanan" }
            }
            screen.press(Key.Enter)
            assertEquals(Screen.Security, runtime.shell.screen)

            presses = 0
            while (strings.back !in screen.focused()?.first.orEmpty()) {
                screen.press(Key.Tab)
                check(presses++ < 20) { "Tab never reaches Kembali" }
            }
            screen.press(Key.Enter)

            assertEquals(Screen.Settings, runtime.shell.screen)
            assertTrue(strings.securityTitle in screen.focused()!!.first)
        }
    }

    @Test
    fun `coming from the menu no row has the keyboard`() {
        pengaturan { screen ->
            screen.click(strings.helpTitle)
            screen.click(strings.menuSettings)

            assertEquals(Screen.Settings, runtime.shell.screen)
            assertTrue(rows.none { it.first in screen.focused()?.first.orEmpty() })
        }
    }

    @Test
    fun `a state that can't be read is left out and its row still opens`() {
        runtime.settings
        DriverManager.getConnection("jdbc:sqlite:" + tempDir.resolve("darcy-vet.db")).use {
            it.createStatement().use { statement -> statement.execute("DROP TABLE services") }
        }

        pengaturan { screen ->
            assertFalse(screen.texts().any { strings.currencyName(Currency.IDR) in it })
            screen.click(strings.pricesTitle)
            assertEquals(Screen.PriceList, runtime.shell.screen)
        }
    }

    @Test
    fun `the Bantuan page has Darcy Vet with the version, and saves a report from there`() {
        pengaturan { screen ->
            screen.click(strings.helpTitle)

            assertTrue(strings.helpVersion(APP_VERSION) in screen.texts())
            assertTrue(strings.saveReport in screen.texts())
        }
    }

    @Test
    fun `the lock time, the password and a new code are on the Keamanan page`() {
        runtime.opened()
        pengaturan { screen ->
            screen.click(strings.securityTitle)

            screen.click(strings.minutes(30))
            assertEquals(30, app.accessService.lockMinutes)

            screen.click(strings.changePassword)
            assertTrue(strings.changePasswordBody in screen.texts())
            screen.click(strings.back)

            screen.click(strings.makeNewCode)
            assertTrue(strings.makeNewCodeBody in screen.texts())
            screen.click(strings.back)

            screen.click(strings.back)
            assertTrue(strings.lockState(30) in screen.texts(), "Up to date on coming back")
        }
    }

    @Test
    fun `the clinic's name saved on Klinik & struk is in the menu and on its row at once`() {
        pengaturan { screen ->
            screen.click(strings.receiptSettingsTitle)
            val box = screen.buttonDescribed(strings.clinicNameLabel)
            screen.pass(600)
            screen.click(box)
            screen.pressCtrl(Key.A)
            screen.type("Klinik Baru")
            screen.click(strings.save)

            assertTrue("Klinik Baru" in screen.texts())
            assertEquals("Klinik Baru", runtime.settings.clinicName)
            screen.click(strings.back)
            assertEquals(2, screen.places("Klinik Baru").size, "In the menu and on the row")
        }
    }

    @Test
    fun `the currency and its question are on the price list page`() {
        pengaturan { screen ->
            screen.click(strings.pricesTitle)

            screen.click(strings.currencyName(Currency.USD))
            assertTrue(strings.currencyTitle(Currency.USD) in screen.texts())
            screen.click(strings.currencyConfirm)

            assertEquals(Currency.USD, app.priceListService.currency)
            assertTrue(strings.priceUnset in screen.texts(), "The list is read again")
            screen.click(strings.back)
            // Every price was cleared, which the row now says.
            val services = app.priceListService.all().count { !it.hidden }
            assertTrue(strings.serviceCountUnpriced(services, services) in screen.texts())
        }
    }

    @Test
    fun `a failed copy is said in red on the row of the backups`() {
        // A clinic whose last copy on the PC failed, without any thread to wait for.
        val clinic = BackupFixture(tempDir.resolve("failed"))
        clinic.state.update { LocalState(placeAsked = true, lastOnPc = "2026-12-25T08:02", pcFailed = true) }
        runtime = DesktopRuntimeFactory.sqlite(
            clinic.config, clinic.clock, FakeReceiptPrinter(), backup = clinic.runner()
        )
        val notice = strings.backupNotice(BackupNotice.PC_FAILED)

        pengaturan { screen ->
            val row = screen.places(notice).single()
            val pixels = screen.picture()
            val red = LightPalette.warning.toArgb()
            val found = (0 until pixels.width).any { x ->
                (row.y.toInt() - 12..row.y.toInt() + 12).any { y -> pixels[x, y].toArgb() == red }
            }
            assertTrue(found, "The state is red")
        }
    }

    private fun database(sql: String) =
        DriverManager.getConnection("jdbc:sqlite:" + tempDir.resolve("darcy-vet.db")).use {
            it.createStatement().use { statement -> statement.execute(sql) }
        }

    @Test
    fun `the backup row says that a copy is being made, also after one that failed`() {
        val clinic = BackupFixture(tempDir.resolve("busy"))
        clinic.state.update { LocalState(placeAsked = true, lastOnPc = "2026-12-25T08:02", pcFailed = true) }
        val runner = clinic.runner()
        runtime = DesktopRuntimeFactory.sqlite(clinic.config, clinic.clock, FakeReceiptPrinter(), backup = runner)
        runner.now()
        assertTrue(runner.busy)

        pengaturan { screen ->
            assertTrue(strings.backupRunning in screen.texts(), "${screen.texts()}")
            assertFalse(screen.texts().any { it.startsWith(strings.lastBackup("")) }, "It does not look fine")
        }
    }

    @Test
    fun `the price row says how many shown services have no price`() {
        val services = app.priceListService.all().count { !it.hidden }
        app.priceListService.changeCurrency(Currency.USD)
        app.priceListService.change("SRV-CONSULTATION", ServiceName.Starter(ClinicService.CONSULTATION), 500)
        app.priceListService.change("SRV-VACCINATION", ServiceName.Starter(ClinicService.VACCINATION), 500)
        app.priceListService.setHidden("SRV-GROOMING", true)

        pengaturan { screen ->
            val state = strings.serviceCountUnpriced(services - 1, services - 3)
            assertTrue(state in screen.texts(), "$state in ${screen.texts()}")
        }
    }

    @Test
    fun `the price page says one thing at a time, and a new action takes the last one away`() {
        runtime.settings
        runtime.shell.open(Screen.PriceList)
        val prices = PriceListViewModel(app.priceListService)
        val failed = strings.message(UiMessage.LOAD_FAILED)

        TestScreen(1100, 700) { AppShell(runtime, priceList = { prices }) }.use { screen ->
            database("ALTER TABLE services RENAME TO away")
            prices.reload()
            database("ALTER TABLE away RENAME TO services")
            database("ALTER TABLE invoices RENAME TO away")
            screen.settle()
            screen.click(strings.currencyName(Currency.USD))

            assertEquals(1, screen.texts().count { it == failed || it == strings.message(UiMessage.UNEXPECTED) })

            database("ALTER TABLE away RENAME TO invoices")
            screen.click(strings.addService)
            screen.click(strings.back)

            assertFalse(failed in screen.texts(), "What the currency said is gone")
        }
    }

    @Test
    fun `Keamanan and the price list have their headings`() {
        pengaturan { screen ->
            screen.click(strings.securityTitle)
            listOf(
                strings.autoLockTitle, strings.passwordAndCodeTitle, strings.changePasswordAbout,
                strings.makeNewCodeAbout
            ).forEach { assertTrue(it in screen.texts(), it) }
            // The heading belongs to what is under it.
            fun top(text: String) = screen.textBounds(text).single().top
            val above = top(strings.passwordAndCodeTitle) - screen.textBounds(strings.minutes(60)).single().bottom
            val inside = top(strings.makeNewCodeAbout) - screen.textBounds(strings.changePassword).single().bottom
            assertTrue(above > inside, "$above above the heading, $inside inside its group")

            screen.click(strings.back)
            screen.click(strings.pricesTitle)

            val heading = screen.places(strings.services).single()
            assertTrue(heading.y > screen.places(strings.currencyLabel).single().y)
            app.priceListService.all().forEach {
                assertTrue(heading.y < screen.places(strings.serviceName(it.name)).single().y)
            }
        }
    }

    @Test
    fun `leaving a price form with typing asks first`() {
        val prices = PriceListViewModel(runtime.appRuntime.priceListService)
        runtime.shell.open(Screen.PriceList)

        TestScreen(1100, 700) { AppShell(runtime, priceList = { prices }) }.use { screen ->
            screen.click(strings.addService)
            prices.change(ServiceForm("Scaling", ""))
            screen.settle()

            screen.click(strings.menuPets)

            assertEquals(Screen.PriceList, runtime.shell.screen)
            assertTrue(runtime.shell.pendingLeave)
        }
    }

    @Test
    fun `the currency is locked when the price list opens after a bill was saved`() {
        val owner = app.ownerService.registerOwner("Budi", "0812345678").id
        val pet = app.patientService.registerPet(owner, "Milo", "CAT").id
        runtime.settings
        app.billingService.createInvoice(pet, listOf(ClinicService.CONSULTATION.toItem()))
        runtime.shell.open(Screen.PriceList)

        TestScreen(1100, 900) { AppShell(runtime) }.use { screen ->
            assertTrue(strings.currencyLockedReason in screen.texts())

            screen.click(strings.currencyName(Currency.USD))

            assertNull(runtime.settings.pendingCurrency)
        }
    }

    @Test
    fun `the price list is opened from Pengaturan and leads back to it`() {
        runtime.shell.open(Screen.Settings)

        TestScreen(1100, 900) { AppShell(runtime) }.use { screen ->
            screen.click(strings.pricesTitle)
            assertEquals(Screen.PriceList, runtime.shell.screen)

            screen.click(strings.back)
            assertEquals(Screen.Settings, runtime.shell.screen)
        }
    }

    @Test
    fun `the receipt page is opened from Pengaturan and leaving it with typing asks first`() {
        runtime.shell.open(Screen.Settings)

        TestScreen(1100, 900) { AppShell(runtime) }.use { screen ->
            screen.click(strings.receiptSettingsTitle)
            assertEquals(Screen.ReceiptSettings(), runtime.shell.screen)

            screen.click(strings.back)
            assertEquals(Screen.Settings, runtime.shell.screen)
        }

        val viewModel = ReceiptSettingsViewModel(
            runtime.appRuntime.settingsRepository, runtime.printer, runtime.printing, { Currency.IDR },
            background = { it() }
        )
        runtime.shell.open(Screen.ReceiptSettings())
        TestScreen(1100, 900) { AppShell(runtime, receiptSettings = { viewModel }) }.use { screen ->
            viewModel.change(viewModel.form!!.copy(name = "Klinik"))
            screen.settle()

            screen.click(strings.menuPets)

            assertEquals(Screen.ReceiptSettings(), runtime.shell.screen)
            assertTrue(runtime.shell.pendingLeave)
        }
    }
}
