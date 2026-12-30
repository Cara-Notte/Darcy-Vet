package darcy.veterinary.presentation.desktop.access

import androidx.compose.ui.input.key.Key
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.infrastructure.database.DatabaseConnectionFactory
import darcy.veterinary.presentation.desktop.DesktopRuntime
import darcy.veterinary.presentation.desktop.DesktopRuntimeFactory
import darcy.veterinary.presentation.desktop.PASSWORD
import darcy.veterinary.presentation.desktop.SlowWork
import darcy.veterinary.presentation.desktop.TestScreen
import darcy.veterinary.presentation.desktop.settings.ReceiptSettingsScreen
import darcy.veterinary.presentation.desktop.settings.ReceiptSettingsViewModel
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.print.FakeReceiptPrinter
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Where the clinic's name is typed: what a press without one does. */
class ClinicNameScreenTest {
    @TempDir
    lateinit var tempDir: Path

    private val s = IndonesianStrings

    private val runtime by lazy {
        DesktopRuntimeFactory.sqlite(
            DatabaseConfig(tempDir.resolve("darcy-vet.db"), tempDir.resolve("backups")),
            printer = FakeReceiptPrinter()
        )
    }

    @Test
    fun `after Lanjut without a name the box has the keyboard again, each time`() {
        TestScreen(900, 700) {
            AccessGate(runtime.access, runtime.backupPage, runtime.restores, runtime.help) {}
        }.use { screen ->
            repeat(2) {
                screen.click(s.next)
                assertTrue(screen.hasFocus(s.clinicNameLabel), "press ${it + 1}")
            }
        }
    }

    private val steps by lazy { listOf(s.clinicNameLabel, s.passwordLabel, s.recoveryCode, s.setupBackup) }

    @Test
    fun `a new clinic sees the steps of the first start as named blocks`() {
        TestScreen(1024, 700) {
            AccessGate(runtime.access, runtime.backupPage, runtime.restores, runtime.help) {}
        }.use { screen ->
            assertTrue(screen.texts().containsAll(steps), screen.texts().toString())
            assertTrue(screen.pomeranians().single().height >= 192)
        }
    }

    @Test
    fun `a clinic that only lacks its name sees no blocks`() {
        runtime.appRuntime.accessService.run {
            setPassword(PASSWORD)
            newCode()
            confirmCode()
        }
        runtime.backup.skipPlace()
        runtime.appRuntime.ownerService.registerOwner("Sari Dewi", "0813999888")
        val later = runtimeAgain()
        later.access.startUnlocked()

        TestScreen(1024, 700) {
            AccessGate(later.access, later.backupPage, later.restores, later.help) {}
        }.use { screen ->
            assertTrue(s.clinicNameBody in screen.texts())
            assertFalse(s.recoveryCode in screen.texts() || s.setupBackup in screen.texts())
        }
    }

    @Test
    fun `every press on Simpan without a name goes to the box and shows the message there`() {
        val viewModel = ReceiptSettingsViewModel(
            runtime.appRuntime.settingsRepository, runtime.printer, runtime.printing,
            { runtime.appRuntime.priceListService.currency }, background = { it() }
        )
        TestScreen(700, 400) { ReceiptSettingsScreen(viewModel, onBack = {}) }.use { screen ->
            screen.click(s.save)
            assertTrue(screen.hasFocus(s.clinicNameLabel), "press 1")

            screen.press(Key.Tab)
            screen.scrollDown()
            assertFalse(screen.hasFocus(s.clinicNameLabel))
            screen.click(s.save)

            assertTrue(screen.hasFocus(s.clinicNameLabel), "press 2")
            assertTrue(screen.places(s.message(UiMessage.CLINIC_NAME_EMPTY)).single().y in 0f..330f)
        }
    }

    private fun runtimeAgain() = DesktopRuntimeFactory.sqlite(
        DatabaseConfig(tempDir.resolve("darcy-vet.db"), tempDir.resolve("backups")),
        printer = FakeReceiptPrinter()
    )

    private fun gate(runtime: DesktopRuntime, check: (TestScreen) -> Unit) =
        TestScreen(1024, 700) { AccessGate(runtime.access, runtime.backupPage, runtime.restores, runtime.help) {} }
            .use(check)

    /** Past the password and the code, with the second place still to choose. */
    private fun DesktopRuntime.withoutPlace() {
        settings.saveClinicName("Klinik Uji")
        appRuntime.accessService.run {
            setPassword(PASSWORD)
            newCode()
            confirmCode()
        }
    }

    @Test
    fun `a clinic with records that only lacks the backup place sees no blocks`() {
        runtime.withoutPlace()
        runtime.appRuntime.ownerService.registerOwner("Sari Dewi", "0813999888")
        val later = runtimeAgain()
        later.access.startUnlocked()

        gate(later) {
            assertTrue(s.choosePlaceTitle in it.texts())
            assertNull(it.namedBlocks())
        }
    }

    @Test
    fun `neither does one that had finished its first start, though it has no records yet`() {
        runtime.withoutPlace()
        val later = runtimeAgain()
        later.access.startUnlocked()

        gate(later) {
            assertTrue(s.choosePlaceTitle in it.texts())
            assertNull(it.namedBlocks())
        }
    }

    @Test
    fun `nor a clinic with records from before there were names and passwords`() {
        runtime.appRuntime.ownerService.registerOwner("Sari Dewi", "0813999888")

        gate(runtimeAgain()) { assertNull(it.namedBlocks()) }
    }

    @Test
    fun `a new clinic that goes on without a saved code sees the blocks, with the code's not filled`() {
        val held = mutableListOf<() -> Unit>()
        var holding = false
        val new = DesktopRuntimeFactory.sqlite(
            DatabaseConfig(tempDir.resolve("darcy-vet.db"), tempDir.resolve("backups")),
            printer = FakeReceiptPrinter(), work = SlowWork({ if (holding) held += it else it() }, { it() })
        )
        new.settings.saveClinicName("Klinik Uji")
        new.access.changePassword(PASSWORD)
        new.access.changePasswordAgain(PASSWORD)
        holding = true
        new.access.makePassword()
        held.removeFirst()()
        // Without its table nothing can be saved any more.
        DatabaseConnectionFactory(DatabaseConfig(tempDir.resolve("darcy-vet.db"), tempDir.resolve("backups")))
            .openConnection().use { connection ->
                connection.createStatement().use { it.execute("DROP TABLE app_settings") }
            }
        held.removeFirst()()
        new.access.continueForNow()

        gate(new) {
            assertTrue(s.choosePlaceTitle in it.texts())
            assertEquals(listOf(true, true, false, false), it.namedBlocks()?.first)
        }
    }

    @Test
    fun `the first page asks for the name as a question`() {
        gate(runtime) {
            assertTrue("Apa nama klinik Anda?" in it.texts(), it.texts().toString())
            // The block and the box's own label.
            assertEquals(2, it.texts().count { text -> text == s.clinicNameLabel })
            assertTrue(it.hasFocus(s.clinicNameLabel))
        }
    }

    @Test
    fun `the blocks are as wide as what is below them, and stay where they are with the heading on every step`() {
        val places = mutableListOf<Pair<Float, Float>>()
        val atOnce = DesktopRuntimeFactory.sqlite(
            DatabaseConfig(tempDir.resolve("darcy-vet.db"), tempDir.resolve("backups")),
            printer = FakeReceiptPrinter(), work = SlowWork({ it() }, { it() })
        )
        gate(atOnce) { screen ->
            fun note(heading: String) {
                val (_, blocks) = checkNotNull(screen.namedBlocks()) { heading }
                places += blocks.top to screen.places(heading).first().y
            }
            fun wide(box: String) {
                val blocks = checkNotNull(screen.namedBlocks()).second
                assertEquals(screen.bounds(box).left, blocks.left, 8f)
                assertEquals(screen.bounds(box).right, blocks.right, 8f)
            }
            wide(s.clinicNameLabel)
            note(s.clinicNameQuestion)
            screen.type("Klinik Uji")
            screen.press(Key.Enter)
            wide(s.passwordLabel)
            note(s.makePasswordTitle)
            screen.type(PASSWORD)
            screen.press(Key.Tab)
            screen.press(Key.Tab)
            screen.type(PASSWORD)
            screen.press(Key.Enter)
            note(s.saveCodeTitle)
            screen.click(s.codeSaved)
            note(s.choosePlaceTitle)

            assertEquals(1, places.toSet().size, places.toString())
        }
    }
}
