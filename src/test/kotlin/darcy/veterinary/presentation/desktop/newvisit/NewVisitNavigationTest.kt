package darcy.veterinary.presentation.desktop.newvisit

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.presentation.desktop.DesktopRuntimeFactory
import darcy.veterinary.presentation.desktop.TestScreen
import darcy.veterinary.presentation.desktop.shell.AppShell
import darcy.veterinary.presentation.desktop.shell.Screen
import darcy.veterinary.presentation.desktop.shell.openSaved
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.print.FakeReceiptPrinter
import java.nio.file.Path
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

class NewVisitNavigationTest {
    @TempDir
    lateinit var tempDir: Path

    private val runtime by lazy {
        DesktopRuntimeFactory.sqlite(
            DatabaseConfig(tempDir.resolve("darcy-vet.db"), tempDir.resolve("backups")),
            printer = FakeReceiptPrinter()
        )
    }

    @Test
    fun `a walk-in opens its visit and a booking the list of its day`() {
        val tomorrow = LocalDate.now().plusDays(1)

        runtime.shell.open(Screen.NewVisit())
        runtime.openSaved("APT-1", null)
        assertEquals(Screen.VisitDetail("APT-1"), runtime.shell.screen)

        runtime.shell.open(Screen.NewVisit())
        runtime.openSaved("APT-2", tomorrow)
        assertEquals(Screen.Today, runtime.shell.screen)
        assertEquals(tomorrow, runtime.today.date)
    }

    @Test
    fun `leaving a new visit with typing in it asks first`() {
        runtime.shell.open(Screen.NewVisit())
        lateinit var viewModel: NewVisitViewModel
        val scene = ImageComposeScene(1000, 650, Density(1f)) {
            AppShell(runtime) {
                with(runtime.appRuntime) {
                    NewVisitViewModel(petFinder, ownerService, patientService, visitService, it)
                }.also { built -> viewModel = built }
            }
        }
        try {
            scene.render()
            assertFalse(runtime.shell.hasUnsavedChanges())

            viewModel.changeQuery("mi")
            assertFalse(runtime.shell.hasUnsavedChanges(), "A search is not something to lose")
            viewModel.changeReason("Batuk")
            runtime.shell.open(Screen.Reports)

            assertTrue(runtime.shell.pendingLeave)
            assertEquals(Screen.NewVisit(), runtime.shell.screen)
        } finally {
            scene.close()
        }
    }

    @Test
    fun `a field's own message on screen is not repeated at the bottom`() {
        val viewModel = with(runtime.appRuntime) {
            NewVisitViewModel(petFinder, ownerService, patientService, visitService)
        }
        viewModel.startNewOwner()

        TestScreen(1000, 700) { NewVisitScreen(viewModel, {}, { _, _ -> }) }.use {
            viewModel.next()
            it.settle()

            assertEquals(1, it.texts().count { text -> text == IndonesianStrings.message(UiMessage.OWNER_NAME_REQUIRED) })
        }
    }

    @Test
    fun `double-clicking through the steps never skips one or saves`() {
        val viewModel = with(runtime.appRuntime) {
            NewVisitViewModel(petFinder, ownerService, patientService, visitService)
        }
        viewModel.startNewOwner()
        viewModel.changeOwner(OwnerFormState("Ibu Sari", "0813555111"))
        viewModel.changePet(PetFormState(name = "Coco", species = "CAT"))
        viewModel.changeReason("Batuk")
        val saved = mutableListOf<String>()

        TestScreen(900, 700) { NewVisitScreen(viewModel, {}, { id, _ -> saved += id }) }.use {
            it.doubleClick(it.mainButton(), draw = false)
            assertEquals(NewVisitStep.WHEN, viewModel.step)

            it.pass(600)
            it.doubleClick(it.mainButton())
            assertEquals(NewVisitStep.WHY, viewModel.step)
            assertEquals(emptyList(), saved)

            it.pass(600)
            it.click(it.mainButton())
            assertEquals(1, saved.size)
        }
    }
}
