package darcy.veterinary.repository

import darcy.veterinary.domain.model.AppSettings

interface SettingsRepository {
    fun load(): AppSettings
    fun save(settings: AppSettings)
}
