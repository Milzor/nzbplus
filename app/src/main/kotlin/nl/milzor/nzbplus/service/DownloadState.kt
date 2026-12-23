package nl.milzor.nzbplus.service

import nl.milzor.nzbplus.core.api.GlobalStatus
import nl.milzor.nzbplus.core.api.JobStatus
import nl.milzor.nzbplus.core.api.QueueItem
import nl.milzor.nzbplus.R
import nl.milzor.nzbplus.ui.format.Formats
import nl.milzor.nzbplus.ui.text.Strings
import nl.milzor.nzbplus.ui.text.message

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

  fun snapshot(queue: List<QueueItem>, status: GlobalStatus, waitingForWifi: Boolean, strings: Strings): Snapshot {
    val fmt = Formats(strings)
    val pending = queue.filter { it.status != JobStatus.COMPLETED && it.status != JobStatus.FAILED }
    val current = pending.firstOrNull { it.status in working } ?: pending.firstOrNull()
    val subText = if (pending.size > 1) strings.plural(R.plurals.notif_queue_count, pending.size, pending.size) else null
    if (current == null) return Snapshot(strings.get(R.string.app_name), strings.get(R.string.notif_queue_empty), 0, null, status.paused)

    if (current.status in postProcessing) {
      val stage = strings.get(
        when (current.status) {
          JobStatus.VERIFYING -> R.string.status_verifying
          JobStatus.REPAIRING -> R.string.status_repairing
          JobStatus.EXTRACTING -> R.string.status_extracting
          else -> R.string.status_moving
        },
      )
      val pct = (current.stageProgress * 100).toInt().coerceIn(0, 100)
      val detail = current.stageDetail?.let { strings.message(it) }?.takeIf { it.isNotBlank() } ?: fmt.percent(pct)
      return Snapshot(current.name, strings.get(R.string.notif_stage, stage, detail), pct, subText, status.paused)
    }

    val pct = (current.progress * 100).toInt().coerceIn(0, 100)
    val pctText = fmt.percent(pct)
    val text = when {
      waitingForWifi -> strings.get(R.string.notif_waiting_wifi, pctText)
      status.paused -> strings.get(R.string.notif_paused, pctText)
      current.status == JobStatus.PAUSED -> strings.get(R.string.notif_job_paused, pctText)
      current.status == JobStatus.FETCHING -> strings.get(R.string.notif_fetching, pctText)
      else -> {
        val speed = if (status.speed > 0) status.speed else current.speed
        val eta = current.etaSeconds ?: status.etaSeconds
        listOfNotNull(pctText, fmt.speed(speed), eta?.takeIf { it > 0 }?.let { strings.get(R.string.eta_left, fmt.duration(it)) })
          .joinToString(" · ")
      }
    }
    return Snapshot(current.name, text, pct, subText, status.paused)
  }
}
