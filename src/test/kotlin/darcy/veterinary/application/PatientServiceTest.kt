package darcy.veterinary.application

import darcy.veterinary.infrastructure.memory.InMemoryOwnerRepository
import darcy.veterinary.infrastructure.memory.InMemoryPetRepository
import kotlin.test.assertEquals
import org.junit.jupiter.api.Test

class PatientServiceTest {
    private val ids = SequenceIdGenerator()
    private val ownerRepository = InMemoryOwnerRepository()
    private val patients = PatientService(InMemoryPetRepository(), ownerRepository, ids)
    private val owner = OwnerService(ownerRepository, ids).registerOwner("Budi", "0812345678").id

    @Test
    fun `breeds used before are those of that kind, each once and in order`() {
        listOf("Persia", "anggora", "persia", null, " ").forEach { patients.registerPet(owner, "Milo", "CAT", it) }
        patients.registerPet(owner, "Coco", "DOG", "Beagle")
        patients.registerPet(owner, "Jaka", "Kuda", "Sumba")

        assertEquals(listOf("anggora", "Persia"), patients.breedsUsed("CAT"))
        assertEquals(listOf("Sumba"), patients.breedsUsed(" kuda "))
        assertEquals(emptyList(), patients.breedsUsed("FISH"))
        assertEquals(emptyList(), patients.breedsUsed(""))
    }
}
