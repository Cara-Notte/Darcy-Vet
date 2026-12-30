package darcy.veterinary.presentation.desktop.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.dp
import darcy.veterinary.presentation.desktop.TestScreen
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SecondClickTest {
    private val middle = Offset(300f, 300f)

    /** Steps that each fill the screen with their main button. */
    private inner class Steps {
        var step by mutableStateOf(0)
        val screen = TestScreen(600, 600) {
            val now = step
            Box(Modifier.fillMaxSize().ignoreSecondClick { step }) {
                MainButton("Step $now", { step++ }, modifier = Modifier.fillMaxSize())
            }
        }
    }

    @Test
    fun `a double-click moves on one step`() = with(Steps()) {
        screen.use {
            it.doubleClick(middle)
            assertEquals(1, step)
        }
    }

    @Test
    fun `also when the second click comes before the new step is drawn`() = with(Steps()) {
        screen.use {
            it.doubleClick(middle, draw = false)
            assertEquals(1, step)
        }
    }

    @Test
    fun `clicking on and on moves on one step until there is a pause`() = with(Steps()) {
        screen.use {
            repeat(6) { _ ->
                it.click(middle)
                it.pass(200)
            }
            assertEquals(1, step)

            it.pass(400)
            it.click(middle)
            assertEquals(2, step)
        }
    }

    @Test
    fun `single clicks and the keyboard always work`() = with(Steps()) {
        screen.use {
            repeat(3) { _ ->
                it.click(middle)
                it.pass(600)
            }
            assertEquals(3, step)

            it.press(Key.Tab)
            repeat(3) { _ -> it.press(Key.Enter) }
            assertEquals(6, step)
        }
    }

    @Test
    fun `fast clicks that change nothing else on screen all count`() {
        var count = 0
        TestScreen(600, 600) {
            Box(Modifier.fillMaxSize().ignoreSecondClick { "same" }) {
                MainButton("More", { count++ }, modifier = Modifier.fillMaxSize())
            }
        }.use {
            it.doubleClick(middle)
            it.doubleClick(middle)
        }
        assertEquals(4, count)
    }

    @Test
    fun `after a change, presses elsewhere are only ignored for as long as a double-click takes`() {
        var step by mutableStateOf(0)
        var other = 0
        TestScreen(600, 600) {
            val now = step
            Row(Modifier.fillMaxSize().ignoreSecondClick { step }) {
                MainButton("Step $now", { step++ }, modifier = Modifier.width(300.dp).fillMaxHeight())
                MainButton("Other", { other++ }, modifier = Modifier.width(300.dp).fillMaxHeight())
            }
        }.use {
            it.click(Offset(100f, 300f))
            assertEquals(1, step)
            it.pass(190)
            it.click(Offset(500f, 300f))
            assertEquals(0, other)
            it.pass(260)
            it.click(Offset(500f, 300f))
            assertEquals(1, other)
        }
    }

    /** A button that takes money, with another one to its left. */
    private inner class Money(shown: Boolean = true) {
        var shown by mutableStateOf(shown)
        var down by mutableStateOf(0.dp)
        var paid = 0
        val pay = Offset(500f, 300f)
        val elsewhere = Offset(100f, 300f)
        val screen = TestScreen(600, 600) {
            Row(Modifier.fillMaxSize().ignoreSecondClick { "same" }) {
                MainButton("Other", {}, modifier = Modifier.width(300.dp).fillMaxHeight())
                if (this@Money.shown) {
                    Box(Modifier.padding(top = down)) {
                        MainButton("Pay", { paid++ }, modifier = Modifier.width(300.dp).height(500.dp).onlyFirstClick())
                    }
                }
            }
        }
    }

    @Test
    fun `a press at another place counts as soon as a hand can get there`() {
        // From the press to the next one. A click takes 60 of it.
        for (millis in listOf(250L, 300L, 350L, 450L)) with(Money()) {
            screen.use {
                it.click(elsewhere)
                it.pass(millis - 60)
                it.click(pay)
                assertEquals(1, paid, "$millis")
            }
        }
    }

    @Test
    fun `a press that came too soon doesn't make the next one wait`() = with(Money()) {
        screen.use {
            it.click(elsewhere)
            it.pass(40)
            it.click(pay)
            assertEquals(0, paid)
            it.pass(240)
            it.click(pay)
            assertEquals(1, paid)
        }
    }

    @Test
    fun `a double or triple click on it, also one that shakes a little, counts once`() = with(Money()) {
        screen.use {
            it.click(pay)
            it.pass(120)
            it.click(pay + Offset(6f, 4f))
            it.pass(120)
            it.click(pay - Offset(5f, 5f))
            assertEquals(1, paid)
        }
    }

    @Test
    fun `it is not pressed right after it appeared or moved under the mouse, without any click`() {
        val changes = listOf<(Money) -> Unit>({ it.shown = true }, { it.down = 40.dp })
        for ((index, change) in changes.withIndex()) with(Money(shown = index != 0)) {
            screen.use {
                it.pass(5_000)
                change(this)
                it.settle(frames = 3, millis = 50)
                it.click(pay)
                assertEquals(0, paid, "change $index")
                it.settle()
                it.pass(600)
                it.click(pay)
                assertEquals(1, paid, "change $index")
            }
        }
    }

    /** A button that fills the screen and opens a question, so both are under the mouse. */
    private inner class Question(open: Boolean = false) {
        var open by mutableStateOf(open)
        val answers = mutableListOf<String>()
        val screen = TestScreen(600, 600) {
            Box(Modifier.fillMaxSize().ignoreSecondClick { this@Question.open }) {
                MainButton("Ask", { this@Question.open = true }, modifier = Modifier.fillMaxSize())
            }
            if (this@Question.open) {
                ConfirmDialog(
                    "Title", "Body", "Yes", "No",
                    { answers += "yes"; this@Question.open = false },
                    { answers += "no"; this@Question.open = false }
                )
            }
        }
    }

    /** Where the question's main button is. Only the question is looked in, not the page behind it. */
    private fun answerPosition(): Offset = Question(open = true).screen.use { it.mainButton() }

    @Test
    fun `a question without a main button to press is not answered for by the page behind it`() {
        TestScreen(600, 600) {
            MainButton("Ask", {})
            ConfirmDialog("Title", "Body", "Yes", "No", {}, {}, confirmEnabled = false)
        }.use { assertFailsWith<IllegalStateException> { it.mainButton() } }
    }

    @Test
    fun `a double-click opens a question without answering it`() {
        val yes = answerPosition()
        with(Question()) {
            screen.use {
                it.doubleClick(yes)
                assertEquals(true, open)
                assertEquals(emptyList(), answers)

                it.pass(600)
                it.click(yes)
                assertEquals(listOf("yes"), answers)
            }
        }
    }

    @Test
    fun `a double-click beside a question leaves it open`() = with(Question()) {
        screen.use {
            it.doubleClick(Offset(20f, 20f))
            assertEquals(true, open)
            assertEquals(emptyList(), answers)
        }
    }

    @Test
    fun `a double-click on an answer does not press what was behind it`() {
        val yes = answerPosition()
        with(Question(open = true)) {
            screen.use {
                it.doubleClick(yes)
                assertEquals(listOf("yes"), answers)
                assertEquals(false, open)
            }
        }
    }
}
