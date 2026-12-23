package nl.milzor.nzbplus.demo

import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import nl.milzor.nzbplus.core.api.DownloadManager
import nl.milzor.nzbplus.core.api.DuplicateMatch
import nl.milzor.nzbplus.ui.preview.nameDuplicate
import nl.milzor.nzbplus.core.api.GlobalStatus
import nl.milzor.nzbplus.core.api.HistoryItem
import nl.milzor.nzbplus.core.api.JobStatus
import nl.milzor.nzbplus.core.api.Priority
import nl.milzor.nzbplus.core.api.QueueItem
import nl.milzor.nzbplus.core.api.UserMessage
import nl.milzor.nzbplus.core.api.StageLog

/** Texts the simulation writes into the queue and history, localised by the app. */
interface DemoTexts {
  fun stageName(status: JobStatus): String
  fun downloaded(seconds: Long): String
  fun verifyOk(): String
  fun verifyDamaged(): String
  fun repaired(blocks: Int): String
  fun repairFailed(): String
  fun extracted(): String
  fun moved(folder: String): String
  fun stageDetail(status: JobStatus, percent: Int): String
}

/**
 * Simulated [DownloadManager] for demo mode (Play review, trying the app without a Usenet
 * provider). Nothing touches the network or storage: a loop moves jobs through downloading,
 * verifying, repairing, extracting and moving into the history. Jobs whose name contains
 * "damaged" fail during repair, so both outcomes can be seen.
 */
class DemoDownloadManager(
  private val texts: DemoTexts,
  scope: CoroutineScope? = null,
  private val tickMillis: Long = 500,
  private val lineSpeed: Long = 18 * MiB,
  now: Long = System.currentTimeMillis(),
) : DownloadManager {
  private val _queue = MutableStateFlow(sampleQueue(now))
  private val _history = MutableStateFlow(sampleHistory(now))
  private val _status = MutableStateFlow(GlobalStatus(freeSpaceBytes = 48 * GiB))
  private val stageLogs = mutableMapOf<String, MutableList<StageLog>>()
  private val samples = AtomicInteger()

  override val queue: StateFlow<List<QueueItem>> = _queue.asStateFlow()
  override val history: StateFlow<List<HistoryItem>> = _history.asStateFlow()
  override val status: StateFlow<GlobalStatus> = _status.asStateFlow()

  init {
    refreshStatus()
    scope?.launch {
      while (isActive) {
        delay(tickMillis)
        tick(tickMillis / 1000.0)
      }
    }
  }

  /** Adds a neutral sample job, for reviewers who have no .nzb file at hand. */
  fun addSample(): String {
    val n = samples.incrementAndGet()
    val item = QueueItem(
      id = UUID.randomUUID().toString(),
      name = "sample-dataset-part-$n",
      status = JobStatus.QUEUED,
      category = "",
      totalBytes = 420 * MiB,
      downloadedBytes = 0,
      fileCount = 12,
      missingArticles = if (n % 2 == 0) 9 else 0,
      addedAt = System.currentTimeMillis(),
    )
    _queue.update { it + item }
    refreshStatus()
    return item.id
  }

  /** Advances the simulation by [seconds]. Public so tests can drive it without a clock. */
  fun tick(seconds: Double) {
    val paused = _status.value.paused
    val limit = _status.value.speedLimit
    val finished = mutableListOf<QueueItem>()
    _queue.update { items ->
      var slotUsed = false
      items.map { item ->
        when (item.status) {
          JobStatus.QUEUED, JobStatus.FETCHING, JobStatus.DOWNLOADING -> {
            if (paused || slotUsed) {
              item.copy(status = JobStatus.QUEUED, speed = 0, etaSeconds = null)
            } else {
              slotUsed = true
              val speed = if (limit > 0) min(limit, lineSpeed) else lineSpeed
              val done = min(item.totalBytes, item.downloadedBytes + (speed * seconds).toLong())
              val files = if (item.totalBytes == 0L) item.fileCount else (item.fileCount * done / item.totalBytes).toInt()
              if (done >= item.totalBytes) {
                log(item.id, StageLog(texts.stageName(JobStatus.DOWNLOADING), true, texts.downloaded(item.totalBytes / speed), item.totalBytes / speed))
                item.copy(status = JobStatus.VERIFYING, downloadedBytes = done, filesDone = item.fileCount, speed = 0, etaSeconds = null, stageProgress = 0f, stageDetail = UserMessage.text(texts.stageDetail(JobStatus.VERIFYING, 0)))
              } else {
                item.copy(status = JobStatus.DOWNLOADING, downloadedBytes = done, filesDone = files, speed = speed, etaSeconds = (item.totalBytes - done) / speed.coerceAtLeast(1))
              }
            }
          }
          JobStatus.VERIFYING, JobStatus.REPAIRING, JobStatus.EXTRACTING, JobStatus.MOVING -> {
            val progress = item.stageProgress + (seconds / STAGE_SECONDS).toFloat()
            if (progress < 1f) {
              item.copy(stageProgress = progress, stageDetail = UserMessage.text(texts.stageDetail(item.status, (progress * 100).toInt())))
            } else {
              val next = nextStage(item)
              if (next == null || next == JobStatus.FAILED) finished += item.copy(status = next ?: JobStatus.COMPLETED)
              next?.let { item.copy(status = it, stageProgress = 0f, stageDetail = UserMessage.text(texts.stageDetail(it, 0))) } ?: item
            }
          }
          else -> item.copy(speed = 0)
        }
      }.filterNot { item -> finished.any { it.id == item.id } }
    }
    if (finished.isNotEmpty()) {
      _history.update { history ->
        finished.map { item ->
          val failed = item.status == JobStatus.FAILED
          HistoryItem(
            id = item.id,
            name = item.name,
            status = if (failed) JobStatus.FAILED else JobStatus.COMPLETED,
            category = item.category,
            totalBytes = item.totalBytes,
            completedAt = System.currentTimeMillis(),
            downloadSeconds = stageLogs[item.id]?.firstOrNull()?.seconds ?: 0,
            path = if (failed) "" else destination(item),
            failMessage = if (failed) texts.repairFailed() else null,
            stages = stageLogs.remove(item.id).orEmpty(),
          )
        } + history
      }
    }
    refreshStatus()
  }

  private fun destination(item: QueueItem) =
    "Download/NZB+ (demo)/" + (if (item.category.isNotEmpty()) item.category + "/" else "") + item.name

  private fun nextStage(item: QueueItem): JobStatus? {
    val hopeless = item.name.contains("damaged", ignoreCase = true)
    return when (item.status) {
      JobStatus.VERIFYING -> {
        val damaged = item.missingArticles > 0 || hopeless
        log(item.id, StageLog(texts.stageName(JobStatus.VERIFYING), !damaged, if (damaged) texts.verifyDamaged() else texts.verifyOk(), STAGE_SECONDS.toLong()))
        if (damaged) JobStatus.REPAIRING else JobStatus.EXTRACTING
      }
      JobStatus.REPAIRING ->
        if (hopeless) {
          log(item.id, StageLog(texts.stageName(JobStatus.REPAIRING), false, texts.repairFailed(), STAGE_SECONDS.toLong()))
          JobStatus.FAILED
        } else {
          log(item.id, StageLog(texts.stageName(JobStatus.REPAIRING), true, texts.repaired(item.missingArticles), STAGE_SECONDS.toLong()))
          JobStatus.EXTRACTING
        }
      JobStatus.EXTRACTING -> {
        log(item.id, StageLog(texts.stageName(JobStatus.EXTRACTING), true, texts.extracted(), STAGE_SECONDS.toLong()))
        JobStatus.MOVING
      }
      JobStatus.MOVING -> {
        log(item.id, StageLog(texts.stageName(JobStatus.MOVING), true, texts.moved(destination(item)), 1))
        null
      }
      else -> null
    }
  }

  private fun log(id: String, entry: StageLog) {
    stageLogs.getOrPut(id) { mutableListOf() } += entry
  }

  private fun refreshStatus() {
    val items = _queue.value
    _status.update { status ->
      val speed = items.sumOf { it.speed }
      val remaining = items.sumOf { (it.totalBytes - it.downloadedBytes).coerceAtLeast(0) }
      status.copy(
        speed = speed,
        remainingBytes = remaining,
        etaSeconds = if (speed > 0) remaining / speed else null,
        activeConnections = if (speed > 0) 8 else 0,
      )
    }
  }

  override suspend fun addNzb(name: String, nzb: ByteArray, category: String, priority: Priority, password: String?): String {
    val id = UUID.randomUUID().toString()
    val size = (nzb.size.toLong() * 3_000).coerceIn(200 * MiB, 2 * GiB)
    val item = QueueItem(
      id = id,
      name = name,
      status = JobStatus.QUEUED,
      priority = priority,
      category = category,
      totalBytes = size,
      downloadedBytes = 0,
      fileCount = (size / (50 * MiB)).toInt().coerceAtLeast(1),
      addedAt = System.currentTimeMillis(),
      password = password,
    )
    _queue.update { if (priority == Priority.FORCE) listOf(item) + it else it + item }
    refreshStatus()
    return id
  }

  override suspend fun pauseAll() {
    _status.update { it.copy(paused = true) }
    tick(0.0)
  }

  override suspend fun resumeAll() {
    _status.update { it.copy(paused = false) }
  }

  override suspend fun pause(id: String) {
    _queue.update { items -> items.map { if (it.id == id) it.copy(status = JobStatus.PAUSED, speed = 0, etaSeconds = null) else it } }
    refreshStatus()
  }

  override suspend fun resume(id: String) {
    _queue.update { items -> items.map { if (it.id == id && it.status == JobStatus.PAUSED) it.copy(status = JobStatus.QUEUED) else it } }
  }

  override suspend fun remove(id: String, deleteFiles: Boolean) {
    _queue.update { items -> items.filterNot { it.id == id } }
    refreshStatus()
  }

  override suspend fun move(id: String, toIndex: Int) {
    _queue.update { items ->
      val item = items.firstOrNull { it.id == id } ?: return@update items
      val rest = items - item
      rest.toMutableList().apply { add(toIndex.coerceIn(0, rest.size), item) }
    }
  }

  override suspend fun setPriority(id: String, priority: Priority) {
    _queue.update { items -> items.map { if (it.id == id) it.copy(priority = priority) else it } }
  }

  override suspend fun setSpeedLimit(bytesPerSecond: Long) {
    _status.update { it.copy(speedLimit = bytesPerSecond.coerceAtLeast(0)) }
  }

  override suspend fun setPassword(id: String, password: String?) {
    val value = password?.takeIf { it.isNotEmpty() }
    _queue.update { items -> items.map { if (it.id == id) it.copy(password = value) else it } }
  }

  override suspend fun retry(historyId: String, password: String?) {
    val item = _history.value.firstOrNull { it.id == historyId } ?: return
    _history.update { list -> list.filterNot { it.id == historyId } }
    _queue.update {
      it + QueueItem(
        id = item.id,
        // A retried "damaged" job succeeds, as if more recovery data was found.
        name = item.name.replace("damaged", "retried", ignoreCase = true),
        status = JobStatus.QUEUED,
        category = item.category,
        totalBytes = item.totalBytes,
        downloadedBytes = 0,
        fileCount = 10,
        addedAt = System.currentTimeMillis(),
        password = password?.takeIf { it.isNotEmpty() },
      )
    }
    refreshStatus()
  }

  override suspend fun removeHistory(id: String, deleteFiles: Boolean) {
    _history.update { list -> list.filterNot { it.id == id } }
  }

  override suspend fun clearHistory() {
    _history.value = emptyList()
  }

  /** The simulation has no message-ids, so only names are compared. */
  override suspend fun findDuplicate(nzb: ByteArray, name: String): DuplicateMatch? =
    nameDuplicate(name, _queue.value, _history.value)

  companion object {
    private const val MiB = 1024L * 1024L
    private const val GiB = 1024L * MiB
    private const val STAGE_SECONDS = 4.0

    /** Neutral sample jobs: open-source software, open data and the user's own archives. */
    fun sampleQueue(now: Long): List<QueueItem> = listOf(
      QueueItem(
        id = "demo-q1", name = "ubuntu-24.04.3-desktop-amd64", status = JobStatus.DOWNLOADING,
        priority = Priority.HIGH, category = "software", totalBytes = 1_536 * MiB, downloadedBytes = 410 * MiB,
        fileCount = 32, filesDone = 8, addedAt = now - 600_000,
      ),
      QueueItem(
        id = "demo-q2", name = "openstreetmap-benelux-2026-12", status = JobStatus.QUEUED,
        category = "maps", totalBytes = 900 * MiB, downloadedBytes = 0, fileCount = 18, missingArticles = 14,
        addedAt = now - 300_000,
      ),
      QueueItem(
        id = "demo-q3", name = "debian-13.1.0-amd64-netinst", status = JobStatus.QUEUED,
        category = "software", totalBytes = 760 * MiB, downloadedBytes = 0, fileCount = 16, addedAt = now - 200_000,
      ),
      QueueItem(
        id = "demo-q4", name = "my-project-backup-2026-damaged", status = JobStatus.PAUSED, priority = Priority.LOW,
        category = "backups", totalBytes = 640 * MiB, downloadedBytes = 120 * MiB, fileCount = 14, filesDone = 2,
        missingArticles = 40, addedAt = now - 100_000,
      ),
    )

    fun sampleHistory(now: Long): List<HistoryItem> = listOf(
      HistoryItem(
        id = "demo-h1", name = "libreoffice-25.8-linux-x86_64", status = JobStatus.COMPLETED, category = "software",
        totalBytes = 356 * MiB, completedAt = now - 900_000, downloadSeconds = 29,
        path = "Download/NZB+ (demo)/software/libreoffice-25.8-linux-x86_64",
      ),
      HistoryItem(
        id = "demo-h2", name = "blender-4.5-linux-x64", status = JobStatus.COMPLETED, category = "software",
        totalBytes = 412 * MiB, completedAt = now - 86_400_000, downloadSeconds = 35,
        path = "Download/NZB+ (demo)/software/blender-4.5-linux-x64",
      ),
    )
  }
}
