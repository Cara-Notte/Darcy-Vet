package darcy.veterinary.infrastructure.sqlite

import darcy.veterinary.infrastructure.database.DatabaseConnectionFactory
import java.sql.Connection

/**
 * For what is read in more than one query: all of them see the data as it was at the first one, also when something is
 * saved in between. Only for reading, and only as long as that takes, as a save waits for it to end.
 */
internal fun <T> DatabaseConnectionFactory.readAtOnce(read: Connection.() -> T): T = openConnection().use { connection ->
    // Ends with the connection. There is nothing to save.
    connection.autoCommit = false
    connection.read()
}
