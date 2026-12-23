package nl.milzor.nzbplus.service

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import nl.milzor.nzbplus.core.api.DownloadManager
import nl.milzor.nzbplus.core.api.SettingsRepository

/**
 * Enforces [nl.milzor.nzbplus.core.api.AppSettings.downloadOnlyOnWifi]: pauses the queue when the
 * default network is not Wi-Fi (or Ethernet) and resumes it when Wi-Fi returns, but only if the
 * policy was the one that paused it. A pause by the user is left alone.
 */
class WifiOnlyPolicy(
  private val context: Context,
  private val downloadManager: () -> DownloadManager,
  private val settings: SettingsRepository,
  private val scope: CoroutineScope,
) {
  private val waiting = MutableStateFlow(false)

  /** True while downloads are held back because Wi-Fi is required but not connected. */
  val waitingForWifi: StateFlow<Boolean> = waiting.asStateFlow()

  private var started = false

  fun start() {
    if (started) return
    started = true
    scope.launch {
      val dm = downloadManager()
      val decider = WifiPolicyDecider()
      combine(
        settings.settings.map { it.downloadOnlyOnWifi }.distinctUntilChanged(),
        wifiNetwork(),
        dm.status.map { it.paused }.distinctUntilChanged(),
      ) { onlyWifi, onWifi, paused -> Triple(onlyWifi, onWifi, paused) }
        .distinctUntilChanged()
        .conflate()
        .collect { (onlyWifi, onWifi, paused) ->
          waiting.value = onlyWifi && !onWifi
          when (decider.decide(onlyWifi, onWifi, paused)) {
            WifiPolicyDecider.Action.PAUSE -> dm.pauseAll()
            WifiPolicyDecider.Action.RESUME -> dm.resumeAll()
            WifiPolicyDecider.Action.NONE -> Unit
          }
        }
    }
  }

  /** Emits whether the current default network is Wi-Fi or Ethernet. */
  private fun wifiNetwork(): Flow<Boolean> = callbackFlow {
    val cm = context.getSystemService(ConnectivityManager::class.java)
    fun isWifi(caps: NetworkCapabilities?): Boolean =
      caps != null && (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))

    trySend(isWifi(cm.getNetworkCapabilities(cm.activeNetwork)))
    val callback = object : ConnectivityManager.NetworkCallback() {
      override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
        trySend(isWifi(caps))
      }

      override fun onLost(network: Network) {
        trySend(false)
      }
    }
    cm.registerDefaultNetworkCallback(callback)
    awaitClose { cm.unregisterNetworkCallback(callback) }
  }.distinctUntilChanged()
}

/** Pure decision logic for [WifiOnlyPolicy]; remembers whether the policy itself paused the queue. */
internal class WifiPolicyDecider {
  enum class Action { PAUSE, RESUME, NONE }

  var pausedByPolicy = false
    private set

  fun decide(onlyWifi: Boolean, onWifi: Boolean, paused: Boolean): Action {
    val blocked = onlyWifi && !onWifi
    return when {
      blocked && !paused -> {
        pausedByPolicy = true
        Action.PAUSE
      }
      blocked -> Action.NONE
      pausedByPolicy -> {
        pausedByPolicy = false
        if (paused) Action.RESUME else Action.NONE
      }
      else -> Action.NONE
    }
  }
}
