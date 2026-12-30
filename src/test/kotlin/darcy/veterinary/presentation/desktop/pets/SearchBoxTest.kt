package darcy.veterinary.presentation.desktop.pets

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.presentation.desktop.DesktopRuntimeFactory
import darcy.veterinary.presentation.desktop.TestScreen
import darcy.veterinary.presentation.desktop.access.LockedContent
import darcy.veterinary.presentation.desktop.shell.AppShell
import darcy.veterinary.presentation.desktop.shell.Screen
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.desktop.theme.LightPalette
import darcy.veterinary.presentation.print.FakeReceiptPrinter
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/** Searching on Kunjungan baru and on Pemilik & Hewan, and how the forms of the second one look. */
class SearchBoxTest {
    @TempDir
    lateinit var tempDir: Path

    private val s = IndonesianStrings
    private var locked by mutableStateOf(false)
    private val runtime by lazy {
        DesktopRuntimeFactory.sqlite(
            DatabaseConfig(tempDir.resolve("darcy-vet.db"), tempDir.resolve("backups")), printer = FakeReceiptPrinter()
        )
    }
    private val budi by lazy { runtime.appRuntime.ownerService.registerOwner("Budi Santoso", "0812") }
    private val sari by lazy { runtime.appRuntime.ownerService.registerOwner("Sari Dewi", "0813") }
    private val milo by lazy { runtime.appRuntime.patientService.registerPet(budi.id, "Milo", "CAT") }

    private fun window(first: Screen, test: (TestScreen) -> Unit) {
        milo
        sari
        runtime.shell.openFromMenu(first)
        TestScreen(1024, 700) { LockedContent(locked) { AppShell(runtime) } }.use(test)
    }

    /** The search runs beside the window. */
    private fun TestScreen.waitFor(text: String) {
        repeat(300) {
            if (text in texts()) return
            Thread.sleep(10)
            settle(2)
        }
        error("$text never came: ${texts()}")
    }

    @Test
    fun `what is typed as the page opens goes into the search box`() {
        for (page in listOf(Screen.Pets, Screen.NewVisit())) {
            runtime.pets.changeQuery("")
            window(Screen.Reports) { screen ->
                runtime.shell.openFromMenu(page)
                screen.settle()
                assertTrue(screen.hasFocus(s.searchLabel), "$page")
                screen.type("mil")
                assertEquals("mil", screen.box(s.searchLabel), "$page")
                screen.waitFor("Milo")
            }
        }
    }

    @Test
    fun `coming back from a pet or a form leaves the keyboard alone`() = window(Screen.Pets) { screen ->
        screen.type("mil")
        screen.waitFor("Milo")
        screen.press(Key.Tab)
        screen.press(Key.Enter)
        assertEquals(Screen.PetDetail(milo.id), runtime.shell.screen)
        runtime.shell.back()
        screen.settle()
        assertEquals("mil", screen.box(s.searchLabel))
        assertFalse(screen.hasFocus(s.searchLabel), "after a pet")

        runtime.pets.changeQuery("Sari")
        screen.waitFor(s.editOwner)
        screen.click(s.editOwner)
        screen.click(s.back)
        assertFalse(screen.hasFocus(s.searchLabel), "after a form")
    }

    @Test
    fun `a page that opens behind the lock screen takes no keyboard`() {
        for (page in listOf(Screen.Pets, Screen.NewVisit())) {
            locked = false
            window(Screen.Reports) { screen ->
                locked = true
                screen.settle()
                runtime.shell.openFromMenu(page)
                screen.settle()
                locked = false
                screen.settle()
                assertFalse(screen.hasFocus(s.searchLabel), "$page")
            }
        }
    }

    @Test
    fun `a new visit for a pet that is known opens without the search`() = window(Screen.NewVisit(milo.id)) { screen ->
        assertTrue(s.whenTitle in screen.texts())
        assertEquals(null, screen.focused())
    }

    @Test
    fun `the label says what can be searched for, and nothing says it again`() = window(Screen.Pets) { screen ->
        assertFalse(screen.texts().any { "Anda bisa mencari" in it })
    }

    @Test
    fun `the forms have a line above the buttons and the edges of the other pages`() {
        budi
        val left = mutableListOf<Float>()
        fun TestScreen.lineAbove(button: String) {
            val top = textBounds(button).last().top.toInt()
            val picture = picture()
            assertTrue(
                (top - 40 until top).any { y -> listOf(300, 600, 1000).all { x -> picture[x, y] == LightPalette.border } },
                "no line above $button"
            )
        }
        window(Screen.AddPet(budi.id)) { screen ->
            screen.lineAbove(s.back)
            left += screen.textBounds(s.addPetTitle).single().left
            left += screen.textBounds("Budi Santoso").single().left
            left += screen.textBounds(s.petName).single().left
        }
        window(Screen.Pets) { screen ->
            left += screen.textBounds(s.searchLabel).single().left
            screen.type("Sari")
            screen.waitFor(s.editOwner)
            screen.click(s.editOwner)
            screen.lineAbove(s.back)
            left += screen.textBounds(s.ownerName).single().left
        }
        assertEquals(1, left.map { it.toInt() }.toSet().size, "$left")
    }
}
