package nl.milzor.nzbplus.app

import android.app.Activity
import android.app.Application
import android.os.Bundle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import nl.milzor.nzbplus.core.nntp.DefaultNntpConnectionFactory
import nl.milzor.nzbplus.core.nntp.NntpServerTester
import nl.milzor.nzbplus.service.DownloadNotifications

class NzbPlusApplication : Application() {

  lateinit var container: AppContainer
    private set

  private val visible = MutableStateFlow(false)

  /** True while at least one activity is started; foreground services may only be started then. */
  val appVisible: StateFlow<Boolean> = visible.asStateFlow()

  override fun onCreate() {
    super.onCreate()
    // Wired by coordinator: pass the real engine and server tester factories here, e.g.
    // AppContainer(this, downloadManagerFactory = { c -> DownloadEngine(...) }, serverTesterFactory = { ... })
    container = AppContainer(this)
    registerActivityLifecycleCallbacks(VisibilityTracker())
    DownloadNotifications.createChannels(this)
    container.start(appVisible)
  }

  private inner class VisibilityTracker : ActivityLifecycleCallbacks {
    private var started = 0

    override fun onActivityStarted(activity: Activity) {
      started++
      visible.value = true
    }

    override fun onActivityStopped(activity: Activity) {
      started = (started - 1).coerceAtLeast(0)
      visible.value = started > 0
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
  }
}
