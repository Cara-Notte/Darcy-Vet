package darcy.veterinary.domain.model

import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.jupiter.api.Test

class SpeciesTest {
    private val words = mapOf(
        Species.DOG to listOf("Anjing", "Dog"),
        Species.CAT to listOf("Kucing", "Cat"),
        Species.RABBIT to listOf("Kelinci", "Rabbit"),
        Species.BIRD to listOf("Burung", "Bird"),
        Species.HAMSTER to listOf("Hamster"),
        Species.GUINEA_PIG to listOf("Marmut", "Guinea pig"),
        Species.HEDGEHOG to listOf("Landak mini", "Hedgehog"),
        Species.SUGAR_GLIDER to listOf("Sugar glider"),
        Species.CIVET to listOf("Musang", "Civet"),
        Species.CHICKEN to listOf("Ayam", "Chicken"),
        Species.TURTLE to listOf("Kura-kura", "Kura kura", "Turtle"),
        Species.LIZARD to listOf("Kadal", "Lizard"),
        Species.SNAKE to listOf("Ular", "Snake"),
        Species.FISH to listOf("Ikan", "Fish")
    )

    @Test
    fun `every kind is known by its words, whatever the capitals and spaces around them`() {
        assertEquals(Species.entries.toSet(), words.keys)
        words.forEach { (species, typed) ->
            typed.forEach { word ->
                listOf(word, word.lowercase(), word.uppercase(), "  $word ").forEach {
                    assertEquals(species, Species.typedAs(it), "'$it'")
                }
            }
        }
    }

    @Test
    fun `anything else is not guessed`() {
        listOf("Kucing Persia", "anjing kampung", "Kuda", "Ferret", "Kura", "Lan dak", "").forEach {
            assertNull(Species.typedAs(it), "'$it'")
        }
    }

    @Test
    fun `a narrower or different animal is not turned into a kind`() {
        listOf("Iguana", "Gecko", "Tokek", "Landak", "Tortoise").forEach { assertNull(Species.typedAs(it), "'$it'") }
    }

    @Test
    fun `only a code is a stored kind`() {
        Species.entries.forEach { assertEquals(it, Species.of(it.name)) }
        listOf("Hamster", "dog", " DOG", "Kuda", "").forEach { assertNull(Species.of(it), "'$it'") }
    }
}
