package darcy.veterinary.application

import darcy.veterinary.domain.model.ClinicDetails
import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.InvoiceItem
import darcy.veterinary.domain.model.Money
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.ServiceName
import darcy.veterinary.domain.model.total
import java.time.LocalDateTime

/** Everything one receipt says, whatever language and paper it is printed in. */
data class Receipt(
    val clinic: ClinicDetails,
    val number: Int?,
    /** When it was paid, or when the bill was made if no time of payment was recorded. */
    val at: LocalDateTime,
    val isPaidTime: Boolean,
    val ownerName: String,
    val petName: String,
    val items: List<InvoiceItem>,
    val total: Money,
    val method: PaymentMethod?,
    val isSample: Boolean = false
)

class ReceiptService(
    private val billing: BillingService,
    private val patients: PatientService,
    private val owners: OwnerService
) {
    /** Only a paid bill has a receipt. A bill that has no receipt number yet gets one. */
    fun receiptFor(invoiceId: String, clinic: ClinicDetails): Receipt {
        val number = billing.receiptNumber(invoiceId)
        val invoice = billing.getInvoice(invoiceId)
        val pet = patients.getPet(invoice.petId)

        return Receipt(
            clinic = clinic,
            number = number,
            at = invoice.paidAt ?: invoice.issuedAt,
            isPaidTime = invoice.paidAt != null,
            ownerName = owners.getOwner(pet.ownerId).fullName,
            petName = pet.name,
            items = invoice.items,
            total = invoice.total(),
            method = invoice.paymentMethod
        )
    }

    /** A made-up receipt for trying a printer. It is no bill, so it takes no number. */
    fun sample(clinic: ClinicDetails, currency: Currency, now: LocalDateTime): Receipt {
        val (consultation, grooming, discounted) = when (currency) {
            Currency.IDR -> Triple(100_000L, 200_000L, 170_000L)
            Currency.USD -> Triple(1_000L, 2_000L, 1_700L)
        }
        val items = listOf(
            sampleItem(ClinicService.CONSULTATION, consultation),
            sampleItem(ClinicService.GROOMING, grooming).copy(price = discounted, quantity = 2)
        )

        return Receipt(
            clinic = clinic,
            number = null,
            at = now,
            isPaidTime = true,
            ownerName = "Ibu Sari",
            petName = "Mochi",
            items = items,
            total = items.total(currency),
            method = PaymentMethod.QRIS,
            isSample = true
        )
    }

    private fun sampleItem(service: ClinicService, price: Long) =
        InvoiceItem("SAMPLE-${service.name}", ServiceName.Starter(service), price)
}
