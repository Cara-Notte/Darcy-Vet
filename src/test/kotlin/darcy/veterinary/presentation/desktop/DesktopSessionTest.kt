package darcy.veterinary.presentation.desktop

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import darcy.veterinary.application.Attempt
import darcy.veterinary.application.SettableTime
import darcy.veterinary.domain.model.AppAppearance
import darcy.veterinary.domain.model.AppointmentStatus
import darcy.veterinary.domain.model.ClinicDetails
import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.toItem
import darcy.veterinary.infrastructure.backup.addOwner
import darcy.veterinary.infrastructure.backup.allRows
import darcy.veterinary.infrastructure.backup.copiesIn
import darcy.veterinary.infrastructure.backup.execute
import darcy.veterinary.infrastructure.backup.namesIn
import darcy.veterinary.infrastructure.backup.ownersIn
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.infrastructure.database.DatabaseConnectionFactory
import darcy.veterinary.infrastructure.database.addFillerPages
import darcy.veterinary.infrastructure.database.overwriteFillerPages
import darcy.veterinary.presentation.desktop.access.AccessStage
import darcy.veterinary.presentation.desktop.access.AccessViewModel
import darcy.veterinary.presentation.desktop.backup.BackupNotice
import darcy.veterinary.presentation.desktop.backup.FakeFolderPicker
import darcy.veterinary.presentation.desktop.backup.HandRun
import darcy.veterinary.presentation.desktop.backup.RestoreFrom
import darcy.veterinary.presentation.desktop.backup.SILENT_MILLIS
import darcy.veterinary.presentation.desktop.shell.Screen
import darcy.veterinary.presentation.desktop.text.EnglishStrings
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.text.dayAndDate
import darcy.veterinary.presentation.print.FakeReceiptPrinter
import darcy.veterinary.presentation.print.ReceiptPrintable
import darcy.veterinary.presentation.print.ReceiptPrinter
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

private const val OWNER = "Rahmawati Kusumaningrum"
private const val PHONE = "0812-7777-5555"
private const val PET = "Bubblegum"
private const val VET = "drh. Wulandari"

/** The whole window, from the first start on, on a real database file. */
class DesktopSessionTest {
    @TempDir
    lateinit var tempDir: Path

    private val s = IndonesianStrings
    private val clock = SettableTime()

    private fun session(
        folder: String = "clinic",
        reset: Boolean = false,
        printer: ReceiptPrinter = FakeReceiptPrinter(),
        onPc: Executor = Executor { it.run() },
        onPlace: Executor = Executor { it.run() },
        background: (() -> Unit) -> Unit = { it() },
        later: (Long, () -> Unit) -> Unit = { _, _ -> },
        hold: () -> Startup.Stopped? = { null }
    ): DesktopSession {
        val directory = Files.createDirectories(tempDir.resolve(folder))
        return DesktopSession(
            DatabaseConfig(directory.resolve("darcy-vet.db"), directory.resolve("backups")), printer, clock,
            background = background, onUi = { it() }, resetPassword = reset, picker = picker,
            onPc = onPc, onPlace = onPlace, later = later, desktop = { desktop }, openFolder = opened::add, hold = hold
        )
    }

    private val picker = FakeFolderPicker()
    private val desktop by lazy { Files.createDirectories(tempDir.resolve("desktop")) }

    /** The folders shown in Windows. */
    private val opened = mutableListOf<Path>()

    /** Where the copies of [folder] are. */
    private fun copies(folder: String = "clinic") = copiesIn(tempDir.resolve(folder).resolve("backups"))

    private val DesktopSession.runtime: DesktopRuntime get() = assertIs<Startup.Ready>(startup).runtime
    private val DesktopSession.access: AccessViewModel get() = runtime.access

    private fun window(session: DesktopSession) = TestScreen(1200, 760) { SessionWindow(session) }

    private fun AccessViewModel.unlock(password: String) {
        changePassword(password)
        unlock()
    }

    /** The password, after the clinic's name if that is still asked for. */
    private fun AccessViewModel.make(password: String) {
        if (stage == AccessStage.CLINIC_NAME) name()
        changePassword(password)
        changePasswordAgain(password)
        makePassword()
    }

    private fun AccessViewModel.name(name: String = CLINIC) {
        changeName(name)
        saveName()
    }

    /** Through the first start, without the screens. */
    private fun DesktopSession.pastFirstStart(): DesktopSession = apply {
        access.make(PASSWORD)
        access.confirmCode()
        runtime.backup.skipPlace()
        assertEquals(AccessStage.OPEN, stage)
    }

    /** Not as the second click of a double-click, which a page that has just appeared ignores. */
    private fun TestScreen.clickDescribed(description: String) {
        pass(600)
        click(buttonDescribed(description))
    }

    private fun passMinutes(minutes: Long) = clock.advance(Duration.ofMinutes(minutes))

    /** A pet with one visit today, and the visit's ID. */
    private fun DesktopSession.visit(status: AppointmentStatus): String = with(runtime.appRuntime) {
        val pet = patientService.registerPet(ownerService.registerOwner(OWNER, PHONE).id, PET, "CAT")
        val visit = appointmentService.scheduleAppointment(pet.id, LocalDateTime.now(clock), "Bersin")
        medicalRecordService.createRecord(pet.id, "Pilek", "Obat", "", veterinarianName = VET)
        appointmentRepository.save(visit.copy(status = status))
        visit.id
    }

    @Test
    fun `a new clinic and an updated one without a password both begin with the clinic's name`() {
        val new = session()
        assertEquals(AccessStage.CLINIC_NAME, new.stage)
        new.visit(AppointmentStatus.WAITING)

        // Records but no password, as after an update.
        val updated = session()

        assertEquals(AccessStage.CLINIC_NAME, updated.stage)
        window(updated).use { screen ->
            assertTrue(s.clinicNameBody in screen.texts())
            assertFalse(screen.readable().any { PET in it })
            assertTrue(screen.hasFocus(s.clinicNameLabel))
        }
    }

    @Test
    fun `a new clinic types its name first, then the password, and the restore is offered on that first page`() {
        val session = session()
        assertEquals(s.untitledWindow, windowTitle(session))
        window(session).use { screen ->
            assertTrue(screen.texts().containsAll(listOf(s.clinicNameBody, s.restoreOffer, s.restoreFromBackup)))
            assertFalse(s.makePasswordTitle in screen.texts())

            screen.type("   ")
            screen.press(Key.Enter)
            assertTrue(s.message(UiMessage.CLINIC_NAME_EMPTY) in screen.texts())
            assertEquals(AccessStage.CLINIC_NAME, session.stage)

            screen.type("Klinik   Hewan Melati ")
            screen.press(Key.Enter)

            assertEquals(AccessStage.MAKE_PASSWORD, session.stage)
            assertTrue(screen.texts().containsAll(listOf("Klinik Hewan Melati", s.makePasswordTitle)))
            assertFalse(s.restoreFromBackup in screen.texts())
            assertEquals("Klinik Hewan Melati", windowTitle(session))
        }
    }

    @Test
    fun `an updated clinic unlocks and types its name before any record shows, and keeps its other settings`() {
        val old = session().pastFirstStart()
        old.visit(AppointmentStatus.WAITING)
        val repository = old.runtime.appRuntime.settingsRepository
        repository.save(
            repository.load().copy(
                clinic = ClinicDetails(address = "Jalan Mawar 1", phone = "022123"), appearance = AppAppearance.DARK,
                printerName = "Kasir"
            )
        )
        val session = session()
        window(session).use { screen ->
            screen.type(PASSWORD)
            screen.press(Key.Enter)
            assertEquals(AccessStage.CLINIC_NAME, session.stage)
            assertFalse(screen.readable().any { PET in it || OWNER in it })

            screen.type("Klinik Mawar")
            passMinutes(15)
            session.tick()
            screen.settle()
            assertEquals(AccessStage.ENTER_PASSWORD, session.stage)
            screen.type(PASSWORD)
            screen.press(Key.Enter)
            assertEquals("Klinik Mawar", screen.box(s.clinicNameLabel))
            screen.press(Key.Enter)

            assertEquals(AccessStage.OPEN, session.stage)
            assertTrue(screen.texts().any { PET in it })
        }
        val stored = session.runtime.appRuntime.settingsRepository.load()
        assertEquals(ClinicDetails("Klinik Mawar", "Jalan Mawar 1", "022123"), stored.clinic)
        assertEquals(AppAppearance.DARK, stored.appearance)
        assertEquals("Kasir", stored.printerName)
    }

    @Test
    fun `a restored copy without a name is asked too, before the new password`() {
        clinicOnUsb(name = "")
        val session = session()
        window(session).use { screen ->
            screen.click(s.restoreFromBackup)
            screen.click(s.pickBackupFolder)
            screen.clickCopyWithPet()
            screen.click(s.restoreConfirm)

            assertEquals(AccessStage.CLINIC_NAME, session.stage)
            assertTrue(screen.shows("Data sudah dipulihkan"))
            assertEquals(null, session.clinicName)
        }
    }

    @Test
    fun `damaged data of a clinic without a name reaches the damaged page and its restore before the name`() {
        damagedClinic(opens = true, name = "")
        val session = session()
        window(session).use { screen ->
            screen.type(PASSWORD)
            screen.press(Key.Enter)
            assertEquals(AccessStage.DATA_DAMAGED, session.stage)

            screen.click(s.restoreTitle)
            assertTrue(screen.shows(s.copyContents(1, 1)), "${screen.texts()}")
            screen.click(s.back)
            screen.click(s.continueForNow)

            assertEquals(AccessStage.CLINIC_NAME, session.stage)
            assertFalse(screen.shows(PET))
        }
    }

    @Test
    fun `a name that can't be saved doesn't keep an updated clinic from its records`() {
        val old = session().pastFirstStart()
        old.visit(AppointmentStatus.WAITING)
        val repository = old.runtime.appRuntime.settingsRepository
        repository.save(repository.load().let { it.copy(clinic = it.clinic.copy(name = "")) })
        // As on a full disk.
        execute(
            database(),
            "CREATE TRIGGER full BEFORE INSERT ON app_settings WHEN NEW.key = 'clinic_name' " +
                "BEGIN SELECT RAISE(ABORT, 'full'); END"
        )
        val session = session()
        window(session).use { screen ->
            screen.type(PASSWORD)
            screen.press(Key.Enter)
            assertFalse(s.continueForNow in screen.texts())
            screen.type("Klinik Mawar")
            screen.press(Key.Enter)
            assertTrue(screen.texts().containsAll(listOf(s.message(UiMessage.ACCESS_FAILED), s.continueForNow, s.nameContinueHint)))
            assertFalse(screen.shows(PET))

            screen.click(s.continueForNow)

            assertEquals(AccessStage.OPEN, session.stage)
            assertTrue(screen.shows(PET))
            assertFalse(screen.shows("Klinik Mawar"))
            assertEquals(s.untitledWindow, windowTitle(session))
            session.lock()
            screen.settle()
            screen.type(PASSWORD)
            screen.press(Key.Enter)
            assertEquals(AccessStage.OPEN, session.stage)
        }
        assertEquals("", session.runtime.appRuntime.settingsRepository.load().clinic.name)
        val next = session()
        next.access.unlock(PASSWORD)
        assertEquals(AccessStage.CLINIC_NAME, next.stage)
    }

    @Test
    fun `a changed name shows at once in the menu and the window title`() {
        val session = session().pastFirstStart()
        assertEquals(CLINIC, windowTitle(session))
        window(session).use { screen ->
            assertTrue(CLINIC in screen.texts())
            session.runtime.shell.open(Screen.ReceiptSettings())
            screen.settle()
            screen.clickDescribed(s.clinicNameLabel)
            screen.pressCtrl(Key.A)
            screen.type("Klinik Kenanga")
            screen.click(s.save)

            assertTrue("Klinik Kenanga" in screen.texts(), "${screen.texts()}")
            assertFalse(CLINIC in screen.texts())
            assertEquals("Klinik Kenanga", windowTitle(session))
            assertEquals("Klinik Kenanga", session.clinicName)
        }
    }

    @Test
    fun `the lock screen shows the name and nothing else of the clinic`() {
        val session = session().pastFirstStart()
        val repository = session.runtime.appRuntime.settingsRepository
        repository.save(
            repository.load().copy(clinic = ClinicDetails("Klinik \uD83D\uDC36 Melati", "Jalan Mawar 1", "022123"))
        )
        val next = session()
        window(next).use { screen ->
            assertEquals(AccessStage.ENTER_PASSWORD, next.stage)
            assertTrue("Klinik \uD83D\uDC36 Melati" in screen.texts())
            assertFalse(screen.readable().any { "Mawar" in it || "022123" in it || "Darcy" in it })
        }
    }

    @Test
    fun `the first start, worked with the keyboard and the mouse`() {
        val session = session()
        window(session).use { screen ->
            screen.type("Klinik Melati")
            screen.press(Key.Enter)
            screen.type("rahasia")
            screen.press(Key.Tab)
            screen.press(Key.Tab)
            screen.type("rahasja")
            screen.press(Key.Enter)
            assertTrue(s.message(UiMessage.PASSWORDS_DIFFER) in screen.texts())
            screen.press(Key.Backspace)
            screen.press(Key.Backspace)
            screen.type("ia")
            screen.press(Key.Enter)

            assertEquals(AccessStage.SHOW_CODE, session.stage)
            val code = assertNotNull(session.access.code)
            assertTrue(code in screen.texts())
            // The habit of pressing Enter again must not count as having written it down.
            screen.press(Key.Enter)
            assertEquals(AccessStage.SHOW_CODE, session.stage)

            screen.click(s.codeSaved)
            assertEquals(AccessStage.CHOOSE_PLACE, session.stage)
            assertFalse(code in screen.readable())
            // Nor may Enter skip or choose the second place.
            screen.press(Key.Enter)
            assertEquals(AccessStage.CHOOSE_PLACE, session.stage)

            screen.click(s.choosePlaceLater)
            assertEquals(AccessStage.OPEN, session.stage)
            assertTrue(s.newVisit in screen.texts())
            assertFalse(code in screen.readable())
        }
    }

    @Test
    fun `closed after the password and before the code - the next start asks for the password, then shows a new code`() {
        val first = session()
        first.access.make(PASSWORD)
        val firstCode = first.access.code

        val next = session()
        assertEquals(AccessStage.ENTER_PASSWORD, next.stage)
        next.access.unlock(PASSWORD)

        assertEquals(AccessStage.SHOW_CODE, next.stage)
        assertNotEquals(firstCode, assertNotNull(next.access.code))
        next.access.confirmCode()
        assertEquals(AccessStage.CHOOSE_PLACE, next.stage)
        assertEquals(AccessStage.ENTER_PASSWORD, session().stage)
    }

    @Test
    fun `the code stays the same until it is confirmed, and locking makes another one`() {
        val session = session()
        session.access.make(PASSWORD)
        val code = assertNotNull(session.access.code)
        window(session).use { screen ->
            session.access.prepareCode()
            assertEquals(code, session.access.code)

            passMinutes(15)
            session.tick()
            screen.settle()

            assertEquals(AccessStage.ENTER_PASSWORD, session.stage)
            assertFalse(code in screen.readable())
            screen.type(PASSWORD)
            screen.press(Key.Enter)
            assertEquals(AccessStage.SHOW_CODE, session.stage)
            val other = assertNotNull(session.access.code)
            assertNotEquals(code, other)
            assertTrue(other in screen.texts())
            assertEquals(Attempt.Wrong, session.runtime.appRuntime.accessService.tryCode(code))
        }
    }

    @Test
    fun `a half-typed visit is still there after locking and unlocking`() {
        val session = session().pastFirstStart()
        val visit = session.visit(AppointmentStatus.WAITING)
        window(session).use { screen ->
            session.runtime.shell.open(Screen.VisitDetail(visit))
            screen.settle()
            screen.clickDescribed(s.diagnosis)
            screen.type("Radang teling")
            val before = screen.readable()

            passMinutes(15)
            session.tick()
            screen.settle()
            assertFalse(screen.readable().any { "Radang" in it || PET in it })
            // Also what is typed where the page was.
            screen.type("zzz")
            screen.press(Key.Backspace, draw = false)
            screen.press(Key.Backspace, draw = false)
            screen.press(Key.Backspace)
            screen.type(PASSWORD)
            screen.press(Key.Enter)

            assertEquals(AccessStage.OPEN, session.stage)
            assertEquals("Radang teling", screen.box(s.diagnosis))
            assertEquals(before.toSet(), screen.readable().toSet())
            assertTrue(session.runtime.shell.hasUnsavedChanges())
        }
    }

    @Test
    fun `a half-typed new price is still there too, with its question`() {
        val session = session().pastFirstStart()
        val visit = session.visit(AppointmentStatus.AWAITING_PAYMENT)
        window(session).use { screen ->
            session.runtime.shell.open(Screen.VisitDetail(visit))
            screen.settle()
            screen.clickDescribed(s.addOne(s.service(ClinicService.CONSULTATION)))
            screen.click(s.changePrice)
            screen.type("77000")
            val label = s.priceLabel(Currency.IDR)
            assertEquals("77000", screen.box(label))

            session.lock()
            screen.settle()
            assertFalse(s.changePriceBody in screen.readable())
            screen.press(Key.Escape)
            screen.type(PASSWORD)
            screen.press(Key.Enter)

            assertEquals("77000", screen.box(label))
            assertTrue(s.changePriceBody in screen.texts())
        }
    }

    /** One page after another, each with something open that is drawn apart from the page. */
    private fun openings(session: DesktopSession, visit: String, unpaid: String): Map<String, TestScreen.() -> Unit> {
        val shell = session.runtime.shell
        fun TestScreen.go(screen: Screen) {
            shell.stay()
            shell.hasUnsavedChanges = { false }
            shell.openFromMenu(screen)
            settle()
        }
        return mapOf(
            "Hari ini" to { go(Screen.Today) },
            "the calendar" to {
                go(Screen.Today)
                click(s.dayAndDate(LocalDate.now(clock)))
            },
            "the suggested vets" to {
                go(Screen.VisitDetail(visit))
                scrollDown()
                clickDescribed(s.vetLabel)
                press(Key.DirectionDown)
                assertTrue(VET in texts(), "${texts()}")
            },
            "the menu of a text box" to {
                go(Screen.Pets)
                clickDescribed(s.searchLabel)
                type(PET)
                rightClick(buttonDescribed(s.searchLabel))
                assertTrue(s.selectAll in texts())
            },
            "the price box" to {
                go(Screen.VisitDetail(unpaid))
                clickDescribed(s.addOne(s.service(ClinicService.CONSULTATION)))
                click(s.changePrice)
                assertTrue(s.changePriceBody in texts())
            },
            "the unsaved typing question" to {
                go(Screen.VisitDetail(visit))
                shell.hasUnsavedChanges = { true }
                shell.openFromMenu(Screen.Reports)
                settle()
                assertTrue(s.discardTitle in texts())
            },
            "the password question" to {
                go(Screen.Security)
                click(s.changePassword)
                assertTrue(s.currentPasswordLabel in texts())
            }
        )
    }

    @Test
    fun `while locked no text of the page, a dialog or a suggestion is on screen or in what a screen reader gets, and keys do nothing to the page`() {
        // What a clinic without a single record shows while it is locked.
        val empty = session("empty").pastFirstStart()
        val (plainTexts, plainPictures) = window(empty).use { screen ->
            empty.lock()
            screen.settle()
            screen.readable() to screen.pictures()
        }
        assertTrue(CLINIC in plainTexts && s.unlock in plainTexts)
        assertFalse(plainTexts.any { "Darcy Vet" in it })

        val session = session().pastFirstStart()
        val visit = session.visit(AppointmentStatus.WAITING)
        val unpaid = with(session.runtime.appRuntime) {
            val again = appointmentService.scheduleAppointment(
                patientService.listPets().single().id, LocalDateTime.now(clock).plusHours(1), "Kontrol"
            )
            appointmentRepository.save(again.copy(status = AppointmentStatus.AWAITING_PAYMENT))
            again.id
        }
        window(session).use { screen ->
            for ((name, open) in openings(session, visit, unpaid)) {
                screen.open()
                val page = session.runtime.shell.screen
                val asked = session.runtime.shell.pendingLeave
                val before = screen.readable().filter { it != s.cut && it != s.copy && it != s.paste && it != s.selectAll }

                session.lock()
                screen.settle()

                assertEquals(plainTexts, screen.readable(), name)
                assertTrue(plainPictures.containsAll(screen.pictures()), "$name is still drawn")

                // Tab leads around the locked screen only, and nothing under it hears a click.
                repeat(6) {
                    screen.press(Key.Tab)
                    screen.type("q")
                }
                screen.press(Key.Escape)
                for (x in listOf(60f, 130f, 1100f)) for (y in 40..740 step 100) {
                    screen.pass(600)
                    screen.click(Offset(x, y.toFloat()))
                }
                assertEquals(page, session.runtime.shell.screen, name)

                session.access.unlock(PASSWORD)
                screen.settle()
                assertEquals(AccessStage.OPEN, session.stage, name)
                if (!asked && name != "the suggested vets") {
                    val now = screen.readable()
                    assertTrue(now.containsAll(before), "$name: ${before - now.toSet()} did not come back")
                }
                assertFalse(screen.readable().any { "qq" in it }, "$name was typed in")
            }
        }
    }

    @Test
    fun `a waiting unsaved-changes question is dropped when locking, so nobody can throw typing away without the password`() {
        val session = session().pastFirstStart()
        val shell = session.runtime.shell
        window(session).use { screen ->
            shell.openFromMenu(Screen.NewVisit())
            screen.settle()
            shell.hasUnsavedChanges = { true }
            shell.openFromMenu(Screen.Reports)
            screen.settle()
            assertTrue(s.discardTitle in screen.texts())

            passMinutes(15)
            session.tick()
            screen.settle()

            assertFalse(shell.pendingLeave)
            assertFalse(s.discardTitle in screen.readable())
            session.access.unlock(PASSWORD)
            screen.settle()
            assertFalse(s.discardTitle in screen.readable())
            assertEquals(Screen.NewVisit(), shell.screen)
        }
    }

    @Test
    fun `a folder for the copies that is picked after the app has locked gets nothing, also once it is unlocked again`() {
        val session = session().pastFirstStart()
        session.visit(AppointmentStatus.WAITING)
        val usb = Files.createDirectories(tempDir.resolve("theirs"))
        picker.folder = usb
        val page = session.runtime.backupPage
        for (unlocks in listOf(false, true)) {
            picker.meanwhile = {
                assertTrue(session.touched())
                passMinutes(15)
                session.tick()
                assertEquals(AccessStage.ENTER_PASSWORD, session.stage, "The open window keeps the app from locking")
                if (unlocks) session.access.unlock(PASSWORD)
            }

            page.choosePlace("x")

            assertEquals(if (unlocks) 2 else 1, picker.closed, "Locking closes the window")
            assertEquals(null, page.question, "unlocked: $unlocks")
            assertFalse(page.choosing)
            assertEquals(null, page.placeFolder)
            assertEquals(emptyList(), namesIn(usb))
            session.access.unlock(PASSWORD)
        }

        picker.meanwhile = {}
        page.choosePlace("x")
        page.usePlace()
        assertEquals(usb.toString(), page.placeFolder, "The next one counts again")
    }

    @Test
    fun `a file or folder to restore from that is picked after the app has locked is dropped as well`() {
        clinicOnUsb()
        picker.file = copiesIn(tempDir.resolve("usb/Darcy Vet")).first().path
        val session = session().pastFirstStart()
        for (unlocks in listOf(false, true)) {
            picker.meanwhile = {
                session.lock()
                if (unlocks) session.access.unlock(PASSWORD)
            }
            val page = session.restores.page(RestoreFrom.SETTINGS)

            page.pickFile("x")
            session.access.unlock(PASSWORD)
            page.pickFolder("x")

            assertEquals(null, page.question, "unlocked: $unlocks")
            assertEquals(emptyList(), page.copies)
            session.access.unlock(PASSWORD)

            picker.meanwhile = {}
            page.pickFile("x")
            assertNotNull(page.question)
        }
    }

    @Test
    fun `closing while locked with unsaved typing asks, without showing a record`() {
        val session = session().pastFirstStart()
        val visit = session.visit(AppointmentStatus.WAITING)
        var closed = 0
        window(session).use { screen ->
            session.runtime.shell.open(Screen.VisitDetail(visit))
            screen.settle()
            screen.clickDescribed(s.diagnosis)
            screen.type("Radang")
            session.lock()
            screen.settle()

            session.runtime.shell.requestExit { closed++ }
            screen.settle()

            assertEquals(0, closed)
            assertTrue(s.discardTitle in screen.texts())
            assertFalse(screen.readable().any { PET in it || OWNER in it || "Radang" in it })
            screen.click(s.discardStay)
            assertEquals(AccessStage.ENTER_PASSWORD, session.stage)
            assertFalse(s.discardTitle in screen.readable())

            session.runtime.shell.requestExit { closed++ }
            screen.settle()
            screen.click(s.discardConfirm)
            assertEquals(1, closed)
        }
    }

    @Test
    fun `closing asks nothing before the password, and nothing while locked without typing`() {
        var closed = 0
        val session = session()
        session.runtime.shell.requestExit { closed++ }
        session.pastFirstStart()
        window(session).use { screen ->
            session.lock()
            screen.settle()
            session.runtime.shell.requestExit { closed++ }
        }

        assertEquals(2, closed)
    }

    /** A printer that takes its time. */
    private class SlowPrinter : ReceiptPrinter {
        val mayFinish = CountDownLatch(1)
        override fun printers() = listOf("Kasir")
        override fun print(printable: ReceiptPrintable, printerName: String) {
            mayFinish.await(20, TimeUnit.SECONDS)
        }
    }

    @Test
    fun `a print that ends while locked still reports to its bill afterwards`() {
        val printer = SlowPrinter()
        val session = session(printer = printer).pastFirstStart()
        val visit = session.visit(AppointmentStatus.AWAITING_PAYMENT)
        with(session.runtime.appRuntime) {
            settingsRepository.save(
                settingsRepository.load().copy(clinic = ClinicDetails(name = "Klinik"), printerName = "Kasir")
            )
            val bill = visitService.saveBill(visit, listOf(ClinicService.CONSULTATION.toItem()))
            billingService.markAsPaid(bill.id, PaymentMethod.CASH)
            appointmentRepository.save(visitService.get(visit).appointment.copy(status = AppointmentStatus.COMPLETED))
        }
        window(session).use { screen ->
            session.runtime.shell.open(Screen.VisitDetail(visit))
            screen.settle()
            screen.click(s.printReceipt)
            assertTrue(s.sendingToPrinter in screen.texts())

            session.lock()
            screen.settle()
            printer.mayFinish.countDown()
            val deadline = System.nanoTime() + 10_000_000_000
            while (session.runtime.printing.busy && System.nanoTime() < deadline) Thread.sleep(10)
            screen.settle()
            assertFalse(s.message(UiMessage.SENT_TO_PRINTER) in screen.readable())

            session.access.unlock(PASSWORD)
            screen.settle()
            assertTrue(s.message(UiMessage.SENT_TO_PRINTER) in screen.texts())
        }
    }

    @Test
    fun `starting with --reset-password keeps every record and asks for a new password`() {
        val before = session().pastFirstStart()
        before.visit(AppointmentStatus.WAITING)
        before.runtime.appRuntime.accessService.lockMinutes = 30
        assertFalse(asksToResetPassword(emptyArray()))
        assertFalse(asksToResetPassword(arrayOf("reset-password")))

        val reset = session(reset = asksToResetPassword(arrayOf("--reset-password")))

        assertEquals(AccessStage.MAKE_PASSWORD, reset.stage)
        with(reset.runtime.appRuntime) {
            assertEquals(listOf(PET), patientService.listPets().map { it.name })
            assertEquals(1, appointmentService.listAppointments().size)
            assertEquals(1, medicalRecordService.listRecords().size)
            assertEquals(30, accessService.lockMinutes)
        }
        reset.access.make("kata sandi baru")
        assertEquals(AccessStage.SHOW_CODE, reset.stage)
        reset.access.confirmCode()

        val next = session()
        next.access.unlock(PASSWORD)
        assertEquals(AccessStage.ENTER_PASSWORD, next.stage)
        next.access.unlock("kata sandi baru")
        assertEquals(AccessStage.OPEN, next.stage)
    }

    @Test
    fun `it locks after the chosen time without use, and not while it is used`() {
        val session = session().pastFirstStart()
        window(session).use { screen ->
            repeat(4) {
                passMinutes(14)
                session.tick()
                assertTrue(session.touched())
            }
            assertEquals(AccessStage.OPEN, session.stage)

            session.runtime.appRuntime.accessService.lockMinutes = 5
            passMinutes(5)
            session.tick()
            assertEquals(AccessStage.ENTER_PASSWORD, session.stage)

            // Unlocking starts the time anew, also a long while later.
            screen.settle()
            passMinutes(600)
            assertTrue(session.touched())
            session.access.unlock(PASSWORD)
            screen.settle()
            assertTrue(session.touched())
            session.tick()
            assertEquals(AccessStage.OPEN, session.stage)
        }
    }

    @Test
    fun `what wakes an app that was left too long locks it and does nothing to the page`() {
        val session = session().pastFirstStart()
        window(session).use { screen ->
            passMinutes(15)

            assertFalse(session.touched(), "the movement itself")
            assertEquals(AccessStage.ENTER_PASSWORD, session.stage)
            assertFalse(session.touched(), "a click before the page is hidden")
            screen.settle()
            assertTrue(session.touched(), "typing the password")
        }
    }

    @Test
    fun `what comes between locking and the next picture is dropped as well`() {
        val session = session().pastFirstStart()
        window(session).use { screen ->
            passMinutes(15)
            session.tick()

            assertFalse(session.touched())
            screen.settle()
            assertTrue(session.touched())
        }
    }

    @Test
    fun `without a password nothing locks, and the time starts when there is one`() {
        val session = session()
        passMinutes(60)
        assertTrue(session.touched())
        passMinutes(60)
        session.tick()
        session.lock()
        assertEquals(AccessStage.CLINIC_NAME, session.stage)

        session.access.make(PASSWORD)

        assertTrue(session.touched())
        session.tick()
        assertEquals(AccessStage.SHOW_CODE, session.stage)
    }

    @Test
    fun `Kunci sekarang locks at once, also with unsaved typing`() {
        val session = session().pastFirstStart()
        window(session).use { screen ->
            session.runtime.shell.hasUnsavedChanges = { true }
            screen.click(s.lockNow)

            assertEquals(AccessStage.ENTER_PASSWORD, session.stage)
            assertFalse(s.discardTitle in screen.readable())
            assertTrue(screen.hasFocus(s.passwordLabel))
        }
    }

    @Test
    fun `starting again reads the data anew, and asks for the password unless it was just given`() {
        val session = session().pastFirstStart()
        window(session).use { screen ->
            val old = session.runtime
            old.shell.openFromMenu(Screen.Reports)
            screen.settle()

            session.restart(unlocked = true)
            screen.settle()
            assertNotEquals(old, session.runtime)
            assertEquals(AccessStage.OPEN, session.stage)
            assertEquals(Screen.Today, session.runtime.shell.screen)
            assertTrue(s.newVisit in screen.texts())
            assertTrue(session.touched())

            session.restart(unlocked = false)
            screen.settle()
            assertEquals(AccessStage.ENTER_PASSWORD, session.stage)
            assertFalse(s.newVisit in screen.readable())
        }
    }

    @Test
    fun `data that can't be opened stops the session, and nothing it is told matters`() {
        Files.createDirectories(tempDir.resolve("clinic"))
        Files.writeString(tempDir.resolve("clinic").resolve("darcy-vet.db"), "this is not a database, only text".repeat(9))

        val session = session()

        assertIs<Startup.Damaged>(session.startup)
        assertTrue(session.touched())
        session.tick()
        session.lock()
        window(session).use { assertTrue(s.startupDamagedTitle in it.texts()) }
    }

    @Test
    fun `CHOOSE_PLACE comes after the code, and Nanti saja opens Hari ini`() {
        val session = session()
        session.access.make(PASSWORD)
        session.access.confirmCode()
        assertEquals(AccessStage.CHOOSE_PLACE, session.stage)
        window(session).use { screen ->
            assertTrue(s.choosePlaceTitle in screen.texts())
            assertFalse(s.newVisit in screen.texts())

            screen.click(s.choosePlaceLater)

            assertEquals(AccessStage.OPEN, session.stage)
            assertTrue(s.newVisit in screen.texts())
        }
        // Asked only once.
        val next = session()
        next.access.unlock(PASSWORD)
        assertEquals(AccessStage.OPEN, next.stage)
    }

    @Test
    fun `a folder chosen at the first start gets a copy, and opens Hari ini`() {
        picker.folder = Files.createDirectories(tempDir.resolve("usb"))
        val session = session()
        session.access.make(PASSWORD)
        session.access.confirmCode()
        window(session).use { screen ->
            screen.click(s.choosePlace)
            assertEquals(listOf(s.choosePlace), picker.titles)
            assertTrue(s.placeSameDrive in screen.texts())

            screen.click(s.dropPlace)
            assertEquals(AccessStage.CHOOSE_PLACE, session.stage)
            screen.click(s.choosePlace)
            screen.click(s.usePlace)

            assertEquals(AccessStage.OPEN, session.stage)
            assertEquals(1, copiesIn(tempDir.resolve("usb/Darcy Vet")).size)
        }
    }

    @Test
    fun `a damaged local-state file asks for the place once more, and Hari ini opens normally afterwards`() {
        session().pastFirstStart().close {}
        Files.writeString(tempDir.resolve("clinic/local-state.json"), "{\"place\": \"G:/Cad")

        val session = session()
        session.access.unlock(PASSWORD)
        assertEquals(AccessStage.CHOOSE_PLACE, session.stage)
        window(session).use { screen ->
            screen.click(s.choosePlaceLater)
            assertEquals(AccessStage.OPEN, session.stage)
            assertTrue(s.newVisit in screen.texts())
            assertEquals(null, session.runtime.backup.notice)

            // While the app is open, nothing covers the page over it.
            Files.writeString(tempDir.resolve("clinic/local-state.json"), "")
            clock.advance(Duration.ofDays(1))
            session.touched()
            session.access.unlock(PASSWORD)
            screen.settle()
            assertEquals(AccessStage.OPEN, session.stage)
        }

        Files.writeString(tempDir.resolve("clinic/local-state.json"), "{}")
        session().run {
            access.unlock(PASSWORD)
            runtime.backup.skipPlace()
        }
        assertEquals(AccessStage.OPEN, session().run { access.unlock(PASSWORD); stage })
    }

    @Test
    fun `a new clinic has a copy before its first page, and an old one a copy from before the day's work`() {
        val new = session()
        assertEquals(1, copies().size)
        new.pastFirstStart().close {}

        clock.advance(Duration.ofDays(1))
        val before = copies().size
        val session = session()
        assertEquals(before + 1, copies().size)
        session.visit(AppointmentStatus.WAITING)
        assertEquals(emptyList(), ownersIn(copies().first().path))
    }

    @Test
    fun `opening goes on when no copy can be made, and Hari ini says so`() {
        session().pastFirstStart().close {}
        tempDir.resolve("clinic/backups").toFile().deleteRecursively()
        Files.writeString(tempDir.resolve("clinic/backups"), "not a folder")

        val session = session()
        session.access.unlock(PASSWORD)

        assertEquals(BackupNotice.PC_FAILED, session.runtime.backup.notice)
        window(session).use { screen ->
            assertTrue(s.backupNotice(BackupNotice.PC_FAILED) in screen.texts())
            screen.click(s.seeBackup)
            assertEquals(Screen.Backup, session.runtime.shell.screen)
            assertTrue(s.backupPcFailed in screen.texts())
            screen.click(s.back)
            assertEquals(Screen.Settings, session.runtime.shell.screen)
        }
    }

    @Test
    fun `the first use of a new day copies, also while the app is locked`() {
        val session = session().pastFirstStart()
        window(session).use { screen ->
            session.touched()
            val before = copies().size
            clock.advance(Duration.ofDays(1))
            session.tick()
            assertEquals(before, copies().size, "Nobody was there yet")
            screen.settle()

            session.touched()
            session.touched()

            assertEquals(before + 1, copies().size)
            assertEquals(AccessStage.ENTER_PASSWORD, session.stage)
        }
    }

    @Test
    fun `closing shows Menyimpan cadangan and takes no more input, then closes once`() {
        val onPc = HandRun()
        val session = session(onPc = onPc).pastFirstStart()
        session.visit(AppointmentStatus.WAITING)
        var closed = 0
        window(session).use { screen ->
            assertTrue(screen.readable().any { PET in it })

            session.close { closed++ }
            session.close { closed++ }
            screen.settle()

            assertEquals(0, closed)
            assertTrue(s.savingBackup in screen.texts())
            assertFalse(screen.readable().any { PET in it || it == s.newVisit })
            assertFalse(session.touched())
            assertEquals(1, onPc.size)

            onPc.all()
            assertEquals(1, closed)
            assertEquals(1, ownersIn(copies().first().path).size)
        }
    }

    @Test
    fun `closing with unsaved typing asks before anything is copied, and staying goes on as before`() {
        val session = session().pastFirstStart()
        session.visit(AppointmentStatus.WAITING)
        val before = copies().size
        var closed = 0
        window(session).use { screen ->
            session.runtime.shell.open(Screen.NewVisit())
            screen.settle()
            session.runtime.shell.hasUnsavedChanges = { true }

            session.close { closed++ }
            screen.settle()
            assertTrue(s.discardTitle in screen.texts())
            assertFalse(session.closing)
            assertEquals(before, copies().size)
            screen.click(s.discardStay)
            assertTrue(session.touched())

            session.close { closed++ }
            screen.settle()
            screen.click(s.discardConfirm)
            assertEquals(1, closed)
        }
    }

    @Test
    fun `closing while locked shows no record while it copies`() {
        val onPc = HandRun()
        val session = session(onPc = onPc).pastFirstStart()
        session.visit(AppointmentStatus.WAITING)
        window(session).use { screen ->
            session.lock()
            screen.settle()

            session.close {}
            screen.settle()

            assertEquals(setOf(s.savingBackup, s.closesByItself), screen.readable().toSet())
        }
    }

    @Test
    fun `closing again right after opening, or a window that says why the app can't start, closes at once`() {
        session().pastFirstStart().close {}
        var closed = 0
        val none = HandRun()
        session(onPc = none).close { closed++ }
        assertEquals(1, closed)

        Files.write(tempDir.resolve("clinic/darcy-vet.db"), ByteArray(4000) { 7 })
        val before = copies().size
        val stopped = session(onPc = none)
        assertIs<Startup.Stopped>(stopped.startup)
        stopped.close { closed++ }

        assertEquals(2, closed)
        assertEquals(before, copies().size)
        assertEquals(0, none.size)
    }

    @Test
    fun `opening the data anew copies it as well`() {
        val session = session().pastFirstStart()
        clock.advance(Duration.ofSeconds(5))
        addOwner(tempDir.resolve("clinic/darcy-vet.db"), 1)

        session.restart(unlocked = true)

        assertEquals(listOf("OWN-1"), ownersIn(copies().first().path))
        assertEquals(AccessStage.OPEN, session.stage)
    }

    @Test
    fun `a folder that failed after Nanti saja is told on the page, once`() {
        picker.folder = Files.writeString(tempDir.resolve("not-a-folder"), "x")
        val held = mutableListOf<() -> Unit>()
        var holding = false
        val directory = Files.createDirectories(tempDir.resolve("clinic"))
        val session = DesktopSession(
            DatabaseConfig(directory.resolve("darcy-vet.db"), directory.resolve("backups")), FakeReceiptPrinter(), clock,
            background = { if (holding) held += it else it() }, onUi = { it() }, picker = picker,
            onPc = Executor { it.run() }, onPlace = Executor { it.run() }
        )
        session.access.make(PASSWORD)
        session.access.confirmCode()
        val text = s.message(UiMessage.PLACE_UNUSABLE)
        window(session).use { screen ->
            screen.click(s.choosePlace)
            holding = true
            screen.click(s.usePlace)
            assertTrue(s.tryingPlace in screen.texts())
            screen.click(s.choosePlaceLater)
            held.single()()
            screen.settle()

            session.runtime.shell.open(Screen.Backup)
            screen.settle()
            assertTrue(text in screen.texts())
            session.runtime.shell.back()
            screen.settle()
            session.runtime.shell.open(Screen.Backup)
            screen.settle()
            assertFalse(text in screen.texts())
        }
    }

    @Test
    fun `Bantuan saves the report without holding up the window, shows where it is, and forgets that on leaving`() {
        val held = mutableListOf<() -> Unit>()
        var holding = false
        val session = session(background = { if (holding) held += it else it() }).pastFirstStart()
        window(session).use { screen ->
            session.runtime.shell.open(Screen.Help)
            screen.settle()
            holding = true
            screen.click(s.saveReport)
            assertTrue(s.savingReport in screen.texts())
            session.help.save()
            held.single()()
            screen.settle()

            val name = namesIn(desktop).single()
            assertTrue(screen.places(name).single().y < 740, "Not below the edge of the window")
            assertTrue(screen.places(s.openFolder).single().y < 740)
            holding = false
            screen.click(s.openFolder)
            assertEquals(listOf(desktop), opened)

            session.runtime.shell.openFromMenu(Screen.Reports)
            screen.settle()
            session.runtime.shell.openFromMenu(Screen.Help)
            screen.settle()
            assertFalse(name in screen.texts())
        }
    }

    // Bringing a copy back.

    private fun database(folder: String = "clinic"): Path = tempDir.resolve(folder).resolve("darcy-vet.db")

    /** The rows of the clinic's records, without its settings. */
    private fun records(database: Path) = allRows(database).filterKeys { it != "app_settings" }

    /** A clinic on another PC, with a pet and a visit, whose copies are on the USB drive. Gives its records. */
    private fun clinicOnUsb(name: String = CLINIC): Map<String, List<String>> {
        val usb = Files.createDirectories(tempDir.resolve("usb"))
        val old = session("old").pastFirstStart()
        old.visit(AppointmentStatus.WAITING)
        val repository = old.runtime.appRuntime.settingsRepository
        repository.save(repository.load().let { it.copy(clinic = it.clinic.copy(name = name)) })
        picker.folder = usb
        old.runtime.backupPage.choosePlace("x")
        old.runtime.backupPage.usePlace()
        clock.advance(Duration.ofMinutes(1))
        old.close {}
        assertTrue(ownersIn(copiesIn(usb.resolve("Darcy Vet")).first().path).isNotEmpty())
        clock.advance(Duration.ofDays(1))
        return records(database("old"))
    }

    /** Clicks "Pulihkan" beside the first copy that has a pet in it, whatever language it is in. */
    private fun TestScreen.clickCopyWithPet(button: String = s.restoreThis) {
        pass(600)
        val line = texts().first { "1 pemilik, 1 hewan" in it }
        val y = places(line).first().y
        click(places(button).minBy { kotlin.math.abs(it.y - y) })
    }

    private fun TestScreen.shows(text: String) = texts().any { text in it }

    @Test
    fun `on an empty data folder, a copy from the second place brings back every record, then MAKE_PASSWORD follows even if the copy has a password`() {
        val before = clinicOnUsb()
        val session = session()
        window(session).use { screen ->
            assertTrue(s.clinicNameBody in screen.texts())
            screen.click(s.restoreFromBackup)
            screen.click(s.pickBackupFolder)
            screen.clickCopyWithPet()
            assertTrue(screen.shows("Setelah itu Anda membuat kata sandi baru."))
            assertEquals(AccessStage.CLINIC_NAME, session.stage)

            screen.click(s.restoreConfirm)

            assertEquals(before, records(database()))
            assertEquals(AccessStage.MAKE_PASSWORD, session.stage)
            assertEquals(CLINIC, session.clinicName, "a copy with a name brings its own")
            assertTrue(screen.shows("Data sudah dipulihkan"))
            assertFalse(s.restoreFromBackup in screen.texts(), "There are records now")

            // The three steps, as for a new clinic.
            session.access.make("kata sandi baru")
            assertEquals(AccessStage.SHOW_CODE, session.stage)
            session.access.confirmCode()
            assertEquals(AccessStage.CHOOSE_PLACE, session.stage)
            screen.settle()
            screen.click(s.choosePlaceLater)
            assertTrue(screen.texts().any { PET in it })
        }
        val next = session()
        next.access.unlock(PASSWORD)
        assertEquals(AccessStage.ENTER_PASSWORD, next.stage)
    }

    @Test
    fun `on a new PC the app's own empty copy isn't listed, so the page says what to do, and Pilih file lain still takes one`() {
        val session = session()
        assertEquals(1, copies().size, "The app has copied itself")
        window(session).use { screen ->
            screen.click(s.restoreFromBackup)
            assertTrue(screen.texts().containsAll(listOf(s.noCopiesHere, s.noCopiesNext(canPickFolder = true))))
            assertFalse(s.restoreThis in screen.texts())

            picker.file = copies().single().path
            screen.click(s.pickOtherFile)
            assertTrue(screen.texts().containsAll(listOf(s.restoreQuestion, s.copyContents(0, 0))))
        }
    }

    @Test
    fun `a missing data file with only empty copies is a new clinic, not one whose data is missing`() {
        session()
        Files.delete(database())
        clock.advance(Duration.ofMinutes(1))

        repeat(2) {
            window(session()).use { screen ->
                assertFalse(s.dataMissingTitle in screen.texts())
                assertTrue(s.clinicNameBody in screen.texts())
            }
        }
    }

    @Test
    fun `with data that can't be read, empty copies are listed as well`() {
        damagedClinic(opens = false)
        assertTrue(ownersIn(copies().last().path).isEmpty())

        window(session()).use { screen -> assertTrue(screen.shows(s.copyContents(0, 0))) }
    }

    @Test
    fun `after bringing back another clinic's copy, the data from before is in the list, as the app said`() {
        clinicOnUsb()
        val session = session().pastFirstStart()
        repeat(2) { session.runtime.appRuntime.ownerService.registerOwner("New $it", "0899000$it") }
        picker.file = copiesIn(tempDir.resolve("usb/Darcy Vet")).first().path
        window(session).use { screen ->
            screen.openRestore(session)
            screen.click(s.pickOtherFile)
            screen.type(PASSWORD)
            screen.press(Key.Enter)
            assertTrue(screen.shows("tetapi disimpan sebagai cadangan"))
            screen.click(s.restoreConfirm)
            assertEquals(1, session.runtime.appRuntime.ownerService.listOwners().size)

            screen.openRestore(session)
            assertTrue(s.copyContents(2, 0) in screen.texts(), "${screen.texts()}")
        }
    }

    @Test
    fun `the restore is offered at first start only while there are no owners and pets`() {
        val new = session()
        window(new).use { assertTrue(s.restoreFromBackup in it.texts()) }
        new.visit(AppointmentStatus.WAITING)

        window(session()).use { screen ->
            assertTrue(s.clinicNameBody in screen.texts())
            assertFalse(s.restoreFromBackup in screen.texts())
        }
    }

    @Test
    fun `a missing data file with copies on the PC says so and puts the restore first`() {
        val old = session().pastFirstStart()
        old.visit(AppointmentStatus.WAITING)
        clock.advance(Duration.ofMinutes(1))
        old.close {}
        val before = records(database())
        Files.delete(database())

        // Also at the next start, when there is an empty data file already.
        session()
        val session = session()
        window(session).use { screen ->
            assertTrue(s.dataMissingTitle in screen.texts())
            assertFalse(s.clinicNameBody in screen.texts())
            screen.click(s.startEmpty)
            assertTrue(s.clinicNameBody in screen.texts() && s.restoreFromBackup in screen.texts())
        }
        window(session).use { screen ->
            screen.click(s.restoreFromBackup)
            screen.clickCopyWithPet()
            screen.click(s.restoreConfirm)

            assertEquals(before, records(database()))
            session.access.make(PASSWORD)
            session.access.confirmCode()
            assertEquals(AccessStage.CHOOSE_PLACE, session.stage, "It was only skipped before")
        }
    }

    @Test
    fun `a second place that was picked on this PC isn't asked for again after a restore`() {
        val old = session().pastFirstStart()
        old.visit(AppointmentStatus.WAITING)
        picker.folder = Files.createDirectories(tempDir.resolve("usb"))
        old.runtime.backupPage.choosePlace("x")
        old.runtime.backupPage.usePlace()
        clock.advance(Duration.ofMinutes(1))
        old.close {}
        Files.delete(database())

        val session = session()
        window(session).use { screen ->
            screen.click(s.restoreFromBackup)
            screen.clickCopyWithPet()
            screen.click(s.restoreConfirm)
        }
        session.access.make(PASSWORD)
        session.access.confirmCode()

        assertEquals(AccessStage.OPEN, session.stage)
    }

    /** From Hari ini to the list of copies. */
    private fun TestScreen.openRestore(session: DesktopSession) {
        session.runtime.shell.openFromMenu(Screen.Settings)
        session.runtime.shell.open(Screen.Backup)
        settle()
        click(s.restoreTitle)
        assertEquals(Screen.Restore(), session.runtime.shell.screen)
    }

    @Test
    fun `from Pengaturan, today's password still works afterwards and Hari ini shows the restored day`() {
        val session = session().pastFirstStart()
        session.visit(AppointmentStatus.WAITING)
        clock.advance(Duration.ofMinutes(1))
        session.runtime.backup.now()
        session.runtime.appRuntime.accessService.setPassword("kata sandi baru")
        session.runtime.appRuntime.accessService.lockMinutes = 60
        val pet = session.runtime.appRuntime.patientService.listPets().single()
        session.runtime.appRuntime.ownerService.registerOwner("Someone Later", "0899")
        clock.advance(Duration.ofMinutes(1))
        window(session).use { screen ->
            screen.openRestore(session)
            screen.clickCopyWithPet()
            assertTrue(s.restorePasswordTitle in screen.texts())
            screen.type("kata sandi baru")
            screen.press(Key.Enter)
            assertTrue(screen.shows("tetapi disimpan sebagai cadangan"))
            screen.click(s.restoreConfirm)

            assertEquals(AccessStage.OPEN, session.stage)
            assertEquals(Screen.Today, session.runtime.shell.screen)
            assertTrue(screen.shows(pet.name))
            assertTrue(screen.shows("Data sudah dipulihkan, seperti hari ini"))
            assertEquals(1, session.runtime.appRuntime.ownerService.listOwners().size)
            assertEquals(60, session.runtime.appRuntime.accessService.lockMinutes)
            assertTrue(session.touched())
            session.lock()
            screen.settle()
            assertFalse(s.restoreUsesOldPassword in screen.texts(), "The password is still today's")
            session.access.unlock("kata sandi baru")
            screen.settle()

            // Told once.
            session.runtime.shell.openFromMenu(Screen.Reports)
            screen.settle()
            session.runtime.shell.openFromMenu(Screen.Today)
            screen.settle()
            assertFalse(screen.shows("Data sudah dipulihkan"))
        }
        // What was there before is among the copies, and the restored data was copied after it.
        assertEquals(listOf(1, 2), copies().take(2).map { ownersIn(it.path).size })
        val next = session()
        next.access.unlock(PASSWORD)
        assertEquals(AccessStage.ENTER_PASSWORD, next.stage)
        next.access.unlock("kata sandi baru")
        assertEquals(AccessStage.OPEN, next.stage)
    }

    /** A clinic with a visit and a copy of it, whose data file is damaged since. With [opens], the app can still open it. */
    private fun damagedClinic(opens: Boolean, name: String = CLINIC) {
        val first = session().pastFirstStart()
        first.visit(AppointmentStatus.WAITING)
        val repository = first.runtime.appRuntime.settingsRepository
        repository.save(repository.load().let { it.copy(clinic = it.clinic.copy(name = name)) })
        addFillerPages(database())
        clock.advance(Duration.ofMinutes(1))
        first.close {}
        if (opens) overwriteFillerPages(database()) else Files.write(database(), ByteArray(4000) { 7 })
        clock.advance(Duration.ofDays(1))
    }

    @Test
    fun `damaged but opening - after the password the page offers Pulihkan data and Lanjutkan dulu, and Hari ini keeps the warning`() {
        damagedClinic(opens = true)
        val before = copies().size
        val session = session()
        assertTrue(assertIs<Startup.Ready>(session.startup).dataDamaged)
        assertEquals(before, copies().size, "Damaged data isn't copied")
        val notice = s.backupNotice(BackupNotice.DATA_DAMAGED)
        window(session).use { screen ->
            assertEquals(AccessStage.ENTER_PASSWORD, session.stage)
            screen.type(PASSWORD)
            screen.press(Key.Enter)
            assertEquals(AccessStage.DATA_DAMAGED, session.stage)
            assertTrue(screen.texts().containsAll(listOf(s.dataDamagedTitle, s.restoreTitle, s.continueForNow)))
            assertFalse(screen.shows(PET))
            screen.click(s.saveReport)
            assertEquals(1, namesIn(desktop).size)
            assertTrue(screen.texts().containsAll(listOf(s.reportSaved, namesIn(desktop).single())))
            screen.click(s.openFolder)
            assertEquals(listOf(desktop), opened)

            screen.click(s.continueForNow)
            assertEquals(AccessStage.OPEN, session.stage)
            assertTrue(notice in screen.texts())
            session.lock()
            session.access.unlock(PASSWORD)
            assertEquals(AccessStage.OPEN, session.stage, "Once for each start")
            screen.settle()

            screen.click(s.restoreTitle)
            assertEquals(Screen.Restore(), session.runtime.shell.screen)
            screen.clickCopyWithPet()
            screen.type(PASSWORD)
            screen.press(Key.Enter)
            assertTrue(screen.shows("File data yang lama tetap disimpan"))
            screen.click(s.restoreConfirm)

            assertEquals(AccessStage.OPEN, session.stage)
            assertTrue(screen.shows(PET))
            assertFalse(notice in screen.texts())
        }
        assertEquals(1, namesIn(tempDir.resolve("clinic")).count { it.startsWith("darcy-vet-damaged-") })
        assertEquals(before + 1, copies().size)
    }

    @Test
    fun `the page about damaged data restores without asking for the password again, and keeps it`() {
        damagedClinic(opens = true)
        val session = session()
        window(session).use { screen ->
            session.access.unlock(PASSWORD)
            screen.settle()
            screen.click(s.restoreTitle)
            screen.clickCopyWithPet()
            screen.click(s.restoreConfirm)

            assertEquals(AccessStage.OPEN, session.stage)
            assertTrue(screen.shows(PET))
        }
        assertEquals(AccessStage.OPEN, session().run { access.unlock(PASSWORD); stage })
    }

    @Test
    fun `damaged and not opening - the restore works from the failure window, then asks for the copy's password`() {
        damagedClinic(opens = false)
        val session = session()
        assertIs<Startup.Damaged>(session.startup)
        window(session).use { screen ->
            val texts = screen.texts()
            assertTrue(texts.indexOf(s.startupDamagedTitle) in 0 until texts.indexOf(EnglishStrings.startupDamagedTitle))
            assertTrue(
                texts.containsAll(
                    listOf("Coba lagi / Try again", "Pilih folder cadangan / Choose backup folder", "Pilih file lain / Choose another file")
                )
            )
            screen.clickCopyWithPet("Pulihkan / Restore")
            assertTrue(screen.shows(s.restoreUsesOldPassword) && screen.shows(EnglishStrings.restoreUsesOldPassword))
            screen.click("Ya, pulihkan / Yes, restore")

            assertEquals(AccessStage.ENTER_PASSWORD, session.stage)
            assertTrue(s.restoreUsesOldPassword in screen.texts())
            assertFalse(screen.shows(PET))
            screen.type(PASSWORD)
            screen.press(Key.Enter)
            assertEquals(AccessStage.OPEN, session.stage)
            assertTrue(screen.shows(PET))
            assertFalse(s.restoreUsesOldPassword in screen.texts())
            session.lock()
            screen.settle()
            assertFalse(s.restoreUsesOldPassword in screen.texts(), "It was typed, so it is known")
        }
        assertEquals(1, namesIn(tempDir.resolve("clinic")).count { it.startsWith("darcy-vet-damaged-") })
    }

    @Test
    fun `closed before the restore of data that couldn't be opened has ended - the next start still says which password applies`() {
        damagedClinic(opens = false)
        val onPc = HandRun()
        val first = session(onPc = onPc)
        window(first).use { screen ->
            screen.clickCopyWithPet("Pulihkan / Restore")
            screen.click("Ya, pulihkan / Yes, restore")
            first.close {}
            onPc.all()
        }

        repeat(2) {
            window(session()).use { screen ->
                assertTrue(s.restoreUsesOldPassword in screen.texts())
                assertTrue(screen.shows("Data sudah dipulihkan, seperti kemarin"))
            }
        }
        session().access.unlock(PASSWORD)
        window(session()).use { assertFalse(s.restoreUsesOldPassword in it.texts()) }
    }

    @Test
    fun `when this PC's password can't be read, the app says that the copy's applies until it is typed or changed`() {
        damagedClinic(opens = true)
        val session = session()
        window(session).use { screen ->
            session.access.unlock(PASSWORD)
            screen.settle()
            screen.click(s.restoreTitle)
            screen.clickCopyWithPet()
            // It gets worse meanwhile.
            Files.write(database(), ByteArray(4000) { 7 })
            screen.click(s.restoreConfirm)

            assertEquals(AccessStage.OPEN, session.stage)
            assertTrue(s.restoreUsesOldPassword in screen.texts())
            session.runtime.shell.openFromMenu(Screen.Reports)
            screen.settle()
            session.lock()
            screen.settle()
            assertTrue(s.restoreUsesOldPassword in screen.texts(), "Also after Hari ini was left")
            session.access.unlock(PASSWORD)
            session.lock()
            screen.settle()
            assertFalse(s.restoreUsesOldPassword in screen.texts())
        }
    }

    @Test
    fun `other failures offer Coba lagi and no restore, and Coba lagi opens the app once the cause is gone`() {
        val first = session().pastFirstStart()
        first.visit(AppointmentStatus.WAITING)
        first.close {}
        val tryAgain = "Coba lagi / Try again"
        val saveReport = "Simpan laporan masalah / Save problem report"
        DatabaseConnectionFactory(DatabaseConfig(database(), tempDir.resolve("clinic/backups"))).openConnection().use { other ->
            other.createStatement().use { it.execute("BEGIN EXCLUSIVE") }
            val session = session()
            assertIs<Startup.Failed>(session.startup)
            window(session).use { screen ->
                assertFalse(screen.shows(s.restoreThis) || screen.shows(s.pickBackupFolder))
                assertTrue(saveReport in screen.texts())
                screen.click(tryAgain)
                assertIs<Startup.Failed>(session.startup)

                other.createStatement().use { it.execute("ROLLBACK") }
                screen.click(tryAgain)
                assertEquals(AccessStage.ENTER_PASSWORD, session.stage)
                assertTrue(s.unlock in screen.texts())
            }
        }
        execute(database(), "INSERT INTO schema_migrations VALUES (999, 'later', '2026-12-25T00:00:00Z')")
        val newer = session()
        window(newer).use { screen ->
            assertEquals(Startup.NewerData, newer.startup)
            assertTrue(saveReport in screen.texts())
            assertFalse(screen.shows(s.restoreThis) || screen.shows(s.pickBackupFolder))
            execute(database(), "DELETE FROM schema_migrations WHERE version = 999")
            screen.click(tryAgain)
            assertEquals(AccessStage.ENTER_PASSWORD, newer.stage)
        }
    }

    @Test
    fun `Coba lagi doesn't hold up the window`() {
        damagedClinic(opens = false)
        val held = mutableListOf<() -> Unit>()
        val session = session(background = { held += it })
        window(session).use { screen ->
            screen.click("Coba lagi / Try again")

            assertEquals(Waiting.OPENING, session.waiting)
            assertTrue(screen.texts().containsAll(listOf(s.openingData, EnglishStrings.openingData)))
            assertFalse(s.startupDamagedTitle in screen.readable())
            assertFalse(session.touched())
            session.retry()
            held.last()()
            screen.settle()
            assertEquals(null, session.waiting)
            assertTrue(s.startupDamagedTitle in screen.readable())
        }
    }

    @Test
    fun `a window that is open already offers only closing, and touches nothing`() {
        var closed = 0
        val session = session(hold = { Startup.AlreadyOpen })

        TestScreen(1200, 760) { SessionWindow(session) { closed++ } }.use { screen ->
            assertFalse(screen.shows(s.tryAgain) || screen.shows(s.restoreThis) || screen.shows(s.saveReport))
            screen.click("Tutup / Close")
        }

        assertEquals(1, closed)
        assertEquals(emptyList(), namesIn(tempDir.resolve("clinic")))
    }

    @Test
    fun `while a copy is brought back nothing can be done, no other is made, and closing waits for it`() {
        val onPc = HandRun()
        val timers = mutableListOf<Pair<Long, () -> Unit>>()
        val session = session(onPc = onPc, later = { millis, task -> timers += millis to task }).pastFirstStart()
        session.visit(AppointmentStatus.WAITING)
        clock.advance(Duration.ofMinutes(1))
        session.runtime.backup.now()
        onPc.all()
        val before = copies().size
        var closed = 0
        window(session).use { screen ->
            // This copy is asked for before the restore, so it is made first.
            session.runtime.backup.now()
            screen.openRestore(session)
            screen.clickCopyWithPet()
            screen.type(PASSWORD)
            screen.press(Key.Enter)
            screen.click(s.restoreConfirm)

            assertEquals(Waiting.RESTORING, session.waiting)
            assertTrue(s.restoring in screen.texts())
            assertFalse(screen.readable().any { it == s.restoreThis || it == s.menuReports })
            assertFalse(session.touched())
            clock.advance(Duration.ofDays(1))
            session.touched()
            session.tick()
            session.runtime.backup.now()
            assertEquals(2, onPc.size, "The copy from before, and the restore")
            onPc.next()
            assertEquals(before + 1, copies().size)
            assertEquals(Waiting.RESTORING, session.waiting)

            assertFalse(s.restoringLong in screen.texts())
            // The session's own. The next one is about a restore that hasn't begun yet.
            timers.first { it.first == SILENT_MILLIS }.second()
            screen.settle()
            assertTrue(s.restoringLong in screen.texts(), "A drive that hangs leaves a way out")

            session.close { closed++ }
            session.close { closed++ }
            screen.settle()
            assertTrue(s.closingSoon in screen.texts())
            assertFalse(s.restoringLong in screen.texts())
            assertEquals(0, closed)
            onPc.next()
            assertEquals(1, closed)
        }
        assertEquals(listOf(PET), session().runtime.appRuntime.patientService.listPets().map { it.name })
    }

    @Test
    fun `a second place that hangs doesn't hold up a restore`() {
        val onPlace = HandRun()
        clinicOnUsb()
        val session = session(onPlace = onPlace)
        // The copy for the place waits for a drive that never answers.
        window(session).use { screen ->
            screen.click(s.restoreFromBackup)
            screen.click(s.pickBackupFolder)
            screen.clickCopyWithPet()
            screen.click(s.restoreConfirm)

            assertTrue(onPlace.size > 0)
            assertEquals(null, session.waiting)
            assertEquals(1, session.runtime.appRuntime.ownerService.listOwners().size)
        }
    }

    @Test
    fun `after a restore that failed without the data file being there, the data is opened anew`() {
        val session = session().pastFirstStart()
        session.visit(AppointmentStatus.WAITING)
        clock.advance(Duration.ofMinutes(1))
        session.runtime.backup.now()
        val old = session.runtime
        window(session).use { screen ->
            screen.openRestore(session)
            screen.clickCopyWithPet()
            screen.type(PASSWORD)
            screen.press(Key.Enter)
            Files.delete(database())
            Files.move(copies().first().path, tempDir.resolve("gone.db"))
            clock.advance(Duration.ofMinutes(1))
            screen.click(s.restoreConfirm)
            assertNotEquals(old, session.runtime)
            assertNotEquals(AccessStage.OPEN, session.stage)
        }
    }

    /** Where a restore keeps the data from before while it swaps the files, and the copy that is to take its place. */
    private val replaced get() = database().resolveSibling("darcy-vet.db.replaced")
    private val ready get() = database().resolveSibling("darcy-vet.db.ready")

    /** Brings back the copy with a pet from within the app, where [happens] just before and it then fails. */
    private fun failedRestore(happens: () -> Unit, test: TestScreen.(DesktopSession) -> Unit) {
        val session = session().pastFirstStart()
        session.visit(AppointmentStatus.WAITING)
        clock.advance(Duration.ofMinutes(1))
        session.runtime.backup.now()
        addOwner(database(), 1)
        clock.advance(Duration.ofMinutes(1))
        window(session).use { screen ->
            screen.openRestore(session)
            screen.clickCopyWithPet()
            screen.type(PASSWORD)
            screen.press(Key.Enter)
            happens()
            screen.click(s.restoreConfirm)
            screen.test(session)
        }
    }

    @Test
    fun `a restore that failed halfway says so, and that the old data is back, until the password was typed`() =
        failedRestore({ Files.move(database(), replaced) }) { session ->
            assertEquals(2, ownersIn(database()).size)
            assertEquals(AccessStage.ENTER_PASSWORD, session.stage)
            assertTrue(s.message(UiMessage.RESTORE_FAILED_DATA_BACK) in texts())

            session.access.unlock(PASSWORD)
            session.lock()
            settle()
            assertFalse(s.message(UiMessage.RESTORE_FAILED_DATA_BACK) in texts())
        }

    @Test
    fun `a restore that failed without any data left says only that it failed`() =
        failedRestore({
            Files.delete(database())
            copies().forEach { Files.delete(it.path) }
        }) { session ->
            // As for a new clinic, which has no name either.
            assertEquals(AccessStage.CLINIC_NAME, session.stage)
            assertTrue(s.message(UiMessage.RESTORE_FAILED_DATA_GONE) in texts())
            assertFalse(s.message(UiMessage.RESTORE_FAILED_DATA_BACK) in texts())
        }

    @Test
    fun `a restore that seemed to fail but is finished on opening anew is told as done, and asks for the password`() =
        failedRestore({
            Files.copy(copies().first().path, ready)
            Files.move(database(), replaced)
        }) { session ->
            assertEquals(1, ownersIn(database()).size)
            assertEquals(AccessStage.ENTER_PASSWORD, session.stage)
            assertFalse(texts().any { "tidak bisa dipulihkan" in it })
            session.access.unlock(PASSWORD)
            settle()
            assertTrue(shows("Data sudah dipulihkan, seperti hari ini"))
        }

    @Test
    fun `the message waits until the data opens, when that fails at first`() {
        val journal = database().resolveSibling("darcy-vet.db-journal")
        val journalOfReplaced = database().resolveSibling("darcy-vet.db.replaced-journal")
        failedRestore({
            Files.move(database(), replaced)
            // A folder that can't be deleted has the name of its journal, so the old data can't be put back yet.
            Files.writeString(journalOfReplaced, "x")
            Files.createDirectories(journal.resolve("x"))
        }) { session ->
            assertIs<Startup.Failed>(session.startup)
            Files.delete(journalOfReplaced)
            journal.toFile().deleteRecursively()

            click("Coba lagi / Try again")

            assertEquals(AccessStage.ENTER_PASSWORD, session.stage)
            assertTrue(s.message(UiMessage.RESTORE_FAILED_DATA_BACK) in texts())
        }
    }

    @Test
    fun `from the failure window too, a restore that failed halfway is told, above the list`() {
        damagedClinic(opens = false)
        val session = session()
        window(session).use { screen ->
            screen.clickCopyWithPet("Pulihkan / Restore")
            Files.move(database(), replaced)
            screen.click("Ya, pulihkan / Yes, restore")

            assertIs<Startup.Damaged>(session.startup)
            assertTrue(Files.exists(database()))
            assertTrue(screen.texts().containsAll(listOf(s, EnglishStrings).map { it.message(UiMessage.RESTORE_FAILED) }))

            screen.clickCopyWithPet("Pulihkan / Restore")
            screen.click("Ya, pulihkan / Yes, restore")
            assertEquals(AccessStage.ENTER_PASSWORD, session.stage)
            assertFalse(screen.texts().any { "tidak bisa dipulihkan" in it })
        }
    }

    @Test
    fun `a restore that is refused leaves the app on the list with the reason`() {
        val session = session().pastFirstStart()
        session.visit(AppointmentStatus.WAITING)
        clock.advance(Duration.ofMinutes(1))
        session.runtime.backup.now()
        window(session).use { screen ->
            screen.openRestore(session)
            screen.clickCopyWithPet()
            screen.type(PASSWORD)
            screen.press(Key.Enter)
            Files.write(copies().first().path, ByteArray(4000) { 7 })
            screen.click(s.restoreConfirm)

            assertEquals(Screen.Restore(), session.runtime.shell.screen)
            assertTrue(s.message(UiMessage.COPY_DAMAGED) in screen.texts())
            assertTrue(session.touched())
            assertEquals(1, session.runtime.appRuntime.ownerService.listOwners().size)
        }
    }

    @Test
    fun `the setup step offers to restore from a folder with another clinic's copies, and keeps the password just made`() {
        val before = clinicOnUsb()
        val session = session()
        session.access.make("kata sandi baru")
        session.access.confirmCode()
        window(session).use { screen ->
            screen.click(s.choosePlace)
            assertTrue(s.placeRestoreHint in screen.texts())
            screen.click(s.restoreFromPlace)
            screen.clickCopyWithPet()
            screen.click(s.restoreConfirm)

            assertEquals(before, records(database()))
            assertEquals(AccessStage.CHOOSE_PLACE, session.stage, "The folder was not picked yet")
            screen.click(s.choosePlace)
            assertFalse(s.placeRestoreHint in screen.texts())
            screen.click(s.usePlace)
            assertEquals(AccessStage.OPEN, session.stage)
        }
        assertEquals(AccessStage.OPEN, session().run { access.unlock("kata sandi baru"); stage })
    }
}
