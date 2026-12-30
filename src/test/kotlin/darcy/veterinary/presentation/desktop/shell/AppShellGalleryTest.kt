package darcy.veterinary.presentation.desktop.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import darcy.veterinary.domain.model.AppAppearance
import darcy.veterinary.domain.model.AppLanguage
import darcy.veterinary.domain.model.VisitType
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.presentation.desktop.DesktopRuntime
import darcy.veterinary.presentation.desktop.DesktopRuntimeFactory
import darcy.veterinary.presentation.desktop.assertDialogOpaque
import darcy.veterinary.presentation.desktop.renderGallery
import darcy.veterinary.presentation.desktop.text.EnglishStrings
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.theme.DarcyTheme
import darcy.veterinary.presentation.desktop.theme.DarkPalette
import darcy.veterinary.presentation.print.FakeReceiptPrinter
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class AppShellGalleryTest {
    @TempDir
    lateinit var tempDir: Path

    private val runtime by lazy {
        DesktopRuntimeFactory.sqlite(
            DatabaseConfig(tempDir.resolve("darcy-vet.db"), tempDir.resolve("backups")),
            printer = FakeReceiptPrinter()
        )
    }

    @Test
    fun `the shell is drawn on today, at the smallest window size`() {
        renderGallery("shell", width = 1024, height = 700) { Shell(Screen.Today) }
    }

    @Test
    fun `a long name of one word, with an emoji, in the side menu at the smallest window size`() {
        runtime.settings.saveClinicName("Klinikhewan\uD83D\uDC36" + "sejahtera".repeat(7))
        renderGallery("shell-long-name", width = 1024, height = 700) { Shell(Screen.Today) }
    }

    @Test
    fun `the menu with something to say, a name of two lines and the drawing's size`() {
        runtime.settings.saveClinicName("Klinik Hewan Melati")
        milo()
        renderGallery("shell-bubble") { Shell(Screen.Today) }
        renderGallery("shell-bubble-small", width = 1024, height = 660, density = 1.25f) { Shell(Screen.Today) }
        renderGallery("shell-bubble-150", width = 1024, height = 660, density = 1.5f) { Shell(Screen.Today) }
    }

    @Test
    fun `the menu without a name, on a pet's page with an allergy`() {
        val pet = milo(allergies = setOf("penisilin"))
        renderGallery("shell-no-name", width = 1024, height = 700) { Shell(Screen.PetDetail(pet)) }
    }

    /** Milo, who is waiting to be seen. Gives the pet's ID. */
    private fun milo(allergies: Set<String> = emptySet()): String = with(runtime.appRuntime) {
        val owner = ownerService.registerOwner("Budi Santoso", "0812345678")
        val pet = patientService.registerPet(owner.id, "Milo", "CAT", allergies = allergies.toList())
        visitService.startNow(pet.id, "Batuk sejak tiga hari", VisitType.GENERAL, null)
        pet.id
    }

    @Test
    fun `settings are drawn inside the shell`() {
        renderGallery("settings") { Shell(Screen.Settings) }
    }

    @Test
    fun `the discard question is drawn over the shell`() {
        renderGallery("discard") {
            Shell(Screen.Settings) {
                shell.hasUnsavedChanges = { true }
                shell.open(Screen.Reports)
            }
        }

        assertDialogOpaque("discard")
    }

    /** The shell on [screen], with the saved settings matching the language and mode being drawn. */
    @Composable
    private fun Shell(screen: Screen, arrange: DesktopRuntime.() -> Unit = {}) {
        val english = LocalStrings.current == EnglishStrings
        val dark = DarcyTheme.colors == DarkPalette
        remember {
            runtime.settings.setLanguage(if (english) AppLanguage.ENGLISH else AppLanguage.INDONESIAN)
            runtime.settings.setAppearance(if (dark) AppAppearance.DARK else AppAppearance.LIGHT)
            // The four pictures share one runtime, so start each from a clean shell.
            runtime.shell.stay()
            runtime.shell.hasUnsavedChanges = { false }
            runtime.shell.open(screen)
            runtime.arrange()
        }
        AppShell(runtime)
    }
}
