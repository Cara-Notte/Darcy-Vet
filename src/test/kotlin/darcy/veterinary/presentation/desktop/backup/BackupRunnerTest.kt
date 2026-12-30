package darcy.veterinary.presentation.desktop.backup

import darcy.veterinary.infrastructure.backup.BackupService
import darcy.veterinary.infrastructure.backup.CopyResult
import darcy.veterinary.infrastructure.backup.RestoreResult
import darcy.veterinary.infrastructure.backup.addOwner
import darcy.veterinary.infrastructure.backup.copiesIn
import darcy.veterinary.infrastructure.backup.ownersIn
import darcy.veterinary.infrastructure.database.addFillerPages
import darcy.veterinary.infrastructure.database.overwriteFillerPages
import darcy.veterinary.infrastructure.diagnostics.ErrorLog
import darcy.veterinary.infrastructure.diagnostics.Errors
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

class BackupRunnerTest {
    @TempDir
    lateinit var tempDir: Path

    private val clinic by lazy { BackupFixture(tempDir) }
    private val pcCopies get() = copiesIn(clinic.onPc)
    private val placeCopies get() = copiesIn(clinic.inPlace)

    private fun save(number: Int) = addOwner(clinic.config.databasePath, number)

    /** An opened app with the USB drive as its place, and everything copied. */
    private fun opened(): BackupRunner = clinic.runner().apply {
        atOpening()
        choosePlace(clinic.usb) { assertEquals(CopyResult.DONE, it) }
        clinic.runAll()
    }

    /** The app closed and opened again. */
    private fun reopened(): BackupRunner = clinic.runner().apply { atOpening() }

    @Test
    fun `opening waits for the PC copy and not for a second place that never answers`() {
        opened()
        clinic.passDays(1)

        val runner = clinic.runner()
        assertEquals(CopyResult.DONE, runner.atOpening())

        assertEquals(2, pcCopies.size)
        assertEquals(1, placeCopies.size)
        assertTrue(runner.busy)
        clinic.placeThread.all()
        assertEquals(2, placeCopies.size)
        assertFalse(runner.busy)
    }

    @Test
    fun `the second opening of a day copies only if something changed`() {
        opened()
        clinic.passMinutes(5)

        assertEquals(CopyResult.NOT_NEEDED, reopened().atOpening())
        assertEquals(1, pcCopies.size)

        save(1)
        assertEquals(CopyResult.DONE, clinic.runner().atOpening())
        assertEquals(listOf("OWN-1"), ownersIn(pcCopies.first().path))
    }

    @Test
    fun `the second opening of a day sends on a copy the second place missed`() {
        opened()
        clinic.passDays(1)
        clinic.unplug()
        reopened()
        clinic.placeThread.all()
        clinic.plugIn()
        assertEquals(1, placeCopies.size)

        assertEquals(CopyResult.NOT_NEEDED, clinic.runner().atOpening())
        clinic.placeThread.all()

        assertEquals(pcCopies.map { it.takenAt }, placeCopies.map { it.takenAt })
    }

    @Test
    fun `an app left open copies at the first use of the new day, and not on days nobody touches it`() {
        val runner = opened()
        runner.atFirstUseOfDay()
        assertEquals(0, clinic.pcThread.size)

        clinic.passDays(3)
        assertEquals(0, clinic.pcThread.size)
        runner.atFirstUseOfDay()
        runner.atFirstUseOfDay()
        assertEquals(1, clinic.pcThread.size)
        clinic.runAll()
        runner.atFirstUseOfDay()
        assertEquals(0, clinic.pcThread.size)

        assertEquals(2, pcCopies.size)
        assertEquals(2, placeCopies.size)
    }

    @Test
    fun `closing without changes copies nothing`() {
        val runner = opened()
        var closed = 0

        runner.atClosing { closed++ }

        assertEquals(1, closed)
        assertEquals(1, pcCopies.size)
        assertEquals(0, clinic.pcThread.size + clinic.placeThread.size)
    }

    @Test
    fun `closing after a save copies to both places first, and only once`() {
        val runner = opened()
        save(1)
        clinic.passMinutes(5)
        var closed = 0

        runner.atClosing { closed++ }
        runner.atClosing { closed++ }
        assertEquals(0, closed)
        clinic.pcThread.all()
        assertEquals(0, closed)
        clinic.placeThread.all()

        assertEquals(1, closed)
        assertEquals(2, pcCopies.size)
        assertEquals(listOf("OWN-1"), ownersIn(placeCopies.first().path))
        clinic.ring(CLOSING_MILLIS)
        assertEquals(1, closed, "Not again after 30 seconds")
    }

    @Test
    fun `closing sends on a copy the place missed, and waits for one on its way`() {
        val runner = opened()
        clinic.passDays(1)
        runner.atFirstUseOfDay()
        clinic.pcThread.all()
        assertEquals(1, clinic.placeThread.size)
        var closed = 0

        runner.atClosing { closed++ }
        assertEquals(0, closed)
        clinic.runAll()

        assertEquals(1, closed)
        assertEquals(2, placeCopies.size)
    }

    @Test
    fun `closing with a stuck second place ends after 30 seconds`() {
        val runner = opened()
        save(1)
        clinic.passMinutes(5)
        var closed = 0

        runner.atClosing { closed++ }
        clinic.pcThread.all()
        assertEquals(0, closed)
        assertEquals(30_000, CLOSING_MILLIS)
        clinic.ring(CLOSING_MILLIS)

        assertEquals(1, closed)
        assertEquals(2, pcCopies.size)
        // It is made up for at the next opening.
        reopened()
        clinic.placeThread.all()
        assertEquals(2, placeCopies.size)
    }

    @Test
    fun `a stuck second place does not stop later copies on the PC`() {
        val runner = opened()
        repeat(3) {
            clinic.passDays(1)
            runner.atFirstUseOfDay()
            clinic.pcThread.all()
        }
        assertEquals(4, pcCopies.size)
        assertTrue(clinic.placeThread.size <= 2, "Tries don't pile up")

        val letGo = clinic.hang(clinic.placeThread)
        clinic.ring(STUCK_MILLIS)
        assertFalse(runner.busy, "The button works again")
        clinic.passMinutes(1)
        runner.now()
        clinic.pcThread.all()
        assertEquals(5, pcCopies.size)

        letGo()
        clinic.placeThread.all()
        assertEquals(pcCopies.first().takenAt, placeCopies.first().takenAt)
        assertFalse(runner.placeFailed)
    }

    @Test
    fun `Cadangkan sekarang copies also when nothing changed`() {
        val runner = opened()
        clinic.passMinutes(1)

        runner.now()
        assertTrue(runner.busy)
        clinic.runAll()

        assertFalse(runner.busy)
        assertEquals(2, pcCopies.size)
        assertEquals(2, placeCopies.size)
        assertEquals(CopyResult.DONE to CopyResult.DONE, runner.pcResult to runner.placeResult)
    }

    @Test
    fun `PLACE_OVERDUE shows 7 days after the last good copy, not at 6 days`() {
        opened()
        clinic.unplug()

        clinic.passDays(6)
        var runner = reopened()
        clinic.placeThread.all()
        assertNull(runner.notice)

        clinic.passDays(1)
        runner = reopened()
        clinic.placeThread.all()
        assertEquals(BackupNotice.PLACE_OVERDUE, runner.notice)

        clinic.plugIn()
        runner.now()
        clinic.runAll()
        assertNull(runner.notice)
    }

    @Test
    fun `PLACE_OVERDUE shows 7 days after Nanti saja, not at 6 days`() {
        val runner = clinic.runner()
        runner.atOpening()
        runner.skipPlace()
        clinic.runAll()
        assertTrue(runner.placeAsked)

        clinic.passDays(6)
        runner.atFirstUseOfDay()
        clinic.runAll()
        assertNull(runner.notice)
        clinic.passDays(1)
        runner.atFirstUseOfDay()
        clinic.runAll()
        assertEquals(BackupNotice.PLACE_OVERDUE, runner.notice)
    }

    @Test
    fun `after 10 days closed there is no notice until today's copy to the place has failed`() {
        opened()
        clinic.unplug()
        clinic.passDays(10)

        val runner = clinic.runner()
        assertNull(runner.notice)
        runner.atOpening()
        assertNull(runner.notice)
        clinic.placeThread.all()
        assertEquals(BackupNotice.PLACE_OVERDUE, runner.notice)
    }

    @Test
    fun `after 10 days closed there is no notice at all when the copy to the place works`() {
        opened()
        clinic.passDays(10)

        val runner = reopened()
        assertNull(runner.notice)
        clinic.placeThread.all()

        assertNull(runner.notice)
    }

    @Test
    fun `an app left open over a night doesn't show yesterday's reminder before today's try`() {
        val runner = opened()
        clinic.unplug()
        clinic.passDays(8)

        assertNull(runner.notice)
        runner.atFirstUseOfDay()
        assertNull(runner.notice)
        clinic.pcThread.all()
        assertNull(runner.notice)
        clinic.placeThread.all()
        assertEquals(BackupNotice.PLACE_OVERDUE, runner.notice)
    }

    @Test
    fun `a try for the place that hangs still ends in the notice`() {
        opened()
        clinic.passDays(8)
        val runner = reopened()
        assertNull(runner.notice)

        val letGo = clinic.hang(clinic.placeThread)
        clinic.ring(STUCK_MILLIS)

        assertEquals(BackupNotice.PLACE_OVERDUE, runner.notice)
        assertTrue(runner.placeFailed)
        letGo()
        assertNull(runner.notice)
    }

    @Test
    fun `two tries for the place that hang in a row hide no notice`() {
        opened()
        clinic.passDays(8)
        clinic.breakPcFolder()
        val runner = reopened()
        val letFirstGo = clinic.hang(clinic.placeThread)
        clinic.passDays(1)
        runner.atFirstUseOfDay()
        clinic.pcThread.all()
        clinic.ring(STUCK_MILLIS)
        assertEquals(BackupNotice.PC_FAILED, runner.notice)

        letFirstGo()
        val letSecondGo = clinic.hang(clinic.placeThread)
        clinic.ring(STUCK_MILLIS)

        assertFalse(runner.busy)
        assertEquals(BackupNotice.PC_FAILED, runner.notice)
        assertTrue(runner.placeFailed)
        letSecondGo()
        assertFalse(runner.placeFailed)
    }

    @Test
    fun `a copy on the PC that hangs is told after a while`() {
        val runner = opened()
        clinic.passDays(1)
        runner.atFirstUseOfDay()
        val letGo = clinic.hang(clinic.pcThread)
        assertNull(runner.notice)

        clinic.ring(STUCK_MILLIS)

        assertEquals(BackupNotice.PC_FAILED, runner.notice)
        letGo()
        clinic.runAll()
        assertNull(runner.notice)
    }

    @Test
    fun `closing doesn't wait for a place that is known to hang, only for the PC copy`() {
        val runner = opened()
        clinic.passMinutes(1)
        runner.now()
        clinic.pcThread.all()
        val letGo = clinic.hang(clinic.placeThread)
        clinic.ring(STUCK_MILLIS)
        save(1)
        clinic.passMinutes(1)
        var closed = 0

        runner.atClosing { closed++ }
        assertEquals(0, closed)
        clinic.pcThread.all()

        assertEquals(1, closed)
        assertEquals(3, pcCopies.size)
        letGo()
    }

    @Test
    fun `closing ends whatever goes wrong while looking for changes`() {
        val failing = object : Clock() {
            var broken = false
            override fun getZone(): ZoneId = ZoneOffset.UTC
            override fun withZone(zone: ZoneId): Clock = this
            override fun instant(): Instant = if (broken) throw LinkageError("test") else clinic.clock.instant()
        }
        val service = BackupService(clinic.config, clinic.state, failing, null)
        val runner = BackupRunner(
            service, clinic.state, clinic.clock, clinic.pcThread, clinic.placeThread, onUi = { it() }, later = { _, _ -> }
        )
        runner.atOpening()
        clinic.runAll()
        failing.broken = true
        var closed = 0

        runner.atClosing { closed++ }
        clinic.runAll()

        assertEquals(1, closed)
    }

    @Test
    fun `a state that can't be read is a failed place, and reminds 7 days after it was skipped`() {
        Files.createDirectory(clinic.config.dataDirectory.resolve("local-state.json"))
        val runner = reopened()
        clinic.runAll()
        assertNull(runner.notice, "Not before the first setup")
        assertEquals(CopyResult.FAILED, runner.placeResult)
        assertTrue(runner.placeFailed)

        runner.skipPlace()
        assertNull(runner.notice)
        clinic.passDays(7)
        runner.atFirstUseOfDay()
        clinic.runAll()

        assertEquals(BackupNotice.PLACE_OVERDUE, runner.notice)
    }

    @Test
    fun `a damaged or unreadable state file is noted, as the place is then forgotten`() {
        val log = ErrorLog(tempDir.resolve("logs"), clinic.clock)
        Errors.log = log
        try {
            val file = clinic.config.dataDirectory.resolve("local-state.json")
            Files.writeString(file, "{\"place\": \"G:/Rahma")
            assertTrue(clinic.runner().placeForgotten)
            assertTrue("during backup" in log.notes() && "DamagedStateException" in log.notes(), log.notes())
            assertFalse("Rahma" in log.notes())
        } finally {
            Errors.log = null
        }
    }

    @Test
    fun `a state file damaged or gone while the app is open doesn't forget the place`() {
        val runner = opened()
        val file = clinic.config.dataDirectory.resolve("local-state.json")
        for (spoil in listOf({ Files.writeString(file, "{\"pla") }, { Files.delete(file) })) {
            spoil()
            clinic.passDays(1)
            runner.atFirstUseOfDay()
            clinic.runAll()

            assertEquals(clinic.usb.toString(), runner.placeFolder)
            assertEquals(pcCopies.first().takenAt, placeCopies.first().takenAt)
        }
        assertEquals(clinic.usb.toString(), clinic.runner().placeFolder, "Nor at the next start")
    }

    @Test
    fun `a last copy dated in the future counts as none`() {
        opened()
        clinic.state.update { it.copy(lastInPlace = "2030-01-01T08:00", lastOnPc = "2030-01-01T08:00") }
        clinic.unplug()
        clinic.passDays(7)

        val runner = clinic.runner()
        assertEquals(CopyResult.DONE, runner.atOpening(), "It doesn't stand for today's copy")
        clinic.placeThread.all()
        assertEquals(BackupNotice.PLACE_OVERDUE, runner.notice)

        clinic.state.update { it.copy(placeSince = "2030-01-01T08:00") }
        val later = reopened()
        clinic.placeThread.all()
        assertEquals(BackupNotice.PLACE_OVERDUE, later.notice)
    }

    @Test
    fun `PC_FAILED shows the same day and goes after a copy that worked`() {
        opened()
        clinic.breakPcFolder()
        clinic.passDays(1)

        val runner = clinic.runner()
        assertEquals(CopyResult.FAILED, runner.atOpening())
        assertNull(runner.notice, "Not while the other copy is being made")
        clinic.placeThread.all()
        assertEquals(BackupNotice.PC_FAILED, runner.notice)
        assertEquals(2, placeCopies.size, "The place gets today's data all the same")

        Files.delete(clinic.onPc)
        // Also when nothing changed since the copy that failed.
        val next = reopened()
        clinic.placeThread.all()
        assertNull(next.notice)
        assertEquals(1, pcCopies.size)
    }

    @Test
    fun `a notice that is up stays while a new copy is made, and goes when it worked`() {
        opened()
        clinic.breakPcFolder()
        clinic.passDays(1)
        val runner = reopened()
        clinic.placeThread.all()
        assertEquals(BackupNotice.PC_FAILED, runner.notice)

        Files.delete(clinic.onPc)
        clinic.passDays(1)
        runner.atFirstUseOfDay()
        assertTrue(runner.busy)
        assertEquals(BackupNotice.PC_FAILED, runner.notice)
        clinic.pcThread.all()
        assertNull(runner.notice, "it is no longer true")
        clinic.placeThread.all()

        clinic.unplug()
        clinic.passDays(8)
        runner.atFirstUseOfDay()
        clinic.runAll()
        assertEquals(BackupNotice.PLACE_OVERDUE, runner.notice)
        runner.now()
        clinic.pcThread.all()
        assertTrue(runner.busy)
        assertEquals(BackupNotice.PLACE_OVERDUE, runner.notice, "until the place has been tried")
        clinic.placeThread.all()
        assertEquals(BackupNotice.PLACE_OVERDUE, runner.notice)
    }

    /** Overdue since the USB drive was unplugged, and today's try for it has failed. */
    private fun overdue(): BackupRunner = opened().also { runner ->
        clinic.unplug()
        clinic.passDays(8)
        runner.atFirstUseOfDay()
        clinic.runAll()
        assertEquals(BackupNotice.PLACE_OVERDUE, runner.notice)
    }

    @Test
    fun `a failure on the PC takes the place of an older notice while the place is still being tried`() {
        val runner = overdue()
        clinic.breakPcFolder()
        runner.now()
        clinic.pcThread.all()
        assertTrue(runner.busy)
        assertEquals(BackupNotice.PC_FAILED, runner.notice)
    }

    @Test
    fun `damage takes the place of an older notice while the place is still being tried`() {
        addFillerPages(clinic.config.databasePath)
        val runner = overdue()
        overwriteFillerPages(clinic.config.databasePath)
        runner.now()
        clinic.pcThread.all()
        assertTrue(runner.busy)
        assertEquals(BackupNotice.DATA_DAMAGED, runner.notice)
    }

    @Test
    fun `a failure on the PC does not take the place of damage that was found before`() {
        addFillerPages(clinic.config.databasePath)
        val runner = overdue()
        overwriteFillerPages(clinic.config.databasePath)
        runner.now()
        clinic.runAll()
        assertEquals(BackupNotice.DATA_DAMAGED, runner.notice)

        clinic.breakPcFolder()
        runner.now()
        clinic.pcThread.all()
        assertEquals(CopyResult.FAILED, runner.pcResult)
        assertTrue(runner.busy)
        assertEquals(BackupNotice.DATA_DAMAGED, runner.notice)
        clinic.runAll()
        assertEquals(BackupNotice.DATA_DAMAGED, runner.notice)
    }

    @Test
    fun `choosing another place that works ends the reminder while a copy is still being made`() {
        val runner = overdue()
        runner.now()
        runner.choosePlace(clinic.folder("another")) { assertEquals(CopyResult.DONE, it) }
        clinic.choosingThread.all()
        assertTrue(runner.busy)
        assertNull(runner.notice)
        clinic.runAll()
        assertNull(runner.notice)
    }

    @Test
    fun `damaged data shows before anything else, and goes once a copy worked`() {
        addFillerPages(clinic.config.databasePath)
        val whole = Files.readAllBytes(clinic.config.databasePath)
        val runner = opened()
        overwriteFillerPages(clinic.config.databasePath)

        runner.now()
        clinic.runAll()
        assertEquals(CopyResult.DATA_DAMAGED, runner.pcResult)
        assertEquals(BackupNotice.DATA_DAMAGED, runner.notice)

        Files.write(clinic.config.databasePath, whole)
        clinic.passMinutes(1)
        runner.now()
        clinic.runAll()
        assertNull(runner.notice)
    }

    @Test
    fun `opening damaged data copies nothing and says so`() {
        opened()
        val runner = clinic.runner()

        runner.atOpeningDamaged()
        runner.atFirstUseOfDay()

        assertEquals(BackupNotice.DATA_DAMAGED, runner.notice)
        assertEquals(0, clinic.pcThread.size + clinic.placeThread.size)
    }

    @Test
    fun `Nanti saja counts for now even when it can't be stored`() {
        val runner = clinic.runner()
        runner.atOpening()
        // A folder in place of the file: it can be neither read nor written.
        val file = clinic.config.dataDirectory.resolve("local-state.json")
        Files.deleteIfExists(file)
        Files.createDirectory(file)

        runner.skipPlace()

        assertTrue(runner.placeAsked)
    }

    @Test
    fun `a clock set back copies again but never loses a copy`() {
        val runner = opened()
        clinic.clock.advance(Duration.ofDays(-2))

        runner.atFirstUseOfDay()
        clinic.runAll()

        assertEquals(2, pcCopies.size)
        assertNull(runner.notice)
    }

    @Test
    fun `a restore waits for the copies on the PC, and begins none until it has ended`() {
        val runner = clinic.runner().apply { atOpening() }
        clinic.runAll()
        clinic.passMinutes(1)
        runner.now()
        val steps = mutableListOf<String>()
        val before = copiesIn(clinic.onPc).size

        runner.restore({
            steps += "restored after ${copiesIn(clinic.onPc).size - before} copy"
            RestoreResult.COPY_NEWER
        }) { steps += "$it" }
        clinic.passDays(1)
        runner.atFirstUseOfDay()
        runner.now()
        var chosen: CopyResult? = null
        runner.choosePlace(clinic.usb) { chosen = it }
        clinic.runAll()

        assertEquals(listOf("restored after 1 copy", "COPY_NEWER"), steps)
        assertEquals(before + 1, copiesIn(clinic.onPc).size)
        assertEquals(CopyResult.NOT_NEEDED, chosen)
        assertEquals(emptyList(), copiesIn(clinic.inPlace))

        // Afterwards everything goes on, also the first use of that day.
        save(1)
        runner.atFirstUseOfDay()
        clinic.runAll()
        assertEquals(before + 2, copiesIn(clinic.onPc).size)
    }

    @Test
    fun `after a restore nothing goes to the second place before the restored data has its copy on the PC`() {
        val runner = opened()
        clinic.passDays(1)
        runner.atFirstUseOfDay()
        clinic.pcThread.all()
        assertEquals(1, clinic.placeThread.size, "One that waits behind a slow drive")
        runner.restore({
            save(1)
            RestoreResult.DONE
        }) { assertEquals(RestoreResult.DONE, it) }
        clinic.pcThread.all()
        clinic.passMinutes(1)

        clinic.placeThread.all()
        assertEquals(1, placeCopies.size)
        runner.atReopening {}
        clinic.placeThread.all()
        assertEquals(1, placeCopies.size)

        clinic.runAll()
        assertEquals(listOf("OWN-1"), ownersIn(placeCopies.first().path))
        assertEquals(2, placeCopies.size)
    }

    @Test
    fun `a copy for the second place that was left out during a restore is made up for when the restore fails`() {
        for (reachesItsTurn in listOf(true, false)) {
            val runner = opened()
            clinic.passDays(1)
            runner.atFirstUseOfDay()
            if (reachesItsTurn) clinic.pcThread.all()
            val before = placeCopies.size
            runner.restore({
                clinic.placeThread.all()
                RestoreResult.COPY_DAMAGED
            }) {}
            clinic.pcThread.all()
            assertEquals(before, placeCopies.size)

            clinic.placeThread.all()
            assertEquals(before + 1, placeCopies.size, "Its turn came: $reachesItsTurn")
            assertFalse(runner.busy)
        }
    }

    @Test
    fun `a restore gives up behind a copy that hangs, and doesn't happen later after all`() {
        val runner = clinic.runner().apply { atOpening() }
        clinic.runAll()
        clinic.passMinutes(1)
        runner.now()
        val letGo = clinic.hang(clinic.pcThread)
        var ran = false
        val results = mutableListOf<RestoreResult>()
        runner.restore({ RestoreResult.DONE.also { ran = true } }) { results += it }

        clinic.ring(SILENT_MILLIS)
        assertEquals(listOf(RestoreResult.FAILED), results)

        letGo()
        clinic.runAll()
        assertFalse(ran)
        assertEquals(1, results.size)
    }

    @Test
    fun `a restore that ends with an Error is told as failed, and copies go on`() {
        val runner = clinic.runner()
        val results = mutableListOf<RestoreResult>()

        runner.restore({ throw OutOfMemoryError() }) { results += it }
        clinic.runAll()

        assertEquals(listOf(RestoreResult.FAILED), results)
        runner.now()
        clinic.runAll()
        assertEquals(1, copiesIn(clinic.onPc).size)
    }

    @Test
    fun `opening again copies on the PC first, and goes on when that hangs`() {
        val runner = clinic.runner()
        var opened = 0
        runner.atReopening { opened++ }
        assertEquals(0, opened)
        clinic.pcThread.all()
        assertEquals(1, opened)
        assertEquals(1, copiesIn(clinic.onPc).size)
        clinic.ring(CLOSING_MILLIS)
        assertEquals(1, opened)

        save(1)
        runner.atReopening { opened++ }
        val letGo = clinic.hang(clinic.pcThread)
        clinic.ring(CLOSING_MILLIS)
        assertEquals(2, opened)
        letGo()
        assertEquals(2, opened)
    }
}
