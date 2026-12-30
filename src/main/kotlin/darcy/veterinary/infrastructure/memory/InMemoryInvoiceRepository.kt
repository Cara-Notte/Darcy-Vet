package darcy.veterinary.infrastructure.memory

import darcy.veterinary.domain.model.Invoice
import darcy.veterinary.domain.model.PaymentStatus
import darcy.veterinary.repository.InvoiceRepository
import java.time.LocalDate

class InMemoryInvoiceRepository : InvoiceRepository {
    private val invoices = linkedMapOf<String, Invoice>()

    override fun save(invoice: Invoice): Invoice {
        invoices[invoice.id] = invoice
        return invoice
    }

    override fun findById(id: String): Invoice? = invoices[id]

    override fun findAll(): List<Invoice> = invoices.values.toList()

    override fun findByPetId(petId: String): List<Invoice> = invoices.values.filter { it.petId == petId }

    override fun findByAppointmentIds(appointmentIds: Collection<String>): List<Invoice> {
        val wanted = appointmentIds.toSet()
        return invoices.values.filter { it.appointmentId in wanted }
    }

    override fun findPaidOn(day: LocalDate): List<Invoice> =
        invoices.values.filter { it.paymentStatus == PaymentStatus.PAID && it.paidAt?.toLocalDate() == day }

    override fun highestReceiptNumber(): Int = invoices.values.mapNotNull { it.receiptNumber }.maxOrNull() ?: 0
}
