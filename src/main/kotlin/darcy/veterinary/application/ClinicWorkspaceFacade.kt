package darcy.veterinary.application

import darcy.veterinary.domain.model.AppointmentStatus
import darcy.veterinary.domain.model.InvoiceItem
import darcy.veterinary.domain.model.Money
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.PaymentStatus
import darcy.veterinary.domain.model.PetSex
import darcy.veterinary.domain.model.VisitType
import java.time.LocalDate
import java.time.LocalDateTime

class ClinicWorkspaceFacade(
    private val ownerService: OwnerService,
    private val patientService: PatientService,
    private val appointmentService: AppointmentService,
    private val recordService: MedicalRecordService,
    private val billingService: BillingService
) {
    fun patientChart(petId: String): PatientChartViewData {
        val pet = patientService.getPet(petId)
        val owner = ownerService.getOwner(pet.ownerId)

        return PatientChartViewData(
            patient = PatientChartHeader(
                id = pet.id,
                name = pet.name,
                species = pet.species,
                breed = pet.breed,
                age = pet.age,
                sex = pet.sex,
                dateOfBirth = pet.dateOfBirth,
                weightKg = pet.weightKg,
                allergies = pet.allergies,
                medicalConditions = pet.medicalConditions
            ),
            owner = OwnerChartHeader(
                id = owner.id,
                fullName = owner.fullName,
                phoneNumber = owner.phoneNumber,
                email = owner.email
            ),
            appointments = appointmentService.listAppointmentsByPet(pet.id)
                .sortedByDescending { it.scheduledAt }
                .map {
                    AppointmentTimelineRow(
                        id = it.id,
                        scheduledAt = it.scheduledAt,
                        reason = it.reason,
                        status = it.status,
                        visitType = it.visitType,
                        veterinarianName = it.veterinarianName
                    )
                },
            records = recordService.listRecordsByPet(pet.id)
                .sortedByDescending { it.recordedAt }
                .map {
                    RecordTimelineRow(
                        id = it.id,
                        appointmentId = it.appointmentId,
                        diagnosis = it.diagnosis,
                        treatment = it.treatment,
                        notes = it.notes,
                        recordedAt = it.recordedAt,
                        veterinarianName = it.veterinarianName
                    )
                },
            invoices = billingService.listInvoicesByPet(pet.id)
                .sortedByDescending { it.issuedAt }
                .map {
                    InvoiceTimelineRow(
                        id = it.id,
                        issuedAt = it.issuedAt,
                        paymentStatus = it.paymentStatus,
                        total = it.total(),
                        appointmentId = it.appointmentId,
                        items = it.items,
                        paymentMethod = it.paymentMethod
                    )
                }
        )
    }
}

data class PatientChartViewData(
    val patient: PatientChartHeader,
    val owner: OwnerChartHeader,
    val appointments: List<AppointmentTimelineRow>,
    val records: List<RecordTimelineRow>,
    val invoices: List<InvoiceTimelineRow>
)

data class PatientChartHeader(
    val id: String,
    val name: String,
    val species: String,
    val breed: String?,
    val age: Int?,
    val sex: PetSex?,
    val dateOfBirth: LocalDate?,
    val weightKg: Double?,
    val allergies: List<String>,
    val medicalConditions: List<String>
)

data class OwnerChartHeader(
    val id: String,
    val fullName: String,
    val phoneNumber: String,
    val email: String?
)

data class AppointmentTimelineRow(
    val id: String,
    val scheduledAt: LocalDateTime,
    val reason: String,
    val status: AppointmentStatus,
    val visitType: VisitType,
    val veterinarianName: String?
)

data class RecordTimelineRow(
    val id: String,
    val appointmentId: String?,
    val diagnosis: String,
    val treatment: String,
    val notes: String,
    val recordedAt: LocalDateTime,
    val veterinarianName: String?
)

data class InvoiceTimelineRow(
    val id: String,
    val issuedAt: LocalDateTime,
    val paymentStatus: PaymentStatus,
    val total: Money,
    /** The visit the bill belongs to. Bills from before visits were linked have none. */
    val appointmentId: String?,
    val items: List<InvoiceItem>,
    val paymentMethod: PaymentMethod?
)
