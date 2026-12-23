package nl.milzor.nzbplus.billing

import java.time.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import nl.milzor.nzbplus.core.api.DownloadManager

/**
 * The one switch for the subscription model. Flipping [ENABLED] to `true` is the only code change
 * needed to turn it on (after the product exists in Play Console, see docs/PLAY_STORE.md).
 *
 * - `false` (what ships now): no daily limit, no paywall, no subscription/gift-code UI, no premium
 *   chip, and no BillingClient is created or connected.
 * - `true`: free tier of [FREE_NZBS_PER_DAY] nzb per day, the `nzbplus_premium` subscription via
 *   Google Play Billing, and gift codes checked against `BuildConfig.UNLOCK_HASH`.
 */
object BillingConfig {
  const val ENABLED = false
}

/** Lets every add through: the gate used while [BillingConfig.ENABLED] is false. */
object UnlimitedAddGate : AddGate {
  override suspend fun <T> withAddPermit(block: suspend () -> T): T = block()
}

/**
 * What the rest of the app uses from billing, built once by [create] from [BillingConfig.ENABLED].
 * The app never checks the switch itself: it always wraps the engine with [gate] and shows the UI
 * only when [port] says [BillingPort.enabled].
 */
class BillingFeature private constructor(
  /** The add gate: [UnlimitedAddGate] when off, the [EntitlementManager] when on. */
  private val addGate: AddGate,
  /** For the UI: [BillingPort.None] when off (nothing visible). */
  val port: BillingPort,
  private val manager: EntitlementManager?,
) {
  val enabled: Boolean get() = manager != null

  /** Wraps [engine] so every new nzb (picker, open/share intent, watched folder) passes the gate. */
  fun gate(engine: DownloadManager): DownloadManager = GatedDownloadManager(engine, addGate)

  /** For the watched folder: false only when the free limit is used up. */
  suspend fun canAddNow(): Boolean = manager?.canAddNow() ?: true

  /** Loads the stored state and connects to Play; does nothing when billing is off. */
  fun start(appVisible: Flow<Boolean>? = null) {
    manager?.start(appVisible)
  }

  companion object {
    /**
     * Builds the feature. The factories are only called when [enabled], so with billing off no
     * BillingClient, DataStore or verifier is ever created.
     */
    fun create(
      scope: CoroutineScope,
      billingSource: () -> BillingSource,
      store: () -> EntitlementStore,
      giftVerifier: () -> GiftCodeVerifier?,
      clock: Clock = Clock.systemDefaultZone(),
      enabled: Boolean = BillingConfig.ENABLED,
    ): BillingFeature {
      if (!enabled) return BillingFeature(UnlimitedAddGate, BillingPort.None, manager = null)
      val manager = EntitlementManager(scope, billingSource(), store(), giftVerifier(), clock)
      return BillingFeature(manager, manager, manager)
    }
  }
}
