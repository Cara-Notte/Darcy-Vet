package darcy.veterinary.infrastructure.database

import java.sql.Connection
import java.time.Instant

class DatabaseMigrator internal constructor(
    private val connectionFactory: DatabaseConnectionFactory,
    private val migrations: List<DatabaseMigration>
) {
    constructor(connectionFactory: DatabaseConnectionFactory) : this(connectionFactory, MIGRATIONS)

    /** The highest upgrade step this version of the app knows. */
    val newestVersion: Int get() = migrations.maxOf { it.version }

    fun migrate() {
        connectionFactory.openConnection().use { connection ->
            ensureMigrationTable(connection)
            val appliedVersions = appliedMigrationVersions(connection)

            migrations
                .filterNot { migration -> appliedVersions.contains(migration.version) }
                .sortedBy { migration -> migration.version }
                .forEach { migration -> applyMigration(connection, migration) }
        }
    }

    /** Reads only, so the database can still be copied exactly as it was found. */
    fun hasPendingMigrations(): Boolean =
        connectionFactory.openConnection().use { connection ->
            val appliedVersions = if (hasMigrationTable(connection)) appliedMigrationVersions(connection) else emptySet()
            migrations.any { migration -> migration.version !in appliedVersions }
        }

    private fun hasMigrationTable(connection: Connection): Boolean =
        connection.createStatement().use { statement ->
            statement.executeQuery(
                "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'schema_migrations'"
            ).use { result -> result.next() }
        }

    private fun ensureMigrationTable(connection: Connection) {
        connection.createStatement().use { statement ->
            statement.execute(
                """
                CREATE TABLE IF NOT EXISTS schema_migrations (
                    version INTEGER PRIMARY KEY,
                    name TEXT NOT NULL,
                    applied_at TEXT NOT NULL
                )
                """.trimIndent()
            )
        }
    }

    private fun appliedMigrationVersions(connection: Connection): Set<Int> =
        connection.createStatement().use { statement ->
            statement.executeQuery("SELECT version FROM schema_migrations").use { result ->
                buildSet {
                    while (result.next()) {
                        add(result.getInt("version"))
                    }
                }
            }
        }

    private fun applyMigration(connection: Connection, migration: DatabaseMigration) {
        val originalAutoCommit = connection.autoCommit
        connection.autoCommit = false

        try {
            executeSqlScript(connection, migration.sql)
            connection.prepareStatement(
                "INSERT INTO schema_migrations (version, name, applied_at) VALUES (?, ?, ?)"
            ).use { statement ->
                statement.setInt(1, migration.version)
                statement.setString(2, migration.name)
                statement.setString(3, Instant.now().toString())
                statement.executeUpdate()
            }
            connection.commit()
        } catch (error: Exception) {
            connection.rollback()
            throw IllegalStateException("Failed to apply database migration ${migration.version}: ${migration.name}", error)
        } finally {
            connection.autoCommit = originalAutoCommit
        }
    }

    private fun executeSqlScript(connection: Connection, sql: String) {
        sql.split(';')
            .map { statement -> statement.trim() }
            .filter { statement -> statement.isNotBlank() }
            .forEach { statementSql ->
                connection.createStatement().use { statement ->
                    statement.execute(statementSql)
                }
            }
    }

    internal companion object {
        val MIGRATIONS = listOf(
            DatabaseMigration(
                version = 1,
                name = "create_initial_schema",
                sql = """
                    CREATE TABLE IF NOT EXISTS owners (
                        id TEXT PRIMARY KEY,
                        full_name TEXT NOT NULL,
                        phone_number TEXT NOT NULL UNIQUE,
                        email TEXT,
                        created_at TEXT NOT NULL,
                        updated_at TEXT NOT NULL
                    );

                    CREATE TABLE IF NOT EXISTS pets (
                        id TEXT PRIMARY KEY,
                        owner_id TEXT NOT NULL,
                        name TEXT NOT NULL,
                        species TEXT NOT NULL,
                        breed TEXT,
                        age INTEGER,
                        sex TEXT,
                        date_of_birth TEXT,
                        weight_kg REAL,
                        created_at TEXT NOT NULL,
                        updated_at TEXT NOT NULL,
                        FOREIGN KEY (owner_id) REFERENCES owners(id)
                    );

                    CREATE TABLE IF NOT EXISTS pet_allergies (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        pet_id TEXT NOT NULL,
                        allergy TEXT NOT NULL,
                        FOREIGN KEY (pet_id) REFERENCES pets(id) ON DELETE CASCADE
                    );

                    CREATE TABLE IF NOT EXISTS pet_medical_conditions (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        pet_id TEXT NOT NULL,
                        condition_name TEXT NOT NULL,
                        FOREIGN KEY (pet_id) REFERENCES pets(id) ON DELETE CASCADE
                    );

                    CREATE TABLE IF NOT EXISTS appointments (
                        id TEXT PRIMARY KEY,
                        pet_id TEXT NOT NULL,
                        scheduled_at TEXT NOT NULL,
                        reason TEXT NOT NULL,
                        status TEXT NOT NULL,
                        visit_type TEXT NOT NULL,
                        veterinarian_name TEXT,
                        created_at TEXT NOT NULL,
                        updated_at TEXT NOT NULL,
                        FOREIGN KEY (pet_id) REFERENCES pets(id)
                    );

                    CREATE TABLE IF NOT EXISTS medical_records (
                        id TEXT PRIMARY KEY,
                        pet_id TEXT NOT NULL,
                        appointment_id TEXT,
                        diagnosis TEXT NOT NULL,
                        treatment TEXT NOT NULL,
                        notes TEXT NOT NULL,
                        recorded_at TEXT NOT NULL,
                        veterinarian_name TEXT,
                        created_at TEXT NOT NULL,
                        updated_at TEXT NOT NULL,
                        FOREIGN KEY (pet_id) REFERENCES pets(id),
                        FOREIGN KEY (appointment_id) REFERENCES appointments(id)
                    );

                    CREATE TABLE IF NOT EXISTS medical_record_revisions (
                        id TEXT PRIMARY KEY,
                        record_id TEXT NOT NULL,
                        diagnosis TEXT NOT NULL,
                        treatment TEXT NOT NULL,
                        notes TEXT NOT NULL,
                        changed_at TEXT NOT NULL,
                        FOREIGN KEY (record_id) REFERENCES medical_records(id) ON DELETE CASCADE
                    );

                    CREATE TABLE IF NOT EXISTS invoices (
                        id TEXT PRIMARY KEY,
                        pet_id TEXT NOT NULL,
                        issued_at TEXT NOT NULL,
                        payment_status TEXT NOT NULL,
                        created_at TEXT NOT NULL,
                        updated_at TEXT NOT NULL,
                        FOREIGN KEY (pet_id) REFERENCES pets(id)
                    );

                    CREATE TABLE IF NOT EXISTS invoice_items (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        invoice_id TEXT NOT NULL,
                        service_code TEXT NOT NULL,
                        service_display_name TEXT NOT NULL,
                        price REAL NOT NULL,
                        FOREIGN KEY (invoice_id) REFERENCES invoices(id) ON DELETE CASCADE
                    );

                    CREATE TABLE IF NOT EXISTS invoice_status_history (
                        id TEXT PRIMARY KEY,
                        invoice_id TEXT NOT NULL,
                        from_status TEXT,
                        to_status TEXT NOT NULL,
                        changed_at TEXT NOT NULL,
                        reason TEXT NOT NULL,
                        FOREIGN KEY (invoice_id) REFERENCES invoices(id) ON DELETE CASCADE
                    );
                """.trimIndent()
            ),
            DatabaseMigration(
                version = 2,
                name = "add_lookup_indexes",
                sql = """
                    CREATE INDEX IF NOT EXISTS idx_pets_owner_id ON pets(owner_id);
                    CREATE INDEX IF NOT EXISTS idx_pets_name ON pets(name);
                    CREATE INDEX IF NOT EXISTS idx_appointments_pet_id ON appointments(pet_id);
                    CREATE INDEX IF NOT EXISTS idx_appointments_scheduled_at ON appointments(scheduled_at);
                    CREATE INDEX IF NOT EXISTS idx_appointments_status ON appointments(status);
                    CREATE INDEX IF NOT EXISTS idx_medical_records_pet_id ON medical_records(pet_id);
                    CREATE INDEX IF NOT EXISTS idx_medical_records_recorded_at ON medical_records(recorded_at);
                    CREATE INDEX IF NOT EXISTS idx_invoices_pet_id ON invoices(pet_id);
                    CREATE INDEX IF NOT EXISTS idx_invoices_issued_at ON invoices(issued_at);
                    CREATE INDEX IF NOT EXISTS idx_invoices_payment_status ON invoices(payment_status);
                    CREATE INDEX IF NOT EXISTS idx_invoice_items_invoice_id ON invoice_items(invoice_id);
                    CREATE INDEX IF NOT EXISTS idx_record_revisions_record_id ON medical_record_revisions(record_id);
                    CREATE INDEX IF NOT EXISTS idx_invoice_history_invoice_id ON invoice_status_history(invoice_id);
                """.trimIndent()
            ),
            DatabaseMigration(
                version = 3,
                name = "add_visit_flow",
                sql = """
                    ALTER TABLE appointments ADD COLUMN closed_at TEXT;
                    ALTER TABLE appointments ADD COLUMN last_change_reason TEXT;
                    ALTER TABLE invoices ADD COLUMN appointment_id TEXT REFERENCES appointments(id);
                    CREATE INDEX IF NOT EXISTS idx_invoices_appointment_id ON invoices(appointment_id);
                    ALTER TABLE medical_record_revisions ADD COLUMN veterinarian_name TEXT;
                    CREATE TABLE IF NOT EXISTS app_settings (key TEXT PRIMARY KEY, value TEXT NOT NULL);
                """.trimIndent()
            ),
            DatabaseMigration(
                version = 4,
                name = "add_price_list",
                sql = """
                    CREATE TABLE services (
                        id TEXT PRIMARY KEY, starter_code TEXT, name TEXT, price INTEGER, hidden INTEGER NOT NULL DEFAULT 0
                    );
                    INSERT INTO services (id, starter_code, price) VALUES
                        ('SRV-CONSULTATION', 'CONSULTATION', 100000),
                        ('SRV-GROOMING', 'GROOMING', 150000),
                        ('SRV-VACCINATION', 'VACCINATION', 250000),
                        ('SRV-BASIC_TREATMENT', 'BASIC_TREATMENT', 75000),
                        ('SRV-EXTENDED_CARE', 'EXTENDED_CARE', 500000);
                """.trimIndent()
            ),
            DatabaseMigration(
                version = 5,
                name = "add_bill_lines_and_payments",
                sql = """
                    CREATE TABLE invoice_lines (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        invoice_id TEXT NOT NULL REFERENCES invoices(id) ON DELETE CASCADE,
                        service_id TEXT NOT NULL, starter_code TEXT, name TEXT,
                        normal_price INTEGER NOT NULL, price INTEGER NOT NULL, quantity INTEGER NOT NULL
                    );
                    INSERT INTO invoice_lines (invoice_id, service_id, starter_code, name, normal_price, price, quantity)
                    SELECT invoice_id, 'SRV-' || service_code, service_code, NULL,
                           CAST(ROUND(price) AS INTEGER), CAST(ROUND(price) AS INTEGER), COUNT(*)
                    FROM invoice_items GROUP BY invoice_id, service_code, price ORDER BY MIN(id);
                    DROP TABLE invoice_items;
                    CREATE INDEX idx_invoice_lines_invoice_id ON invoice_lines(invoice_id);
                    ALTER TABLE invoices ADD COLUMN currency TEXT NOT NULL DEFAULT 'IDR';
                    ALTER TABLE invoices ADD COLUMN payment_method TEXT;
                    ALTER TABLE invoices ADD COLUMN paid_at TEXT;
                    ALTER TABLE invoices ADD COLUMN receipt_number INTEGER;
                    CREATE UNIQUE INDEX idx_invoices_receipt_number ON invoices(receipt_number);
                    UPDATE invoices SET paid_at = (
                        SELECT MAX(h.changed_at) FROM invoice_status_history h
                        WHERE h.invoice_id = invoices.id AND h.to_status = 'PAID'
                    ) WHERE payment_status = 'PAID';
                """.trimIndent()
            ),
            // Tells copies of this clinic's data from those of another one.
            DatabaseMigration(
                version = 6,
                name = "add_clinic_id",
                sql = "INSERT INTO app_settings (key, value) VALUES ('clinic_id', lower(hex(randomblob(8))))"
            ),
            // The words are written out, not read from Species, so that this update never changes later.
            DatabaseMigration(
                version = 7,
                name = "add_arrival_and_species",
                sql = """
                    ALTER TABLE appointments ADD COLUMN arrived_at TEXT;
                    ALTER TABLE appointments ADD COLUMN pay_later INTEGER NOT NULL DEFAULT 0;
                    UPDATE pets SET species = 'DOG' WHERE lower(trim(species)) IN ('anjing', 'dog');
                    UPDATE pets SET species = 'CAT' WHERE lower(trim(species)) IN ('kucing', 'cat');
                    UPDATE pets SET species = 'RABBIT' WHERE lower(trim(species)) IN ('kelinci', 'rabbit');
                    UPDATE pets SET species = 'BIRD' WHERE lower(trim(species)) IN ('burung', 'bird');
                    UPDATE pets SET species = 'HAMSTER' WHERE lower(trim(species)) IN ('hamster');
                    UPDATE pets SET species = 'GUINEA_PIG' WHERE lower(trim(species)) IN ('marmut', 'guinea pig');
                    UPDATE pets SET species = 'HEDGEHOG' WHERE lower(trim(species)) IN ('landak mini', 'hedgehog');
                    UPDATE pets SET species = 'SUGAR_GLIDER' WHERE lower(trim(species)) IN ('sugar glider');
                    UPDATE pets SET species = 'CIVET' WHERE lower(trim(species)) IN ('musang', 'civet');
                    UPDATE pets SET species = 'CHICKEN' WHERE lower(trim(species)) IN ('ayam', 'chicken');
                    UPDATE pets SET species = 'TURTLE' WHERE lower(trim(species)) IN ('kura-kura', 'kura kura', 'turtle');
                    UPDATE pets SET species = 'LIZARD' WHERE lower(trim(species)) IN ('kadal', 'lizard');
                    UPDATE pets SET species = 'SNAKE' WHERE lower(trim(species)) IN ('ular', 'snake');
                    UPDATE pets SET species = 'FISH' WHERE lower(trim(species)) IN ('ikan', 'fish');
                """.trimIndent()
            )
        )
    }
}

internal data class DatabaseMigration(
    val version: Int,
    val name: String,
    val sql: String
)
