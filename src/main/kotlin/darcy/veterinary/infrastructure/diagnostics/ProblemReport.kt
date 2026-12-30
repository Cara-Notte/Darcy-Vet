package darcy.veterinary.infrastructure.diagnostics

import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.time.Clock
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import javax.swing.filechooser.FileSystemView

/** The one file a clinic sends to CARA, saved to the desktop. In plain English, as it is for CARA. */
class ProblemReport(
    private val log: ErrorLog,
    private val desktop: () -> Path = ::userDesktop,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val facts: () -> List<String>
) {
    /** Writes a new file, never over an earlier one, and returns where it is. May throw, and may take long. */
    fun save(): Path {
        val now = LocalDateTime.now(clock)
        val folder = desktop()
        val name = "masalah-darcy-vet-${now.toLocalDate()}"
        val bytes = withoutUserFolder(text(now)).toByteArray()
        for (number in 1..MAX_REPORTS_A_DAY) {
            val file = folder.resolve(if (number == 1) "$name.txt" else "$name-$number.txt")
            try {
                // Only creating it tells for sure: an unreachable folder can't say what it holds.
                return Files.write(file, bytes, StandardOpenOption.CREATE_NEW)
            } catch (_: FileAlreadyExistsException) {
                // Take the next number.
            }
        }
        throw FileAlreadyExistsException("$name.txt and every number up to $MAX_REPORTS_A_DAY")
    }

    private fun text(now: LocalDateTime): String = buildString {
        appendLine("Darcy Vet problem report")
        appendLine("Made: ${now.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))}")
        appendLine("Version: $APP_VERSION")
        appendLine("Windows: ${windowsVersion()}")
        appendLine()
        appendLine("Facts:")
        readFacts().forEach { appendLine("  $it") }
        appendLine()
        appendLine("Errors, oldest first:")
        append(log.notes().ifEmpty { "None noted.\n" })
    }

    /** The app may be broken when a report is asked for, also its installation, so failing facts must not stop it. */
    private fun readFacts(): List<String> = try {
        facts()
    } catch (error: Throwable) {
        log.note(error, "report")
        listOf("Could not be read: ${error.javaClass.name}")
    }
}

private const val MAX_REPORTS_A_DAY = 1000

/** The desktop as Windows knows it, which follows one that was moved to OneDrive. */
internal fun userDesktop(): Path =
    runCatching { FileSystemView.getFileSystemView().homeDirectory.toPath() }
        .getOrElse { Path.of(System.getProperty("user.home")) }
