package darcy.veterinary.presentation.desktop.backup

import androidx.compose.runtime.Composable
import darcy.veterinary.infrastructure.backup.LocalState
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.presentation.desktop.DesktopRuntimeFactory
import darcy.veterinary.presentation.desktop.PASSWORD
import darcy.veterinary.presentation.desktop.SlowWork
import darcy.veterinary.presentation.desktop.access.AccessGate
import darcy.veterinary.presentation.desktop.access.AccessStage
import darcy.veterinary.presentation.desktop.assertDialogOpaque
import darcy.veterinary.presentation.desktop.renderGallery
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.print.FakeReceiptPrinter
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

/** The backup page as wide as it is beside the side menu in the smallest window, and what comes before and after it. */
class BackupGalleryTest {
    @TempDir
    lateinit var tempDir: Path

    private val clinic by lazy { BackupFixture(tempDir) }
    private val picker = FakeFolderPicker()

    private fun page(state: LocalState): BackupViewModel {
        clinic.state.update { state }
        return BackupViewModel(clinic.runner(), picker, SlowWork({ it() }, { it() }))
    }

    private fun draw(name: String, height: Int = 700, content: @Composable () -> Unit) =
        renderGallery(name, width = 760, height = height, content = content)

    private val working = LocalState(
        place = "G:\\Cadangan\\Darcy Vet", placePicked = "G:\\Cadangan", placeAsked = true,
        placeSince = "2026-12-01T08:00", lastOnPc = "2026-12-25T08:02", lastInPlace = "2026-12-25T08:02"
    )

    @Test
    fun `both places working, and one that failed`() {
        val both = page(working)
        draw("backup-working") { BackupScreen(both) {} }
        val failed = page(
            working.copy(
                placePicked = "C:\\Users\\Klinik Hewan Sahabat Satwa\\OneDrive - Klinik\\Dokumen Penting\\Cadangan Darcy",
                lastInPlace = "2026-12-24T17:45", placeFailed = true
            )
        )
        draw("backup-place-failed", height = 800) { BackupScreen(failed) {} }
        val pcFailed = page(working.copy(lastOnPc = "2026-12-19T08:02", pcFailed = true))
        draw("backup-pc-failed", height = 800) { BackupScreen(pcFailed) {} }
    }

    @Test
    fun `no place, copying, and done`() {
        val none = page(LocalState(placeAsked = true, lastOnPc = "2026-12-25T08:02"))
        draw("backup-no-place") { BackupScreen(none) {} }
        none.copyNow()
        draw("backup-copying") { BackupScreen(none) {} }
        clinic.runAll()
        assertTrue(none.finished)
        draw("backup-done") { BackupScreen(none) {} }
    }

    @Test
    fun `a folder that can't be used, and damaged data`() {
        val refused = page(working)
        picker.folder = Files.writeString(tempDir.resolve("file"), "x")
        refused.choosePlace("x")
        refused.usePlace()
        clinic.runAll()
        assertNotNull(refused.message)
        draw("backup-place-refused", height = 800) { BackupScreen(refused) {} }

        clinic.state.update { working.copy(pcFailed = true, placeFailed = true) }
        val runner = clinic.runner().apply { atOpeningDamaged() }
        val damaged = BackupViewModel(runner, picker, SlowWork({ it() }, { it() }))
        draw("backup-data-damaged") { BackupScreen(damaged) {} }
    }

    @Test
    fun `a folder that doesn't answer, and answers late`() {
        val page = page(working)
        picker.folder = clinic.usb
        page.choosePlace("x")
        page.usePlace()
        draw("backup-trying") { BackupScreen(page) {} }
        clinic.ring(SILENT_MILLIS)
        draw("backup-silent", height = 800) { BackupScreen(page) {} }
        clinic.runAll()
        assertEquals(UiMessage.PLACE_ANSWERED, page.message)
        draw("backup-answered", height = 800) { BackupScreen(page) {} }
    }

    @Test
    fun `a place that was forgotten`() {
        Files.writeString(clinic.config.dataDirectory.resolve("local-state.json"), "{")
        val page = BackupViewModel(clinic.runner(), picker, SlowWork({ it() }, { it() }))
        draw("backup-forgotten") { BackupScreen(page) {} }
    }

    @Test
    fun `the warning about a folder`() {
        val page = page(working)
        Files.createDirectories(clinic.inPlace)
        Files.writeString(clinic.inPlace.resolve("darcy-vet-0123456789abcdef-20261220-080000.db"), "theirs")
        picker.folder = clinic.usb
        page.choosePlace("x")

        assertTrue(assertNotNull(page.question).run { sameDrive && otherClinic })
        draw("backup-warning") { BackupScreen(page) {} }
        assertDialogOpaque("backup-warning")
    }

    @Test
    fun `the setup step, with a folder that can't be used, and closing`() {
        val runtime = DesktopRuntimeFactory.sqlite(
            DatabaseConfig(tempDir.resolve("other/darcy-vet.db"), tempDir.resolve("other/backups")), clinic.clock,
            FakeReceiptPrinter(), SlowWork({ it() }, { it() }), clinic.runner(), picker
        )
        runtime.settings.saveClinicName("Klinik Uji")
        runtime.access.run {
            changePassword(PASSWORD)
            changePasswordAgain(PASSWORD)
            makePassword()
            confirmCode()
        }
        assertEquals(AccessStage.CHOOSE_PLACE, runtime.access.stage)
        fun step(name: String) = renderGallery(name, width = 1024, height = 700) {
            AccessGate(runtime.access, runtime.backupPage, runtime.restores, runtime.help) {}
        }
        step("access-choose-place")
        picker.folder = Files.writeString(tempDir.resolve("file"), "x")
        runtime.backupPage.choosePlace("x")
        runtime.backupPage.usePlace()
        step("access-choose-place-trying")
        clinic.runAll()
        step("access-choose-place-refused")
        runtime.backupPage.choosePlace("x")
        runtime.backupPage.usePlace()
        clinic.ring(SILENT_MILLIS)
        step("access-choose-place-silent")

        renderGallery("closing", width = 1024, height = 700) { ClosingPage() }
    }
}
