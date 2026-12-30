package darcy.veterinary.repository

import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.PricedService

interface PriceListRepository {
    /** In the order the services were added. */
    fun findAll(): List<PricedService>
    fun save(service: PricedService)
    fun currency(): Currency

    /** Sets the currency and clears every price, together: an old price means something else in the new one. */
    fun switchCurrency(to: Currency)
}
