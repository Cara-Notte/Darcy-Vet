package darcy.veterinary.presentation.desktop.pixel

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import darcy.veterinary.domain.model.AppAppearance
import darcy.veterinary.domain.model.Species
import darcy.veterinary.presentation.desktop.drawOnce
import darcy.veterinary.presentation.desktop.theme.DarcyVetTheme
import darcy.veterinary.presentation.desktop.theme.OnNext
import java.security.MessageDigest
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

class PixelImageTest {
    private val scalings = listOf(1f, 1.25f, 1.5f)

    /** Not in any picture, so what is left out of a picture can be told. */
    private val ground = Color(0xFF00FF00)

    private fun draw(size: Dp, scaling: Float, appearance: AppAppearance, onAmber: Boolean = false, picture: PixelPicture): List<List<Color>> {
        val space = (size.value * scaling).roundToInt()
        val drawn = drawOnce(space, space, scaling) {
            DarcyVetTheme(appearance) {
                Box(Modifier.fillMaxSize().background(ground)) {
                    if (onAmber) OnNext { PixelImage(picture, size, null) } else PixelImage(picture, size, null)
                }
            }
        }
        return List(space) { y -> List(space) { x -> drawn[x, y] } }
    }

    private fun file(picture: PixelPicture, dark: Boolean): List<List<Color>> {
        val pixels = (if (dark) picture.dark else picture.light).toPixelMap()
        assertEquals(PICTURE_PIXELS to PICTURE_PIXELS, pixels.width to pixels.height, picture.file)
        return List(PICTURE_PIXELS) { y -> List(PICTURE_PIXELS) { x -> pixels[x, y].takeIf { it.alpha > 0f } ?: ground } }
    }

    /** [file] with every pixel [times] as large, in the middle of [space]. */
    private fun enlarged(file: List<List<Color>>, times: Int, space: Int): List<List<Color>> {
        val edge = Math.floorDiv(space - times * PICTURE_PIXELS, 2)
        return List(space) { y ->
            List(space) { x ->
                file.getOrNull(Math.floorDiv(y - edge, times))?.getOrNull(Math.floorDiv(x - edge, times)) ?: ground
            }
        }
    }

    @Test
    fun `every pixel of a picture is equally large and has its colour, at 100, 125 and 150 percent`() {
        val pictures = Species.entries.map { animalPicture(it.name) } + animalPicture("Kuda") + Pomeranian
        for (picture in pictures) for (scaling in scalings) for (appearance in AppAppearance.entries) {
            for (size in listOf(64.dp, 100.dp)) {
                val space = (size.value * scaling).roundToInt()
                val expected = enlarged(file(picture, appearance == AppAppearance.DARK), space / PICTURE_PIXELS, space)
                assertEquals(expected, draw(size, scaling, appearance, picture = picture), "${picture.file} $size $scaling $appearance")
            }
        }
    }

    @Test
    fun `a picture is never smaller than it is`() {
        val dog = animalPicture("DOG")
        assertEquals(enlarged(file(dog, false), 1, 20), draw(20.dp, 1f, AppAppearance.LIGHT, picture = dog))
    }

    @Test
    fun `on amber a picture keeps its black outline, also in dark mode`() {
        val cat = animalPicture("CAT")
        assertEquals(enlarged(file(cat, false), 2, 64), draw(64.dp, 1f, AppAppearance.DARK, onAmber = true, cat))
    }

    @Test
    fun `each of the 14 kinds has its own picture and anything typed gets the paw`() {
        val paw = animalPicture("Kuda")
        val pictures = Species.entries.map { animalPicture(it.name) }

        assertEquals(14, pictures.map { file(it, false) }.toSet().size)
        assertTrue(file(paw, false) !in pictures.map { file(it, false) })
        for (typed in listOf("", "dog", "Anjing", "Kucing Persia")) assertSame(paw, animalPicture(typed))
        assertNotSame(paw, animalPicture("DOG"))
    }

    @Test
    fun `in dark mode only the outline differs, and it is white`() {
        val pictures = Species.entries.map { animalPicture(it.name) } + animalPicture("Kuda")
        for (picture in pictures) {
            val expected = file(picture, false).map { row -> row.map { if (it == Color(0xFF101012)) Color(0xFFFAFAFA) else it } }
            assertEquals(expected, file(picture, true), picture.file)
        }
    }

    @Test
    fun `the two Pomeranians are byte for byte those of CARA`() {
        val expected = mapOf(
            "light" to "0015869c88f26961ed72b285b57018d831aaf5b2137936700b3268a29af9e4b6",
            "dark" to "3975b623334ac0b9f292f932006fe6c9175bef94bd6d6b49b5d0a42678d445b2"
        )
        expected.forEach { (mode, hash) ->
            val bytes = PixelPicture::class.java.getResourceAsStream("/pomeranian-$mode.png")!!.use { it.readBytes() }
            assertEquals(hash, MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) })
        }
    }

    @Test
    fun `every pixel of an icon is equally large, at 100, 125 and 150 percent`() {
        for (icon in PixelIcon.entries) for (scaling in scalings) {
            assertEquals(12 to 12, icon.grid.width to icon.grid.height, "$icon")
            val space = (24 * scaling).roundToInt()
            val times = space / 12
            val edge = (space - times * 12) / 2
            val drawn = drawOnce(space, space, scaling) { PixelIconImage(icon, null, Color.Black) }
            val filled = icon.grid.pieces.flatMap { (x, y, length) -> List(length) { x + it to y } }.toSet()
            for (y in 0 until space) for (x in 0 until space) {
                val pixel = Math.floorDiv(x - edge, times) to Math.floorDiv(y - edge, times)
                assertEquals(if (pixel in filled) 1f else 0f, drawn[x, y].alpha, "$icon at $scaling, $x $y")
            }
        }
    }

    @Test
    fun `no two icons are the same`() {
        assertEquals(PixelIcon.entries.size, PixelIcon.entries.map { it.grid.pieces }.toSet().size)
    }
}
