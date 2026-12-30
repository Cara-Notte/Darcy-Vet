package darcy.veterinary.infrastructure.diagnostics

import darcy.veterinary.infrastructure.database.DatabaseConfig
import java.nio.file.Files
import java.nio.file.Path
import java.sql.SQLException
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

class ErrorLogTest {
    @TempDir
    lateinit var tempDir: Path

    private val clock = SettableClock(Instant.parse("2026-12-25T11:32:39Z"))
    private val logs: Path get() = tempDir.resolve("logs")

    @AfterTest
    fun unset() {
        Errors.log = null
    }

    @Test
    fun `a note holds the time, version, page and place in the code`() {
        val log = ErrorLog(logs, clock)
        log.page = "Today"

        log.note(IllegalStateException(), "backup")

        val notes = log.notes()
        assertContains(notes, "2026-12-25 11:32:39")
        assertTrue(Regex("""\d+\.\d+\.\d+""").matches(APP_VERSION), "version was $APP_VERSION")
        assertContains(notes, "version $APP_VERSION")
        assertContains(notes, "${System.getProperty("os.name")} ${System.getProperty("os.version")}")
        assertContains(notes, "page Today")
        assertContains(notes, "during backup")
        assertContains(notes, "java.lang.IllegalStateException")
        assertTrue(Regex("""ErrorLogTest\.a note holds[^\n]*:\d+""").containsMatchIn(notes), notes)
        assertEquals(listOf("errors-2026-12-25.log"), names())
    }

    @Test
    fun `no message text is written, also not of a cause or a suppressed error`() {
        val log = ErrorLog(logs, clock)
        val error = IllegalStateException("Ibu Sari 0812-3456", SQLException("Mochi", "x", 19))
        error.addSuppressed(IllegalArgumentException("Sari punya Mochi"))

        log.note(error)

        val notes = log.notes()
        for (kept in listOf("IllegalStateException", "SQLException", "IllegalArgumentException", "code 19", "ErrorLogTest")) {
            assertContains(notes, kept)
        }
        for (typed in listOf("Sari", "0812", "Mochi")) assertFalse(typed in notes, "$typed in $notes")
    }

    @Test
    fun `a note holds no user folder, in either slash form`() {
        val log = ErrorLog(logs, clock)
        val home = System.getProperty("user.home")
        val error = RuntimeException()
        error.stackTrace = arrayOf(
            StackTraceElement("${home.replace('\\', '/')}/Script", "run", null, 7),
            StackTraceElement("${home.replace('/', '\\')}\\Other", "run", null, 8)
        )

        log.note(error)

        val notes = log.notes()
        assertFalse(home.replace('\\', '/') in notes, notes)
        assertFalse(home.replace('/', '\\') in notes, notes)
        assertContains(notes, "Script.run:7")
        assertContains(notes, "Other.run:8")
    }

    @Test
    fun `notes older than 90 days are removed, and the oldest go first above 5 MB`() {
        val today = LocalDate.of(2026, 12, 25)
        val tooOld = write(today.minusDays(91), "old")
        val justKept = write(today.minusDays(90), "kept")
        val foreign = Files.writeString(Files.createDirectories(logs).resolve("mine.log"), "not ours")

        ErrorLog(logs, clock).tidy()

        assertFalse(Files.exists(tooOld))
        assertTrue(Files.exists(justKept))
        assertTrue(Files.exists(foreign))

        Files.delete(justKept)
        val days = (6L downTo 1L).map { write(today.minusDays(it), "x".repeat(MEGABYTE)) }

        ErrorLog(logs, clock).tidy()

        assertEquals(listOf(false, true, true, true, true, true), days.map(Files::exists))
        assertTrue(Files.exists(foreign))
    }

    @Test
    fun `a note keeps to the same limits without a tidy`() {
        val today = LocalDate.of(2026, 12, 25)
        val tooOld = write(today.minusDays(91), "old")
        val days = (5L downTo 1L).map { write(today.minusDays(it), "x".repeat(MEGABYTE)) }

        ErrorLog(logs, clock).note(RuntimeException())

        assertFalse(Files.exists(tooOld))
        assertEquals(listOf(false, true, true, true, true), days.map(Files::exists))
        assertTrue(totalSize() <= 5 * MEGABYTE, "size was ${totalSize()}")
        assertTrue(Files.exists(logs.resolve("errors-2026-12-25.log")))
    }

    @Test
    fun `a note is kept when later dated files fill the folder`() {
        for (day in 1L..6L) write(LocalDate.of(2027, 3, 1).plusDays(day), "x".repeat(MEGABYTE))

        ErrorLog(logs, clock).note(RuntimeException())

        assertTrue(Files.exists(logs.resolve("errors-2026-12-25.log")))
        assertTrue(totalSize() <= 5 * MEGABYTE, "size was ${totalSize()}")
    }

    @Test
    fun `notes dated in the future go before today's when space is needed`() {
        val today = LocalDate.of(2026, 12, 25)
        val yesterday = write(today.minusDays(1), "x".repeat(MEGABYTE))
        val future = (1L..5L).map { write(today.plusDays(it * 30), "x".repeat(MEGABYTE)) }

        ErrorLog(logs, clock).tidy()

        assertTrue(Files.exists(yesterday))
        assertEquals(listOf(false, true, true, true, true), future.map(Files::exists))
    }

    /** The error that Hari ini gets every minute, by way of other places in Java each time. */
    private fun everyMinute(way: Int): Throwable {
        val places = arrayOf(
            StackTraceElement("darcy.veterinary.Today", "refresh", "Today.kt", 38),
            StackTraceElement("jdk.internal.Accessor$way", "invoke", null, -1)
        )
        val cause = SQLException("Mochi", "x", 1).apply { stackTrace = places }
        return IllegalStateException("Mochi", cause).apply { stackTrace = places }
    }

    @Test
    fun `an error that comes back every minute is noted once an hour, with how often`() {
        val log = ErrorLog(logs, clock)
        fun entries() = log.notes().lines().filter { " | version " in it }
        repeat(60) {
            log.note(everyMinute(it))
            clock.now = clock.now.plusSeconds(60)
        }
        log.note(UnsupportedOperationException())
        assertEquals(2, entries().size, log.notes())
        assertContains(log.notes(), "Since 2026-12-25 11:32:39 again 59 times, last at 2026-12-25 12:31:39")

        log.note(everyMinute(99))
        assertEquals(3, entries().size)
        assertContains(entries().last(), "also 59 times since the last note")
        assertFalse("again" in log.notes())

        // Another page or another place is another error, and so is one after the clock was set back.
        log.page = "Reports"
        log.note(everyMinute(1))
        log.page = ""
        log.note(everyMinute(1).apply { elsewhere() })
        clock.now = clock.now.minusSeconds(86_400)
        log.note(everyMinute(1))
        assertEquals(6, entries().size, log.notes())
    }

    private fun Throwable.elsewhere() {
        stackTrace = arrayOf(StackTraceElement("darcy.veterinary.Today", "arrive", "Today.kt", 64))
    }

    @Test
    fun `work that was cancelled is not noted`() {
        val log = ErrorLog(logs, clock)

        log.note(CancellationException("left the page"))

        assertEquals("", log.notes())
    }

    @Test
    fun `the user folder is replaced only where its whole name stands`() {
        fun short(text: String) = withoutUserFolder(text, "C:\\Users\\Sari")

        assertEquals("~\\Documents and ~/x, ~", short("C:\\Users\\Sari\\Documents and c:/users/sari/x, C:\\Users/Sari"))
        assertEquals("at ~. Next", short("at C:\\Users\\Sari. Next"))
        for (other in listOf("C:\\Users\\Sarina\\x", "C:\\Users\\Sari.old", "C:/Users/Sari-2/x", "XC:/Users/Sari")) {
            assertEquals(other, short(other))
        }
        assertEquals("/mnt/home/sari ~/x", withoutUserFolder("/mnt/home/sari /home/sari/x", "/home/sari/"))
        assertEquals("a/b", withoutUserFolder("a/b", "/"))
    }

    @Test
    fun `notes are given oldest first, also when a file is not whole text`() {
        write(LocalDate.of(2026, 12, 24), "second\n")
        write(LocalDate.of(2026, 12, 3), "first\n")
        Files.write(logs.resolve("errors-2026-12-10.log"), byteArrayOf(0xC3.toByte()))

        val notes = ErrorLog(logs, clock).notes()

        assertTrue(notes.indexOf("first") in 0 until notes.indexOf("second"), notes)
    }

    @Test
    fun `one day writes at most 1 MB`() {
        val log = ErrorLog(logs, clock)
        /** Another error each time, as the same one is noted only once an hour. */
        fun large(number: Int) = RuntimeException().apply {
            stackTrace = Array(60) { StackTraceElement("a".repeat(1000), "run$number", null, it) }
        }

        repeat(40) { log.note(large(it)) }

        val today = logs.resolve("errors-2026-12-25.log")
        assertTrue(Files.size(today) <= MEGABYTE, "size was ${Files.size(today)}")
        assertTrue(Files.size(today) > MEGABYTE / 2, "size was ${Files.size(today)}")

        clock.now = Instant.parse("2026-12-26T08:00:00Z")
        log.note(large(41))

        assertTrue(Files.size(logs.resolve("errors-2026-12-26.log")) > 0)
    }

    @Test
    fun `a folder that can't be written changes nothing for the caller`() {
        Files.writeString(logs, "a file, not a folder")
        val log = ErrorLog(logs, clock)

        log.note(RuntimeException())
        log.tidy()

        assertEquals("", log.notes())
        assertEquals("a file, not a folder", Files.readString(logs))
    }

    @Test
    fun `a cause that points to itself ends`() {
        val log = ErrorLog(logs, clock)
        val first = IllegalStateException()
        val second = IllegalArgumentException(first)
        first.initCause(second)
        second.addSuppressed(first)

        log.note(first)

        val notes = log.notes()
        assertEquals(1, Regex("IllegalStateException").findAll(notes).count(), notes)
        assertEquals(1, Regex("IllegalArgumentException").findAll(notes).count(), notes)
    }

    @Test
    fun `code without a session notes errors once a log is set`() {
        Errors.note(RuntimeException())
        assertFalse(Files.exists(logs))

        Errors.log = ErrorLog(logs, clock)
        Errors.note(UnsupportedOperationException(), "print")

        assertContains(ErrorLog(logs, clock).notes(), "UnsupportedOperationException")
    }

    @Test
    fun `the notes are kept in logs beside the database`() {
        val config = DatabaseConfig(tempDir.resolve("darcy-vet.db"), tempDir.resolve("backups"))

        assertEquals(tempDir, config.dataDirectory)
        assertEquals(logs, config.logDirectory)
    }

    private fun write(day: LocalDate, text: String): Path =
        Files.writeString(Files.createDirectories(logs).resolve("errors-$day.log"), text)

    private fun names(): List<String> =
        Files.list(logs).use { files -> files.map { it.fileName.toString() }.sorted().toList() }

    private fun totalSize(): Long = names().sumOf { Files.size(logs.resolve(it)) }

    private class SettableClock(var now: Instant) : Clock() {
        override fun instant(): Instant = now
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = this
    }

    private companion object {
        const val MEGABYTE = 1024 * 1024
    }
}
