package nl.milzor.nzbplus.ui.queue

import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import nl.milzor.nzbplus.core.api.AppSettings
import nl.milzor.nzbplus.core.api.DuplicateMatch
import nl.milzor.nzbplus.core.api.HistoryItem
import nl.milzor.nzbplus.core.api.JobStatus
import nl.milzor.nzbplus.core.api.Priority
import nl.milzor.nzbplus.ui.format.Formats
import nl.milzor.nzbplus.ui.preview.FakeDownloadManager
import nl.milzor.nzbplus.ui.preview.FakeSettingsRepository
import nl.milzor.nzbplus.ui.text.XmlStrings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.w3c.dom.Element

@OptIn(ExperimentalCoroutinesApi::class)
class DuplicatesUiTest {
  private val completedAt = LocalDateTime.of(2026, 12, 20, 14, 5).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
  private val earlier = HistoryItem("h1", "Plain.Small", JobStatus.COMPLETED, totalBytes = 10, completedAt = completedAt)
  private val dm = FakeDownloadManager(initialQueue = emptyList(), initialHistory = listOf(earlier))
  private val prompts = DuplicatePrompts()
  private val options = AddNzbOptions("", "", Priority.NORMAL, "")

  @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

  @After fun tearDown() = Dispatchers.resetMain()

  private fun viewModel(settings: AppSettings = AppSettings()) = QueueViewModel(dm, FakeSettingsRepository(settings), prompts)

  @Test
  fun duplicateIsOnlyAddedAfterConfirmation() = runTest {
    val vm = viewModel()
    vm.setPending(listOf(PendingNzb("u1", "plain-small.nzb")))
    vm.addPending(options) { ByteArray(5) }

    val question = prompts.question.value
    assertNotNull("the question is shown", question)
    val item = question!!.items.single()
    assertEquals("plain-small", item.name)
    assertEquals(DuplicateMatch.Where.HISTORY, item.match.where)
    assertEquals(completedAt, item.match.completedAt)
    assertTrue("nothing is added while the question is open", dm.queue.value.isEmpty())

    prompts.answer(question, addAnyway = false)
    assertNull(prompts.question.value)
    assertTrue("cancel adds nothing", dm.queue.value.isEmpty())

    vm.setPending(listOf(PendingNzb("u1", "plain-small.nzb")))
    vm.addPending(options) { ByteArray(5) }
    prompts.answer(prompts.question.value!!, addAnyway = true)
    assertEquals(listOf("plain-small"), dm.queue.value.map { it.name })
    assertEquals(QueueEvent.Added(1), vm.events.first())
  }

  @Test
  fun otherFilesAreAddedRightAwayAndOneQuestionListsTheDuplicates() = runTest {
    dm.addNzb("Queued.One", ByteArray(1))
    val vm = viewModel()
    vm.setPending(listOf(PendingNzb("a", "New.nzb"), PendingNzb("b", "Plain.Small.nzb"), PendingNzb("c", "queued one.nzb")))
    vm.addPending(options) { ByteArray(5) }

    assertEquals(listOf("Queued.One", "New"), dm.queue.value.map { it.name })
    assertEquals(QueueEvent.Added(1), vm.events.first())
    val question = prompts.question.value!!
    assertEquals(listOf("Plain.Small", "queued one"), question.items.map { it.name })
    assertEquals(DuplicateMatch.Where.QUEUE, question.items[1].match.where)
    prompts.answer(question, addAnyway = false)
    assertEquals(2, dm.queue.value.size)
  }

  @Test
  fun noCheckWhenWarningIsOff() = runTest {
    val vm = viewModel(AppSettings(warnDuplicates = false))
    vm.setPending(listOf(PendingNzb("u1", "Plain.Small.nzb")))
    vm.addPending(options) { ByteArray(5) }

    assertNull(prompts.question.value)
    assertEquals(listOf("Plain.Small"), dm.queue.value.map { it.name })
    assertTrue(dm.calls.none { it.startsWith("findDuplicate") })
  }

  @Test
  fun dialogTextsInEnglishAndDutch() {
    val en = XmlStrings.of("en")
    val nl = XmlStrings.of("nl")
    val done = DuplicateMatch(DuplicateMatch.Where.HISTORY, "Plain.Small", completedAt, JobStatus.COMPLETED, byContent = true)
    val failed = done.copy(status = JobStatus.FAILED)
    val queued = DuplicateMatch(DuplicateMatch.Where.QUEUE, "Plain.Small", null, JobStatus.DOWNLOADING, byContent = false)
    val enDate = Formats(en).dateTime(completedAt)

    assertEquals("Already downloaded", en.get(DuplicateTexts.title(done)))
    assertEquals("You downloaded “Plain.Small” on $enDate. Add it again?", DuplicateTexts.message(done, en, Formats(en)))
    assertTrue(DuplicateTexts.message(failed, en, Formats(en)).contains("failed"))
    assertEquals("Previously failed", en.get(DuplicateTexts.title(failed)))
    assertEquals("“Plain.Small” is already in the queue. Add it again?", DuplicateTexts.message(queued, en, Formats(en)))
    assertEquals("Al gedownload", nl.get(DuplicateTexts.title(done)))
    assertEquals(
      "Je hebt “Plain.Small” op ${Formats(nl).dateTime(completedAt)} gedownload. Opnieuw toevoegen?",
      DuplicateTexts.message(done, nl, Formats(nl)),
    )
    assertEquals("Staat al in de wachtrij als “Plain.Small”", DuplicateTexts.detail(queued, nl, Formats(nl)))
  }

  /** XmlStrings falls back to English, so check the translations file by file. */
  @Test
  fun everyDuplicateStringIsTranslatedWithTheSamePlaceholders() {
    val res = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }
    fun read(dir: String): Map<String, String> {
      val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(res, "$dir/strings_duplicates.xml"))
      val nodes = doc.documentElement.childNodes
      return (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }.associate { it.getAttribute("name") to it.textContent }
    }
    fun placeholders(text: String) = Regex("""%\d+\$[sd]""").findAll(text).map { it.value }.toSet()
    val english = read("values")
    for (lang in listOf("nl", "de", "fr")) {
      val translated = read("values-$lang")
      assertEquals("keys in values-$lang", english.keys, translated.keys)
      for ((name, text) in english) assertEquals("$name in $lang", placeholders(text), placeholders(translated.getValue(name)))
    }
  }
}
