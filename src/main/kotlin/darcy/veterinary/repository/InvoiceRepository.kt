package darcy.veterinary.repository

import darcy.veterinary.domain.model.Invoice
import java.time.LocalDate

interface InvoiceRepository {
    fun save(invoice: Invoice): Invoice
    fun findById(id: String): Invoice?
    fun findAll(): List<Invoice>
    fun findByPetId(petId: String): List<Invoice>
    /**
     * The bills of these visits, voided ones too, those of one visit in the order they were made. No other bill is
     * read, so one that can't be doesn't stand in the way.
     */
    fun findByAppointmentIds(appointmentIds: Collection<String>): List<Invoice>

    /** The paid bills whose payment was on [day], in the order they were made. No other bill is read. */
    fun findPaidOn(day: LocalDate): List<Invoice>

    /** The highest receipt number on any bill, voided ones too, so that none is used twice. 0 when there is none. */
    fun highestReceiptNumber(): Int
}
