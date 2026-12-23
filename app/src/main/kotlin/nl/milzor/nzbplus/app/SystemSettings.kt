package nl.milzor.nzbplus.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.net.toUri

/** Helpers the UI can call for battery optimisation and notification settings. */
object SystemSettings {

  /** True when Android will not apply Doze/App Standby restrictions to NZB+. */
  fun isIgnoringBatteryOptimizations(context: Context): Boolean =
    context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

  /**
   * Asks the user to exempt NZB+ from battery optimisation, so long downloads keep running with the
   * screen off. Falls back to the general battery optimisation list. Returns false if nothing could be opened.
   */
  @SuppressLint("BatteryLife") // Sideloaded downloader; a long-running transfer is the documented exception.
  fun requestIgnoreBatteryOptimizations(context: Context): Boolean {
    if (isIgnoringBatteryOptimizations(context)) return true
    val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:${context.packageName}".toUri())
    return start(context, direct) || start(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
  }

  /** Current permission state; never cache it, the user can revoke it at any time. */
  fun hasNotificationPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
      ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

  /** Opens the notification settings of NZB+ (used after a permanent denial). */
  fun openNotificationSettings(context: Context): Boolean {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
      .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    return start(context, intent) || openAppDetails(context)
  }

  fun openAppDetails(context: Context): Boolean =
    start(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()))

  private fun start(context: Context, intent: Intent): Boolean = try {
    if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
    true
  } catch (_: ActivityNotFoundException) {
    false
  } catch (_: SecurityException) {
    false
  }
}
