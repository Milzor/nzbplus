package nl.milzor.nzbplus.app

import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import nl.milzor.nzbplus.core.api.DownloadManager
import nl.milzor.nzbplus.core.api.DuplicateMatch
import nl.milzor.nzbplus.ui.preview.nameDuplicate
import nl.milzor.nzbplus.core.api.GlobalStatus
import nl.milzor.nzbplus.core.api.HistoryItem
import nl.milzor.nzbplus.core.api.JobStatus
import nl.milzor.nzbplus.core.api.MessageKey
import nl.milzor.nzbplus.core.api.UserMessage
import nl.milzor.nzbplus.core.api.Priority
import nl.milzor.nzbplus.core.api.QueueItem
import nl.milzor.nzbplus.core.api.ServerConfig
import nl.milzor.nzbplus.core.api.ServerTestResult
import nl.milzor.nzbplus.core.api.ServerTester

/** Stand-in until the coordinator wires the real NNTP server tester. */
object PlaceholderServerTester : ServerTester {
  override suspend fun test(server: ServerConfig): ServerTestResult =
    ServerTestResult(false, UserMessage.of(MessageKey.SERVER_TEST_UNAVAILABLE))
}

/**
 * Stand-in until the coordinator wires the real engine. Simulates a download (~5 MB/s per job,
 * one job at a time) so the service, notifications and UI can be exercised without Usenet.
 */
class PlaceholderDownloadManager(private val scope: CoroutineScope) : DownloadManager {
  private val _queue = MutableStateFlow<List<QueueItem>>(emptyList())
  private val _history = MutableStateFlow<List<HistoryItem>>(emptyList())
  private val _status = MutableStateFlow(GlobalStatus())
  private val mutex = Mutex()

  override val queue: StateFlow<List<QueueItem>> = _queue.asStateFlow()
  override val history: StateFlow<List<HistoryItem>> = _history.asStateFlow()
  override val status: StateFlow<GlobalStatus> = _status.asStateFlow()

  init {
    scope.launch { tickLoop() }
  }

  override suspend fun addNzb(
    name: String,
    nzb: ByteArray,
    category: String,
    priority: Priority,
    password: String?,
  ): String {
    val id = UUID.randomUUID().toString()
    val item = QueueItem(
      id = id,
      name = name,
      status = JobStatus.QUEUED,
      priority = priority,
      category = category,
      totalBytes = 100L * 1024 * 1024,
      downloadedBytes = 0,
      fileCount = 1,
      addedAt = System.currentTimeMillis(),
      password = password,
    )
    mutex.withLock { _queue.update { it + item } }
    return id
  }

  private suspend fun tickLoop() {
    val step = 5L * 1024 * 1024
    while (scope.isActive) {
      delay(1000)
      mutex.withLock {
        val paused = _status.value.paused
        val list = _queue.value.toMutableList()
        val idx = list.indexOfFirst { it.status == JobStatus.QUEUED || it.status == JobStatus.DOWNLOADING }
        if (paused || idx < 0) {
          _status.update { it.copy(speed = 0, etaSeconds = null, remainingBytes = list.sumOf { q -> q.totalBytes - q.downloadedBytes }) }
          return@withLock
        }
        val cur = list[idx]
        val done = (cur.downloadedBytes + step).coerceAtMost(cur.totalBytes)
        if (done >= cur.totalBytes) {
          list.removeAt(idx)
          _history.update {
            listOf(
              HistoryItem(
                id = cur.id,
                name = cur.name,
                status = JobStatus.COMPLETED,
                category = cur.category,
                totalBytes = cur.totalBytes,
                completedAt = System.currentTimeMillis(),
                path = "Download/NZB+/${cur.name}",
              ),
            ) + it
          }
        } else {
          val remaining = cur.totalBytes - done
          list[idx] = cur.copy(status = JobStatus.DOWNLOADING, downloadedBytes = done, speed = step, etaSeconds = remaining / step)
        }
        _queue.value = list
        val remaining = list.sumOf { it.totalBytes - it.downloadedBytes }
        _status.update { it.copy(speed = step, remainingBytes = remaining, etaSeconds = remaining / step, activeConnections = 8) }
      }
    }
  }

  override suspend fun pauseAll() = _status.update { it.copy(paused = true, speed = 0) }
  override suspend fun resumeAll() = _status.update { it.copy(paused = false) }

  override suspend fun pause(id: String) = setStatus(id, JobStatus.PAUSED)
  override suspend fun resume(id: String) = setStatus(id, JobStatus.QUEUED)

  private suspend fun setStatus(id: String, status: JobStatus) = mutex.withLock {
    _queue.update { list -> list.map { if (it.id == id) it.copy(status = status, speed = 0) else it } }
  }

  override suspend fun remove(id: String, deleteFiles: Boolean) = mutex.withLock {
    _queue.update { list -> list.filterNot { it.id == id } }
  }

  override suspend fun move(id: String, toIndex: Int) = mutex.withLock {
    _queue.update { list ->
      val item = list.firstOrNull { it.id == id } ?: return@update list
      val rest = list - item
      rest.toMutableList().apply { add(toIndex.coerceIn(0, rest.size), item) }
    }
  }

  override suspend fun setPriority(id: String, priority: Priority) = mutex.withLock {
    _queue.update { list -> list.map { if (it.id == id) it.copy(priority = priority) else it } }
  }

  override suspend fun setSpeedLimit(bytesPerSecond: Long) = _status.update { it.copy(speedLimit = bytesPerSecond) }

  override suspend fun setPassword(id: String, password: String?) = mutex.withLock {
    _queue.update { list -> list.map { if (it.id == id) it.copy(password = password?.ifEmpty { null }) else it } }
  }

  override suspend fun retry(historyId: String, password: String?) = Unit

  override suspend fun removeHistory(id: String, deleteFiles: Boolean) = _history.update { list -> list.filterNot { it.id == id } }

  override suspend fun clearHistory() {
    _history.value = emptyList()
  }

  override suspend fun findDuplicate(nzb: ByteArray, name: String): DuplicateMatch? =
    nameDuplicate(name, _queue.value, _history.value)
}
