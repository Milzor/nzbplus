package nl.milzor.nzbplus.billing

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first

/** Persistence of [StoredEntitlement]; in memory in unit tests. */
interface EntitlementStore {
  suspend fun load(): StoredEntitlement

  /** Atomically applies [transform] and returns the new value. */
  suspend fun update(transform: (StoredEntitlement) -> StoredEntitlement): StoredEntitlement
}

class DataStoreEntitlementStore(private val dataStore: DataStore<Preferences>) : EntitlementStore {

  override suspend fun load(): StoredEntitlement = read(dataStore.data.first())

  override suspend fun update(transform: (StoredEntitlement) -> StoredEntitlement): StoredEntitlement {
    var result = StoredEntitlement()
    dataStore.edit { prefs ->
      result = transform(read(prefs))
      write(prefs, result)
    }
    return result
  }

  private fun read(p: Preferences) =
    StoredEntitlement(
      giftUnlocked = p[GIFT] ?: false,
      cachedTier = p[CACHED_TIER]?.let { runCatching { Tier.valueOf(it) }.getOrNull() } ?: Tier.FREE,
      cachedAt = p[CACHED_AT] ?: 0,
      trialToken = p[TRIAL_TOKEN],
      trialEndsAt = p[TRIAL_ENDS] ?: 0,
      quotaDate = p[QUOTA_DATE],
      quotaCount = p[QUOTA_COUNT] ?: 0,
    )

  private fun write(p: androidx.datastore.preferences.core.MutablePreferences, s: StoredEntitlement) {
    p[GIFT] = s.giftUnlocked
    p[CACHED_TIER] = s.cachedTier.name
    p[CACHED_AT] = s.cachedAt
    if (s.trialToken != null) p[TRIAL_TOKEN] = s.trialToken else p.remove(TRIAL_TOKEN)
    p[TRIAL_ENDS] = s.trialEndsAt
    if (s.quotaDate != null) p[QUOTA_DATE] = s.quotaDate else p.remove(QUOTA_DATE)
    p[QUOTA_COUNT] = s.quotaCount
  }

  private companion object {
    val GIFT = booleanPreferencesKey("gift_unlocked")
    val CACHED_TIER = stringPreferencesKey("cached_tier")
    val CACHED_AT = longPreferencesKey("cached_at")
    val TRIAL_TOKEN = stringPreferencesKey("trial_token")
    val TRIAL_ENDS = longPreferencesKey("trial_ends_at")
    val QUOTA_DATE = stringPreferencesKey("quota_date")
    val QUOTA_COUNT = intPreferencesKey("quota_count")
  }
}

class InMemoryEntitlementStore(initial: StoredEntitlement = StoredEntitlement()) : EntitlementStore {
  @Volatile var value: StoredEntitlement = initial
    private set

  override suspend fun load(): StoredEntitlement = value

  @Synchronized
  private fun apply(transform: (StoredEntitlement) -> StoredEntitlement): StoredEntitlement = transform(value).also { value = it }

  override suspend fun update(transform: (StoredEntitlement) -> StoredEntitlement): StoredEntitlement = apply(transform)
}
