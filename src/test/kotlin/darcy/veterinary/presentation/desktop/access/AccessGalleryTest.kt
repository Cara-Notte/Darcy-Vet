package darcy.veterinary.presentation.desktop.access

import androidx.compose.runtime.remember
import darcy.veterinary.application.SettableTime
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.infrastructure.database.DatabaseConnectionFactory
import darcy.veterinary.presentation.desktop.CLINIC
import darcy.veterinary.presentation.desktop.DesktopRuntime
import darcy.veterinary.presentation.desktop.DesktopRuntimeFactory
import darcy.veterinary.presentation.desktop.PASSWORD
import darcy.veterinary.presentation.desktop.SlowWork
import darcy.veterinary.presentation.desktop.assertDialogOpaque
import darcy.veterinary.presentation.desktop.opened
import darcy.veterinary.presentation.desktop.renderGallery
import darcy.veterinary.presentation.desktop.settings.SecurityChange
import darcy.veterinary.presentation.desktop.settings.SecurityViewModel
import darcy.veterinary.presentation.desktop.shell.AppShell
import darcy.veterinary.presentation.desktop.shell.Screen
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.print.FakeReceiptPrinter
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

/** Every page before the app is open, at the smallest window size, and the security settings. */
class AccessGalleryTest {
    @TempDir
    lateinit var tempDir: Path

    private val printer = FakeReceiptPrinter(
        listOf("EPSON TM-T82 Receipt", "Microsoft Print to PDF", "OneNote (Desktop)", "HP LaserJet M110w (kantor)")
    )

    private fun runtime(name: String = "darcy-vet", work: SlowWork = SlowWork({ it() }, { it() })) =
        DesktopRuntimeFactory.sqlite(
            DatabaseConfig(tempDir.resolve("$name.db"), tempDir.resolve("backups")), SettableTime(), printer, work
        )

    /** [prepare] runs for each of the four pictures, on the same data. */
    private fun gate(name: String, runtime: DesktopRuntime, prepare: AccessViewModel.() -> Unit) =
        renderGallery(name, width = 1024, height = 700) {
            remember { runtime.access.prepare() }
            AccessGate(runtime.access, runtime.backupPage, runtime.restores, runtime.help) {}
        }

    private fun named(name: String = "darcy-vet", work: SlowWork = SlowWork({ it() }, { it() })) =
        runtime(name, work).apply { settings.saveClinicName(CLINIC) }

    @Test
    fun `typing the clinic's name`() {
        gate("access-clinic-name", runtime()) {}
        gate("access-clinic-name-empty", runtime()) {
            changeName("   ")
            saveName()
        }
        val long = runtime("long").apply {
            settings.saveClinicName("Klinik Hewan dan Perawatan Satwa Kesayangan Keluarga Bahagia Sentosa Cabang Dua")
        }
        gate("access-name-long", long) {}
        val word = runtime("word").apply { settings.saveClinicName("Klinikhewan\uD83D\uDC36" + "sejahtera".repeat(7)) }
        gate("access-name-one-word", word) {}
    }

    @Test
    fun `a name that can't be saved`() {
        val runtime = runtime("unsaved")
        runtime.appRuntime.accessService.setPassword(PASSWORD)
        runtime.access.startUnlocked()
        // Without its table nothing can be saved any more.
        DatabaseConnectionFactory(DatabaseConfig(tempDir.resolve("unsaved.db"), tempDir.resolve("backups")))
            .openConnection().use { connection ->
                connection.createStatement().use { it.execute("DROP TABLE app_settings") }
            }
        runtime.access.changeName("Klinik Melati")
        runtime.access.saveName()
        assertTrue(runtime.access.canContinue)

        gate("access-clinic-name-not-saved", runtime) {}
    }

    @Test
    fun `making the password`() {
        gate("access-make-password", named()) {}
        gate("access-make-password-short", named()) {
            changePassword("melat")
            changePasswordAgain("melat")
            makePassword()
        }
        gate("access-make-password-differ", named()) {
            changePassword("melati 12")
            changePasswordAgain("melati 13")
            makePassword()
        }
    }

    @Test
    fun `the locked screen, a wrong try and the wait`() {
        val runtime = runtime().opened().apply { lock() }
        gate("access-locked", runtime) {}
        // As Windows scales it up, where the Pomeranian takes whole multiples of its pixels.
        for ((name, scaling) in listOf("access-locked-125" to 1.25f, "access-locked-150" to 1.5f)) {
            renderGallery(name, width = 1024, height = 700, density = scaling) {
                AccessGate(runtime.access, runtime.backupPage, runtime.restores, runtime.help) {}
            }
        }
        gate("access-wrong", runtime) {
            changePassword("salah!")
            unlock()
        }
        repeat(5) {
            runtime.access.changePassword("salah!")
            runtime.access.unlock()
        }
        gate("access-wait", runtime) {
            changePassword("melati 12")
            unlock()
        }
    }

    @Test
    fun `the forgotten password`() {
        val runtime = runtime().opened()
        val code = runtime.appRuntime.accessService.newCode()
        runtime.lock()
        gate("access-forgotten", runtime) {
            backToPassword()
            forgot()
        }
        gate("access-forgotten-wrong", runtime) {
            backToPassword()
            forgot()
            changeCode("ABCD-EFGH")
            checkCode()
            // Not to run into the wait.
            runtime.appRuntime.accessService.tryPassword(PASSWORD)
        }
        gate("access-forgotten-new-password", runtime) {
            backToPassword()
            forgot()
            changeCode(code)
            checkCode()
        }
    }

    @Test
    fun `the recovery code`() {
        val runtime = named()
        runtime.access.run {
            changePassword(PASSWORD)
            changePasswordAgain(PASSWORD)
            makePassword()
        }
        gate("access-code", runtime) {}
        // Not in the pictures themselves: what a drawing changes isn't seen by the thread that prints.
        val settings = runtime.appRuntime.settingsRepository
        val codePrinter = runtime.access.codePrinter
        codePrinter.print("code", IndonesianStrings)
        codePrinter.choosePrinter("EPSON TM-T82 Receipt")
        gate("access-code-choose-printer", runtime) {}

        printer.failure = IllegalStateException("jam")
        settings.save(settings.load().copy(printerName = "EPSON TM-T82 Receipt"))
        codePrinter.reset()
        codePrinter.print("code", IndonesianStrings)
        val deadline = System.nanoTime() + 10_000_000_000
        while (codePrinter.sending && System.nanoTime() < deadline) Thread.sleep(10)
        assertEquals(UiMessage.PRINT_FAILED, codePrinter.message)
        gate("access-code-print-failed", runtime) {}
    }

    @Test
    fun `a code or a confirmation that can't be saved`() {
        val pages = mapOf("access-code-not-made" to 0, "access-code-not-confirmed" to 1)
        for ((name, saves) in pages) {
            val held = mutableListOf<() -> Unit>()
            var left = 1 + saves
            // A failing disk, as the view model sees it: the work ends with an error.
            val work = SlowWork({ if (left-- > 0) it() else held += it }, { it() })
            val runtime = named(name, work)
            runtime.access.run {
                changePassword(PASSWORD)
                changePasswordAgain(PASSWORD)
                makePassword()
                confirmCode()
            }
            // Without its table nothing can be saved any more.
            DatabaseConnectionFactory(DatabaseConfig(tempDir.resolve("$name.db"), tempDir.resolve("backups")))
                .openConnection().use { connection ->
                    connection.createStatement().use { it.execute("DROP TABLE app_settings") }
                }
            held.single()()
            assertTrue(runtime.access.canContinue)

            gate(name, runtime) {}
        }
    }

    @Test
    fun `the recovery code while it is being made`() {
        val held = mutableListOf<() -> Unit>()
        val runtime = named(work = SlowWork({ held += it }, { it() }))
        runtime.access.run {
            changePassword(PASSWORD)
            changePasswordAgain(PASSWORD)
            makePassword()
        }
        held.removeFirst()()

        gate("access-code-making", runtime) {}
    }

    @Test
    fun `security in Pengaturan`() {
        val runtime = runtime().opened()
        fun shell(name: String, height: Int, prepare: SecurityViewModel.() -> Unit = {}) =
            renderGallery(name, width = 1024, height = height) {
                remember { runtime.shell.openFromMenu(Screen.Security) }
                AppShell(runtime, security = {
                    SecurityViewModel(runtime.appRuntime.accessService, runtime.work, {}).apply(prepare)
                })
            }
        shell("settings-security-section", 700)
        shell("settings-change-password", 700) {
            ask(SecurityChange.PASSWORD)
            changeCurrent("salah!")
            changePassword("melati 12")
            changePasswordAgain("melati 13")
            confirm()
        }
        shell("settings-new-code", 700) { ask(SecurityChange.CODE) }
        listOf("settings-change-password", "settings-new-code").forEach(::assertDialogOpaque)
    }
}
