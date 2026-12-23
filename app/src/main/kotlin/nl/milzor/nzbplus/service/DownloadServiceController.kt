package nl.milzor.nzbplus.service

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.milzor.nzbplus.core.api.DownloadManager
import nl.milzor.nzbplus.core.api.HistoryItem
import nl.milzor.nzbplus.core.api.JobStatus

/**
 * Starts [DownloadService] when the queue gets work, and posts a notification per finished job.
 *
 * Android 12+ forbids starting a foreground service from the background, so the service is only
 * started while the app is visible. Work added while the app is in the background (the watched
 * folder) tries [startNow], which succeeds when NZB+ is exempt from battery optimisation; otherwise
 * it is picked up as soon as the user opens the app again.
 */
class DownloadServiceController(
  private val context: Context,
  private val downloadManager: () -> DownloadManager,
  private val scope: CoroutineScope,
) {
  private var started = false

  fun start(appVisible: StateFlow<Boolean>) {
    if (started) return
    started = true
    val since = System.currentTimeMillis()

    scope.launch {
      val dm = downloadManager()
      combine(
        dm.queue.map { DownloadState.hasPendingWork(it) }.distinctUntilChanged(),
        appVisible,
        DownloadService.isRunning,
      ) { hasWork, visible, running -> shouldStart(hasWork, visible, running) }
        .distinctUntilChanged()
        .collect { if (it) startService() }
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
   * Starts the service now, also from the background. Returns false when Android refuses
   * (ForegroundServiceStartNotAllowedException on Android 12+); true when it runs or was started.
   */
  fun startNow(): Boolean {
    if (DownloadService.isRunning.value) return true
    return try {
      ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
      true
    } catch (e: IllegalStateException) {
      Log.i("DownloadServiceCtl", "Background start of the download service not allowed: ${e.message}")
      false
    }
  }

  private suspend fun startService() = withContext(Dispatchers.Main) {
    try {
      ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
    } catch (e: IllegalStateException) {
      // ForegroundServiceStartNotAllowedException extends IllegalStateException. Retried on next visibility change.
      Log.w("DownloadServiceCtl", "Could not start download service", e)
    }
  }

  internal companion object {
    fun shouldStart(hasWork: Boolean, visible: Boolean, running: Boolean): Boolean = hasWork && visible && !running

    /** History entries that finished after [since] and were not notified before; marks them in [seen]. */
    fun finishedSince(items: List<HistoryItem>, seen: MutableSet<String>, since: Long): List<HistoryItem> =
      items.filter { item ->
        (item.status == JobStatus.COMPLETED || item.status == JobStatus.FAILED) &&
          item.completedAt >= since &&
          seen.add(item.id)
      }
  }
}
