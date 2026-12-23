package nl.milzor.nzbplus.watch

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.serialization.Serializable
import nl.milzor.nzbplus.core.api.Category

/** One child of the watched folder (or of a category subfolder), as listed by DocumentsContract. */
data class WatchEntry(
  val documentId: String,
  val name: String,
  val size: Long,
  /** Milliseconds since the epoch; 0 when the provider does not report it. */
  val lastModified: Long,
  val isDirectory: Boolean = false,
  /** Name of the category subfolder the file sits in, or "" for the watched folder itself. */
  val folder: String = "",
)

/** Size and modification time of a file at the previous scan, to see whether it is still growing. */
data class FileStamp(val size: Long, val lastModified: Long)

/** Outcome of one scan, persisted so the status line survives a restart. */
@Serializable
data class WatchStatus(
  val scannedAt: Long = 0,
  val added: Int = 0,
  val failed: Int = 0,
  val error: String? = null,
  val running: Boolean = false,
)

/** Android-free decisions of the watched folder, kept apart so they can be unit tested. */
object WatchFolderRules {

  /** Imported files are moved here, so they are never added twice. */
  const val PROCESSED_FOLDER = "verwerkt"

  /** Files that are not a valid nzb are moved here. */
  const val FAILED_FOLDER = "mislukt"

  /** Suffix used when an imported file can't be moved into [PROCESSED_FOLDER]. */
  const val IMPORTED_SUFFIX = ".imported"

  /** A file whose last change is at least this old is considered complete. */
  const val SETTLE_MILLIS = 5_000L

  /** Choices offered in the settings; the default is the first. */
  val INTERVAL_CHOICES = listOf(60, 5 * 60, 15 * 60)

  /** Upper bound for the persisted "already imported" set. */
  const val MAX_REMEMBERED = 500

  fun isNzbName(name: String): Boolean =
    name.endsWith(".nzb", ignoreCase = true) || name.endsWith(".nzb.gz", ignoreCase = true)

  fun isGzip(name: String): Boolean = name.endsWith(".gz", ignoreCase = true)

  /** Hidden and temporary files (".foo.nzb", "~foo.nzb") are skipped, like SABnzbd does. */
  fun isCandidate(entry: WatchEntry): Boolean =
    !entry.isDirectory && isNzbName(entry.name) && !entry.name.startsWith(".") && !entry.name.startsWith("~")

  /**
   * True when the file is complete: not empty, and either its size and time did not change since the
   * previous scan or it was last modified at least [SETTLE_MILLIS] ago.
   */
  fun isSettled(entry: WatchEntry, previous: FileStamp?, now: Long): Boolean {
    if (entry.size <= 0) return false
    val unchanged = previous != null && previous.size == entry.size && previous.lastModified == entry.lastModified
    val old = entry.lastModified > 0 && now - entry.lastModified >= SETTLE_MILLIS
    return unchanged || old
  }

  /** Key under which a file that could neither be moved nor renamed is remembered. */
  fun rememberKey(entry: WatchEntry): String = "${entry.documentId}|${entry.size}|${entry.lastModified}"

  /** The files of [entries] that should be imported now, in name order. */
  fun selectReady(
    entries: List<WatchEntry>,
    previous: Map<String, FileStamp>,
    remembered: Set<String>,
    now: Long,
  ): List<WatchEntry> =
    entries
      .filter { isCandidate(it) && rememberKey(it) !in remembered && isSettled(it, previous[it.documentId], now) }
      .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })

  /** Stamps of this scan's candidates, to compare against at the next scan. */
  fun stampsOf(entries: List<WatchEntry>): Map<String, FileStamp> =
    entries.filter { isCandidate(it) }.associate { it.documentId to FileStamp(it.size, it.lastModified) }

  /** Drops remembered keys whose file is gone, so the set does not grow forever. */
  fun pruneRemembered(remembered: Set<String>, entries: List<WatchEntry>): Set<String> {
    val present = entries.mapTo(HashSet()) { rememberKey(it) }
    return remembered.filterTo(LinkedHashSet()) { it in present }
  }

  /** The category for a file in subfolder [folder]: an existing category with that name (any case), else "". */
  fun categoryFor(folder: String, categories: List<Category>): String =
    if (folder.isEmpty()) "" else categories.firstOrNull { it.name.equals(folder, ignoreCase = true) }?.name ?: ""

  /** Subfolders worth listing: those named after a category, never our own result folders. */
  fun categoryFolders(entries: List<WatchEntry>, categories: List<Category>): List<WatchEntry> =
    entries.filter { e ->
      e.isDirectory &&
        !e.name.equals(PROCESSED_FOLDER, ignoreCase = true) &&
        !e.name.equals(FAILED_FOLDER, ignoreCase = true) &&
        categoryFor(e.name, categories).isNotEmpty()
    }

  /** [name], or "base (2).ext" etc. when a file with that name already exists in the target folder. */
  fun uniqueName(name: String, existing: Set<String>): String {
    val taken = existing.mapTo(HashSet()) { it.lowercase() }
    if (name.lowercase() !in taken) return name
    val ext = when {
      name.endsWith(".nzb.gz", ignoreCase = true) -> name.takeLast(7)
      name.contains('.') -> "." + name.substringAfterLast('.')
      else -> ""
    }
    val base = name.dropLast(ext.length)
    var n = 2
    while ("$base ($n)$ext".lowercase() in taken) n++
    return "$base ($n)$ext"
  }

  fun intervalLabel(seconds: Int): String = if (seconds % 60 == 0) "${seconds / 60} min" else "$seconds s"

  /** Dutch status line for the settings screen, or null when nothing has been scanned yet. */
  fun statusLine(status: WatchStatus, zone: ZoneId = ZoneId.systemDefault()): String? {
    if (status.running) return "Bezig met scannen…"
    if (status.scannedAt == 0L) return status.error
    val time = TimeFormat.withZone(zone).format(Instant.ofEpochMilli(status.scannedAt))
    val result = buildList {
      if (status.added > 0) add("${status.added} toegevoegd")
      if (status.failed > 0) add("${status.failed} mislukt")
      status.error?.let(::add)
      if (isEmpty()) add("geen nieuwe bestanden")
    }.joinToString(", ")
    return "Laatste scan $time – $result"
  }

  private val TimeFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
}
