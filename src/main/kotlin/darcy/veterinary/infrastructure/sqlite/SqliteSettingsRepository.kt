package darcy.veterinary.infrastructure.sqlite

import darcy.veterinary.domain.model.AppAppearance
import darcy.veterinary.domain.model.AppLanguage
import darcy.veterinary.domain.model.AppSettings
import darcy.veterinary.domain.model.ClinicDetails
import darcy.veterinary.domain.model.PaperSize
import darcy.veterinary.infrastructure.database.DatabaseConnectionFactory
import darcy.veterinary.repository.SettingsRepository
import java.sql.SQLException

class SqliteSettingsRepository(
    private val connectionFactory: DatabaseConnectionFactory
) : SettingsRepository {
    override fun load(): AppSettings {
        val stored = connectionFactory.openConnection().use { connection ->
            connection.prepareStatement(FIND_ALL_SQL).use { statement ->
                statement.executeQuery().use { result ->
                    buildMap {
                        while (result.next()) {
                            put(result.getString("key"), result.getString("value"))
                        }
                    }
                }
            }
        }
        val defaults = AppSettings()

        return AppSettings(
            language = AppLanguage.entries.firstOrNull { it.name == stored[LANGUAGE_KEY] } ?: defaults.language,
            appearance = AppAppearance.entries.firstOrNull { it.name == stored[APPEARANCE_KEY] } ?: defaults.appearance,
            clinic = ClinicDetails(
                name = stored[CLINIC_NAME_KEY] ?: defaults.clinic.name,
                address = stored[CLINIC_ADDRESS_KEY] ?: defaults.clinic.address,
                phone = stored[CLINIC_PHONE_KEY] ?: defaults.clinic.phone,
                closing = stored[CLINIC_CLOSING_KEY]
            ),
            printerName = stored[PRINTER_KEY],
            paper = PaperSize.entries.firstOrNull { it.name == stored[PAPER_KEY] } ?: defaults.paper
        )
    }

    override fun save(settings: AppSettings) {
        val values = mapOf(
            LANGUAGE_KEY to settings.language.name,
            APPEARANCE_KEY to settings.appearance.name,
            CLINIC_NAME_KEY to settings.clinic.name,
            CLINIC_ADDRESS_KEY to settings.clinic.address,
            CLINIC_PHONE_KEY to settings.clinic.phone,
            CLINIC_CLOSING_KEY to settings.clinic.closing,
            PRINTER_KEY to settings.printerName,
            PAPER_KEY to settings.paper.name
        )

        try {
            connectionFactory.openConnection().use { connection ->
                // One transaction, so every setting is stored or none is.
                connection.autoCommit = false
                connection.prepareStatement(SAVE_SQL).use { statement ->
                    values.forEach { (key, value) ->
                        if (value == null) return@forEach
                        statement.setString(1, key)
                        statement.setString(2, value)
                        statement.executeUpdate()
                    }
                }
                // A setting without a value has no row.
                connection.prepareStatement(DELETE_SQL).use { statement ->
                    values.filterValues { it == null }.keys.forEach { key ->
                        statement.setString(1, key)
                        statement.executeUpdate()
                    }
                }
                connection.commit()
            }
        } catch (error: SQLException) {
            throw IllegalStateException("Failed to save settings.", error)
        }
    }

    private companion object {
        private const val LANGUAGE_KEY = "language"
        private const val APPEARANCE_KEY = "appearance"
        private const val CLINIC_NAME_KEY = "clinic_name"
        private const val CLINIC_ADDRESS_KEY = "clinic_address"
        private const val CLINIC_PHONE_KEY = "clinic_phone"
        private const val CLINIC_CLOSING_KEY = "clinic_closing"
        private const val PRINTER_KEY = "printer_name"
        private const val PAPER_KEY = "paper"

        private const val FIND_ALL_SQL = """
            SELECT key, value
            FROM app_settings
        """

        private const val DELETE_SQL = "DELETE FROM app_settings WHERE key = ?"

        private const val SAVE_SQL = """
            INSERT INTO app_settings (key, value)
            VALUES (?, ?)
            ON CONFLICT(key) DO UPDATE SET value = excluded.value
        """
    }
}
