package darcy.veterinary.infrastructure.storage

import darcy.veterinary.domain.model.Appointment
import darcy.veterinary.domain.model.AppointmentStatus
import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.Invoice
import darcy.veterinary.domain.model.InvoiceItem
import darcy.veterinary.domain.model.InvoiceStatusHistory
import darcy.veterinary.domain.model.MedicalRecord
import darcy.veterinary.domain.model.MedicalRecordRevision
import darcy.veterinary.domain.model.Owner
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.PaymentStatus
import darcy.veterinary.domain.model.Pet
import darcy.veterinary.domain.model.PetSex
import darcy.veterinary.domain.model.ServiceName
import darcy.veterinary.domain.model.VisitType
import darcy.veterinary.repository.AppointmentRepository
import darcy.veterinary.repository.InvoiceRepository
import darcy.veterinary.repository.InvoiceStatusHistoryRepository
import darcy.veterinary.repository.MedicalRecordRepository
import darcy.veterinary.repository.MedicalRecordRevisionRepository
import darcy.veterinary.repository.OwnerRepository
import darcy.veterinary.repository.PetRepository
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class JsonClinicStorage(
    private val dataDirectory: Path = Path.of("data"),
    private val fileName: String = "clinic-data.json"
) : ClinicStorage {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
    }

    override fun saveAll(
        ownerRepository: OwnerRepository,
        petRepository: PetRepository,
        appointmentRepository: AppointmentRepository,
        medicalRecordRepository: MedicalRecordRepository,
        invoiceRepository: InvoiceRepository,
        revisionRepository: MedicalRecordRevisionRepository?,
        invoiceHistoryRepository: InvoiceStatusHistoryRepository?
    ) {
        Files.createDirectories(dataDirectory)
        val snapshot = ClinicSnapshot(
            owners = ownerRepository.findAll().map { it.toDto() },
            pets = petRepository.findAll().map { it.toDto() },
            appointments = appointmentRepository.findAll().map { it.toDto() },
            records = medicalRecordRepository.findAll().map { it.toDto() },
            invoices = invoiceRepository.findAll().map { it.toDto() },
            recordRevisions = revisionRepository?.findAll()?.map { it.toDto() }.orEmpty(),
            invoiceStatusHistory = invoiceHistoryRepository?.findAll()?.map { it.toDto() }.orEmpty()
        )
        Files.writeString(dataDirectory.resolve(fileName), json.encodeToString(snapshot))
    }

    override fun loadAll(
        ownerRepository: OwnerRepository,
        petRepository: PetRepository,
        appointmentRepository: AppointmentRepository,
        medicalRecordRepository: MedicalRecordRepository,
        invoiceRepository: InvoiceRepository,
        revisionRepository: MedicalRecordRevisionRepository?,
        invoiceHistoryRepository: InvoiceStatusHistoryRepository?
    ) {
        val file = dataDirectory.resolve(fileName)
        if (!Files.exists(file)) return

        val snapshot = json.decodeFromString<ClinicSnapshot>(Files.readString(file))
        snapshot.owners.map(OwnerDto::toDomain).forEach(ownerRepository::save)
        snapshot.pets.map(PetDto::toDomain).forEach(petRepository::save)
        snapshot.appointments.map(AppointmentDto::toDomain).forEach(appointmentRepository::save)
        snapshot.records.map(MedicalRecordDto::toDomain).forEach(medicalRecordRepository::save)
        snapshot.invoices.map(InvoiceDto::toDomain).forEach(invoiceRepository::save)
        snapshot.recordRevisions.map(MedicalRecordRevisionDto::toDomain).forEach { revisionRepository?.save(it) }
        snapshot.invoiceStatusHistory.map(InvoiceStatusHistoryDto::toDomain).forEach { invoiceHistoryRepository?.save(it) }
    }

    private fun Owner.toDto() = OwnerDto(id, fullName, phoneNumber, email)
    private fun Pet.toDto() = PetDto(
        id = id,
        ownerId = ownerId,
        name = name,
        species = species,
        breed = breed,
        age = age,
        sex = sex?.name,
        dateOfBirth = dateOfBirth?.toString(),
        weightKg = weightKg,
        allergies = allergies,
        medicalConditions = medicalConditions
    )
    private fun Appointment.toDto() = AppointmentDto(id, petId, scheduledAt.toString(), reason, status.name, visitType.name, veterinarianName, closedAt?.toString(), lastChangeReason, arrivedAt?.toString(), payLater)
    private fun MedicalRecord.toDto() = MedicalRecordDto(id, petId, appointmentId, diagnosis, treatment, notes, recordedAt.toString(), veterinarianName)
    private fun Invoice.toDto() = InvoiceDto(
        id = id,
        petId = petId,
        issuedAt = issuedAt.toString(),
        paymentStatus = paymentStatus.name,
        appointmentId = appointmentId,
        lines = items.map { it.toDto() },
        currency = currency.name,
        paymentMethod = paymentMethod?.name,
        paidAt = paidAt?.toString(),
        receiptNumber = receiptNumber
    )
    private fun InvoiceItem.toDto() = InvoiceLineDto(
        serviceId = serviceId,
        starter = (name as? ServiceName.Starter)?.service?.name,
        name = (name as? ServiceName.Typed)?.text,
        normalPrice = normalPrice,
        price = price,
        quantity = quantity
    )
    private fun MedicalRecordRevision.toDto() = MedicalRecordRevisionDto(id, recordId, diagnosis, treatment, notes, changedAt.toString(), veterinarianName)
    private fun InvoiceStatusHistory.toDto() = InvoiceStatusHistoryDto(id, invoiceId, fromStatus?.name, toStatus.name, changedAt.toString(), reason)

    @Serializable
    private data class ClinicSnapshot(
        val owners: List<OwnerDto> = emptyList(),
        val pets: List<PetDto> = emptyList(),
        val appointments: List<AppointmentDto> = emptyList(),
        val records: List<MedicalRecordDto> = emptyList(),
        val invoices: List<InvoiceDto> = emptyList(),
        val recordRevisions: List<MedicalRecordRevisionDto> = emptyList(),
        val invoiceStatusHistory: List<InvoiceStatusHistoryDto> = emptyList()
    )

    @Serializable
    private data class OwnerDto(
        val id: String,
        val fullName: String,
        val phoneNumber: String,
        val email: String? = null
    ) {
        fun toDomain() = Owner(id, fullName, phoneNumber, email)
    }

    @Serializable
    private data class PetDto(
        val id: String,
        val ownerId: String,
        val name: String,
        val species: String,
        val breed: String? = null,
        val age: Int? = null,
        val sex: String? = null,
        val dateOfBirth: String? = null,
        val weightKg: Double? = null,
        val allergies: List<String> = emptyList(),
        val medicalConditions: List<String> = emptyList()
    ) {
        fun toDomain() = Pet(
            id = id,
            ownerId = ownerId,
            name = name,
            species = species,
            breed = breed,
            age = age,
            sex = sex?.let(PetSex::valueOf),
            dateOfBirth = dateOfBirth?.let(LocalDate::parse),
            weightKg = weightKg,
            allergies = allergies,
            medicalConditions = medicalConditions
        )
    }

    @Serializable
    private data class AppointmentDto(
        val id: String,
        val petId: String,
        val scheduledAt: String,
        val reason: String,
        val status: String,
        val visitType: String = VisitType.GENERAL.name,
        val veterinarianName: String? = null,
        val closedAt: String? = null,
        val lastChangeReason: String? = null,
        val arrivedAt: String? = null,
        val payLater: Boolean = false
    ) {
        fun toDomain() = Appointment(
            id = id,
            petId = petId,
            scheduledAt = LocalDateTime.parse(scheduledAt),
            reason = reason,
            status = AppointmentStatus.valueOf(status),
            visitType = VisitType.valueOf(visitType),
            veterinarianName = veterinarianName,
            closedAt = closedAt?.let(LocalDateTime::parse),
            lastChangeReason = lastChangeReason,
            arrivedAt = arrivedAt?.let(LocalDateTime::parse),
            payLater = payLater
        )
    }

    @Serializable
    private data class MedicalRecordDto(
        val id: String,
        val petId: String,
        val appointmentId: String? = null,
        val diagnosis: String,
        val treatment: String,
        val notes: String,
        val recordedAt: String,
        val veterinarianName: String? = null
    ) {
        fun toDomain() = MedicalRecord(id, petId, appointmentId, diagnosis, treatment, notes, LocalDateTime.parse(recordedAt), veterinarianName)
    }

    @Serializable
    private data class InvoiceDto(
        val id: String,
        val petId: String,
        val issuedAt: String,
        val paymentStatus: String,
        /** Only in files from before bills kept their own prices, which have no [lines]. */
        val services: List<String> = emptyList(),
        val appointmentId: String? = null,
        val lines: List<InvoiceLineDto>? = null,
        val currency: String = Currency.IDR.name,
        val paymentMethod: String? = null,
        val paidAt: String? = null,
        val receiptNumber: Int? = null
    ) {
        fun toDomain() = Invoice(
            id = id,
            petId = petId,
            items = lines?.map(InvoiceLineDto::toDomain) ?: linesOfCodes(services),
            issuedAt = LocalDateTime.parse(issuedAt),
            paymentStatus = PaymentStatus.valueOf(paymentStatus),
            appointmentId = appointmentId,
            currency = Currency.valueOf(currency),
            paymentMethod = paymentMethod?.let(PaymentMethod::valueOf),
            paidAt = paidAt?.let(LocalDateTime::parse),
            receiptNumber = receiptNumber
        )
    }

    /** Has [starter] for a service the app came with, otherwise the typed [name]. */
    @Serializable
    private data class InvoiceLineDto(
        val serviceId: String,
        val starter: String? = null,
        val name: String? = null,
        val normalPrice: Long,
        val price: Long,
        val quantity: Int
    ) {
        fun toDomain() = InvoiceItem(
            serviceId = serviceId,
            name = starter?.let { ServiceName.Starter(ClinicService.valueOf(it)) }
                ?: ServiceName.Typed(requireNotNull(name) { "Service $serviceId has no name." }),
            normalPrice = normalPrice,
            price = price,
            quantity = quantity
        )
    }

    @Serializable
    private data class MedicalRecordRevisionDto(
        val id: String,
        val recordId: String,
        val diagnosis: String,
        val treatment: String,
        val notes: String,
        val changedAt: String,
        val veterinarianName: String? = null
    ) {
        fun toDomain() = MedicalRecordRevision(
            id, recordId, diagnosis, treatment, notes, LocalDateTime.parse(changedAt), veterinarianName
        )
    }

    @Serializable
    private data class InvoiceStatusHistoryDto(
        val id: String,
        val invoiceId: String,
        val fromStatus: String? = null,
        val toStatus: String,
        val changedAt: String,
        val reason: String
    ) {
        fun toDomain() = InvoiceStatusHistory(
            id = id,
            invoiceId = invoiceId,
            fromStatus = fromStatus?.let(PaymentStatus::valueOf),
            toStatus = PaymentStatus.valueOf(toStatus),
            changedAt = LocalDateTime.parse(changedAt),
            reason = reason
        )
    }
}
