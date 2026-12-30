package darcy.veterinary.presentation.desktop.today

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import darcy.veterinary.domain.model.AppAppearance
import darcy.veterinary.domain.model.AppLanguage
import darcy.veterinary.domain.model.AppointmentStatus
import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.VisitType
import darcy.veterinary.domain.model.toItem
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.presentation.desktop.DesktopRuntime
import darcy.veterinary.presentation.desktop.DesktopRuntimeFactory
import darcy.veterinary.presentation.desktop.assertDialogOpaque
import darcy.veterinary.presentation.desktop.backup.BackupNotice
import darcy.veterinary.presentation.desktop.renderGallery
import darcy.veterinary.presentation.desktop.shell.AppShell
import darcy.veterinary.presentation.desktop.text.EnglishStrings
import darcy.veterinary.presentation.desktop.text.LocalStrings
import darcy.veterinary.presentation.desktop.theme.DarcyTheme
import darcy.veterinary.presentation.desktop.theme.DarkPalette
import darcy.veterinary.presentation.print.FakeReceiptPrinter
import java.io.File
import java.nio.file.Path
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

class TodayGalleryTest {
    @TempDir
    lateinit var tempDir: Path

    private val clock = SettableClock("2026-12-28T10:20")

    private val runtime by lazy {
        DesktopRuntimeFactory.sqlite(
            DatabaseConfig(tempDir.resolve("darcy-vet.db"), tempDir.resolve("backups")), clock,
            printer = FakeReceiptPrinter()
        ).apply { settings.saveClinicName("Klinik Hewan Melati") }
    }

    /** Beside piksel-hari-ini.png and piksel-gelap.png, which have the same visits. */
    @Test
    fun `the day of the drawing`() {
        seedDrawing()

        renderGallery("today-drawing") { Shell(runtime) }
        renderGallery("today-drawing-1024", width = 1024, height = 700) { Shell(runtime) }
        renderGallery("today-drawing-125", width = 1024, height = 700, density = 1.25f) { Shell(runtime) }
        renderGallery("today-drawing-150", width = 1024, height = 700, density = 1.5f) { Shell(runtime) }

        assertDrawn("today-drawing")
    }

    private fun seedDrawing() = with(runtime.appRuntime) {
        val today = LocalDate.now(clock)
        var phone = 0
        fun book(time: String, owner: String, pet: String, kind: String, breed: String?, reason: String, allergy: String? = null): String {
            val ownerId = ownerService.registerOwner(owner, "08123${phone++}").id
            val petId = patientService.registerPet(ownerId, pet, kind, breed, allergies = listOfNotNull(allergy)).id
            return visitService.book(petId, today.atTime(LocalTime.parse(time)), reason, VisitType.GENERAL, null).id
        }
        val milo = book("09:00", "Budi Santoso", "Milo", "CAT", "Persia", "Batuk sejak tiga hari")
        val bruno = book("08:30", "Sari Dewi", "Bruno", "DOG", "Beagle", "Luka di kaki")
        book("10:30", "Rina Lestari", "Coco", "RABBIT", "Rex", "Vaksinasi", "penisilin")
        book("11:15", "Agus Wijaya", "Kiko", "TURTLE", null, "Tidak mau makan")
        val luna = book("08:00", "Maya Putri", "Luna", "HEDGEHOG", null, "Potong kuku")
        val bella = book("08:15", "Hendra", "Bella", "BIRD", "Lovebird", "Bulu rontok")

        fun bill(visit: String, service: ClinicService) {
            visitService.markArrived(visit)
            visitService.skipNotes(visit)
            visitService.saveBill(visit, listOf(service.toItem()))
        }
        bill(bruno, ClinicService.VACCINATION)
        bill(luna, ClinicService.GROOMING)
        visitService.pay(luna, PaymentMethod.QRIS)
        visitService.cancel(bella)
        clock.set("2026-12-28T09:00")
        visitService.markArrived(milo)
        clock.set("2026-12-28T10:20")
    }

    /** Ordinary names, some with a warning, one paid and not finished. What stands below each other has to line up. */
    @Test
    fun `an ordinary day in the smallest window`() {
        with(runtime.appRuntime) {
            val today = LocalDate.now(clock)
            fun book(time: String, owner: String, pet: String, kind: String, breed: String?, reason: String, allergy: String? = null): String {
                val ownerId = ownerService.registerOwner(owner, "0812$time").id
                val petId = patientService.registerPet(ownerId, pet, kind, breed, allergies = listOfNotNull(allergy)).id
                return visitService.book(petId, today.atTime(LocalTime.parse(time)), reason, VisitType.GENERAL, null).id
            }
            fun toPay(visit: String): String {
                visitService.markArrived(visit)
                visitService.skipNotes(visit)
                return visitService.saveBill(visit, listOf(ClinicService.VACCINATION.toItem())).id
            }
            visitService.markArrived(book("08:00", "Budi Santoso", "Milo", "CAT", "Persia", "Batuk sejak tiga hari"))
            billingService.markAsPaid(toPay(book("08:30", "Sari Dewi", "Bruno", "DOG", "Beagle", "Luka di kaki")), PaymentMethod.QRIS)
            toPay(book("09:00", "Bambang Setiawan", "Chocolate", "DOG", "Labrador Retriever", "Vaksinasi"))
            book("10:30", "Dewi Kartika Sari", "Snowball", "RABBIT", "Rex", "Vaksinasi")
            book("11:00", "Rina Lestari", "Coco", "RABBIT", null, "Vaksinasi", "Penisilin")
            book("11:15", "Agus Wijaya", "Si Manis", "CAT", "Kampung", "Tidak mau makan sejak kemarin")
            book("11:45", "Siti Nurhaliza", "Kura Kura", "TURTLE", null, "Periksa", "Ayam")
            visitService.pay(book("07:30", "Maya Putri", "Luna", "HEDGEHOG", null, "Potong kuku").also(::toPay), PaymentMethod.TRANSFER)
        }
        renderGallery("today-ordinary-1024", width = 1024, height = 700) { Shell(runtime) }
        renderGallery("today-ordinary-high", width = 1024, height = 1250) { Shell(runtime) }
        assertDrawn("today-ordinary-1024")
    }

    @Test
    fun `an empty day`() {
        renderGallery("today-empty") { Shell(runtime) }
        renderGallery("today-empty-notice-1024", width = 1024, height = 700) {
            TodayScreen(TodayFixture().viewModel(), BackupNotice.PC_FAILED) {}
        }
        runtime.today.nextDay()
        renderGallery("today-empty-other-day-1024", width = 1024, height = 700) { Shell(runtime) }

        assertDrawn("today-empty")
        assertDrawn("today-empty-other-day-1024")
    }

    @Test
    fun `a mixed day`() {
        val fixture = TodayFixture()
        val sari = fixture.owners.registerOwner("Sari Dewi", "0813000000")
        val coco = fixture.patients.registerPet(
            sari.id, "Coco", "Iguana", allergies = listOf("Penisilin", "Ayam"), medicalConditions = listOf("Asma")
        )
        val bruno = fixture.patients.registerPet(sari.id, "Bruno", "DOG")
        fixture.visit("2025-09-30T14:00", AppointmentStatus.AWAITING_PAYMENT, bruno.id)
        fixture.visit("2026-12-23T15:00", AppointmentStatus.AWAITING_PAYMENT, coco.id)
        fixture.visit("2026-12-24T09:00", AppointmentStatus.WAITING)
        fixture.visit("2026-12-24T09:30", AppointmentStatus.SCHEDULED, bruno.id)
        fixture.visit("2026-12-24T10:00", AppointmentStatus.COMPLETED, coco.id)
        fixture.visit("2026-12-24T11:00", AppointmentStatus.CANCELLED, bruno.id)
        val viewModel = fixture.viewModel()

        renderGallery("today-mixed", width = 974) { TodayScreen(viewModel) {} }
        // Coco, with a red block on amber.
        fixture.stored.findAll().filter { it.status == AppointmentStatus.WAITING }.forEach { fixture.visits.cancel(it.id) }
        fixture.visit("2026-12-24T08:30", AppointmentStatus.AWAITING_PAYMENT, coco.id)
        renderGallery("today-next-alert", width = 974) { TodayScreen(viewModel) {} }
        renderGallery("today-next-alert-low", width = 798, height = 700) { TodayScreen(viewModel) {} }
        renderGallery("today-failed", width = 798, height = 700) {
            // Leaving the page, as after each picture, takes the message away.
            remember { viewModel.arrive("no such visit") }
            TodayScreen(viewModel) {}
        }

        assertDrawn("today-mixed")
        assertDrawn("today-next-alert")
        assertDrawn("today-failed")
    }

    /** Beside the side menu in the smallest window, where each has to fit on one line. */
    @Test
    fun `each notice about the copies`() {
        val fixture = TodayFixture()
        fixture.visit("2026-12-24T09:00", AppointmentStatus.WAITING)
        val viewModel = fixture.viewModel()
        BackupNotice.entries.forEach { notice ->
            val name = "today-notice-${notice.name.lowercase().replace('_', '-')}"
            renderGallery(name, width = 798, height = 700) { TodayScreen(viewModel, notice) {} }
            assertDrawn(name)
        }
    }

    @Test
    fun `the calendar fits in a small window`() {
        val viewModel = TodayFixture().viewModel()

        renderGallery("today-calendar", width = 1000, height = 650) {
            TodayScreen(viewModel) {}
            CalendarDialog(viewModel, onClose = {})
        }

        assertDialogOpaque("today-calendar")
    }

    /** The whole window, at its smallest and a little under, with names far too long to fit. */
    @Test
    fun `long names and many visits in a small window`() {
        seedBusyDay(runtime)

        renderGallery("today-long-1024", width = 1024, height = 700) { Shell(runtime) }
        renderGallery("today-long-1000", width = 1000, height = 650) { Shell(runtime) }
        runtime.today.nextDay()
        renderGallery("today-other-day-1000", width = 1000, height = 650) { Shell(runtime) }

        assertDrawn("today-long-1024")
        assertDrawn("today-long-1000")
        assertDrawn("today-other-day-1000")
    }

    private fun seedBusyDay(runtime: DesktopRuntime) = with(runtime.appRuntime) {
        val today = LocalDate.now(clock)
        val owner = ownerService.registerOwner("Raden Ajeng Kusumawardhani Prameswari Hadiningrat Putri", "0812000000")
        val pet = patientService.registerPet(
            owner.id,
            "Si Belang Kecil Kesayangan Keluarga Besar Hadiningrat Jaya",
            "RABBIT",
            "Netherland Dwarf campuran Holland Lop",
            allergies = listOf("Penisilin dan semua obat dari kelompok yang sama", "Kacang"),
            medicalConditions = listOf("Asma sejak kecil")
        )
        val reason = "Tidak mau makan sejak tiga hari yang lalu, muntah dua kali dan lemas sekali"
        val earlier = visitService.book(pet.id, today.minusDays(1).atTime(15, 0), reason, VisitType.GENERAL, null)
        visitService.markArrived(earlier.id)
        repeat(40) {
            val at = today.atTime(8 + it / 4, it % 4 * 15)
            val visit = visitService.book(pet.id, at, reason, VisitType.GENERAL, null)
            if (it % 4 == 0) visitService.markArrived(visit.id)
            if (it % 4 == 2) visitService.cancel(visit.id)
        }
        visitService.book(pet.id, today.plusDays(1).atTime(9, 0), "Periksa", VisitType.GENERAL, null)
    }

    /** The shell with the saved settings matching the language and mode being drawn. */
    @Composable
    private fun Shell(runtime: DesktopRuntime) {
        val english = LocalStrings.current == EnglishStrings
        val dark = DarcyTheme.colors == DarkPalette
        remember {
            runtime.settings.setLanguage(if (english) AppLanguage.ENGLISH else AppLanguage.INDONESIAN)
            runtime.settings.setAppearance(if (dark) AppAppearance.DARK else AppAppearance.LIGHT)
        }
        AppShell(runtime)
    }

    private fun assertDrawn(name: String) {
        listOf("id-light", "id-dark", "en-light", "en-dark").forEach {
            assertTrue(File("build/screens/$name-$it.png").length() > 0, "$name-$it.png is missing or empty")
        }
    }
}
