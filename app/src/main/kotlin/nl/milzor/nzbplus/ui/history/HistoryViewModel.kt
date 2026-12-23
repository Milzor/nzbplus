package nl.milzor.nzbplus.ui.history

import nl.milzor.nzbplus.core.api.toUserMessage
import nl.milzor.nzbplus.core.api.UserMessage
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import nl.milzor.nzbplus.core.api.DownloadManager
import nl.milzor.nzbplus.core.api.HistoryItem

sealed interface HistoryEvent {
  data class Retried(val name: String) : HistoryEvent

  data class Failed(val error: UserMessage) : HistoryEvent
}

class HistoryViewModel(private val downloadManager: DownloadManager) : ViewModel() {
  val history: StateFlow<List<HistoryItem>> = downloadManager.history

  private val _events = Channel<HistoryEvent>(Channel.BUFFERED)
  val events: Flow<HistoryEvent> = _events.receiveAsFlow()

  fun retry(item: HistoryItem) = run {
    downloadManager.retry(item.id)
    _events.send(HistoryEvent.Retried(item.name))
  }

  /** Retries a job that failed on its archive password, with a new password. */
  fun retryWithPassword(item: HistoryItem, password: String) = run {
    downloadManager.retry(item.id, password)
    _events.send(HistoryEvent.Retried(item.name))
  }

  fun remove(id: String, deleteFiles: Boolean) = run { downloadManager.removeHistory(id, deleteFiles) }

  fun clearAll() = run { downloadManager.clearHistory() }

  private fun run(block: suspend () -> Unit) {
    viewModelScope.launch {
      try {
        block()
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        _events.send(HistoryEvent.Failed(e.toUserMessage()))
      }
    }
  }
}
