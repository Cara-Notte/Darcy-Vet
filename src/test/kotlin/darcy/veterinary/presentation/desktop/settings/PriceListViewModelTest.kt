package darcy.veterinary.presentation.desktop.settings

import darcy.veterinary.application.PriceListService
import darcy.veterinary.application.SequenceIdGenerator
import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.Money
import darcy.veterinary.domain.model.PricedService
import darcy.veterinary.domain.model.ServiceName
import darcy.veterinary.infrastructure.memory.InMemoryInvoiceRepository
import darcy.veterinary.infrastructure.memory.InMemoryPriceListRepository
import darcy.veterinary.presentation.desktop.text.EnglishStrings
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.desktop.text.UiMessage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val CONSULTATION = "SRV-CONSULTATION"
private const val GROOMING = "SRV-GROOMING"

class PriceListViewModelTest {
    private val prices =
        PriceListService(InMemoryPriceListRepository(), InMemoryInvoiceRepository(), SequenceIdGenerator())

    private val viewModel by lazy { PriceListViewModel(prices) }

    private fun service(id: String): PricedService = prices.all().first { it.id == id }

    private fun edit(id: String, name: String? = null, price: String? = null) {
        viewModel.startEdit(id, IndonesianStrings)
        val form = viewModel.form!!
        viewModel.change(form.copy(name = name ?: form.name, price = price ?: form.price))
        viewModel.save()
    }

    private fun add(name: String, price: String = "50.000") {
        viewModel.startAdd()
        viewModel.change(ServiceForm(name, price))
        viewModel.save()
    }

    @Test
    fun `changing only the price keeps a starting service translated`() {
        viewModel.startEdit(CONSULTATION, IndonesianStrings)
        assertEquals(ServiceForm("Konsultasi", "100.000"), viewModel.form)

        viewModel.change(ServiceForm(" Konsultasi ", "120000"))
        viewModel.save()

        assertNull(viewModel.form)
        assertEquals(UiMessage.SAVED, viewModel.message)
        assertEquals(120_000, service(CONSULTATION).price)
        assertEquals(ServiceName.Starter(ClinicService.CONSULTATION), service(CONSULTATION).name)
        assertTrue("Consultation" in viewModel.rows(EnglishStrings).map { EnglishStrings.serviceName(it.name) })
    }

    @Test
    fun `renaming it shows the typed name in both languages`() {
        edit(CONSULTATION, name = "  Periksa  ")

        val name = service(CONSULTATION).name
        assertEquals("Periksa", IndonesianStrings.serviceName(name))
        assertEquals("Periksa", EnglishStrings.serviceName(name))
    }

    @Test
    fun `a name is taken when a visible service has it in either language, ignoring capitals and outer spaces`() {
        for (taken in listOf("  konsultasi ", "CONSULTATION")) {
            add(taken)
            assertEquals(UiMessage.SERVICE_NAME_TAKEN, viewModel.message, taken)
            assertEquals(taken, viewModel.form?.name)
        }
        edit(GROOMING, name = "Vaccination")
        assertEquals(UiMessage.SERVICE_NAME_TAKEN, viewModel.message)
        assertEquals(ServiceName.Starter(ClinicService.GROOMING), service(GROOMING).name)
        assertEquals(5, prices.all().size)
    }

    @Test
    fun `a hidden service's name can be used, and then the hidden one cannot be shown again`() {
        viewModel.hide(GROOMING)
        assertFalse(viewModel.rows(IndonesianStrings).any { it.id == GROOMING })

        add("Grooming")
        assertNull(viewModel.form)

        viewModel.showHidden = true
        viewModel.show(GROOMING)

        assertEquals(UiMessage.SERVICE_NAME_TAKEN, viewModel.message)
        assertTrue(service(GROOMING).hidden)
    }

    @Test
    fun `a hidden service is shown again when its name is free`() {
        viewModel.hide(GROOMING)
        viewModel.show(GROOMING)

        assertFalse(service(GROOMING).hidden)
        assertEquals(UiMessage.SAVED, viewModel.message)
    }

    @Test
    fun `a hidden service can be repriced while a visible one has its name`() {
        viewModel.hide(GROOMING)
        add("Grooming")

        edit(GROOMING, price = "90.000")

        assertNull(viewModel.form)
        assertEquals(90_000, service(GROOMING).price)
        assertTrue(service(GROOMING).hidden)
    }

    @Test
    fun `saving a service under its own name is allowed`() {
        add("Scaling")
        edit("SRV-0001", price = "60.000")

        assertNull(viewModel.form)
        assertEquals(PricedService("SRV-0001", ServiceName.Typed("Scaling"), 60_000), service("SRV-0001"))
    }

    @Test
    fun `a blank name is asked for`() {
        add("   ")

        assertEquals(UiMessage.SERVICE_NAME_REQUIRED, viewModel.message)
        assertNotNull(viewModel.form)
    }

    @Test
    fun `zero and unreadable prices give PRICE_INVALID and keep the form`() {
        for (price in listOf("0", "", "150rb", "150.00", "-5")) {
            add("Scaling", price)

            assertEquals(UiMessage.PRICE_INVALID, viewModel.message, price)
            assertEquals(ServiceForm("Scaling", price), viewModel.form)
            assertNull(viewModel.preview(), price)
        }
        assertEquals(5, prices.all().size)
    }

    @Test
    fun `preview reads 12,5 as $12 and 50 cents in USD`() {
        prices.changeCurrency(Currency.USD)

        viewModel.startAdd()
        viewModel.change(ServiceForm("Scaling", "12,5"))

        assertEquals(Money(1250, Currency.USD), viewModel.preview())
    }

    @Test
    fun `an unpriced service is edited from an empty price`() {
        prices.changeCurrency(Currency.USD)

        viewModel.startEdit(CONSULTATION, IndonesianStrings)
        assertEquals("", viewModel.form?.price)
        assertFalse(viewModel.hasUnsavedChanges)
        // Closing it silently would look like a price was saved.
        viewModel.save()
        assertEquals(UiMessage.PRICE_INVALID, viewModel.message)

        viewModel.change(viewModel.form!!.copy(price = "12.50"))
        viewModel.save()

        assertEquals(1250, service(CONSULTATION).price)
        assertEquals(ServiceName.Starter(ClinicService.CONSULTATION), service(CONSULTATION).name)
    }

    @Test
    fun `a price is filled in so that it reads back as the same amount`() {
        fun roundTrip(amount: Long, expected: String) {
            prices.change(CONSULTATION, ServiceName.Starter(ClinicService.CONSULTATION), amount)
            val fresh = PriceListViewModel(prices)
            fresh.startEdit(CONSULTATION, IndonesianStrings)
            assertEquals(expected, fresh.form?.price)
            assertEquals(amount, fresh.preview()?.amount)
        }
        roundTrip(150_000, "150.000")
        prices.changeCurrency(Currency.USD)
        roundTrip(5, "0.05")
        roundTrip(125_000, "1,250.00")
    }

    @Test
    fun `rows are ordered by the shown name, ignoring capitals`() {
        add("anestesi")

        assertEquals(
            listOf("anestesi", "Konsultasi", "Perawatan bulu", "Perawatan dasar", "Perawatan lanjutan", "Vaksinasi"),
            viewModel.rows(IndonesianStrings).map { IndonesianStrings.serviceName(it.name) }
        )
    }

    @Test
    fun `closing a form asks first only when something was typed`() {
        viewModel.startAdd()
        viewModel.closeForm()
        assertNull(viewModel.form)

        viewModel.startAdd()
        viewModel.change(ServiceForm("Scaling", ""))
        assertTrue(viewModel.hasUnsavedChanges)
        viewModel.closeForm()
        assertTrue(viewModel.pendingDiscard)
        viewModel.keepTyping()
        assertEquals("Scaling", viewModel.form?.name)

        viewModel.closeForm()
        viewModel.discard()
        assertNull(viewModel.form)
        assertFalse(viewModel.hasUnsavedChanges)
    }

    @Test
    fun `hiding from a form with typing asks before the typing is lost`() {
        viewModel.startEdit(GROOMING, IndonesianStrings)
        viewModel.change(viewModel.form!!.copy(price = "1"))

        viewModel.hide(GROOMING)
        assertTrue(viewModel.pendingDiscard)
        assertFalse(service(GROOMING).hidden)

        viewModel.discard()
        assertTrue(service(GROOMING).hidden)
        assertNull(viewModel.form)
        assertEquals(150_000, service(GROOMING).price)
    }
}
