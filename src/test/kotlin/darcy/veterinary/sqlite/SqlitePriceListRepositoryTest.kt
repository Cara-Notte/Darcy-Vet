package darcy.veterinary.sqlite

import darcy.veterinary.application.AppRuntimeFactory
import darcy.veterinary.domain.model.AppAppearance
import darcy.veterinary.domain.model.AppLanguage
import darcy.veterinary.domain.model.AppSettings
import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.PricedService
import darcy.veterinary.domain.model.ServiceName
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.infrastructure.database.DatabaseConnectionFactory
import darcy.veterinary.infrastructure.sqlite.SqlitePriceListRepository
import java.nio.file.Path
import kotlin.test.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class SqlitePriceListRepositoryTest {
    @TempDir
    lateinit var tempDir: Path

    private val config by lazy { DatabaseConfig(tempDir.resolve("prices.db"), tempDir.resolve("backups")) }

    private fun runtime() = AppRuntimeFactory.sqlite(config)

    private fun repository() = SqlitePriceListRepository(DatabaseConnectionFactory(config))

    @Test
    fun `a new database starts with the five services in rupiah`() {
        val priceList = runtime().priceListService

        assertEquals(
            listOf(
                PricedService("SRV-CONSULTATION", ServiceName.Starter(ClinicService.CONSULTATION), 100_000),
                PricedService("SRV-GROOMING", ServiceName.Starter(ClinicService.GROOMING), 150_000),
                PricedService("SRV-VACCINATION", ServiceName.Starter(ClinicService.VACCINATION), 250_000),
                PricedService("SRV-BASIC_TREATMENT", ServiceName.Starter(ClinicService.BASIC_TREATMENT), 75_000),
                PricedService("SRV-EXTENDED_CARE", ServiceName.Starter(ClinicService.EXTENDED_CARE), 500_000)
            ),
            priceList.all()
        )
        assertEquals(Currency.IDR, priceList.currency)
    }

    @Test
    fun `saved services load back after a restart, in the order they were added`() {
        runtime()
        val typed = PricedService("SRV-1", ServiceName.Typed("Dental cleaning; scaling"), null, hidden = true)
        val renamed = PricedService("SRV-GROOMING", ServiceName.Typed("Full grooming"), 1_000_000_000)
        val restored = PricedService("SRV-VACCINATION", ServiceName.Starter(ClinicService.VACCINATION), 1)

        repository().save(typed)
        repository().save(renamed)
        repository().save(restored)

        val stored = runtime().priceListService.all()
        assertEquals(
            listOf("SRV-CONSULTATION", "SRV-GROOMING", "SRV-VACCINATION", "SRV-BASIC_TREATMENT", "SRV-EXTENDED_CARE", "SRV-1"),
            stored.map { it.id }
        )
        assertEquals(renamed, stored[1])
        assertEquals(restored, stored[2])
        assertEquals(typed, stored.last())
    }

    @Test
    fun `switching currency clears prices and keeps language and appearance`() {
        val runtime = runtime()
        val settings = AppSettings(AppLanguage.ENGLISH, AppAppearance.DARK)
        runtime.settingsRepository.save(settings)

        repository().switchCurrency(Currency.USD)

        assertEquals(Currency.USD, repository().currency())
        assertEquals(List(5) { null }, repository().findAll().map { it.price })
        assertEquals(settings, runtime.settingsRepository.load())

        runtime.settingsRepository.save(AppSettings())

        assertEquals(Currency.USD, repository().currency())
    }
}
