package darcy.veterinary.presentation.desktop.backup

import darcy.veterinary.infrastructure.backup.copiesIn
import darcy.veterinary.presentation.desktop.SlowWork
import darcy.veterinary.presentation.desktop.text.EnglishStrings
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.text.copyTime
import darcy.veterinary.presentation.desktop.text.shortenedPath
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

/** Answers with [folder], and remembers what it was asked. */
class FakeFolderPicker(var folder: Path? = null, var file: Path? = null) : FolderPicker {
    val titles = mutableListOf<String>()

    /** What happens while the window is open. */
    var meanwhile: () -> Unit = {}

    /** How often it was told to close. A window can still give an answer after that. */
    var closed = 0
        private set

    override fun pickFolder(title: String): Path? {
        titles += title
        meanwhile()
        return folder
    }

    override fun pickFile(title: String): Path? {
        titles += title
        meanwhile()
        return file
    }

    override fun close() {
        closed++
    }
}

class BackupViewModelTest {
    @TempDir
    lateinit var tempDir: Path

    private val clinic by lazy { BackupFixture(tempDir) }
    private val picker = FakeFolderPicker()
    private val runner by lazy { clinic.runner().apply { atOpening() } }
    private val page by lazy { BackupViewModel(runner, picker, SlowWork({ it() }, { it() })) }

    private fun choose(folder: Path, anyway: Boolean = true) {
        picker.folder = folder
        page.choosePlace("Pilih folder")
        if (anyway && page.question != null) page.usePlace()
        clinic.runAll()
    }

    @Test
    fun `a place that can't be written says so and keeps the old one`() {
        choose(clinic.usb)
        assertEquals(clinic.usb.toString(), page.placeFolder)
        assertNull(page.message)
        val file = Files.writeString(tempDir.resolve("not-a-folder"), "x")

        choose(file)

        assertEquals(UiMessage.PLACE_UNUSABLE, page.message)
        assertEquals(clinic.usb.toString(), page.placeFolder)
        assertFalse(page.choosing)
        assertEquals("x", Files.readString(file))
    }

    @Test
    fun `a chosen place gets a copy at once`() {
        choose(clinic.usb)

        assertEquals(1, copiesIn(clinic.inPlace).size)
        assertEquals(LocalDateTime.of(2026, 12, 25, 9, 0), page.lastInPlace)
        assertTrue(runner.placeAsked)
        assertEquals(listOf("Pilih folder"), picker.titles)
    }

    @Test
    fun `the folder is shown as it was picked, also when it is the one with the copies`() {
        choose(clinic.usb)

        choose(clinic.inPlace)

        assertEquals(clinic.inPlace.toString(), page.placeFolder)
        assertEquals(1, Files.list(clinic.usb).use { it.count() })
        assertFalse(Files.exists(clinic.inPlace.resolve("Darcy Vet")))
    }

    @Test
    fun `picking nothing changes nothing`() {
        picker.folder = null
        page.choosePlace("Pilih folder")
        clinic.runAll()

        assertFalse(page.choosing)
        assertNull(page.message)
        assertFalse(runner.placeAsked)
    }

    @Test
    fun `a folder on the same drive warns and can still be chosen`() {
        choose(clinic.usb, anyway = false)

        assertTrue(assertNotNull(page.question).sameDrive)
        assertFalse(page.question!!.otherClinic)
        assertFalse(Files.exists(clinic.inPlace), "Nothing is made before the answer")

        page.dropPlace()
        clinic.runAll()
        assertNull(page.question)
        assertNull(page.placeFolder)

        choose(clinic.usb)
        assertEquals(clinic.usb.toString(), page.placeFolder)
    }

    @Test
    fun `a folder inside the data folder is refused`() {
        choose(Files.createDirectories(clinic.config.dataDirectory.resolve("mine")))

        assertEquals(UiMessage.PLACE_INSIDE_DATA, page.message)
        assertNull(page.question)
        assertNull(page.placeFolder)
    }

    @Test
    fun `a folder with another clinic's copies says so`() {
        Files.createDirectories(clinic.inPlace)
        val other = clinic.inPlace.resolve("darcy-vet-0123456789abcdef-20261220-080000.db")
        Files.writeString(other, "theirs")

        choose(clinic.usb, anyway = false)
        assertTrue(assertNotNull(page.question).otherClinic)
        page.usePlace()
        clinic.runAll()

        assertEquals("theirs", Files.readString(other))
        assertEquals(2, copiesIn(clinic.inPlace).size)

        // Its own copies are nothing to warn of.
        Files.delete(other)
        choose(clinic.usb, anyway = false)
        assertFalse(assertNotNull(page.question).otherClinic)
    }

    @Test
    fun `only a clinic without records is offered to bring back what the folder holds`() {
        Files.createDirectories(clinic.inPlace)
        Files.writeString(clinic.inPlace.resolve("darcy-vet-0123456789abcdef-20261220-080000.db"), "theirs")
        picker.folder = clinic.usb
        val answers = listOf<() -> Boolean>({ false }, { true }, { throw IllegalStateException() })

        val offered = answers.map { hasRecords ->
            val page = BackupViewModel(runner, picker, SlowWork({ it() }, { it() }), hasRecords)
            page.choosePlace("Pilih folder")
            assertNotNull(page.question).canRestore
        }

        assertEquals(listOf(true, false, false), offered)
    }

    @Test
    fun `Cadangkan sekarang says when it is done, and not when a place failed`() {
        choose(clinic.usb)
        page.copyNow()
        assertFalse(page.finished)
        clinic.runAll()
        assertTrue(page.finished)

        clinic.unplug()
        clinic.passMinutes(1)
        page.copyNow()
        clinic.runAll()
        assertFalse(page.finished)
        assertTrue(page.placeFailed)
        assertFalse(page.pcFailed)

        page.left()
        assertFalse(page.finished)
    }

    @Test
    fun `times read hari ini, kemarin, then the date`() {
        val now = LocalDateTime.of(2026, 1, 2, 9, 0)
        val times = listOf(
            LocalDateTime.of(2026, 1, 2, 8, 2), LocalDateTime.of(2026, 1, 1, 17, 45),
            LocalDateTime.of(2025, 12, 31, 17, 45)
        )

        assertEquals(
            listOf("hari ini, 08.02", "kemarin, 17.45", "31 Des 2025, 17.45"),
            times.map { IndonesianStrings.copyTime(it, now) }
        )
        assertEquals(
            listOf("today, 08:02", "yesterday, 17:45", "31 Dec 2025, 17:45"),
            times.map { EnglishStrings.copyTime(it, now) }
        )
    }

    @Test
    fun `a long folder is cut in the middle`() {
        assertEquals("G:\\Cadangan", shortenedPath("G:\\Cadangan"))
        val long = "C:\\Users\\klinik\\" + "folder\\".repeat(20) + "Cadangan Klinik"

        val shown = shortenedPath(long)

        assertTrue(shown.length < 70 && shown.startsWith("C:\\Users\\klinik") && shown.endsWith("Cadangan Klinik"), shown)
        assertTrue("..." in shown)
    }

    /** Picks [folder] and says yes to the question, without trying it yet. */
    private fun pick(folder: Path) {
        picker.folder = folder
        page.choosePlace("Pilih folder")
        page.usePlace()
        assertTrue(page.trying)
    }

    @Test
    fun `a chosen folder that hangs is told, another can be picked, and the old one isn't blamed`() {
        choose(clinic.usb)
        pick(clinic.folder("slow"))
        val letGo = clinic.hang(clinic.choosingThread)
        assertTrue(page.choosing)

        clinic.ring(SILENT_MILLIS)

        assertEquals(UiMessage.PLACE_SILENT, page.message)
        assertFalse(page.choosing || page.trying)
        assertEquals(clinic.usb.toString(), page.placeFolder)
        assertFalse(page.placeFailed)
        clinic.ring(STUCK_MILLIS)
        assertFalse(page.placeFailed)

        // The old place still gets its copies, and the next folder doesn't wait for the one that hangs.
        clinic.passMinutes(1)
        page.copyNow()
        clinic.pcThread.all()
        clinic.placeThread.all()
        assertTrue(page.finished)
        assertEquals(2, copiesIn(clinic.inPlace).size)
        val other = clinic.folder("other")
        choose(other)
        assertNull(page.message)
        assertEquals(other.toString(), page.placeFolder)

        letGo()
        assertEquals(other.toString(), page.placeFolder, "The folder picked last stays")
        assertNull(page.message)
        assertFalse(Files.exists(tempDir.resolve("slow/Darcy Vet")), "No copy is left where nobody looks")
    }

    @Test
    fun `a folder that answers late after all is in use, and the page says so`() {
        choose(clinic.usb)
        val slow = clinic.folder("slow")
        pick(slow)
        val letGo = clinic.hang(clinic.choosingThread)
        clinic.ring(SILENT_MILLIS)

        letGo()

        assertEquals(slow.toString(), page.placeFolder)
        assertEquals(UiMessage.PLACE_ANSWERED, page.message)
        assertFalse(page.choosing)
    }

    @Test
    fun `a late failure changes nothing`() {
        choose(clinic.usb)
        pick(Files.writeString(tempDir.resolve("not-a-folder"), "x"))
        clinic.ring(SILENT_MILLIS)

        clinic.runAll()

        assertEquals(UiMessage.PLACE_SILENT, page.message)
        assertEquals(clinic.usb.toString(), page.placeFolder)
    }

    @Test
    fun `a folder that hangs while it is looked at is told as well, and asks nothing later`() {
        val held = mutableListOf<() -> Unit>()
        val slowPage = BackupViewModel(runner, picker, SlowWork({ held += it }, { it() }))
        picker.folder = clinic.usb
        slowPage.choosePlace("Pilih folder")
        assertFalse(slowPage.trying, "The folder isn't picked yet")
        held.removeFirst()()
        assertTrue(slowPage.trying)

        clinic.ring(SILENT_MILLIS)
        assertEquals(UiMessage.PLACE_SILENT, slowPage.message)
        assertFalse(slowPage.choosing)

        held.removeFirst()()
        assertNull(slowPage.question)
        assertEquals(UiMessage.PLACE_SILENT, slowPage.message)
    }

    @Test
    fun `changing a place that hangs works, and its late answer says nothing about the new one`() {
        choose(clinic.usb)
        clinic.passMinutes(1)
        page.copyNow()
        clinic.pcThread.all()
        val letGo = clinic.hang(clinic.placeThread)
        clinic.ring(STUCK_MILLIS)
        assertTrue(page.placeFailed)

        val other = clinic.folder("other")
        choose(other)
        assertEquals(other.toString(), page.placeFolder)
        assertFalse(page.placeFailed)
        assertEquals(1, copiesIn(other.resolve("Darcy Vet")).size)

        clinic.unplug()
        letGo()
        assertFalse(page.placeFailed)
        clinic.passMinutes(1)
        page.copyNow()
        clinic.runAll()
        assertEquals(2, copiesIn(other.resolve("Darcy Vet")).size)
        assertTrue(page.finished)
    }

    @Test
    fun `a failure while the page is away is still there on coming back, and goes once it was seen`() {
        pick(Files.writeString(tempDir.resolve("not-a-folder"), "x"))
        page.skipPlace()
        clinic.runAll()
        assertEquals(UiMessage.PLACE_UNUSABLE, page.message)

        // The page was open before the folder failed, but not since.
        page.left()
        assertEquals(UiMessage.PLACE_UNUSABLE, page.message)
        page.messageShown()
        page.left()
        assertNull(page.message)
    }

    @Test
    fun `a state that can't be read says to pick the place again, and never that the copies are done`() {
        Files.createDirectory(clinic.config.dataDirectory.resolve("local-state.json"))
        clinic.runAll()
        page.skipPlace()

        page.copyNow()
        clinic.runAll()

        assertTrue(page.placeForgotten)
        assertFalse(page.finished)

        // It could be read again after all.
        Files.delete(clinic.config.dataDirectory.resolve("local-state.json"))
        choose(clinic.usb)
        assertFalse(page.placeForgotten)
        assertEquals(clinic.usb.toString(), page.placeFolder)
    }

    @Test
    fun `a damaged state is told although the next copy writes a new one`() {
        Files.writeString(clinic.config.dataDirectory.resolve("local-state.json"), "{\"pla")
        page.skipPlace()
        clinic.runAll()

        assertTrue(page.placeForgotten)
        assertTrue(clinic.state.load().placeAsked)

        // Only the PC has a copy now, and the forgotten place has none.
        clinic.passMinutes(1)
        page.copyNow()
        clinic.runAll()
        assertTrue(page.placeForgotten)
        assertFalse(page.finished)
    }
}
