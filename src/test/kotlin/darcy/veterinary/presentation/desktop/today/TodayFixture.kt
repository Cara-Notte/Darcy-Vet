package darcy.veterinary.presentation.desktop.today

import darcy.veterinary.application.AppointmentService
import darcy.veterinary.application.BillingService
import darcy.veterinary.application.ClinicReportService
import darcy.veterinary.application.ClinicWorkspaceFacade
import darcy.veterinary.application.MedicalRecordService
import darcy.veterinary.application.OwnerService
import darcy.veterinary.application.PatientService
import darcy.veterinary.application.PriceListService
import darcy.veterinary.application.VisitBoardFacade
import darcy.veterinary.application.VisitService
import darcy.veterinary.domain.model.AppointmentStatus
import darcy.veterinary.infrastructure.memory.InMemoryAppointmentRepository
import darcy.veterinary.infrastructure.memory.InMemoryInvoiceRepository
import darcy.veterinary.infrastructure.memory.InMemoryInvoiceStatusHistoryRepository
import darcy.veterinary.infrastructure.memory.InMemoryOwnerRepository
import darcy.veterinary.infrastructure.memory.InMemoryPetRepository
import darcy.veterinary.infrastructure.memory.InMemoryMedicalRecordRepository
import darcy.veterinary.infrastructure.memory.InMemoryMedicalRecordRevisionRepository
import darcy.veterinary.infrastructure.memory.InMemoryPriceListRepository
import darcy.veterinary.repository.AppointmentRepository
import darcy.veterinary.repository.InvoiceRepository
import darcy.veterinary.repository.OwnerRepository
import darcy.veterinary.repository.PetRepository
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class SettableClock(start: String) : Clock() {
    private var now = at(start)
    fun set(value: String) {
        now = at(value)
    }

    override fun instant(): Instant = now
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId): Clock = this
    private fun at(value: String) = LocalDateTime.parse(value).toInstant(ZoneOffset.UTC)
}

/** A clinic kept in memory, with one pet. [wrapBills], [wrapPets] and [wrap] let a test make storage fail. */
class TodayFixture(
    wrapBills: (InvoiceRepository) -> InvoiceRepository = { it },
    wrapPets: (PetRepository) -> PetRepository = { it },
    wrap: (AppointmentRepository) -> AppointmentRepository = { it }
) {
    val clock = SettableClock("2026-12-24T08:00")
    val stored = InMemoryAppointmentRepository()
    private val appointmentRepository = wrap(stored)
    private val ownerRepository = InMemoryOwnerRepository()
    private val petRepository = wrapPets(InMemoryPetRepository())
    val petStore: PetRepository get() = petRepository
    val ownerStore: OwnerRepository get() = ownerRepository
    val owners = OwnerService(ownerRepository)
    val patients = PatientService(petRepository, ownerRepository)
    private val appointments = AppointmentService(appointmentRepository, petRepository)
    val records = MedicalRecordService(
        InMemoryMedicalRecordRepository(),
        petRepository,
        appointmentRepository,
        revisionRepository = InMemoryMedicalRecordRevisionRepository()
    )
    private val invoiceRepository = wrapBills(InMemoryInvoiceRepository())
    val prices = PriceListService(InMemoryPriceListRepository(), invoiceRepository)
    val billing = BillingService(
        invoiceRepository,
        petRepository,
        statusHistoryRepository = InMemoryInvoiceStatusHistoryRepository(),
        clock = clock
    )
    val visits = VisitService(appointmentRepository, appointments, records, billing, { prices.currency }, clock)
    val workspace = ClinicWorkspaceFacade(owners, patients, appointments, records, billing)
    val reports =
        ClinicReportService(ownerRepository, petRepository, appointmentRepository, invoiceRepository) { prices.currency }
    val board = VisitBoardFacade(owners, patients, appointments, billing)
    val milo = patients.registerPet(owners.registerOwner("Budi Santoso", "0812345678").id, "Milo", "CAT")

    fun visit(at: String, status: AppointmentStatus = AppointmentStatus.SCHEDULED, petId: String = milo.id, reason: String = "Check"): String {
        val appointment = appointments.scheduleAppointment(petId, LocalDateTime.parse(at), reason)
        stored.save(appointment.copy(status = status))
        return appointment.id
    }

    fun viewModel() = TodayViewModel(board, visits, reports, clock)
}
