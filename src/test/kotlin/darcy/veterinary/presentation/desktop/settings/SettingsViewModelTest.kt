package darcy.veterinary.presentation.desktop.settings

import darcy.veterinary.application.PriceListService
import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.Invoice
import darcy.veterinary.domain.model.toItem
import darcy.veterinary.infrastructure.memory.InMemoryInvoiceRepository
import darcy.veterinary.infrastructure.memory.InMemoryPriceListRepository
import java.time.LocalDateTime
import kotlin.test.assertTrue
import kotlin.test.assertFalse
import darcy.veterinary.domain.model.AppAppearance
import darcy.veterinary.domain.model.AppLanguage
import darcy.veterinary.domain.model.AppSettings
import darcy.veterinary.domain.model.ClinicDetails
import darcy.veterinary.domain.model.PaperSize
import darcy.veterinary.infrastructure.memory.InMemorySettingsRepository
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.repository.SettingsRepository
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SettingsViewModelTest {
    private val repository = InMemorySettingsRepository()
    private val invoices = InMemoryInvoiceRepository()
    private val prices = PriceListService(InMemoryPriceListRepository(), invoices)

    private fun saveBill() = invoices.save(
        Invoice("INV-1", "PET-1", listOf(ClinicService.CONSULTATION.toItem()), issuedAt = LocalDateTime.now())
    )

    @Test
    fun `each change is saved and a new view model loads it`() {
        val viewModel = SettingsViewModel(repository, prices)
        assertEquals(AppSettings(), viewModel.settings)

        viewModel.setLanguage(AppLanguage.ENGLISH)
        assertEquals(AppSettings(language = AppLanguage.ENGLISH), repository.load())

        viewModel.setAppearance(AppAppearance.DARK)
        val expected = AppSettings(AppLanguage.ENGLISH, AppAppearance.DARK)
        assertEquals(expected, viewModel.settings)
        assertEquals(expected, repository.load())
        assertEquals(expected, SettingsViewModel(repository, prices).settings)
    }

    @Test
    fun `changing language or appearance keeps clinic details saved meanwhile`() {
        val viewModel = SettingsViewModel(repository, prices)
        val saved = AppSettings(clinic = ClinicDetails("Melati"), printerName = "POS-80", paper = PaperSize.A5)
        repository.save(saved)

        viewModel.setLanguage(AppLanguage.ENGLISH)
        viewModel.setAppearance(AppAppearance.DARK)

        assertEquals(saved.copy(language = AppLanguage.ENGLISH, appearance = AppAppearance.DARK), repository.load())
    }

    @Test
    fun `a failed save keeps the old setting and says so in the user's own words`() {
        var fail = true
        val failing = object : SettingsRepository by repository {
            override fun save(settings: AppSettings) {
                check(!fail) { "Failed to save settings." }
                repository.save(settings)
            }
        }
        val viewModel = SettingsViewModel(failing, prices)

        viewModel.setLanguage(AppLanguage.ENGLISH)
        assertEquals(AppSettings(), viewModel.settings)
        assertEquals(UiMessage.UNEXPECTED, viewModel.message)

        fail = false
        viewModel.setLanguage(AppLanguage.ENGLISH)
        assertEquals(AppLanguage.ENGLISH, viewModel.settings.language)
        assertNull(viewModel.message)
    }

    @Test
    fun `changing currency asks first and then clears prices`() {
        val viewModel = SettingsViewModel(repository, prices)

        viewModel.askCurrency(Currency.USD)
        assertEquals(Currency.USD, viewModel.pendingCurrency)
        assertEquals(Currency.IDR, prices.currency)

        viewModel.confirmCurrency()
        assertNull(viewModel.pendingCurrency)
        assertEquals(Currency.USD, viewModel.currency)
        assertEquals(Currency.USD, prices.currency)
        assertTrue(prices.all().all { it.price == null })
    }

    @Test
    fun `dismissing keeps the currency`() {
        val viewModel = SettingsViewModel(repository, prices)

        viewModel.askCurrency(Currency.USD)
        viewModel.dismissCurrency()
        viewModel.confirmCurrency()

        assertNull(viewModel.pendingCurrency)
        assertEquals(Currency.IDR, prices.currency)
        assertEquals(100_000, prices.all().first().price)
    }

    @Test
    fun `picking the currency in use asks nothing`() {
        val viewModel = SettingsViewModel(repository, prices)

        viewModel.askCurrency(Currency.IDR)

        assertNull(viewModel.pendingCurrency)
    }

    @Test
    fun `a clinic with a bill cannot change it`() {
        saveBill()
        val viewModel = SettingsViewModel(repository, prices)

        assertTrue(viewModel.currencyLocked)
        viewModel.askCurrency(Currency.USD)
        assertNull(viewModel.pendingCurrency)
    }

    @Test
    fun `a clinic without a bill can`() {
        assertFalse(SettingsViewModel(repository, prices).currencyLocked)
    }

    @Test
    fun `a bill saved after the view model was made locks it when Pengaturan opens again`() {
        val viewModel = SettingsViewModel(repository, prices)
        saveBill()

        viewModel.refresh()

        assertTrue(viewModel.currencyLocked)
    }

    @Test
    fun `a bill saved while the question is up keeps the currency`() {
        val viewModel = SettingsViewModel(repository, prices)
        viewModel.askCurrency(Currency.USD)
        saveBill()

        viewModel.confirmCurrency()

        assertEquals(Currency.IDR, viewModel.currency)
        assertTrue(viewModel.currencyLocked)
    }
}
