package darcy.veterinary.presentation.desktop

import darcy.veterinary.application.VisitService
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.AppointmentStatus
import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.PaymentStatus
import darcy.veterinary.domain.model.ServiceName
import darcy.veterinary.domain.model.VisitType
import darcy.veterinary.domain.model.toItem
import darcy.veterinary.domain.model.total
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.presentation.desktop.newvisit.NewVisitViewModel
import darcy.veterinary.presentation.desktop.newvisit.OwnerFormState
import darcy.veterinary.presentation.desktop.newvisit.PetFormState
import darcy.veterinary.presentation.desktop.shell.Screen
import darcy.veterinary.presentation.desktop.today.SettableClock
import darcy.veterinary.presentation.desktop.today.TodayViewModel
import darcy.veterinary.presentation.desktop.visit.NotesForm
import darcy.veterinary.presentation.desktop.visit.VisitConfirm
import darcy.veterinary.presentation.desktop.visit.VisitViewModel
import darcy.veterinary.presentation.desktop.visit.add
import darcy.veterinary.presentation.print.FakeReceiptPrinter
import java.nio.file.Path
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import org.junit.jupiter.api.io.TempDir

/** Whole visits, from arrival to payment, through the view models and a real database file. */
class VisitJourneyTest {
    @TempDir
    lateinit var tempDir: Path

    private val config by lazy { DatabaseConfig(tempDir.resolve("darcy-vet.db"), tempDir.resolve("backups")) }
    private val clock = SettableClock("2026-12-24T08:00")

    /** The app as opened on the file, with the clock of the test. */
    private inner class Clinic {
        val app = DesktopRuntimeFactory.sqlite(config, printer = FakeReceiptPrinter()).appRuntime
        private val visits = VisitService(
            app.appointmentRepository, app.appointmentService, app.medicalRecordService, app.billingService,
            { app.priceListService.currency }, clock
        )
        val today = TodayViewModel(app.visitBoardFacade, visits, app.reportService, clock).apply { refresh() }

        fun newVisit() = NewVisitViewModel(app.petFinder, app.ownerService, app.patientService, visits, clock = clock)

        fun visit(id: String) = VisitViewModel(id, visits, app.clinicWorkspaceFacade, app.priceListService, clock)
    }

    /** Fills in step one for someone who has never been here. */
    private fun NewVisitViewModel.enterNewOwner(owner: String, phone: String, pet: String) {
        startNewOwner()
        changeOwner(OwnerFormState(name = owner, phone = phone))
        changePet(PetFormState(name = pet, species = "DOG"))
        next()
    }

    private fun NewVisitViewModel.pick(pet: String) {
        changeQuery(pet)
        choosePet(results.pets.single())
    }

    private fun NewVisitViewModel.finishWith(reason: String, type: VisitType = VisitType.GENERAL): String {
        changeType(type)
        changeReason(reason)
        return assertNotNull(save(), "Not saved: $message")
    }

    private fun VisitViewModel.writeNotes() {
        changeNotes(NotesForm(diagnosis = "Flu", treatment = "Obat", vet = "drh. Andi"))
        saveNotes()
    }

    private fun VisitViewModel.payFor(service: ClinicService) {
        add(service)
        chooseMethod(PaymentMethod.CASH)
        pay()
    }

    /** Opens the file again and checks the visit is finished and paid for. */
    private fun assertKept(visitId: String, pet: String, service: ClinicService, hasNotes: Boolean) {
        val app = Clinic().app
        val visit = app.visitService.get(visitId)
        val bill = assertNotNull(visit.bill)

        assertEquals(AppointmentStatus.COMPLETED, visit.appointment.status)
        assertEquals(PaymentStatus.PAID, bill.paymentStatus)
        assertEquals(listOf(service.toItem()), bill.items)
        assertEquals(pet, app.patientService.getPet(visit.appointment.petId).name)
        if (hasNotes) assertEquals("Flu", visit.record?.diagnosis) else assertNull(visit.record)
    }

    @Test
    fun `a walk-in with a new owner is examined and pays`() {
        val clinic = Clinic()
        val newVisit = clinic.newVisit()
        newVisit.enterNewOwner("Budi Santoso", "0812-3456-789", "Milo")
        newVisit.next()
        val id = newVisit.finishWith("Batuk")

        val visit = clinic.visit(id)
        visit.writeNotes()
        visit.payFor(ClinicService.CONSULTATION)

        assertKept(id, "Milo", ClinicService.CONSULTATION, hasNotes = true)
    }

    @Test
    fun `a booked visit arrives, is examined and pays`() {
        val clinic = Clinic()
        clinic.app.patientService.registerPet(
            clinic.app.ownerService.registerOwner("Sari Dewi", "0813999888").id, "Coco", "CAT"
        )
        val newVisit = clinic.newVisit()
        newVisit.pick("Coco")
        newVisit.changeBooking(true)
        newVisit.changeTime("9.15")
        newVisit.next()
        val id = newVisit.finishWith("Vaksin tahunan", VisitType.VACCINATION)
        assertEquals(LocalDateTime.parse("2026-12-24T09:15"), Clinic().app.visitService.get(id).appointment.scheduledAt)

        clock.set("2026-12-24T09:10")
        clinic.today.refresh()
        assertEquals(AppointmentStatus.SCHEDULED, clinic.today.board.visits.single().status)
        clinic.today.arrive(id)
        val visit = clinic.visit(id)
        visit.writeNotes()
        visit.payFor(ClinicService.VACCINATION)

        assertKept(id, "Coco", ClinicService.VACCINATION, hasNotes = true)
    }

    @Test
    fun `a known owner brings a second pet`() {
        val clinic = Clinic()
        val owner = clinic.app.ownerService.registerOwner("Sari Dewi", "0813999888")
        clinic.app.patientService.registerPet(owner.id, "Coco", "CAT")
        val newVisit = clinic.newVisit()
        newVisit.changeQuery("sari")
        newVisit.startPetFor(newVisit.results.ownersWithPets.single())
        newVisit.changePet(PetFormState(name = "Kiki", species = "DOG"))
        newVisit.next()
        newVisit.next()
        val id = newVisit.finishWith("Demam")

        val visit = clinic.visit(id)
        visit.writeNotes()
        visit.payFor(ClinicService.CONSULTATION)

        assertKept(id, "Kiki", ClinicService.CONSULTATION, hasNotes = true)
        val app = Clinic().app
        assertEquals(listOf(owner), app.ownerService.listOwners())
        assertEquals(setOf("Coco", "Kiki"), app.patientService.listPetsByOwner(owner.id).map { it.name }.toSet())
    }

    @Test
    fun `back from a visit leads to the pet page, and from there to the same search`() {
        val runtime = DesktopRuntimeFactory.sqlite(config, printer = FakeReceiptPrinter(), searching = AtOnce)
        val app = runtime.appRuntime
        val owner = app.ownerService.registerOwner("Sari Dewi", "0813999888")
        val pet = app.patientService.registerPet(owner.id, "Coco", "CAT").id
        val visit = app.visitService.startNow(pet, "Batuk", VisitType.GENERAL, null).id

        runtime.shell.openFromMenu(Screen.Pets)
        runtime.pets.changeQuery("coco")
        runtime.shell.open(Screen.PetDetail(pet))
        runtime.shell.open(Screen.VisitDetail(visit))

        runtime.shell.back()
        assertEquals(Screen.PetDetail(pet), runtime.shell.screen)
        runtime.shell.back()
        assertEquals(Screen.Pets, runtime.shell.screen)
        assertEquals("coco", runtime.pets.query)
        assertEquals(listOf("Coco"), runtime.pets.results.pets.map { it.petName })
    }

    @Test
    fun `grooming is paid without vet's notes`() {
        val clinic = Clinic()
        val newVisit = clinic.newVisit()
        newVisit.enterNewOwner("Rina Wati", "0857000111", "Bruno")
        newVisit.next()
        val id = newVisit.finishWith("Mandi", VisitType.GROOMING)

        val visit = clinic.visit(id)
        visit.skipNotes()
        visit.payFor(ClinicService.GROOMING)

        assertKept(id, "Bruno", ClinicService.GROOMING, hasNotes = false)
    }

    @Test
    fun `a bill left for later is paid the next day`() {
        val clinic = Clinic()
        val newVisit = clinic.newVisit()
        newVisit.enterNewOwner("Agus Salim", "0878123123", "Kiki")
        newVisit.next()
        val id = newVisit.finishWith("Demam")
        val visit = clinic.visit(id)
        visit.writeNotes()
        visit.add(ClinicService.BASIC_TREATMENT)
        assertEquals(true, visit.payLater())

        clock.set("2026-12-25T10:00")
        val nextDay = Clinic()
        assertEquals(listOf(id), nextDay.today.board.unfinishedEarlier.map { it.visitId })
        val sameVisit = nextDay.visit(id)
        sameVisit.chooseMethod(PaymentMethod.CASH)
        sameVisit.pay()

        assertKept(id, "Kiki", ClinicService.BASIC_TREATMENT, hasNotes = true)
        assertEquals(
            LocalDateTime.parse("2026-12-25T10:00"), Clinic().app.visitService.get(id).appointment.closedAt
        )
        nextDay.today.refresh()
        assertEquals(emptyList(), nextDay.today.board.unfinishedEarlier)
    }

    @Test
    fun `changing the price list leaves saved bills as they were`() {
        val clinic = Clinic()
        val owner = clinic.app.ownerService.registerOwner("Sari Dewi", "0813999888")

        fun billFor(pet: String): String {
            val petId = clinic.app.patientService.registerPet(owner.id, pet, "CAT").id
            val id = clinic.newVisit().let {
                it.pick(pet)
                it.next()
                it.finishWith("Kontrol")
            }
            val visit = clinic.visit(id)
            visit.skipNotes()
            visit.add(ClinicService.CONSULTATION)
            visit.add(ClinicService.GROOMING)
            visit.add(ClinicService.GROOMING)
            visit.startPriceChange(visit.draft.items.first().serviceId)
            visit.changePriceText("90.000")
            visit.savePrice()
            assertEquals(true, visit.payLater(), "Not saved: ${visit.message}")
            assertEquals(petId, clinic.app.visitService.get(id).appointment.petId)
            return id
        }

        val paidVisit = billFor("Coco")
        clinic.visit(paidVisit).apply {
            chooseMethod(PaymentMethod.CASH)
            pay()
        }
        val unpaidVisit = billFor("Kiki")
        val paid = assertNotNull(clinic.app.visitService.get(paidVisit).bill)
        val unpaid = assertNotNull(clinic.app.visitService.get(unpaidVisit).bill)
        assertEquals(PaymentStatus.PAID, paid.paymentStatus)
        assertEquals(PaymentStatus.UNPAID, unpaid.paymentStatus)

        val priceList = clinic.app.priceListService
        priceList.all().forEachIndexed { index, service ->
            priceList.change(service.id, ServiceName.Typed("Layanan baru $index"), 999_000L + index)
            priceList.setHidden(service.id, true)
        }

        val reopened = Clinic()
        assertEquals(paid, reopened.app.visitService.get(paidVisit).bill)
        assertEquals(unpaid, reopened.app.visitService.get(unpaidVisit).bill)
        assertEquals(unpaid.items, reopened.visit(unpaidVisit).draft.items)
        assertEquals(unpaid.total(), reopened.visit(unpaidVisit).total)
    }
}
