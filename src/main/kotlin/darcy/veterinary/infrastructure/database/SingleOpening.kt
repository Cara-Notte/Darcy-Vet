package darcy.veterinary.infrastructure.database

import java.nio.channels.FileChannel
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption

/**
 * One window at a time: holds a lock on a file in the data folder. Released by [close], or by
 * Windows when the app dies, so a crash never keeps the app shut out.
 */
class SingleOpening private constructor(private val channel: FileChannel) : AutoCloseable {
    override fun close() = channel.close()

    companion object {
        // Call once per process: on Linux, closing a refused second channel drops the first one's lock.
        /** Null when another window holds it. Throws when the file can't be made or locked. */
        fun tryOpen(dataDirectory: Path): SingleOpening? {
            Files.createDirectories(dataDirectory)
            val channel = FileChannel.open(
                dataDirectory.resolve("darcy-vet.lock"),
                StandardOpenOption.CREATE,
                StandardOpenOption.WRITE
            )
            var locked = false
            try {
                locked = channel.tryLock() != null
            } catch (_: OverlappingFileLockException) {
                // Already held by this same program.
            } finally {
                if (!locked) channel.close()
            }
            return if (locked) SingleOpening(channel) else null
        }
    }
}
