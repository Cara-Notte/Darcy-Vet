package darcy.veterinary.infrastructure.memory

import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.PricedService
import darcy.veterinary.domain.model.ServiceName
import darcy.veterinary.repository.PriceListRepository

/** Starts with the same services as a new database. */
class InMemoryPriceListRepository : PriceListRepository {
    private val services = linkedMapOf<String, PricedService>()
    private var currency = Currency.IDR

    init {
        ClinicService.entries.forEach {
            save(PricedService("SRV-${it.name}", ServiceName.Starter(it), it.startingPrice))
        }
    }

    override fun findAll(): List<PricedService> = services.values.toList()

    override fun save(service: PricedService) {
        services[service.id] = service
    }

    override fun currency(): Currency = currency

    override fun switchCurrency(to: Currency) {
        currency = to
        services.replaceAll { _, service -> service.copy(price = null) }
    }
}
