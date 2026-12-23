package nl.milzor.nzbplus

import android.Manifest
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.milzor.nzbplus.app.AppContainer
import nl.milzor.nzbplus.billing.FreeLimitReachedException
import nl.milzor.nzbplus.app.AppLanguage
import nl.milzor.nzbplus.core.api.HasUserMessage
import nl.milzor.nzbplus.ui.text.message
import nl.milzor.nzbplus.ui.text.strings
import nl.milzor.nzbplus.ui.NzbPlusApp
import nl.milzor.nzbplus.ui.UiDependencies
import nl.milzor.nzbplus.app.LoadedNzb
import nl.milzor.nzbplus.app.NzbImporter
import nl.milzor.nzbplus.ui.queue.DuplicateNzb
import nl.milzor.nzbplus.ui.queue.duplicateIfEnabled
import nl.milzor.nzbplus.app.NzbPlusApplication
import nl.milzor.nzbplus.app.SystemSettings
import nl.milzor.nzbplus.ui.theme.NzbTheme

class MainActivity : ComponentActivity() {

  private val container: AppContainer
    get() = (application as NzbPlusApplication).container

  private val notificationPermission =
    registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      if (!granted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
      ) {
        // Permanently denied: point to the system settings once, never loop.
        lifecycleScope.launch {
          if (!container.appState.notificationSettingsHintShown()) {
            container.appState.setNotificationSettingsHintShown()
            showNotificationSettingsDialog()
          }
        }
      }
    }

  override fun attachBaseContext(newBase: Context) {
    super.attachBaseContext(AppLanguage.wrap(newBase))
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      NzbTheme {
        NzbPlusApp(
          UiDependencies(
            container.downloadManager,
            container.settings,
            container.serverTester,
            container.watchFolder,
            container.billing.port,
            container.play,
            container.duplicatePrompts,
          ),
        )
      }
    }

    if (savedInstanceState == null) {
      requestNotificationPermission()
      handleIncoming(intent)
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    handleIncoming(intent)
  }

  private fun requestNotificationPermission() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || askedThisProcess) return
    val permission = Manifest.permission.POST_NOTIFICATIONS
    if (ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED) return
    askedThisProcess = true
    if (shouldShowRequestPermissionRationale(permission)) {
      AlertDialog.Builder(this)
        .setTitle(R.string.notification_permission_title)
        .setMessage(R.string.notification_permission_rationale)
        .setPositiveButton(R.string.action_continue) { _, _ -> notificationPermission.launch(permission) }
        .setNegativeButton(R.string.action_not_now, null)
        .show()
    } else {
      notificationPermission.launch(permission)
    }
  }

  private fun showNotificationSettingsDialog() {
    if (isFinishing || isDestroyed) return
    AlertDialog.Builder(this)
      .setTitle(R.string.notification_permission_title)
      .setMessage(R.string.notification_permission_denied)
      .setPositiveButton(R.string.action_open_settings) { _, _ -> SystemSettings.openNotificationSettings(this) }
      .setNegativeButton(R.string.action_not_now, null)
      .show()
  }

  /** Handles .nzb files opened or shared with us. Reading happens off the main thread in the app scope. */
  private fun handleIncoming(intent: Intent?) {
    if (intent == null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
    val uris = NzbImporter.urisFrom(intent)
    if (uris.isEmpty()) return
    val app = applicationContext
    val importer = container.nzbImporter
    val prompts = container.duplicatePrompts
    container.appScope.launch {
      val added = mutableListOf<String>()
      val errors = mutableListOf<String>()
      var refused = 0
      suspend fun addOne(nzb: LoadedNzb) {
        try {
          added += importer.add(nzb)
        } catch (e: FreeLimitReachedException) {
          refused++
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          errors += describe(app, e)
        }
      }
      val held = mutableListOf<Pair<DuplicateNzb, LoadedNzb>>()
      for (uri in uris) {
        val nzb = try {
          importer.load(uri)
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          errors += describe(app, e)
          continue
        }
        val match = container.downloadManager.duplicateIfEnabled(container.settings, nzb.bytes, nzb.name)
        if (match != null) held += DuplicateNzb(nzb.name, match) to nzb else addOne(nzb)
      }
      var skipped = 0
      if (held.isNotEmpty()) {
        if (prompts.ask(held.map { it.first })) held.forEach { addOne(it.second) } else skipped = held.size
      }
      val message = buildList {
        when (added.size) {
          0 -> Unit
          1 -> add(app.getString(R.string.import_added_one, added.first()))
          else -> add(app.getString(R.string.import_added_many, added.size))
        }
        if (skipped > 0) add(app.resources.getQuantityString(R.plurals.import_duplicates_skipped, skipped, skipped))
        addAll(errors)
      }.joinToString("\n")
      if (refused > 0) container.billing.port.showPaywall()
      if (message.isNotEmpty()) withContext(Dispatchers.Main) { Toast.makeText(app, message, Toast.LENGTH_LONG).show() }
    }
  }

  private fun describe(context: Context, e: Exception): String =
    (e as? HasUserMessage)?.userMessage?.let { context.strings().message(it) }
      ?: context.getString(R.string.import_failed_generic)

  private companion object {
    var askedThisProcess = false
  }
}
