package darcy.veterinary.infrastructure.backup

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What belongs to this PC and not to the clinic's data. Times are ISO texts. */
@Serializable
data class LocalState(
    /** The "Darcy Vet" folder in the second place. */
    val place: String? = null,
    /** The folder as the clinic picked it, which [place] is usually inside. */
    val placePicked: String? = null,
    val placeAsked: Boolean = false,
    /** When the place was picked or skipped. */
    val placeSince: String? = null,
    /** When the data in the last good copy was taken. */
    val lastOnPc: String? = null,
    val lastInPlace: String? = null,
    val pcFailed: Boolean = false,
    val placeFailed: Boolean = false,
    /** The database's change counter from just before the last copy on the PC. */
    val copiedCounter: Long? = null
)

/** Keeps [LocalState] in [file]. Safe to call from any thread, through one store for each file. */
class LocalStateStore(private val file: Path) {
    /** The last state read or changed here. It stands in for a file that was damaged or deleted since. */
    private var known: LocalState? = null

    /** True while [known] holds a change that couldn't be written, for example on a full disk. */
    private var unsaved = false

    /** A missing or unreadable file gives the defaults, unless the state was known before. */
    @Synchronized
    fun load(): LocalState = try {
        read()
    } catch (_: DamagedStateException) {
        LocalState()
    } catch (_: IOException) {
        known ?: LocalState()
    }

    /** As [load], but only a missing file gives the defaults. For when "nothing is stored" must be certain. */
    @Synchronized
    fun loadOrThrow(): LocalState = try {
        read()
    } catch (error: DamagedStateException) {
        throw error
    } catch (error: IOException) {
        known ?: throw error
    }

    /**
     * Throws when the change can't be written. [load] still gives it until the app closes, and the
     * next update writes it too. When the present state can't be read at all, nothing changes.
     */
    @Synchronized
    fun update(change: (LocalState) -> LocalState) {
        val present = try {
            loadOrThrow()
        } catch (_: DamagedStateException) {
            // Only a damaged file is replaced by the defaults, never one that is unreadable for a moment.
            LocalState()
        }
        val changed = change(present)
        known = changed
        unsaved = true
        write(changed)
        unsaved = false
    }

    private class DamagedStateException : IOException()

    private fun read(): LocalState {
        known?.let { if (unsaved) return it }
        val state = try {
            JSON.decodeFromString<LocalState>(String(Files.readAllBytes(file)))
        } catch (_: NoSuchFileException) {
            known ?: LocalState()
        } catch (_: SerializationException) {
            known ?: throw DamagedStateException()
        }
        known = state
        return state
    }

    private fun write(state: LocalState) {
        val temporary = file.resolveSibling("${file.fileName}.tmp")
        val options = arrayOf(StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)
        FileChannel.open(temporary, *options).use { channel ->
            val bytes = ByteBuffer.wrap(JSON.encodeToString(state).toByteArray())
            while (bytes.hasRemaining()) channel.write(bytes)
            // On the disk before the rename, so a power cut leaves the old state or the new one.
            channel.force(true)
        }
        Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE)
    }

    private companion object {
        val JSON = Json { ignoreUnknownKeys = true }
    }
}
