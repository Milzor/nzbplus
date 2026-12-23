package nl.milzor.nzbplus.core.engine

import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import nl.milzor.nzbplus.core.api.AppSettings
import nl.milzor.nzbplus.core.api.ArchiveExtractor
import nl.milzor.nzbplus.core.api.ArticleNotFoundException
import nl.milzor.nzbplus.core.api.CompletedJobMover
import nl.milzor.nzbplus.core.api.DownloadManager
import nl.milzor.nzbplus.core.api.GlobalStatus
import nl.milzor.nzbplus.core.api.HistoryItem
import nl.milzor.nzbplus.core.api.JobStatus
import nl.milzor.nzbplus.core.api.NntpAuthException
import nl.milzor.nzbplus.core.api.NntpConnection
import nl.milzor.nzbplus.core.api.NntpConnectionFactory
import nl.milzor.nzbplus.core.api.NzbParseException
import nl.milzor.nzbplus.core.api.NzbParser
import nl.milzor.nzbplus.core.api.Par2Processor
import nl.milzor.nzbplus.core.api.Priority
import nl.milzor.nzbplus.core.api.ProgressListener
import nl.milzor.nzbplus.core.api.QueueItem
import nl.milzor.nzbplus.core.api.ServerConfig
import nl.milzor.nzbplus.core.api.SettingsRepository
import nl.milzor.nzbplus.core.api.StageLog
import nl.milzor.nzbplus.core.api.YencDecoder
import nl.milzor.nzbplus.core.api.YencPart

/**
 * The download engine: queue, NNTP workers per server, assembly of decoded articles and the
 * post-processing pipeline (par2, extraction, cleanup, moving). Modelled on SABnzbd: one job
 * downloads at a time while the previous job may still be post-processing.
 *
 * All mutable state is guarded by [lock]; the StateFlows are only written while holding it.
 * Call [start] once to load persisted state and begin working, [stop] to shut down cleanly.
 */
class DownloadEngine(
  scope: CoroutineScope,
  private val workDir: File,
  private val settings: SettingsRepository,
  private val parser: NzbParser,
  private val decoder: YencDecoder,
  private val connections: NntpConnectionFactory,
  private val par2: Par2Processor?,
  private val extractors: List<ArchiveExtractor>,
  private val mover: CompletedJobMover,
  private val clock: () -> Long = System::currentTimeMillis,
  private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : DownloadManager {

  /** Debounce for saving download progress. */
  internal var saveDebounceMs = 3_000L

  /** First reconnect delay after a transient error; doubles up to [maxRetryDelayMs]. */
  internal var retryDelayMs = 1_000L
  internal var maxRetryDelayMs = 30_000L
  internal var articleTimeoutMs = 120_000L
  internal var tickMs = 1_000L

  private val supervisor = SupervisorJob(scope.coroutineContext[Job])
  private val engineScope = CoroutineScope(scope.coroutineContext + supervisor + dispatcher)
  private val store = EngineStore(workDir)

  private val lock = Mutex()
  private val jobs = mutableListOf<EngineJob>()
  private val historyEntries = mutableListOf<HistoryEntry>()
  private var globalPaused = false
  private var lastError: String? = null
  private var appSettings = AppSettings()
  private var queueDirty = false
  private var historyDirty = false
  private val postProcessJobs = HashMap<String, Job>()

  /** Owned by the scheduler; guarded by [sessionLock]. Read elsewhere only for display. */
  @Volatile private var session: Session? = null
  private val sessionLock = Mutex()
  @Volatile private var restartSession = false

  private val started = AtomicBoolean(false)
  private val ready = CompletableDeferred<Unit>()
  private val wake = Channel<Unit>(Channel.CONFLATED)
  private val saveSignal = Channel<Unit>(Channel.CONFLATED)
  private val saveImmediate = AtomicBoolean(false)
  private val saveMutex = Mutex()
  private val postProcessLock = Mutex()

  private val globalSpeed = SpeedMeter(clock)
  private val limiter = RateLimiter(clock)
  private val activeConnections = AtomicInteger()

  private val _queue = MutableStateFlow<List<QueueItem>>(emptyList())
  private val _history = MutableStateFlow<List<HistoryItem>>(emptyList())
  private val _status = MutableStateFlow(GlobalStatus())
  override val queue: StateFlow<List<QueueItem>> = _queue.asStateFlow()
  override val history: StateFlow<List<HistoryItem>> = _history.asStateFlow()
  override val status: StateFlow<GlobalStatus> = _status.asStateFlow()

  // ---------------------------------------------------------------- lifecycle

  /** Loads the persisted queue and history and starts downloading. Safe to call more than once. */
  fun start() {
    if (started.getAndSet(true)) return
    engineScope.launch {
      try {
        load()
      } finally {
        ready.complete(Unit)
      }
      launch { schedulerLoop() }
      launch { saverLoop() }
      launch { tickerLoop() }
      launch { settings.settings.collect { onSettings(it) } }
      wake.trySend(Unit)
    }
  }

  /** Suspends until [start] has loaded the persisted state. */
  suspend fun awaitReady() = ready.await()

  /** Stops all work and writes the current state to disk. The engine cannot be restarted afterwards. */
  suspend fun stop() {
    supervisor.cancelAndJoin()
    withContext(NonCancellable + dispatcher) {
      lock.withLock {
        queueDirty = true
        historyDirty = true
        jobs.forEach { it.progressDirty = true }
      }
      saveNow()
    }
  }

  private suspend fun load() {
    appSettings = settings.current()
    limiter.rate = appSettings.speedLimit
    val record = withContext(dispatcher) { store.readQueue() }
    val loaded = withContext(dispatcher) {
      record.jobs.mapNotNull { meta ->
        val nzb = store.readNzb(meta.id) ?: return@mapNotNull null
        EngineJob(meta, nzb, clock).also { job -> store.readProgress(meta.id)?.let { restore(job, it) } }
      }
    }
    val history = withContext(dispatcher) { store.readHistory() }
    lock.withLock {
      globalPaused = record.paused
      jobs += loaded
      historyEntries += history
      for (job in jobs) if (job.phase == JobPhase.POSTPROCESS) launchPostProcess(job)
      publishLocked()
    }
  }

  private fun restore(job: EngineJob, progress: JobProgress) {
    if (progress.files.size != job.files.size) return
    job.files.zip(progress.files).forEach { (f, p) -> f.restore(p) }
  }

  private suspend fun onSettings(s: AppSettings) {
    lock.withLock {
      val serversChanged = enabledServers(appSettings) != enabledServers(s)
      appSettings = s
      limiter.rate = s.speedLimit
      if (serversChanged) {
        restartSession = true
        lastError = null
      }
      publishLocked()
    }
    wake.trySend(Unit)
  }

  private fun enabledServers(s: AppSettings) = s.servers.filter { it.enabled && it.connections > 0 }

  // ---------------------------------------------------------------- DownloadManager

  override suspend fun addNzb(
    name: String,
    nzb: ByteArray,
    category: String,
    priority: Priority,
    password: String?,
  ): String {
    ready.await()
    val doc = withContext(dispatcher) { parser.parse(nzb.inputStream()) }
    if (doc.files.isEmpty() || doc.files.all { it.segments.isEmpty() }) {
      throw NzbParseException("Het NZB-bestand bevat geen bestanden")
    }
    val (jobName, namePassword) = Naming.splitJobName(name)
    val id = "nzo_" + UUID.randomUUID().toString().replace("-", "").take(16)
    val meta = JobMeta(
      id = id,
      name = jobName,
      category = category,
      priority = priority,
      password = password?.takeIf { it.isNotEmpty() } ?: namePassword ?: doc.password,
      addedAt = clock(),
    )
    withContext(dispatcher) {
      store.writeNzb(id, doc)
      store.incompleteDir(id).mkdirs()
    }
    lock.withLock {
      insertSorted(EngineJob(meta, doc, clock))
      queueDirty = true
      publishLocked()
    }
    changed()
    return id
  }

  override suspend fun pauseAll() = setGlobalPaused(true)

  override suspend fun resumeAll() = setGlobalPaused(false)

  private suspend fun setGlobalPaused(paused: Boolean) {
    ready.await()
    lock.withLock {
      globalPaused = paused
      queueDirty = true
      publishLocked()
    }
    changed()
  }

  override suspend fun pause(id: String) = setJobPaused(id, true)

  override suspend fun resume(id: String) = setJobPaused(id, false)

  private suspend fun setJobPaused(id: String, paused: Boolean) {
    ready.await()
    lock.withLock {
      val job = find(id) ?: return
      job.paused = paused
      queueDirty = true
      publishLocked()
    }
    changed()
  }

  override suspend fun remove(id: String, deleteFiles: Boolean) {
    ready.await()
    val postProcess = lock.withLock {
      val job = find(id) ?: return
      jobs.remove(job)
      queueDirty = true
      publishLocked()
      postProcessJobs.remove(id)
    }
    sessionLock.withLock {
      val s = session
      if (s != null && s.job.id == id) {
        s.stop()
        session = null
      }
    }
    postProcess?.cancelAndJoin()
    withContext(dispatcher) {
      if (deleteFiles) {
        store.deleteJob(id)
      } else {
        File(store.jobDir(id), "nzb.json").delete()
        File(store.jobDir(id), "progress.json").delete()
      }
    }
    lock.withLock { publishLocked() }
    changed()
  }

  override suspend fun move(id: String, toIndex: Int) {
    ready.await()
    lock.withLock {
      val job = find(id) ?: return
      jobs.remove(job)
      val index = toIndex.coerceIn(0, jobs.size)
      jobs.add(index, job)
      // Priority dominates the order, so a job dragged among other priorities takes theirs.
      val before = jobs.getOrNull(index - 1)
      val after = jobs.getOrNull(index + 1)
      if (before != null && before.priority > job.priority) job.priority = before.priority
      if (after != null && after.priority < job.priority) job.priority = after.priority
      jobs.sortBy { it.priority }
      queueDirty = true
      publishLocked()
    }
    changed()
  }

  override suspend fun setPriority(id: String, priority: Priority) {
    ready.await()
    lock.withLock {
      val job = find(id) ?: return
      if (job.priority == priority) return
      jobs.remove(job)
      job.priority = priority
      insertSorted(job)
      queueDirty = true
      publishLocked()
    }
    changed()
  }

  override suspend fun setSpeedLimit(bytesPerSecond: Long) {
    ready.await()
    val limit = bytesPerSecond.coerceAtLeast(0)
    limiter.rate = limit
    lock.withLock {
      appSettings = appSettings.copy(speedLimit = limit)
      publishLocked()
    }
    settings.update { it.copy(speedLimit = limit) }
  }

  override suspend fun setPassword(id: String, password: String?) {
    ready.await()
    val value = password?.takeIf { it.isNotEmpty() }
    lock.withLock {
      val job = find(id) ?: return
      if (job.password == value) return
      // Read again before every archive set, so this also reaches a job that is already extracting.
      job.password = value
      queueDirty = true
      publishLocked()
    }
    requestSave(immediate = true)
  }

  override suspend fun retry(historyId: String, password: String?) {
    ready.await()
    val entry = lock.withLock { historyEntries.find { it.item.id == historyId } } ?: return
    val meta = entry.meta ?: return
    if (entry.item.status != JobStatus.FAILED) return
    val (nzb, progress) = withContext(dispatcher) {
      (store.readNzb(meta.id) ?: error("De downloadgegevens van deze job zijn niet meer aanwezig")) to
        store.readProgress(meta.id)
    }
    val onDisk = withContext(dispatcher) {
      store.incompleteDir(meta.id).listFiles()?.filter { it.isFile }?.mapTo(HashSet()) { it.name }.orEmpty()
    }
    lock.withLock {
      if (historyEntries.remove(entry).not()) return
      val newPassword = if (password != null) password.takeIf { it.isNotEmpty() } else meta.password
      val job = EngineJob(
        meta.copy(password = newPassword, phase = JobPhase.DOWNLOAD, paused = false, stages = emptyList()),
        nzb,
        clock,
      )
      progress?.let { restore(job, it) }
      // Whatever is no longer in the work folder has to be downloaded again.
      job.files.forEach { f -> if (f.doneCount > 0 && f.name !in onDisk) f.reset() }
      // After a wrong password the download itself was fine (verified or repaired); otherwise the
      // servers may have changed, so try the missing articles again.
      if (!entry.item.wrongPassword) job.files.forEach { it.clearMissing() }
      job.progressDirty = true
      jobs += job
      jobs.sortBy { it.priority }
      if (job.outstanding == 0) {
        // Everything is still there: only run the post-processing again, like SABnzbd's retry.
        job.stages += meta.stages.filter { it.stage == STAGE_DOWNLOAD }
        job.phase = JobPhase.POSTPROCESS
        launchPostProcess(job)
      }
      queueDirty = true
      historyDirty = true
      publishLocked()
    }
    changed()
  }

  override suspend fun removeHistory(id: String, deleteFiles: Boolean) {
    ready.await()
    val entry = lock.withLock {
      val e = historyEntries.find { it.item.id == id } ?: return
      historyEntries.remove(e)
      historyDirty = true
      publishLocked()
      e
    }
    withContext(dispatcher) {
      store.deleteJob(id)
      if (deleteFiles) entry.item.path.takeIf { it.isNotEmpty() && !it.contains("://") }?.let { File(it).deleteRecursively() }
    }
    requestSave(immediate = true)
  }

  override suspend fun clearHistory() {
    ready.await()
    val ids = lock.withLock {
      val ids = historyEntries.map { it.item.id }
      historyEntries.clear()
      historyDirty = true
      publishLocked()
      ids
    }
    withContext(dispatcher) { ids.forEach { store.deleteJob(it) } }
    requestSave(immediate = true)
  }

  // ---------------------------------------------------------------- queue helpers (call with lock held)

  private fun find(id: String) = jobs.find { it.id == id }

  private fun insertSorted(job: EngineJob) {
    val index = if (job.priority == Priority.FORCE) 0 else jobs.indexOfFirst { it.priority > job.priority }
    if (index < 0) jobs += job else jobs.add(index, job)
  }

  private fun eligible(job: EngineJob) =
    job.phase == JobPhase.DOWNLOAD && !job.paused && job.outstanding > 0 &&
      (!globalPaused || job.priority == Priority.FORCE)

  private fun changed() {
    requestSave(immediate = true)
    wake.trySend(Unit)
  }

  // ---------------------------------------------------------------- scheduler

  private suspend fun schedulerLoop() {
    for (signal in wake) sessionLock.withLock { reconcile() }
  }

  /** Makes sure the right job is downloading: the first eligible one in queue order. */
  private suspend fun reconcile() {
    val desired = lock.withLock {
      for (job in jobs.toList()) {
        if (job.phase == JobPhase.DOWNLOAD && job.outstanding == 0 && session?.job !== job) beginPostProcess(job)
      }
      jobs.firstOrNull { eligible(it) }
    }
    val current = session
    if (current != null && (current.job !== desired || restartSession || current.isFinished)) {
      current.stop()
      session = null
    }
    restartSession = false
    if (session == null && desired != null) {
      val servers = lock.withLock { enabledServers(appSettings).sortedBy { it.priority } }
      session = Session(desired, servers).also { it.start() }
    }
    lock.withLock { publishLocked() }
  }

  /** Called by a session whose job has no outstanding segments left. */
  private suspend fun onDownloadFinished(job: EngineJob) {
    lock.withLock {
      if (job in jobs) beginPostProcess(job)
      publishLocked()
    }
    changed()
  }

  // ---------------------------------------------------------------- download session

  private inner class Session(val job: EngineJob, servers: List<ServerConfig>) {
    private val router = SegmentRouter(servers)
    private val assembler = Assembler()
    private val finished = CompletableDeferred<Unit>()
    private lateinit var coroutine: Job
    private val maxRetries = appSettings.maxRetries.coerceAtLeast(0)
    private val startedAt = clock()

    val isFinished: Boolean get() = coroutine.isCompleted

    fun start() {
      coroutine = engineScope.launch {
        try {
          if (run()) onDownloadFinished(job)
        } finally {
          withContext(NonCancellable) {
            assembler.closeAll()
            router.close()
            lock.withLock { job.downloadMillis += clock() - startedAt }
          }
        }
      }
    }

    suspend fun stop() = coroutine.cancelAndJoin()

    /** Returns true when every active segment is done or missing. */
    private suspend fun run(): Boolean = coroutineScope {
      val tasks = lock.withLock {
        val ordered = job.activeFiles.sortedBy { if (it.isPar2 && !it.isPar2Volume) 0 else 1 }
        ordered.flatMap { f -> f.segments.indices.filter { !f.isSettled(it) }.map { SegmentTask(f, it) } }
      }
      if (tasks.isEmpty()) return@coroutineScope true
      if (router.lanes.isEmpty()) {
        setError("Geen nieuwsserver ingesteld of ingeschakeld")
        awaitCancellation()
      }
      for (task in tasks) dispatch(task)
      for (lane in router.lanes) repeat(lane.config.connections) { launch { worker(lane) } }
      finished.await()
      coroutineContext.cancelChildren()
      true
    }

    private suspend fun dispatch(task: SegmentTask) {
      when (router.route(task)) {
        RouteResult.ROUTED -> Unit
        RouteResult.EXHAUSTED -> settle(task, null)
        RouteResult.STALLED -> setErrorIfNone("Geen bereikbare nieuwsserver; de download wacht")
      }
    }

    private suspend fun worker(lane: ServerLane) {
      var conn: NntpConnection? = null
      var counted = false
      var failures = 0
      fun disconnect() {
        runCatching { conn?.close() }
        conn = null
        if (counted) activeConnections.decrementAndGet()
        counted = false
      }
      try {
        while (true) {
          val task = lane.next()
          if (!lane.alive) {
            dispatch(task)
            return
          }
          var connecting = false
          try {
            if (conn?.isConnected != true) {
              disconnect()
              connecting = true
              val c = connections.create(lane.config)
              conn = c
              c.connect()
              counted = true
              activeConnections.incrementAndGet()
              connecting = false
            }
            val raw = withTimeout(articleTimeoutMs) { conn!!.body(task.messageId) }
            failures = 0
            globalSpeed.record(raw.size.toLong())
            job.speed.record(raw.size.toLong())
            limiter.acquire(raw.size)
            if (!assemble(task, raw, lane)) notOnServer(task, lane)
          } catch (e: ArticleNotFoundException) {
            notOnServer(task, lane)
          } catch (e: NntpAuthException) {
            disconnect()
            setError("Aanmelden bij ${lane.config.name} mislukt: ${e.message ?: "onbekende fout"}")
            for (lost in router.kill(lane)) settle(lost, null)
            dispatch(task)
            return
          } catch (e: DiskWriteException) {
            // Like SABnzbd on a full disk: keep the article and pause everything.
            dispatch(task)
            onDiskError(e)
          } catch (e: TimeoutCancellationException) {
            failures++
            transientFailure(task, lane, connecting = false)
            disconnect()
            delay(backoff(failures))
          } catch (e: CancellationException) {
            throw e
          } catch (e: Exception) {
            failures++
            if (connecting && failures >= 3) {
              setError("Verbinding met ${lane.config.name} mislukt: ${e.message ?: e.javaClass.simpleName}")
            }
            transientFailure(task, lane, connecting)
            disconnect()
            delay(backoff(failures))
          }
        }
      } finally {
        disconnect()
      }
    }

    private fun backoff(failures: Int): Long =
      (retryDelayMs shl (failures - 1).coerceIn(0, 10)).coerceAtMost(maxRetryDelayMs)

    /** Connection problems never use up an article's retries; failed fetches do. */
    private suspend fun transientFailure(task: SegmentTask, lane: ServerLane, connecting: Boolean) {
      if (!connecting && ++task.attempts > maxRetries) {
        notOnServer(task, lane)
      } else {
        dispatch(task)
      }
    }

    private suspend fun notOnServer(task: SegmentTask, lane: ServerLane) {
      task.tried += lane.config.id
      task.attempts = 0
      dispatch(task)
    }

    /** Decodes and writes an article. Returns false when it is unusable and another server should try. */
    private suspend fun assemble(task: SegmentTask, raw: ByteArray, lane: ServerLane): Boolean {
      val part = try {
        decoder.decode(raw)
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        return false
      }
      if (!part.crcValid && router.lanes.any { it.alive && it !== lane && it.config.id !in task.tried }) return false
      val target = lock.withLock { targetFor(task.file, part) }
      try {
        assembler.write(task.file, target, part)
      } catch (e: java.io.IOException) {
        throw DiskWriteException(e)
      }
      settle(task, target)
      return true
    }

    /** Marks a segment done (when [target] is set) or missing, and closes finished files. */
    private suspend fun settle(task: SegmentTask, target: File?) {
      val f = task.file
      var fileDone = false
      var jobDone = false
      var path: File? = null
      lock.withLock {
        val changed = if (target != null) f.markDone(task.seg) else f.markMissing(task.seg)
        if (changed) {
          job.progressDirty = true
          fileDone = f.isFinished
          jobDone = job.outstanding == 0
          path = f.name?.let { File(store.incompleteDir(job.id), it) }
        }
      }
      if (fileDone) assembler.finish(f, path, f.size)
      requestSave(immediate = false)
      if (jobDone) finished.complete(Unit)
    }

    /** Resolves the on-disk name of a file from the yEnc header, unique within the job. Lock held. */
    private fun targetFor(f: FileState, part: YencPart): File {
      if (f.name == null) {
        val base = Naming.sanitize(part.filename.ifBlank { f.nzbFile.filename })
        val taken = job.files.mapNotNullTo(HashSet()) { it.name?.lowercase() }
        var name = base
        var n = 1
        while (name.lowercase() in taken) name = "$base.${n++}"
        f.name = name
      }
      if (f.size == null && part.fileSize > 0) f.size = part.fileSize
      return File(store.incompleteDir(job.id), f.name!!)
    }
  }

  private companion object {
    const val STAGE_DOWNLOAD = "Downloaden"
    const val WRONG_PASSWORD = "Wachtwoord onjuist of ontbreekt"
  }

  private class DiskWriteException(cause: Throwable) : Exception(cause.message, cause)

  private suspend fun onDiskError(e: DiskWriteException) {
    lock.withLock {
      globalPaused = true
      lastError = "Schrijven naar de opslag mislukt (${e.message ?: "onbekende fout"}); downloads zijn gepauzeerd"
      queueDirty = true
      publishLocked()
    }
    changed()
  }

  private suspend fun setError(message: String) {
    lock.withLock {
      lastError = message
      publishLocked()
    }
  }

  private suspend fun setErrorIfNone(message: String) {
    lock.withLock {
      if (lastError == null) lastError = message
      publishLocked()
    }
  }

  // ---------------------------------------------------------------- post-processing

  /** Lock held. Moves a job to the post-processing phase and queues its pipeline. */
  private fun beginPostProcess(job: EngineJob) {
    if (job.phase == JobPhase.DOWNLOAD) {
      job.phase = JobPhase.POSTPROCESS
      val missing = job.missingArticles
      val round = if (job.releasedPar2Sets.isEmpty()) "Download voltooid" else "Extra par2-blokken gedownload"
      job.stages += StageLog(
        stage = STAGE_DOWNLOAD,
        ok = true,
        message = if (missing == 0) round else "$round; $missing artikelen ontbreken",
        seconds = job.downloadMillis / 1000,
      )
      queueDirty = true
      launchPostProcess(job)
    }
  }

  /** Lock held. */
  private fun launchPostProcess(job: EngineJob) {
    job.ppStatus = JobStatus.VERIFYING
    job.stageProgress = 0f
    job.stageDetail = "Wacht op nabewerking"
    val pp = engineScope.launch(start = CoroutineStart.LAZY) {
      val self = coroutineContext[Job]
      try {
        postProcessLock.withLock { runPostProcess(job) }
      } finally {
        withContext(NonCancellable) {
          lock.withLock { if (postProcessJobs[job.id] === self) postProcessJobs.remove(job.id) }
        }
      }
    }
    postProcessJobs[job.id] = pp
    pp.start()
  }

  private class PostProcessFailure(message: String, val wrongPassword: Boolean = false) : Exception(message)

  private suspend fun runPostProcess(job: EngineJob) {
    val settings = lock.withLock { appSettings }
    val dir = store.incompleteDir(job.id).also { it.mkdirs() }
    try {
      val needVolumes = verifyAndRepair(job, dir)
      if (needVolumes.isNotEmpty()) {
        lock.withLock {
          job.releasedPar2Sets = job.releasedPar2Sets + needVolumes
          job.refreshHeld()
          job.phase = JobPhase.DOWNLOAD
          job.stageDetail = ""
          job.stageProgress = 0f
          job.progressDirty = true
          queueDirty = true
          publishLocked()
        }
        changed()
        return
      }
      val archives = extract(job, dir)
      cleanup(job, dir, archives, settings)
      val path = moveToFinal(job, dir, settings)
      finish(job, JobStatus.COMPLETED, path, null)
      withContext(dispatcher) { store.deleteJob(job.id) }
    } catch (e: CancellationException) {
      throw e
    } catch (e: PostProcessFailure) {
      finish(job, JobStatus.FAILED, dir.absolutePath, e.message, e.wrongPassword)
    } catch (e: Exception) {
      finish(job, JobStatus.FAILED, dir.absolutePath, "Nabewerking mislukt: ${e.message ?: e.javaClass.simpleName}")
    }
  }

  private suspend fun stage(job: EngineJob, status: JobStatus, detail: String) {
    lock.withLock {
      job.ppStatus = status
      job.stageDetail = detail
      job.stageProgress = 0f
      publishLocked()
    }
  }

  private suspend fun log(job: EngineJob, stage: String, ok: Boolean, message: String, startedAt: Long) {
    lock.withLock {
      job.stages += StageLog(stage, ok, message, (clock() - startedAt) / 1000)
      queueDirty = true
    }
    requestSave(immediate = true)
  }

  private fun progressFor(job: EngineJob, onRepair: (() -> Unit)? = null) = ProgressListener { fraction, detail ->
    job.stageProgress = fraction.coerceIn(0f, 1f)
    if (detail.isNotEmpty()) job.stageDetail = detail
    if (onRepair != null && detail.contains("repair", ignoreCase = true)) onRepair()
  }

  /**
   * Runs par2 per set. Returns the par2 sets that need their held-back recovery volumes; empty
   * when everything is fine. Throws [PostProcessFailure] when the job cannot be repaired.
   */
  private suspend fun verifyAndRepair(job: EngineJob, dir: File): Set<String> {
    data class SetInfo(val name: String, val main: File?, val hasHeld: Boolean)
    val (missing, sets) = lock.withLock {
      job.missingArticles to job.par2Sets().map { (set, main) ->
        SetInfo(set, main.name?.let { File(dir, it) }, job.heldVolumes(set).isNotEmpty())
      }
    }
    val processor = par2
    if (sets.isEmpty() || processor == null) {
      if (missing > 0) {
        throw PostProcessFailure(
          if (sets.isEmpty()) {
            "Download onvolledig: $missing artikelen ontbreken en er zijn geen par2-bestanden om te repareren"
          } else {
            "Download onvolledig: $missing artikelen ontbreken en par2-reparatie is niet beschikbaar"
          },
        )
      }
      return emptySet()
    }
    val needVolumes = LinkedHashSet<String>()
    for (set in sets) {
      val main = set.main?.takeIf { it.isFile }
      if (main == null) {
        when {
          set.hasHeld -> needVolumes += set.name
          missing > 0 -> throw PostProcessFailure("Reparatie niet mogelijk: het par2-bestand van ${set.name} ontbreekt")
        }
        continue
      }
      val repairing = missing > 0
      stage(job, if (repairing) JobStatus.REPAIRING else JobStatus.VERIFYING, "Controleren met ${main.name}")
      val t0 = clock()
      val result = processor.verifyAndRepair(dir, main, progressFor(job) { job.ppStatus = JobStatus.REPAIRING })
      when {
        result.ok -> {
          val name = if (result.repaired) "Repareren" else "Controleren"
          val message = result.message.ifBlank { if (result.repaired) "Gerepareerd" else "Alle bestanden zijn in orde" }
          log(job, name, true, message, t0)
        }
        set.hasHeld -> {
          log(job, "Controleren", false, "Reparatie heeft meer par2-blokken nodig; die worden opgehaald", t0)
          needVolumes += set.name
        }
        else -> {
          log(job, "Repareren", false, result.message, t0)
          throw PostProcessFailure("Reparatie mislukt: ${result.message.ifBlank { "te weinig par2-blokken" }}")
        }
      }
    }
    return needVolumes
  }

  /** Extracts every archive set (and archives found inside them). Returns all archive files used. */
  private suspend fun extract(job: EngineJob, dir: File): List<File> {
    if (extractors.isEmpty()) return emptyList()
    val used = LinkedHashSet<File>()
    var candidates = withContext(dispatcher) { dir.listFiles()?.filter { it.isFile }?.sortedBy { it.name } }.orEmpty()
    repeat(2) { depth ->
      val found = mutableListOf<File>()
      for (file in candidates) {
        if (file in used) continue
        val extractor = extractors.firstOrNull { it.canExtract(file) } ?: continue
        val volumes = withContext(dispatcher) { extractor.volumesOf(file, file.parentFile) } + file
        used += volumes
        stage(job, JobStatus.EXTRACTING, "Uitpakken: ${file.name}")
        val t0 = clock()
        var password = lock.withLock { job.password }
        var result = extractor.extract(file, file.parentFile, password, progressFor(job))
        // The password may have been changed while this set was being extracted: try the new one.
        while (!result.ok && result.wrongPassword) {
          val latest = lock.withLock { job.password }
          if (latest == password) break
          password = latest
          stage(job, JobStatus.EXTRACTING, "Uitpakken: ${file.name}")
          result = extractor.extract(file, file.parentFile, password, progressFor(job))
        }
        if (!result.ok) {
          if (result.wrongPassword) {
            log(job, "Uitpakken", false, "${file.name}: ${if (password == null) "wachtwoord nodig" else "verkeerd wachtwoord"}", t0)
            throw PostProcessFailure("$WRONG_PASSWORD (${file.name})", wrongPassword = true)
          }
          log(job, "Uitpakken", false, "${file.name}: ${result.message}", t0)
          throw PostProcessFailure("Uitpakken van ${file.name} mislukt: ${result.message}")
        }
        log(job, "Uitpakken", true, "${file.name}: ${result.extractedFiles.size} bestanden uitgepakt", t0)
        found += result.extractedFiles
      }
      if (depth == 0) candidates = found.filter { it.isFile }
    }
    return used.toList()
  }

  private suspend fun cleanup(job: EngineJob, dir: File, archives: List<File>, s: AppSettings) {
    val t0 = clock()
    val deleted = withContext(dispatcher) {
      var count = 0
      if (s.deleteArchivesAfterExtract) archives.forEach { if (it.delete()) count++ }
      if (s.deletePar2AfterRepair) {
        dir.listFiles()?.filter { it.isFile && Naming.isPar2(it.name) }?.forEach { if (it.delete()) count++ }
      }
      count
    }
    if (deleted > 0) log(job, "Opruimen", true, "$deleted bestanden verwijderd", t0)
  }

  private suspend fun moveToFinal(job: EngineJob, dir: File, s: AppSettings): String {
    val (name, category) = lock.withLock { job.name to job.category }
    stage(job, JobStatus.MOVING, "Verplaatsen naar eindmap")
    val t0 = clock()
    val path = try {
      mover.move(dir, name, s.categories.find { it.name == category }, progressFor(job))
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      log(job, "Verplaatsen", false, e.message ?: e.javaClass.simpleName, t0)
      throw PostProcessFailure("Verplaatsen mislukt: ${e.message ?: e.javaClass.simpleName}")
    }
    log(job, "Verplaatsen", true, "Verplaatst naar $path", t0)
    return path
  }

  private suspend fun finish(
    job: EngineJob,
    status: JobStatus,
    path: String,
    failMessage: String?,
    wrongPassword: Boolean = false,
  ) {
    lock.withLock {
      if (job !in jobs) return
      jobs.remove(job)
      val item = HistoryItem(
        id = job.id,
        name = job.name,
        status = status,
        category = job.category,
        totalBytes = job.totalBytes,
        completedAt = clock(),
        downloadSeconds = job.downloadMillis / 1000,
        path = path,
        failMessage = failMessage,
        stages = job.stages.toList(),
        wrongPassword = wrongPassword,
      )
      historyEntries.add(0, HistoryEntry(item, if (status == JobStatus.FAILED) job.meta() else null))
      job.progressDirty = false
      queueDirty = true
      historyDirty = true
      publishLocked()
    }
    if (status == JobStatus.FAILED) withContext(dispatcher) { store.writeProgress(job.id, job.progress()) }
    requestSave(immediate = true)
  }

  // ---------------------------------------------------------------- publishing

  /** Lock held. */
  private fun publishLocked() {
    val current = session?.job
    _queue.value = jobs.map { job ->
      val downloading = job === current && job.phase == JobPhase.DOWNLOAD
      val status = when {
        job.phase == JobPhase.POSTPROCESS -> job.ppStatus
        job.paused -> JobStatus.PAUSED
        downloading -> JobStatus.DOWNLOADING
        else -> JobStatus.QUEUED
      }
      val total = job.totalBytes
      val done = job.finishedBytes
      val speed = if (downloading) job.speed.rate() else 0L
      val active = job.activeFiles
      QueueItem(
        id = job.id,
        name = job.name,
        status = status,
        priority = job.priority,
        category = job.category,
        totalBytes = total,
        downloadedBytes = done,
        speed = speed,
        etaSeconds = if (speed > 0) (total - done) / speed else null,
        fileCount = active.size,
        filesDone = active.count { it.isFinished },
        missingArticles = job.missingArticles,
        addedAt = job.addedAt,
        password = job.password,
        stageProgress = if (job.phase == JobPhase.POSTPROCESS) job.stageProgress else 0f,
        stageDetail = if (job.phase == JobPhase.POSTPROCESS) job.stageDetail else "",
      )
    }
    _history.value = historyEntries.map { it.item }
    val speed = globalSpeed.rate()
    val remaining = jobs.filter { it.phase == JobPhase.DOWNLOAD }.sumOf { it.totalBytes - it.finishedBytes }
    _status.value = GlobalStatus(
      paused = globalPaused,
      speed = speed,
      speedLimit = limiter.rate,
      remainingBytes = remaining,
      etaSeconds = if (speed > 0) remaining / speed else null,
      activeConnections = activeConnections.get(),
      freeSpaceBytes = freeSpace,
      lastError = lastError,
    )
  }

  @Volatile private var freeSpace: Long? = null

  private suspend fun tickerLoop() {
    while (engineScope.isActive) {
      freeSpace = if (workDir.exists()) workDir.usableSpace else null
      lock.withLock { publishLocked() }
      delay(tickMs)
    }
  }

  // ---------------------------------------------------------------- persistence

  private fun requestSave(immediate: Boolean) {
    if (immediate) saveImmediate.set(true)
    saveSignal.trySend(Unit)
  }

  private suspend fun saverLoop() {
    while (true) {
      saveSignal.receive()
      if (!saveImmediate.get()) {
        withTimeoutOrNull(saveDebounceMs) { while (!saveImmediate.get()) saveSignal.receive() }
      }
      saveImmediate.set(false)
      saveNow()
    }
  }

  private suspend fun saveNow() = saveMutex.withLock {
    class Snapshot(
      val queue: QueueRecord?,
      val progress: List<Pair<String, JobProgress>>,
      val history: List<HistoryEntry>?,
    )
    val snap = lock.withLock {
      Snapshot(
        queue = if (queueDirty) QueueRecord(globalPaused, jobs.map { it.meta() }) else null,
        progress = jobs.filter { it.progressDirty }.map { it.progressDirty = false; it.id to it.progress() },
        history = if (historyDirty) historyEntries.toList() else null,
      ).also {
        queueDirty = false
        historyDirty = false
      }
    }
    withContext(dispatcher + NonCancellable) {
      runCatching {
        workDir.mkdirs()
        snap.progress.forEach { (id, p) -> store.writeProgress(id, p) }
        snap.queue?.let { store.writeQueue(it) }
        snap.history?.let { store.writeHistory(it) }
      }
    }
  }
}
