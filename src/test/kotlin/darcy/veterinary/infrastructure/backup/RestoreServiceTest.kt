package darcy.veterinary.infrastructure.backup

import darcy.veterinary.domain.model.PaperSize
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.infrastructure.database.DatabaseConnectionFactory
import darcy.veterinary.infrastructure.database.DatabaseMigrator
import darcy.veterinary.infrastructure.database.addFillerPages
import darcy.veterinary.infrastructure.database.overwriteFillerPages
import darcy.veterinary.infrastructure.diagnostics.ErrorLog
import darcy.veterinary.infrastructure.sqlite.SqlitePetRepository
import darcy.veterinary.infrastructure.sqlite.SqliteSettingsRepository
import darcy.veterinary.infrastructure.sqlite.PASSWORD_OF_COPY_KEY
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.sql.DriverManager
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir

class RestoreServiceTest {
    @TempDir
    lateinit var tempDir: Path

    private val config by lazy { DatabaseConfig(tempDir.resolve("data/darcy-vet.db"), tempDir.resolve("data/backups")) }
    private val database get() = config.databasePath
    private val onPc get() = config.backupDirectory
    private val usb by lazy { Files.createDirectories(tempDir.resolve("usb")) }
    private val inPlace get() = usb.resolve("Darcy Vet")
    private val clock = Clock.fixed(Instant.parse("2026-12-25T09:00:00Z"), ZoneOffset.UTC)
    private val state by lazy { LocalStateStore(tempDir.resolve("data/local-state.json")) }
    private val backups by lazy { BackupService(config, state, clock, null) }
    private val service by lazy { RestoreService(config, state, backups, clock, null) }

    @BeforeEach
    fun startClinic() {
        DatabaseMigrator(DatabaseConnectionFactory(config)).migrate()
    }

    @Test
    fun `every table comes back as it was in the copy`() {
        addOwner(database, 1)
        execute(
            database,
            "INSERT INTO pets (id, owner_id, name, species, created_at, updated_at) VALUES ('PET-1', 'OWN-1', 'Milo', 'Cat', 'a', 'b')",
            "INSERT INTO pet_allergies (pet_id, allergy) VALUES ('PET-1', 'Fish')",
            "UPDATE services SET price = 123456 WHERE id = 'SRV-GROOMING'"
        )
        val copy = madeCopy()
        val rows = allRows(copy)
        execute(database, "DELETE FROM pet_allergies", "UPDATE services SET price = 1", "UPDATE pets SET name = 'Other'")
        addOwner(database, 2)

        assertEquals(RestoreResult.DONE, service.restore(copy, ThisPc.KEEP))

        assertEquals(rows, allRows(database))
        assertEquals(listOf("backups", "darcy-vet.db", "local-state.json"), namesIn(config.dataDirectory))
    }

    @Test
    fun `today's data is saved as a copy first`() {
        val copy = madeCopy()
        addOwner(database, 2)
        val today = allRows(database)

        service.restore(copy, ThisPc.KEEP)

        assertTrue(copiesIn(onPc).any { allRows(it.path) == today })
        assertNull(state.load().copiedCounter, "The restored file can have the same counter by chance")
        assertTrue(backups.isDue())
    }

    @Test
    fun `when saving today's data fails nothing changes`() {
        val copy = Files.move(madeCopy(), tempDir.resolve("picked.db"))
        addOwner(database, 2)
        val today = Files.readAllBytes(database)
        onPc.toFile().deleteRecursively()
        Files.writeString(onPc, "not a folder")

        assertEquals(RestoreResult.SAVING_TODAY_FAILED, service.restore(copy, ThisPc.KEEP))

        assertContentEquals(today, Files.readAllBytes(database))
        assertEquals(listOf("backups", "darcy-vet.db", "local-state.json"), namesIn(config.dataDirectory))
    }

    @Test
    fun `with KEEP the password, code, printer and paper stay, and language, clinic details and prices come from the copy`() {
        val copy = copyWithSettings("Copy")
        saveSettings("Now", PaperSize.entries.last())
        setSetting(database, "access_code", "code now")
        execute(database, "UPDATE services SET price = 1")

        assertEquals(RestoreResult.DONE, service.restore(copy, ThisPc.KEEP))

        val settings = SqliteSettingsRepository(DatabaseConnectionFactory(config)).load()
        assertEquals("Printer Now", settings.printerName)
        assertEquals(PaperSize.entries.last(), settings.paper)
        assertEquals("Clinic Copy", settings.clinic.name)
        val stored = settingsIn(database)
        assertEquals("password Now", stored["access_password"])
        assertEquals("code now", stored["access_code"])
        assertFalse("access_only_in_copy" in stored, "An old value must not come back")
        assertEquals("ENGLISH", stored["language"])
        assertEquals(emptyList(), query(database, "SELECT id FROM services WHERE price = 1"))
    }

    @Test
    fun `with KEEP a PC without a printer stays without one`() {
        val copy = copyWithSettings("Copy")
        execute(database, "DELETE FROM app_settings WHERE key IN ('printer_name', 'paper') OR key LIKE 'access%'")

        service.restore(copy, ThisPc.KEEP)

        assertEquals(emptyList(), settingsIn(database).keys.filter(::isThisPcKey))
    }

    @Test
    fun `with FROM_COPY the copy's own values apply, and with CLEAR there is no password and no printer`() {
        val copy = copyWithSettings("Copy")
        val before = settingsIn(copy)
        saveSettings("Now", PaperSize.entries.last())

        assertEquals(RestoreResult.DONE, service.restore(copy, ThisPc.FROM_COPY))
        assertEquals(before + passwordOfTheCopy, settingsIn(database))

        assertEquals(RestoreResult.DONE, service.restore(copy, ThisPc.CLEAR))
        assertEquals(before.filterKeys { !isThisPcKey(it) }, settingsIn(database))
    }

    @Test
    fun `only the printer, the paper and what starts with access_ belong to this PC`() {
        assertTrue(listOf("printer_name", "paper", "access_password").all(::isThisPcKey))
        assertFalse(listOf("clinic_id", "language", "appearance", "clinic_name", "accessXother").any(::isThisPcKey))
    }

    @Test
    fun `with KEEP and a damaged database whose settings can be read, this PC's values stay`() {
        val copy = copyWithSettings("Copy")
        saveSettings("Now", PaperSize.entries.last())
        addFillerPages(database)
        overwriteFillerPages(database)

        assertEquals(RestoreResult.DONE, service.restore(copy, ThisPc.KEEP))

        assertEquals("password Now", settingsIn(database)["access_password"])
    }

    @Test
    fun `with KEEP and a damaged database whose settings can't be read, the copy's values apply`() {
        val copy = copyWithSettings("Copy")
        Files.writeString(database, "this is not a database, just some text that SQLite cannot read")

        assertEquals(RestoreResult.DONE, service.restore(copy, ThisPc.KEEP))

        assertEquals(settingsIn(copy) + passwordOfTheCopy, settingsIn(database))
    }

    @Test
    fun `a password that isn't the copy's, or none at all, is not marked as the copy's`() {
        val copy = copyWithSettings("Copy")
        service.restore(copy, ThisPc.KEEP)
        assertFalse(PASSWORD_OF_COPY_KEY in settingsIn(database))

        execute(database, "DELETE FROM app_settings WHERE key = 'access_password'")
        val without = madeCopy()
        service.restore(without, ThisPc.FROM_COPY)
        assertFalse(PASSWORD_OF_COPY_KEY in settingsIn(database))
        assertEquals(listOf(true, false), listOf(copy, without).map { service.describe(it)?.hasPassword })
    }

    @Test
    fun `a missing or empty data file is replaced without a copy of it`() {
        addOwner(database, 1)
        val copy = Files.move(madeCopy(), tempDir.resolve("picked.db"))
        Files.delete(database)

        assertEquals(RestoreResult.DONE, service.restore(copy, ThisPc.CLEAR))
        assertEquals(listOf("OWN-1"), ownersIn(database))

        Files.write(database, ByteArray(0))
        assertEquals(RestoreResult.DONE, service.restore(copy, ThisPc.CLEAR))
        assertEquals(listOf("OWN-1"), ownersIn(database))
        assertEquals(emptyList(), copiesIn(onPc))
        assertEquals(listOf("backups", "darcy-vet.db", "local-state.json"), namesIn(config.dataDirectory))
    }

    @Test
    fun `a picked folder shows its copies, and so does the folder above Darcy Vet`() {
        addOwner(database, 1)
        backups.choosePlace(usb)
        state.update { it.copy(place = null) }
        assertEquals(emptyList(), service.copies())

        listOf(usb, inPlace).forEach { folder ->
            val copy = service.copies(folder).single()
            assertEquals(inPlace, copy.path.parent)
            assertEquals(LocalDateTime.of(2026, 12, 25, 9, 0), copy.takenAt)
            assertEquals(1, copy.owners)
            assertEquals(0, copy.pets)
            assertTrue(copy.inPlace)
            assertFalse(copy.onPc)
        }
    }

    @Test
    fun `a copy from migration 2 is updated and gets this clinic's ID`() {
        val copy = onPc.resolve("darcy-vet-20261201-080000.db")
        versionTwo(copy)
        val before = Files.readAllBytes(copy)
        val clinicId = settingsIn(database).getValue("clinic_id")
        setSetting(database, "access_password", "now")
        assertEquals(copy, service.copies().single().path)

        assertEquals(RestoreResult.DONE, service.restore(copy, ThisPc.KEEP))

        assertEquals(listOf("OWN-5"), ownersIn(database))
        assertEquals(clinicId, settingsIn(database)["clinic_id"])
        assertEquals("now", settingsIn(database)["access_password"])
        assertFalse(DatabaseMigrator(DatabaseConnectionFactory(config)).hasPendingMigrations())
        assertContentEquals(before, Files.readAllBytes(copy))
        assertFalse(namesIn(onPc).any { it.startsWith("darcy-vet-20261225") }, "The update makes no copy of its own")
    }

    @Test
    fun `a copy from migration 6 can be restored`() {
        val copy = onPc.resolve("darcy-vet-20261201-080000.db")
        val factory = DatabaseConnectionFactory(config.copy(databasePath = copy))
        DatabaseMigrator(factory, DatabaseMigrator.MIGRATIONS.filter { it.version <= 6 }).migrate()
        addOwner(copy, 5)
        execute(
            copy,
            "INSERT INTO pets (id, owner_id, name, species, created_at, updated_at) " +
                "VALUES ('PET-5', 'OWN-5', 'Momo', 'Hamster', 'c', 'u')"
        )

        assertEquals(RestoreResult.DONE, service.restore(copy, ThisPc.KEEP))

        assertEquals(listOf("OWN-5"), ownersIn(database))
        assertEquals("HAMSTER", SqlitePetRepository(DatabaseConnectionFactory(config)).findById("PET-5")?.species)
        assertFalse(DatabaseMigrator(DatabaseConnectionFactory(config)).hasPendingMigrations())
    }

    @Test
    fun `a copy without a clinic ID gets a new one when this clinic's can't be read, and one with an ID keeps it`() {
        val old = tempDir.resolve("old.db")
        versionTwo(old)
        val clinicId = settingsIn(database).getValue("clinic_id")
        Files.writeString(database, "this is not a database, just some text that SQLite cannot read")

        assertEquals(RestoreResult.DONE, service.restore(old, ThisPc.KEEP))
        val made = settingsIn(database).getValue("clinic_id")
        assertTrue(CLINIC_ID.matches(made))
        assertNotEquals(clinicId, made)

        val other = otherClinic("other.db")
        assertEquals(RestoreResult.DONE, service.restore(other, ThisPc.KEEP))
        assertEquals(settingsIn(other)["clinic_id"], settingsIn(database)["clinic_id"])
    }

    @Test
    fun `a newer copy gives COPY_NEWER, and a damaged one COPY_DAMAGED, with nothing changed`() {
        val newer = madeCopy()
        execute(newer, "INSERT INTO schema_migrations VALUES (999, 'later', '2026-12-25T00:00:00Z')")
        val damaged = Files.copy(database, tempDir.resolve("damaged.db"))
        addFillerPages(damaged)
        overwriteFillerPages(damaged)
        val empty = Files.createFile(tempDir.resolve("empty.db"))
        val text = Files.writeString(tempDir.resolve("text.db"), "this is not a database, just some text")
        val otherProgram = tempDir.resolve("other-program.db")
        execute(otherProgram, "CREATE TABLE songs (id TEXT)")
        val today = Files.readAllBytes(database)
        val names = namesIn(config.dataDirectory) + namesIn(onPc)

        assertEquals(RestoreResult.COPY_NEWER, service.restore(newer, ThisPc.KEEP))
        listOf(damaged, empty, text, otherProgram).forEach { copy ->
            assertEquals(RestoreResult.COPY_DAMAGED, service.restore(copy, ThisPc.KEEP), copy.toString())
            assertNull(service.describe(copy), copy.toString())
        }

        assertContentEquals(today, Files.readAllBytes(database))
        assertEquals(names, namesIn(config.dataDirectory) + namesIn(onPc))
        assertNotNull(service.describe(newer), "So that restoring it can say to update first")
    }

    @Test
    fun `a copy that is gone gives FAILED with nothing changed`() {
        val today = Files.readAllBytes(database)

        assertEquals(RestoreResult.FAILED, service.restore(tempDir.resolve("gone.db"), ThisPc.KEEP))

        assertFailsWith<IOException>("Gone isn't damaged") { service.describe(tempDir.resolve("gone.db")) }
        assertContentEquals(today, Files.readAllBytes(database))
        assertEquals(listOf("darcy-vet.db"), namesIn(config.dataDirectory))
    }

    @Test
    fun `a restore that failed or met a damaged copy is noted, without the file's name`() {
        val log = ErrorLog(tempDir.resolve("logs"), clock)
        val noting = RestoreService(config, state, backups, clock, log)

        noting.restore(tempDir.resolve("Nadia.db"), ThisPc.KEEP)
        assertEquals(1, "during restore".toRegex().findAll(log.notes()).count())

        noting.restore(Files.writeString(tempDir.resolve("Nadia.db"), "this is not a database"), ThisPc.KEEP)
        assertEquals(2, "during restore".toRegex().findAll(log.notes()).count())
        assertFalse("Nadia" in log.notes())
    }

    @Test
    fun `a database with an unfinished change beside it is refused and left as it is`() {
        val copy = Files.copy(database, tempDir.resolve("picked.db"))
        val journal = Files.writeString(tempDir.resolve("picked.db-journal"), "a change that was cut off")
        val before = Files.readAllBytes(copy)

        assertEquals(RestoreResult.COPY_DAMAGED, service.restore(copy, ThisPc.KEEP))
        assertNull(service.describe(copy))

        assertContentEquals(before, Files.readAllBytes(copy))
        assertEquals("a change that was cut off", Files.readString(journal))
    }

    @Test
    fun `a database that keeps changes in a second file is refused, and none is made beside it`() {
        val copy = Files.copy(database, tempDir.resolve("picked.db"))
        execute(copy, "PRAGMA journal_mode = WAL")
        val names = namesIn(tempDir)

        assertEquals(RestoreResult.COPY_DAMAGED, service.restore(copy, ThisPc.KEEP))
        assertNull(service.describe(copy))

        assertEquals(names, namesIn(tempDir))
    }

    @Test
    fun `a damaged database is moved aside and kept`() {
        addOwner(database, 1)
        val copy = madeCopy()
        addFillerPages(database)
        overwriteFillerPages(database)
        val damaged = Files.readAllBytes(database)

        assertEquals(RestoreResult.DONE, service.restore(copy, ThisPc.KEEP))

        assertEquals(allRows(copy), allRows(database))
        assertContentEquals(damaged, Files.readAllBytes(config.dataDirectory.resolve("darcy-vet-damaged-20261225-090000.db")))
        assertEquals(1, copiesIn(onPc).size, "Damaged data is no copy")
    }

    @Test
    fun `a database in use gives FAILED with nothing changed`() {
        val copy = madeCopy()
        addOwner(database, 2)
        DriverManager.getConnection("jdbc:sqlite:$database").use { other ->
            other.createStatement().use { it.execute("BEGIN EXCLUSIVE") }

            assertEquals(RestoreResult.FAILED, service.restore(copy, ThisPc.KEEP))
        }

        assertEquals(listOf("OWN-2"), ownersIn(database))
        assertEquals(1, copiesIn(onPc).size)
    }

    @Test
    @EnabledOnOs(OS.WINDOWS) // Elsewhere an open file can be renamed.
    fun `a database another program holds open gives FAILED, also after the next start`() {
        val copy = madeCopy()
        addOwner(database, 2)
        RandomAccessFile(database.toFile(), "r").use {
            assertEquals(RestoreResult.FAILED, service.restore(copy, ThisPc.KEEP))
        }

        finishPendingRestore(config, clock)

        assertEquals(listOf("OWN-2"), ownersIn(database))
        assertEquals(listOf("backups", "darcy-vet.db", "local-state.json"), namesIn(config.dataDirectory))
    }

    @Test
    fun `the copy itself is never changed, also one marked read-only`() {
        val copy = Files.move(madeCopy(), Files.createDirectories(usb).resolve("picked.db"))
        copy.toFile().setReadOnly()
        val before = Files.readAllBytes(copy)
        val time = Files.getLastModifiedTime(copy)

        service.describe(copy)
        assertEquals(RestoreResult.DONE, service.restore(copy, ThisPc.CLEAR))

        assertContentEquals(before, Files.readAllBytes(copy))
        assertEquals(time, Files.getLastModifiedTime(copy))
        assertEquals(listOf("picked.db"), namesIn(usb))
        addOwner(database, 3)
        copy.toFile().setWritable(true)
    }

    @Test
    fun `the same copy in both places is one line`() {
        addOwner(database, 1)
        backups.copyOnPc()
        backups.choosePlace(usb)

        val copy = service.copies(usb).single()

        assertEquals(onPc, copy.path.parent)
        assertTrue(copy.onPc)
        assertTrue(copy.inPlace)
    }

    @Test
    fun `the PC, the second place and a folder can be asked for on their own, and make the same list together`() {
        addOwner(database, 1)
        val copy = madeCopy()
        assertEquals(CopyResult.DONE, backups.choosePlace(usb))
        val stick = Files.createDirectories(tempDir.resolve("stick"))
        Files.copy(copy, stick.resolve("darcy-vet-20261224-070000.db"))

        val onPc = service.onPc().read().single()
        val inPlace = service.inPlace().read().single()
        val inFolder = service.inFolder(stick).read().single()

        assertTrue(onPc.onPc && !onPc.inPlace && !inPlace.onPc && inPlace.inPlace && inFolder.inPlace)
        assertEquals(service.copies(stick), asOneList(listOf(inFolder), listOf(onPc), listOf(inPlace)))
        assertEquals(listOf(true, false), service.copies(stick).map { it.onPc && it.inPlace })
        Files.delete(copy)
        assertEquals(emptyList(), service.onPc().read())
        assertEquals(1, service.inPlace().read().size)
    }

    @Test
    fun `an empty clinic's copy holds no records`() {
        val empty = madeCopy()
        assertFalse(service.hasRecordsOnPc())
        addOwner(database, 1)
        Files.copy(database, empty.resolveSibling("darcy-vet-20261224-070000.db"))
        assertTrue(service.hasRecordsOnPc())
    }

    @Test
    fun `copies of the same name are told apart by what is in them, and a spoiled one is left out`() {
        addOwner(database, 1)
        backups.copyOnPc()
        backups.choosePlace(usb)
        val name = namesIn(inPlace).single()
        addOwner(inPlace.resolve(name), 2)

        val lines = service.copies()
        assertEquals(setOf(onPc to 1, inPlace to 2), lines.map { it.path.parent to it.owners }.toSet())
        assertTrue(lines.none { it.onPc && it.inPlace })

        Files.writeString(onPc.resolve(name), "spoiled")
        assertEquals(inPlace, service.copies().single().path.parent)
    }

    @Test
    fun `the list is newest first, without half a copy from before an update`() {
        addOwner(database, 1)
        val yesterday = onPc.resolve("darcy-vet-20261224-080000.db")
        versionTwo(yesterday)
        val half = onPc.resolve("darcy-vet-20261223-080000.db")
        Files.copy(yesterday, half)
        RandomAccessFile(half.toFile(), "rw").use { it.setLength(it.length() / 2) }
        backups.copyOnPc()

        assertEquals(
            listOf(LocalDateTime.of(2026, 12, 25, 9, 0), LocalDateTime.of(2026, 12, 24, 8, 0)),
            service.copies().map { it.takenAt }
        )
    }

    @Test
    fun `in a folder a clinic with records sees only its own copies and those from before an update, on the PC all`() {
        val empty = madeCopy()
        val before = onPc.resolve("darcy-vet-20261201-080000.db")
        versionTwo(before)
        val other = otherClinic("other.db").let { file ->
            addOwner(file, 1)
            Files.move(file, onPc.resolve(copyName(settingsIn(file).getValue("clinic_id"), LocalDateTime.of(2026, 12, 2, 8, 0), 1)))
        }
        val all = listOf(empty, other, before)
        all.forEach { Files.copy(it, usb.resolve(it.fileName)) }
        fun onPc() = service.onPc().read().map { it.path }
        fun inFolder() = service.inFolder(usb).read().map { all[all.map(Path::getFileName).indexOf(it.path.fileName)] }

        assertEquals(listOf(other, before), onPc(), "Without records, an empty copy is nothing to bring back")
        assertEquals(listOf(other, before), inFolder())

        addOwner(database, 1)
        assertEquals(all, onPc())
        assertEquals(listOf(empty, before), inFolder())

        Files.writeString(database, "this is not a database, just some text that SQLite cannot read")
        assertEquals(all, onPc())
        assertEquals(all, inFolder())
    }

    @Test
    fun `while records may be hidden by damage, empty copies stay in the list`() {
        madeCopy()
        assertEquals(emptyList(), service.copies())
        addFillerPages(database)
        overwriteFillerPages(database)

        assertEquals(1, service.copies().size)
    }

    @Test
    fun `a picked file says when it was made and what is in it`() {
        addOwner(database, 1)
        val copy = madeCopy()
        val named = assertNotNull(service.describe(copy))
        assertEquals(RestorableCopy(copy, LocalDateTime.of(2026, 12, 25, 9, 0), 1, 0, onPc = true, inPlace = false, hasPassword = false, "x"), named?.copy(digest = "x"))

        val renamed = Files.copy(copy, tempDir.resolve("from my friend.db"))
        Files.setLastModifiedTime(renamed, FileTime.from(Instant.parse("2026-12-03T04:05:06.700Z")))
        assertEquals(LocalDateTime.of(2026, 12, 3, 4, 5, 6), service.describe(renamed)?.takenAt)
    }

    @Test
    fun `a file that belongs to a restore can't be picked`() {
        val ready = Files.copy(database, config.dataDirectory.resolve("darcy-vet.db.ready"))

        assertEquals(RestoreResult.FAILED, service.restore(ready, ThisPc.KEEP))

        assertTrue(Files.exists(ready))
    }

    /** What marks the password of a copy that was made at 9.00. */
    private val passwordOfTheCopy = PASSWORD_OF_COPY_KEY to "2026-12-25T09:00"

    private fun madeCopy(): Path {
        assertEquals(CopyResult.DONE, backups.copyOnPc())
        return copiesIn(onPc).first().path
    }

    /** A copy with its own password, printer, language and clinic name. */
    private fun copyWithSettings(name: String): Path {
        saveSettings(name, PaperSize.entries.first())
        setSetting(database, "access_only_in_copy", "x")
        setSetting(database, "language", "ENGLISH")
        val copy = madeCopy()
        execute(database, "DELETE FROM app_settings WHERE key = 'access_only_in_copy'")
        setSetting(database, "language", "INDONESIAN")
        return copy
    }

    private fun saveSettings(name: String, paper: PaperSize) {
        val settings = SqliteSettingsRepository(DatabaseConnectionFactory(config))
        val present = settings.load()
        settings.save(
            present.copy(clinic = present.clinic.copy(name = "Clinic $name"), printerName = "Printer $name", paper = paper)
        )
        setSetting(database, "access_password", "password $name")
    }

    private fun versionTwo(file: Path) {
        val factory = DatabaseConnectionFactory(config.copy(databasePath = file))
        DatabaseMigrator(factory, DatabaseMigrator.MIGRATIONS.filter { it.version <= 2 }).migrate()
        addOwner(file, 5)
    }

    private fun otherClinic(name: String): Path = tempDir.resolve(name).also {
        DatabaseMigrator(DatabaseConnectionFactory(config.copy(databasePath = it))).migrate()
    }
}
