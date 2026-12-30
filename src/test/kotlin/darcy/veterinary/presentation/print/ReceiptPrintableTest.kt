package darcy.veterinary.presentation.print

import darcy.veterinary.application.Receipt
import darcy.veterinary.domain.model.ClinicDetails
import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.InvoiceItem
import darcy.veterinary.domain.model.PaperSize
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.ServiceName
import darcy.veterinary.domain.model.total
import darcy.veterinary.presentation.desktop.text.EnglishStrings
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.desktop.text.Strings
import java.awt.Color
import java.awt.image.BufferedImage
import java.awt.print.PageFormat
import java.awt.print.Printable
import java.io.File
import java.time.LocalDateTime
import javax.imageio.ImageIO
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReceiptPrintableTest {
    private val points = 72 / 25.4
    private val scale = 203 / 72.0

    private class Page(val image: BufferedImage, val strings: List<String>)

    /** Every page, drawn as a 203 dpi printer would. */
    private fun draw(printable: ReceiptPrintable, format: PageFormat = printable.pageFormat()): List<Page> {
        val pages = mutableListOf<Page>()
        while (true) {
            val image = BufferedImage(
                (format.width * scale).roundToInt(),
                (format.height * scale).roundToInt(),
                BufferedImage.TYPE_INT_RGB
            )
            val graphics = image.createGraphics()
            graphics.color = Color.WHITE
            graphics.fillRect(0, 0, image.width, image.height)
            graphics.scale(scale, scale)
            val drawn = mutableListOf<String>()
            val result = printable.print(RecordingGraphics(graphics, drawn), format, pages.size)
            graphics.dispose()
            if (result == Printable.NO_SUCH_PAGE) return pages
            pages += Page(image, drawn)
            check(pages.size < 50) { "The pages never end." }
        }
    }

    private fun save(name: String, paper: PaperSize, pages: List<Page>) {
        val folder = File("build/receipts").apply { mkdirs() }
        pages.forEachIndexed { index, page ->
            val number = if (index == 0) "" else "-${index + 1}"
            ImageIO.write(page.image, "png", File(folder, "$name-$paper$number.png"))
        }
    }

    private fun receipt(items: List<InvoiceItem>, currency: Currency, clinic: ClinicDetails) = Receipt(
        clinic = clinic,
        number = 42,
        at = LocalDateTime.parse("2026-12-25T10:15"),
        isPaidTime = true,
        ownerName = "Ibu Sari",
        petName = "Mochi",
        items = items,
        total = items.total(currency),
        method = PaymentMethod.QRIS
    )

    private val clinic = ClinicDetails("Klinik Hewan Melati", "Jl. Contoh No. 1, Bandung", "0812-0000-0000")
    private val usual = listOf(
        InvoiceItem("S1", ServiceName.Starter(ClinicService.CONSULTATION), 100_000),
        InvoiceItem("S2", ServiceName.Typed("Grooming anjing besar"), 200_000, price = 170_000, quantity = 2)
    )
    private val longName = "Perawatan luka pascaoperasi dengan penggantian perban dan obat antibiotik"
    private val large = listOf(
        InvoiceItem("S1", ServiceName.Typed(longName), 999_999_999),
        InvoiceItem("S2", ServiceName.Typed("Rawat_inap_intensif_tanpa_spasi_sama_sekali_selama_seminggu"), 900_000_000, 800_000_000, 12),
        InvoiceItem("S3", ServiceName.Starter(ClinicService.EXTENDED_CARE), 1_000_000_000, price = 999_999_999)
    )
    private val longClinic = ClinicDetails(
        "Klinik dan Rumah Sakit Hewan Sahabat Satwa Nusantara Sejahtera",
        "Jalan Raya Kebon Jeruk Nomor 123 Blok C, Kecamatan Kebon Jeruk, Jakarta Barat 11530",
        "021-5550-1234 / 0812-3456-7890",
        "Terima kasih sudah mempercayakan hewan kesayangan Anda kepada kami. Semoga lekas sembuh!"
    )
    private val dollars = listOf(
        InvoiceItem("S1", ServiceName.Starter(ClinicService.CONSULTATION), 100_000_000),
        InvoiceItem("S2", ServiceName.Typed("Dental scaling and polishing under general anaesthesia"), 2_000, 1_700, 3)
    )

    private val samples: List<Triple<String, Receipt, Strings>> = listOf(
        Triple("usual-id", receipt(usual, Currency.IDR, clinic), IndonesianStrings),
        Triple("usual-en", receipt(usual, Currency.IDR, clinic), EnglishStrings),
        Triple("long-id", receipt(large, Currency.IDR, longClinic), IndonesianStrings),
        Triple("long-en-usd", receipt(dollars, Currency.USD, longClinic.copy(closing = null)), EnglishStrings)
    )

    private fun eachPicture(check: (ReceiptPrintable, List<Page>) -> Unit) {
        samples.forEach { (name, receipt, strings) ->
            PaperSize.entries.forEach { paper ->
                val printable = ReceiptPrintable(receiptLines(receipt, strings), paper)
                val pages = draw(printable)
                save(name, paper, pages)
                check(printable, pages)
            }
        }
    }

    private fun BufferedImage.inked(): Sequence<kotlin.Pair<Int, Int>> = sequence {
        for (y in 0 until height) for (x in 0 until width) {
            if (getRGB(x, y) and 0xFFFFFF != 0xFFFFFF) yield(x to y)
        }
    }

    @Test
    fun `each paper has its printable width, and A5 and A4 keep the receipt narrow`() {
        val widths = PaperSize.entries.map { paper ->
            ReceiptPrintable(listOf(ReceiptLine.Rule), paper).pageFormat().imageableWidth / points
        }

        assertEquals(listOf(48.0, 72.0, 124.0, 180.0), widths.map { (it * 1000).roundToInt() / 1000.0 })
        listOf(PaperSize.A5, PaperSize.A4).forEach { paper ->
            val page = draw(ReceiptPrintable(listOf(ReceiptLine.Rule), paper)).single().image
            val inked = page.inked().map { it.first }.toList()
            assertTrue((inked.max() - inked.min()) / scale / points <= 120.5)
            assertTrue(kotlin.math.abs(inked.min() - (page.width - 1 - inked.max())) <= 2, "$paper is off centre")
        }
    }

    @Test
    fun `nothing is drawn outside the printable width`() = eachPicture { printable, pages ->
        val format = printable.pageFormat()
        val left = floor(format.imageableX * scale).toInt()
        val right = ceil((format.imageableX + format.imageableWidth) * scale).toInt()
        pages.forEach { page ->
            assertTrue(page.image.inked().all { it.first in left..right })
        }
    }

    @Test
    fun `everything is black on white`() = eachPicture { _, pages ->
        pages.forEach { page ->
            assertTrue(page.image.inked().any())
            assertTrue(page.image.inked().all { (x, y) ->
                val rgb = page.image.getRGB(x, y)
                (rgb shr 16 and 0xFF) == (rgb shr 8 and 0xFF) && (rgb shr 8 and 0xFF) == (rgb and 0xFF)
            })
        }
    }

    @Test
    fun `a long name wraps and Rp 999,999,999 is whole on MM58`() {
        val item = InvoiceItem("S1", ServiceName.Typed(longName), 999_999_999)
        val printable = ReceiptPrintable(
            receiptLines(receipt(listOf(item), Currency.IDR, clinic), IndonesianStrings), PaperSize.MM58
        )

        val drawn = draw(printable).single().strings

        assertTrue(drawn.count { it == "Rp 999.999.999" } == 2, "the line and the total: $drawn")
        val name = drawn.dropWhile { !it.startsWith("Perawatan") }.takeWhile { !it.startsWith("Rp") }
        assertTrue(name.size > 1)
        assertEquals(longName, name.joinToString(" "))
    }

    @Test
    fun `an amount wider than the paper is drawn smaller, never split`() {
        val printable = ReceiptPrintable(listOf(ReceiptLine.Pair("TOTAL", "Rp 999.999.999")), PaperSize.MM58)
        val format = printable.pageFormat()
        val paper = format.paper
        paper.setImageableArea(paper.imageableX, paper.imageableY, 40.0, paper.imageableHeight)
        format.paper = paper

        val pages = draw(printable, format)

        assertEquals(listOf("TOTAL", "Rp 999.999.999"), pages.flatMap { it.strings })
        val right = ceil((format.imageableX + format.imageableWidth) * scale).toInt()
        pages.forEach { page -> assertTrue(page.image.inked().all { it.first <= right }) }
    }

    private val sixty = (1..60).map { "Baris $it" }

    @Test
    fun `60 lines on A5 continue on page two and every line is drawn once`() {
        val pages = draw(ReceiptPrintable(sixty.map { ReceiptLine.Plain(it) }, PaperSize.A5))

        assertEquals(2, pages.size)
        assertEquals(sixty, pages.flatMap { it.strings })
    }

    @Test
    fun `a roll is one page`() {
        listOf(PaperSize.MM58, PaperSize.MM80).forEach { paper ->
            val pages = draw(ReceiptPrintable(sixty.map { ReceiptLine.Plain(it) }, paper))

            assertEquals(sixty, pages.single().strings)
        }
    }

    // A driver may turn or rescale a page that is wider than it is tall.
    @Test
    fun `the shortest roll receipt is still a portrait page with its content at the top`() {
        listOf(PaperSize.MM58, PaperSize.MM80).forEach { paper ->
            val printable = ReceiptPrintable(listOf(ReceiptLine.Plain("LUNAS")), paper)
            val format = printable.pageFormat()

            assertTrue(format.height > format.width, "$paper is ${format.width} by ${format.height}")
            val top = draw(printable).single().image.inked().minOf { it.second }
            assertTrue(top / scale - format.imageableY < 9, "$paper starts ${top / scale} points down")
        }
    }

    @Test
    fun `a roll the driver cuts to a shorter page still draws every line once`() {
        val printable = ReceiptPrintable(sixty.map { ReceiptLine.Plain(it) }, PaperSize.MM80)
        val format = printable.pageFormat()
        val paper = format.paper
        paper.setSize(paper.width, 200.0)
        paper.setImageableArea(paper.imageableX, paper.imageableY, paper.imageableWidth, 200.0 - 2 * paper.imageableY)
        format.paper = paper

        val pages = draw(printable, format)

        assertTrue(pages.size > 1)
        assertEquals(sixty, pages.flatMap { it.strings })
    }

    @Test
    fun `asking for a page again draws the same thing`() {
        val printable = ReceiptPrintable(sixty.map { ReceiptLine.Plain(it) }, PaperSize.A5)
        val first = draw(printable)
        val again = draw(printable)

        assertEquals(first.map { it.strings }, again.map { it.strings })
    }
}
