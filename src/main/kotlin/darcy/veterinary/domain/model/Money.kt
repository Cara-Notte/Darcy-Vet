package darcy.veterinary.domain.model

enum class Currency { IDR, USD }

/** The largest single price, in the units of [Money.amount]. */
const val MAX_PRICE = 1_000_000_000L

/** An exact sum: [amount] is whole rupiah, or US cents. */
data class Money(val amount: Long, val currency: Currency) {
    init {
        require(amount >= 0) { "An amount of money cannot be negative." }
    }

    operator fun plus(other: Money): Money {
        require(currency == other.currency) { "Cannot add ${other.currency} to $currency." }
        return Money(Math.addExact(amount, other.amount), currency)
    }

    operator fun times(quantity: Int): Money = Money(Math.multiplyExact(amount, quantity.toLong()), currency)

    companion object {
        fun zero(currency: Currency) = Money(0, currency)
    }
}
