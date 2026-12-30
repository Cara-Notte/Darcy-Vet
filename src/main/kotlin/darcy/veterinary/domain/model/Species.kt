package darcy.veterinary.domain.model

/**
 * The kinds of animal to choose from. A pet's kind is stored as one of these names, or as the text the clinic typed.
 * The words are those that mean a kind, in either language.
 */
enum class Species(vararg words: String) {
    DOG("anjing", "dog"),
    CAT("kucing", "cat"),
    RABBIT("kelinci", "rabbit"),
    BIRD("burung", "bird"),
    HAMSTER("hamster"),
    GUINEA_PIG("marmut", "guinea pig"),
    HEDGEHOG("landak mini", "hedgehog"),
    SUGAR_GLIDER("sugar glider"),
    CIVET("musang", "civet"),
    CHICKEN("ayam", "chicken"),
    TURTLE("kura-kura", "kura kura", "turtle"),
    LIZARD("kadal", "lizard"),
    SNAKE("ular", "snake"),
    FISH("ikan", "fish");

    /**
     * Only the kind's own word in each language. A narrower or different animal, such as "Iguana" or "Tortoise",
     * stays as the clinic typed it.
     */
    internal val words: List<String> = words.toList()

    companion object {
        /** The kind with this code. Null for anything typed. */
        fun of(stored: String): Species? = entries.firstOrNull { it.name == stored }

        /** The kind that [text] as a whole names, whatever its capitals. Null when it says more or something else. */
        fun typedAs(text: String): Species? {
            val typed = text.trim()
            return entries.firstOrNull { species -> species.words.any { it.equals(typed, ignoreCase = true) } }
        }
    }
}
