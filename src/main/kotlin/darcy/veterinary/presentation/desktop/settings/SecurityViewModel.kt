package darcy.veterinary.presentation.desktop.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import darcy.veterinary.application.AccessService
import darcy.veterinary.application.Attempt
import darcy.veterinary.infrastructure.diagnostics.Errors
import darcy.veterinary.presentation.desktop.SlowWork
import darcy.veterinary.presentation.desktop.access.TryWait
import darcy.veterinary.presentation.desktop.access.accessProblem
import darcy.veterinary.presentation.desktop.access.newPasswordProblem
import darcy.veterinary.presentation.desktop.text.UiMessage

/** What the current password is asked for in Pengaturan. */
enum class SecurityChange { PASSWORD, CODE }

/** "Keamanan" in Pengaturan. [onNewCode] shows a new recovery code, which is saved already. Used from the UI thread only. */
class SecurityViewModel(
    private val service: AccessService,
    private val work: SlowWork,
    private val onNewCode: (code: String) -> Unit,
    /** The service counts wrong tries here together with those at the locked screen. */
    val wait: TryWait = TryWait(),
    /** The password was typed, and is right. */
    private val onPasswordKnown: () -> Unit = {}
) {
    /** Null when it could not be read. */
    var lockMinutes: Int? by mutableStateOf(
        runCatching { service.lockMinutes }.onFailure { Errors.note(it, "access") }.getOrNull()
    )
        private set

    /** The change being asked about, or null. */
    var asking: SecurityChange? by mutableStateOf(null)
        private set

    var current: String by mutableStateOf("")
        private set
    var password: String by mutableStateOf("")
        private set
    var passwordAgain: String by mutableStateOf("")
        private set

    /** What is wrong in the question that is up. */
    var message: UiMessage? by mutableStateOf(null)
        private set

    var lockTimeFailed: Boolean by mutableStateOf(false)
        private set

    var passwordChanged: Boolean by mutableStateOf(false)
        private set

    var busy: Boolean by mutableStateOf(false)
        private set

    val canConfirm: Boolean
        get() = !busy && wait.seconds == null && current.isNotEmpty()

    fun changeLockMinutes(minutes: Int) {
        lockTimeFailed = try {
            service.lockMinutes = minutes
            lockMinutes = minutes
            false
        } catch (error: Exception) {
            Errors.note(error, "access")
            true
        }
    }

    fun ask(change: SecurityChange) {
        if (busy) return
        clear()
        passwordChanged = false
        wait.update()
        asking = change
    }

    fun dismiss() {
        // What is already being saved can't be taken back.
        if (busy) return
        clear()
        asking = null
    }

    fun changeCurrent(text: String) = change { current = text }

    fun changePassword(text: String) = change { password = text }

    fun changePasswordAgain(text: String) = change { passwordAgain = text }

    private fun change(set: () -> Unit) {
        if (busy) return
        message = null
        set()
    }

    fun confirm() {
        val change = asking ?: return
        wait.update()
        if (!canConfirm) return
        if (change == SecurityChange.PASSWORD) {
            // First, so that a slip here doesn't count as a try.
            message = newPasswordProblem(password, passwordAgain)
            if (message != null) return
        }
        val typed = current
        val new = password
        busy = true
        message = null
        work.run({
            val attempt = service.tryPassword(typed)
            // Made while the question is still up, so that a failure leaves the old password or code in use.
            val code = when {
                attempt != Attempt.Right -> null
                change == SecurityChange.CODE -> service.newCode()
                else -> null.also { service.setPassword(new) }
            }
            attempt to code
        }) { result ->
            busy = false
            result.onSuccess { (attempt, code) -> finish(attempt, code) }.onFailure { message = accessProblem(it) }
        }
    }

    private fun finish(attempt: Attempt, code: String?) {
        when (attempt) {
            Attempt.Right -> {
                clear()
                asking = null
                onPasswordKnown()
                if (code == null) passwordChanged = true else onNewCode(code)
            }
            Attempt.Wrong -> {
                current = ""
                message = UiMessage.PASSWORD_WRONG
            }
            is Attempt.Wait -> wait.start(attempt.seconds)
        }
    }

    private fun clear() {
        current = ""
        password = ""
        passwordAgain = ""
        message = null
    }
}
