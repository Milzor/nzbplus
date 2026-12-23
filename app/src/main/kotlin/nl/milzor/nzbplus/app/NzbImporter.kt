package nl.milzor.nzbplus.app

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.IntentCompat
import java.io.File
import java.io.EOFException
import java.io.IOException
import java.util.zip.GZIPInputStream
import java.util.zip.ZipException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nl.milzor.nzbplus.core.api.DownloadManager
import nl.milzor.nzbplus.core.api.DuplicateMatch
import nl.milzor.nzbplus.core.api.HasUserMessage
import nl.milzor.nzbplus.core.api.MessageKey
import nl.milzor.nzbplus.core.api.NzbParseException
import nl.milzor.nzbplus.core.api.UserMessage
import nl.milzor.nzbplus.core.api.toUserMessage

/** Reads .nzb files handed to us via ACTION_VIEW / ACTION_SEND(_MULTIPLE) and adds them to the queue. */
class NzbImporter(private val context: Context, private val downloadManager: () -> DownloadManager) {

  /** Adds the nzb at [uri]; returns the job name. Throws [IOException] with a user-facing message. */
  suspend fun import(uri: Uri): String = add(load(uri))

  /** Reads the nzb at [uri] without adding it. Throws [IOException] with a user-facing message. */
  suspend fun load(uri: Uri): LoadedNzb = withContext(Dispatchers.IO) {
    if (!isAllowed(uri)) throw UserIOException(UserMessage.of(MessageKey.IMPORT_CANNOT_OPEN))
    val name = NzbFiles.jobName(displayName(uri))
    val bytes = readLimited(uri)
    if (!NzbFiles.looksLikeNzb(bytes)) throw InvalidNzbException(UserMessage.of(MessageKey.IMPORT_NOT_NZB, name))
    LoadedNzb(name, bytes)
  }

  /** Adds an nzb read with [load]; returns the job name. */
  suspend fun add(nzb: LoadedNzb): String {
    downloadManager().addNzb(nzb.name, nzb.bytes)
    return nzb.name
  }

  /**
   * Adds a file from the watched folder: [fileName] gives the job name and whether it is gzipped.
   * Throws [InvalidNzbException] when the content is not a usable nzb, [IOException] when it can't be read,
   * and [DuplicateNzbException] (without adding it) when [skipDuplicates] is set and it was added before.
   */
  suspend fun importDocument(
    uri: Uri,
    fileName: String,
    category: String,
    skipDuplicates: Boolean = false,
  ): String = withContext(Dispatchers.IO) {
    val name = NzbFiles.jobName(fileName)
    val bytes = try {
      readLimited(uri, gzip = fileName.endsWith(".gz", ignoreCase = true))
    } catch (e: ZipException) {
      throw InvalidNzbException(UserMessage.of(MessageKey.IMPORT_NOT_GZIP, name), e)
    } catch (e: EOFException) {
      throw InvalidNzbException(UserMessage.of(MessageKey.IMPORT_INCOMPLETE, name), e)
    }
    if (!NzbFiles.looksLikeNzb(bytes)) throw InvalidNzbException(UserMessage.of(MessageKey.IMPORT_NOT_NZB, name))
    if (skipDuplicates) {
      val match = try {
        downloadManager().findDuplicate(bytes, name)
      } catch (e: CancellationException) {
        throw e
      } catch (_: Exception) {
        null
      }
      if (match != null) throw DuplicateNzbException(name, match)
    }
    try {
      downloadManager().addNzb(name, bytes, category)
    } catch (e: NzbParseException) {
      throw InvalidNzbException(UserMessage.of(MessageKey.DETAIL, name, e.toUserMessage()), e)
    }
    name
  }

  /** Only content:// and file:// URIs, and never our own private files (that would be a confused deputy). */
  private fun isAllowed(uri: Uri): Boolean = when (uri.scheme) {
    ContentResolver.SCHEME_CONTENT -> uri.authority?.startsWith(context.packageName) != true
    ContentResolver.SCHEME_FILE -> {
      val path = uri.path ?: return false
      val canonical = runCatching { File(path).canonicalPath }.getOrNull() ?: return false
      val privateRoots = listOfNotNull(context.dataDir, context.getExternalFilesDir(null)?.parentFile)
        .mapNotNull { runCatching { it.canonicalPath }.getOrNull() }
      privateRoots.none { canonical == it || canonical.startsWith("$it/") }
    }
    else -> false
  }

  private fun displayName(uri: Uri): String {
    if (uri.scheme == ContentResolver.SCHEME_CONTENT) {
      runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
          if (c.moveToFirst() && !c.isNull(0)) return c.getString(0)
        }
      }
    }
    return uri.lastPathSegment?.substringAfterLast('/') ?: ""
  }

  private fun readLimited(uri: Uri, gzip: Boolean = false): ByteArray {
    val input = try {
      context.contentResolver.openInputStream(uri)
    } catch (e: SecurityException) {
      throw UserIOException(UserMessage.of(MessageKey.IMPORT_NO_ACCESS), e)
    } ?: throw UserIOException(UserMessage.of(MessageKey.IMPORT_CANNOT_OPEN))
    val source = if (!gzip) input else try {
      GZIPInputStream(input)
    } catch (e: IOException) {
      input.close()
      throw e
    }
    return source.use { stream ->
      val out = java.io.ByteArrayOutputStream()
      val buffer = ByteArray(64 * 1024)
      while (true) {
        val n = stream.read(buffer)
        if (n < 0) break
        out.write(buffer, 0, n)
        if (out.size() > MAX_NZB_BYTES) throw UserIOException(UserMessage.of(MessageKey.IMPORT_TOO_LARGE))
      }
      out.toByteArray()
    }
  }

  companion object {
    private const val MAX_NZB_BYTES = 100 * 1024 * 1024

    /** URIs of nzb files carried by [intent], or empty when it is not a view/share intent. */
    fun urisFrom(intent: Intent): List<Uri> {
      val uris = when (intent.action) {
        Intent.ACTION_VIEW -> listOfNotNull(intent.data)
        Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
        Intent.ACTION_SEND_MULTIPLE ->
          IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        else -> emptyList()
      }.ifEmpty {
        val clip = intent.clipData
        if (intent.action == Intent.ACTION_SEND || intent.action == Intent.ACTION_SEND_MULTIPLE) {
          (0 until (clip?.itemCount ?: 0)).mapNotNull { clip?.getItemAt(it)?.uri }
        } else {
          emptyList()
        }
      }
      return uris.filter { it.scheme == ContentResolver.SCHEME_CONTENT || it.scheme == ContentResolver.SCHEME_FILE }
        .distinct()
    }
  }
}

/** An nzb read from a shared or opened file, not yet added. */
class LoadedNzb(val name: String, val bytes: ByteArray)

/** A watched-folder file that was not added because it duplicates [match]. */
class DuplicateNzbException(val name: String, val match: DuplicateMatch) : Exception("duplicate: $name")

/** The file was read but is not a usable nzb (as opposed to a read error, which may be temporary). */
class InvalidNzbException(userMessage: UserMessage, cause: Throwable? = null) : UserIOException(userMessage, cause)

/** An [IOException] with a message for the user (shown in the UI language). */
open class UserIOException(
  override val userMessage: UserMessage,
  cause: Throwable? = null,
) : IOException(userMessage.toString(), cause), HasUserMessage

/** Pure helpers for nzb file names and contents. */
internal object NzbFiles {

  /** "My.Show.S01E01.nzb" (or .nzb.gz) -> "My.Show.S01E01"; also strips folders and handles upper case. */
  fun jobName(displayName: String): String {
    val base = displayName.substringAfterLast('/').substringAfterLast('\\').trim()
    val stripped = when {
      base.endsWith(".nzb.gz", ignoreCase = true) -> base.dropLast(7)
      base.endsWith(".nzb", ignoreCase = true) -> base.dropLast(4)
      else -> base
    }
    return stripped.trim().ifEmpty { "download" }
  }

  /** Cheap sanity check before handing bytes to the engine: an `<nzb` element near the start. */
  fun looksLikeNzb(bytes: ByteArray): Boolean {
    val head = String(bytes, 0, minOf(bytes.size, 64 * 1024), Charsets.ISO_8859_1)
    return head.contains("<nzb", ignoreCase = true)
  }
}
