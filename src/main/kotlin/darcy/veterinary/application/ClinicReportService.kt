package darcy.veterinary.application

import darcy.veterinary.domain.model.AppointmentStatus
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.Invoice
import darcy.veterinary.domain.model.Money
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.PaymentStatus
import darcy.veterinary.repository.AppointmentRepository
import darcy.veterinary.repository.InvoiceRepository
import darcy.veterinary.repository.OwnerRepository
import darcy.veterinary.repository.PetRepository
import java.time.LocalDate

data class ClinicOverviewReport(
    val reportDate: LocalDate,
    val totalOwners: Int,
    val totalPets: Int,
    val totalAppointments: Int,
    val todayAppointments: Int,
    val completedAppointments: Int,
    val cancelledAppointments: Int,
    val unpaidInvoices: Int,
    val paidInvoices: Int,
    val voidedInvoices: Int,
    val paidRevenue: Money,
    /** By method, of bills paid on [reportDate]. The null key holds those that have no method. */
    val receivedToday: Map<PaymentMethod?, Money>,
    val receivedTodayTotal: Money,
    /** Of the visits booked for [reportDate]. */
    val completedToday: Int
)

class ClinicReportService(
    private val ownerRepository: OwnerRepository,
    private val petRepository: PetRepository,
    private val appointmentRepository: AppointmentRepository,
    private val invoiceRepository: InvoiceRepository,
    private val currency: () -> Currency
) {
    fun generateOverview(reportDate: LocalDate = LocalDate.now()): ClinicOverviewReport {
        val appointments = appointmentRepository.findAll()
        val invoices = invoiceRepository.findAll()
        val paid = invoices.filter { it.paymentStatus == PaymentStatus.PAID }
        val zero = Money.zero(currency())
        val receivedToday = receivedByMethod(paid, reportDate)

        return ClinicOverviewReport(
            reportDate = reportDate,
            totalOwners = ownerRepository.findAll().size,
            totalPets = petRepository.findListings().size,
            totalAppointments = appointments.size,
            todayAppointments = appointments.count { it.scheduledAt.toLocalDate() == reportDate },
            completedAppointments = appointments.count { it.status == AppointmentStatus.COMPLETED },
            cancelledAppointments = appointments.count { it.status == AppointmentStatus.CANCELLED },
            unpaidInvoices = invoices.count { it.paymentStatus == PaymentStatus.UNPAID },
            paidInvoices = invoices.count { it.paymentStatus == PaymentStatus.PAID },
            voidedInvoices = invoices.count { it.paymentStatus == PaymentStatus.VOIDED },
            paidRevenue = paid.fold(zero) { sum, invoice -> sum + invoice.total() },
            receivedToday = receivedToday,
            receivedTodayTotal = receivedToday.values.fold(zero, Money::plus),
            completedToday = appointments.count {
                it.scheduledAt.toLocalDate() == reportDate && it.status == AppointmentStatus.COMPLETED
            }
        )
    }

    /** The [ClinicOverviewReport.receivedTodayTotal] of [day], without reading the rest of the report. */
    fun receivedOn(day: LocalDate): Money =
        receivedByMethod(invoiceRepository.findPaidOn(day), day).values.fold(Money.zero(currency()), Money::plus)

    /** The one rule for what counts as received on [day]: the bills paid then, by how they were paid. */
    private fun receivedByMethod(bills: List<Invoice>, day: LocalDate): Map<PaymentMethod?, Money> {
        val zero = Money.zero(currency())
        val received = PaymentMethod.entries.associateWith<PaymentMethod?, Money> { zero }.toMutableMap()
        bills.filter { it.paymentStatus == PaymentStatus.PAID && it.paidAt?.toLocalDate() == day }.forEach {
            received[it.paymentMethod] = (received[it.paymentMethod] ?: zero) + it.total()
        }
        return received
    }
}
