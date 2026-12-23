package nl.milzor.nzbplus.core.engine

import nl.milzor.nzbplus.core.api.UserMessage
import nl.milzor.nzbplus.core.api.Step
import nl.milzor.nzbplus.core.api.MessageKey
import java.io.File
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import nl.milzor.nzbplus.core.api.AppSettings
import nl.milzor.nzbplus.core.api.ArchiveExtractor
import nl.milzor.nzbplus.core.api.Category
import nl.milzor.nzbplus.core.api.ExtractResult
import nl.milzor.nzbplus.core.api.JobStatus
import nl.milzor.nzbplus.core.api.Par2Result
import nl.milzor.nzbplus.core.api.Priority
import nl.milzor.nzbplus.core.api.ProgressListener
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DownloadEngineTest {
  @get:Rule val tmp = TemporaryFolder()

  private val harnesses = mutableListOf<Harness>()

  private fun harness(
    settings: AppSettings = AppSettings(servers = listOf(server("main", 0), server("backup", 1))),
    par2: FakePar2? = null,
    extractors: List<FakeExtractor> = emptyList(),
  ) = Harness(tmp.root, settings, par2, extractors).also { harnesses += it }

  @After fun tearDown() = harnesses.forEach { it.close() }

  @Test fun downloadsAcrossTwoServersWithFailover() = runBlocking {
    val movie = post("movie.mkv", randomBytes(300_000, 1), 50_000)
    val nfo = post("info.nfo", randomBytes(7_777, 2), 3_000)
    val h = harness(
      AppSettings(
        servers = listOf(server("main", 0), server("backup", 1)),
        categories = listOf(Category("films", "Films")),
      ),
    )
    val onlyOnBackup = setOf(movie.messageIds[2], nfo.messageIds[1])
    h.nntp.serve("main", movie, nfo, except = onlyOnBackup)
    h.nntp.serve("backup", movie, nfo)
    h.nntp.failTransiently("main", movie.messageIds[0], 1)
    val engine = h.engine()

    val id = engine.addNzb("Movie.2024.nzb", nzbBytes(movie, nfo), category = "films")
    val item = engine.awaitHistory(id)

    assertEquals(JobStatus.COMPLETED, item.status, item.failure.toString())
    assertEquals("Movie.2024", item.name)
    val out = File(item.path)
    assertContentEquals(movie.data, File(out, "movie.mkv").readBytes())
    assertContentEquals(nfo.data, File(out, "info.nfo").readBytes())
    val fromBackup = h.nntp.fetches.filter { it.first == "backup" }.map { it.second }.toSet()
    assertEquals(onlyOnBackup, fromBackup)
    assertEquals(2, h.nntp.fetches.count { it == "main" to movie.messageIds[0] }, "transient error is retried")
    assertEquals("films", h.mover.moved.single().second?.name)
    assertTrue(item.stages.any { it.step == Step.MOVE && it.ok })
    assertTrue(engine.queue.value.isEmpty())
    assertFalse(File(h.workDir, id).exists(), "work folder is cleaned up")
  }

  @Test fun missingArticlesFetchHeldBackPar2VolumesAndRepair() = runBlocking {
    val data = post("data.bin", randomBytes(200_000, 3), 40_000)
    val index = post("data.par2", randomBytes(1_000, 4), 1_000)
    val vol1 = post("data.vol00+01.par2", randomBytes(20_000, 5), 10_000)
    val vol2 = post("data.vol01+02.par2", randomBytes(40_000, 6), 10_000)
    val par2 = FakePar2 { dir, main ->
      assertEquals("data.par2", main.name)
      if (File(dir, vol1.name).isFile && File(dir, vol2.name).isFile) {
        File(dir, "data.bin").writeBytes(data.data)
        Par2Result(ok = true, repaired = true, message = UserMessage.text("Repair complete"))
      } else {
        Par2Result(ok = false, repaired = false, message = UserMessage.text("Repair is not possible, 1 more block needed"))
      }
    }
    val h = harness(par2 = par2)
    val lost = data.messageIds[1]
    h.nntp.serve("main", data, index, vol1, vol2, except = setOf(lost))
    h.nntp.serve("backup", data, index, vol1, vol2, except = setOf(lost))
    val engine = h.engine()

    val id = engine.addNzb("Repair me", nzbBytes(data, vol2, index, vol1))
    val item = engine.awaitHistory(id)

    assertEquals(JobStatus.COMPLETED, item.status, item.failure.toString())
    assertEquals(2, par2.calls.size)
    assertFalse(par2.calls[0].any { it.contains(".vol") }, "volumes are held back until needed: ${par2.calls[0]}")
    assertTrue(par2.calls[1].containsAll(listOf(vol1.name, vol2.name)))
    val out = File(item.path)
    assertContentEquals(data.data, File(out, "data.bin").readBytes())
    assertFalse(out.listFiles()!!.any { it.name.endsWith(".par2") }, "par2 files are cleaned up")
    assertTrue(item.stages.any { it.step == Step.REPAIR && it.ok })
  }

  @Test fun failsWithoutPar2WhenArticlesAreMissingAndRetryRecovers() = runBlocking {
    val data = post("data.bin", randomBytes(90_000, 7), 30_000)
    val h = harness()
    val lost = data.messageIds[2]
    h.nntp.serve("main", data, except = setOf(lost))
    val engine = h.engine()

    val id = engine.addNzb("Broken", nzbBytes(data))
    val failed = engine.awaitHistory(id)

    assertEquals(JobStatus.FAILED, failed.status)
    assertEquals(UserMessage.of(MessageKey.INCOMPLETE_NO_PAR2, 1), failed.failure)
    assertEquals(2, h.nntp.fetches.count { it.second == lost }, "tried on both servers")
    assertTrue(h.mover.moved.isEmpty())

    h.nntp.serve("backup", data)
    val before = h.nntp.fetches.size
    engine.retry(id)
    val done = withTimeout(10_000) {
      engine.history.first { list -> list.any { it.id == id && it.status == JobStatus.COMPLETED } }
    }.first { it.id == id }
    assertContentEquals(data.data, File(done.path, "data.bin").readBytes())
    assertEquals(listOf(lost, lost), h.nntp.fetches.drop(before).map { it.second }, "only the missing article is fetched again")
  }

  @Test fun pauseAndResume() = runBlocking {
    val data = post("data.bin", randomBytes(60_000, 8), 2_000)
    val h = harness(AppSettings(servers = listOf(server("main", 0, connections = 1))))
    h.nntp.serve("main", data)
    h.nntp.delayMs = 15
    val engine = h.engine()

    engine.pauseAll()
    val id = engine.addNzb("Paused", nzbBytes(data))
    delay(300)
    assertTrue(h.nntp.fetches.isEmpty())
    assertTrue(engine.status.value.paused)
    assertEquals(JobStatus.QUEUED, engine.queue.value.single().status)

    engine.resumeAll()
    withTimeout(5_000) { engine.queue.first { it.single().downloadedBytes > 0 } }
    engine.pause(id)
    withTimeout(5_000) { engine.queue.first { it.single().status == JobStatus.PAUSED } }
    delay(100)
    val fetched = h.nntp.fetches.size
    delay(300)
    assertEquals(fetched, h.nntp.fetches.size, "no downloads while the job is paused")
    assertTrue(fetched < data.messageIds.size)

    engine.resume(id)
    val item = engine.awaitHistory(id)
    assertEquals(JobStatus.COMPLETED, item.status, item.failure.toString())
    assertContentEquals(data.data, File(item.path, "data.bin").readBytes())
  }

  @Test fun queueOrderFollowsPriorityAndMove() = runBlocking {
    val low = post("low.bin", randomBytes(20_000, 9), 5_000)
    val normal = post("normal.bin", randomBytes(20_000, 10), 5_000)
    val high = post("high.bin", randomBytes(20_000, 11), 5_000)
    val h = harness()
    h.nntp.serve("main", low, normal, high)
    val engine = h.engine()
    engine.pauseAll()
    val lowId = engine.addNzb("low", nzbBytes(low), priority = Priority.LOW)
    val normalId = engine.addNzb("normal", nzbBytes(normal))
    val highId = engine.addNzb("high", nzbBytes(high), priority = Priority.HIGH)
    assertEquals(listOf(highId, normalId, lowId), engine.queue.value.map { it.id })

    engine.move(lowId, 0)
    assertEquals(listOf(lowId, highId, normalId), engine.queue.value.map { it.id })
    assertEquals(Priority.HIGH, engine.queue.value.first().priority)
    engine.setPriority(lowId, Priority.LOW)
    assertEquals(listOf(highId, normalId, lowId), engine.queue.value.map { it.id })

    engine.resumeAll()
    for (id in listOf(highId, normalId, lowId)) assertEquals(JobStatus.COMPLETED, engine.awaitHistory(id).status)
    val order = h.nntp.fetchedIds().map { it.substringBefore(".bin") }.distinct()
    assertEquals(listOf("high", "normal", "low"), order)
    assertEquals(4, h.nntp.fetchedIds().takeWhile { it.startsWith("high") }.size, "one job downloads at a time")
  }

  @Test fun resumesAfterRestartReusingWrittenData() = runBlocking {
    val data = post("big.bin", randomBytes(200_000, 12), 5_000)
    val h = harness(AppSettings(servers = listOf(server("main", 0, connections = 1))))
    h.nntp.serve("main", data)
    h.nntp.delayMs = 15
    val first = h.engine()
    val id = first.addNzb("Restart", nzbBytes(data))
    withTimeout(10_000) { first.queue.first { q -> q.single().let { it.downloadedBytes * 3 > it.totalBytes } } }
    withTimeout(5_000) { while (!File(h.workDir, "$id/progress.json").isFile) delay(20) }
    assertTrue(File(h.workDir, "queue.json").isFile, "state is saved while downloading")
    first.stop()
    val fetchedBefore = h.nntp.fetches.size
    assertTrue(fetchedBefore < data.messageIds.size)

    h.nntp.delayMs = 0
    val second = h.engine()
    second.awaitReady()
    val resumed = second.queue.value.single()
    assertEquals(id, resumed.id)
    assertTrue(resumed.downloadedBytes > 0, "progress survives the restart")
    val item = second.awaitHistory(id)
    assertEquals(JobStatus.COMPLETED, item.status, item.failure.toString())
    assertContentEquals(data.data, File(item.path, "big.bin").readBytes())
    assertTrue(h.nntp.fetches.size <= data.messageIds.size + 1, "fetched ${h.nntp.fetches.size} articles")

    second.stop()
    val third = h.engine()
    third.awaitReady()
    assertEquals(listOf(id), third.history.value.map { it.id })
    assertTrue(third.queue.value.isEmpty())
  }

  @Test fun speedLimitIsRespected() = runBlocking {
    val data = post("limited.bin", randomBytes(300_000, 13), 10_000)
    val h = harness(AppSettings(servers = listOf(server("main", 0, connections = 4))))
    h.nntp.serve("main", data)
    val engine = h.engine()
    engine.setSpeedLimit(100_000)
    assertEquals(100_000L, h.settings.state.value.speedLimit)
    val started = System.currentTimeMillis()
    val id = engine.addNzb("Limited", nzbBytes(data))
    val item = engine.awaitHistory(id)
    val elapsed = System.currentTimeMillis() - started
    assertEquals(JobStatus.COMPLETED, item.status, item.failure.toString())
    // ~306 kB with a one second burst at 100 kB/s takes at least two seconds.
    assertTrue(elapsed in 1_500..10_000, "took $elapsed ms")
    assertEquals(100_000L, engine.status.value.speedLimit)
  }

  @Test fun removeCancelsAndDeletesFiles() = runBlocking {
    val data = post("data.bin", randomBytes(100_000, 14), 2_000)
    val h = harness(AppSettings(servers = listOf(server("main", 0, connections = 1))))
    h.nntp.serve("main", data)
    h.nntp.delayMs = 20
    val engine = h.engine()
    val id = engine.addNzb("Remove me", nzbBytes(data))
    val partial = File(h.workDir, "$id/incomplete/data.bin")
    withTimeout(5_000) { while (!partial.exists()) delay(10) }

    engine.remove(id)

    assertTrue(engine.queue.value.isEmpty())
    assertFalse(File(h.workDir, id).exists())
    val fetched = h.nntp.fetches.size
    delay(200)
    assertEquals(fetched, h.nntp.fetches.size)
    assertFalse(File(h.workDir, id).exists())
    assertTrue(engine.history.value.isEmpty())
  }

  @Test fun authErrorStopsServerAndReportsError() = runBlocking {
    val data = post("data.bin", randomBytes(30_000, 15), 5_000)
    val h = harness()
    h.nntp.serve("main", data)
    h.nntp.serve("backup", data)
    h.nntp.authFailures += "main"
    val engine = h.engine()
    val id = engine.addNzb("Auth", nzbBytes(data))
    val item = engine.awaitHistory(id)
    assertEquals(JobStatus.COMPLETED, item.status, item.failure.toString())
    assertTrue(h.nntp.fetches.all { it.first == "backup" })
    val error = assertNotNull(engine.status.value.lastError)
    assertEquals(MessageKey.LOGIN_FAILED_AT, error.key, error.toString())
    assertEquals("Server main", error.args[0].text)
  }

  @Test fun extractsWithPasswordFromJobName() = runBlocking {
    val archive = post("payload.fakearc", randomBytes(40_000, 16), 10_000)
    val extractor = FakeExtractor(password = "geheim")
    val h = harness(extractors = listOf(extractor))
    h.nntp.serve("main", archive)
    val engine = h.engine()
    val id = engine.addNzb("Secret {{geheim}}", nzbBytes(archive))
    val item = engine.awaitHistory(id)
    assertEquals(JobStatus.COMPLETED, item.status, item.failure.toString())
    assertEquals("Secret", item.name)
    assertEquals(listOf<String?>("geheim"), extractor.passwords.toList())
    val out = File(item.path)
    assertContentEquals(archive.data, File(out, "payload.out").readBytes())
    assertFalse(File(out, "payload.fakearc").exists(), "archive is deleted after extraction")
  }

  @Test fun wrongPasswordFails() = runBlocking {
    val archive = post("payload.fakearc", randomBytes(10_000, 17), 10_000)
    val h = harness(extractors = listOf(FakeExtractor(password = "geheim")))
    h.nntp.serve("main", archive)
    val engine = h.engine()
    val id = engine.addNzb("Secret", nzbBytes(archive, meta = mapOf("password" to "fout")))
    val item = engine.awaitHistory(id)
    assertEquals(JobStatus.FAILED, item.status)
    assertTrue(item.wrongPassword)
    assertEquals(MessageKey.PASSWORD_WRONG_OR_MISSING_FILE, item.failure?.key)
    assertEquals("payload.fakearc", item.failure?.args?.single()?.text)
    assertTrue(item.stages.any { it.step == Step.EXTRACT && !it.ok && it.detail.toString().contains("WRONG_PASSWORD") })
  }

  @Test fun setPasswordIsSavedAndSurvivesRestart() = runBlocking {
    val archive = post("payload.fakearc", randomBytes(10_000, 20), 5_000)
    val h = harness()
    val first = h.engine()
    first.pauseAll()
    val id = first.addNzb("Locked", nzbBytes(archive))
    assertEquals(null, first.queue.value.single().password)

    first.setPassword(id, "geheim")
    assertEquals("geheim", first.queue.value.single().password)
    first.stop()

    val second = h.engine()
    second.awaitReady()
    assertEquals("geheim", second.queue.value.single().password)
    second.setPassword(id, "")
    assertEquals(null, second.queue.value.single().password, "an empty password clears it")
    second.stop()

    val third = h.engine()
    third.awaitReady()
    assertEquals(null, third.queue.value.single().password)
  }

  @Test fun passwordSetWhileQueuedIsUsedForExtraction() = runBlocking {
    val archive = post("payload.fakearc", randomBytes(20_000, 21), 5_000)
    val extractor = FakeExtractor(password = "geheim")
    val h = harness(extractors = listOf(extractor))
    h.nntp.serve("main", archive)
    val engine = h.engine()
    engine.pauseAll()
    val id = engine.addNzb("Locked", nzbBytes(archive))

    engine.setPassword(id, "geheim")
    engine.resumeAll()
    val item = engine.awaitHistory(id)

    assertEquals(JobStatus.COMPLETED, item.status, item.failure.toString())
    assertEquals(listOf<String?>("geheim"), extractor.passwords.toList())
    assertContentEquals(archive.data, File(item.path, "payload.out").readBytes())
  }

  @Test fun retryWithPasswordExtractsWithoutDownloadingAgain() = runBlocking {
    val archive = post("payload.fakearc", randomBytes(30_000, 22), 5_000)
    val extractor = FakeExtractor(password = "geheim")
    val h = harness(extractors = listOf(extractor))
    h.nntp.serve("main", archive)
    val engine = h.engine()
    val id = engine.addNzb("Locked", nzbBytes(archive))
    val failed = engine.awaitHistory(id)
    assertEquals(JobStatus.FAILED, failed.status)
    assertTrue(failed.wrongPassword, failed.failure.toString())
    val fetched = h.nntp.fetches.size
    assertEquals(archive.messageIds.size, fetched)

    engine.retry(id, "geheim")
    val done = awaitStatus(engine, id, JobStatus.COMPLETED)

    assertEquals(fetched, h.nntp.fetches.size, "nothing is downloaded again")
    assertEquals(listOf(null, "geheim"), extractor.passwords.toList())
    assertFalse(done.wrongPassword)
    assertContentEquals(archive.data, File(done.path, "payload.out").readBytes())
    assertTrue(done.stages.any { it.step == Step.DOWNLOAD }, "the download step stays in the log")
  }

  @Test fun retryDownloadsAgainWhenTheFilesAreGone() = runBlocking {
    val archive = post("payload.fakearc", randomBytes(20_000, 23), 5_000)
    val extractor = FakeExtractor(password = "geheim")
    val h = harness(extractors = listOf(extractor))
    h.nntp.serve("main", archive)
    val engine = h.engine()
    val id = engine.addNzb("Locked", nzbBytes(archive))
    assertTrue(engine.awaitHistory(id).wrongPassword)
    assertTrue(File(h.workDir, "$id/incomplete/payload.fakearc").delete())

    engine.retry(id, "geheim")
    val done = awaitStatus(engine, id, JobStatus.COMPLETED)

    assertEquals(archive.messageIds.size * 2, h.nntp.fetches.size)
    assertContentEquals(archive.data, File(done.path, "payload.out").readBytes())
  }

  @Test fun passwordChangedDuringExtractionIsUsedForTheNextAttempt() = runBlocking {
    val archive = post("payload.fakearc", randomBytes(10_000, 24), 5_000)
    val inner = FakeExtractor(password = "geheim")
    val entered = CompletableDeferred<Unit>()
    val gate = CompletableDeferred<Unit>()
    val gated = object : ArchiveExtractor by inner {
      override suspend fun extract(firstVolume: File, destination: File, password: String?, progress: ProgressListener): ExtractResult {
        if (!entered.isCompleted) {
          entered.complete(Unit)
          gate.await()
        }
        return inner.extract(firstVolume, destination, password, progress)
      }
    }
    val h = Harness(tmp.root, AppSettings(servers = listOf(server("main", 0))), extractors = listOf(gated)).also { harnesses += it }
    h.nntp.serve("main", archive)
    val engine = h.engine()
    val id = engine.addNzb("Locked", nzbBytes(archive))
    withTimeout(10_000) { entered.await() }
    assertEquals(JobStatus.EXTRACTING, engine.queue.value.single().status)

    engine.setPassword(id, "geheim")
    gate.complete(Unit)
    val item = engine.awaitHistory(id)

    assertEquals(JobStatus.COMPLETED, item.status, item.failure.toString())
    assertEquals(listOf(null, "geheim"), inner.passwords.toList())
  }

  private suspend fun awaitStatus(engine: DownloadEngine, id: String, status: JobStatus) =
    withTimeout(10_000) {
      engine.history.first { list -> list.any { it.id == id && it.status == status } }
    }.first { it.id == id }

  @Test fun forcedJobDownloadsWhilePaused() = runBlocking {
    val normal = post("normal.bin", randomBytes(10_000, 18), 5_000)
    val forced = post("forced.bin", randomBytes(10_000, 19), 5_000)
    val h = harness()
    h.nntp.serve("main", normal, forced)
    val engine = h.engine()
    engine.pauseAll()
    val normalId = engine.addNzb("normal", nzbBytes(normal))
    val forcedId = engine.addNzb("forced", nzbBytes(forced), priority = Priority.FORCE)
    assertEquals(JobStatus.COMPLETED, engine.awaitHistory(forcedId).status)
    delay(200)
    assertEquals(listOf(normalId), engine.queue.value.map { it.id })
    assertTrue(h.nntp.fetchedIds().none { it.startsWith("normal") })
  }
}
