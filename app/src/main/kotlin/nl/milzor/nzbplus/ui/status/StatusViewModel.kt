package nl.milzor.nzbplus.ui.status

import nl.milzor.nzbplus.core.api.UserMessage
import nl.milzor.nzbplus.core.api.toUserMessage
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import nl.milzor.nzbplus.core.api.DownloadManager
import nl.milzor.nzbplus.core.api.GlobalStatus
import nl.milzor.nzbplus.core.api.SettingsRepository

class StatusViewModel(
  private val downloadManager: DownloadManager,
  private val settings: SettingsRepository,
) : ViewModel() {
  val status: StateFlow<GlobalStatus> = downloadManager.status

  val queueSize: StateFlow<Int> =
    downloadManager.queue
      .map { it.size }
      .distinctUntilChanged()
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), downloadManager.queue.value.size)

  private val _actionError = MutableStateFlow<UserMessage?>(null)

  /** Error from a button in the header (pause, speed limit), shown in the banner until dismissed. */
  val actionError: StateFlow<UserMessage?> = _actionError.asStateFlow()

  fun pauseAll() = run { downloadManager.pauseAll() }

  fun resumeAll() = run { downloadManager.resumeAll() }

  fun setSpeedLimit(bytesPerSecond: Long) = run {
    downloadManager.setSpeedLimit(bytesPerSecond)
    settings.update { it.copy(speedLimit = bytesPerSecond) }
  }

  fun dismissError() {
    _actionError.value = null
  }

  private fun run(block: suspend () -> Unit) {
    viewModelScope.launch {
      try {
        block()
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        _actionError.value = e.toUserMessage()
      }
    }
  }
}
