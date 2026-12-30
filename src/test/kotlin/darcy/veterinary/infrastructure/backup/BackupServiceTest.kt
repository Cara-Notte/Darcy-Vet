package darcy.veterinary.infrastructure.backup

import darcy.veterinary.domain.model.Owner
import darcy.veterinary.infrastructure.database.DataFileState
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.infrastructure.database.DatabaseConnectionFactory
import darcy.veterinary.infrastructure.database.DatabaseMigrator
import darcy.veterinary.infrastructure.database.addFillerPages
import darcy.veterinary.infrastructure.database.checkDataFile
import darcy.veterinary.infrastructure.database.openReadOnly
import darcy.veterinary.infrastructure.database.overwriteFillerPages
import darcy.veterinary.infrastructure.diagnostics.ErrorLog
import darcy.veterinary.infrastructure.sqlite.SqliteOwnerRepository
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class BackupServiceTest {
    @TempDir
    lateinit var tempDir: Path

    private val config by lazy {
        DatabaseConfig(tempDir.resolve("data/darcy-vet.db"), tempDir.resolve("data/backups"))
    }
    private val onPc get() = config.backupDirectory
    private val usb by lazy { Files.createDirectories(tempDir.resolve("usb")) }
    private val inPlace get() = usb.resolve("Darcy Vet")
    private val clock = MovableClock(LocalDateTime.of(2026, 12, 25, 8, 2))
    private val state by lazy { LocalStateStore(tempDir.resolve("data/local-state.json")) }
    private val log by lazy { ErrorLog(tempDir.resolve("data/logs"), clock) }
    private val service by lazy { BackupService(config, state, clock, log) }

    @BeforeEach
    fun startClinic() {
        newClinic()
    }

    @Test
    fun `a copy opens, is whole and has the same rows`() {
        saveOwner(1)
        saveOwner(2)

        assertEquals(CopyResult.DONE, service.copyOnPc())

        val copy = copiesIn(onPc).single()
        assertEquals("darcy-vet-${clinicId()}-20261225-080200.db", copy.path.fileName.toString())
        assertEquals(DataFileState.WHOLE, checkDataFile(copy.path))
        assertEquals(allRows(config.databasePath), allRows(copy.path))
        assertEquals(clinicId(), clinicIdIn(copy.path))
        val stored = state.load()
        assertEquals("2026-12-25T08:02", stored.lastOnPc)
        assertFalse(stored.pcFailed)
        assertNull(stored.lastInPlace)
    }

    @Test
    fun `a copy taken between two saves by another connection is whole`() {
        DriverManager.getConnection("jdbc:sqlite:${config.databasePath}").use { other ->
            other.createStatement().use { statement ->
                statement.execute(insertOwner(1))
                statement.execute("BEGIN IMMEDIATE")
                statement.execute(insertOwner(2))

                assertEquals(CopyResult.DONE, service.copyOnPc())

                statement.execute("COMMIT")
            }
        }

        val copy = copiesIn(onPc).single().path
        assertEquals(DataFileState.WHOLE, checkDataFile(copy))
        assertEquals(listOf("OWN-1"), ownersIn(copy))
        assertTrue(service.isDue(), "The second save came after the copy")
    }

    @Test
    fun `two copies in one second get different names`() {
        service.copyOnPc()
        val first = copiesIn(onPc).single().path
        val before = Files.readAllBytes(first)
        saveOwner(1)

        assertEquals(CopyResult.DONE, service.copyOnPc())

        val copies = copiesIn(onPc).map { it.path }
        assertEquals(2, copies.size)
        assertEquals(listOf("OWN-1"), ownersIn(copies.first()))
        assertContentEquals(before, Files.readAllBytes(first), "A copy is never written over")

        choose()
        assertEquals(copies.first().fileName, copiesIn(inPlace).single().path.fileName)
        assertEquals(listOf("OWN-1"), ownersIn(copiesIn(inPlace).single().path))
    }

    @Test
    fun `a damaged database makes no copy and keeps the older ones`() {
        addFillerPages(config.databasePath)
        choose()
        service.copyOnPc()
        service.copyToPlace()
        val pc = namesIn(onPc)
        val place = namesIn(inPlace)
        overwriteFillerPages(config.databasePath)
        clock.now = clock.now.plusDays(40)

        assertEquals(CopyResult.DATA_DAMAGED, service.copyOnPc())
        assertEquals(CopyResult.DATA_DAMAGED, service.copyToPlace())

        assertEquals(pc, namesIn(onPc))
        assertEquals(place, namesIn(inPlace))
        assertTrue(state.load().pcFailed)
        assertTrue(state.load().placeFailed)
    }

    @Test
    fun `a missing or empty data file is FAILED and is not created or copied`() {
        Files.delete(config.databasePath)

        assertEquals(CopyResult.FAILED, service.copyOnPc())
        assertTrue(Files.notExists(config.databasePath))

        Files.createFile(config.databasePath)
        assertEquals(CopyResult.FAILED, service.copyOnPc())
        assertEquals(0, Files.size(config.databasePath))
        assertEquals(emptyList(), copiesIn(onPc))
        assertTrue(service.isDue())
    }

    @Test
    fun `a clinic ID that would make an unlisted name gives FAILED`() {
        DatabaseConnectionFactory(config).openConnection().use { connection ->
            connection.createStatement().use { it.execute("UPDATE app_settings SET value = 'CLINIC' WHERE key = 'clinic_id'") }
        }

        assertEquals(CopyResult.FAILED, service.copyOnPc())

        assertEquals(emptyList(), namesIn(onPc))
        assertEquals(listOf("backups", "darcy-vet.db", "local-state.json", "logs"), namesIn(config.dataDirectory))
    }

    @Test
    fun `a database in use is FAILED, not damaged`() {
        DriverManager.getConnection("jdbc:sqlite:${config.databasePath}").use { other ->
            other.createStatement().use { it.execute("BEGIN EXCLUSIVE") }

            assertEquals(CopyResult.FAILED, service.copyOnPc())
        }

        assertEquals(CopyResult.DONE, service.copyOnPc())
        assertFalse(state.load().pcFailed)
    }

    @Test
    fun `a copy that turns out broken is removed and reported FAILED`() {
        choose()
        service.copyOnPc()
        val earlier = state.load()
        val pc = namesIn(onPc)
        val place = namesIn(inPlace)
        clock.now = clock.now.plusDays(1)
        val checks = listOf<(Path) -> DataFileState>(
            { DataFileState.DAMAGED },
            { DataFileState.MISSING },
            { throw java.io.IOException("can't be read") }
        )

        checks.forEach { check ->
            val broken = BackupService(config, state, clock, log, checkCopy = check)

            assertEquals(CopyResult.FAILED, broken.copyOnPc())
            assertEquals(CopyResult.FAILED, broken.copyToPlace())
        }

        assertEquals(pc, namesIn(onPc))
        assertEquals(place, namesIn(inPlace))
        assertEquals(earlier.copy(pcFailed = true, placeFailed = true), state.load(), "Only the flags may change")
        assertTrue("during backup" in log.notes())
    }

    @Test
    fun `a failure on the PC still copies to the second place`() {
        choose()
        breakPcFolder()
        saveOwner(1)
        clock.now = clock.now.plusDays(1)

        assertEquals(CopyResult.FAILED, service.copyOnPc())
        assertEquals(CopyResult.DONE, service.copyToPlace())

        val newest = copiesIn(inPlace).first()
        assertEquals(clock.now, newest.takenAt)
        assertEquals(listOf("OWN-1"), ownersIn(newest.path))
        assertTrue(state.load().pcFailed)
        assertFalse(state.load().placeFailed)
        assertEquals("2026-12-26T08:02", state.load().lastInPlace)
    }

    @Test
    fun `a failure in the second place still copies on the PC`() {
        choose()
        deleteFolder(inPlace)
        clock.now = clock.now.plusDays(1)

        assertEquals(CopyResult.DONE, service.copyOnPc())
        assertEquals(CopyResult.FAILED, service.copyToPlace())

        assertEquals("2026-12-26T08:02", state.load().lastOnPc)
        assertFalse(state.load().pcFailed)
        assertTrue(state.load().placeFailed)
        assertEquals("2026-12-25T08:02", state.load().lastInPlace)
    }

    @Test
    fun `a second place that is gone gives FAILED and is not made again`() {
        choose()
        service.copyOnPc()
        deleteFolder(inPlace)

        assertEquals(CopyResult.FAILED, service.copyToPlace())
        assertTrue(Files.notExists(inPlace))

        deleteFolder(usb)
        assertEquals(CopyResult.FAILED, service.copyToPlace())
        assertTrue(Files.notExists(usb))
        assertEquals(inPlace.toString(), state.load().place)
    }

    @Test
    fun `the second place gets the newest copy on the PC once`() {
        assertEquals(CopyResult.NOT_NEEDED, service.copyToPlace(), "No place yet")
        choose()
        clock.now = clock.now.plusHours(1)
        service.copyOnPc()

        assertEquals(CopyResult.DONE, service.copyToPlace())
        assertEquals(CopyResult.NOT_NEEDED, service.copyToPlace())

        val sent = copiesIn(inPlace).first().path
        assertContentEquals(Files.readAllBytes(copiesIn(onPc).first().path), Files.readAllBytes(sent))
        assertEquals("2026-12-25T09:02", state.load().lastInPlace)
    }

    @Test
    fun `a spoiled file with the right name does not count as the copy`() {
        service.copyOnPc()
        choose()
        val spoiled = copiesIn(inPlace).single().path
        Files.write(spoiled, ByteArray(Files.size(spoiled).toInt()))

        assertEquals(CopyResult.DONE, service.copyToPlace())
        assertEquals(CopyResult.NOT_NEEDED, service.copyToPlace())

        assertEquals(DataFileState.WHOLE, checkDataFile(copiesIn(inPlace).first().path))
        assertEquals(2, copiesIn(inPlace).size)
    }

    @Test
    fun `31 days with 2 copies each leave the newest 30 days, 60 files`() {
        choose()
        deleteCopies(inPlace)
        repeat(31) { day ->
            listOf(8, 17).forEach { hour ->
                clock.now = LocalDateTime.of(2026, 12, 1, hour, 0).plusDays(day.toLong())
                assertEquals(CopyResult.DONE, service.copyOnPc())
                assertEquals(CopyResult.DONE, service.copyToPlace())
            }
        }

        listOf(onPc, inPlace).forEach { folder ->
            val copies = copiesIn(folder)
            assertEquals(60, copies.size)
            assertEquals(LocalDateTime.of(2026, 12, 2, 8, 0), copies.last().takenAt)
            assertEquals(LocalDateTime.of(2026, 12, 31, 17, 0), copies.first().takenAt)
        }
    }

    @Test
    fun `nothing is deleted when the new copy failed`() {
        choose()
        deleteCopies(inPlace)
        listOf(onPc, inPlace).forEach { folder -> repeat(35) { fakeCopy(folder, clinicId(), clock.now.minusDays(it + 1L)) } }
        val broken = BackupService(config, state, clock, log) { DataFileState.DAMAGED }

        assertEquals(CopyResult.FAILED, broken.copyOnPc())
        assertEquals(CopyResult.FAILED, broken.copyToPlace())

        assertEquals(35, namesIn(onPc).size)
        assertEquals(35, namesIn(inPlace).size)

        service.copyOnPc()
        service.copyToPlace()
        assertEquals(30, namesIn(onPc).size)
        assertEquals(30, namesIn(inPlace).size)
    }

    @Test
    fun `copies of another clinic, copies made before an update, and other files are never deleted`() {
        choose()
        val old = clock.now.minusYears(1)
        val others = listOf(onPc, inPlace).flatMap { folder ->
            (0L until 40).flatMap { day ->
                listOf(fakeCopy(folder, "ffffffffffffffff", old.plusDays(day)), fakeCopy(folder, null, old.plusDays(day)))
            } + listOf("foto kucing.jpg", "darcy-vet-notes.db", "darcy-vet-${clinicId()}-20200101-080000 (1).db", "other.part")
                .map { Files.writeString(folder.resolve(it), "mine") }
        }
        repeat(35) { fakeCopy(onPc, clinicId(), old.plusDays(it.toLong())) }

        service.copyOnPc()
        service.copyToPlace()

        others.forEach { assertTrue(Files.exists(it), it.toString()) }
        assertEquals(30, copiesIn(onPc).count { it.clinicId == clinicId() }, "These don't count towards the 30 either")
    }

    @Test
    fun `a new empty clinic in the same folder never deletes the old clinic's copies, even after 40 days`() {
        saveOwner(1)
        choose()
        service.copyOnPc()
        service.copyToPlace()
        val oldClinic = clinicId()
        val old = listOf(onPc, inPlace).flatMap { folder -> copiesIn(folder).map { it.path } }
        Files.delete(config.databasePath)
        newClinic()
        assertNotEquals(oldClinic, clinicId())
        assertTrue(service.isDue(), "Today's copy is of the other clinic")

        repeat(40) {
            clock.now = clock.now.plusDays(1)
            assertEquals(CopyResult.DONE, service.copyOnPc())
            assertEquals(CopyResult.DONE, service.copyToPlace())
        }

        old.forEach { assertEquals(listOf("OWN-1"), ownersIn(it)) }
        assertEquals(30, copiesIn(onPc).count { it.clinicId == clinicId() })
    }

    @Test
    fun `a copy dated in the future neither makes isDue false nor is counted among the 30 days`() {
        choose()
        deleteCopies(inPlace)
        service.copyOnPc()
        deleteCopies(onPc)
        val future = (1L..40).map { fakeCopy(onPc, clinicId(), clock.now.plusDays(it)) } +
            listOf(fakeCopy(onPc, clinicId(), clock.now.plusHours(3)))
        assertTrue(service.isDue())
        repeat(29) { fakeCopy(onPc, clinicId(), clock.now.minusDays(it + 1L)) }

        assertEquals(CopyResult.DONE, service.copyOnPc())

        assertFalse(service.isDue())
        future.forEach { assertTrue(Files.exists(it)) }
        assertEquals(30, copiesIn(onPc).count { it.takenAt <= clock.now })
        // Nor does it stop today's copy from reaching the second place.
        assertEquals(CopyResult.DONE, service.copyToPlace())
        assertEquals(clock.now, copiesIn(inPlace).single().takenAt)
    }

    @Test
    fun `a clock set back a little still sends on the copy just made`() {
        choose()
        clock.now = clock.now.plusHours(1)
        service.copyOnPc()
        clock.now = clock.now.minusMinutes(5)

        assertEquals(CopyResult.DONE, service.copyToPlace())

        assertEquals(LocalDateTime.of(2026, 12, 25, 9, 2), copiesIn(inPlace).first().takenAt)
    }

    @Test
    fun `isDue after a save, not after only reading`() {
        assertTrue(service.isDue(), "No copy yet")
        service.copyOnPc()
        assertFalse(service.isDue())

        SqliteOwnerRepository(DatabaseConnectionFactory(config)).findAll()
        assertFalse(service.isDue())

        saveOwner(1)
        assertTrue(service.isDue())
        service.copyOnPc()
        assertFalse(service.isDue())

        clock.now = clock.now.plusDays(1)
        assertTrue(service.isDue(), "No copy today")
    }

    @Test
    fun `a save during the copy makes isDue true again`() {
        val saving = BackupService(config, state, clock, log) { part ->
            saveOwner(1)
            checkDataFile(part)
        }

        assertEquals(CopyResult.DONE, saving.copyOnPc())

        assertTrue(service.isDue())
    }

    @Test
    fun `no half-written file is ever listed`() {
        choose()
        deleteCopies(inPlace)
        val listed = mutableListOf<CopyFile>()
        val watching = BackupService(config, state, clock, log) { part ->
            listed += copiesIn(onPc) + copiesIn(inPlace)
            checkDataFile(part)
        }
        // What a power cut in the middle of a copy leaves.
        Files.createDirectories(onPc)
        val leftovers = listOf(onPc, inPlace).map {
            Files.writeString(it.resolve("darcy-vet-${clinicId()}-20261224-080200.db.part"), "half")
        }

        watching.copyOnPc()
        assertEquals(emptyList(), listed)
        deleteCopies(onPc)
        state.update { it.copy(lastOnPc = null) }
        watching.copyToPlace()

        assertEquals(emptyList(), listed)
        assertEquals(1, copiesIn(inPlace).size)
        leftovers.forEach { assertTrue(Files.notExists(it)) }
    }

    @Test
    fun `choosePlace makes a Darcy Vet folder with a copy and stores it`() {
        saveOwner(1)

        assertEquals(CopyResult.DONE, service.choosePlace(usb))

        assertEquals(listOf("OWN-1"), ownersIn(copiesIn(inPlace).single().path))
        val stored = state.load()
        assertEquals(inPlace.toString(), stored.place)
        assertTrue(stored.placeAsked)
        assertEquals("2026-12-25T08:02", stored.placeSince)
        assertEquals("2026-12-25T08:02", stored.lastInPlace)
    }

    @Test
    fun `choosePlace on the Darcy Vet folder itself uses it as it is, with a real try`() {
        service.copyOnPc()
        choose()
        clock.now = clock.now.plusMinutes(1)

        assertEquals(CopyResult.DONE, service.choosePlace(inPlace))

        assertEquals(inPlace.toString(), state.load().place)
        assertEquals(2, copiesIn(inPlace).size)
        assertTrue(Files.notExists(inPlace.resolve("Darcy Vet")))
    }

    @Test
    fun `choosePlace on an empty folder called Darcy Vet makes one inside`() {
        val picked = Files.createDirectory(inPlace)

        assertEquals(CopyResult.DONE, service.choosePlace(picked))

        assertEquals(picked.resolve("Darcy Vet").toString(), state.load().place)
    }

    @Test
    fun `choosePlace on a folder that can't be written keeps the earlier place`() {
        choose()
        val earlier = state.load()
        val blocked = Files.createDirectory(tempDir.resolve("blocked"))
        Files.writeString(blocked.resolve("Darcy Vet"), "a file where the folder should go")

        assertEquals(CopyResult.FAILED, service.choosePlace(blocked))
        assertEquals(CopyResult.FAILED, service.choosePlace(tempDir.resolve("gone")))
        assertEquals(CopyResult.FAILED, service.choosePlace(config.dataDirectory))

        assertEquals(earlier, state.load())
        assertTrue(Files.notExists(tempDir.resolve("gone")))
        assertTrue(Files.notExists(config.dataDirectory.resolve("Darcy Vet")))
    }

    @Test
    fun `a failed try leaves no folder it made itself`() {
        val broken = BackupService(config, state, clock, log) { DataFileState.DAMAGED }

        assertEquals(CopyResult.FAILED, broken.choosePlace(usb))
        assertEquals(emptyList(), namesIn(usb))
        assertEquals(LocalState(), state.load())

        Files.createDirectory(inPlace)
        assertEquals(CopyResult.FAILED, broken.choosePlace(usb))
        assertTrue(Files.isDirectory(inPlace), "This one was there before")
    }

    /** Calls [first] for the folder of the place, and [second] while the copy of the first is checked. */
    private fun chooseTwice(
        first: Path,
        second: Path,
        firstFails: Boolean = false,
        whileFirstIsChecked: (startSecond: () -> Unit) -> Unit = { it() }
    ): List<CopyResult?> {
        val results = arrayOfNulls<CopyResult>(2)
        lateinit var service: BackupService
        var isFirst = true
        var other: Thread? = null
        service = BackupService(config, state, clock, log) { copy ->
            if (!isFirst) return@BackupService checkDataFile(copy)
            isFirst = false
            whileFirstIsChecked { other = thread { results[1] = service.choosePlace(second) } }
            if (firstFails) DataFileState.DAMAGED else checkDataFile(copy)
        }
        results[0] = service.choosePlace(first)
        other?.join(30_000)
        return results.toList()
    }

    @Test
    fun `a late copy is removed when another folder was picked meanwhile, with the folder made for it`() {
        val slow = Files.createDirectories(tempDir.resolve("slow"))

        val results = chooseTwice(slow, usb) { startSecond ->
            startSecond()
            waitUntil { state.load().place == inPlace.toString() }
        }

        assertEquals(listOf<CopyResult?>(CopyResult.NOT_NEEDED, CopyResult.DONE), results)
        assertEquals(emptyList(), namesIn(slow))
        assertEquals(1, copiesIn(inPlace).size)
    }

    @Test
    fun `a late copy in the folder that is in use by then stays`() {
        // The first call is held up before it has the folder to itself, so the second one is done first.
        var isHeld = true
        lateinit var service: BackupService
        val held = object : Clock() {
            override fun getZone(): ZoneId = ZoneOffset.UTC
            override fun withZone(zone: ZoneId): Clock = this
            override fun instant(): Instant {
                if (isHeld) {
                    isHeld = false
                    assertEquals(CopyResult.DONE, service.choosePlace(usb))
                }
                return clock.instant()
            }
        }
        service = BackupService(config, state, held, log)

        assertEquals(CopyResult.NOT_NEEDED, service.choosePlace(usb))

        assertEquals(inPlace.toString(), state.load().place)
        assertEquals(2, copiesIn(inPlace).size, "Neither is deleted from the place in use")
    }

    @Test
    fun `a failing try doesn't delete the folder that a second try uses`() {
        val results = chooseTwice(usb, usb, firstFails = true) { startSecond ->
            startSecond()
            // The second one gets as far as it can while the first has the folder.
            Thread.sleep(300)
        }

        assertEquals(listOf<CopyResult?>(CopyResult.FAILED, CopyResult.DONE), results)
        assertEquals(inPlace.toString(), state.load().place)
        assertEquals(1, copiesIn(inPlace).size)
    }

    private fun waitUntil(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 30_000_000_000
        while (!condition()) {
            check(System.nanoTime() < deadline) { "It never came" }
            Thread.sleep(10)
        }
    }

    @Test
    fun `a place that can't be stored is FAILED and not used`() {
        // A folder in the way of the state's temporary file, so nothing can be stored.
        Files.createDirectories(tempDir.resolve("data/local-state.json.tmp/in the way"))

        assertEquals(CopyResult.FAILED, service.choosePlace(usb))

        assertNull(state.load().place)
        assertEquals(CopyResult.DONE, service.copyOnPc(), "The copy is there, even if that can't be stored")
        assertEquals(CopyResult.NOT_NEEDED, service.copyToPlace())
    }

    @Test
    fun `skipPlace remembers when`() {
        service.skipPlace()

        assertEquals(LocalState(placeAsked = true, placeSince = "2026-12-25T08:02"), state.load())
    }

    @Test
    fun `a stuck second place does not hold up the copy on the PC`() {
        choose()
        clock.now = clock.now.plusHours(1)
        val reached = CountDownLatch(1)
        val release = CountDownLatch(1)
        val sticking = BackupService(config, state, clock, log) { part ->
            if (part.startsWith(inPlace)) {
                reached.countDown()
                release.await(30, TimeUnit.SECONDS)
            }
            checkDataFile(part)
        }
        var sent: CopyResult? = null
        val sending = thread { sent = sticking.copyToPlace() }
        assertTrue(reached.await(30, TimeUnit.SECONDS))

        val copied = thread { sticking.copyOnPc() }
        copied.join(20_000)

        assertFalse(copied.isAlive)
        assertEquals("2026-12-25T09:02", state.load().lastOnPc)
        release.countDown()
        sending.join(30_000)
        assertEquals(CopyResult.DONE, sent)
        assertEquals("2026-12-25T09:02", state.load().lastOnPc)
    }

    @Test
    fun `saving works while the first copy in the place is stuck, with none on the PC`() {
        choose()
        deleteCopies(onPc)
        deleteCopies(inPlace)

        saveWhilePlaceIsStuck { copyToPlace() }

        assertEquals(emptyList(), copiesIn(onPc))
    }

    @Test
    fun `saving works while a copy in the place is stuck after the PC copy failed`() {
        choose()
        breakPcFolder()
        clock.now = clock.now.plusHours(1)
        assertEquals(CopyResult.FAILED, service.copyOnPc())

        saveWhilePlaceIsStuck { copyToPlace() }
    }

    @Test
    fun `saving works while a place that already has the newest copy is tried and stuck`() {
        service.copyOnPc()
        choose()

        saveWhilePlaceIsStuck { choosePlace(usb) }

        val copies = copiesIn(inPlace).map { Files.readAllBytes(it.path) }
        assertEquals(2, copies.size)
        assertContentEquals(copies[0], copies[1], "The copy on the PC is sent again")
    }

    @Test
    fun `a copy made straight for the place is whole while others save`() {
        addFillerPages(config.databasePath)
        choose()
        breakPcFolder()
        service.copyOnPc()
        val saving = thread {
            repeat(30) { number ->
                DriverManager.getConnection("jdbc:sqlite:${config.databasePath}").use { other ->
                    other.createStatement().use { it.execute("UPDATE filler SET content = printf('%.900c', '${number % 10}')") }
                }
            }
        }

        repeat(10) { assertEquals(CopyResult.DONE, service.copyToPlace()) }
        saving.join()

        copiesIn(inPlace).forEach { copy ->
            assertEquals(1, query(copy.path, "SELECT DISTINCT content FROM filler").size, "Half of a save was copied")
        }
    }

    @Test
    fun `isDue when the latest copy is gone and an earlier one from today remains`() {
        service.copyOnPc()
        saveOwner(1)
        clock.now = clock.now.plusHours(1)
        service.copyOnPc()
        assertFalse(service.isDue())

        Files.delete(copiesIn(onPc).first().path)

        assertTrue(service.isDue())
    }

    @Test
    fun `a state file that can't be read is FAILED, not a missing place`() {
        val file = tempDir.resolve("data/local-state.json")
        choose()
        Files.writeString(file, "{\"place\": \"he")
        assertEquals(CopyResult.FAILED, restarted().copyToPlace())
        assertTrue("during backup" in log.notes())

        Files.delete(file)
        Files.createDirectory(file) // Reading it fails, as for a file in use.
        assertEquals(CopyResult.FAILED, restarted().copyToPlace())

        Files.delete(file)
        assertEquals(CopyResult.NOT_NEEDED, restarted().copyToPlace())
    }

    @Test
    fun `data too damaged to read its clinic ID is DATA_DAMAGED, and the last good copy is still sent`() {
        choose()
        clock.now = clock.now.plusHours(1)
        saveOwner(1)
        service.copyOnPc()
        Files.writeString(config.databasePath, "this is not a database, just some text that SQLite cannot read")

        assertEquals(CopyResult.DATA_DAMAGED, service.copyToPlace())

        assertEquals(listOf("OWN-1"), ownersIn(copiesIn(inPlace).first().path))
        assertEquals("2026-12-25T09:02", state.load().lastInPlace)
        assertTrue(state.load().placeFailed)
        assertEquals(CopyResult.DATA_DAMAGED, service.copyToPlace())
        assertEquals(2, copiesIn(inPlace).size, "It is sent once")
    }

    @Test
    fun `the last good copy is also sent after the PC found the damage, and never makes the place look older`() {
        addFillerPages(config.databasePath)
        choose()
        clock.now = clock.now.plusHours(1)
        service.copyOnPc()
        overwriteFillerPages(config.databasePath)
        assertEquals(CopyResult.DATA_DAMAGED, service.copyOnPc())

        assertEquals(CopyResult.DATA_DAMAGED, service.copyToPlace())
        assertEquals("2026-12-25T09:02", state.load().lastInPlace)
        assertEquals(2, copiesIn(inPlace).size)

        state.update { it.copy(lastInPlace = "2026-12-25T10:00") }
        service.copyToPlace()
        assertEquals("2026-12-25T10:00", state.load().lastInPlace)
    }

    @Test
    fun `a leftover journal of an unfinished copy is removed with it`() {
        Files.createDirectories(onPc)
        val part = "darcy-vet-${clinicId()}-20261224-080200.db.part"
        listOf(part, "$part-journal").forEach { Files.writeString(onPc.resolve(it), "half") }
        val other = Files.writeString(onPc.resolve("other.db.part-journal"), "mine")

        service.copyOnPc()

        assertEquals(setOf(other.fileName.toString(), copiesIn(onPc).single().path.fileName.toString()), namesIn(onPc).toSet())
    }

    /** Runs [copy] until it writes to the place, saves an owner then, and lets it finish. */
    private fun saveWhilePlaceIsStuck(copy: BackupService.() -> CopyResult) {
        val reached = CountDownLatch(1)
        val release = CountDownLatch(1)
        val sticking = BackupService(config, state, clock, log, openForWriting = { file ->
            val real = Files.newOutputStream(file)
            object : OutputStream() {
                override fun write(byte: Int) = write(byteArrayOf(byte.toByte()), 0, 1)

                override fun write(bytes: ByteArray, offset: Int, length: Int) {
                    if (file.startsWith(inPlace)) {
                        reached.countDown()
                        release.await(60, TimeUnit.SECONDS)
                    }
                    real.write(bytes, offset, length)
                }

                override fun close() = real.close()
            }
        }, checkCopy = ::checkDataFile)
        var result: CopyResult? = null
        val copying = thread { result = sticking.copy() }
        try {
            assertTrue(reached.await(30, TimeUnit.SECONDS), "The place was never written to")
            saveOwner(7)
        } finally {
            release.countDown()
            copying.join(60_000)
        }
        assertEquals(CopyResult.DONE, result)
        assertEquals(listOf("OWN-7"), ownersIn(config.databasePath))
        assertEquals(emptyList(), ownersIn(copiesIn(inPlace).first().path), "The copy is from before the save")
    }

    /** As after closing and opening the app: nothing is remembered. */
    private fun restarted() = BackupService(config, LocalStateStore(tempDir.resolve("data/local-state.json")), clock, log)

    private fun choose() = assertEquals(CopyResult.DONE, service.choosePlace(usb))

    private fun newClinic() = DatabaseMigrator(DatabaseConnectionFactory(config)).migrate()

    private fun saveOwner(number: Int) =
        SqliteOwnerRepository(DatabaseConnectionFactory(config)).save(Owner("OWN-$number", "Owner $number", "081100000$number", null))

    private fun insertOwner(number: Int) =
        "INSERT INTO owners VALUES ('OWN-$number', 'Owner $number', '081100000$number', NULL, '2026-12-25', '2026-12-25')"

    private fun clinicId() = clinicIdIn(config.databasePath)

    private fun clinicIdIn(database: Path) = query(database, "SELECT value FROM app_settings WHERE key = 'clinic_id'").single()

    private fun ownersIn(database: Path) = query(database, "SELECT id FROM owners ORDER BY id")

    /** Every row of every table, as text. */
    private fun allRows(database: Path): Map<String, List<String>> =
        query(database, "SELECT name FROM sqlite_master WHERE type = 'table' ORDER BY name").associateWith { table ->
            val columns = query(database, "SELECT name FROM pragma_table_info('$table')")
            query(database, "SELECT ${columns.joinToString(" || '|' || ") { "quote($it)" }} FROM $table ORDER BY 1")
        }

    private fun query(database: Path, sql: String): List<String> =
        openReadOnly(database).use { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery(sql).use { result -> buildList { while (result.next()) add(result.getString(1)) } }
            }
        }

    private fun fakeCopy(folder: Path, clinicId: String?, takenAt: LocalDateTime): Path {
        Files.createDirectories(folder)
        val time = takenAt.format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
        return Files.writeString(folder.resolve(listOfNotNull("darcy-vet", clinicId, time).joinToString("-") + ".db"), "x")
    }

    /** A file where the folder for copies should be. */
    private fun breakPcFolder() {
        deleteFolder(onPc)
        Files.writeString(onPc, "not a folder")
    }

    private fun deleteCopies(folder: Path) = copiesIn(folder).forEach { Files.delete(it.path) }

    private fun deleteFolder(folder: Path) {
        folder.toFile().deleteRecursively()
    }

    private fun namesIn(folder: Path): List<String> =
        Files.list(folder).use { paths -> paths.toList().map { it.fileName.toString() }.sorted() }

    private class MovableClock(@Volatile var now: LocalDateTime) : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = this
        override fun instant(): Instant = now.toInstant(ZoneOffset.UTC)
    }
}
