package darcy.veterinary.presentation.desktop.shell

import androidx.compose.ui.graphics.toArgb
import darcy.veterinary.application.SettableTime
import darcy.veterinary.domain.model.AppLanguage
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.infrastructure.diagnostics.ErrorLog
import darcy.veterinary.infrastructure.diagnostics.Errors
import darcy.veterinary.infrastructure.diagnostics.ProblemReport
import darcy.veterinary.presentation.desktop.DesktopSession
import darcy.veterinary.presentation.desktop.SlowWork
import darcy.veterinary.presentation.desktop.Startup
import darcy.veterinary.presentation.desktop.access.AccessStage
import darcy.veterinary.presentation.desktop.opened
import darcy.veterinary.presentation.desktop.text.EnglishStrings
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.desktop.theme.DarkPalette
import darcy.veterinary.presentation.desktop.theme.LightPalette
import darcy.veterinary.presentation.print.FakeReceiptPrinter
import org.junit.jupiter.api.io.TempDir
import java.awt.Container
import java.awt.EventQueue
import java.awt.image.BufferedImage
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.Executor
import javax.imageio.ImageIO
import javax.swing.JTextArea
import javax.swing.SwingUtilities
import kotlin.concurrent.thread
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CrashWindowTest {
    @TempDir
    lateinit var tempDir: Path

    private val clock = SettableTime()
    private val log by lazy { ErrorLog(tempDir.resolve("logs"), clock) }
    private val shown = mutableListOf<CrashText>()
    private val desktop by lazy { Files.createDirectories(tempDir.resolve("desktop")) }
    private val direct = SlowWork({ it() }, { it() })
    private val report by lazy { ProblemReport(log, { desktop }, clock) { listOf("Data file: whole") } }

    @BeforeTest
    fun set() {
        Errors.log = log
    }

    @AfterTest
    fun unset() {
        Errors.log = null
    }

    private fun session() = DesktopSession(
        DatabaseConfig(tempDir.resolve("darcy-vet.db"), tempDir.resolve("backups")), FakeReceiptPrinter(), clock,
        background = { it() }, onUi = { it() }, onPc = Executor { it.run() }, onPlace = Executor { it.run() },
        later = { _, _ -> }, desktop = { desktop }
    )

    private fun notes() = log.notes().lines().count { " | version " in it }

    /** An error as a page that can't be drawn throws it. */
    private fun drawing() = IllegalStateException("Rahmawati 0812 Bubblegum")

    @Test
    fun `an error while drawing notes it and shows the window once, even when it repeats`() {
        val session = session()

        repeat(50) { handleCrash(drawing(), session, show = shown::add) }

        assertEquals(1, shown.size)
        assertEquals(1, notes())
        assertTrue("during crash" in log.notes())
    }

    @Test
    fun `an error on a background thread is noted and shows nothing`() {
        val main = thread {}
        thread { handleUncaught(drawing(), session(), main, shown::add) }.join()

        assertEquals(emptyList(), shown)
        assertEquals(1, notes())
        assertTrue("during background" in log.notes())
    }

    @Test
    fun `an error nothing caught on the window's thread or the main one shows the window`() {
        EventQueue.invokeAndWait { handleUncaught(drawing(), session(), thread {}, shown::add) }
        assertEquals(1, shown.size)

        handleUncaught(drawing(), session(), Thread.currentThread(), shown::add)
        assertEquals(2, shown.size)
    }

    @Test
    fun `work that was cancelled is no error`() {
        handleCrash(CancellationException("left the page"), session(), show = shown::add)
        thread { handleUncaught(CancellationException(), null, thread {}, shown::add) }.join()

        assertEquals(emptyList(), shown)
        assertEquals("", log.notes())
    }

    @Test
    fun `the window takes clicks, also when the app was locked or had been left alone when it broke`() {
        val session = session()
        val access = assertIs<Startup.Ready>(session.startup).runtime.opened().access
        // The last picture before nothing was drawn any more.
        session.drew(AccessStage.OPEN)
        handleCrash(drawing(), session, show = shown::add)
        clock.advance(Duration.ofHours(1))

        repeat(3) {
            session.tick()
            assertTrue(session.touched())
        }
        access.lock()
        assertTrue(session.touched())
    }

    @Test
    fun `when the window can't even be shown, the program ends`() {
        var ended = 0

        handleCrash(drawing(), session(), end = { ended++ }) { throw OutOfMemoryError() }

        assertEquals(1, ended)
        assertTrue("OutOfMemoryError" in log.notes())
    }

    private fun CrashText.words() = toString()

    @Test
    fun `the text says saved work is safe and what was being typed may be lost`() {
        handleCrash(drawing(), session(), show = shown::add)

        val words = shown.single().words()
        assertTrue("Data yang sudah disimpan aman, tetapi yang sedang diketik mungkin hilang." in words)
        assertTrue("Simpan laporan masalah" in words && "Tutup" in words)
        assertFalse(EnglishStrings.crashTitle in words)
        for (typed in listOf("Rahmawati", "0812", "Bubblegum")) assertFalse(typed in words || typed in log.notes())
        assertTrue("Saved work is safe, but what was being typed may be lost." in EnglishStrings.crashBody)
    }

    @Test
    fun `it is in the language of the app, or in both when that isn't known`() {
        val session = session()
        assertIs<Startup.Ready>(session.startup).runtime.settings.setLanguage(AppLanguage.ENGLISH)
        handleCrash(drawing(), session, show = shown::add)
        assertEquals(listOf(EnglishStrings.crashBody), shown.last().lines)

        handleCrash(drawing(), null, show = shown::add)
        assertEquals(listOf(IndonesianStrings.crashBody, EnglishStrings.crashBody), shown.last().lines)
        assertEquals("Tutup / Close", shown.last().close)
    }

    @Test
    fun `it saves the report, says where it is and opens its folder`() {
        val opened = mutableListOf<Path>()
        val panel = CrashPanel(crashText(listOf(IndonesianStrings)), report, opened::add, direct) {}
        assertFalse(panel.folderButton.isVisible)

        panel.saveButton.doClick()

        assertTrue(panel.outcomeText.endsWith("masalah-darcy-vet-2026-12-25.txt"), panel.outcomeText)
        assertTrue(Files.exists(desktop.resolve("masalah-darcy-vet-2026-12-25.txt")))
        panel.folderButton.doClick()
        assertEquals(listOf(desktop), opened)
    }

    @Test
    fun `a report that can't be saved is told, and one that hangs doesn't keep Tutup from working`() {
        val failing = ProblemReport(log, { tempDir.resolve("gone") }, clock) { emptyList() }
        val panel = CrashPanel(crashText(listOf(IndonesianStrings)), failing, {}, direct) {}
        panel.saveButton.doClick()
        assertEquals(IndonesianStrings.reportFailed, panel.outcomeText)
        assertTrue(panel.saveButton.isEnabled)

        var closed = 0
        val hanging = CrashPanel(crashText(BOTH), report, {}, SlowWork({}, { it() })) { closed++ }
        hanging.saveButton.doClick()
        assertFalse(hanging.saveButton.isEnabled)
        hanging.closeButton.doClick()
        assertEquals(1, closed)
    }

    @Test
    fun `the crash window needs no typeface or picture that could fail to load`() {
        for (failure in listOf(IOException("gone"), OutOfMemoryError(), NoClassDefFoundError(), InternalError())) {
            val panel = CrashPanel(
                crashText(listOf(IndonesianStrings)), report, {}, direct,
                loadTypeface = { throw failure }, loadPicture = { throw failure }
            ) {}

            assertNull(panel.picture)
            assertEquals("Segoe UI", panel.saveButton.font.name)
            panel.saveButton.doClick()
            assertTrue(panel.outcomeText.startsWith(IndonesianStrings.reportSaved), panel.outcomeText)
            draw("plain", panel)
        }
        val panel = CrashPanel(crashText(BOTH), report, {}, direct, loadTypeface = { null }, loadPicture = { null }) {}
        assertNull(panel.picture)
    }

    @Test
    fun `it takes the app's colours, typeface and Pomeranian`() {
        for ((dark, palette) in listOf(false to LightPalette, true to DarkPalette)) {
            val panel = CrashPanel(crashText(BOTH), report, {}, direct, dark = dark) {}

            assertNotNull(panel.picture)
            assertTrue("Schibsted" in panel.saveButton.font.family, panel.saveButton.font.family)
            assertEquals(palette.background.toArgb(), panel.background.rgb)
            assertEquals(palette.next.toArgb(), panel.saveButton.background.rgb)
            assertEquals(palette.onNext.toArgb(), panel.saveButton.foreground.rgb)
            assertEquals(palette.quiet.toArgb(), panel.closeButton.background.rgb)
            assertEquals(palette.textPrimary.toArgb(), panel.closeButton.foreground.rgb)
            draw(if (dark) "dark" else "light", panel)
        }
    }

    /** Writes build/screens/crash-<name>.png, for a person to look at. */
    private fun draw(name: String, panel: CrashPanel) {
        fun layOut(part: Container) {
            part.doLayout()
            part.components.filterIsInstance<Container>().forEach(::layOut)
        }
        val size = panel.preferredSize
        panel.setSize(size.width, size.height)
        // Twice, as text that wraps only knows its height once it has its width.
        repeat(2) { layOut(panel) }
        val image = BufferedImage(size.width, size.height, BufferedImage.TYPE_INT_RGB)
        val graphics = image.createGraphics()
        panel.printAll(graphics)
        graphics.dispose()
        ImageIO.write(image, "png", File("build/screens").apply { mkdirs() }.resolve("crash-$name.png"))
    }

    @Test
    fun `pictures of the window, before and after saving`() {
        for ((name, languages) in listOf("id" to listOf(IndonesianStrings), "en" to listOf(EnglishStrings), "both" to BOTH)) {
            val panel = CrashPanel(crashText(languages), report, {}, direct) {}
            draw(name, panel)
            panel.saveButton.doClick()
            draw("$name-saved", panel)
        }
    }

    @Test
    fun `the lower buttons line up with the text, not under the Pomeranian`() {
        val panel = CrashPanel(crashText(listOf(IndonesianStrings)), report, {}, direct) {}
        draw("aligned", panel)

        fun all(part: Container): List<java.awt.Component> =
            part.components.flatMap { listOf(it) + if (it is Container) all(it) else emptyList() }
        fun left(part: java.awt.Component) = SwingUtilities.convertPoint(part.parent, part.location, panel).x
        val title = all(panel).filterIsInstance<JTextArea>().first()

        assertEquals(left(title), left(panel.closeButton))
    }
}
