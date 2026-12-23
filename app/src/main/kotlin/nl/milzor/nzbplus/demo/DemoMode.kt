package nl.milzor.nzbplus.demo

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import nl.milzor.nzbplus.R
import nl.milzor.nzbplus.core.api.DownloadManager
import nl.milzor.nzbplus.core.api.GlobalStatus
import nl.milzor.nzbplus.core.api.HistoryItem
import nl.milzor.nzbplus.core.api.JobStatus
import nl.milzor.nzbplus.core.api.Priority
import nl.milzor.nzbplus.core.api.QueueItem
import nl.milzor.nzbplus.core.api.ServerConfig
import nl.milzor.nzbplus.core.api.ServerTestResult
import nl.milzor.nzbplus.core.api.ServerTester
import nl.milzor.nzbplus.core.api.UserMessage

/**
 * The [DownloadManager] the rest of the app sees: the real engine, or the [DemoDownloadManager]
 * while demo mode is on. The real engine is only created when it is needed, so with demo mode on
 * from the start nothing real runs at all.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SwitchingDownloadManager(
  scope: CoroutineScope,
  demoEnabled: StateFlow<Boolean>,
  private val real: Lazy<DownloadManager>,
  private val demo: Lazy<DownloadManager>,
) : DownloadManager {
  private fun pick(on: Boolean) = if (on) demo.value else real.value

  private val active: StateFlow<DownloadManager> =
    demoEnabled.map { pick(it) }.stateIn(scope, SharingStarted.Eagerly, pick(demoEnabled.value))

  override val queue: StateFlow<List<QueueItem>> =
    active.flatMapLatest { it.queue }.stateIn(scope, SharingStarted.Eagerly, active.value.queue.value)
  override val history: StateFlow<List<HistoryItem>> =
    active.flatMapLatest { it.history }.stateIn(scope, SharingStarted.Eagerly, active.value.history.value)
  override val status: StateFlow<GlobalStatus> =
    active.flatMapLatest { it.status }.stateIn(scope, SharingStarted.Eagerly, active.value.status.value)

  private val dm get() = active.value

  override suspend fun addNzb(name: String, nzb: ByteArray, category: String, priority: Priority, password: String?) =
    dm.addNzb(name, nzb, category, priority, password)
  override suspend fun pauseAll() = dm.pauseAll()
  override suspend fun resumeAll() = dm.resumeAll()
  override suspend fun pause(id: String) = dm.pause(id)
  override suspend fun resume(id: String) = dm.resume(id)
  override suspend fun remove(id: String, deleteFiles: Boolean) = dm.remove(id, deleteFiles)
  override suspend fun move(id: String, toIndex: Int) = dm.move(id, toIndex)
  override suspend fun setPriority(id: String, priority: Priority) = dm.setPriority(id, priority)
  override suspend fun setSpeedLimit(bytesPerSecond: Long) = dm.setSpeedLimit(bytesPerSecond)
  override suspend fun setPassword(id: String, password: String?) = dm.setPassword(id, password)
  override suspend fun retry(historyId: String, password: String?) = dm.retry(historyId, password)
  override suspend fun removeHistory(id: String, deleteFiles: Boolean) = dm.removeHistory(id, deleteFiles)
  override suspend fun clearHistory() = dm.clearHistory()
  override suspend fun findDuplicate(nzb: ByteArray, name: String) = dm.findDuplicate(nzb, name)
}

/** Real connection test, or a simulated one in demo mode (no network). */
class SwitchingServerTester(
  private val demoEnabled: StateFlow<Boolean>,
  private val real: Lazy<ServerTester>,
  private val context: Context,
) : ServerTester {
  override suspend fun test(server: ServerConfig): ServerTestResult {
    if (!demoEnabled.value) return real.value.test(server)
    delay(800)
    return if (server.host.isBlank()) {
      ServerTestResult(false, UserMessage.text(context.getString(R.string.demo_server_test_no_host)))
    } else {
      ServerTestResult(true, UserMessage.text(context.getString(R.string.demo_server_test_ok, server.host)))
    }
  }
}

/** [DemoTexts] from string resources, so the simulated logs follow the app language. */
class ResourceDemoTexts(context: Context) : DemoTexts {
  private val res = context.applicationContext.resources

  override fun stageName(status: JobStatus): String = res.getString(
    when (status) {
      JobStatus.VERIFYING -> R.string.demo_stage_verify
      JobStatus.REPAIRING -> R.string.demo_stage_repair
      JobStatus.EXTRACTING -> R.string.demo_stage_extract
      JobStatus.MOVING -> R.string.demo_stage_move
      else -> R.string.demo_stage_download
    },
  )

  override fun downloaded(seconds: Long) = res.getString(R.string.demo_log_downloaded, seconds)
  override fun verifyOk() = res.getString(R.string.demo_log_verify_ok)
  override fun verifyDamaged() = res.getString(R.string.demo_log_verify_damaged)
  override fun repaired(blocks: Int) = res.getString(R.string.demo_log_repaired, blocks)
  override fun repairFailed() = res.getString(R.string.demo_log_repair_failed)
  override fun extracted() = res.getString(R.string.demo_log_extracted)
  override fun moved(folder: String) = res.getString(R.string.demo_log_moved, folder)
  override fun stageDetail(status: JobStatus, percent: Int) = "${stageName(status)} · $percent%"
}
