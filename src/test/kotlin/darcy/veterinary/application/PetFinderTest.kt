package darcy.veterinary.application

import darcy.veterinary.infrastructure.memory.InMemoryOwnerRepository
import darcy.veterinary.infrastructure.memory.InMemoryPetRepository
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.jupiter.api.Test

class PetFinderTest {
    private val ids = SequenceIdGenerator()
    private val ownerRepository = InMemoryOwnerRepository()
    private val petRepository = InMemoryPetRepository()
    private val owners = OwnerService(ownerRepository, ids)
    private val patients = PatientService(petRepository, ownerRepository, ids)
    private val finder = PetFinder(owners, patients)

    private val nothing = FinderResult(emptyList(), emptyList())

    private fun budiWithMilo() {
        val budi = owners.registerOwner("Budi", "0812-3456-789")
        patients.registerPet(budi.id, "Milo", "Cat")
    }

    @Test
    fun `phone numbers are normalised to local digits`() {
        assertEquals("08123456789", normalizePhone("0812-3456-789"))
        assertEquals("08123456789", normalizePhone("+62 812 3456 789"))
        assertEquals("08123456789", normalizePhone("(62) 812.3456.789"))
        assertEquals("", normalizePhone("no number"))
    }

    @Test
    fun `same phone in different formats finds the owner`() {
        owners.registerOwner("Budi", "0812-3456-789")

        listOf("08123456789", "+62 812 3456 789", "62 8123456789").forEach {
            assertEquals("Budi", finder.ownerByPhone(it)?.fullName)
        }
        assertEquals("0812-3456-789", finder.ownerByPhone("08123456789")?.phoneNumber)
    }

    @Test
    fun `a different or digitless phone number finds no owner`() {
        owners.registerOwner("Budi", "0812-3456-789")
        owners.registerOwner("Sari", "unknown")

        assertNull(finder.ownerByPhone("0812-3456"))
        assertNull(finder.ownerByPhone(""))
        assertNull(finder.ownerByPhone("unknown"))
    }

    @Test
    fun `pet name finds the pet with its owner and typed phone`() {
        val budi = owners.registerOwner("Budi", "0812-3456-789")
        val milo = patients.registerPet(budi.id, "Milo", "Cat")
        patients.registerPet(budi.id, "Coco", "Dog")

        val result = finder.search("  mIl ")

        assertEquals(listOf(PetMatch(milo.id, "Milo", "Cat", "Budi", "0812-3456-789")), result.pets)
        assertEquals(emptyList(), result.ownersWithoutPets)
    }

    @Test
    fun `a match carries the breed`() {
        val budi = owners.registerOwner("Budi", "0812-3456-789")
        patients.registerPet(budi.id, "Coco", "DOG", "Beagle")

        assertEquals("Beagle", finder.search("coco").pets.single().breed)
    }

    @Test
    fun `owner name finds all of the owner's pets once`() {
        val owner = owners.registerOwner("Milo Wijaya", "0812000111")
        patients.registerPet(owner.id, "Milo", "Cat")
        patients.registerPet(owner.id, "Coco", "Dog")

        val result = finder.search("milo")

        assertEquals(listOf("Coco", "Milo"), result.pets.map { it.petName })
    }

    @Test
    fun `pets are sorted by pet name then owner name ignoring case`() {
        val zaki = owners.registerOwner("zaki Test", "0811000001")
        val ani = owners.registerOwner("Ani Test", "0811000002")
        patients.registerPet(zaki.id, "bobo", "Cat")
        patients.registerPet(zaki.id, "Coco", "Dog")
        patients.registerPet(ani.id, "Bobo", "Dog")
        patients.registerPet(ani.id, "alfa", "Dog")

        val result = finder.search("test")

        assertEquals(
            listOf("alfa" to "Ani Test", "Bobo" to "Ani Test", "bobo" to "zaki Test", "Coco" to "zaki Test"),
            result.pets.map { it.petName to it.ownerName }
        )
    }

    @Test
    fun `part of a phone number finds pets`() {
        budiWithMilo()

        assertEquals(listOf("Milo"), finder.search("3456").pets.map { it.petName })
        assertEquals(listOf("Milo"), finder.search("+62 812-34").pets.map { it.petName })
    }

    @Test
    fun `digits starting with 62 also match the middle of a number`() {
        val sari = owners.registerOwner("Sari", "0813-6299-000")
        patients.registerPet(sari.id, "Luna", "Cat")

        assertEquals(listOf("Luna"), finder.search("6299").pets.map { it.petName })
    }

    @Test
    fun `fewer than three digits or any letter does not search phones`() {
        budiWithMilo()

        assertEquals(nothing, finder.search("34"))
        assertEquals(nothing, finder.search("hp 3456"))
        assertEquals(nothing, finder.search("62"))
    }

    @Test
    fun `an owner found by name and phone appears once`() {
        val owner = owners.registerOwner("Toko 345", "0812345000")
        patients.registerPet(owner.id, "Milo", "Cat")
        owners.registerOwner("Kios 345", "0899345000")

        val result = finder.search("345")

        assertEquals(listOf("Milo"), result.pets.map { it.petName })
        assertEquals(listOf("Kios 345"), result.ownersWithoutPets.map { it.fullName })
    }

    @Test
    fun `owner without pets is listed separately`() {
        budiWithMilo()
        owners.registerOwner("budiman", "0855000002")
        owners.registerOwner("Budi Ahmad", "0855000001")

        val result = finder.search("budi")

        assertEquals(listOf("Milo"), result.pets.map { it.petName })
        assertEquals(listOf("Budi Ahmad", "budiman"), result.ownersWithoutPets.map { it.fullName })
    }

    @Test
    fun `a matched owner with pets is listed once, to add another to`() {
        budiWithMilo()
        owners.registerOwner("Budi Ahmad", "0855000001")

        val result = finder.search("budi")

        assertEquals(1, result.ownersWithPets.size)
        assertEquals(listOf("Budi Ahmad"), result.ownersWithoutPets.map { it.fullName })
        assertEquals(emptyList(), finder.search("milo").ownersWithPets, "Found by the pet, not the owner")
    }

    @Test
    fun `blank query returns nothing`() {
        budiWithMilo()
        owners.registerOwner("Sari Dewi", "0855000001")

        assertEquals(nothing, finder.search(""))
        assertEquals(nothing, finder.search("   "))
    }
}
