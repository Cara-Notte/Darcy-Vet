package darcy.veterinary.presentation.desktop.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import darcy.veterinary.application.PriceListService
import darcy.veterinary.domain.model.AppAppearance
import darcy.veterinary.domain.model.AppLanguage
import darcy.veterinary.domain.model.AppSettings
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.clinicName
import darcy.veterinary.infrastructure.diagnostics.Errors
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.repository.SettingsRepository

/** How many services are offered, and what they are priced in. */
class PriceSummary(val services: Int, val unpriced: Int, val currency: Currency)

/** The language and appearance in use, and the clinic's currency. The whole window follows [settings]. */
class SettingsViewModel(
    private val repository: SettingsRepository,
    private val prices: PriceListService
) {
    var settings: AppSettings by mutableStateOf(repository.load())
        private set

    /** Empty until the clinic has one. */
    val clinicName: String
        get() = clinicName(settings.clinic.name)

    var message: UiMessage? by mutableStateOf(null)
        private set

    var currency by mutableStateOf(Currency.IDR)
        private set

    var currencyLocked by mutableStateOf(false)
        private set

    /** The currency asked for, while the question about clearing the prices is up. */
    var pendingCurrency: Currency? by mutableStateOf(null)
        private set

    init {
        refresh()
    }

    /** For the row of the price list, or null when it can't be read. */
    fun priceSummary(): PriceSummary? = try {
        val shown = prices.all().filter { !it.hidden }
        PriceSummary(shown.size, shown.count { it.price == null }, prices.currency)
    } catch (error: Exception) {
        Errors.note(error)
        null
    }

    /** For a page that opens: what another one had to say is not news there. */
    fun clearMessage() {
        message = null
    }

    /** Called each time the page opens, as a bill may have been saved since the last time. */
    fun refresh() {
        pendingCurrency = null
        message = null
        readCurrency()
    }

    fun askCurrency(to: Currency) {
        message = null
        readCurrency()
        if (message == null && !currencyLocked && to != currency) pendingCurrency = to
    }

    fun confirmCurrency() {
        val to = pendingCurrency ?: return
        pendingCurrency = null
        val error = runCatching { prices.changeCurrency(to) }.exceptionOrNull()
        readCurrency()
        // When a bill has appeared meanwhile, the reason under the choice says why nothing changed.
        if (error != null && !currencyLocked) {
            Errors.note(error)
            message = UiMessage.UNEXPECTED
        }
    }

    fun dismissCurrency() {
        pendingCurrency = null
    }

    private fun readCurrency() {
        try {
            currency = prices.currency
            currencyLocked = prices.isCurrencyLocked()
        } catch (error: Exception) {
            Errors.note(error)
            message = UiMessage.LOAD_FAILED
        }
    }

    fun setLanguage(language: AppLanguage) = save { it.copy(language = language) }

    fun setAppearance(appearance: AppAppearance) = save { it.copy(appearance = appearance) }

    /** False when it could not be saved. */
    fun saveClinicName(name: String): Boolean {
        save { it.copy(clinic = it.clinic.copy(name = name)) }
        return message == null
    }

    /** After another page has saved settings, such as the clinic's name, which the whole window follows. */
    fun reload() {
        try {
            settings = repository.load()
        } catch (error: Exception) {
            Errors.note(error)
        }
    }

    private fun save(change: (AppSettings) -> AppSettings) {
        message = try {
            // Changes what is stored now, as other pages save settings this one may not have seen.
            val changed = change(repository.load())
            repository.save(changed)
            settings = changed
            null
        } catch (error: Exception) {
            Errors.note(error)
            UiMessage.UNEXPECTED
        }
    }
}
