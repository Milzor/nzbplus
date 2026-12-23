package nl.milzor.nzbplus.storage

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import nl.milzor.nzbplus.R
import nl.milzor.nzbplus.app.UserIOException
import nl.milzor.nzbplus.core.api.Category
import nl.milzor.nzbplus.core.api.MessageKey
import nl.milzor.nzbplus.core.api.UserMessage
import nl.milzor.nzbplus.core.api.CompletedJobMover
import nl.milzor.nzbplus.core.api.ProgressListener
import nl.milzor.nzbplus.core.api.SettingsRepository

/**
 * Moves a finished job out of the app's working folder:
 * - by default to the public `Download/NZB+/<category>/<job>/` via MediaStore (no storage permission needed);
 * - or, when [nl.milzor.nzbplus.core.api.AppSettings.completeFolderUri] is set, into that SAF tree.
 *
 * Each file is copied, its size is verified, and only then the source is deleted. An existing job
 * folder is never merged into: the new folder gets a " (2)", " (3)", ... suffix.
 */
class AndroidCompletedJobMover(
  private val context: Context,
  private val settings: SettingsRepository,
) : CompletedJobMover {

  private val resolver: ContentResolver get() = context.contentResolver

  override suspend fun move(source: File, jobName: String, category: Category?, progress: ProgressListener): String =
    withContext(Dispatchers.IO) {
      val files = MovePaths.listFiles(source)
      val tracker = ProgressTracker(files.sumOf { it.first.length() }, progress)
      val treeUri = settings.current().completeFolderUri
      val result = if (treeUri.isBlank()) {
        moveToDownloads(files, jobName, category, tracker)
      } else {
        moveToTree(treeUri.toUri(), files, jobName, category, tracker)
      }
      if (source.isDirectory) MovePaths.deleteEmptyDirs(source)
      progress.onProgress(1f, UserMessage.of(MessageKey.MOVED_TO, result))
      result
    }

  // ------------------------------------------------------------------ MediaStore (Download/NZB+)

  private suspend fun moveToDownloads(
    files: List<Pair<File, String>>,
    jobName: String,
    category: Category?,
    tracker: ProgressTracker,
  ): String {
    val parent = MovePaths.downloadsParent(category)
    val jobFolder = MovePaths.uniqueName(MovePaths.sanitize(jobName)) { downloadsFolderExists("$parent$it/") }
    val jobPath = "$parent$jobFolder/"
    val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    for ((file, rel) in files) {
      val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, MovePaths.sanitize(file.name))
        put(MediaStore.MediaColumns.RELATIVE_PATH, jobPath + subDirs(rel))
        put(MediaStore.MediaColumns.MIME_TYPE, mimeOf(file.name))
        put(MediaStore.MediaColumns.IS_PENDING, 1)
      }
      val uri = resolver.insert(collection, values) ?: throw UserIOException(UserMessage.of(MessageKey.MOVE_CANNOT_CREATE_IN_DOWNLOADS, file.name))
      try {
        copyVerified(file, uri, tracker)
        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
      } catch (e: Throwable) {
        runCatching { resolver.delete(uri, null, null) }
        throw e
      }
      deleteSource(file)
    }
    return jobPath.trimEnd('/')
  }

  /** Our own entries are visible in MediaStore; folders made by others are checked on the file system. */
  private fun downloadsFolderExists(relativePath: String): Boolean {
    val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    val inStore = runCatching {
      resolver.query(
        collection,
        arrayOf(MediaStore.MediaColumns._ID),
        "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
        arrayOf("$relativePath%"),
        null,
      )?.use { it.count > 0 } ?: false
    }.getOrDefault(false)
    if (inStore) return true
    @Suppress("DEPRECATION")
    val root = Environment.getExternalStorageDirectory()
    return runCatching { File(root, relativePath).exists() }.getOrDefault(false)
  }

  private fun subDirs(rel: String): String {
    val dir = rel.substringBeforeLast('/', "")
    if (dir.isEmpty()) return ""
    return dir.split('/').joinToString("/", postfix = "/") { MovePaths.sanitize(it) }
  }

  // ------------------------------------------------------------------ SAF tree

  private suspend fun moveToTree(
    treeUri: Uri,
    files: List<Pair<File, String>>,
    jobName: String,
    category: Category?,
    tracker: ProgressTracker,
  ): String {
    val tree = DocumentFile.fromTreeUri(context, treeUri)
      ?: throw UserIOException(UserMessage.of(MessageKey.MOVE_INVALID_FOLDER, treeUri))
    if (!tree.canWrite()) {
      throw UserIOException(UserMessage.of(MessageKey.MOVE_NO_WRITE_ACCESS))
    }
    var dir = tree
    val categoryFolder = MovePaths.categoryFolder(category)
    categoryFolder?.split('/')?.forEach { dir = childDir(dir, it) }

    val existing = dir.listFiles().mapNotNull { it.name }.toSet()
    val jobFolder = MovePaths.uniqueName(MovePaths.sanitize(jobName)) { it in existing }
    val jobDir = dir.createDirectory(jobFolder) ?: throw UserIOException(UserMessage.of(MessageKey.MOVE_CANNOT_CREATE_FOLDER, jobFolder))

    val dirs = HashMap<String, DocumentFile>().apply { put("", jobDir) }
    for ((file, rel) in files) {
      val sub = rel.substringBeforeLast('/', "")
      val target = dirs.getOrPut(sub) {
        sub.split('/').fold(jobDir) { d, seg -> childDir(d, MovePaths.sanitize(seg)) }
      }
      val doc = target.createFile("application/octet-stream", MovePaths.sanitize(file.name))
        ?: throw UserIOException(UserMessage.of(MessageKey.MOVE_CANNOT_CREATE_FILE, file.name))
      try {
        copyVerified(file, doc.uri, tracker)
        val written = doc.length()
        if (written != 0L && written != file.length()) {
          throw UserIOException(UserMessage.of(MessageKey.MOVE_SIZE_MISMATCH, file.name, written, file.length()))
        }
      } catch (e: Throwable) {
        runCatching { doc.delete() }
        throw e
      }
      deleteSource(file)
    }
    return listOfNotNull(treeLabel(treeUri, tree), categoryFolder, jobFolder).joinToString("/")
  }

  private fun childDir(parent: DocumentFile, name: String): DocumentFile =
    parent.findFile(name)?.takeIf { it.isDirectory }
      ?: parent.createDirectory(name)
      ?: throw UserIOException(UserMessage.of(MessageKey.MOVE_CANNOT_CREATE_FOLDER, name))

  /** "primary:Movies" -> "Internal storage/Movies"; "1A2B-3C4D:Films" -> "1A2B-3C4D/Films". */
  private fun treeLabel(treeUri: Uri, tree: DocumentFile): String {
    val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
      ?: return tree.name ?: treeUri.toString()
    val volume = docId.substringBefore(':')
    val path = docId.substringAfter(':', "")
    val volumeLabel = if (volume == "primary") context.getString(R.string.storage_internal) else volume
    return if (path.isEmpty()) volumeLabel else "$volumeLabel/$path"
  }

  // ------------------------------------------------------------------ copying

  private suspend fun copyVerified(file: File, target: Uri, tracker: ProgressTracker) {
    val expected = file.length()
    val out: OutputStream = resolver.openOutputStream(target, "w")
      ?: throw UserIOException(UserMessage.of(MessageKey.MOVE_CANNOT_OPEN, file.name))
    var copied = 0L
    out.use { output ->
      file.inputStream().use { input ->
        val buffer = ByteArray(1 shl 20)
        while (true) {
          currentCoroutineContext().ensureActive()
          val n = input.read(buffer)
          if (n < 0) break
          output.write(buffer, 0, n)
          copied += n
          tracker.advance(n.toLong(), file.name)
        }
        output.flush()
      }
    }
    if (copied != expected) {
      throw UserIOException(UserMessage.of(MessageKey.MOVE_COPY_INCOMPLETE, file.name, copied, expected))
    }
  }

  private fun deleteSource(file: File) {
    if (!file.delete() && file.exists()) throw UserIOException(UserMessage.of(MessageKey.MOVE_CANNOT_DELETE_SOURCE, file.name))
  }

  private fun mimeOf(name: String): String {
    val ext = name.substringAfterLast('.', "").lowercase()
    return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
  }

  /** Reports overall progress at most ~4 times per second. */
  private class ProgressTracker(private val total: Long, private val listener: ProgressListener) {
    private var done = 0L
    private var lastReport = 0L

    fun advance(bytes: Long, name: String) {
      done += bytes
      val now = SystemClock.elapsedRealtime()
      if (now - lastReport >= 250) {
        lastReport = now
        val fraction = if (total <= 0) 1f else (done.toFloat() / total).coerceIn(0f, 1f)
        listener.onProgress(fraction, UserMessage.of(MessageKey.MOVING_FILE, name))
      }
    }
  }
}
