package darcy.veterinary.domain.model

import java.time.LocalDateTime

data class Invoice(
    val id: String,
    val petId: String,
    val items: List<InvoiceItem>,
    val issuedAt: LocalDateTime,
    val paymentStatus: PaymentStatus = PaymentStatus.UNPAID,
    val appointmentId: String? = null,
    val currency: Currency = Currency.IDR,
    val paymentMethod: PaymentMethod? = null,
    /** Null on a paid bill when nothing recorded the time. */
    val paidAt: LocalDateTime? = null,
    val receiptNumber: Int? = null
) {
    fun total(): Money = items.total(currency)
}
