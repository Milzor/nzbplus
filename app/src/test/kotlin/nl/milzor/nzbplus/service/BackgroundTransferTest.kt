package nl.milzor.nzbplus.service

import android.app.job.JobParameters
import nl.milzor.nzbplus.core.api.GlobalStatus
import nl.milzor.nzbplus.core.api.JobStatus
import nl.milzor.nzbplus.core.api.QueueItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundTransferTest {

  private fun item(status: JobStatus, done: Long = 50, total: Long = 100) = QueueItem(
    id = status.name, name = status.name, status = status, totalBytes = total, downloadedBytes = done, fileCount = 1, addedAt = 0,
  )

  @Test
  fun keepsRunningWhileTransferringOrPostProcessing() {
    assertTrue(DownloadState.keepRunning(listOf(item(JobStatus.DOWNLOADING)), GlobalStatus(), waitingForWifi = false))
    assertTrue(DownloadState.keepRunning(listOf(item(JobStatus.QUEUED, 0)), GlobalStatus(), waitingForWifi = false))
    // Post-processing finishes even when the user paused the queue.
    assertTrue(DownloadState.keepRunning(listOf(item(JobStatus.REPAIRING)), GlobalStatus(paused = true), waitingForWifi = false))
  }

  @Test
  fun endsWhenEmptyOrPausedByTheUser() {
    assertFalse(DownloadState.keepRunning(emptyList(), GlobalStatus(), waitingForWifi = false))
    assertFalse(DownloadState.keepRunning(listOf(item(JobStatus.COMPLETED)), GlobalStatus(), waitingForWifi = false))
    assertFalse(DownloadState.keepRunning(listOf(item(JobStatus.DOWNLOADING)), GlobalStatus(paused = true), waitingForWifi = false))
    assertFalse(DownloadState.keepRunning(listOf(item(JobStatus.PAUSED)), GlobalStatus(), waitingForWifi = false))
  }

  @Test
  fun waitingForWifiKeepsRunningSoTheQueueResumesByItself() {
    assertTrue(DownloadState.keepRunning(listOf(item(JobStatus.DOWNLOADING)), GlobalStatus(paused = true), waitingForWifi = true))
    assertFalse(DownloadState.keepRunning(emptyList(), GlobalStatus(paused = true), waitingForWifi = true))
  }

  @Test
  fun bytesCountOnlyUnfinishedJobs() {
    val queue = listOf(item(JobStatus.DOWNLOADING, 30, 100), item(JobStatus.QUEUED, 0, 50), item(JobStatus.COMPLETED, 70, 70))
    assertEquals(30L to 150L, DownloadState.bytes(queue))
  }

  @Test
  fun stopReasonDecidesBetweenRescheduleAndPause() {
    assertEquals(BackgroundTransfer.StopAction.RESCHEDULE, BackgroundTransfer.stopAction(JobParameters.STOP_REASON_CONSTRAINT_CONNECTIVITY))
    assertEquals(BackgroundTransfer.StopAction.NONE, BackgroundTransfer.stopAction(JobParameters.STOP_REASON_CANCELLED_BY_APP))
    assertEquals(BackgroundTransfer.StopAction.PAUSE_AND_NOTIFY, BackgroundTransfer.stopAction(JobParameters.STOP_REASON_TIMEOUT))
    assertEquals(BackgroundTransfer.StopAction.PAUSE_AND_NOTIFY, BackgroundTransfer.stopAction(JobParameters.STOP_REASON_USER))
    assertEquals(BackgroundTransfer.StopAction.PAUSE_AND_NOTIFY, BackgroundTransfer.stopAction(JobParameters.STOP_REASON_QUOTA))
  }
}
