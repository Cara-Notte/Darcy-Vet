package darcy.veterinary.presentation.desktop.backup

import androidx.compose.runtime.Composable
import darcy.veterinary.domain.model.AppAppearance
import darcy.veterinary.presentation.desktop.TestScreen
import darcy.veterinary.presentation.desktop.Waiting
import darcy.veterinary.presentation.desktop.drawOnce
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.desktop.theme.DarcyVetTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A wait that is over almost at once must not flash a page on the screen. */
class WaitingPageTest {
    private fun colours(content: @Composable () -> Unit): Int {
        val picture = drawOnce(600, 500) { DarcyVetTheme(AppAppearance.LIGHT, content) }
        return buildSet { for (x in 0 until picture.width) for (y in 0 until picture.height) add(picture[x, y]) }.size
    }

    private fun check(page: @Composable () -> Unit, says: String) {
        assertEquals(1, colours(page), "nothing is drawn at first")
        TestScreen(600, 500, content = page).use { screen ->
            assertTrue(says in screen.texts())
            assertEquals(1, screen.pomeranians().size)
            val picture = screen.picture()
            assertTrue(buildSet { for (x in 0 until picture.width) for (y in 0 until picture.height) add(picture[x, y]) }.size > 1)
        }
    }

    @Test
    fun `opening and restoring show only after a while`() {
        for (waiting in Waiting.entries) {
            val says = if (waiting == Waiting.OPENING) IndonesianStrings.openingData else IndonesianStrings.restoring
            check({ WaitingPage(waiting, listOf(IndonesianStrings)) }, says)
        }
    }

    @Test
    fun `so does closing`() {
        check({ ClosingPage() }, IndonesianStrings.savingBackup)
    }
}
