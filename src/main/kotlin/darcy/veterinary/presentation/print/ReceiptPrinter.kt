package darcy.veterinary.presentation.print

/** The chosen printer isn't among those the computer has. */
class PrinterMissingException(name: String) : RuntimeException("Printer $name was not found.")

/** The printers of this computer. Both calls may take a long time when a network printer is off. */
interface ReceiptPrinter {
    fun printers(): List<String>

    /** @throws PrinterMissingException when there is no printer called [printerName]. */
    fun print(printable: ReceiptPrintable, printerName: String)
}
