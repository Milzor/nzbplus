package nl.milzor.nzbplus.service

import nl.milzor.nzbplus.ui.text.failureText
import nl.milzor.nzbplus.ui.text.strings
import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import nl.milzor.nzbplus.MainActivity
import nl.milzor.nzbplus.R
import nl.milzor.nzbplus.core.api.HistoryItem
import nl.milzor.nzbplus.core.api.JobStatus

object DownloadNotifications {

  const val CHANNEL_PROGRESS = "downloads"
  const val CHANNEL_RESULTS = "results"
  const val PROGRESS_ID = 1

  /** Paused/stopped notices; never collides with the watched folder (2) or results (bit 0x1000). */
  private const val NOTICE_ID = 3

  fun createChannels(context: Context) {
    val nm = NotificationManagerCompat.from(context)
    nm.createNotificationChannelsCompat(
      listOf(
        NotificationChannelCompat.Builder(CHANNEL_PROGRESS, NotificationManagerCompat.IMPORTANCE_LOW)
          .setName(context.getString(R.string.channel_progress_name))
          .setDescription(context.getString(R.string.channel_progress_description))
          .setShowBadge(false)
          .build(),
        NotificationChannelCompat.Builder(CHANNEL_RESULTS, NotificationManagerCompat.IMPORTANCE_DEFAULT)
          .setName(context.getString(R.string.channel_results_name))
          .setDescription(context.getString(R.string.channel_results_description))
          .build(),
      ),
    )
  }

  fun progress(context: Context, state: DownloadState.Snapshot): Notification {
    val toggle = if (state.paused) {
      NotificationCompat.Action(
        R.drawable.ic_stat_resume,
        context.getString(R.string.action_resume),
        actionPendingIntent(context, DownloadActionReceiver.ACTION_RESUME),
      )
    } else {
      NotificationCompat.Action(
        R.drawable.ic_stat_pause,
        context.getString(R.string.action_pause),
        actionPendingIntent(context, DownloadActionReceiver.ACTION_PAUSE),
      )
    }
    return NotificationCompat.Builder(context, CHANNEL_PROGRESS)
      .setSmallIcon(R.drawable.ic_stat_download)
      .setContentTitle(state.title)
      .setContentText(state.text)
      .setSubText(state.subText)
      .setProgress(100, state.percent ?: 0, state.percent == null)
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .setSilent(true)
      .setShowWhen(false)
      .setCategory(NotificationCompat.CATEGORY_PROGRESS)
      .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
      .setContentIntent(openAppIntent(context))
      .addAction(toggle)
      .build()
  }

  fun notifyResult(context: Context, item: HistoryItem) {
    val ok = item.status == JobStatus.COMPLETED
    val title = context.getString(if (ok) R.string.notification_completed else R.string.notification_failed, item.name)
    val text = if (ok) item.path.ifBlank { context.getString(R.string.notification_completed_text) }
    else context.strings().failureText(item) ?: context.getString(R.string.notification_failed_text)
    val notification = NotificationCompat.Builder(context, CHANNEL_RESULTS)
      .setSmallIcon(R.drawable.ic_stat_download)
      .setContentTitle(title)
      .setContentText(text)
      .setStyle(NotificationCompat.BigTextStyle().bigText(text))
      .setCategory(if (ok) NotificationCompat.CATEGORY_STATUS else NotificationCompat.CATEGORY_ERROR)
      .setAutoCancel(true)
      .setContentIntent(openAppIntent(context))
      .build()
    notifySafely(context, item.id.hashCode() and 0x7fffffff or 0x1000, notification)
  }

  fun canPost(context: Context): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
      ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) {
      return false
    }
    return NotificationManagerCompat.from(context).areNotificationsEnabled()
  }

  fun notifySafely(context: Context, id: Int, notification: Notification) {
    if (!canPost(context)) return
    try {
      NotificationManagerCompat.from(context).notify(id, notification)
    } catch (_: SecurityException) {
      // Permission revoked between the check and the call.
    }
  }

  private fun openAppIntent(context: Context): PendingIntent {
    val intent = Intent(context, MainActivity::class.java)
      .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
  }

  /** The queue is paused and the background transfer ended; offers a Resume button. */
  fun notifyPaused(context: Context) = notice(context, R.string.notice_paused_title, R.string.notice_paused_text, withResume = true)

  /** Android ended the background transfer early (time limit, task manager); the queue was paused. */
  fun notifyStopped(context: Context) = notice(context, R.string.notice_stopped_title, R.string.notice_stopped_text, withResume = true)

  /** Resuming from the notification was not allowed in the background. */
  fun notifyOpenApp(context: Context) = notice(context, R.string.notice_open_app_title, R.string.notice_open_app_text, withResume = false)

  fun cancelNotice(context: Context) {
    NotificationManagerCompat.from(context).cancel(NOTICE_ID)
  }

  private fun notice(context: Context, title: Int, text: Int, withResume: Boolean) {
    val body = context.getString(text)
    val builder = NotificationCompat.Builder(context, CHANNEL_PROGRESS)
      .setSmallIcon(R.drawable.ic_stat_pause)
      .setContentTitle(context.getString(title))
      .setContentText(body)
      .setStyle(NotificationCompat.BigTextStyle().bigText(body))
      .setCategory(NotificationCompat.CATEGORY_STATUS)
      .setAutoCancel(true)
      .setContentIntent(openAppIntent(context))
    if (withResume) {
      builder.addAction(
        R.drawable.ic_stat_resume,
        context.getString(R.string.action_resume),
        actionPendingIntent(context, DownloadActionReceiver.ACTION_RESUME),
      )
    }
    notifySafely(context, NOTICE_ID, builder.build())
  }

  /** Explicit, immutable broadcast to our own non-exported receiver. */
  private fun actionPendingIntent(context: Context, action: String): PendingIntent {
    val intent = Intent(context, DownloadActionReceiver::class.java).setAction(action)
    return PendingIntent.getBroadcast(context, action.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
  }
}
