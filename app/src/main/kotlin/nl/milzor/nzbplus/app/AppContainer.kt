package nl.milzor.nzbplus.app

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import nl.milzor.nzbplus.core.api.CompletedJobMover
import nl.milzor.nzbplus.core.api.DownloadManager
import nl.milzor.nzbplus.core.api.ServerTester
import nl.milzor.nzbplus.core.api.SettingsRepository
import nl.milzor.nzbplus.data.AppStatePrefs
import nl.milzor.nzbplus.data.DataStoreSettingsRepository
import nl.milzor.nzbplus.service.DownloadServiceController
import nl.milzor.nzbplus.service.WifiOnlyPolicy
import nl.milzor.nzbplus.storage.AndroidCompletedJobMover
import nl.milzor.nzbplus.watch.WatchFolderController
import nl.milzor.nzbplus.watch.WatchFolderScanner
import nl.milzor.nzbplus.watch.WatchFolderStore

private val Context.nzbDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/**
 * Manual dependency container, one per process (see [NzbPlusApplication.container]).
 *
 * The real engine and NNTP code live in other modules/branches. They are plugged in through
 * [downloadManagerFactory] and [serverTesterFactory]; until then placeholders keep the app running.
 * The factories receive this container so the engine can use [settings], [mover], [workDir],
 * [nativeBinary] and [appScope].
 */
class AppContainer(
  context: Context,
  // wired by coordinator: replace with the real core/engine DownloadManager
  private val downloadManagerFactory: (AppContainer) -> DownloadManager = { PlaceholderDownloadManager(it.appScope) },
  // wired by coordinator: replace with the real core/nntp ServerTester
  private val serverTesterFactory: (AppContainer) -> ServerTester = { PlaceholderServerTester },
) {
  val appContext: Context = context.applicationContext

  /** Lives as long as the process; use for work that must outlive a screen (adding nzbs, moves). */
  val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

  private val dataStore: DataStore<Preferences> get() = appContext.nzbDataStore

  val settings: SettingsRepository by lazy { DataStoreSettingsRepository(dataStore) }

  val appState: AppStatePrefs by lazy { AppStatePrefs(dataStore) }

  /** Created on first access; the engine factory must be cheap (load persisted state asynchronously). */
  val downloadManager: DownloadManager by lazy { downloadManagerFactory(this) }

  val serverTester: ServerTester by lazy { serverTesterFactory(this) }

  val mover: CompletedJobMover by lazy { AndroidCompletedJobMover(appContext, settings) }

  /**
   * App-specific working folder for incomplete jobs. Prefers the app's external files dir (larger,
   * no permission needed) and falls back to internal storage when it is not mounted.
   */
  val workDir: File by lazy {
    val base = appContext.getExternalFilesDir(null) ?: appContext.filesDir
    File(base, "work").apply { mkdirs() }
  }

  /** Path of a bundled native executable from jniLibs, e.g. `nativeBinary("par2")` -> .../libpar2.so. */
  fun nativeBinary(name: String): String = File(appContext.applicationInfo.nativeLibraryDir, "lib$name.so").path

  val nzbImporter: NzbImporter by lazy { NzbImporter(appContext) { downloadManager } }

  val wifiOnlyPolicy: WifiOnlyPolicy by lazy { WifiOnlyPolicy(appContext, { downloadManager }, settings, appScope) }

  val serviceController: DownloadServiceController by lazy {
    DownloadServiceController(appContext, { downloadManager }, appScope)
  }

  val watchFolder: WatchFolderController by lazy {
    val scanner = WatchFolderScanner(appContext, settings, nzbImporter, WatchFolderStore(appContext))
    WatchFolderController(appContext, settings, scanner, serviceController, appScope)
  }

  internal fun start(appVisible: StateFlow<Boolean>) {
    serviceController.start(appVisible)
    wifiOnlyPolicy.start()
    watchFolder.start(appVisible)
  }
}
