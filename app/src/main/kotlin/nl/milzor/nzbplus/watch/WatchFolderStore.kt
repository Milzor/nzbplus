package nl.milzor.nzbplus.watch

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json

private val Context.watchDataStore: DataStore<Preferences> by preferencesDataStore(name = "watchfolder")

/** Small persisted state of the watched folder: files we could not move away, and the last status. */
class WatchFolderStore(context: Context) {

  private val dataStore = context.applicationContext.watchDataStore

  private suspend fun prefs(): Preferences =
    dataStore.data.catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }.first()

  suspend fun remembered(): Set<String> = prefs()[REMEMBERED].orEmpty()

  suspend fun setRemembered(keys: Set<String>) {
    val capped = keys.toList().takeLast(WatchFolderRules.MAX_REMEMBERED).toSet()
    dataStore.edit { it[REMEMBERED] = capped }
  }

  suspend fun lastStatus(): WatchStatus =
    prefs()[STATUS]?.let { runCatching { json.decodeFromString(WatchStatus.serializer(), it) }.getOrNull() }
      ?: WatchStatus()

  suspend fun setLastStatus(status: WatchStatus) {
    dataStore.edit { it[STATUS] = json.encodeToString(WatchStatus.serializer(), status.copy(running = false)) }
  }

  private companion object {
    val REMEMBERED = stringSetPreferencesKey("remembered")
    val STATUS = stringPreferencesKey("last_status")
    val json = Json { ignoreUnknownKeys = true }
  }
}
