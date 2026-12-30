package darcy.veterinary.domain.model

/**
 * One service on a bill, with the name and prices it had when the bill was made, so that the price list
 * can change without changing the bill. Prices are for one, in the units of [Money.amount].
 */
data class InvoiceItem(
    val serviceId: String,
    val name: ServiceName,
    val normalPrice: Long,
    val price: Long = normalPrice,
    val quantity: Int = 1
) {
    /** What the whole [quantity] costs. Throws rather than give a wrong amount when it is too large. */
    val total: Long get() = Math.multiplyExact(price, quantity.toLong())

    val isChanged: Boolean get() = price != normalPrice
}

fun List<InvoiceItem>.total(currency: Currency): Money =
    fold(Money.zero(currency)) { sum, item -> sum + Money(item.total, currency) }

/** The same lines at the same prices, in any order. */
fun List<InvoiceItem>.sameLinesAs(other: List<InvoiceItem>): Boolean =
    groupingBy { it }.eachCount() == other.groupingBy { it }.eachCount()
