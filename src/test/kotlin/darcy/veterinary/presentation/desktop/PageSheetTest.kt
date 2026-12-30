package darcy.veterinary.presentation.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.dp
import darcy.veterinary.domain.model.AppAppearance
import darcy.veterinary.domain.model.AppLanguage
import darcy.veterinary.domain.model.ClinicDetails
import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.Money
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.PaymentStatus
import darcy.veterinary.domain.model.PetSex
import darcy.veterinary.domain.model.ServiceName
import darcy.veterinary.domain.model.Species
import darcy.veterinary.domain.model.VisitType
import darcy.veterinary.domain.model.toItem
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.presentation.desktop.access.AccessStage
import darcy.veterinary.presentation.desktop.backup.FakeFolderPicker
import darcy.veterinary.presentation.desktop.shell.Screen
import darcy.veterinary.presentation.desktop.text.Strings
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.presentation.desktop.text.formatMoney
import darcy.veterinary.presentation.desktop.text.shortenedPath
import darcy.veterinary.presentation.desktop.text.stringsFor
import darcy.veterinary.presentation.desktop.today.SettableClock
import darcy.veterinary.presentation.print.FakeReceiptPrinter
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate
import java.time.LocalTime
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.io.TempDir

/**
 * Every page in the smallest window, with names as long as they come and a day of 40 visits, at each of Windows'
 * common scalings and in both modes. On none of them may a text be torn off or drawn over another, may a time have the
 * other language's mark, or may "Darcy Vet" stand, but on Bantuan. For a person to look at, build/sheet has each page
 * and an overview of all.
 */
class PageSheetTest {
    @TempDir
    lateinit var tempDir: Path

    private val clock = SettableClock("2026-03-10T10:20")
    private val today: LocalDate get() = LocalDate.now(clock)

    companion object {
        /** Only this run's pictures are left to look at. */
        @BeforeAll
        @JvmStatic
        fun clearPictures() {
            File("build/sheet").deleteRecursively()
        }
    }

    @Test
    fun `at 100 percent, in Indonesian`() = everyPage(AppLanguage.INDONESIAN, 1f)

    @Test
    fun `at 125 percent, in Indonesian`() = everyPage(AppLanguage.INDONESIAN, 1.25f)

    @Test
    fun `at 150 percent, in Indonesian`() = everyPage(AppLanguage.INDONESIAN, 1.5f)

    @Test
    fun `at 100 percent, in English`() = everyPage(AppLanguage.ENGLISH, 1f)

    @Test
    fun `a text that is torn off, or that is over another, is noticed`() {
        TestScreen(400, 300) {
            Box(Modifier.fillMaxSize()) {
                Text("Klinik Hewan Melati", Modifier.width(40.dp), maxLines = 1)
                Text("Hari Ini", Modifier.offset(y = 100.dp))
                Text("Laporan", Modifier.offset(x = 10.dp, y = 105.dp))
            }
        }.use {
            assertEquals(listOf("Klinik Hewan Melati"), it.tornTexts())
            assertEquals(listOf("[Hari Ini] over [Laporan]"), it.textsOverEachOther())
        }
    }

    @Test
    fun `a text without room, or cut by what it stands in or by the window, is noticed, but not one that is scrolled`() {
        TestScreen(400, 300) {
            Box(Modifier.fillMaxSize()) {
                Text("tanpa tinggi", Modifier.height(0.dp))
                Box(Modifier.offset(y = 50.dp).size(200.dp, 8.dp).clipToBounds()) {
                    Text("dipotong", Modifier.wrapContentHeight(Alignment.Top, unbounded = true))
                }
                Text("di tepi", Modifier.offset(x = 370.dp, y = 100.dp))
                Text("di luar", Modifier.offset(y = 400.dp))
                Text("utuh", Modifier.offset(y = 100.dp))
                Column(Modifier.offset(y = 150.dp).height(60.dp).verticalScroll(rememberScrollState())) {
                    repeat(9) { Text("baris $it") }
                }
            }
        }.use {
            assertEquals(listOf("di luar", "di tepi", "dipotong", "tanpa tinggi"), it.hiddenTexts().sorted())
        }
    }

    /** Otherwise Enter would only bring it into view there, and a first press would seem to do nothing. */
    @Test
    fun `where Tab stops is in view on every page`() = everyPage(AppLanguage.INDONESIAN, 1f, stops = 14)

    /** With [stops], that many stops of Tab are looked at on each page. */
    private fun everyPage(language: AppLanguage, scaling: Float, stops: Int = 0) {
        val clinic = clinic()
        val wrong = AppAppearance.entries.take(if (stops > 0) 1 else 2).flatMap { appearance ->
            val percent = (scaling * 100).toInt()
            val name = "${stringsFor(language).languageName(language).lowercase()}-$percent-${appearance.name.lowercase()}"
            Sheet(if (stops > 0) "tab-$name" else name, stringsFor(language), stops).run {
                val start = runtime("start-${appearance.name}").also { it.lookLike(language, appearance) }
                screenAt(scaling, appearance) { DarcyVetApp(start) }.use { firstStart(start, it) }
                clinic.runtime.lookLike(language, appearance)
                screenAt(scaling, appearance) { DarcyVetApp(clinic.runtime) }.use { pages(clinic, it) }
                finish()
            }
        }
        assertEquals("", wrong.joinToString("\n"))
    }

    private fun screenAt(scaling: Float, appearance: AppAppearance, content: @Composable () -> Unit) =
        TestScreen((WIDTH * scaling).toInt(), (HEIGHT * scaling).toInt(), scaling, appearance, content)

    /** What was drawn in one language, mode and scaling, and what was wrong with it. */
    private inner class Sheet(private val name: String, val s: Strings, private val stops: Int) {
        private val directory = File("build/sheet/$name")
        private val files = mutableListOf<File>()
        private val wrong = mutableListOf<String>()

        /**
         * [shows] is a text that is only there, and wholly in view, when the page is as it should be. [names] are those
         * of files and folders, which are shown as they are.
         */
        fun TestScreen.page(state: String, shows: String, about: Boolean = false, names: List<String> = emptyList()) {
            settle()
            files += directory.resolve("%02d-%s.png".format(files.size + 1, state)).also { save(it) }
            val otherMark = if (s.timeMark == '.') ':' else '.'
            val time = Regex("""(?<![\d.])([01]\d|2[0-3])${Regex.escape(otherMark.toString())}[0-5]\d(?![\d.])""")
            val texts = texts().map { names.fold(it) { rest, name -> rest.replace(name, "") } }
            val failures = listOf(UiMessage.LOAD_FAILED, UiMessage.LOAD_FAILED_STAY, UiMessage.UNEXPECTED).map(s::message)
            val bad = listOf("not in view: $shows").filter { whole(shows).none { it } } +
                failures.filter { it in texts() }.map { "failed: $it" } + hiddenTexts().map { "hidden: $it" } +
                tornTexts().map { "torn: $it" } + textsOverEachOther() +
                texts.filter { time.containsMatchIn(it) }.map { "time: $it" } +
                texts.filter { !about && "Darcy Vet" in it }
            wrong += bad.map { "$name, $state: $it" }
            repeat(stops) {
                press(Key.Tab)
                val part = focusedPart() ?: return@repeat
                if (part < 0.9f) wrong += "$name, $state: Tab stops at ${focused()}, of which $part shows"
            }
            // Back to how the page opened, for what is clicked next.
            if (stops > 0) scrollDown(-1000f, Offset(400f, 300f))
        }

        /** All pages small on one picture. Gives what was wrong. */
        fun finish(): List<String> {
            val pages = files.map { ImageIO.read(it) }
            val rows = (pages.size + COLUMNS - 1) / COLUMNS
            val sheet = BufferedImage(COLUMNS * SMALL_WIDTH, rows * SMALL_HEIGHT, BufferedImage.TYPE_INT_RGB)
            val graphics = sheet.createGraphics()
            pages.forEachIndexed { index, page ->
                val small = page.getScaledInstance(SMALL_WIDTH - 8, SMALL_HEIGHT - 8, java.awt.Image.SCALE_SMOOTH)
                graphics.drawImage(small, index % COLUMNS * SMALL_WIDTH + 4, index / COLUMNS * SMALL_HEIGHT + 4, null)
            }
            graphics.dispose()
            ImageIO.write(sheet, "png", File("build/sheet/$name.png"))
            return wrong
        }
    }

    private fun Sheet.firstStart(runtime: DesktopRuntime, screen: TestScreen) = screen.run {
        page("first-name", s.clinicNameQuestion)
        runtime.access.changeName(LONG_CLINIC)
        runtime.access.saveName()
        page("first-password", s.makePasswordTitle)
        runtime.access.changePassword(PASSWORD)
        runtime.access.changePasswordAgain(PASSWORD)
        runtime.access.makePassword()
        page("first-code", s.saveCodeTitle)
        runtime.access.confirmCode()
        page("first-second-place", s.choosePlaceTitle)
        runtime.backup.skipPlace()
        settle()
        assertEquals(AccessStage.OPEN, runtime.access.stage)
        page("empty-day", s.noVisitsToday)
        runtime.shell.openFromMenu(Screen.Reports)
        page("reports-nothing-yet", s.reportNothingToday)
    }

    private fun Sheet.pages(clinic: Clinic, screen: TestScreen) = screen.run {
        val runtime = clinic.runtime
        fun open(target: Screen) {
            runtime.shell.hasUnsavedChanges = { false }
            runtime.shell.openFromMenu(target)
            settle()
        }
        open(Screen.Reports)
        runtime.today.backToToday()
        open(Screen.Today)
        page("today", "Nomor 1")

        open(Screen.NewVisit())
        page("new-visit", s.whichPet)
        click(bounds(s.searchLabel).center)
        type("Belang")
        page("new-visit-search", "Belang Muda")
        click(s.addOwnerAndPet)
        page("new-visit-form", s.ownerHeading)
        open(Screen.Reports)
        open(Screen.NewVisit(clinic.pet))
        page("new-visit-when", s.whenTitle)
        click(s.whenBook)
        page("new-visit-booking", s.timeLabel)
        click(s.whenNow)
        click(s.next)
        page("new-visit-why", s.whyTitle)

        open(Screen.VisitDetail(clinic.booked))
        page("visit-booked", "Vaksin ulang tahunan")
        open(Screen.VisitDetail(clinic.waiting))
        page("visit-notes", s.diagnosis)
        open(Screen.VisitDetail(clinic.toPay))
        page("visit-pay", formatMoney(Money(370_000, Currency.IDR)))
        click(s.paymentMethod(PaymentMethod.QRIS))
        page("visit-pay-method", s.payLater)
        click(s.changePrice)
        page("visit-price", s.changePriceBody)
        click(s.back)
        open(Screen.VisitDetail(clinic.done))
        page("visit-done", s.printReceipt)
        click(s.undoPayment)
        page("visit-undo", s.undoTitle)
        click(s.back)
        open(Screen.VisitDetail(clinic.cancelled))
        page("visit-cancelled", s.visitCancelled)

        runtime.pets.changeQuery("")
        open(Screen.Pets)
        page("pets", s.searchLabel)
        runtime.pets.changeQuery("Belang")
        page("pets-search", "Belang Muda")
        open(Screen.PetDetail(clinic.pet))
        page("pet-notes", "Infeksi telinga kiri yang sudah lama")
        click(s.visitsTitle)
        page("pet-visits", "Potong kuku")
        click(s.billsTab(clinic.unpaid))
        page("pet-bills", s.paidBy(PaymentMethod.TRANSFER))
        click(s.editData)
        page("pet-menu", s.editPet)
        click(s.editPet)
        page("pet-edit", s.petName)
        open(Screen.AddPet(clinic.owner))
        page("pet-add", s.speciesLabel)

        open(Screen.Reports)
        page("reports", s.paymentMethodLabel)

        val place = listOf(shortenedPath(clinic.usb.toString()))
        open(Screen.Settings)
        page("settings", s.receiptSettingsTitle, names = place)
        open(Screen.ReceiptSettings())
        page("settings-clinic", s.clinicAddressLabel)
        open(Screen.PriceList)
        page("settings-prices", s.serviceName(ServiceName.Starter(ClinicService.CONSULTATION)))
        click(s.addService)
        page("settings-price-form", s.serviceNameLabel)
        open(Screen.Appearance)
        page("settings-language", s.appearanceLabel)
        open(Screen.Security)
        page("settings-security", s.passwordAndCodeTitle)
        open(Screen.Backup)
        page("settings-backup", s.backupNow, names = place)
        open(Screen.Restore())
        page("settings-restore", s.restoreExplained)
        open(Screen.Help)
        page("settings-help", s.helpExplained, about = true)

        open(Screen.Today)
        runtime.lock()
        page("locked", s.unlock)
        runtime.access.forgot()
        page("forgotten", s.forgottenBody)
        runtime.access.backToPassword()
        runtime.access.changePassword(PASSWORD)
        runtime.access.unlock()
        settle()
        assertEquals(AccessStage.OPEN, runtime.access.stage)
    }

    private fun DesktopRuntime.lookLike(language: AppLanguage, appearance: AppAppearance) {
        settings.setLanguage(language)
        settings.setAppearance(appearance)
    }

    private fun runtime(name: String, usb: Path? = null): DesktopRuntime = DesktopRuntimeFactory.sqlite(
        DatabaseConfig(tempDir.resolve(name).resolve("darcy-vet.db"), tempDir.resolve(name).resolve("backups")), clock,
        printer = FakeReceiptPrinter(listOf("EPSON TM-T82 Receipt", "HP LaserJet M110w (kantor)")),
        work = AtOnce, picker = FakeFolderPicker(usb)
    )

    private class Clinic(
        val runtime: DesktopRuntime,
        val owner: String,
        val pet: String,
        val booked: String,
        val waiting: String,
        val toPay: String,
        val done: String,
        val cancelled: String,
        val unpaid: Int,
        val usb: Path
    )

    private fun clinic(): Clinic {
        val usb = Files.createDirectories(tempDir.resolve("usb"))
        val runtime = runtime("clinic", usb).opened()
        return with(runtime.appRuntime) {
            settingsRepository.save(
                settingsRepository.load().copy(
                    clinic = ClinicDetails(
                        LONG_CLINIC, "Jalan Raya Kebayoran Lama Selatan Nomor 128 Blok C, Jakarta Selatan",
                        "0812-3456-7890", "Terima kasih, semoga lekas sembuh"
                    ),
                    printerName = "HP LaserJet M110w (kantor)"
                )
            )
            runtime.settings.reload()
            priceListService.add("Pembersihan karang gigi dan pemeriksaan mulut anjing besar!!", 1_250_000)
            repeat(12) { priceListService.add("Layanan tambahan ${it + 1}", 25_000) }

            val owner = ownerService.registerOwner(LONG_OWNER, "0812-3456-7890", "raden.ajeng.kusumawardhani.prameswari@example.com")
            fun pet(name: String, kind: String, breed: String?, allergies: List<String> = emptyList()) =
                patientService.registerPet(
                    owner.id, name, kind, breed, sex = PetSex.FEMALE, dateOfBirth = today.minusYears(11).minusDays(3),
                    weightKg = 12.5, allergies = allergies, medicalConditions = if (allergies.isEmpty()) emptyList() else
                        listOf("Gagal ginjal kronis stadium dua")
                ).id
            val belang = pet(LONG_PET, "CAT", "British Shorthair campuran Persia Peaknose", listOf("Penisilin", "Sefaleksin", "Ayam"))
            pet("Belang Muda", "Iguana hijau besar dari Kalimantan", null)

            fun startsNow(reason: String) = visitService.startNow(belang, reason, VisitType.GENERAL, "drh. Andi Kusumanegara").id
            fun toPay(reason: String): String = startsNow(reason).also {
                visitService.saveNotes(
                    it, "Infeksi telinga kiri yang sudah lama", "Tetes telinga dua kali sehari selama satu minggu",
                    "Kontrol lagi kalau masih gatal", "drh. Andi Kusumanegara"
                )
                visitService.saveBill(
                    it, listOf(ClinicService.CONSULTATION.toItem(), ClinicService.VACCINATION.toItem().copy(quantity = 2, price = 135_000))
                )
            }
            clock.set("2026-03-08T09:05")
            val earlier = toPay("Telinga gatal")
            medicalRecordService.updateRecord(
                visitService.get(earlier).record!!.id, "Infeksi telinga kiri", "Tetes telinga", "", "drh. Andi Kusumanegara"
            )
            visitService.pay(earlier, PaymentMethod.CASH)
            clock.set("2026-03-10T09:00")
            val done = toPay("Bulu rontok di punggung dan kaki belakang").also { visitService.pay(it, PaymentMethod.TRANSFER) }
            val waiting = startsNow("Tidak mau makan sejak hari Minggu dan muntah dua kali")
            val toPay = toPay("Luka di kaki kanan depan").also { visitService.markPayLater(it) }
            val cancelled = visitService.book(belang, today.atTime(16, 0), "Potong kuku", VisitType.GROOMING, null).id
            visitService.cancel(cancelled)
            val booked = visitService.book(belang, today.atTime(17, 30), "Vaksin ulang tahunan", VisitType.VACCINATION, "drh. Andi Kusumanegara").id
            // With these, 40 on one day.
            repeat(35) {
                val kind = Species.entries[it % Species.entries.size].name
                val id = visitService.book(
                    pet("Nomor ${it + 1}", kind, null), today.atTime(LocalTime.of(11, 0).plusMinutes(it * 10L)),
                    "Kontrol", VisitType.FOLLOW_UP, null
                ).id
                if (it % 5 == 0) visitService.markArrived(id)
            }
            clock.set("2026-03-10T10:20")
            Clinic(
                runtime, owner.id, belang, booked, waiting, toPay, done, cancelled,
                billingService.listInvoicesByPet(belang).count { it.paymentStatus == PaymentStatus.UNPAID }, usb
            )
        }
    }
}

// What Windows' own title and edges leave of the smallest window, which is 1024 x 700.
private const val WIDTH = 1008
private const val HEIGHT = 661

private const val COLUMNS = 6
private const val SMALL_WIDTH = 512
private const val SMALL_HEIGHT = 340

private const val LONG_CLINIC = "Klinik Hewan dan Perawatan Satwa Kesayangan Keluarga Bahagia Sentosa Cabang Dua"
private const val LONG_OWNER = "Raden Ajeng Kusumawardhani Prameswari Hadiningrat Putri"
private const val LONG_PET = "Si Belang Kecil Kesayangan Keluarga Besar Hadiningrat Jaya"
