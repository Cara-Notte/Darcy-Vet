package darcy.veterinary.domain.model

import java.time.LocalDateTime

/** The times without use after which the app can be set to lock, in minutes. */
val LOCK_MINUTES = listOf(5, 15, 30, 60)

private const val DEFAULT_LOCK_MINUTES = 15

/** What is stored about the clinic's password. [password] and [code] are hashes. */
data class AccessState(
    val password: String? = null,
    val code: String? = null,
    val codeConfirmed: Boolean = false,
    val lockMinutes: Int = DEFAULT_LOCK_MINUTES,
    val failures: Int = 0,
    /** In UTC. */
    val lastFailure: LocalDateTime? = null,
    /** Until it is typed once: the password came with a copy of this time that was brought back. */
    val passwordOfCopy: LocalDateTime? = null
) {
    /** Leaves the hashes out, so that they can't end up in a log. */
    override fun toString() =
        "AccessState(codeConfirmed=$codeConfirmed, lockMinutes=$lockMinutes, " +
            "failures=$failures, lastFailure=$lastFailure, passwordOfCopy=$passwordOfCopy)"
}
