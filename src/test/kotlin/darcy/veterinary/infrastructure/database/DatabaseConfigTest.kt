package darcy.veterinary.infrastructure.database

import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class DatabaseConfigTest {
    private val before: String? = System.getProperty("darcy.data.dir")

    @AfterTest
    fun restore() = set(before)

    private fun set(value: String?) {
        if (value == null) System.clearProperty("darcy.data.dir") else System.setProperty("darcy.data.dir", value)
    }

    @Test
    fun `the data folder can be chosen with a system property`() {
        set("elsewhere")

        val config = DatabaseConfig.fromSystemProperties()

        assertEquals(Path.of("elsewhere", "darcy-vet.db"), config.databasePath)
        assertEquals(Path.of("elsewhere", "backups"), config.backupDirectory)
    }

    @Test
    fun `without the property the data folder is data`() {
        for (value in listOf(null, "", "  ")) {
            set(value)

            assertEquals(DatabaseConfig(), DatabaseConfig.fromSystemProperties(), "for [$value]")
        }
    }
}
