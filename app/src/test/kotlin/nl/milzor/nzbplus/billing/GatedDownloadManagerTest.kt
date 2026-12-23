package nl.milzor.nzbplus.billing

import java.time.LocalDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import nl.milzor.nzbplus.core.api.Priority
import nl.milzor.nzbplus.ui.preview.FakeDownloadManager
import nl.milzor.nzbplus.ui.preview.FakeSettingsRepository
import nl.milzor.nzbplus.ui.queue.AddNzbOptions
import nl.milzor.nzbplus.ui.queue.PendingNzb
import nl.milzor.nzbplus.ui.queue.QueueEvent
import nl.milzor.nzbplus.ui.queue.QueueViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GatedDownloadManagerTest {
  private val clock = MutableClock(LocalDateTime.of(2026, 12, 23, 9, 0))
  private val engine = FakeDownloadManager(initialQueue = emptyList(), initialHistory = emptyList())

  @Before
  fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

  @After
  fun tearDown() = Dispatchers.resetMain()

  @Test
  fun freeTierAddsOneNzbThenRefuses() = runTest(UnconfinedTestDispatcher()) {
    val manager = EntitlementManager(backgroundScope, FakeBillingSource(), InMemoryEntitlementStore(), null, clock)
    val gated = GatedDownloadManager(engine, manager)

    gated.addNzb("Eerste", ByteArray(3))
    try {
      gated.addNzb("Tweede", ByteArray(3))
      fail("expected the paywall")
    } catch (expected: FreeLimitReachedException) {
    }
    assertEquals(listOf("Eerste"), engine.queue.value.map { it.name })

    // Everything else is not gated: the queued job can still be managed and keeps going.
    val id = engine.queue.value.single().id
    gated.setPriority(id, Priority.FORCE)
    gated.pause(id)
    gated.resume(id)
    assertEquals(Priority.FORCE, gated.queue.value.single().priority)
  }

  @Test
  fun subscriptionFromPlayAllowsUnlimitedNzbs() = runTest(UnconfinedTestDispatcher()) {
    val billing = FakeBillingSource(BillingSnapshot(BillingAvailability.CONNECTING))
    val manager = EntitlementManager(backgroundScope, billing, InMemoryEntitlementStore(), null, clock)
    manager.start()
    val gated = GatedDownloadManager(engine, manager)

    gated.addNzb("1", ByteArray(3))
    billing.subscribe()
    repeat(5) { gated.addNzb("extra $it", ByteArray(3)) }
    assertEquals(6, engine.queue.value.size)
  }

  @Test
  fun lostSubscriptionFallsBackToFreeTier() = runTest(UnconfinedTestDispatcher()) {
    val billing = FakeBillingSource()
    billing.subscribe()
    val manager = EntitlementManager(backgroundScope, billing, InMemoryEntitlementStore(), null, clock)
    manager.start()
    val gated = GatedDownloadManager(engine, manager)
    repeat(3) { gated.addNzb("p$it", ByteArray(3)) }

    // Cancelled/expired: Play no longer returns the purchase. Premium adds did not use the free quota.
    billing.state.value = BillingSnapshot(BillingAvailability.READY, purchasesVerified = true)
    gated.addNzb("free", ByteArray(3))
    try {
      gated.addNzb("too many", ByteArray(3))
      fail("expected the paywall")
    } catch (expected: FreeLimitReachedException) {
    }
    assertEquals(4, engine.queue.value.size)
  }

  @Test
  fun billingUnavailableKeepsFreeTierAndShowsPaywall() = runTest(UnconfinedTestDispatcher()) {
    val billing = FakeBillingSource(BillingSnapshot(BillingAvailability.UNAVAILABLE))
    val manager = EntitlementManager(backgroundScope, billing, InMemoryEntitlementStore(), null, clock)
    manager.start()
    assertTrue(manager.canAddNow())
    manager.showPaywall()
    assertTrue(manager.paywallVisible.value)
    assertEquals(1, billing.refreshes) // tries to reconnect when the paywall opens
    manager.dismissPaywall()

    val events = mutableListOf<BillingEvent>()
    val collector = backgroundScope.launch { manager.events.collect { events += it } }
    manager.restorePurchases()
    assertEquals(listOf<BillingEvent>(BillingEvent.RestoreFailed), events)
    collector.cancel()
  }

  @Test
  fun queueViewModelReportsLimitSoTheUiShowsThePaywall() = runTest(UnconfinedTestDispatcher()) {
    val manager = EntitlementManager(backgroundScope, FakeBillingSource(), InMemoryEntitlementStore(), null, clock)
    val viewModel = QueueViewModel(GatedDownloadManager(engine, manager), FakeSettingsRepository())

    viewModel.setPending(listOf(PendingNzb("u1", "Een.nzb"), PendingNzb("u2", "Twee.nzb"), PendingNzb("u3", "Drie.nzb")))
    viewModel.addPending(AddNzbOptions("", "", Priority.NORMAL, "")) { ByteArray(5) }

    assertEquals(listOf("Een"), engine.queue.value.map { it.name })
    assertEquals(listOf(QueueEvent.Added(1), QueueEvent.LimitReached(2)), viewModel.events.take(2).toList())
  }
}
