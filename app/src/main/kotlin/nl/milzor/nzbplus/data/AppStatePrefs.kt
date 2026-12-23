package nl.milzor.nzbplus.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Small bits of app state that are not user settings (kept out of [nl.milzor.nzbplus.core.api.AppSettings]). */
class AppStatePrefs(private val dataStore: DataStore<Preferences>) {

  /** Whether we already pointed the user to the system settings after notifications were denied for good. */
  suspend fun notificationSettingsHintShown(): Boolean = dataStore.data.first()[NOTIFICATION_HINT] ?: false

  suspend fun setNotificationSettingsHintShown() {
    dataStore.edit { it[NOTIFICATION_HINT] = true }
  }

  /** Demo mode for Play reviewers: simulated downloads instead of the real engine. */
  val demoMode: Flow<Boolean> = dataStore.data.map { it[DEMO_MODE] ?: false }

  suspend fun demoModeNow(): Boolean = demoMode.first()

  suspend fun setDemoMode(enabled: Boolean) {
    dataStore.edit { it[DEMO_MODE] = enabled }
  }

  private companion object {
    val NOTIFICATION_HINT = booleanPreferencesKey("notification_settings_hint_shown")
    val DEMO_MODE = booleanPreferencesKey("demo_mode")
  }
}
