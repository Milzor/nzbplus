package nl.milzor.nzbplus.ui.preview

import java.util.UUID
import kotlin.math.min
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import nl.milzor.nzbplus.core.api.AppSettings
import nl.milzor.nzbplus.core.api.Category
import nl.milzor.nzbplus.core.api.DownloadManager
import nl.milzor.nzbplus.core.api.DuplicateMatch
import nl.milzor.nzbplus.core.api.GlobalStatus
import nl.milzor.nzbplus.core.api.HistoryItem
import nl.milzor.nzbplus.core.api.JobStatus
import nl.milzor.nzbplus.core.api.MessageKey
import nl.milzor.nzbplus.core.api.Priority
import nl.milzor.nzbplus.core.api.QueueItem
import nl.milzor.nzbplus.core.api.ServerConfig
import nl.milzor.nzbplus.core.api.ServerTestResult
import nl.milzor.nzbplus.core.api.ServerTester
import nl.milzor.nzbplus.core.api.SettingsRepository
import nl.milzor.nzbplus.core.api.StageLog
import nl.milzor.nzbplus.core.api.Step
import nl.milzor.nzbplus.core.api.UserMessage

private const val MiB = 1024L * 1024L
private const val GiB = 1024L * MiB

/** Static sample data for previews and the demo build. */
object SampleData {
  private const val Now = 1_798_034_700_000L // 23 dec 2026 14:05 CET

  val queue: List<QueueItem> =
    listOf(
      QueueItem(
        id = "q1",
        name = "Ubuntu.24.04.3.Desktop.amd64.ISO-NZBPLUS",
        status = JobStatus.DOWNLOADING,
        priority = Priority.HIGH,
        category = "software",
        totalBytes = 6_120 * MiB,
        downloadedBytes = 2_890 * MiB,
        speed = 23 * MiB + 400 * 1024,
        etaSeconds = 138,
        fileCount = 64,
        filesDone = 30,
        addedAt = Now - 600_000,
      ),
      QueueItem(
        id = "q2",
        name = "Big.Buck.Bunny.2008.2160p.UHD.BluRay.x265-OPEN",
        status = JobStatus.EXTRACTING,
        category = "films",
        totalBytes = 14 * GiB + 300 * MiB,
        downloadedBytes = 14 * GiB + 300 * MiB,
        fileCount = 151,
        filesDone = 151,
        addedAt = Now - 3_600_000,
        stageProgress = 0.62f,
        stageDetail = UserMessage.of(MessageKey.EXTRACTING_FILE, "bbb.part07.rar"),
      ),
      QueueItem(
        id = "q3",
        name = "Sintel.2010.1080p.Open.Movie.Project",
        status = JobStatus.REPAIRING,
        category = "films",
        totalBytes = 4_350 * MiB,
        downloadedBytes = 4_350 * MiB,
        fileCount = 48,
        filesDone = 48,
        missingArticles = 37,
        addedAt = Now - 4_000_000,
        stageProgress = 0.28f,
        stageDetail = UserMessage.of(MessageKey.PAR2_REPAIRING),
      ),
      QueueItem(
        id = "q4",
        name = "Debian.13.0.0.amd64.DVD.Collection",
        status = JobStatus.QUEUED,
        category = "software",
        totalBytes = 11 * GiB + 512 * MiB,
        downloadedBytes = 0,
        fileCount = 120,
        addedAt = Now - 200_000,
      ),
      QueueItem(
        id = "q5",
        name = "Tears.of.Steel.2012.4K.Open.Movie",
        status = JobStatus.PAUSED,
        priority = Priority.LOW,
        category = "films",
        totalBytes = 8 * GiB,
        downloadedBytes = 1_200 * MiB,
        fileCount = 82,
        filesDone = 11,
        addedAt = Now - 100_000,
      ),
    )

  val history: List<HistoryItem> =
    listOf(
      HistoryItem(
        id = "h1",
        name = "Elephants.Dream.2006.1080p.Open.Movie",
        status = JobStatus.COMPLETED,
        category = "films",
        totalBytes = 2_840 * MiB,
        completedAt = Now - 900_000,
        downloadSeconds = 252,
        path = "Download/NZB+/films/Elephants.Dream.2006.1080p.Open.Movie",
        stages =
          listOf(
            StageLog(Step.DOWNLOAD, true, UserMessage.of(MessageKey.DOWNLOAD_COMPLETE), 252),
            StageLog(Step.VERIFY, true, UserMessage.of(MessageKey.ALL_FILES_OK), 18),
            StageLog(Step.EXTRACT, true, UserMessage.of(MessageKey.FILES_EXTRACTED, 3), 41),
            StageLog(Step.MOVE, true, UserMessage.of(MessageKey.MOVED_TO, "Download/NZB+/films"), 6),
          ),
      ),
      HistoryItem(
        id = "h2",
        name = "Cosmos.Laundromat.2015.WEB-DL.1080p",
        status = JobStatus.FAILED,
        category = "series",
        totalBytes = 1_430 * MiB,
        completedAt = Now - 86_400_000 - 3_000_000,
        downloadSeconds = 131,
        path = "",
        failure = UserMessage.of(MessageKey.REPAIR_NOT_POSSIBLE_BLOCKS, 94),
        stages =
          listOf(
            StageLog(Step.DOWNLOAD, true, UserMessage.of(MessageKey.DOWNLOAD_COMPLETE_MISSING, 1832), 131),
            StageLog(Step.VERIFY, false, UserMessage.of(MessageKey.REPAIR_NEEDS_MORE_BLOCKS), 22),
            StageLog(Step.REPAIR, false, UserMessage.of(MessageKey.REPAIR_NOT_POSSIBLE_BLOCKS, 94), 9),
          ),
      ),
      HistoryItem(
        id = "h3",
        name = "LibreOffice.25.8.Linux.x86-64.deb",
        status = JobStatus.COMPLETED,
        category = "software",
        totalBytes = 356 * MiB,
        completedAt = Now - 5 * 86_400_000L,
        downloadSeconds = 29,
        path = "Download/NZB+/software/LibreOffice.25.8.Linux.x86-64.deb",
        stages =
          listOf(
            StageLog(Step.DOWNLOAD, true, UserMessage.of(MessageKey.DOWNLOAD_COMPLETE), 29),
            StageLog(Step.VERIFY, true, UserMessage.of(MessageKey.ALL_FILES_OK), 3),
            StageLog(Step.MOVE, true, UserMessage.of(MessageKey.MOVED_TO, "Download/NZB+/software"), 1),
          ),
      ),
    )

  val status =
    GlobalStatus(
      paused = false,
      speed = 23 * MiB + 400 * 1024,
      speedLimit = 0,
      remainingBytes = 3_230 * MiB + 11 * GiB + 512 * MiB + 6_992 * MiB,
      etaSeconds = 1_016,
      activeConnections = 16,
      freeSpaceBytes = 48 * GiB + 300 * MiB,
    )

  val settings =
    AppSettings(
      servers =
        listOf(
          ServerConfig(
            id = "s1",
            name = "Hoofdserver",
            host = "news.example-usenet.nl",
            port = 563,
            ssl = true,
            username = "remco",
            password = "geheim",
            connections = 20,
            priority = 0,
            retentionDays = 5_800,
          ),
          ServerConfig(
            id = "s2",
            name = "Blokaccount (backup)",
            host = "block.example.com",
            port = 119,
            ssl = false,
            connections = 8,
            priority = 1,
            enabled = false,
          ),
        ),
      categories = listOf(Category("films", "Films"), Category("series", "Series"), Category("software")),
      completeFolderUri = "",
    )
}

/**
 * In-memory [DownloadManager] that pretends to download: when [scope] is given, a loop moves jobs
 * through downloading, verifying, repairing, extracting and moving, and then into the history.
 * Jobs whose name contains "kapot" fail during repair. Without a scope the state stays as given.
 */
class FakeDownloadManager(
  private val scope: CoroutineScope? = null,
  initialQueue: List<QueueItem> = SampleData.queue,
  initialHistory: List<HistoryItem> = SampleData.history,
  private val tickMillis: Long = 500,
  private val lineSpeed: Long = 24 * MiB,
  freeSpace: Long = 48 * GiB + 300 * MiB,
) : DownloadManager {
  private val _queue = MutableStateFlow(initialQueue)
  private val _history = MutableStateFlow(initialHistory)
  private val _status = MutableStateFlow(GlobalStatus(freeSpaceBytes = freeSpace))
  private val stageLogs = mutableMapOf<String, MutableList<StageLog>>()

  override val queue: StateFlow<List<QueueItem>> = _queue.asStateFlow()
  override val history: StateFlow<List<HistoryItem>> = _history.asStateFlow()
  override val status: StateFlow<GlobalStatus> = _status.asStateFlow()

  /** Number of calls per action, handy in tests. */
  val calls = mutableListOf<String>()

  init {
    refreshStatus()
    scope?.launch {
      while (isActive) {
        delay(tickMillis)
        tick(tickMillis / 1000.0)
      }
    }
  }

  /** Advances the simulation by [seconds]. Public so tests can drive it without a clock. */
  fun tick(seconds: Double) {
    val paused = _status.value.paused
    val limit = _status.value.speedLimit
    val finished = mutableListOf<QueueItem>()
    _queue.update { items ->
      var downloadSlotUsed = false
      items.map { item ->
        when (item.status) {
          JobStatus.QUEUED, JobStatus.FETCHING, JobStatus.DOWNLOADING -> {
            if (paused || downloadSlotUsed) {
              item.copy(status = if (item.downloadedBytes > 0) JobStatus.QUEUED else item.status, speed = 0, etaSeconds = null)
            } else {
              downloadSlotUsed = true
              val speed = (if (limit > 0) min(limit, lineSpeed) else lineSpeed) * (90 + Random.nextInt(20)) / 100
              val done = min(item.totalBytes, item.downloadedBytes + (speed * seconds).toLong())
              val files = if (item.totalBytes == 0L) item.fileCount else (item.fileCount * done / item.totalBytes).toInt()
              if (done >= item.totalBytes) {
                log(item.id, StageLog(Step.DOWNLOAD, true, UserMessage.of(MessageKey.DOWNLOAD_COMPLETE), item.totalBytes / speed))
                item.copy(status = JobStatus.VERIFYING, downloadedBytes = done, filesDone = item.fileCount, speed = 0, etaSeconds = null, stageProgress = 0f, stageDetail = UserMessage.of(MessageKey.PAR2_VERIFYING))
              } else {
                item.copy(status = JobStatus.DOWNLOADING, downloadedBytes = done, filesDone = files, speed = speed, etaSeconds = (item.totalBytes - done) / speed.coerceAtLeast(1))
              }
            }
          }
          JobStatus.VERIFYING, JobStatus.REPAIRING, JobStatus.EXTRACTING, JobStatus.MOVING -> {
            val progress = item.stageProgress + (seconds / 4.0).toFloat()
            if (progress < 1f) {
              item.copy(stageProgress = progress, stageDetail = stageDetail(item.status, progress))
            } else {
              val next = nextStage(item)
              if (next == null || next == JobStatus.FAILED) finished += item.copy(status = next ?: JobStatus.COMPLETED)
              next?.let { item.copy(status = it, stageProgress = 0f, stageDetail = stageDetail(it, 0f)) } ?: item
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
            path = if (failed) "" else "Download/NZB+/" + (if (item.category.isNotEmpty()) item.category + "/" else "") + item.name,
            failure = if (failed) UserMessage.of(MessageKey.REPAIR_FAILED, UserMessage.of(MessageKey.TOO_FEW_PAR2_BLOCKS)) else null,
            stages = stageLogs.remove(item.id).orEmpty(),
          )
        } + history
      }
    }
    refreshStatus()
  }

  private fun nextStage(item: QueueItem): JobStatus? {
    val name = item.status
    return when (name) {
      JobStatus.VERIFYING -> {
        val damaged = item.missingArticles > 0 || item.name.contains("kapot", ignoreCase = true)
        log(item.id, StageLog(Step.VERIFY, !damaged, UserMessage.of(if (damaged) MessageKey.REPAIR_NEEDS_MORE_BLOCKS else MessageKey.ALL_FILES_OK), 4))
        if (damaged) JobStatus.REPAIRING else JobStatus.EXTRACTING
      }
      JobStatus.REPAIRING ->
        if (item.name.contains("kapot", ignoreCase = true)) {
          log(item.id, StageLog(Step.REPAIR, false, UserMessage.of(MessageKey.REPAIR_NOT_POSSIBLE), 4))
          JobStatus.FAILED
        } else {
          log(item.id, StageLog(Step.REPAIR, true, UserMessage.of(MessageKey.REPAIRED), 4))
          JobStatus.EXTRACTING
        }
      JobStatus.EXTRACTING -> {
        log(item.id, StageLog(Step.EXTRACT, true, UserMessage.of(MessageKey.FILES_EXTRACTED, 1), 4))
        JobStatus.MOVING
      }
      JobStatus.MOVING -> {
        log(item.id, StageLog(Step.MOVE, true, UserMessage.of(MessageKey.MOVED_TO, "Download/NZB+"), 4))
        null
      }
      else -> null
    }
  }

  private fun stageDetail(status: JobStatus, progress: Float): UserMessage? =
    when (status) {
      JobStatus.VERIFYING -> UserMessage.of(MessageKey.PAR2_VERIFYING)
      JobStatus.REPAIRING -> UserMessage.of(MessageKey.PAR2_REPAIRING)
      JobStatus.EXTRACTING -> UserMessage.of(MessageKey.EXTRACTING_FILE, "archive.part0${1 + (progress * 8).toInt()}.rar")
      JobStatus.MOVING -> UserMessage.of(MessageKey.MOVING_TO_FINAL)
      else -> null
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
        activeConnections = if (speed > 0) 16 else 0,
      )
    }
  }

  override suspend fun addNzb(name: String, nzb: ByteArray, category: String, priority: Priority, password: String?): String {
    calls += "addNzb:$name"
    val id = UUID.randomUUID().toString()
    val size = (nzb.size.toLong() * 3_000).coerceIn(300 * MiB, 9 * GiB)
    val item =
      QueueItem(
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
    calls += "pauseAll"
    _status.update { it.copy(paused = true) }
    tick(0.0)
  }

  override suspend fun resumeAll() {
    calls += "resumeAll"
    _status.update { it.copy(paused = false) }
  }

  override suspend fun pause(id: String) {
    calls += "pause:$id"
    _queue.update { items -> items.map { if (it.id == id) it.copy(status = JobStatus.PAUSED, speed = 0, etaSeconds = null) else it } }
    refreshStatus()
  }

  override suspend fun resume(id: String) {
    calls += "resume:$id"
    _queue.update { items -> items.map { if (it.id == id && it.status == JobStatus.PAUSED) it.copy(status = JobStatus.QUEUED) else it } }
  }

  override suspend fun remove(id: String, deleteFiles: Boolean) {
    calls += "remove:$id:$deleteFiles"
    _queue.update { items -> items.filterNot { it.id == id } }
    refreshStatus()
  }

  override suspend fun move(id: String, toIndex: Int) {
    calls += "move:$id:$toIndex"
    _queue.update { items ->
      val item = items.firstOrNull { it.id == id } ?: return@update items
      val rest = items - item
      rest.toMutableList().apply { add(toIndex.coerceIn(0, rest.size), item) }
    }
  }

  override suspend fun setPriority(id: String, priority: Priority) {
    calls += "priority:$id:$priority"
    _queue.update { items -> items.map { if (it.id == id) it.copy(priority = priority) else it } }
  }

  override suspend fun setSpeedLimit(bytesPerSecond: Long) {
    calls += "limit:$bytesPerSecond"
    _status.update { it.copy(speedLimit = bytesPerSecond.coerceAtLeast(0)) }
  }

  override suspend fun setPassword(id: String, password: String?) {
    calls += "password:$id:$password"
    _queue.update { items -> items.map { if (it.id == id) it.copy(password = password?.ifEmpty { null }) else it } }
  }

  override suspend fun retry(historyId: String, password: String?) {
    calls += if (password == null) "retry:$historyId" else "retry:$historyId:$password"
    val item = _history.value.firstOrNull { it.id == historyId } ?: return
    _history.update { list -> list.filterNot { it.id == historyId } }
    _queue.update {
      it + QueueItem(
        id = item.id,
        name = item.name,
        status = JobStatus.QUEUED,
        category = item.category,
        totalBytes = item.totalBytes,
        downloadedBytes = 0,
        fileCount = 10,
        addedAt = System.currentTimeMillis(),
        password = password?.ifEmpty { null },
      )
    }
    refreshStatus()
  }

  override suspend fun removeHistory(id: String, deleteFiles: Boolean) {
    calls += "removeHistory:$id:$deleteFiles"
    _history.update { list -> list.filterNot { it.id == id } }
  }

  override suspend fun clearHistory() {
    calls += "clearHistory"
    _history.value = emptyList()
  }

  /** Compares names only (case, punctuation and `.nzb` ignored); the fake has no message-ids. */
  override suspend fun findDuplicate(nzb: ByteArray, name: String): DuplicateMatch? {
    calls += "findDuplicate:$name"
    return nameDuplicate(name, _queue.value, _history.value)
  }

  /** Lets previews and tests show an error banner. */
  fun setError(message: UserMessage?) {
    _status.update { it.copy(lastError = message) }
  }
}

class FakeSettingsRepository(initial: AppSettings = SampleData.settings) : SettingsRepository {
  private val state = MutableStateFlow(initial)
  override val settings: Flow<AppSettings> = state.asStateFlow()

  override suspend fun current(): AppSettings = state.value

  override suspend fun update(transform: (AppSettings) -> AppSettings) {
    state.update(transform)
  }
}

/** Pretends to connect: hosts containing "fout" fail, everything else succeeds after a short delay. */
class FakeServerTester(private val delayMillis: Long = 1_200) : ServerTester {
  override suspend fun test(server: ServerConfig): ServerTestResult {
    delay(delayMillis)
    return when {
      server.host.isBlank() -> ServerTestResult(false, UserMessage.of(MessageKey.NO_SERVER_SET))
      server.host.contains("fout", ignoreCase = true) ->
        ServerTestResult(false, UserMessage.of(MessageKey.CANNOT_CONNECT, "${server.host}:${server.port}", UserMessage.of(MessageKey.CONNECTION_REFUSED)))
      server.username.isBlank() -> ServerTestResult(true, UserMessage.of(MessageKey.CONNECTED))
      else -> ServerTestResult(true, UserMessage.of(MessageKey.CONNECTED_LOGGED_IN))
    }
  }
}

/** Name-only duplicate check for the fake and placeholder managers. */
internal fun nameDuplicate(name: String, queue: List<QueueItem>, history: List<HistoryItem>): DuplicateMatch? {
  fun norm(n: String) = n.trim().removeSuffix(".nzb").removeSuffix(".NZB").lowercase().filter(Char::isLetterOrDigit)
  val wanted = norm(name)
  if (wanted.isEmpty()) return null
  queue.firstOrNull { norm(it.name) == wanted }?.let {
    return DuplicateMatch(DuplicateMatch.Where.QUEUE, it.name, null, it.status, byContent = false)
  }
  val done = history.filter { norm(it.name) == wanted }
  val best = done.firstOrNull { it.status != JobStatus.FAILED } ?: done.firstOrNull() ?: return null
  return DuplicateMatch(DuplicateMatch.Where.HISTORY, best.name, best.completedAt, best.status, byContent = false)
}
