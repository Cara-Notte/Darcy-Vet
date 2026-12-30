package darcy.veterinary.domain.model

import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test

class BreedsTest {
    private val suggested = mapOf(Species.DOG to 15, Species.CAT to 15, Species.RABBIT to 10, Species.BIRD to 10)

    @Test
    fun `only dogs, cats, rabbits and birds have common breeds, each named once`() {
        Species.entries.forEach { species ->
            val breeds = commonBreeds(species)
            assertEquals(suggested[species] ?: 0, breeds.size, species.name)
            assertEquals(breeds.size, breeds.map { it.lowercase() }.toSet().size, species.name)
            assertTrue(breeds.all { it.isNotBlank() && it == it.trim() }, species.name)
        }
    }

    @Test
    fun `dogs and cats start with Kampung`() {
        assertEquals("Kampung", commonBreeds(Species.DOG).first())
        assertEquals("Kampung", commonBreeds(Species.CAT).first())
    }

    @Test
    fun `suggestions follow the kind and what is typed, and are none for a fish`() {
        assertEquals(listOf("Persia", "Persia Peaknose"), breedSuggestions("CAT", "SIA", emptyList()).filter { "Persia" in it })
        assertEquals(listOf("German Shepherd"), breedSuggestions("DOG", " herd ", emptyList()))
        assertEquals(commonBreeds(Species.DOG).take(5), breedSuggestions("DOG", "", emptyList()))
        assertEquals(emptyList(), breedSuggestions("FISH", "", emptyList()))
        assertEquals(emptyList(), breedSuggestions("", "Per", emptyList()))
    }

    @Test
    fun `the clinic's own breeds come first, each once however it was written`() {
        val used = listOf("golden  retriever", "Golden Retriever ", "Pomsky")

        assertEquals(
            listOf("golden retriever", "Pomsky", "Kampung", "Beagle", "Bulldog"),
            breedSuggestions("DOG", "", used)
        )
        assertEquals(listOf("golden retriever"), breedSuggestions("DOG", "retriever", used).take(1))
        assertEquals(1, breedSuggestions("DOG", "golden", used).size)
        // What is typed already is not suggested.
        assertEquals(emptyList(), breedSuggestions("DOG", "pomsky", used))
        // A kind without common breeds still gets the clinic's own.
        assertEquals(listOf("Sumba"), breedSuggestions("Kuda", "su", listOf("Sumba")))
    }
}
