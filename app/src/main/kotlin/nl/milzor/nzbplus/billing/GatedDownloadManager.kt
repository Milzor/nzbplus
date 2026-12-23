package nl.milzor.nzbplus.billing

import nl.milzor.nzbplus.core.api.DownloadManager
import nl.milzor.nzbplus.core.api.DuplicateMatch
import nl.milzor.nzbplus.core.api.Priority

/**
 * The single place where the free tier is enforced: every new nzb (picker, open/share intent,
 * watched folder) goes through [addNzb]. Everything else (pause, priority, retry, jobs already in
 * the queue) passes straight through, so queued jobs keep downloading.
 */
class GatedDownloadManager(private val delegate: DownloadManager, private val gate: AddGate) : DownloadManager by delegate {

  override suspend fun addNzb(name: String, nzb: ByteArray, category: String, priority: Priority, password: String?): String =
    gate.withAddPermit { delegate.addNzb(name, nzb, category, priority, password) }

  /** Only a lookup: never counts against the free limit. */
  override suspend fun findDuplicate(nzb: ByteArray, name: String): DuplicateMatch? = delegate.findDuplicate(nzb, name)
}
