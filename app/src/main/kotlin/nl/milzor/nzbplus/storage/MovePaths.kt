package nl.milzor.nzbplus.storage

import java.io.File
import nl.milzor.nzbplus.core.api.Category

/** Pure helpers for naming and laying out moved jobs; kept free of Android types for unit tests. */
internal object MovePaths {

  const val ROOT_FOLDER = "NZB+"

  private val illegal = Regex("""[\\/:*?"<>|\u0000-\u001F]""")

  /** Makes [name] safe as a single path segment on FAT/exFAT/ext4 and in MediaStore. */
  fun sanitize(name: String, fallback: String = "download"): String {
    val cleaned = name.replace(illegal, "_").trim().trim('.', ' ').take(120).trim()
    return cleaned.ifEmpty { fallback }
  }

  /** Folder for [category]: its explicit folder, else its name, else none. */
  fun categoryFolder(category: Category?): String? {
    if (category == null) return null
    val raw = category.folder.ifBlank { category.name }
    if (raw.isBlank()) return null
    // A folder may be nested ("Video/Films"); sanitize every segment.
    return raw.split('/', '\\').filter { it.isNotBlank() }.joinToString("/") { sanitize(it) }.ifEmpty { null }
  }

  /** Returns [base] or the first "base (n)" for which [exists] is false. */
  fun uniqueName(base: String, exists: (String) -> Boolean): String {
    if (!exists(base)) return base
    var n = 2
    while (exists("$base ($n)")) n++
    return "$base ($n)"
  }

  /** "Download/NZB+/<category>/" relative path for MediaStore, always ending in '/'. */
  fun downloadsParent(category: Category?): String =
    listOfNotNull("Download", ROOT_FOLDER, categoryFolder(category)).joinToString("/", postfix = "/")

  /** All regular files under [source] (or [source] itself when it is a file), with paths relative to it. */
  fun listFiles(source: File): List<Pair<File, String>> {
    if (source.isFile) return listOf(source to source.name)
    if (!source.isDirectory) return emptyList()
    return source.walkTopDown()
      .filter { it.isFile }
      .map { it to it.relativeTo(source).invariantSeparatorsPath }
      .sortedBy { it.second }
      .toList()
  }

  /** Deletes empty directories under (and including) [dir], deepest first. */
  fun deleteEmptyDirs(dir: File) {
    if (!dir.isDirectory) return
    dir.walkBottomUp().filter { it.isDirectory }.forEach { d ->
      if (d.list()?.isEmpty() == true) d.delete()
    }
  }
}
