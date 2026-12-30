package darcy.veterinary.presentation.desktop.settings

import darcy.veterinary.application.AccessService
import darcy.veterinary.application.Attempt
import darcy.veterinary.application.IdleTimer
import darcy.veterinary.application.SettableTime
import darcy.veterinary.domain.model.AccessState
import darcy.veterinary.infrastructure.memory.InMemoryAccessRepository
import darcy.veterinary.infrastructure.security.SecretHasher
import darcy.veterinary.presentation.desktop.SlowWork
import darcy.veterinary.presentation.desktop.access.TryWait
import darcy.veterinary.presentation.desktop.text.UiMessage
import darcy.veterinary.repository.AccessRepository
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val PASSWORD = "rahasia"

class SecurityViewModelTest {
    private class Repository : AccessRepository {
        private val stored = InMemoryAccessRepository()
        var fullDisk = false
        override fun load() = stored.load()
        override fun save(state: AccessState) {
            if (fullDisk) throw IllegalStateException("disk full")
            stored.save(state)
        }
    }

    private val repository = Repository()
    private val clock = SettableTime()
    private val service = AccessService(repository, SecretHasher(rounds = 1), clock).apply { setPassword(PASSWORD) }
    private val held = mutableListOf<() -> Unit>()
    private var holding = false
    private val newCodes = mutableListOf<String>()
    private var nanos = 0L
    private val viewModel = SecurityViewModel(
        service, SlowWork({ if (holding) held += it else it() }, { it() }), { newCodes += it }, TryWait { nanos }
    )

    private fun fill(current: String, new: String = "", again: String = new) {
        viewModel.changeCurrent(current)
        viewModel.changePassword(new)
        viewModel.changePasswordAgain(again)
    }

    @Test
    fun `Ganti kata sandi and Buat kode baru ask for the current password and use the same waiting time`() {
        service.newCode()
        service.confirmCode()
        repeat(2) { service.tryPassword("salah!") }

        viewModel.ask(SecurityChange.PASSWORD)
        repeat(2) {
            fill("salah!", "kata baru")
            viewModel.confirm()
            assertEquals(UiMessage.PASSWORD_WRONG, viewModel.message)
            assertEquals("", viewModel.current)
            assertEquals("kata baru", viewModel.password)
        }
        viewModel.dismiss()
        viewModel.ask(SecurityChange.CODE)
        fill("salah!")
        viewModel.confirm()
        assertNull(viewModel.wait.seconds)

        fill(PASSWORD)
        viewModel.confirm()
        assertEquals(30, viewModel.wait.seconds)
        assertFalse(viewModel.canConfirm)
        assertEquals(Attempt.Wait(30), service.tryPassword(PASSWORD))
        assertTrue(newCodes.isEmpty())

        // It also passes while the question isn't up, and nothing counts it down.
        viewModel.dismiss()
        clock.advance(Duration.ofSeconds(30))
        nanos += 30_000_000_000
        viewModel.ask(SecurityChange.CODE)
        assertNull(viewModel.wait.seconds)
        fill(PASSWORD)
        assertTrue(viewModel.canConfirm)
        viewModel.confirm()
        assertEquals(Attempt.Right, service.tryCode(newCodes.single()))
        assertNull(viewModel.asking)
        service.confirmCode()

        viewModel.ask(SecurityChange.PASSWORD)
        fill(PASSWORD, "kata baru")
        viewModel.confirm()
        assertTrue(viewModel.passwordChanged)
        assertNull(viewModel.asking)
        assertEquals("", viewModel.current + viewModel.password + viewModel.passwordAgain)
        assertEquals(Attempt.Right, service.tryPassword("kata baru"))
        assertTrue(service.codeConfirmed, "the code keeps working")
    }

    @Test
    fun `a slip in the new password doesn't count as a try`() {
        viewModel.ask(SecurityChange.PASSWORD)
        fill("salah!", "12345")
        viewModel.confirm()
        assertEquals(UiMessage.PASSWORD_TOO_SHORT, viewModel.message)
        fill("salah!", "kata baru", "kata bary")
        viewModel.confirm()
        assertEquals(UiMessage.PASSWORDS_DIFFER, viewModel.message)

        assertEquals(0, repository.load().failures)
    }

    @Test
    fun `a double click changes once, and nothing can be taken back meanwhile`() {
        viewModel.ask(SecurityChange.CODE)
        fill(PASSWORD)
        holding = true

        viewModel.confirm()
        viewModel.confirm()
        viewModel.dismiss()

        assertEquals(1, held.size)
        assertEquals(SecurityChange.CODE, viewModel.asking)
        held.single()()
        assertEquals(1, newCodes.size)
    }

    @Test
    fun `a password that can't be saved says so and keeps the old one`() {
        viewModel.ask(SecurityChange.PASSWORD)
        fill(PASSWORD, "kata baru")
        repository.fullDisk = true

        viewModel.confirm()

        assertEquals(UiMessage.ACCESS_FAILED, viewModel.message)
        assertFalse(viewModel.passwordChanged)
        assertEquals(SecurityChange.PASSWORD, viewModel.asking)
        assertEquals(Attempt.Right, service.tryPassword(PASSWORD))
    }

    @Test
    fun `the lock time is saved and used at once`() {
        val timer = IdleTimer({ service.lockMinutes }, clock)
        assertEquals(15, viewModel.lockMinutes)
        clock.advance(Duration.ofMinutes(6))
        assertFalse(timer.isOver())

        viewModel.changeLockMinutes(5)

        assertTrue(timer.isOver())
        assertEquals(5, viewModel.lockMinutes)
        assertEquals(5, repository.load().lockMinutes)
    }

    @Test
    fun `a lock time that can't be saved says so and stays as it was`() {
        repository.fullDisk = true

        viewModel.changeLockMinutes(60)

        assertTrue(viewModel.lockTimeFailed)
        assertEquals(15, viewModel.lockMinutes)
        assertEquals(15, service.lockMinutes)
        repository.fullDisk = false
        viewModel.changeLockMinutes(60)
        assertFalse(viewModel.lockTimeFailed)
    }
}
