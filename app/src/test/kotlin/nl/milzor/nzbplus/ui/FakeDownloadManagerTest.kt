package nl.milzor.nzbplus.ui

import kotlinx.coroutines.test.runTest
import nl.milzor.nzbplus.core.api.JobStatus
import nl.milzor.nzbplus.core.api.Step
import nl.milzor.nzbplus.core.api.Priority
import nl.milzor.nzbplus.ui.preview.FakeDownloadManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeDownloadManagerTest {
  private fun empty() = FakeDownloadManager(initialQueue = emptyList(), initialHistory = emptyList(), lineSpeed = 100L * 1024 * 1024)

  @Test
  fun jobDownloadsThenPostProcessesThenLandsInHistory() = runTest {
    val dm = empty()
    val id = dm.addNzb("Mijn.Download", ByteArray(10), category = "films")
    assertEquals(JobStatus.QUEUED, dm.queue.value.single().status)

    dm.tick(1.0)
    val downloading = dm.queue.value.single()
    assertEquals(JobStatus.DOWNLOADING, downloading.status)
    assertTrue(dm.status.value.speed > 0)
    assertNotNull(dm.status.value.etaSeconds)

    repeat(60) { dm.tick(1.0) }
    assertTrue(dm.queue.value.isEmpty())
    val done = dm.history.value.single()
    assertEquals(id, done.id)
    assertEquals(JobStatus.COMPLETED, done.status)
    assertEquals(listOf(Step.DOWNLOAD, Step.VERIFY, Step.EXTRACT, Step.MOVE), done.stages.map { it.step })
    assertTrue(done.path.endsWith("films/Mijn.Download"))
  }

  @Test
  fun brokenJobFailsDuringRepairAndCanBeRetried() = runTest {
    val dm = empty()
    val id = dm.addNzb("Iets.kapot", ByteArray(10))
    repeat(60) { dm.tick(1.0) }
    val failed = dm.history.value.single()
    assertEquals(JobStatus.FAILED, failed.status)
    assertNotNull(failed.failure)

    dm.retry(id)
    assertTrue(dm.history.value.isEmpty())
    assertEquals(JobStatus.QUEUED, dm.queue.value.single().status)
  }

  @Test
  fun pauseAllStopsDownloading() = runTest {
    val dm = empty()
    dm.addNzb("A", ByteArray(10))
    dm.tick(1.0)
    dm.pauseAll()
    val before = dm.queue.value.single().downloadedBytes
    dm.tick(1.0)
    assertEquals(before, dm.queue.value.single().downloadedBytes)
    assertEquals(0L, dm.status.value.speed)
    assertTrue(dm.status.value.paused)
  }

  @Test
  fun moveAndPriority() = runTest {
    val dm = empty()
    val a = dm.addNzb("A", ByteArray(1))
    val b = dm.addNzb("B", ByteArray(1))
    val c = dm.addNzb("C", ByteArray(1))
    dm.move(c, 0)
    assertEquals(listOf(c, a, b), dm.queue.value.map { it.id })
    dm.setPriority(a, Priority.HIGH)
    assertEquals(Priority.HIGH, dm.queue.value.first { it.id == a }.priority)
    dm.remove(b, deleteFiles = true)
    assertEquals(listOf(c, a), dm.queue.value.map { it.id })
  }
}
