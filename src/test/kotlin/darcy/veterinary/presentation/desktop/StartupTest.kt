package darcy.veterinary.presentation.desktop

import darcy.veterinary.infrastructure.backup.addOwner
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.infrastructure.database.DatabaseConnectionFactory
import darcy.veterinary.infrastructure.database.DatabaseMigrator
import darcy.veterinary.infrastructure.database.DatabaseUpgradeException
import darcy.veterinary.infrastructure.database.addFillerPages
import darcy.veterinary.infrastructure.database.overwriteFillerPages
import darcy.veterinary.infrastructure.sqlite.SqliteSettingsRepository
import darcy.veterinary.presentation.desktop.access.RestoreOffer
import darcy.veterinary.presentation.desktop.shell.Screen
import darcy.veterinary.presentation.desktop.shell.StartupFailureText
import darcy.veterinary.presentation.desktop.shell.startupFailureText
import darcy.veterinary.presentation.desktop.text.EnglishStrings
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.print.FakeReceiptPrinter
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir

class StartupTest {
    @TempDir
    lateinit var tempDir: Path

    private val config by lazy {
        DatabaseConfig(databasePath = tempDir.resolve("darcy-vet.db"), backupDirectory = tempDir.resolve("backups"))
    }

    private fun start(): Startup = startDesktop(config, printer = FakeReceiptPrinter())

    @Test
    fun `a new clinic starts on today`() {
        val startup = assertIs<Startup.Ready>(startDesktop(config, printer = FakeReceiptPrinter()))

        assertEquals(Screen.Today, startup.runtime.shell.screen)
    }

    @Test
    fun `a failed upgrade reports where the copy is`() {
        DatabaseMigrator(DatabaseConnectionFactory(config), DatabaseMigrator.MIGRATIONS.filter { it.version <= 2 })
            .migrate()
        // The next upgrade step adds this column itself, so it now fails.
        DatabaseConnectionFactory(config).openConnection().use { connection ->
            connection.createStatement().use { it.execute("ALTER TABLE appointments ADD COLUMN closed_at TEXT") }
        }

        val failed = assertIs<Startup.Failed>(startDesktop(config, printer = FakeReceiptPrinter()))

        assertTrue(failed.upgradeFailed)
        val copy = assertNotNull(failed.backupPath)
        assertTrue(copy.isAbsolute, "A person has to be able to find the copy")
        assertTrue(Files.exists(copy))
    }

    @Test
    fun `unreadable text gives Damaged and the file is unchanged`() {
        Files.writeString(config.databasePath, "this is not a database, just some text that SQLite cannot read")
        val before = Files.readAllBytes(config.databasePath)

        assertIs<Startup.Damaged>(start())

        assertContentEquals(before, Files.readAllBytes(config.databasePath))
        assertTrue(Files.notExists(config.backupDirectory))
    }

    @Test
    fun `a newer database gives NewerData and the file is unchanged`() {
        start()
        DatabaseConnectionFactory(config).openConnection().use { connection ->
            connection.createStatement().use {
                it.execute("INSERT INTO schema_migrations VALUES (999, 'later', '2026-12-25T00:00:00Z')")
            }
        }
        val before = Files.readAllBytes(config.databasePath)

        assertEquals(Startup.NewerData, start())

        assertContentEquals(before, Files.readAllBytes(config.databasePath))
    }

    @Test
    fun `a damaged database that still opens gives Ready with dataDamaged`() {
        start()
        addFillerPages(config.databasePath)
        overwriteFillerPages(config.databasePath)

        val ready = assertIs<Startup.Ready>(start())

        assertTrue(ready.dataDamaged)
        assertFalse(ready.dataMissing)
    }

    @Test
    fun `a damaged database that needs an update gives Damaged and isn't updated`() {
        DatabaseMigrator(DatabaseConnectionFactory(config), DatabaseMigrator.MIGRATIONS.filter { it.version <= 2 })
            .migrate()
        addFillerPages(config.databasePath)
        overwriteFillerPages(config.databasePath)
        val before = Files.readAllBytes(config.databasePath)

        assertIs<Startup.Damaged>(start())

        assertContentEquals(before, Files.readAllBytes(config.databasePath))
        assertTrue(Files.notExists(config.backupDirectory))
    }

    @Test
    fun `dataMissing is true only when there is no data file and a copy that would be listed has records`() {
        assertFalse(assertIs<Startup.Ready>(start()).dataMissing, "A new clinic has no copies")
        Files.createDirectories(config.backupDirectory)
        Files.writeString(config.backupDirectory.resolve("darcy-vet-20261223-090000.db"), "not a whole copy")
        Files.move(config.databasePath, config.backupDirectory.resolve("darcy-vet-20261222-090000.db"))
        assertFalse(assertIs<Startup.Ready>(start()).dataMissing, "The only whole copy is empty")

        addOwner(config.databasePath, 1)
        Files.copy(config.databasePath, config.backupDirectory.resolve("darcy-vet-20261224-090000.db"))
        assertFalse(assertIs<Startup.Ready>(start()).dataMissing, "The data file is there")

        Files.delete(config.databasePath)
        val ready = assertIs<Startup.Ready>(start())
        assertTrue(ready.dataMissing)
        assertFalse(ready.dataDamaged)
    }

    @Test
    fun `a data file of 0 bytes is missing, and is not kept as a copy`() {
        start()
        addOwner(config.databasePath, 1)
        Files.createDirectories(config.backupDirectory)
        val copy = Files.move(config.databasePath, config.backupDirectory.resolve("darcy-vet-20261224-090000.db"))
        Files.createFile(config.databasePath)

        assertTrue(assertIs<Startup.Ready>(start()).dataMissing)

        assertEquals(listOf(copy), Files.list(config.backupDirectory).use { it.toList() })
    }

    @Test
    fun `the restore is offered while there are no records, and first when a copy on the PC has some`() {
        fun offer() = assertIs<Startup.Ready>(start()).runtime.access.restoreOffer
        assertEquals(RestoreOffer.OFFERED, offer())

        // The copy an empty clinic makes of itself is nothing to bring back.
        Files.createDirectories(config.backupDirectory)
        Files.copy(config.databasePath, config.backupDirectory.resolve("darcy-vet-20261224-090000.db"))
        assertEquals(RestoreOffer.OFFERED, offer())

        addOwner(config.databasePath, 1)
        assertEquals(RestoreOffer.NONE, offer())

        Files.copy(config.databasePath, config.backupDirectory.resolve("darcy-vet-20261225-090000.db"))
        Files.delete(config.databasePath)
        repeat(3) { assertEquals(RestoreOffer.DATA_MISSING, offer(), "At start ${it + 1}") }
    }

    @Test
    fun `a database that is locked gives Failed, not Damaged`() {
        start()

        DatabaseConnectionFactory(config).openConnection().use { other ->
            other.createStatement().use { it.execute("BEGIN EXCLUSIVE") }

            assertIs<Startup.Failed>(start())
        }
    }

    @Test
    fun `any other startup error is reported too`() {
        // Up to date, so the upgrade passes, but the settings can't be read afterwards.
        startDesktop(config, printer = FakeReceiptPrinter())
        DatabaseConnectionFactory(config).openConnection().use { connection ->
            connection.createStatement().use { it.execute("DROP TABLE app_settings") }
        }

        val failed = assertIs<Startup.Failed>(startDesktop(config, printer = FakeReceiptPrinter()))

        assertFalse(failed.upgradeFailed)
        assertNull(failed.backupPath)
    }

    @Test
    fun `a restore that was cut off is finished before the data is opened`() {
        start()
        saveSetting("old")
        val ready = Files.copy(config.databasePath, tempDir.resolve("darcy-vet.db.ready"))
        saveSetting("new")
        Files.move(config.databasePath, tempDir.resolve("darcy-vet.db.replaced"))

        val startup = assertIs<Startup.Ready>(start())

        assertFalse(startup.dataMissing)
        assertEquals("old", startup.runtime.settings.settings.clinic.name)
        assertTrue(Files.notExists(ready))
    }

    @Test
    @EnabledOnOs(OS.WINDOWS) // Elsewhere an open file can be renamed.
    fun `a restore that can't be finished gives Failed, and the next start opens the old data`() {
        start()
        val before = Files.readAllBytes(config.databasePath)
        val ready = Files.copy(config.databasePath, tempDir.resolve("darcy-vet.db.ready"))
        Files.move(config.databasePath, tempDir.resolve("darcy-vet.db.replaced"))

        RandomAccessFile(ready.toFile(), "r").use { assertIs<Startup.Failed>(start()) }

        assertContentEquals(before, Files.readAllBytes(config.databasePath))
        assertIs<Startup.Ready>(start())
        assertTrue(Files.notExists(ready))
    }

    @Test
    @EnabledOnOs(OS.WINDOWS) // Elsewhere an open file can be deleted.
    fun `the app starts with the present data while what a failed restore left can't be deleted`() {
        start()
        val ready = Files.copy(config.databasePath, tempDir.resolve("darcy-vet.db.ready"))
        saveSetting("new work")

        RandomAccessFile(ready.toFile(), "r").use {
            assertEquals("new work", assertIs<Startup.Ready>(start()).runtime.settings.settings.clinic.name)
            assertTrue(Files.exists(ready))
        }

        assertEquals("new work", assertIs<Startup.Ready>(start()).runtime.settings.settings.clinic.name)
        assertTrue(Files.notExists(ready))
    }

    private fun saveSetting(clinicName: String) {
        val settings = SqliteSettingsRepository(DatabaseConnectionFactory(config))
        settings.save(settings.load().let { it.copy(clinic = it.clinic.copy(name = clinicName)) })
    }

    private val failedUpgrade = Startup.Failed(null, DatabaseUpgradeException(null, IllegalStateException()))

    @Test
    fun `a failed upgrade says the data is unchanged and where the copy is`() {
        val copy = tempDir.resolve("copy.db")

        assertEquals(
            StartupFailureText(
                "Data tidak dapat diperbarui",
                listOf(
                    "Data asli Anda tidak berubah.",
                    "Salinan data ada di:",
                    copy.toString(),
                    "Tekan \"Coba lagi\". Jika masih gagal, minta bantuan."
                )
            ),
            startupFailureText(IndonesianStrings, Startup.Failed(copy, failedUpgrade.error))
        )
        assertEquals(
            StartupFailureText(
                "The data could not be updated",
                listOf(
                    "Your original data is unchanged.",
                    "Press \"Try again\". If it still fails, ask for help."
                )
            ),
            startupFailureText(EnglishStrings, failedUpgrade)
        )
    }

    @Test
    fun `any other error only says the app could not be opened and what to do`() {
        val other = Startup.Failed(null, IllegalStateException())

        assertEquals(
            StartupFailureText(
                "Aplikasi tidak bisa dibuka",
                listOf("Tekan \"Coba lagi\". Jika masih gagal, minta bantuan.")
            ),
            startupFailureText(IndonesianStrings, other)
        )
        assertEquals(
            StartupFailureText(
                "The app could not be opened",
                listOf("Press \"Try again\". If it still fails, ask for help.")
            ),
            startupFailureText(EnglishStrings, other)
        )
    }

    @Test
    fun `each other reason for not starting has its own words`() {
        assertEquals(
            StartupFailureText(
                "Aplikasi ini sudah terbuka",
                listOf("Pakai jendela yang sudah terbuka. Jendela ini boleh ditutup.")
            ),
            startupFailureText(IndonesianStrings, Startup.AlreadyOpen)
        )
        assertEquals(
            StartupFailureText(
                "Perbarui aplikasi ini dulu",
                listOf(
                    "Data ini dari versi aplikasi yang lebih baru. Data tidak diubah.",
                    "Pasang versi terbaru aplikasi ini, lalu buka lagi. Jika bingung, minta bantuan."
                )
            ),
            startupFailureText(IndonesianStrings, Startup.NewerData)
        )
        assertEquals(
            StartupFailureText(
                "Data rusak dan tidak bisa dibuka",
                listOf(
                    "File data tidak dihapus.",
                    "Pilih cadangan di bawah. Jangan hapus file apa pun. Jika bingung, minta bantuan."
                )
            ),
            startupFailureText(IndonesianStrings, Startup.Damaged(null))
        )
        assertEquals("This app is already open", startupFailureText(EnglishStrings, Startup.AlreadyOpen).title)
        assertEquals("Update this app first", startupFailureText(EnglishStrings, Startup.NewerData).title)
        assertEquals(
            "The data is damaged and can't be opened",
            startupFailureText(EnglishStrings, Startup.Damaged(null)).title
        )
    }
}
