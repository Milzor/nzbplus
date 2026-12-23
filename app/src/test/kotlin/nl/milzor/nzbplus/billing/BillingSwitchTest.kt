package nl.milzor.nzbplus.billing

import java.time.LocalDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** [BillingConfig.ENABLED] off and on, through the same [BillingFeature] the app container uses. */
@OptIn(ExperimentalCoroutinesApi::class)
class BillingSwitchTest {
  private val clock = MutableClock(LocalDateTime.of(2026, 12, 23, 9, 0))
  private val engine = FakeDownloadManager(initialQueue = emptyList(), initialHistory = emptyList())

  @Before
  fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

  @After
  fun tearDown() = Dispatchers.resetMain()

  private fun neverCalled(what: String): Nothing = throw AssertionError("$what must not be created while billing is off")

  @Test
  fun offMeansUnlimitedAndNothingVisible() = runTest(UnconfinedTestDispatcher()) {
    val feature =
      BillingFeature.create(
        scope = backgroundScope,
        billingSource = { neverCalled("BillingClient") },
        store = { neverCalled("entitlement store") },
        giftVerifier = { neverCalled("gift verifier") },
        clock = clock,
        enabled = false,
      )
    feature.start(MutableStateFlow(true))

    assertFalse(feature.enabled)
    assertSame(BillingPort.None, feature.port)
    assertFalse(feature.port.enabled)
    assertFalse(feature.port.giftCodeEnabled)

    val gated = feature.gate(engine)
    repeat(5) { gated.addNzb("nzb $it", ByteArray(3)) }
    assertEquals(5, engine.queue.value.size)
    assertTrue(feature.canAddNow())

    // Same day, after midnight: still unlimited.
    clock.set(LocalDateTime.of(2026, 12, 24, 0, 1))
    gated.addNzb("after midnight", ByteArray(3))
    assertEquals(6, engine.queue.value.size)

    feature.port.showPaywall()
    assertFalse("the paywall never opens while billing is off", feature.port.paywallVisible.value)
  }

  @Test
  fun offQueueAddsEveryPickedFileWithoutLimitEvent() = runTest(UnconfinedTestDispatcher()) {
    val feature = BillingFeature.create(backgroundScope, { neverCalled("billing") }, { neverCalled("store") }, { null }, clock, enabled = false)
    val viewModel = QueueViewModel(feature.gate(engine), FakeSettingsRepository())

    viewModel.setPending(listOf(PendingNzb("u1", "Een.nzb"), PendingNzb("u2", "Twee.nzb")))
    viewModel.addPending(AddNzbOptions("", "", Priority.NORMAL, "")) { ByteArray(5) }

    assertEquals(listOf("Een", "Twee"), engine.queue.value.map { it.name })
    assertEquals(listOf<QueueEvent>(QueueEvent.Added(2)), viewModel.events.take(1).toList())
  }

  @Test
  fun onMeansOneFreeNzbPerDayAndSubscriptionLiftsIt() = runTest(UnconfinedTestDispatcher()) {
    val billing = FakeBillingSource(BillingSnapshot(BillingAvailability.CONNECTING))
    val store = InMemoryEntitlementStore()
    val feature = BillingFeature.create(backgroundScope, { billing }, { store }, { null }, clock, enabled = true)
    feature.start()

    assertTrue(feature.enabled)
    assertTrue(feature.port.enabled)
    val gated = feature.gate(engine)

    gated.addNzb("free", ByteArray(3))
    assertFalse(feature.canAddNow())
    try {
      gated.addNzb("second", ByteArray(3))
      fail("second nzb on the same day must hit the paywall")
    } catch (expected: FreeLimitReachedException) {
    }
    feature.port.showPaywall()
    assertTrue(feature.port.paywallVisible.value)

    // Next local day: one more free nzb.
    clock.set(LocalDateTime.of(2026, 12, 24, 0, 0, 1))
    assertTrue(feature.canAddNow())
    gated.addNzb("next day", ByteArray(3))

    // Subscribed via (fake) Play: unlimited, paywall closes.
    billing.subscribe()
    repeat(3) { gated.addNzb("premium $it", ByteArray(3)) }
    assertEquals(5, engine.queue.value.size)
    assertFalse(feature.port.paywallVisible.value)
    assertEquals(Tier.SUBSCRIBED, feature.port.entitlement.value.tier)
  }

  @Test
  fun defaultFollowsTheSwitch() = runTest(UnconfinedTestDispatcher()) {
    val feature = BillingFeature.create(backgroundScope, { FakeBillingSource() }, { InMemoryEntitlementStore() }, { null }, clock)
    assertEquals(BillingConfig.ENABLED, feature.enabled)
    assertEquals(BillingConfig.ENABLED, feature.port.enabled)
  }
}
