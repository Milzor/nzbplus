package nl.milzor.nzbplus.core.engine

import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import nl.milzor.nzbplus.core.model.NzbFile
import nl.milzor.nzbplus.core.model.NzbSegment
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EngineUnitTest {
  @Test fun jobNameWithPassword() {
    assertEquals("Show S01E01" to "p@ss word", Naming.splitJobName("Show S01E01 {{p@ss word}}.nzb"))
    assertEquals("Plain" to null, Naming.splitJobName("Plain.NZB"))
  }

  @Test fun sanitizesFilenames() {
    assertEquals("a_b_c.txt", Naming.sanitize("a/b:c.txt"))
    assertEquals("bestand", Naming.sanitize(" .. "))
    assertEquals(200, Naming.sanitize("x".repeat(300) + ".mkv").length)
  }

  @Test fun par2Naming() {
    assertTrue(Naming.isPar2Volume("Movie.vol03+04.PAR2"))
    assertFalse(Naming.isPar2Volume("movie.par2"))
    assertEquals("movie", Naming.par2SetName("Movie.vol03+04.par2"))
    assertEquals("movie", Naming.par2SetName("movie.par2"))
  }

  @Test fun holdsBackPar2Volumes() {
    fun file(name: String, size: Long) =
      NzbFile("\"$name\"", segments = listOf(NzbSegment(1, size, "$name@x")))
    val job = EngineJob(
      JobMeta(id = "j", name = "j", addedAt = 0),
      nl.milzor.nzbplus.core.model.NzbDocument(
        files = listOf(file("a.rar", 1000), file("a.vol0+1.par2", 50), file("a.par2", 5), file("a.vol1+2.par2", 90)),
      ),
    ) { 0L }
    assertEquals(listOf("a.rar", "a.par2"), job.activeFiles.map { it.nzbFile.filename })
    job.releasedPar2Sets = setOf("a")
    job.refreshHeld()
    assertEquals(4, job.activeFiles.size)
  }

  @Test fun routerTriesServersByPriority() {
    val router = SegmentRouter(listOf(server("b1", 1), server("a", 0), server("b2", 1)))
    val f = FileState(0, NzbFile("x", segments = listOf(NzbSegment(1, 1, "m"))))
    val task = SegmentTask(f, 0)
    assertEquals(RouteResult.ROUTED, router.route(task))
    assertEquals(0, router.tiers.first().priority)
    assertEquals(task, router.tiers[0].shared.tryReceive().getOrNull())
    task.tried += "a"
    router.route(task)
    assertEquals(task, router.tiers[1].shared.tryReceive().getOrNull(), "untried tier is shared")
    task.tried += "b1"
    router.route(task)
    val b2 = router.lanes.first { it.config.id == "b2" }
    assertEquals(task, b2.own.tryReceive().getOrNull(), "last tier-mate gets it exclusively")
    task.tried += "b2"
    assertEquals(RouteResult.EXHAUSTED, router.route(task))
  }

  @Test fun killedServerReroutesItsWork() {
    val router = SegmentRouter(listOf(server("a", 0), server("b", 1)))
    val task = SegmentTask(FileState(0, NzbFile("x", segments = listOf(NzbSegment(1, 1, "m")))), 0)
    router.route(task)
    assertTrue(router.kill(router.lanes.first { it.config.id == "a" }).isEmpty())
    assertEquals(task, router.tiers[1].shared.tryReceive().getOrNull())
    router.kill(router.lanes.first { it.config.id == "b" })
    assertEquals(RouteResult.STALLED, router.route(task))
  }

  @Test fun rateLimiterKeepsAverageRate() = runTest {
    val limiter = RateLimiter { testScheduler.currentTime }
    limiter.rate = 1_000
    repeat(5) { limiter.acquire(1_000) }
    // One second of burst, then one second per kilobyte.
    assertEquals(4_000L, testScheduler.currentTime)
    limiter.rate = 0
    limiter.acquire(1_000_000)
    assertEquals(4_000L, testScheduler.currentTime)
  }

  @Test fun speedMeterAveragesRecentBytes() {
    var now = 10_000L
    val meter = SpeedMeter({ now })
    assertEquals(0L, meter.rate())
    repeat(8) {
      meter.record(1_000)
      now += 250
    }
    assertEquals(4_000L, meter.rate())
    now += 10_000
    assertEquals(0L, meter.rate())
  }

  @Test fun yencRoundTrip() {
    val data = randomBytes(10_000, 42)
    val raw = TestYencEncoder.encodePart("f.bin", data, 2, 3, 3_000, 7_000)
    val part = TestYencDecoder().decode(raw)
    assertEquals(3_000L, part.begin)
    assertEquals(7_000L, part.end)
    assertTrue(part.crcValid)
    assertContentEquals(data.copyOfRange(3_000, 7_000), part.data)
  }
}
