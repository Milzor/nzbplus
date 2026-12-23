package nl.milzor.nzbplus.storage

import android.content.Context
import android.content.Intent
import android.net.Uri

/** Helpers for the SAF destination folder; call [persistTreePermission] with the result of OpenDocumentTree. */
object StorageAccess {

  private const val FLAGS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

  /** Keeps read/write access to [treeUri] across reboots. Returns false when the provider refuses. */
  fun persistTreePermission(context: Context, treeUri: Uri): Boolean = try {
    context.contentResolver.takePersistableUriPermission(treeUri, FLAGS)
    true
  } catch (_: SecurityException) {
    false
  }

  /** Releases access to a previously chosen folder (e.g. when the user switches back to Download/NZB+). */
  fun releaseTreePermission(context: Context, treeUri: Uri) {
    runCatching { context.contentResolver.releasePersistableUriPermission(treeUri, FLAGS) }
  }

  /** True when we still hold write access to [treeUri]. */
  fun hasTreePermission(context: Context, treeUri: Uri): Boolean =
    context.contentResolver.persistedUriPermissions.any { it.uri == treeUri && it.isWritePermission }
}
