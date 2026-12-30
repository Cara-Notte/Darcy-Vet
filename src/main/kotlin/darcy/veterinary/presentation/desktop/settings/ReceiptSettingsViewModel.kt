package darcy.veterinary.presentation.desktop.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import darcy.veterinary.domain.model.AppSettings
import darcy.veterinary.domain.model.ClinicDetails
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.PaperSize
import darcy.veterinary.domain.model.clinicName
import darcy.veterinary.domain.model.clinicNameBox
import darcy.veterinary.infrastructure.diagnostics.Errors
import darcy.veterinary.presentation.desktop.text.Strings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.print.ReceiptPrinter
import darcy.veterinary.presentation.print.ReceiptPrinting
import darcy.veterinary.repository.SettingsRepository
import kotlin.concurrent.thread

/** The boxes and choices of the page. A null [closing] is the default line, which was not touched. */
data class ReceiptForm(
    val name: String,
    val address: String,
    val phone: String,
    val closing: String?,
    val printerName: String?,
    val paper: PaperSize
)

/** A thread of its own, so that a stuck print job doesn't keep the list of printers from being read. */
private fun onNewThread(task: () -> Unit) {
    thread(isDaemon = true, name = "printer-list", block = task)
}

/** What a receipt says about the clinic, and where and on what paper it is printed. */
class ReceiptSettingsViewModel(
    private val repository: SettingsRepository,
    private val printer: ReceiptPrinter,
    private val printing: ReceiptPrinting,
    private val currency: () -> Currency,
    /** Why the user was sent here, if they were. */
    notice: UiMessage? = null,
    /** For the rest of the window, which shows the clinic's name. */
    private val onSaved: () -> Unit = {},
    private val background: (() -> Unit) -> Unit = ::onNewThread
) {
    var notice: UiMessage? by mutableStateOf(notice)
        private set

    /** Null when the settings could not be read, so that nothing can be saved over them. */
    var form: ReceiptForm? by mutableStateOf(null)
        private set

    /** The form as it was last read or saved. */
    private var saved: ReceiptForm? by mutableStateOf(null)

    /** How saving, or reading the settings, went. */
    var message: UiMessage? by mutableStateOf(null)
        private set

    /** How often saving was refused for want of a name, each of which brings the name's box back into view. */
    var nameRefusals: Int by mutableStateOf(0)
        private set

    /** A sample that could not even be handed to [printing]. */
    private var sampleNotStarted by mutableStateOf(false)

    private var printers: List<String>? by mutableStateOf(null)

    var printersFailed: Boolean by mutableStateOf(false)
        private set

    val searching: Boolean
        get() = printers == null

    /** How the sample went. Kept apart from [message], so that saving cannot hide a failure that comes later. */
    val printMessage: UiMessage?
        get() = if (sampleNotStarted) UiMessage.PRINT_FAILED else printing.messageFor(null)

    /** Whether a sample is on its way. */
    val sending: Boolean
        get() = printing.isSending(null)

    /** Any job, also a bill's, has to finish before the next one. */
    val printerBusy: Boolean
        get() = printing.busy

    val hasUnsavedChanges: Boolean
        get() = form != saved

    /** The printers found, and the chosen one also when it is not among them. */
    val printerChoices: List<String>
        get() {
            val found = printers.orEmpty()
            val chosen = form?.printerName
            return if (chosen == null || chosen in found) found else found + chosen
        }

    init {
        // What an earlier job said belongs to where it was sent from.
        printing.clearMessage()
        try {
            val settings = repository.load()
            val clinic = settings.clinic
            saved = ReceiptForm(
                clinic.name, clinic.address, clinic.phone, clinic.closing, settings.printerName, settings.paper
            )
            form = saved
        } catch (error: Exception) {
            Errors.note(error)
            message = UiMessage.LOAD_FAILED
        }
    }

    /**
     * Looks for the printers. Once the page is there, and not while it is being made: what another thread sets on a
     * view model that Compose is still making can be lost, and then the page would look for printers for ever.
     */
    fun findPrinters() {
        background {
            var found = emptyList<String>()
            var read = false
            try {
                found = printer.printers()
                read = true
            } catch (error: Exception) {
                // Also said on the page.
                Errors.note(error, "print")
            } finally {
                printersFailed = !read
                printers = found
            }
        }
    }

    /** Whether the list is there and [name] is not in it. */
    fun isNotFound(name: String): Boolean = printers?.contains(name) == false

    fun change(form: ReceiptForm) {
        message = null
        // Only what typing puts right. What became of a job stays, as it may have just arrived.
        if (printing.messageFor(null) in SETUP_MESSAGES) printing.clearMessage()
        // A name that was stored longer than a new one may be is left alone until it is changed itself.
        this.form = if (form.name == this.form?.name) form else form.copy(name = clinicNameBox(form.name))
    }

    fun save() {
        val typed = form?.trimmed() ?: return
        // The app always shows a name.
        if (clinicName(typed.name).isEmpty()) {
            nameRefusals++
            message = UiMessage.CLINIC_NAME_EMPTY
            return
        }
        message = try {
            // Changes what is stored now, as other pages save settings this one may not have seen.
            repository.save(typed.appliedTo(repository.load()))
            form = typed
            saved = typed
            notice = null
            onSaved()
            UiMessage.SAVED
        } catch (error: Exception) {
            Errors.note(error)
            UiMessage.UNEXPECTED
        }
    }

    /** Tries the printer with what is on the page, saved or not. */
    fun printSample(strings: Strings) {
        val typed = form?.trimmed() ?: return
        message = null
        sampleNotStarted = false
        // The result says what is still missing, so the reason for coming here would only repeat it.
        notice = null
        try {
            printing.printSample(typed.appliedTo(repository.load()), currency(), strings)
        } catch (error: Exception) {
            Errors.note(error, "print")
            sampleNotStarted = true
        }
    }

    private fun ReceiptForm.trimmed() = copy(
        name = if (name == saved?.name) name else clinicName(name),
        address = address.trim(), phone = phone.trim(), closing = closing?.trim()
    )

    private fun ReceiptForm.appliedTo(settings: AppSettings) = settings.copy(
        clinic = ClinicDetails(name, address, phone, closing),
        printerName = printerName,
        paper = paper
    )

    private companion object {
        private val SETUP_MESSAGES = setOf(UiMessage.CLINIC_NAME_MISSING, UiMessage.PRINTER_NOT_CHOSEN)
    }
}
