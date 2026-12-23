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
  private val settings: SettingsRepository,
  /** Where "add it again?" questions go; shared with open/share intents so one dialog shows them all. */
  val duplicates: DuplicatePrompts = DuplicatePrompts(),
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

  /**
   * Adds the picked files. Each file is checked for duplicates first (when that setting is on); the
   * others are added right away, the duplicates only after the user confirms in [duplicates].
   */
  fun addPending(options: AddNzbOptions, reader: NzbReader) {
    val files = _pending.value
    if (files.isEmpty()) return
    _pending.value = emptyList()
    viewModelScope.launch {
      val result = AddResult()
      val held = mutableListOf<Pair<DuplicateNzb, ByteArray>>()
      for (file in files) {
        val name = if (files.size == 1 && options.name.isNotBlank()) options.name.trim() else nameFromFile(file.displayName)
        val bytes = try {
          reader.read(file.uri)
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          _events.send(QueueEvent.AddFailed(name, e.toUserMessage()))
          continue
        }
        val match = downloadManager.duplicateIfEnabled(settings, bytes, name)
        if (match != null) held += DuplicateNzb(name, match) to bytes else add(name, bytes, options, result)
      }
      if (held.isNotEmpty()) {
        result.report()
        val again = AddResult()
        if (duplicates.ask(held.map { it.first })) {
          for ((dupe, bytes) in held) add(dupe.name, bytes, options, again)
        }
        again.report()
      } else {
        result.report()
      }
    }
  }

  private inner class AddResult {
    var added = 0
    var refused = 0

    suspend fun report() {
      if (added > 0) _events.send(QueueEvent.Added(added))
      if (refused > 0) _events.send(QueueEvent.LimitReached(refused))
    }
  }

  private suspend fun add(name: String, bytes: ByteArray, options: AddNzbOptions, result: AddResult) {
    try {
      downloadManager.addNzb(
        name = name,
        nzb = bytes,
        category = options.category,
        priority = options.priority,
        password = options.password.ifBlank { null },
      )
      result.added++
    } catch (e: CancellationException) {
      throw e
    } catch (e: FreeLimitReachedException) {
      result.refused++
    } catch (e: Exception) {
      _events.send(QueueEvent.AddFailed(name, e.toUserMessage()))
    }
  }

  companion object {
    /** "My.Movie.2024.nzb" -> "My.Movie.2024" */
    fun nameFromFile(displayName: String): String = displayName.trim().removeSuffix(".nzb").removeSuffix(".NZB").ifBlank { "NZB" }
  }
}
