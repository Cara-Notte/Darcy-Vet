package darcy.veterinary.infrastructure.security

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** PBKDF2WithHmacSHA256 with a random 16-byte salt. The result holds the salt and the number of rounds. */
class SecretHasher(private val rounds: Int = 600_000) {
    private val random = SecureRandom()

    init {
        require(rounds in 1..MAX_ROUNDS)
    }

    fun hash(secret: String): String {
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val base64 = Base64.getEncoder()
        return listOf(
            NAME,
            rounds.toString(),
            base64.encodeToString(salt),
            base64.encodeToString(derive(secret, salt, rounds))
        ).joinToString(SEPARATOR)
    }

    /** False for a hash that can't be read. */
    fun matches(secret: String, hash: String): Boolean {
        val parts = hash.split(SEPARATOR)
        if (parts.size != 4 || parts[0] != NAME) return false
        // The upper limit keeps a damaged number from hanging the app.
        val storedRounds = parts[1].toIntOrNull()?.takeIf { it in 1..MAX_ROUNDS } ?: return false
        val salt = decode(parts[2])?.takeIf { it.isNotEmpty() } ?: return false
        val key = decode(parts[3])?.takeIf { it.size == KEY_BYTES } ?: return false
        return MessageDigest.isEqual(key, derive(secret, salt, storedRounds))
    }

    private fun derive(secret: String, salt: ByteArray, rounds: Int): ByteArray {
        val spec = PBEKeySpec(secret.toCharArray(), salt, rounds, KEY_BYTES * 8)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun decode(text: String): ByteArray? = try {
        Base64.getDecoder().decode(text)
    } catch (_: IllegalArgumentException) {
        null
    }

    private companion object {
        private const val NAME = "pbkdf2-sha256"
        private const val SEPARATOR = "$"
        private const val SALT_BYTES = 16
        private const val KEY_BYTES = 32
        private const val MAX_ROUNDS = 10_000_000
    }
}
