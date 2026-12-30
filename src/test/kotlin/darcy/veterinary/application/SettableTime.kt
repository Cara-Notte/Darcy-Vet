package darcy.veterinary.application

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/** A clock the test moves by hand. */
class SettableTime(private var now: Instant = Instant.parse("2026-12-25T09:00:00Z")) : Clock() {
    fun advance(time: Duration) {
        now = now.plus(time)
    }

    override fun instant(): Instant = now

    override fun getZone(): ZoneId = ZoneOffset.UTC

    override fun withZone(zone: ZoneId): Clock = this
}
