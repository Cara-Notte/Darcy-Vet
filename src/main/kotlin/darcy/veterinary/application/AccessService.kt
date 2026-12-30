package darcy.veterinary.application

import darcy.veterinary.domain.exception.InvalidClinicOperationException
import darcy.veterinary.domain.model.AccessState
import darcy.veterinary.domain.model.LOCK_MINUTES
import darcy.veterinary.infrastructure.diagnostics.Errors
import darcy.veterinary.infrastructure.security.SecretHasher
import darcy.veterinary.repository.AccessRepository
import java.security.SecureRandom
import java.text.Normalizer
import java.time.Clock
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale

/** What came of typing the password or the recovery code. */
sealed interface Attempt {
    data object Right : Attempt
    data object Wrong : Attempt

    /** Too many wrong tries: this one was not checked. */
    data class Wait(val seconds: Int) : Attempt
}

const val MIN_PASSWORD_LENGTH = 6

private const val FREE_TRIES = 5
private val WAIT: Duration = Duration.ofSeconds(30)

/** Without 0, O, 1, I and L, which look alike. */
private const val CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
private const val CODE_LENGTH = 16
private const val CODE_GROUP = 4

/**
 * The rules for the clinic's one password and its recovery code. Only hashes are stored. Wrong
 * passwords and wrong codes are counted together. Checking and hashing take noticeable time.
 */
class AccessService(
    private val repository: AccessRepository,
    private val hasher: SecretHasher,
    private val clock: Clock,
    private val random: SecureRandom = SecureRandom()
) {
    val hasPassword: Boolean
        get() = repository.load().password != null

    val codeConfirmed: Boolean
        get() = repository.load().codeConfirmed

    /** The time of the copy the password came with, until that password was typed once or replaced. */
    val passwordOfCopy: LocalDateTime?
        get() = repository.load().passwordOfCopy

    // Kept here because it is asked for at every mouse movement.
    @Volatile
    private var knownLockMinutes: Int? = null

    var lockMinutes: Int
        get() = knownLockMinutes ?: readLockMinutes()
        @Synchronized
        set(minutes) {
            if (minutes !in LOCK_MINUTES) {
                throw InvalidClinicOperationException("The lock time must be one of $LOCK_MINUTES minutes.")
            }
            update { it.copy(lockMinutes = minutes) }
            knownLockMinutes = minutes
        }

    @Synchronized
    private fun readLockMinutes(): Int = repository.load().lockMinutes.also { knownLockMinutes = it }

    /** Also starts the count of wrong tries anew. */
    @Synchronized
    fun setPassword(password: String) {
        val accepted = accepted(password)
        update { it.copy(password = hasher.hash(accepted), failures = 0, lastFailure = null, passwordOfCopy = null) }
    }

    @Synchronized
    fun tryPassword(password: String): Attempt = attempt(normalized(password), AccessState::password)

    @Synchronized
    fun tryCode(code: String): Attempt = attempt(plainCode(code), AccessState::code)

    /** Replaces any earlier code. The new one is unconfirmed, and can't be read back later. */
    @Synchronized
    fun newCode(): String {
        val code = String(CharArray(CODE_LENGTH) { CODE_ALPHABET[random.nextInt(CODE_ALPHABET.length)] })
        update { it.copy(code = hasher.hash(code), codeConfirmed = false) }
        return code.chunked(CODE_GROUP).joinToString("-")
    }

    /** The user has written the code down or printed it. */
    @Synchronized
    fun confirmCode() = update { it.copy(codeConfirmed = it.code != null) }

    /** Sets a new password if [code] is right. The code then stops working. */
    @Synchronized
    fun resetWithCode(code: String, newPassword: String): Attempt {
        // Checked first, so a password that is too short changes nothing.
        val accepted = accepted(newPassword)
        return attempt(plainCode(code), AccessState::code) {
            it.copy(password = hasher.hash(accepted), code = null, codeConfirmed = false, passwordOfCopy = null)
        }
    }

    /** For CARA's special start, when the password and the code are both lost. */
    @Synchronized
    fun removePassword() = update { AccessState(lockMinutes = it.lockMinutes) }

    private fun attempt(
        secret: String,
        hashOf: (AccessState) -> String?,
        whenRight: ((AccessState) -> AccessState)? = null
    ): Attempt {
        val state = repository.load()
        secondsToWait(state)?.let { return Attempt.Wait(it) }

        val hash = hashOf(state)
        return if (hash != null && hasher.matches(secret, hash)) {
            val changed = whenRight?.invoke(state) ?: state
            val cleared = changed.copy(
                failures = 0, lastFailure = null,
                // Whoever typed it knows it. The code says nothing about that.
                passwordOfCopy = changed.passwordOfCopy.takeIf { hash != state.password }
            )
            try {
                save(state, cleared)
            } catch (error: Exception) {
                // Only the count is lost, and a full disk must not keep the clinic out. A change must be saved.
                if (whenRight != null) throw error
                Errors.note(error, "access")
            }
            Attempt.Right
        } else {
            save(state, state.copy(failures = state.failures + 1, lastFailure = now()))
            Attempt.Wrong
        }
    }

    private fun secondsToWait(state: AccessState): Int? {
        if (state.failures < FREE_TRIES) return null
        var last = state.lastFailure ?: return null
        val now = now()
        if (last > now) {
            // The PC's clock was set back. The wait starts now, or it would last until the clock caught up.
            last = now
            save(state, state.copy(lastFailure = now))
        }
        val left = Duration.between(now, last + WAIT)
        if (left <= Duration.ZERO) return null
        // Rounded up, so it never says 0 seconds.
        return left.plusSeconds(1).minusNanos(1).seconds.toInt()
    }

    private fun update(change: (AccessState) -> AccessState) {
        val state = repository.load()
        save(state, change(state))
    }

    private fun save(before: AccessState, after: AccessState) {
        if (after != before) repository.save(after)
    }

    /** In UTC, so that changing the PC's time zone neither skips a wait nor makes it longer. */
    private fun now(): LocalDateTime = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)

    private fun accepted(password: String): String {
        val normalized = normalized(password)
        if (normalized.codePointCount(0, normalized.length) < MIN_PASSWORD_LENGTH) {
            throw InvalidClinicOperationException("A password needs at least $MIN_PASSWORD_LENGTH characters.")
        }
        return normalized
    }

    /** So that a letter such as é is the same however it was typed. */
    private fun normalized(password: String) = Normalizer.normalize(password, Normalizer.Form.NFC)

    /** Capitals, spaces and dashes don't matter when typing the code. */
    private fun plainCode(code: String) = code.filterNot { it == '-' || it.isWhitespace() }.uppercase(Locale.ROOT)
}
