package darcy.veterinary.presentation.desktop.components

import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.theme.DarcyTheme
import darcy.veterinary.presentation.print.ReceiptPrinting

/**
 * Prints the receipt of one paid bill. When something has to be set up first, [onSetup] hears what.
 * Locked while any job is out, as only one goes out at a time.
 */
@Composable
fun PrintReceiptButton(
    invoiceId: String,
    printing: ReceiptPrinting,
    modifier: Modifier = Modifier,
    onSetup: (UiMessage) -> Unit
) {
    val strings = LocalStrings.current
    QuietButton(
        strings.printReceipt,
        {
            val missing = printing.missingSetup()
            if (missing == null) printing.print(invoiceId, strings) else onSetup(missing)
        },
        enabled = !printing.busy,
        // A job can be over before the second click of a double-click, which would then print again.
        modifier = modifier.ignoreSecondClick { printing.started }
    )
}

/**
 * Why the button of at least one of these bills is locked, when it is for a receipt that is not its own.
 * One line for all of them.
 */
@Composable
fun PrinterTaken(invoiceIds: List<String>, printing: ReceiptPrinting) {
    if (!printing.busy || invoiceIds.all(printing::isSending)) return
    Text(LocalStrings.current.sendingAnotherReceipt, color = DarcyTheme.colors.textSecondary)
}

/** That the receipt of this bill is on its way, or what became of it. Nothing for other bills. */
@Composable
fun PrintStatus(invoiceId: String, printing: ReceiptPrinting) {
    val strings = LocalStrings.current
    val colors = DarcyTheme.colors
    val message = printing.messageFor(invoiceId)
    if (printing.isSending(invoiceId)) {
        Text(strings.sendingToPrinter, color = colors.textSecondary)
    } else if (message != null) {
        val sent = message == UiMessage.SENT_TO_PRINTER
        Text(strings.message(message), color = if (sent) colors.textPrimary else colors.warning)
    }
}
