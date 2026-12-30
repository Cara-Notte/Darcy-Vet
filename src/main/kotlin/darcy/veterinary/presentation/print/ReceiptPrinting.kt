package darcy.veterinary.presentation.print

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import darcy.veterinary.application.Receipt
import darcy.veterinary.application.ReceiptService
import darcy.veterinary.domain.model.AppSettings
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.PaperSize
import darcy.veterinary.infrastructure.diagnostics.Errors
import darcy.veterinary.presentation.desktop.text.Strings
import darcy.veterinary.presentation.desktop.text.UiMessage
import java.time.LocalDateTime
import java.util.concurrent.Executors

/** One thread, so that jobs go out in turn. A daemon, so that a stuck printer can't keep the app open. */
private val printThread = Executors.newSingleThreadExecutor { task ->
    Thread(task, "receipt-printing").apply { isDaemon = true }
}

fun onPrintThread(task: () -> Unit) = printThread.execute(task)

/** Lives as long as the app. One job at a time. */
class ReceiptPrinting(
    private val receipts: ReceiptService,
    private val printer: ReceiptPrinter,
    private val settings: () -> AppSettings,
    private val background: (() -> Unit) -> Unit = ::onPrintThread
) {
    var busy: Boolean by mutableStateOf(false)
        private set

    var message: UiMessage? by mutableStateOf(null)
        private set

    /** How many jobs have gone out, so that a button can tell that a click has just started one. */
    var started: Int by mutableStateOf(0)
        private set

    /** The bill of the job that is out, or of the last one. Null for a sample, [LINES] for [printLines]. */
    private var bill: String? by mutableStateOf(null)

    /** Whether the job that is out is for [invoiceId]; null asks about a sample, and [LINES] about [printLines]. */
    fun isSending(invoiceId: String?): Boolean = busy && bill == invoiceId

    /** What became of the last job, if it was for [invoiceId]; null asks about a sample, and [LINES] about [printLines]. */
    fun messageFor(invoiceId: String?): UiMessage? = message.takeIf { bill == invoiceId }

    /** What has to be set up before anything can be printed. */
    fun missingSetup(): UiMessage? =
        // Settings that can't be read are left for printing to report.
        runCatching { missingIn(settings()) }.getOrNull()

    fun print(invoiceId: String, strings: Strings) =
        send(invoiceId, strings, settings) { receipts.receiptFor(invoiceId, it.clinic) }

    /** A made-up receipt, printed as [settings] say, which need not be saved ones. */
    fun printSample(settings: AppSettings, currency: Currency, strings: Strings) =
        send(null, strings, { settings }) { receipts.sample(it.clinic, currency, LocalDateTime.now()) }

    /** Prints something that is no receipt, such as the recovery code. The clinic's name isn't needed for it. */
    fun printLines(lines: List<ReceiptLine>, settings: AppSettings) {
        if (busy) return
        bill = LINES
        message = null
        val printerName = settings.printerName
        if (printerName == null) message = UiMessage.PRINTER_NOT_CHOSEN else sendOut(lines, settings.paper, printerName)
    }

    fun clearMessage() {
        message = null
    }

    /** For a payment that is taken back: nothing said about its receipt holds any more, even if still to come. */
    fun forget(invoiceId: String) {
        if (bill != invoiceId) return
        bill = NO_BILL
        message = null
    }

    private fun send(
        invoiceId: String?,
        strings: Strings,
        settings: () -> AppSettings,
        read: (AppSettings) -> Receipt
    ) {
        if (busy) return
        bill = invoiceId
        message = null
        val current: AppSettings
        val receipt: Receipt
        // Read here and not in the background: a bill may get its number now, and a number taken while a
        // payment is being saved could make the payment fail.
        try {
            current = settings()
            missingIn(current)?.let {
                message = it
                return
            }
            receipt = read(current)
        } catch (error: Exception) {
            Errors.note(error, "print")
            message = UiMessage.PRINT_FAILED
            return
        }
        sendOut(receiptLines(receipt, strings), current.paper, checkNotNull(current.printerName))
    }

    private fun sendOut(lines: List<ReceiptLine>, paper: PaperSize, printerName: String) {
        busy = true
        started++
        background {
            var outcome = UiMessage.PRINT_FAILED
            try {
                printer.print(ReceiptPrintable(lines, paper), printerName)
                outcome = UiMessage.SENT_TO_PRINTER
            } catch (_: PrinterMissingException) {
                // It is off or was taken away, which happens in every clinic.
                outcome = UiMessage.PRINTER_MISSING
            } catch (error: Exception) {
                // Also said by the message below.
                Errors.note(error, "print")
            } finally {
                message = outcome
                busy = false
            }
        }
    }

    private fun missingIn(settings: AppSettings): UiMessage? = when {
        settings.clinic.name.isBlank() -> UiMessage.CLINIC_NAME_MISSING
        settings.printerName == null -> UiMessage.PRINTER_NOT_CHOSEN
        else -> null
    }

    companion object {
        /** Stands in for a bill's ID where [printLines] is meant. */
        const val LINES = "lines"

        /** No bill has this ID, so a result kept under it is shown nowhere. */
        private const val NO_BILL = ""
    }
}
