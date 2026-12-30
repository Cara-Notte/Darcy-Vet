package darcy.veterinary.infrastructure.sqlite

import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.PricedService
import darcy.veterinary.domain.model.ServiceName
import darcy.veterinary.infrastructure.database.DatabaseConnectionFactory
import darcy.veterinary.repository.PriceListRepository
import java.sql.ResultSet
import java.sql.SQLException
import java.sql.Types

class SqlitePriceListRepository(
    private val connectionFactory: DatabaseConnectionFactory
) : PriceListRepository {
    override fun findAll(): List<PricedService> =
        connectionFactory.openConnection().use { connection ->
            connection.prepareStatement(FIND_ALL_SQL).use { statement ->
                statement.executeQuery().use { result ->
                    buildList {
                        while (result.next()) add(result.toService())
                    }
                }
            }
        }

    override fun save(service: PricedService) {
        try {
            connectionFactory.openConnection().use { connection ->
                connection.prepareStatement(SAVE_SQL).use { statement ->
                    val name = service.name
                    statement.setString(1, service.id)
                    statement.setString(2, (name as? ServiceName.Starter)?.service?.name)
                    statement.setString(3, (name as? ServiceName.Typed)?.text)
                    if (service.price == null) statement.setNull(4, Types.INTEGER) else statement.setLong(4, service.price)
                    statement.setBoolean(5, service.hidden)
                    statement.executeUpdate()
                }
            }
        } catch (error: SQLException) {
            throw IllegalStateException("Failed to save service ${service.id}.", error)
        }
    }

    override fun currency(): Currency {
        val stored = connectionFactory.openConnection().use { connection ->
            connection.prepareStatement(FIND_CURRENCY_SQL).use { statement ->
                statement.setString(1, CURRENCY_KEY)
                statement.executeQuery().use { result -> if (result.next()) result.getString("value") else null }
            }
        }
        return Currency.entries.firstOrNull { it.name == stored } ?: Currency.IDR
    }

    override fun switchCurrency(to: Currency) {
        try {
            connectionFactory.openConnection().use { connection ->
                // One transaction, so no old price is ever read in the new currency.
                connection.autoCommit = false
                connection.prepareStatement(SAVE_CURRENCY_SQL).use { statement ->
                    statement.setString(1, CURRENCY_KEY)
                    statement.setString(2, to.name)
                    statement.executeUpdate()
                }
                connection.prepareStatement(CLEAR_PRICES_SQL).use { statement -> statement.executeUpdate() }
                connection.commit()
            }
        } catch (error: SQLException) {
            throw IllegalStateException("Failed to change the currency.", error)
        }
    }

    private fun ResultSet.toService(): PricedService {
        val starterCode = getString("starter_code")
        val name =
            if (starterCode != null) ServiceName.Starter(ClinicService.valueOf(starterCode))
            else ServiceName.Typed(getString("name"))
        val price = getLong("price").takeUnless { wasNull() }

        return PricedService(getString("id"), name, price, getBoolean("hidden"))
    }

    private companion object {
        private const val CURRENCY_KEY = "currency"

        // An update keeps the row, so the row order stays the order of adding.
        private const val FIND_ALL_SQL = """
            SELECT id, starter_code, name, price, hidden
            FROM services
            ORDER BY rowid
        """

        private const val SAVE_SQL = """
            INSERT INTO services (id, starter_code, name, price, hidden)
            VALUES (?, ?, ?, ?, ?)
            ON CONFLICT(id) DO UPDATE SET
                starter_code = excluded.starter_code,
                name = excluded.name,
                price = excluded.price,
                hidden = excluded.hidden
        """

        private const val FIND_CURRENCY_SQL = """
            SELECT value
            FROM app_settings
            WHERE key = ?
        """

        private const val SAVE_CURRENCY_SQL = """
            INSERT INTO app_settings (key, value)
            VALUES (?, ?)
            ON CONFLICT(key) DO UPDATE SET value = excluded.value
        """

        private const val CLEAR_PRICES_SQL = "UPDATE services SET price = NULL"
    }
}
