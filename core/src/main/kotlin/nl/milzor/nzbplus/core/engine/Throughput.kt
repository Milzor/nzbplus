package nl.milzor.nzbplus.core.engine

import kotlin.math.ceil
import kotlin.math.min
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Rolling bytes-per-second over a short window, kept in fixed time buckets. */
internal class SpeedMeter(
  private val clock: () -> Long,
  private val bucketMs: Long = 250,
  private val buckets: Int = 16,
) {
  private val bytes = LongArray(buckets)
  private val slots = LongArray(buckets) { -1 }
  private var firstAt = -1L

  @Synchronized
  fun record(count: Long) {
    val now = clock()
    // Start a new measuring period after idling, so the first second is not averaged over the window.
    if (firstAt < 0 || rateLocked(now) == 0L) firstAt = now
    val slot = now / bucketMs
    val i = (slot % buckets).toInt()
    if (slots[i] != slot) {
      slots[i] = slot
      bytes[i] = 0
    }
    bytes[i] += count
  }

  @Synchronized
  fun rate(): Long = rateLocked(clock())

  private fun rateLocked(now: Long): Long {
    if (firstAt < 0) return 0
    val current = now / bucketMs
    var sum = 0L
    for (i in 0 until buckets) {
      if (slots[i] in (current - buckets + 1)..current) sum += bytes[i]
    }
    if (sum == 0L) return 0
    val span = (now - firstAt).coerceIn(bucketMs, bucketMs * buckets)
    return sum * 1000 / span
  }
}

/**
 * Token bucket speed limiter. Callers report what they downloaded and are delayed so the average
 * stays under [rate]; a burst of one second is allowed. A rate of 0 means unlimited.
 */
internal class RateLimiter(private val clock: () -> Long) {
  private val mutex = Mutex()
  private var tokens = 0.0
  private var last = -1L

  @Volatile
  var rate: Long = 0
    set(value) {
      field = value.coerceAtLeast(0)
    }

  suspend fun acquire(count: Int) {
    val r = rate
    if (r <= 0) return
    val waitMs = mutex.withLock {
      val now = clock()
      if (last < 0) {
        last = now
        tokens = r.toDouble()
      }
      tokens = min(r.toDouble(), tokens + (now - last) * r / 1000.0)
      last = now
      tokens -= count
      if (tokens >= 0) 0L else ceil(-tokens * 1000.0 / r).toLong()
    }
    if (waitMs > 0) delay(waitMs)
  }
}
