package nl.milzor.nzbplus.ui.preview

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import nl.milzor.nzbplus.core.api.MessageKey
import nl.milzor.nzbplus.core.api.UserMessage
import nl.milzor.nzbplus.HistoryKey
import nl.milzor.nzbplus.QueueKey
import nl.milzor.nzbplus.SettingsKey
import nl.milzor.nzbplus.TopLevelKey
import nl.milzor.nzbplus.core.api.AppSettings
import nl.milzor.nzbplus.core.api.GlobalStatus
import nl.milzor.nzbplus.core.api.QueueItem
import nl.milzor.nzbplus.core.api.ServerConfig
import nl.milzor.nzbplus.core.api.ServerTestResult
import nl.milzor.nzbplus.ui.queue.AddNzbDialogContent
import nl.milzor.nzbplus.ui.queue.PendingNzb
import nl.milzor.nzbplus.ui.settings.ServerDialogContent
import nl.milzor.nzbplus.ui.NzbPlusScaffold
import nl.milzor.nzbplus.ui.history.HistoryScreen
import nl.milzor.nzbplus.ui.queue.QueueScreen
import nl.milzor.nzbplus.ui.settings.ServerTestState
import nl.milzor.nzbplus.ui.settings.SettingsActions
import nl.milzor.nzbplus.ui.settings.SettingsScreen
import nl.milzor.nzbplus.ui.status.StatusHeader
import nl.milzor.nzbplus.ui.theme.NzbTheme

// Galaxy Tab A9+ is 1200x1920 px at 240 dpi: 800x1280 dp.
private const val TabletPortrait = "spec:width=800dp,height=1280dp,dpi=240"
private const val TabletLandscape = "spec:width=1280dp,height=800dp,dpi=240,orientation=landscape"

@Preview(name = "Tablet staand", device = TabletPortrait, showSystemUi = true)
@Preview(name = "Tablet liggend", device = TabletLandscape, showSystemUi = true)
@Preview(name = "Telefoon", device = Devices.PHONE, showSystemUi = true)
annotation class FormFactorPreviews

private const val PreviewNow = 1_798_034_700_000L

private object NoSettingsActions : SettingsActions {
  override fun saveServer(server: ServerConfig) = Unit
  override fun removeServer(id: String) = Unit
  override fun setServerEnabled(id: String, enabled: Boolean) = Unit
  override fun testServer(server: ServerConfig) = Unit
  override fun resetServerTest() = Unit
  override fun addCategory(name: String, folder: String) = Unit
  override fun removeCategory(name: String) = Unit
  override fun pickFolder() = Unit
  override fun resetFolder() = Unit
  override fun setDeleteArchives(value: Boolean) = Unit
  override fun setDeletePar2(value: Boolean) = Unit
  override fun setWifiOnly(value: Boolean) = Unit
  override fun setMaxRetries(value: Int) = Unit
  override fun pickWatchFolder() = Unit
  override fun clearWatchFolder() = Unit
  override fun setWatchInterval(seconds: Int) = Unit
  override fun scanWatchFolder() = Unit
}

@Composable
private fun PreviewShell(
  current: TopLevelKey,
  queue: List<QueueItem> = SampleData.queue,
  status: GlobalStatus = SampleData.status,
  content: @Composable () -> Unit,
) {
  NzbTheme {
    NzbPlusScaffold(
      current = current,
      onSelect = {},
      queueSize = queue.size,
      header = {
        StatusHeader(
          status = status,
          onPauseAll = {},
          onResumeAll = {},
          onSetSpeedLimit = {},
          nowMillis = { PreviewNow },
        )
      },
      content = content,
    )
  }
}

@FormFactorPreviews
@Composable
fun QueuePreview() {
  PreviewShell(QueueKey) { QueueScreen(queue = SampleData.queue, onAction = {}, onAddNzb = {}) }
}

@FormFactorPreviews
@Composable
fun EmptyQueuePreview() {
  PreviewShell(QueueKey, queue = emptyList(), status = GlobalStatus(freeSpaceBytes = SampleData.status.freeSpaceBytes)) {
    QueueScreen(queue = emptyList(), onAction = {}, onAddNzb = {})
  }
}

@Preview(name = "Gepauzeerd met fout", device = TabletPortrait, showSystemUi = true)
@Composable
fun PausedWithErrorPreview() {
  val status =
    SampleData.status.copy(
      paused = true,
      speed = 0,
      speedLimit = 10L * 1024 * 1024,
      lastError = UserMessage.of(MessageKey.LOGIN_FAILED_AT, "news.example-usenet.nl", "481 Authentication failed"),
    )
  PreviewShell(QueueKey, status = status) {
    QueueScreen(queue = SampleData.queue.map { if (it.speed > 0) it.copy(speed = 0, etaSeconds = null) else it }, onAction = {}, onAddNzb = {})
  }
}

@FormFactorPreviews
@Composable
fun HistoryPreview() {
  PreviewShell(HistoryKey) {
    HistoryScreen(
      history = SampleData.history,
      onRetry = {},
      onDelete = { _, _ -> },
      onClearAll = {},
      nowMillis = PreviewNow,
      initiallyExpanded = setOf("h2"),
    )
  }
}

@FormFactorPreviews
@Composable
fun SettingsPreview() {
  PreviewShell(SettingsKey) {
    SettingsScreen(settings = SampleData.settings, serverTest = ServerTestState.Idle, actions = NoSettingsActions)
  }
}

@Preview(name = "Instellingen leeg", device = Devices.PHONE, showSystemUi = true)
@Composable
fun EmptySettingsPreview() {
  PreviewShell(SettingsKey) {
    SettingsScreen(settings = AppSettings(), serverTest = ServerTestState.Idle, actions = NoSettingsActions)
  }
}

@Preview(name = "Server bewerken", widthDp = 640, heightDp = 900, showBackground = true, backgroundColor = 0xFF0F1B2D)
@Composable
fun ServerDialogPreview() {
  NzbTheme {
    ServerDialogContent(
      initial = SampleData.settings.servers.first(),
      testState = ServerTestState.Done(ServerTestResult(true, UserMessage.of(MessageKey.CONNECTED_LOGGED_IN))),
      onTest = {},
      onDismiss = {},
      onSave = {},
    )
  }
}

@Preview(name = "NZB toevoegen", widthDp = 560, heightDp = 620, showBackground = true, backgroundColor = 0xFF0F1B2D)
@Composable
fun AddNzbDialogPreview() {
  NzbTheme {
    AddNzbDialogContent(
      files = listOf(PendingNzb("content://demo/1", "Big.Buck.Bunny.2008.2160p.nzb")),
      categories = SampleData.settings.categories,
      onDismiss = {},
      onConfirm = {},
    )
  }
}
