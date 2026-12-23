package nl.milzor.nzbplus.ui.format

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.chrono.IsoChronology
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle
import kotlin.math.abs
import kotlin.math.floor
import nl.milzor.nzbplus.R
import nl.milzor.nzbplus.ui.text.Strings
import nl.milzor.nzbplus.ui.text.rememberStrings

const val MB: Long = 1024L * 1024L

/**
 * Display formatting in the UI language: decimal separator, unit labels (B/KB/MB or o/Ko/Mo),
 * durations and dates come from [strings] and its locale. Sizes are 1024-based, like SABnzbd.
 */
class Formats(private val strings: Strings) {
  val locale = strings.locale

  private val units by lazy {
    listOf(R.string.unit_b, R.string.unit_kb, R.string.unit_mb, R.string.unit_gb, R.string.unit_tb, R.string.unit_pb)
      .map { strings.get(it) }
  }

  /** 1536 -> "1,50 KB", 734_003_200 -> "700 MB", 1_572_864_000 -> "1,46 GB" (nl). Three significant digits. */
  fun bytes(bytes: Long): String {
    if (abs(bytes) < 1024) return "$bytes ${units[0]}"
    var value = bytes.toDouble()
    var unit = 0
    while (abs(value) >= 1024 && unit < units.lastIndex) {
      value /= 1024
      unit++
    }
    val pattern =
      when {
        abs(value) >= 100 -> "%.0f"
        abs(value) >= 10 -> "%.1f"
        else -> "%.2f"
      }
    return String.format(locale, pattern, value) + " " + units[unit]
  }

  fun speed(bytesPerSecond: Long): String = perSecond(bytes(bytesPerSecond.coerceAtLeast(0)))

  /** Speed limit label; 0 means unlimited and returns null so callers can use their own text. */
  fun speedLimit(bytesPerSecond: Long): String? {
    if (bytesPerSecond <= 0) return null
    return if (bytesPerSecond % MB == 0L) perSecond("${bytesPerSecond / MB} ${units[2]}") else speed(bytesPerSecond)
  }

  /** "MB/s" (or "Mo/s"), for labels of speed fields. */
  val megabytesPerSecond: String
    get() = perSecond(units[2])

  private fun perSecond(value: String) = strings.get(R.string.unit_per_second, value)

  /** Remaining time: "42s", "4m 12s", "2h 05m", "3d 04h" (en). Null or non-positive gives "—". */
  fun eta(seconds: Long?): String {
    if (seconds == null || seconds <= 0) return NONE
    return duration(seconds)
  }

  /** Duration: "0s", "42s", "4m 12s", "2h 05m", "3d 04h" (en). */
  fun duration(seconds: Long): String {
    val s = seconds.coerceAtLeast(0)
    val days = (s / 86_400).toInt()
    val hours = ((s % 86_400) / 3_600).toInt()
    val minutes = ((s % 3_600) / 60).toInt()
    val secs = (s % 60).toInt()
    return when {
      days > 0 -> strings.get(R.string.duration_days_hours, days, hours)
      hours > 0 -> strings.get(R.string.duration_hours_minutes, hours, minutes)
      minutes > 0 -> strings.get(R.string.duration_minutes_seconds, minutes, secs)
      else -> strings.get(R.string.duration_seconds, secs)
    }
  }

  private val percentFormat by lazy { NumberFormat.getPercentInstance(locale) }

  /** Progress as whole percent ("45%", "45 %" in de/fr), rounded down so 99.9 % never shows as 100 %. */
  fun percent(fraction: Float): String = percent(floor(fraction.coerceIn(0f, 1f) * 100f).toInt())

  /** Whole percent from an int 0..100. */
  fun percent(pct: Int): String = percentFormat.format(pct.coerceIn(0, 100) / 100.0)

  private val dateTimeFormat by lazy {
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale)
  }
  private val timeFormat by lazy { DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale) }
  private val dateNoYearFormat by lazy { DateTimeFormatter.ofPattern(dayMonthPattern(), locale) }

  /** The locale's medium date pattern without the year: "d MMM" (nl), "MMM d" (en), "dd.MM." (de). */
  private fun dayMonthPattern(): String {
    val full = DateTimeFormatterBuilder.getLocalizedDateTimePattern(FormatStyle.MEDIUM, null, IsoChronology.INSTANCE, locale)
    return full.replace(Regex("""[\s,]*y+[\s,]*"""), " ").trim().ifEmpty { "d MMM" }
  }

  /** "23 dec 2026, 14:05" (nl), "Dec 23, 2026, 2:05 PM" (en-US). */
  fun dateTime(epochMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    dateTimeFormat.format(Instant.ofEpochMilli(epochMillis).atZone(zone))

  /** "14:05" or "2:05 PM". */
  fun clock(epochMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    timeFormat.format(Instant.ofEpochMilli(epochMillis).atZone(zone))

  /** "today 14:05", "yesterday 09:12", "Mar 3 18:40" (this year) or the full date. */
  fun relativeDateTime(
    epochMillis: Long,
    nowMillis: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault(),
  ): String {
    val then = Instant.ofEpochMilli(epochMillis).atZone(zone)
    val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
    val day: LocalDate = then.toLocalDate()
    val time = timeFormat.format(then)
    return when {
      day == today -> strings.get(R.string.date_today, time)
      day == today.minusDays(1) -> strings.get(R.string.date_yesterday, time)
      day.year == today.year -> strings.get(R.string.date_and_time, dateNoYearFormat.format(then), time)
      else -> dateTimeFormat.format(then)
    }
  }

  companion object {
    const val NONE = "—"
  }
}

/** [Formats] for the composition's language. */
@Composable
fun rememberFormats(): Formats {
  val strings = rememberStrings()
  return remember(strings) { Formats(strings) }
}

/** Turns a SAF tree URI like content://...tree/primary%3ADownload%2FFilms into "Download/Films". */
fun displayFolder(uri: String): String {
  if (uri.isBlank()) return ""
  val decoded = java.net.URLDecoder.decode(uri, "UTF-8")
  val tree = decoded.substringAfter("/tree/", decoded).substringBefore("/document/")
  return when {
    tree.startsWith("primary:") -> tree.removePrefix("primary:").ifEmpty { "/" }
    tree.contains(':') -> tree.replace(':', '/')
    else -> tree
  }
}
