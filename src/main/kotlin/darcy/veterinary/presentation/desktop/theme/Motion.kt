package darcy.veterinary.presentation.desktop.theme

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import java.io.File
import java.util.concurrent.TimeUnit

/** Nothing moves for longer than this. */
const val MOTION_MILLIS = 150

/** Whether anything may move. False unless the window says otherwise, so also in tests. */
val LocalMotion: ProvidableCompositionLocal<Boolean> = compositionLocalOf { false }

/**
 * Whether Windows has "Animation effects" on. Java has no desktop property for it, so this asks the registry, where
 * Windows keeps it. False when that fails. It starts a small program, so not for the thread that draws.
 */
internal fun windowsAnimates(): Boolean = try {
    val program = File(System.getenv("SystemRoot") ?: "C:\\Windows", "System32\\reg.exe").path
    val process = ProcessBuilder(program, "query", "HKCU\\Control Panel\\Desktop", "/v", "UserPreferencesMask")
        .redirectErrorStream(true).start()
    if (process.waitFor(5, TimeUnit.SECONDS)) {
        animationsOn(process.inputStream.bufferedReader().use { it.readText() })
    } else {
        process.destroy()
        false
    }
} catch (_: Exception) {
    // Only means that nothing moves.
    false
}

/**
 * [answer] has the settings as bytes, one bit for each. Bit 33 is the one that Windows' own programs ask for as
 * SPI_GETCLIENTAREAANIMATION.
 */
internal fun animationsOn(answer: String): Boolean {
    val bytes = Regex("""UserPreferencesMask\s+REG_BINARY\s+([0-9A-Fa-f]+)""").find(answer)?.groupValues?.get(1)
        ?.chunked(2)?.map { it.toInt(16) } ?: return false
    return (bytes.getOrNull(4) ?: 0) and 0x02 != 0
}
