package nl.milzor.nzbplus.billing

import android.app.Activity
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime
import kotlin.math.ceil
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The one check every "add nzb" path goes through (see [GatedDownloadManager]). */
interface AddGate {
  /** Runs [block] when the user may add an nzb now and counts it; throws [FreeLimitReachedException] otherwise. */
  suspend fun <T> withAddPermit(block: suspend () -> T): T
}

/** What the UI needs for the paywall, the header chip and Instellingen → Abonnement. */
interface BillingPort {
  /** False when [BillingConfig.ENABLED] is off: the UI then shows no chip, paywall or subscription section. */
  val enabled: Boolean

  val entitlement: StateFlow<Entitlement>
  val billingState: StateFlow<BillingSnapshot>
  val paywallVisible: StateFlow<Boolean>
  val events: Flow<BillingEvent>
  val giftCodeEnabled: Boolean

  fun showPaywall()

  fun dismissPaywall()

  fun subscribe(activity: Activity)

  fun restorePurchases()

  suspend fun redeemGiftCode(code: String): GiftResult

  /** Billing switched off (and previews/tests): nothing is shown, the paywall never opens. */
  object None : BillingPort {
    override val enabled: Boolean = false
    override val entitlement: StateFlow<Entitlement> = MutableStateFlow(Entitlement())
    override val billingState: StateFlow<BillingSnapshot> = MutableStateFlow(BillingSnapshot(BillingAvailability.UNAVAILABLE))
    override val paywallVisible: StateFlow<Boolean> = MutableStateFlow(false)
    override val events: Flow<BillingEvent> = MutableSharedFlow()
    override val giftCodeEnabled: Boolean = false

    override fun showPaywall() = Unit

    override fun dismissPaywall() = Unit

    override fun subscribe(activity: Activity) = Unit

    override fun restorePurchases() = Unit

    override suspend fun redeemGiftCode(code: String): GiftResult = GiftResult.Disabled
  }
}

/**
 * Owns the user's [Entitlement]: Play Billing (via [BillingSource]) or the gift flag, the offline
 * cache and the free daily counter. Also the [AddGate] for adding nzbs.
 *
 * All checks are client-side; see [EntitlementResolver] for where server-side RTDN would fit in.
 */
class EntitlementManager(
  private val scope: CoroutineScope,
  private val billing: BillingSource,
  private val store: EntitlementStore,
  private val giftVerifier: GiftCodeVerifier?,
  private val clock: Clock = Clock.systemDefaultZone(),
  private val freePerDay: Int = FREE_NZBS_PER_DAY,
  private val verifyDispatcher: CoroutineDispatcher = Dispatchers.Default,
  private val limiter: AttemptLimiter = AttemptLimiter(clock = clock::millis),
) : AddGate, BillingPort {

  private val stateMutex = Mutex()
  private val addMutex = Mutex()
  private val giftMutex = Mutex()

  @Volatile private var loaded = false
  private var started = false
  private var stored = StoredEntitlement()

  private val _entitlement = MutableStateFlow(Entitlement(freeRemainingToday = freePerDay, freePerDay = freePerDay))
  override val entitlement: StateFlow<Entitlement> = _entitlement.asStateFlow()

  override val billingState: StateFlow<BillingSnapshot> get() = billing.state

  private val _paywall = MutableStateFlow(false)
  override val paywallVisible: StateFlow<Boolean> = _paywall.asStateFlow()

  private val _events = MutableSharedFlow<BillingEvent>(extraBufferCapacity = 8)
  override val events: Flow<BillingEvent> = _events.asSharedFlow()

  override val enabled: Boolean = true

  override val giftCodeEnabled: Boolean get() = giftVerifier != null

  /** Loads the stored state, connects to Play and keeps the entitlement current (Play updates, midnight, app visible). */
  fun start(appVisible: Flow<Boolean>? = null) {
    if (started) return
    started = true
    scope.launch {
      ensureLoaded()
      billing.start()
    }
    scope.launch { billing.state.collect { onBillingSnapshot(it) } }
    scope.launch { billing.events.collect { onBillingEvent(it) } }
    scope.launch {
      while (true) {
        delay(millisUntilMidnight())
        recompute()
      }
    }
    appVisible?.let { visible ->
      scope.launch { visible.filter { it }.collect { refresh() } }
    }
  }

  /** Re-reads the clock (new day?) and asks Play for the current purchases. */
  fun refresh() {
    recompute()
    scope.launch { billing.refresh() }
  }

  /** Whether an add would be allowed right now; lets the watched folder skip reading files it can't add. */
  suspend fun canAddNow(): Boolean {
    ensureLoaded()
    return recompute().canAddNzb
  }

  override suspend fun <T> withAddPermit(block: suspend () -> T): T {
    ensureLoaded()
    return addMutex.withLock {
      val now = recompute()
      when {
        now.isPremium -> block()
        now.freeRemainingToday <= 0 -> throw FreeLimitReachedException()
        else -> block().also { updateStored { DailyQuota.consume(it, LocalDate.now(clock)) } }
      }
    }
  }

  override fun showPaywall() {
    recompute()
    _paywall.value = true
    val state = billing.state.value
    if (state.availability != BillingAvailability.READY || state.offer == null) scope.launch { billing.refresh() }
  }

  override fun dismissPaywall() {
    _paywall.value = false
  }

  override fun subscribe(activity: Activity) {
    val state = billing.state.value
    if (state.availability != BillingAvailability.READY || state.offer == null) {
      _events.tryEmit(BillingEvent.Unavailable)
      return
    }
    billing.launchPurchase(activity)
  }

  override fun restorePurchases() {
    scope.launch {
      val verified = billing.refresh()
      val event =
        when {
          !verified -> BillingEvent.RestoreFailed
          billing.state.value.subscription == SubscriptionStatus.ACTIVE -> BillingEvent.RestoreFound
          else -> BillingEvent.RestoreNothing
        }
      _events.emit(event)
    }
  }

  override suspend fun redeemGiftCode(code: String): GiftResult {
    val verifier = giftVerifier ?: return GiftResult.Disabled
    return giftMutex.withLock {
      val wait = limiter.lockedForMillis()
      if (wait > 0) return@withLock GiftResult.LockedOut(ceil(wait / 1000.0).toLong())
      val ok = withContext(verifyDispatcher) { verifier.verify(code) }
      if (ok) {
        limiter.onSuccess()
        ensureLoaded()
        updateStored { it.copy(giftUnlocked = true) }
        _paywall.value = false
        GiftResult.Success
      } else {
        limiter.onFailure()
        val locked = limiter.lockedForMillis()
        if (locked > 0) GiftResult.LockedOut(ceil(locked / 1000.0).toLong()) else GiftResult.Wrong(limiter.attemptsLeft())
      }
    }
  }

  private suspend fun onBillingSnapshot(snapshot: BillingSnapshot) {
    ensureLoaded()
    if (snapshot.purchasesVerified) {
      val now = clock.millis()
      updateStored { it.copy(cachedTier = EntitlementResolver.playTier(snapshot, it, now), cachedAt = now) }
    } else {
      recompute()
    }
    if (_entitlement.value.isPremium && _paywall.value && snapshot.subscription == SubscriptionStatus.ACTIVE) _paywall.value = false
  }

  private suspend fun onBillingEvent(event: BillingEvent) {
    if (event is BillingEvent.PurchaseCompleted) {
      ensureLoaded()
      val days = event.trialDays
      if (days != null) {
        updateStored { it.copy(trialToken = event.purchaseToken, trialEndsAt = event.purchaseTime + Duration.ofDays(days.toLong()).toMillis()) }
      }
      _paywall.value = false
    }
    _events.emit(event)
  }

  private suspend fun ensureLoaded() {
    if (loaded) return
    stateMutex.withLock {
      if (!loaded) {
        stored = runCatching { store.load() }.getOrDefault(StoredEntitlement())
        loaded = true
      }
    }
    recompute()
  }

  private suspend fun updateStored(transform: (StoredEntitlement) -> StoredEntitlement) {
    stateMutex.withLock { stored = store.update(transform) }
    recompute()
  }

  private fun recompute(): Entitlement {
    val value = EntitlementResolver.resolve(billing.state.value, stored, clock.millis(), LocalDate.now(clock), freePerDay)
    _entitlement.value = value
    return value
  }

  private fun millisUntilMidnight(): Long {
    val now = ZonedDateTime.now(clock)
    val midnight = now.toLocalDate().plusDays(1).atStartOfDay(now.zone)
    return Duration.between(now, midnight).toMillis().coerceAtLeast(1_000) + 1_000
  }
}
