package darcy.veterinary.application

import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

class IdGeneratorTest {
    /** Every save is an upsert, so an ID that repeats would silently overwrite a record. */
    @Test
    fun `an ID carries a whole UUID`() {
        val id = UuidIdGenerator.nextId("PET")
        val uuid = id.removePrefix("PET-")

        assertEquals(uuid, UUID.fromString(uuid).toString().uppercase())
    }
}
