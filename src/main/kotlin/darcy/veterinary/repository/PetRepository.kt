package darcy.veterinary.repository

import darcy.veterinary.domain.model.Pet

/** A pet as a list shows it. */
data class PetListing(val id: String, val ownerId: String, val name: String, val species: String, val breed: String?)

interface PetRepository {
    fun save(pet: Pet): Pet
    fun findById(id: String): Pet?
    fun findAll(): List<Pet>

    /** What a search shows of every pet, in the order of [findAll]. Quick enough to read on each key. */
    fun findListings(): List<PetListing>

    /** Those of [ids] that exist, each once. No other pet is read. */
    fun findByIds(ids: Collection<String>): List<Pet>
    fun findByOwnerId(ownerId: String): List<Pet>
    fun search(keyword: String): List<Pet>

    /** The breed of each pet of the kind [species], whatever its capitals. Reads nothing else about any pet. */
    fun findBreeds(species: String): List<String>
}
