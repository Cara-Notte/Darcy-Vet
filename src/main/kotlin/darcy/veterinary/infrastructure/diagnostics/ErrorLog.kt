package darcy.veterinary.infrastructure.diagnostics

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.sql.SQLException
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Collections
import java.util.IdentityHashMap
import java.util.Properties
import kotlin.coroutines.cancellation.CancellationException

/** The version written in build.gradle.kts, which the build puts in a resource. */
val APP_VERSION: String = ErrorLog::class.java.getResourceAsStream("/darcy-version.properties")
    ?.use { stream -> Properties().apply { load(stream) }.getProperty("version") }
    ?: "unknown"

/**
 * One file of error notes per day in [directory]: the kind of each error and its place in the
 * code, never its message, which can contain what the clinic typed. Notes are kept for 90 days,
 * at most 1 MB a day and 5 MB in all. An error that keeps coming back at the same place is noted once an hour with a
 * count, so that it doesn't push out the others.
 *
 * Safe to call from any thread. Never throws.
 */
class ErrorLog(private val directory: Path, private val clock: Clock = Clock.systemDefaultZone()) {
    /** The open page, such as "Today", set by the shell. Never an ID. */
    @Volatile
    var page: String = ""

    /** An error that was noted at [notedAt], and how often it came back since. */
    private class Repeating(val title: String, val notedAt: LocalDateTime) {
        var times = 0
        var last = notedAt
    }

    /** By what tells one error from another. The one noted longest ago is first. */
    private val repeating = LinkedHashMap<String, Repeating>()

    /** [during] is a fixed word in code, such as "backup". Work that was cancelled is no error. */
    @Synchronized
    fun note(error: Throwable, during: String = "") {
        if (error is CancellationException) return
        quietly {
            val now = LocalDateTime.now(clock)
            val key = keyOf(error, during)
            val earlier = repeating[key]
            // After the clock was set back it is noted again.
            if (earlier != null && Duration.between(earlier.notedAt, now) in Duration.ZERO..<REPEAT_AFTER) {
                earlier.times++
                earlier.last = now
                return
            }
            val title = title(during)
            if (!write(entry(error, title, now, earlier?.times ?: 0), now.toLocalDate())) return
            repeating.remove(key)
            repeating[key] = Repeating("$title | ${error.javaClass.name}", now)
            if (repeating.size > MAX_REPEATING) repeating.remove(repeating.keys.first())
        }
    }

    /** False when today's file is full. */
    private fun write(entry: String, day: LocalDate): Boolean {
        val file = fileFor(day)
        val bytes = withoutUserFolder(entry).toByteArray()
        Files.createDirectories(directory)
        val used = if (Files.exists(file)) Files.size(file) else 0L
        if (used + bytes.size > MAX_DAY_BYTES) return false
        Files.write(file, bytes, StandardOpenOption.CREATE, StandardOpenOption.APPEND)
        trim(keep = file)
        return true
    }

    /** Every note, oldest first, and then what has come back since it was noted. */
    @Synchronized
    fun notes(): String = quietly {
        files().joinToString("") { (_, file) -> quietly { String(Files.readAllBytes(file)) }.orEmpty() } +
            repeating.values.filter { it.times > 0 }.joinToString("") {
                "Since ${it.notedAt.format(TIME)} again ${it.times} times, last at ${it.last.format(TIME)}${it.title}\n"
            }
    }.orEmpty()

    /**
     * The kinds of the errors and the app's own places in them. The other places are left out, as what Java and
     * Compose do on the way differs from one time to the next.
     */
    private fun keyOf(error: Throwable, during: String): String = buildString {
        append(page).append('|').append(during)
        chain(error).forEach { part ->
            append('|').append(part.javaClass.name)
            if (part is SQLException) append(part.errorCode)
            val own = part.stackTrace.filter { it.className.startsWith(OWN_CODE) }
            own.ifEmpty { part.stackTrace.take(1) }.forEach { append(' ').append(it) }
        }
    }

    private fun chain(error: Throwable): List<Throwable> =
        generateSequence(error) { it.cause }.take(MAX_ERRORS).toList()

    /** Removes what is past the limits. Called once at startup. */
    @Synchronized
    fun tidy() {
        quietly { trim() }
    }

    /**
     * Removes notes older than 90 days, then the oldest until 5 MB is left, but never [keep]. Notes dated in the
     * future, from a wrong clock, go first: they would otherwise stay for good while today's are removed.
     */
    private fun trim(keep: Path? = null) {
        val today = LocalDate.now(clock)
        val oldestKept = today.minusDays(KEPT_DAYS)
        val (expired, current) = files().partition { (day, _) -> day < oldestKept }
        expired.forEach { (_, file) -> quietly { Files.delete(file) } }

        var total = current.sumOf { (_, file) -> Files.size(file) }
        val (future, past) = current.partition { (day, _) -> day > today }
        for ((_, file) in future + past) {
            if (total <= MAX_TOTAL_BYTES) break
            if (file == keep) continue
            val size = Files.size(file)
            if (quietly { Files.delete(file) } != null) total -= size
        }
    }

    /** The files this class made, oldest first. Anything else in the folder is left alone. */
    private fun files(): List<Pair<LocalDate, Path>> {
        if (!Files.isDirectory(directory)) return emptyList()
        return Files.list(directory).use { paths ->
            paths.toList().mapNotNull { path -> dayOf(path)?.let { it to path } }.sortedBy { it.first }
        }
    }

    private fun fileFor(day: LocalDate): Path = directory.resolve("errors-$day.log")

    private fun dayOf(file: Path): LocalDate? {
        val match = FILE_NAME.matchEntire(file.fileName.toString()) ?: return null
        return quietly { LocalDate.parse(match.groupValues[1]) }
    }

    private fun title(during: String): String = buildString {
        if (page.isNotEmpty()) append(" | page ").append(page)
        if (during.isNotEmpty()) append(" | during ").append(during)
    }

    /** [repeats] is how often it came back since it was last noted. */
    private fun entry(error: Throwable, title: String, now: LocalDateTime, repeats: Int): String = buildString {
        append(now.format(TIME))
        append(" | version ").append(APP_VERSION)
        append(" | ").append(windowsVersion())
        append(title)
        if (repeats > 0) append(" | also ").append(repeats).append(" times since the last note")
        append('\n')
        appendError(error, "", Collections.newSetFromMap(IdentityHashMap()))
        append('\n')
    }

    /** [seen] ends a chain that leads back to itself. */
    private fun StringBuilder.appendError(error: Throwable, label: String, seen: MutableSet<Throwable>) {
        if (seen.size >= MAX_ERRORS || !seen.add(error)) return
        append(label).append(error.javaClass.name)
        if (error is SQLException) append(" code ").append(error.errorCode)
        append('\n')
        for (frame in error.stackTrace.take(MAX_FRAMES)) {
            append("  at ").append(frame.className).append('.').append(frame.methodName)
            if (frame.lineNumber >= 0) append(':').append(frame.lineNumber)
            append('\n')
        }
        error.cause?.let { appendError(it, "caused by ", seen) }
        error.suppressed.forEach { appendError(it, "suppressed ", seen) }
    }

    /** Noting an error must never cause another one for the caller. */
    private inline fun <T> quietly(action: () -> T): T? = try {
        action()
    } catch (_: Throwable) {
        null
    }

    private companion object {
        const val KEPT_DAYS = 90L
        const val MAX_DAY_BYTES = 1024L * 1024
        const val MAX_TOTAL_BYTES = 5 * MAX_DAY_BYTES
        const val MAX_ERRORS = 16
        const val MAX_FRAMES = 60
        const val MAX_REPEATING = 200
        const val OWN_CODE = "darcy."
        val REPEAT_AFTER: Duration = Duration.ofHours(1)
        val FILE_NAME = Regex("""errors-(\d{4}-\d{2}-\d{2})\.log""")
        val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    }
}

/** Where code without a session notes errors. Does nothing until the desktop app sets it. */
object Errors {
    @Volatile
    var log: ErrorLog? = null

    fun note(error: Throwable, during: String = "") {
        log?.note(error, during)
    }
}

internal fun windowsVersion(): String = "${System.getProperty("os.name")} ${System.getProperty("os.version")}"

/**
 * [text] with the user's folder, which holds the Windows user name, written as ~. Only where the whole name stands:
 * in the folder of a user whose name merely begins the same, it would leave the rest of that name.
 */
internal fun withoutUserFolder(text: String, home: String = System.getProperty("user.home").orEmpty()): String {
    val names = home.trimEnd('/', '\\').split('/', '\\')
    if (names.all(String::isEmpty)) return text
    val folder = names.joinToString("""[/\\]""") { Regex.escape(it) }
    return Regex("""(?<![\p{L}\p{N}_.-])$folder(?!\.?[\p{L}\p{N}_-])""", RegexOption.IGNORE_CASE).replace(text, "~")
}
