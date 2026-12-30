package darcy.veterinary

import darcy.veterinary.application.AppointmentService
import darcy.veterinary.application.BillingService
import darcy.veterinary.application.ClinicReportService
import darcy.veterinary.application.OwnerService
import darcy.veterinary.application.PatientService
import darcy.veterinary.application.SequenceIdGenerator
import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.Money
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.PaymentStatus
import darcy.veterinary.domain.model.toItem
import darcy.veterinary.infrastructure.memory.InMemoryAppointmentRepository
import darcy.veterinary.infrastructure.memory.InMemoryInvoiceRepository
import darcy.veterinary.infrastructure.memory.InMemoryOwnerRepository
import darcy.veterinary.infrastructure.memory.InMemoryPetRepository
import darcy.veterinary.presentation.desktop.today.SettableClock
import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class ClinicReportServiceTest {
    @Test
    fun `overview report summarizes clinic operations`() {
        val ids = SequenceIdGenerator()
        val ownerRepository = InMemoryOwnerRepository()
        val petRepository = InMemoryPetRepository()
        val appointmentRepository = InMemoryAppointmentRepository()
        val invoiceRepository = InMemoryInvoiceRepository()

        val ownerService = OwnerService(ownerRepository, ids)
        val patientService = PatientService(petRepository, ownerRepository, ids)
        val appointmentService = AppointmentService(appointmentRepository, petRepository, ids)
        val billingService = BillingService(invoiceRepository, petRepository, ids)
        val reportService = ClinicReportService(ownerRepository, petRepository, appointmentRepository, invoiceRepository) { Currency.IDR }

        val owner = ownerService.registerOwner("Report Owner", "0800000000")
        val pet = patientService.registerPet(owner.id, "Report Pet", "Dog")
        val todayAppointment = appointmentService.scheduleAppointment(
            pet.id,
            LocalDateTime.of(2026, 6, 19, 9, 0),
            "Today appointment"
        )
        appointmentService.completeAppointment(todayAppointment.id)
        appointmentService.scheduleAppointment(
            pet.id,
            LocalDateTime.of(2026, 6, 20, 9, 0),
            "Tomorrow appointment"
        )
        val paidInvoice = billingService.createInvoice(pet.id, listOf(ClinicService.CONSULTATION.toItem(), ClinicService.GROOMING.toItem()))
        billingService.markAsPaid(paidInvoice.id, PaymentMethod.CASH)
        billingService.createInvoice(pet.id, listOf(ClinicService.VACCINATION.toItem()))

        val report = reportService.generateOverview(LocalDate.of(2026, 6, 19))

        assertEquals(1, report.totalOwners)
        assertEquals(1, report.totalPets)
        assertEquals(2, report.totalAppointments)
        assertEquals(1, report.todayAppointments)
        assertEquals(1, report.completedAppointments)
        assertEquals(1, report.unpaidInvoices)
        assertEquals(Money(250_000, Currency.IDR), report.paidRevenue)
    }

    @Test
    fun `today counts by paid time, not by bill date`() {
        val old = bill(issuedAt = "2026-06-01T09:00")
        billing.markAsPaid(old.id, PaymentMethod.QRIS)
        clock.set("2026-06-20T09:00")
        billing.markAsPaid(bill(issuedAt = "2026-06-19T09:00").id, PaymentMethod.CASH)

        val report = today()

        assertEquals(rupiah(100_000), report.receivedToday[PaymentMethod.QRIS])
        assertEquals(rupiah(0), report.receivedToday[PaymentMethod.CASH])
        assertEquals(rupiah(100_000), report.receivedTodayTotal)
        assertEquals(rupiah(200_000), report.paidRevenue)
    }

    @Test
    fun `methods add up to the total after an undo`() {
        billing.markAsPaid(bill().id, PaymentMethod.CASH)
        billing.markAsPaid(bill().id, PaymentMethod.TRANSFER)
        val undone = bill().id
        billing.markAsPaid(undone, PaymentMethod.CARD)
        billing.undoPayment(undone, "Salah")

        val report = today()

        assertEquals(PaymentMethod.entries.toSet(), report.receivedToday.keys)
        assertEquals(rupiah(0), report.receivedToday[PaymentMethod.CARD])
        assertEquals(rupiah(200_000), report.receivedTodayTotal)
        assertEquals(report.receivedTodayTotal, report.receivedToday.values.reduce(Money::plus))
    }

    @Test
    fun `a bill without a paid time is only in the all-time total`() {
        invoices.save(bill().copy(paymentStatus = PaymentStatus.PAID))

        val report = today()

        assertEquals(rupiah(0), report.receivedTodayTotal)
        assertEquals(PaymentMethod.entries.toSet(), report.receivedToday.keys)
        assertEquals(rupiah(100_000), report.paidRevenue)
    }

    @Test
    fun `a bill paid today without a method is under null`() {
        invoices.save(
            bill().copy(paymentStatus = PaymentStatus.PAID, paidAt = LocalDateTime.of(2026, 6, 19, 8, 0))
        )

        val report = today()

        assertEquals(rupiah(100_000), report.receivedToday[null])
        assertEquals(rupiah(100_000), report.receivedTodayTotal)
    }

    private val clock = SettableClock("2026-06-19T09:00")
    private val pets = InMemoryPetRepository()
    private val owners = InMemoryOwnerRepository()
    private val invoices = InMemoryInvoiceRepository()
    private val billing = BillingService(invoices, pets, clock = clock)
    private val petId by lazy {
        PatientService(pets, owners).registerPet(OwnerService(owners).registerOwner("Budi", "0812000000").id, "Milo", "Cat").id
    }

    private fun bill(issuedAt: String = "2026-06-19T08:00") = billing.createInvoice(
        petId, listOf(ClinicService.CONSULTATION.toItem()), LocalDateTime.parse(issuedAt)
    )

    private fun today() =
        ClinicReportService(owners, pets, InMemoryAppointmentRepository(), invoices) { Currency.IDR }
            .generateOverview(LocalDate.of(2026, 6, 19))

    private fun rupiah(amount: Long) = Money(amount, Currency.IDR)
}
