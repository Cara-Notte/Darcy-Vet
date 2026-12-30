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
import darcy.veterinary.presentation.print.ReceiptLine.Centered
import darcy.veterinary.presentation.print.ReceiptLine.Gap
import darcy.veterinary.presentation.print.ReceiptLine.Pair
import darcy.veterinary.presentation.print.ReceiptLine.Plain
import darcy.veterinary.presentation.print.ReceiptLine.Rule
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReceiptLayoutTest {
    private val clinic = ClinicDetails("klinik Hewan Melati", "Jl. Contoh No. 1, Bandung", "0812-0000-0000")
    private val items = listOf(
        InvoiceItem("S1", ServiceName.Starter(ClinicService.CONSULTATION), 100_000),
        InvoiceItem("S2", ServiceName.Typed("Grooming anjing besar"), 200_000, price = 170_000, quantity = 2)
    )
    private val receipt = Receipt(
        clinic = clinic,
        number = 42,
        at = LocalDateTime.parse("2026-12-25T10:15"),
        isPaidTime = true,
        ownerName = "Ibu Sari",
        petName = "Mochi",
        items = items,
        total = items.total(Currency.IDR),
        method = PaymentMethod.QRIS
    )

    private fun lines(changed: Receipt = receipt) = receiptLines(changed, IndonesianStrings)

    @Test
    fun `the whole receipt in order`() {
        assertEquals(
            listOf(
                Centered("klinik Hewan Melati", bold = true),
                Centered("Jl. Contoh No. 1, Bandung"),
                Centered("0812-0000-0000"),
                Rule,
                Pair("25 Des 2026  10.15", "No. 0042"),
                Plain("Pemilik: Ibu Sari"),
                Plain("Hewan: Mochi"),
                Rule,
                Pair("Konsultasi", "Rp 100.000"),
                Plain("Grooming anjing besar"),
                Pair("2 x Rp 170.000", "Rp 340.000", indent = true),
                Plain("Harga normal Rp 200.000/layanan", indent = true),
                Rule,
                Pair("TOTAL", "Rp 440.000", bold = true),
                Plain("LUNAS - QRIS"),
                Gap,
                Centered("Terima kasih")
            ),
            lines()
        )
    }

    @Test
    fun `a changed price for one adds the normal price below`() {
        val one = items[1].copy(quantity = 1)

        val lines = lines(receipt.copy(items = listOf(one)))

        val at = lines.indexOf(Pair("Grooming anjing besar", "Rp 170.000"))
        assertTrue(at >= 0)
        assertEquals(Plain("Harga normal Rp 200.000/layanan", indent = true), lines[at + 1])
    }

    @Test
    fun `no method says only LUNAS`() {
        assertTrue(Plain("LUNAS") in lines(receipt.copy(method = null)))
    }

    @Test
    fun `a bill without a paid time is labelled Tanggal tagihan and has no clock time`() {
        val lines = lines(receipt.copy(isPaidTime = false))

        assertTrue(Pair("Tanggal tagihan: 25 Des 2026", "No. 0042") in lines)
        assertFalse(lines.any { "10.15" in it.toString() || "10:15" in it.toString() })
    }

    @Test
    fun `a sample says CONTOH and has no number`() {
        val lines = lines(receipt.copy(isSample = true, number = null))

        assertTrue(Centered("CONTOH", bold = true) in lines)
        assertTrue(Plain("25 Des 2026  10.15") in lines)
        assertFalse(lines.any { "No. 0" in it.toString() })
    }

    @Test
    fun `empty address and phone leave no line`() {
        val lines = lines(receipt.copy(clinic = ClinicDetails(name = "Melati", address = " ")))

        assertEquals(listOf(Centered("Melati", bold = true), Rule), lines.take(2))
    }

    @Test
    fun `no clinic details at all leave no line above the date`() {
        assertEquals(Pair("25 Des 2026  10.15", "No. 0042"), lines(receipt.copy(clinic = ClinicDetails())).first())
    }

    @Test
    fun `the clinic's own closing replaces the default, and a blank one leaves none`() {
        val own = lines(receipt.copy(clinic = clinic.copy(closing = "Sampai jumpa")))
        val none = lines(receipt.copy(clinic = clinic.copy(closing = "  ")))

        assertEquals(Centered("Sampai jumpa"), own.last())
        assertFalse(Centered("Terima kasih") in own)
        assertEquals(Plain("LUNAS - QRIS"), none.last())
    }

    @Test
    fun `English and USD`() {
        val dollars = listOf(InvoiceItem("S1", ServiceName.Starter(ClinicService.GROOMING), 2_000, price = 1_700, quantity = 2))

        val lines = receiptLines(
            receipt.copy(items = dollars, total = dollars.total(Currency.USD), method = PaymentMethod.CARD),
            EnglishStrings
        )

        assertTrue(Pair("25 Dec 2026  10:15", "No. 0042") in lines)
        assertTrue(Plain("Owner: Ibu Sari") in lines)
        assertTrue(Plain("Pet: Mochi") in lines)
        assertTrue(Plain("Grooming") in lines)
        assertTrue(Pair("2 x $17.00", "$34.00", indent = true) in lines)
        assertTrue(Plain("Normal price $20.00/service", indent = true) in lines)
        assertTrue(Pair("TOTAL", "$34.00", bold = true) in lines)
        assertTrue(Plain("PAID - Card") in lines)
        assertTrue(Centered("Thank you") in lines)
    }

    @Test
    fun `number 12345 is written in full`() {
        assertTrue(Pair("25 Des 2026  10.15", "No. 12345") in lines(receipt.copy(number = 12345)))
    }

    @Test
    fun `the recovery code breaks only after its second group, also on the narrowest paper, and says what it is for`() {
        val code = "WWWW-MMMM-WWWW-MMMM"
        for (strings in listOf(IndonesianStrings, EnglishStrings)) {
            val written = ReceiptPrintable(recoveryCodeLines("Klinik Melati", code, strings), PaperSize.MM58).text().lines()

            assertEquals(listOf("WWWW-MMMM-", "WWWW-MMMM"), written.filter { "WWWW" in it })
            assertEquals("Klinik Melati", written.first().trim(), "the clinic's name, not the app's")
            assertTrue(strings.recoveryCode in written, "$written")
            assertTrue(strings.codePaperUse in written.joinToString(" "), "$written")
        }
    }
}
