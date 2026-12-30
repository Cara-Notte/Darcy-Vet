package darcy.veterinary.application

import darcy.veterinary.domain.exception.EntityNotFoundException
import darcy.veterinary.domain.exception.InvalidClinicOperationException
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.Invoice
import darcy.veterinary.domain.model.InvoiceItem
import darcy.veterinary.domain.model.InvoiceStatusHistory
import darcy.veterinary.domain.model.MAX_PRICE
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.PaymentStatus
import darcy.veterinary.domain.model.total
import darcy.veterinary.repository.InvoiceRepository
import darcy.veterinary.repository.InvoiceStatusHistoryRepository
import darcy.veterinary.repository.PetRepository
import java.time.Clock
import java.time.LocalDateTime

class BillingService(
    private val invoiceRepository: InvoiceRepository,
    private val petRepository: PetRepository,
    private val idGenerator: IdGenerator = UuidIdGenerator,
    private val statusHistoryRepository: InvoiceStatusHistoryRepository? = null,
    private val clock: Clock = Clock.systemDefaultZone()
) {
    fun createInvoice(
        petId: String,
        items: List<InvoiceItem>,
        issuedAt: LocalDateTime = now(),
        appointmentId: String? = null,
        currency: Currency = Currency.IDR
    ): Invoice {
        checkItems(items, currency)
        petRepository.findById(petId)
            ?: throw EntityNotFoundException("Pet with ID $petId was not found.")

        val invoice = invoiceRepository.save(
            Invoice(
                id = idGenerator.nextId("INV"),
                petId = petId,
                items = items,
                issuedAt = issuedAt,
                appointmentId = appointmentId,
                currency = currency
            )
        )
        recordStatusChange(invoice.id, null, invoice.paymentStatus, "Invoice created")
        return invoice
    }

    /** Refuses lines that no bill may have. Also for checking before the current bill is voided to make way for them. */
    fun checkItems(items: List<InvoiceItem>, currency: Currency) {
        if (items.isEmpty()) throw InvalidClinicOperationException("Invoice must contain at least one service.")
        items.forEach { item ->
            if (item.quantity < 1) {
                throw InvalidClinicOperationException("A service on an invoice needs a quantity of at least one.")
            }
            if (item.normalPrice !in 1..MAX_PRICE || item.price !in 0..MAX_PRICE) {
                throw InvalidClinicOperationException("A price on an invoice is out of range.")
            }
        }
        // Throws when the sum is too large to be exact.
        items.total(currency)
    }

    /** A bill already paid is returned as it is, so that a second press can't change how or when it was paid. */
    fun markAsPaid(invoiceId: String, method: PaymentMethod): Invoice {
        val invoice = getInvoice(invoiceId)
        if (invoice.paymentStatus == PaymentStatus.VOIDED) {
            throw InvalidClinicOperationException("Voided invoices cannot be marked as paid.")
        }
        if (invoice.paymentStatus == PaymentStatus.PAID) return invoice
        if (invoice.total().amount == 0L) {
            throw InvalidClinicOperationException("A bill with a total of zero cannot be paid.")
        }

        // One save, so a payment is never left without its receipt number.
        val paid = invoiceRepository.save(
            invoice.copy(
                paymentStatus = PaymentStatus.PAID,
                paymentMethod = method,
                paidAt = now(),
                receiptNumber = invoice.receiptNumber ?: nextReceiptNumber()
            )
        )
        recordStatusChange(invoice.id, invoice.paymentStatus, PaymentStatus.PAID, "Invoice paid")
        return paid
    }

    /** The receipt number stays, so that paying again prints under the same one. */
    fun undoPayment(invoiceId: String, reason: String): Invoice {
        require(reason.isNotBlank()) { "Undo reason cannot be blank." }
        val invoice = getInvoice(invoiceId)
        if (invoice.paymentStatus != PaymentStatus.PAID) {
            throw InvalidClinicOperationException("Only paid invoices can have their payment undone.")
        }

        val unpaid = invoiceRepository.save(
            invoice.copy(paymentStatus = PaymentStatus.UNPAID, paymentMethod = null, paidAt = null)
        )
        recordStatusChange(invoice.id, invoice.paymentStatus, PaymentStatus.UNPAID, reason.trim())
        return unpaid
    }

    /** Whether a bill's payment can be undone by itself. A visit's bill is undone with its visit. */
    fun canUndoOwnPayment(invoice: Invoice): Boolean =
        invoice.paymentStatus == PaymentStatus.PAID &&
            invoice.appointmentId == null &&
            invoice.paidAt?.toLocalDate() == now().toLocalDate()

    fun undoOwnPayment(invoiceId: String, reason: String): Invoice {
        if (!canUndoOwnPayment(getInvoice(invoiceId))) {
            throw InvalidClinicOperationException(
                "Only a bill without a visit, paid today, can have its payment undone here."
            )
        }
        return undoPayment(invoiceId, reason)
    }

    /** Bills paid before receipts were numbered get their number the first time one is asked for. */
    fun receiptNumber(invoiceId: String): Int {
        val invoice = getInvoice(invoiceId)
        if (invoice.paymentStatus != PaymentStatus.PAID) {
            throw InvalidClinicOperationException("Only paid invoices have a receipt.")
        }
        invoice.receiptNumber?.let { return it }
        val number = nextReceiptNumber()
        invoiceRepository.save(invoice.copy(receiptNumber = number))
        return number
    }

    fun voidInvoice(invoiceId: String): Invoice {
        val invoice = getInvoice(invoiceId)
        if (invoice.paymentStatus == PaymentStatus.PAID) {
            throw InvalidClinicOperationException("Paid invoices cannot be voided.")
        }

        val voided = invoiceRepository.save(invoice.copy(paymentStatus = PaymentStatus.VOIDED))
        recordStatusChange(invoice.id, invoice.paymentStatus, PaymentStatus.VOIDED, "Invoice voided")
        return voided
    }

    fun getInvoice(invoiceId: String): Invoice = invoiceRepository.findById(invoiceId)
        ?: throw EntityNotFoundException("Invoice with ID $invoiceId was not found.")

    fun listInvoices(): List<Invoice> = invoiceRepository.findAll()

    fun listInvoicesByPet(petId: String): List<Invoice> = invoiceRepository.findByPetId(petId)

    /** The bills of these visits only, voided ones too. */
    fun listInvoicesByAppointments(appointmentIds: Collection<String>): List<Invoice> =
        invoiceRepository.findByAppointmentIds(appointmentIds)

    fun listStatusHistory(invoiceId: String): List<InvoiceStatusHistory> =
        statusHistoryRepository?.findByInvoiceId(invoiceId) ?: emptyList()

    private fun nextReceiptNumber(): Int = invoiceRepository.highestReceiptNumber() + 1

    private fun now(): LocalDateTime = LocalDateTime.now(clock)

    private fun recordStatusChange(
        invoiceId: String,
        fromStatus: PaymentStatus?,
        toStatus: PaymentStatus,
        reason: String
    ) {
        statusHistoryRepository?.save(
            InvoiceStatusHistory(
                id = idGenerator.nextId("HIS"),
                invoiceId = invoiceId,
                fromStatus = fromStatus,
                toStatus = toStatus,
                changedAt = now(),
                reason = reason
            )
        )
    }
}
