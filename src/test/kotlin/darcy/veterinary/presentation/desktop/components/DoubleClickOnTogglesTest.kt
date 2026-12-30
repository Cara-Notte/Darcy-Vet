package darcy.veterinary.presentation.desktop.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import darcy.veterinary.application.ReceiptService
import darcy.veterinary.domain.model.AppSettings
import darcy.veterinary.domain.model.PetSex
import darcy.veterinary.infrastructure.memory.InMemorySettingsRepository
import darcy.veterinary.presentation.desktop.TestScreen
import darcy.veterinary.presentation.desktop.newvisit.PetFormFields
import darcy.veterinary.presentation.desktop.newvisit.PetFormState
import darcy.veterinary.presentation.desktop.pets.PetDetailScreen
import darcy.veterinary.presentation.desktop.pets.PetDetailViewModel
import darcy.veterinary.presentation.desktop.settings.PriceListScreen
import darcy.veterinary.presentation.desktop.settings.PriceListViewModel
import darcy.veterinary.presentation.desktop.settings.SettingsViewModel
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.desktop.today.TodayFixture
import darcy.veterinary.presentation.print.FakeReceiptPrinter
import darcy.veterinary.presentation.print.ReceiptPrinting
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test

/** A double-click on what opens and closes, or on what can be taken back, does what one click does. */
class DoubleClickOnTogglesTest {
    private val s = IndonesianStrings
    private val draws = listOf(true, false)
    private var form by mutableStateOf(PetFormState(name = "Coco", species = "RABBIT", showDetails = true))

    /** Low, so that the page is scrolled and can move. */
    private fun formScreen() = TestScreen(760, 420) {
        ScrollArea(Modifier.fillMaxSize()) { PetFormFields(form, { form = it }, { emptyList() }) }
    }

    /** Scrolls until [text] is well in view, and gives where it is. */
    private fun TestScreen.find(text: String): Offset {
        repeat(60) {
            places(text).firstOrNull { it.y in 20f..400f }?.let { return it }
            scrollDown(3f, Offset(400f, 200f))
        }
        error("$text is not on the page")
    }

    @Test
    fun `a double-click on a sex picks it, and a later click takes it back`() {
        for (draw in draws) {
            form = form.copy(sex = null)
            formScreen().use { screen ->
                val female = screen.find(s.sex(PetSex.FEMALE))
                screen.pass(600)
                screen.doubleClick(female, draw)
                assertEquals(PetSex.FEMALE, form.sex, "drawn between: $draw")

                // Another one, picked right after, is meant.
                screen.pass(200)
                screen.click(screen.places(s.sex(PetSex.MALE)).single())
                assertEquals(PetSex.MALE, form.sex)
                screen.pass(600)
                screen.click(screen.places(s.sex(PetSex.MALE)).single())
                assertEquals(null, form.sex)
            }
        }
    }

    @Test
    fun `a double-click opens the details, and another one closes them and presses nothing else`() {
        for (draw in draws) {
            form = PetFormState(name = "Coco", species = "RABBIT")
            formScreen().use { screen ->
                val before = form
                screen.pass(600)
                screen.doubleClick(screen.find(s.moreDetails), draw)
                assertEquals(before.copy(showDetails = true), form, "drawn between: $draw")
                screen.pass(600)
                screen.doubleClick(screen.find(s.hideDetails), draw)
                assertEquals(before, form, "drawn between: $draw")
            }
        }
    }

    @Test
    fun `a double-click on the month button opens the months and picks none`() {
        for (draw in draws) {
            form = PetFormState(name = "Coco", species = "RABBIT", showDetails = true)
            formScreen().use { screen ->
                screen.pass(600)
                screen.doubleClick(screen.find(s.chooseMonth), draw)
                assertTrue(s.monthNames.last() in screen.texts(), "drawn between: $draw")
                assertEquals(null, form.birthMonth)
            }
        }
    }

    @Test
    fun `a double-click on the eye shows the password`() {
        for (draw in draws) {
            TestScreen(600, 200) { Column(Modifier.padding(10.dp)) { PasswordField("Kata sandi", "rahasia", {}, null) } }.use { screen ->
                screen.pass(600)
                screen.doubleClick(screen.buttonDescribed(s.showPassword), draw)
                assertTrue(s.hidePassword in screen.readable(), "drawn between: $draw")
                screen.pass(600)
                screen.doubleClick(screen.buttonDescribed(s.hidePassword), draw)
                assertTrue(s.showPassword in screen.readable(), "drawn between: $draw")
            }
        }
    }

    @Test
    fun `a double-click opens the earlier versions of a note`() {
        for (draw in draws) {
            val clinic = TodayFixture()
            val note = clinic.records.createRecord(clinic.milo.id, "Flu", "Istirahat", "", veterinarianName = null)
            clinic.records.updateRecord(note.id, "Flu berat", "Istirahat", "", null)
            val viewModel = PetDetailViewModel(
                clinic.milo.id, clinic.workspace, clinic.owners, clinic.patients, clinic.records, clinic.billing,
                clinic.visits, clinic.clock
            )
            val printing = ReceiptPrinting(
                ReceiptService(clinic.billing, clinic.patients, clinic.owners), FakeReceiptPrinter(), { AppSettings() }
            )
            TestScreen(800, 700) { PetDetailScreen(viewModel, printing) {} }.use { screen ->
                screen.pass(600)
                screen.doubleClick(screen.places(s.showPreviousVersions).single(), draw)
                assertTrue(s.hidePreviousVersions in screen.texts(), "drawn between: $draw")
                assertTrue("Flu" in screen.texts())
            }
        }
    }

    @Test
    fun `a double-click shows the hidden services and does nothing to them`() {
        for (draw in draws) {
            val clinic = TodayFixture()
            val hidden = clinic.prices.add("Zzz", 25_000).id
            clinic.prices.setHidden(hidden, true)
            val viewModel = PriceListViewModel(clinic.prices)
            TestScreen(900, 1400) { PriceListScreen(viewModel, SettingsViewModel(InMemorySettingsRepository(), clinic.prices), {}) }.use { screen ->
                screen.pass(600)
                // The service comes where the button was.
                screen.doubleClick(screen.places(s.showHiddenServices).single(), draw)
                assertTrue(viewModel.showHidden, "drawn between: $draw")
                assertTrue(clinic.prices.all().single { it.id == hidden }.hidden)
                assertEquals(null, viewModel.form)
            }
        }
    }
}
