package nl.milzor.nzbplus.app

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import java.util.Locale

/**
 * The in-app language (Instellingen › Language). On Android 13+ this is the framework's per-app
 * language (LocaleManager), which also shows up in the system's app settings. Older versions have
 * no per-app language, so the choice is stored here and applied to every context we create
 * ([wrap] in attachBaseContext of the application, activity and service).
 */
object AppLanguage {
  /** Languages with translations, in the order of res/xml/locales_config.xml. */
  val Supported = listOf("en", "nl", "de", "fr")

  private const val PREFS = "app_language"
  private const val KEY = "language"

  /** The chosen language tag, or "" to follow the system. */
  fun current(context: Context): String =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val locales = context.getSystemService(LocaleManager::class.java).applicationLocales
      if (locales.isEmpty) "" else normalize(locales[0].language)
    } else {
      stored(context)
    }

  /** Switches the app to [tag] ("" = system). On Android 13+ the framework recreates the activity. */
  fun set(activity: Activity, tag: String) {
    val value = normalize(tag)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      activity.getSystemService(LocaleManager::class.java).applicationLocales =
        if (value.isEmpty()) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(value)
    } else {
      activity.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, value).apply()
      applyTo(activity.applicationContext)
      activity.recreate()
    }
  }

  /** For attachBaseContext below Android 13: [base] with the stored language, or [base] itself. */
  fun wrap(base: Context): Context {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return base
    val locale = storedLocale(base) ?: return base
    Locale.setDefault(locale)
    val config = Configuration(base.resources.configuration).apply { setLocale(locale) }
    return base.createConfigurationContext(config)
  }

  /** Updates the resources of an already created (application) context, below Android 13. */
  @Suppress("DEPRECATION")
  private fun applyTo(context: Context) {
    val locale = storedLocale(context) ?: Locale.getDefault()
    val resources = context.resources
    val config = Configuration(resources.configuration).apply { setLocale(locale) }
    resources.updateConfiguration(config, resources.displayMetrics)
  }

  private fun stored(context: Context): String =
    normalize(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "").orEmpty())

  private fun storedLocale(context: Context): Locale? = stored(context).takeIf { it.isNotEmpty() }?.let(Locale::forLanguageTag)

  private fun normalize(tag: String): String = tag.substringBefore('-').lowercase().takeIf { it in Supported }.orEmpty()
}
