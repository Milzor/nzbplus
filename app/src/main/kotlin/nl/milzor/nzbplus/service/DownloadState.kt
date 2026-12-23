package nl.milzor.nzbplus.service

import java.util.Locale
import nl.milzor.nzbplus.core.api.GlobalStatus
import nl.milzor.nzbplus.core.api.JobStatus
import nl.milzor.nzbplus.core.api.QueueItem

/** Pure helpers that turn engine state into what the service and notification need. */
object DownloadState {

  private val postProcessing = setOf(
    JobStatus.VERIFYING,
    JobStatus.REPAIRING,
    JobStatus.EXTRACTING,
    JobStatus.MOVING,
  )

  private val working = setOf(JobStatus.FETCHING, JobStatus.DOWNLOADING) + postProcessing

  /** Work that keeps the service (and its notification) alive, including paused or queued jobs. */
  fun hasPendingWork(queue: List<QueueItem>): Boolean =
    queue.any { it.status != JobStatus.COMPLETED && it.status != JobStatus.FAILED }

  /** True when the device should stay awake: something is downloading or post-processing. */
  fun isBusy(queue: List<QueueItem>, status: GlobalStatus): Boolean {
    if (queue.any { it.status in postProcessing }) return true
    if (status.paused) return false
    return queue.any { it.status in working || it.status == JobStatus.QUEUED }
  }

  /**
   * Whether the background transfer (UIDT job or dataSync service) should keep running: something
   * is downloading, queued or post-processing, or the queue waits for Wi-Fi and resumes by itself.
   * A queue paused by the user does not keep it alive; then a notification offers Resume.
   */
  fun keepRunning(queue: List<QueueItem>, status: GlobalStatus, waitingForWifi: Boolean): Boolean =
    isBusy(queue, status) || (waitingForWifi && hasPendingWork(queue))

  /** Downloaded and total bytes of the unfinished jobs, for JobScheduler's transfer estimate. */
  fun bytes(queue: List<QueueItem>): Pair<Long, Long> {
    val pending = queue.filter { it.status != JobStatus.COMPLETED && it.status != JobStatus.FAILED }
    return pending.sumOf { it.downloadedBytes.coerceAtMost(it.totalBytes) } to pending.sumOf { it.totalBytes }
  }

  data class Snapshot(
    val title: String,
    val text: String,
    /** 0..100, or null for an indeterminate bar. */
    val percent: Int?,
    val subText: String?,
    val paused: Boolean,
  )

  fun snapshot(queue: List<QueueItem>, status: GlobalStatus, waitingForWifi: Boolean): Snapshot {
    val pending = queue.filter { it.status != JobStatus.COMPLETED && it.status != JobStatus.FAILED }
    val current = pending.firstOrNull { it.status in working } ?: pending.firstOrNull()
    val subText = if (pending.size > 1) "${pending.size} in wachtrij" else null
    if (current == null) return Snapshot("NZB+", "Wachtrij is leeg", 0, null, status.paused)

    if (current.status in postProcessing) {
      val stage = when (current.status) {
        JobStatus.VERIFYING -> "Controleren"
        JobStatus.REPAIRING -> "Repareren"
        JobStatus.EXTRACTING -> "Uitpakken"
        else -> "Verplaatsen"
      }
      val pct = (current.stageProgress * 100).toInt().coerceIn(0, 100)
      val detail = current.stageDetail.ifBlank { "$pct%" }
      return Snapshot(current.name, "$stage · $detail", pct, subText, status.paused)
    }

    val pct = (current.progress * 100).toInt().coerceIn(0, 100)
    val text = when {
      waitingForWifi -> "Wacht op wifi · $pct%"
      status.paused -> "Gepauzeerd · $pct%"
      current.status == JobStatus.PAUSED -> "Job gepauzeerd · $pct%"
      current.status == JobStatus.FETCHING -> "Ophalen · $pct%"
      else -> {
        val speed = if (status.speed > 0) status.speed else current.speed
        val eta = current.etaSeconds ?: status.etaSeconds
        listOfNotNull("$pct%", formatSpeed(speed), eta?.let { "nog ${formatEta(it)}" }).joinToString(" · ")
      }
    }
    return Snapshot(current.name, text, pct, subText, status.paused)
  }

  private val nl: Locale = Locale.forLanguageTag("nl-NL")

  fun formatSpeed(bytesPerSecond: Long): String = "${formatBytes(bytesPerSecond)}/s"

  fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = listOf("KB", "MB", "GB", "TB")
    var value = bytes / 1024.0
    var unit = 0
    while (value >= 1024 && unit < units.lastIndex) {
      value /= 1024
      unit++
    }
    return String.format(nl, if (value >= 100) "%.0f %s" else "%.1f %s", value, units[unit])
  }

  fun formatEta(seconds: Long): String {
    val s = seconds.coerceAtLeast(0)
    return when {
      s < 60 -> "$s s"
      s < 3600 -> "${s / 60} min"
      s < 86400 -> String.format(nl, "%d u %02d min", s / 3600, (s % 3600) / 60)
      else -> "${s / 86400} d ${(s % 86400) / 3600} u"
    }
  }
}
