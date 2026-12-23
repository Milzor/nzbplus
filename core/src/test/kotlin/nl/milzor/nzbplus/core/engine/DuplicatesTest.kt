package nl.milzor.nzbplus.core.engine

import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import nl.milzor.nzbplus.core.api.AppSettings
import nl.milzor.nzbplus.core.api.DuplicateMatch.Where
import nl.milzor.nzbplus.core.api.HistoryItem
import nl.milzor.nzbplus.core.api.JobStatus
import nl.milzor.nzbplus.core.model.NzbDocument
import nl.milzor.nzbplus.core.nzb.SaxNzbParser
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DuplicatesTest {
  @get:Rule val tmp = TemporaryFolder()

  private val harnesses = mutableListOf<Harness>()

  private fun harness(settings: AppSettings = AppSettings(servers = listOf(server("main", 0)))) =
    Harness(tmp.root, settings).also { harnesses += it }

  @After fun tearDown() = harnesses.forEach { it.close() }

  private fun sax(xml: String): NzbDocument = SaxNzbParser().parse(xml.byteInputStream())

  // ---------------------------------------------------------------- fingerprint and name

  @Test fun fingerprintIsStableAcrossReformattedNzbs() {
    val pretty = sax(
      """
      <?xml version="1.0" encoding="UTF-8"?>
      <nzb xmlns="http://www.newzbin.com/DTD/2003/nzb">
        <head><meta type="title">Show</meta></head>
        <file poster="a" date="1700000000" subject="&quot;show.rar&quot; yEnc (1/2)">
          <groups><group>alt.binaries.test</group></groups>
          <segments>
            <segment bytes="100" number="1">one@example</segment>
            <segment bytes="100" number="2">two@example</segment>
          </segments>
        </file>
        <file poster="a" date="1700000000" subject="&quot;show.par2&quot; yEnc (1/1)">
          <groups><group>alt.binaries.test</group></groups>
          <segments><segment bytes="10" number="1">par@example</segment></segments>
        </file>
      </nzb>
      """.trimIndent(),
    )
    // Other order, other subjects, poster and groups, brackets, a repeated segment, all on one line.
    val compact = sax(
      "<nzb><file poster=\"b\" date=\"1\" subject=\"par\"><groups><group>a.b.c</group></groups><segments>" +
        "<segment bytes=\"10\" number=\"1\">&lt;par@example&gt;</segment></segments></file>" +
        "<file poster=\"b\" date=\"1\" subject=\"other\"><groups><group>a.b.c</group></groups><segments>" +
        "<segment bytes=\"99\" number=\"7\">two@example</segment><segment bytes=\"99\" number=\"3\">one@example</segment>" +
        "<segment bytes=\"99\" number=\"3\">one@example</segment></segments></file></nzb>",
    )
    val other = sax(
      "<nzb><file poster=\"b\" date=\"1\" subject=\"x\"><groups><group>a.b.c</group></groups><segments>" +
        "<segment bytes=\"10\" number=\"1\">one@example</segment><segment bytes=\"10\" number=\"2\">three@example</segment>" +
        "</segments></file></nzb>",
    )

    val fp = assertNotNull(Duplicates.fingerprint(pretty))
    assertEquals(64, fp.length)
    assertEquals(fp, Duplicates.fingerprint(compact))
    assertNotEquals(fp, Duplicates.fingerprint(other))
    assertNull(Duplicates.fingerprint(NzbDocument(files = emptyList())))
  }

  @Test fun normalizedNameIgnoresCaseExtensionPasswordAndPunctuation() {
    val expected = "my show s01e01 1080p"
    assertEquals(expected, Duplicates.normalizedName("My.Show.S01E01.1080p.nzb"))
    assertEquals(expected, Duplicates.normalizedName("my show_s01e01-1080p {{secret}}.NZB"))
    assertEquals(expected, Duplicates.normalizedName("  My  Show (S01E01) [1080p].nzb.gz"))
    assertNotEquals(expected, Duplicates.normalizedName("My.Show.S01E02.1080p"))
  }

  @Test fun bestPrefersContentThenQueueThenCompleted() {
    fun c(where: Where, name: String, status: JobStatus, fp: String?) =
      Duplicates.Candidate(where, name, if (where == Where.QUEUE) null else 1L, status, fp, Duplicates.normalizedName(name))
    val byName = c(Where.QUEUE, "Show", JobStatus.QUEUED, "other")
    val failed = c(Where.HISTORY, "Renamed failed", JobStatus.FAILED, "fp")
    val done = c(Where.HISTORY, "Renamed done", JobStatus.COMPLETED, "fp")

    val match = assertNotNull(Duplicates.best("fp", "show", listOf(byName, failed, done)))
    assertEquals("Renamed done", match.name)
    assertTrue(match.byContent)
    assertEquals(JobStatus.FAILED, Duplicates.best("fp", "show", listOf(byName, failed))?.status)
    val nameOnly = assertNotNull(Duplicates.best("new", "show", listOf(byName, failed)))
    assertEquals(Where.QUEUE, nameOnly.where)
    assertEquals(false, nameOnly.byContent)
    assertNull(Duplicates.best("new", "something else", listOf(byName, failed, done)))
  }

  // ---------------------------------------------------------------- the engine

  @Test fun findsAJobInTheQueueByContentAndByName() = runBlocking {
    val data = post("data.bin", randomBytes(20_000, 1), 5_000)
    val h = harness()
    val engine = h.engine()
    engine.pauseAll()
    engine.addNzb("Some.Show.S01E01.nzb", nzbBytes(data))

    val reformatted = NzbDocument(files = listOf(data.file.copy(subject = "renamed", segments = data.file.segments.reversed())))
    val byContent = assertNotNull(engine.findDuplicate(jsonNzb(reformatted), "Totally different"))
    assertEquals(Where.QUEUE, byContent.where)
    assertEquals("Some.Show.S01E01", byContent.name)
    assertTrue(byContent.byContent)
    assertNull(byContent.completedAt)
    assertEquals(JobStatus.QUEUED, byContent.status)

    val other = post("other.bin", randomBytes(20_000, 2), 5_000)
    val byName = assertNotNull(engine.findDuplicate(nzbBytes(other), "some show s01e01 {{pw}}.nzb"))
    assertEquals(false, byName.byContent)
    assertNull(engine.findDuplicate(nzbBytes(other), "Another show"))
    assertNull(engine.findDuplicate("not an nzb".toByteArray(), "Another show"), "unparsable nzb is compared by name only")
  }

  @Test fun findsCompletedAndFailedHistoryAndSurvivesARestart() = runBlocking {
    val good = post("good.bin", randomBytes(20_000, 3), 5_000)
    val bad = post("bad.bin", randomBytes(20_000, 4), 5_000)
    val h = harness()
    h.nntp.serve("main", good)
    h.nntp.serve("main", bad, except = setOf(bad.messageIds[1]))
    val first = h.engine()
    val goodId = first.addNzb("Good", nzbBytes(good))
    val done = first.awaitHistory(goodId)
    assertEquals(JobStatus.COMPLETED, done.status)
    val badId = first.addNzb("Bad", nzbBytes(bad))
    assertEquals(JobStatus.FAILED, first.awaitHistory(badId).status)

    val completed = assertNotNull(first.findDuplicate(nzbBytes(good), "New name"))
    assertEquals(Where.HISTORY, completed.where)
    assertEquals("Good", completed.name)
    assertEquals(done.completedAt, completed.completedAt)
    assertTrue(completed.byContent)
    val failed = assertNotNull(first.findDuplicate(nzbBytes(bad), "Whatever"))
    assertEquals(JobStatus.FAILED, failed.status)
    assertTrue(failed.byContent)

    first.stop()
    val second = h.engine()
    second.awaitReady()
    assertEquals("Good", second.findDuplicate(nzbBytes(good), "New name")?.name, "fingerprint is persisted in history.json")
    assertEquals(true, second.findDuplicate(nzbBytes(bad), "Whatever")?.byContent)

    // A failed job that is retried is a queue duplicate again.
    second.pauseAll()
    second.retry(badId)
    assertEquals(Where.QUEUE, second.findDuplicate(nzbBytes(bad), "Whatever")?.where)
  }

  @Test fun oldPersistedStateWithoutTheNewFieldsStillLoads() = runBlocking {
    val queued = post("queued.bin", randomBytes(20_000, 5), 5_000)
    val h = harness()
    val work = h.workDir
    File(work, "nzo_old").mkdirs()
    File(work, "nzo_old/nzb.json").writeBytes(nzbBytes(queued))
    // queue.json and history.json as written before duplicate detection existed.
    File(work, "queue.json").writeText("""{"paused":true,"jobs":[{"id":"nzo_old","name":"Old queued","addedAt":5}]}""")
    File(work, "history.json").writeText(
      """[{"item":{"id":"nzo_done","name":"Old.Download.2023","status":"COMPLETED","totalBytes":10,"completedAt":1700000000000}}]""",
    )
    val engine = h.engine()
    engine.awaitReady()
    assertEquals(listOf("nzo_old"), engine.queue.value.map { it.id })
    assertEquals(listOf("nzo_done"), engine.history.value.map { it.id })

    val queueMatch = assertNotNull(engine.findDuplicate(nzbBytes(queued), "x"), "fingerprint is computed for old queue jobs")
    assertTrue(queueMatch.byContent)
    assertEquals(Where.QUEUE, queueMatch.where)

    val other = post("other.bin", randomBytes(20_000, 6), 5_000)
    val legacy = assertNotNull(engine.findDuplicate(nzbBytes(other), "old download 2023.nzb"), "old history matches by name")
    assertEquals(Where.HISTORY, legacy.where)
    assertEquals(false, legacy.byContent)
    assertEquals(1700000000000, legacy.completedAt)

    // Round trip: what this version writes reads back with the new fields.
    engine.stop()
    val store = EngineStore(work)
    val meta = store.readQueue().jobs.single()
    assertNotNull(meta.fingerprint)
    assertEquals("old queued", meta.dupeName)
    val entry = HistoryEntry(
      HistoryItem("h", "H", JobStatus.COMPLETED, totalBytes = 1, completedAt = 2), fingerprint = "abc", dupeName = "h",
    )
    store.writeHistory(listOf(entry))
    assertEquals(listOf(entry), store.readHistory())
  }

  private fun jsonNzb(doc: NzbDocument): ByteArray =
    kotlinx.serialization.json.Json.encodeToString(NzbDocument.serializer(), doc).toByteArray()
}
