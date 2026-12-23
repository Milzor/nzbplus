package nl.milzor.nzbplus.watch

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import nl.milzor.nzbplus.MainActivity
import nl.milzor.nzbplus.R
import nl.milzor.nzbplus.core.api.SettingsRepository
import nl.milzor.nzbplus.service.DownloadNotifications
import nl.milzor.nzbplus.service.DownloadServiceController

/** What the settings screen needs from the watched folder. */
interface WatchFolderPort {
  val status: StateFlow<WatchStatus>

  fun scanNow()

  object None : WatchFolderPort {
    override val status: StateFlow<WatchStatus> = MutableStateFlow(WatchStatus())

    override fun scanNow() = Unit
  }
}

/**
 * Runs the [WatchFolderScanner]: a coroutine loop in the app scope (interval from the settings)
 * while the process lives, plus a 15-minute WorkManager job so files are also picked up while the
 * app is closed. When a background scan adds jobs, the download service is started if Android
 * allows it; otherwise a notification asks the user to open the app.
 */
class WatchFolderController(
  context: Context,
  private val settings: SettingsRepository,
  val scanner: WatchFolderScanner,
  private val serviceController: DownloadServiceController,
  private val scope: CoroutineScope,
) : WatchFolderPort {
  private val context = context.applicationContext
  private var appVisible: StateFlow<Boolean> = MutableStateFlow(false)
  private var started = false

  /** Jobs added in the background since the app was last visible, for the notification text. */
  private val addedInBackground = AtomicInteger()

  override val status: StateFlow<WatchStatus> get() = scanner.status

  @OptIn(ExperimentalCoroutinesApi::class)
  fun start(visible: StateFlow<Boolean>) {
    if (started) return
    started = true
    appVisible = visible

    scope.launch {
      scanner.loadStatus()
      settings.settings
        .map { it.watchFolderUri to it.watchFolderIntervalSeconds }
        .distinctUntilChanged()
        .collectLatest { (uri, interval) ->
          schedule(uri.isNotEmpty())
          if (uri.isEmpty()) {
            scanner.reset()
            return@collectLatest
          }
          while (true) {
            scanAndKick()
            delay(interval.coerceAtLeast(MIN_INTERVAL_SECONDS) * 1000L)
          }
        }
    }

    scope.launch {
      visible.filter { it }.collect {
        addedInBackground.set(0)
        cancelNotification()
      }
    }
  }

  override fun scanNow() {
    scope.launch { scanAndKick() }
  }

  /** One scan; called by the loop, "Nu scannen" and [WatchFolderWorker]. Returns the number of added jobs. */
  suspend fun scanAndKick(): Int {
    val result = scanner.scan()
    if (result.added > 0 && !appVisible.value) onAddedInBackground(result.added)
    return result.added
  }

  /**
   * In the foreground [DownloadServiceController] starts the background transfer itself. In the
   * background Android refuses both a user-initiated job and a foreground service start (they need a
   * user action); then the user gets a notification, and the downloads start when they open the app.
   */
  private fun onAddedInBackground(count: Int) {
    if (serviceController.startNow()) return
    val total = addedInBackground.addAndGet(count)
    val title = context.resources.getQuantityString(R.plurals.watch_added_notification, total, total)
    val notification = NotificationCompat.Builder(context, DownloadNotifications.CHANNEL_RESULTS)
      .setSmallIcon(R.drawable.ic_stat_download)
      .setContentTitle(title)
      .setContentText(context.getString(R.string.watch_added_notification_text))
      .setCategory(NotificationCompat.CATEGORY_STATUS)
      .setAutoCancel(true)
      .setContentIntent(openAppIntent())
      .build()
    DownloadNotifications.notifySafely(context, NOTIFICATION_ID, notification)
  }

  private fun cancelNotification() {
    NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
  }

  private fun openAppIntent(): PendingIntent {
    val intent = Intent(context, MainActivity::class.java)
      .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    return PendingIntent.getActivity(context, NOTIFICATION_ID, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
  }

  private fun schedule(enabled: Boolean) {
    val workManager = WorkManager.getInstance(context)
    if (!enabled) {
      workManager.cancelUniqueWork(WatchFolderWorker.NAME)
      return
    }
    val request = PeriodicWorkRequestBuilder<WatchFolderWorker>(15, TimeUnit.MINUTES).build()
    workManager.enqueueUniquePeriodicWork(WatchFolderWorker.NAME, ExistingPeriodicWorkPolicy.KEEP, request)
  }

  private companion object {
    // Never collides with DownloadNotifications: progress uses 1, results always have bit 0x1000 set.
    const val NOTIFICATION_ID = 2
    const val MIN_INTERVAL_SECONDS = 15
  }
}
