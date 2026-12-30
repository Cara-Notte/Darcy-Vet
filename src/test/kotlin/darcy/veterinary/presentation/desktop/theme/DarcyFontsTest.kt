package darcy.veterinary.presentation.desktop.theme

import androidx.compose.material.Text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.sp
import darcy.veterinary.domain.model.AppAppearance
import darcy.veterinary.presentation.desktop.drawOnce
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class DarcyFontsTest {
    private val pixel = PixelType()
    private val pixelStyles = with(pixel) {
        mapOf("small" to small, "heading" to heading, "name" to name, "clinic" to clinic, "title" to title, "big" to big, "huge" to huge)
    }
    private val pageStyles = with(DarcyTypography) {
        mapOf(
            "h1" to h1, "h2" to h2, "h3" to h3, "h4" to h4, "h5" to h5, "h6" to h6, "subtitle1" to subtitle1,
            "subtitle2" to subtitle2, "body1" to body1, "body2" to body2, "button" to button, "caption" to caption,
            "overline" to overline
        )
    }

    /** Which pixels [text] fills, row by row, and how wide it is. */
    private fun drawn(text: String, style: TextStyle) = drawn(AnnotatedString(text), style)

    private fun drawn(text: AnnotatedString, style: TextStyle): Pair<List<Boolean>, Int> {
        var width = 0
        val pixels = drawOnce(500, 80) {
            DarcyVetTheme(AppAppearance.LIGHT) { Text(text, style = style, onTextLayout = { width = it.size.width }) }
        }
        return List(500 * 80) { pixels[it % 500, it / 500].alpha > 0.5f } to width
    }

    @Test
    fun `no pixel letters below 28 sp, and no other letters below 16`() {
        (pixelStyles + pageStyles).forEach { (name, style) ->
            val least = if (style.fontFamily == PixelFamily) 28f else 16f
            assertTrue(style.fontSize.value >= least, "$name is ${style.fontSize}")
        }
        pixelStyles.forEach { (name, style) -> assertEquals(PixelFamily, style.fontFamily, name) }
    }

    @Test
    fun `both typefaces are the shipped ones`() {
        assertNotEquals<FontFamily>(FontFamily.Default, PixelFamily)
        assertNotEquals<FontFamily>(FontFamily.Default, TextFamily)
        val system = drawn("Klinik", TextStyle(fontFamily = FontFamily.Default, fontSize = 34.sp))
        assertNotEquals(system, drawn("Klinik", TextStyle(fontFamily = PixelFamily, fontSize = 34.sp)))
        assertNotEquals(system, drawn("Klinik", TextStyle(fontFamily = TextFamily, fontSize = 34.sp)))
    }

    @Test
    fun `each weight is drawn in its own`() {
        val weights = listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold)
        val ink = weights.map { weight ->
            drawn("Hewan", TextStyle(fontFamily = TextFamily, fontSize = 40.sp, fontWeight = weight)).first.count { it }
        }
        assertEquals(ink.sorted(), ink)
        assertEquals(4, ink.toSet().size, "$ink")
    }

    @Test
    fun `letters a typeface lacks are drawn by another one, never as a box`() {
        for (style in listOf(pixel.name, TextStyle(fontFamily = TextFamily, fontSize = 34.sp))) {
            // No typeface has this one, so it is what a box looks like.
            val box = drawn("\uE123", style).first
            assertTrue(box != drawn("A", style).first)
            for (letter in listOf("Ž", "ñ", "王", "🐶")) {
                val picture = drawn(letter, style).first
                assertTrue(picture.count { it } > 20, "$letter is empty")
                assertNotEquals(box, picture, "$letter is a box")
            }
        }
    }

    @Test
    fun `tabular digits are equally wide in both typefaces`() {
        for (style in listOf(pixel.name, TextStyle(fontFamily = TextFamily, fontSize = 34.sp))) {
            assertEquals(1, ('0'..'9').map { drawn(tabular("$it$it$it.$it$it$it"), style).second }.toSet().size)
            assertNotEquals(drawn("111111", style).second, drawn("000000", style).second, "Otherwise this says nothing")
        }
    }

    @Test
    fun `a missing or broken file falls back to the typeface of Windows`() {
        val whole = checkNotNull(DarcyTheme::class.java.getResourceAsStream("/fonts/Jersey20-Regular.ttf")).use { it.readBytes() }
        val make = { bytes: ByteArray -> FontFamily(Font("test", bytes)) }

        assertNotEquals<FontFamily>(FontFamily.Default, shippedFamily(whole, make))
        val broken = listOf(null, ByteArray(0), ByteArray(5000) { it.toByte() }, whole.copyOf(300), whole.copyOf(whole.size / 2))
        for (bytes in broken) {
            assertEquals<FontFamily>(FontFamily.Default, shippedFamily(bytes, make), "${bytes?.size} bytes")
        }
    }

    @Test
    fun `the animation setting of Windows is the second bit of the fifth byte`() {
        fun answer(bytes: String) = "\r\nHKEY_CURRENT_USER\\Control Panel\\Desktop\r\n    UserPreferencesMask    REG_BINARY    $bytes\r\n\r\n"

        assertTrue(animationsOn(answer("9E1E078012000000")))
        assertTrue(!animationsOn(answer("9E1E078010000000")))
        for (other in listOf("", "ERROR: The system was unable to find the specified registry key", answer("9E1E"))) {
            assertTrue(!animationsOn(other), other)
        }
    }
}
