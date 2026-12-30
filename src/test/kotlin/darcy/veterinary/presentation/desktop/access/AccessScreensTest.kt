package darcy.veterinary.presentation.desktop.access

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.infrastructure.database.DatabaseConnectionFactory
import darcy.veterinary.presentation.desktop.CLINIC
import darcy.veterinary.presentation.desktop.DesktopRuntime
import darcy.veterinary.presentation.desktop.DesktopRuntimeFactory
import darcy.veterinary.presentation.desktop.PASSWORD
import darcy.veterinary.presentation.desktop.SlowWork
import darcy.veterinary.presentation.desktop.TestScreen
import darcy.veterinary.presentation.desktop.components.LabeledField
import darcy.veterinary.presentation.desktop.components.PasswordField
import darcy.veterinary.presentation.desktop.opened
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.print.FakeReceiptPrinter
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The real screens, worked with the mouse and the keyboard. */
class AccessScreensTest {
    @TempDir
    lateinit var tempDir: Path

    private val s = IndonesianStrings
    private val held = mutableListOf<() -> Unit>()
    private var holding = false

    private val runtime: DesktopRuntime by lazy {
        DesktopRuntimeFactory.sqlite(
            DatabaseConfig(tempDir.resolve("darcy-vet.db"), tempDir.resolve("backups")),
            printer = FakeReceiptPrinter(),
            work = SlowWork({ if (holding) held += it else it() }, { it() })
        ).opened()
    }
    private val access get() = runtime.access

    private fun gate(content: @Composable () -> Unit = {}) =
        TestScreen(900, 700) { AccessGate(access, runtime.backupPage, runtime.restores, runtime.help, content) }

    @Test
    fun `text that is only in a text box is still there after unlocking`() {
        gate {
            Column {
                // Kept nowhere but on the page.
                var typed by remember { mutableStateOf("") }
                LabeledField("Catatan", typed, { typed = it })
            }
        }.use { screen ->
            screen.click(screen.buttonDescribed("Catatan"))
            screen.type("Rahasia Budi")

            runtime.lock()
            // Before the picture has changed, the box may still have the keyboard.
            screen.settle()
            screen.type("x")
            assertFalse(screen.readable().any { "Budi" in it })
            screen.press(Key.Backspace)
            screen.type(PASSWORD)
            screen.press(Key.Enter)

            assertEquals("Rahasia Budi", screen.box("Catatan"))
        }
    }

    @Test
    fun `a locked box takes no keys, though it had the keyboard and nothing took it away`() {
        var locked by mutableStateOf(false)
        var typed by mutableStateOf("")
        TestScreen(600, 300) {
            LockedContent(locked) { LabeledField("Catatan", typed, { typed = it }) }
        }.use { screen ->
            screen.click(screen.buttonDescribed("Catatan"))
            screen.type("Budi")

            locked = true
            screen.settle()
            screen.type("x")
            screen.press(Key.Backspace)
            assertEquals(emptyList(), screen.readable())
            assertEquals(1, screen.pictures().size)

            locked = false
            screen.settle()
            assertEquals("Budi", screen.box("Catatan"))
        }
    }

    @Test
    fun `before the first unlocking the page isn't even made`() {
        var made = 0
        runtime.lock()
        gate { remember { made++ } }.use { screen ->
            assertEquals(0, made)
            screen.type(PASSWORD)
            screen.press(Key.Enter)
            assertEquals(1, made)
            runtime.lock()
            screen.settle()
            access.changePassword(PASSWORD)
            access.unlock()
            screen.settle()
            assertEquals(1, made)
        }
    }

    @Test
    fun `the eye shows and hides the password by mouse and keyboard, and typing goes on`() {
        runtime.lock()
        gate().use { screen ->
            assertTrue(screen.hasFocus(s.passwordLabel))
            assertEquals(listOf(false), screen.enabled(s.unlock))
            screen.type("rahaia")
            screen.press(Key.DirectionLeft)
            screen.press(Key.DirectionLeft)
            assertEquals("\u2022".repeat(6), screen.box(s.passwordLabel))

            // By mouse: the text and the cursor stay where they are.
            screen.pass(600)
            screen.click(screen.buttonDescribed(s.showPassword))
            assertEquals("rahaia", screen.box(s.passwordLabel))
            assertTrue(screen.hasFocus(s.passwordLabel))
            screen.type("s")
            assertEquals("rahasia", screen.box(s.passwordLabel))

            // By keyboard: Tab goes from the box to its eye, and Enter or Space there only shows or hides.
            screen.press(Key.Tab)
            assertEquals(listOf(s.hidePassword), screen.focused()?.first)
            screen.save("access-eye-focused")
            screen.press(Key.Enter)
            assertEquals("\u2022".repeat(7), screen.box(s.passwordLabel))
            assertTrue(screen.hasFocus(s.passwordLabel))
            screen.press(Key.Tab)
            screen.press(Key.Spacebar)
            assertEquals("rahasia", screen.box(s.passwordLabel))
            assertEquals(AccessStage.ENTER_PASSWORD, access.stage)

            screen.press(Key.MoveEnd)
            screen.type(" 1")
            screen.press(Key.Enter)
            assertEquals(AccessStage.OPEN, access.stage)

            runtime.lock()
            screen.settle()
            screen.type("x")
            assertEquals("\u2022", screen.box(s.passwordLabel), "hidden again after locking")
        }
    }

    @Test
    fun `the eye says what it does to a screen reader`() {
        runtime.lock()
        gate().use { screen ->
            assertTrue(s.showPassword in screen.readable())
            assertFalse(s.hidePassword in screen.readable())
            screen.rest(screen.buttonDescribed(s.showPassword))
            assertTrue(s.showPassword in screen.texts(), "in a tooltip")

            screen.pass(600)
            screen.click(screen.buttonDescribed(s.showPassword))
            assertTrue(s.hidePassword in screen.readable())
            assertFalse(s.showPassword in screen.readable())
        }
    }

    @Test
    fun `the lock screen has the Pomeranian without a bubble`() {
        runtime.lock()
        gate().use { screen ->
            assertTrue(screen.pomeranians().single().height >= 128)
            assertEquals(listOf(CLINIC, s.passwordLabel, s.forgotPassword, s.unlock).sorted(), screen.texts().sorted())
        }
    }

    @Test
    fun `after a wrong try the emptied box has the keyboard, also when the button was clicked`() {
        runtime.lock()
        gate().use { screen ->
            screen.type("salah!")
            holding = true
            screen.click(s.unlock)
            assertEquals(listOf(false), screen.enabled(s.unlock))
            screen.type("zz")
            holding = false
            held.toList().forEach { it() }
            screen.settle()

            assertTrue(s.message(UiMessage.PASSWORD_WRONG) in screen.texts())
            assertEquals("", screen.box(s.passwordLabel))
            assertTrue(screen.hasFocus(s.passwordLabel))
            screen.type(PASSWORD)
            screen.press(Key.Enter)
            assertEquals(AccessStage.OPEN, access.stage)
        }
    }

    @Test
    fun `the second click on Buka doesn't reach the page under it`() {
        runtime.lock()
        var clicked = 0
        gate {
            Box(Modifier.fillMaxSize().clickable { clicked++ })
        }.use { screen ->
            screen.type(PASSWORD)
            screen.pass(600)
            screen.doubleClick(screen.places(s.unlock).single())

            assertEquals(AccessStage.OPEN, access.stage)
            assertEquals(0, clicked)
        }
    }

    @Test
    fun `the forgotten password, worked with the keyboard`() {
        val code = runtime.appRuntime.accessService.newCode()
        runtime.lock()
        gate().use { screen ->
            screen.click(s.forgotPassword)
            assertTrue(screen.hasFocus(s.recoveryCode))
            screen.type(code.lowercase())
            screen.press(Key.Enter)
            assertTrue(s.newPasswordTitle in screen.texts())
            assertTrue(screen.hasFocus(s.newPasswordLabel))
            screen.type("kata baru")
            screen.press(Key.Tab)
            screen.press(Key.Tab)
            screen.type("kata baru")
            screen.press(Key.Enter)

            assertEquals(AccessStage.SHOW_CODE, access.stage)
            assertTrue(access.code!! in screen.texts())
        }
    }

    @Test
    fun `after a code that can't be saved, the page doesn't say that an older code is dead, and lets the user go on`() {
        val config = DatabaseConfig(tempDir.resolve("darcy-vet.db"), tempDir.resolve("backups"))
        // Not confirmed, but it works.
        runtime.appRuntime.accessService.newCode()
        val again = DesktopRuntimeFactory.sqlite(
            config, printer = FakeReceiptPrinter(), work = SlowWork({ held += it }, { it() })
        )
        TestScreen(900, 700) { AccessGate(again.access, again.backupPage, again.restores, again.help) {} }.use { screen ->
            screen.type(PASSWORD)
            screen.press(Key.Enter)
            held.removeFirst()()
            DatabaseConnectionFactory(config).openConnection().use { connection ->
                connection.createStatement().use { it.execute("DROP TABLE app_settings") }
            }
            held.removeFirst()()
            screen.settle()

            assertTrue(s.message(UiMessage.ACCESS_FAILED) in screen.texts())
            assertFalse(screen.texts().any { "tidak berlaku" in it })
            screen.click(s.continueForNow)
            assertEquals(AccessStage.OPEN, again.access.stage)
        }
    }

    @Test
    fun `holding Enter counts as one press, also in a box that appears meanwhile`() {
        var pressed by mutableStateOf(0)
        TestScreen(600, 300) {
            val box = remember { FocusRequester() }
            // Another box each time, which takes the keyboard while the key is still down.
            key(pressed) {
                PasswordField("Kata sandi", "", {}, null, box) { pressed++ }
                LaunchedEffect(Unit) { box.requestFocus() }
            }
        }.use { screen ->
            screen.hold(Key.Enter)
            assertEquals(1, pressed)
            screen.press(Key.Enter)
            screen.press(Key.Enter)
            assertEquals(3, pressed)
        }
    }

    @Test
    fun `a password field says what is wrong under its box`() {
        TestScreen(600, 300) { PasswordField("Kata sandi", "", {}, "Salah") }.use {
            assertTrue("Salah" in it.texts())
        }
    }

    @Test
    fun `after a wrong password the eye is closed again`() {
        runtime.lock()
        gate().use { screen ->
            screen.click(screen.buttonDescribed(s.showPassword))
            screen.type("salah!")
            assertEquals("salah!", screen.box(s.passwordLabel))
            screen.press(Key.Enter)

            assertTrue(s.message(UiMessage.PASSWORD_WRONG) in screen.texts())
            screen.type("x")
            assertEquals("\u2022", screen.box(s.passwordLabel))
            assertTrue(s.showPassword in screen.readable())
        }
    }
}
