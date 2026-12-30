package darcy.veterinary.infrastructure.backup

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class LocalStateTest {
    @TempDir
    lateinit var tempDir: Path

    private val file by lazy { tempDir.resolve("local-state.json") }
    private val temporary by lazy { tempDir.resolve("local-state.json.tmp") }

    @Test
    fun `what is stored is read back by the next start`() {
        val state = LocalState(
            place = "G:/Cadangan/Darcy Vet", placeAsked = true, placeSince = "2026-12-25T08:00",
            lastOnPc = "2026-12-25T08:02:01", lastInPlace = "2026-12-24T08:02:01",
            pcFailed = true, placeFailed = true, copiedCounter = 12
        )

        LocalStateStore(file).update { state }

        assertEquals(state, LocalStateStore(file).load())
    }

    @Test
    fun `a damaged or missing file gives the defaults`() {
        assertEquals(LocalState(), LocalStateStore(file).load())

        listOf("", "{\"place\": \"G:/Cad", "null", "\u0000\u0000\u0000", "{\"copiedCounter\": \"many\"}").forEach { text ->
            Files.writeString(file, text)
            assertEquals(LocalState(), LocalStateStore(file).load(), text)
        }
        Files.write(file, byteArrayOf(-1, -2, -3))
        assertEquals(LocalState(), LocalStateStore(file).load())

        LocalStateStore(file).update { it.copy(placeAsked = true) }
        assertEquals(LocalState(placeAsked = true), LocalStateStore(file).load())
    }

    @Test
    fun `a value from a newer version is skipped`() {
        Files.writeString(file, """{"place": "here", "later": 1}""")

        assertEquals(LocalState(place = "here"), LocalStateStore(file).load())
    }

    @Test
    fun `an update is never half-written`() {
        val store = LocalStateStore(file)
        store.update { it.copy(place = "here") }
        // What a power cut in the middle of the next update leaves.
        Files.writeString(temporary, "{\"place\": \"he")

        assertEquals("here", LocalStateStore(file).load().place)

        store.update { it.copy(pcFailed = true) }
        assertEquals(LocalState(place = "here", pcFailed = true), LocalStateStore(file).load())
        assertEquals(listOf("local-state.json"), Files.list(tempDir).use { all -> all.toList().map { it.fileName.toString() } })
    }

    @Test
    fun `an update that can't be stored is known until the app closes, and stored by the next one`() {
        val store = LocalStateStore(file)
        store.update { it.copy(place = "here") }
        // A folder in the way of the temporary file, as good as a full disk.
        Files.createDirectory(temporary)
        Files.createFile(temporary.resolve("in the way"))

        assertFailsWith<IOException> { store.update { it.copy(pcFailed = true) } }

        assertEquals(LocalState(place = "here", pcFailed = true), store.load())
        assertEquals(LocalState(place = "here"), LocalStateStore(file).load())

        Files.delete(temporary.resolve("in the way"))
        Files.delete(temporary)
        store.update { it.copy(placeAsked = true) }
        assertEquals(LocalState(place = "here", pcFailed = true, placeAsked = true), LocalStateStore(file).load())
    }

    @Test
    fun `a file that can't be read is not replaced by the defaults`() {
        // Reading a folder fails like a file held by another program.
        Files.createDirectory(file)

        val store = LocalStateStore(file)

        assertEquals(LocalState(), store.load())
        assertFailsWith<IOException> { store.update { it.copy(pcFailed = true) } }
    }

    @Test
    fun `updates from two threads are all kept`() {
        val store = LocalStateStore(file)

        List(2) { thread { repeat(50) { store.update { it.copy(copiedCounter = (it.copiedCounter ?: 0) + 1) } } } }
            .forEach(Thread::join)

        assertEquals(100, LocalStateStore(file).load().copiedCounter)
    }

    @Test
    fun `a file damaged or deleted while the app is open is written again with what was known`() {
        val store = LocalStateStore(file)
        store.update { it.copy(place = "here") }

        Files.writeString(file, "{\"pla")
        assertEquals("here", store.load().place)
        store.update { it.copy(pcFailed = true) }
        assertEquals(LocalState(place = "here", pcFailed = true), LocalStateStore(file).load())

        Files.delete(file)
        store.update { it.copy(placeAsked = true) }
        assertEquals(LocalState(place = "here", pcFailed = true, placeAsked = true), LocalStateStore(file).load())
    }
}
