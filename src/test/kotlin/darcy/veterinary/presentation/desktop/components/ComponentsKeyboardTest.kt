package darcy.veterinary.presentation.desktop.components

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import darcy.veterinary.domain.model.AppAppearance
import darcy.veterinary.presentation.desktop.TestScreen
import darcy.veterinary.presentation.desktop.access.LocalLocked
import darcy.veterinary.presentation.desktop.pixel.PixelIcon
import darcy.veterinary.presentation.desktop.pixel.animalPicture
import darcy.veterinary.presentation.desktop.theme.DarcyVetTheme
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class ComponentsKeyboardTest {
    private class Keyboard(private val scene: ImageComposeScene) {
        private var time = 0L

        fun settle() = repeat(5) { time += 100_000_000L; scene.render(time) }

        @OptIn(InternalComposeUiApi::class)
        fun press(key: Key, times: Int = 1) = repeat(times) {
            scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown))
            scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp))
            settle()
        }

        fun click(x: Float, y: Float) {
            scene.sendPointerEvent(PointerEventType.Move, Offset(x, y))
            scene.sendPointerEvent(PointerEventType.Press, Offset(x, y), button = PointerButton.Primary)
            settle()
            scene.sendPointerEvent(PointerEventType.Release, Offset(x, y), button = PointerButton.Primary)
            settle()
        }
    }

    private fun withKeyboard(content: @Composable () -> Unit, test: Keyboard.() -> Unit) {
        val scene = ImageComposeScene(900, 900, Density(1f)) { DarcyVetTheme(AppAppearance.LIGHT) { content() } }
        try {
            Keyboard(scene).apply { settle() }.test()
        } finally {
            scene.close()
        }
    }

    @Test
    fun `Tab reaches the buttons and Enter and Space press them`() {
        val pressed = mutableListOf<String>()
        withKeyboard({
            Column {
                MainButton("Main", { pressed += "main" })
                QuietButton("Quiet", { pressed += "quiet" })
            }
        }) {
            press(Key.Tab)
            press(Key.Enter)
            press(Key.Tab)
            press(Key.Spacebar)
        }
        assertEquals(listOf("main", "quiet"), pressed)
    }

    @Test
    fun `choices can be picked with the keyboard`() {
        val picked = mutableListOf<String>()
        withKeyboard({ ChoiceRow(listOf("a", "b", "c"), "a", { it }) { picked += it } }) {
            press(Key.Tab, times = 2)
            press(Key.Spacebar)
            press(Key.Tab)
            press(Key.Enter)
        }
        assertEquals(listOf("b", "c"), picked)
    }

    @Test
    fun `Tab leaves a field, also one with several lines`() {
        var pressed = 0
        var text = "note"
        withKeyboard({
            Column {
                LabeledField("One", "x", {})
                LabeledField("Many", text, { text = it }, singleLine = false)
                MainButton("Next", { pressed++ })
            }
        }) {
            press(Key.Tab, times = 3)
            press(Key.Enter)
        }
        assertEquals(1, pressed)
        assertEquals("note", text)
    }

    @Test
    fun `a letter taken back before the screen is drawn again is gone`() {
        var text by mutableStateOf("")
        TestScreen(600, 300) { LabeledField("One", text, { text = it }) }.use {
            it.press(Key.Tab)
            it.type("ab")
            it.type("c", draw = false)
            it.press(Key.Backspace, draw = false)
            it.settle()

            assertEquals("ab", text)
        }
    }

    @Test
    fun `a suggestion can be picked with the keyboard`() {
        var value = ""
        var pressed = 0
        withKeyboard({
            var current by remember { mutableStateOf("") }
            Column {
                SuggestField("Vet", current, listOf("Andini", "Bagus"), { current = it; value = it })
                MainButton("Next", { pressed++ })
            }
        }) {
            press(Key.Tab) // the field
            press(Key.DirectionDown, times = 2) // Andini, Bagus
            press(Key.Enter)
            // Focus stays in the field, so the next Tab moves on to the button.
            press(Key.Tab)
            press(Key.Enter)
        }
        assertEquals("Bagus", value)
        assertEquals(1, pressed)
    }

    @Test
    fun `a suggestion can be picked with the mouse while typing`() {
        var value = ""
        withKeyboard({ SuggestField("Vet", value, listOf("Andini"), { value = it }) }) {
            press(Key.Tab)
            press(Key.DirectionDown)
            click(100f, 112f) // the first suggestion, just below the box
        }
        assertEquals("Andini", value)
    }

    @Test
    fun `in a box with suggestions too, a letter taken back before the screen is drawn again is gone`() {
        var text by mutableStateOf("")
        TestScreen(600, 300) { SuggestField("Vet", text, listOf("Andini"), { text = it }) }.use {
            it.press(Key.Tab)
            it.type("ab")
            it.type("c", draw = false)
            it.press(Key.Backspace, draw = false)
            it.settle()

            assertEquals("ab", text)
        }
    }

    @Test
    fun `calendar days can be picked with the keyboard and early days cannot`() {
        val picked = mutableListOf<LocalDate>()
        withKeyboard({
            CalendarPicker(LocalDate.of(2026, 12, 24), { picked += it }, earliest = LocalDate.of(2026, 12, 30))
        }) {
            press(Key.Tab, times = 2) // next month (previous is off), then the first day that is allowed
            press(Key.Enter)
        }
        assertEquals(listOf(LocalDate.of(2026, 12, 30)), picked)
    }

    @Test
    fun `the calendar opens on a month with days that can be picked`() {
        val picked = mutableListOf<LocalDate>()
        withKeyboard({
            CalendarPicker(LocalDate.of(2026, 10, 5), { picked += it }, earliest = LocalDate.of(2026, 12, 24))
        }) {
            press(Key.Tab, times = 2) // next month (previous is off), then the first day that is allowed
            press(Key.Enter)
        }
        assertEquals(listOf(LocalDate.of(2026, 12, 24)), picked)
    }

    @Test
    fun `the month of a birth date can be chosen and cleared with the keyboard`() {
        val months = mutableListOf<Int?>()
        withKeyboard({
            var month by remember { mutableStateOf<Int?>(null) }
            BirthDateFields("", month, "", { _, chosen, _ -> month = chosen; months += chosen }, null)
        }) {
            press(Key.Tab, times = 2) // day, month
            press(Key.Enter) // opens the list with focus on January
            press(Key.Tab, times = 2)
            press(Key.Enter) // March, and focus returns to the month button
            press(Key.Enter) // opens the list with focus on March
            press(Key.Tab, times = 10) // April to December, then the clear button
            press(Key.Enter)
        }
        assertEquals(listOf(3, null), months)
    }

    @Test
    fun `a dialog starts on the safe answer`() {
        val answers = mutableListOf<String>()
        withKeyboard({
            ConfirmDialog("Title", "Body", "Yes", "No", { answers += "yes" }, { answers += "no" })
        }) {
            press(Key.Enter)
            press(Key.Tab)
            press(Key.Enter)
        }
        assertEquals(listOf("no", "yes"), answers)
    }

    @Test
    fun `the grid of pictures is one stop for Tab, and arrow keys go through it`() {
        var picked by mutableStateOf<String?>("c")
        val kinds = listOf("a", "b", "c", "d", "e", "f", "g")
        var next = 0
        // Room for three beside each other.
        TestScreen(430, 700) {
            Column {
                IconChoice(kinds, picked, { animalPicture("DOG") }, { it }) { picked = it }
                MainButton("Next", { next++ })
            }
        }.use {
            fun afterPressing(keys: List<Key>): String? {
                keys.forEach { key -> it.press(key) }
                it.press(Key.Spacebar)
                return picked
            }
            assertEquals("b", afterPressing(listOf(Key.Tab, Key.DirectionLeft)), "it starts on the picked one")
            assertEquals("e", afterPressing(listOf(Key.DirectionDown)))
            assertEquals("d", afterPressing(listOf(Key.DirectionLeft)))
            assertEquals("g", afterPressing(listOf(Key.DirectionDown, Key.DirectionDown)), "nothing is below the last row")
            assertEquals("g", afterPressing(listOf(Key.DirectionRight)))
            assertEquals("d", afterPressing(listOf(Key.DirectionUp)))

            it.press(Key.Tab)
            it.press(Key.Enter)
            assertEquals(1, next)
            assertEquals("d", picked)
        }
    }

    @Test
    fun `a picture is picked by mouse`() {
        var picked by mutableStateOf<String?>(null)
        TestScreen(430, 400) {
            IconChoice(listOf("a", "b"), picked, { animalPicture("DOG") }, { it }) { picked = it }
        }.use {
            it.click(it.places("b").single())
            assertEquals("b", picked)
        }
    }

    @Test
    fun `a button that is off can't be reached or pressed`() {
        var pressed = 0
        TestScreen(600, 200) {
            Column {
                MainButton("Off", { pressed++ }, enabled = false)
                IconButton(PixelIcon.PLUS, "Tambah", { pressed += 10 }, enabled = false)
                IconButton(PixelIcon.MINUS, "Kurangi", { pressed += 100 })
            }
        }.use {
            it.press(Key.Tab)
            it.press(Key.Enter)
            it.click(it.places("Off").single())
            it.click(it.buttonDescribed("Tambah"))
            assertEquals(100, pressed)
        }
    }

    @Test
    fun `an icon alone says what it does to the mouse, but not while locked`() {
        var locked by mutableStateOf(false)
        TestScreen(600, 200) {
            CompositionLocalProvider(LocalLocked provides locked) { IconButton(PixelIcon.PLUS, "Tambah", {}) }
        }.use {
            it.rest(it.buttonDescribed("Tambah"))
            assertEquals(listOf("Tambah"), it.texts())
            locked = true
            it.settle()
            assertEquals(emptyList(), it.texts())
        }
    }
}
