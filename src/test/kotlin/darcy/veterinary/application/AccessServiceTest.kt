package darcy.veterinary.application

import darcy.veterinary.domain.exception.InvalidClinicOperationException
import darcy.veterinary.domain.model.AccessState
import darcy.veterinary.domain.model.LOCK_MINUTES
import darcy.veterinary.infrastructure.memory.InMemoryAccessRepository
import darcy.veterinary.infrastructure.security.SecretHasher
import darcy.veterinary.repository.AccessRepository
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AccessServiceTest {
    private class CountingRepository : AccessRepository {
        private val stored = InMemoryAccessRepository()
        var loads = 0
        var saves = 0
        var fullDisk = false

        /** What happens between reading and saving, such as another try. */
        @Volatile
        var whileLoading: () -> Unit = {}

        override fun load(): AccessState {
            loads++
            return stored.load().also { whileLoading() }
        }

        override fun save(state: AccessState) {
            if (fullDisk) throw IllegalStateException("disk full")
            saves++
            stored.save(state)
        }
    }

    private val repository = CountingRepository()
    private val clock = SettableTime()
    private val service = service()

    private fun service(clock: Clock = this.clock) = AccessService(repository, SecretHasher(rounds = 1), clock)

    /** The same moments as [clock], on a PC set to another time zone. */
    private fun clockIn(zone: String): Clock = object : Clock() {
        override fun instant(): Instant = this@AccessServiceTest.clock.instant()
        override fun getZone(): ZoneId = ZoneId.of(zone)
        override fun withZone(zone: ZoneId): Clock = clockIn(zone.id)
    }

    private fun seconds(count: Long) = clock.advance(Duration.ofSeconds(count))

    private fun wrongTries(count: Int) = repeat(count) { assertEquals(Attempt.Wrong, service.tryPassword("wrong!")) }

    @Test
    fun `a password that came with a copy is told until it was typed or replaced`() {
        val copy = LocalDateTime.of(2026, 12, 24, 17, 45)
        fun fromCopy() {
            service.setPassword("rahasia")
            repository.save(repository.load().copy(passwordOfCopy = copy))
        }
        fromCopy()
        val code = service.newCode()
        service.tryPassword("wrong!")
        assertEquals(Attempt.Right, service.tryCode(code))
        assertEquals(copy, service.passwordOfCopy, "The code says nothing about the password")
        service.tryPassword("rahasia")
        assertNull(service.passwordOfCopy)

        fromCopy()
        service.resetWithCode(code, "rahasia baru")
        assertNull(service.passwordOfCopy)
        fromCopy()
        service.setPassword("rahasia baru")
        assertNull(service.passwordOfCopy)
    }

    @Test
    fun `5 characters are refused and 6 of any kind are enough`() {
        val refused = assertFailsWith<InvalidClinicOperationException> { service.setPassword("q7#x!") }
        assertFalse("q7#x!" in refused.toString())
        assertFalse(service.hasPassword)
        // Three emoji are six UTF-16 units but only three characters.
        assertFailsWith<InvalidClinicOperationException> { service.setPassword("\uD83D\uDC36\uD83D\uDC31\uD83D\uDC30") }

        for (password in listOf("123456", "      ", "!@#$%^", "\u00e9\u00e9\u00e9\u00e9\u00e9\u00e9")) {
            service.setPassword(password)

            assertTrue(service.hasPassword)
            assertEquals(Attempt.Right, service.tryPassword(password))
        }
    }

    @Test
    fun `capitals and spaces count`() {
        service.setPassword("Melati 12")

        assertEquals(Attempt.Wrong, service.tryPassword("melati 12"))
        assertEquals(Attempt.Wrong, service.tryPassword("Melati12"))
        assertEquals(Attempt.Wrong, service.tryPassword("Melati 12 "))
        assertEquals(Attempt.Right, service.tryPassword("Melati 12"))
    }

    @Test
    fun `é typed in two ways is the same password`() {
        service.setPassword("caf\u00e9 12")

        assertEquals(Attempt.Right, service.tryPassword("cafe\u0301 12"))
        // Five characters once joined.
        assertFailsWith<InvalidClinicOperationException> { service.setPassword("cafe\u03011") }
    }

    @Test
    fun `the 6th try waits 30 seconds, also in a new service on the same data`() {
        service.setPassword("rahasia")

        wrongTries(5)

        assertEquals(Attempt.Wait(30), service.tryPassword("wrong!"))
        assertEquals(Attempt.Wait(30), service().tryPassword("rahasia"))
        seconds(10)
        assertEquals(Attempt.Wait(20), service.tryPassword("rahasia"))
        clock.advance(Duration.ofMillis(19_001))
        assertEquals(Attempt.Wait(1), service.tryPassword("rahasia"))
        clock.advance(Duration.ofMillis(999))
        assertEquals(Attempt.Right, service.tryPassword("rahasia"))
    }

    @Test
    fun `after waiting, each further wrong try waits 30 seconds again, and a right one starts the count anew`() {
        service.setPassword("rahasia")
        wrongTries(5)

        repeat(3) {
            seconds(30)
            wrongTries(1)
            assertEquals(Attempt.Wait(30), service.tryPassword("wrong!"))
        }
        seconds(30)
        assertEquals(Attempt.Right, service.tryPassword("rahasia"))

        wrongTries(5)
        assertEquals(Attempt.Wait(30), service.tryPassword("wrong!"))
    }

    @Test
    fun `a waiting try is not checked, even when right`() {
        service.setPassword("rahasia")
        wrongTries(5)
        val saves = repository.saves

        assertEquals(Attempt.Wait(30), service.tryPassword("rahasia"))
        assertEquals(Attempt.Wait(30), service.tryPassword("wrong!"))

        assertEquals(saves, repository.saves)
        assertEquals(5, repository.load().failures)
    }

    @Test
    fun `a last failure in the future waits at most 30 seconds`() {
        service.setPassword("rahasia")
        wrongTries(5)
        clock.advance(Duration.ofDays(-400))

        assertEquals(Attempt.Wait(30), service.tryPassword("rahasia"))

        seconds(30)
        assertEquals(Attempt.Right, service.tryPassword("rahasia"))
    }

    @Test
    fun `wrong codes count the same way`() {
        service.setPassword("rahasia")
        val code = service.newCode()

        repeat(3) { assertEquals(Attempt.Wrong, service.tryCode("AAAA-AAAA-AAAA-AAAA")) }
        wrongTries(2)

        assertEquals(Attempt.Wait(30), service.tryCode(code))
        assertEquals(Attempt.Wait(30), service.tryPassword("rahasia"))
        assertEquals(Attempt.Wait(30), service.resetWithCode(code, "password baru"))
        seconds(30)
        assertEquals(Attempt.Right, service.tryCode(code))
        wrongTries(5)
    }

    @Test
    fun `a code matches in small letters, without dashes and with spaces`() {
        val code = service.newCode()

        assertTrue(Regex("([A-Z2-9]{4}-){3}[A-Z2-9]{4}").matches(code), "unexpected shape")
        for (typed in listOf(code, code.lowercase(), code.replace("-", ""), " " + code.replace("-", " ") + " ")) {
            assertEquals(Attempt.Right, service.tryCode(typed))
        }
    }

    @Test
    fun `1,000 codes hold none of 0, O, 1, I, L and are all different`() {
        val codes = List(1_000) { service.newCode() }

        assertTrue(codes.none { code -> code.any { it in "0O1IL" } })
        assertEquals(1_000, codes.toSet().size)
    }

    @Test
    fun `a new code replaces the old one and is unconfirmed until confirmed`() {
        assertFalse(service.codeConfirmed)
        service.confirmCode()
        assertFalse(service.codeConfirmed, "there is no code to confirm")
        val old = service.newCode()
        service.confirmCode()
        assertTrue(service.codeConfirmed)

        val new = service.newCode()

        assertNotEquals(old, new)
        assertFalse(service.codeConfirmed)
        assertEquals(Attempt.Wrong, service.tryCode(old))
        assertEquals(Attempt.Right, service.tryCode(new))
    }

    @Test
    fun `after a reset the old code and old password no longer work`() {
        service.setPassword("rahasia")
        val code = service.newCode()
        service.confirmCode()
        wrongTries(1)
        val saves = repository.saves

        assertEquals(Attempt.Right, service.resetWithCode(code, "password baru"))

        assertEquals(saves + 1, repository.saves)
        assertFalse(service.codeConfirmed)
        assertEquals(0, repository.load().failures)
        assertEquals(Attempt.Wrong, service.tryCode(code))
        assertEquals(Attempt.Wrong, service.tryPassword("rahasia"))
        assertEquals(Attempt.Right, service.tryPassword("password baru"))
    }

    @Test
    fun `a reset with a wrong code changes no password and counts`() {
        service.setPassword("rahasia")
        service.newCode()

        assertEquals(Attempt.Wrong, service.resetWithCode("AAAA-AAAA-AAAA-AAAA", "password baru"))

        assertEquals(1, repository.load().failures)
        assertEquals(Attempt.Right, service.tryPassword("rahasia"))
    }

    @Test
    fun `a reset with a password that is too short changes nothing`() {
        service.setPassword("rahasia")
        val code = service.newCode()
        val before = repository.load()

        assertFailsWith<InvalidClinicOperationException> { service.resetWithCode(code, "12345") }

        assertEquals(before, repository.load())
        assertEquals(Attempt.Right, service.tryCode(code))
    }

    @Test
    fun `setting a password clears the failed tries and keeps the code`() {
        service.setPassword("rahasia")
        val code = service.newCode()
        service.confirmCode()
        wrongTries(5)

        service.setPassword("password baru")

        assertTrue(service.codeConfirmed)
        assertEquals(Attempt.Right, service.tryCode(code))
    }

    @Test
    fun `removing the password clears everything but the lock time`() {
        service.lockMinutes = 30
        service.setPassword("rahasia")
        service.newCode()
        service.confirmCode()
        wrongTries(5)

        service.removePassword()

        assertFalse(service.hasPassword)
        assertEquals(AccessState(lockMinutes = 30), repository.load())
    }

    @Test
    fun `an ordinary unlock saves nothing`() {
        service.setPassword("rahasia")
        val saves = repository.saves

        service.tryPassword("rahasia")

        assertEquals(saves, repository.saves)
    }

    @Test
    fun `the lock time starts at 15, takes only the offered times and is read once`() {
        assertEquals(15, service.lockMinutes)
        val loads = repository.loads
        repeat(100) { assertEquals(15, service.lockMinutes) }
        assertEquals(loads, repository.loads)

        for (minutes in LOCK_MINUTES) {
            service.lockMinutes = minutes
            assertEquals(minutes, service.lockMinutes)
            assertEquals(minutes, service().lockMinutes)
        }
        assertFailsWith<InvalidClinicOperationException> { service.lockMinutes = 7 }
        assertEquals(60, service.lockMinutes)
    }

    @Test
    fun `what is stored contains neither the password nor the code`() {
        service.setPassword("Rahasia-123")
        val code = service.newCode()
        val state = repository.load()

        for (hash in listOf(state.password, state.code)) {
            val stored = checkNotNull(hash)
            assertFalse("Rahasia-123" in stored)
            assertFalse(code in stored)
            assertFalse(code.replace("-", "") in stored)
        }
        assertFalse(state.password!! in state.toString())
        assertFalse(state.code!! in state.toString())
        service.removePassword()
        assertNull(repository.load().password)
    }

    @Test
    fun `changing the PC's time zone neither skips a wait nor makes it longer`() {
        service(clockIn("Asia/Jakarta")).setPassword("rahasia")
        repeat(5) { assertEquals(Attempt.Wrong, service(clockIn("Asia/Jakarta")).tryPassword("wrong!")) }

        assertEquals(Attempt.Wait(30), service(clockIn("Asia/Tokyo")).tryPassword("rahasia"))
        seconds(10)
        assertEquals(Attempt.Wait(20), service(clockIn("Europe/London")).tryPassword("rahasia"))
        seconds(20)
        assertEquals(Attempt.Right, service(clockIn("Asia/Tokyo")).tryPassword("rahasia"))
    }

    @Test
    fun `a right password or code opens also when the count can't be cleared, but a reset has to be saved`() {
        service.setPassword("rahasia")
        val code = service.newCode()
        wrongTries(2)
        repository.fullDisk = true

        assertEquals(Attempt.Right, service.tryPassword("rahasia"))
        assertEquals(Attempt.Right, service.tryCode(code))
        assertFailsWith<IllegalStateException> { service.resetWithCode(code, "password baru") }

        repository.fullDisk = false
        assertEquals(Attempt.Right, service.tryPassword("rahasia"))
        assertEquals(Attempt.Right, service.tryCode(code))
    }

    /** Starts [second] when [first] has read what is stored but not saved yet, and waits for both. */
    private fun atOnce(first: () -> Unit, second: () -> Unit) {
        val reading = CountDownLatch(1)
        val secondDone = CountDownLatch(1)
        repository.whileLoading = {
            repository.whileLoading = {}
            reading.countDown()
            // Long enough for the second to finish first, if nothing held it back.
            secondDone.await(300, TimeUnit.MILLISECONDS)
        }
        val threads = listOf(
            thread { first() },
            thread {
                reading.await()
                second()
                secondDone.countDown()
            }
        )
        threads.forEach { it.join(10_000) }
        assertTrue(threads.none { it.isAlive })
    }

    @Test
    fun `two tries at once are both counted, and the second waits when the first was one too many`() {
        service.setPassword("rahasia")
        val outcomes = Collections.synchronizedList(mutableListOf<Attempt>())
        val wrong: () -> Unit = { outcomes += service.tryPassword("wrong!") }

        atOnce(wrong, wrong)
        assertEquals(2, repository.load().failures)

        wrongTries(2)
        outcomes.clear()
        atOnce(wrong, wrong)
        // As a set: each notes its outcome only after it has let the other one go on.
        assertEquals(setOf(Attempt.Wrong, Attempt.Wait(30)), outcomes.toSet())
        assertEquals(5, repository.load().failures)
    }

    @Test
    fun `changing the lock time during a try loses neither`() {
        service.setPassword("rahasia")

        atOnce({ service.tryPassword("wrong!") }, { service.lockMinutes = 30 })

        assertEquals(30, repository.load().lockMinutes)
        assertEquals(1, repository.load().failures)
    }
}
