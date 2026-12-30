package darcy.veterinary.presentation.desktop.components

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.infrastructure.diagnostics.ErrorLog
import darcy.veterinary.infrastructure.diagnostics.Errors
import darcy.veterinary.infrastructure.diagnostics.ProblemReport
import darcy.veterinary.presentation.desktop.DarcyVetApp
import darcy.veterinary.presentation.desktop.DesktopRuntimeFactory
import darcy.veterinary.presentation.desktop.Startup
import darcy.veterinary.presentation.desktop.TestScreen
import darcy.veterinary.presentation.desktop.opened
import darcy.veterinary.presentation.desktop.settings.HelpViewModel
import darcy.veterinary.presentation.desktop.shell.Screen
import darcy.veterinary.presentation.desktop.shell.StartupFailureScreen
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.print.FakeReceiptPrinter
import java.awt.datatransfer.Clipboard
import java.awt.datatransfer.ClipboardOwner
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

/** Copying, cutting and pasting in the app's text boxes, also while another program holds the clipboard. */
class CarefulClipboardTest {
    @TempDir
    lateinit var tempDir: Path

    private val s = IndonesianStrings
    private val log by lazy { ErrorLog(tempDir.resolve("logs")) }

    /** Fails as the one of Windows does while [isHeld]. */
    private class HeldClipboard : Clipboard("test") {
        var isHeld = false

        private fun check() {
            if (isHeld) throw IllegalStateException("cannot open system clipboard")
        }

        override fun setContents(contents: Transferable, owner: ClipboardOwner?) {
            check()
            super.setContents(contents, owner)
        }

        override fun getContents(requestor: Any?): Transferable? {
            check()
            return super.getContents(requestor)
        }

        override fun isDataFlavorAvailable(flavor: DataFlavor): Boolean {
            check()
            return super.isDataFlavorAvailable(flavor)
        }

        override fun getData(flavor: DataFlavor): Any {
            check()
            return super.getData(flavor)
        }

        var text: String
            get() = super.getContents(null).getTransferData(DataFlavor.stringFlavor) as String
            set(value) = super.setContents(StringSelection(value), null)
    }

    private val clipboard = HeldClipboard().apply { text = "before" }

    @BeforeTest
    fun set() {
        Errors.log = log
    }

    @AfterTest
    fun unset() {
        Errors.log = null
    }

    /** The search box of the app, with "Mochi" in it, selected. */
    private fun inApp(test: TestScreen.() -> Unit) {
        val runtime = DesktopRuntimeFactory.sqlite(
            DatabaseConfig(tempDir.resolve("darcy-vet.db"), tempDir.resolve("backups")), printer = FakeReceiptPrinter()
        ).opened()
        runtime.shell.openFromMenu(Screen.Pets)
        TestScreen(1200, 760) {
            CompositionLocalProvider(LocalSystemClipboard provides { clipboard }) { DarcyVetApp(runtime) }
        }.use { screen ->
            screen.click(screen.buttonDescribed(s.searchLabel))
            screen.type("Mochi")
            screen.pressCtrl(Key.A)
            screen.test()
        }
    }

    private fun TestScreen.search() = box(s.searchLabel)

    /** Presses one line of the menu of the search box. */
    private fun TestScreen.menu(action: String) {
        rightClick(buttonDescribed(s.searchLabel))
        click(action)
    }

    @Test
    fun `with a free clipboard, keys and the menu copy, cut and paste as always`() = inApp {
        pressCtrl(Key.C)
        assertEquals("Mochi", clipboard.text)
        clipboard.text = "Milo"
        pressCtrl(Key.V)
        assertEquals("Milo", search())
        pressCtrl(Key.A)
        pressCtrl(Key.X)
        assertEquals("" to "Milo", search() to clipboard.text)

        menu(s.paste)
        assertEquals("Milo", search())
        pressCtrl(Key.A)
        menu(s.copy)
        menu(s.cut)
        assertEquals("" to "Milo", search() to clipboard.text)
        assertEquals("", log.notes())
    }

    @Test
    fun `while another program holds it, nothing is lost and the app goes on`() = inApp {
        clipboard.isHeld = true
        for (use in listOf<TestScreen.() -> Unit>(
            { pressCtrl(Key.C) }, { pressCtrl(Key.V) }, { pressCtrl(Key.X) },
            { menu(s.copy) }, { menu(s.paste) }, { menu(s.cut) }
        )) {
            use()
            settle()
            assertEquals("Mochi", search())
            pressCtrl(Key.A)
        }
        assertTrue("during clipboard" in log.notes())
        assertFalse("Mochi" in log.notes())
        assertEquals("before", clipboard.text)

        // Typing and cutting work as before afterwards.
        type("Milo")
        assertEquals("Milo", search())
        clipboard.isHeld = false
        pressCtrl(Key.A)
        pressCtrl(Key.X)
        assertEquals("" to "Milo", search() to clipboard.text)
    }

    @Test
    fun `text that was deleted before does not come back when copying fails`() = inApp {
        press(Key.Delete)
        type("Milos")
        press(Key.Backspace)
        clipboard.isHeld = true
        pressCtrl(Key.A)
        pressCtrl(Key.C)
        assertEquals("Milo", search())
    }

    @Test
    fun `what is typed right after a cut that fails is not replaced by the text that was cut`() {
        for (frames in 0..3) inApp {
            clipboard.isHeld = true
            pressCtrl(Key.X, draw = false)
            settle(frames)
            val isBack = search() == "Mochi" && frames > 0
            type("M", draw = false)
            settle()

            // Either it came back before the key, or the key was first and stays.
            assertTrue(search() in if (isBack) listOf("MochiM", "MMochi", "M") else listOf("M"), "After $frames: ${search()}")
            clipboard.isHeld = false
        }
    }

    @Test
    fun `a cut from the boxes for day and year is put back too, also after a key they refused`() {
        clipboard.isHeld = true
        var day by mutableStateOf("")
        var year by mutableStateOf("")
        TestScreen(900, 700) {
            CompositionLocalProvider(LocalSystemClipboard provides { clipboard }) {
                BirthDateFields(day, null, year, { newDay, _, newYear -> day = newDay; year = newYear }, null)
            }
        }.use { screen ->
            for ((label, digits) in listOf(s.dayLabel to "12", s.yearLabel to "2024")) {
                fun text() = if (label == s.dayLabel) day else year
                screen.click(screen.buttonDescribed(label))
                screen.type(digits)
                for (refused in listOf("", "x", "7")) {
                    for (draws in listOf(true, false)) {
                        screen.press(Key.MoveEnd)
                        screen.type(refused, draws)
                        screen.pressCtrl(Key.A, draws)
                        screen.pressCtrl(Key.X, draws)
                        screen.settle()
                        assertEquals(digits, text(), "$label after \"$refused\", drawn: $draws")
                        assertEquals(digits, screen.box(label))
                    }
                }
            }
        }
    }

    @Test
    fun `in a dialog and in a box that starts selected it is the same`() {
        clipboard.isHeld = true
        var text by mutableStateOf("77000")
        TestScreen(900, 700) {
            CompositionLocalProvider(LocalSystemClipboard provides { clipboard }) {
                ConfirmDialog("Judul", "Isi", "Ya", "Jangan", {}, {}) {
                    LabeledField("Harga", text, { text = it }, typeOver = true)
                }
            }
        }.use { screen ->
            screen.click(screen.buttonDescribed("Harga"))
            screen.pressCtrl(Key.A)
            for (key in listOf(Key.X, Key.C, Key.V, Key.X)) {
                screen.pressCtrl(key)
                screen.settle()
                assertEquals("77000", text)
                screen.pressCtrl(Key.A)
            }
            clipboard.isHeld = false
            screen.pressCtrl(Key.X)
            assertEquals("" to "77000", text to clipboard.text)
        }
    }

    @Test
    fun `the text of a failure window can be copied, and a held clipboard does no harm there`() {
        val help = HelpViewModel(ProblemReport(log, { tempDir }) { emptyList() })
        TestScreen(1024, 700) {
            CompositionLocalProvider(LocalSystemClipboard provides { clipboard }) {
                StartupFailureScreen(Startup.Failed(null, IllegalStateException()), help, {}, {})
            }
        }.use { screen ->
            screen.doubleClick(screen.places(s.startupWhatToDo).single())
            clipboard.isHeld = true
            screen.pressCtrl(Key.C)
            assertTrue("during clipboard" in log.notes(), "It was asked for")
            clipboard.isHeld = false
            screen.pressCtrl(Key.C)
            assertTrue(clipboard.text in s.startupWhatToDo, clipboard.text)
        }
    }
}
