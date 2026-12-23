package nl.milzor.nzbplus.ui.format

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor

// Display formatting in Dutch. Sizes are 1024-based with KB/MB/GB labels, like SABnzbd.

val DutchLocale: Locale = Locale.forLanguageTag("nl-NL")

private val Units = arrayOf("B", "KB", "MB", "GB", "TB", "PB")

const val MB: Long = 1024L * 1024L

/** 1536 -> "1,50 KB", 734_003_200 -> "700 MB", 1_572_864_000 -> "1,46 GB". Three significant digits. */
fun formatBytes(bytes: Long): String {
  if (abs(bytes) < 1024) return "$bytes B"
  var value = bytes.toDouble()
  var unit = 0
  while (abs(value) >= 1024 && unit < Units.lastIndex) {
    value /= 1024
    unit++
  }
  val pattern =
    when {
      abs(value) >= 100 -> "%.0f"
      abs(value) >= 10 -> "%.1f"
      else -> "%.2f"
    }
  return String.format(DutchLocale, pattern, value) + " " + Units[unit]
}

fun formatSpeed(bytesPerSecond: Long): String = formatBytes(bytesPerSecond.coerceAtLeast(0)) + "/s"

/** Speed limit label; 0 means unlimited and returns null so callers can use their own text. */
fun formatSpeedLimit(bytesPerSecond: Long): String? {
  if (bytesPerSecond <= 0) return null
  return if (bytesPerSecond % MB == 0L) "${bytesPerSecond / MB} MB/s" else formatSpeed(bytesPerSecond)
}

/** Remaining time: "42s", "4m 12s", "2u 05m", "3d 04u". Null or non-positive gives "—". */
fun formatEta(seconds: Long?): String {
  if (seconds == null || seconds <= 0) return "—"
  return formatDuration(seconds)
}

/** Duration: "0s", "42s", "4m 12s", "2u 05m", "3d 04u". */
fun formatDuration(seconds: Long): String {
  val s = seconds.coerceAtLeast(0)
  val days = s / 86_400
  val hours = (s % 86_400) / 3_600
  val minutes = (s % 3_600) / 60
  val secs = s % 60
  return when {
    days > 0 -> "${days}d %02du".format(hours)
    hours > 0 -> "${hours}u %02dm".format(minutes)
    minutes > 0 -> "${minutes}m %02ds".format(secs)
    else -> "${secs}s"
  }
}

/** Progress as whole percent, rounded down so 99.9 % never shows as 100 %. */
fun formatPercent(fraction: Float): String {
  val pct = floor(fraction.coerceIn(0f, 1f) * 100f).toInt()
  return "$pct%"
}

private val DateTimeFormat = DateTimeFormatter.ofPattern("d MMM yyyy HH:mm", DutchLocale)
private val DateFormatNoYear = DateTimeFormatter.ofPattern("d MMM HH:mm", DutchLocale)
private val TimeFormat = DateTimeFormatter.ofPattern("HH:mm", DutchLocale)

/** "23 dec. 2026 14:05" */
fun formatDateTime(epochMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
  DateTimeFormat.format(Instant.ofEpochMilli(epochMillis).atZone(zone))

/** "14:05" */
fun formatClock(epochMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
  TimeFormat.format(Instant.ofEpochMilli(epochMillis).atZone(zone))

/** "vandaag 14:05", "gisteren 09:12", "3 dec. 18:40" (this year) or the full date. */
fun formatRelativeDateTime(
  epochMillis: Long,
  nowMillis: Long = System.currentTimeMillis(),
  zone: ZoneId = ZoneId.systemDefault(),
): String {
  val then = Instant.ofEpochMilli(epochMillis).atZone(zone)
  val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
  val day: LocalDate = then.toLocalDate()
  return when {
    day == today -> "vandaag " + TimeFormat.format(then)
    day == today.minusDays(1) -> "gisteren " + TimeFormat.format(then)
    day.year == today.year -> DateFormatNoYear.format(then)
    else -> DateTimeFormat.format(then)
  }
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
