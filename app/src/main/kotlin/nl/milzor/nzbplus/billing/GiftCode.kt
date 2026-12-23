package nl.milzor.nzbplus.billing

import java.security.MessageDigest
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Checks a gift code against a PBKDF2 hash baked into the build (`BuildConfig.UNLOCK_HASH`):
 * `pbkdf2-sha256$<iterations>$<base64 salt>$<base64 hash>`. The plaintext code is never in the app
 * or the repository. An empty or malformed hash disables gift codes.
 *
 * Deriving takes a while on purpose (600 000 iterations), so call [verify] off the main thread.
 */
class GiftCodeVerifier private constructor(private val iterations: Int, private val salt: ByteArray, private val hash: ByteArray) {

  /** True when [code] (trimmed) matches. Constant-time comparison. */
  fun verify(code: String): Boolean {
    val trimmed = code.trim()
    if (trimmed.isEmpty()) return false
    return MessageDigest.isEqual(derive(trimmed, salt, iterations, hash.size), hash)
  }

  companion object {
    private const val PREFIX = "pbkdf2-sha256"
    private val Format = Regex("""pbkdf2-sha256\$(\d{1,8})\$([A-Za-z0-9+/=]+)\$([A-Za-z0-9+/=]+)""")

    /** The verifier for [encoded], or null when it is empty or not in the expected format. */
    fun parse(encoded: String): GiftCodeVerifier? {
      val match = Format.matchEntire(encoded.trim()) ?: return null
      val (iterations, salt, hash) = match.destructured
      val rounds = iterations.toIntOrNull()?.takeIf { it in 1..10_000_000 } ?: return null
      val saltBytes = runCatching { Base64.getDecoder().decode(salt) }.getOrNull()?.takeIf { it.size >= 8 } ?: return null
      val hashBytes = runCatching { Base64.getDecoder().decode(hash) }.getOrNull()?.takeIf { it.size in 16..64 } ?: return null
      return GiftCodeVerifier(rounds, saltBytes, hashBytes)
    }

    /** Encodes a hash in the format [parse] reads; used by tests and to generate `NZBPLUS_UNLOCK_HASH`. */
    fun encode(code: String, salt: ByteArray, iterations: Int, length: Int = 32): String {
      val b64 = Base64.getEncoder()
      return "$PREFIX\$$iterations\$${b64.encodeToString(salt)}\$${b64.encodeToString(derive(code.trim(), salt, iterations, length))}"
    }

    private fun derive(code: String, salt: ByteArray, iterations: Int, length: Int): ByteArray {
      val spec = PBEKeySpec(code.toCharArray(), salt, iterations, length * 8)
      try {
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
      } finally {
        spec.clearPassword()
      }
    }
  }
}

/** Brute-force brake for gift codes: after [maxFailures] wrong codes in a row, refuse for [lockoutMillis]. */
class AttemptLimiter(
  private val maxFailures: Int = 5,
  private val lockoutMillis: Long = 60_000,
  private val clock: () -> Long = System::currentTimeMillis,
) {
  private var failures = 0
  private var lockedUntil = 0L

  /** Milliseconds until a new attempt is allowed; 0 when allowed now. */
  @Synchronized
  fun lockedForMillis(): Long = (lockedUntil - clock()).coerceAtLeast(0)

  /** Attempts left before the lockout starts. */
  @Synchronized
  fun attemptsLeft(): Int = maxFailures - failures

  @Synchronized
  fun onFailure() {
    failures++
    if (failures >= maxFailures) {
      lockedUntil = clock() + lockoutMillis
      failures = 0
    }
  }

  @Synchronized
  fun onSuccess() {
    failures = 0
    lockedUntil = 0
  }
}

sealed interface GiftResult {
  data object Success : GiftResult

  data class Wrong(val attemptsLeft: Int) : GiftResult

  data class LockedOut(val seconds: Long) : GiftResult

  /** This build has no unlock hash. */
  data object Disabled : GiftResult
}
