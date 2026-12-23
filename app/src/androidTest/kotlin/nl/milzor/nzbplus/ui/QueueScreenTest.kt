package nl.milzor.nzbplus.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import nl.milzor.nzbplus.R
import nl.milzor.nzbplus.core.api.JobStatus
import nl.milzor.nzbplus.ui.preview.FakeDownloadManager
import nl.milzor.nzbplus.ui.preview.FakeServerTester
import nl.milzor.nzbplus.ui.preview.FakeSettingsRepository
import nl.milzor.nzbplus.ui.preview.SampleData
import nl.milzor.nzbplus.ui.queue.QueueAction
import nl.milzor.nzbplus.ui.queue.QueueScreen
import nl.milzor.nzbplus.ui.theme.NzbTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class QueueScreenTest {
  @get:Rule val compose = createComposeRule()

  // Texts come from the resources, so the test passes in every device language.
  private val res = InstrumentationRegistry.getInstrumentation().targetContext.resources

  private fun str(id: Int, vararg args: Any): String = res.getString(id, *args)

  @Test
  fun emptyQueueShowsWelcomeAndAddButton() {
    var addClicks = 0
    compose.setContent { NzbTheme { QueueScreen(queue = emptyList(), onAction = {}, onAddNzb = { addClicks++ }) } }

    compose.onNodeWithText(str(R.string.welcome)).assertIsDisplayed()
    compose.onNodeWithText(str(R.string.action_add_nzb)).performClick()
    assertEquals(1, addClicks)
  }

  @Test
  fun queueShowsJobsAndSendsActions() {
    val actions = mutableListOf<QueueAction>()
    compose.setContent { NzbTheme { QueueScreen(queue = SampleData.queue, onAction = { actions += it }, onAddNzb = {}) } }

    compose.onNodeWithText(str(R.string.status_downloading)).assertIsDisplayed()
    compose.onNodeWithText(res.getQuantityString(R.plurals.missing_articles, 37, 37)).assertIsDisplayed()
    compose.onNodeWithText(java.text.NumberFormat.getPercentInstance(res.configuration.locales[0]).format(0.47)).assertIsDisplayed()

    compose.onAllNodesWithContentDescription(str(R.string.action_pause)).onFirst().performClick()
    assertEquals(QueueAction.Pause("q1"), actions.single())
  }

  @Test
  fun deleteAsksForConfirmation() {
    val actions = mutableListOf<QueueAction>()
    val item = SampleData.queue.first()
    compose.setContent { NzbTheme { QueueScreen(queue = listOf(item), onAction = { actions += it }, onAddNzb = {}) } }

    compose.onNodeWithContentDescription(str(R.string.action_more, item.name)).performClick()
    compose.onNodeWithText(str(R.string.action_delete)).performClick()
    compose.onNodeWithText(str(R.string.delete_job_title)).assertIsDisplayed()
    assertTrue(actions.isEmpty())
    compose.onNodeWithText(str(R.string.action_delete)).performClick()
    assertEquals(QueueAction.Delete(item.id, deleteFiles = true), actions.single())
  }

  @Test
  fun appPausesThroughHeaderAndNavigatesToHistory() {
    val dm = FakeDownloadManager()
    compose.setContent {
      NzbTheme { NzbPlusApp(UiDependencies(dm, FakeSettingsRepository(), FakeServerTester(delayMillis = 0))) }
    }

    // Text button on phones and wide screens, icon button with a description in between.
    compose.onNode(hasText(str(R.string.action_pause_all)) or hasContentDescription(str(R.string.action_pause_all))).performClick()
    compose.waitUntil { dm.status.value.paused }

    compose.onNodeWithText(str(R.string.nav_history)).performClick()
    compose.onNodeWithText(str(R.string.history_clear_all)).assertIsDisplayed()
    assertTrue(dm.history.value.any { it.status == JobStatus.FAILED })
  }
}
