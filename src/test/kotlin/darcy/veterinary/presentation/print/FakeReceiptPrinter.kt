package darcy.veterinary.presentation.print

import java.awt.image.BufferedImage
import java.awt.print.Printable

/** Stands in for Windows, so that no test lists or uses a real printer. */
class FakeReceiptPrinter(var names: List<String> = listOf("Kasir", "Kantor")) : ReceiptPrinter {
    /** Every job, with the printer it was for. */
    val sent = mutableListOf<Pair<ReceiptPrintable, String>>()

    /** Thrown instead of printing, while set. */
    var failure: Throwable? = null

    override fun printers(): List<String> = names

    override fun print(printable: ReceiptPrintable, printerName: String) {
        failure?.let { throw it }
        if (printerName !in names) throw PrinterMissingException(printerName)
        sent += printable to printerName
    }
}

/** What is written on the pages, as one text. */
fun ReceiptPrintable.text(): String {
    val written = mutableListOf<String>()
    val image = BufferedImage(1000, 1500, BufferedImage.TYPE_INT_RGB)
    val graphics = image.createGraphics()
    try {
        var page = 0
        while (print(RecordingGraphics(graphics, written), pageFormat(), page) == Printable.PAGE_EXISTS) {
            page++
        }
    } finally {
        graphics.dispose()
    }
    return written.joinToString("\n")
}
