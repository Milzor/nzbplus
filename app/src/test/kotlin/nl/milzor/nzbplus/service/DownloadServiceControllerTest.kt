package nl.milzor.nzbplus.service

import nl.milzor.nzbplus.core.api.HistoryItem
import nl.milzor.nzbplus.core.api.JobStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadServiceControllerTest {

  @Test
  fun startsOnlyWhenVisibleWithWorkAndNotRunning() {
    assertTrue(DownloadServiceController.shouldStart(hasWork = true, visible = true, running = false))
    assertFalse(DownloadServiceController.shouldStart(hasWork = true, visible = false, running = false))
    assertFalse(DownloadServiceController.shouldStart(hasWork = true, visible = true, running = true))
    assertFalse(DownloadServiceController.shouldStart(hasWork = false, visible = true, running = false))
  }

  @Test
  fun notifiesEachNewFinishedJobOnce() {
    fun h(id: String, at: Long, status: JobStatus = JobStatus.COMPLETED) =
      HistoryItem(id = id, name = id, status = status, totalBytes = 1, completedAt = at)
    val seen = HashSet<String>()
    val since = 1000L
    // Old history loaded from disk is not announced.
    assertEquals(emptyList<String>(), DownloadServiceController.finishedSince(listOf(h("old", 10)), seen, since).map { it.id })
    val first = DownloadServiceController.finishedSince(listOf(h("a", 2000), h("old", 10)), seen, since)
    assertEquals(listOf("a"), first.map { it.id })
    val second = DownloadServiceController.finishedSince(listOf(h("b", 3000, JobStatus.FAILED), h("a", 2000)), seen, since)
    assertEquals(listOf("b"), second.map { it.id })
  }
}
