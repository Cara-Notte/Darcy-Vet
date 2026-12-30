package darcy.veterinary.presentation.desktop.backup

import darcy.veterinary.application.AccessService
import darcy.veterinary.infrastructure.backup.CopyResult
import darcy.veterinary.infrastructure.backup.RestorableCopy
import darcy.veterinary.infrastructure.backup.RestoreResult
import darcy.veterinary.infrastructure.backup.ThisPc
import darcy.veterinary.infrastructure.backup.addOwner
import darcy.veterinary.infrastructure.backup.copiesIn
import darcy.veterinary.infrastructure.backup.setSetting
import darcy.veterinary.infrastructure.memory.InMemoryAccessRepository
import darcy.veterinary.infrastructure.security.SecretHasher
import darcy.veterinary.presentation.desktop.PASSWORD
import darcy.veterinary.presentation.desktop.SlowWork
import darcy.veterinary.presentation.desktop.TestScreen
import darcy.veterinary.presentation.desktop.text.EnglishStrings
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.text.copyDay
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

class RestoreViewModelTest {
    @TempDir
    lateinit var tempDir: Path

    private val s = IndonesianStrings
    private val clinic by lazy { BackupFixture(tempDir) }
    private val runner by lazy { clinic.runner() }
    private val service by lazy { runner.restoreService(clinic.config) }
    private val picker = FakeFolderPicker()
    private val access by lazy {
        AccessService(InMemoryAccessRepository(), SecretHasher(), clinic.clock).apply { setPassword(PASSWORD) }
    }

    /** What was asked to be brought back, and how it is answered. */
    private val asked = mutableListOf<Pair<Path, ThisPc>>()
    private var result = RestoreResult.DONE
    private val restored = mutableListOf<LocalDateTime>()

    /** What waits for some time to pass. */
    private val timers = mutableListOf<() -> Unit>()

    private fun page(
        from: RestoreFrom = RestoreFrom.FIRST_START,
        work: SlowWork = SlowWork({ it() }, { it() }),
        access: AccessService? = null,
        dataDamaged: Boolean = false,
        folder: Path? = null
    ) = RestoreViewModel(
        service, access, picker, from, work, clinic.clock,
        { copy, thisPc, done ->
            asked += copy to thisPc
            done(result)
        },
        { _, task -> timers += task }, dataDamaged, folder
    ) { restored += it }

    /** A copy on the PC with one more owner than the last. */
    private var owners = 0
    private fun madeCopy(): Path {
        addOwner(clinic.config.databasePath, ++owners)
        assertEquals(CopyResult.DONE, clinic.service.copyOnPc())
        return copiesIn(clinic.onPc).first().path
    }

    private fun words(page: RestoreViewModel) = TestScreen(800, 700) { RestoreScreen(page) {} }.use { it.texts() }

    @Test
    fun `the question names the day of the data`() {
        madeCopy()
        clinic.passDays(3)
        val page = page(RestoreFrom.SETTINGS)
        page.choose(page.copies.single())

        assertTrue(
            "Data akan kembali seperti Jumat, 25 Desember 2026, 09.00. Yang dicatat setelah itu tidak ada lagi di " +
                "aplikasi, tetapi disimpan sebagai cadangan." in words(page)
        )
        assertTrue("1 pemilik, 0 hewan" in words(page))
    }

    @Test
    fun `a day is written in full unless it is today or yesterday`() {
        val at = LocalDateTime.of(2026, 12, 23, 17, 45)
        assertEquals("hari ini, 17.45", s.copyDay(at, at.plusHours(1)))
        assertEquals("yesterday, 17:45", EnglishStrings.copyDay(at, at.plusDays(1)))
        assertEquals("Rabu, 23 Desember 2026, 17.45", s.copyDay(at, at.plusDays(2)))
    }

    @Test
    fun `what the question says about the old data is true for where it is asked`() {
        fun oldData(from: RestoreFrom, damaged: Boolean = false) = page(from, dataDamaged = damaged).oldData

        assertEquals(OldData.SAVED_AS_COPY, oldData(RestoreFrom.SETTINGS))
        assertEquals(OldData.FILE_KEPT, oldData(RestoreFrom.SETTINGS, damaged = true))
        assertEquals(OldData.FILE_KEPT, oldData(RestoreFrom.DAMAGED))
        assertEquals(OldData.NOTHING_THERE, oldData(RestoreFrom.FIRST_START))
    }

    @Test
    fun `a double click restores once`() {
        madeCopy()
        val page = page()
        page.choose(page.copies.single())

        page.confirm()
        page.confirm()

        assertEquals(1, asked.size)
        assertEquals(1, restored.size)
    }

    @Test
    fun `each place it is asked from says whose password applies afterwards`() {
        val copy = madeCopy()
        for (from in RestoreFrom.entries) page(from).run {
            choose(copies.single())
            confirm()
        }

        assertEquals(listOf(copy to ThisPc.KEEP, copy to ThisPc.CLEAR, copy to ThisPc.FROM_COPY), asked)
        assertEquals(LocalDateTime.of(2026, 12, 25, 9, 0), restored.first())
    }

    @Test
    fun `copies on the PC show before a slow second place answers`() {
        madeCopy()
        assertEquals(CopyResult.DONE, clinic.service.choosePlace(clinic.usb))
        clinic.passMinutes(1)
        val newer = madeCopy()
        Files.move(newer, clinic.inPlace.resolve(newer.fileName))
        val page = page(work = slowReader)
        assertTrue(page.searching)
        assertEquals(emptyList(), page.copies)
        val (lookOnPc, lookInPlace) = unread.toList()
        unread.clear()

        lookOnPc()
        readNext()

        assertEquals(listOf(true to false), page.copies.map { it.onPc to it.inPlace })
        assertTrue(page.searching)

        lookInPlace()
        repeat(2) { readNext() }
        assertEquals(listOf(false to true, true to true), page.copies.map { it.onPc to it.inPlace })
        assertFalse(page.searching)
    }

    /** What the slow reader was asked for and hasn't done yet. Without [readNext], it never answers. */
    private val unread = mutableListOf<() -> Unit>()
    private val slowReader = SlowWork({ unread += it }, { it() })
    private fun readNext() = unread.removeFirst()()

    /** A folder with [count] copies a minute apart, each with one more owner. The newest holds the most. */
    private fun folderWithCopies(count: Int): Path {
        Files.createDirectories(clinic.inPlace)
        repeat(count) {
            val copy = madeCopy()
            Files.move(copy, clinic.inPlace.resolve(copy.fileName))
            clinic.passMinutes(1)
        }
        return clinic.usb
    }

    /** The page after the PC and the second place were looked in, with this many copies in a folder that is slow. */
    private fun pageWithSlowFolder(count: Int): RestoreViewModel {
        val folder = folderWithCopies(count)
        val page = page(work = slowReader)
        repeat(2) { readNext() }
        assertFalse(page.searching)
        picker.folder = folder
        page.pickFolder("x")
        // The window with the folders, and then the names in the one that was picked.
        repeat(2) { readNext() }
        return page
    }

    private fun RestoreViewModel.owners() = copies.map { it.owners }

    @Test
    fun `each copy in a folder shows as soon as it is read, newest first, and can be brought back while the search goes on`() {
        val page = pageWithSlowFolder(3)
        TestScreen(800, 700) { RestoreScreen(page) {} }.use { screen ->
            assertTrue(s.searchingCopies in screen.texts())
            assertEquals(1, unread.size, "One after another")

            readNext()
            screen.settle()
            assertEquals(listOf(3), page.owners())
            assertTrue(s.searchingMoreCopies in screen.texts())
            readNext()
            assertEquals(listOf(3, 2), page.owners())

            screen.settle()
            screen.click(s.restoreThis)
            assertEquals(3, page.question?.owners)
            page.confirm()
            assertEquals(listOf(page.copies.first().path to ThisPc.CLEAR), asked)

            readNext()
            screen.settle()
            assertEquals(listOf(3, 2, 1), page.owners())
            assertFalse(s.searchingMoreCopies in screen.texts() || s.searchingCopies in screen.texts())
        }
    }

    @Test
    fun `a copy that never answers doesn't keep the others away, and when it does it goes in its place`() {
        val page = pageWithSlowFolder(3)
        val hanging = unread.removeFirst()
        assertEquals(emptyList(), unread)

        timers.last()()
        readNext()
        readNext()

        assertEquals(listOf(2, 1), page.owners())
        assertTrue(page.searching)
        hanging()
        assertEquals(listOf(3, 2, 1), page.owners())
        assertFalse(page.searching)
        // Time that is up for one that was read already begins nothing.
        timers.forEach { it() }
        assertEquals(emptyList(), unread)
    }

    @Test
    fun `leaving the page stops reading`() {
        val page = pageWithSlowFolder(3)
        TestScreen(800, 700) { RestoreScreen(page) {} }.close()

        readNext()
        timers.forEach { it() }

        assertEquals(emptyList(), unread)
    }

    @Test
    fun `a folder that is picked while another one is read takes its place`() {
        val page = pageWithSlowFolder(3)
        val slow = unread.removeFirst()
        picker.folder = clinic.folder("photos")
        page.pickFolder("x")
        repeat(2) { readNext() }

        assertEquals(UiMessage.FOLDER_WITHOUT_COPIES, page.message)
        assertFalse(page.searching)
        slow()
        assertEquals(emptyList(), unread)
        assertEquals(emptyList(), page.copies)
    }

    @Test
    fun `a line that moves as someone clicks doesn't make them choose another copy`() {
        val page = pageWithSlowFolder(3)
        val newest = unread.removeFirst()
        timers.last()()
        readNext()
        TestScreen(800, 700) { RestoreScreen(page) {} }.use { screen ->
            val button = screen.places(s.restoreThis).single()
            newest()
            screen.settle(frames = 1)
            assertEquals(button, screen.places(s.restoreThis).first(), "Another copy is there now")

            screen.click(button)
            assertNull(page.question)

            screen.click(button)
            assertEquals(3, page.question?.owners)
            page.drop()
            screen.settle()
            // One that goes below moves nothing.
            readNext()
            screen.settle(frames = 1)
            screen.click(button)
            assertEquals(3, page.question?.owners)
        }
    }

    @Test
    fun `a file that isn't a copy is refused with a message`() {
        picker.file = Files.writeString(tempDir.resolve("resep.db"), "not a copy")
        val page = page()

        page.pickFile("Pilih file lain")

        assertEquals(UiMessage.COPY_DAMAGED, page.message)
        assertNull(page.question)
        assertEquals(listOf("Pilih file lain"), picker.titles)
    }

    @Test
    fun `a file that can't be read, as with a USB drive that was pulled out, isn't called damaged`() {
        picker.file = tempDir.resolve("usb gone/mine.db")
        val page = page()

        page.pickFile("x")

        assertEquals(UiMessage.RESTORE_FAILED, page.message)
        assertFalse(page.searching)
    }

    @Test
    fun `with data that can't be opened, the question says which password to use, or that a new one is made`() {
        madeCopy()
        setSetting(clinic.config.databasePath, "access_password", "hash")
        clinic.passMinutes(1)
        madeCopy()
        val page = page(RestoreFrom.DAMAGED)
        fun question(copy: RestorableCopy) = page.run {
            choose(copy)
            words(this).single { it.startsWith("Data akan kembali") }.also { drop() }
        }

        assertTrue(question(page.copies.first()).endsWith(s.restoreUsesOldPassword))
        assertTrue(question(page.copies.last()).endsWith(s.restoreThenNewPassword))
    }

    @Test
    fun `a file that is a copy leads to the question`() {
        picker.file = Files.move(madeCopy(), tempDir.resolve("mine.db"))
        val page = page()

        page.pickFile("x")

        assertEquals(1, assertNotNull(page.question).owners)
        page.confirm()
        assertEquals(tempDir.resolve("mine.db"), asked.single().first)
    }

    @Test
    fun `an empty list says so and what to do, and a folder with copies fills it`() {
        val page = page()
        assertTrue(words(page).containsAll(listOf(s.noCopiesHere, s.noCopiesNext(canPickFolder = true))))
        picker.folder = clinic.folder("photos")
        page.pickFolder(s.pickBackupFolder)
        assertEquals(UiMessage.FOLDER_WITHOUT_COPIES, page.message)

        val copy = madeCopy()
        Files.createDirectories(clinic.inPlace)
        Files.move(copy, clinic.inPlace.resolve(copy.fileName))
        picker.folder = clinic.usb
        page.pickFolder(s.pickBackupFolder)

        assertNull(page.message)
        assertEquals(clinic.inPlace.resolve(copy.fileName), page.copies.single().path)
        assertFalse(s.noCopiesHere in words(page))
        assertEquals(1, page(folder = clinic.usb).copies.size, "One that was picked before is looked in at once")
    }

    @Test
    fun `within the app only a file can be picked, as the second place is known`() {
        val texts = words(page(RestoreFrom.SETTINGS))

        assertTrue(s.pickOtherFile in texts && s.noCopiesNext(canPickFolder = false) in texts)
        assertFalse(s.pickBackupFolder in texts)
    }

    @Test
    fun `picking nothing changes nothing, and a window that can't open is told`() {
        val page = page()
        page.pickFolder("x")
        page.pickFile("x")
        assertNull(page.message)

        val broken = object : FolderPicker {
            override fun pickFolder(title: String): Path? = throw IllegalStateException()
            override fun pickFile(title: String): Path? = null
            override fun close() = Unit
        }
        val failing = RestoreViewModel(
            service, null, broken, RestoreFrom.DAMAGED, SlowWork({ it() }, { it() }), clinic.clock, { _, _, _ -> }, { _, _ -> }
        ) {}
        failing.pickFolder("x")
        assertEquals(UiMessage.RESTORE_FAILED, failing.message)
    }

    @Test
    fun `the password comes before the question, with the wait after too many wrong ones, and once for each visit`() {
        madeCopy()
        val page = page(RestoreFrom.SETTINGS, access = access)
        val copy = page.copies.single()
        page.choose(copy)
        assertTrue(page.asksPassword)
        page.confirm()
        assertEquals(0, asked.size, "Not without the password")

        repeat(5) {
            page.changePassword("salah!")
            page.checkPassword()
            assertEquals(UiMessage.PASSWORD_WRONG, page.passwordMessage)
        }
        page.changePassword(PASSWORD)
        page.checkPassword()
        assertEquals(30, page.wait.seconds)
        assertTrue(page.asksPassword)
        page.changePassword(PASSWORD)
        assertFalse(page.canTry)

        // Another visit to the page, half a minute later.
        clinic.passMinutes(1)
        val next = page(RestoreFrom.SETTINGS, access = access)
        next.choose(copy)
        next.changePassword(PASSWORD)
        next.checkPassword()
        assertEquals(copy, next.question)
        assertEquals("", next.password)
        next.drop()
        assertNull(next.question)
        next.choose(copy)
        assertEquals(copy, next.question)
        next.confirm()
        assertEquals(1, asked.size)
    }

    @Test
    fun `DONE opens the restored data and leaves no message`() {
        madeCopy()
        val page = page()
        page.choose(page.copies.single())
        page.confirm()

        assertEquals(1, restored.size)
        assertNull(page.message)
    }

    private fun assertTells(expected: UiMessage, result: RestoreResult) {
        madeCopy()
        this.result = result
        val page = page()
        page.choose(page.copies.first())

        page.confirm()

        assertEquals(expected, page.message)
        assertEquals(emptyList(), restored)
        assertTrue(s.message(expected) in words(page))
        assertTrue(listOf("Tidak ada yang berubah", "tidak ada yang dipulihkan atau berubah").any { it in s.message(expected) })
        assertTrue(listOf("Nothing was changed", "nothing was restored or changed").any { it in EnglishStrings.message(expected) })
        page.choose(page.copies.first())
        assertNull(page.message, "Another try starts afresh")
    }

    @Test
    fun `a damaged copy is told`() = assertTells(UiMessage.COPY_DAMAGED, RestoreResult.COPY_DAMAGED)

    @Test
    fun `a copy from a newer version is told`() = assertTells(UiMessage.COPY_NEWER, RestoreResult.COPY_NEWER)

    @Test
    fun `today's data that can't be saved is told`() =
        assertTells(UiMessage.SAVING_TODAY_FAILED, RestoreResult.SAVING_TODAY_FAILED)

    @Test
    fun `a restore that failed is told`() = assertTells(UiMessage.RESTORE_FAILED, RestoreResult.FAILED)

    @Test
    fun `a slow file doesn't take the place of a copy that was chosen since`() {
        val copy = madeCopy()
        clinic.passMinutes(1)
        picker.file = madeCopy()
        var holding = false
        val page = page(work = SlowWork({ if (holding) unread += it else it() }, { it() }))
        holding = true
        page.pickFile("x")
        readNext()

        val chosen = page.copies.last()
        page.choose(chosen)
        readNext()

        assertEquals(copy, page.question?.path)
    }
}
