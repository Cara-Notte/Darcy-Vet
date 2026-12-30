package darcy.veterinary.application

import darcy.veterinary.infrastructure.database.DatabaseConfig
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.jupiter.api.io.TempDir

/** The search finds the same, in the same order, whichever store the records are in. */
class PetSearchStoresTest {
    @TempDir
    lateinit var tempDir: Path

    private class Store(val owners: OwnerService, val patients: PatientService) {
        val finder = PetFinder(owners, patients)

        /** Names only, as the two stores give their records different IDs. */
        fun found(query: String): List<List<String>> = with(finder.search(query)) {
            listOf(
                pets.map { "${it.petName}/${it.species}/${it.breed}/${it.ownerName}/${it.phone}" },
                ownersWithoutPets.map { it.fullName },
                ownersWithPets.map { it.fullName }
            )
        }

        init {
            fun owner(name: String, phone: String) = owners.registerOwner(name, phone).id
            val rene = owner("RENÉ Ångström", "0812-3456 789")
            patients.registerPet(rene, "Émile", "CAT", breed = "Persia", allergies = listOf("Ayam", "Debu"))
            patients.registerPet(rene, "milo", "Naga air", medicalConditions = listOf("Diabetes"))
            val percent = owner("Budi 100%", "+62 813 111 222")
            patients.registerPet(percent, "Milo", "DOG")
            patients.registerPet(owner("Sari_Dewi", "62856-000-111"), "Coco_2", "RABBIT")
            owner("Tanpa Hewan", "0899 123 456")
        }
    }

    @Test
    fun `both stores find the same`() {
        val memory = InMemoryStores().let { Store(it.owners, it.patients) }
        val sqlite = AppRuntimeFactory.sqlite(DatabaseConfig(tempDir.resolve("darcy-vet.db"), tempDir.resolve("backups")))
            .let { Store(it.ownerService, it.patientService) }
        val queries = listOf(
            "rené", "ÉMILE", "émile", "emile", "ångström", "MILO", " mil ", "%", "0%", "_", "o_2", "0812 3456", "0812-3456-789",
            "+62 812 345", "62813", "0813111222", "62 856", "123", "89", "zzz", ""
        )

        for (query in queries) assertEquals(memory.found(query), sqlite.found(query), query)
        assertEquals(listOf("Émile/CAT/Persia/RENÉ Ångström/0812-3456 789"), sqlite.found("émile")[0])
        assertEquals(listOf("Budi 100%"), sqlite.found("%")[2])
        assertEquals(1, sqlite.found("_")[0].size)
        assertEquals(2, sqlite.found("+62 812 345")[0].size)
    }

    private class InMemoryStores {
        private val ownerRepository = darcy.veterinary.infrastructure.memory.InMemoryOwnerRepository()
        private val ids = SequenceIdGenerator()
        val owners = OwnerService(ownerRepository, ids)
        val patients = PatientService(darcy.veterinary.infrastructure.memory.InMemoryPetRepository(), ownerRepository, ids)
    }
}
