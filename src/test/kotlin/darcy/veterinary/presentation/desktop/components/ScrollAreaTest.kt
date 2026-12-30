package darcy.veterinary.presentation.desktop.components

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.dp
import darcy.veterinary.presentation.desktop.TestScreen
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ScrollAreaTest {
    private fun area(lines: Int) = TestScreen(400, 300) {
        ScrollArea(Modifier.fillMaxSize(), keys = true) { repeat(lines) { Text("line $it", Modifier.height(48.dp)) } }
    }

    @Test
    fun `a page with nothing to focus scrolls by keyboard`() {
        area(30).use { screen ->
            screen.press(Key.Tab)
            assertNotNull(screen.focused())
            fun top() = screen.places("line 1").single().y

            val start = top()
            screen.press(Key.DirectionDown)
            assertTrue(top() < start)
            screen.press(Key.DirectionUp)
            assertEquals(start, top())

            screen.press(Key.PageDown)
            assertEquals(listOf(false), screen.whole("line 0"))
            screen.press(Key.PageUp)
            assertEquals(listOf(true), screen.whole("line 0"))

            screen.press(Key.MoveEnd)
            assertEquals(listOf(true), screen.whole("line 29"))
            screen.press(Key.MoveHome)
            assertEquals(listOf(true), screen.whole("line 0"))
            assertNotEquals(listOf(true), screen.whole("line 29"))
        }
    }

    @Test
    fun `a page that fits is no stop for Tab`() {
        area(2).use { screen ->
            screen.press(Key.Tab)
            assertNull(screen.focused())
        }
    }

    @Test
    fun `keys on a focused child do not scroll it away`() {
        TestScreen(400, 300) {
            ScrollArea(Modifier.fillMaxSize(), keys = true) {
                QuietButton("atas", {})
                repeat(30) { Text("line $it", Modifier.height(48.dp)) }
            }
        }.use { screen ->
            var presses = 0
            while (screen.focused()?.first != listOf("atas") && presses++ < 3) screen.press(Key.Tab)

            for (key in listOf(Key.DirectionDown, Key.DirectionUp, Key.MoveEnd)) {
                screen.press(key)
                assertEquals(listOf(true), screen.whole("atas"), key.toString())
            }
        }
    }

    @Test
    fun `the lines of a short list that is cut off scroll by keyboard`() {
        TestScreen(400, 300) {
            LimitedScroll(120.dp) { repeat(20) { Text("line $it", Modifier.height(48.dp)) } }
        }.use { screen ->
            screen.press(Key.Tab)
            screen.press(Key.MoveEnd)
            assertEquals(listOf(true), screen.whole("line 19"))
        }
    }
}
