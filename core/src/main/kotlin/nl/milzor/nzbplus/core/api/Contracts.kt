package nl.milzor.nzbplus.core.api

import java.io.Closeable
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import nl.milzor.nzbplus.core.model.NzbDocument

// Shared contracts between the NZB+ modules. Every subagent builds against these;
// change them only together with all implementers.

// ---------------------------------------------------------------- nzb / yEnc

interface NzbParser {
  /** Parses an .nzb file. Throws [NzbParseException] on invalid input. */
  fun parse(input: InputStream): NzbDocument
}

class NzbParseException(
  message: String,
  cause: Throwable? = null,
  override val userMessage: UserMessage? = null,
) : Exception(message, cause), HasUserMessage {
  constructor(userMessage: UserMessage, cause: Throwable? = null) : this(userMessage.toString(), cause, userMessage)
}

/** One decoded yEnc part. Offsets are 0-based and [end] is exclusive. */
class YencPart(
  val filename: String,
  val part: Int,
  val totalParts: Int,
  val fileSize: Long,
  val begin: Long,
  val end: Long,
  val data: ByteArray,
  val crcValid: Boolean,
)

interface YencDecoder {
  /** Decodes a raw article body (already dot-unstuffed, without the terminating "."). */
  fun decode(raw: ByteArray): YencPart
}

class YencException(message: String) : Exception(message)

// ---------------------------------------------------------------- NNTP

@Serializable
data class ServerConfig(
  val id: String,
  val name: String,
  val host: String,
  val port: Int = 563,
  val ssl: Boolean = true,
  val username: String = "",
  val password: String = "",
  val connections: Int = 8,
  /** Lower number is tried first; higher numbers act as backup/fill servers. */
  val priority: Int = 0,
  val enabled: Boolean = true,
  val retentionDays: Int = 0,
  /** Accept self-signed or otherwise untrusted certificates. */
  val trustAllCertificates: Boolean = false,
)

interface NntpConnection : Closeable {
  val server: ServerConfig

  /** Connects, reads the greeting and authenticates when credentials are set. */
  suspend fun connect()

  /** Fetches the article body. Throws [ArticleNotFoundException] on 430. */
  suspend fun body(messageId: String): ByteArray

  val isConnected: Boolean
}

interface NntpConnectionFactory {
  fun create(server: ServerConfig): NntpConnection
}

open class NntpException(
  message: String,
  cause: Throwable? = null,
  override val userMessage: UserMessage? = null,
) : Exception(message, cause), HasUserMessage {
  constructor(userMessage: UserMessage, cause: Throwable? = null) : this(userMessage.toString(), cause, userMessage)
}

class ArticleNotFoundException(val messageId: String) : NntpException("Article not found: <$messageId>")

class NntpAuthException(message: String, userMessage: UserMessage? = null) : NntpException(message, null, userMessage) {
  constructor(userMessage: UserMessage) : this(userMessage.toString(), userMessage)
}

// ---------------------------------------------------------------- post-processing

/** Reports progress of a long running step, as fraction 0..1 plus an optional detail line. */
fun interface ProgressListener {
  fun onProgress(fraction: Float, detail: UserMessage?)
}

data class Par2Result(
  val ok: Boolean,
  /** True when files were damaged and repair succeeded. */
  val repaired: Boolean,
  val message: UserMessage? = null,
  val damagedFiles: List<String> = emptyList(),
  val missingFiles: List<String> = emptyList(),
  /** Extra recovery blocks par2 asked for when repair was not possible. */
  val neededBlocks: Int? = null,
)

interface Par2Processor {
  /** Verifies the files in [dir] against [mainPar2] and repairs them when possible. */
  suspend fun verifyAndRepair(dir: File, mainPar2: File, progress: ProgressListener): Par2Result
}

data class ExtractResult(
  val ok: Boolean,
  val message: UserMessage? = null,
  val extractedFiles: List<File> = emptyList(),
  val wrongPassword: Boolean = false,
)

interface ArchiveExtractor {
  /** True when this extractor handles [file] as the first volume of an archive set. */
  fun canExtract(file: File): Boolean

  /** Returns every file in [dir] that belongs to the archive set starting at [firstVolume]. */
  fun volumesOf(firstVolume: File, dir: File): List<File>

  suspend fun extract(
    firstVolume: File,
    destination: File,
    password: String?,
    progress: ProgressListener,
  ): ExtractResult
}

// ---------------------------------------------------------------- download manager (UI <-> engine)

@Serializable
enum class JobStatus {
  QUEUED,
  FETCHING,
  DOWNLOADING,
  PAUSED,
  VERIFYING,
  REPAIRING,
  EXTRACTING,
  MOVING,
  COMPLETED,
  FAILED,
}

@Serializable
enum class Priority { FORCE, HIGH, NORMAL, LOW }

@Serializable
data class QueueItem(
  val id: String,
  val name: String,
  val status: JobStatus,
  val priority: Priority = Priority.NORMAL,
  val category: String = "",
  val totalBytes: Long,
  val downloadedBytes: Long,
  /** Bytes per second for this job right now. */
  val speed: Long = 0,
  val etaSeconds: Long? = null,
  val fileCount: Int,
  val filesDone: Int = 0,
  val missingArticles: Int = 0,
  val addedAt: Long,
  val password: String? = null,
  /** Progress of the current post-processing step, 0..1. */
  val stageProgress: Float = 0f,
  val stageDetail: UserMessage? = null,
) {
  val progress: Float get() = if (totalBytes == 0L) 0f else downloadedBytes.toFloat() / totalBytes
}

/**
 * One line of a job's post-processing log. [step] and [detail] are set by this version; [stage] and
 * [message] hold the (Dutch) text that history.json from versions before 0.0.3 contains, and are
 * only shown when [step] or [detail] is missing.
 */
@Serializable
data class StageLog(
  val stage: String = "",
  val ok: Boolean,
  val message: String = "",
  val seconds: Long = 0,
  val step: Step? = null,
  val detail: UserMessage? = null,
) {
  constructor(step: Step, ok: Boolean, detail: UserMessage, seconds: Long = 0) :
    this("", ok, "", seconds, step, detail)
}

@Serializable
data class HistoryItem(
  val id: String,
  val name: String,
  val status: JobStatus,
  val category: String = "",
  val totalBytes: Long,
  val completedAt: Long,
  val downloadSeconds: Long = 0,
  /** Final location of the files; may be a content:// URI on Android. */
  val path: String = "",
  /** Failure text written by versions before 0.0.3; shown when [failure] is null. */
  val failMessage: String? = null,
  val stages: List<StageLog> = emptyList(),
  val failure: UserMessage? = null,
  /** True when extraction failed because the archive password is wrong or missing. */
  val wrongPassword: Boolean = false,
)

/**
 * An earlier job that looks like the nzb being added, found by [DownloadManager.findDuplicate].
 * [byContent] is true when the article message-ids are the same (the same post, even if the nzb
 * was re-formatted or renamed); false when only the normalised name matches.
 */
data class DuplicateMatch(
  val where: Where,
  /** Name of the earlier job. */
  val name: String,
  /** When the earlier job finished; null for a job that is still in the queue. */
  val completedAt: Long?,
  val status: JobStatus,
  val byContent: Boolean,
) {
  enum class Where { QUEUE, HISTORY }
}

data class GlobalStatus(
  val paused: Boolean = false,
  val speed: Long = 0,
  /** 0 means unlimited. */
  val speedLimit: Long = 0,
  val remainingBytes: Long = 0,
  val etaSeconds: Long? = null,
  val activeConnections: Int = 0,
  val freeSpaceBytes: Long? = null,
  val lastError: UserMessage? = null,
)

interface DownloadManager {
  val queue: StateFlow<List<QueueItem>>
  val history: StateFlow<List<HistoryItem>>
  val status: StateFlow<GlobalStatus>

  /** Adds an nzb from raw bytes. Returns the new job id. */
  suspend fun addNzb(
    name: String,
    nzb: ByteArray,
    category: String = "",
    priority: Priority = Priority.NORMAL,
    password: String? = null,
  ): String

  suspend fun pauseAll()
  suspend fun resumeAll()
  suspend fun pause(id: String)
  suspend fun resume(id: String)
  suspend fun remove(id: String, deleteFiles: Boolean = true)
  suspend fun move(id: String, toIndex: Int)
  suspend fun setPriority(id: String, priority: Priority)
  suspend fun setSpeedLimit(bytesPerSecond: Long)
  /**
   * Sets (or with null/empty clears) the archive password of a queued job. It is saved with the
   * job and used for every extraction that starts afterwards.
   */
  suspend fun setPassword(id: String, password: String?)

  /**
   * Retries a failed job. A non-null [password] replaces the job's archive password (empty clears
   * it). Files that are still in the work folder are not downloaded again; when all of them are
   * there, only the post-processing runs again.
   */
  suspend fun retry(historyId: String, password: String? = null)
  suspend fun removeHistory(id: String, deleteFiles: Boolean = false)
  suspend fun clearHistory()

  /**
   * Looks for a job in the queue or history that is the same as [nzb] (same article message-ids) or,
   * failing that, has the same normalised [name]. Content matches win over name matches, queued
   * jobs over history, completed jobs over failed ones. Returns null when nothing matches; an nzb
   * that can't be parsed is only compared by name. Never adds anything.
   */
  suspend fun findDuplicate(nzb: ByteArray, name: String): DuplicateMatch?
}

// ---------------------------------------------------------------- settings

@Serializable
data class Category(val name: String, val folder: String = "")

@Serializable
data class AppSettings(
  val servers: List<ServerConfig> = emptyList(),
  val categories: List<Category> = emptyList(),
  /** Destination for finished jobs: a SAF tree URI, or empty for the default Download/NZB+ folder. */
  val completeFolderUri: String = "",
  val speedLimit: Long = 0,
  val deleteArchivesAfterExtract: Boolean = true,
  val deletePar2AfterRepair: Boolean = true,
  val downloadOnlyOnWifi: Boolean = false,
  val maxRetries: Int = 3,
  /** Watched folder (SAF tree URI) whose .nzb files are added automatically; empty = off. */
  val watchFolderUri: String = "",
  /** How often the watched folder is scanned while the app process lives. */
  val watchFolderIntervalSeconds: Int = 60,
  /** Ask before adding an nzb that is already in the queue or history. Off disables every duplicate check. */
  val warnDuplicates: Boolean = true,
  /** Watched folder: move duplicates to the `duplicate` subfolder instead of adding them (needs [warnDuplicates]). */
  val watchSkipDuplicates: Boolean = true,
)

interface SettingsRepository {
  val settings: Flow<AppSettings>
  suspend fun current(): AppSettings
  suspend fun update(transform: (AppSettings) -> AppSettings)
}

data class ServerTestResult(val ok: Boolean, val message: UserMessage)

interface ServerTester {
  suspend fun test(server: ServerConfig): ServerTestResult
}

// ---------------------------------------------------------------- moving finished jobs

/**
 * Moves the finished files of a job from the engine's working folder to their final place.
 * On Android this is Download/NZB+ (MediaStore) or a SAF folder chosen by the user.
 */
interface CompletedJobMover {
  /** Moves everything under [source] and returns the final location for the history. */
  suspend fun move(source: File, jobName: String, category: Category?, progress: ProgressListener): String
}
