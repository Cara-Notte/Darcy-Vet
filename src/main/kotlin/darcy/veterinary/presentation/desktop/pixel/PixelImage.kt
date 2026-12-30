package darcy.veterinary.presentation.desktop.pixel

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import darcy.veterinary.presentation.desktop.theme.DarcyTheme
import org.jetbrains.skia.Image

/** How many pixels every animal is wide and high, and the Pomeranian too. */
internal const val PICTURE_PIXELS = 32

/** A square picture of [PICTURE_PIXELS], drawn once for a light ground and once for a dark one. */
class PixelPicture internal constructor(internal val file: String) {
    internal val light: ImageBitmap by lazy { load("light") }
    internal val dark: ImageBitmap by lazy { load("dark") }

    private fun load(mode: String): ImageBitmap {
        val path = "/$file-$mode.png"
        val bytes = checkNotNull(PixelPicture::class.java.getResourceAsStream(path)) { "$path is missing" }.use { it.readBytes() }
        return Image.makeFromEncoded(bytes).use { it.toComposeImageBitmap() }
    }
}

/**
 * [picture] at the largest whole multiple of its size in real pixels that fits [size], without smoothing, in the
 * middle of the space. Never smaller than it is. Null as [description] when a word beside it says the same.
 */
@Composable
fun PixelImage(picture: PixelPicture, size: Dp, description: String?, modifier: Modifier = Modifier) {
    val bitmap = if (DarcyTheme.colors.isDark) picture.dark else picture.light
    Spacer(
        modifier.described(description).marked(picture).size(size).drawBehind {
            val pixel = pixelSize(this.size.minDimension.toInt(), PICTURE_PIXELS)
            val drawn = pixel * PICTURE_PIXELS
            drawImage(
                bitmap,
                dstOffset = IntOffset((this.size.width.toInt() - drawn).floorDiv(2), (this.size.height.toInt() - drawn).floorDiv(2)),
                dstSize = IntSize(drawn, drawn),
                filterQuality = FilterQuality.None
            )
        }
    )
}

/** Marks the Pomeranian, so that a test can find it. */
internal val IsPomeranian = SemanticsPropertyKey<Unit>("IsPomeranian")

private fun Modifier.marked(picture: PixelPicture): Modifier =
    if (picture === Pomeranian) semantics { set(IsPomeranian, Unit) } else this

internal fun Modifier.described(description: String?): Modifier = if (description == null) this else semantics {
    contentDescription = description
    role = Role.Image
}

/** How many real pixels one pixel of a picture takes, when [pixels] of them have to fit in [space]. */
internal fun pixelSize(space: Int, pixels: Int): Int = (space / pixels).coerceAtLeast(1)
