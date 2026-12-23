package nl.milzor.nzbplus.service

import nl.milzor.nzbplus.core.api.GlobalStatus
import nl.milzor.nzbplus.core.api.JobStatus
import nl.milzor.nzbplus.core.api.QueueItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadStateTest {

  private fun item(id: String, status: JobStatus, done: Long = 50, total: Long = 100) = QueueItem(
    id = id, name = "Job $id", status = status, totalBytes = total, downloadedBytes = done, fileCount = 1, addedAt = 0,
    etaSeconds = 90,
  )

  @Test
  fun pendingWorkIgnoresFinishedItems() {
    assertFalse(DownloadState.hasPendingWork(emptyList()))
    assertFalse(DownloadState.hasPendingWork(listOf(item("1", JobStatus.COMPLETED), item("2", JobStatus.FAILED))))
    assertTrue(DownloadState.hasPendingWork(listOf(item("1", JobStatus.PAUSED))))
  }

  @Test
  fun busyFollowsGlobalPauseExceptPostProcessing() {
    val downloading = listOf(item("1", JobStatus.DOWNLOADING))
    assertTrue(DownloadState.isBusy(downloading, GlobalStatus()))
    assertFalse(DownloadState.isBusy(downloading, GlobalStatus(paused = true)))
    assertTrue(DownloadState.isBusy(listOf(item("1", JobStatus.EXTRACTING)), GlobalStatus(paused = true)))
    assertFalse(DownloadState.isBusy(listOf(item("1", JobStatus.PAUSED)), GlobalStatus()))
  }

  @Test
  fun snapshotForDownloadShowsSpeedAndEta() {
    val s = DownloadState.snapshot(
      listOf(item("1", JobStatus.DOWNLOADING), item("2", JobStatus.QUEUED, 0)),
      GlobalStatus(speed = 5L * 1024 * 1024),
      waitingForWifi = false,
    )
    assertEquals("Job 1", s.title)
    assertEquals("50% · 5,0 MB/s · nog 1 min", s.text)
    assertEquals(50, s.percent)
    assertEquals("2 in wachtrij", s.subText)
    assertFalse(s.paused)
  }

  @Test
  fun snapshotWhenPausedOrWaitingForWifi() {
    val q = listOf(item("1", JobStatus.QUEUED))
    assertEquals("Gepauzeerd · 50%", DownloadState.snapshot(q, GlobalStatus(paused = true), false).text)
    assertEquals("Wacht op wifi · 50%", DownloadState.snapshot(q, GlobalStatus(paused = true), true).text)
    assertTrue(DownloadState.snapshot(q, GlobalStatus(paused = true), true).paused)
    assertNull(DownloadState.snapshot(q, GlobalStatus(), false).subText)
  }

  @Test
  fun snapshotForPostProcessingUsesStage() {
    val q = listOf(item("1", JobStatus.REPAIRING).copy(stageProgress = 0.4f, stageDetail = ""))
    val s = DownloadState.snapshot(q, GlobalStatus(), false)
    assertEquals("Repareren · 40%", s.text)
    assertEquals(40, s.percent)
  }

  @Test
  fun formatting() {
    assertEquals("512 B", DownloadState.formatBytes(512))
    assertEquals("1,5 KB", DownloadState.formatBytes(1536))
    assertEquals("120 MB", DownloadState.formatBytes(120L * 1024 * 1024))
    assertEquals("45 s", DownloadState.formatEta(45))
    assertEquals("12 min", DownloadState.formatEta(12 * 60 + 5))
    assertEquals("2 u 05 min", DownloadState.formatEta(2 * 3600 + 5 * 60))
    assertEquals("1 d 3 u", DownloadState.formatEta(86400 + 3 * 3600))
  }
}
