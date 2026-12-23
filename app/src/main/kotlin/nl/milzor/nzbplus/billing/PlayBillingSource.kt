package nl.milzor.nzbplus.billing

import android.app.Activity
import android.content.Context
import android.util.Log
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.BillingClient.ProductType
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.android.billingclient.api.acknowledgePurchase
import com.android.billingclient.api.queryProductDetails
import com.android.billingclient.api.queryPurchasesAsync
import java.time.Period
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Google Play Billing Library 9 implementation of [BillingSource] for the `nzbplus_premium` subscription.
 *
 * - Connects with `enableAutoServiceReconnection()`; the first connection is retried with
 *   exponential backoff, and again whenever the app becomes visible.
 * - `BILLING_UNAVAILABLE` (no Play Store: sideloaded/GitHub builds, emulators without Play, blocked
 *   store) marks billing [BillingAvailability.UNAVAILABLE]; the free tier and gift codes keep working.
 * - Purchases are acknowledged (Play refunds unacknowledged purchases after 3 days), pending
 *   purchases are not entitled, and suspended subscriptions (account hold, paused) are queried with
 *   `includeSuspendedSubscriptions` and not entitled. During a grace period Play still reports the
 *   purchase as active, and Google requires access to continue then.
 *
 * Verification is client-side only. A backend that verifies purchase tokens with the Play Developer
 * API and listens to RTDN can be added later without changing [BillingSource].
 */
class PlayBillingSource(context: Context, private val scope: CoroutineScope) : BillingSource, PurchasesUpdatedListener {

  private val client: BillingClient =
    BillingClient.newBuilder(context.applicationContext)
      .setListener(this)
      .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
      .enableAutoServiceReconnection()
      .build()

  private val _state = MutableStateFlow(BillingSnapshot())
  override val state: StateFlow<BillingSnapshot> = _state.asStateFlow()

  private val _events = MutableSharedFlow<BillingEvent>(extraBufferCapacity = 8)
  override val events: Flow<BillingEvent> = _events.asSharedFlow()

  private val connectMutex = Mutex()
  private val refreshMutex = Mutex()

  @Volatile private var productDetails: ProductDetails? = null

  /** Trial length of the offer handed to the last purchase flow, to recognise a trial purchase. */
  @Volatile private var launchedTrialDays: Int? = null

  override fun start() {
    scope.launch { refresh() }
  }

  override suspend fun refresh(): Boolean =
    refreshMutex.withLock {
      if (!ensureConnected()) return@withLock false
      val productOk = queryProduct()
      val purchasesOk = queryPurchases()
      // Some devices bind to a Play Store stub that disconnects at once: treat "nothing works" as unavailable.
      val availability = if (productOk || purchasesOk) BillingAvailability.READY else BillingAvailability.UNAVAILABLE
      _state.update { it.copy(availability = availability) }
      purchasesOk
    }

  override fun launchPurchase(activity: Activity) {
    val details = productDetails
    val offer = details?.let(::chooseOffer)
    if (details == null || offer == null) {
      _events.tryEmit(BillingEvent.Unavailable)
      return
    }
    launchedTrialDays = if (offer.offerId == PremiumProduct.TRIAL_OFFER_ID) trialDays(offer) else null
    val params =
      BillingFlowParams.newBuilder()
        .setProductDetailsParamsList(
          listOf(BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(details).setOfferToken(offer.offerToken).build()),
        )
        .build()
    val result = client.launchBillingFlow(activity, params)
    when (result.responseCode) {
      BillingResponseCode.OK -> Unit
      BillingResponseCode.ITEM_ALREADY_OWNED -> scope.launch { refresh() }
      BillingResponseCode.USER_CANCELED -> _events.tryEmit(BillingEvent.PurchaseCancelled)
      else -> {
        Log.w(TAG, "launchBillingFlow failed: ${result.responseCode} ${result.debugMessage}")
        _events.tryEmit(BillingEvent.PurchaseFailed(result.responseCode))
      }
    }
  }

  override fun onPurchasesUpdated(result: BillingResult, purchases: MutableList<Purchase>?) {
    when (result.responseCode) {
      BillingResponseCode.OK ->
        scope.launch {
          val ours = purchases.orEmpty().filter(::isPremium)
          for (purchase in ours) {
            when (purchase.purchaseState) {
              Purchase.PurchaseState.PURCHASED ->
                _events.emit(BillingEvent.PurchaseCompleted(purchase.purchaseToken, purchase.purchaseTime, launchedTrialDays))
              Purchase.PurchaseState.PENDING -> _events.emit(BillingEvent.PurchasePending)
            }
          }
          launchedTrialDays = null
          applyPurchases(ours)
          refresh()
        }
      BillingResponseCode.USER_CANCELED -> _events.tryEmit(BillingEvent.PurchaseCancelled)
      BillingResponseCode.ITEM_ALREADY_OWNED -> scope.launch { refresh() }
      else -> {
        Log.w(TAG, "Purchase update failed: ${result.responseCode} ${result.debugMessage}")
        _events.tryEmit(BillingEvent.PurchaseFailed(result.responseCode))
      }
    }
  }

  private suspend fun ensureConnected(): Boolean =
    connectMutex.withLock {
      if (client.isReady) return@withLock true
      _state.update { if (it.availability == BillingAvailability.READY) it.copy(availability = BillingAvailability.CONNECTING) else it }
      var backoff = INITIAL_BACKOFF_MILLIS
      repeat(MAX_CONNECT_ATTEMPTS) { attempt ->
        val result = connectOnce()
        when (result.responseCode) {
          // READY is set by refresh() once the queries actually work.
          BillingResponseCode.OK -> return@withLock true
          // No (usable) Play Store on this device: retrying now won't help, try again on the next resume.
          BillingResponseCode.BILLING_UNAVAILABLE, BillingResponseCode.FEATURE_NOT_SUPPORTED, BillingResponseCode.DEVELOPER_ERROR -> {
            Log.i(TAG, "Play Billing unavailable: ${result.responseCode} ${result.debugMessage}")
            _state.update { it.copy(availability = BillingAvailability.UNAVAILABLE) }
            return@withLock false
          }
          else -> {
            Log.i(TAG, "Billing setup attempt ${attempt + 1} failed: ${result.responseCode} ${result.debugMessage}")
            if (attempt < MAX_CONNECT_ATTEMPTS - 1) {
              delay(backoff)
              backoff = (backoff * 2).coerceAtMost(MAX_BACKOFF_MILLIS)
            }
          }
        }
      }
      _state.update { it.copy(availability = BillingAvailability.UNAVAILABLE) }
      false
    }

  private suspend fun connectOnce(): BillingResult =
    suspendCancellableCoroutine { cont ->
      try {
        client.startConnection(
          object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
              if (cont.isActive) cont.resume(result)
            }

            override fun onBillingServiceDisconnected() {
              // enableAutoServiceReconnection() reconnects on the next call; only reflect it in the state.
              _state.update { if (it.availability == BillingAvailability.READY) it.copy(availability = BillingAvailability.CONNECTING) else it }
              if (cont.isActive) cont.resume(BillingResult.newBuilder().setResponseCode(BillingResponseCode.SERVICE_DISCONNECTED).build())
            }
          },
        )
      } catch (e: Exception) {
        Log.w(TAG, "startConnection failed", e)
        if (cont.isActive) cont.resume(BillingResult.newBuilder().setResponseCode(BillingResponseCode.ERROR).build())
      }
    }

  /** Returns true when Play answered (even if the product is not configured). */
  private suspend fun queryProduct(): Boolean {
    val params =
      QueryProductDetailsParams.newBuilder()
        .setProductList(
          listOf(QueryProductDetailsParams.Product.newBuilder().setProductId(PremiumProduct.PRODUCT_ID).setProductType(ProductType.SUBS).build()),
        )
        .build()
    val result = client.queryProductDetails(params)
    if (result.billingResult.responseCode != BillingResponseCode.OK) {
      Log.w(TAG, "queryProductDetails: ${result.billingResult.responseCode} ${result.billingResult.debugMessage}")
      return false
    }
    val details = result.productDetailsList?.firstOrNull { it.productId == PremiumProduct.PRODUCT_ID }
    productDetails = details
    _state.update { it.copy(offer = details?.let(::toOffer)) }
    return true
  }

  /** Returns true when the purchases were verified. */
  private suspend fun queryPurchases(): Boolean {
    val params = QueryPurchasesParams.newBuilder().setProductType(ProductType.SUBS).includeSuspendedSubscriptions(true).build()
    val result = client.queryPurchasesAsync(params)
    if (result.billingResult.responseCode != BillingResponseCode.OK) {
      Log.w(TAG, "queryPurchases: ${result.billingResult.responseCode} ${result.billingResult.debugMessage}")
      return false
    }
    applyPurchases(result.purchasesList.filter(::isPremium))
    return true
  }

  private suspend fun applyPurchases(purchases: List<Purchase>) {
    var status = SubscriptionStatus.NONE
    var token: String? = null
    var time = 0L
    for (purchase in purchases) {
      val state = purchase.purchaseState
      when {
        state == Purchase.PurchaseState.PURCHASED && !purchase.isSuspended -> {
          status = SubscriptionStatus.ACTIVE
          token = purchase.purchaseToken
          time = purchase.purchaseTime
          if (!purchase.isAcknowledged) acknowledge(purchase)
        }
        state == Purchase.PurchaseState.PURCHASED && status != SubscriptionStatus.ACTIVE -> status = SubscriptionStatus.SUSPENDED
        state == Purchase.PurchaseState.PENDING && status == SubscriptionStatus.NONE -> status = SubscriptionStatus.PENDING
      }
    }
    _state.update { it.copy(purchasesVerified = true, subscription = status, purchaseToken = token, purchaseTime = time) }
  }

  /** Acknowledges within Play's 3-day window; on failure the next refresh tries again (isAcknowledged stays false). */
  private suspend fun acknowledge(purchase: Purchase) {
    val params = AcknowledgePurchaseParams.newBuilder().setPurchaseToken(purchase.purchaseToken).build()
    repeat(3) { attempt ->
      val result = client.acknowledgePurchase(params)
      if (result.responseCode == BillingResponseCode.OK) return
      Log.w(TAG, "acknowledgePurchase attempt ${attempt + 1}: ${result.responseCode} ${result.debugMessage}")
      delay(1_000L shl attempt)
    }
  }

  private fun isPremium(purchase: Purchase): Boolean = purchase.productsList.any { it.productId == PremiumProduct.PRODUCT_ID }

  private companion object {
    const val TAG = "PlayBilling"
    const val MAX_CONNECT_ATTEMPTS = 5
    const val INITIAL_BACKOFF_MILLIS = 1_000L
    const val MAX_BACKOFF_MILLIS = 30_000L
  }
}

/** Offers of our base plan. Play only returns offers this user is eligible for (the trial: new customers only). */
private fun planOffers(details: ProductDetails): List<ProductDetails.SubscriptionOfferDetails> {
  val all = details.subscriptionOfferDetails.orEmpty()
  return all.filter { it.basePlanId == PremiumProduct.BASE_PLAN_ID }.ifEmpty { all }
}

/** The trial offer when available to this user, else the base plan itself. */
internal fun chooseOffer(details: ProductDetails): ProductDetails.SubscriptionOfferDetails? {
  val offers = planOffers(details)
  return offers.firstOrNull { it.offerId == PremiumProduct.TRIAL_OFFER_ID && trialDays(it) != null }
    ?: offers.firstOrNull { it.offerId == null }
    ?: offers.firstOrNull()
}

private fun trialDays(offer: ProductDetails.SubscriptionOfferDetails): Int? =
  offer.pricingPhases.pricingPhaseList.firstOrNull { it.priceAmountMicros == 0L }?.let { BillingPeriods.days(it.billingPeriod) }

private fun toOffer(details: ProductDetails): ProductOffer? {
  val offers = planOffers(details)
  val base = offers.firstOrNull { it.offerId == null } ?: offers.firstOrNull() ?: return null
  val recurring = base.pricingPhases.pricingPhaseList.lastOrNull { it.priceAmountMicros > 0 } ?: return null
  val trial = offers.firstOrNull { it.offerId == PremiumProduct.TRIAL_OFFER_ID }?.let(::trialDays)
  return ProductOffer(formattedPrice = recurring.formattedPrice, billingPeriod = recurring.billingPeriod, trialDays = trial)
}

/** ISO 8601 billing periods from Play ("P7D", "P1W", "P1M") converted to days. */
object BillingPeriods {
  fun days(iso: String): Int? = runCatching { Period.parse(iso) }.getOrNull()?.let { (it.toTotalMonths() * 30 + it.days).toInt() }?.takeIf { it > 0 }
}
