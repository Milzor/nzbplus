package nl.milzor.nzbplus.billing

import java.time.LocalDate

/** What is persisted between starts (DataStore). */
data class StoredEntitlement(
  /** Unlocked with a valid gift code; permanent. */
  val giftUnlocked: Boolean = false,
  /** Play tier at the last successful purchases query: FREE, TRIAL or SUBSCRIBED. */
  val cachedTier: Tier = Tier.FREE,
  /** When [cachedTier] was last confirmed by Play (epoch millis); 0 = never. */
  val cachedAt: Long = 0,
  /** Purchase token of a subscription that started with the free trial in this install, and when that trial ends. */
  val trialToken: String? = null,
  val trialEndsAt: Long = 0,
  /** Local date (ISO, yyyy-MM-dd) of [quotaCount]; another date means nothing was used today. */
  val quotaDate: String? = null,
  val quotaCount: Int = 0,
)

/** The free daily counter. Pure: the date comes from the caller, so a fake clock can move it past midnight. */
object DailyQuota {
  fun remaining(stored: StoredEntitlement, today: LocalDate, limit: Int = FREE_NZBS_PER_DAY): Int =
    if (stored.quotaDate == today.toString()) (limit - stored.quotaCount).coerceAtLeast(0) else limit

  fun consume(stored: StoredEntitlement, today: LocalDate): StoredEntitlement {
    val key = today.toString()
    return if (stored.quotaDate == key) stored.copy(quotaCount = stored.quotaCount + 1) else stored.copy(quotaDate = key, quotaCount = 1)
  }
}

/**
 * Combines Play Billing, the gift flag, the offline cache and the daily counter into one [Entitlement].
 *
 * Verification is client-side only: the app trusts `queryPurchasesAsync()`. A server with Real-time
 * developer notifications (RTDN) and the Play Developer API can be added later for stronger checks;
 * it would replace [BillingSnapshot.purchasesVerified] as the source of truth.
 */
object EntitlementResolver {
  /** How long a premium tier confirmed by Play is trusted while Play can't be reached (offline, no Play Store). */
  const val CACHE_TTL_MILLIS = 14L * 24 * 60 * 60 * 1000

  /** Play tier from a verified snapshot: FREE, TRIAL or SUBSCRIBED. Pending, suspended and none are FREE. */
  fun playTier(billing: BillingSnapshot, stored: StoredEntitlement, nowMillis: Long): Tier =
    if (billing.subscription != SubscriptionStatus.ACTIVE) {
      Tier.FREE
    } else if (billing.purchaseToken != null && billing.purchaseToken == stored.trialToken && nowMillis < stored.trialEndsAt) {
      Tier.TRIAL
    } else {
      Tier.SUBSCRIBED
    }

  fun resolve(
    billing: BillingSnapshot,
    stored: StoredEntitlement,
    nowMillis: Long,
    today: LocalDate,
    freePerDay: Int = FREE_NZBS_PER_DAY,
  ): Entitlement {
    val play: Tier =
      when {
        billing.purchasesVerified -> playTier(billing, stored, nowMillis)
        stored.cachedTier.isPremium && nowMillis - stored.cachedAt in 0..CACHE_TTL_MILLIS ->
          if (stored.cachedTier == Tier.TRIAL && nowMillis >= stored.trialEndsAt) Tier.SUBSCRIBED else stored.cachedTier
        else -> Tier.FREE
      }
    val tier = if (play.isPremium) play else if (stored.giftUnlocked) Tier.GIFT else Tier.FREE
    val verified = billing.purchasesVerified
    return Entitlement(
      tier = tier,
      freeRemainingToday = DailyQuota.remaining(stored, today, freePerDay),
      freePerDay = freePerDay,
      pendingPurchase = verified && billing.subscription == SubscriptionStatus.PENDING,
      suspended = verified && billing.subscription == SubscriptionStatus.SUSPENDED,
      giftUnlocked = stored.giftUnlocked,
    )
  }
}
