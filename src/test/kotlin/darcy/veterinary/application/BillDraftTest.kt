package darcy.veterinary.application

import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.InvoiceItem
import darcy.veterinary.domain.model.PricedService
import darcy.veterinary.domain.model.ServiceName
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BillDraftTest {
    private val grooming = PricedService("SRV-G", ServiceName.Starter(ClinicService.GROOMING), 200_000)
    private val nails = PricedService("SRV-N", ServiceName.Typed("Potong kuku"), 40_000)

    /** As saved: the list has since gone from 150.000 to 200.000, and this bill charged 120.000. */
    private val saved = InvoiceItem("SRV-G", grooming.name, normalPrice = 150_000, price = 120_000)
    private val opened = BillDraft(listOf(saved))

    @Test
    fun `a saved line keeps its price when the list has changed and one more is added`() {
        assertFalse(opened.changed)
        assertEquals(listOf(saved.copy(quantity = 2)), opened.add(grooming).items)
        assertEquals(listOf(saved.copy(quantity = 2)), opened.addOne("SRV-G").items)
    }

    @Test
    fun `taken to zero and added back keeps the saved price`() {
        val empty = opened.removeOne("SRV-G")
        assertEquals(emptyList(), empty.items)
        assertTrue(empty.changed)

        val back = empty.add(grooming)

        assertEquals(listOf(saved), back.items)
        assertFalse(back.changed)
    }

    @Test
    fun `a service not on the saved bill takes the list price`() {
        val draft = opened.add(nails)

        assertEquals(listOf(saved, InvoiceItem("SRV-N", nails.name, 40_000)), draft.items)
        assertTrue(draft.changed)
        assertFalse(draft.removeOne("SRV-N").changed)
    }

    @Test
    fun `normal price goes back to the one saved on the bill`() {
        val draft = opened.useNormalPrice("SRV-G")

        assertEquals(listOf(saved.copy(price = 150_000)), draft.items)
        assertTrue(draft.changed)
    }

    @Test
    fun `a changed price counts for every one of that service`() {
        val draft = opened.addOne("SRV-G").setPrice("SRV-G", 300_000)

        assertEquals(listOf(saved.copy(price = 300_000, quantity = 2)), draft.items)
    }

    @Test
    fun `price can be zero but not negative`() {
        assertEquals(0, opened.setPrice("SRV-G", 0).items.single().price)
        assertFailsWith<IllegalArgumentException> { opened.setPrice("SRV-G", -1) }
    }

    @Test
    fun `two saved lines for one service stay two until one is touched`() {
        val other = saved.copy(price = 90_000)
        val draft = BillDraft(listOf(saved, other))

        assertEquals(listOf(saved, other), draft.items)
        assertFalse(draft.changed)
        assertEquals(listOf(saved, other.copy(quantity = 2)), draft.addOne("SRV-G").items)
        assertEquals(listOf(saved), draft.removeOne("SRV-G").items)
        assertEquals(listOf(150_000L, 150_000L), draft.useNormalPrice("SRV-G").items.map { it.price })
    }
}
