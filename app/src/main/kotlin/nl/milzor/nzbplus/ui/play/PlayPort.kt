package nl.milzor.nzbplus.ui.play

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Demo mode and other Play-review related things the UI needs from the app. */
interface PlayPort {
  val demoMode: StateFlow<Boolean>

  fun setDemoMode(enabled: Boolean)

  /** Adds a simulated sample job (demo mode only). */
  fun addDemoSample()

  object None : PlayPort {
    override val demoMode: StateFlow<Boolean> = MutableStateFlow(false)

    override fun setDemoMode(enabled: Boolean) = Unit

    override fun addDemoSample() = Unit
  }
}

/** Fixed links of the project. The GPL source offer points at the tag of the installed version. */
object PlayLinks {
  const val REPO = "https://github.com/Milzor/nzbplus"
  const val PAR2_VERSION = "1.5.0"
  const val PAR2_UPSTREAM = "https://github.com/animetosho/par2cmdline-turbo/tree/v$PAR2_VERSION"
  const val UNRAR_VERSION = "7.3.3"
  const val UNRAR_SOURCE = "https://www.rarlab.com/rar_add.htm"

  fun sourceAtVersion(version: String) = "$REPO/tree/v$version"

  fun buildScriptAtVersion(version: String) = "$REPO/blob/v$version/tools/native/build.sh"

  /** Opens [url] in a browser; false when no app can handle it. */
  fun open(context: Context, url: String): Boolean = try {
    context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    true
  } catch (_: ActivityNotFoundException) {
    false
  }

  fun appVersion(context: Context): String =
    runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
}
