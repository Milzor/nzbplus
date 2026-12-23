package nl.milzor.nzbplus.core.postproc

import nl.milzor.nzbplus.core.api.UserMessage
import nl.milzor.nzbplus.core.api.MessageKey
import java.io.File
import java.io.IOException
import java.nio.charset.Charset
import java.util.zip.ZipException
import java.util.zip.ZipFile
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import nl.milzor.nzbplus.core.api.ArchiveExtractor
import nl.milzor.nzbplus.core.api.ExtractResult
import nl.milzor.nzbplus.core.api.ProgressListener

/**
 * [ArchiveExtractor] for plain zip files using java.util.zip.
 *
 * Entries that would land outside the destination (zip slip: `../`, absolute paths) make the whole
 * archive fail before anything is written. Encrypted zips and split zips (`.z01`) are not supported.
 */
class ZipExtractor : ArchiveExtractor {

  override fun canExtract(file: File): Boolean = file.isFile && file.name.endsWith(".zip", ignoreCase = true)

  override fun volumesOf(firstVolume: File, dir: File): List<File> = listOf(firstVolume)

  override suspend fun extract(
    firstVolume: File,
    destination: File,
    password: String?,
    progress: ProgressListener,
  ): ExtractResult = withContext(Dispatchers.IO) {
    try {
      openZip(firstVolume).use { zip -> extractAll(zip, destination, progress) }
    } catch (e: ZipException) {
      if (e.message.orEmpty().contains("encrypt", ignoreCase = true)) {
        ExtractResult(ok = false, message = UserMessage.of(MessageKey.ZIP_ENCRYPTED))
      } else {
        ExtractResult(ok = false, message = UserMessage.of(MessageKey.ZIP_INVALID, e.message.orEmpty()))
      }
    } catch (e: IOException) {
      ExtractResult(ok = false, message = UserMessage.of(MessageKey.EXTRACT_FAILED, e.message.orEmpty()))
    }
  }

  /** Opens with UTF-8 names, falling back to ISO-8859-1 for old archives with other encodings. */
  private fun openZip(file: File): ZipFile = try {
    ZipFile(file, Charsets.UTF_8).also { zip -> zip.entries().toList() }
  } catch (_: IllegalArgumentException) {
    ZipFile(file, Charset.forName("ISO-8859-1"))
  }

  private suspend fun extractAll(zip: ZipFile, destination: File, progress: ProgressListener): ExtractResult {
    val root = destination.canonicalFile
    val entries = zip.entries().toList()
    val targets = entries.map { entry ->
      val target = File(root, entry.name).canonicalFile
      if (target != root && !target.path.startsWith(root.path + File.separator)) {
        return ExtractResult(ok = false, message = UserMessage.of(MessageKey.ZIP_UNSAFE_PATH, entry.name))
      }
      target
    }
    val total = entries.sumOf { it.size.coerceAtLeast(0) }.coerceAtLeast(1)
    var done = 0L
    var reported = -1f
    val extracted = mutableListOf<File>()
    val buffer = ByteArray(64 * 1024)
    root.mkdirs()
    for ((entry, target) in entries.zip(targets)) {
      if (entry.isDirectory) {
        target.mkdirs()
        continue
      }
      target.parentFile?.mkdirs()
      zip.getInputStream(entry).use { input ->
        target.outputStream().use { output ->
          while (true) {
            coroutineContext.ensureActive()
            val n = input.read(buffer)
            if (n < 0) break
            output.write(buffer, 0, n)
            done += n
            val fraction = (done.toFloat() / total).coerceAtMost(1f)
            if (fraction - reported >= 0.005f) {
              reported = fraction
              progress.onProgress(fraction, UserMessage.of(MessageKey.EXTRACTING_FILE, target.name))
            }
          }
        }
      }
      if (entry.time > 0) target.setLastModified(entry.time)
      extracted += target
    }
    progress.onProgress(1f, UserMessage.of(MessageKey.DONE))
    return ExtractResult(ok = true, message = UserMessage.of(MessageKey.FILES_EXTRACTED, extracted.size), extractedFiles = extracted)
  }
}
