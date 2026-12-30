package darcy.veterinary.presentation.desktop.access

import darcy.veterinary.application.AccessService
import darcy.veterinary.application.Attempt
import darcy.veterinary.application.ReceiptService
import darcy.veterinary.application.SettableTime
import darcy.veterinary.domain.model.AccessState
import darcy.veterinary.domain.model.ClinicDetails
import darcy.veterinary.domain.model.PaperSize
import darcy.veterinary.domain.model.clinicName
import darcy.veterinary.infrastructure.memory.InMemoryAccessRepository
import darcy.veterinary.infrastructure.memory.InMemorySettingsRepository
import darcy.veterinary.infrastructure.security.SecretHasher
import darcy.veterinary.presentation.desktop.SlowWork
import darcy.veterinary.presentation.desktop.settings.SecurityChange
import darcy.veterinary.presentation.desktop.settings.SecurityViewModel
import darcy.veterinary.presentation.desktop.text.EnglishStrings
import darcy.veterinary.presentation.desktop.text.IndonesianStrings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.today.TodayFixture
import darcy.veterinary.presentation.print.FakeReceiptPrinter
import darcy.veterinary.presentation.print.ReceiptPrinting
import darcy.veterinary.presentation.print.text
import darcy.veterinary.repository.AccessRepository
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val PASSWORD = "rahasia"

class AccessViewModelTest {
    private class Repository : AccessRepository {
        private val stored = InMemoryAccessRepository()
        var fullDisk = false
        override fun load() = stored.load()
        override fun save(state: AccessState) {
            if (fullDisk) throw IllegalStateException("disk full")
            stored.save(state)
        }
    }

    private val repository = Repository()
    private val clock = SettableTime()
    private val service = AccessService(repository, SecretHasher(rounds = 1), clock)
    private val settings = InMemorySettingsRepository()
    private val printer = FakeReceiptPrinter()

    /** The time the wait goes by. */
    private var nanos = 0L

    private fun pass(seconds: Long) {
        clock.advance(Duration.ofSeconds(seconds))
        nanos += seconds * 1_000_000_000
    }

    /** Work that was started, when a test holds it back. */
    private val held = mutableListOf<() -> Unit>()
    private var holding = false
    private val work = SlowWork({ if (holding) held += it else it() }, { it() })

    private fun finish() = held.toList().also { held.clear() }.forEach { it() }

    /** A full disk, for the clinic's name. */
    private var nameFails = false

    private fun saveName(name: String): Boolean {
        if (nameFails) return false
        settings.save(settings.load().let { it.copy(clinic = it.clinic.copy(name = name)) })
        return true
    }

    /** With [name] as the clinic's name, or the one it has; empty for a clinic that has none yet. */
    private fun viewModel(
        name: String? = null, offer: RestoreOffer = RestoreOffer.NONE, damaged: Boolean = false
    ): AccessViewModel {
        saveName(name ?: settings.load().clinic.name.ifBlank { "Klinik Uji" })
        val clinic = TodayFixture()
        val printing = ReceiptPrinting(
            ReceiptService(clinic.billing, clinic.patients, clinic.owners), printer, settings::load,
            background = { it() }
        )
        return AccessViewModel(
            service, work, CodePrinter(settings, printer, printing, work),
            readClinicName = { clinicName(settings.load().clinic.name) }, writeClinicName = ::saveName,
            wait = TryWait { nanos }, restoreOffer = offer, dataDamaged = damaged
        )
    }

    /** With a password, a confirmed code, and locked. Also gives the code. */
    private fun locked(): Pair<AccessViewModel, String> {
        service.setPassword(PASSWORD)
        val code = service.newCode()
        service.confirmCode()
        return viewModel() to code
    }

    private fun AccessViewModel.type(password: String, again: String = "") {
        changePassword(password)
        changePasswordAgain(again)
    }

    private fun AccessViewModel.wrongTries(count: Int) = repeat(count) {
        changePassword("salah!")
        unlock()
    }

    @Test
    fun `a first password that is too short or typed differently is refused, and what was typed stays`() {
        val viewModel = viewModel()

        viewModel.type("12345", "12345")
        viewModel.makePassword()
        assertEquals(UiMessage.PASSWORD_TOO_SHORT, viewModel.message)

        viewModel.type(PASSWORD, "Rahasia")
        assertNull(viewModel.message)
        viewModel.makePassword()
        assertEquals(UiMessage.PASSWORDS_DIFFER, viewModel.message)
        assertEquals(PASSWORD, viewModel.password)
        assertEquals(AccessStage.MAKE_PASSWORD, viewModel.stage)
        assertFalse(service.hasPassword)
    }

    @Test
    fun `an accent typed apart doesn't make a password long enough`() {
        val viewModel = viewModel()

        viewModel.type("cafe\u03011", "cafe\u03011")
        viewModel.makePassword()

        assertEquals(UiMessage.PASSWORD_TOO_SHORT, viewModel.message)
        assertFalse(service.hasPassword)
    }

    private fun AccessViewModel.name(typed: String) {
        changeName(typed)
        saveName()
    }

    @Test
    fun `a new clinic types its name first, then the password, and the restore is offered on that first page`() {
        val viewModel = viewModel("", RestoreOffer.OFFERED)
        assertEquals(AccessStage.CLINIC_NAME, viewModel.stage)
        assertTrue(viewModel.offersRestore)

        viewModel.name("  Klinik   Melati ")

        assertEquals("Klinik Melati", settings.load().clinic.name)
        assertEquals("", viewModel.typedName)
        assertEquals(AccessStage.MAKE_PASSWORD, viewModel.stage)
        assertFalse(viewModel.offersRestore, "it was on the page before")
        viewModel.type(PASSWORD, PASSWORD)
        viewModel.makePassword()
        assertEquals(AccessStage.SHOW_CODE, viewModel.stage)
    }

    @Test
    fun `a clinic with a name for receipts is not asked`() {
        val new = viewModel("Klinik Melati", RestoreOffer.OFFERED)
        assertEquals(AccessStage.MAKE_PASSWORD, new.stage)
        assertTrue(new.offersRestore, "its first page")

        val (updated, _) = locked()
        updated.changePassword(PASSWORD)
        updated.unlock()
        assertEquals(AccessStage.OPEN, updated.stage)
    }

    @Test
    fun `one without is asked after the password, and can't go on without`() {
        service.setPassword(PASSWORD)
        val viewModel = viewModel("", RestoreOffer.OFFERED)
        assertEquals(AccessStage.ENTER_PASSWORD, viewModel.stage)
        viewModel.changePassword(PASSWORD)
        viewModel.unlock()

        assertEquals(AccessStage.CLINIC_NAME, viewModel.stage)
        assertNull(viewModel.code, "no code before the name")
        assertFalse(viewModel.offersRestore, "nobody replaces the data of a clinic with a password here")
        viewModel.saveName()
        assertEquals(AccessStage.CLINIC_NAME, viewModel.stage)
        assertEquals(UiMessage.CLINIC_NAME_EMPTY, viewModel.message)

        viewModel.name("Klinik Melati")

        assertEquals(AccessStage.SHOW_CODE, viewModel.stage)
        assertNotNull(viewModel.code)
    }

    @Test
    fun `spaces only is no name`() {
        val viewModel = viewModel(" \u00a0 ")
        assertEquals(AccessStage.CLINIC_NAME, viewModel.stage)

        viewModel.name("  \t \u00a0\u3000 ")

        assertEquals(UiMessage.CLINIC_NAME_EMPTY, viewModel.message)
        assertEquals(AccessStage.CLINIC_NAME, viewModel.stage)
    }

    @Test
    fun `a name is at most 80 characters, and an emoji counts as one and is never cut in half`() {
        val viewModel = viewModel("")

        viewModel.changeName("a".repeat(79) + "\uD83D\uDC36\uD83D\uDC31")
        assertEquals("a".repeat(79) + "\uD83D\uDC36", viewModel.typedName)

        viewModel.changeName("Klinik ")
        assertEquals("Klinik ", viewModel.typedName, "the space before the next word stays")
    }

    @Test
    fun `a name that can't be saved says so and can be tried again`() {
        val viewModel = viewModel("")
        nameFails = true

        viewModel.name("Klinik Melati")

        assertEquals(UiMessage.ACCESS_FAILED, viewModel.message)
        assertEquals("Klinik Melati", viewModel.typedName)
        assertEquals(AccessStage.CLINIC_NAME, viewModel.stage)
        nameFails = false
        viewModel.saveName()
        assertEquals(AccessStage.MAKE_PASSWORD, viewModel.stage)
    }

    @Test
    fun `the name step of an unlocked clinic can be locked, and keeps what was typed`() {
        service.setPassword(PASSWORD)
        val viewModel = viewModel("")
        viewModel.changePassword(PASSWORD)
        viewModel.unlock()
        viewModel.changeName("Klinik Mel")

        viewModel.lock()
        assertEquals(AccessStage.ENTER_PASSWORD, viewModel.stage)
        viewModel.saveName()
        assertEquals("", settings.load().clinic.name, "nothing is saved while locked")
        viewModel.changePassword(PASSWORD)
        viewModel.unlock()

        assertEquals(AccessStage.CLINIC_NAME, viewModel.stage)
        assertEquals("Klinik Mel", viewModel.typedName)
    }

    /** A clinic with a password and no name, unlocked. */
    private fun nameless(damaged: Boolean = false): AccessViewModel {
        service.setPassword(PASSWORD)
        return viewModel("", damaged = damaged).apply {
            changePassword(PASSWORD)
            unlock()
        }
    }

    @Test
    fun `with damaged data the damaged page comes before the name, and the name after it`() {
        val viewModel = nameless(damaged = true)
        assertEquals(AccessStage.DATA_DAMAGED, viewModel.stage)

        viewModel.continueDamaged()

        assertEquals(AccessStage.CLINIC_NAME, viewModel.stage)
        viewModel.name("Klinik Melati")
        assertEquals(AccessStage.SHOW_CODE, viewModel.stage)
        assertNotNull(viewModel.code)
    }

    @Test
    fun `Lanjutkan dulu comes only after a name could not be saved`() {
        val viewModel = nameless()
        assertFalse(viewModel.canContinue)
        viewModel.continueForNow()
        assertEquals(AccessStage.CLINIC_NAME, viewModel.stage)
        viewModel.name("  ")
        assertFalse(viewModel.canContinue, "an empty name")

        nameFails = true
        viewModel.name("Klinik Melati")
        assertEquals(UiMessage.ACCESS_FAILED, viewModel.message)
        assertTrue(viewModel.canContinue)
        viewModel.changeName("")
        assertTrue(viewModel.canContinue, "the box emptied")
        viewModel.saveName()
        assertEquals(UiMessage.CLINIC_NAME_EMPTY, viewModel.message)
        assertTrue(viewModel.canContinue, "an empty name again")

        viewModel.name("Klinik Melati")
        nameFails = false
        viewModel.saveName()
        assertEquals(AccessStage.SHOW_CODE, viewModel.stage)
        assertFalse(viewModel.canContinue, "not carried to the code's page")
    }

    @Test
    fun `going on without a name stores nothing, lasts through locking, and it is asked again next time`() {
        val viewModel = nameless()
        nameFails = true
        viewModel.name("Klinik Melati")

        viewModel.continueForNow()

        assertEquals(AccessStage.SHOW_CODE, viewModel.stage)
        assertNotNull(viewModel.code)
        assertEquals("", viewModel.clinicName)
        assertEquals("", viewModel.typedName)
        assertNull(viewModel.message)
        assertFalse(viewModel.canContinue)
        viewModel.confirmCode()
        assertEquals(AccessStage.OPEN, viewModel.stage)

        viewModel.lock()
        viewModel.changePassword(PASSWORD)
        viewModel.unlock()
        assertEquals(AccessStage.OPEN, viewModel.stage)

        val next = viewModel("")
        next.changePassword(PASSWORD)
        next.unlock()
        assertEquals(AccessStage.CLINIC_NAME, next.stage)
    }

    @Test
    fun `a first start can't go on without a name, also when it can't be saved`() {
        val viewModel = viewModel("")
        nameFails = true

        viewModel.name("Klinik Melati")

        assertEquals(UiMessage.ACCESS_FAILED, viewModel.message)
        assertFalse(viewModel.canContinue)
        viewModel.continueForNow()
        assertEquals(AccessStage.CLINIC_NAME, viewModel.stage)
    }

    @Test
    fun `the boxes are empty once the password is made`() {
        val viewModel = viewModel()
        viewModel.type(PASSWORD, PASSWORD)
        viewModel.makePassword()

        assertEquals(AccessStage.SHOW_CODE, viewModel.stage)
        assertEquals("" to "", viewModel.password to viewModel.passwordAgain)
        assertEquals(Attempt.Right, service.tryCode(assertNotNull(viewModel.code)))
    }

    @Test
    fun `a double click on Buka tries once`() {
        val (viewModel, _) = locked()
        holding = true
        viewModel.changePassword("salah!")

        viewModel.unlock()
        viewModel.unlock()
        assertTrue(viewModel.busy)
        assertEquals(1, held.size)
        finish()
        // Also when the second click comes after the answer.
        viewModel.unlock()

        assertEquals(0, held.size)
        assertEquals(1, repository.load().failures)
    }

    @Test
    fun `the box is emptied after a wrong try`() {
        val (viewModel, _) = locked()

        viewModel.wrongTries(1)

        assertEquals("", viewModel.password)
        assertEquals(UiMessage.PASSWORD_WRONG, viewModel.message)
        assertEquals(AccessStage.ENTER_PASSWORD, viewModel.stage)
        viewModel.changePassword(PASSWORD)
        assertNull(viewModel.message)
        viewModel.unlock()
        assertEquals(AccessStage.OPEN, viewModel.stage)
        assertEquals("", viewModel.password)
    }

    @Test
    fun `after 5 wrong tries it counts down, keeps what is typed, and tries nothing meanwhile`() {
        val (viewModel, _) = locked()
        viewModel.wrongTries(5)
        assertNull(viewModel.wait.seconds)

        viewModel.changePassword(PASSWORD)
        viewModel.unlock()

        assertEquals(30, viewModel.wait.seconds)
        assertEquals(PASSWORD, viewModel.password)
        assertFalse(viewModel.canTry)
        pass(29)
        viewModel.unlock()
        assertEquals(AccessStage.ENTER_PASSWORD, viewModel.stage)
        assertEquals(1, viewModel.wait.seconds)
        pass(1)
        viewModel.unlock()
        assertEquals(AccessStage.OPEN, viewModel.stage)
    }

    @Test
    fun `Lupa kata sandi leads through the code to a new password and a new code`() {
        val (viewModel, code) = locked()
        viewModel.forgot()
        assertEquals(ForgottenStep.CODE, viewModel.forgotten)

        viewModel.changeCode("AAAA-AAAA-AAAA-AAAA")
        viewModel.checkCode()
        assertEquals(UiMessage.CODE_WRONG, viewModel.message)
        assertEquals(1, repository.load().failures)

        viewModel.changeCode(code.lowercase().replace("-", " "))
        viewModel.checkCode()
        assertEquals(ForgottenStep.NEW_PASSWORD, viewModel.forgotten)
        assertEquals(Attempt.Right, service.tryPassword(PASSWORD), "nothing has changed yet")

        viewModel.type("12345", "12345")
        viewModel.resetPassword()
        assertEquals(UiMessage.PASSWORD_TOO_SHORT, viewModel.message)
        viewModel.type("kata baru", "kata baru")
        viewModel.resetPassword()

        assertEquals(AccessStage.SHOW_CODE, viewModel.stage)
        assertNull(viewModel.forgotten)
        assertEquals("", viewModel.typedCode)
        val newCode = assertNotNull(viewModel.code)
        assertNotEquals(code, newCode)
        assertEquals(Attempt.Wrong, service.tryCode(code))
        assertEquals(Attempt.Wrong, service.tryPassword(PASSWORD))
        assertEquals(Attempt.Right, service.tryPassword("kata baru"))
        viewModel.confirmCode()
        assertEquals(AccessStage.OPEN, viewModel.stage)
    }

    @Test
    fun `going back from a forgotten password empties the boxes, and an empty try isn't counted`() {
        val (viewModel, _) = locked()
        viewModel.unlock()
        viewModel.forgot()
        viewModel.changeCode(" ")
        viewModel.checkCode()
        viewModel.changeCode("AAAA")

        viewModel.backToPassword()

        assertNull(viewModel.forgotten)
        assertEquals("", viewModel.typedCode)
        assertEquals(0, repository.load().failures)
    }

    @Test
    fun `an error becomes a plain message, and trying again works`() {
        repository.fullDisk = true
        val viewModel = viewModel()
        viewModel.type(PASSWORD, PASSWORD)
        viewModel.makePassword()
        assertEquals(UiMessage.ACCESS_FAILED, viewModel.message)
        assertEquals(AccessStage.MAKE_PASSWORD, viewModel.stage)

        repository.fullDisk = false
        viewModel.makePassword()
        val code = viewModel.code
        repository.fullDisk = true
        viewModel.confirmCode()
        assertEquals(UiMessage.ACCESS_FAILED, viewModel.message)
        assertEquals(AccessStage.SHOW_CODE, viewModel.stage)
        assertEquals(code, viewModel.code)

        repository.fullDisk = false
        viewModel.confirmCode()
        assertEquals(AccessStage.OPEN, viewModel.stage)
    }

    @Test
    fun `a code that can't be made can be asked for again`() {
        service.setPassword(PASSWORD)
        val viewModel = viewModel()
        repository.fullDisk = true
        viewModel.changePassword(PASSWORD)
        viewModel.unlock()
        assertEquals(AccessStage.SHOW_CODE, viewModel.stage)
        assertNull(viewModel.code)
        assertEquals(UiMessage.ACCESS_FAILED, viewModel.message)
        // Nothing to confirm, or nobody would have a code.
        viewModel.confirmCode()
        assertEquals(AccessStage.SHOW_CODE, viewModel.stage)

        repository.fullDisk = false
        viewModel.prepareCode()

        assertNotNull(viewModel.code)
        assertNull(viewModel.message)
    }

    /** "Buat kode baru" in Pengaturan, with the right password. */
    private fun askForNewCode(access: AccessViewModel) =
        SecurityViewModel(service, work, onNewCode = access::replaceCode).apply {
            ask(SecurityChange.CODE)
            changeCurrent(PASSWORD)
            confirm()
        }

    /** From nothing to the open app. */
    private fun firstStart(): AccessViewModel = viewModel(offer = RestoreOffer.OFFERED).apply {
        type(PASSWORD, PASSWORD)
        makePassword()
        assertEquals(2, setupStep, "the code is the third of the four steps")
        // Not over by locking in the middle of it.
        lock()
        changePassword(PASSWORD)
        unlock()
        assertEquals(2, setupStep)
        confirmCode()
        assertEquals(AccessStage.OPEN, stage)
    }

    @Test
    fun `a new code after the first start doesn't bring its four steps back`() {
        val viewModel = firstStart()
        askForNewCode(viewModel)
        assertEquals(AccessStage.SHOW_CODE, viewModel.stage)
        assertNull(viewModel.setupStep)
    }

    @Test
    fun `a password reset after the first start doesn't bring its four steps back`() {
        val viewModel = firstStart()
        val code = service.newCode()
        service.confirmCode()
        viewModel.lock()
        viewModel.forgot()
        viewModel.changeCode(code)
        viewModel.checkCode()
        viewModel.type("baru-sekali", "baru-sekali")
        viewModel.resetPassword()
        assertEquals(AccessStage.SHOW_CODE, viewModel.stage)
        assertNull(viewModel.setupStep)
    }

    @Test
    fun `Buat kode baru that can't be saved stays in Pengaturan, and the old code still works`() {
        val (viewModel, code) = locked()
        viewModel.changePassword(PASSWORD)
        viewModel.unlock()
        repository.fullDisk = true

        val security = askForNewCode(viewModel)

        assertEquals(AccessStage.OPEN, viewModel.stage)
        assertEquals(UiMessage.ACCESS_FAILED, security.message)
        assertEquals(SecurityChange.CODE, security.asking)
        assertEquals(Attempt.Right, service.tryCode(code))

        repository.fullDisk = false
        security.confirm()
        assertNull(security.asking)
        assertEquals(AccessStage.SHOW_CODE, viewModel.stage)
        assertEquals(Attempt.Right, service.tryCode(assertNotNull(viewModel.code)))
        assertEquals(Attempt.Wrong, service.tryCode(code))
    }

    /** The right password, on a full disk and with a code that was never confirmed. */
    private fun stuckAtCode(): AccessViewModel {
        service.setPassword(PASSWORD)
        repository.fullDisk = true
        return viewModel().apply {
            changePassword(PASSWORD)
            unlock()
        }
    }

    @Test
    fun `a code that can't be saved doesn't keep the clinic from its records, in this session only`() {
        val viewModel = stuckAtCode()
        assertEquals(AccessStage.SHOW_CODE, viewModel.stage)
        assertTrue(viewModel.canContinue)

        viewModel.continueForNow()
        assertEquals(AccessStage.OPEN, viewModel.stage)
        assertFalse(service.codeConfirmed)

        // Also once saving works again.
        repository.fullDisk = false
        viewModel.lock()
        assertEquals(AccessStage.ENTER_PASSWORD, viewModel.stage)
        viewModel.changePassword(PASSWORD)
        viewModel.unlock()
        assertEquals(AccessStage.OPEN, viewModel.stage)

        val next = viewModel()
        next.changePassword(PASSWORD)
        next.unlock()
        assertEquals(AccessStage.SHOW_CODE, next.stage)
        assertNotNull(next.code)
    }

    @Test
    fun `a confirmation that can't be saved may be left for now too`() {
        service.setPassword(PASSWORD)
        val viewModel = viewModel()
        viewModel.changePassword(PASSWORD)
        viewModel.unlock()
        val code = assertNotNull(viewModel.code)
        repository.fullDisk = true

        viewModel.confirmCode()
        assertTrue(viewModel.canContinue)
        viewModel.continueForNow()

        assertEquals(AccessStage.OPEN, viewModel.stage)
        assertNull(viewModel.code)
        assertFalse(service.codeConfirmed)
        assertEquals(Attempt.Right, service.tryCode(code), "what was written down works")
    }

    @Test
    fun `Lanjutkan dulu is not offered when saving works`() {
        service.setPassword(PASSWORD)
        val viewModel = viewModel()
        viewModel.changePassword(PASSWORD)
        viewModel.unlock()
        assertFalse(viewModel.canContinue)
        viewModel.continueForNow()
        assertEquals(AccessStage.SHOW_CODE, viewModel.stage)

        val stuck = stuckAtCode()
        repository.fullDisk = false
        stuck.prepareCode()
        assertFalse(stuck.canContinue)
        stuck.continueForNow()
        assertEquals(AccessStage.SHOW_CODE, stuck.stage)
    }

    @Test
    fun `a code made or a password reset after Lanjutkan dulu shows its code again`() {
        val viewModel = stuckAtCode()
        viewModel.continueForNow()
        repository.fullDisk = false

        askForNewCode(viewModel)
        assertEquals(AccessStage.SHOW_CODE, viewModel.stage)
        val code = assertNotNull(viewModel.code)
        repository.fullDisk = true
        viewModel.confirmCode()
        viewModel.continueForNow()
        repository.fullDisk = false
        viewModel.lock()
        viewModel.forgot()
        viewModel.changeCode(code)
        viewModel.checkCode()
        viewModel.type("kata baru", "kata baru")
        viewModel.resetPassword()

        assertEquals(AccessStage.SHOW_CODE, viewModel.stage)
        assertNotNull(viewModel.code)
    }

    @Test
    fun `the same wrong code is tried once, until it is changed`() {
        val (viewModel, _) = locked()
        viewModel.forgot()
        viewModel.changeCode("AAAA")

        repeat(3) { viewModel.checkCode() }
        assertEquals(1, repository.load().failures)
        assertEquals(UiMessage.CODE_WRONG, viewModel.message)

        viewModel.changeCode("AAAB")
        repeat(3) { viewModel.checkCode() }
        assertEquals(2, repository.load().failures)
    }

    @Test
    fun `a code that arrives after locking isn't kept, and the next one is the one that works`() {
        service.setPassword(PASSWORD)
        val viewModel = viewModel()
        viewModel.changePassword(PASSWORD)
        holding = true
        viewModel.unlock()
        finish()
        viewModel.lock()
        finish()

        assertNull(viewModel.code)
        assertEquals(AccessStage.ENTER_PASSWORD, viewModel.stage)
        holding = false
        viewModel.changePassword(PASSWORD)
        viewModel.unlock()
        assertEquals(Attempt.Right, service.tryCode(assertNotNull(viewModel.code)))
    }

    @Test
    fun `a failed print of the code doesn't stop Sudah saya simpan`() {
        settings.save(settings.load().copy(printerName = "Kasir"))
        printer.failure = IllegalStateException("jam")
        val viewModel = viewModel()
        viewModel.type(PASSWORD, PASSWORD)
        viewModel.makePassword()

        viewModel.codePrinter.print(viewModel.code!!, IndonesianStrings)
        assertEquals(UiMessage.PRINT_FAILED, viewModel.codePrinter.message)
        assertFalse(viewModel.codePrinter.choosing)
        // The next press offers another printer.
        viewModel.codePrinter.print(viewModel.code!!, IndonesianStrings)
        assertTrue(viewModel.codePrinter.choosing)
        assertEquals("Kasir", viewModel.codePrinter.chosen)

        viewModel.confirmCode()
        assertEquals(AccessStage.OPEN, viewModel.stage)
    }

    @Test
    fun `Cetak with the clinic's printer prints the code at once, without a clinic name`() {
        settings.save(settings.load().copy(printerName = "Kantor", paper = PaperSize.A5))
        val viewModel = viewModel()
        viewModel.type(PASSWORD, PASSWORD)
        viewModel.makePassword()

        viewModel.codePrinter.print(viewModel.code!!, IndonesianStrings)

        val (page, name) = printer.sent.single()
        assertEquals("Kantor", name)
        assertTrue(viewModel.code!! in page.text().replace("\n", ""))
        assertEquals(UiMessage.SENT_TO_PRINTER, viewModel.codePrinter.message)
        // What was said belongs to that code only.
        viewModel.lock()
        viewModel.changePassword(PASSWORD)
        viewModel.unlock()
        assertNull(viewModel.codePrinter.message)
    }

    @Test
    fun `Cetak without a printer offers the list and paper sizes, and saves the choice`() {
        val clinic = ClinicDetails(name = "Klinik Melati")
        settings.save(settings.load().copy(clinic = clinic))
        val viewModel = viewModel()
        viewModel.type(PASSWORD, PASSWORD)
        viewModel.makePassword()
        val codePrinter = viewModel.codePrinter
        val code = viewModel.code!!

        codePrinter.print(code, EnglishStrings)
        assertTrue(codePrinter.choosing)
        assertEquals(listOf("Kasir", "Kantor"), codePrinter.printers)
        codePrinter.print(code, EnglishStrings)
        assertEquals(UiMessage.PRINTER_NOT_CHOSEN, codePrinter.message)
        assertTrue(printer.sent.isEmpty())

        codePrinter.choosePrinter("Kantor")
        assertNull(codePrinter.message)
        codePrinter.choosePaper(PaperSize.MM58)
        codePrinter.print(code, EnglishStrings)

        assertEquals("Kantor", printer.sent.single().second)
        assertEquals("Kantor", settings.load().printerName)
        assertEquals(PaperSize.MM58, settings.load().paper)
        assertEquals(clinic, settings.load().clinic)
        assertEquals(UiMessage.SENT_TO_PRINTER, codePrinter.message)
    }

    @Test
    fun `without any printer Cetak looks again each time`() {
        printer.names = emptyList()
        val viewModel = viewModel()
        viewModel.type(PASSWORD, PASSWORD)
        viewModel.makePassword()
        val codePrinter = viewModel.codePrinter
        codePrinter.print(viewModel.code!!, IndonesianStrings)
        assertTrue(codePrinter.printers.isEmpty())

        printer.names = listOf("Baru")
        codePrinter.print(viewModel.code!!, IndonesianStrings)

        assertEquals(listOf("Baru"), codePrinter.printers)
        assertNull(codePrinter.message)
    }
}
