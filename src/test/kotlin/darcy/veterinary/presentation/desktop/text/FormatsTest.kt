package darcy.veterinary.presentation.desktop.text

import darcy.veterinary.domain.model.Currency.IDR
import darcy.veterinary.domain.model.Currency.USD
import darcy.veterinary.domain.model.Money
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FormatsTest {
    @Test
    fun `dates are written in words in both languages`() {
        val date = LocalDate.of(2026, 12, 24)

        assertEquals("24 Desember 2026", IndonesianStrings.date(date))
        assertEquals("Kamis, 24 Desember 2026", IndonesianStrings.dayAndDate(date))
        assertEquals("24 December 2026", EnglishStrings.date(date))
        assertEquals("Thursday, 24 December 2026", EnglishStrings.dayAndDate(date))
    }

    @Test
    fun `times use a 24 hour clock with two digits`() {
        assertEquals("16:30", formatTime(LocalTime.of(16, 30)))
        assertEquals("09:05", formatTime(LocalTime.of(9, 5)))
    }

    @Test
    fun `money is written the same way in every language`() {
        assertEquals("Rp 0", formatMoney(Money(0, IDR)))
        assertEquals("Rp 500", formatMoney(Money(500, IDR)))
        assertEquals("Rp 150.000", formatMoney(Money(150_000, IDR)))
        assertEquals("Rp 1.250.000", formatMoney(Money(1_250_000, IDR)))
        assertEquals("$0.05", formatMoney(Money(5, USD)))
        assertEquals("$1,250.00", formatMoney(Money(125_000, USD)))
    }

    @Test
    fun `a rupiah price is read with or without separators and Rp`() {
        listOf("150000", "150.000", "150,000", "Rp 150.000", " rp150000 ").forEach {
            assertEquals(150_000, parsePrice(it, IDR), it)
        }
        assertEquals(0, parsePrice("0", IDR))
        assertEquals(1_000_000_000, parsePrice("1.000.000.000", IDR))
    }

    @Test
    fun `text that could mean another rupiah amount is refused`() {
        listOf(
            "", "150rb", "150.00", "1.5", "15.0000", "-5", "$5", "1000000001",
            "0.500", "1.000,000", "99999999999999999999",
        ).forEach {
            assertNull(parsePrice(it, IDR), it)
        }
    }

    @Test
    fun `a dollar price is read in cents`() {
        listOf("12.50", "12,50", "12.5").forEach {
            assertEquals(1_250, parsePrice(it, USD), it)
        }
        listOf("1250", "1,250", "1.250", "$1,250.00", "1.250,00").forEach {
            assertEquals(125_000, parsePrice(it, USD), it)
        }
        assertEquals(0, parsePrice("0", USD))
        assertEquals(50, parsePrice("0.50", USD))
        assertEquals(1_000_000_000, parsePrice("10,000,000.00", USD))
    }

    @Test
    fun `text that could mean another dollar amount is refused`() {
        listOf(
            "", "0.500", "1,25,000", "12.", "Rp 5", "1,250,00.000",
            "1,250,00", ".50", "-5", "10000000.01", "99999999999999999999",
        ).forEach {
            assertNull(parsePrice(it, USD), it)
        }
    }

    @Test
    fun `clock times are accepted the way people type them`() {
        listOf("16:30", "16.30", "1630", " 16:30 ").forEach {
            assertEquals(LocalTime.of(16, 30), parseClockTime(it), it)
        }
        listOf("9.15", "9:15", "915", "0915").forEach {
            assertEquals(LocalTime.of(9, 15), parseClockTime(it), it)
        }
    }

    @Test
    fun `text that is not a clock time is rejected`() {
        listOf("", "25:00", "12:60", "abc", "9", "16", "16:3", "16 30", "16,30", "12345", "-9:15").forEach {
            assertNull(parseClockTime(it), it)
        }
    }

    @Test
    fun `weight accepts a comma or a dot`() {
        assertEquals(4.5, parseWeight("4,5"))
        assertEquals(4.5, parseWeight("4.5"))
        assertEquals(12.0, parseWeight(" 12 "))
    }

    @Test
    fun `weight that is not a number above zero is rejected`() {
        listOf("", "0", "0,0", "-1", "berat", "4,5,1", "NaN", "Infinity", "4d", "1e3").forEach {
            assertNull(parseWeight(it), it)
        }
    }

    @Test
    fun `a weight uses the language's decimal mark`() {
        assertEquals(listOf("4,5", "4"), listOf(4.5, 4.0).map(IndonesianStrings::formatWeight))
        assertEquals(listOf("4.5", "4"), listOf(4.5, 4.0).map(EnglishStrings::formatWeight))
    }

    @Test
    fun `a short date has its year when that is not this year`() {
        val today = LocalDate.of(2026, 1, 2)

        assertEquals("1 Jan", IndonesianStrings.shortDate(LocalDate.of(2026, 1, 1), today))
        assertEquals("23 Des 2025", IndonesianStrings.shortDate(LocalDate.of(2025, 12, 23), today))
        assertEquals("23 Dec 2025", EnglishStrings.shortDate(LocalDate.of(2025, 12, 23), today))
    }
}
