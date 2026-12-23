package nl.milzor.nzbplus.service

import android.content.Context
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import nl.milzor.nzbplus.app.AppLanguage
import nl.milzor.nzbplus.app.NzbPlusApplication

/**
 * `dataSync` foreground service for Android 10–13, and the fallback on Android 14+ when a
 * user-initiated data transfer job cannot be scheduled (see [BackgroundTransfer]). Started only
 * from a user action (adding or resuming downloads while the app is visible, or a notification
 * action). The engine itself runs in the app scope; this service only keeps the process alive.
 *
 * On Android 15+ `dataSync` is limited to 6 hours per 24 hours; [onTimeout] pauses the queue,
 * tells the user and stops the service in time.
 */
class DownloadService : Service() {

  /** Notifications in the in-app language below Android 13 (see [AppLanguage]). */
  override fun attachBaseContext(newBase: Context) {
    super.attachBaseContext(AppLanguage.wrap(newBase))
  }

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private lateinit var session: TransferSession
  private var sessionJob: Job? = null
  private var inForeground = false

  override fun onCreate() {
    super.onCreate()
    val container = (application as NzbPlusApplication).container
    session = TransferSession(
      context = this,
      container = container,
      onNotification = { DownloadNotifications.notifySafely(this, DownloadNotifications.PROGRESS_ID, it) },
      onIdle = ::stopNow,
    )
    BackgroundTransfer.running.value = true
  }

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    // Every start via startForegroundService must be answered with startForeground quickly.
    if (!goForeground()) {
      stopSelf()
      return START_NOT_STICKY
    }
    if (sessionJob == null) sessionJob = session.launchIn(scope)
    // Not sticky: a restart by the system would come from the background, without a user action.
    return START_NOT_STICKY
  }

  private fun goForeground(): Boolean {
    if (inForeground) return true
    return try {
      ServiceCompat.startForeground(
        this,
        DownloadNotifications.PROGRESS_ID,
        session.initialNotification(),
        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
      )
      inForeground = true
      true
    } catch (e: Exception) {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && e is ForegroundServiceStartNotAllowedException) {
        Log.w(TAG, "Foreground start not allowed; waiting until the app is visible", e)
        false
      } else {
        throw e
      }
    }
  }

  private fun stopNow() {
    session.releaseLocks()
    ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    inForeground = false
    stopSelf()
  }

  /** dataSync on Android 15+: the 6-hour budget is used up. Pause, tell the user and stop within seconds. */
  override fun onTimeout(startId: Int, fgsType: Int) {
    Log.w(TAG, "Foreground service timeout (type $fgsType); pausing downloads")
    session.pauseAfterStop()
    stopNow()
  }

  @Deprecated("Deprecated in Java")
  override fun onTimeout(startId: Int) {
    onTimeout(startId, 0)
  }

  override fun onDestroy() {
    session.releaseLocks()
    scope.cancel()
    BackgroundTransfer.running.value = false
    super.onDestroy()
  }

  private companion object {
    const val TAG = "DownloadService"
  }
}
