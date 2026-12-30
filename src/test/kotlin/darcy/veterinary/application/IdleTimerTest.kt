package darcy.veterinary.application

import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class IdleTimerTest {
    private val clock = SettableTime()
    private var minutes = 15
    private val timer = IdleTimer({ minutes }, clock)

    private fun minutes(count: Long) = clock.advance(Duration.ofMinutes(count))

    @Test
    fun `15 minutes without a touch is over`() {
        clock.advance(Duration.ofSeconds(14 * 60 + 59))
        assertFalse(timer.isOver())

        clock.advance(Duration.ofSeconds(1))

        assertTrue(timer.isOver())
    }

    @Test
    fun `a touch at 14 59 starts again`() {
        clock.advance(Duration.ofSeconds(14 * 60 + 59))

        assertFalse(timer.touched())

        clock.advance(Duration.ofSeconds(14 * 60 + 59))
        assertFalse(timer.isOver())
        clock.advance(Duration.ofSeconds(1))
        assertTrue(timer.isOver())
    }

    @Test
    fun `a first touch after 8 hours of sleep returns true and does not start again`() {
        clock.advance(Duration.ofHours(8))

        assertTrue(timer.touched())

        assertTrue(timer.touched())
        assertTrue(timer.isOver())
        timer.restart()
        assertFalse(timer.isOver())
        assertFalse(timer.touched())
    }

    @Test
    fun `a clock set back does not lock or block`() {
        minutes(10)
        clock.advance(Duration.ofDays(-2))

        assertFalse(timer.isOver())
        assertFalse(timer.touched())
        // And the time counts from there, without waiting for the clock to catch up.
        minutes(15)
        assertTrue(timer.isOver())
    }

    @Test
    fun `a clock set back with no touch still locks in time`() {
        clock.advance(Duration.ofDays(-2))
        assertFalse(timer.isOver())

        minutes(15)

        assertTrue(timer.isOver())
    }

    @Test
    fun `a changed lock time counts at once`() {
        minutes(6)
        assertFalse(timer.isOver())

        minutes = 5

        assertTrue(timer.isOver())
    }
}
