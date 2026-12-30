package darcy.veterinary.presentation.print

import darcy.veterinary.domain.model.PaperSize
import java.awt.Color
import java.awt.Font
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.font.FontRenderContext
import java.awt.geom.Rectangle2D
import java.awt.print.PageFormat
import java.awt.print.Paper
import java.awt.print.Printable

/**
 * Draws a receipt, in points. Nothing is kept between calls, as a print job may ask for the same page
 * more than once.
 */
class ReceiptPrintable(
    private val lines: List<ReceiptLine>,
    private val paper: PaperSize
) : Printable {
    private val fontSize = if (paper.heightMm == null) 9f else 11f
    private val regular = Font("SansSerif", Font.PLAIN, 1).deriveFont(fontSize)
    private val bold = regular.deriveFont(Font.BOLD)

    /** A roll is as long as its content, but always longer than it is wide. */
    fun pageFormat(): PageFormat {
        val width = points(paper.widthMm)
        val margin = points(paper.marginMm)
        val height = paper.heightMm?.let(::points)
            // A driver may turn or rescale a page wider than it is tall, so a short receipt ends in blank paper.
            ?: maxOf(rows(width - 2 * margin).sumOf { it.height } + 2 * margin, width) + SPARE
        val sheet = Paper()
        sheet.setSize(width, height)
        sheet.setImageableArea(margin, margin, width - 2 * margin, height - 2 * margin)
        return PageFormat().also { it.paper = sheet }
    }

    // Lays out for the format given here, not the one asked for, because a driver may change it.
    override fun print(graphics: Graphics, pageFormat: PageFormat, pageIndex: Int): Int {
        val rows = pages(rows(pageFormat.imageableWidth), pageFormat.imageableHeight).getOrNull(pageIndex)
            ?: return Printable.NO_SUCH_PAGE

        val page = graphics.create() as Graphics2D
        try {
            page.translate(pageFormat.imageableX, pageFormat.imageableY)
            page.color = Color.BLACK
            page.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
            var top = 0.0
            rows.forEach { row ->
                row.draw(page, top)
                top += row.height
            }
        } finally {
            page.dispose()
        }
        return Printable.PAGE_EXISTS
    }

    /** One printed line: some text, a rule, or nothing but its [height]. */
    private class Row(val height: Double, val draw: (Graphics2D, Double) -> Unit)

    private class Text(val text: String, val font: Font, val x: Double)

    private fun pages(rows: List<Row>, height: Double): List<List<Row>> {
        val pages = mutableListOf<MutableList<Row>>()
        var used = 0.0
        rows.forEach { row ->
            // A row taller than the page still gets one, so that the pages end.
            if (pages.isEmpty() || used + row.height > height) {
                pages.add(mutableListOf())
                used = 0.0
            }
            pages.last().add(row)
            used += row.height
        }
        return pages
    }

    private fun rows(imageableWidth: Double): List<Row> {
        val column = minOf(imageableWidth, points(MAX_CONTENT_MM))
        // A little inside the edges, as a printer's letters can be a touch wider than measured.
        val width = column - 2 * INSET
        val left = (imageableWidth - column) / 2 + INSET

        return lines.flatMap { line ->
            when (line) {
                is ReceiptLine.Centered -> {
                    val font = if (line.bold) bold else regular
                    wrap(line.text, font, width).map { piece ->
                        val fitted = fit(piece, font, width)
                        textRow(Text(piece, fitted, left + (width - widthOf(piece, fitted)) / 2))
                    }
                }

                is ReceiptLine.Plain -> leftRows(line.text, regular, left, width, line.indent)

                is ReceiptLine.Pair -> pairRows(line, left, width)

                ReceiptLine.Rule -> listOf(
                    Row(fontSize * 0.9) { page, top ->
                        page.fill(Rectangle2D.Double(left, top + fontSize * 0.4, width, RULE_THICKNESS))
                    }
                )

                ReceiptLine.Gap -> listOf(Row(fontSize * 0.7) { _, _ -> })
            }
        }
    }

    private fun leftRows(text: String, font: Font, left: Double, width: Double, indent: Boolean): List<Row> {
        val inset = if (indent) fontSize.toDouble() else 0.0
        return wrap(text, font, width - inset).map { piece ->
            textRow(Text(piece, fit(piece, font, width - inset), left + inset))
        }
    }

    /** On one line when both fit, or else the left text first and the right one below it. */
    private fun pairRows(line: ReceiptLine.Pair, left: Double, width: Double): List<Row> {
        val font = if (line.bold) bold else regular
        val inset = if (line.indent) fontSize.toDouble() else 0.0
        val rightFont = fit(line.right, font, width)
        val right = Text(line.right, rightFont, left + width - widthOf(line.right, rightFont))

        val together = inset + widthOf(line.left, font) + fontSize + widthOf(line.right, font) <= width
        return if (together) listOf(textRow(Text(line.left, font, left + inset), right))
        else leftRows(line.left, font, left, width, line.indent) + textRow(right)
    }

    private fun textRow(vararg texts: Text): Row {
        val metrics = regular.getLineMetrics("Ag", MEASURE)
        val ascent = metrics.ascent.toDouble()
        return Row(metrics.height.toDouble()) { page, top ->
            texts.forEach {
                page.font = it.font
                page.drawString(it.text, it.x.toFloat(), (top + ascent).toFloat())
            }
        }
    }

    /** Breaks between words. An amount stays whole, and only a word too long for a line is cut. */
    private fun wrap(text: String, font: Font, width: Double): List<String> =
        text.split('\n').flatMap { paragraph ->
            val wrapped = mutableListOf<String>()
            var current = ""
            WORD.findAll(paragraph).map { it.value }.forEach { word ->
                val longer = if (current.isEmpty()) word else "$current $word"
                if (widthOf(longer, font) <= width) {
                    current = longer
                    return@forEach
                }
                if (current.isNotEmpty()) wrapped += current
                current = word
                while (!isAmount(current) && current.length > 1 && widthOf(current, font) > width) {
                    var end = current.length - 1
                    while (end > 1 && widthOf(current.substring(0, end), font) > width) end--
                    wrapped += current.substring(0, end)
                    current = current.substring(end)
                }
            }
            if (current.isNotEmpty()) wrapped += current
            wrapped
        }

    /** A smaller font for what is wider than the paper even on a line of its own, so that it is never cut. */
    private fun fit(text: String, font: Font, width: Double): Font {
        val needed = widthOf(text, font)
        return if (needed <= width) font else font.deriveFont((font.size2D * width / needed * 0.98).toFloat())
    }

    private fun isAmount(word: String) = word.startsWith("Rp ") || word.startsWith("$")

    private fun widthOf(text: String, font: Font): Double = font.getStringBounds(text, MEASURE).width

    private fun points(millimetres: Int): Double = millimetres * 72 / 25.4

    private companion object {
        private const val MAX_CONTENT_MM = 120
        private const val INSET = 1.0
        private const val SPARE = 1.0
        private const val RULE_THICKNESS = 0.7

        // Measured without a screen or printer, so that a layout is the same every time.
        private val MEASURE = FontRenderContext(null, false, true)

        // "Rp" and its number are one word.
        private val WORD = Regex("""Rp \S+|\S+""")
    }
}
