package darcy.veterinary.infrastructure.backup

import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir

class BackupFilesTest {
    @TempDir
    lateinit var tempDir: Path

    private val clinic = "0123456789abcdef"

    @Test
    fun `both kinds of names are read, newest first`() {
        val names = listOf(
            "darcy-vet-$clinic-20261225-080200-10.db",
            "darcy-vet-$clinic-20261225-080200-2.db",
            "darcy-vet-$clinic-20261225-080200.db",
            "darcy-vet-20261224-174500-2.db",
            "darcy-vet-20261224-174500.db"
        )
        names.shuffled().forEach { Files.createFile(tempDir.resolve(it)) }

        val copies = copiesIn(tempDir)

        assertEquals(names, copies.map { it.path.fileName.toString() })
        assertEquals(listOf(clinic, clinic, clinic, null, null), copies.map { it.clinicId })
        assertEquals(LocalDateTime.of(2026, 12, 25, 8, 2), copies.first().takenAt)
        assertEquals(LocalDateTime.of(2026, 12, 24, 17, 45), copies.last().takenAt)
    }

    @Test
    fun `other names are not copies`() {
        listOf(
            "darcy-vet.db",
            "darcy-vet-$clinic-20261225-080200.db.part",
            "darcy-vet-$clinic-20261225-080200.db-journal",
            "darcy-vet-$clinic-20260230-080200.db", // 30 February
            "darcy-vet-$clinic-20261225-250000.db",
            "darcy-vet-damaged-20261225-080200.db",
            "darcy-vet-0123-20261225-080200.db",
            "darcy-vet-$clinic-20261225-080200 (1).db",
            "my darcy-vet-$clinic-20261225-080200.db"
        ).forEach { Files.createFile(tempDir.resolve(it)) }
        Files.createDirectory(tempDir.resolve("darcy-vet-$clinic-20261225-090000.db"))

        assertEquals(emptyList(), copiesIn(tempDir))
    }

    @Test
    fun `a folder that is gone has no copies`() {
        assertEquals(emptyList(), copiesIn(tempDir.resolve("gone")))
    }

    @Test
    fun `a folder on the drive of the data gets a warning`() {
        assertEquals(PlaceWarning.SAME_DRIVE, warning(folder("Documents")))
    }

    @Test
    fun `a OneDrive folder gets no warning`() {
        val oneDrive = folder("OneDrive - Klinik")
        val environment = mapOf("OneDriveCommercial" to oneDrive.toString(), "OneDrive" to "", "Path" to tempDir.toString())

        assertNull(warning(oneDrive, environment))
        assertNull(warning(folder("OneDrive - Klinik/Cadangan"), environment))
        assertEquals(PlaceWarning.SAME_DRIVE, warning(folder("OneDrive - Klinik 2"), environment))
    }

    @Test
    fun `a Google Drive folder gets no warning`() {
        assertNull(warning(folder("Google Drive/Cadangan")))
        assertEquals(PlaceWarning.SAME_DRIVE, warning(folder("About Google Drives")))
    }

    @Test
    fun `a folder inside the data folder is refused, also in a cloud folder`() {
        val environment = mapOf("OneDrive" to tempDir.toString())

        assertEquals(PlaceWarning.INSIDE_DATA, warning(folder("data"), environment))
        assertEquals(PlaceWarning.INSIDE_DATA, warning(folder("data/backups"), environment))
    }

    @Test
    fun `a folder whose Darcy Vet folder holds the data is refused`() {
        val data = folder("Darcy Vet")

        assertEquals(PlaceWarning.INSIDE_DATA, placeWarning(tempDir, data, emptyMap()))
    }

    @Test
    @EnabledOnOs(OS.WINDOWS) // Only Windows has drive letters.
    fun `a folder on another drive gets no warning`() {
        assertNull(placeWarning(Path.of("Q:\\Cadangan"), Path.of("C:\\Darcy\\data"), emptyMap()))
    }

    private fun folder(name: String): Path = Files.createDirectories(tempDir.resolve(name))

    private fun warning(folder: Path, environment: Map<String, String> = emptyMap()) =
        placeWarning(folder, folder("data"), environment)
}
