package darcy.veterinary.application

import darcy.veterinary.domain.exception.EntityNotFoundException
import darcy.veterinary.domain.exception.InvalidClinicOperationException
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.MAX_PRICE
import darcy.veterinary.domain.model.PricedService
import darcy.veterinary.domain.model.ServiceName
import darcy.veterinary.repository.InvoiceRepository
import darcy.veterinary.repository.PriceListRepository

class PriceListService(
    private val repository: PriceListRepository,
    private val invoices: InvoiceRepository,
    private val ids: IdGenerator = UuidIdGenerator
) {
    val currency: Currency get() = repository.currency()

    fun all(): List<PricedService> = repository.findAll()

    fun billable(): List<PricedService> = all().filter { !it.hidden && it.price != null }

    fun add(name: String, price: Long): PricedService =
        save(PricedService(ids.nextId("SRV"), ServiceName.Typed(name), price))

    fun change(id: String, name: ServiceName, price: Long): PricedService =
        save(find(id).copy(name = name, price = price))

    fun setHidden(id: String, hidden: Boolean): PricedService =
        find(id).copy(hidden = hidden).also(repository::save)

    /** A cancelled bill counts too: its amounts are still in the currency it was made in. */
    fun isCurrencyLocked(): Boolean = invoices.findAll().isNotEmpty()

    fun changeCurrency(to: Currency) {
        if (to == currency) return
        if (isCurrencyLocked()) {
            throw InvalidClinicOperationException("The currency cannot change once a bill exists.")
        }
        repository.switchCurrency(to)
    }

    private fun find(id: String): PricedService = all().firstOrNull { it.id == id }
        ?: throw EntityNotFoundException("Service with ID $id was not found.")

    private fun save(service: PricedService): PricedService {
        val price = requireNotNull(service.price)
        require(price in 1..MAX_PRICE) { "A price must be between 1 and $MAX_PRICE." }
        val name = when (val given = service.name) {
            is ServiceName.Starter -> given
            is ServiceName.Typed -> ServiceName.Typed(given.text.trim())
        }
        require(name !is ServiceName.Typed || name.text.isNotEmpty()) { "Service name cannot be blank." }

        return service.copy(name = name).also(repository::save)
    }
}
