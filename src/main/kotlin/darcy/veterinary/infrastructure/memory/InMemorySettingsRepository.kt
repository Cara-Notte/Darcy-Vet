package darcy.veterinary.infrastructure.memory

import darcy.veterinary.domain.model.AppSettings
import darcy.veterinary.repository.SettingsRepository

class InMemorySettingsRepository : SettingsRepository {
    private var settings = AppSettings()

    override fun load(): AppSettings = settings

    override fun save(settings: AppSettings) {
        this.settings = settings
    }
}
