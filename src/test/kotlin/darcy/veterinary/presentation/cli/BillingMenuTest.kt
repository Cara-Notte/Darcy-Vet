package darcy.veterinary.presentation.cli

import darcy.veterinary.application.BillingService
import darcy.veterinary.application.OwnerService
import darcy.veterinary.application.PatientService
import darcy.veterinary.application.PriceListService
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.toItem
import darcy.veterinary.infrastructure.memory.InMemoryInvoiceRepository
import darcy.veterinary.infrastructure.memory.InMemoryOwnerRepository
import darcy.veterinary.infrastructure.memory.InMemoryPetRepository
import darcy.veterinary.infrastructure.memory.InMemoryPriceListRepository
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BillingMenuTest {
    private val ownerRepository = InMemoryOwnerRepository()
    private val petRepository = InMemoryPetRepository()
    private val invoiceRepository = InMemoryInvoiceRepository()
    private val patients = PatientService(petRepository, ownerRepository)
    private val billing = BillingService(invoiceRepository, petRepository)
    private val prices = PriceListService(InMemoryPriceListRepository(), invoiceRepository)
    private val menu = BillingMenu(billing, patients, prices, InputReader())

    init {
        patients.registerPet(OwnerService(ownerRepository).registerOwner("Budi", "0812000000").id, "Milo", "Cat")
        prices.changeCurrency(Currency.USD)
    }

    private fun run(vararg answers: String): String {
        val input = System.`in`
        val output = System.out
        val shown = ByteArrayOutputStream()
        try {
            System.setIn(answers.joinToString("\n", postfix = "\n").byteInputStream())
            System.setOut(PrintStream(shown))
            menu.show()
        } finally {
            System.setIn(input)
            System.setOut(output)
        }
        return shown.toString()
    }

    /** Picks "create" and the only pet, then answers which services. */
    private fun create(vararg answers: String): String = run("1", "1", *answers)

    @Test
    fun `only services with a price can be put on an invoice, in the clinic's currency`() {
        val surgery = prices.add("Surgery", 12_550)

        val shown = create("1")

        assertTrue("1. Surgery - $125.50" in shown)
        assertFalse("Grooming" in shown)
        assertTrue("Total: $125.50" in shown)
        val invoice = billing.listInvoices().single()
        assertEquals(listOf(surgery.toItem()), invoice.items)
        assertEquals(Currency.USD, invoice.currency)
    }

    @Test
    fun `no invoice is made while no service has a price`() {
        assertTrue("No service has a price yet." in create())
        assertTrue(billing.listInvoices().isEmpty())
    }

    @Test
    fun `marking as paid asks how it was paid`() {
        prices.add("Surgery", 12_550)
        create("1")

        val shown = run("2", "1", "2", "y")

        assertTrue("2. QRIS" in shown)
        assertEquals(PaymentMethod.QRIS, billing.listInvoices().single().paymentMethod)
    }
}
