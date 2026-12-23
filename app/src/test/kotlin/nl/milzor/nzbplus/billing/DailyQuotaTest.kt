package nl.milzor.nzbplus.billing

import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DailyQuotaTest {

  @Test
  fun freeTierIsOnePerDay() {
    assertEquals(1, FREE_NZBS_PER_DAY)
  }

  @Test
  fun remainingCountsOnlyToday() {
    val today = LocalDate.of(2026, 12, 23)
    val fresh = StoredEntitlement()
    assertEquals(1, DailyQuota.remaining(fresh, today))

    val used = DailyQuota.consume(fresh, today)
    assertEquals(0, DailyQuota.remaining(used, today))
    assertEquals(1, DailyQuota.remaining(used, today.plusDays(1)))

    val nextDay = DailyQuota.consume(used, today.plusDays(1))
    assertEquals("2026-12-24", nextDay.quotaDate)
    assertEquals(1, nextDay.quotaCount)
    assertEquals(0, DailyQuota.remaining(DailyQuota.consume(used, today), today, limit = 1))
  }

  @Test
  fun counterResetsAtLocalMidnight() = runTest(UnconfinedTestDispatcher()) {
    val clock = MutableClock(LocalDateTime.of(2026, 12, 23, 23, 58))
    val store = InMemoryEntitlementStore()
    val manager = EntitlementManager(backgroundScope, FakeBillingSource(), store, giftVerifier = null, clock = clock)

    assertEquals("ok", manager.withAddPermit { "ok" })
    assertEquals(0, manager.entitlement.value.freeRemainingToday)
    assertFalse(manager.canAddNow())
    try {
      manager.withAddPermit { "second" }
      fail("second nzb on the same day must be refused")
    } catch (expected: FreeLimitReachedException) {
    }

    clock.set(LocalDateTime.of(2026, 12, 23, 23, 59, 59))
    assertFalse(manager.canAddNow())

    clock.set(LocalDateTime.of(2026, 12, 24, 0, 0, 1))
    assertTrue(manager.canAddNow())
    assertEquals(1, manager.entitlement.value.freeRemainingToday)
    assertEquals("next day", manager.withAddPermit { "next day" })
    assertEquals("2026-12-24", store.value.quotaDate)
  }

  @Test
  fun counterSurvivesRestart() = runTest(UnconfinedTestDispatcher()) {
    val clock = MutableClock(LocalDateTime.of(2026, 12, 23, 10, 0))
    val store = InMemoryEntitlementStore()
    EntitlementManager(backgroundScope, FakeBillingSource(), store, null, clock).withAddPermit { }

    val restarted = EntitlementManager(backgroundScope, FakeBillingSource(), store, null, clock)
    assertFalse(restarted.canAddNow())
  }

  @Test
  fun failedAddDoesNotUseTheFreeNzb() = runTest(UnconfinedTestDispatcher()) {
    val clock = MutableClock(LocalDateTime.of(2026, 12, 23, 10, 0))
    val manager = EntitlementManager(backgroundScope, FakeBillingSource(), InMemoryEntitlementStore(), null, clock)
    try {
      manager.withAddPermit { error("not an nzb") }
    } catch (expected: IllegalStateException) {
    }
    assertTrue(manager.canAddNow())
  }
}
