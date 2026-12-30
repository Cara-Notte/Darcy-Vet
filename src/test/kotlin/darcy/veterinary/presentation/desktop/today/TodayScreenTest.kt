package darcy.veterinary.presentation.desktop.today

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.unit.Density
import darcy.veterinary.domain.model.AppointmentStatus
import darcy.veterinary.presentation.desktop.TestScreen
import darcy.veterinary.presentation.desktop.backup.BackupNotice
import darcy.veterinary.presentation.desktop.shell.Screen
import darcy.veterinary.presentation.desktop.text.EnglishStrings
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.text.dayAndDate
import darcy.veterinary.presentation.desktop.theme.LightPalette
import darcy.veterinary.presentation.desktop.theme.LocalMotion
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

@OptIn(InternalComposeUiApi::class)
class TodayScreenTest {
    private val fixture = TodayFixture()
    private val opened = mutableListOf<Screen>()

    private class Keyboard(private val scene: ImageComposeScene) {
        private var time = 0L

        fun settle() = repeat(5) { time += 100_000_000L; scene.render(time) }

        fun press(key: Key, times: Int = 1) = repeat(times) {
            scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown))
            scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp))
            settle()
        }
    }

    @Test
    fun `an arrival happens in place, and the next step and the row open the visit`() {
        val id = fixture.visit("2026-12-24T09:00")
        val viewModel = fixture.viewModel()
        val scene = ImageComposeScene(900, 700, Density(1f)) { TodayScreen(viewModel) { opened += it } }
        val keyboard = Keyboard(scene)

        try {
            keyboard.settle()
            keyboard.press(Key.Tab, times = 6) // new visit, previous, date, next, the row, its button
            keyboard.press(Key.Enter)
            assertEquals(AppointmentStatus.WAITING, fixture.visits.get(id).appointment.status)
            assertEquals(emptyList(), opened)

            keyboard.press(Key.Enter) // the same button now asks for the vet's notes
            assertEquals(listOf<Screen>(Screen.VisitDetail(id)), opened)
        } finally {
            scene.close()
        }
    }

    @Test
    fun `the row opens the visit and the top button starts a new one`() {
        val id = fixture.visit("2026-12-24T09:00")
        val viewModel = fixture.viewModel()
        val scene = ImageComposeScene(900, 700, Density(1f)) { TodayScreen(viewModel) { opened += it } }
        val keyboard = Keyboard(scene)

        try {
            keyboard.settle()
            keyboard.press(Key.Tab)
            keyboard.press(Key.Enter)
            keyboard.press(Key.Tab, times = 4)
            keyboard.press(Key.Enter)
            assertEquals(listOf(Screen.NewVisit(), Screen.VisitDetail(id)), opened)
            assertEquals(AppointmentStatus.SCHEDULED, fixture.visits.get(id).appointment.status)
        } finally {
            scene.close()
        }
    }

    @Test
    fun `a booking for a later day can only be viewed`() {
        val id = fixture.visit("2026-12-25T09:00")
        val viewModel = fixture.viewModel()
        viewModel.nextDay()
        val scene = ImageComposeScene(900, 700, Density(1f)) { TodayScreen(viewModel) { opened += it } }
        val keyboard = Keyboard(scene)

        try {
            keyboard.settle()
            // new visit, previous, date, next, back to today, the row, its button
            keyboard.press(Key.Tab, times = 7)
            keyboard.press(Key.Enter)
            assertEquals(listOf<Screen>(Screen.VisitDetail(id)), opened)
            assertEquals(AppointmentStatus.SCHEDULED, fixture.visits.get(id).appointment.status)
        } finally {
            scene.close()
        }
    }

    private val s = IndonesianStrings

    /** Bruno and Coco booked after Milo, who is on top. */
    private val coco = fixture.patients.registerPet(fixture.milo.ownerId, "Coco", "RABBIT", allergies = listOf("Penisilin"))
    private val bruno = fixture.patients.registerPet(fixture.milo.ownerId, "Bruno", "DOG")

    private fun screen(
        viewModel: TodayViewModel, width: Int = 798, height: Int = 700, motion: Boolean = false, notice: BackupNotice? = null
    ) = TestScreen(width, height) {
        CompositionLocalProvider(LocalMotion provides motion) { TodayScreen(viewModel, notice) { opened += it } }
    }

    private fun status(id: String) = fixture.visits.get(id).appointment.status

    /** The button [label] in the row or block of [pet]. */
    private fun TestScreen.buttonOf(pet: String, label: String): Offset {
        val row = places(pet).single()
        return places(label).minBy { abs(it.y - row.y) }
    }

    @Test
    fun `after Datang the second click of a double-click presses nothing, although the row moved`() {
        for (draw in listOf(true, false)) {
            for (pressed in listOf("Milo", "Bruno", "Coco")) {
                val clinic = TodayFixture()
                val pets = listOf(clinic.milo) + listOf("Bruno", "Coco", "Kiko").map {
                    clinic.patients.registerPet(clinic.milo.ownerId, it, "DOG")
                }
                val visits = pets.mapIndexed { index, pet -> pet.name to clinic.visit("2026-12-24T${10 + index}:00", petId = pet.id) }
                opened.clear()
                screen(clinic.viewModel()).use { screen ->
                    // The list moved as the day was read, and takes no click for half a second after that.
                    screen.settle()
                    screen.doubleClick(screen.buttonOf(pressed, s.arrive), draw)

                    val arrived = visits.filter { (_, id) -> clinic.visits.get(id).appointment.status == AppointmentStatus.WAITING }
                    assertEquals(listOf(pressed), arrived.map { it.first }, "drawn between: $draw")
                    assertEquals(emptyList(), opened)

                    // A click after that is meant.
                    screen.click(s.enterNotes)
                    assertEquals(listOf<Screen>(Screen.VisitDetail(arrived.single().second)), opened)
                }
            }
        }
    }

    @Test
    fun `a click just after the clock moved a visit presses nothing`() {
        fixture.visit("2026-12-24T09:00")
        fixture.visit("2026-12-24T12:00", petId = bruno.id)
        fixture.clock.set("2026-12-24T09:30")
        val viewModel = fixture.viewModel()
        screen(viewModel).use { screen ->
            val aimedAt = screen.buttonOf("Bruno", s.arrive)
            fixture.clock.set("2026-12-24T09:31")
            viewModel.refresh()
            screen.settle(2)

            screen.click(aimedAt, draw = false)
            screen.settle()
            assertEquals(2, viewModel.board.visits.count { it.status == AppointmentStatus.SCHEDULED })
            assertEquals(emptyList(), opened)
        }
    }

    /** Milo on top until 09:31, and Bruno after him. The page is drawn at 09:30. */
    private fun untilTooLate(test: (screen: TestScreen, milo: String, bruno: String, passes: () -> Unit) -> Unit) {
        val milo = fixture.visit("2026-12-24T09:00")
        val brunos = fixture.visit("2026-12-24T12:00", petId = bruno.id)
        fixture.clock.set("2026-12-24T09:30")
        val viewModel = fixture.viewModel()
        screen(viewModel).use { screen ->
            test(screen, milo, brunos) {
                fixture.clock.set("2026-12-24T09:31")
                viewModel.refresh()
                screen.settle()
                assertEquals(brunos, viewModel.next?.visitId)
            }
        }
    }

    private fun TestScreen.hasKeyboard(pet: String, label: String): Boolean =
        focused()?.let { (texts, place) -> texts == listOf(label) && place.contains(buttonOf(pet, label)) } == true

    private fun TestScreen.tabTo(pet: String, label: String) {
        repeat(40) {
            if (hasKeyboard(pet, label)) return
            press(Key.Tab)
        }
        fail("No $label of $pet")
    }

    @Test
    fun `the keyboard goes along with a visit that the clock takes off the top`() = untilTooLate { screen, milo, bruno, passes ->
        screen.tabTo("Milo", s.arrive)
        passes()
        assertTrue(screen.hasKeyboard("Milo", s.arrive), "${screen.focused()}")

        screen.press(Key.Enter)
        assertEquals(AppointmentStatus.WAITING, status(milo))
        assertEquals(AppointmentStatus.SCHEDULED, status(bruno))
    }

    @Test
    fun `the keyboard goes along with a visit that the clock brings to the top`() = untilTooLate { screen, milo, bruno, passes ->
        screen.tabTo("Bruno", s.arrive)
        passes()
        assertTrue(screen.hasKeyboard("Bruno", s.arrive), "${screen.focused()}")

        screen.press(Key.Enter)
        assertEquals(AppointmentStatus.WAITING, status(bruno))
        assertEquals(AppointmentStatus.SCHEDULED, status(milo))
    }

    @Test
    fun `a press on the visit on top does nothing to the one that takes its place`() = untilTooLate { screen, milo, bruno, passes ->
        val at = screen.buttonOf("Milo", s.arrive)
        screen.mouseDown(at)
        passes()
        screen.mouseUp(at)
        assertEquals(listOf(AppointmentStatus.SCHEDULED, AppointmentStatus.SCHEDULED), listOf(status(milo), status(bruno)))
        assertEquals(emptyList(), opened)
    }

    @Test
    fun `a press on a row does nothing when the clock moves it to the top`() = untilTooLate { screen, milo, bruno, passes ->
        val at = screen.buttonOf("Bruno", s.arrive)
        screen.mouseDown(at)
        passes()
        screen.mouseUp(at)
        assertEquals(listOf(AppointmentStatus.SCHEDULED, AppointmentStatus.SCHEDULED), listOf(status(milo), status(bruno)))
        assertEquals(emptyList(), opened)
    }

    @Test
    fun `the keyboard follows a visit to a row far down the list`() {
        for (day in 1..20) fixture.visit("2026-12-%02dT09:00".format(day), petId = bruno.id)
        val milo = fixture.visit("2026-12-24T09:00")
        fixture.clock.set("2026-12-24T09:30")
        val viewModel = fixture.viewModel()
        screen(viewModel).use { screen ->
            screen.tabTo("Milo", s.arrive)
            fixture.clock.set("2026-12-24T09:31")
            viewModel.refresh()
            screen.settle()

            screen.press(Key.Enter)
            assertEquals(AppointmentStatus.WAITING, status(milo))
        }
    }

    @Test
    fun `a notice that comes or goes by itself lets no press through to what moved`() {
        for (before in listOf(null, BackupNotice.PC_FAILED)) {
            val clinic = TodayFixture()
            for (hour in 9..14) clinic.visit("2026-12-24T%02d:00".format(hour))
            val viewModel = clinic.viewModel()
            var notice by mutableStateOf(before)
            val pressed = mutableListOf<BackupNotice>()
            TestScreen(798, 700) {
                TodayScreen(viewModel, notice, onOpenBackup = { pressed += it }) { opened += it }
            }.use { screen ->
                fun nothing(what: String) {
                    assertTrue(clinic.stored.findAll().all { it.status == AppointmentStatus.SCHEDULED }, "$what, $before")
                    assertEquals(0, opened.size + pressed.size, "$what, $before")
                }
                fun change() {
                    val shown = s.backupNotice(BackupNotice.PC_FAILED) in screen.texts()
                    notice = if (notice == null) BackupNotice.PC_FAILED else null
                    screen.settle(1, millis = 10)
                    assertEquals(!shown, s.backupNotice(BackupNotice.PC_FAILED) in screen.texts(), "drawn")
                }
                val row = screen.places(s.arrive)[2]
                // Where the notice's button is, or comes.
                val top = Offset(690f, 167f)
                for (at in listOf(row, top)) {
                    change()
                    screen.pass(600)
                    screen.click(at)
                    nothing("a press right after it")

                    screen.mouseDown(at)
                    change()
                    screen.settle()
                    screen.mouseUp(at)
                    nothing("a release after it")
                }
                screen.click(row)
                assertTrue(opened.size + clinic.stored.findAll().count { it.status != AppointmentStatus.SCHEDULED } > 0)
                opened.clear()
            }
        }
    }

    @Test
    fun `a warning that doesn't fit says how many more there are`() {
        val kiko = fixture.patients.registerPet(
            fixture.milo.ownerId, "Kiko", "TURTLE",
            allergies = listOf("Penisilin", "Ayam", "Kacang", "Telur", "Susu"), medicalConditions = listOf("Asma", "Epilepsi")
        )
        val some = fixture.patients.registerPet(
            fixture.milo.ownerId, "Some", "CAT", allergies = listOf("Penisilin", "Ayam"), medicalConditions = listOf("Asma")
        )
        fixture.visit("2026-12-24T09:00", petId = some.id)
        fixture.visit("2026-12-24T10:00", petId = kiko.id)
        screen(fixture.viewModel()).use { screen ->
            val drawn = screen.drawnTexts()
            assertTrue("Alergi: Penisilin, Ayam · Penyakit: Asma" in drawn, "$drawn")
            assertTrue(drawn.any { it.startsWith("Alergi: Penisilin") && Regex(""" \+\d\u00A0lagi$""").containsMatchIn(it) }, "$drawn")
            assertTrue(screen.readable().any { "Alergi: Penisilin, Ayam, Kacang, Telur, Susu · Penyakit: Asma, Epilepsi" in it })
        }
    }

    @Test
    fun `a long breed leaves room for the owner on top, and a long owner for the breed`() {
        fun shown(breed: String, owner: String): Map<String, Boolean> {
            val clinic = TodayFixture()
            val pet = clinic.patients.registerPet(clinic.owners.registerOwner(owner, "0899").id, "Kiko", "RABBIT", breed)
            clinic.visit("2026-12-24T09:00", petId = pet.id)
            return screen(clinic.viewModel()).use { screen ->
                listOf("Kelinci, $breed", "· $owner").associateWith(screen::isEllipsized)
            }
        }
        val longBreed = "Netherland Dwarf campuran Holland Lop dan Rex"
        val longOwner = "Raden Ajeng Kusumawardhani Prameswari Hadiningrat Putri"

        assertEquals(listOf(true, false), shown(longBreed, "Budi Santoso").values.toList())
        assertEquals(listOf(false, true), shown("Rex", longOwner).values.toList())
        assertEquals(listOf(true, true), shown(longBreed, longOwner).values.toList())
        assertEquals(listOf(false, false), shown("Rex", "Budi Santoso").values.toList())
    }

    @Test
    fun `the date of an earlier year takes at most two lines`() {
        for (month in 1..12) fixture.visit("2025-%02d-28T09:00".format(month), AppointmentStatus.AWAITING_PAYMENT)
        screen(fixture.viewModel(), height = 2000).use { screen ->
            val dates = screen.texts().filter { it.endsWith("2025") }
            assertEquals(12, dates.size)
            dates.forEach { assertEquals(2, screen.lines(it), it); assertFalse(screen.isEllipsized(it), it) }
        }
    }

    @Test
    fun `the buttons of the rows are equally high when there is room`() {
        fixture.visit("2026-12-24T07:00", AppointmentStatus.WAITING)
        fixture.visit("2026-12-24T08:00", AppointmentStatus.WAITING, bruno.id)
        val viewModel = fixture.viewModel()
        for (strings in listOf(IndonesianStrings, EnglishStrings)) {
            TestScreen(974, 760) {
                CompositionLocalProvider(LocalStrings provides strings) { TodayScreen(viewModel) {} }
            }.use { screen -> assertEquals(1, screen.places(strings.enterNotes).size - 1); assertEquals(1, screen.lines(strings.enterNotes)) }
        }
    }

    @Test
    fun `a double-click on a day in the calendar presses nothing on the page behind it`() {
        for (hour in 10..14) fixture.visit("2026-12-24T$hour:00", petId = bruno.id)
        val viewModel = fixture.viewModel()
        viewModel.nextDay()
        // The whole page is filled with rows, whichever day is picked.
        for (hour in 10..14) fixture.visit("2026-12-25T$hour:00", petId = coco.id)
        screen(viewModel).use { screen ->
            screen.click(s.dayAndDate(viewModel.date))
            screen.pass(600)
            screen.doubleClick(screen.places("24").single())

            assertEquals(viewModel.today, viewModel.date)
            assertEquals(emptyList(), opened)
            assertTrue(viewModel.board.visits.all { it.status == AppointmentStatus.SCHEDULED })
        }
    }

    @Test
    fun `arrows, calendar, Kembali ke hari ini and the backup notice still work`() {
        fixture.visit("2026-12-24T09:00")
        val viewModel = fixture.viewModel()
        val notices = mutableListOf<BackupNotice>()
        TestScreen(798, 700) {
            TodayScreen(viewModel, BackupNotice.PC_FAILED, onOpenBackup = { notices += it }) { opened += it }
        }.use { screen ->
            // The arrows stay under the mouse, so each of some fast clicks counts, also those over today.
            screen.doubleClick(screen.buttonDescribed(s.previousDay))
            assertEquals(viewModel.today.minusDays(2), viewModel.date)
            screen.pass(600)
            repeat(2) {
                screen.doubleClick(screen.buttonDescribed(s.nextDay))
                screen.pass(150)
            }
            assertEquals(viewModel.today.plusDays(2), viewModel.date)
            assertTrue(s.noVisitsThatDay in screen.texts())
            assertTrue(s.visitsTitle in screen.texts())

            screen.click(s.backToToday)
            assertEquals(viewModel.today, viewModel.date)
            assertTrue(s.backToToday !in screen.texts())

            screen.click(s.dayAndDate(viewModel.today))
            screen.pass(600)
            screen.click(screen.places("30").single())
            assertEquals(viewModel.today.plusDays(6), viewModel.date)

            screen.click(s.seeBackup)
            assertEquals(listOf(BackupNotice.PC_FAILED), notices)
            screen.click(s.newVisit)
            assertEquals(listOf<Screen>(Screen.NewVisit()), opened)
        }
    }

    /** Whether a row has blocks, above the state in words. */
    private fun TestScreen.hasBlocks(state: String): Boolean {
        val word = places(state).single()
        val picture = picture()
        val blocks = setOf(LightPalette.strong, LightPalette.textMuted, LightPalette.border)
        return (word.y.toInt() - 30..word.y.toInt() - 14).any { y ->
            (STATE_LEFT until STATE_LEFT + 130).any { x -> picture[x, y] in blocks }
        }
    }

    @Test
    fun `a cancelled visit has no blocks`() {
        fixture.visit("2026-12-23T09:00", AppointmentStatus.CANCELLED)
        fixture.visit("2026-12-23T10:00", AppointmentStatus.COMPLETED)
        fixture.visit("2026-12-23T11:00", AppointmentStatus.SCHEDULED)
        val viewModel = fixture.viewModel()
        viewModel.previousDay()
        screen(viewModel).use { screen ->
            assertTrue(screen.hasBlocks(s.status(AppointmentStatus.COMPLETED)))
            assertTrue(screen.hasBlocks(s.status(AppointmentStatus.SCHEDULED)))
            assertFalse(screen.hasBlocks(s.status(AppointmentStatus.CANCELLED)))
            assertEquals("Dibatalkan", s.status(AppointmentStatus.CANCELLED))
        }
    }

    @Test
    fun `an allergy is a red block on top and in a row, and one that is cut can be read whole`() {
        val long = "Penisilin dan semua obat dari kelompok yang sama, juga dalam salep dan obat tetes"
        val kiko = fixture.patients.registerPet(
            fixture.milo.ownerId, "Kiko", "TURTLE", allergies = listOf(long), medicalConditions = listOf("Asma")
        )
        fixture.visit("2026-12-24T09:00", petId = coco.id)
        fixture.visit("2026-12-24T10:00", petId = kiko.id)
        fixture.visit("2026-12-24T11:00")
        screen(fixture.viewModel()).use { screen ->
            val short = "Alergi: Penisilin"
            val whole = "Alergi: $long · Penyakit: Asma"
            val picture = screen.picture()
            for (text in listOf(short, whole)) {
                val place = screen.places(text).single()
                val red = (0 until 790).count { picture[it, place.y.toInt()] == LightPalette.alert }
                assertTrue(red > 20, "$text: $red red pixels")
            }
            assertTrue(short in screen.drawnTexts())
            assertFalse(whole in screen.drawnTexts())
            assertTrue(screen.readable().any { whole in it })

            screen.rest(screen.places(short).single())
            assertEquals(1, screen.places(short).size, "no tooltip")
            screen.rest(screen.places(whole).single())
            assertEquals(2, screen.places(whole).size, "with its tooltip")
        }
    }

    @Test
    fun `an arrival by keyboard takes the keyboard along to the block on top`() {
        fixture.visit("2026-12-24T09:00")
        val second = fixture.visit("2026-12-24T10:00", petId = bruno.id)
        screen(fixture.viewModel()).use { screen ->
            screen.click(screen.buttonDescribed(s.previousDay))
            screen.click(s.backToToday)
            while (screen.focused()?.let { (texts, place) -> texts == listOf(s.arrive) && place.top > 300 } != true) {
                screen.press(Key.Tab)
            }

            screen.press(Key.Enter)
            assertEquals(AppointmentStatus.WAITING, status(second))
            assertEquals(listOf(s.enterNotes), screen.focused()?.first)

            screen.press(Key.Enter)
            assertEquals(listOf<Screen>(Screen.VisitDetail(second)), opened)
        }
    }

    @Test
    fun `an arrival by keyboard that stays in the list keeps the keyboard on its button`() {
        fixture.visit("2026-12-24T08:00", AppointmentStatus.WAITING)
        val second = fixture.visit("2026-12-24T10:00", petId = bruno.id)
        screen(fixture.viewModel()).use { screen ->
            while (screen.focused()?.first != listOf(s.arrive)) screen.press(Key.Tab)

            screen.press(Key.Enter)
            assertEquals(AppointmentStatus.WAITING, status(second))
            screen.press(Key.Enter)
            assertEquals(listOf<Screen>(Screen.VisitDetail(second)), opened)
        }
    }

    @Test
    fun `back to today by keyboard leaves the keyboard on the date`() {
        val viewModel = fixture.viewModel()
        viewModel.nextDay()
        screen(viewModel).use { screen ->
            while (screen.focused()?.first != listOf(s.backToToday)) screen.press(Key.Tab)
            screen.press(Key.Enter)

            assertEquals(viewModel.today, viewModel.date)
            assertEquals(listOf(s.dayAndDate(viewModel.today)), screen.focused()?.first)
        }
    }

    @Test
    fun `with 40 visits only the rows scroll, and the keyboard brings each into view`() {
        repeat(40) { fixture.visit("2026-12-24T%02d:%02d".format(9 + it / 4, it % 4 * 15), petId = if (it == 0) coco.id else bruno.id) }
        screen(fixture.viewModel()).use { screen ->
            val top = screen.places("Coco").single()
            assertTrue(screen.places("Bruno").count { it.y < 660 } >= 3, "rows in a window of 700")

            val rows = mutableSetOf<String>()
            // The five at the top, the block and its button, then each row and its button.
            repeat(4 + 2 + 2 * 39) {
                screen.press(Key.Tab)
                val (texts, place) = checkNotNull(screen.focused()) { "Nothing has the keyboard after ${it + 1} times Tab" }
                assertTrue(place.top >= 0 && place.bottom <= 700, "$texts at $place")
                if ("Bruno" in texts) {
                    rows += texts.first()
                    assertTrue(place.top > top.y, "$texts is behind the block on top")
                }
            }
            assertEquals(39, rows.size)
            assertEquals("18.45", rows.last())
            assertEquals(top, screen.places("Coco").single())
            assertEquals(1, screen.places(s.menuToday).size)
        }
    }

    @Test
    fun `at the top of the list a visit that comes above the others is in view`() {
        fixture.visit("2026-12-24T09:00")
        for (hour in 10..20) fixture.visit("2026-12-24T$hour:00", petId = bruno.id)
        fixture.visit("2026-12-24T10:30", petId = coco.id)
        screen(fixture.viewModel()).use { screen ->
            screen.click(screen.buttonOf("Coco", s.arrive))

            // Milo is back in the list, as its first.
            val milo = screen.places("Milo").single()
            assertTrue(milo.y < screen.places("Bruno").first().y && milo.y > screen.places("Coco").single().y + 60, "$milo")
        }
    }

    @Test
    fun `a row moves for at most 200 ms after Datang, and at once without motion or by itself`() {
        for ((motion, byItself) in listOf(true to false, false to false, true to true)) {
            val clinic = TodayFixture()
            clinic.visit("2026-12-24T09:00")
            val kiko = clinic.patients.registerPet(clinic.milo.ownerId, "Kiko", "TURTLE")
            clinic.visit("2026-12-24T10:00", petId = kiko.id)
            val viewModel = clinic.viewModel()
            screen(viewModel, motion = motion).use { screen ->
                clinic.clock.set(if (byItself) "2026-12-24T09:31" else "2026-12-24T08:00")
                // Between Milo and Kiko, who move for it.
                val coco = clinic.patients.registerPet(clinic.milo.ownerId, "Coco", "RABBIT")
                val between = clinic.visit("2026-12-24T09:40", petId = coco.id)
                fun kiko() = screen.places("Kiko").single().y
                val before = kiko()
                if (byItself) viewModel.refresh() else viewModel.arrive(between)

                val steps = List(20) { screen.settle(1, millis = 10); kiko() }.dropWhile { it == before }
                val end = steps.last()

                assertTrue(end != before, "it moved")
                assertEquals(motion && !byItself, steps.first() != end, "$motion, $byItself: $steps")
            }
        }
    }
}

/** Where the blocks of a row begin in a page 798 wide. */
private const val STATE_LEFT = 798 - 24 - 140 - 14 - 132
