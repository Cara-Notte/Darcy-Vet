package darcy.veterinary.presentation.desktop.components

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import darcy.veterinary.presentation.desktop.TestScreen
import darcy.veterinary.presentation.desktop.text.EnglishStrings
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.desktop.text.LocalStrings
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test

class BirthCalendarTest {
    private val today = LocalDate.of(2026, 12, 30)

    @Test
    fun `birth month names line up in columns and fit on one line`() {
        for (strings in listOf(EnglishStrings, IndonesianStrings)) {
            for ((width, columns) in listOf(660 to 3, 700 to 4)) {
                TestScreen(width, 550) {
                    CompositionLocalProvider(LocalStrings provides strings) {
                        BirthDateFields("", 9, "", { _, _, _ -> }, null)
                    }
                }.use { screen ->
                    screen.click(strings.monthNames[8])
                    val cells = strings.monthNames.map { screen.textBounds(it).maxBy { rect -> rect.top } }
                    cells.forEachIndexed { index, cell ->
                        assertEquals(cells[index % columns].left, cell.left)
                        assertEquals(cells[index / columns * columns].top, cell.top)
                        assertEquals(1, screen.lines(strings.monthNames[index]))
                    }
                }
            }
        }
    }

    private fun calendar(onSelect: (LocalDate) -> Unit) = TestScreen(500, 500) {
        CalendarPicker(today, onSelect, LocalDate.of(1900, 1, 1), today)
    }

    @Test
    fun `calendar opens on the entered birth date and fills the three fields together`() {
        var picked: LocalDate? = null
        TestScreen(600, 700) {
            BirthDateFields("1", 2, "2024", { day, month, year ->
                picked = parseBirthDate(day, month, year)
            }, null)
        }.use { screen ->
            screen.click(IndonesianStrings.calendar)
            screen.click("29")
            assertEquals(LocalDate.of(2024, 2, 29), picked)
            assertTrue("29" !in screen.texts())
        }
    }

    @Test
    fun `only picking a day commits a date`() {
        val dates = mutableListOf<LocalDate>()
        calendar { dates += it }.use { screen ->
            assertEquals(listOf(false), screen.enabled("31"))
            screen.click("2026")
            screen.click("2024")
            screen.click(IndonesianStrings.monthNames.last())
            screen.click(IndonesianStrings.monthNames[1])
            assertTrue(dates.isEmpty())
            screen.click("29")
            assertEquals(listOf(LocalDate.of(2024, 2, 29)), dates)
        }
    }

    @Test
    fun `the year list reaches 1900`() {
        calendar {}.use { screen ->
            screen.click("2026")
            screen.scrollDown(200f, Offset(200f, 200f))
            screen.settle()
            screen.click("1900")
            assertTrue("31" in screen.texts())
            assertTrue("1900" in screen.texts())
        }
    }
}
