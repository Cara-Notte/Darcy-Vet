package darcy.veterinary.presentation.desktop.theme

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.sp
import darcy.veterinary.infrastructure.diagnostics.Errors
import java.nio.ByteBuffer
import org.jetbrains.skia.Data
import org.jetbrains.skia.FontMgr

private const val PIXEL_FILE = "/fonts/Jersey20-Regular.ttf"
private const val TEXT_FILE = "/fonts/SchibstedGrotesk.ttf"

/** Jersey 20. Only for what [PixelType] lists, and never below 28 sp. */
internal val PixelFamily: FontFamily by lazy {
    // It has one weight. Bold is not asked for, and is not made up either: see PixelType.
    shippedFamily(resource(PIXEL_FILE)) { FontFamily(Font("Jersey 20", it)) }
}

/** Schibsted Grotesk, for everything else. */
internal val TextFamily: FontFamily by lazy {
    shippedFamily(resource(TEXT_FILE)) { bytes ->
        val weights = listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold)
        FontFamily(
            weights.map { weight ->
                Font(
                    "Schibsted Grotesk ${weight.weight}", bytes, weight,
                    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight))
                )
            }
        )
    }
}

private fun resource(path: String): ByteArray? = try {
    DarcyTheme::class.java.getResourceAsStream(path)?.use { it.readBytes() }
} catch (error: Exception) {
    Errors.note(error, "typeface")
    null
}

// Some native font loaders can draw a glyph even when the rest of a TTF is truncated.
// Check every table in the big-endian sfnt directory before handing the font to Skia.
private fun hasCompleteTables(bytes: ByteArray): Boolean {
    if (bytes.size < 12) return false
    val font = ByteBuffer.wrap(bytes)
    val count = font.getShort(4).toInt() and 0xffff
    if (count == 0 || 12 + count * 16 > bytes.size) return false
    return (0 until count).all { index ->
        val entry = 12 + index * 16
        val offset = font.getInt(entry + 8)
        val length = font.getInt(entry + 12)
        offset in 0..bytes.size && length in 0..(bytes.size - offset)
    }
}

/** Use the system font when the bundled typeface is missing or unreadable. */
internal fun shippedFamily(bytes: ByteArray?, family: (ByteArray) -> FontFamily): FontFamily = try {
    checkNotNull(bytes) { "A typeface is missing" }
    check(hasCompleteTables(bytes)) { "Incomplete font tables" }
    // Asked here, as Compose would only find out while drawing, and then stop the app.
    val typeface = Data.makeFromBytes(bytes).use { FontMgr.default.makeFromData(it) }
    check(typeface != null && typeface.use { it.getUTF32Glyph('A'.code) } != 0.toShort()) { "A typeface can't be read" }
    family(bytes)
} catch (error: Exception) {
    Errors.note(error, "typeface")
    FontFamily.Default
}

/**
 * Pixel letters: the clinic's name, titles and headings, pet names, dates and times in lists, totals and counts.
 * Never for notes, forms, warnings or messages, and never smaller than [small].
 */
data class PixelType(
    /** The smallest there is, for dates in lists. */
    val small: TextStyle = pixel(28),
    val heading: TextStyle = pixel(32),
    /** A pet's name or a time in a list. */
    val name: TextStyle = pixel(34),
    /** The clinic's name in the side menu. */
    val clinic: TextStyle = pixel(34),
    val title: TextStyle = pixel(48),
    /** A total, or the pet to help next. */
    val big: TextStyle = pixel(60),
    /** Today's money on Laporan. */
    val huge: TextStyle = pixel(120)
)

private fun pixel(size: Int) =
    TextStyle(fontFamily = PixelFamily, fontSize = size.sp, fontWeight = FontWeight.Normal, fontSynthesis = FontSynthesis.None)

/** [text] with digits of equal width, for amounts and counts that stand below each other. */
fun tabular(text: String): AnnotatedString = buildAnnotatedString {
    append(text)
    // Only the digits: the typeface would make its full stops and commas as wide, and tear an amount apart.
    for (digits in Regex("[0-9]+").findAll(text)) {
        addStyle(SpanStyle(fontFeatureSettings = "tnum"), digits.range.first, digits.range.last + 1)
    }
}
