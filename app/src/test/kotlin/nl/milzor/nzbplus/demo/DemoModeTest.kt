package nl.milzor.nzbplus.demo

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import nl.milzor.nzbplus.core.api.JobStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private object PlainTexts : DemoTexts {
  override fun stageName(status: JobStatus) = status.name
  override fun downloaded(seconds: Long) = "downloaded"
  override fun verifyOk() = "ok"
  override fun verifyDamaged() = "damaged"
  override fun repaired(blocks: Int) = "repaired"
  override fun repairFailed() = "repair failed"
  override fun extracted() = "extracted"
  override fun moved(folder: String) = "moved"
  override fun stageDetail(status: JobStatus, percent: Int) = "$status $percent"
}

class DemoModeTest {

  @Test
  fun sampleDataUsesNeutralNames() {
    val names = DemoDownloadManager.sampleQueue(0).map { it.name } + DemoDownloadManager.sampleHistory(0).map { it.name }
    val risky = listOf("bluray", "x264", "x265", "1080p", "2160p", "web-dl", "film", "movie", "series", "s01e")
    for (name in names) {
      assertTrue("$name looks like media", risky.none { name.contains(it, ignoreCase = true) })
    }
  }

  @Test
  fun simulationFinishesJobsAndDamagedOnesFail() = runTest {
    val dm = DemoDownloadManager(PlainTexts)
    dm.resume("demo-q4")
    repeat(2_000) { dm.tick(1.0) }
    assertEquals(emptyList<String>(), dm.queue.value.map { it.name })
    val byName = dm.history.value.associateBy { it.name }
    assertEquals(JobStatus.COMPLETED, byName.getValue("ubuntu-24.04.3-desktop-amd64").status)
    assertEquals(JobStatus.COMPLETED, byName.getValue("openstreetmap-benelux-2026-12").status)
    assertEquals(JobStatus.FAILED, byName.getValue("my-project-backup-2026-damaged").status)
    assertTrue(byName.getValue("openstreetmap-benelux-2026-12").stages.any { it.stage == JobStatus.REPAIRING.name && it.ok })
  }

  @Test
  fun switchingFollowsTheDemoFlag() = runTest(UnconfinedTestDispatcher()) {
    val flag = MutableStateFlow(false)
    val real = DemoDownloadManager(PlainTexts)
    real.clearHistory()
    val demo = DemoDownloadManager(PlainTexts)
    val switching = SwitchingDownloadManager(backgroundScope, flag, lazy { real }, lazy { demo })
    assertEquals(0, switching.history.value.size)
    flag.value = true
    assertEquals(demo.history.value.size, switching.history.value.size)
    switching.clearHistory()
    assertEquals(0, demo.history.value.size)
    flag.value = false
    switching.addNzb("own.nzb", ByteArray(10))
    assertTrue(real.queue.value.any { it.name == "own.nzb" })
  }

  @Test
  fun realManagerIsNotCreatedWhileDemoIsOn() = runTest(UnconfinedTestDispatcher()) {
    var created = false
    val switching = SwitchingDownloadManager(
      backgroundScope,
      MutableStateFlow(true),
      lazy { created = true; DemoDownloadManager(PlainTexts) },
      lazy { DemoDownloadManager(PlainTexts) },
    )
    switching.pauseAll()
    assertEquals(false, created)
  }
}
