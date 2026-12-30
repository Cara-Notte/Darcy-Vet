package darcy.veterinary.infrastructure.backup

import darcy.veterinary.infrastructure.database.DataFileState
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.infrastructure.database.DatabaseConnectionFactory
import darcy.veterinary.infrastructure.database.DatabaseMigrator
import darcy.veterinary.infrastructure.database.addFillerPages
import darcy.veterinary.infrastructure.database.checkDataFile
import darcy.veterinary.infrastructure.database.overwriteFillerPages
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class PendingRestoreTest {
    @TempDir
    lateinit var tempDir: Path

    private val clock = Clock.fixed(Instant.parse("2026-12-25T09:00:00Z"), ZoneOffset.UTC)

    @Test
    fun `stopping after any step leaves the old or the restored data, whole`() = stopEverywhere(damaged = false)

    @Test
    fun `stopping after any step with damaged data leaves the damaged file or the restored data`() =
        stopEverywhere(damaged = true)

    @Test
    fun `a failure at any step gives the old or the restored data at once`() {
        val template = clinic("template", damaged = false)
        val old = allRows(template.databasePath)
        val restored = restoredRows(template)
        val results = mutableListOf<RestoreResult>()
        while (true) {
            val here = copyOf(template, "fail-${results.size}")
            val changes = Counter(failAt = results.size) { IOException("The disk is full") }

            val result = service(here, changes::next).restore(theCopy(here), ThisPc.KEEP)

            val isDone = result == RestoreResult.DONE
            assertEquals(if (isDone) restored else old, allRows(here.databasePath), "Failure at change ${results.size}")
            if (!isDone) assertEquals(emptyList(), workingFiles(here))
            finishPendingRestore(here, clock)
            assertEquals(if (isDone) restored else old, allRows(here.databasePath))
            assertEquals(emptyList(), workingFiles(here))
            if (!changes.failed) break
            results += result
        }
        assertEquals(setOf(RestoreResult.FAILED, RestoreResult.DONE), results.toSet())
    }

    @Test
    fun `a leftover journal of the old database is not applied to the restored one`() {
        val (halfWritten, journal) = halfWrittenChange()
        val restored = tempDir.resolve("restored.db")
        addFillerPages(restored)
        execute(restored, "UPDATE filler SET content = printf('%.900c', 'z')")
        val before = Files.readAllBytes(restored)
        val control = Files.copy(restored, tempDir.resolve("control.db"))
        Files.copy(journal, tempDir.resolve("control.db-journal"))
        checkDataFile(control)
        assertFalse(before.contentEquals(Files.readAllBytes(control)), "SQLite applies a journal it finds")

        // Stopped between the rename of the database and that of its journal.
        val here = config("journal")
        Files.copy(halfWritten, replaced(here))
        Files.copy(journal, here.dataDirectory.resolve("darcy-vet.db-journal"))
        Files.copy(restored, ready(here))

        finishPendingRestore(here, clock)

        assertEquals(DataFileState.WHOLE, checkDataFile(here.databasePath))
        assertContentEquals(before, Files.readAllBytes(here.databasePath))
        assertEquals(emptyList(), workingFiles(here))
        assertFalse("darcy-vet.db-journal" in namesIn(here.dataDirectory))
    }

    @Test
    fun `a restore stopped before the old data was moved is dropped`() {
        val here = clinic("not-begun", damaged = false)
        val old = allRows(here.databasePath)
        Files.copy(theCopy(here), ready(here))

        finishPendingRestore(here, clock)

        assertEquals(old, allRows(here.databasePath))
        assertEquals(emptyList(), workingFiles(here))
    }

    @Test
    fun `work saved after a failed restore stays, also when what the restore prepared can't be deleted`() {
        val here = clinic("held", damaged = false)
        // Another program holds the database and the prepared file, so neither can be renamed or deleted.
        var isHeld = true
        val hold = { if (isHeld && Files.exists(ready(here))) throw IOException("In use") }

        assertEquals(RestoreResult.FAILED, service(here, hold).restore(theCopy(here), ThisPc.KEEP))
        assertTrue(Files.exists(ready(here)))
        addOwner(here.databasePath, 3)
        val work = allRows(here.databasePath)

        RestoreFiles(here, clock, hold).finish()
        assertEquals(work, allRows(here.databasePath), "The app starts with the new work")

        isHeld = false
        RestoreFiles(here, clock, hold).finish()
        assertEquals(work, allRows(here.databasePath))
        finishPendingRestore(here, clock)
        assertEquals(work, allRows(here.databasePath))
        assertEquals(emptyList(), workingFiles(here))
    }

    @Test
    fun `when the restored file isn't whole at startup, the old data gets its name back`() {
        val here = clinic("spoiled-ready", damaged = false)
        val old = allRows(here.databasePath)
        Files.move(here.databasePath, replaced(here))
        Files.writeString(ready(here), "this is not a database, just some text that SQLite cannot read")

        finishPendingRestore(here, clock)

        assertEquals(old, allRows(here.databasePath))
        assertEquals(emptyList(), workingFiles(here))
        assertEquals(emptyList(), keptFiles(here))
    }

    @Test
    fun `old data that gets its name back also gets its journal`() {
        val (halfWritten, journal) = halfWrittenChange()
        listOf(false, true).forEach { isEmptyFileThere ->
            val here = config("journal-back-$isEmptyFileThere")
            Files.copy(halfWritten, replaced(here))
            Files.copy(journal, here.dataDirectory.resolve("darcy-vet.db-journal"))
            Files.writeString(ready(here), "this is not a database, just some text that SQLite cannot read")
            if (isEmptyFileThere) Files.createFile(here.databasePath)

            finishPendingRestore(here, clock)

            assertEquals(DataFileState.WHOLE, checkDataFile(here.databasePath))
            assertEquals(listOf("x"), query(here.databasePath, "SELECT DISTINCT trim(content) FROM filler").map { it.takeLast(1) })
        }
    }

    @Test
    fun `old data is deleted only when a whole copy has the same content`() {
        listOf(false, true).forEach { isCopySpoiled ->
            val here = clinic("saved-$isCopySpoiled", damaged = false)
            val saved = here.backupDirectory.resolve("darcy-vet-20261225-080000.db")
            Files.copy(here.databasePath, saved)
            if (isCopySpoiled) addOwner(saved, 9)
            val old = allRows(here.databasePath)
            Files.move(here.databasePath, replaced(here))
            Files.copy(theCopy(here), here.databasePath)

            finishPendingRestore(here, clock)

            assertEquals(if (isCopySpoiled) listOf(old) else emptyList(), keptFiles(here).map(::allRows))
            assertEquals(emptyList(), workingFiles(here))
        }
    }

    @Test
    fun `a file kept aside and its journal have the same name after a stop between them`() {
        for (step in 0..2) {
            val here = clinic("pair-$step", damaged = false)
            Files.copy(theCopy(here), ready(here))
            Files.move(here.databasePath, replaced(here))
            Files.writeString(here.databasePath, "made in between")
            Files.writeString(here.dataDirectory.resolve("darcy-vet.db-journal"), "its journal")

            assertFailsWith<PowerCut> { RestoreFiles(here, clock, Counter(step, ::PowerCut)::next).finish() }
            finishPendingRestore(here, Clock.offset(clock, Duration.ofMinutes(5)))

            val kept = keptFiles(here).single { it.toString().endsWith(".db") && Files.size(it) < 100 }
            assertEquals("made in between", Files.readString(kept))
            assertEquals("its journal", Files.readString(kept.resolveSibling("${kept.fileName}-journal")))
            assertEquals(listOf("OWN-1"), ownersIn(here.databasePath))
        }
    }

    @Test
    fun `old data gets its name back also when the empty or missing database has a journal of its own`() {
        val (halfWritten, journal) = halfWrittenChange()
        listOf(false, true).forEach { isEmptyFileThere ->
            val here = config("two-journals-$isEmptyFileThere")
            Files.copy(halfWritten, replaced(here))
            Files.copy(journal, here.dataDirectory.resolve("darcy-vet.db.replaced-journal"))
            Files.writeString(here.dataDirectory.resolve("darcy-vet.db-journal"), "of the empty database")
            if (isEmptyFileThere) Files.createFile(here.databasePath)

            finishPendingRestore(here, clock)

            assertEquals(DataFileState.WHOLE, checkDataFile(here.databasePath))
            assertEquals(listOf("x"), query(here.databasePath, "SELECT DISTINCT trim(content) FROM filler").map { it.takeLast(1) })
            assertEquals(emptyList(), workingFiles(here))
        }
    }

    @Test
    fun `a kept journal whose file someone deleted doesn't lend its name to the next kept file`() {
        val here = clinic("orphan", damaged = true)
        val damaged = Files.readAllBytes(here.databasePath)
        val orphan = here.dataDirectory.resolve("darcy-vet-damaged-20261224-070000.db-journal")
        Files.writeString(orphan, "of a deleted file")
        Files.move(here.databasePath, replaced(here))
        Files.copy(theCopy(here), here.databasePath)

        finishPendingRestore(here, clock)

        val kept = here.dataDirectory.resolve("darcy-vet-damaged-20261225-090000.db")
        assertEquals(listOf(orphan, kept), keptFiles(here))
        assertContentEquals(damaged, Files.readAllBytes(kept))
        assertEquals("of a deleted file", Files.readString(orphan))
    }

    @Test
    fun `when undoing fails too, the first error is the one that is thrown`() {
        val here = clinic("errors", damaged = false)
        Files.copy(theCopy(here), ready(here))
        var number = 0

        val error = assertFailsWith<IOException> {
            RestoreFiles(here, clock) { throw IOException("Error ${++number}") }.swapInOrUndo()
        }

        assertEquals("Error 1", error.message)
        assertEquals(listOf<String?>("Error 2"), error.suppressed.map { it.message })
    }

    @Test
    fun `without a restore nothing changes, and staging is removed`() {
        val here = clinic("plain", damaged = false)
        val names = namesIn(here.dataDirectory)
        val before = Files.readAllBytes(here.databasePath)
        Files.writeString(here.dataDirectory.resolve("darcy-vet.db.staging"), "half")
        Files.writeString(here.dataDirectory.resolve("darcy-vet.db.staging-journal"), "half")

        finishPendingRestore(here, clock)

        assertEquals(names, namesIn(here.dataDirectory))
        assertContentEquals(before, Files.readAllBytes(here.databasePath))
    }

    @Test
    fun `an empty data folder stays empty`() {
        val here = config("empty")

        finishPendingRestore(here, clock)
        finishPendingRestore(DatabaseConfig(tempDir.resolve("gone/darcy-vet.db"), tempDir.resolve("gone/backups")), clock)

        assertEquals(emptyList(), namesIn(here.dataDirectory))
        assertFalse(Files.exists(tempDir.resolve("gone")))
    }

    @Test
    fun `the old data gets its name back when the restored file is gone`() {
        val here = clinic("gone", damaged = false)
        val old = allRows(here.databasePath)
        Files.move(here.databasePath, replaced(here))
        // Something opened the missing database and so made an empty file.
        Files.createFile(here.databasePath)

        finishPendingRestore(here, clock)

        assertEquals(old, allRows(here.databasePath))
        assertEquals(emptyList(), workingFiles(here))
    }

    @Test
    fun `old data is kept when what took its place isn't whole`() {
        val here = clinic("spoiled", damaged = false)
        val old = Files.readAllBytes(here.databasePath)
        Files.move(here.databasePath, replaced(here))
        Files.writeString(here.databasePath, "this is not a database, just some text that SQLite cannot read")

        finishPendingRestore(here, clock)

        assertContentEquals(old, Files.readAllBytes(keptFiles(here).single()))
        assertEquals(emptyList(), workingFiles(here))
    }

    @Test
    fun `a database made while the restore was half done is kept too`() {
        val here = clinic("between", damaged = false)
        val restored = allRows(theCopy(here))
        Files.copy(theCopy(here), ready(here))
        Files.move(here.databasePath, replaced(here))
        DatabaseMigrator(DatabaseConnectionFactory(here)).migrate()
        addOwner(here.databasePath, 7)

        finishPendingRestore(here, clock)

        assertEquals(restored, allRows(here.databasePath))
        // The old data was never saved as a copy here, so it is kept as well.
        assertEquals(setOf(listOf("OWN-7"), listOf("OWN-1", "OWN-2")), keptFiles(here).map(::ownersIn).toSet())
        assertEquals(emptyList(), workingFiles(here))
    }

    @Test
    fun `a file kept aside never overwrites an earlier one`() {
        val here = clinic("kept", damaged = true)
        val damaged = Files.readAllBytes(here.databasePath)
        val earlier = Files.writeString(here.dataDirectory.resolve("darcy-vet-damaged-20261225-090000.db"), "earlier")

        assertEquals(RestoreResult.DONE, service(here).restore(theCopy(here), ThisPc.KEEP))

        assertEquals("earlier", Files.readString(earlier))
        assertContentEquals(damaged, Files.readAllBytes(here.dataDirectory.resolve("darcy-vet-damaged-20261225-090000-2.db")))
    }

    @Test
    fun `when it can't finish, it throws, and the next start opens the old data`() {
        val here = clinic("stuck", damaged = false)
        val old = Files.readAllBytes(here.databasePath)
        Files.copy(theCopy(here), ready(here))
        Files.move(here.databasePath, replaced(here))

        assertFailsWith<IOException> { RestoreFiles(here, clock, Counter(0) { IOException("In use") }::next).finish() }
        assertContentEquals(old, Files.readAllBytes(here.databasePath))
        assertTrue(Files.exists(ready(here)))

        finishPendingRestore(here, clock)
        assertContentEquals(old, Files.readAllBytes(here.databasePath))
        assertEquals(emptyList(), workingFiles(here))
    }

    /** As if the PC lost power: nothing is cleaned up after it. */
    private class PowerCut : Error()

    /** Fails once, at the change with number [failAt]. */
    private class Counter(private val failAt: Int, private val failure: () -> Throwable) {
        private var count = 0
        var failed = false
            private set

        fun next() {
            if (count++ == failAt) {
                failed = true
                throw failure()
            }
        }
    }

    /** Stops a restore before each change it makes, and then also stops finishing it before each of its changes. */
    private fun stopEverywhere(damaged: Boolean) {
        val template = clinic("template", damaged)
        val old = Files.readAllBytes(template.databasePath)
        val oldRows = if (damaged) null else allRows(template.databasePath)
        val restored = restoredRows(template)
        val outcomes = mutableSetOf<Boolean>()

        fun check(here: DatabaseConfig, stop: String) {
            val isRestored = !old.contentEquals(Files.readAllBytes(here.databasePath))
            outcomes += isRestored
            assertEquals(emptyList(), workingFiles(here), stop)
            if (isRestored) {
                assertEquals(DataFileState.WHOLE, checkDataFile(here.databasePath), stop)
                assertEquals(restored, allRows(here.databasePath), stop)
                if (damaged) {
                    assertContentEquals(old, Files.readAllBytes(keptFiles(here).single()), stop)
                } else {
                    assertTrue(copiesIn(here.backupDirectory).any { allRows(it.path) == oldRows }, stop)
                }
            }
            if (!isRestored || !damaged) assertEquals(emptyList(), keptFiles(here), stop)
        }

        var step = 0
        while (true) {
            val stopped = copyOf(template, "stop-$step")
            val changes = Counter(step, ::PowerCut)
            try {
                service(stopped, changes::next).restore(theCopy(stopped), ThisPc.KEEP)
            } catch (_: PowerCut) {
                // The next start finds what is there now.
            }

            var finishStep = 0
            while (true) {
                val here = copyOf(stopped, "stop-$step-$finishStep")
                val finishing = Counter(finishStep, ::PowerCut)
                try {
                    RestoreFiles(here, clock, finishing::next).finish()
                } catch (_: PowerCut) {
                    finishPendingRestore(here, clock)
                }
                check(here, "Stopped at change $step, and at change $finishStep of finishing")
                if (!finishing.failed) break
                finishStep++
            }
            if (!changes.failed) break
            step++
        }
        assertTrue(step >= 8, "Only $step changes were tried")
        assertEquals(setOf(false, true), outcomes)
    }

    private fun restoredRows(template: DatabaseConfig): Map<String, List<String>> {
        val here = copyOf(template, "undisturbed")
        assertEquals(RestoreResult.DONE, service(here).restore(theCopy(here), ThisPc.KEEP))
        assertTrue(ownersIn(here.databasePath) == listOf("OWN-1"))
        return allRows(here.databasePath)
    }

    /** A clinic whose only copy has owner 1, and which has owner 2 since. */
    private fun clinic(name: String, damaged: Boolean): DatabaseConfig {
        val here = config(name)
        DatabaseMigrator(DatabaseConnectionFactory(here)).migrate()
        setSetting(here.databasePath, "access_password", "old")
        addOwner(here.databasePath, 1)
        Files.createDirectories(here.backupDirectory)
        Files.copy(here.databasePath, theCopy(here))
        addOwner(here.databasePath, 2)
        setSetting(here.databasePath, "access_password", "new")
        if (damaged) {
            addFillerPages(here.databasePath)
            overwriteFillerPages(here.databasePath)
        }
        return here
    }

    private fun theCopy(here: DatabaseConfig): Path = here.backupDirectory.resolve("darcy-vet-20261224-080200.db")

    private fun service(here: DatabaseConfig, beforeChange: () -> Unit = {}): RestoreService {
        val state = LocalStateStore(here.dataDirectory.resolve("local-state.json"))
        return RestoreService(
            here, state, BackupService(here, state, clock, null), clock, null, RestoreFiles(here, clock, beforeChange)
        )
    }

    private fun config(name: String): DatabaseConfig {
        val folder = Files.createDirectories(tempDir.resolve(name))
        return DatabaseConfig(folder.resolve("darcy-vet.db"), folder.resolve("backups"))
    }

    private fun copyOf(from: DatabaseConfig, name: String): DatabaseConfig {
        from.dataDirectory.toFile().copyRecursively(tempDir.resolve(name).toFile())
        return config(name)
    }

    private fun replaced(here: DatabaseConfig) = here.dataDirectory.resolve("darcy-vet.db.replaced")

    private fun ready(here: DatabaseConfig) = here.dataDirectory.resolve("darcy-vet.db.ready")

    private fun workingFiles(here: DatabaseConfig) = namesIn(here.dataDirectory).filter { it.startsWith("darcy-vet.db.") }

    private fun keptFiles(here: DatabaseConfig) =
        namesIn(here.dataDirectory).filter { it.startsWith("darcy-vet-damaged-") }.map(here.dataDirectory::resolve)

    /** A database and its journal as they are on disk in the middle of a large change. */
    private fun halfWrittenChange(): Pair<Path, Path> {
        val original = Files.createDirectories(tempDir.resolve("source")).resolve("darcy-vet.db")
        val halfWritten = tempDir.resolve("half-written.db")
        val journal = tempDir.resolve("half-written.journal")
        addFillerPages(original)
        DriverManager.getConnection("jdbc:sqlite:$original").use { connection ->
            connection.createStatement().use { statement ->
                // A tiny cache, so changed pages reach the file before the change is finished.
                statement.execute("PRAGMA cache_size = 1")
                statement.execute("BEGIN")
                statement.execute("UPDATE filler SET content = printf('%.900c', 'y')")
                Files.copy(original, halfWritten)
                Files.copy(original.resolveSibling("darcy-vet.db-journal"), journal)
                statement.execute("ROLLBACK")
            }
        }
        return halfWritten to journal
    }
}
