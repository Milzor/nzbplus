package nl.milzor.nzbplus.ui.text

import android.content.Context
import android.content.res.Resources
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import java.util.Locale

/**
 * Looks up strings for the current UI language. Code outside Compose (notifications, the watched
 * folder, formatting) takes this instead of a Context so it can be unit tested against the real
 * string resources (see the XmlStrings test helper).
 */
interface Strings {
  val locale: Locale

  fun get(@StringRes id: Int, vararg args: Any): String

  fun plural(@PluralsRes id: Int, count: Int, vararg args: Any): String
}

class ResourceStrings(private val resources: Resources) : Strings {
  override val locale: Locale
    get() = resources.configuration.locales[0] ?: Locale.getDefault()

  override fun get(id: Int, vararg args: Any): String =
    if (args.isEmpty()) resources.getString(id) else resources.getString(id, *args)

  override fun plural(id: Int, count: Int, vararg args: Any): String = resources.getQuantityString(id, count, *args)
}

fun Context.strings(): Strings = ResourceStrings(resources)

/** [Strings] for the composition's resources; follows language changes. */
@Composable
fun rememberStrings(): Strings {
  val resources = LocalResources.current
  val configuration = LocalConfiguration.current
  return remember(resources, configuration) { ResourceStrings(resources) }
}
