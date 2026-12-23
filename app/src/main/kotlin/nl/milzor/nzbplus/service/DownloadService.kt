package nl.milzor.nzbplus.service

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import nl.milzor.nzbplus.app.AppContainer
import nl.milzor.nzbplus.app.AppLanguage
import nl.milzor.nzbplus.app.NzbPlusApplication
import nl.milzor.nzbplus.ui.text.strings

/**
 * Keeps the process alive while the queue has work, shows the ongoing progress notification and
 * holds a partial wake lock plus a high-performance Wi-Fi lock while something is downloading or
 * post-processing. The engine itself runs in [AppContainer.appScope]; this service only observes it.
 *
 * Foreground service type: `specialUse` (see the manifest). `dataSync` is capped at 6 hours per
 * 24 hours on Android 15+, which a long Usenet queue easily exceeds, and user-initiated data
 * transfer jobs do not exist below Android 14. [onTimeout] is still handled in case the type changes.
 */
class DownloadService : Service() {

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private lateinit var container: AppContainer
  private var observeJob: Job? = null
  private var wakeLock: PowerManager.WakeLock? = null
  private var wifiLock: WifiManager.WifiLock? = null
  private var inForeground = false

  override fun onCreate() {
    super.onCreate()
    container = (application as NzbPlusApplication).container
    running.value = true
  }

  override fun attachBaseContext(newBase: Context) {
    super.attachBaseContext(AppLanguage.wrap(newBase))
  }

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    // Every start via startForegroundService must be answered with startForeground quickly.
    if (!goForeground()) {
      stopSelf()
      return START_NOT_STICKY
    }
    when (intent?.action) {
      ACTION_PAUSE -> container.appScope.launch { container.downloadManager.pauseAll() }
      ACTION_RESUME -> container.appScope.launch { container.downloadManager.resumeAll() }
    }
    if (observeJob == null) observeJob = observe()
    return START_STICKY
  }

  private fun goForeground(): Boolean {
    if (inForeground) return true
    val initial = DownloadNotifications.progress(
      this,
      DownloadState.snapshot(container.downloadManager.queue.value, container.downloadManager.status.value, false, strings()),
    )
    return try {
      startInForeground(initial)
      inForeground = true
      true
    } catch (e: Exception) {
      // ForegroundServiceStartNotAllowedException (API 31+) when restarted from the background.
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && e is ForegroundServiceStartNotAllowedException) {
        Log.w(TAG, "Foreground start not allowed; waiting until the app is visible", e)
        false
      } else {
        throw e
      }
    }
  }

  private fun startInForeground(notification: Notification) {
    val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
      ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
    } else {
      0
    }
    ServiceCompat.startForeground(this, DownloadNotifications.PROGRESS_ID, notification, type)
  }

  @OptIn(FlowPreview::class)
  private fun observe(): Job = scope.launch {
    val dm = container.downloadManager
    val waiting = container.wifiOnlyPolicy.waitingForWifi

    // Notification: at most one update per second.
    launch {
      combine(dm.queue, dm.status, waiting) { q, s, w -> DownloadState.snapshot(q, s, w, strings()) }
        .distinctUntilChanged()
        .conflate()
        .collect { snapshot ->
          DownloadNotifications.notifySafely(
            this@DownloadService,
            DownloadNotifications.PROGRESS_ID,
            DownloadNotifications.progress(this@DownloadService, snapshot),
          )
          delay(1000)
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

    // Stop when the queue stays empty for a moment (avoids flapping between two jobs).
    dm.queue
      .map { DownloadState.hasPendingWork(it) }
      .distinctUntilChanged()
      .debounce(IDLE_GRACE_MS)
      .filter { !it }
      .first()
    stopNow()
  }

  private fun acquireLocks() {
    val wl = wakeLock ?: (getSystemService(Context.POWER_SERVICE) as PowerManager)
      .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "NZBPlus:download")
      .apply { setReferenceCounted(false) }
      .also { wakeLock = it }
    wl.acquire(LOCK_TIMEOUT_MS)

    val wifi = wifiLock ?: createWifiLock()?.also { wifiLock = it }
    if (wifi != null && !wifi.isHeld) wifi.acquire()
  }

  @Suppress("DEPRECATION")
  private fun createWifiLock(): WifiManager.WifiLock? {
    val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return null
    return wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "NZBPlus:download").apply { setReferenceCounted(false) }
  }

  private fun releaseLocks() {
    wakeLock?.takeIf { it.isHeld }?.release()
    wifiLock?.takeIf { it.isHeld }?.release()
  }

  private fun stopNow() {
    releaseLocks()
    ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    inForeground = false
    stopSelf()
  }

  /** Only called for time-limited types (dataSync/mediaProcessing on Android 15+). Pause and stop in time. */
  override fun onTimeout(startId: Int, fgsType: Int) {
    Log.w(TAG, "Foreground service timeout (type $fgsType); pausing downloads")
    container.appScope.launch { container.downloadManager.pauseAll() }
    stopNow()
  }

  @Deprecated("Deprecated in Java")
  override fun onTimeout(startId: Int) {
    onTimeout(startId, 0)
  }

  override fun onDestroy() {
    releaseLocks()
    scope.cancel()
    running.value = false
    super.onDestroy()
  }

  companion object {
    private const val TAG = "DownloadService"
    const val ACTION_PAUSE = "nl.milzor.nzbplus.action.PAUSE"
    const val ACTION_RESUME = "nl.milzor.nzbplus.action.RESUME"
    private const val IDLE_GRACE_MS = 3_000L
    private const val LOCK_TIMEOUT_MS = 10 * 60 * 1000L

    private val running = MutableStateFlow(false)

    /** Whether the service currently exists in this process. */
    val isRunning: StateFlow<Boolean> = running.asStateFlow()
  }
}
