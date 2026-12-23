package nl.milzor.nzbplus.watch

import java.time.ZoneId
import kotlinx.serialization.Serializable
import nl.milzor.nzbplus.R
import nl.milzor.nzbplus.core.api.AppSettings
import nl.milzor.nzbplus.core.api.Category
import nl.milzor.nzbplus.core.api.UserMessage
import nl.milzor.nzbplus.ui.format.Formats
import nl.milzor.nzbplus.ui.text.Strings
import nl.milzor.nzbplus.ui.text.message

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
  /** Error text stored by versions before 0.0.3; shown when [errorMessage] is null. */
  val error: String? = null,
  val running: Boolean = false,
  val errorMessage: UserMessage? = null,
  /** Files skipped because they were added before (moved to [WatchFolderRules.DUPLICATE_FOLDER]). */
  val duplicates: Int = 0,
)

/** What happened to a file of the watched folder. */
enum class ImportOutcome { ADDED, INVALID, DUPLICATE }

/** Android-free decisions of the watched folder, kept apart so they can be unit tested. */
object WatchFolderRules {

  /** Imported files are moved here, so they are never added twice. */
  const val PROCESSED_FOLDER = "verwerkt"

  /** Files that are not a valid nzb are moved here. */
  const val FAILED_FOLDER = "mislukt"

  /** Files that were added before are moved here when duplicates are skipped. */
  const val DUPLICATE_FOLDER = "duplicate"

  /** Suffix used when a duplicate can't be moved into [DUPLICATE_FOLDER]. */
  const val DUPLICATE_SUFFIX = ".duplicate"

  /** Suffix used when an imported file can't be moved into [PROCESSED_FOLDER]. */
  const val IMPORTED_SUFFIX = ".imported"

  /** A file whose last change is at least this old is considered complete. */
  const val SETTLE_MILLIS = 5_000L

  /** Choices offered in the settings; the default is the first. */
  val INTERVAL_CHOICES = listOf(60, 5 * 60, 15 * 60)

  /** Upper bound for the persisted "already imported" set. */
  const val MAX_REMEMBERED = 500

  /** True when duplicates are kept out of the queue: both "Warn about duplicates" and "Skip duplicates" are on. */
  fun skipDuplicates(settings: AppSettings): Boolean = settings.warnDuplicates && settings.watchSkipDuplicates

  /** The subfolder a file goes to after a scan tried to import it. */
  fun targetFolder(outcome: ImportOutcome): String = when (outcome) {
    ImportOutcome.ADDED -> PROCESSED_FOLDER
    ImportOutcome.INVALID -> FAILED_FOLDER
    ImportOutcome.DUPLICATE -> DUPLICATE_FOLDER
  }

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
        !e.name.equals(DUPLICATE_FOLDER, ignoreCase = true) &&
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

  fun intervalLabel(seconds: Int, strings: Strings): String =
    if (seconds % 60 == 0) strings.get(R.string.interval_minutes, seconds / 60) else strings.get(R.string.interval_seconds, seconds)

  /** Status line for the settings screen in the UI language, or null when nothing has been scanned yet. */
  fun statusLine(status: WatchStatus, strings: Strings, zone: ZoneId = ZoneId.systemDefault()): String? {
    if (status.running) return strings.get(R.string.watch_status_scanning)
    val error = status.errorMessage?.let { strings.message(it) } ?: status.error
    if (status.scannedAt == 0L) return error
    val time = Formats(strings).clock(status.scannedAt, zone)
    val result = buildList {
      if (status.added > 0) add(strings.plural(R.plurals.watch_status_added, status.added, status.added))
      if (status.failed > 0) add(strings.plural(R.plurals.watch_status_failed, status.failed, status.failed))
      if (status.duplicates > 0) add(strings.plural(R.plurals.watch_status_duplicates, status.duplicates, status.duplicates))
      error?.let(::add)
      if (isEmpty()) add(strings.get(R.string.watch_status_none))
    }.joinToString(", ")
    return strings.get(R.string.watch_status_line, time, result)
  }
}
