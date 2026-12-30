package darcy.veterinary.presentation.desktop.access

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import darcy.veterinary.domain.model.AppSettings
import darcy.veterinary.domain.model.PaperSize
import darcy.veterinary.infrastructure.diagnostics.Errors
import darcy.veterinary.presentation.desktop.SlowWork
import darcy.veterinary.presentation.desktop.text.Strings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.print.ReceiptPrinter
import darcy.veterinary.presentation.print.ReceiptPrinting
import darcy.veterinary.presentation.print.recoveryCodeLines
import darcy.veterinary.repository.SettingsRepository

/**
 * "Cetak" beside the recovery code. Uses the clinic's printer, and lets the user pick one when there is none yet or
 * it failed. The code can always be written down instead, so nothing here holds up the setup.
 */
class CodePrinter(
    private val settings: SettingsRepository,
    private val printer: ReceiptPrinter,
    private val printing: ReceiptPrinting,
    private val work: SlowWork
) {
    /** Whether the printers and paper sizes are offered. */
    var choosing: Boolean by mutableStateOf(false)
        private set

    var printers: List<String> by mutableStateOf(emptyList())
        private set

    var searching: Boolean by mutableStateOf(false)
        private set

    var chosen: String? by mutableStateOf(null)
        private set

    var paper: PaperSize by mutableStateOf(AppSettings().paper)
        private set

    private var noneChosen by mutableStateOf(false)

    /** Whether the code is on its way. */
    val sending: Boolean
        get() = printing.isSending(ReceiptPrinting.LINES)

    /** Any job, also a receipt, has to finish before the next one. */
    val printerBusy: Boolean
        get() = printing.busy

    val message: UiMessage?
        get() = if (noneChosen) UiMessage.PRINTER_NOT_CHOSEN else printing.messageFor(ReceiptPrinting.LINES)

    /** For another code: what became of printing the last one must not stand beside it. */
    fun reset() {
        printing.forget(ReceiptPrinting.LINES)
        choosing = false
        noneChosen = false
    }

    fun choosePrinter(name: String) {
        noneChosen = false
        chosen = name
    }

    fun choosePaper(size: PaperSize) {
        paper = size
    }

    fun print(code: String, strings: Strings) {
        if (printerBusy || searching) return
        val stored = runCatching { settings.load() }.onFailure { Errors.note(it, "print") }.getOrDefault(AppSettings())
        val lines = recoveryCodeLines(stored.clinic.name, code, strings)
        val picked = chosen
        when {
            !choosing && stored.printerName != null && !failed -> printing.printLines(lines, stored)
            !choosing -> {
                choosing = true
                chosen = stored.printerName
                paper = stored.paper
                search()
            }
            picked != null && picked in printers -> {
                // Printing matters more here than keeping the choice, which Pengaturan offers again.
                // Loaded anew, so that settings that can't be read are never saved over.
                runCatching { settings.save(settings.load().copy(printerName = picked, paper = paper)) }
                    .onFailure { Errors.note(it, "print") }
                printing.printLines(lines, stored.copy(printerName = picked, paper = paper))
            }
            printers.isEmpty() -> search()
            else -> noneChosen = true
        }
    }

    private val failed: Boolean
        get() = message == UiMessage.PRINT_FAILED || message == UiMessage.PRINTER_MISSING

    private fun search() {
        searching = true
        work.run(printer::printers) { found ->
            searching = false
            found.onFailure { Errors.note(it, "print") }
            printers = found.getOrDefault(emptyList())
        }
    }
}
