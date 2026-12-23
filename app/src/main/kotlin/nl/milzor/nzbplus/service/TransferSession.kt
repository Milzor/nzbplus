package nl.milzor.nzbplus.service

import android.app.Notification
import android.content.Context
import android.net.wifi.WifiManager
import android.os.PowerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import nl.milzor.nzbplus.app.AppContainer
import nl.milzor.nzbplus.ui.text.strings

/**
 * What the UIDT job and the dataSync service have in common: while the queue needs a transfer it
 * updates the progress notification, reports bytes, holds a wake lock plus a high-performance
 * Wi-Fi lock, and calls [onIdle] once nothing needs to run any more (empty, or paused by the user).
 */
internal class TransferSession(
  private val context: Context,
  private val container: AppContainer,
  private val onNotification: (Notification) -> Unit,
  private val onBytes: (transferred: Long, total: Long) -> Unit = { _, _ -> },
  private val onIdle: () -> Unit,
) {
  private var wakeLock: PowerManager.WakeLock? = null
  private var wifiLock: WifiManager.WifiLock? = null

  fun initialNotification(): Notification {
    val dm = container.engineManager
    return DownloadNotifications.progress(
      context,
      DownloadState.snapshot(dm.queue.value, dm.status.value, container.wifiOnlyPolicy.waitingForWifi.value, context.strings()),
    )
  }

  @OptIn(FlowPreview::class)
  fun launchIn(scope: CoroutineScope): Job = scope.launch {
    val dm = container.engineManager
    val waiting = container.wifiOnlyPolicy.waitingForWifi
    val strings = context.strings()
    DownloadNotifications.cancelNotice(context)

    // Notification: at most one update per second.
    launch {
      combine(dm.queue, dm.status, waiting) { q, s, w -> DownloadState.snapshot(q, s, w, strings) }
        .distinctUntilChanged()
        .conflate()
        .collect { snapshot ->
          onNotification(DownloadNotifications.progress(context, snapshot))
          delay(1000)
        }
    }

    // Bytes for JobScheduler (UIDT), every few seconds.
    launch {
      while (true) {
        val (done, total) = DownloadState.bytes(dm.queue.value)
        onBytes(done, total)
        delay(5_000)
      }
    }

    // Locks follow actual activity; refreshed every 30 s so the timeout never runs out while busy.
    launch {
      combine(dm.queue, dm.status) { q, s -> DownloadState.isBusy(q, s) }
        .distinctUntilChanged()
        .collect { busy -> if (busy) acquireLocks() else releaseLocks() }
    }
    launch {
      while (true) {
        delay(30_000)
        if (DownloadState.isBusy(dm.queue.value, dm.status.value)) acquireLocks()
      }
    }

    // End when nothing needs to transfer for a moment (avoids flapping between two jobs).
    combine(dm.queue, dm.status, waiting) { q, s, w -> DownloadState.keepRunning(q, s, w) }
      .distinctUntilChanged()
      .debounce(IDLE_GRACE_MS)
      .filter { !it }
      .first()
    releaseLocks()
    if (DownloadState.hasPendingWork(dm.queue.value)) DownloadNotifications.notifyPaused(context)
    onIdle()
  }

  private fun acquireLocks() {
    val wl = wakeLock ?: (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
      .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "NZBPlus:download")
      .apply { setReferenceCounted(false) }
      .also { wakeLock = it }
    wl.acquire(LOCK_TIMEOUT_MS)

    val wifi = wifiLock ?: createWifiLock()?.also { wifiLock = it }
    if (wifi != null && !wifi.isHeld) wifi.acquire()
  }

  @Suppress("DEPRECATION")
  private fun createWifiLock(): WifiManager.WifiLock? {
    val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return null
    return wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "NZBPlus:download").apply { setReferenceCounted(false) }
  }

  fun releaseLocks() {
    wakeLock?.takeIf { it.isHeld }?.release()
    wifiLock?.takeIf { it.isHeld }?.release()
  }

  /** Android stopped us early (time limit, task manager, quota): pause so nothing runs unseen, and say so. */
  fun pauseAfterStop() {
    releaseLocks()
    val dm = container.engineManager
    if (!DownloadState.hasPendingWork(dm.queue.value)) return
    container.appScope.launch { dm.pauseAll() }
    DownloadNotifications.notifyStopped(context)
  }

  private companion object {
    const val IDLE_GRACE_MS = 5_000L
    const val LOCK_TIMEOUT_MS = 10 * 60 * 1000L
  }
}
