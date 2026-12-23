package nl.milzor.nzbplus.ui

import nl.milzor.nzbplus.core.api.UserMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import nl.milzor.nzbplus.core.api.HistoryItem
import nl.milzor.nzbplus.core.api.JobStatus
import nl.milzor.nzbplus.core.api.Priority
import nl.milzor.nzbplus.ui.history.HistoryEvent
import nl.milzor.nzbplus.ui.history.HistoryViewModel
import nl.milzor.nzbplus.ui.preview.FakeDownloadManager
import nl.milzor.nzbplus.ui.preview.FakeSettingsRepository
import nl.milzor.nzbplus.ui.queue.AddNzbOptions
import nl.milzor.nzbplus.ui.queue.PendingNzb
import nl.milzor.nzbplus.ui.queue.QueueAction
import nl.milzor.nzbplus.ui.queue.QueueEvent
import nl.milzor.nzbplus.ui.queue.QueueViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class QueueViewModelTest {
  private val dm = FakeDownloadManager(initialQueue = emptyList(), initialHistory = emptyList())
  private lateinit var viewModel: QueueViewModel

  @Before
  fun setUp() {
    Dispatchers.setMain(UnconfinedTestDispatcher())
    viewModel = QueueViewModel(dm, FakeSettingsRepository())
  }

  @After
  fun tearDown() = Dispatchers.resetMain()

  @Test
  fun singleFileUsesEditedNameAndOptions() = runTest {
    viewModel.setPending(listOf(PendingNzb("content://x/1", "Origineel.nzb")))
    viewModel.addPending(AddNzbOptions("Nieuwe naam", "films", Priority.HIGH, "geheim")) { ByteArray(5) }

    val item = dm.queue.value.single()
    assertEquals("Nieuwe naam", item.name)
    assertEquals("films", item.category)
    assertEquals(Priority.HIGH, item.priority)
    assertEquals("geheim", item.password)
    assertTrue(viewModel.pending.value.isEmpty())
    assertEquals(QueueEvent.Added(1), viewModel.events.first())
  }

  @Test
  fun multipleFilesKeepTheirOwnNamesAndReportFailures() = runTest {
    viewModel.setPending(listOf(PendingNzb("u1", "Een.nzb"), PendingNzb("u2", "Twee.nzb"), PendingNzb("bad", "Kapot.nzb")))
    viewModel.addPending(AddNzbOptions("genegeerd", "", Priority.NORMAL, "")) { uri ->
      if (uri == "bad") error("weg") else ByteArray(5)
    }

    assertEquals(listOf("Een", "Twee"), dm.queue.value.map { it.name })
    assertEquals(null, dm.queue.value.first().password)
    assertEquals(QueueEvent.AddFailed("Kapot", UserMessage.text("weg")), viewModel.events.first())
    assertEquals(QueueEvent.Added(2), viewModel.events.first())
  }

  @Test
  fun actionsReachTheDownloadManager() = runTest {
    val id = dm.addNzb("A", ByteArray(1))
    viewModel.onAction(QueueAction.Pause(id))
    viewModel.onAction(QueueAction.SetPriority(id, Priority.LOW))
    viewModel.onAction(QueueAction.Delete(id, deleteFiles = false))
    assertEquals(listOf("addNzb:A", "pause:$id", "priority:$id:LOW", "remove:$id:false"), dm.calls)
  }

  @Test
  fun setPasswordActionSetsAndClearsThePassword() = runTest {
    val id = dm.addNzb("Versleuteld", ByteArray(1))
    viewModel.onAction(QueueAction.SetPassword(id, "geheim"))
    assertEquals("geheim", viewModel.queue.value.single().password)

    viewModel.onAction(QueueAction.SetPassword(id, ""))
    assertEquals(null, viewModel.queue.value.single().password)
    assertEquals(listOf("addNzb:Versleuteld", "password:$id:geheim", "password:$id:null"), dm.calls)
  }

  @Test
  fun historyRetryWithPasswordPassesThePassword() = runTest {
    val failed = HistoryItem(
      id = "h1",
      name = "Versleuteld",
      status = JobStatus.FAILED,
      totalBytes = 10,
      completedAt = 0,
      failMessage = "Wachtwoord onjuist of ontbreekt",
      wrongPassword = true,
    )
    val history = FakeDownloadManager(initialQueue = emptyList(), initialHistory = listOf(failed))
    val historyViewModel = HistoryViewModel(history)

    historyViewModel.retryWithPassword(failed, "geheim")

    assertEquals(listOf("retry:h1:geheim"), history.calls)
    assertEquals("geheim", history.queue.value.single().password)
    assertEquals(HistoryEvent.Retried("Versleuteld"), historyViewModel.events.first())
  }

  @Test
  fun nameFromFileStripsExtension() {
    assertEquals("Film.2024", QueueViewModel.nameFromFile("Film.2024.nzb"))
    assertEquals("NZB", QueueViewModel.nameFromFile(".nzb"))
  }
}
