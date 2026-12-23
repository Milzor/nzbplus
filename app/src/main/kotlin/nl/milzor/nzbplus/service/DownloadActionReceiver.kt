package nl.milzor.nzbplus.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.launch
import nl.milzor.nzbplus.app.NzbPlusApplication

/**
 * Pause/resume buttons of the download notifications. Not exported: only our own (immutable,
 * explicit) PendingIntents reach it. A tap on a notification action counts as a user action, so
 * resuming may start the background transfer again.
 */
class DownloadActionReceiver : BroadcastReceiver() {

  override fun onReceive(context: Context, intent: Intent) {
    val container = (context.applicationContext as? NzbPlusApplication)?.container ?: return
    val dm = container.engineManager
    val pending = goAsync()
    container.appScope.launch {
      try {
        when (intent.action) {
          ACTION_PAUSE -> dm.pauseAll()
          ACTION_RESUME -> {
            dm.resumeAll()
            DownloadNotifications.cancelNotice(context)
            if (!BackgroundTransfer.start(context, dm.status.value.remainingBytes)) {
              DownloadNotifications.notifyOpenApp(context)
            }
          }
        }
      } finally {
        pending.finish()
      }
    }
  }

  companion object {
    const val ACTION_PAUSE = "nl.milzor.nzbplus.action.PAUSE"
    const val ACTION_RESUME = "nl.milzor.nzbplus.action.RESUME"
  }
}
