package nl.milzor.nzbplus.core.model

import kotlinx.serialization.Serializable

/** A parsed .nzb document: metadata from the `<head>` plus the files it describes. */
@Serializable
data class NzbDocument(
  val meta: Map<String, String> = emptyMap(),
  val files: List<NzbFile>,
) {
  val totalBytes: Long get() = files.sumOf { it.totalBytes }
  val password: String? get() = meta["password"]
}

@Serializable
data class NzbFile(
  val subject: String,
  val poster: String = "",
  /** Unix timestamp in seconds, as in the nzb `date` attribute. */
  val date: Long = 0,
  val groups: List<String> = emptyList(),
  val segments: List<NzbSegment>,
) {
  /** Filename taken from the quoted part of the subject, or the whole subject as fallback. */
  val filename: String get() = filenameFromSubject(subject)
  val totalBytes: Long get() = segments.sumOf { it.bytes }
  val isPar2: Boolean get() = filename.endsWith(".par2", ignoreCase = true)
}

@Serializable
data class NzbSegment(
  val number: Int,
  /** Encoded size as stated in the nzb, used for progress only. */
  val bytes: Long,
  /** Message-ID without angle brackets. */
  val messageId: String,
)

private val quotedName = Regex("\"([^\"]+)\"")

fun filenameFromSubject(subject: String): String =
  quotedName.find(subject)?.groupValues?.get(1)?.trim() ?: subject.trim()
