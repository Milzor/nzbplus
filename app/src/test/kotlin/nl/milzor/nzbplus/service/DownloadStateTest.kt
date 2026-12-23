package nl.milzor.nzbplus.service

import nl.milzor.nzbplus.core.api.GlobalStatus
import nl.milzor.nzbplus.core.api.JobStatus
import nl.milzor.nzbplus.core.api.MessageKey
import nl.milzor.nzbplus.core.api.UserMessage
import nl.milzor.nzbplus.ui.text.XmlStrings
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

  private val nl = XmlStrings.of("nl")
  private val en = XmlStrings.of("en")

  @Test
  fun snapshotForDownloadShowsSpeedAndEta() {
    val s = DownloadState.snapshot(
      listOf(item("1", JobStatus.DOWNLOADING), item("2", JobStatus.QUEUED, 0)),
      GlobalStatus(speed = 5L * 1024 * 1024),
      waitingForWifi = false,
      nl,
    )
    assertEquals("Job 1", s.title)
    assertEquals("50% · 5,00 MB/s · nog 1m 30s", s.text)
    assertEquals(50, s.percent)
    assertEquals("2 in wachtrij", s.subText)
    assertFalse(s.paused)
  }

  @Test
  fun snapshotInEnglish() {
    val s = DownloadState.snapshot(
      listOf(item("1", JobStatus.DOWNLOADING), item("2", JobStatus.QUEUED, 0)),
      GlobalStatus(speed = 5L * 1024 * 1024),
      waitingForWifi = false,
      en,
    )
    assertEquals("50% · 5.00 MB/s · 1m 30s left", s.text)
    assertEquals("2 in queue", s.subText)
    assertEquals("Queue is empty", DownloadState.snapshot(emptyList(), GlobalStatus(), false, en).text)
  }

  @Test
  fun snapshotWhenPausedOrWaitingForWifi() {
    val q = listOf(item("1", JobStatus.QUEUED))
    assertEquals("Gepauzeerd · 50%", DownloadState.snapshot(q, GlobalStatus(paused = true), false, nl).text)
    assertEquals("Wacht op wifi · 50%", DownloadState.snapshot(q, GlobalStatus(paused = true), true, nl).text)
    assertTrue(DownloadState.snapshot(q, GlobalStatus(paused = true), true, nl).paused)
    assertNull(DownloadState.snapshot(q, GlobalStatus(), false, nl).subText)
  }

  @Test
  fun snapshotForPostProcessingUsesStage() {
    val q = listOf(item("1", JobStatus.REPAIRING).copy(stageProgress = 0.4f, stageDetail = null))
    val s = DownloadState.snapshot(q, GlobalStatus(), false, nl)
    assertEquals("Repareren · 40%", s.text)
    assertEquals(40, s.percent)
    val extracting = listOf(
      item("1", JobStatus.EXTRACTING).copy(stageDetail = UserMessage.of(MessageKey.EXTRACTING_FILE, "a.part01.rar")),
    )
    assertEquals("Uitpakken · Uitpakken: a.part01.rar", DownloadState.snapshot(extracting, GlobalStatus(), false, nl).text)
  }
}
