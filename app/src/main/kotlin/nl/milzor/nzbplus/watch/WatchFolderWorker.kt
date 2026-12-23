package nl.milzor.nzbplus.watch

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import nl.milzor.nzbplus.app.NzbPlusApplication

/**
 * Scans the watched folder every 15 minutes (WorkManager's minimum), also when the app is closed.
 * Starting the process already starts the in-process loop; the scanner's lock keeps both from
 * importing the same file.
 */
class WatchFolderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

  override suspend fun doWork(): Result {
    val app = applicationContext as? NzbPlusApplication ?: return Result.failure()
    app.container.watchFolder.scanAndKick()
    return Result.success()
  }

  companion object {
    const val NAME = "watch-folder-scan"
  }
}
