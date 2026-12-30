package darcy.veterinary.infrastructure.database

import java.nio.file.Path
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class SingleOpeningTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `a second one is refused until the first closes`() {
        // A folder that isn't there yet, as on the very first start.
        val directory = tempDir.resolve("data")
        val first = assertNotNull(SingleOpening.tryOpen(directory))

        assertNull(SingleOpening.tryOpen(directory))
        assertNull(SingleOpening.tryOpen(directory), "A refusal must not release the first")

        first.close()
        assertNotNull(SingleOpening.tryOpen(directory)).close()
    }
}
