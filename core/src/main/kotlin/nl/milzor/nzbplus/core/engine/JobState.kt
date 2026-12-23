package nl.milzor.nzbplus.core.engine

import java.util.Base64
import java.util.BitSet
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import nl.milzor.nzbplus.core.api.HistoryItem
import nl.milzor.nzbplus.core.api.JobStatus
import nl.milzor.nzbplus.core.api.Priority
import nl.milzor.nzbplus.core.api.StageLog
import nl.milzor.nzbplus.core.api.UserMessage
import nl.milzor.nzbplus.core.model.NzbDocument
import nl.milzor.nzbplus.core.model.NzbFile

// ---------------------------------------------------------------- persisted records

@Serializable
internal enum class JobPhase { DOWNLOAD, POSTPROCESS }

@Serializable
internal data class JobMeta(
  val id: String,
  val name: String,
  val category: String = "",
  val priority: Priority = Priority.NORMAL,
  val password: String? = null,
  val addedAt: Long,
  val paused: Boolean = false,
  val phase: JobPhase = JobPhase.DOWNLOAD,
  /** par2 sets whose held-back recovery volumes have been released for download. */
  val releasedPar2Sets: Set<String> = emptySet(),
  val downloadMillis: Long = 0,
  val stages: List<StageLog> = emptyList(),
  /** [Duplicates.fingerprint] of the nzb; missing in queue.json from before 0.0.4 (then computed on load). */
  val fingerprint: String? = null,
  /** [Duplicates.normalizedName] of the name the nzb was added with. */
  val dupeName: String? = null,
)

@Serializable
internal data class QueueRecord(val paused: Boolean = false, val jobs: List<JobMeta> = emptyList())

/** Compact per-file progress: done and missing segments as base64 bitsets. */
@Serializable
internal data class FileProgress(
  val name: String? = null,
  val size: Long? = null,
  val done: String = "",
  val missing: String = "",
)

@Serializable
internal data class JobProgress(val files: List<FileProgress>)

/** [fingerprint] and [dupeName] are missing in history from before 0.0.4; such items only match by name. */
@Serializable
internal data class HistoryEntry(
  val item: HistoryItem,
  val meta: JobMeta? = null,
  val fingerprint: String? = null,
  val dupeName: String? = null,
  /** Final download state of a failed job, kept in memory so a quick retry never reads stale progress from disk. */
  @Transient val progress: JobProgress? = null,
)

// ---------------------------------------------------------------- in-memory state (guarded by the engine lock)

internal class FileState(val index: Int, val nzbFile: NzbFile) {
  val segments = nzbFile.segments
  val isPar2 = Naming.isPar2(nzbFile.filename)
  val isPar2Volume = Naming.isPar2Volume(nzbFile.filename)
  val par2Set = if (isPar2) Naming.par2SetName(nzbFile.filename) else null

  /** Sanitized name on disk, taken from the first decoded yEnc header. */
  var name: String? = null

  /** File size from the yEnc header. */
  var size: Long? = null
  val done = BitSet(segments.size)
  val missing = BitSet(segments.size)
  var held = false
  var doneCount = 0
  var missingCount = 0
  var finishedBytes = 0L

  val totalBytes: Long get() = nzbFile.totalBytes
  val isFinished: Boolean get() = doneCount + missingCount >= segments.size
  val remaining: Int get() = segments.size - doneCount - missingCount

  fun isSettled(seg: Int) = done[seg] || missing[seg]

  fun markDone(seg: Int): Boolean {
    if (isSettled(seg)) return false
    done.set(seg)
    doneCount++
    finishedBytes += segments[seg].bytes
    return true
  }

  fun markMissing(seg: Int): Boolean {
    if (isSettled(seg)) return false
    missing.set(seg)
    missingCount++
    finishedBytes += segments[seg].bytes
    return true
  }

  /** Forgets every settled segment, e.g. when the file is gone and has to be downloaded again. */
  fun reset() {
    done.clear()
    missing.clear()
    doneCount = 0
    missingCount = 0
    finishedBytes = 0
  }

  fun clearMissing() {
    for (i in missing.stream().toArray()) finishedBytes -= segments[i].bytes
    missing.clear()
    missingCount = 0
  }

  fun toProgress() = FileProgress(name, size, encode(done), encode(missing))

  fun restore(p: FileProgress) {
    name = p.name
    size = p.size
    decode(p.done).stream().forEach { if (it < segments.size) markDone(it) }
    decode(p.missing).stream().forEach { if (it < segments.size) markMissing(it) }
  }

  private fun encode(bits: BitSet) = Base64.getEncoder().encodeToString(bits.toByteArray())

  private fun decode(text: String) =
    if (text.isEmpty()) BitSet() else BitSet.valueOf(Base64.getDecoder().decode(text))
}

internal class EngineJob(meta: JobMeta, val nzb: NzbDocument, clock: () -> Long) {
  val id = meta.id
  var name = meta.name
  var category = meta.category
  var priority = meta.priority
  var password = meta.password
  val addedAt = meta.addedAt
  var paused = meta.paused
  var phase = meta.phase
  var releasedPar2Sets = meta.releasedPar2Sets
  var downloadMillis = meta.downloadMillis
  val stages = meta.stages.toMutableList()
  val fingerprint = meta.fingerprint ?: Duplicates.fingerprint(nzb)
  val dupeName = meta.dupeName ?: Duplicates.normalizedName(meta.name)

  val files = nzb.files.mapIndexed { i, f -> FileState(i, f) }

  /** Status shown while post-processing (VERIFYING, REPAIRING, EXTRACTING, MOVING). */
  @Volatile var ppStatus = JobStatus.VERIFYING
  @Volatile var stageProgress = 0f
  @Volatile var stageDetail: UserMessage? = null
  val speed = SpeedMeter(clock)
  var progressDirty = false

  init {
    refreshHeld()
  }

  fun meta() = JobMeta(
    id, name, category, priority, password, addedAt, paused, phase, releasedPar2Sets,
    downloadMillis, stages.toList(), fingerprint, dupeName,
  )

  /**
   * Like SABnzbd: per par2 set only the index file (the non-volume .par2, or else the smallest
   * volume) is downloaded at first; recovery volumes wait until a repair needs them.
   */
  fun refreshHeld() {
    val sets = files.filter { it.isPar2 }.groupBy { it.par2Set!! }
    for ((set, members) in sets) {
      val main = mainPar2(members)
      for (f in members) f.held = f !== main && f.isPar2Volume && set !in releasedPar2Sets
    }
  }

  /** Main par2 file per set name. */
  fun par2Sets(): Map<String, FileState> =
    files.filter { it.isPar2 }.groupBy { it.par2Set!! }.mapValues { mainPar2(it.value) }

  fun heldVolumes(set: String) = files.filter { it.held && it.par2Set == set }

  private fun mainPar2(members: List<FileState>): FileState =
    members.filter { !it.isPar2Volume }.minByOrNull { it.totalBytes }
      ?: members.minBy { it.totalBytes }

  val activeFiles: List<FileState> get() = files.filter { !it.held }
  val outstanding: Int get() = files.sumOf { if (it.held) 0 else it.remaining }
  val totalBytes: Long get() = files.sumOf { if (it.held) 0L else it.totalBytes }
  val finishedBytes: Long get() = files.sumOf { if (it.held) 0L else it.finishedBytes }
  val missingArticles: Int get() = files.sumOf { it.missingCount }

  fun progress() = JobProgress(files.map { it.toProgress() })
}
