package darcy.veterinary.infrastructure.storage

import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.InvoiceItem
import darcy.veterinary.domain.model.toItem
import darcy.veterinary.repository.AppointmentRepository
import darcy.veterinary.repository.InvoiceRepository
import darcy.veterinary.repository.InvoiceStatusHistoryRepository
import darcy.veterinary.repository.MedicalRecordRepository
import darcy.veterinary.repository.MedicalRecordRevisionRepository
import darcy.veterinary.repository.OwnerRepository
import darcy.veterinary.repository.PetRepository

/** The bill lines of an old file, which names a service once for each time it was done. */
internal fun linesOfCodes(codes: List<String>): List<InvoiceItem> =
    codes.mapNotNull(ClinicService::fromCode).groupingBy { it }.eachCount()
        .map { (service, quantity) -> service.toItem(quantity) }

interface ClinicStorage {
    fun saveAll(
        ownerRepository: OwnerRepository,
        petRepository: PetRepository,
        appointmentRepository: AppointmentRepository,
        medicalRecordRepository: MedicalRecordRepository,
        invoiceRepository: InvoiceRepository,
        revisionRepository: MedicalRecordRevisionRepository? = null,
        invoiceHistoryRepository: InvoiceStatusHistoryRepository? = null
    )

    fun loadAll(
        ownerRepository: OwnerRepository,
        petRepository: PetRepository,
        appointmentRepository: AppointmentRepository,
        medicalRecordRepository: MedicalRecordRepository,
        invoiceRepository: InvoiceRepository,
        revisionRepository: MedicalRecordRevisionRepository? = null,
        invoiceHistoryRepository: InvoiceStatusHistoryRepository? = null
    )
}
