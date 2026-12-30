package darcy.veterinary.application

import darcy.veterinary.domain.model.Owner

/** One search box over pet names, owner names and phone numbers. */
class PetFinder(
    private val ownerService: OwnerService,
    private val patientService: PatientService
) {
    fun search(query: String): FinderResult {
        val text = query.trim()
        if (text.isEmpty()) return FinderResult(emptyList(), emptyList())

        val owners = ownerService.listOwners()
        val ownersById = owners.associateBy { it.id }
        val matchedOwners = owners.filter {
            it.fullName.contains(text, ignoreCase = true) || phoneMatches(it.phoneNumber, text)
        }
        val matchedOwnerIds = matchedOwners.map { it.id }.toSet()
        val pets = patientService.listPetListings()
        val ownerIdsWithPets = pets.map { it.ownerId }.toSet()

        val petMatches = pets
            .filter { it.ownerId in matchedOwnerIds || it.name.contains(text, ignoreCase = true) }
            .map { pet ->
                val owner = ownersById.getValue(pet.ownerId)
                PetMatch(pet.id, pet.name, pet.species, owner.fullName, owner.phoneNumber, pet.breed)
            }
            .sortedWith(
                compareBy<PetMatch, String>(String.CASE_INSENSITIVE_ORDER) { it.petName }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.ownerName }
            )

        return FinderResult(
            pets = petMatches,
            ownersWithoutPets = matchedOwners
                .filter { it.id !in ownerIdsWithPets }
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.fullName }),
            ownersWithPets = matchedOwners
                .filter { it.id in ownerIdsWithPets }
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.fullName })
        )
    }

    /** The owner with this whole number, however either one was written. */
    fun ownerByPhone(phone: String): Owner? {
        val wanted = normalizePhone(phone)
        if (wanted.isEmpty()) return null

        return ownerService.listOwners().firstOrNull { normalizePhone(it.phoneNumber) == wanted }
    }

    private fun phoneMatches(phoneNumber: String, query: String): Boolean {
        val digits = query.filter(Char::isDigit)
        if (digits.length < 3 || query.any(Char::isLetter)) return false

        val number = normalizePhone(phoneNumber)
        // "62" is the country code only at the start of a number; elsewhere it is two ordinary digits.
        return digits in number || (digits.startsWith("62") && number.startsWith(normalizePhone(query)))
    }
}

data class FinderResult(
    val pets: List<PetMatch>,
    val ownersWithoutPets: List<Owner>,
    /** Matched owners who have pets already, to add another to. */
    val ownersWithPets: List<Owner> = emptyList()
)

data class PetMatch(
    val petId: String,
    val petName: String,
    val species: String,
    val ownerName: String,
    val phone: String,
    val breed: String? = null
)

/** Digits only, with the Indonesian country code 62 written as the local 0. */
fun normalizePhone(value: String): String {
    val digits = value.filter(Char::isDigit)
    return if (digits.startsWith("62")) "0" + digits.removePrefix("62") else digits
}
