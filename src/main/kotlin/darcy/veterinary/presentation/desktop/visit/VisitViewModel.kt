package darcy.veterinary.presentation.desktop.visit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import darcy.veterinary.application.BillDraft
import darcy.veterinary.application.ClinicWorkspaceFacade
import darcy.veterinary.application.PatientChartViewData
import darcy.veterinary.application.PriceListService
import darcy.veterinary.application.RecordTimelineRow
import darcy.veterinary.application.Visit
import darcy.veterinary.application.VisitService
import darcy.veterinary.domain.model.AppointmentStatus
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.InvoiceItem
import darcy.veterinary.domain.model.Money
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.PaymentStatus
import darcy.veterinary.domain.model.PricedService
import darcy.veterinary.domain.model.ServiceName
import darcy.veterinary.domain.model.sameLinesAs
import darcy.veterinary.domain.model.total
import darcy.veterinary.infrastructure.diagnostics.Errors
import darcy.veterinary.presentation.desktop.shell.PageFacts
import darcy.veterinary.presentation.desktop.text.Strings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.text.formatPriceInput
import darcy.veterinary.presentation.desktop.text.parsePrice
import java.time.Clock
import java.time.LocalDate

/** What asks for confirmation before it happens. */
enum class VisitConfirm { CLOSE_FREE, CANCEL, UNDO, ARRIVE_EARLY }

/** What the visit screen shows: the step the visit has reached, or a form opened from it. */
enum class VisitPage {
    ARRIVE,
    RESCHEDULE,
    NOTES,
    EDIT_NOTES,
    PAY,

    /** The bill is paid but the app closed before the visit was finished. */
    FINISH,
    DONE,
    CANCELLED
}

data class NotesForm(
    val diagnosis: String = "",
    val treatment: String = "",
    val notes: String = "",
    val vet: String = ""
)

/** The price of one service on this bill while it is typed. [opened] is what the box was filled with. */
data class PriceChange(
    val serviceId: String,
    val name: ServiceName,
    val normalPrice: Money,
    val opened: String,
    val text: String = opened
)

/** One visit, from its booking to its payment. The rules are in [VisitService]; this only calls them. */
class VisitViewModel(
    private val visitId: String,
    private val visits: VisitService,
    private val workspace: ClinicWorkspaceFacade,
    private val prices: PriceListService,
    private val clock: Clock = Clock.systemDefaultZone()
) {
    /** Null when the visit could not be opened. */
    var visit: Visit? by mutableStateOf(null)
        private set

    var chart: PatientChartViewData? by mutableStateOf(null)
        private set

    var canUndoClose by mutableStateOf(false)
        private set

    var message: UiMessage? by mutableStateOf(null)
        private set

    /** A form opened from the step: [VisitPage.RESCHEDULE] or [VisitPage.EDIT_NOTES]. */
    private var openForm: VisitPage? by mutableStateOf(null)

    var notes by mutableStateOf(NotesForm())
        private set

    /** The time being chosen while a booking is moved. */
    var newTime: VisitTime? by mutableStateOf(null)
        private set

    /** What the clinic has a price for and has not hidden. */
    private var billable: List<PricedService> by mutableStateOf(emptyList())
    private var currency: Currency by mutableStateOf(Currency.IDR)

    var draft by mutableStateOf(BillDraft(emptyList()))
        private set

    var serviceSearch by mutableStateOf("")

    /** Set while the price of a line is being typed. */
    var priceChange: PriceChange? by mutableStateOf(null)
        private set

    val hasPricedServices: Boolean get() = billable.isNotEmpty()

    /**
     * The services of the saved bill that have been taken off it, with the name and price they have there.
     * They can be put back even when hidden or without a price now, so that a misclick changes nothing.
     */
    private val takenOff: List<PricedService>
        get() {
            val onBill = draft.items.mapTo(HashSet()) { it.serviceId }
            return draft.saved
                .filter { it.serviceId !in onBill }
                .distinctBy { it.serviceId }
                .map { PricedService(it.serviceId, it.name, it.price) }
        }

    val hasServicesToPick: Boolean get() = hasPricedServices || takenOff.isNotEmpty()

    /** What the typed price is read as, or null while it cannot be used. */
    val pricePreview: Money?
        get() = priceChange?.let { change -> parsePrice(change.text, total.currency)?.let { Money(it, total.currency) } }

    private val priceTyped: Boolean get() = priceChange?.let { it.text != it.opened } == true

    var pendingConfirm: VisitConfirm? by mutableStateOf(null)
        private set

    /** How the bill is paid. Null until the user picks one, also for a saved bill and after a payment is undone. */
    var method: PaymentMethod? by mutableStateOf(null)
        private set

    var undoReason by mutableStateOf("")
        private set

    /** Closed without charge, so reopening it undoes no payment. */
    val closedFree: Boolean get() = visit?.bill == null

    /** What was asked for while a form had unsaved typing, kept until the user answers. */
    private var waiting: (() -> Unit)? by mutableStateOf(null)

    val pendingDiscard: Boolean get() = waiting != null

    /** Whether the pet's warnings and past records are open beside the step. */
    var historyOpen by mutableStateOf(false)

    val knownVets: List<String> = runCatching { visits.knownVets() }.getOrDefault(emptyList())

    val page: VisitPage?
        get() {
            val current = visit ?: return null
            return openForm ?: when (current.appointment.status) {
                AppointmentStatus.SCHEDULED -> VisitPage.ARRIVE
                AppointmentStatus.WAITING -> VisitPage.NOTES
                AppointmentStatus.AWAITING_PAYMENT ->
                    if (current.bill?.paymentStatus == PaymentStatus.PAID) VisitPage.FINISH else VisitPage.PAY
                AppointmentStatus.COMPLETED -> VisitPage.DONE
                AppointmentStatus.CANCELLED -> VisitPage.CANCELLED
            }
        }

    /** The pet's other medical records, newest first. */
    val pastRecords: List<RecordTimelineRow>
        get() = chart?.records.orEmpty().filter { it.id != visit?.record?.id }

    val warning: UiMessage?
        get() = UiMessage.TIME_TAKEN_WARNING.takeIf { page == VisitPage.RESCHEDULE && newTime?.taken == true }

    /** The services as picked, or as saved when nothing was changed. */
    val lines: List<InvoiceItem> get() = if (billChanged) draft.items else savedLines()

    val total: Money get() = lines.total(visit?.bill?.currency ?: currency)

    /** Services for nothing. There is nothing to pay, so no method is asked, and the visit is closed without charge. */
    val isForFree: Boolean get() = lines.isNotEmpty() && total.amount == 0L

    /** For the Pomeranian. Null on the other steps, and beside something that went wrong. */
    val facts: PageFacts.Pay?
        get() = PageFacts.Pay(methodChosen = method != null, payable = lines.isNotEmpty() && !isForFree)
            .takeIf { page == VisitPage.PAY && (message == null || message == UiMessage.SAVED) }

    val hasUnsavedChanges: Boolean
        get() = formChanged || billChanged || priceTyped || undoReason.isNotBlank()

    private val billChanged: Boolean
        get() {
            val current = visit ?: return false
            return current.appointment.status == AppointmentStatus.AWAITING_PAYMENT &&
                current.bill?.paymentStatus != PaymentStatus.PAID &&
                draft.changed
        }

    private val formChanged: Boolean
        get() = when (page) {
            VisitPage.NOTES, VisitPage.EDIT_NOTES -> notes != savedNotes()
            VisitPage.RESCHEDULE -> newTime?.changed == true
            else -> false
        }

    init {
        try {
            load()
            resetForm()
            resetBill()
        } catch (error: Exception) {
            Errors.note(error)
            visit = null
            message = UiMessage.LOAD_FAILED
        }
    }

    private val bookedForLater: Boolean
        get() = visit?.appointment?.scheduledAt?.toLocalDate()?.let { it > LocalDate.now(clock) } == true

    /** Before the booked day the booked time is replaced by now, so that is asked first. */
    fun arrive() {
        if (page != VisitPage.ARRIVE) return
        if (bookedForLater) {
            ask(VisitConfirm.ARRIVE_EARLY)
        } else {
            act { visits.markArrived(visitId) }
        }
    }

    // Moving a booking

    fun startReschedule() {
        val booking = visit?.appointment ?: return
        if (page != VisitPage.ARRIVE) return
        message = null
        newTime = VisitTime(visits, clock, exceptVisitId = visitId, current = booking.scheduledAt)
        openForm = VisitPage.RESCHEDULE
    }

    fun changeDate(day: LocalDate) {
        message = null
        newTime?.changeDate(day)
    }

    fun changeTime(text: String) {
        message = null
        newTime?.changeText(text)
    }

    fun saveReschedule() {
        val time = newTime ?: return
        message = time.problem()
        val at = time.at
        if (message == null && at != null) saveForm { visits.reschedule(visitId, at) }
    }

    // Notes

    /** Opens the notes of a visit that is past that step, to correct them or to add skipped ones. */
    fun editNotes() {
        if (page != VisitPage.PAY && page != VisitPage.FINISH && page != VisitPage.DONE) return
        message = null
        // Whoever comes back to the bill starts with nothing picked.
        method = null
        openForm = VisitPage.EDIT_NOTES
    }

    fun changeNotes(form: NotesForm) {
        message = null
        notes = form
    }

    fun saveNotes() {
        val correcting = page == VisitPage.EDIT_NOTES
        if (!correcting && page != VisitPage.NOTES) return
        val form = notes
        message = when {
            form.diagnosis.isBlank() -> UiMessage.DIAGNOSIS_REQUIRED
            form.treatment.isBlank() -> UiMessage.TREATMENT_REQUIRED
            else -> null
        }
        if (message != null) return
        // Nothing typed, so nothing to keep an earlier version of.
        if (correcting && !formChanged) return resetForm()
        val save: () -> Unit = { visits.saveNotes(visitId, form.diagnosis, form.treatment, form.notes, form.vet) }
        if (correcting) saveForm(save) else act(action = save)
    }

    fun skipNotes() {
        if (page == VisitPage.NOTES) leaveForm { act { visits.skipNotes(visitId) } }
    }

    /** Back from a form to the step it was opened from. */
    fun closeForm() = leaveForm {
        message = null
        resetForm()
    }

    fun discard() {
        val action = waiting ?: return
        waiting = null
        action()
    }

    fun keepTyping() {
        waiting = null
    }

    // The bill

    /**
     * Services that can be put on the bill and are not on it: those taken off the saved bill, and the clinic's
     * priced ones. Matching the search, by the name shown.
     */
    fun offered(strings: Strings): List<PricedService> {
        val onBill = draft.items.mapTo(HashSet()) { it.serviceId }
        return (takenOff + billable)
            .distinctBy { it.id }
            .filter { it.id !in onBill && matches(it.name, strings) }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { strings.serviceName(it.name) })
    }

    /** Whether the search finds [name], as it is shown. */
    fun matches(name: ServiceName, strings: Strings): Boolean =
        strings.serviceName(name).contains(serviceSearch.trim(), ignoreCase = true)

    fun add(serviceId: String) = changeBill {
        if (it.items.any { line -> line.serviceId == serviceId }) {
            it.addOne(serviceId)
        } else {
            val service = (takenOff + billable).firstOrNull { service -> service.id == serviceId }
                ?: return@changeBill it
            // The search has found what it was for.
            serviceSearch = ""
            it.add(service)
        }
    }

    fun remove(serviceId: String) = changeBill { it.removeOne(serviceId) }

    fun startPriceChange(serviceId: String) {
        if (page != VisitPage.PAY) return
        val line = draft.items.firstOrNull { it.serviceId == serviceId } ?: return
        message = null
        val price = formatPriceInput(Money(line.price, total.currency))
        priceChange = PriceChange(serviceId, line.name, Money(line.normalPrice, total.currency), price)
    }

    fun changePriceText(text: String) {
        message = null
        priceChange = priceChange?.copy(text = text)
    }

    fun savePrice() {
        val change = priceChange ?: return
        // Left as it was, nothing is set: two lines for one service may have two prices.
        if (change.text == change.opened) return closePrice()
        val price = pricePreview
        if (price == null) {
            message = UiMessage.BILL_PRICE_INVALID
            return
        }
        changeBill { it.setPrice(change.serviceId, price.amount) }
        closePrice()
    }

    fun useNormalPrice(serviceId: String) {
        changeBill { it.useNormalPrice(serviceId) }
        closePrice()
    }

    /** Takes the price box away, asking first when something was typed into it. */
    fun dismissPrice() {
        if (priceTyped) waiting = ::closePrice else closePrice()
    }

    private fun closePrice() {
        priceChange = null
        message = null
    }

    /**
     * Saves the bill, marks that it will be paid later and leaves the visit unpaid. False, with the reason in
     * [message], when that failed. The mark is only set once the bill is saved.
     */
    fun payLater(): Boolean = saveBill { visits.markPayLater(visitId) }

    fun chooseMethod(method: PaymentMethod) {
        if (page != VisitPage.PAY) return
        message = null
        this.method = method
    }

    /**
     * Pays exactly what the page shows, with the chosen [method]. False, with the reason in [message], when nothing or
     * not all of it was done. When the stored bill is no longer the one the page was made from, nothing is paid.
     */
    fun pay(): Boolean {
        if (page != VisitPage.PAY) return false
        val shown = lines
        val amount = total
        val chosen = method
        // Checked before saving, so that nothing has changed when it is refused.
        val problem = when {
            shown.isEmpty() -> UiMessage.SERVICE_REQUIRED
            isForFree -> UiMessage.TOTAL_ZERO
            chosen == null -> UiMessage.METHOD_REQUIRED
            else -> null
        }
        if (problem != null || chosen == null) {
            message = problem
            return false
        }
        val known = visit?.bill
        var isOther = false
        val paid = act {
            val stored = visits.get(visitId).bill
            isOther = stored?.id != known?.id || stored?.paymentStatus != known?.paymentStatus
            check(!isOther) { "The bill is not the one that was shown." }
            isOther = visits.saveBill(visitId, shown).total() != amount
            check(!isOther) { "The total is not the one that was shown." }
            visits.pay(visitId, chosen)
        }
        if (paid) return true
        if (isOther) {
            // What was picked was meant for the other amount.
            resetBill()
            if (page == VisitPage.PAY) message = UiMessage.BILL_CHANGED
        } else if (visit?.bill?.items?.sameLinesAs(shown) == true) {
            // It was saved before it went wrong, so there is nothing left to save.
            draft = BillDraft(savedLines())
        }
        return false
    }

    /** Finishes a visit whose bill was already paid. */
    fun finish() {
        if (page == VisitPage.FINISH) act { visits.finish(visitId) }
    }

    // Questions

    /** Puts [question] to the user, if it applies to the visit as it is now. */
    fun ask(question: VisitConfirm) {
        val applies = when (question) {
            VisitConfirm.CLOSE_FREE -> page == VisitPage.NOTES || page == VisitPage.PAY
            VisitConfirm.CANCEL -> page == VisitPage.ARRIVE || page == VisitPage.NOTES || page == VisitPage.PAY
            VisitConfirm.UNDO -> page == VisitPage.DONE && canUndoClose
            VisitConfirm.ARRIVE_EARLY -> page == VisitPage.ARRIVE && bookedForLater
        }
        if (!applies) return
        message = null
        pendingConfirm = question
    }

    fun changeUndoReason(text: String) {
        message = null
        undoReason = text
    }

    /** Takes the question back, asking first when a reason was typed into it. */
    fun dismiss() {
        if (undoReason.isBlank()) closeQuestion() else waiting = ::closeQuestion
    }

    private fun closeQuestion() {
        pendingConfirm = null
        undoReason = ""
        message = null
    }

    fun confirm() {
        val question = pendingConfirm ?: return
        val reason = undoReason
        if (question == VisitConfirm.UNDO && reason.isBlank()) {
            message = if (closedFree) UiMessage.REOPEN_REASON_REQUIRED else UiMessage.UNDO_REASON_REQUIRED
            return
        }
        // Closed before anything is done, so a second press finds no question to answer.
        closeQuestion()
        when (question) {
            VisitConfirm.CLOSE_FREE -> act { visits.closeWithoutCharge(visitId) }
            VisitConfirm.CANCEL -> act { visits.cancel(visitId) }
            VisitConfirm.UNDO -> act { visits.undoClose(visitId, reason) }
            VisitConfirm.ARRIVE_EARLY -> act { visits.markArrived(visitId) }
        }
    }

    private fun changeBill(change: (BillDraft) -> BillDraft) {
        if (page != VisitPage.PAY) return
        message = null
        draft = change(draft)
        // Nothing is asked for nothing, and a price that comes back is another bill to agree on.
        if (total.amount == 0L) method = null
    }

    private fun saveBill(afterwards: () -> Unit): Boolean {
        if (page != VisitPage.PAY) return false
        val bill = lines
        if (bill.isEmpty()) {
            message = UiMessage.SERVICE_REQUIRED
            return false
        }
        return act {
            visits.saveBill(visitId, bill)
            afterwards()
        }
    }

    /** Saves an opened form and returns to the step. Services picked but not saved stay picked. */
    private fun saveForm(save: () -> Unit) {
        if (act(keepBill = true, action = save) && visit != null) message = UiMessage.SAVED
    }

    private fun leaveForm(action: () -> Unit) {
        if (formChanged) waiting = action else action()
    }

    /**
     * Runs [action] and shows the visit as it then is. When it fails, the visit is read again too, because it may
     * have changed, but what was typed is kept as long as the visit is still on the same step.
     */
    private fun act(keepBill: Boolean = false, action: () -> Unit): Boolean {
        message = null
        val before = visit?.appointment?.status
        try {
            action()
        } catch (error: Exception) {
            Errors.note(error)
            runCatching { load() }
            if (visit?.appointment?.status != before) {
                resetForm()
                resetBill()
            }
            message = UiMessage.UNEXPECTED
            return false
        }
        try {
            load()
            resetForm()
            if (!keepBill) resetBill()
        } catch (error: Exception) {
            Errors.note(error)
            // It was saved, so don't show the step as if it wasn't.
            visit = null
            message = UiMessage.LOAD_FAILED
        }
        return true
    }

    private fun load() {
        val current = visits.get(visitId)
        chart = workspace.patientChart(current.appointment.petId)
        canUndoClose = visits.canUndoClose(visitId)
        billable = prices.billable()
        currency = prices.currency
        visit = current
    }

    private fun resetForm() {
        openForm = null
        newTime = null
        notes = savedNotes()
    }

    private fun resetBill() {
        draft = BillDraft(savedLines())
        serviceSearch = ""
        priceChange = null
        method = null
    }

    private fun savedNotes(): NotesForm {
        val record = visit?.record
            ?: return NotesForm(vet = visit?.appointment?.veterinarianName.orEmpty())
        return NotesForm(record.diagnosis, record.treatment, record.notes, record.veterinarianName.orEmpty())
    }

    private fun savedLines(): List<InvoiceItem> = visit?.bill?.items.orEmpty()
}
