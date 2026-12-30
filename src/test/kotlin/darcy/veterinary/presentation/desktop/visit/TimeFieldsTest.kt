package darcy.veterinary.presentation.desktop.visit

import darcy.veterinary.domain.model.AppAppearance
import darcy.veterinary.presentation.desktop.TestScreen
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.desktop.text.listTime
import darcy.veterinary.presentation.desktop.today.TodayFixture
import kotlin.test.Test
import kotlin.test.assertEquals

class TimeFieldsTest {
    @Test
    fun `time presets keep their columns when selected`() {
        val clinic = TodayFixture()
        val time = VisitTime(clinic.visits, clinic.clock)
        time.changeDate(time.today.plusDays(1))
        val labels = time.choices.map(IndonesianStrings::listTime)
        TestScreen(500, 1100, appearance = AppAppearance.DARK) {
            TimeFields(time, time::changeText)
        }.use { screen ->
            fun checkColumns() {
                val positions = labels.map { screen.places(it).last() }
                positions.forEachIndexed { index, point ->
                    assertEquals(positions[index % 4].x, point.x, 1f, labels[index])
                    assertEquals(positions[index / 4 * 4].y, point.y, 1f, labels[index])
                }
            }
            checkColumns()
            screen.click("11.15")
            assertEquals("11.15", time.text)
            checkColumns()
        }
    }
}
