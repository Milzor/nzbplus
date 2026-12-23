package nl.milzor.nzbplus.billing

/** How many nzbs the free tier may add per calendar day (local time). */
const val FREE_NZBS_PER_DAY = 1

/** Play Console identifiers of the one subscription NZB+ sells. */
object PremiumProduct {
  const val PRODUCT_ID = "nzbplus_premium"
  const val BASE_PLAN_ID = "monthly"
  const val TRIAL_OFFER_ID = "trial-7d"
  const val PACKAGE_NAME = "nl.milzor.nzbplus"
  const val MANAGE_URL = "https://play.google.com/store/account/subscriptions?sku=$PRODUCT_ID&package=$PACKAGE_NAME"
}

enum class Tier {
  FREE,
  TRIAL,
  SUBSCRIBED,
  GIFT;

  val isPremium: Boolean get() = this != FREE
}

/** What the user may do right now, and why. */
data class Entitlement(
  val tier: Tier = Tier.FREE,
  /** Free nzbs left today; only meaningful for [Tier.FREE]. */
  val freeRemainingToday: Int = FREE_NZBS_PER_DAY,
  val freePerDay: Int = FREE_NZBS_PER_DAY,
  /** A Play purchase is waiting for payment (e.g. cash at a shop); not entitled yet. */
  val pendingPurchase: Boolean = false,
  /** The subscription is on hold or paused (payment declined); not entitled until fixed in Play. */
  val suspended: Boolean = false,
  /** Also unlocked with a gift code (shown next to an active subscription). */
  val giftUnlocked: Boolean = false,
) {
  val isPremium: Boolean get() = tier.isPremium
  val canAddNzb: Boolean get() = isPremium || freeRemainingToday > 0
}

/** Thrown by the gated [nl.milzor.nzbplus.core.api.DownloadManager.addNzb] when today's free nzbs are used up. */
class FreeLimitReachedException : Exception("Daily free limit reached")
