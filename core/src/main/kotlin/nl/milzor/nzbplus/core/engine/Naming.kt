package nl.milzor.nzbplus.core.engine

/** Filename and job-name helpers, modelled on SABnzbd's sanitizing and par2 naming rules. */
internal object Naming {
  private val illegal = Regex("[\\\\/:*?\"<>|\\x00-\\x1F]")
  private val passwordInName = Regex("\\{\\{(.*?)\\}\\}")
  private val par2Volume = Regex("\\.vol\\d+[+-]\\d+\\.par2$", RegexOption.IGNORE_CASE)
  private val par2Ext = Regex("\\.par2$", RegexOption.IGNORE_CASE)

  /** Makes [name] safe as a single path component. */
  fun sanitize(name: String): String {
    var s = name.replace(illegal, "_").trim().trim('.').trim()
    if (s.length > 200) {
      val dot = s.lastIndexOf('.')
      val ext = if (dot > 0 && s.length - dot <= 16) s.substring(dot) else ""
      s = s.take(200 - ext.length) + ext
    }
    return s.ifEmpty { "bestand" }
  }

  /** Splits `Name {{secret}}` into ("Name", "secret"), like SABnzbd. Also strips a trailing `.nzb`. */
  fun splitJobName(raw: String): Pair<String, String?> {
    val match = passwordInName.find(raw)
    val password = match?.groupValues?.get(1)?.takeIf { it.isNotEmpty() }
    var name = if (match != null) raw.removeRange(match.range) else raw
    name = name.trim()
    if (name.endsWith(".nzb", ignoreCase = true)) name = name.dropLast(4).trim()
    return name.ifEmpty { "Download" } to password
  }

  fun isPar2(filename: String): Boolean = par2Ext.containsMatchIn(filename)

  fun isPar2Volume(filename: String): Boolean = par2Volume.containsMatchIn(filename)

  /** Name of the par2 set a par2 file belongs to: `movie.vol03+04.par2` -> `movie`. */
  fun par2SetName(filename: String): String =
    filename.replace(par2Volume, "").replace(par2Ext, "").lowercase()
}
