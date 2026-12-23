package nl.milzor.nzbplus.billing

import android.app.Activity
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow

/** A clock the test moves by hand, e.g. across local midnight. */
class MutableClock(var instant: Instant, private val zone: ZoneId = ZoneId.of("Europe/Amsterdam")) : Clock() {
  constructor(local: LocalDateTime, zone: ZoneId = ZoneId.of("Europe/Amsterdam")) : this(local.atZone(zone).toInstant(), zone)

  override fun getZone(): ZoneId = zone

  override fun withZone(zone: ZoneId): Clock = MutableClock(instant, zone)

  override fun instant(): Instant = instant

  fun set(local: LocalDateTime) {
    instant = local.atZone(zone).toInstant()
  }

  fun advanceMillis(millis: Long) {
    instant = instant.plusMillis(millis)
  }
}

/** Play Billing stand-in: the test sets [state] and emits [events] directly. */
class FakeBillingSource(initial: BillingSnapshot = BillingSnapshot(BillingAvailability.UNAVAILABLE)) : BillingSource {
  override val state = MutableStateFlow(initial)
  override val events = MutableSharedFlow<BillingEvent>(extraBufferCapacity = 8)
  var refreshes = 0
  var launches = 0

  override fun start() = Unit

  override suspend fun refresh(): Boolean {
    refreshes++
    return state.value.purchasesVerified
  }

  override fun launchPurchase(activity: Activity) {
    launches++
  }

  fun subscribe(token: String = "token-1", time: Long = 0) {
    state.value = BillingSnapshot(BillingAvailability.READY, purchasesVerified = true, subscription = SubscriptionStatus.ACTIVE, purchaseToken = token, purchaseTime = time)
  }
}
