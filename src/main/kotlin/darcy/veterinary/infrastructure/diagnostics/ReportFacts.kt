package darcy.veterinary.infrastructure.diagnostics

import darcy.veterinary.infrastructure.backup.LocalState
import darcy.veterinary.infrastructure.backup.LocalStateStore
import darcy.veterinary.infrastructure.database.DatabaseConfig
import darcy.veterinary.infrastructure.database.DatabaseConnectionFactory
import darcy.veterinary.infrastructure.database.DatabaseMigrator
import darcy.veterinary.infrastructure.database.appliedVersion
import darcy.veterinary.infrastructure.database.checkDataFile
import darcy.veterinary.infrastructure.database.openReadOnly
import java.sql.SQLException
import java.time.LocalDateTime

/**
 * What a [ProblemReport] says about the data and its copies. Only words from here, numbers and times: no folder, no
 * clinic's name and no printer. One that can't be read doesn't hide the others.
 */
fun reportFacts(config: DatabaseConfig, state: LocalStateStore): List<String> = listOf(
    fact("Data file") { checkDataFile(config.databasePath).name.lowercase() },
    fact("Newest migration") {
        val known = DatabaseMigrator(DatabaseConnectionFactory(config)).newestVersion
        "${openReadOnly(config.databasePath).use(::appliedVersion)}, this version knows $known"
    }
) + try {
    copyFacts(state.loadOrThrow())
} catch (error: Exception) {
    listOf("Copies: ${unreadable(error)}")
}

private fun copyFacts(state: LocalState): List<String> = listOf(
    "Copy on this PC: ${copyFact(state.lastOnPc, state.pcFailed)}",
    "Second place: " + when {
        state.place != null -> "chosen"
        state.placeAsked -> "skipped"
        else -> "not asked yet"
    },
    "Copy in the second place: ${copyFact(state.lastInPlace, state.placeFailed)}"
)

/** When one last failed is in the notes. */
private fun copyFact(last: String?, failed: Boolean): String {
    // Read as a time first, as the file it is from could hold anything.
    val time = last?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
    return "last worked ${time ?: "never"}, the latest try ${if (failed) "failed" else "did not fail"}"
}

private fun fact(name: String, read: () -> String): String = "$name: " + try {
    read()
} catch (error: Exception) {
    unreadable(error)
}

private fun unreadable(error: Exception): String {
    val code = (error as? SQLException)?.let { " code ${it.errorCode}" }.orEmpty()
    return "could not be read, ${error.javaClass.name}$code"
}
