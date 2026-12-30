package darcy.veterinary.application

import darcy.veterinary.domain.exception.InvalidClinicOperationException
import darcy.veterinary.domain.model.ClinicService.CONSULTATION
import darcy.veterinary.domain.model.Invoice
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.PaymentMethod.CARD
import darcy.veterinary.domain.model.PaymentMethod.CASH
import darcy.veterinary.domain.model.PaymentMethod.QRIS
import darcy.veterinary.domain.model.PaymentStatus
import darcy.veterinary.domain.model.toItem
import darcy.veterinary.infrastructure.memory.InMemoryInvoiceRepository
import darcy.veterinary.infrastructure.memory.InMemoryInvoiceStatusHistoryRepository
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

class PaymentRulesTest {
    private val clock = SettableClock("2026-12-24T09:00")
    private val ids = SequenceIdGenerator()
    private val ownerRepository = InMemoryOwnerRepository()
    private val petRepository = InMemoryPetRepository()
    private val invoices = InMemoryInvoiceRepository()
    private val billing = BillingService(
        invoices, petRepository, ids, InMemoryInvoiceStatusHistoryRepository(), clock
    )
    private val petId = PatientService(petRepository, ownerRepository, ids).registerPet(
        OwnerService(ownerRepository, ids).registerOwner("Owner", "0812000000").id,
        "Momo",
        "Cat"
    ).id

    private fun bill(price: Long = 100_000, appointmentId: String? = null): Invoice = billing.createInvoice(
        petId, listOf(CONSULTATION.toItem().copy(price = price)), appointmentId = appointmentId
    )

    private fun at(time: String): LocalDateTime = LocalDateTime.parse(time)

    @Test
    fun `paying stores method, time and the next number`() {
        billing.markAsPaid(bill().id, CASH)
        val second = bill()
        clock.set("2026-12-24T10:15:30")

        val paid = billing.markAsPaid(second.id, QRIS)

        assertEquals(PaymentStatus.PAID, paid.paymentStatus)
        assertEquals(QRIS, paid.paymentMethod)
        assertEquals(at("2026-12-24T10:15:30"), paid.paidAt)
        assertEquals(2, paid.receiptNumber)
        assertEquals(paid, billing.getInvoice(second.id))
    }

    @Test
    fun `every time written comes from the clock`() {
        val invoice = bill()
        billing.markAsPaid(invoice.id, CASH)

        assertEquals(at("2026-12-24T09:00"), invoice.issuedAt)
        assertEquals(
            listOf(at("2026-12-24T09:00"), at("2026-12-24T09:00")),
            billing.listStatusHistory(invoice.id).map { it.changedAt }
        )
    }

    @Test
    fun `first number is 1`() {
        assertEquals(1, billing.markAsPaid(bill().id, CASH).receiptNumber)
    }

    @Test
    fun `a bill paid again after an undo keeps its number and takes the new method`() {
        val id = bill().id
        billing.markAsPaid(id, CASH)
        val undone = billing.undoPayment(id, "Salah cara bayar")
        assertNull(undone.paymentMethod)
        assertNull(undone.paidAt)
        assertEquals(1, undone.receiptNumber)
        clock.set("2026-12-24T11:00")

        val paid = billing.markAsPaid(id, CARD)

        assertEquals(1, paid.receiptNumber)
        assertEquals(CARD, paid.paymentMethod)
        assertEquals(at("2026-12-24T11:00"), paid.paidAt)
    }

    @Test
    fun `an edited bill gets a new number and the old one is never reused`() {
        val old = bill().id
        billing.markAsPaid(old, CASH)
        billing.undoPayment(old, "Salah layanan")
        billing.voidInvoice(old)

        assertEquals(2, billing.markAsPaid(bill().id, CASH).receiptNumber)
        assertEquals(1, billing.getInvoice(old).receiptNumber)
    }

    @Test
    fun `paying twice changes nothing and adds no history`() {
        val id = bill().id
        val first = billing.markAsPaid(id, CASH)
        val history = billing.listStatusHistory(id)
        clock.set("2026-12-25T09:00")

        assertEquals(first, billing.markAsPaid(id, QRIS))
        assertEquals(first, billing.getInvoice(id))
        assertEquals(history, billing.listStatusHistory(id))
    }

    @Test
    fun `a total of zero cannot be paid`() {
        val id = bill(price = 0).id

        assertFailsWith<InvalidClinicOperationException> { billing.markAsPaid(id, CASH) }

        assertEquals(PaymentStatus.UNPAID, billing.getInvoice(id).paymentStatus)
        assertNull(billing.getInvoice(id).receiptNumber)
    }

    @Test
    fun `an old paid bill gets a number once`() {
        billing.markAsPaid(bill().id, CASH)
        val old = invoices.save(bill().copy(paymentStatus = PaymentStatus.PAID))

        assertEquals(2, billing.receiptNumber(old.id))
        assertEquals(2, billing.receiptNumber(old.id))
        assertEquals(old.copy(receiptNumber = 2), billing.getInvoice(old.id))
    }

    @Test
    fun `an unpaid bill gets no number`() {
        val id = bill().id

        assertFailsWith<InvalidClinicOperationException> { billing.receiptNumber(id) }

        assertNull(billing.getInvoice(id).receiptNumber)
    }

    @Test
    fun `own payment can be undone today but not tomorrow`() {
        val id = bill().id
        val paid = billing.markAsPaid(id, CASH)
        clock.set("2026-12-24T23:59")
        assertTrue(billing.canUndoOwnPayment(paid))

        clock.set("2026-12-25T00:00")
        assertFalse(billing.canUndoOwnPayment(paid))
        assertFailsWith<InvalidClinicOperationException> { billing.undoOwnPayment(id, "Salah") }
        assertEquals(paid, billing.getInvoice(id))

        clock.set("2026-12-24T12:00")
        assertEquals(PaymentStatus.UNPAID, billing.undoOwnPayment(id, "Salah").paymentStatus)
    }

    @Test
    fun `own undo refuses a bill that has a visit`() {
        val id = bill(appointmentId = "APT-1").id
        val paid = billing.markAsPaid(id, CASH)

        assertFalse(billing.canUndoOwnPayment(paid))
        assertFailsWith<InvalidClinicOperationException> { billing.undoOwnPayment(id, "Salah") }
        assertEquals(paid, billing.getInvoice(id))
    }

    @Test
    fun `undo needs a reason`() {
        val id = bill().id
        val paid = billing.markAsPaid(id, CASH)

        assertFailsWith<IllegalArgumentException> { billing.undoOwnPayment(id, "  ") }

        assertEquals(paid, billing.getInvoice(id))
    }
}
