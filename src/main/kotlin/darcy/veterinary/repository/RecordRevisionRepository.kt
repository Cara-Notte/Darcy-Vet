package darcy.veterinary.repository

import darcy.veterinary.domain.model.MedicalRecordRevision

interface MedicalRecordRevisionRepository {
    fun save(revision: MedicalRecordRevision): MedicalRecordRevision
    fun findAll(): List<MedicalRecordRevision>
    fun findByRecordId(recordId: String): List<MedicalRecordRevision>

    /** The versions of all of [recordIds] in one go, in the order they were saved. */
    fun findByRecordIds(recordIds: Collection<String>): List<MedicalRecordRevision>
}
