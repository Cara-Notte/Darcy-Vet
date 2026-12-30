package darcy.veterinary.domain.model

import kotlin.test.Test
import kotlin.test.assertEquals

class ClinicNameTest {
    @Test
    fun `a name of only invisible characters counts as empty`() {
        val invisible = listOf("\u200B", "\u200B \u200D\u2060", "\uFEFF", "\u00AD", "\u3164", "\u2800", "\uFE0F", "\u200E\u200F")

        for (typed in invisible) assertEquals("", clinicName(typed), typed.map { it.code }.toString())
    }

    @Test
    fun `joiners inside emoji and scripts stay`() {
        val names = listOf(
            "Klinik \uD83D\uDC69\u200D\u2695\uFE0F", "\uD83D\uDC15\u200D\uD83E\uDDBA", "\u0D15\u0D4D\u200D", "\u0645\u06CC\u200C\u062E"
        )

        for (name in names) assertEquals(name, clinicName(name))
    }
}
