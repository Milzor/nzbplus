package nl.milzor.nzbplus.service

import android.content.Context
import android.app.job.JobParameters
import android.app.job.JobService
import android.util.Log
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import nl.milzor.nzbplus.app.AppLanguage
import nl.milzor.nzbplus.app.NzbPlusApplication

/**
 * User-initiated data transfer job (Android 14+). Scheduled by [BackgroundTransfer] when the user
 * adds or resumes downloads while NZB+ is visible. It shows the progress notification, reports
 * the estimated and transferred bytes, and finishes as soon as the queue no longer needs a transfer.
 * The engine runs in the app scope; the job keeps the process running for it.
 */
@RequiresApi(34)
class DownloadJobService : JobService() {

  /** Notifications in the in-app language below Android 13 (see [AppLanguage]). */
  override fun attachBaseContext(newBase: Context) {
    super.attachBaseContext(AppLanguage.wrap(newBase))
  }

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private var session: TransferSession? = null
  private var sessionJob: Job? = null

  override fun onStartJob(params: JobParameters): Boolean {
    val container = (application as NzbPlusApplication).container
    val s = TransferSession(
      context = this,
      container = container,
      onNotification = { DownloadNotifications.notifySafely(this, DownloadNotifications.PROGRESS_ID, it) },
      onBytes = { done, total ->
        if (total > 0) {
          updateEstimatedNetworkBytes(params, total, 0)
          updateTransferredNetworkBytes(params, done, 0)
        }
      },
      onIdle = {
        finish()
        jobFinished(params, false)
      },
    )
    session = s
    // Required for user-initiated jobs; the notification goes away when the job ends.
    setNotification(params, DownloadNotifications.PROGRESS_ID, s.initialNotification(), JOB_END_NOTIFICATION_POLICY_REMOVE)
    BackgroundTransfer.running.value = true
    sessionJob = s.launchIn(scope)
    return true
  }

  override fun onStopJob(params: JobParameters): Boolean {
    val action = BackgroundTransfer.stopAction(params.stopReason)
    Log.i(TAG, "Job stopped by the system (reason ${params.stopReason}): $action")
    if (action == BackgroundTransfer.StopAction.PAUSE_AND_NOTIFY) session?.pauseAfterStop()
    finish()
    return action == BackgroundTransfer.StopAction.RESCHEDULE
  }

  private fun finish() {
    sessionJob?.cancel()
    sessionJob = null
    session?.releaseLocks()
    BackgroundTransfer.running.value = false
  }

  override fun onDestroy() {
    finish()
    scope.cancel()
    super.onDestroy()
  }

  private companion object {
    const val TAG = "DownloadJobService"
  }
}
