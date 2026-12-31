package darcy.veterinary.presentation.desktop.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import darcy.veterinary.presentation.desktop.TestScreen
import darcy.veterinary.presentation.desktop.theme.TextFamily
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShortAlertTest {
    private val more = { count: Int -> "+$count lagi" }

    /** What is shown of [things] in two lines of [width], and every text that was laid out for it. */
    private fun shown(things: List<String>, width: Int = 200, check: (String, (String) -> Int?) -> Unit = { _, _ -> }): Pair<String, List<String>> {
        val measured = mutableListOf<String>()
        lateinit var measurer: TextMeasurer
        return TestScreen(300, 100) { measurer = rememberTextMeasurer() }.use {
            fun fitting(text: String): Int? {
                val layout = measurer.measure(
                    text, TextStyle(fontFamily = TextFamily, fontSize = 18.sp), maxLines = 2, constraints = Constraints(maxWidth = width)
                )
                return if (layout.hasVisualOverflow) layout.getLineEnd(layout.lineCount - 1, visibleEnd = true) else null
            }
            val result = shortened(things.size, { "Alergi: " + things.take(it).joinToString(", ") }, more) {
                measured += it
                fitting(it)
            }
            assertNull(fitting(result), "$result does not fit")
            check(result, ::fitting)
            result to measured
        }
    }

    private fun assertFewMeasured(measured: List<String>) {
        assertTrue(measured.size <= 20, "${measured.size} times")
        assertTrue(measured.count { it.length > 500 } <= 1, "long ones: ${measured.count { it.length > 500 }}")
    }

    @Test
    fun `5,000 letters without a comma are cut after a few measurings`() {
        for (entry in listOf("obat".repeat(1_250), "obat ".repeat(1_000).trim(), "\uD83D\uDC36".repeat(2_500))) {
            val (text, measured) = shown(listOf(entry))
            assertFewMeasured(measured)
            assertTrue(text.startsWith("Alergi: ") && text.endsWith("…") && text.length > 15, text)
            assertTrue(!text.dropLast(1).last().isHighSurrogate(), "half an emoji")
        }
    }

    @Test
    fun `a warning is cut at the last letter that fits, also in the middle of a word`() {
        val entries = listOf("Amoksisilin klavulanat potasium dan sefaleksin", "obat".repeat(1_250), "Obat kutu berbahan fipronil dan sampo beraroma ".repeat(20))
        for (entry in entries) for (width in listOf(110, 160, 200, 226, 260)) for (others in listOf(0, 2)) {
            val things = listOf(entry) + List(others) { "Ayam" }
            val rest = if (others > 0) " +$others lagi" else ""
            val (_, measured) = shown(things, width) { text, fitting ->
                val whole = "Alergi: $entry"
                val longest = if (fitting(whole + rest) == null) whole + rest else (0..minOf(whole.length, 200)).map { whole.take(it).trimEnd() + "…" + rest }.last { fitting(it) == null }
                assertEquals(longest, text, "in $width")
            }
            assertFewMeasured(measured)
        }
    }

    @Test
    fun `a long first one is cut and the others are counted`() {
        val (text, measured) = shown(listOf("obat".repeat(1_250), "Ayam", "Kacang"))
        assertFewMeasured(measured)
        assertTrue(text.endsWith("… +2 lagi"), text)
    }

    @Test
    fun `of very many as many as fit are named after a few measurings`() {
        val (text, measured) = shown(List(1_000) { "Obat$it" })
        assertFewMeasured(measured)
        val named = Regex("Obat").findAll(text).count()
        assertTrue(named >= 2 && text.endsWith(" +${1_000 - named} lagi"), text)
    }

    @Test
    fun `what fits is shown whole after one measuring`() {
        assertEquals("Alergi: Ayam, Susu" to listOf("Alergi: Ayam, Susu"), shown(listOf("Ayam", "Susu")))
    }

    @Test
    fun `it is drawn as cut`() {
        TestScreen(300, 200) { Box(Modifier.width(226.dp)) { ShortAlert(1, 2, { "Alergi: " + "obat".repeat(1_250) }, more) } }.use {
            assertTrue(it.drawnTexts().single().length in 15..100)
        }
    }
}
