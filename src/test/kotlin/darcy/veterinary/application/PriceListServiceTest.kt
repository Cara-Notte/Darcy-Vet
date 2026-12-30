package darcy.veterinary.application

import darcy.veterinary.domain.exception.EntityNotFoundException
import darcy.veterinary.domain.exception.InvalidClinicOperationException
import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.Invoice
import darcy.veterinary.domain.model.MAX_PRICE
import darcy.veterinary.domain.model.PaymentStatus
import darcy.veterinary.domain.model.PricedService
import darcy.veterinary.domain.model.ServiceName
import darcy.veterinary.infrastructure.memory.InMemoryInvoiceRepository
import darcy.veterinary.infrastructure.memory.InMemoryPriceListRepository
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test

class PriceListServiceTest {
    private val invoices = InMemoryInvoiceRepository()
    private val priceList = PriceListService(InMemoryPriceListRepository(), invoices, SequenceIdGenerator())

    @Test
    fun `new clinic has the five starting services at today's prices`() {
        assertEquals(
            listOf(
                starter("SRV-CONSULTATION", ClinicService.CONSULTATION, 100_000),
                starter("SRV-GROOMING", ClinicService.GROOMING, 150_000),
                starter("SRV-VACCINATION", ClinicService.VACCINATION, 250_000),
                starter("SRV-BASIC_TREATMENT", ClinicService.BASIC_TREATMENT, 75_000),
                starter("SRV-EXTENDED_CARE", ClinicService.EXTENDED_CARE, 500_000)
            ),
            priceList.all()
        )
        assertEquals(Currency.IDR, priceList.currency)
    }

    @Test
    fun `an added service joins the end of the list`() {
        val added = priceList.add("Dental cleaning", 200_000)

        assertEquals(PricedService("SRV-0001", ServiceName.Typed("Dental cleaning"), 200_000), added)
        assertEquals(added, priceList.all().last())
    }

    @Test
    fun `names are trimmed and blank ones refused`() {
        val added = priceList.add("  Dental cleaning  ", 200_000)

        assertEquals(ServiceName.Typed("Dental cleaning"), added.name)
        val renamed = priceList.change(added.id, ServiceName.Typed("  Scaling "), 200_000)
        assertEquals(ServiceName.Typed("Scaling"), renamed.name)
        assertFailsWith<IllegalArgumentException> { priceList.add("   ", 200_000) }
        assertFailsWith<IllegalArgumentException> { priceList.change(added.id, ServiceName.Typed(" "), 200_000) }
        assertEquals(renamed, priceList.all().last())
    }

    @Test
    fun `price of zero, below zero or above MAX_PRICE is refused`() {
        val before = priceList.all()

        listOf(0L, -1L, MAX_PRICE + 1).forEach { price ->
            assertFailsWith<IllegalArgumentException> { priceList.add("Dental cleaning", price) }
            assertFailsWith<IllegalArgumentException> {
                priceList.change("SRV-GROOMING", ServiceName.Starter(ClinicService.GROOMING), price)
            }
        }

        assertEquals(before, priceList.all())
        assertEquals(MAX_PRICE, priceList.add("Surgery", MAX_PRICE).price)
    }

    @Test
    fun `a new price keeps a starting service translated and hidden`() {
        priceList.setHidden("SRV-GROOMING", true)

        val changed = priceList.change("SRV-GROOMING", ServiceName.Starter(ClinicService.GROOMING), 175_000)

        assertEquals(starter("SRV-GROOMING", ClinicService.GROOMING, 175_000).copy(hidden = true), changed)
        assertEquals(changed, priceList.all()[1])
    }

    @Test
    fun `hidden and unpriced services are not billable`() {
        priceList.changeCurrency(Currency.USD)
        priceList.change("SRV-CONSULTATION", ServiceName.Starter(ClinicService.CONSULTATION), 1_000)
        priceList.change("SRV-GROOMING", ServiceName.Starter(ClinicService.GROOMING), 1_500)
        priceList.setHidden("SRV-GROOMING", true)

        assertEquals(listOf("SRV-CONSULTATION"), priceList.billable().map { it.id })

        priceList.setHidden("SRV-GROOMING", false)

        assertEquals(listOf("SRV-CONSULTATION", "SRV-GROOMING"), priceList.billable().map { it.id })
    }

    @Test
    fun `an unknown service cannot be changed or hidden`() {
        assertFailsWith<EntityNotFoundException> { priceList.change("SRV-NONE", ServiceName.Typed("Scaling"), 1) }
        assertFailsWith<EntityNotFoundException> { priceList.setHidden("SRV-NONE", true) }
    }

    @Test
    fun `changing currency clears every price, hidden ones too`() {
        priceList.setHidden("SRV-GROOMING", true)
        assertFalse(priceList.isCurrencyLocked())

        priceList.changeCurrency(Currency.USD)

        assertEquals(Currency.USD, priceList.currency)
        assertEquals(List(5) { null }, priceList.all().map { it.price })
        assertTrue(priceList.all()[1].hidden)
    }

    @Test
    fun `choosing the same currency clears nothing`() {
        val before = priceList.all()

        priceList.changeCurrency(Currency.IDR)

        assertEquals(before, priceList.all())

        invoices.save(voidedBill())
        priceList.changeCurrency(Currency.IDR)

        assertEquals(before, priceList.all())
    }

    @Test
    fun `currency is locked by one voided bill`() {
        val before = priceList.all()
        invoices.save(voidedBill())

        assertTrue(priceList.isCurrencyLocked())
        assertFailsWith<InvalidClinicOperationException> { priceList.changeCurrency(Currency.USD) }

        assertEquals(Currency.IDR, priceList.currency)
        assertEquals(before, priceList.all())
    }

    private fun starter(id: String, service: ClinicService, price: Long) =
        PricedService(id, ServiceName.Starter(service), price)

    private fun voidedBill() = Invoice(
        id = "INV-1",
        petId = "PET-1",
        items = emptyList(),
        issuedAt = LocalDateTime.of(2026, 6, 20, 11, 0),
        paymentStatus = PaymentStatus.VOIDED
    )
}
