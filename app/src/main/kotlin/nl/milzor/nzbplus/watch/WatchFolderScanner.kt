package nl.milzor.nzbplus.watch

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.util.Log
import java.io.FileNotFoundException
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import nl.milzor.nzbplus.R
import nl.milzor.nzbplus.core.api.HasUserMessage
import nl.milzor.nzbplus.core.api.MessageKey
import nl.milzor.nzbplus.core.api.UserMessage
import nl.milzor.nzbplus.app.DuplicateNzbException
import nl.milzor.nzbplus.app.InvalidNzbException
import nl.milzor.nzbplus.billing.FreeLimitReachedException
import nl.milzor.nzbplus.app.NzbImporter
import nl.milzor.nzbplus.core.api.Category
import nl.milzor.nzbplus.core.api.SettingsRepository
import nl.milzor.nzbplus.storage.StorageAccess
import nl.milzor.nzbplus.watch.WatchFolderRules.targetFolder

/**
 * Imports .nzb files from the watched folder, like SABnzbd's dirscanner.
 *
 * The folder is listed with one DocumentsContract children query (plus one per category subfolder).
 * Every imported file is moved into `verwerkt`, invalid files into `mislukt`, skipped duplicates into `duplicate`; when moving is not
 * possible the file is renamed, and as a last resort remembered in [WatchFolderStore].
 * Scans are serialised, so the periodic loop, the worker and "Nu scannen" never import twice.
 */
class WatchFolderScanner(
  context: Context,
  private val settings: SettingsRepository,
  private val importer: NzbImporter,
  private val store: WatchFolderStore,
  private val clock: () -> Long = System::currentTimeMillis,
  /** False when the free daily limit is used up: files then stay in the folder until it resets. */
  private val canAdd: suspend () -> Boolean = { true },
) {
  private val context = context.applicationContext
  private val resolver: ContentResolver get() = context.contentResolver
  private val mutex = Mutex()

  /** Size/time of the candidates at the previous scan, for the "still being written" check. */
  private var stamps: Map<String, FileStamp> = emptyMap()
  private var statusLoaded = false

  private val _status = MutableStateFlow(WatchStatus())
  val status: StateFlow<WatchStatus> = _status.asStateFlow()

  /** Restores the last status line from disk (once). */
  suspend fun loadStatus() = withContext(Dispatchers.IO) {
    if (statusLoaded) return@withContext
    statusLoaded = true
    val saved = store.lastStatus()
    _status.update { if (it.scannedAt == 0L && !it.running) saved else it }
  }

  /** Forgets the status, e.g. after the folder was cleared. */
  suspend fun reset() = mutex.withLock {
    stamps = emptyMap()
    _status.value = WatchStatus()
    withContext(Dispatchers.IO) { store.setLastStatus(WatchStatus()) }
  }

  /** Scans the folder once and returns the result. Never throws, except for cancellation. */
  suspend fun scan(): WatchStatus = mutex.withLock {
    withContext(Dispatchers.IO) {
      val current = settings.current()
      if (current.watchFolderUri.isEmpty()) {
        stamps = emptyMap()
        return@withContext WatchStatus()
      }
      _status.update { it.copy(running = true) }
      val result = try {
        scanTree(Uri.parse(current.watchFolderUri), current.categories, WatchFolderRules.skipDuplicates(current))
      } catch (e: CancellationException) {
        _status.update { it.copy(running = false) }
        throw e
      } catch (e: Exception) {
        Log.w(TAG, "Scanning the watched folder failed", e)
        WatchStatus(scannedAt = clock(), errorMessage = describe(e))
      }
      _status.value = result
      store.setLastStatus(result)
      result
    }
  }

  private suspend fun scanTree(tree: Uri, categories: List<Category>, skipDuplicates: Boolean): WatchStatus {
    if (!StorageAccess.hasTreePermission(context, tree)) {
      return WatchStatus(scannedAt = clock(), errorMessage = UserMessage.of(MessageKey.WATCH_NO_ACCESS))
    }
    val rootId = DocumentsContract.getTreeDocumentId(tree)
    val top = list(tree, rootId, folder = "") ?: throw FileNotFoundException("folder not found")
    val subfolders = WatchFolderRules.categoryFolders(top, categories)
    val all = top + subfolders.flatMap { list(tree, it.documentId, folder = it.name).orEmpty() }
    val folderIds = subfolders.associate { it.name to it.documentId } + ("" to rootId)

    val remembered = store.remembered()
    val ready = WatchFolderRules.selectReady(all, stamps, remembered, clock())
    stamps = WatchFolderRules.stampsOf(all)

    val targets = Targets(tree, rootId, top)
    val newlyRemembered = LinkedHashSet<String>()
    var added = 0
    var failed = 0
    var duplicates = 0
    var lastError: UserMessage? = null
    var limitReached = ready.isNotEmpty() && !canAdd()
    for (entry in ready) {
      if (limitReached) break
      currentCoroutineContext().ensureActive()
      val parentId = folderIds[entry.folder] ?: rootId
      val uri = DocumentsContract.buildDocumentUriUsingTree(tree, entry.documentId)
      try {
        importer.importDocument(uri, entry.name, WatchFolderRules.categoryFor(entry.folder, categories), skipDuplicates)
        added++
        if (!targets.moveAway(entry, parentId, targetFolder(ImportOutcome.ADDED), WatchFolderRules.IMPORTED_SUFFIX)) {
          newlyRemembered += WatchFolderRules.rememberKey(entry)
        }
      } catch (e: DuplicateNzbException) {
        duplicates++
        if (!targets.moveAway(entry, parentId, targetFolder(ImportOutcome.DUPLICATE), WatchFolderRules.DUPLICATE_SUFFIX)) {
          newlyRemembered += WatchFolderRules.rememberKey(entry)
        }
      } catch (e: FreeLimitReachedException) {
        // Leave the file where it is; it is imported once the limit resets or Premium is active.
        limitReached = true
      } catch (e: InvalidNzbException) {
        failed++
        lastError = e.userMessage
        if (!targets.moveAway(entry, parentId, targetFolder(ImportOutcome.INVALID), ".mislukt")) {
          newlyRemembered += WatchFolderRules.rememberKey(entry)
        }
      } catch (e: IOException) {
        // Read error: leave the file, the next scan tries again.
        failed++
        lastError = UserMessage.of(
          MessageKey.DETAIL,
          entry.name,
          (e as? HasUserMessage)?.userMessage ?: UserMessage.of(MessageKey.FILE_UNREADABLE),
        )
      }
    }

    val keep = WatchFolderRules.pruneRemembered(remembered, all) + newlyRemembered
    if (keep != remembered) store.setRemembered(keep)
    val limitError = if (limitReached) context.getString(R.string.billing_watch_limit_reached) else null
    return WatchStatus(
      scannedAt = clock(),
      added = added,
      failed = failed,
      error = limitError,
      errorMessage = lastError,
      duplicates = duplicates,
    )
  }

  /** Children of [parentId] in one query, or null when the provider returns no cursor. */
  private fun list(tree: Uri, parentId: String, folder: String): List<WatchEntry>? {
    val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
    return resolver.query(children, PROJECTION, null, null, null)?.use { c ->
      val out = ArrayList<WatchEntry>(c.count)
      while (c.moveToNext()) {
        out += WatchEntry(
          documentId = c.getString(0),
          name = c.getString(1) ?: continue,
          isDirectory = c.getString(2) == Document.MIME_TYPE_DIR,
          size = if (c.isNull(3)) 0 else c.getLong(3),
          lastModified = if (c.isNull(4)) 0 else c.getLong(4),
          folder = folder,
        )
      }
      out
    }
  }

  /** The `verwerkt`, `mislukt` and `duplicate` subfolders, created on first use within one scan. */
  private inner class Targets(private val tree: Uri, private val rootId: String, top: List<WatchEntry>) {
    private val ids = top.filter { it.isDirectory }.associateTo(HashMap()) { it.name.lowercase() to it.documentId }
    private val names = HashMap<String, MutableSet<String>>()

    private fun folderId(name: String): String = ids.getOrPut(name) {
      val created = DocumentsContract.createDocument(
        resolver,
        DocumentsContract.buildDocumentUriUsingTree(tree, rootId),
        Document.MIME_TYPE_DIR,
        name,
      ) ?: throw IOException("cannot create folder $name")
      DocumentsContract.getDocumentId(created)
    }

    private fun namesIn(folderId: String): MutableSet<String> = names.getOrPut(folderId) {
      list(tree, folderId, folder = "").orEmpty().mapTo(HashSet()) { it.name }
    }

    /** Moves [entry] into subfolder [target]; falls back to renaming it with [suffix]. False when both fail. */
    fun moveAway(entry: WatchEntry, parentId: String, target: String, suffix: String): Boolean {
      var uri = DocumentsContract.buildDocumentUriUsingTree(tree, entry.documentId)
      var name = entry.name
      try {
        val targetId = folderId(target)
        val existing = namesIn(targetId)
        val unique = WatchFolderRules.uniqueName(name, existing)
        if (unique != name) {
          uri = DocumentsContract.renameDocument(resolver, uri, unique) ?: throw IOException("rename failed")
          name = unique
        }
        DocumentsContract.moveDocument(
          resolver,
          uri,
          DocumentsContract.buildDocumentUriUsingTree(tree, parentId),
          DocumentsContract.buildDocumentUriUsingTree(tree, targetId),
        ) ?: throw IOException("move failed")
        existing += name
        return true
      } catch (e: Exception) {
        Log.w(TAG, "Could not move $name into $target", e)
      }
      return try {
        DocumentsContract.renameDocument(resolver, uri, name + suffix) != null
      } catch (e: Exception) {
        Log.w(TAG, "Could not rename $name", e)
        false
      }
    }
  }

  private fun describe(e: Exception): UserMessage = when (e) {
    is SecurityException -> UserMessage.of(MessageKey.WATCH_NO_ACCESS)
    is FileNotFoundException, is IllegalArgumentException -> UserMessage.of(MessageKey.WATCH_FOLDER_NOT_FOUND)
    is HasUserMessage -> e.userMessage ?: UserMessage.of(MessageKey.WATCH_SCAN_FAILED)
    else -> e.message?.let(UserMessage::text) ?: UserMessage.of(MessageKey.WATCH_SCAN_FAILED)
  }

  private companion object {
    const val TAG = "WatchFolder"
    val PROJECTION = arrayOf(
      Document.COLUMN_DOCUMENT_ID,
      Document.COLUMN_DISPLAY_NAME,
      Document.COLUMN_MIME_TYPE,
      Document.COLUMN_SIZE,
      Document.COLUMN_LAST_MODIFIED,
    )
  }
}
