package nl.milzor.nzbplus.core.engine

import java.security.MessageDigest
import nl.milzor.nzbplus.core.api.DuplicateMatch
import nl.milzor.nzbplus.core.api.JobStatus
import nl.milzor.nzbplus.core.model.NzbDocument

/**
 * Duplicate detection like SABnzbd's: by content (the article message-ids) and by name.
 */
internal object Duplicates {
  private val passwordInName = Regex("\\{\\{.*?\\}\\}")
  private val nzbExtension = Regex("\\.nzb(\\.gz)?$", RegexOption.IGNORE_CASE)
  private val separators = Regex("[^\\p{L}\\p{N}]+")

  /**
   * SHA-256 (hex) over the sorted, de-duplicated segment message-ids. Subjects, posters, file order,
   * segment numbers and XML formatting don't matter, so a re-formatted nzb of the same post matches.
   * Null when the nzb has no segments.
   */
  fun fingerprint(nzb: NzbDocument): String? {
    val ids = nzb.files.flatMap { f -> f.segments.map { it.messageId.trim().removePrefix("<").removeSuffix(">") } }
      .filter { it.isNotEmpty() }
      .toSortedSet()
    if (ids.isEmpty()) return null
    val digest = MessageDigest.getInstance("SHA-256")
    for (id in ids) {
      digest.update(id.toByteArray(Charsets.UTF_8))
      digest.update('\n'.code.toByte())
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
  }

  /** `My.Show_S01E01 {{secret}}.nzb` -> `my show s01e01`: lower case, no password or extension, separators collapsed. */
  fun normalizedName(name: String): String =
    name.replace(passwordInName, " ")
      .trim()
      .replace(nzbExtension, "")
      .lowercase()
      .replace(separators, " ")
      .trim()

  /** An earlier job as seen by [best]. [fingerprint] is null for history from before duplicate detection. */
  class Candidate(
    val where: DuplicateMatch.Where,
    val name: String,
    val completedAt: Long?,
    val status: JobStatus,
    val fingerprint: String?,
    val normalizedName: String,
  )

  /**
   * The best match for an nzb with [fingerprint] and [normalizedName] among [candidates] (queue
   * first, then history newest first): content matches before name matches, queue before history,
   * completed before failed, otherwise the order given.
   */
  fun best(fingerprint: String?, normalizedName: String, candidates: List<Candidate>): DuplicateMatch? {
    val matches = candidates.mapNotNull { c ->
      val byContent = fingerprint != null && c.fingerprint == fingerprint
      val byName = normalizedName.isNotEmpty() && c.normalizedName == normalizedName
      if (byContent || byName) c to byContent else null
    }
    val (c, byContent) = matches.sortedWith(
      compareBy<Pair<Candidate, Boolean>>(
        { !it.second },
        { it.first.where != DuplicateMatch.Where.QUEUE },
        { it.first.status == JobStatus.FAILED },
      ),
    ).firstOrNull() ?: return null
    return DuplicateMatch(c.where, c.name, c.completedAt, c.status, byContent)
  }
}
