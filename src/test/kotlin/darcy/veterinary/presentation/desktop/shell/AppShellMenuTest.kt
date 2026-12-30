package darcy.veterinary.presentation.desktop.shell

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import darcy.veterinary.domain.model.AppAppearance
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.presentation.desktop.DesktopRuntimeFactory
import darcy.veterinary.presentation.desktop.theme.DarcyVetTheme
import darcy.veterinary.presentation.print.FakeReceiptPrinter
import java.nio.file.Path
import java.time.LocalDate
import kotlin.test.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class AppShellMenuTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `clicking each side menu entry opens its screen`() {
        val runtime = DesktopRuntimeFactory.sqlite(
            DatabaseConfig(tempDir.resolve("darcy-vet.db"), tempDir.resolve("backups")),
            printer = FakeReceiptPrinter()
        )
        val scene = ImageComposeScene(1200, 760, Density(1f)) {
            DarcyVetTheme(AppAppearance.LIGHT) { AppShell(runtime) }
        }
        var time = 0L
        fun settle() = repeat(5) { time += 100_000_000L; scene.render(time) }

        // The middle of each entry, top to bottom. Today is last, because the app starts on it.
        fun click(y: Float): Screen {
            val entry = Offset(113f, y)
            scene.sendPointerEvent(PointerEventType.Move, entry)
            scene.sendPointerEvent(PointerEventType.Press, entry, button = PointerButton.Primary)
            settle()
            scene.sendPointerEvent(PointerEventType.Release, entry, button = PointerButton.Primary)
            settle()
            return runtime.shell.screen
        }

        try {
            settle()
            assertEquals(Screen.Pets, click(202f))
            assertEquals(Screen.Reports, click(254f))
            assertEquals(Screen.Settings, click(306f))
            assertEquals(Screen.Today, click(150f))

            // The menu returns to today, also from this screen showing another day.
            val today = LocalDate.now()
            runtime.today.showDate(today.plusDays(3))
            click(150f)
            assertEquals(today, runtime.today.date)

            runtime.today.showDate(today.plusDays(3))
            click(306f)
            click(150f)
            assertEquals(today, runtime.today.date)

            // Opening the screen from elsewhere in the app keeps the day that was asked for.
            click(306f)
            runtime.today.showDate(today.plusDays(3))
            runtime.shell.open(Screen.Today)
            settle()
            assertEquals(today.plusDays(3), runtime.today.date)
        } finally {
            scene.close()
        }
    }
}
