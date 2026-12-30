package darcy.veterinary.infrastructure.security

import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class SecretHasherTest {
    private val hasher = SecretHasher(rounds = 2)

    @Test
    fun `a hash matches its secret and no other`() {
        val hash = hasher.hash("rahasia")

        assertTrue(hasher.matches("rahasia", hash))
        assertFalse(hasher.matches("rahasia ", hash))
        assertFalse(hasher.matches("", hash))
        assertFalse("rahasia" in hash)
    }

    @Test
    fun `it is PBKDF2 with HMAC SHA-256`() {
        // RFC 7914, section 11: password "passwd", salt "salt", 1 round, first 32 bytes.
        val base64 = Base64.getEncoder()
        val key = "55ac046e56e3089fec1691c22544b605f94185216dde0465e68b9d57c20dacbc"
            .chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val hash = "pbkdf2-sha256\$1\$${base64.encodeToString("salt".toByteArray())}\$${base64.encodeToString(key)}"

        assertTrue(hasher.matches("passwd", hash))
    }

    @Test
    fun `the salt is 16 random bytes and the rounds are kept with the hash`() {
        val first = hasher.hash("rahasia")
        val second = hasher.hash("rahasia")

        assertNotEquals(first, second)
        val (_, rounds, salt) = first.split('$')
        assertEquals("2", rounds)
        assertEquals(16, Base64.getDecoder().decode(salt).size)
        // A hasher with another number of rounds still reads it.
        assertTrue(SecretHasher(rounds = 5).matches("rahasia", first))
    }

    @Test
    fun `600,000 rounds unless told otherwise`() {
        assertEquals("600000", SecretHasher().hash("rahasia").split('$')[1])
    }

    @Test
    fun `a malformed hash matches nothing`() {
        val (name, rounds, salt, key) = hasher.hash("rahasia").split('$')
        val malformed = listOf(
            "", "rahasia", "\$\$\$", "$name\$$rounds\$$salt", "other\$$rounds\$$salt\$$key",
            "$name\$0\$$salt\$$key", "$name\$-1\$$salt\$$key", "$name\$many\$$salt\$$key",
            "$name\$2000000000\$$salt\$$key", "$name\$$rounds\$\$$key", "$name\$$rounds\$not base64!\$$key",
            "$name\$$rounds\$$salt\$", "$name\$$rounds\$$salt\$AAAA", "$name\$$rounds\$$salt\$$key\$more"
        )

        for (hash in malformed) assertFalse(hasher.matches("rahasia", hash), "matched: $hash")
    }
}
