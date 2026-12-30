package darcy.veterinary.infrastructure.sqlite

import darcy.veterinary.domain.model.AccessState
import darcy.veterinary.domain.model.LOCK_MINUTES
import darcy.veterinary.infrastructure.database.DatabaseConnectionFactory
import darcy.veterinary.repository.AccessRepository
import java.sql.Connection
import java.sql.SQLException
import java.time.LocalDateTime
import java.time.format.DateTimeParseException

internal const val PASSWORD_KEY = "access_password"

/** See [AccessState.passwordOfCopy]. Written into the data when a copy is brought back with its own password. */
internal const val PASSWORD_OF_COPY_KEY = "access_password_of_copy"

/**
 * Keeps the password settings in `app_settings`. Every key starts with `access_`, which marks it as
 * belonging to this PC when a copy is brought back.
 */
class SqliteAccessRepository(
    private val connectionFactory: DatabaseConnectionFactory
) : AccessRepository {
    override fun load(): AccessState = connectionFactory.openConnection().use(::read)

    override fun save(state: AccessState) {
        try {
            connectionFactory.openConnection().use { connection ->
                connection.autoCommit = false
                // Nothing is written for an unchanged state, so the data doesn't count as changed.
                if (read(connection) == state) return
                write(connection, state)
                connection.commit()
            }
        } catch (error: SQLException) {
            throw IllegalStateException("Failed to save the password settings.", error)
        }
    }

    private fun read(connection: Connection): AccessState {
        val stored = connection.prepareStatement(FIND_SQL).use { statement ->
            statement.executeQuery().use { result ->
                buildMap {
                    while (result.next()) {
                        put(result.getString("key"), result.getString("value"))
                    }
                }
            }
        }
        val start = AccessState()

        return AccessState(
            password = stored[PASSWORD_KEY],
            code = stored[CODE_KEY],
            codeConfirmed = stored[CODE_CONFIRMED_KEY] == true.toString(),
            lockMinutes = stored[LOCK_MINUTES_KEY]?.toIntOrNull()?.takeIf { it in LOCK_MINUTES } ?: start.lockMinutes,
            failures = stored[FAILURES_KEY]?.toIntOrNull() ?: start.failures,
            lastFailure = stored[LAST_FAILURE_KEY]?.let(::time),
            passwordOfCopy = stored[PASSWORD_OF_COPY_KEY]?.let(::time)
        )
    }

    private fun time(text: String): LocalDateTime? = try {
        LocalDateTime.parse(text)
    } catch (_: DateTimeParseException) {
        null
    }

    /** A value that is the same as at the start has no row. */
    private fun write(connection: Connection, state: AccessState) {
        val start = AccessState()
        val values = mapOf(
            PASSWORD_KEY to state.password,
            CODE_KEY to state.code,
            CODE_CONFIRMED_KEY to state.codeConfirmed.takeIf { it }?.toString(),
            LOCK_MINUTES_KEY to state.lockMinutes.takeIf { it != start.lockMinutes }?.toString(),
            FAILURES_KEY to state.failures.takeIf { it != start.failures }?.toString(),
            LAST_FAILURE_KEY to state.lastFailure?.toString(),
            PASSWORD_OF_COPY_KEY to state.passwordOfCopy?.toString()
        )

        connection.prepareStatement(SAVE_SQL).use { save ->
            connection.prepareStatement(DELETE_SQL).use { delete ->
                values.forEach { (key, value) ->
                    if (value == null) {
                        delete.setString(1, key)
                        delete.executeUpdate()
                    } else {
                        save.setString(1, key)
                        save.setString(2, value)
                        save.executeUpdate()
                    }
                }
            }
        }
    }

    private companion object {
        private const val CODE_KEY = "access_code"
        private const val CODE_CONFIRMED_KEY = "access_code_confirmed"
        private const val LOCK_MINUTES_KEY = "access_lock_minutes"
        private const val FAILURES_KEY = "access_failures"
        private const val LAST_FAILURE_KEY = "access_last_failure"

        private const val FIND_SQL = "SELECT key, value FROM app_settings"

        private const val DELETE_SQL = "DELETE FROM app_settings WHERE key = ?"

        private const val SAVE_SQL = """
            INSERT INTO app_settings (key, value)
            VALUES (?, ?)
            ON CONFLICT(key) DO UPDATE SET value = excluded.value
        """
    }
}
