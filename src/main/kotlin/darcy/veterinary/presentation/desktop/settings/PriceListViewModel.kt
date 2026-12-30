package darcy.veterinary.presentation.desktop.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import darcy.veterinary.application.PriceListService
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.Money
import darcy.veterinary.domain.model.PricedService
import darcy.veterinary.domain.model.ServiceName
import darcy.veterinary.infrastructure.diagnostics.Errors
import darcy.veterinary.presentation.desktop.text.EnglishStrings
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.desktop.text.Strings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.text.formatPriceInput
import darcy.veterinary.presentation.desktop.text.parsePrice

/** The boxes of the form for one service, as typed. */
data class ServiceForm(val name: String = "", val price: String = "")

/** The clinic's services and prices, and the form for adding or changing one. */
class PriceListViewModel(private val prices: PriceListService) {
    private var services: List<PricedService> by mutableStateOf(emptyList())

    var currency by mutableStateOf(Currency.IDR)
        private set

    var showHidden by mutableStateOf(false)

    /** Null when no form is open. */
    var form: ServiceForm? by mutableStateOf(null)
        private set

    /** The service the form changes, or null when it adds one. */
    var editing: PricedService? by mutableStateOf(null)
        private set

    var message: UiMessage? by mutableStateOf(null)
        private set

    /** What is done if the typing may be thrown away, kept while that is asked. */
    private var afterDiscard: (() -> Unit)? by mutableStateOf(null)

    val pendingDiscard: Boolean
        get() = afterDiscard != null

    /** The form as it was opened, to tell whether anything was typed. */
    private var opened = ServiceForm()

    val hasUnsavedChanges: Boolean
        get() = form != null && form != opened

    val hasHiddenServices: Boolean
        get() = services.any { it.hidden }

    init {
        reload()
    }

    /** Also after the currency was changed, which clears every price. */
    fun reload() {
        try {
            currency = prices.currency
            services = prices.all()
        } catch (error: Exception) {
            Errors.note(error)
            message = UiMessage.LOAD_FAILED
        }
    }

    fun rows(strings: Strings): List<PricedService> = services
        .filter { showHidden || !it.hidden }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { strings.serviceName(it.name) })

    /** What the typed price is read as, or null while it cannot be saved. */
    fun preview(): Money? {
        val typed = form ?: return null
        return parsePrice(typed.price, currency)?.takeIf { it > 0 }?.let { Money(it, currency) }
    }

    /** For an action elsewhere on the page, which has its own thing to say. */
    fun clearMessage() {
        message = null
    }

    fun startAdd() = open(null, ServiceForm())

    /** [strings] gives the name the form is filled in with. */
    fun startEdit(id: String, strings: Strings) {
        val service = services.firstOrNull { it.id == id } ?: return
        val price = service.price?.let { formatPriceInput(Money(it, currency)) }.orEmpty()
        open(service, ServiceForm(strings.serviceName(service.name), price))
    }

    fun change(form: ServiceForm) {
        message = null
        this.form = form
    }

    fun save() {
        val typed = form ?: return
        val service = editing
        message = null
        // Nothing to save. A service still without a price is told so instead of closing.
        if (service?.price != null && !hasUnsavedChanges) {
            close()
            return
        }
        val name = typed.name.trim()
        if (name.isEmpty()) {
            message = UiMessage.SERVICE_NAME_REQUIRED
            return
        }
        val price = preview()?.amount
        if (price == null) {
            message = UiMessage.PRICE_INVALID
            return
        }
        // An untouched name stays the service's own, so that a starting service keeps being translated.
        val saved = if (service != null && name == opened.name.trim()) service.name else ServiceName.Typed(name)
        attempt {
            if (service?.hidden != true && isTaken(saved, service?.id)) {
                message = UiMessage.SERVICE_NAME_TAKEN
                return@attempt
            }
            if (service == null) prices.add(name, price) else prices.change(service.id, saved, price)
            close()
            showSaved()
        }
    }

    /** Takes a service off new bills. From its form, typing that would be lost is asked about first. */
    fun hide(id: String) = unlessTyped {
        attempt {
            prices.setHidden(id, true)
            close()
            showSaved()
        }
    }

    fun show(id: String) {
        message = null
        attempt {
            val service = prices.all().first { it.id == id }
            if (isTaken(service.name, id)) {
                message = UiMessage.SERVICE_NAME_TAKEN
                return@attempt
            }
            prices.setHidden(id, false)
            showSaved()
        }
    }

    /** Back from the form to the list, asking first when something was typed. */
    fun closeForm() = unlessTyped(::close)

    fun discard() {
        val action = afterDiscard ?: return
        afterDiscard = null
        action()
    }

    fun keepTyping() {
        afterDiscard = null
    }

    private fun unlessTyped(action: () -> Unit) {
        if (hasUnsavedChanges) afterDiscard = action else action()
    }

    private fun open(service: PricedService?, filled: ServiceForm) {
        message = null
        editing = service
        opened = filled
        form = filled
    }

    private fun close() {
        message = null
        form = null
        editing = null
    }

    private fun attempt(action: () -> Unit) {
        try {
            action()
        } catch (error: Exception) {
            Errors.note(error)
            message = UiMessage.UNEXPECTED
        }
    }

    private fun showSaved() {
        services = prices.all()
        message = UiMessage.SAVED
    }

    /** Whether a visible service other than [id] is called this in either language. */
    private fun isTaken(name: ServiceName, id: String?): Boolean {
        val wanted = spellings(name)
        return prices.all().any { !it.hidden && it.id != id && spellings(it.name).any(wanted::contains) }
    }

    private fun spellings(name: ServiceName): List<String> =
        listOf(IndonesianStrings, EnglishStrings).map { it.serviceName(name).trim().lowercase() }
}
