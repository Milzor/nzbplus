package nl.milzor.nzbplus.core.engine

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import nl.milzor.nzbplus.core.model.NzbDocument

/**
 * JSON files in the work folder:
 * `queue.json` (job metadata and global pause), `history.json`, and per job
 * `<jobId>/nzb.json` (parsed nzb, written once), `<jobId>/progress.json` and `<jobId>/incomplete/`.
 */
internal class EngineStore(val workDir: File) {
  private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = false
  }
  private val queueFile = File(workDir, "queue.json")
  private val historyFile = File(workDir, "history.json")

  fun jobDir(id: String) = File(workDir, id)

  fun incompleteDir(id: String) = File(jobDir(id), "incomplete")

  fun writeNzb(id: String, nzb: NzbDocument) =
    write(File(jobDir(id), "nzb.json"), NzbDocument.serializer(), nzb)

  fun readNzb(id: String): NzbDocument? = read(File(jobDir(id), "nzb.json"), NzbDocument.serializer())

  fun writeProgress(id: String, progress: JobProgress) {
    if (jobDir(id).isDirectory) write(File(jobDir(id), "progress.json"), JobProgress.serializer(), progress)
  }

  fun readProgress(id: String): JobProgress? =
    read(File(jobDir(id), "progress.json"), JobProgress.serializer())

  fun writeQueue(queue: QueueRecord) = write(queueFile, QueueRecord.serializer(), queue)

  fun readQueue(): QueueRecord = read(queueFile, QueueRecord.serializer()) ?: QueueRecord()

  fun writeHistory(history: List<HistoryEntry>) =
    write(historyFile, ListSerializer(HistoryEntry.serializer()), history)

  fun readHistory(): List<HistoryEntry> =
    read(historyFile, ListSerializer(HistoryEntry.serializer())) ?: emptyList()

  fun deleteJob(id: String) {
    jobDir(id).deleteRecursively()
  }

  private fun <T> write(file: File, serializer: KSerializer<T>, value: T) {
    file.parentFile?.mkdirs()
    val tmp = File(file.parentFile, file.name + ".tmp")
    tmp.writeText(json.encodeToString(serializer, value))
    try {
      Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    } catch (_: Exception) {
      Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }
  }

  private fun <T> read(file: File, serializer: KSerializer<T>): T? {
    if (!file.isFile) return null
    return try {
      json.decodeFromString(serializer, file.readText())
    } catch (_: Exception) {
      null
    }
  }
}
