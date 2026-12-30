package darcy.veterinary.infrastructure.database

import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock

class DatabaseUpgrader internal constructor(
    private val config: DatabaseConfig,
    private val clock: Clock,
    private val migrator: DatabaseMigrator,
    private val migrate: () -> Unit = migrator::migrate
) {
    constructor(config: DatabaseConfig, clock: Clock = Clock.systemDefaultZone()) :
        this(config, clock, DatabaseMigrator(DatabaseConnectionFactory(config)))

    /**
     * Brings the database up to date, copying an existing one first if it is about to change.
     * Returns the copy's path, or null when no copy was needed.
     */
    fun upgrade(): Path? {
        var backupPath: Path? = null
        try {
            // Checked before anything opens the database, because opening creates the file.
            // A file of 0 bytes holds nothing, and a copy of it would only look like one.
            val hasData = Files.exists(config.databasePath) && Files.size(config.databasePath) > 0
            if (hasData && migrator.hasPendingMigrations()) {
                val backups = DatabaseBackupService(config, clock)
                // After a failed upgrade the data is as it was, so trying again needs no second copy.
                backupPath = backups.copyOfNow() ?: backups.createBackup()
            }
            migrate()
        } catch (error: Exception) {
            // A second start at the same moment may have done the upgrade, which makes this one's attempt fail.
            val done = runCatching { !migrator.hasPendingMigrations() }.getOrDefault(false)
            if (!done) throw DatabaseUpgradeException(backupPath, error)
        }
        return backupPath
    }
}

class DatabaseUpgradeException(
    val backupPath: Path?,
    cause: Throwable
) : RuntimeException(
    "Failed to upgrade the database." + (backupPath?.let { " A copy from before the upgrade is at $it." } ?: ""),
    cause
)
