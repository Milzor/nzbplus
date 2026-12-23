package nl.milzor.nzbplus.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import nl.milzor.nzbplus.core.api.AppSettings
import nl.milzor.nzbplus.core.api.SettingsRepository

/**
 * Stores [AppSettings] as one JSON string in a Preferences DataStore. Unknown fields are ignored
 * and missing ones get their defaults, so the settings model can grow without migrations.
 */
class DataStoreSettingsRepository(private val dataStore: DataStore<Preferences>) : SettingsRepository {

  override val settings: Flow<AppSettings> = dataStore.data
    .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
    .map { prefs -> decode(prefs[KEY]) }
    .distinctUntilChanged()

  override suspend fun current(): AppSettings = settings.first()

  override suspend fun update(transform: (AppSettings) -> AppSettings) {
    dataStore.edit { prefs ->
      val updated = transform(decode(prefs[KEY]))
      prefs[KEY] = json.encodeToString(AppSettings.serializer(), updated)
    }
  }

  companion object {
    internal val KEY = stringPreferencesKey("app_settings_json")

    internal val json = Json {
      ignoreUnknownKeys = true
      encodeDefaults = true
      coerceInputValues = true
    }

    internal fun decode(raw: String?): AppSettings {
      if (raw.isNullOrBlank()) return AppSettings()
      return try {
        json.decodeFromString(AppSettings.serializer(), raw)
      } catch (_: SerializationException) {
        AppSettings()
      } catch (_: IllegalArgumentException) {
        AppSettings()
      }
    }
  }
}
