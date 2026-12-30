package darcy.veterinary.domain.model

/** Breeds to suggest while typing. For birds, the kind of bird. Empty for the kinds without suggestions. */
fun commonBreeds(species: Species): List<String> = when (species) {
    Species.DOG -> listOf(
        "Kampung", "Beagle", "Bulldog", "Chihuahua", "Chow Chow", "Dachshund", "German Shepherd",
        "Golden Retriever", "Labrador Retriever", "Maltese", "Pomeranian", "Poodle", "Pug", "Shih Tzu",
        "Siberian Husky"
    )

    Species.CAT -> listOf(
        "Kampung", "Anggora", "Persia", "Persia Peaknose", "Himalaya", "Maine Coon", "British Shorthair",
        "Scottish Fold", "Ragdoll", "Siam", "Bengal", "Sphynx", "Munchkin", "Exotic Shorthair", "Russian Blue"
    )

    Species.RABBIT -> listOf(
        "Lokal", "Anggora", "Holland Lop", "Netherland Dwarf", "Lionhead", "Rex", "Flemish Giant",
        "English Spot", "Dutch", "Fuzzy Lop"
    )

    Species.BIRD -> listOf(
        "Lovebird", "Kenari", "Parkit", "Falk", "Murai Batu", "Kacer", "Perkutut", "Merpati", "Beo", "Kakatua"
    )

    Species.HAMSTER, Species.GUINEA_PIG, Species.HEDGEHOG, Species.SUGAR_GLIDER, Species.CIVET, Species.CHICKEN,
    Species.TURTLE, Species.LIZARD, Species.SNAKE, Species.FISH -> emptyList()
}

private const val MOST_SUGGESTED = 5
private val SPACES = Regex("\\s+")

/**
 * The breeds to offer for a pet of the kind [species] while [typed] is what its box holds: those the clinic [used]
 * before, then the common ones, that have [typed] anywhere in them. Each once, whatever its capitals and spaces.
 */
fun breedSuggestions(species: String, typed: String, used: List<String>): List<String> {
    val wanted = typed.trim()
    val common = Species.of(species)?.let(::commonBreeds).orEmpty()
    return (used + common)
        .map { it.trim().replace(SPACES, " ") }
        .distinctBy { it.lowercase() }
        .filter { it.isNotEmpty() && it.contains(wanted, ignoreCase = true) && !it.equals(wanted, ignoreCase = true) }
        .take(MOST_SUGGESTED)
}
