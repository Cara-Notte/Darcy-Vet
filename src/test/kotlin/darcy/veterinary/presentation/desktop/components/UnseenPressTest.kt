package darcy.veterinary.presentation.desktop.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.items
import androidx.compose.material.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.dp
import darcy.veterinary.application.ReceiptService
import darcy.veterinary.domain.model.AppSettings
import darcy.veterinary.domain.model.AppointmentStatus
import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.infrastructure.memory.InMemorySettingsRepository
import darcy.veterinary.presentation.desktop.TestScreen
import darcy.veterinary.presentation.desktop.pixel.animalPicture
import darcy.veterinary.presentation.desktop.settings.PriceListScreen
import darcy.veterinary.presentation.desktop.settings.PriceListViewModel
import darcy.veterinary.presentation.desktop.settings.SettingsViewModel
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.desktop.today.TodayFixture
import darcy.veterinary.presentation.desktop.today.TodayScreen
import darcy.veterinary.presentation.desktop.visit.VisitScreen
import darcy.veterinary.presentation.desktop.visit.VisitViewModel
import darcy.veterinary.presentation.desktop.visit.quantity
import darcy.veterinary.presentation.print.FakeReceiptPrinter
import darcy.veterinary.presentation.print.ReceiptPrinting
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test

/** Enter and Space never press what is scrolled out of view. The first press shows it, and the next one is meant. */
class UnseenPressTest {
    private val s = IndonesianStrings
    private val keys = listOf(Key.Enter, Key.NumPadEnter, Key.Spacebar)

    private fun TestScreen.tabTo(most: Int = 60, isIt: (List<String>, Rect) -> Boolean) {
        repeat(most) {
            press(Key.Tab)
            focused()?.let { (texts, place) -> if (isIt(texts, place)) return }
        }
        error("Not reached by Tab, but ${focused()}")
    }

    /** Whether what has the keyboard is in view, give or take a rounded pixel. */
    private fun TestScreen.seesFocused(least: Float = 47f) = focused()!!.second.height >= least

    @Test
    fun `Datang in a row that was scrolled away first shows the row, and only the next press marks that pet`() {
        for (key in keys) for (far in listOf(12f, 100f)) {
            val clinic = TodayFixture()
            val visits = (0 until 30).associate { number ->
                val pet = clinic.patients.registerPet(clinic.milo.ownerId, "Hewan $number", "DOG").id
                "Hewan $number" to clinic.visit("2026-12-24T%02d:%02d".format(9 + number / 4, number % 4 * 15), petId = pet)
            }
            fun arrived() = visits.filterValues { clinic.visits.get(it).appointment.status == AppointmentStatus.WAITING }.keys
            TestScreen(798, 700) { TodayScreen(clinic.viewModel()) {} }.use { screen ->
                screen.tabTo { texts, place -> texts == listOf(s.arrive) && place.top > 400 }
                val row = screen.focused()!!.second.center.y
                val pet = visits.keys.minBy { name -> screen.textBounds(name).minOfOrNull { abs(it.center.y - row) } ?: 9999f }
                screen.scrollDown(far)
                assertEquals(0f, screen.focused()!!.second.height, "scrolled away by $far")

                screen.press(key)
                assertEquals(emptySet(), arrived(), "$key pressed what nobody saw")
                assertTrue(screen.seesFocused(), "${screen.focused()} after $far")
                assertTrue(screen.textBounds(pet).single().height > 20, "whose button it is: ${screen.textBounds(pet)}")

                screen.press(key)
                assertEquals(setOf(pet), arrived(), "$key, scrolled by $far")
            }
        }
    }

    @Test
    fun `plus on Bayar that was scrolled away first comes back into view`() {
        val clinic = TodayFixture()
        (1..40).forEach { clinic.prices.add("Layanan tambahan $it", 25_000) }
        val id = clinic.visit("2026-12-24T08:00", AppointmentStatus.AWAITING_PAYMENT)
        val viewModel = VisitViewModel(
            id, clinic.visits, clinic.workspace, clinic.prices, clinic.clock
        )
        val plus = s.addOne(s.service(ClinicService.CONSULTATION))
        TestScreen(798, 700) {
            VisitScreen(viewModel, noPrinting(clinic), {}) {}
        }.use { screen ->
            screen.tabTo { texts, _ -> plus in texts }
            screen.scrollDown(100f, screen.focused()!!.second.center)
            assertEquals(0f, screen.focused()!!.second.height, "scrolled away")

            screen.press(Key.Enter)
            assertEquals(0, viewModel.quantity(ClinicService.CONSULTATION))
            assertTrue(screen.seesFocused(), "${screen.focused()}")
            screen.press(Key.Enter)
            assertEquals(1, viewModel.quantity(ClinicService.CONSULTATION))
            screen.press(Key.Enter)
            assertEquals(2, viewModel.quantity(ClinicService.CONSULTATION))
        }
    }

    private fun noPrinting(clinic: TodayFixture) = ReceiptPrinting(
        ReceiptService(clinic.billing, clinic.patients, clinic.owners),
        FakeReceiptPrinter(), { AppSettings() }
    )

    /** Forty buttons in what scrolls, of which [pressed] says which were pressed. */
    private fun buttons(lazy: Boolean, height: Int = 400, pressed: MutableList<Int>) = TestScreen(600, height) {
        if (lazy) {
            LazyScrollArea(Modifier.fillMaxSize()) { items((0 until 40).toList()) { QuietButton("Tombol $it", { pressed += it }) } }
        } else {
            ScrollArea(Modifier.fillMaxSize()) { repeat(40) { QuietButton("Tombol $it", { pressed += it }) } }
        }
    }

    @Test
    fun `a button far above or below what is in view comes back first`() {
        for (lazy in listOf(true, false)) for (ticks in listOf(3f, 30f, 300f)) {
            val pressed = mutableListOf<Int>()
            buttons(lazy, pressed = pressed).use { screen ->
                screen.tabTo { texts, _ -> texts == listOf("Tombol 3") }
                screen.scrollDown(ticks * 10, Offset(300f, 200f))
                screen.press(Key.Enter)
                assertEquals(emptyList(), pressed, "lazy: $lazy, $ticks")
                assertTrue(screen.seesFocused(), "lazy: $lazy, $ticks: ${screen.focused()}")
                screen.press(Key.Enter)
                assertEquals(listOf(3), pressed)

                screen.tabTo { texts, _ -> texts == listOf("Tombol 36") }
                screen.scrollDown(-ticks * 10, Offset(300f, 200f))
                screen.press(Key.Spacebar)
                assertEquals(listOf(3), pressed)
                assertTrue(screen.seesFocused(), "lazy: $lazy, $ticks: ${screen.focused()}")
                screen.press(Key.Spacebar)
                assertEquals(listOf(3, 36), pressed)
            }
        }
    }

    @Test
    fun `holding the key only shows the button`() {
        for (key in keys) {
            val pressed = mutableListOf<Int>()
            buttons(lazy = false, pressed = pressed).use { screen ->
                screen.tabTo { texts, _ -> texts == listOf("Tombol 3") }
                screen.scrollDown(300f, Offset(300f, 200f))
                screen.hold(key)
                assertEquals(emptyList(), pressed, "$key held")
                assertTrue(screen.seesFocused())
                screen.press(key)
                assertEquals(listOf(3), pressed)
            }
        }
    }

    @Test
    fun `a button cut by the edge, of which most shows, is pressed at once`() {
        val pressed = mutableListOf<Int>()
        buttons(lazy = false, pressed = pressed).use { screen ->
            screen.tabTo { texts, _ -> texts == listOf("Tombol 1") }
            var step = 0
            while (screen.focused()!!.second.height > 40f && step++ < 200) screen.scrollDown(0.5f, Offset(300f, 200f))
            assertTrue(screen.focused()!!.second.height in 24f..40f, "${screen.focused()}")
            screen.press(Key.Enter)
            assertEquals(listOf(1), pressed)
        }
    }

    @Test
    fun `a button that nothing can bring further into view is pressed by the second press`() {
        var pressed = 0
        TestScreen(600, 300) {
            Box(Modifier.height(18.dp).clipToBounds()) {
                Box(Modifier.wrapContentHeight(Alignment.Top, unbounded = true).padding(top = 12.dp)) { QuietButton("Terpotong", { pressed++ }) }
            }
        }.use { screen ->
            screen.press(Key.Tab)
            assertEquals(6f, screen.focused()!!.second.height)
            screen.press(Key.Enter)
            assertEquals(0, pressed)
            screen.press(Key.Enter)
            assertEquals(1, pressed)
        }
    }

    @Test
    fun `what is higher than its view is pressed at once while a good part of it shows`() {
        var picked by mutableStateOf(0)
        TestScreen(600, 300) {
            ScrollArea(Modifier.fillMaxSize()) {
                Choice("Tinggi", picked > 0, enabled = true, Modifier.fillMaxWidth().height(900.dp)) { picked++ }
                Box(Modifier.height(1500.dp)) { Text("Bawah") }
            }
        }.use { screen ->
            screen.press(Key.Tab)
            screen.press(Key.Enter)
            assertEquals(1, picked)
            screen.scrollDown(500f, Offset(300f, 150f))
            assertEquals(0f, screen.focused()!!.second.height)
            screen.press(Key.Enter)
            assertEquals(1, picked)
            screen.press(Key.Enter)
            assertEquals(2, picked)
        }
    }

    @Test
    fun `a picture of the animal grid that was scrolled away is not picked unseen`() {
        var picked by mutableStateOf<String?>(null)
        TestScreen(700, 300) {
            ScrollArea(Modifier.fillMaxSize()) {
                IconChoice(listOf("a", "b", "c"), picked, { animalPicture("DOG") }, { it }) { picked = it }
                Box(Modifier.height(1500.dp)) { Text("Bawah") }
            }
        }.use { screen ->
            screen.press(Key.Tab)
            screen.press(Key.DirectionRight)
            screen.scrollDown(500f, Offset(300f, 150f))
            screen.press(Key.Spacebar)
            assertEquals(null, picked)
            screen.press(Key.Spacebar)
            assertEquals("b", picked)
        }
    }

    @Test
    fun `Enter in a text box is left alone, also out of view`() {
        var entered = 0
        TestScreen(600, 300) {
            ScrollArea(Modifier.fillMaxSize()) {
                Column { LabeledField("Nama", "", {}, onEnter = { entered++ }) }
                Box(Modifier.height(1500.dp)) { Text("Bawah") }
            }
        }.use { screen ->
            screen.press(Key.Tab)
            screen.scrollDown(500f, Offset(300f, 150f))
            screen.press(Key.Enter)
            assertEquals(1, entered)
        }
    }

    @Test
    fun `Tampilkan lagi that was scrolled away first comes back into view`() {
        val clinic = TodayFixture()
        val hidden = clinic.prices.add("Aaa", 25_000).id
        (1..30).forEach { clinic.prices.add("Layanan tambahan $it", 25_000) }
        clinic.prices.setHidden(hidden, true)
        val viewModel = PriceListViewModel(clinic.prices).apply { showHidden = true }
        TestScreen(798, 700) { PriceListScreen(viewModel, SettingsViewModel(InMemorySettingsRepository(), clinic.prices), {}) }.use { screen ->
            screen.tabTo { texts, _ -> texts == listOf(s.showService) }
            screen.scrollDown(500f)
            assertEquals(0f, screen.focused()!!.second.height, "scrolled away")
            screen.press(Key.Enter)
            assertTrue(clinic.prices.all().single { it.id == hidden }.hidden, "shown again unseen")
            assertTrue(screen.seesFocused())
            screen.press(Key.Enter)
            assertTrue(!clinic.prices.all().single { it.id == hidden }.hidden)
        }
    }
}
