package darcy.veterinary.infrastructure.sqlite

import darcy.veterinary.domain.model.ClinicService
import darcy.veterinary.domain.model.Currency
import darcy.veterinary.domain.model.Invoice
import darcy.veterinary.domain.model.InvoiceItem
import darcy.veterinary.domain.model.PaymentMethod
import darcy.veterinary.domain.model.PaymentStatus
import darcy.veterinary.domain.model.ServiceName
import darcy.veterinary.infrastructure.database.DatabaseConnectionFactory
import darcy.veterinary.repository.InvoiceRepository
import java.sql.Connection
import java.sql.ResultSet
import java.sql.SQLException
import java.sql.Types
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

class SqliteInvoiceRepository(
    private val connectionFactory: DatabaseConnectionFactory
) : InvoiceRepository {
    override fun save(invoice: Invoice): Invoice {
        val now = Instant.now().toString()

        connectionFactory.openConnection().use { connection ->
            val originalAutoCommit = connection.autoCommit
            connection.autoCommit = false

            try {
                upsertInvoice(connection, invoice, now)
                replaceInvoiceLines(connection, invoice)
                connection.commit()
            } catch (error: SQLException) {
                connection.rollback()
                throw IllegalStateException("Failed to save invoice ${invoice.id}.", error)
            } finally {
                connection.autoCommit = originalAutoCommit
            }
        }

        return invoice
    }

    override fun findById(id: String): Invoice? =
        connectionFactory.openConnection().use { connection ->
            connection.prepareStatement(FIND_BY_ID_SQL).use { statement ->
                statement.setString(1, id)
                statement.executeQuery().use { result ->
                    if (result.next()) result.toInvoice { id -> connection.findInvoiceLines(id) } else null
                }
            }
        }

    override fun findAll(): List<Invoice> = connectionFactory.readAtOnce { findWhere("1 = 1", emptyList()) }

    override fun findByPetId(petId: String): List<Invoice> =
        connectionFactory.readAtOnce { findWhere("i.pet_id = ?", listOf(petId)) }

    /** Two queries for each [IDS_PER_QUERY] visits, not one more for every bill. */
    override fun findByAppointmentIds(appointmentIds: Collection<String>): List<Invoice> {
        if (appointmentIds.isEmpty()) return emptyList()

        return connectionFactory.readAtOnce {
            appointmentIds.distinct().chunked(IDS_PER_QUERY).flatMap { ids ->
                findWhere("i.appointment_id IN (${ids.joinToString { "?" }})", ids)
            }
        }
    }

    // A stored time begins with its day, so the times of a day are those from that text up to the next day's.
    override fun findPaidOn(day: LocalDate): List<Invoice> = connectionFactory.readAtOnce {
        findWhere(
            "i.payment_status = 'PAID' AND i.paid_at >= ? AND i.paid_at < ?",
            listOf(day.toString(), day.plusDays(1).toString())
        )
    }

    /** The bills that [condition] picks, with their lines: two queries, however many there are. Within [readAtOnce]. */
    private fun Connection.findWhere(condition: String, values: List<String>): List<Invoice> {
        val lines = mutableMapOf<String, MutableList<InvoiceItem>>()
        prepareStatement(
            """
            SELECT l.invoice_id, l.service_id, l.starter_code, l.name, l.normal_price, l.price, l.quantity
            FROM invoices i JOIN invoice_lines l ON l.invoice_id = i.id
            WHERE $condition
            ORDER BY l.id
            """
        ).use { statement ->
            values.forEachIndexed { index, value -> statement.setString(index + 1, value) }
            statement.executeQuery().use { result ->
                while (result.next()) {
                    lines.getOrPut(result.getString("invoice_id")) { mutableListOf() }.add(result.toItem())
                }
            }
        }

        return prepareStatement(
            """
            SELECT id, pet_id, issued_at, payment_status, appointment_id,
                   currency, payment_method, paid_at, receipt_number
            FROM invoices i
            WHERE $condition
            ORDER BY rowid
            """
        ).use { statement ->
            values.forEachIndexed { index, value -> statement.setString(index + 1, value) }
            statement.executeQuery().use { result ->
                buildList {
                    while (result.next()) {
                        add(result.toInvoice { id -> lines[id].orEmpty() })
                    }
                }
            }
        }
    }

    override fun highestReceiptNumber(): Int =
        connectionFactory.openConnection().use { connection ->
            connection.prepareStatement("SELECT MAX(receipt_number) FROM invoices").use { statement ->
                statement.executeQuery().use { result -> if (result.next()) result.getInt(1) else 0 }
            }
        }

    private fun upsertInvoice(connection: Connection, invoice: Invoice, now: String) {
        connection.prepareStatement(SAVE_SQL).use { statement ->
            statement.setString(1, invoice.id)
            statement.setString(2, invoice.petId)
            statement.setString(3, invoice.issuedAt.toString())
            statement.setString(4, invoice.paymentStatus.name)
            statement.setString(5, invoice.appointmentId)
            statement.setString(6, invoice.currency.name)
            statement.setString(7, invoice.paymentMethod?.name)
            statement.setString(8, invoice.paidAt?.toString())
            if (invoice.receiptNumber == null) {
                statement.setNull(9, Types.INTEGER)
            } else {
                statement.setInt(9, invoice.receiptNumber)
            }
            statement.setString(10, now)
            statement.setString(11, now)
            statement.executeUpdate()
        }
    }

    private fun replaceInvoiceLines(connection: Connection, invoice: Invoice) {
        connection.prepareStatement("DELETE FROM invoice_lines WHERE invoice_id = ?").use { statement ->
            statement.setString(1, invoice.id)
            statement.executeUpdate()
        }

        connection.prepareStatement(INSERT_LINE_SQL).use { statement ->
            invoice.items.forEach { item ->
                statement.setString(1, invoice.id)
                statement.setString(2, item.serviceId)
                statement.setString(3, (item.name as? ServiceName.Starter)?.service?.name)
                statement.setString(4, (item.name as? ServiceName.Typed)?.text)
                statement.setLong(5, item.normalPrice)
                statement.setLong(6, item.price)
                statement.setInt(7, item.quantity)
                statement.addBatch()
            }
            statement.executeBatch()
        }
    }

    private fun ResultSet.toInvoice(linesOf: (String) -> List<InvoiceItem>): Invoice {
        val invoiceId = getString("id")
        return Invoice(
            id = invoiceId,
            petId = getString("pet_id"),
            items = linesOf(invoiceId),
            issuedAt = LocalDateTime.parse(getString("issued_at")),
            paymentStatus = PaymentStatus.valueOf(getString("payment_status")),
            appointmentId = getString("appointment_id"),
            currency = Currency.valueOf(getString("currency")),
            paymentMethod = getString("payment_method")?.let(PaymentMethod::valueOf),
            paidAt = getString("paid_at")?.let(LocalDateTime::parse),
            receiptNumber = getInt("receipt_number").takeUnless { wasNull() }
        )
    }

    private fun Connection.findInvoiceLines(invoiceId: String): List<InvoiceItem> =
        prepareStatement(FIND_LINES_SQL).use { statement ->
            statement.setString(1, invoiceId)
            statement.executeQuery().use { result ->
                buildList {
                    while (result.next()) {
                        add(result.toItem())
                    }
                }
            }
        }

    private fun ResultSet.toItem(): InvoiceItem {
        val starterCode = getString("starter_code")
        return InvoiceItem(
            serviceId = getString("service_id"),
            name =
                if (starterCode != null) ServiceName.Starter(ClinicService.valueOf(starterCode))
                else ServiceName.Typed(getString("name")),
            normalPrice = getLong("normal_price"),
            price = getLong("price"),
            quantity = getInt("quantity")
        )
    }

    private companion object {
        private const val SAVE_SQL = """
            INSERT INTO invoices (
                id, pet_id, issued_at, payment_status, appointment_id,
                currency, payment_method, paid_at, receipt_number, created_at, updated_at
            )
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(id) DO UPDATE SET
                pet_id = excluded.pet_id,
                issued_at = excluded.issued_at,
                payment_status = excluded.payment_status,
                appointment_id = excluded.appointment_id,
                currency = excluded.currency,
                payment_method = excluded.payment_method,
                paid_at = excluded.paid_at,
                receipt_number = excluded.receipt_number,
                updated_at = excluded.updated_at
        """

        private const val INSERT_LINE_SQL = """
            INSERT INTO invoice_lines (invoice_id, service_id, starter_code, name, normal_price, price, quantity)
            VALUES (?, ?, ?, ?, ?, ?, ?)
        """

        private const val FIND_BY_ID_SQL = """
            SELECT id, pet_id, issued_at, payment_status, appointment_id,
                   currency, payment_method, paid_at, receipt_number
            FROM invoices
            WHERE id = ?
        """

        private const val FIND_LINES_SQL = """
            SELECT service_id, starter_code, name, normal_price, price, quantity
            FROM invoice_lines
            WHERE invoice_id = ?
            ORDER BY id
        """
    }
}
