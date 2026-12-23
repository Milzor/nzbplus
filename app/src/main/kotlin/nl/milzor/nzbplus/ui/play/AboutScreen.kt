package nl.milzor.nzbplus.ui.play

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import nl.milzor.nzbplus.R

/** One bundled component and its license; [asset] is the full text in assets/licenses/. */
private data class LicenseEntry(val name: String, val license: String, val url: String, val asset: String)

private val ThirdParty = listOf(
  LicenseEntry("AndroidX (Core, Activity, Lifecycle, Compose, Material 3, Navigation 3, DataStore, DocumentFile, WorkManager)", "Apache-2.0", "https://developer.android.com/jetpack/androidx", "apache-2.0.txt"),
  LicenseEntry("Material Icons", "Apache-2.0", "https://fonts.google.com/icons", "apache-2.0.txt"),
  LicenseEntry("Kotlin standard library", "Apache-2.0", "https://github.com/JetBrains/kotlin", "apache-2.0.txt"),
  LicenseEntry("kotlinx.coroutines", "Apache-2.0", "https://github.com/Kotlin/kotlinx.coroutines", "apache-2.0.txt"),
  LicenseEntry("kotlinx.serialization", "Apache-2.0", "https://github.com/Kotlin/kotlinx.serialization", "apache-2.0.txt"),
  LicenseEntry("Google Play Billing Library", "Android Software Development Kit License", "https://developer.android.com/studio/terms", "apache-2.0.txt"),
)

@Composable
fun AboutRoute(onBack: () -> Unit, modifier: Modifier = Modifier) {
  val context = LocalContext.current
  val version = remember { PlayLinks.appVersion(context) }
  AboutScreen(version = version, onBack = onBack, modifier = modifier)
}

@Composable
fun AboutScreen(version: String, onBack: () -> Unit, modifier: Modifier = Modifier) {
  val context = LocalContext.current
  val noBrowser = stringResource(R.string.link_no_browser)
  val open: (String) -> Unit = { url -> if (!PlayLinks.open(context, url)) Toast.makeText(context, noBrowser, Toast.LENGTH_LONG).show() }
  var shownLicense by rememberSaveable { mutableStateOf<String?>(null) }
  val contact = stringResource(R.string.contact_email)

  Column(
    modifier
      .fillMaxSize()
      .background(MaterialTheme.colorScheme.background)
      .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
      .verticalScroll(rememberScrollState())
      .padding(16.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Column(Modifier.widthIn(max = 860.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.about_back)) }
        Column {
          Text(stringResource(R.string.about_title), style = MaterialTheme.typography.headlineSmall)
          Text(stringResource(R.string.about_version, version), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }

      Card(stringResource(R.string.about_app_heading)) {
        Body(stringResource(R.string.about_app_text))
        Links {
          TextButton(onClick = { open(PlayLinks.sourceAtVersion(version)) }) { Text(stringResource(R.string.about_source_code)) }
          TextButton(onClick = { open(context.getString(R.string.privacy_policy_url)) }) { Text(stringResource(R.string.privacy_policy)) }
          TextButton(onClick = { shownLicense = toggle(shownLicense, "apache-2.0.txt") }) { Text(stringResource(R.string.about_license_text)) }
        }
        LicenseText(shownLicense == "apache-2.0.txt", context, "apache-2.0.txt")
      }

      Card(stringResource(R.string.about_par2_heading, PlayLinks.PAR2_VERSION)) {
        Body(stringResource(R.string.about_par2_text))
        Body(stringResource(R.string.about_par2_offer, contact, PlayLinks.sourceAtVersion(version)))
        Links {
          TextButton(onClick = { open(PlayLinks.PAR2_UPSTREAM) }) { Text(stringResource(R.string.about_upstream_source)) }
          TextButton(onClick = { open(PlayLinks.buildScriptAtVersion(version)) }) { Text(stringResource(R.string.about_build_script)) }
          TextButton(onClick = { shownLicense = toggle(shownLicense, "gpl-2.0.txt") }) { Text(stringResource(R.string.about_license_text)) }
        }
        LicenseText(shownLicense == "gpl-2.0.txt", context, "gpl-2.0.txt")
      }

      Card(stringResource(R.string.about_unrar_heading, PlayLinks.UNRAR_VERSION)) {
        Body(stringResource(R.string.about_unrar_text))
        Links {
          TextButton(onClick = { open(PlayLinks.UNRAR_SOURCE) }) { Text(stringResource(R.string.about_upstream_source)) }
          TextButton(onClick = { shownLicense = toggle(shownLicense, "unrar-license.txt") }) { Text(stringResource(R.string.about_license_text)) }
        }
        LicenseText(shownLicense == "unrar-license.txt", context, "unrar-license.txt")
      }

      Card(stringResource(R.string.about_third_party_heading)) {
        Body(stringResource(R.string.about_third_party_text))
        ThirdParty.forEachIndexed { index, entry ->
          if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
          Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
              Text(entry.name, style = MaterialTheme.typography.bodyMedium)
              Text(entry.license, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = { open(entry.url) }) { Text(stringResource(R.string.about_website)) }
          }
        }
      }
    }
  }
}

private fun toggle(current: String?, asset: String): String? = if (current == asset) null else asset

@Composable
private fun Card(title: String, content: @Composable () -> Unit) {
  Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Text(title, style = MaterialTheme.typography.titleMedium)
      content()
    }
  }
}

@Composable
private fun Body(text: String) {
  Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Links(content: @Composable () -> Unit) {
  FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) { content() }
}

@Composable
private fun LicenseText(visible: Boolean, context: Context, asset: String) {
  if (!visible) return
  val text = remember(asset) {
    runCatching { context.assets.open("licenses/$asset").bufferedReader().use { it.readText() } }.getOrDefault("")
  }
  Spacer(Modifier.height(4.dp))
  Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerLowest) {
    Text(text, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp, modifier = Modifier.padding(12.dp))
  }
}
