package darcy.veterinary.domain.model

sealed interface ServiceName {
    /** A service the app came with, so its name is translated on screen. */
    data class Starter(val service: ClinicService) : ServiceName

    /** A name the clinic typed, which is shown as it is. */
    data class Typed(val text: String) : ServiceName
}

/** [price] is null until one is set. */
data class PricedService(
    val id: String,
    val name: ServiceName,
    val price: Long?,
    val hidden: Boolean = false
)

/** A bill line at today's price. A service that is hidden or has no price cannot be put on a bill. */
fun PricedService.toItem(quantity: Int = 1): InvoiceItem {
    require(!hidden && price != null) { "Service $id cannot be put on a bill." }
    return InvoiceItem(id, name, price, quantity = quantity)
}
