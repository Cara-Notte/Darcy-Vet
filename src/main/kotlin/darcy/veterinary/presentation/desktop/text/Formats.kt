package darcy.veterinary.presentation.desktop.text

import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.MAX_PRICE
import darcy.veterinary.domain.model.Money
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

// Written out by hand so the result never depends on the locale data of the installed runtime.

fun Strings.date(value: LocalDate): String =
    "${value.dayOfMonth} ${monthNames[value.monthValue - 1]} ${value.year}"

fun Strings.dayAndDate(value: LocalDate): String =
    "${dayNames[value.dayOfWeek.value - 1]}, ${date(value)}"

/** A day within recent memory, such as 23 Des. The year is added when it is not [today]'s. */
fun Strings.shortDate(value: LocalDate, today: LocalDate): String =
    if (value.year == today.year) dayAndShortMonth(value) else shortDateWithYear(value)

/** Such as 25 Des 2026, for what is kept, like a receipt. */
fun Strings.shortDateWithYear(value: LocalDate): String = "${dayAndShortMonth(value)} ${value.year}"

private fun Strings.dayAndShortMonth(value: LocalDate): String =
    "${value.dayOfMonth} ${monthNames[value.monthValue - 1].take(3)}"

/** A pet's kind with its breed after it, such as "Anjing, Beagle". */
fun Strings.kindAndBreed(species: String, breed: String?): String =
    listOfNotNull(species(species), breed?.takeIf { it.isNotBlank() }).joinToString(", ")

/** A weight in kilograms, such as 4,5 or 4. */
fun Strings.formatWeight(kilograms: Double): String =
    kilograms.toString().removeSuffix(".0").replace('.', decimalMark)

fun formatTime(value: LocalTime): String =
    "${value.hour.toString().padStart(2, '0')}:${value.minute.toString().padStart(2, '0')}"

/** A time on a list the way each language writes it: 08.30 in Indonesian, 08:30 in English. */
fun Strings.listTime(value: LocalTime): String = formatTime(value).replace(':', timeMark)

/** When a copy was made, such as "hari ini, 08.02". */
fun Strings.copyTime(value: LocalDateTime, now: LocalDateTime): String {
    val today = now.toLocalDate()
    val day = when (val date = value.toLocalDate()) {
        today -> copiedToday
        today.minusDays(1) -> copiedYesterday
        else -> shortDate(date, today)
    }
    return "$day, ${listTime(value.toLocalTime())}"
}

/** As [copyTime] with the whole date, for when it matters which day it was: "Rabu, 23 Desember 2026, 17.45". */
fun Strings.copyDay(value: LocalDateTime, now: LocalDateTime): String {
    val day = value.toLocalDate()
    if (day == now.toLocalDate() || day == now.toLocalDate().minusDays(1)) return copyTime(value, now)
    return "${dayAndDate(day)}, ${listTime(value.toLocalTime())}"
}

/** The start and the end of a long folder: the drive and the last folder say the most. */
fun shortenedPath(path: String): String =
    if (path.length <= LONGEST_PATH) path else "${path.take(PATH_START)}...${path.takeLast(LONGEST_PATH - PATH_START - 3)}"

private const val LONGEST_PATH = 66
private const val PATH_START = 26

/** A price the way its currency writes it, such as Rp 150.000 or $1,250.00, whatever the language. */
fun formatMoney(value: Money): String = when (value.currency) {
    Currency.IDR -> "Rp ${grouped(value.amount, '.')}"
    Currency.USD -> "$${grouped(value.amount / 100, ',')}.${(value.amount % 100).toString().padStart(2, '0')}"
}

/** [value] as it is typed into a price box: without the sign, and read back by [parsePrice] as the same amount. */
fun formatPriceInput(value: Money): String = formatMoney(value).removePrefix("Rp ").removePrefix("$")

private fun grouped(value: Long, separator: Char): String =
    value.toString().reversed().chunked(3).joinToString(separator.toString()).reversed()

private val RUPIAH_SIGN = Regex("^rp", RegexOption.IGNORE_CASE)

// Thousands are either not separated at all, or separated in threes by one kind of mark.
private val WHOLE_NUMBER = Regex("""\d+|[1-9]\d{0,2}([.,])\d{3}(\1\d{3})*""")

private val CENTS = Regex("""([.,])(\d{1,2})$""")

/**
 * Reads a typed price as rupiah, or as US cents. Returns null for anything that could mean
 * another amount, and for more than [MAX_PRICE].
 */
fun parsePrice(text: String, currency: Currency): Long? {
    val typed = text.trim()
    val amount = when (currency) {
        Currency.IDR -> parseWholeNumber(typed.replaceFirst(RUPIAH_SIGN, "").trim())
        Currency.USD -> parseCents(typed.removePrefix("$").trim())
    }
    return amount?.takeIf { it <= MAX_PRICE }
}

private fun parseWholeNumber(number: String): Long? {
    if (!WHOLE_NUMBER.matches(number)) return null
    return number.filter(Char::isDigit).toLongOrNull()
}

private fun parseCents(number: String): Long? {
    val cents = CENTS.find(number)
    val whole = if (cents == null) number else number.substring(0, cents.range.first)
    // The mark before the cents cannot also be the one between thousands.
    if (cents != null && cents.groupValues[1] in whole) return null
    // Checked before multiplying, so that a very long number cannot wrap round.
    val dollars = parseWholeNumber(whole)?.takeIf { it <= MAX_PRICE } ?: return null
    return dollars * 100 + (cents?.groupValues?.get(2)?.padEnd(2, '0')?.toLong() ?: 0)
}

private val CLOCK_TIME = Regex("""(\d{1,2})[:.]?(\d{2})""")

/** Reads 16:30, 16.30 or 1630. Returns null for anything that is not a time of day. */
fun parseClockTime(text: String): LocalTime? {
    val match = CLOCK_TIME.matchEntire(text.trim()) ?: return null
    val (hour, minute) = match.destructured.toList().map(String::toInt)
    return if (hour <= 23 && minute <= 59) LocalTime.of(hour, minute) else null
}

private val WEIGHT = Regex("""\d+([.,]\d+)?""")

/** Reads 4,5 or 4.5. Returns null unless the text is a number above zero. */
fun parseWeight(text: String): Double? {
    val number = text.trim()
    if (!WEIGHT.matches(number)) return null
    return number.replace(',', '.').toDouble().takeIf { it > 0 }
}
