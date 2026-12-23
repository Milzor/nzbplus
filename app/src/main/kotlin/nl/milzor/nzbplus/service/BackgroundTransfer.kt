package nl.milzor.nzbplus.service

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Keeps downloads running while NZB+ is in the background, the way Google Play wants it:
 *
 * - Android 14+ (API 34): a user-initiated data transfer job ([DownloadJobService]), scheduled
 *   from a user action while the app is visible, with a network constraint and a notification.
 * - Android 10–13, or when the job cannot be scheduled: a `dataSync` foreground service
 *   ([DownloadService]).
 *
 * Both only observe the engine, which lives in the app scope; they keep the process alive, show
 * the progress notification and end as soon as nothing needs to transfer any more.
 */
object BackgroundTransfer {
  private const val TAG = "BackgroundTransfer"
  internal const val JOB_ID = 1001

  internal val running = MutableStateFlow(false)

  /** True while the job or the foreground service is active in this process. */
  val isRunning: StateFlow<Boolean> = running.asStateFlow()

  /**
   * Starts the background transfer. Call it from a user action while the app is visible, or from
   * a notification action. In the background Android usually refuses; then this returns false and
   * the caller should ask the user to open the app.
   */
  fun start(context: Context, remainingBytes: Long): Boolean {
    if (running.value) return true
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && scheduleJob(context, remainingBytes)) return true
    return startForegroundService(context)
  }

  /** Cancels a job that was scheduled but has not started yet (e.g. the queue was emptied). */
  fun cancelPending(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || running.value) return
    context.getSystemService(JobScheduler::class.java)?.cancel(JOB_ID)
  }

  @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
  private fun scheduleJob(context: Context, remainingBytes: Long): Boolean {
    val scheduler = context.getSystemService(JobScheduler::class.java) ?: return false
    if (!scheduler.canRunUserInitiatedJobs()) return false
    val download: Long = if (remainingBytes > 0) remainingBytes else JobInfo.NETWORK_BYTES_UNKNOWN.toLong()
    val job = JobInfo.Builder(JOB_ID, ComponentName(context, DownloadJobService::class.java))
      .setUserInitiated(true)
      .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
      .setEstimatedNetworkBytes(download, 0L)
      .build()
    return try {
      scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS
    } catch (e: RuntimeException) {
      // Not visible (IllegalArgumentException/SecurityException): the caller falls back.
      Log.i(TAG, "User-initiated job not allowed now: ${e.message}")
      false
    }
  }

  private fun startForegroundService(context: Context): Boolean = try {
    ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
    true
  } catch (e: IllegalStateException) {
    // ForegroundServiceStartNotAllowedException (Android 12+) extends IllegalStateException.
    Log.i(TAG, "Foreground service start not allowed: ${e.message}")
    false
  }

  /** What to do when Android stops the job early. */
  enum class StopAction {
    /** Network went away: let JobScheduler restart the job when it returns. */
    RESCHEDULE,

    /** Time limit, user stop in the task manager, quota, ...: pause the queue and tell the user. */
    PAUSE_AND_NOTIFY,

    /** We cancelled it ourselves. */
    NONE,
  }

  fun stopAction(stopReason: Int): StopAction = when (stopReason) {
    JobParameters.STOP_REASON_CONSTRAINT_CONNECTIVITY -> StopAction.RESCHEDULE
    JobParameters.STOP_REASON_CANCELLED_BY_APP -> StopAction.NONE
    else -> StopAction.PAUSE_AND_NOTIFY
  }
}
