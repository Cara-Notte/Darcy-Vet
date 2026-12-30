package darcy.veterinary.application

import darcy.veterinary.domain.model.InvoiceItem
import darcy.veterinary.domain.model.MAX_PRICE
import darcy.veterinary.domain.model.PricedService
import darcy.veterinary.domain.model.sameLinesAs
import darcy.veterinary.domain.model.toItem

/**
 * A bill's lines while they are being changed, in the order they were added. [saved] are the lines of the bill
 * as it was opened. A service that is on them keeps the prices it has there.
 */
data class BillDraft(val saved: List<InvoiceItem>, val items: List<InvoiceItem> = saved) {
    /** The line that picking [service] starts: as saved when it is on the saved bill, else at today's price. */
    fun lineFor(service: PricedService): InvoiceItem =
        saved.firstOrNull { it.serviceId == service.id }?.copy(quantity = 1) ?: service.toItem()

    fun add(service: PricedService): BillDraft =
        if (items.any { it.serviceId == service.id }) addOne(service.id) else copy(items = items + lineFor(service))

    fun addOne(serviceId: String): BillDraft = changeQuantity(serviceId, +1)

    /** A line taken to none leaves the bill. */
    fun removeOne(serviceId: String): BillDraft = changeQuantity(serviceId, -1)

    fun setPrice(serviceId: String, price: Long): BillDraft {
        require(price in 0..MAX_PRICE) { "A price on a bill must be between 0 and $MAX_PRICE." }
        return change(serviceId) { it.copy(price = price) }
    }

    fun useNormalPrice(serviceId: String): BillDraft = change(serviceId) { it.copy(price = it.normalPrice) }

    /** Whether the lines differ from the saved ones, in any order. */
    val changed: Boolean get() = !items.sameLinesAs(saved)

    private fun change(serviceId: String, edit: (InvoiceItem) -> InvoiceItem): BillDraft =
        copy(items = items.map { if (it.serviceId == serviceId) edit(it) else it })

    // A bill can hold two lines for one service. The last is the one counted up and down, so one undoes the other.
    private fun changeQuantity(serviceId: String, by: Int): BillDraft {
        val at = items.indexOfLast { it.serviceId == serviceId }
        if (at < 0) return this
        val line = items[at].copy(quantity = items[at].quantity + by)
        return copy(items = items.toMutableList().apply { if (line.quantity > 0) set(at, line) else removeAt(at) })
    }
}
