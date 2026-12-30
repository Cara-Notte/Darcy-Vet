package darcy.veterinary.presentation.desktop.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import darcy.veterinary.presentation.desktop.pixel.PixelIcon
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.dp
import darcy.veterinary.domain.model.AppAppearance
import darcy.veterinary.presentation.desktop.TestScreen
import darcy.veterinary.presentation.desktop.drawOnce
import darcy.veterinary.presentation.desktop.theme.DarcyVetTheme
import darcy.veterinary.presentation.desktop.theme.DarkPalette
import darcy.veterinary.presentation.desktop.theme.LightPalette
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BlocksTest {
    private val scalings = listOf(1f, 1.25f, 1.5f)

    private fun PixelMap.row(y: Int) = List(width) { this[it, y] }

    /** The colours of a row as pieces of equal colour, each with its length. */
    private fun pieces(row: List<Color>): List<Pair<Color, Int>> = row.fold(emptyList()) { all, color ->
        if (all.lastOrNull()?.first == color) all.dropLast(1) + (color to all.last().second + 1) else all + (color to 1)
    }

    private fun blocks(done: Int, onAmber: Boolean = false, appearance: AppAppearance = AppAppearance.LIGHT) =
        pieces(drawOnce(140, 12) { DarcyVetTheme(appearance) { VisitBlocks(done, onAmber) } }.row(6)).filter { it.first.alpha > 0f }

    @Test
    fun `as many of the four blocks are filled as steps are done`() {
        for ((appearance, palette) in listOf(AppAppearance.LIGHT to LightPalette, AppAppearance.DARK to DarkPalette)) {
            for (done in 0..4) {
                assertEquals(List(4) { (if (it < done) palette.strong else palette.border) to 30 }, blocks(done, appearance = appearance))
            }
        }
    }

    @Test
    fun `on amber they are black and white in either mode`() {
        val expected = listOf(LightPalette.strong to 30) + List(3) { Color.White to 30 }
        AppAppearance.entries.forEach { assertEquals(expected, blocks(1, onAmber = true, it)) }
    }

    @Test
    fun `with names the steps can be read`() {
        TestScreen(600, 100) { VisitBlocks(1, names = listOf("Datang", "Catatan", "Bayar", "Selesai"), current = 1) }.use {
            assertEquals(listOf("Datang", "Catatan", "Bayar", "Selesai"), it.texts())
        }
    }

    @Test
    fun `a step's name that does not fit ends in an ellipsis`() {
        val long = "Catatan dokter hewan yang sangat panjang"
        TestScreen(200, 100) { VisitBlocks(1, names = listOf("Datang", long, "Bayar", "Selesai"), current = 1) }.use {
            assertTrue(it.isEllipsized(long))
        }
    }

    @Test
    fun `the main button is amber in either mode`() {
        for (appearance in AppAppearance.entries) {
            val drawn = drawOnce(200, 48) {
                DarcyVetTheme(appearance) { MainButton("Lanjut", {}, modifier = Modifier.fillMaxSize()) }
            }
            // Beside the word, inside the stepped corners.
            assertEquals(Color(0xFFF59E0B), drawn[10, 24], "$appearance")
            assertEquals(Color(0xFFF59E0B), drawn[190, 24], "$appearance")
        }
    }

    @Test
    fun `an icon button's modifier places all of it`() {
        TestScreen(400, 100) {
            Box(Modifier.width(400.dp)) {
                IconButton(PixelIcon.LEFT, "Kiri", {}, modifier = Modifier.align(Alignment.CenterEnd))
            }
        }.use { assertEquals(376f, it.buttonDescribed("Kiri").x) }
    }

    @Test
    fun `a stepped corner is one block of whole pixels, crisp at each scaling`() {
        for (scaling in scalings) {
            val step = (4 * scaling).roundToInt()
            val side = (40 * scaling).roundToInt()
            val drawn = drawOnce(side, side, scaling) { Box(Modifier.size(40.dp).background(Color.Black, PixelShape)) }
            for (y in 0 until side) for (x in 0 until side) {
                val corner = (x < step || x >= side - step) && (y < step || y >= side - step)
                assertEquals(if (corner) 0f else 1f, drawn[x, y].alpha, "$x $y at $scaling")
            }
        }
    }

    @Test
    fun `the focus ring goes around the button and shows on amber, white, black and red`() {
        val grounds = listOf(LightPalette.next, Color.White, LightPalette.strong, LightPalette.alert)
        for (appearance in AppAppearance.entries) for (ground in grounds) {
            val palette = if (appearance == AppAppearance.LIGHT) LightPalette else DarkPalette
            val row = ringedRow(appearance, ground)
            // From the left: the ground, the outer ring of 3, the gap of 2, and the button.
            assertEquals(palette.textPrimary, row[20 - 3], "$appearance on $ground")
            assertEquals(palette.onStrong, row[20 - 1], "$appearance on $ground")
            assertEquals(palette.strong, row[20])
            assertEquals(ground, row[20 - 6])
        }
    }

    private fun ringedRow(appearance: AppAppearance, ground: Color): List<Color> {
        val content: @Composable () -> Unit = {
            Box(Modifier.size(200.dp, 90.dp).background(ground).padding(20.dp)) { StrongButton("Datang", {}) }
        }
        return TestScreen(200, 90, appearance = appearance, content = content).use {
            it.press(Key.Tab)
            it.picture().row(44)
        }
    }
}
