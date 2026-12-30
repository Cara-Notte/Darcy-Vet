package darcy.veterinary.sqlite

import darcy.veterinary.application.AppRuntimeFactory
import darcy.veterinary.domain.model.AppAppearance
import darcy.veterinary.domain.model.AppLanguage
import darcy.veterinary.domain.model.AppSettings
import darcy.veterinary.domain.model.ClinicDetails
import darcy.veterinary.domain.model.PaperSize
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.infrastructure.database.DatabaseConnectionFactory
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SqliteSettingsRepositoryTest {
    @TempDir
    lateinit var tempDir: Path

    private val config by lazy { DatabaseConfig(tempDir.resolve("settings.db")) }

    private fun repository() = AppRuntimeFactory.sqlite(config).settingsRepository

    @Test
    fun `an empty table loads Indonesian and light mode`() {
        assertEquals(AppSettings(AppLanguage.INDONESIAN, AppAppearance.LIGHT), repository().load())
    }

    @Test
    fun `saved settings load back after a restart`() {
        val settings = AppSettings(AppLanguage.ENGLISH, AppAppearance.DARK)

        repository().save(settings)

        assertEquals(settings, repository().load())
    }

    @Test
    fun `saving again replaces the earlier choice`() {
        val repository = repository()
        repository.save(AppSettings(AppLanguage.ENGLISH, AppAppearance.DARK))

        repository.save(AppSettings(AppLanguage.INDONESIAN, AppAppearance.LIGHT))

        assertEquals(AppSettings(), repository.load())
    }

    @Test
    fun `an unknown stored value falls back to the default for that setting only`() {
        val repository = repository()
        repository.save(AppSettings(AppLanguage.ENGLISH, AppAppearance.DARK))
        DatabaseConnectionFactory(config).openConnection().use { connection ->
            connection.createStatement().use {
                it.executeUpdate("UPDATE app_settings SET value = 'PURPLE' WHERE key = 'appearance'")
            }
        }

        assertEquals(AppSettings(AppLanguage.ENGLISH, AppAppearance.LIGHT), repository.load())
    }

    private val details = ClinicDetails("Klinik Hewan Melati", "Jl. Contoh No. 1", "0812-0000-0000", "Sampai jumpa")

    private fun execute(sql: String) = DatabaseConnectionFactory(config).openConnection().use { connection ->
        connection.createStatement().use { it.executeUpdate(sql) }
    }

    @Test
    fun `clinic details, printer and paper load back`() {
        val settings = AppSettings(clinic = details, printerName = "POS-80", paper = PaperSize.MM58)

        repository().save(settings)

        assertEquals(settings, repository().load())
    }

    @Test
    fun `clearing the printer and the closing forgets them`() {
        val repository = repository()
        repository.save(AppSettings(clinic = details, printerName = "POS-80"))

        repository.save(AppSettings(clinic = details.copy(closing = null)))

        assertNull(repository.load().printerName)
        assertNull(repository.load().clinic.closing)
    }

    @Test
    fun `a blank closing stays blank`() {
        val repository = repository()

        repository.save(AppSettings(clinic = details.copy(closing = "")))

        assertEquals("", repository.load().clinic.closing)
    }

    @Test
    fun `an unknown paper size loads the default`() {
        val repository = repository()
        repository.save(AppSettings(clinic = details, paper = PaperSize.A4))
        execute("UPDATE app_settings SET value = 'LETTER' WHERE key = 'paper'")

        assertEquals(AppSettings(clinic = details), repository.load())
    }

    @Test
    fun `a database with only the older settings loads the defaults for the rest`() {
        val repository = repository()
        execute("INSERT INTO app_settings (key, value) VALUES ('language', 'ENGLISH')")

        assertEquals(AppSettings(AppLanguage.ENGLISH), repository.load())
    }
}
