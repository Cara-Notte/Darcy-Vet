package darcy.veterinary.application

import darcy.veterinary.domain.exception.InvalidClinicOperationException
import darcy.veterinary.domain.model.ClinicDetails
import darcy.veterinary.domain.model.ClinicService.CONSULTATION
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.Invoice
import darcy.veterinary.domain.model.Money
import darcy.veterinary.domain.model.PaymentMethod.QRIS
import darcy.veterinary.domain.model.PaymentStatus
import darcy.veterinary.domain.model.toItem
import darcy.veterinary.infrastructure.memory.InMemoryInvoiceRepository
import darcy.veterinary.infrastructure.memory.InMemoryOwnerRepository
import darcy.veterinary.infrastructure.memory.InMemoryPetRepository
import darcy.veterinary.presentation.desktop.today.SettableClock
import java.time.LocalDateTime
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReceiptServiceTest {
    private val clock = SettableClock("2026-12-25T10:15")
    private val ids = SequenceIdGenerator()
    private val owners = InMemoryOwnerRepository()
    private val pets = InMemoryPetRepository()
    private val invoices = InMemoryInvoiceRepository()
    private val ownerService = OwnerService(owners, ids)
    private val patients = PatientService(pets, owners, ids)
    private val billing = BillingService(invoices, pets, ids, clock = clock)
    private val receipts = ReceiptService(billing, patients, ownerService)
    private val clinic = ClinicDetails(name = "Klinik Hewan Melati")
    private val petId = patients.registerPet(
        ownerService.registerOwner("Ibu Sari", "0812000000").id, "Mochi", "CAT"
    ).id

    private fun bill(): Invoice = billing.createInvoice(petId, listOf(CONSULTATION.toItem()))

    @Test
    fun `a receipt of a paid bill says who, what, when and how`() {
        val paid = billing.markAsPaid(bill().id, QRIS)

        val receipt = receipts.receiptFor(paid.id, clinic)

        assertEquals(clinic, receipt.clinic)
        assertEquals(1, receipt.number)
        assertEquals(LocalDateTime.parse("2026-12-25T10:15"), receipt.at)
        assertTrue(receipt.isPaidTime)
        assertEquals("Ibu Sari", receipt.ownerName)
        assertEquals("Mochi", receipt.petName)
        assertEquals(paid.items, receipt.items)
        assertEquals(Money(100_000, Currency.IDR), receipt.total)
        assertEquals(QRIS, receipt.method)
        assertFalse(receipt.isSample)
    }

    @Test
    fun `a bill without a paid time is dated by the bill`() {
        val issued = LocalDateTime.parse("2026-12-20T08:00")
        val invoice = invoices.save(
            bill().copy(paymentStatus = PaymentStatus.PAID, issuedAt = issued)
        )

        val receipt = receipts.receiptFor(invoice.id, clinic)

        assertEquals(issued, receipt.at)
        assertFalse(receipt.isPaidTime)
        assertNull(receipt.method)
    }

    @Test
    fun `unpaid and voided bills are refused`() {
        val unpaid = bill()
        val voided = billing.voidInvoice(bill().id)

        assertFailsWith<InvalidClinicOperationException> { receipts.receiptFor(unpaid.id, clinic) }
        assertFailsWith<InvalidClinicOperationException> { receipts.receiptFor(voided.id, clinic) }
        assertNull(billing.getInvoice(unpaid.id).receiptNumber)
    }

    @Test
    fun `printing twice gives the same number, also for an old bill that had none`() {
        val old = invoices.save(bill().copy(paymentStatus = PaymentStatus.PAID))

        val first = receipts.receiptFor(old.id, clinic)
        val second = receipts.receiptFor(old.id, clinic)

        assertEquals(1, first.number)
        assertEquals(1, second.number)
    }

    @Test
    fun `a sample uses no number`() {
        val sample = receipts.sample(clinic, Currency.IDR, LocalDateTime.parse("2026-12-25T09:00"))

        assertTrue(sample.isSample)
        assertNull(sample.number)
        assertEquals(1, receipts.receiptFor(billing.markAsPaid(bill().id, QRIS).id, clinic).number)
    }

    @Test
    fun `a sample is in the clinic's currency and adds up`() {
        Currency.entries.forEach { currency ->
            val sample = receipts.sample(clinic, currency, LocalDateTime.parse("2026-12-25T09:00"))

            assertEquals(currency, sample.total.currency)
            assertEquals(sample.items.sumOf { it.total }, sample.total.amount)
            assertTrue(sample.items.any { it.isChanged && it.quantity > 1 })
        }
    }
}
