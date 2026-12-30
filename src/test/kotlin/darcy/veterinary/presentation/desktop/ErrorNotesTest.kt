package darcy.veterinary.presentation.desktop

import androidx.compose.ui.input.key.Key
import darcy.veterinary.application.SettableTime
import darcy.veterinary.domain.model.AppointmentStatus
import darcy.veterinary.domain.model.ClinicDetails
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.infrastructure.backup.RestoreResult
import darcy.veterinary.infrastructure.backup.ThisPc
import darcy.veterinary.infrastructure.backup.copiesIn
import darcy.veterinary.infrastructure.backup.execute
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.infrastructure.database.addFillerPages
import darcy.veterinary.infrastructure.database.overwriteFillerPages
import darcy.veterinary.infrastructure.diagnostics.ErrorLog
import darcy.veterinary.infrastructure.diagnostics.Errors
import darcy.veterinary.presentation.desktop.access.AccessViewModel
import darcy.veterinary.presentation.desktop.backup.FakeFolderPicker
import darcy.veterinary.presentation.desktop.backup.RestoreFrom
import darcy.veterinary.presentation.desktop.newvisit.NewVisitViewModel
import darcy.veterinary.presentation.desktop.newvisit.OwnerFormState
import darcy.veterinary.presentation.desktop.newvisit.PetFormState
import darcy.veterinary.presentation.desktop.pets.PetDetailViewModel
import darcy.veterinary.presentation.desktop.settings.PriceListViewModel
import darcy.veterinary.presentation.desktop.settings.ReceiptSettingsViewModel
import darcy.veterinary.presentation.desktop.settings.SecurityChange
import darcy.veterinary.presentation.desktop.settings.SecurityViewModel
import darcy.veterinary.presentation.desktop.settings.ServiceForm
import darcy.veterinary.presentation.desktop.shell.Screen
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.visit.NotesForm
import darcy.veterinary.presentation.desktop.visit.VisitConfirm
import darcy.veterinary.presentation.desktop.visit.VisitPage
import darcy.veterinary.presentation.desktop.visit.VisitViewModel
import darcy.veterinary.presentation.print.FakeReceiptPrinter
import darcy.veterinary.presentation.print.ReceiptPrinting
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.LocalDateTime
import java.util.concurrent.Executor
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

/** What the error notes hold after things went wrong in the real app, on a real database file. */
class ErrorNotesTest {
    @TempDir
    lateinit var tempDir: Path

    private val s = IndonesianStrings
    private val clock = SettableTime()
    private val picker = FakeFolderPicker()
    private val printer = FakeReceiptPrinter()
    private val config by lazy { DatabaseConfig(tempDir.resolve("clinic/darcy-vet.db"), tempDir.resolve("clinic/backups")) }
    private val database get() = config.databasePath
    private val desktop by lazy { Files.createDirectories(tempDir.resolve("desktop")) }
    private val log by lazy { ErrorLog(config.logDirectory, clock) }

    private fun session(): DesktopSession {
        Files.createDirectories(config.dataDirectory)
        Errors.log = log
        return DesktopSession(
            config, printer, clock, background = { it() }, onUi = { it() }, picker = picker,
            onPc = Executor { it.run() }, onPlace = Executor { it.run() }, later = { _, _ -> }, desktop = { desktop }
        )
    }

    private val DesktopSession.runtime get() = assertIs<Startup.Ready>(startup).runtime

    private fun opened(): DesktopSession = session().apply {
        runtime.settings.saveClinicName(CLINIC)
        access { make() }
        runtime.access.confirmCode()
        runtime.backup.skipPlace()
    }

    private fun DesktopSession.access(action: AccessViewModel.() -> Unit) =
        runtime.access.run(action)

    private fun AccessViewModel.make() {
        changePassword(PASSWORD)
        changePasswordAgain(PASSWORD)
        makePassword()
    }

    @AfterTest
    fun unset() {
        Errors.log = null
    }

    /** "page" and "during" of each note. */
    private fun noted(): List<Pair<String, String>> =
        log.notes().lines().filter { " | version " in it }.map { line ->
            val parts = line.split(" | ")
            fun part(name: String) = parts.firstOrNull { it.startsWith("$name ") }?.removePrefix("$name ").orEmpty()
            part("page") to part("during")
        }

    private fun forgetNotes() {
        config.logDirectory.toFile().deleteRecursively()
        // The same error is noted again only after an hour.
        clock.advance(Duration.ofHours(2))
    }

    /** Runs [action] while [table] is gone, and puts the data back afterwards. */
    private fun without(table: String, action: () -> Unit) {
        val before = Files.readAllBytes(database)
        execute(database, "DROP TABLE $table")
        try {
            action()
        } finally {
            Files.write(database, before)
        }
    }

    private fun DesktopRuntime.petWithVisit(): Pair<String, String> = with(appRuntime) {
        val pet = patientService.registerPet(ownerService.registerOwner("Sari", "0812").id, "Mochi", "CAT").id
        pet to appointmentService.scheduleAppointment(pet, LocalDateTime.now(clock), "Bersin").id
    }

    @Test
    fun `a database error behind each page's own message is noted once, with that page's name`() {
        val session = opened()
        val (pet, visit) = session.runtime.petWithVisit()
        session.runtime.appRuntime.accessService.lockMinutes = 60
        val shell = session.runtime.shell
        fun search(screen: TestScreen, label: String) {
            screen.click(screen.buttonDescribed(label))
            screen.type("M")
        }
        // The page, the table that is gone, what is done there, and what it says.
        class Case(val screen: Screen, val table: String, val message: UiMessage, val act: (TestScreen) -> Unit = {})
        val cases = listOf(
            Case(Screen.Today, "appointments", UiMessage.LOAD_FAILED),
            Case(Screen.NewVisit(), "pets", UiMessage.LOAD_FAILED_STAY) { search(it, s.searchLabel) },
            Case(Screen.NewVisit(pet), "pets", UiMessage.LOAD_FAILED_STAY),
            Case(Screen.VisitDetail(visit), "appointments", UiMessage.LOAD_FAILED),
            Case(Screen.Pets, "pets", UiMessage.LOAD_FAILED) { search(it, s.searchLabel) },
            Case(Screen.PetDetail(pet), "pets", UiMessage.LOAD_FAILED),
            Case(Screen.Reports, "owners", UiMessage.LOAD_FAILED),
            Case(Screen.PriceList, "services", UiMessage.LOAD_FAILED),
            Case(Screen.ReceiptSettings(), "app_settings", UiMessage.LOAD_FAILED),
            // The currency's lock reads the bills.
            Case(Screen.PriceList, "invoices", UiMessage.LOAD_FAILED)
        )
        TestScreen(1200, 1400) { SessionWindow(session) }.use { screen ->
            for (case in cases) {
                val name = case.screen.javaClass.simpleName
                shell.openFromMenu(if (case.screen == Screen.Reports) Screen.Settings else Screen.Reports)
                screen.settle()
                forgetNotes()
                without(case.table) {
                    shell.openFromMenu(case.screen)
                    screen.settle()
                    screen.pass(600)
                    case.act(screen)
                    screen.settle()
                }
                assertEquals(listOf(name to ""), noted(), name)
                assertTrue(s.message(case.message) in screen.texts(), name)
                assertFalse(pet in log.notes() || visit in log.notes(), "No ID: ${log.notes()}")
            }

            // The parts of the app around the pages.
            forgetNotes()
            shell.openFromMenu(Screen.Settings)
            shell.open(Screen.Backup)
            screen.settle()
            config.backupDirectory.toFile().deleteRecursively()
            Files.writeString(config.backupDirectory, "not a folder")
            screen.click(s.backupNow)
            assertEquals(listOf("Backup" to "backup"), noted())
            Files.delete(config.backupDirectory)

            forgetNotes()
            picker.file = tempDir.resolve("gone.db")
            shell.open(Screen.Restore())
            screen.settle()
            // The folder of the copies was taken away above, which is noted as well.
            forgetNotes()
            screen.click(s.pickOtherFile)
            assertEquals(listOf("Restore" to "restore"), noted())

            forgetNotes()
            shell.openFromMenu(Screen.Security)
            screen.settle()
            screen.click(s.changePassword)
            without("app_settings") {
                screen.type(PASSWORD)
                screen.press(Key.Tab)
                screen.press(Key.Tab)
                screen.type("kata sandi baru")
                screen.press(Key.Tab)
                screen.press(Key.Tab)
                screen.type("kata sandi baru")
                screen.press(Key.Enter)
            }
            assertTrue(s.message(UiMessage.ACCESS_FAILED) in screen.texts())
            assertEquals(listOf("Security" to "access"), noted())

            forgetNotes()
            session.lock()
            screen.settle()
            without("app_settings") { session.access { changePassword(PASSWORD); unlock() } }
            assertEquals(listOf("ENTER_PASSWORD" to "access"), noted())
            session.access { unlock() }
            screen.settle()
            assertEquals("Security", log.page, "Back on the page that was open")
        }
    }

    @Test
    fun `what a new visit can only suggest or warn about is noted when it can't be read`() {
        val session = opened()
        val app = session.runtime.appRuntime
        session.runtime.shell.open(Screen.NewVisit())
        fun page() = NewVisitViewModel(app.petFinder, app.ownerService, app.patientService, app.visitService, null, clock)
        without("medical_records") { page() }
        assertEquals(listOf("NewVisit" to ""), noted())

        forgetNotes()
        val visit = page()
        visit.changeTime("23.30")
        without("appointments") { visit.changeBooking(true) }
        assertEquals(listOf("NewVisit" to ""), noted())
    }

    @Test
    fun `damage that is found without an error is noted`() {
        session()
        addFillerPages(database)
        overwriteFillerPages(database)

        assertTrue(assertIs<Startup.Ready>(session().startup).dataDamaged)

        assertEquals("startup", noted().single().second)
        assertContains(log.notes(), "DataFileDamagedException")
    }

    @Test
    fun `an error at the first start is noted with the step it was at`() {
        val session = session()
        session.runtime.settings.saveClinicName(CLINIC)
        TestScreen(1200, 760) { SessionWindow(session) }.use { screen ->
            without("app_settings") { session.access { make() } }
            screen.settle()
            assertEquals(listOf("MAKE_PASSWORD" to "access"), noted())
            session.access { make() }
            screen.settle()
            forgetNotes()
            without("app_settings") { session.access { confirmCode() } }
            assertEquals(listOf("SHOW_CODE" to "access"), noted())
        }
    }

    @Test
    fun `data that can't be opened is noted, and the report still works there`() {
        session()
        Files.write(database, ByteArray(4000) { 7 })
        val session = session()
        assertIs<Startup.Damaged>(session.startup)
        assertEquals("startup", noted().single().second)

        TestScreen(1200, 760) { SessionWindow(session) }.use { screen ->
            screen.click("Simpan laporan masalah / Save problem report")
            assertTrue("masalah-darcy-vet-2026-12-25.txt" in screen.texts())
        }
        val text = Files.readString(desktop.resolve("masalah-darcy-vet-2026-12-25.txt"))
        assertContains(text, "Data file: damaged")
        assertContains(text, "Newest migration: could not be read, org.sqlite.SQLiteException code 26")
        assertContains(text, "during startup")
    }

    @Test
    fun `a name left empty, a wrong password and a phone number in use are not noted`() {
        val session = opened()
        val app = session.runtime.appRuntime
        val (pet, _) = session.runtime.petWithVisit()
        val other = app.ownerService.registerOwner("Budi", "0899")

        val visit = NewVisitViewModel(app.petFinder, app.ownerService, app.patientService, app.visitService, null, clock)
        visit.startNewOwner()
        visit.next()
        assertEquals(UiMessage.OWNER_NAME_REQUIRED, visit.message)
        visit.changeOwner(OwnerFormState("Sari", "0812"))
        visit.changePet(PetFormState("Mochi", "CAT"))
        visit.next()
        assertNotNull(visit.phoneMatch)
        session.runtime.pets.run {
            editOwner(other)
            changeOwner(OwnerFormState("Budi", "0812"))
            saveOwner()
            assertEquals(UiMessage.PHONE_TAKEN, message)
        }
        petPage(session, pet).run {
            editOwner()
            changeOwner(OwnerFormState("", "0812"))
            save()
            assertEquals(UiMessage.OWNER_NAME_REQUIRED, message)
        }
        PriceListViewModel(app.priceListService).run {
            startAdd()
            change(ServiceForm("Grooming", "x"))
            save()
            assertEquals(UiMessage.PRICE_INVALID, message)
        }
        SecurityViewModel(app.accessService, session.runtime.work, {}).run {
            ask(SecurityChange.CODE)
            changeCurrent("salah sekali")
            confirm()
            assertEquals(UiMessage.PASSWORD_WRONG, message)
        }
        // A printer that is off is no fault of the app.
        printing(session).run {
            printSample(settings(session).copy(printerName = "Gone"), Currency.IDR, s)
            assertEquals(UiMessage.PRINTER_MISSING, message)
        }

        assertEquals("", log.notes())
    }

    private fun settings(session: DesktopSession) = session.runtime.appRuntime.settingsRepository.load()
        .copy(clinic = ClinicDetails(name = "Klinik Kusumaningrum"), printerName = "Kasir")

    private fun printing(session: DesktopSession) = with(session.runtime.appRuntime) {
        ReceiptPrinting(receiptService, printer, settingsRepository::load, background = { it() })
    }

    private fun petPage(session: DesktopSession, pet: String) = with(session.runtime.appRuntime) {
        PetDetailViewModel(
            pet, clinicWorkspaceFacade, ownerService, patientService, medicalRecordService, billingService,
            visitService, clock
        )
    }

    @Test
    fun `a day of work with made-up names, phones and notes, with errors forced at every step, leaves none of them in the report`() {
        val typed = listOf(
            "Rahmawati", "0812-7777", "rahma@contoh.id", "Bubblegum", "Axolotl", "Seafood", "Gatal di telinga",
            "drh. Wulandari", "Otitis", "Tetes telinga", "Kontrol minggu", "Scaling premium", "Salah kasir",
            "Klinik Melati Indah", "Jl. Kenanga", "Printer Meja Depan", "Folder Cadangan Rahasia", "teman-rahma",
            "kata sandi rahasia"
        )
        val session = opened()
        val app = session.runtime.appRuntime
        var forced = 0

        /** The same step twice: first the database refuses it with the typed words in its message, then it works. */
        fun <T> refused(table: String, step: () -> T): T {
            val words = typed.joinToString(" ").replace("'", "")
            val events = listOf("INSERT", "UPDATE", "DELETE")
            events.forEach {
                execute(database, "CREATE TRIGGER refuse_$it BEFORE $it ON $table BEGIN SELECT RAISE(ABORT, '$words'); END")
            }
            val before = log.notes()
            step()
            assertTrue(log.notes().length > before.length, "Nothing noted for $table, step ${++forced}")
            events.forEach { execute(database, "DROP TRIGGER refuse_$it") }
            return step()
        }

        val new = NewVisitViewModel(app.petFinder, app.ownerService, app.patientService, app.visitService, null, clock)
        session.runtime.shell.open(Screen.NewVisit())
        new.startNewOwner()
        new.changeOwner(OwnerFormState("Rahmawati", "0812-7777", "rahma@contoh.id"))
        new.changePet(PetFormState("Bubblegum", speciesIsOther = true, otherSpecies = "Axolotl", allergies = "Seafood"))
        new.changeReason("Gatal di telinga")
        new.changeVet("drh. Wulandari")
        refused("owners") { new.save() }
        val visitId = assertNotNull(new.save())
        val petId = app.patientService.listPets().single().id
        session.runtime.shell.replace(Screen.VisitDetail(visitId))

        val visit = VisitViewModel(visitId, app.visitService, app.clinicWorkspaceFacade, app.priceListService, clock)
        refused("medical_records") {
            visit.changeNotes(NotesForm("Otitis", "Tetes telinga", "Kontrol minggu", "drh. Wulandari"))
            visit.saveNotes()
        }
        refused("invoices") {
            if (visit.lines.isEmpty()) visit.add("SRV-CONSULTATION")
            visit.payLater()
        }
        refused("invoice_status_history") {
            visit.chooseMethod(PaymentMethod.CASH)
            visit.pay()
        }
        // The payment may have gone through when what follows it was refused.
        if (visit.page == VisitPage.FINISH) visit.finish()
        assertEquals(AppointmentStatus.COMPLETED, app.appointmentService.getAppointment(visitId).status)

        petPage(session, petId).run {
            refused("owners") {
                editOwner()
                changeOwner(ownerForm.copy(name = "Rahmawati K${forced++}"))
                save()
            }
        }
        PriceListViewModel(app.priceListService).run {
            refused("services") {
                if (form == null) startAdd()
                change(ServiceForm("Scaling premium", "150000"))
                save()
            }
        }
        ReceiptSettingsViewModel(
            app.settingsRepository, printer, printing(session), { Currency.IDR }, background = { it() }
        ).run {
            refused("app_settings") {
                change(
                    assertNotNull(form).copy(
                        name = "Klinik Melati Indah", address = "Jl. Kenanga", printerName = "Printer Meja Depan"
                    )
                )
                save()
            }
        }
        printer.names = listOf("Printer Meja Depan")
        printer.failure = IllegalStateException("Printer Meja Depan: Rahmawati, Bubblegum")
        printing(session).print(app.billingService.listInvoices().single().id, s)

        // Copies, to a folder and from a file whose names say more than they should.
        picker.folder = Files.writeString(tempDir.resolve("Folder Cadangan Rahasia"), "not a folder")
        session.runtime.backupPage.choosePlace("x")
        session.runtime.backupPage.usePlace()
        assertEquals(UiMessage.PLACE_UNUSABLE, session.runtime.backupPage.message)
        session.runtime.restores.page(RestoreFrom.SETTINGS).run {
            picker.file = tempDir.resolve("teman-rahma.db")
            pickFile("x")
            assertEquals(UiMessage.RESTORE_FAILED, message)
        }
        refused("app_settings") { app.accessService.runCatching { setPassword("kata sandi rahasia") }.onFailure(Errors::note) }

        session.help.save()
        val text = Files.readString(assertNotNull(session.help.saved))
        for (word in typed + listOf(petId, visitId, "RAISE", "teman", tempDir.toString())) {
            assertFalse(word.lowercase() in text.lowercase(), "$word is in the report")
        }
        assertContains(text, "SQLITE", message = "", ignoreCase = true)
        assertContains(text, "during print")
        assertContains(text, "during backup")
        assertContains(text, "during restore")
        assertContains(text, "Data file: whole")
        assertContains(text, "Second place: skipped")
        assertContains(text, "Copy on this PC: last worked 2026-12-25T09:00, the latest try did not fail")
    }

    @Test
    fun `failed copies, restores and prints are noted`() {
        val session = opened()
        val runtime = session.runtime
        val copy = copiesIn(config.backupDirectory).first().path
        Files.write(copy, ByteArray(4000) { 7 })
        assertEquals(RestoreResult.COPY_DAMAGED, runtime.backup.restoreService(config).restore(copy, ThisPc.KEEP))
        assertEquals(listOf("restore"), noted().map { it.second }.distinct())

        forgetNotes()
        config.backupDirectory.toFile().deleteRecursively()
        Files.writeString(config.backupDirectory, "not a folder")
        runtime.backup.now()
        assertEquals(listOf("backup"), noted().map { it.second }.distinct())

        forgetNotes()
        printer.failure = IllegalStateException()
        printing(session).printSample(settings(session), Currency.IDR, s)
        assertEquals(listOf("print"), noted().map { it.second })
    }
}
