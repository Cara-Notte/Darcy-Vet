package darcy.veterinary.presentation.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import darcy.veterinary.domain.model.AppAppearance
import darcy.veterinary.domain.model.AppLanguage
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.text.stringsFor
import darcy.veterinary.presentation.desktop.theme.DarcyTheme
import darcy.veterinary.presentation.desktop.theme.DarkPalette
import darcy.veterinary.presentation.desktop.theme.DarcyVetTheme
import darcy.veterinary.presentation.desktop.theme.LightPalette
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.assertTrue

/**
 * Draws [content] in both languages and both modes, so a person can look at the result.
 * [width] and [height] are in dp. [density] is Windows' scaling, such as 1.25.
 * Writes build/screens/<name>-<lang>-<mode>.png.
 */
fun renderGallery(
    name: String,
    width: Int = 1200,
    height: Int = 760,
    density: Float = 1f,
    content: @Composable () -> Unit
) {
    val directory = File("build/screens").apply { mkdirs() }
    for ((language, code) in listOf(AppLanguage.INDONESIAN to "id", AppLanguage.ENGLISH to "en")) {
        for (appearance in AppAppearance.entries) {
            val thread = TestThread()
            val size = IntSize((width * density).toInt(), (height * density).toInt())
            val scene = ImageComposeScene(size.width, size.height, Density(density), thread) {
                CompositionLocalProvider(LocalStrings provides stringsFor(language)) {
                    DarcyVetTheme(appearance) {
                        Box(Modifier.fillMaxSize().background(DarcyTheme.colors.background)) { content() }
                    }
                }
            }
            try {
                File(directory, "$name-$code-${appearance.name.lowercase()}.png").writeBytes(scene.settled(name, thread))
            } finally {
                scene.close()
            }
        }
    }
}

/** The first picture of [content], of [width] by [height] real pixels. */
fun drawOnce(width: Int, height: Int, density: Float = 1f, content: @Composable () -> Unit): PixelMap {
    val scene = ImageComposeScene(width, height, Density(density), TestThread(), content)
    try {
        return scene.render().use { it.toComposeImageBitmap().toPixelMap() }
    } finally {
        scene.close()
    }
}

/**
 * Renders until the picture stops changing, so that focus requests, dialogs and animations are finished.
 * Returns it as PNG.
 */
private fun ImageComposeScene.settled(name: String, thread: TestThread): ByteArray {
    var previous = ByteArray(0)
    var unchanged = 0
    repeat(MAX_FRAMES) { frame ->
        thread.catchUp()
        render(frame * FRAME_NANOS).use { image ->
            // Pixels, not PNG: encoding every frame would take most of the time a picture needs.
            val pixels = checkNotNull(Bitmap.makeFromImage(image).use { it.readPixels() }) { "Could not read $name" }
            unchanged = if (pixels.contentEquals(previous)) unchanged + 1 else 0
            if (unchanged >= STILL_FRAMES && !hasInvalidations()) {
                return checkNotNull(image.encodeToData(EncodedImageFormat.PNG)) { "Could not encode $name" }.bytes
            }
            previous = pixels
        }
    }
    error("$name was still changing after $MAX_FRAMES frames")
}

private const val FRAME_NANOS = 50_000_000L
private const val STILL_FRAMES = 10
private const val MAX_FRAMES = 200

/**
 * Fails when a dialog was saved while still fading in. A finished dialog is the one area that has exactly
 * its surface colour: everything behind it is darkened.
 */
fun assertDialogOpaque(name: String) {
    for (code in listOf("id", "en")) {
        for (appearance in AppAppearance.entries) {
            val file = File("build/screens/$name-$code-${appearance.name.lowercase()}.png")
            val image = ImageIO.read(file)
            val surface = when (appearance) {
                AppAppearance.LIGHT -> LightPalette
                AppAppearance.DARK -> DarkPalette
            }.surfaceStrong.toArgb()
            val pixels = image.getRGB(0, 0, image.width, image.height, null, 0, image.width)

            assertTrue(pixels.all { it ushr 24 == 0xFF }, "${file.name} has see-through pixels")
            val solid = pixels.count { it == surface }
            assertTrue(solid > SMALLEST_DIALOG_PIXELS, "${file.name} has only $solid pixels of dialog surface")
        }
    }
}

// About two thirds of the smallest dialog, which is 360 wide and some 180 high.
private const val SMALLEST_DIALOG_PIXELS = 40_000
