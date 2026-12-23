package nl.milzor.nzbplus.ui.queue

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import nl.milzor.nzbplus.core.api.DownloadManager
import nl.milzor.nzbplus.core.api.DuplicateMatch
import nl.milzor.nzbplus.core.api.SettingsRepository

/** An nzb the user is adding ([name]) that matches an earlier job. */
data class DuplicateNzb(val name: String, val match: DuplicateMatch)

/** A pending "add it again?" question; answer it with [DuplicatePrompts.answer]. */
class DuplicateQuestion internal constructor(val items: List<DuplicateNzb>) {
  internal val answer = CompletableDeferred<Boolean>()
}

/**
 * Asks the user whether duplicates should be added anyway. Shared by the document picker and
 * open/share intents: the caller suspends in [ask] while the UI (NzbPlusApp) shows [question].
 * One question at a time; later callers wait their turn.
 */
class DuplicatePrompts {
  private val turn = Mutex()
  private val _question = MutableStateFlow<DuplicateQuestion?>(null)
  val question: StateFlow<DuplicateQuestion?> = _question.asStateFlow()

  /** Shows [items] and returns true when the user chose "Add anyway". True right away for an empty list. */
  suspend fun ask(items: List<DuplicateNzb>): Boolean {
    if (items.isEmpty()) return true
    return turn.withLock {
      val question = DuplicateQuestion(items)
      _question.value = question
      try {
        question.answer.await()
      } finally {
        _question.compareAndSet(question, null)
      }
    }
  }

  fun answer(question: DuplicateQuestion, addAnyway: Boolean) {
    question.answer.complete(addAnyway)
    _question.compareAndSet(question, null)
  }
}

/**
 * The earlier job [nzb] duplicates, or null when there is none or "Warn about duplicates" is off.
 * A failing lookup never blocks adding: it counts as "no duplicate".
 */
suspend fun DownloadManager.duplicateIfEnabled(settings: SettingsRepository, nzb: ByteArray, name: String): DuplicateMatch? {
  if (!settings.current().warnDuplicates) return null
  return try {
    findDuplicate(nzb, name)
  } catch (e: CancellationException) {
    throw e
  } catch (_: Exception) {
    null
  }
}
