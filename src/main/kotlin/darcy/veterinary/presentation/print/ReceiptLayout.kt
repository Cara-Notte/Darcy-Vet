package darcy.veterinary.presentation.print

import darcy.veterinary.application.Receipt
import darcy.veterinary.domain.model.ClinicDetails
import darcy.veterinary.domain.model.InvoiceItem
import darcy.veterinary.domain.model.Money
import darcy.veterinary.presentation.desktop.text.Strings
import darcy.veterinary.presentation.desktop.text.formatMoney
import darcy.veterinary.presentation.desktop.text.listTime
import darcy.veterinary.presentation.desktop.text.shortDateWithYear

/** One part of a receipt, before it is known how wide the paper is. */
sealed interface ReceiptLine {
    data class Centered(val text: String, val bold: Boolean = false) : ReceiptLine

    data class Plain(val text: String, val indent: Boolean = false) : ReceiptLine

    /** [left] at the left edge and [right], an amount or a number, at the right. */
    data class Pair(
        val left: String,
        val right: String,
        val bold: Boolean = false,
        val indent: Boolean = false
    ) : ReceiptLine

    data object Rule : ReceiptLine

    data object Gap : ReceiptLine
}

fun receiptLines(receipt: Receipt, strings: Strings): List<ReceiptLine> = buildList {
    val header = header(receipt.clinic)
    if (header.isNotEmpty()) {
        addAll(header)
        add(ReceiptLine.Rule)
    }

    if (receipt.isSample) add(ReceiptLine.Centered(strings.receiptSample, bold = true))
    val date = strings.shortDateWithYear(receipt.at.toLocalDate())
    val moment =
        if (receipt.isPaidTime) "$date  ${strings.listTime(receipt.at.toLocalTime())}"
        else "${strings.receiptBillDate}: $date"
    val number = receipt.number
    add(if (number == null) ReceiptLine.Plain(moment) else ReceiptLine.Pair(moment, strings.receiptNumber(number)))
    add(ReceiptLine.Plain("${strings.receiptOwner}: ${receipt.ownerName}"))
    add(ReceiptLine.Plain("${strings.receiptPet}: ${receipt.petName}"))
    add(ReceiptLine.Rule)

    receipt.items.forEach { addAll(itemLines(it, receipt.total, strings)) }
    add(ReceiptLine.Rule)

    add(ReceiptLine.Pair(strings.receiptTotal, formatMoney(receipt.total), bold = true))
    val method = receipt.method?.let { " - ${strings.paymentMethod(it)}" } ?: ""
    add(ReceiptLine.Plain(strings.receiptPaid + method))

    val closing = receipt.clinic.closing ?: strings.receiptThanks
    if (closing.isNotBlank()) {
        add(ReceiptLine.Gap)
        add(ReceiptLine.Centered(closing))
    }
}

/** The recovery code on paper. It says what it is for, as it may be found again only years later. */
fun recoveryCodeLines(clinicName: String, code: String, strings: Strings): List<ReceiptLine> = buildList {
    if (clinicName.isNotBlank()) add(ReceiptLine.Centered(clinicName, bold = true))
    add(ReceiptLine.Centered(strings.recoveryCode))
    add(ReceiptLine.Rule)
    // In two halves, as a code of wide letters doesn't fit on one line of the narrowest paper.
    code.chunked((code.length + 1) / 2).forEach { add(ReceiptLine.Centered(it, bold = true)) }
    add(ReceiptLine.Rule)
    add(ReceiptLine.Plain(strings.codePaperUse))
    add(ReceiptLine.Plain(strings.codePaperKeep))
}

private fun header(clinic: ClinicDetails): List<ReceiptLine> = listOfNotNull(
    clinic.name.takeIf { it.isNotBlank() }?.let { ReceiptLine.Centered(it, bold = true) },
    clinic.address.takeIf { it.isNotBlank() }?.let { ReceiptLine.Centered(it) },
    clinic.phone.takeIf { it.isNotBlank() }?.let { ReceiptLine.Centered(it) }
)

private fun itemLines(item: InvoiceItem, total: Money, strings: Strings): List<ReceiptLine> {
    fun money(amount: Long) = formatMoney(Money(amount, total.currency))

    val name = strings.serviceName(item.name)
    val charged =
        if (item.quantity == 1) listOf(ReceiptLine.Pair(name, money(item.price)))
        else listOf(
            ReceiptLine.Plain(name),
            ReceiptLine.Pair("${item.quantity} x ${money(item.price)}", money(item.total), indent = true)
        )
    if (!item.isChanged) return charged
    return charged + ReceiptLine.Plain(strings.receiptNormalPrice(money(item.normalPrice)), indent = true)
}
