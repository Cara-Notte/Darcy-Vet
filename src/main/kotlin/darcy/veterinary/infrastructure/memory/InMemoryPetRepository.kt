package darcy.veterinary.infrastructure.memory

import darcy.veterinary.domain.model.Pet
import darcy.veterinary.repository.PetListing
import darcy.veterinary.repository.PetRepository

class InMemoryPetRepository : PetRepository {
    private val pets = linkedMapOf<String, Pet>()

    override fun save(pet: Pet): Pet {
        pets[pet.id] = pet
        return pet
    }

    override fun findById(id: String): Pet? = pets[id]

    override fun findAll(): List<Pet> = pets.values.toList()

    override fun findListings(): List<PetListing> =
        pets.values.map { PetListing(it.id, it.ownerId, it.name, it.species, it.breed) }

    override fun findByIds(ids: Collection<String>): List<Pet> = ids.toSet().mapNotNull(pets::get)

    override fun findByOwnerId(ownerId: String): List<Pet> = pets.values.filter { it.ownerId == ownerId }

    override fun findBreeds(species: String): List<String> =
        pets.values.filter { it.species.trim().equals(species.trim(), ignoreCase = true) }.mapNotNull { it.breed }

    override fun search(keyword: String): List<Pet> {
        val query = keyword.trim()
        if (query.isBlank()) return emptyList()

        return pets.values.filter { pet ->
            pet.name.contains(query, ignoreCase = true) ||
                pet.species.contains(query, ignoreCase = true) ||
                pet.breed?.contains(query, ignoreCase = true) == true
        }
    }
}
