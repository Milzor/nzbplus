package nl.milzor.nzbplus.ui.play

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.BatteryStd
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import nl.milzor.nzbplus.R
import nl.milzor.nzbplus.app.SystemSettings

/** Settings card with demo mode, the battery settings link, About/licenses and the privacy policy. */
@Composable
fun PlaySettingsSection(play: PlayPort, onOpenAbout: () -> Unit, modifier: Modifier = Modifier) {
  val context = LocalContext.current
  val demo by play.demoMode.collectAsStateWithLifecycle()
  Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
    Column(Modifier.padding(vertical = 16.dp)) {
      Row(Modifier.padding(start = 20.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundIcon(Icons.Outlined.Info)
        Spacer(Modifier.width(14.dp))
        Text(stringResource(R.string.play_section_title), style = MaterialTheme.typography.titleMedium)
      }
      Spacer(Modifier.height(12.dp))

      // Demo mode
      Row(
        Modifier
          .fillMaxWidth()
          .clickable(role = Role.Switch) { play.setDemoMode(!demo) }
          .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Icon(Icons.Outlined.Science, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
          Text(stringResource(R.string.demo_mode), style = MaterialTheme.typography.bodyLarge)
          Text(stringResource(R.string.demo_mode_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = demo, onCheckedChange = null)
      }
      if (demo) {
        Row(Modifier.padding(start = 58.dp, end = 20.dp)) {
          FilledTonalButton(onClick = play::addDemoSample) {
            Icon(Icons.Outlined.PlayCircle, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.demo_add_sample))
          }
        }
      }
      Divider()

      // Battery optimisation: only a link to the system list, no exemption request.
      Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.BatteryStd, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
          Text(stringResource(R.string.battery_title), style = MaterialTheme.typography.bodyLarge)
          Text(stringResource(R.string.battery_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = { SystemSettings.openBatteryOptimizationSettings(context) }) {
          Text(stringResource(R.string.battery_open))
        }
      }
      Divider()

      LinkRow(Icons.Outlined.Info, stringResource(R.string.about_title), stringResource(R.string.about_entry_hint), onOpenAbout)
      Divider()
      val privacyUrl = stringResource(R.string.privacy_policy_url)
      val noBrowser = stringResource(R.string.link_no_browser)
      LinkRow(Icons.Outlined.PrivacyTip, stringResource(R.string.privacy_policy), privacyUrl) {
        if (!PlayLinks.open(context, privacyUrl)) Toast.makeText(context, noBrowser, Toast.LENGTH_LONG).show()
      }
    }
  }
}

@Composable
private fun Divider() {
  HorizontalDivider(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun RoundIcon(icon: ImageVector) {
  Box(
    Modifier.size(36.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f), CircleShape),
    contentAlignment = Alignment.Center,
  ) {
    Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
  }
}

@Composable
private fun LinkRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
  Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
    Column(Modifier.weight(1f)) {
      Text(title, style = MaterialTheme.typography.bodyLarge)
      Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
  }
}
