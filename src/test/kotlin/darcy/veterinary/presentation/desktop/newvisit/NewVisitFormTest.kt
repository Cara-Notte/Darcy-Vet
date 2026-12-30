package darcy.veterinary.presentation.desktop.newvisit

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import darcy.veterinary.domain.model.Species
import darcy.veterinary.presentation.desktop.access.LockedContent
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.presentation.desktop.DesktopRuntimeFactory
import darcy.veterinary.presentation.desktop.TestScreen
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.print.FakeReceiptPrinter
import darcy.veterinary.domain.model.VisitType
import darcy.veterinary.presentation.desktop.pets.PetDetailScreen
import darcy.veterinary.presentation.desktop.pets.PetDetailViewModel
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

private val strings = IndonesianStrings
private const val WHOLE_TILE = 170f

/** The form and the search of a new visit on screen, used with the mouse and the keyboard. */
class NewVisitFormTest {
    @TempDir
    lateinit var tempDir: Path

    private val runtime by lazy {
        DesktopRuntimeFactory.sqlite(
            DatabaseConfig(tempDir.resolve("darcy-vet.db"), tempDir.resolve("backups")),
            printer = FakeReceiptPrinter()
        )
    }

    private fun viewModel() = with(runtime.appRuntime) {
        NewVisitViewModel(petFinder, ownerService, patientService, visitService)
    }

    private fun form() = viewModel().apply { startNewOwner() }

    private fun screen(viewModel: NewVisitViewModel, height: Int = 1400) =
        TestScreen(800, height) { NewVisitScreen(viewModel, {}, { _, _ -> }) }

    private val kinds = Species.entries.map { strings.species(it.name) } + strings.speciesOther

    /** Puts the keyboard in the box called [label], which is below its name. */
    private fun TestScreen.into(label: String) {
        pass(600)
        click(buttonDescribed(label))
    }

    @Test
    fun `15 pictures with words can be chosen by mouse and arrow keys`() {
        val viewModel = form()

        screen(viewModel).use {
            assertEquals(15, kinds.size)
            assertTrue(it.readable().containsAll(kinds))
            assertEquals("", viewModel.petForm.species, "Nothing is chosen beforehand")

            it.click(strings.species("RABBIT"))
            assertEquals("RABBIT", viewModel.petForm.species)

            // Tab comes into the grid at the picture that was last used.
            it.into(strings.petName)
            it.press(Key.Tab)
            it.press(Key.DirectionRight)
            it.press(Key.Enter)
            assertEquals("BIRD", viewModel.petForm.species)

            it.press(Key.DirectionLeft)
            it.press(Key.DirectionLeft)
            it.press(Key.Spacebar)
            assertEquals("CAT", viewModel.petForm.species)

            // Five fit beside each other, so down is five further.
            it.press(Key.DirectionDown)
            it.press(Key.Enter)
            assertEquals(Species.entries[6].name, viewModel.petForm.species)

            // The grid is one stop: Tab goes on to the breed.
            it.press(Key.Tab)
            assertTrue(it.hasFocus(strings.breed))
        }
    }

    @Test
    fun `Lainnya asks for the kind, and keeps what was typed while a picture is tried`() {
        val viewModel = form()

        screen(viewModel).use {
            assertEquals(null, it.box(strings.otherSpeciesLabel))
            it.click(strings.speciesOther)
            it.into(strings.otherSpeciesLabel)
            it.type("Iguana")

            it.click(strings.species("DOG"))
            assertEquals(null, it.box(strings.otherSpeciesLabel))
            it.click(strings.speciesOther)

            assertEquals("Iguana", it.box(strings.otherSpeciesLabel))
            assertEquals("Iguana", viewModel.petForm.storedSpecies)
        }
    }

    @Test
    fun `a missing kind is said at its place`() {
        val viewModel = form()
        viewModel.changeOwner(OwnerFormState("Ibu Sari", "0813555111"))
        viewModel.changePet(PetFormState(name = "Coco"))

        screen(viewModel).use {
            viewModel.next()
            it.settle()

            val message = strings.message(UiMessage.SPECIES_REQUIRED)
            assertEquals(1, it.texts().count { text -> text == message })
            assertTrue(it.places(message).single().y < it.places(strings.breed).first().y)

            it.click(strings.speciesOther)
            viewModel.next()
            it.settle()

            // Under the box now, not under the pictures.
            assertTrue(it.places(message).single().y > it.places(strings.otherSpeciesLabel).first().y)
        }
    }

    private fun dogWithBreeds(): NewVisitViewModel {
        with(runtime.appRuntime) {
            val owner = ownerService.registerOwner("Budi", "0812000000")
            patientService.registerPet(owner.id, "Bruno", "DOG", breed = "Pomsky")
        }
        return form().apply { changePet(PetFormState(name = "Coco", species = "DOG")) }
    }

    @Test
    fun `a suggestion is chosen with the arrows and Enter, which saves nothing and moves nowhere`() {
        val viewModel = dogWithBreeds()

        screen(viewModel).use {
            it.into(strings.breed)
            it.type("Po")

            // Enter with nothing chosen leaves what was typed.
            it.press(Key.Enter)
            assertEquals("Po", viewModel.petForm.breed)

            it.press(Key.DirectionDown)
            it.press(Key.DirectionDown)
            it.press(Key.DirectionUp)
            it.press(Key.Enter)

            assertEquals("Pomsky", viewModel.petForm.breed, "The clinic's own comes first")
            assertEquals(NewVisitStep.PET, viewModel.step)
            assertTrue(it.hasFocus(strings.breed))
            assertFalse("Pomeranian" in it.texts(), "The list is closed")
        }
    }

    @Test
    fun `Esc closes the suggestions and nothing else, and typing opens them again`() {
        val viewModel = dogWithBreeds()

        screen(viewModel).use {
            it.into(strings.breed)
            it.type("Po")
            assertTrue("Pomeranian" in it.texts())

            it.press(Key.Escape)

            assertFalse("Pomeranian" in it.texts())
            assertEquals("Po", viewModel.petForm.breed)
            assertTrue(it.hasFocus(strings.breed))
            assertTrue(viewModel.formOpen)

            it.type("m")
            assertTrue("Pomeranian" in it.texts())
        }
    }

    @Test
    fun `double-clicking a suggestion does not press what moves up under the mouse`() {
        val viewModel = dogWithBreeds()

        screen(viewModel).use {
            it.into(strings.breed)
            it.type("Po")
            // The first one, at its left end, where the button for the details comes up to.
            val suggestion = Offset(it.places(strings.moreDetails).single().x, it.places("Pomsky").single().y)

            it.pass(600)
            it.doubleClick(suggestion)

            assertEquals("Pomsky", viewModel.petForm.breed)
            assertFalse(viewModel.petForm.showDetails)
        }
    }

    @Test
    fun `search results show kind and breed, and a long name never cuts the phone number`() {
        val long = "Raden Ajeng Kusumawardhani Prameswari Hadiningrat Putri Yang Panjang Sekali"
        with(runtime.appRuntime) {
            val owner = ownerService.registerOwner(long, "0812-3456-7890")
            patientService.registerPet(owner.id, "Si Belang $long", "DOG", breed = "Beagle")
        }
        val viewModel = viewModel().apply { changeQuery("belang") }

        screen(viewModel, height = 700).use {
            assertTrue("Anjing, Beagle" in it.texts())
            assertFalse(it.isEllipsized("0812-3456-7890"))
            assertTrue(it.isEllipsized(long))

            it.click("Anjing, Beagle")

            // The chosen pet says the same above the next step.
            assertEquals(NewVisitStep.WHEN, viewModel.step)
            assertTrue("Anjing, Beagle" in it.texts())
            assertFalse(it.isEllipsized("0812-3456-7890"))
        }
    }

    /** Scrolls until the breed box has room under it for its list, so that the list covers no picture. */
    private fun TestScreen.breedBoxUp(height: Int) {
        var ticks = 0
        // Out of view altogether, it is said to be at 0.
        while (buttonDescribed(strings.breed).y.let { it == 0f || it > height - 320 } && ticks++ < 300) scrollDown(1f)
    }

    /** A dog, with the five breeds showing under the box. */
    private fun TestScreen.openBreeds() {
        scrollDown()
        into(strings.breed)
        press(Key.DirectionDown)
        assertTrue("Pomsky" in texts())
    }

    @Test
    fun `double-clicking an animal while the breeds are showing picks that animal, and the page stays put`() {
        val viewModel = dogWithBreeds()
        for (height in listOf(650, 700, 900)) {
            for (code in listOf("FISH", "TURTLE")) {
                viewModel.changePet(PetFormState(name = "Coco", species = "DOG", showDetails = true))
                screen(viewModel, height).use {
                    it.breedBoxUp(height)
                    it.into(strings.breed)
                    it.press(Key.DirectionDown)
                    val tile = it.places(strings.species(code)).single()

                    it.pass(600)
                    it.doubleClick(tile)

                    assertEquals(code, viewModel.petForm.species, "at $height")
                    assertEquals(tile.y, it.places(strings.species(code)).single().y, "$code at $height")
                    assertFalse("Kampung" in it.texts(), "The list is closed")
                }
            }
        }
    }

    @Test
    fun `the breeds show only after typing or with the arrow down, and Tab goes past them`() {
        val viewModel = dogWithBreeds()

        screen(viewModel).use {
            it.into(strings.breed)
            assertFalse("Pomsky" in it.texts(), "Nothing before anything is typed")
            it.type("Po")
            assertTrue("Pomsky" in it.texts())
            it.press(Key.DirectionDown)

            it.press(Key.Tab)

            assertTrue(strings.moreDetails in it.focused()!!.first)
            assertFalse("Pomsky" in it.texts())
            assertEquals("Po", viewModel.petForm.breed)
        }
    }

    @Test
    fun `typing after a suggestion goes on at its end`() {
        val viewModel = dogWithBreeds()

        screen(viewModel).use {
            it.into(strings.breed)
            it.type("Po")
            it.press(Key.DirectionDown)
            it.press(Key.Enter)
            it.type(" mix")
            assertEquals("Pomsky mix", viewModel.petForm.breed)

            viewModel.changePet(viewModel.petForm.copy(breed = ""))
            it.settle()
            it.type("Po")
            it.pass(600)
            it.click(it.places("Pomeranian").single())
            it.type(" mix")
            assertEquals("Pomeranian mix", viewModel.petForm.breed)
        }
    }

    @Test
    fun `the box says which suggestion the arrows are on`() {
        val viewModel = dogWithBreeds()

        screen(viewModel).use {
            it.openBreeds()
            assertTrue("Pomsky" in it.focused()!!.first)

            it.press(Key.DirectionDown)
            assertFalse("Pomsky" in it.focused()!!.first)
            assertTrue("Kampung" in it.focused()!!.first)
        }
    }

    @Test
    fun `choosing Lainnya moves the keyboard to its box, arrowing onto it does not`() {
        val viewModel = form().apply { changePet(PetFormState(name = "Coco", species = "FISH")) }

        screen(viewModel).use {
            it.click(strings.speciesOther)
            assertTrue(it.hasFocus(strings.otherSpeciesLabel))

            // Into the grid again, from the box above it, and along it.
            viewModel.changePet(PetFormState(name = "Coco", species = "FISH"))
            it.settle()
            it.into(strings.petName)
            it.press(Key.Tab)
            it.press(Key.DirectionRight)
            assertTrue(strings.speciesOther in it.focused()!!.first)
            it.press(Key.Enter)
            assertTrue(it.hasFocus(strings.otherSpeciesLabel))

            // With the box there, going over the tile leaves the keyboard in the grid.
            it.into(strings.petName)
            it.press(Key.Tab)
            it.press(Key.DirectionLeft)
            it.press(Key.DirectionRight)
            assertTrue(strings.speciesOther in it.focused()!!.first)
        }
    }

    /** A visit for the vet's name to be suggested from, and the pet it was for. */
    private fun seenByVet(): String = with(runtime.appRuntime) {
        val owner = ownerService.registerOwner("Budi", "0812000000")
        val pet = patientService.registerPet(owner.id, "Bruno", "DOG").id
        val visit = visitService.startNow(pet, "Batuk", VisitType.GENERAL, "drh. Andi").id
        visitService.saveNotes(visit, "Flu", "Obat", "", "drh. Andi")
        pet
    }

    @Test
    fun `a vet's name chosen by double click changes nothing else, and typing goes on at its end`() {
        val pet = seenByVet()
        for (height in listOf(560, 620, 700)) {
            val viewModel = with(runtime.appRuntime) {
                NewVisitViewModel(petFinder, ownerService, patientService, visitService, pet)
            }.apply {
                next()
                changeReason("Batuk")
            }
            screen(viewModel, height).use {
                it.scrollDown()
                it.into(strings.vetLabel)
                it.type("drh")
                val suggestion = it.places("drh. Andi").single()

                it.pass(600)
                it.doubleClick(suggestion)

                assertEquals("drh. Andi", viewModel.vet, "at $height")
                assertEquals(VisitType.GENERAL, viewModel.visitType, "at $height")
                assertTrue(it.hasFocus(strings.vetLabel), "at $height")
                it.type("ni")
                assertEquals("drh. Andini", viewModel.vet, "at $height")
            }
        }
    }

    @Test
    fun `the same holds for the vet's name in the notes of a record`() {
        val pet = seenByVet()
        // A tall list, so that another field comes up to where the first name was.
        with(runtime.appRuntime) {
            val other = patientService.registerPet(patientService.getPet(pet).ownerId, "Milo", "CAT").id
            listOf("drh. Budi", "drh. Cici", "drh. Dodi", "drh. Eka").forEach {
                val visit = visitService.startNow(other, "Batuk", VisitType.GENERAL, it).id
                visitService.saveNotes(visit, "Flu", "Obat", "", it)
            }
        }
        val viewModel = with(runtime.appRuntime) {
            PetDetailViewModel(
                pet, clinicWorkspaceFacade, ownerService, patientService, medicalRecordService, billingService,
                visitService
            )
        }
        viewModel.correct(viewModel.chart!!.records.single().id)
        viewModel.changeRecord(viewModel.recordForm.copy(vet = ""))

        TestScreen(800, 650) { PetDetailScreen(viewModel, runtime.printing) {} }.use {
            it.scrollDown()
            it.into(strings.vetLabel)
            it.type("drh")
            val suggestion = it.places("drh. Budi").single()

            it.pass(600)
            it.doubleClick(suggestion)

            assertEquals("drh. Budi", viewModel.recordForm.vet)
            assertTrue(it.hasFocus(strings.vetLabel))
        }
    }

    /** May 2027 takes six rows, and the clinic's smallest window is 1024 by 700, of which the menu takes 226. */
    @Test
    fun `the whole month of a booking is in view in the smallest window`() {
        val clock = Clock.fixed(Instant.parse("2027-05-01T01:00:00Z"), ZoneOffset.UTC)
        val pet = seenByVet()
        val viewModel = with(runtime.appRuntime) {
            visitService.book(pet, LocalDateTime.parse("2027-05-01T09:00"), "Vaksin", VisitType.GENERAL, null)
            NewVisitViewModel(petFinder, ownerService, patientService, visitService, pet, clock)
        }

        TestScreen(798, 700) { NewVisitScreen(viewModel, {}, { _, _ -> }) }.use {
            val choice = it.places(strings.whenBook).single()
            it.click(strings.whenBook)
            viewModel.changeTime("09:00")
            it.settle()

            // The choice stays where it was pressed.
            assertEquals(choice.y, it.places(strings.whenBook).single().y)
            assertTrue(strings.message(UiMessage.TIME_TAKEN_WARNING) in it.texts(), "No warning: ${it.texts()}")
            val footer = it.places(strings.message(UiMessage.TIME_TAKEN_WARNING)).single().y - 24
            val lastWeek = it.places("31").single().y + 24
            assertTrue(lastWeek <= footer, "$lastWeek is below $footer")

            it.click(strings.whenNow)
            assertFalse(viewModel.booking)
            assertFalse(strings.timeLabel in it.texts())
            assertFalse("07.15" in it.texts())
            assertFalse("31" in it.texts())
            assertFalse(strings.message(UiMessage.TIME_TAKEN_WARNING) in it.texts())
        }
    }

    /** A clinic with five breeds of its own for [kind], and a form for one more, with that kind chosen or not. */
    private fun withClinicBreeds(kind: String, chosen: String): NewVisitViewModel {
        with(runtime.appRuntime) {
            val owner = ownerService.registerOwner("Budi $kind", "081200${Species.valueOf(kind).ordinal}00")
            (1..5).forEach { patientService.registerPet(owner.id, "P$it", kind, breed = "Ras $it") }
        }
        return form().apply { changePet(PetFormState(name = "Coco", species = chosen)) }
    }

    /** Where everything that stays put is, to see that nothing moved. */
    private fun TestScreen.layout() =
        (listOf(strings.petName, strings.speciesLabel, strings.breed, strings.moreDetails, strings.hideDetails) + kinds)
            .map { text -> places(text).map { it.y } }

    @Test
    fun `a chosen or arrowed-to animal is picked by one click or two, with the breeds showing`() {
        for (kind in listOf("TURTLE", "GUINEA_PIG", "SNAKE")) {
            val label = strings.species(kind)
            val viewModel = withClinicBreeds(kind, kind)
            for (height in listOf(650, 700, 900, 1000)) for (arrowed in listOf(false, true)) for (double in listOf(false, true)) {
                val chosen = if (arrowed) "DOG" else kind
                // The details give the page something below the box, so that the list can be under it.
                viewModel.changePet(PetFormState(name = "Coco", species = chosen, showDetails = true))
                screen(viewModel, height).use {
                    if (arrowed) {
                        // Along the grid to the animal, without picking it.
                        it.into(strings.petName)
                        it.press(Key.Tab)
                        repeat(Species.valueOf(kind).ordinal) { _ -> it.press(Key.DirectionRight) }
                        // Another kind's breeds, as the dog is still what is chosen.
                        assertEquals("DOG", viewModel.petForm.species)
                    }
                    it.breedBoxUp(height)
                    it.into(strings.breed)
                    it.press(Key.DirectionDown)
                    assertTrue((if (arrowed) "Kampung" else "Ras 1") in it.texts())
                    val before = it.layout()
                    val tile = it.places(label).first()

                    it.pass(600)
                    if (double) it.doubleClick(tile) else it.click(tile)

                    val case = "$kind at $height, arrowed $arrowed, double $double"
                    assertEquals(kind, viewModel.petForm.species, case)
                    // A picture half under the top of the page is brought into view, as whatever has the keyboard is.
                    // Its word is at least this far down when the whole of it shows.
                    if (tile.y >= WHOLE_TILE) assertEquals(before, it.layout(), case)
                }
            }
        }
    }

    @Test
    fun `opening, growing and closing the breeds moves nothing, and a grown list is all in view`() {
        val viewModel = dogWithBreeds()
        for (height in listOf(650, 700)) {
            viewModel.changePet(PetFormState(name = "Coco", species = "DOG"))
            screen(viewModel, height).use {
                it.scrollDown()
                it.into(strings.breed)
                val closed = it.layout()

                it.type("Pomsk")
                assertEquals(closed, it.layout(), "opened")
                repeat(4) { _ -> it.press(Key.Backspace) }

                assertEquals("P", viewModel.petForm.breed)
                assertEquals(closed, it.layout(), "grown")
                val lines = listOf("Pomsky", "Kampung", "German Shepherd", "Pomeranian", "Poodle").map { line -> it.places(line).single().y }
                assertEquals(lines.sorted(), lines)
                assertTrue(lines.all { line -> line - 24 >= 0 && line + 24 <= height }, "$lines in $height")

                it.press(Key.Escape)
                assertFalse("Pomsky" in it.texts())
                assertEquals(closed, it.layout(), "closed")
                assertTrue(it.hasFocus(strings.breed))
            }
        }
    }

    @Test
    fun `the breeds are above the box when there is no room below, also at 150 percent`() {
        val viewModel = dogWithBreeds()
        for (scaling in listOf(1f, 1.5f)) {
            viewModel.changePet(PetFormState(name = "Coco", species = "DOG"))
            val height = (700 * scaling).toInt()
            TestScreen((798 * scaling).toInt(), height, scaling) { NewVisitScreen(viewModel, {}, { _, _ -> }) }.use {
                it.scrollDown()
                it.into(strings.breed)
                it.press(Key.DirectionDown)

                val box = it.buttonDescribed(strings.breed)
                val lines = it.places("Pomsky") + it.places("Kampung") + it.places("Chihuahua")
                assertEquals(3, lines.size)
                assertTrue(lines.all { line -> line.y in 0f..height.toFloat() })
                assertTrue(lines.all { line -> line.y < box.y }, "The list is above the box")
                // The box keeps its name: half a line of the list and half the name stay between their middles.
                val label = it.places(strings.breed).single()
                val lowest = lines.maxOf { line -> line.y }
                assertTrue(lowest + 36 * scaling <= label.y, "The list ends at $lowest, the label is at ${label.y}")
            }
        }
    }

    @Test
    fun `the breeds are gone while the box is scrolled out of view`() {
        val viewModel = dogWithBreeds().apply { changePet(petForm.copy(showDetails = true)) }

        screen(viewModel, 700).use {
            it.breedBoxUp(700)
            it.into(strings.breed)
            it.press(Key.DirectionDown)
            assertTrue("Pomsky" in it.texts())

            // Beside the list, which would keep the wheel to itself.
            it.scrollDown(at = Offset(775f, 400f))

            assertFalse("Pomsky" in it.texts())
        }
    }

    @Test
    fun `no breed is on the lock screen, and the list is back after it`() {
        val viewModel = dogWithBreeds()
        var locked by mutableStateOf(false)

        TestScreen(800, 900) { LockedContent(locked) { NewVisitScreen(viewModel, {}, { _, _ -> }) } }.use {
            it.openBreeds()

            locked = true
            it.settle()
            assertFalse("Pomsky" in it.texts())
            assertFalse(it.readable().any { text -> "Pomsky" in text })

            locked = false
            it.settle()
            it.press(Key.DirectionDown)
            assertTrue("Pomsky" in it.texts())
        }
    }

    @Test
    fun `a click beside the breeds closes them, and the keyboard stays in the box`() {
        val viewModel = dogWithBreeds()

        screen(viewModel).use {
            it.openBreeds()
            it.pass(600)
            // Bare page, right of the pictures.
            it.click(Offset(760f, it.places(strings.species("FISH")).single().y))

            assertFalse("Pomsky" in it.texts())
            assertTrue(it.hasFocus(strings.breed))
            it.press(Key.DirectionDown)
            assertTrue("Pomsky" in it.texts())
        }
    }

    @Test
    fun `at the foot of the page the breeds cover what is above the box, and a click on them picks a breed`() {
        val viewModel = dogWithBreeds()

        screen(viewModel, 650).use {
            it.openBreeds()
            val line = it.places("Kampung").single()
            assertTrue(line.y < it.buttonDescribed(strings.breed).y, "There is no room below")

            it.pass(600)
            it.doubleClick(line)

            assertEquals("Kampung", viewModel.petForm.breed)
            assertEquals("DOG", viewModel.petForm.species, "Nothing behind it was hit")
            assertFalse("Pomsky" in it.texts())
        }
    }

    @Test
    fun `the box keeps its name beside the marked suggestion`() {
        val viewModel = dogWithBreeds()

        screen(viewModel).use {
            it.openBreeds()

            val said = it.focused()!!.first
            assertTrue(strings.breed in said && "Pomsky" in said, "$said")
        }
    }

    @Test
    fun `a clicked animal has the keyboard, so the arrows go on from it`() {
        val viewModel = form()

        screen(viewModel).use {
            it.into(strings.petName)
            it.pass(600)
            it.click(strings.species("RABBIT"))

            assertTrue(strings.species("RABBIT") in it.focused()!!.first)
            it.press(Key.DirectionRight)
            assertTrue(strings.species("BIRD") in it.focused()!!.first)
        }
    }

    @Test
    fun `double-clicking Lainnya, or away from it, picks what was clicked`() {
        for (height in listOf(560, 650, 700)) for (from in listOf("FISH" to "", "" to "FISH")) {
            val viewModel = form().apply {
                changePet(PetFormState(name = "Coco", species = from.first, speciesIsOther = from.first.isEmpty()))
            }
            screen(viewModel, height).use {
                it.scrollDown()
                val to = if (from.second.isEmpty()) strings.speciesOther else strings.species(from.second)
                // On the picture itself, high up: what moves down under the mouse is then the row above.
                val tile = it.places(to).first().let { word -> word.copy(y = word.y - 60) }

                it.pass(600)
                it.doubleClick(tile)

                assertEquals(from.second.isEmpty(), viewModel.petForm.speciesIsOther, "$to at $height")
                if (from.second.isNotEmpty()) assertEquals(from.second, viewModel.petForm.species, "$to at $height")
            }
        }
    }

    @Test
    fun `double-clicking a picture cut off at the top of the page picks that picture`() {
        val viewModel = form()
        for (chosen in listOf("GUINEA_PIG", "DOG")) {
            viewModel.changePet(PetFormState(name = "Coco", species = chosen, showDetails = true))
            screen(viewModel, 650).use {
                // Until the upper half of the second row is out of sight, with the keyboard in a box.
                var ticks = 0
                while (it.places(strings.species("GUINEA_PIG")).single().y.let { y -> y == 0f || y > 400 } && ticks++ < 300) it.scrollDown(1f)
                while (it.places(strings.species("GUINEA_PIG")).single().y > 110 && ticks++ < 600) it.scrollDown(0.1f)
                it.into(strings.breed)
                val tile = it.places(strings.species("GUINEA_PIG")).single()
                assertTrue(tile.y < WHOLE_TILE, "$tile")

                it.pass(600)
                it.doubleClick(tile)

                assertEquals("GUINEA_PIG", viewModel.petForm.species, "with $chosen chosen")
            }
        }
    }
}
