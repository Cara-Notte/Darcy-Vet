package darcy.veterinary.presentation.desktop.access

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import darcy.veterinary.application.AccessService
import darcy.veterinary.application.Attempt
import darcy.veterinary.application.MIN_PASSWORD_LENGTH
import darcy.veterinary.domain.exception.InvalidClinicOperationException
import darcy.veterinary.domain.model.clinicName
import darcy.veterinary.domain.model.clinicNameBox
import darcy.veterinary.infrastructure.diagnostics.Errors
import darcy.veterinary.presentation.desktop.SlowWork
import darcy.veterinary.presentation.desktop.text.UiMessage
import java.time.LocalDateTime

/** What stands between starting the app and using it, in this order. */
enum class AccessStage {
    /** The clinic's name: first of all for a new clinic, and after the password for one that has no name yet. */
    CLINIC_NAME,
    MAKE_PASSWORD,
    ENTER_PASSWORD,

    /** The data file is damaged but opens. Told once each time the app is started. */
    DATA_DAMAGED,
    SHOW_CODE,

    /** Where the second copy goes. Asked once, and it can be skipped. */
    CHOOSE_PLACE,
    OPEN
}

/** Whether the first step also offers to bring a copy back. */
enum class RestoreOffer {
    /** There are records, which nobody may replace without a password. */
    NONE,
    OFFERED,

    /** There are no records, although there is a copy on the PC that has some. */
    DATA_MISSING
}

/** The steps after "Lupa kata sandi?". */
enum class ForgottenStep { CODE, NEW_PASSWORD }

/**
 * How long until the next try, after too many wrong ones. It keeps when the wait ends, so that it also passes while
 * nothing shows it. [nanos] only ever goes forward, unlike the PC's clock.
 */
class TryWait(private val nanos: () -> Long = System::nanoTime) {
    private var end = 0L

    /** As of the last [update]. */
    var seconds: Int? by mutableStateOf(null)
        private set

    fun start(seconds: Int) {
        end = nanos() + seconds * NANOS_PER_SECOND
        this.seconds = seconds
    }

    fun update() {
        if (seconds == null) return
        // Rounded up, so it never says 0 seconds.
        val left = (end - nanos() + NANOS_PER_SECOND - 1) / NANOS_PER_SECOND
        seconds = left.toInt().takeIf { left > 0 }
    }

    private companion object {
        private const val NANOS_PER_SECOND = 1_000_000_000L
    }
}

/** What is wrong with a new password that was typed twice, if anything. */
internal fun newPasswordProblem(password: String, again: String): UiMessage? = when {
    password.codePointCount(0, password.length) < MIN_PASSWORD_LENGTH -> UiMessage.PASSWORD_TOO_SHORT
    password != again -> UiMessage.PASSWORDS_DIFFER
    else -> null
}

/** What to say when checking or saving a password or code ended with [error]. */
internal fun accessProblem(error: Throwable): UiMessage {
    // The service counts a letter with its accent as one, so it can find a password shorter than it looked.
    if (error is InvalidClinicOperationException) return UiMessage.PASSWORD_TOO_SHORT
    Errors.note(error, "access")
    return UiMessage.ACCESS_FAILED
}

/** The data was just brought back from a copy of the time [to]. [now] is when that happened. */
class Restored(
    val to: LocalDateTime,
    val now: LocalDateTime,
    /** The copy brought its own password, which nobody has typed yet, so today's may not work any more. */
    val withItsPassword: Boolean = false
)

/**
 * Making, asking for and resetting the clinic's password, and showing its recovery code. Lives as long as the
 * app, and starts locked. Used from the UI thread only; [work] does the slow parts elsewhere, one at a time.
 */
class AccessViewModel(
    private val service: AccessService,
    private val work: SlowWork,
    val codePrinter: CodePrinter,
    /** The clinic's name, empty until it has one. */
    private val readClinicName: () -> String,
    /** False when it could not be saved. */
    private val writeClinicName: (String) -> Boolean,
    val wait: TryWait = TryWait(),
    /** Whether the second place was chosen or skipped. */
    private val placeAsked: () -> Boolean = { true },
    dataDamaged: Boolean = false,
    val restoreOffer: RestoreOffer = RestoreOffer.NONE,
    now: () -> LocalDateTime = LocalDateTime::now
) {
    private var hasPassword by mutableStateOf(service.hasPassword)
    private var codeConfirmed by mutableStateOf(service.codeConfirmed)
    private var locked by mutableStateOf(true)

    /** "Lanjutkan dulu" was pressed. Kept only here, so the next start shows a new code again. */
    private var postponed by mutableStateOf(false)

    private var damageToTell by mutableStateOf(dataDamaged)

    /** "Lanjutkan dulu" for a name that can't be saved. Kept only here, so the next start asks for it again. */
    private var namePostponed by mutableStateOf(false)

    /** The page for the name is then never shown before the password's, which is the first one instead. */
    private val namedAtStart = readClinicName().isNotEmpty()

    /** "Mulai dari awal" was pressed, although the data seems to be missing. */
    private var startedEmpty by mutableStateOf(false)

    /**
     * Set until that was read. When the copy's own password applies, that is known from the data, so it is also told
     * when the app was closed before the restore had ended.
     */
    var restored: Restored? by mutableStateOf(
        service.passwordOfCopy?.let { Restored(it, now(), withItsPassword = true) }
    )
        private set

    /** A restore has failed, and the data had to be opened anew. Told until somebody gets in. */
    var restoreFailed: UiMessage? by mutableStateOf(null)
        private set

    val stage: AccessStage
        get() = when {
            !hasPassword -> if (readClinicName().isEmpty()) AccessStage.CLINIC_NAME else AccessStage.MAKE_PASSWORD
            locked -> AccessStage.ENTER_PASSWORD
            // First, as its page has the way to a copy, which saving a name to damaged data may never reach.
            damageToTell -> AccessStage.DATA_DAMAGED
            readClinicName().isEmpty() && !namePostponed -> AccessStage.CLINIC_NAME
            !codeConfirmed && !postponed -> AccessStage.SHOW_CODE
            !placeAsked() -> AccessStage.CHOOSE_PLACE
            else -> AccessStage.OPEN
        }

    val clinicName: String
        get() = readClinicName()

    /** A clinic that is being set up: it has no records, and no code was ever saved. Over once the app was open. */
    private var firstStart by mutableStateOf(restoreOffer != RestoreOffer.NONE && !service.codeConfirmed)

    /** Before anything that can bring one of the four steps back, such as a new code or a new password. */
    private fun leaving() {
        if (stage == AccessStage.OPEN) firstStart = false
    }

    /**
     * Which step of the first start this is, counted from 0: the name, the password, the code, the place of the second
     * copy. Null on every other page, and for any other clinic, which would not have the four ahead of it.
     */
    val setupStep: Int?
        get() = if (!firstStart) null else when (stage) {
            AccessStage.CLINIC_NAME -> 0
            AccessStage.MAKE_PASSWORD -> 1
            AccessStage.SHOW_CODE -> 2
            AccessStage.CHOOSE_PLACE -> 3
            else -> null
        }

    /** Which of those four are behind. */
    val setupDone: List<Boolean>
        get() = listOf(readClinicName().isNotEmpty(), hasPassword, codeConfirmed, placeAsked())

    /** Whether to say that the data seems to be missing, before anything else. */
    val dataMissing: Boolean
        get() = !hasPassword && restoreOffer == RestoreOffer.DATA_MISSING && !startedEmpty

    /** Whether this step also offers to bring a copy back. Only the first one of a clinic without a password does. */
    val offersRestore: Boolean
        get() = !hasPassword && restoreOffer != RestoreOffer.NONE && (stage == AccessStage.CLINIC_NAME || namedAtStart)

    fun startEmpty() {
        startedEmpty = true
    }

    /** Without a password there would be no way back in. */
    val canLock: Boolean
        get() = hasPassword && !locked

    /** The step of a forgotten password, or null while the password itself is asked for. */
    var forgotten: ForgottenStep? by mutableStateOf(null)
        private set

    /** What is in the box for the clinic's name. Locking keeps it, as it says nothing about any record. */
    var typedName: String by mutableStateOf("")
        private set

    /** What is in the boxes. */
    var password: String by mutableStateOf("")
        private set
    var passwordAgain: String by mutableStateOf("")
        private set
    var typedCode: String by mutableStateOf("")
        private set

    /** The recovery code to write down. Null while it is being made, or when that failed. */
    var code: String? by mutableStateOf(null)
        private set

    /** Whether the page with the code, or with the name, may be left anyway: only after saving has failed. */
    var canContinue: Boolean by mutableStateOf(false)
        private set

    /** How often "Lanjut" was pressed without a name, each of which brings the keyboard back to its box. */
    var nameRefusals: Int by mutableStateOf(0)
        private set

    /** The code in the box was wrong and has not been changed since. */
    private var codeRefused by mutableStateOf(false)

    var message: UiMessage? by mutableStateOf(null)
        private set

    /** True while a password or code is being checked or saved. */
    var busy: Boolean by mutableStateOf(false)
        private set

    /** Whether a password or code may be tried now. */
    val canTry: Boolean
        get() = !busy && wait.seconds == null

    val canTryCode: Boolean
        get() = canTry && !codeRefused && typedCode.isNotBlank()

    fun changeName(text: String) = change { typedName = clinicNameBox(text) }

    /** The name, once it is one. */
    fun saveName() {
        if (busy || stage != AccessStage.CLINIC_NAME) return
        val name = clinicName(typedName)
        message = when {
            name.isEmpty() -> UiMessage.CLINIC_NAME_EMPTY
            !writeClinicName(name) -> UiMessage.ACCESS_FAILED
            else -> null
        }
        if (name.isEmpty()) nameRefusals++
        // The name must not keep a clinic from its records. A first start has none to keep it from. Once saving has
        // failed, the way past stays, also while the box is empty.
        canContinue = hasPassword && (message == UiMessage.ACCESS_FAILED || (canContinue && name.isEmpty()))
        if (message != null) return
        typedName = ""
        prepareCode()
    }

    fun changePassword(text: String) = change { password = text }

    fun changePasswordAgain(text: String) = change { passwordAgain = text }

    fun changeCode(text: String) {
        // A box also reports a moved cursor, which must not make the same code count as another try.
        if (text != typedCode) change {
            typedCode = text
            codeRefused = false
        }
    }

    private fun change(set: () -> Unit) {
        // What is being checked would be emptied afterwards, along with anything typed meanwhile.
        if (busy) return
        message = null
        set()
    }

    /** The first password. */
    fun makePassword() {
        val typed = checkedNewPassword() ?: return
        start({ service.setPassword(typed) }) {
            hasPassword = true
            passwordKnown()
            enter()
        }
    }

    fun unlock() {
        val typed = password
        wait.update()
        if (!canTry || typed.isEmpty()) return
        start({ service.tryPassword(typed) }) { attempt ->
            when (attempt) {
                Attempt.Right -> {
                    passwordKnown()
                    enter()
                }
                Attempt.Wrong -> {
                    password = ""
                    message = UiMessage.PASSWORD_WRONG
                }
                is Attempt.Wait -> wait.start(attempt.seconds)
            }
        }
    }

    fun forgot() = goTo(ForgottenStep.CODE)

    fun backToPassword() = goTo(null)

    private fun goTo(step: ForgottenStep?) {
        if (busy) return
        forgotten = step
        clearTyped()
    }

    /** The first step after a forgotten password. The code is used up only by [resetPassword]. */
    fun checkCode() {
        val typed = typedCode
        wait.update()
        if (!canTryCode) return
        start({ service.tryCode(typed) }) { attempt ->
            when (attempt) {
                Attempt.Right -> forgotten = ForgottenStep.NEW_PASSWORD
                Attempt.Wrong -> refuseCode()
                is Attempt.Wait -> wait.start(attempt.seconds)
            }
        }
    }

    private fun refuseCode() {
        codeRefused = true
        message = UiMessage.CODE_WRONG
    }

    /** The second step after a forgotten password. */
    fun resetPassword() {
        wait.update()
        if (!canTry) return
        val code = typedCode
        val typed = checkedNewPassword() ?: return
        start({ service.resetWithCode(code, typed) }) { attempt ->
            when (attempt) {
                Attempt.Right -> {
                    codeConfirmed = false
                    postponed = false
                    passwordKnown()
                    enter()
                }
                Attempt.Wrong -> {
                    forgotten = ForgottenStep.CODE
                    refuseCode()
                }
                is Attempt.Wait -> wait.start(attempt.seconds)
            }
        }
    }

    /** Shows a code that was just made and saved in Pengaturan. It covers the page until it is confirmed. */
    fun replaceCode(new: String) {
        leaving()
        codeConfirmed = false
        postponed = false
        canContinue = false
        message = null
        codePrinter.reset()
        // Locked meanwhile: unlocking makes another one.
        code = new.takeUnless { locked }
    }

    /** Makes the code to show, unless there is one. Also the second try after a failure. */
    fun prepareCode() {
        if (stage != AccessStage.SHOW_CODE || code != null) return
        codePrinter.reset()
        start(service::newCode, orContinue = true) {
            // Locked meanwhile: unlocking makes another one.
            if (!locked) code = it
        }
    }

    /** "Sudah saya simpan". */
    fun confirmCode() {
        if (code == null) return
        start(service::confirmCode, orContinue = true) {
            codeConfirmed = true
            code = null
        }
    }

    /** "Lanjutkan dulu": a full disk must not keep the clinic from its records. */
    fun continueForNow() {
        if (busy || !canContinue) return
        if (stage == AccessStage.CLINIC_NAME) {
            namePostponed = true
            typedName = ""
            canContinue = false
            message = null
            prepareCode()
            return
        }
        postponed = true
        code = null
        canContinue = false
        message = null
    }

    /** "Lanjutkan dulu" with damaged data. */
    fun continueDamaged() {
        if (stage != AccessStage.DATA_DAMAGED) return
        damageToTell = false
        prepareCode()
    }

    fun tellRestored(restored: Restored) {
        this.restored = restored
    }

    fun tellRestoreFailed(message: UiMessage) {
        restoreFailed = message
    }

    /** The page that said so inside the app is left. Which password to use is told until it was typed. */
    fun restoredSeen() {
        if (restored?.withItsPassword != true) restored = null
    }

    /** The password was typed or replaced, so nobody has to be told which one it is. */
    fun passwordKnown() {
        restored = restored?.let { Restored(it.to, it.now) }
    }

    fun lock() {
        if (!canLock) return
        leaving()
        locked = true
        code = null
        forgotten = null
        canContinue = false
        clearTyped()
    }

    /** For starting again right after the password was given. */
    fun startUnlocked() {
        hasPassword = service.hasPassword
        codeConfirmed = service.codeConfirmed
        enter()
    }

    private fun enter() {
        locked = false
        forgotten = null
        restoreFailed = null
        clearTyped()
        prepareCode()
    }

    private fun clearTyped() {
        password = ""
        passwordAgain = ""
        typedCode = ""
        codeRefused = false
        message = null
    }

    /** The new password in the boxes, or null after saying what is wrong with it. */
    private fun checkedNewPassword(): String? {
        if (busy) return null
        message = newPasswordProblem(password, passwordAgain)
        return password.takeIf { message == null }
    }

    /** With [orContinue], a failure lets the user go on without it. */
    private fun <T> start(slow: () -> T, orContinue: Boolean = false, done: (T) -> Unit) {
        if (busy) return
        busy = true
        message = null
        canContinue = false
        work.run(slow) { result ->
            busy = false
            result.onSuccess(done).onFailure {
                message = accessProblem(it)
                // Not after locking meanwhile, as then this page is gone.
                canContinue = orContinue && !locked
            }
        }
    }
}
