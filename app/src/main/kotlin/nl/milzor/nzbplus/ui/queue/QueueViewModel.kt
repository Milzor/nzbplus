package nl.milzor.nzbplus.ui.queue

import nl.milzor.nzbplus.core.api.toUserMessage
import nl.milzor.nzbplus.core.api.UserMessage
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import nl.milzor.nzbplus.billing.FreeLimitReachedException
import nl.milzor.nzbplus.core.api.Category
import nl.milzor.nzbplus.core.api.DownloadManager
import nl.milzor.nzbplus.core.api.Priority
import nl.milzor.nzbplus.core.api.QueueItem
import nl.milzor.nzbplus.core.api.SettingsRepository

sealed interface QueueAction {
  data class Pause(val id: String) : QueueAction

  data class Resume(val id: String) : QueueAction

  data class SetPriority(val id: String, val priority: Priority) : QueueAction

  data class Move(val id: String, val toIndex: Int) : QueueAction

  data class Delete(val id: String, val deleteFiles: Boolean) : QueueAction

  /** Sets the archive password; null or empty removes it. */
  data class SetPassword(val id: String, val password: String?) : QueueAction
}

/** An .nzb picked with the document picker, waiting for the add dialog. */
data class PendingNzb(val uri: String, val displayName: String)

data class AddNzbOptions(
  /** Only used when a single file is added; otherwise each file keeps its own name. */
  val name: String,
  val category: String,
  val priority: Priority,
  val password: String,
)

/** Reads the bytes behind a content URI; implemented with the ContentResolver in the UI layer. */
fun interface NzbReader {
  suspend fun read(uri: String): ByteArray
}

sealed interface QueueEvent {
  data class Added(val count: Int) : QueueEvent

  data class AddFailed(val name: String, val error: UserMessage) : QueueEvent

  data class ActionFailed(val error: UserMessage) : QueueEvent

  /** The free daily limit refused [count] files; the UI shows the paywall. */
  data class LimitReached(val count: Int) : QueueEvent
}

class QueueViewModel(
  private val downloadManager: DownloadManager,
  settings: SettingsRepository,
) : ViewModel() {
  val queue: StateFlow<List<QueueItem>> = downloadManager.queue

  val categories: StateFlow<List<Category>> =
    settings.settings.map { it.categories }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

  private val _pending = MutableStateFlow<List<PendingNzb>>(emptyList())
  val pending: StateFlow<List<PendingNzb>> = _pending.asStateFlow()

  private val _events = Channel<QueueEvent>(Channel.BUFFERED)
  val events: Flow<QueueEvent> = _events.receiveAsFlow()

  fun onAction(action: QueueAction) {
    viewModelScope.launch {
      try {
        when (action) {
          is QueueAction.Pause -> downloadManager.pause(action.id)
          is QueueAction.Resume -> downloadManager.resume(action.id)
          is QueueAction.SetPriority -> downloadManager.setPriority(action.id, action.priority)
          is QueueAction.Move -> downloadManager.move(action.id, action.toIndex)
          is QueueAction.Delete -> downloadManager.remove(action.id, action.deleteFiles)
          is QueueAction.SetPassword -> downloadManager.setPassword(action.id, action.password?.ifEmpty { null })
        }
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        _events.send(QueueEvent.ActionFailed(e.toUserMessage()))
      }
    }
  }

  fun setPending(files: List<PendingNzb>) {
    _pending.value = files
  }

  fun cancelPending() {
    _pending.value = emptyList()
  }

  fun addPending(options: AddNzbOptions, reader: NzbReader) {
    val files = _pending.value
    if (files.isEmpty()) return
    _pending.value = emptyList()
    viewModelScope.launch {
      var added = 0
      var refused = 0
      for (file in files) {
        val name = if (files.size == 1 && options.name.isNotBlank()) options.name.trim() else nameFromFile(file.displayName)
        try {
          val bytes = reader.read(file.uri)
          downloadManager.addNzb(
            name = name,
            nzb = bytes,
            category = options.category,
            priority = options.priority,
            password = options.password.ifBlank { null },
          )
          added++
        } catch (e: CancellationException) {
          throw e
        } catch (e: FreeLimitReachedException) {
          refused++
        } catch (e: Exception) {
          _events.send(QueueEvent.AddFailed(name, e.toUserMessage()))
        }
      }
      if (added > 0) _events.send(QueueEvent.Added(added))
      if (refused > 0) _events.send(QueueEvent.LimitReached(refused))
    }
  }

  companion object {
    /** "My.Movie.2024.nzb" -> "My.Movie.2024" */
    fun nameFromFile(displayName: String): String = displayName.trim().removeSuffix(".nzb").removeSuffix(".NZB").ifBlank { "NZB" }
  }
}
