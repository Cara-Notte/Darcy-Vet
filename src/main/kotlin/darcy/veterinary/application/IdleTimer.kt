package darcy.veterinary.application

import java.time.Clock
import java.time.Duration

/**
 * How long the app has been left alone. It compares times of day instead of counting down, so the
 * time the PC sleeps counts too.
 */
class IdleTimer(private val minutes: () -> Int, private val clock: Clock) {
    private var lastUse = clock.instant()

    /**
     * A key press or mouse movement. True when it came too late and the app must lock. It then
     * doesn't count as use: only [restart] starts the time again.
     */
    fun touched(): Boolean {
        if (isOver()) return true
        restart()
        return false
    }

    fun isOver(): Boolean {
        val now = clock.instant()
        // The PC's clock was set back. Counting from now avoids waiting for it to catch up.
        if (now < lastUse) lastUse = now
        return Duration.between(lastUse, now) >= Duration.ofMinutes(minutes().toLong())
    }

    fun restart() {
        lastUse = clock.instant()
    }
}
