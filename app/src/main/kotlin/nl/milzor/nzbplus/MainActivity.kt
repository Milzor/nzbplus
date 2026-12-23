package nl.milzor.nzbplus

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import nl.milzor.nzbplus.ui.NzbPlusApp
import nl.milzor.nzbplus.ui.UiDependencies
import nl.milzor.nzbplus.ui.preview.FakeDownloadManager
import nl.milzor.nzbplus.ui.preview.FakeServerTester
import nl.milzor.nzbplus.ui.preview.FakeSettingsRepository
import nl.milzor.nzbplus.ui.theme.NzbTheme

// UI branch only: runs the UI against the fakes. The android branch replaces this with the real AppContainer.
class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent { NzbTheme { NzbPlusApp(FakeDeps) } }
  }

  private companion object {
    // Survives rotation so the simulated downloads keep going.
    val FakeDeps by lazy {
      UiDependencies(
        downloadManager = FakeDownloadManager(CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)),
        settings = FakeSettingsRepository(),
        serverTester = FakeServerTester(),
      )
    }
  }
}
