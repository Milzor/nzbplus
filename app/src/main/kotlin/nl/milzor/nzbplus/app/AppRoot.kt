package nl.milzor.nzbplus.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import nl.milzor.nzbplus.R

/**
 * Placeholder root. The coordinator replaces the body with
 * `NzbPlusApp(UiDependencies(container.downloadManager, container.settings, container.serverTester))`.
 */
@Composable
fun AppRoot(container: AppContainer) {
  val queue by container.downloadManager.queue.collectAsStateWithLifecycle()
  Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
    Box(modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), contentAlignment = Alignment.Center) {
      Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
          text = stringResource(R.string.welcome),
          style = MaterialTheme.typography.headlineMedium,
          textAlign = TextAlign.Center,
        )
        queue.forEach { item ->
          Text(text = "${item.name} · ${item.status}", style = MaterialTheme.typography.bodyMedium)
          LinearProgressIndicator(progress = { item.progress }, modifier = Modifier.fillMaxWidth(0.6f))
        }
      }
    }
  }
}
