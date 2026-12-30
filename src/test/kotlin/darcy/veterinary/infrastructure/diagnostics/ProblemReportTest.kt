package darcy.veterinary.infrastructure.diagnostics

import darcy.veterinary.infrastructure.backup.LocalStateStore
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.infrastructure.database.DatabaseConnectionFactory
import darcy.veterinary.infrastructure.database.DatabaseMigrator
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.io.TempDir

class ProblemReportTest {
    @TempDir
    lateinit var tempDir: Path

    private val clock = Clock.fixed(Instant.parse("2026-12-25T11:32:39Z"), ZoneOffset.UTC)
    private val log: ErrorLog by lazy { ErrorLog(tempDir.resolve("logs"), clock) }
    private val desktop: Path by lazy { Files.createDirectories(tempDir.resolve("desktop")) }

    private fun report(facts: () -> List<String> = { emptyList() }) = ProblemReport(log, { desktop }, clock, facts)

    @Test
    fun `an existing report is never written over`() {
        val first = desktop.resolve("masalah-darcy-vet-2026-12-25.txt")
        Files.writeString(first, "mine")

        val second = report().save()
        val third = report().save()

        assertEquals("masalah-darcy-vet-2026-12-25-2.txt", second.fileName.toString())
        assertEquals("masalah-darcy-vet-2026-12-25-3.txt", third.fileName.toString())
        assertEquals("mine", Files.readString(first))
    }

    @Test
    fun `a desktop that can't be reached fails instead of hanging`() {
        // Too long a name: Java can't tell whether a file in it exists, as with a lost network folder.
        val unreachable = tempDir.resolve("a".repeat(40_000))

        assertTimeoutPreemptively(Duration.ofSeconds(10)) {
            assertFailsWith<IOException> { ProblemReport(log, { unreachable }, clock) { emptyList() }.save() }
        }
    }

    @Test
    fun `it holds the version, Windows version, facts and notes`() {
        log.note(UnsupportedOperationException("Mochi"), "restore")

        val saved = report { listOf("Data file: whole", "Last copy: never") }.save()

        assertEquals(desktop.resolve("masalah-darcy-vet-2026-12-25.txt"), saved)
        val text = Files.readString(saved)
        assertContains(text, "Version: $APP_VERSION")
        assertContains(text, "Windows: ${System.getProperty("os.name")} ${System.getProperty("os.version")}")
        assertContains(text, "Data file: whole")
        assertContains(text, "Last copy: never")
        assertContains(text, "UnsupportedOperationException")
        assertContains(text, "during restore")
        assertFalse("Mochi" in text)
    }

    @Test
    fun `it holds no user folder`() {
        val home = System.getProperty("user.home")
        val forward = home.replace('\\', '/')
        val backward = home.replace('/', '\\')
        val error = RuntimeException()
        error.stackTrace = arrayOf(StackTraceElement("$forward/Script", "run", null, 7))
        log.note(error)

        val text = Files.readString(report { listOf("Copies: $backward\\Documents", "Second: $forward/Drive") }.save())

        assertFalse(forward in text, text)
        assertFalse(backward in text, text)
        assertContains(text, "Documents")
        assertContains(text, "Script.run:7")
    }

    @Test
    fun `facts that can't be read still leave a report with the notes`() {
        log.note(UnsupportedOperationException())

        val text = Files.readString(report { throw IllegalStateException("Mochi") }.save())

        assertContains(text, "IllegalStateException")
        assertContains(text, "UnsupportedOperationException")
        assertFalse("Mochi" in text)

        val broken = Files.readString(report { throw NoClassDefFoundError("Mochi") }.save())
        assertContains(broken, "NoClassDefFoundError")
        assertFalse("Mochi" in broken)
    }

    @Test
    fun `the facts say how the data and the copies are, and hold no folder`() {
        val config = DatabaseConfig(tempDir.resolve("data/darcy-vet.db"), tempDir.resolve("data/backups"))
        val state = LocalStateStore(tempDir.resolve("data/local-state.json"))
        assertEquals("Data file: missing", reportFacts(config, state).first())

        DatabaseMigrator(DatabaseConnectionFactory(config)).migrate()
        state.update {
            it.copy(
                place = "G:/Klinik Mochi/Darcy Vet", placePicked = "G:/Klinik Mochi", placeAsked = true,
                lastOnPc = "2026-12-25T09:00", lastInPlace = "Mochi", placeFailed = true
            )
        }

        assertEquals(
            listOf(
                "Data file: whole",
                "Newest migration: 7, this version knows 7",
                "Copy on this PC: last worked 2026-12-25T09:00, the latest try did not fail",
                "Second place: chosen",
                "Copy in the second place: last worked never, the latest try failed"
            ),
            reportFacts(config, state)
        )

        Files.write(config.databasePath, ByteArray(4000) { 7 })
        Files.writeString(tempDir.resolve("data/local-state.json"), "{")
        val facts = reportFacts(config, LocalStateStore(tempDir.resolve("data/local-state.json")))
        assertEquals("Data file: damaged", facts.first())
        assertEquals(3, facts.size)
        assertFalse(facts.any { "data" in it && tempDir.toString() in it })
    }
}
