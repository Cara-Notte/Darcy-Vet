package darcy.veterinary.presentation.print

import java.awt.print.PrinterJob
import javax.print.PrintService
import javax.print.PrintServiceLookup

/** Prints through Windows, straight to the named printer, without a print dialog. */
class WindowsReceiptPrinter : ReceiptPrinter {
    override fun printers(): List<String> = services().map { it.name }

    override fun print(printable: ReceiptPrintable, printerName: String) {
        val service = services().firstOrNull { it.name == printerName } ?: throw PrinterMissingException(printerName)
        val job = PrinterJob.getPrinterJob()
        job.printService = service
        job.jobName = "Darcy Vet"
        job.setPrintable(printable, printable.pageFormat())
        job.print()
    }

    private fun services(): List<PrintService> = PrintServiceLookup.lookupPrintServices(null, null).toList()
}
