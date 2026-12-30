package darcy.veterinary.presentation.desktop.backup

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import darcy.veterinary.infrastructure.backup.CopyResult
import darcy.veterinary.infrastructure.backup.addOwner
import darcy.veterinary.infrastructure.backup.copiesIn
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.infrastructure.database.DatabaseUpgradeException
import darcy.veterinary.infrastructure.diagnostics.ErrorLog
import darcy.veterinary.infrastructure.diagnostics.ProblemReport
import darcy.veterinary.presentation.desktop.DesktopRuntime
import darcy.veterinary.presentation.desktop.DesktopRuntimeFactory
import darcy.veterinary.presentation.desktop.PASSWORD
import darcy.veterinary.presentation.desktop.SlowWork
import darcy.veterinary.presentation.desktop.Startup
import darcy.veterinary.presentation.desktop.TestScreen
import darcy.veterinary.presentation.desktop.Waiting
import darcy.veterinary.presentation.desktop.WaitingNote
import darcy.veterinary.presentation.desktop.access.AccessCard
import darcy.veterinary.presentation.desktop.access.AccessGate
import darcy.veterinary.presentation.desktop.access.AccessStage
import darcy.veterinary.presentation.desktop.access.Restored
import darcy.veterinary.presentation.desktop.access.RestoreStep
import darcy.veterinary.presentation.desktop.assertDialogOpaque
import darcy.veterinary.presentation.desktop.opened
import darcy.veterinary.presentation.desktop.renderGallery
import darcy.veterinary.presentation.desktop.settings.HelpViewModel
import darcy.veterinary.presentation.desktop.shell.AppShell
import darcy.veterinary.presentation.desktop.shell.BOTH
import darcy.veterinary.presentation.desktop.shell.StartupFailureScreen
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.print.FakeReceiptPrinter
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

/** Bringing a copy back, from every place it can be asked for, and the windows that say why the app can't start. */
class RestoreGalleryTest {
    @TempDir
    lateinit var tempDir: Path

    private val clinic by lazy { BackupFixture(tempDir) }
    private val picker = FakeFolderPicker()
    private val direct = SlowWork({ it() }, { it() })
    private val runner by lazy { clinic.runner() }
    private val pages by lazy {
        RestorePages(runner.restoreService(clinic.config), runner, picker, direct, clinic.clock, { _, _, _ -> }, { _, _ -> })
    }

    /** Copies from four moments: one in both places, two on the PC and one in the second place. */
    private fun makeCopies() {
        fun save(copies: Int) = repeat(copies) { addOwner(clinic.config.databasePath, owners++) }
        fun copy() = assertEquals(CopyResult.DONE, clinic.service.copyOnPc())
        copy()
        clinic.passDays(9)
        save(123)
        copy()
        clinic.passDays(1)
        clinic.passMinutes(525)
        save(1)
        copy()
        assertEquals(CopyResult.DONE, clinic.service.choosePlace(clinic.usb))
        Files.delete(copiesIn(clinic.onPc).first().path)
        clinic.passMinutes(860)
        copy()
        clinic.service.copyToPlace()
        clinic.passMinutes(5)
    }

    private var owners = 0

    private fun draw(name: String, height: Int = 700, content: @Composable () -> Unit) =
        renderGallery(name, width = 760, height = height, content = content)

    @Test
    fun `the list, an empty one, and one that is still being looked for`() {
        val empty = pages.page(RestoreFrom.SETTINGS)
        draw("restore-empty") { RestoreScreen(empty) {} }
        makeCopies()
        val list = pages.page(RestoreFrom.SETTINGS)
        assertEquals(4, list.copies.size)
        draw("restore-list") { RestoreScreen(list) {} }

        val waiting = mutableListOf<() -> Unit>()
        val slow = RestoreViewModel(
            runner.restoreService(clinic.config), null, picker, RestoreFrom.SETTINGS, SlowWork({ waiting += it }, { it() }),
            clinic.clock, { _, _, _ -> }, { _, _ -> }
        ) {}
        draw("restore-searching") { RestoreScreen(slow) {} }
        val slowList = RestoreViewModel(
            runner.restoreService(clinic.config), null, picker, RestoreFrom.SETTINGS, SlowWork({ waiting += it }, { it() }),
            clinic.clock, { _, _, _ -> }, { _, _ -> }
        ) {}
        repeat(2) { waiting.removeFirst() }
        val lookInPlace = waiting.removeLast()
        while (waiting.isNotEmpty()) waiting.removeFirst()()
        lookInPlace()
        draw("restore-searching-place") { RestoreScreen(slowList) {} }
    }

    @Test
    fun `the password, the question, a refusal, and waiting`() {
        makeCopies()
        val runtime = runtime("other").opened()
        val asks = pages.page(RestoreFrom.SETTINGS, runtime.appRuntime.accessService)
        asks.choose(asks.copies.first())
        asks.changePassword("salah!")
        asks.checkPassword()
        assertTrue(asks.asksPassword)
        draw("restore-password") { RestoreScreen(asks) {} }

        val question = pages.page(RestoreFrom.SETTINGS)
        question.choose(question.copies[1])
        draw("restore-question") { RestoreScreen(question) {} }
        val older = pages.page(RestoreFrom.FIRST_START)
        older.choose(older.copies.last())
        draw("restore-question-first-start") { RestoreScreen(older) {} }
        listOf("restore-password", "restore-question", "restore-question-first-start").forEach(::assertDialogOpaque)

        picker.file = Files.writeString(tempDir.resolve("foto.jpg"), "x")
        val refused = pages.page(RestoreFrom.SETTINGS).apply { pickFile("x") }
        assertEquals(UiMessage.COPY_DAMAGED, refused.message)
        draw("restore-refused", height = 800) { RestoreScreen(refused) {} }

        for (waiting in Waiting.entries) {
            val name = "waiting-${waiting.name.lowercase()}"
            draw(name) { WaitingPage(waiting, listOf(LocalStrings.current)) }
            draw("$name-both") { WaitingPage(waiting, BOTH) }
        }
        for (note in WaitingNote.entries) {
            draw("waiting-restoring-${note.name.lowercase()}") { WaitingPage(Waiting.RESTORING, BOTH, note) }
        }
    }

    private fun runtime(name: String, dataMissing: Boolean = false, dataDamaged: Boolean = false): DesktopRuntime =
        DesktopRuntimeFactory.sqlite(
            DatabaseConfig(tempDir.resolve("$name/darcy-vet.db"), tempDir.resolve("$name/backups")), clinic.clock,
            FakeReceiptPrinter(), direct, runner, picker, pages, dataMissing, dataDamaged
        )

    private fun gate(name: String, runtime: DesktopRuntime, height: Int = 700) =
        renderGallery(name, width = 1024, height = height) {
            AccessGate(runtime.access, runtime.backupPage, runtime.restores, runtime.help) {}
        }

    @Test
    fun `the first start, with the restore below or first`() {
        gate("access-restore-offered", runtime("new"))
        gate("access-data-missing", runtime("missing", dataMissing = true))
        runtime("back")
        addOwner(tempDir.resolve("back/darcy-vet.db"), 1)
        val back = runtime("back")
        back.access.tellRestored(Restored(LocalDateTime.of(2026, 12, 24, 17, 45), LocalDateTime.of(2026, 12, 25, 9, 0)))
        gate("access-restored", back)
        back.opened().access.lock()
        back.access.tellRestored(
            Restored(LocalDateTime.of(2026, 12, 24, 17, 45), LocalDateTime.of(2026, 12, 25, 9, 0), withItsPassword = true)
        )
        gate("access-restored-locked", back)

        val failed = runtime("failed").opened()
        failed.access.lock()
        failed.access.tellRestoreFailed(UiMessage.RESTORE_FAILED_DATA_BACK)
        gate("access-restore-failed-locked", failed)
        val gone = runtime("gone", dataMissing = true)
        gone.access.tellRestoreFailed(UiMessage.RESTORE_FAILED_DATA_GONE)
        gate("access-restore-failed-missing", gone)
    }

    @Test
    fun `the list in place of a step before the app is open`() {
        makeCopies()
        val page = pages.page(RestoreFrom.FIRST_START)
        renderGallery("access-restore-list", width = 1024, height = 700) { AccessCard("", { null }) { RestoreStep(page) {} } }
    }

    @Test
    fun `the setup step with a folder that holds a clinic's copies`() {
        makeCopies()
        val runtime = runtime("setup")
        runtime.settings.saveClinicName("Klinik Uji")
        runtime.access.run {
            changePassword(PASSWORD)
            changePasswordAgain(PASSWORD)
            makePassword()
            confirmCode()
        }
        Files.move(clinic.usb, tempDir.resolve("stick"))
        val stick = tempDir.resolve("stick/Darcy Vet")
        Files.move(copiesIn(stick).first().path, stick.resolve("darcy-vet-0123456789abcdef-20261220-080000.db"))
        val page = BackupViewModel(runner, FakeFolderPicker(tempDir.resolve("stick")), direct, hasRecords = { false })
        page.choosePlace("x")
        assertTrue(assertNotNull(page.question).canRestore)
        draw("backup-place-restore") { BackupScreen(page) {} }
        assertDialogOpaque("backup-place-restore")
    }

    @Test
    fun `damaged data that opens, and Hari ini afterwards`() {
        runner.atOpeningDamaged()
        val damaged = runtime("damaged", dataDamaged = true).opened()
        assertEquals(AccessStage.DATA_DAMAGED, damaged.access.stage)
        gate("access-data-damaged", damaged)
        damaged.access.continueDamaged()
        renderGallery("today-data-damaged", width = 1024, height = 700) { AppShell(damaged) }

        runner.atReopening {}
        clinic.runAll()
        val restored = runtime("restored").opened()
        val to = Restored(LocalDateTime.of(2026, 12, 23, 17, 45), LocalDateTime.of(2026, 12, 25, 9, 0))
        renderGallery("today-restored", width = 1024, height = 700) {
            // Leaving the page, as each picture does, takes it as read.
            remember { restored.access.tellRestored(to) }
            AppShell(restored)
        }
    }

    private val report by lazy {
        val desktop = Files.createDirectories(tempDir.resolve("desktop"))
        ProblemReport(ErrorLog(tempDir.resolve("logs"), clinic.clock), { desktop }, clinic.clock) { emptyList() }
    }

    /** One for each picture, as what it says is gone once it was seen. */
    @Composable
    private fun help(prepare: HelpViewModel.() -> Unit) = remember { HelpViewModel(report, {}, direct).apply(prepare) }

    @Test
    fun `every failure window at the smallest size, and the damaged one with its list, empty list and question`() {
        fun window(name: String, failure: Startup.Stopped, restore: RestoreViewModel? = null, height: Int = 700, prepare: HelpViewModel.() -> Unit = {}) =
            renderGallery(name, width = 1024, height = height) { StartupFailureScreen(failure, help(prepare), {}, {}, restore) }
        val copy = tempDir.resolve("backups").resolve("darcy-vet-20261224-090000.db")
        window("failure-upgrade", Startup.Failed(copy, DatabaseUpgradeException(copy, IllegalStateException())))
        window("failure-upgrade-no-copy", Startup.Failed(null, DatabaseUpgradeException(null, IllegalStateException())))
        window("failure-other", Startup.Failed(null, IllegalStateException()))
        window("failure-other-report", Startup.Failed(null, IllegalStateException())) { save() }
        window("failure-already-open", Startup.AlreadyOpen)
        window("failure-newer", Startup.NewerData)
        window("failure-damaged-empty", Startup.Damaged(null), pages.page(RestoreFrom.DAMAGED), height = 800)
        makeCopies()
        val list = pages.page(RestoreFrom.DAMAGED)
        window("failure-damaged", Startup.Damaged(null), list)
        window("failure-damaged-whole", Startup.Damaged(null), list, height = 1300)
        val again = pages.page(RestoreFrom.DAMAGED).apply { tellFailed() }
        window("failure-damaged-again", Startup.Damaged(null), again)
        list.choose(list.copies[1])
        window("failure-damaged-question", Startup.Damaged(null), list)
        assertDialogOpaque("failure-damaged-question")
        // Nothing of the question is cut off at the smallest size.
        TestScreen(1024, 700) { StartupFailureScreen(Startup.Damaged(null), HelpViewModel(report), {}, {}, list) }.use { screen ->
            assertTrue(screen.places("Ya, pulihkan / Yes, restore").single().y < 690f)
        }
    }

    @Test
    fun `the second click of a double-click on the damaged window does not answer the question it opened`() {
        makeCopies()
        var restored = 0
        val pages = RestorePages(
            runner.restoreService(clinic.config), runner, picker, direct, clinic.clock, { _, _, _ -> restored++ }, { _, _ -> }
        )
        val list = pages.page(RestoreFrom.DAMAGED)
        TestScreen(1024, 1300) { StartupFailureScreen(Startup.Damaged(null), HelpViewModel(report), {}, {}, list) }.use { screen ->
            screen.click(screen.places(BOTH.label { restoreThis }).first().also { screen.pass(600) })
            val confirm = screen.places("Ya, pulihkan / Yes, restore").single()

            screen.pass(100)
            screen.click(confirm)
            assertEquals(0, restored)
            assertNotNull(list.question)

            screen.pass(600)
            screen.click(confirm)
            assertEquals(1, restored)
        }
    }

    @Test
    fun `failure windows show the Pomeranian without a name`() {
        for (failure in listOf(Startup.AlreadyOpen, Startup.NewerData, Startup.Damaged(null), Startup.Failed(null, IllegalStateException()))) {
            TestScreen(1024, 700) { StartupFailureScreen(failure, HelpViewModel(report), {}, {}) }.use { screen ->
                assertEquals(1, screen.pomeranians().size, failure.toString())
                assertEquals(emptyList(), screen.texts().filter { "Klinik Uji" in it || "Darcy Vet" in it })
            }
        }
    }
}
