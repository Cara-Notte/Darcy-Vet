package darcy.veterinary.domain.model

enum class AppLanguage {
    INDONESIAN,
    ENGLISH
}

enum class AppAppearance {
    LIGHT,
    DARK
}

/** What a receipt says about the clinic. */
data class ClinicDetails(
    val name: String = "",
    val address: String = "",
    val phone: String = "",
    /** The last line. Null shows the default in the app's language, and blank leaves the line out. */
    val closing: String? = null
)

/** In letters and emoji, each of which counts as one. */
const val MAX_CLINIC_NAME = 80

/** Every kind of space, also the ones that come with pasted text. */
private val Spaces = Regex("[\\s\\p{Z}]+")

private fun spaced(typed: String) = typed.split(Spaces).filter { it.isNotEmpty() }.joinToString(" ")

private fun String.fits() = codePointCount(0, length) <= MAX_CLINIC_NAME

/** Never through the middle of an emoji. */
private fun String.cut() = if (fits()) this else substring(0, offsetByCodePoints(0, MAX_CLINIC_NAME))

/** Letters by their type, though nothing is seen of them: the fillers of Korean, and the empty Braille pattern. */
private val BlankLetters = setOf(0x115F, 0x1160, 0x3164, 0xFFA0, 0x2800)

private fun isSeen(letter: Int): Boolean = when (Character.getType(letter).toByte()) {
    Character.FORMAT, Character.CONTROL, Character.NON_SPACING_MARK, Character.ENCLOSING_MARK,
    Character.SPACE_SEPARATOR -> false
    else -> letter !in BlankLetters
}

/**
 * The clinic's name as it is kept and shown. Empty when [typed] is no name, also when it is only of characters that
 * show nothing. Within a name those stay, as emoji and several scripts are joined by them.
 */
fun clinicName(typed: String): String {
    val name = spaced(typed).cut().trim()
    return if (name.codePoints().anyMatch(::isSeen)) name else ""
}

/** What the name box shows while [typed] is being typed: as typed, as long as the name is not too long. */
fun clinicNameBox(typed: String): String = if (spaced(typed).fits()) typed else clinicName(typed)

/** [heightMm] is null for a roll, which is as long as what is printed. */
enum class PaperSize(val widthMm: Int, val heightMm: Int?, val marginMm: Int) {
    MM58(58, null, 5),
    MM80(80, null, 4),
    A5(148, 210, 12),
    A4(210, 297, 15)
}

data class AppSettings(
    val language: AppLanguage = AppLanguage.INDONESIAN,
    val appearance: AppAppearance = AppAppearance.LIGHT,
    val clinic: ClinicDetails = ClinicDetails(),
    /** Null until a printer is chosen. */
    val printerName: String? = null,
    val paper: PaperSize = PaperSize.MM80
)
