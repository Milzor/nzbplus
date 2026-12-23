package nl.milzor.nzbplus.billing

import android.app.Activity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

enum class BillingAvailability {
  /** Connecting to Play (or retrying with backoff). */
  CONNECTING,

  /** Connected to Google Play Billing. */
  READY,

  /** No Play Store / billing on this device (sideloaded APK, emulator without Play, blocked store). */
  UNAVAILABLE,
}

enum class SubscriptionStatus { NONE, ACTIVE, PENDING, SUSPENDED }

/** Price and trial of the premium subscription, as Play formats them for this user. */
data class ProductOffer(
  /** E.g. "€ 3,00", from Play. */
  val formattedPrice: String,
  /** ISO 8601 period of the base plan, e.g. "P1M". */
  val billingPeriod: String,
  /** Length of the free trial when this user is eligible for it, else null. */
  val trialDays: Int? = null,
)

/** Everything the app knows from Play Billing at this moment. */
data class BillingSnapshot(
  val availability: BillingAvailability = BillingAvailability.CONNECTING,
  /** True once a purchases query (or purchase update) succeeded in this process; [subscription] is then trustworthy. */
  val purchasesVerified: Boolean = false,
  val subscription: SubscriptionStatus = SubscriptionStatus.NONE,
  val purchaseToken: String? = null,
  val purchaseTime: Long = 0,
  val offer: ProductOffer? = null,
)

sealed interface BillingEvent {
  /** A new purchase was completed in this process. [trialDays] is set when it started with the free trial. */
  data class PurchaseCompleted(val purchaseToken: String, val purchaseTime: Long, val trialDays: Int?) : BillingEvent

  data object PurchasePending : BillingEvent

  data object PurchaseCancelled : BillingEvent

  data class PurchaseFailed(val responseCode: Int) : BillingEvent

  data object Unavailable : BillingEvent

  data object RestoreFound : BillingEvent

  data object RestoreNothing : BillingEvent

  data object RestoreFailed : BillingEvent
}

/** The Play Billing side of the entitlement; faked in unit tests. */
interface BillingSource {
  val state: StateFlow<BillingSnapshot>
  val events: Flow<BillingEvent>

  /** Connects (with backoff) and queries product and purchases. */
  fun start()

  /** Re-queries purchases and product details (on resume, "restore purchases"). Returns true when purchases were verified. */
  suspend fun refresh(): Boolean

  /** Starts the Play purchase sheet. Must be called on the main thread. */
  fun launchPurchase(activity: Activity)
}
