package darcy.veterinary.domain.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class MoneyTest {
    private fun rupiah(amount: Long) = Money(amount, Currency.IDR)

    @Test
    fun `amounts in one currency are added and multiplied`() {
        assertEquals(rupiah(175_000), rupiah(150_000) + rupiah(25_000))
        assertEquals(rupiah(450_000), rupiah(150_000) * 3)
        assertEquals(rupiah(0), rupiah(150_000) * 0)
    }

    @Test
    fun `zero keeps its currency`() {
        assertEquals(Money(0, Currency.USD), Money.zero(Currency.USD))
        assertEquals(rupiah(500), Money.zero(Currency.IDR) + rupiah(500))
    }

    @Test
    fun `a negative amount is refused`() {
        assertFailsWith<IllegalArgumentException> { rupiah(-1) }
        assertFailsWith<IllegalArgumentException> { rupiah(500) * -1 }
    }

    @Test
    fun `two currencies cannot be added`() {
        assertFailsWith<IllegalArgumentException> { rupiah(1) + Money(1, Currency.USD) }
    }

    @Test
    fun `an amount too large to hold is refused rather than wrapped round`() {
        assertFailsWith<ArithmeticException> { rupiah(Long.MAX_VALUE) + rupiah(1) }
        assertFailsWith<ArithmeticException> { rupiah(Long.MAX_VALUE) * 2 }
    }
}
