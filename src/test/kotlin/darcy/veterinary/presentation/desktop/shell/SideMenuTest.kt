package darcy.veterinary.presentation.desktop.shell

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.dp
import darcy.veterinary.domain.model.AppAppearance
import darcy.veterinary.domain.model.VisitType
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.presentation.desktop.AtOnce
import darcy.veterinary.presentation.desktop.DesktopRuntime
import darcy.veterinary.presentation.desktop.DesktopRuntimeFactory
import darcy.veterinary.presentation.desktop.TestScreen
import darcy.veterinary.presentation.desktop.access.LocalLocked
import darcy.veterinary.presentation.desktop.backup.BackupNotice
import darcy.veterinary.presentation.desktop.drawOnce
import darcy.veterinary.presentation.desktop.opened
import darcy.veterinary.presentation.desktop.pets.PetDetailScreen
import darcy.veterinary.presentation.desktop.pets.PetDetailViewModel
import darcy.veterinary.presentation.desktop.reports.ReportsScreen
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.desktop.theme.DarkPalette
import darcy.veterinary.presentation.desktop.theme.LightPalette
import darcy.veterinary.presentation.desktop.today.TodayScreen
import darcy.veterinary.presentation.desktop.windowIcon
import darcy.veterinary.presentation.print.FakeReceiptPrinter
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/** The side menu as it is drawn and worked. */
class SideMenuTest {
    @TempDir
    lateinit var tempDir: Path

    private val s = IndonesianStrings

    private val runtime by lazy {
        DesktopRuntimeFactory.sqlite(
            DatabaseConfig(tempDir.resolve("darcy-vet.db"), tempDir.resolve("backups")),
            printer = FakeReceiptPrinter(),
            // Laporan is counted at once, so that what it says about itself is there.
            work = AtOnce
        ).opened()
    }

    /** Milo, who came today and has waited, which Hari Ini has something to say about. */
    private fun DesktopRuntime.miloWaits(name: String = "Milo") {
        val owner = appRuntime.ownerService.registerOwner("Budi", "0812345678")
        val pet = appRuntime.patientService.registerPet(owner.id, name, "CAT")
        val visit = appRuntime.visitService.startNow(pet.id, "Batuk", VisitType.GENERAL, null)
        assertTrue(visit.arrivedAt != null)
    }

    private fun shell(height: Int = 700, locked: Boolean = false, appearance: AppAppearance = AppAppearance.LIGHT) =
        TestScreen(1024, height, appearance = appearance) {
            CompositionLocalProvider(LocalLocked provides locked) { AppShell(runtime) }
        }

    private val entries = listOf(s.menuToday, s.menuPets, s.menuReports, s.menuSettings)

    private val bubble = "Milo sedang menunggu."

    /** The entry in the menu, rather than a page's title that says the same. */
    private fun TestScreen.inMenu(text: String): Offset = places(text).first { it.x < MENU }

    @Test
    fun `the page's sentence is in the bubble, and an error on the page takes it away`() {
        runtime.miloWaits()
        shell().use { screen ->
            assertTrue(bubble in screen.texts(), "${screen.texts()}")

            runtime.today.arrive("no such visit")
            screen.settle()

            assertTrue(runtime.today.message != null)
            assertTrue(bubble !in screen.texts(), "${screen.texts()}")
        }
    }

    @Test
    fun `no bubble while locked`() {
        runtime.miloWaits()
        shell(locked = true).use { screen ->
            assertTrue(bubble !in screen.texts(), "${screen.texts()}")
            assertTrue(screen.readable().none { "Milo" in it && "menunggu" in it })
        }
    }

    /** What a page drawn on its own says about itself. */
    private fun saidBy(page: @Composable () -> Unit): PageFacts? {
        val holder = PageFactsHolder()
        // Read while the page is there, as leaving it takes back what it said.
        return TestScreen(800, 700) { CompositionLocalProvider(LocalPageFacts provides holder) { page() } }
            .use { holder.facts }
    }

    @Test
    fun `Hari Ini, Laporan and a pet's page say what is on them`() {
        runtime.miloWaits()
        val petId = runtime.appRuntime.patientService.listPets().single().id

        assertEquals(PageFacts.Today("Milo", 0, open = 1, finished = 0), saidBy { TodayScreen(runtime.today) {} })
        assertEquals(PageFacts.Reports(unpaid = 0), saidBy { ReportsScreen(runtime.reports) })
        val pet = PetDetailViewModel(
            petId, runtime.appRuntime.clinicWorkspaceFacade, runtime.appRuntime.ownerService,
            runtime.appRuntime.patientService, runtime.appRuntime.medicalRecordService,
            runtime.appRuntime.billingService, runtime.appRuntime.visitService, runtime.clock
        )
        assertEquals(PageFacts.Pet("Milo", emptyList()), saidBy { PetDetailScreen(pet, runtime.printing) {} })
    }

    @Test
    fun `a red line about the copies on Hari Ini takes the sentence away`() {
        runtime.miloWaits()

        assertEquals(null, saidBy { TodayScreen(runtime.today, notice = BackupNotice.PC_FAILED) {} })
    }

    @Test
    fun `a sentence leaves with its page`() {
        runtime.miloWaits()
        shell().use { screen ->
            screen.click(screen.inMenu(s.menuSettings))

            assertTrue(bubble !in screen.texts(), "${screen.texts()}")
        }
    }

    @Test
    fun `at 700 high the four entries and the lock are visible, and the bubble goes first`() {
        runtime.settings.saveClinicName("Klinik Hewan Melati Sejahtera Abadi Sentosa Jaya Makmur Bahagia Selalu")
        runtime.miloWaits()
        for ((height, shown) in listOf(700 to true, 500 to false, 440 to false)) {
            shell(height).use { screen ->
                for (text in entries + s.lockNow) {
                    assertTrue(screen.places(text).any { it.x < MENU && it.y < height - 10 }, "$text at $height")
                }
                assertEquals(shown, bubble in screen.readable(), "bubble at $height")
            }
        }
    }

    @Test
    fun `the whole name is in a tooltip only when the menu cuts it`() {
        val long = "Klinik Hewan Melati Sejahtera Abadi Sentosa Jaya Makmur Bahagia Selalu"
        for ((name, shown) in listOf("Klinik Hewan Melati" to 1, long to 2)) {
            runtime.settings.saveClinicName(name)
            shell().use { screen ->
                assertEquals(name != long, !screen.isEllipsized(name), name)

                screen.rest(screen.places(name).single())

                assertEquals(shown, screen.places(name).size, name)
            }
        }
    }

    @Test
    fun `a name of three lines keeps a little away from the entries, which otherwise stay where they are`() {
        for (name in listOf("", "Klinik Hewan Melati")) {
            runtime.settings.saveClinicName(name)
            shell().use { screen -> assertEquals(124, firstEntryTop(screen.picture()), "\"$name\"") }
        }
        for (name in listOf(
            "Klinik Hewan Melati Sejahtera",
            "Klinik Hewan Melati Sejahtera Abadi Sentosa Jaya Makmur Bahagia Selalu"
        )) {
            runtime.settings.saveClinicName(name)
            shell().use { screen ->
                val picture = screen.picture()
                val top = firstEntryTop(picture)
                val ground = LightPalette.menu.toArgb()
                val lastLetters = (top - 1 downTo 0).first { y ->
                    (0 until MENU.toInt()).any { x -> picture[x, y].toArgb() != ground }
                }
                assertTrue(top - lastLetters > 12, "$name: letters to $lastLetters, entries from $top")
            }
        }
    }

    /** Where the amber of Hari Ini begins. */
    private fun firstEntryTop(picture: PixelMap): Int =
        (0 until picture.height).first { picture[100, it].toArgb() == LightPalette.next.toArgb() }

    @Test
    fun `the Pomeranian gets smaller by whole multiples only after the bubble has gone`() {
        runtime.miloWaits()
        // Room for the name and the entries is 332, and below the dog are 22.
        for ((height, size) in listOf(700 to 128, 500 to 128, 460 to 96, 420 to 64)) {
            shell(height).use { screen -> assertDog(screen.picture(), size, height) }
        }
    }

    @Test
    fun `the white Pomeranian is in the menu in both modes`() {
        for (appearance in AppAppearance.entries) {
            shell(appearance = appearance).use { screen -> assertDog(screen.picture(), 128, 700) }
        }
    }

    /** The white Pomeranian of [size] pixels, where the foot of a menu of this [height] has it. */
    private fun assertDog(picture: PixelMap, size: Int, height: Int) {
        val source = ImageIO.read(checkNotNull(javaClass.getResourceAsStream("/pomeranian-dark.png")))
        assertEquals(32, source.width)
        val times = size / 32
        var compared = 0
        for (y in 0 until 32) for (x in 0 until 32) {
            val expected = source.getRGB(x, y)
            if (expected ushr 24 != 0xFF) continue
            val drawn = picture[14 + x * times + times / 2, height - 22 - size + y * times + times / 2].toArgb()
            assertTrue(close(expected, drawn), "pixel $x,$y of a dog of $size at $height")
            compared++
        }
        assertTrue(compared > 300)
    }

    private fun close(a: Int, b: Int) = listOf(0, 8, 16).all { abs((a shr it and 0xFF) - (b shr it and 0xFF)) <= 2 }

    @Test
    fun `the window icon follows the mode`() {
        for ((appearance, file) in listOf(
            AppAppearance.LIGHT to "/pomeranian-light.png", AppAppearance.DARK to "/pomeranian-dark.png"
        )) {
            val source = ImageIO.read(checkNotNull(javaClass.getResourceAsStream(file)))
            val drawn = drawOnce(32, 32) { Icon(appearance) }
            for (y in 0 until 32) for (x in 0 until 32) {
                if (source.getRGB(x, y) ushr 24 == 0xFF) assertTrue(close(source.getRGB(x, y), drawn[x, y].toArgb()), file)
            }
        }
    }

    @Composable
    private fun Icon(appearance: AppAppearance) = Image(windowIcon(appearance), null, Modifier.size(32.dp))

    @Test
    fun `the menu works by keyboard, in the same order, with a ring that shows on black and on amber`() {
        shell().use { screen ->
            val rows = entries.map { screen.inMenu(it).y.toInt() }
            entries.indices.forEach { stop ->
                screen.press(Key.Tab)
                val picture = screen.picture()
                rows.forEachIndexed { index, y ->
                    // The ring's outer band, at the entry's left edge: dark on amber, light on black.
                    val selected = index == 0
                    val ring = if (selected) LightPalette.textPrimary else DarkPalette.textPrimary
                    val ground = if (selected) LightPalette.next else LightPalette.menu
                    val expected = if (index == stop) ring else ground
                    assertEquals(expected.toArgb(), picture[1, y].toArgb(), "entry $index at stop $stop")
                }
            }
            screen.press(Key.Enter)
            assertEquals(Screen.Settings, runtime.shell.screen)
        }
    }

    @Test
    fun `the lock is the stop after the four entries`() {
        shell().use { screen ->
            repeat(entries.size + 1) { screen.press(Key.Tab) }
            screen.press(Key.Enter)

            assertTrue(!runtime.access.canLock)
        }
    }

    private companion object {
        const val MENU = 226f
    }
}
