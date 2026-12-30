package darcy.veterinary.presentation.desktop.components

import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MonthGridTest {
    @Test
    fun `weeks start on Monday`() {
        val grid = monthGrid(YearMonth.of(2026, 12))

        assertNull(grid[0])
        assertEquals(LocalDate.of(2026, 12, 1), grid[1])
    }

    @Test
    fun `a leap February has 29 days`() {
        assertEquals(29, monthGrid(YearMonth.of(2028, 2)).count { it != null })
    }

    @Test
    fun `the grid is made of whole weeks with every day in order`() {
        val month = YearMonth.of(2027, 2) // starts on a Monday and fills four weeks exactly
        assertEquals((1..28).map(month::atDay), monthGrid(month))

        val grid = monthGrid(YearMonth.of(2026, 12))
        assertEquals(35, grid.size)
        assertEquals((1..31).map(YearMonth.of(2026, 12)::atDay), grid.filterNotNull())
    }
}
