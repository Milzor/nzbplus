package nl.milzor.nzbplus.app

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.IntentCompat
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nl.milzor.nzbplus.core.api.DownloadManager

/** Reads .nzb files handed to us via ACTION_VIEW / ACTION_SEND(_MULTIPLE) and adds them to the queue. */
class NzbImporter(private val context: Context, private val downloadManager: () -> DownloadManager) {

  /** Adds the nzb at [uri]; returns the job name. Throws [IOException] with a user-facing message. */
  suspend fun import(uri: Uri): String = withContext(Dispatchers.IO) {
    if (!isAllowed(uri)) throw IOException("Dit bestand kan niet worden geopend")
    val name = NzbFiles.jobName(displayName(uri))
    val bytes = readLimited(uri)
    if (!NzbFiles.looksLikeNzb(bytes)) throw IOException("$name is geen geldig NZB-bestand")
    downloadManager().addNzb(name, bytes)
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

  private fun readLimited(uri: Uri): ByteArray {
    val input = try {
      context.contentResolver.openInputStream(uri)
    } catch (e: SecurityException) {
      throw IOException("Geen toegang tot het bestand", e)
    } ?: throw IOException("Bestand kan niet worden geopend")
    return input.use { stream ->
      val out = java.io.ByteArrayOutputStream()
      val buffer = ByteArray(64 * 1024)
      while (true) {
        val n = stream.read(buffer)
        if (n < 0) break
        out.write(buffer, 0, n)
        if (out.size() > MAX_NZB_BYTES) throw IOException("Bestand is te groot voor een NZB")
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

/** Pure helpers for nzb file names and contents. */
internal object NzbFiles {

  /** "My.Show.S01E01.nzb" -> "My.Show.S01E01"; also strips folders and handles upper case. */
  fun jobName(displayName: String): String {
    val base = displayName.substringAfterLast('/').substringAfterLast('\\').trim()
    val stripped = if (base.endsWith(".nzb", ignoreCase = true)) base.dropLast(4) else base
    return stripped.trim().ifEmpty { "download" }
  }

  /** Cheap sanity check before handing bytes to the engine: an `<nzb` element near the start. */
  fun looksLikeNzb(bytes: ByteArray): Boolean {
    val head = String(bytes, 0, minOf(bytes.size, 64 * 1024), Charsets.ISO_8859_1)
    return head.contains("<nzb", ignoreCase = true)
  }
}
