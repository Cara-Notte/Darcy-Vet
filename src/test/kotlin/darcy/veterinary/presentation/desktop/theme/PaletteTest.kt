package darcy.veterinary.presentation.desktop.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PaletteTest {
    private val modes = mapOf("light" to LightPalette, "dark" to DarkPalette)

    /** Each mode, and each area that has colours of its own. */
    private val palettes = modes.flatMap { (mode, page) ->
        listOf(mode to page, "$mode, soft" to page.onSoft(), "$mode, menu" to menuPalette(page))
    }.toMap() + ("amber" to NextPalette)

    private fun contrast(first: Color, second: Color): Float {
        val (darker, lighter) = listOf(first.luminance(), second.luminance()).sorted()
        return (lighter + 0.05f) / (darker + 0.05f)
    }

    private fun assertReadable(name: String, text: Color, surface: Color) {
        val ratio = contrast(text, surface)
        assertTrue(ratio >= 4.5f, "$name has contrast $ratio")
    }

    @Test
    fun `text is readable on every surface in both modes`() {
        palettes.forEach { (name, palette) ->
            val texts = with(palette) {
                mapOf(
                    "textPrimary" to textPrimary, "textSecondary" to textSecondary, "textMuted" to textMuted, "warning" to warning
                )
            }
            val surfaces = with(palette) {
                mapOf("background" to background, "surfaceStrong" to surfaceStrong, "soft" to soft)
            }
            texts.forEach { (textName, text) ->
                surfaces.forEach { (surfaceName, surface) -> assertReadable("$name: $textName on $surfaceName", text, surface) }
            }
        }
    }

    @Test
    fun `buttons and blocks are readable, also under the mouse and held down`() {
        palettes.forEach { (name, palette) ->
            val pairs = with(palette) {
                mapOf("main" to (onNext to next), "strong" to (onStrong to strong), "quiet" to (textPrimary to quiet))
            }
            pairs.forEach { (button, colors) ->
                val (text, fill) = colors
                for (state in listOf(0f, HOVERED, PRESSED)) {
                    assertReadable("$name: $button at $state", text, text.copy(alpha = state).compositeOver(fill))
                }
            }
            assertReadable("$name: alert", palette.onAlert, palette.alert)
            assertReadable("$name: a picked choice that is off", palette.background, palette.textMuted)
        }
    }

    @Test
    fun `the focus ring shows on white, black, amber and red`() {
        val grounds = mapOf(
            "white" to LightPalette.background, "black" to DarkPalette.background,
            "amber" to LightPalette.next, "red" to LightPalette.alert
        )
        palettes.forEach { (name, palette) ->
            grounds.forEach { (ground, color) ->
                // Its two rings, of which one is enough.
                val best = maxOf(contrast(palette.onStrong, color), contrast(palette.textPrimary, color))
                assertTrue(best >= 4.5f, "$name on $ground: $best")
            }
            assertTrue(contrast(palette.onStrong, palette.textPrimary) >= 4.5f, "$name: the two rings")
        }
    }

    @Test
    fun `only amber and red are colours`() {
        palettes.forEach { (name, palette) ->
            // Blue-ish greys, as in the drawings, are at most a few steps from grey.
            palette.colours().filter { maxOf(it.red, it.green, it.blue) - minOf(it.red, it.green, it.blue) > 0.05f }.forEach {
                assertTrue(it in listOf(LightPalette.next, LightPalette.warning, DarkPalette.warning), "$name has $it")
            }
        }
    }

    @Test
    fun `every palette colour is opaque`() {
        palettes.values.forEach { palette -> palette.colours().forEach { assertEquals(1f, it.alpha) } }
    }

    private fun DarcyPalette.colours() = listOf(
        background, surfaceStrong, soft, border, line, textPrimary, textSecondary, textMuted, strong, onStrong,
        quiet, menu, next, onNext, warning, alert, onAlert
    )
}
