package nl.milzor.nzbplus.app

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import nl.milzor.nzbplus.BuildConfig
import nl.milzor.nzbplus.billing.BillingFeature
import nl.milzor.nzbplus.billing.DataStoreEntitlementStore
import nl.milzor.nzbplus.billing.GiftCodeVerifier
import nl.milzor.nzbplus.billing.PlayBillingSource
import nl.milzor.nzbplus.core.api.CompletedJobMover
import nl.milzor.nzbplus.core.api.DownloadManager
import nl.milzor.nzbplus.core.api.ServerTester
import nl.milzor.nzbplus.core.api.SettingsRepository
import nl.milzor.nzbplus.data.AppStatePrefs
import nl.milzor.nzbplus.demo.DemoDownloadManager
import nl.milzor.nzbplus.demo.ResourceDemoTexts
import nl.milzor.nzbplus.demo.SwitchingDownloadManager
import nl.milzor.nzbplus.demo.SwitchingServerTester
import nl.milzor.nzbplus.ui.play.PlayPort
import nl.milzor.nzbplus.data.DataStoreSettingsRepository
import nl.milzor.nzbplus.service.DownloadServiceController
import nl.milzor.nzbplus.service.WifiOnlyPolicy
import nl.milzor.nzbplus.ui.queue.DuplicatePrompts
import nl.milzor.nzbplus.storage.AndroidCompletedJobMover
import nl.milzor.nzbplus.watch.WatchFolderController
import nl.milzor.nzbplus.watch.WatchFolderScanner
import nl.milzor.nzbplus.watch.WatchFolderStore

private val Context.nzbDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

private val Context.entitlementDataStore: DataStore<Preferences> by preferencesDataStore(name = "entitlement")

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

  /** Demo mode (for Play reviewers): read once at start so the right manager is used from the first frame. */
  val demoMode: StateFlow<Boolean> by lazy {
    appState.demoMode.stateIn(appScope, SharingStarted.Eagerly, runBlocking { appState.demoModeNow() })
  }

  /**
   * Subscription, gift code and the free daily limit, on or off by [nl.milzor.nzbplus.billing.BillingConfig.ENABLED].
   * When off, the factories below are never called: no BillingClient, no entitlement store.
   */
  val billing: BillingFeature by lazy {
    BillingFeature.create(
      scope = appScope,
      billingSource = { PlayBillingSource(appContext, appScope) },
      store = { DataStoreEntitlementStore(appContext.entitlementDataStore) },
      giftVerifier = { GiftCodeVerifier.parse(BuildConfig.UNLOCK_HASH) },
    )
  }

  /**
   * The real engine; created on first use (load persisted state asynchronously). Wrapped by
   * [BillingFeature.gate] so every new nzb (picker, intent, watched folder) passes the one add gate.
   */
  private val engine: Lazy<DownloadManager> = lazy { billing.gate(downloadManagerFactory(this)) }

  /**
   * The real engine, for the background transfer and its notification actions. Those never follow
   * demo mode: a simulated download needs no network and gets no job or foreground service.
   */
  val engineManager: DownloadManager get() = engine.value

  /** Simulated downloads for demo mode. */
  val demoDownloadManager: DemoDownloadManager by lazy { DemoDownloadManager(ResourceDemoTexts(appContext), appScope) }

  /** What the app uses: the engine, or the simulation while demo mode is on. */
  val downloadManager: DownloadManager by lazy {
    SwitchingDownloadManager(appScope, demoMode, engine, lazy { demoDownloadManager })
  }

  val serverTester: ServerTester by lazy {
    SwitchingServerTester(demoMode, lazy { serverTesterFactory(this) }, appContext)
  }

  /** Demo mode and the other Play-related bits the UI needs. */
  val play: PlayPort by lazy {
    object : PlayPort {
      override val demoMode: StateFlow<Boolean> get() = this@AppContainer.demoMode

      override fun setDemoMode(enabled: Boolean) {
        appScope.launch { appState.setDemoMode(enabled) }
      }

      override fun addDemoSample() {
        demoDownloadManager.addSample()
      }
    }
  }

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

  /** "Add it again?" questions, shared by the picker (QueueViewModel) and open/share intents (MainActivity). */
  val duplicatePrompts: DuplicatePrompts = DuplicatePrompts()

  val wifiOnlyPolicy: WifiOnlyPolicy by lazy { WifiOnlyPolicy(appContext, { downloadManager }, settings, appScope) }

  val serviceController: DownloadServiceController by lazy {
    DownloadServiceController(appContext, { engineManager }, { downloadManager }, demoMode, appScope) { wifiOnlyPolicy.waitingForWifi }
  }

  val watchFolder: WatchFolderController by lazy {
    val scanner = WatchFolderScanner(appContext, settings, nzbImporter, WatchFolderStore(appContext), canAdd = billing::canAddNow)
    WatchFolderController(appContext, settings, scanner, serviceController, appScope)
  }

  internal fun start(appVisible: StateFlow<Boolean>) {
    billing.start(appVisible)
    serviceController.start(appVisible)
    wifiOnlyPolicy.start()
    watchFolder.start(appVisible)
  }
}
