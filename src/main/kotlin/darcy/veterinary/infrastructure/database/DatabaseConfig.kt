package darcy.veterinary.infrastructure.database

import java.nio.file.Path

data class DatabaseConfig(
    val databasePath: Path = Path.of("data", "darcy-vet.db"),
    val backupDirectory: Path = Path.of("data", "backups")
) {
    /** The database's folder. */
    val dataDirectory: Path get() = databasePath.parent ?: Path.of(".")

    val logDirectory: Path get() = dataDirectory.resolve("logs")

    companion object {
        /**
         * The folder named by -Ddarcy.data.dir, or the per-user Windows portfolio directory, or data.
         * For trying the app on a copy of a clinic's data.
         */
        fun fromSystemProperties(): DatabaseConfig {
            val directory = System.getProperty("darcy.data.dir")?.takeIf { it.isNotBlank() }?.let { Path.of(it) }
                ?: if (java.lang.Boolean.getBoolean("darcy.windows.portfolio")) {
                    val local = requireNotNull(System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() })
                    Path.of(local, "Darcy Vet Portfolio", "data")
                } else Path.of("data")
            return DatabaseConfig(directory.resolve("darcy-vet.db"), directory.resolve("backups"))
        }
    }
}
