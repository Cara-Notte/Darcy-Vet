package darcy.veterinary.presentation.desktop.newvisit

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.Key
import darcy.veterinary.domain.model.AppAppearance
import darcy.veterinary.domain.model.AppLanguage
import darcy.veterinary.domain.model.VisitType
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.presentation.desktop.DesktopRuntimeFactory
import darcy.veterinary.presentation.desktop.TestScreen
import darcy.veterinary.presentation.desktop.renderGallery
import darcy.veterinary.presentation.desktop.shell.AppShell
import darcy.veterinary.presentation.desktop.shell.Screen
import darcy.veterinary.presentation.desktop.text.EnglishStrings
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.theme.DarcyTheme
import darcy.veterinary.presentation.desktop.theme.DarkPalette
import darcy.veterinary.presentation.print.FakeReceiptPrinter
import java.nio.file.Path
import java.time.ZoneOffset
import java.time.LocalDateTime
import java.time.Instant
import java.time.Clock
import java.time.LocalDate
import kotlin.test.Test
import org.junit.jupiter.api.io.TempDir

private const val LONG_OWNER = "Raden Ajeng Kusumawardhani Prameswari Hadiningrat Putri"
private const val LONG_PET = "Si Belang Kecil Kesayangan Keluarga Besar Hadiningrat Jaya"

/** Every step, on its own at the usual window size and inside the shell in a smaller one. */
class NewVisitGalleryTest {
    @TempDir
    lateinit var tempDir: Path

    private val runtime by lazy {
        DesktopRuntimeFactory.sqlite(
            DatabaseConfig(tempDir.resolve("darcy-vet.db"), tempDir.resolve("backups")),
            printer = FakeReceiptPrinter()
        )
    }

    private fun viewModel(petId: String? = null) = with(runtime.appRuntime) {
        NewVisitViewModel(petFinder, ownerService, patientService, visitService, petId)
    }

    /** An owner with a very long name and two pets, one without pets, and a visit tomorrow at nine. */
    private fun seed(): String = with(runtime.appRuntime) {
        val owner = ownerService.registerOwner(LONG_OWNER, "0812000000")
        val pet = patientService.registerPet(owner.id, LONG_PET, "RABBIT", breed = "Netherland Dwarf")
        patientService.registerPet(owner.id, "Milo", "CAT", breed = "Persia")
        patientService.registerPet(owner.id, "Bruno", "DOG", breed = "Pomsky")
        ownerService.registerOwner("Sari Dewi Hadiningrat", "0813000000")
        val short = ownerService.registerOwner("Budi", "0813-2222-1111")
        patientService.registerPet(short.id, "Bona Hadiningrat", "CIVET")
        visitService.book(pet.id, LocalDate.now().plusDays(1).atTime(9, 0), "Periksa", VisitType.GENERAL, "drh. Andi")
        pet.id
    }

    private fun draw(name: String, viewModel: NewVisitViewModel) {
        renderGallery("newvisit-$name") { NewVisitScreen(viewModel, {}, { _, _ -> }) }
        renderGallery("newvisit-$name-shell", width = 1000, height = 650) {
            val english = LocalStrings.current == EnglishStrings
            val dark = DarcyTheme.colors == DarkPalette
            remember {
                runtime.settings.setLanguage(if (english) AppLanguage.ENGLISH else AppLanguage.INDONESIAN)
                runtime.settings.setAppearance(if (dark) AppAppearance.DARK else AppAppearance.LIGHT)
                // The pictures share one runtime, so start each from a clean shell.
                runtime.shell.stay()
                runtime.shell.hasUnsavedChanges = { false }
                runtime.shell.open(Screen.NewVisit())
            }
            AppShell(runtime) { viewModel }
        }
    }

    @Test
    fun `the pet step`() {
        seed()
        draw("search-empty", viewModel())
        draw("search", viewModel().apply { changeQuery("hadiningrat") })

        val form = viewModel().apply { startNewOwner() }
        draw("form", form)

        form.next()
        draw("form-error", form)

        form.changeOwner(OwnerFormState("Ibu Rina", "+62 812 000 000"))
        form.changePet(PetFormState(name = "Bruno", speciesIsOther = true, otherSpecies = "Iguana"))
        form.next()
        draw("phone-taken", form)

        form.changeOwner(OwnerFormState("Ibu Sari", "0813000000"))
        form.next()
        draw("phone-taken-no-pets", form)

        form.declinePhoneMatch()
        form.changePet(form.petForm.copy(showDetails = true))
        draw("form-details", form)
    }

    @Test
    fun `the offer of an owner with many pets`() {
        seed()
        with(runtime.appRuntime) {
            val owner = petFinder.ownerByPhone("0812000000")!!
            repeat(12) { patientService.registerPet(owner.id, "Kitty ${it + 1}", "CAT") }
        }
        val viewModel = viewModel().apply {
            startNewOwner()
            changeOwner(OwnerFormState("Ibu Rina", "0812000000"))
            changePet(PetFormState(name = "Bruno", species = "DOG"))
            next()
        }

        draw("phone-taken-many", viewModel)
    }

    /** The form at the smallest window, beside which the menu takes 226: pictures, the breeds, a missing kind. */
    @Test
    fun `the kinds and breeds`() {
        seed()
        for (appearance in AppAppearance.entries) {
            val mode = appearance.name.lowercase()
            val viewModel = viewModel().apply {
                startNewOwner()
                changeOwner(OwnerFormState("Ibu Rina", "0812 999 000"))
            }
            val page: @Composable () -> Unit = {
                Box(Modifier.fillMaxSize().background(DarcyTheme.colors.background)) {
                    NewVisitScreen(viewModel, {}, { _, _ -> })
                }
            }
            TestScreen(798, 700, appearance = appearance, content = page).use {
                viewModel.changePet(PetFormState(name = "Bruno"))
                viewModel.next()
                it.settle()
                it.save("newvisit-kinds-missing-$mode")

                viewModel.changePet(PetFormState(name = "Bruno", species = "DOG"))
                it.settle()
                it.scrollDown()
                it.save("newvisit-kinds-chosen-$mode")

                it.pass(600)
                it.click(it.buttonDescribed(IndonesianStrings.breed))
                it.type("Po")
                it.press(Key.DirectionDown)
                it.save("newvisit-breeds-$mode")

                // With the details open there is page below the box, so the list can be under it.
                it.press(Key.Escape)
                viewModel.changePet(viewModel.petForm.copy(showDetails = true))
                it.settle()
                var ticks = 0
                while (it.buttonDescribed(IndonesianStrings.breed).y.let { y -> y == 0f || y > 380 } && ticks++ < 300) {
                    it.scrollDown(1f)
                }
                it.press(Key.DirectionDown)
                it.save("newvisit-breeds-below-$mode")
                it.press(Key.Escape)
                viewModel.changePet(viewModel.petForm.copy(showDetails = false))
                it.settle()

                it.press(Key.Escape)
                it.scrollDown()
                it.click(IndonesianStrings.speciesOther)
                viewModel.next()
                it.settle()
                it.scrollDown()
                it.save("newvisit-kinds-other-$mode")
                check(viewModel.step == NewVisitStep.PET)
            }
        }
    }

    @Test
    fun `the time step`() {
        val petId = seed()
        draw("when-now", viewModel(petId))
        draw(
            "when-book",
            viewModel(petId).apply {
                changeBooking(true)
                changeDate(today.plusDays(1))
                changeTime("09:00")
            }
        )
    }

    /** A month of six weeks at the smallest window, with the warning about a taken time. */
    @Test
    fun `booking in the longest month`() {
        val petId = seed()
        val clock = Clock.fixed(Instant.parse("2027-05-01T01:00:00Z"), ZoneOffset.UTC)
        val viewModel = with(runtime.appRuntime) {
            visitService.book(petId, LocalDateTime.parse("2027-05-01T09:00"), "Vaksin", VisitType.GENERAL, null)
            NewVisitViewModel(petFinder, ownerService, patientService, visitService, petId, clock)
        }
        viewModel.changeBooking(true)
        viewModel.changeTime("09:00")

        TestScreen(798, 700) {
            Box(Modifier.fillMaxSize().background(DarcyTheme.colors.background)) {
                NewVisitScreen(viewModel, {}, { _, _ -> })
            }
        }.use { it.save("newvisit-when-six-weeks-light") }
    }

    @Test
    fun `the reason step`() {
        val petId = seed()
        val viewModel = viewModel(petId).apply { next() }
        viewModel.save()

        draw("why", viewModel)
    }
}
