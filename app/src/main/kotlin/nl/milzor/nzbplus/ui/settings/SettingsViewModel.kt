package nl.milzor.nzbplus.ui.settings

import nl.milzor.nzbplus.core.api.toUserMessage
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import nl.milzor.nzbplus.core.api.AppSettings
import nl.milzor.nzbplus.core.api.Category
import nl.milzor.nzbplus.core.api.ServerConfig
import nl.milzor.nzbplus.core.api.ServerTestResult
import nl.milzor.nzbplus.core.api.ServerTester
import nl.milzor.nzbplus.core.api.SettingsRepository

sealed interface ServerTestState {
  data object Idle : ServerTestState

  data object Running : ServerTestState

  data class Done(val result: ServerTestResult) : ServerTestState
}

class SettingsViewModel(
  private val repository: SettingsRepository,
  private val tester: ServerTester,
) : ViewModel() {
  /** Null until the first value is loaded, so the screen doesn't flash defaults. */
  val settings: StateFlow<AppSettings?> =
    repository.settings.map<AppSettings, AppSettings?> { it }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

  private val _serverTest = MutableStateFlow<ServerTestState>(ServerTestState.Idle)
  val serverTest: StateFlow<ServerTestState> = _serverTest.asStateFlow()
  private var testJob: Job? = null

  fun saveServer(server: ServerConfig) = update { s ->
    val withId = if (server.id.isBlank()) server.copy(id = UUID.randomUUID().toString()) else server
    val exists = s.servers.any { it.id == withId.id }
    s.copy(servers = if (exists) s.servers.map { if (it.id == withId.id) withId else it } else s.servers + withId)
  }

  fun removeServer(id: String) = update { s -> s.copy(servers = s.servers.filterNot { it.id == id }) }

  fun setServerEnabled(id: String, enabled: Boolean) = update { s ->
    s.copy(servers = s.servers.map { if (it.id == id) it.copy(enabled = enabled) else it })
  }

  fun addCategory(name: String, folder: String) = update { s ->
    val clean = name.trim()
    if (clean.isEmpty() || s.categories.any { it.name.equals(clean, ignoreCase = true) }) s
    else s.copy(categories = s.categories + Category(clean, folder.trim()))
  }

  fun removeCategory(name: String) = update { s -> s.copy(categories = s.categories.filterNot { it.name == name }) }

  fun setCompleteFolder(uri: String) = update { it.copy(completeFolderUri = uri) }

  fun setWatchFolder(uri: String) = update { it.copy(watchFolderUri = uri) }

  fun setWatchInterval(seconds: Int) = update { it.copy(watchFolderIntervalSeconds = seconds) }

  fun setDeleteArchives(value: Boolean) = update { it.copy(deleteArchivesAfterExtract = value) }

  fun setDeletePar2(value: Boolean) = update { it.copy(deletePar2AfterRepair = value) }

  fun setWifiOnly(value: Boolean) = update { it.copy(downloadOnlyOnWifi = value) }

  fun setWarnDuplicates(value: Boolean) = update { it.copy(warnDuplicates = value) }

  fun setWatchSkipDuplicates(value: Boolean) = update { it.copy(watchSkipDuplicates = value) }

  fun setMaxRetries(value: Int) = update { it.copy(maxRetries = value.coerceIn(0, MaxRetries)) }

  fun testServer(server: ServerConfig) {
    testJob?.cancel()
    _serverTest.value = ServerTestState.Running
    testJob =
      viewModelScope.launch {
        _serverTest.value =
          try {
            ServerTestState.Done(tester.test(server))
          } catch (e: CancellationException) {
            throw e
          } catch (e: Exception) {
            ServerTestState.Done(ServerTestResult(false, e.toUserMessage()))
          }
      }
  }

  fun resetServerTest() {
    testJob?.cancel()
    _serverTest.value = ServerTestState.Idle
  }

  private fun update(transform: (AppSettings) -> AppSettings) {
    viewModelScope.launch { repository.update(transform) }
  }

  companion object {
    const val MaxRetries = 10
  }
}
