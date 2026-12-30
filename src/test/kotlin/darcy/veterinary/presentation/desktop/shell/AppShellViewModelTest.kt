package darcy.veterinary.presentation.desktop.shell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AppShellViewModelTest {
    private val shell = AppShellViewModel()
    private var exits = 0

    @Test
    fun `the app starts on today`() {
        assertEquals(Screen.Today, shell.screen)
        assertFalse(shell.pendingLeave)
    }

    @Test
    fun `with nothing unsaved, opening a screen and exiting happen at once`() {
        shell.open(Screen.Reports)
        shell.requestExit { exits++ }

        assertEquals(Screen.Reports, shell.screen)
        assertEquals(1, exits)
        assertFalse(shell.pendingLeave)
    }

    @Test
    fun `unsaved typing asks before another screen opens, and staying keeps it`() {
        shell.hasUnsavedChanges = { true }

        shell.open(Screen.Settings)
        assertTrue(shell.pendingLeave)
        assertEquals(Screen.Today, shell.screen)

        shell.stay()
        assertFalse(shell.pendingLeave)
        assertEquals(Screen.Today, shell.screen)
        assertTrue(shell.hasUnsavedChanges(), "The typing is still there")
    }

    @Test
    fun `discarding opens the screen that was asked for`() {
        shell.hasUnsavedChanges = { true }

        shell.open(Screen.PetDetail("PET-1"))
        shell.discardAndLeave()

        assertEquals(Screen.PetDetail("PET-1"), shell.screen)
        assertFalse(shell.pendingLeave)
    }

    @Test
    fun `unsaved typing asks before the app closes`() {
        shell.hasUnsavedChanges = { true }

        shell.requestExit { exits++ }
        assertTrue(shell.pendingLeave)
        assertEquals(0, exits)

        shell.stay()
        assertEquals(0, exits)

        shell.requestExit { exits++ }
        shell.discardAndLeave()
        assertEquals(1, exits)
        assertFalse(shell.pendingLeave)
    }

    @Test
    fun `a new screen starts with nothing unsaved`() {
        shell.hasUnsavedChanges = { true }
        shell.open(Screen.Pets)
        shell.discardAndLeave()
        assertFalse(shell.hasUnsavedChanges())

        shell.open(Screen.Today)
        shell.hasUnsavedChanges = { false }
        shell.open(Screen.Reports)
        assertEquals(Screen.Reports, shell.screen)
    }

    @Test
    fun `opening the screen that is already showing does nothing`() {
        shell.hasUnsavedChanges = { true }

        shell.open(Screen.Today)

        assertFalse(shell.pendingLeave)
        assertTrue(shell.hasUnsavedChanges())
    }

    @Test
    fun `back returns to each screen on the way, and then to the section`() {
        shell.open(Screen.Pets)
        shell.open(Screen.PetDetail("PET-1"))
        shell.open(Screen.VisitDetail("APT-1"))

        val way = List(4) {
            shell.back()
            shell.screen
        }

        assertEquals(listOf(Screen.PetDetail("PET-1"), Screen.Pets, Screen.Today, Screen.Today), way)
    }

    @Test
    fun `a finished form is not returned to`() {
        shell.open(Screen.PetDetail("PET-1"))
        shell.open(Screen.NewVisit("PET-1"))
        shell.replace(Screen.VisitDetail("APT-1"))

        shell.back()

        assertEquals(Screen.PetDetail("PET-1"), shell.screen)
    }

    @Test
    fun `the side menu starts the way afresh`() {
        shell.open(Screen.Pets)
        shell.open(Screen.PetDetail("PET-1"))
        shell.openFromMenu(Screen.Reports)

        shell.back()

        assertEquals(Screen.Reports, shell.screen)
    }

    @Test
    fun `back asks about unsaved typing, and staying keeps the way`() {
        shell.open(Screen.PetDetail("PET-1"))
        shell.open(Screen.NewVisit("PET-1"))
        shell.hasUnsavedChanges = { true }

        shell.back()
        assertTrue(shell.pendingLeave)
        shell.stay()
        assertEquals(Screen.NewVisit("PET-1"), shell.screen)

        shell.back()
        shell.discardAndLeave()
        assertEquals(Screen.PetDetail("PET-1"), shell.screen)
    }

    @Test
    fun `the side menu marks the section a screen belongs to`() {
        assertEquals(
            listOf(MenuItem.TODAY, MenuItem.TODAY, MenuItem.TODAY),
            listOf(Screen.Today, Screen.NewVisit(), Screen.VisitDetail("APT-1")).map { it.menuItem }
        )
        assertEquals(
            listOf(MenuItem.PETS, MenuItem.PETS),
            listOf(Screen.Pets, Screen.PetDetail("PET-1")).map { it.menuItem }
        )
        assertEquals(MenuItem.REPORTS, Screen.Reports.menuItem)
        assertEquals(MenuItem.SETTINGS, Screen.Settings.menuItem)
    }
}
