package darcy.veterinary.presentation.desktop.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.dp
import darcy.veterinary.domain.model.AppAppearance
import darcy.veterinary.presentation.desktop.TestScreen
import darcy.veterinary.presentation.desktop.access.LockedContent
import darcy.veterinary.presentation.desktop.theme.DarcyTheme
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MoreMenuTest {
    private val done = mutableListOf<String>()
    private var locked by mutableStateOf(false)
    private val lines = listOf("Ubah", "Batalkan", "Hapus")

    /** A page with the menu, and a button right where its first line comes. */
    private fun page(test: TestScreen.() -> Unit) = TestScreen(600, 400) {
        LockedContent(locked) {
            Box(Modifier.fillMaxSize().ignoreSecondClick { Unit }) {
                Column {
                    MoreMenu("Lainnya", lines.map { line -> line to { done += line } })
                    Box(Modifier.padding(top = 20.dp)) { QuietButton("Bawah", { done += "bawah" }) }
                }
                // Far from the menu.
                Box(Modifier.align(Alignment.BottomEnd)) { QuietButton("Pojok", { done += "pojok" }) }
            }
        }
    }.use(test)

    private fun TestScreen.isOpen() = "Batalkan" in texts()

    @Test
    fun `it opens on its first line, goes round by keyboard, picks and gives the keyboard back`() = page {
        press(Key.Tab)
        press(Key.Enter)
        assertTrue(isOpen())

        press(Key.DirectionDown)
        press(Key.Tab)
        press(Key.DirectionDown) // round to the first
        press(Key.DirectionUp) // and back to the last
        press(Key.Enter)
        assertEquals(listOf("Hapus"), done)
        assertTrue(!isOpen())

        press(Key.Spacebar)
        assertTrue(isOpen(), "the button had the keyboard again")
        press(Key.Enter)
        assertEquals(listOf("Hapus", "Ubah"), done)
    }

    @Test
    fun `it opens below its button, and above it when there is no room below`() {
        for (appearance in AppAppearance.entries) for (atBottom in listOf(false, true)) {
            TestScreen(520, 300, appearance = appearance) {
                Box(
                    Modifier.fillMaxSize().background(DarcyTheme.colors.background).padding(24.dp),
                    contentAlignment = if (atBottom) Alignment.BottomEnd else Alignment.TopEnd
                ) {
                    MoreMenu("Lainnya", listOf("Batalkan pembayaran" to {}, "Batalkan tagihan" to {}, "Cetak struk" to {}))
                }
            }.use {
                it.press(Key.Tab)
                it.press(Key.Enter)
                val button = it.places("Lainnya").single().y
                val lines = listOf("Batalkan pembayaran", "Batalkan tagihan", "Cetak struk").map { line -> it.places(line).single().y }
                assertEquals(lines.sorted(), lines)
                assertTrue(lines.all { line -> line in 0f..300f && if (atBottom) line < button else line > button })
                it.save("more-menu-${if (atBottom) "above" else "below"}-${appearance.name.lowercase()}")
            }
        }
    }

    @Test
    fun `while it is open only its line has a focus ring, not its button`() {
        TestScreen(400, 400) {
            Box(Modifier.fillMaxSize().background(DarcyTheme.colors.background).padding(20.dp)) {
                MoreMenu("Lainnya", lines.map { line -> line to {} })
            }
        }.use {
            // The button and the room around it that a ring takes, above the menu.
            fun around() = it.picture().let { picture -> List(74) { y -> List(300) { x -> picture[x, y] } } }
            val unfocused = around()
            it.press(Key.Tab)
            assertTrue(around() != unfocused, "the button has its ring")
            it.press(Key.Enter)
            assertTrue(around() == unfocused)
            it.press(Key.Escape)
            assertTrue(around() != unfocused, "and has it again")
        }
    }

    @Test
    fun `Escape closes it and does nothing`() = page {
        press(Key.Tab)
        press(Key.Enter)
        press(Key.Escape)
        assertTrue(!isOpen())
        press(Key.Enter)
        assertTrue(isOpen(), "the button had the keyboard again")
        assertEquals(emptyList(), done)
    }

    @Test
    fun `a line is picked by mouse, and a click beside it closes`() = page {
        click("Lainnya")
        click("Batalkan")
        assertEquals(listOf("Batalkan"), done)
        assertTrue(!isOpen())

        click("Lainnya")
        pass(600)
        click(Offset(500f, 380f))
        assertTrue(!isOpen())
        assertEquals(listOf("Batalkan"), done)
    }

    @Test
    fun `a double-click beside the open menu only closes it`() {
        for (draw in listOf(true, false)) page {
            done.clear()
            // On another button, and on the menu's own one, which would open it again.
            for (label in listOf("Pojok", "Lainnya")) {
                val behind = places(label).single()
                pass(600)
                click("Lainnya")
                pass(600)
                doubleClick(behind, draw)

                assertTrue(!isOpen(), label)
                assertEquals(emptyList(), done, label)
            }
            pass(600)
            click(places("Pojok").single())
            assertEquals(listOf("pojok"), done, "later the button works")
        }
    }

    @Test
    fun `a double-click opens it, and doesn't close it again or pick a line`() {
        for (draw in listOf(true, false)) page {
            doubleClick(places("Lainnya").single(), draw)
            assertTrue(isOpen())
            assertEquals(emptyList(), done)
        }
    }

    @Test
    fun `a double-click on a line does it once and presses nothing behind it`() {
        for (draw in listOf(true, false)) page {
            done.clear()
            click("Lainnya")
            pass(600)
            val line = places("Bawah").single()
            assertTrue(abs(line.y - places("Ubah").single().y) < 20, "The first line has to be over the button")
            doubleClick(line, draw)
            assertEquals(listOf("Ubah"), done)

            pass(600)
            click(line)
            assertEquals(listOf("Ubah", "bawah"), done, "later the button works")
        }
    }

    @Test
    fun `it stays away while locked and is closed afterwards`() = page {
        press(Key.Tab)
        press(Key.Enter)
        locked = true
        settle()
        assertTrue(!isOpen())
        press(Key.Enter)
        assertEquals(emptyList(), done)

        locked = false
        settle()
        assertTrue(!isOpen())
        click("Lainnya")
        assertTrue(isOpen())
    }
}
