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

  @Test
  fun emptyQueueShowsWelcomeAndAddButton() {
    var addClicks = 0
    compose.setContent { NzbTheme { QueueScreen(queue = emptyList(), onAction = {}, onAddNzb = { addClicks++ }) } }

    compose.onNodeWithText("Welkom bij deze fantastisch nzb+ app, eikel!").assertIsDisplayed()
    compose.onNodeWithText("NZB toevoegen").performClick()
    assertEquals(1, addClicks)
  }

  @Test
  fun queueShowsJobsAndSendsActions() {
    val actions = mutableListOf<QueueAction>()
    compose.setContent { NzbTheme { QueueScreen(queue = SampleData.queue, onAction = { actions += it }, onAddNzb = {}) } }

    compose.onNodeWithText("Downloaden").assertIsDisplayed()
    compose.onNodeWithText("37 artikelen ontbreken").assertIsDisplayed()
    compose.onNodeWithText("47%").assertIsDisplayed()

    compose.onAllNodesWithContentDescription("Pauzeren").onFirst().performClick()
    assertEquals(QueueAction.Pause("q1"), actions.single())
  }

  @Test
  fun deleteAsksForConfirmation() {
    val actions = mutableListOf<QueueAction>()
    val item = SampleData.queue.first()
    compose.setContent { NzbTheme { QueueScreen(queue = listOf(item), onAction = { actions += it }, onAddNzb = {}) } }

    compose.onNodeWithContentDescription("Acties voor ${item.name}").performClick()
    compose.onNodeWithText("Verwijderen").performClick()
    compose.onNodeWithText("Taak verwijderen?").assertIsDisplayed()
    assertTrue(actions.isEmpty())
    compose.onNodeWithText("Verwijderen").performClick()
    assertEquals(QueueAction.Delete(item.id, deleteFiles = true), actions.single())
  }

  @Test
  fun appPausesThroughHeaderAndNavigatesToHistory() {
    val dm = FakeDownloadManager()
    compose.setContent {
      NzbTheme { NzbPlusApp(UiDependencies(dm, FakeSettingsRepository(), FakeServerTester(delayMillis = 0))) }
    }

    // Text button on phones and wide screens, icon button with a description in between.
    compose.onNode(hasText("Alles pauzeren") or hasContentDescription("Alles pauzeren")).performClick()
    compose.waitUntil { dm.status.value.paused }

    compose.onNodeWithText("Geschiedenis").performClick()
    compose.onNodeWithText("Alles wissen").assertIsDisplayed()
    assertTrue(dm.history.value.any { it.status == JobStatus.FAILED })
  }
}
