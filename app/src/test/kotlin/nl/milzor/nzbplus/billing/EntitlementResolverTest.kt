package nl.milzor.nzbplus.billing

import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EntitlementResolverTest {
  private val today = LocalDate.of(2026, 12, 23)
  private val now = 1_800_000_000_000L
  private val day = 24L * 60 * 60 * 1000
  private val unavailable = BillingSnapshot(BillingAvailability.UNAVAILABLE)

  private fun verified(status: SubscriptionStatus, token: String? = "tok") =
    BillingSnapshot(BillingAvailability.READY, purchasesVerified = true, subscription = status, purchaseToken = token)

  private fun resolve(billing: BillingSnapshot, stored: StoredEntitlement = StoredEntitlement()) =
    EntitlementResolver.resolve(billing, stored, now, today)

  @Test
  fun noPurchaseNoGiftIsFree() {
    val e = resolve(verified(SubscriptionStatus.NONE, token = null))
    assertEquals(Tier.FREE, e.tier)
    assertEquals(1, e.freeRemainingToday)
    assertTrue(e.canAddNzb)
  }

  @Test
  fun activeSubscriptionIsSubscribed() {
    assertEquals(Tier.SUBSCRIBED, resolve(verified(SubscriptionStatus.ACTIVE)).tier)
  }

  @Test
  fun subscriptionStartedWithTrialIsTrialUntilItEnds() {
    val stored = StoredEntitlement(trialToken = "tok", trialEndsAt = now + day)
    assertEquals(Tier.TRIAL, resolve(verified(SubscriptionStatus.ACTIVE), stored).tier)
    assertEquals(Tier.SUBSCRIBED, EntitlementResolver.resolve(verified(SubscriptionStatus.ACTIVE), stored, now + 2 * day, today).tier)
    assertEquals(Tier.SUBSCRIBED, resolve(verified(SubscriptionStatus.ACTIVE, token = "other"), stored).tier)
  }

  @Test
  fun pendingAndSuspendedAreNotEntitled() {
    val pending = resolve(verified(SubscriptionStatus.PENDING))
    assertEquals(Tier.FREE, pending.tier)
    assertTrue(pending.pendingPurchase)

    val suspended = resolve(verified(SubscriptionStatus.SUSPENDED))
    assertEquals(Tier.FREE, suspended.tier)
    assertTrue(suspended.suspended)
  }

  @Test
  fun giftUnlockWorksWithoutPlay() {
    val e = resolve(unavailable, StoredEntitlement(giftUnlocked = true, quotaDate = today.toString(), quotaCount = 1))
    assertEquals(Tier.GIFT, e.tier)
    assertTrue(e.canAddNzb)
  }

  @Test
  fun activeSubscriptionWinsOverGift() {
    val e = resolve(verified(SubscriptionStatus.ACTIVE), StoredEntitlement(giftUnlocked = true))
    assertEquals(Tier.SUBSCRIBED, e.tier)
    assertTrue(e.giftUnlocked)
  }

  @Test
  fun cachedPremiumIsKeptOfflineForALimitedTime() {
    val cached = StoredEntitlement(cachedTier = Tier.SUBSCRIBED, cachedAt = now - day)
    assertEquals(Tier.SUBSCRIBED, resolve(unavailable, cached).tier)
    assertEquals(Tier.SUBSCRIBED, resolve(BillingSnapshot(BillingAvailability.CONNECTING), cached).tier)

    val stale = cached.copy(cachedAt = now - EntitlementResolver.CACHE_TTL_MILLIS - 1)
    assertEquals(Tier.FREE, resolve(unavailable, stale).tier)

    // A successful query always beats the cache.
    assertEquals(Tier.FREE, resolve(verified(SubscriptionStatus.NONE, token = null), cached).tier)
  }

  @Test
  fun freeLimitUsedUpBlocksAdding() {
    val e = resolve(unavailable, StoredEntitlement(quotaDate = today.toString(), quotaCount = 1))
    assertEquals(0, e.freeRemainingToday)
    assertFalse(e.canAddNzb)
  }

  @Test
  fun managerCachesVerifiedSubscriptionForOfflineStart() = runTest(UnconfinedTestDispatcher()) {
    val clock = MutableClock(LocalDateTime.of(2026, 12, 23, 12, 0))
    val store = InMemoryEntitlementStore()
    val billing = FakeBillingSource(BillingSnapshot(BillingAvailability.CONNECTING))
    val manager = EntitlementManager(backgroundScope, billing, store, null, clock)
    manager.start()
    billing.subscribe()
    assertEquals(Tier.SUBSCRIBED, manager.entitlement.value.tier)
    assertEquals(Tier.SUBSCRIBED, store.value.cachedTier)

    // Next start without network / Play: still premium thanks to the cache.
    val offline = EntitlementManager(backgroundScope, FakeBillingSource(), store, null, clock)
    offline.start()
    assertEquals(Tier.SUBSCRIBED, offline.entitlement.value.tier)
  }

  @Test
  fun managerRecordsTrialFromCompletedPurchase() = runTest(UnconfinedTestDispatcher()) {
    val clock = MutableClock(LocalDateTime.of(2026, 12, 23, 12, 0))
    val billing = FakeBillingSource(BillingSnapshot(BillingAvailability.READY, purchasesVerified = true))
    val manager = EntitlementManager(backgroundScope, billing, InMemoryEntitlementStore(), null, clock)
    manager.start()
    manager.showPaywall()
    billing.events.emit(BillingEvent.PurchaseCompleted("tok", clock.millis(), trialDays = 7))
    billing.subscribe(token = "tok", time = clock.millis())
    assertEquals(Tier.TRIAL, manager.entitlement.value.tier)
    assertFalse(manager.paywallVisible.value)

    // Same purchase after the trial: the next recompute (resume, midnight) shows the paid subscription.
    clock.advanceMillis(8 * day)
    manager.refresh()
    assertEquals(Tier.SUBSCRIBED, manager.entitlement.value.tier)
  }

  @Test
  fun billingPeriodsToDays() {
    assertEquals(7, BillingPeriods.days("P7D"))
    assertEquals(7, BillingPeriods.days("P1W"))
    assertEquals(30, BillingPeriods.days("P1M"))
    assertEquals(null, BillingPeriods.days("nonsense"))
  }
}
