package nl.milzor.nzbplus.billing

import java.security.SecureRandom
import java.time.LocalDateTime
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GiftCodeTest {
  // Throwaway code generated for this test only; the real code never appears in the repository.
  private val testCode = "test-" + java.util.UUID.randomUUID().toString()
  private val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }

  @Test
  fun matchesOwnHashAndRejectsOthers() {
    val encoded = GiftCodeVerifier.encode(testCode, salt, iterations = 600_000)
    assertTrue(encoded.matches(Regex("""pbkdf2-sha256\$600000\$[A-Za-z0-9+/=]+\$[A-Za-z0-9+/=]+""")))
    val parsed = GiftCodeVerifier.parse(encoded)
    assertNotNull(parsed)
    val verifier = parsed!!

    assertTrue(verifier.verify(testCode))
    assertTrue("code is trimmed", verifier.verify("  $testCode\n"))
    assertFalse(verifier.verify(testCode.uppercase()))
    assertFalse(verifier.verify(testCode + "x"))
    assertFalse(verifier.verify(""))
    assertFalse(verifier.verify("   "))
  }

  @Test
  fun emptyOrMalformedHashDisablesGiftCodes() {
    assertNull(GiftCodeVerifier.parse(""))
    assertNull(GiftCodeVerifier.parse("sha256\$1000\$abc\$def"))
    assertNull(GiftCodeVerifier.parse("pbkdf2-sha256\$0\$AAAAAAAAAAAAAAAAAAAAAA==\$AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="))
    assertNull(GiftCodeVerifier.parse("pbkdf2-sha256\$1000\$!!\$AAAA"))
  }

  @Test
  fun limiterLocksOutAfterFiveFailuresForAMinute() {
    var now = 0L
    val limiter = AttemptLimiter(clock = { now })
    repeat(4) { limiter.onFailure() }
    assertEquals(0, limiter.lockedForMillis())
    assertEquals(1, limiter.attemptsLeft())
    limiter.onFailure()
    assertEquals(60_000, limiter.lockedForMillis())
    now += 59_000
    assertEquals(1_000, limiter.lockedForMillis())
    now += 1_000
    assertEquals(0, limiter.lockedForMillis())
    assertEquals(5, limiter.attemptsLeft())
  }

  @Test
  fun redeemingUnlocksPremiumAndPersists() = runTest(UnconfinedTestDispatcher()) {
    val clock = MutableClock(LocalDateTime.of(2026, 12, 23, 12, 0))
    val store = InMemoryEntitlementStore()
    val verifier = GiftCodeVerifier.parse(GiftCodeVerifier.encode(testCode, salt, iterations = 1_000))
    val manager = EntitlementManager(backgroundScope, FakeBillingSource(), store, verifier, clock, verifyDispatcher = StandardTestDispatcher(testScheduler))

    assertEquals(GiftResult.Wrong(attemptsLeft = 4), manager.redeemGiftCode("wrong"))
    assertEquals(Tier.FREE, manager.entitlement.value.tier)

    assertEquals(GiftResult.Success, manager.redeemGiftCode(" $testCode "))
    assertEquals(Tier.GIFT, manager.entitlement.value.tier)
    assertTrue(store.value.giftUnlocked)

    val restarted = EntitlementManager(backgroundScope, FakeBillingSource(), store, verifier, clock)
    assertTrue(restarted.canAddNow())
    restarted.withAddPermit { }
    restarted.withAddPermit { }
    assertEquals(Tier.GIFT, restarted.entitlement.value.tier)
  }

  @Test
  fun redeemingIsRateLimited() = runTest(UnconfinedTestDispatcher()) {
    val clock = MutableClock(LocalDateTime.of(2026, 12, 23, 12, 0))
    val verifier = GiftCodeVerifier.parse(GiftCodeVerifier.encode(testCode, salt, iterations = 1_000))
    val manager = EntitlementManager(backgroundScope, FakeBillingSource(), InMemoryEntitlementStore(), verifier, clock)

    repeat(4) { assertTrue(manager.redeemGiftCode("nope-$it") is GiftResult.Wrong) }
    assertEquals(GiftResult.LockedOut(60), manager.redeemGiftCode("nope-5"))
    // Even the right code is refused during the lockout.
    assertEquals(GiftResult.LockedOut(60), manager.redeemGiftCode(testCode))
    clock.advanceMillis(60_000)
    assertEquals(GiftResult.Success, manager.redeemGiftCode(testCode))
  }

  @Test
  fun withoutHashGiftCodesAreDisabled() = runTest(UnconfinedTestDispatcher()) {
    val manager = EntitlementManager(backgroundScope, FakeBillingSource(), InMemoryEntitlementStore(), GiftCodeVerifier.parse(""))
    assertFalse(manager.giftCodeEnabled)
    assertEquals(GiftResult.Disabled, manager.redeemGiftCode("anything"))
  }
}
