package nl.milzor.nzbplus.ui.play

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import nl.milzor.nzbplus.R
import androidx.compose.ui.res.stringResource

/** Amber strip above every screen while demo mode is on, so nobody mistakes the simulation for real downloads. */
@Composable
fun DemoBanner(play: PlayPort, modifier: Modifier = Modifier) {
  val demo by play.demoMode.collectAsStateWithLifecycle()
  if (!demo) return
  Surface(color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary, modifier = modifier.fillMaxWidth()) {
    Row(
      Modifier
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
        .padding(start = 16.dp, end = 8.dp)
        .semantics { liveRegion = LiveRegionMode.Polite },
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Icon(Icons.Outlined.Science, null, Modifier.size(18.dp))
      Spacer(Modifier.width(8.dp))
      Text(
        stringResource(R.string.demo_banner),
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.weight(1f).padding(vertical = 8.dp),
      )
      TextButton(onClick = play::addDemoSample) {
        Text(stringResource(R.string.demo_add_sample), color = MaterialTheme.colorScheme.onPrimary)
      }
      TextButton(onClick = { play.setDemoMode(false) }) {
        Text(stringResource(R.string.demo_turn_off), color = MaterialTheme.colorScheme.onPrimary)
      }
    }
  }
}
