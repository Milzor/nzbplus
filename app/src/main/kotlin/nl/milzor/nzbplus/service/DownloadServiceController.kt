package nl.milzor.nzbplus.service

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.milzor.nzbplus.core.api.DownloadManager
import nl.milzor.nzbplus.core.api.HistoryItem
import nl.milzor.nzbplus.core.api.JobStatus

/**
 * Starts the background transfer ([BackgroundTransfer]: a user-initiated data transfer job on
 * Android 14+, a dataSync foreground service before that) when the queue needs it, and posts a
 * notification per finished job.
 *
 * The transfer is only started while the app is visible, i.e. right after the user added or
 * resumed something. Work added in the background (the watched folder) tries [startNow], which
 * Android usually refuses; then the user gets a notification and it starts when they open the app.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DownloadServiceController(
  private val context: Context,
  /** The real engine; only its work starts a background transfer. */
  private val engine: () -> DownloadManager,
  /** What the UI shows (engine or demo); finished jobs of it get a notification. */
  private val downloadManager: () -> DownloadManager,
  /** While demo mode is on nothing real runs, so no transfer is started (the engine is not even created). */
  private val demoMode: StateFlow<Boolean>,
  private val scope: CoroutineScope,
  private val waitingForWifi: () -> StateFlow<Boolean>,
) {
  private var started = false

  fun start(appVisible: StateFlow<Boolean>) {
    if (started) return
    started = true
    val since = System.currentTimeMillis()

    scope.launch {
      demoMode
        .flatMapLatest { demo ->
          if (demo) {
            flowOf(false)
          } else {
            val dm = engine()
            combine(dm.queue, dm.status, waitingForWifi()) { q, s, w -> DownloadState.keepRunning(q, s, w) }
          }
        }
        .distinctUntilChanged()
        .combine(appVisible) { needed, visible -> needed to visible }
        .combine(BackgroundTransfer.isRunning) { (needed, visible), running -> shouldStart(needed, visible, running) }
        .distinctUntilChanged()
        .collect { if (it) startTransfer() }
    }

    scope.launch {
      val dm = downloadManager()
      val seen = HashSet<String>()
      dm.history.collect { items ->
        for (item in finishedSince(items, seen, since)) DownloadNotifications.notifyResult(context, item)
      }
    }
  }

  /**
   * Starts the transfer now, also from the background. Returns false when Android refuses (no
   * visible activity on Android 12+); true when it runs or was started.
   */
  fun startNow(): Boolean = BackgroundTransfer.start(context, engine().status.value.remainingBytes)

  private suspend fun startTransfer() = withContext(Dispatchers.Main) {
    // Refused only in a race with the app going to the background; retried on the next visibility change.
    BackgroundTransfer.start(context, engine().status.value.remainingBytes)
  }

  internal companion object {
    fun shouldStart(needed: Boolean, visible: Boolean, running: Boolean): Boolean = needed && visible && !running

    /** History entries that finished after [since] and were not notified before; marks them in [seen]. */
    fun finishedSince(items: List<HistoryItem>, seen: MutableSet<String>, since: Long): List<HistoryItem> =
      items.filter { item ->
        (item.status == JobStatus.COMPLETED || item.status == JobStatus.FAILED) &&
          item.completedAt >= since &&
          seen.add(item.id)
      }
  }
}
