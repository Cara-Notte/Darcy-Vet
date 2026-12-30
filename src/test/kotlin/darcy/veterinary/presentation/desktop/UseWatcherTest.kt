package darcy.veterinary.presentation.desktop

import java.awt.Component
import java.awt.EventQueue
import java.awt.GraphicsEnvironment
import java.awt.event.InvocationEvent
import java.awt.event.MouseEvent
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Assumptions.assumeFalse

class UseWatcherTest {
    /** Notes where each click that reaches it was. */
    private class Clicked : Component() {
        val places: MutableList<Int> = Collections.synchronizedList(mutableListOf())

        init {
            enableEvents(java.awt.AWTEvent.MOUSE_EVENT_MASK)
        }

        override fun processMouseEvent(event: MouseEvent) {
            places += event.x
        }
    }

    private val window = Clicked()

    private fun EventQueue.click(x: Int) =
        postEvent(MouseEvent(window, MouseEvent.MOUSE_PRESSED, 0L, 0, x, 1, 1, false, MouseEvent.BUTTON1))

    /** Posts something that is no key or mouse event, and waits until its turn has come. */
    private fun EventQueue.waitForOther() {
        val arrived = CountDownLatch(1)
        postEvent(InvocationEvent(window) { arrived.countDown() })
        assertTrue(arrived.await(10, TimeUnit.SECONDS), "an event that is no input was held back")
    }

    @Test
    fun `a dropped click doesn't arrive, and everything else does`() {
        assumeFalse(GraphicsEnvironment.isHeadless())
        val answers = Collections.synchronizedList(mutableListOf(true, false, false, true))
        val queue = UseWatcher { answers.removeAt(0) }

        for (x in 1..4) queue.click(x)
        queue.waitForOther()

        assertEquals(listOf(1, 4), window.places.toList())
        assertTrue(answers.isEmpty(), "other events aren't asked about")
    }

    @Test
    fun `an error while asking doesn't stop the input`() {
        assumeFalse(GraphicsEnvironment.isHeadless())
        val queue = UseWatcher { throw IllegalStateException("no lock time") }

        for (x in 1..3) queue.click(x)
        queue.waitForOther()

        assertEquals(listOf(1, 2, 3), window.places.toList())
    }
}
