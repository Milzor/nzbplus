package nl.milzor.nzbplus.core.engine

import nl.milzor.nzbplus.core.api.UserMessage
import nl.milzor.nzbplus.core.api.MessageKey
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import nl.milzor.nzbplus.core.api.AppSettings
import nl.milzor.nzbplus.core.api.ArchiveExtractor
import nl.milzor.nzbplus.core.api.ArticleNotFoundException
import nl.milzor.nzbplus.core.api.Category
import nl.milzor.nzbplus.core.api.CompletedJobMover
import nl.milzor.nzbplus.core.api.ExtractResult
import nl.milzor.nzbplus.core.api.HistoryItem
import nl.milzor.nzbplus.core.api.NntpAuthException
import nl.milzor.nzbplus.core.api.NntpConnection
import nl.milzor.nzbplus.core.api.NntpConnectionFactory
import nl.milzor.nzbplus.core.api.NzbParser
import nl.milzor.nzbplus.core.api.Par2Processor
import nl.milzor.nzbplus.core.api.Par2Result
import nl.milzor.nzbplus.core.api.ProgressListener
import nl.milzor.nzbplus.core.api.ServerConfig
import nl.milzor.nzbplus.core.api.SettingsRepository
import nl.milzor.nzbplus.core.model.NzbDocument
import nl.milzor.nzbplus.core.model.NzbFile
import nl.milzor.nzbplus.core.model.NzbSegment

/** A file split into yEnc articles. */
class Posted(val name: String, val data: ByteArray, val file: NzbFile, val articles: Map<String, ByteArray>) {
  val messageIds: List<String> get() = file.segments.map { it.messageId }
}

fun post(name: String, data: ByteArray, partSize: Int): Posted {
  val total = (data.size + partSize - 1) / partSize
  val articles = LinkedHashMap<String, ByteArray>()
  val segments = (0 until total).map { i ->
    val begin = i * partSize
    val end = minOf(data.size, begin + partSize)
    val id = "$name-part${i + 1}@test"
    val body = TestYencEncoder.encodePart(name, data, i + 1, total, begin, end)
    articles[id] = body
    NzbSegment(number = i + 1, bytes = body.size.toLong(), messageId = id)
  }
  val file = NzbFile(subject = "Test [1/1] - \"$name\" yEnc (1/$total)", segments = segments)
  return Posted(name, data, file, articles)
}

fun randomBytes(size: Int, seed: Int) = Random(seed).nextBytes(size)

private val json = Json { ignoreUnknownKeys = true }

fun nzbBytes(vararg files: Posted, meta: Map<String, String> = emptyMap()): ByteArray =
  json.encodeToString(NzbDocument.serializer(), NzbDocument(meta, files.map { it.file })).toByteArray()

/** The real parser comes from the protocol branch; tests feed the NzbDocument as JSON. */
class JsonNzbParser : NzbParser {
  override fun parse(input: InputStream): NzbDocument =
    json.decodeFromString(NzbDocument.serializer(), input.readBytes().decodeToString())
}

class FakeSettings(initial: AppSettings) : SettingsRepository {
  val state = MutableStateFlow(initial)
  override val settings: Flow<AppSettings> = state
  override suspend fun current() = state.value
  override suspend fun update(transform: (AppSettings) -> AppSettings) {
    state.value = transform(state.value)
  }
}

/** Serves articles from per-server maps and records every fetch. */
class FakeNntp : NntpConnectionFactory {
  val articles = ConcurrentHashMap<String, MutableMap<String, ByteArray>>()
  val fetches = ConcurrentLinkedQueue<Pair<String, String>>()
  val failuresLeft = ConcurrentHashMap<String, AtomicInteger>()
  val authFailures: MutableSet<String> = ConcurrentHashMap.newKeySet()
  val connects = AtomicInteger()

  @Volatile var delayMs = 0L

  fun serve(serverId: String, vararg posted: Posted, except: Set<String> = emptySet()) {
    val map = articles.getOrPut(serverId) { ConcurrentHashMap() }
    for (p in posted) for ((id, body) in p.articles) if (id !in except) map[id] = body
  }

  /** The next [times] fetches of [messageId] on [serverId] fail with an IOException. */
  fun failTransiently(serverId: String, messageId: String, times: Int) {
    failuresLeft["$serverId/$messageId"] = AtomicInteger(times)
  }

  fun fetchedIds() = fetches.map { it.second }

  override fun create(server: ServerConfig): NntpConnection = Conn(server)

  inner class Conn(override val server: ServerConfig) : NntpConnection {
    @Volatile override var isConnected = false

    override suspend fun connect() {
      connects.incrementAndGet()
      if (server.id in authFailures) throw NntpAuthException("481 Authentication failed")
      isConnected = true
    }

    override suspend fun body(messageId: String): ByteArray {
      check(isConnected)
      if (delayMs > 0) delay(delayMs)
      fetches += server.id to messageId
      val left = failuresLeft["${server.id}/$messageId"]
      if (left != null && left.getAndDecrement() > 0) {
        isConnected = false
        throw IOException("Connection reset")
      }
      return articles[server.id]?.get(messageId) ?: throw ArticleNotFoundException(messageId)
    }

    override fun close() {
      isConnected = false
    }
  }
}

/** Copies the finished folder to [root]/<job name> and records the call. */
class FakeMover(private val root: File) : CompletedJobMover {
  val moved = CopyOnWriteArrayList<Pair<String, Category?>>()

  override suspend fun move(source: File, jobName: String, category: Category?, progress: ProgressListener): String {
    val target = File(root, jobName)
    source.copyRecursively(target, overwrite = true)
    moved += jobName to category
    progress.onProgress(1f, UserMessage.of(MessageKey.DONE))
    return target.absolutePath
  }
}

class FakePar2(private val block: suspend (dir: File, main: File) -> Par2Result) : Par2Processor {
  val calls = CopyOnWriteArrayList<List<String>>()

  override suspend fun verifyAndRepair(dir: File, mainPar2: File, progress: ProgressListener): Par2Result {
    calls += dir.listFiles().orEmpty().map { it.name }.sorted()
    return block(dir, mainPar2)
  }
}

/** "Archives" named *.fakearc: the content is the payload, extraction needs [password] if set. */
class FakeExtractor(private val password: String?) : ArchiveExtractor {
  val passwords = CopyOnWriteArrayList<String?>()

  override fun canExtract(file: File) = file.name.endsWith(".fakearc")

  override fun volumesOf(firstVolume: File, dir: File) = listOf(firstVolume)

  override suspend fun extract(firstVolume: File, destination: File, password: String?, progress: ProgressListener): ExtractResult {
    passwords += password
    if (this.password != null && password != this.password) return ExtractResult(false, UserMessage.text("wrong password"), wrongPassword = true)
    val out = File(destination, firstVolume.name.removeSuffix(".fakearc") + ".out")
    firstVolume.copyTo(out, overwrite = true)
    return ExtractResult(true, null, listOf(out))
  }
}

fun server(id: String, priority: Int, connections: Int = 2) =
  ServerConfig(id = id, name = "Server $id", host = "$id.example", priority = priority, connections = connections)

class Harness(
  val root: File,
  settings: AppSettings,
  val par2: Par2Processor? = null,
  val extractors: List<nl.milzor.nzbplus.core.api.ArchiveExtractor> = emptyList(),
) {
  val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  val nntp = FakeNntp()
  val settings = FakeSettings(settings)
  val finalDir = File(root, "final")
  val mover = FakeMover(finalDir)
  val workDir = File(root, "work")

  fun engine(): DownloadEngine =
    DownloadEngine(scope, workDir, settings, JsonNzbParser(), TestYencDecoder(), nntp, par2, extractors, mover).apply {
      retryDelayMs = 20
      saveDebounceMs = 100
      tickMs = 50
      start()
    }

  fun close() = scope.cancel()
}

suspend fun DownloadEngine.awaitHistory(id: String, timeoutMs: Long = 15_000): HistoryItem =
  withTimeout(timeoutMs) { history.first { list -> list.any { it.id == id } }.first { it.id == id } }
