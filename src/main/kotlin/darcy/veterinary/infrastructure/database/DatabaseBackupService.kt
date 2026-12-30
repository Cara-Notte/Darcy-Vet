package darcy.veterinary.infrastructure.database

import java.io.IOException
import java.nio.file.DirectoryIteratorException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private val COPY_NAME = Regex("""darcy-vet-\d{8}-\d{6}(-\d+)?\.db""")

class DatabaseBackupService(
    private val config: DatabaseConfig = DatabaseConfig(),
    private val clock: Clock = Clock.systemDefaultZone()
) {
    /** An earlier copy that holds exactly what the database holds now, or null. */
    fun copyOfNow(): Path? = try {
        val size = Files.size(config.databasePath)
        Files.newDirectoryStream(config.backupDirectory).use { files ->
            files.firstOrNull {
                COPY_NAME.matches(it.fileName.toString()) && Files.size(it) == size &&
                    Files.mismatch(it, config.databasePath) == -1L
            }
        }
    } catch (_: IOException) {
        null
    } catch (_: DirectoryIteratorException) {
        null
    }

    fun createBackup(): Path {
        require(Files.exists(config.databasePath)) {
            "Database file does not exist: ${config.databasePath}"
        }

        Files.createDirectories(config.backupDirectory)
        val name = "darcy-vet-${timestamp()}"
        // An earlier copy is never written over: two in the same second get a number.
        for (number in 1..MAX_COPIES_A_SECOND) {
            val backupPath = config.backupDirectory.resolve(if (number == 1) "$name.db" else "$name-$number.db")
            try {
                // Without REPLACE_EXISTING, so an existing file makes this fail.
                return Files.copy(config.databasePath, backupPath)
            } catch (_: FileAlreadyExistsException) {
                // Take the next number.
            }
        }
        throw FileAlreadyExistsException("$name.db and every number up to $MAX_COPIES_A_SECOND")
    }

    private fun timestamp(): String = LocalDateTime
        .now(clock)
        .format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))

    private companion object {
        const val MAX_COPIES_A_SECOND = 1000
    }
}
