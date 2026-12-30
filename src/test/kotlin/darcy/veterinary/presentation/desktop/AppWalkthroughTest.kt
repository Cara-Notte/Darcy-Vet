package darcy.veterinary.presentation.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import darcy.veterinary.application.AppRuntimeFactory
import darcy.veterinary.domain.model.AppAppearance
import darcy.veterinary.domain.model.AppLanguage
import darcy.veterinary.domain.model.AppointmentStatus
import darcy.veterinary.domain.model.ClinicDetails
import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.LOCK_MINUTES
import darcy.veterinary.domain.model.Money
import darcy.veterinary.domain.model.PaperSize
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.PaymentStatus
import darcy.veterinary.domain.model.PetSex
import darcy.veterinary.domain.model.ServiceName
import darcy.veterinary.domain.model.Species
import darcy.veterinary.domain.model.VisitType
import darcy.veterinary.domain.model.toItem
import darcy.veterinary.infrastructure.backup.allRows
import darcy.veterinary.infrastructure.backup.copiesIn
import darcy.veterinary.infrastructure.backup.execute
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.infrastructure.database.addFillerPages
import darcy.veterinary.infrastructure.database.overwriteFillerPages
import darcy.veterinary.presentation.desktop.access.AccessStage
import darcy.veterinary.presentation.desktop.backup.BackupNotice
import darcy.veterinary.presentation.desktop.backup.FakeFolderPicker
import darcy.veterinary.presentation.desktop.backup.OldData
import darcy.veterinary.presentation.desktop.components.ClickTimes
import darcy.veterinary.presentation.desktop.components.LocalClickTimes
import darcy.veterinary.presentation.desktop.shell.Screen
import darcy.veterinary.presentation.desktop.text.kindAndBreed
import darcy.veterinary.presentation.desktop.text.Strings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.text.dayAndDate
import darcy.veterinary.presentation.desktop.text.formatMoney
import darcy.veterinary.presentation.desktop.text.shortenedPath
import darcy.veterinary.presentation.desktop.text.stringsFor
import darcy.veterinary.presentation.desktop.theme.DarkPalette
import darcy.veterinary.presentation.desktop.theme.LightPalette
import darcy.veterinary.presentation.desktop.today.SettableClock
import darcy.veterinary.presentation.print.FakeReceiptPrinter
import darcy.veterinary.presentation.print.text
import java.awt.Component
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.Executor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail
import org.junit.jupiter.api.BeforeAll
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.junit.jupiter.api.io.TempDir

/**
 * The whole app, worked only with the mouse and the keyboard: the four journeys a visit can take, then every
 * screen in both languages and both modes. No screen may show an ID, a date in a computer format, or a word of
 * the other language. Then a price of the clinic's own, followed from the price list to the receipt and the
 * report, in each currency. Last, a clinic from its first start to a new PC: the password, the code, the copies and
 * bringing one back. And a new clinic's first visit, once with the mouse and once with the keyboard alone. Pictures of
 * what was checked are in build/walk.
 */
class AppWalkthroughTest {
    @TempDir
    lateinit var tempDir: Path

    /** The test's own clock, so it runs the same at any hour. It moves on over midnight in the last journey. */
    private val clock = SettableClock("2026-03-10T22:00")
    private val today: LocalDate get() = LocalDate.now(clock)

    companion object {
        /** Only this run's pictures are left to look at. */
        @BeforeAll
        @JvmStatic
        fun clearPictures() {
            File("build/walk").deleteRecursively()
        }
    }

    private fun runtime() = DesktopRuntimeFactory.sqlite(
        DatabaseConfig(tempDir.resolve("darcy-vet.db"), tempDir.resolve("backups")), clock,
        printer = FakeReceiptPrinter(),
        // The search answers at once, so that what was typed for can be clicked.
        searching = AtOnce
    ).opened()

    @Test
    fun `the four journeys and every screen`() {
        val runtime = runtime()
        App(runtime).use { app ->
            app.journeys()
            seed(runtime)
            for (language in listOf(AppLanguage.INDONESIAN, AppLanguage.ENGLISH)) {
                for (appearance in AppAppearance.entries) {
                    app.switchTo(language, appearance)
                    app.tour()
                }
            }
        }
    }

    @Test
    fun `a price of the clinic's own, from the price list to the report, in rupiah`() {
        App(runtime(), "rupiah-").use { app ->
            app.sell(
                Sale(
                    currency = Currency.IDR,
                    listPrice = "175.000", listAmount = 175_000,
                    billPrice = "150000", billAmount = 150_000
                )
            )
        }
    }

    /** A new clinic, which can still choose its currency, and in English. */
    @Test
    fun `a price of the clinic's own, from the price list to the report, in a new USD clinic`() {
        App(runtime(), "usd-").use { app ->
            app.click(app.s.menuSettings)
            app.click(app.s.pricesTitle)
            app.click(app.s.currencyName(Currency.USD))
            app.check("currency question", app.s.currencyTitle(Currency.USD))
            app.click(app.s.currencyKeep)
            app.switchTo(AppLanguage.ENGLISH, AppAppearance.LIGHT)
            app.click(app.s.menuSettings)
            app.click(app.s.pricesTitle)
            app.click(app.s.currencyName(Currency.USD))
            app.check("currency question", app.s.currencyTitle(Currency.USD))
            app.click(app.s.currencyConfirm)
            app.sell(
                Sale(
                    currency = Currency.USD,
                    listPrice = "12.50", listAmount = 1_250,
                    billPrice = "10,25", billAmount = 1_025
                )
            )
        }
    }

    @Test
    fun `from the first start to a new PC, in Indonesian`() =
        fromFirstStartToNewPc(AppLanguage.INDONESIAN, AppAppearance.LIGHT)

    @Test
    fun `from the first start to a new PC, in English`() =
        fromFirstStartToNewPc(AppLanguage.ENGLISH, AppAppearance.DARK)

    @Test
    fun `a new clinic's first visit by mouse, in Indonesian`() = firstVisit(AppLanguage.INDONESIAN, byKeyboard = false)

    @Test
    fun `a new clinic's first visit by keyboard alone, in Indonesian`() =
        firstVisit(AppLanguage.INDONESIAN, byKeyboard = true)

    @Test
    fun `a new clinic's first visit by mouse, in English`() = firstVisit(AppLanguage.ENGLISH, byKeyboard = false)

    @Test
    fun `a new clinic's first visit by keyboard alone, in English`() = firstVisit(AppLanguage.ENGLISH, byKeyboard = true)

    /** From an empty PC to the first money on Laporan: the clinic's name, a kind of animal with its breed, QRIS. */
    private fun firstVisit(language: AppLanguage, byKeyboard: Boolean) {
        chooseLanguage("clinic", language, if (byKeyboard) AppAppearance.DARK else AppAppearance.LIGHT)
        clock.set("2026-03-10T09:00")
        val session = start("clinic")
        assertEquals(stringsFor(language).untitledWindow, windowTitle(session))
        App(session, if (byKeyboard) "keyboard-" else "mouse-").use { app ->
            app.byKeyboard = byKeyboard
            app.nameAndPassword(session)
            app.choosePrinter()
            app.bookForToday()
            app.arriveAndPay(session)
            app.countAndLock(session)
        }
        session.closeAtOnce()
    }

    private fun App.nameAndPassword(session: DesktopSession) {
        check("clinic name", s.clinicNameQuestion)
        type(s.clinicNameLabel, "Klinik Ujicoba")
        click(s.next)
        check("password", s.makePasswordTitle)
        typePassword(s.passwordLabel, "melati 1")
        typePassword(s.passwordAgainLabel, "melati 1")
        click(s.next)
        check("recovery code", assertNotNull(session.runtime.access.code))
        click(s.codeSaved)
        check("second place", s.choosePlaceTitle)
        click(s.choosePlaceLater)
        check("an empty day", s.noVisitsToday)
        assertShows("the menu", "Klinik Ujicoba")
        assertEquals("Klinik Ujicoba", windowTitle(session))
    }

    private fun App.choosePrinter() {
        click(s.menuSettings)
        click(s.receiptSettingsTitle)
        waitFor("the printers") { shows("Kasir") }
        assertEquals("Klinik Ujicoba", typedIn(s.clinicNameLabel))
        click("Kasir")
        click(s.save)
        check("printer chosen", s.message(UiMessage.SAVED))
    }

    private fun App.bookForToday() {
        click(s.menuToday)
        click(s.newVisit)
        click(s.addOwnerAndPet)
        type(s.ownerName, "Ujicoba Sari")
        type(s.phone, "081200000006")
        type(s.petName, "Ujilandak")
        pickAnimal(s.species("HEDGEHOG"))
        type(s.breed, "Albino")
        check("a new kind with a breed", s.breed)
        click(s.next)
        click(s.whenBook)
        type(s.timeLabel, "9.45")
        check("booked for today", s.timeLabel)
        click(s.next)
        type(s.reasonLabel, "Kulit kering")
        check("reason", s.whyTitle)
        click(s.save)
        check("booked", s.arrive)
        assertShows("booked", s.kindAndBreed("HEDGEHOG", "Albino"))
    }

    private fun App.arriveAndPay(session: DesktopSession) {
        // Each less than the 15 minutes after which the app locks.
        clock.set("2026-03-10T09:10")
        click(s.arrive)
        clock.set("2026-03-10T09:22")
        session.runtime.today.refresh()
        check("arrived", s.pomeranianWaiting("Ujilandak", 12))
        click(s.enterNotes)
        type(s.diagnosis, "Jamur")
        type(s.treatment, "Salep")
        check("notes", s.kindAndBreed("HEDGEHOG", "Albino"))
        click(s.saveAndContinue)
        click(s.addOne(s.service(ClinicService.CONSULTATION)))
        check("bill without a method", s.pomeranianPay(methodChosen = false))
        assertFalse(canClick(s.paid), "It can be paid without a method")
        click(s.paymentMethod(PaymentMethod.QRIS))
        check("bill with QRIS", s.pomeranianPay(methodChosen = true))
        assertEquals(AppointmentStatus.AWAITING_PAYMENT, latestVisit("Ujilandak").status, "Paid by picking a method")
        click(s.paid)
        assertFinished("Ujilandak", ClinicService.CONSULTATION)
        click(s.printReceipt)
        val printer = runtime.printer as FakeReceiptPrinter
        waitFor("the receipt") { printer.sent.isNotEmpty() && !runtime.printing.busy }
        check("receipt sent", s.message(UiMessage.SENT_TO_PRINTER))
        val written = printer.sent.single().first.text()
        assertTrue("Klinik Ujicoba" in written && s.paymentMethod(PaymentMethod.QRIS) in written, written)
    }

    private fun App.countAndLock(session: DesktopSession) {
        openReports()
        check("reports", s.reportReceivedToday)
        val price = formatMoney(Money(ClinicService.CONSULTATION.toItem().price, Currency.IDR))
        assertEquals(price, figure(s.reportReceivedToday))
        assertEquals(price, figure(s.paymentMethod(PaymentMethod.QRIS)))
        click(s.menuToday)
        check("all done", s.pomeranianAllDone)

        click(s.lockNow)
        check("locked", s.unlock)
        assertShows("locked", "Klinik Ujicoba")
        assertFalse(shows("Ujilandak"), "A record on the locked page")
        assertEquals("Klinik Ujicoba", windowTitle(session))
        unlock("melati 1")
        assertShows("unlocked", "Ujilandak")

        click(s.menuSettings)
        click(s.helpTitle)
        check("help", "Darcy Vet")
    }

    private val picker = FakeFolderPicker()

    /** The thread of the second place. While [holds], it does nothing. */
    private class PlaceThread : Executor {
        private val waiting = ArrayDeque<Runnable>()
        var holds = false
            set(value) {
                field = value
                while (!field && waiting.isNotEmpty()) waiting.removeFirst().run()
            }

        override fun execute(task: Runnable) {
            if (holds) waiting += task else task.run()
        }
    }

    private val placeThread = PlaceThread()

    private fun config(folder: String) =
        DatabaseConfig(tempDir.resolve(folder).resolve("darcy-vet.db"), tempDir.resolve(folder).resolve("backups"))

    /** An empty clinic that already has its language, which the first start itself never asks for. */
    private fun chooseLanguage(folder: String, language: AppLanguage, appearance: AppAppearance) {
        val settings = AppRuntimeFactory.sqlite(config(folder), clock).settingsRepository
        settings.save(settings.load().copy(language = language, appearance = appearance))
    }

    /** A start of the app on [folder], as on one PC. */
    private fun start(folder: String) = DesktopSession(
        config(folder), FakeReceiptPrinter(), clock, background = { it() }, onUi = { it() }, picker = picker,
        onPc = { it.run() }, onPlace = placeThread, later = { _, _ -> },
        desktop = { Files.createDirectories(tempDir.resolve("desktop")) }, openFolder = {}
    )

    private val DesktopSession.runtime: DesktopRuntime get() = assertIs<Startup.Ready>(startup).runtime

    private fun DesktopSession.closeAtOnce() {
        var closed = false
        close { closed = true }
        assertTrue(closed, "The app is closed")
    }

    private fun records(folder: String) = records(config(folder).databasePath)

    /** The rows of the clinic's records, without its settings. */
    private fun records(database: Path) = allRows(database).filterKeys { it != "app_settings" }

    private fun fromFirstStartToNewPc(language: AppLanguage, appearance: AppAppearance) {
        val usb = Files.createDirectories(tempDir.resolve("usb"))
        val copies = usb.resolve("Darcy Vet")
        picker.folder = usb
        chooseLanguage("clinic", language, appearance)

        clock.set("2026-03-10T09:00")
        val firstDay = start("clinic")
        App(firstDay, "first-day-").use { app ->
            val code = app.firstStart(firstDay, "melati 1")
            app.visitCutOffByTheLock(firstDay, "melati 1")
            app.tourOfTheNewSettings(usb)
            app.forgottenPassword(firstDay, code)
            app.closeWhileCopying(firstDay)
        }
        assertEquals(records("clinic"), records(copiesIn(copies).first().path))

        clock.set("2026-03-11T08:00")
        val nextDay = start("clinic")
        App(nextDay, "next-day-").use { app ->
            app.check("locked at the start", app.s.unlock)
            assertFalse(app.shows("Ujimoka"))
            app.unlock("mawar 22")
            app.click(app.s.previousDay)
            app.check("yesterday's visit", "Ujimoka")
        }
        nextDay.closeAtOnce()

        aWeekWithoutTheUsbDrive(usb)
        newPc(language, appearance)
        brokenData()
    }


    private fun App.unlock(password: String) {
        typePassword(s.passwordLabel, password)
        click(s.unlock)
        assertShows("unlocked", s.lockNow)
    }

    /** All three steps, with the code printed. Gives the code. */
    private fun App.firstStart(session: DesktopSession, password: String): String {
        check("first start", s.clinicNameBody)
        assertShows("first start", s.restoreOffer)
        // Not a name that holds one of the passwords, which are looked for on screen.
        type(s.clinicNameLabel, "Klinik Ujicoba")
        click(s.next)
        check("password", s.makePasswordTitle)
        typePassword(s.passwordLabel, password)
        typePassword(s.passwordAgainLabel, "melati")
        click(s.next)
        check("passwords that differ", s.message(UiMessage.PASSWORDS_DIFFER))
        replacePassword(s.passwordAgainLabel, password)
        // As on a full disk.
        val database = config("clinic").databasePath
        execute(
            database,
            "CREATE TRIGGER full BEFORE INSERT ON app_settings WHEN NEW.key LIKE 'access_code%' " +
                "BEGIN SELECT RAISE(ABORT, 'full'); END"
        )
        click(s.next)
        check("the code could not be saved", s.message(UiMessage.ACCESS_FAILED))
        assertShows("the code could not be saved", s.continueHint)
        execute(database, "DROP TRIGGER full")
        click(s.tryAgain)

        val code = assertNotNull(session.runtime.access.code)
        check("recovery code", code)
        click(s.print)
        check("a printer for the code", s.paperLabel)
        click("Kasir")
        click(s.print)
        waitFor("the printed code") { !runtime.printing.busy }
        check("recovery code sent", s.codeSent)
        val (page, _) = (runtime.printer as FakeReceiptPrinter).sent.single()
        assertTrue(code in page.text().replace("\n", ""), "The code is on the paper")
        click(s.codeSaved)

        check("second place", s.choosePlaceTitle)
        click(s.choosePlace)
        // The folder of a test is on the same drive as its data.
        check("question about the folder", s.placeQuestion)
        click(s.usePlace)
        assertEquals(AccessStage.OPEN, session.stage)
        assertEquals(1, copiesIn(tempDir.resolve("usb/Darcy Vet")).size)
        check("the app after the first start", s.newVisit)
        return code
    }

    private fun App.visitCutOffByTheLock(session: DesktopSession, password: String) {
        startNewOwner("Ujicoba Sari", "081200000006", "Ujimoka")
        click(s.next)
        giveReason("Batuk")
        type(s.diagnosis, "Radang")

        clock.set("2026-03-10T09:14")
        session.tick()
        assertEquals(AccessStage.OPEN, session.stage)
        clock.set("2026-03-10T09:29")
        session.tick()
        check("locked", s.unlock)
        assertFalse(shows("Ujimoka") || shows("Radang"), "A record on the locked page")
        typePassword(s.passwordLabel, "melati 2")
        click(s.unlock)
        check("wrong password", s.message(UiMessage.PASSWORD_WRONG))
        unlock(password)

        assertEquals("Radang", typedIn(s.diagnosis))
        type(s.treatment, "Obat")
        click(s.saveAndContinue)
        payNow(ClinicService.CONSULTATION)
        assertFinished("Ujimoka", ClinicService.CONSULTATION)
    }

    private fun App.tourOfTheNewSettings(usb: Path) {
        click(s.menuSettings)
        check("settings", s.settingsSecurityAbout)
        click(s.securityTitle)
        check("security", s.lockAfterLabel)
        click(s.changePassword)
        check("change password", s.currentPasswordLabel)
        click(s.back)
        click(s.makeNewCode)
        check("make a new code", s.makeNewCodeBody)
        click(s.back)
        click(s.back)
        click(s.helpTitle)
        click(s.saveReport)
        val report = Files.list(tempDir.resolve("desktop")).use { it.toList().single().fileName.toString() }
        check("report saved", s.reportSaved, names = listOf(report))

        click(s.back)
        click(s.backupTitle)
        check("backups", s.backupInFolder, names = listOf(shortenedPath(usb.toString())))
        click(s.backupNow)
        check("backed up", s.backupFinished, names = listOf(shortenedPath(usb.toString())))
        click(s.restoreTitle)
        check("restore", s.copyContents(1, 1))
        click(s.restoreThis)
        check("password before a restore", s.restorePasswordTitle)
        click(s.back)
        click(s.back)
        click(s.back)
    }

    /** Leaves "mawar 22" as the password. */
    private fun App.forgottenPassword(session: DesktopSession, code: String) {
        click(s.lockNow)
        click(s.forgotPassword)
        check("forgotten password", s.forgottenBody)
        // As someone types it from paper.
        type(s.recoveryCode, code.replace("-", "").lowercase())
        click(s.next)
        check("new password", s.newPasswordTitle)
        typePassword(s.newPasswordLabel, "mawar 22")
        typePassword(s.passwordAgainLabel, "mawar 22")
        click(s.save)
        val next = assertNotNull(session.runtime.access.code)
        assertNotEquals(code, next)
        check("new recovery code", next)
        click(s.codeSaved)
        assertEquals(AccessStage.OPEN, session.stage)

        click(s.lockNow)
        click(s.forgotPassword)
        type(s.recoveryCode, code)
        click(s.next)
        check("the old code", s.message(UiMessage.CODE_WRONG))
        click(s.back)
        unlock("mawar 22")
    }

    private fun App.closeWhileCopying(session: DesktopSession) {
        var closed = false
        placeThread.holds = true
        session.close { closed = true }
        check("closing", s.savingBackup)
        assertFalse(closed, "The app waits for the second place")
        placeThread.holds = false
        assertTrue(closed, "The app is closed")
    }

    /** The last copy there is of 11 March. The app is opened, used and closed every day. */
    private fun aWeekWithoutTheUsbDrive(usb: Path) {
        val unplugged = tempDir.resolve("unplugged")
        Files.move(usb, unplugged)
        for (day in 12..17) {
            clock.set("2026-03-${day}T08:00")
            val session = start("clinic")
            assertEquals(null, session.runtime.backup.notice, "$day March")
            session.closeAtOnce()
        }

        clock.set("2026-03-18T08:00")
        val session = start("clinic")
        App(session, "without-usb-").use { app ->
            app.unlock("mawar 22")
            app.check("reminder", app.s.backupNotice(BackupNotice.PLACE_OVERDUE))
            // The work goes on all the same.
            app.startNewOwner("Ujicoba Rina", "081200000002", "Ujibruno")
            app.click(app.s.next)
            app.giveReason("Demam")
            app.leaveToToday()

            app.click(app.s.seeBackup)
            val folder = listOf(shortenedPath(usb.toString()))
            app.check("second place gone", app.s.backupPlaceFailed, names = folder)
            assertFalse(Files.exists(usb), "The app must not make the folder itself")
            Files.move(unplugged, usb)
            app.click(app.s.backupNow)
            app.check("second place back", app.s.backupFinished, names = folder)
            app.click(app.s.menuToday)
            assertFalse(app.shows(app.s.backupNotice(BackupNotice.PLACE_OVERDUE)))
        }
        session.closeAtOnce()
    }

    /** Only the USB drive is left of the old PC. */
    private fun newPc(language: AppLanguage, appearance: AppAppearance) {
        clock.set("2026-03-19T10:00")
        chooseLanguage("new-pc", language, appearance)
        val session = start("new-pc")
        App(session, "new-pc-").use { app ->
            app.click(app.s.restoreFromBackup)
            // The app has copied itself already, but with nothing in it that copy is of no use here.
            assertEquals(1, copiesIn(config("new-pc").backupDirectory).size)
            app.check("no copies on a new PC", app.s.noCopiesNext(canPickFolder = true))
            app.click(app.s.pickBackupFolder)
            app.check("copies on the USB drive", app.s.copyContents(2, 2))
            app.click(app.s.restoreThis)
            app.check("restore question", app.s.restoreQuestion)
            app.assertShows("the topmost copy is the last one", app.s.copyContents(2, 2))
            app.click(app.s.restoreConfirm)

            assertEquals(records("clinic"), records("new-pc"))
            assertEquals(AccessStage.MAKE_PASSWORD, session.stage)
            app.check("restored", app.s.makePasswordTitle)
            app.typePassword(app.s.passwordLabel, "kenanga")
            app.typePassword(app.s.passwordAgainLabel, "kenanga")
            app.click(app.s.next)
            app.click(app.s.codeSaved)
            app.click(app.s.choosePlaceLater)
            app.click(app.s.menuPets)
            app.type(app.s.searchLabel, "Uji")
            app.check("the pets on the new PC", "Ujimoka")
            assertTrue(app.shows("Ujibruno"))
        }
        session.closeAtOnce()
    }

    /** Back on the old PC: first its data file is damaged, then it is gone. */
    private fun brokenData() {
        val database = config("clinic").databasePath
        addFillerPages(database)
        overwriteFillerPages(database)
        val damaged = start("clinic")
        App(damaged, "damaged-").use { app ->
            app.typePassword(app.s.passwordLabel, "mawar 22")
            app.click(app.s.unlock)
            app.check("damaged data", app.s.dataDamagedTitle)
            app.click(app.s.continueForNow)
            app.check("warning about damaged data", app.s.backupNotice(BackupNotice.DATA_DAMAGED))
        }

        // The language is gone with it, so this part is in Indonesian every time.
        Files.delete(database)
        App(start("clinic"), "missing-").use { app ->
            app.check("missing data", app.s.dataMissingTitle)
            app.click(app.s.startEmpty)
            app.check("starting from nothing", app.s.clinicNameBody)
        }
    }

    /** The prices of one [sell], as typed and in whole rupiah or cents. */
    private class Sale(
        val currency: Currency,
        val listPrice: String,
        val listAmount: Long,
        val billPrice: String,
        val billAmount: Long
    )

    private fun App.sell(sale: Sale) {
        fun money(amount: Long) = formatMoney(Money(amount, sale.currency))
        val printer = runtime.printer as FakeReceiptPrinter
        val service = "Ujisteril"
        val total = money(2 * sale.billAmount)

        click(s.menuSettings)
        click(s.pricesTitle)
        check("price list", s.pricesTitle)
        click(s.addService)
        type(s.serviceNameLabel, service)
        type(s.priceLabel(sale.currency), sale.listPrice)
        check("add service", s.priceReadAs(money(sale.listAmount)))
        click(s.save)
        check("price list with the new service", money(sale.listAmount))

        click(s.menuSettings)
        click(s.receiptSettingsTitle)
        replace(s.clinicNameLabel, "Klinik Ujimelati")
        type(s.clinicAddressLabel, "Jalan Ujicoba 1")
        type(s.phone, "081200000009")
        waitFor("the printers") { shows("Kasir") }
        click("Kasir")
        click("58 mm")
        click(s.save)
        check("receipt and printer", s.message(UiMessage.SAVED))

        click(s.menuToday)
        startNewOwner("Ujicoba Sari", "081200000006", "Ujimoka")
        click(s.next)
        giveReason("Steril")
        click(s.skip)
        click(s.addOne(service))
        click(s.addOne(service))
        click(s.changePrice)
        replace(s.priceLabel(sale.currency), sale.billPrice)
        check("change price", s.priceReadAs(money(sale.billAmount)))
        click(s.save)
        check("bill with a changed price", s.normalPrice(money(sale.listAmount)))
        assertEquals(total, figure(s.total), "Total while billing")

        click(s.paymentMethod(PaymentMethod.QRIS))
        check("payment by QRIS", s.pomeranianPay(methodChosen = true))
        assertEquals(total, figure(s.total), "Total with a method picked")
        click(s.paid)
        check("finished visit with a changed price", s.printReceipt)
        assertEquals(total, figure(s.total), "Total on the finished visit")

        click(s.printReceipt)
        waitFor("the receipt") { printer.sent.size == 1 && !runtime.printing.busy }
        check("receipt sent", s.message(UiMessage.SENT_TO_PRINTER))
        val (receipt, printerName) = printer.sent.single()
        val written = receipt.text().lines()
        assertEquals("Kasir", printerName)
        assertEquals(total, written[written.indexOf(s.receiptTotal) + 1], "Total on the receipt")
        assertTrue("2 x ${money(sale.billAmount)}" in written, "$written")
        // Wraps on the narrow roll.
        assertTrue(s.receiptNormalPrice(money(sale.listAmount)) in written.joinToString(" "), "$written")
        assertTrue("${s.receiptPaid} - ${s.paymentMethod(PaymentMethod.QRIS)}" in written, "$written")

        openReports()
        check("report with the payment", s.reportReceivedToday)
        assertEquals(total, figure(s.paymentMethod(PaymentMethod.QRIS)), "QRIS in the report")
        assertEquals(total, figure(s.reportReceivedToday), "Received today")

        click(s.menuToday)
        clickInRow("Ujimoka", s.view)
        click(s.undoPayment)
        type(s.undoReason, "Salah")
        check("undo after a receipt", s.receiptTakeBack)
        click(s.undoPayment)

        openReports()
        check("report after the undo", s.reportReceivedToday)
        // Without money today there are no bars.
        assertFalse(shows(s.paymentMethod(PaymentMethod.QRIS)), "QRIS after the undo")
        assertEquals(money(0), figure(s.reportReceivedToday), "Received today after the undo")
    }

    private fun App.journeys() {
        // A walk-in with a new owner and pet.
        startNewOwner("Ujicoba Budi", "081200000001", "Ujimilo")
        click(s.next)
        giveReason("Batuk")
        writeNotes()
        payNow(ClinicService.CONSULTATION)
        assertFinished("Ujimilo", ClinicService.CONSULTATION)
        click(s.back)

        // A booked visit, later today.
        click(s.newVisit)
        type(s.searchLabel, "Ujimilo")
        click(s.kindAndBreed("DOG", null))
        click(s.whenBook)
        type(s.timeLabel, "23:59")
        click(s.next)
        giveReason("Vaksin tahunan", VisitType.VACCINATION)
        clickInRow("Ujimilo", s.arrive)
        clickInRow("Ujimilo", s.enterNotes)
        writeNotes()
        payNow(ClinicService.VACCINATION)
        assertFinished("Ujimilo", ClinicService.VACCINATION)
        click(s.back)

        // Grooming, without vet's notes.
        startNewOwner("Ujicoba Rina", "081200000002", "Ujibruno")
        click(s.next)
        giveReason("Mandi", VisitType.GROOMING)
        click(s.skip)
        payNow(ClinicService.GROOMING)
        assertFinished("Ujibruno", ClinicService.GROOMING)
        click(s.back)

        // A bill paid the next day.
        startNewOwner("Ujicoba Agus", "081200000003", "Ujikiki")
        click(s.next)
        giveReason("Demam")
        writeNotes()
        click(s.addOne(s.service(ClinicService.BASIC_TREATMENT)))
        click(s.payLater)
        clock.set("2026-03-10T23:59")
        click(s.menuReports)
        click(s.menuToday)
        assertShows("before midnight", s.dayAndDate(LocalDate.of(2026, 3, 10)))
        clock.set("2026-03-11T00:01")
        click(s.menuReports)
        click(s.menuToday)
        assertShows("after midnight", s.dayAndDate(LocalDate.of(2026, 3, 11)))
        assertShows("a bill from yesterday", s.unfinishedEarlier)
        clickInRow("Ujikiki", s.pay)
        click(s.paymentMethod(PaymentMethod.QRIS))
        click(s.paid)
        assertFinished("Ujikiki", ClinicService.BASIC_TREATMENT)
        click(s.back)
    }

    private fun App.startNewOwner(owner: String, phone: String, pet: String) {
        click(s.newVisit)
        click(s.addOwnerAndPet)
        type(s.ownerName, owner)
        type(s.phone, phone)
        type(s.petName, pet)
        click(s.species("DOG"))
    }

    /** The last two steps of a new visit: now or the booked time is already chosen. */
    private fun App.giveReason(reason: String, type: VisitType = VisitType.GENERAL) {
        if (!shows(s.whyTitle)) click(s.next)
        click(s.visitType(type))
        type(s.reasonLabel, reason)
        click(s.save)
    }

    private fun App.writeNotes() {
        type(s.diagnosis, "Flu")
        type(s.treatment, "Obat")
        click(s.saveAndContinue)
    }

    private fun App.payNow(service: ClinicService) {
        click(s.addOne(s.service(service)))
        click(s.paymentMethod(PaymentMethod.CASH))
        click(s.paid)
    }

    private fun App.latestVisit(pet: String) = with(runtime.appRuntime) {
        val petId = patientService.listPets().single { it.name == pet }.id
        appointmentService.listAppointments().filter { it.petId == petId }.maxBy { it.scheduledAt }
    }

    private fun App.assertFinished(pet: String, service: ClinicService) {
        val visit = runtime.appRuntime.visitService.get(latestVisit(pet).id)
        assertEquals(AppointmentStatus.COMPLETED, visit.appointment.status, pet)
        assertEquals(PaymentStatus.PAID, visit.bill?.paymentStatus, pet)
        assertEquals(listOf(service.toItem()), visit.bill?.items, pet)
    }

    /** One of everything the screens can show. */
    private fun seed(runtime: DesktopRuntime) = with(runtime.appRuntime) {
        runtime.appRuntime.settingsRepository.run {
            val clinic = ClinicDetails("Klinik Ujimelati", "Jalan Ujicoba 1", "081200000009")
            save(load().copy(clinic = clinic, printerName = "Kasir", paper = PaperSize.MM80))
        }
        priceListService.add("Ujisteril", 250_000)
        val extendedCare = priceListService.all()
            .single { it.name == ServiceName.Starter(ClinicService.EXTENDED_CARE) }
        priceListService.setHidden(extendedCare.id, true)

        val owner = ownerService.registerOwner("Ujicoba Dewi", "081200000004", "uji@example.com")
        ownerService.registerOwner("Ujicoba Tanpa Hewan", "081200000005")
        val pet = patientService.registerPet(
            owner.id, "Ujicoco", "CAT", "Persia", sex = PetSex.FEMALE, dateOfBirth = today.minusYears(2),
            weightKg = 4.5, allergies = listOf("Penisilin"), medicalConditions = listOf("Asma")
        )
        patientService.registerPet(owner.id, "Ujimochi", "Hamster")

        fun booking(at: LocalDateTime, reason: String) =
            appointmentService.scheduleAppointment(pet.id, at, reason, VisitType.GENERAL, "drh. Andi").id

        val done = booking(today.minusDays(3).atTime(9, 0), "Periksa lama")
        visitService.markArrived(done)
        val record = visitService.saveNotes(done, "Radang", "Salep", "Kontrol minggu depan", "drh. Andi")
        medicalRecordService.updateRecord(record.id, "Radang ringan", "Salep", "Kontrol minggu depan", "drh. Andi")
        visitService.saveBill(done, listOf(ClinicService.CONSULTATION.toItem()))
        visitService.pay(done, PaymentMethod.CASH)

        val earlier = booking(today.minusDays(1).atTime(10, 0), "Luka")
        visitService.markArrived(earlier)
        visitService.skipNotes(earlier)
        visitService.startNow(pet.id, "Gatal", VisitType.GENERAL, null)
        booking(today.atTime(23, 58), "Vaksin ulang")
        visitService.cancel(booking(today.atTime(23, 57), "Batal datang"))

        // Paid today, so that the payment can still be undone.
        val milo = patientService.listPets().single { it.name == "Ujimilo" }.id
        val finished = visitService.startNow(milo, "Kontrol", VisitType.GENERAL, null).id
        visitService.skipNotes(finished)
        // At a changed price for two, so that every screen with this bill has all there is to show.
        val changed = ClinicService.CONSULTATION.toItem().copy(price = 80_000, quantity = 2)
        visitService.saveBill(finished, listOf(changed))
        visitService.pay(finished, PaymentMethod.QRIS)

        // Paid today without a visit, so it can be undone and printed from the pet page.
        val counter = billingService.createInvoice(pet.id, listOf(ClinicService.VACCINATION.toItem()))
        billingService.markAsPaid(counter.id, PaymentMethod.TRANSFER)

        // A bill from before bills were linked to visits.
        billingService.createInvoice(pet.id, listOf(ClinicService.EXTENDED_CARE.toItem()))
    }

    /** Opens every screen, form and question, and leaves each without saving. */
    private fun App.tour() {
        click(s.menuToday)
        check("today", s.unfinishedEarlier)
        click(s.dayAndDate(today))
        check("calendar", s.monthNames[today.monthValue - 1])
        click(s.close)
        click(s.nextDay)
        check("another day", s.dayAndDate(today.plusDays(1)))
        click(s.backToToday)
        assertShows("back to today", s.dayAndDate(today))

        click(s.newVisit)
        check("which pet", s.whichPet)
        type(s.searchLabel, "Ujicoba")
        check("search results", "Ujicoco")
        click(s.addAnotherPetFor("Ujicoba Dewi"))
        check("second pet for a known owner", s.petHeading)
        click(s.back)
        click(s.addOwnerAndPet)
        click(s.next)
        check("missing owner name", s.message(UiMessage.OWNER_NAME_REQUIRED))
        click(s.speciesOther)
        click(s.moreDetails)
        check("new owner and pet", s.otherSpeciesLabel)
        click(s.chooseMonth)
        check("month choice", s.monthNames[11])
        click(s.monthNames[0])
        // Taken back again: a month alone is not a birth date.
        click(s.monthNames[0])
        click(s.clearChoice)
        type(s.ownerName, "Ujicoba Lain")
        type(s.phone, "081200000004")
        type(s.petName, "Ujibaru")
        click(s.species("RABBIT"))
        click(s.next)
        check("phone on file", s.phoneBelongsTo)
        click(s.menuReports)
        check("discard question", s.discardTitle)
        click(s.discardConfirm)

        click(s.menuToday)
        click(s.newVisit)
        type(s.searchLabel, "Ujicoco")
        click(s.kindAndBreed("CAT", "Persia"))
        click(s.whenBook)
        check("booking time", s.timeLabel)
        click(s.whenNow)
        click(s.next)
        check("reason", s.whyTitle)
        leaveToToday()

        clickRow(s.status(AppointmentStatus.SCHEDULED))
        check("booked visit", s.reschedule)
        click(s.reschedule)
        check("reschedule", s.timeLabel)
        click(s.back)
        click(s.cancelVisit)
        check("cancel question", s.cancelTitle)
        click(s.back)
        leaveToToday()

        clickInRow("Ujicoco", s.enterNotes)
        click(s.saveAndContinue)
        check("notes", s.message(UiMessage.DIAGNOSIS_REQUIRED))
        click(s.closeFree)
        check("close without charge question", s.closeFreeTitle)
        click(s.back)
        click(s.pastRecords)
        check("past records", "Radang ringan")
        click(s.close)
        leaveToToday()

        clickInRow("Ujicoco", s.pay)
        // An earlier round of this tour left a service on the bill.
        val remove = s.removeOne(s.service(ClinicService.GROOMING))
        if (canClick(remove)) click(remove)
        click(s.paymentMethod(PaymentMethod.CASH))
        click(s.paid)
        check("payment", s.message(UiMessage.SERVICE_REQUIRED))
        click(s.enterNotes)
        check("late notes", s.diagnosis)
        click(s.back)
        click(s.addOne(s.service(ClinicService.GROOMING)))
        click(s.changePrice)
        check("price question", s.useNormalPrice)
        click(s.back)
        click(s.paymentMethod(PaymentMethod.TRANSFER))
        check("payment with a method picked", s.pomeranianPay(methodChosen = true))
        click(s.payLater)
        check("back on the list after paying later", s.unfinishedEarlier)

        clickInRow("Ujimilo", s.view)
        check("finished visit", s.undoPayment)
        val sent = (runtime.printer as FakeReceiptPrinter).sent.size
        click(s.printReceipt)
        waitFor("the receipt") { (runtime.printer as FakeReceiptPrinter).sent.size > sent && !runtime.printing.busy }
        check("receipt of a visit sent", s.message(UiMessage.SENT_TO_PRINTER))
        click(s.undoPayment)
        check("undo question", s.undoTitle)
        click(s.back)
        leaveToToday()

        clickRow(s.status(AppointmentStatus.CANCELLED))
        check("cancelled visit", s.visitCancelled)
        leaveToToday()

        openPets()
        check("owners and pets", s.searchLabel)
        type(s.searchLabel, "Ujicoba Tanpa")
        click(s.editOwner)
        check("edit owner without pets", s.ownerEmail)
        click(s.back)
        openPets()
        type(s.searchLabel, "Ujicoba Tanpa")
        click(s.addPetForOwner)
        check("add pet", s.addPetTitle)
        click(s.back)
        openPets()
        type(s.searchLabel, "tidak ada sama sekali")
        check("nothing found", s.noMatches)
        openPets()
        type(s.searchLabel, "Ujicoco")
        click(s.kindAndBreed("CAT", "Persia"))
        check("pet page", "${s.otherPets} (1)")
        click(s.addPetTitle)
        check("add pet from the pet page", "Ujicoba Dewi")
        click(s.back)
        openPets()
        type(s.searchLabel, "Ujicoco")
        click(s.kindAndBreed("CAT", "Persia"))
        click(s.showPreviousVersions)
        check("earlier versions", s.hidePreviousVersions)
        click(s.editData)
        click(s.editPet)
        check("edit pet", s.petName)
        click(s.back)
        click(s.editData)
        click(s.editOwner)
        check("edit owner", s.ownerEmail)
        click(s.back)
        click(s.correctRecord)
        check("correct record", s.diagnosis)
        click(s.back)
        val coco = runtime.appRuntime.patientService.listPets().single { it.name == "Ujicoco" }
        val unpaid = runtime.appRuntime.billingService.listInvoicesByPet(coco.id)
            .count { it.paymentStatus == PaymentStatus.UNPAID }
        click(s.billsTab(unpaid))
        check("bills of a pet", s.pay)
        click(s.pay)
        check("old bill payment question", s.payTitle)
        assertShows("old bill payment question", s.paymentMethod(PaymentMethod.CASH))
        click(s.payDismiss)
        clickBeside(s.pay, s.moreActions)
        click(s.voidBill)
        check("old bill cancel question", s.voidTitle)
        click(s.back)
        clickBeside(s.printReceipt, s.moreActions)
        click(s.undoPayment)
        check("old bill undo question", s.undoTitle)
        click(s.back)

        // Back leads where the user came from: the pet page as it was left, and then the search.
        click(s.visitsTitle)
        check("visits of a pet", s.openVisit)
        click(s.openVisit)
        check("visit from the pet page", s.vetNotes)
        click(s.back)
        check("back on the pet page", s.openVisit)
        click(s.back)
        check("the search is kept", s.kindAndBreed("CAT", "Persia"))

        openReports()
        check("reports", s.reportAllTime)
        click(s.menuSettings)
        check("settings", s.settingsClinicAbout)

        click(s.pricesTitle)
        check("price list", s.currencyLockedReason)
        check("price list", "Ujisteril", picture = false)
        click(s.showHiddenServices)
        check("hidden services", s.serviceHidden)
        click(s.addService)
        click(s.save)
        check("service without a name", s.message(UiMessage.SERVICE_NAME_REQUIRED))
        click(s.back)
        click(s.editService)
        check("edit service", s.editServiceTitle)
        click(s.back)
        click(s.back)

        click(s.receiptSettingsTitle)
        waitFor("the printers") { shows("Kasir") }
        check("receipt settings", s.printSample)
        val samples = (runtime.printer as FakeReceiptPrinter).sent.size
        click(s.printSample)
        waitFor("the sample") { (runtime.printer as FakeReceiptPrinter).sent.size > samples && !runtime.printing.busy }
        check("sample sent", s.message(UiMessage.SENT_TO_PRINTER))
        click(s.back)
        runtime.shell.open(Screen.ReceiptSettings(UiMessage.CLINIC_NAME_MISSING))
        check("sent to set up", s.message(UiMessage.CLINIC_NAME_MISSING))

        openEverything()
    }

    /** The search page with an empty box. The menu keeps the page that is open, so it goes elsewhere first. */
    private fun App.openPets() {
        click(s.menuReports)
        // The search is kept while the app is open, so it is emptied here.
        runtime.pets.changeQuery("")
        click(s.menuPets)
    }

    /** Every day with a visit, every visit and every pet, as far as the data goes. */
    private fun App.openEverything() {
        val visits = runtime.appRuntime.appointmentService.listAppointments()
        visits.map { it.scheduledAt.toLocalDate() }.distinct().forEachIndexed { index, day ->
            runtime.today.showDate(day)
            runtime.shell.open(Screen.Today)
            check("day $index", s.newVisit, picture = false)
        }
        visits.forEachIndexed { index, visit ->
            runtime.shell.open(Screen.VisitDetail(visit.id))
            // A cancelled one has no steps, so nothing about notes when there are none.
            val expected = if (visit.status == AppointmentStatus.CANCELLED) s.visitCancelled else s.vetNotes
            check("visit $index", expected, picture = false)
        }
        runtime.appRuntime.patientService.listPets().forEachIndexed { index, pet ->
            runtime.shell.open(Screen.PetDetail(pet.id))
            check("pet $index", s.bills, picture = false)
        }
    }
}

private const val WIDTH = 1200
private const val HEIGHT = 760

/** Both the short IDs of older data and whole UUIDs. */
private val ID = Regex("""\b(OWN|PET|APT|INV|REC|REV|HIS|SRV)-[0-9A-Z]{4,}(-[0-9A-Z]{4,})*""")
private val COMPUTER_DATE = Regex("""\d{4}-\d{1,2}-\d{1,2}|\d{1,2}/\d{1,2}/\d{2,4}|\d{1,2}T\d{2}:\d{2}""")
/** The stored codes in [text], as words of their own. */
private fun codesIn(text: String): List<String> = Regex("""[\p{L}\p{N}_]+""").findAll(text).map { it.value }.filter { it in CODES }.toList()

private val CODES: Set<String> = buildSet {
    AppointmentStatus.entries.forEach { add(it.name) }
    PaymentStatus.entries.forEach { add(it.name) }
    VisitType.entries.forEach { add(it.name) }
    ClinicService.entries.forEach { add(it.name) }
    PetSex.entries.forEach { add(it.name) }
    Species.entries.forEach { add(it.name) }
    add("OTHER")
    // QRIS, USD, A4 and A5 are also what the screen rightly says.
    PaymentMethod.entries.filter { it != PaymentMethod.QRIS }.forEach { add(it.name) }
    PaperSize.entries.filter { it.heightMm == null }.forEach { add(it.name) }
    add(Currency.IDR.name)
}

/** Every fixed text of one language. */
private fun Strings.everything(): Set<String> {
    val plain = Strings::class.java.methods
        .filter { it.name.startsWith("get") && it.parameterCount == 0 }
        .flatMap { method ->
            when (val value = method.invoke(this)) {
                is String -> listOf(value)
                is List<*> -> value.filterIsInstance<String>()
                else -> emptyList()
            }
        }
    return buildSet {
        addAll(plain)
        AppointmentStatus.entries.forEach { add(status(it)) }
        VisitType.entries.forEach { add(visitType(it)) }
        ClinicService.entries.forEach { add(service(it)) }
        PetSex.entries.forEach { add(sex(it)) }
        PaymentStatus.entries.forEach { add(billStatus(it)) }
        AppAppearance.entries.forEach { add(appearanceName(it)) }
        AppLanguage.entries.forEach { add(languageName(it)) }
        UiMessage.entries.forEach { add(message(it)) }
        PaymentMethod.entries.forEach { add(paymentMethod(it)) }
        Currency.entries.forEach { add(currencyName(it)); add(priceLabel(it)); add(currencyTitle(it)) }
        Species.entries.forEach { add(species(it.name)) }
        BackupNotice.entries.forEach { add(backupNotice(it)) }
        LOCK_MINUTES.forEach { add(minutes(it)) }
        listOf(true, false).forEach { add(noCopiesNext(it)) }
        // Without the name, date or number in the middle.
        OldData.entries.forEach { add(restoreBody("|", it).substringBefore("|").trim()) }
        listOf(restoredTo("|"), lastBackup("|")).forEach { add(it.substringBefore("|").trim()) }
    }
}

/** The app in a window of its real size, read through what a screen reader would be told. */
@OptIn(InternalComposeUiApi::class, ExperimentalComposeUiApi::class)
private class App(
    private val current: () -> DesktopRuntime,
    private val pictureFolder: String,
    /** Asked at every key and mouse event, which is dropped when this is false. */
    private val touched: () -> Boolean,
    content: @Composable () -> Unit
) : AutoCloseable {
    constructor(runtime: DesktopRuntime, pictureFolder: String = "") :
        this({ runtime }, pictureFolder, { true }, { DarcyVetApp(runtime) })

    /** The whole window, which has another runtime after a restore. */
    constructor(session: DesktopSession, pictureFolder: String) :
        this({ (session.startup as Startup.Ready).runtime }, pictureFolder, session::touched, { SessionWindow(session) })

    val runtime: DesktopRuntime get() = current()
    private val times = ClickTimes()
    private val thread = TestThread()
    private val scene = ImageComposeScene(WIDTH, HEIGHT, Density(1f), thread) {
        CompositionLocalProvider(LocalClickTimes provides times, content = content)
    }
    private var frame = 0L
    private var clock = 10_000L
    private var pictures = 0

    /** Whether [click] and [type] use only the keyboard, as someone without a mouse. */
    var byKeyboard = false

    val s: Strings get() = stringsFor(runtime.settings.settings.language)

    init {
        settle()
    }

    private fun settle() = repeat(8) { draw().close() }

    private fun draw(): Image {
        frame += 100_000_000L
        thread.catchUp()
        return scene.render(frame)
    }

    /** The nodes of the topmost window first: a question before the screen under it. */
    private fun nodes(merged: Boolean): List<List<SemanticsNode>> =
        scene.semanticsOwners.toList().reversed().map { it.getAllSemanticsNodes(mergingEnabled = merged) }

    private fun SemanticsNode.texts(): List<String> =
        config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            listOfNotNull(config.getOrNull(SemanticsProperties.EditableText)?.text) +
            config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

    private fun allTexts(): List<String> = nodes(merged = false).flatten().flatMap { it.texts() }

    private fun scroll(ticks: Float) {
        if (touched()) {
            scene.sendPointerEvent(PointerEventType.Scroll, Offset(700f, 400f), scrollDelta = Offset(0f, ticks))
        }
        settle()
    }

    /** What is where, to tell whether a scroll still moved anything. */
    private fun layout() = nodes(merged = false).flatten().map { it.texts() to it.boundsInWindow }

    /**
     * Every node from the top of the page to its end, since a long list only holds what is near the view.
     * Leaves the page scrolled to its end.
     */
    private fun wholePage(): List<SemanticsNode> {
        fun scrollWhileItMoves(ticks: Float, seen: () -> Unit) {
            repeat(200) {
                val before = layout()
                seen()
                scroll(ticks)
                if (layout() == before) return
            }
            fail("The page never stopped scrolling")
        }
        scrollWhileItMoves(-4f) {}
        val found = mutableListOf<SemanticsNode>()
        scrollWhileItMoves(4f) { found += nodes(merged = false).flatten() }
        return found
    }

    /** What the clinic typed, which is shown as typed in either language. Longest first, to be taken out whole. */
    private fun typedByTheClinic(): List<String> = with(runtime.appRuntime) {
        val owners = ownerService.listOwners().flatMap { listOf(it.fullName, it.email) }
        val pets = patientService.listPets().flatMap {
            listOf(it.name, it.species, it.breed) + it.allergies + it.medicalConditions
        }
        val visits = appointmentService.listAppointments().flatMap {
            listOf(it.reason, it.veterinarianName, it.lastChangeReason)
        }
        val records = medicalRecordService.listRecords().flatMap {
            listOf(it.diagnosis, it.treatment, it.notes, it.veterinarianName)
        }
        val services = priceListService.all().mapNotNull { (it.name as? ServiceName.Typed)?.text }
        val clinic = with(settingsRepository.load().clinic) { listOf(name, address, phone, closing) }
        (owners + pets + visits + records + services + clinic + "Darcy Vet").filterNotNull().filter { it.isNotBlank() }
            .sortedByDescending { it.length }
    }

    /** As a screen reader is told it: a page that is kept behind the lock is not shown. */
    fun shows(text: String): Boolean = nodes(merged = true).flatten().any { node -> node.texts().any { text in it } }

    fun assertShows(state: String, text: String) = assertTrue(shows(text), "$state: not on screen: $text")

    /** Wholly on screen: a press on a half hidden button scrolls it, and the release then misses. */
    private fun SemanticsNode.visible() = boundsInWindow.height >= size.height && boundsInWindow.bottom <= HEIGHT

    /** The first match in the topmost window, scrolling the screen to it when it is further down. */
    private fun find(what: String, match: (SemanticsNode) -> Boolean): SemanticsNode {
        fun look() = nodes(merged = true).firstNotNullOfOrNull { window -> window.firstOrNull(match) }
            ?.takeIf { it.visible() }
        look()?.let { return it }
        for (direction in listOf(-1f, 1f)) {
            repeat(120) {
                scroll(direction * 2f)
                look()?.let { return it }
            }
        }
        fail("Nothing to click: $what")
    }

    private fun press(at: Offset) {
        // Long enough that it is not taken for the second click of a double click.
        clock += 600
        if (touched()) scene.sendPointerEvent(PointerEventType.Move, at, timeMillis = clock)
        if (touched()) {
            scene.sendPointerEvent(PointerEventType.Press, at, timeMillis = clock, button = PointerButton.Primary)
        }
        settle()
        clock += 60
        if (touched()) {
            scene.sendPointerEvent(PointerEventType.Release, at, timeMillis = clock, button = PointerButton.Primary)
        }
        settle()
    }

    private fun SemanticsNode.clickable() = config.getOrNull(SemanticsActions.OnClick) != null &&
        config.getOrNull(SemanticsProperties.Disabled) == null

    fun canClick(label: String) = nodes(merged = true).flatten().any { it.clickable() && label in it.texts() }

    fun click(label: String) {
        if (!byKeyboard) return press(find(label) { it.clickable() && label in it.texts() }.boundsInWindow.center)
        tabTo(label) { it.clickable() && label in it.texts() }
        key(Key.Enter)
    }

    private fun key(key: Key) {
        if (touched()) scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown))
        if (touched()) scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp))
        settle()
    }

    private fun focused(): SemanticsNode? = nodes(merged = true).firstNotNullOfOrNull { window ->
        window.firstOrNull { it.config.getOrNull(SemanticsProperties.Focused) == true }
    }

    /** Presses Tab until what [match] finds has the keyboard, and checks that it is then in view. */
    private fun tabTo(what: String, match: (SemanticsNode) -> Boolean) {
        repeat(150) {
            if (focused()?.let(match) == true) {
                assertTrue(focused()!!.visible(), "$what has the keyboard but can't be seen")
                return
            }
            key(Key.Tab)
        }
        fail("Tab never gets to $what")
    }

    /** Picks [animal] from the pictures, which are one stop for Tab with the arrows to go from one to the next. */
    fun pickAnimal(animal: String) {
        if (!byKeyboard) return click(animal)
        val animals = Species.entries.map { s.species(it.name) }
        tabTo("the animals") { node -> node.texts().any { it in animals } }
        repeat(animals.indexOf(animal)) { key(Key.DirectionRight) }
        assertTrue(animal in focused()!!.texts(), "The arrows don't lead to $animal")
        key(Key.Enter)
    }

    /** The button [label] on the same line as the button [other], where each line of a list has one. */
    fun clickBeside(other: String, label: String) {
        val found = find("$label beside $other") { button ->
            button.clickable() && label in button.texts() && nodes(merged = true).flatten().any { beside ->
                beside.clickable() && other in beside.texts() &&
                    beside.boundsInWindow.center.y == button.boundsInWindow.center.y
            }
        }
        press(found.boundsInWindow.center)
    }

    /** Laporan, once it has been counted, which happens beside the window. */
    fun openReports() {
        click(s.menuReports)
        waitFor("the counted report") { runtime.reports.report != null }
    }

    /** A row that is itself clickable, found by one of the texts in it. Its left part, away from its button. */
    fun clickRow(text: String) {
        val row = find("row $text") { it.clickable() && text in it.texts() }.boundsInWindow
        press(Offset(row.left + 40f, row.center.y))
    }

    /** The button [label] inside the row that says [text]. */
    fun clickInRow(text: String, label: String) {
        val found = find("$label beside $text") { button ->
            button.clickable() && label in button.texts() && nodes(merged = true).flatten().any { row ->
                row.id != button.id && row.clickable() && text in row.texts() &&
                    row.boundsInWindow.contains(button.boundsInWindow.center)
            }
        }
        press(found.boundsInWindow.center)
    }

    private fun box(label: String) = find("box $label") {
        it.config.getOrNull(SemanticsProperties.EditableText) != null && label in it.texts()
    }

    /** Goes to the box named [label]. */
    private fun goTo(label: String) {
        if (!byKeyboard) return press(box(label).boundsInWindow.center)
        tabTo("box $label") { it.config.getOrNull(SemanticsProperties.EditableText) != null && label in it.texts() }
    }

    /** Goes to the box named [label] and types into it, replacing nothing: the box must be empty. */
    fun type(label: String, text: String) {
        goTo(label)
        enter(label, text)
    }

    /** As [type], for a box that shows a dot for each character. */
    fun typePassword(label: String, password: String) {
        goTo(label)
        enter(label, password, hidden = true)
    }

    fun replacePassword(label: String, password: String) {
        press(box(label).boundsInWindow.center)
        selectAll()
        enter(label, password, hidden = true)
    }

    fun typedIn(label: String): String? = box(label).config.getOrNull(SemanticsProperties.EditableText)?.text

    private fun enter(label: String, text: String, hidden: Boolean = false) {
        for (character in text) {
            if (!touched()) continue
            // What the desktop sends for a typed character, which is what a text box listens for.
            val typed = java.awt.event.KeyEvent(
                object : Component() {}, java.awt.event.KeyEvent.KEY_TYPED, 0L, 0, java.awt.event.KeyEvent.VK_UNDEFINED, character
            )
            scene.sendKeyEvent(
                KeyEvent(Key.Unknown, KeyEventType.Unknown, codePoint = character.code, nativeEvent = typed)
            )
        }
        settle()
        if (hidden) {
            assertEquals(text.length, typedIn(label)?.length, "Typed into $label")
            assertFalse(shows(text), "The password in $label can be read")
        } else {
            assertEquals(text, typedIn(label), "Typed into $label")
        }
    }

    /** Selects all that is in the box named [label], and types over it. */
    fun replace(label: String, text: String) {
        press(box(label).boundsInWindow.center)
        selectAll()
        enter(label, text)
    }

    private fun selectAll() {
        if (touched()) scene.sendKeyEvent(KeyEvent(Key.A, KeyEventType.KeyDown, isCtrlPressed = true))
        settle()
    }

    /** Lets work on another thread finish, such as printing. */
    fun waitFor(what: String, done: () -> Boolean) {
        val end = System.nanoTime() + 10_000_000_000L
        settle()
        while (!done()) {
            if (System.nanoTime() > end) {
                save("failed", what)
                fail("Still waiting for $what")
            }
            Thread.sleep(10)
            settle()
        }
        settle()
    }

    /** What is written right after [label]: the amount beside "Total", or under a figure of the report. */
    fun figure(label: String): String {
        val texts = allTexts()
        return texts[texts.lastIndexOf(label) + 1]
    }

    /** To the list by the side menu, answering the question about unsaved typing if it comes. */
    fun leaveToToday() {
        click(s.menuToday)
        if (shows(s.discardTitle)) click(s.discardConfirm)
    }

    fun switchTo(language: AppLanguage, appearance: AppAppearance) {
        click(s.menuSettings)
        click(s.languageTitle)
        click(s.languageName(language))
        click(s.appearanceName(appearance))
        assertEquals(language, runtime.settings.settings.language)
        assertEquals(appearance, runtime.settings.settings.appearance)
        val palette = if (appearance == AppAppearance.LIGHT) LightPalette else DarkPalette
        val corner = draw().use { it.toComposeImageBitmap().toPixelMap()[WIDTH - 5, 5] }
        assertEquals(palette.background.toArgb(), corner.toArgb(), "Background in $appearance")
    }

    /**
     * Fails unless [expected] is on screen and nothing on it is an ID, a computer date, a stored code or a text of
     * the other language. Failures name only what was found wrong, never the rest of the screen. [names] are those of
     * files and folders, which are shown as they are.
     */
    fun check(state: String, expected: String, picture: Boolean = true, names: List<String> = emptyList()) {
        settle()
        val language = runtime.settings.settings.language
        val where = "$state ($language)"
        // Saved before anything is checked, so a failure can be looked at.
        if (picture) save("${language.name.lowercase()}-${runtime.settings.settings.appearance.name.lowercase()}", state)
        assertShows(where, expected)
        val nodes = wholePage()
        val texts = nodes.flatMap { it.texts() }.map { names.fold(it) { rest, name -> rest.replace(name, " ") } }.distinct()
        val other = AppLanguage.entries.single { it != language }
        val foreign = stringsFor(other).everything() - s.everything()
        // Whole words, also inside a longer text such as a heading with a status in it.
        val foreignWords = foreign.filter { it.isNotBlank() }
            .map { it to Regex("""(?<!\p{L})${Regex.escape(it)}(?!\p{L})""") }
        // A text box holds what was typed, so only what the app wrote is searched for the other language.
        val editable = nodes.mapNotNull { it.config.getOrNull(SemanticsProperties.EditableText)?.text }.toSet()
        val typed = typedByTheClinic()
        val wrong = texts.flatMap { text ->
            val written = if (text in editable) "" else typed.fold(text) { rest, value -> rest.replace(value, " ") }
            listOfNotNull(ID.find(text)?.value, COMPUTER_DATE.find(text)?.value) +
                codesIn(written) +
                foreignWords.filter { (_, word) -> word.containsMatchIn(written) }.map { (phrase, _) -> phrase }
        }
        assertEquals(emptyList(), wrong.distinct(), "$where shows what it must not")
        // The clinic's own name is the only one, but on Bantuan.
        val names = texts.filter { "Darcy Vet" in it && it !in editable }
        val isHelp = runtime.shell.screen == Screen.Help && runtime.access.stage == AccessStage.OPEN
        if (!isHelp) assertEquals(emptyList(), names, "$where has the name of the software")
        for (failure in listOf(UiMessage.UNEXPECTED, UiMessage.LOAD_FAILED, UiMessage.LOAD_FAILED_STAY)) {
            assertTrue(!shows(s.message(failure)), "$where reports $failure")
        }
    }

    private fun save(mode: String, state: String) {
        val directory = File("build/walk/$pictureFolder$mode").apply { mkdirs() }
        draw().use { image ->
            val png = checkNotNull(image.encodeToData(EncodedImageFormat.PNG)).bytes
            File(directory, "%03d-%s.png".format(++pictures, state.replace(' ', '-'))).writeBytes(png)
        }
    }

    override fun close() = scene.close()
}
