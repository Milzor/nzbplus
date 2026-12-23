package nl.milzor.nzbplus.core.engine

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.selects.select
import nl.milzor.nzbplus.core.api.ServerConfig

internal class SegmentTask(val file: FileState, val seg: Int) {
  val messageId: String get() = file.segments[seg].messageId

  /** Servers that do not have this article (430, broken yEnc, or retries used up). */
  val tried = HashSet<String>()

  /** Transient failures on the current server. */
  var attempts = 0
}

internal class ServerLane(val config: ServerConfig) {
  /** Tasks only this server may take: its tier-mates already tried them. */
  val own = Channel<SegmentTask>(Channel.UNLIMITED)

  @Volatile
  var alive = true
  lateinit var tier: Tier

  /** Waits for the next task, preferring this server's own queue over the shared tier queue. */
  suspend fun next(): SegmentTask = select {
    own.onReceive { it }
    tier.shared.onReceive { it }
  }
}

internal class Tier(val priority: Int, val lanes: List<ServerLane>) {
  /** Tasks none of the servers in this tier has tried yet; all their workers take from here. */
  val shared = Channel<SegmentTask>(Channel.UNLIMITED)
}

internal enum class RouteResult { ROUTED, EXHAUSTED, STALLED }

/**
 * Hands segments to servers by priority, like SABnzbd: servers with the lowest priority number get
 * every article first, servers with the same priority share the load, and an article a server
 * does not have moves on to the next server that has not tried it yet.
 */
internal class SegmentRouter(servers: List<ServerConfig>) {
  val lanes = servers.map { ServerLane(it) }
  val tiers = lanes.groupBy { it.config.priority }.toSortedMap().map { (p, l) -> Tier(p, l) }
  private val stalled = ArrayList<SegmentTask>()

  init {
    for (t in tiers) for (l in t.lanes) l.tier = t
  }

  val hasAliveServer: Boolean get() = lanes.any { it.alive }

  /** Queues [task] at the next server that has not tried it yet. */
  @Synchronized
  fun route(task: SegmentTask): RouteResult {
    for (tier in tiers) {
      val alive = tier.lanes.filter { it.alive }
      val untried = alive.filter { it.config.id !in task.tried }
      if (untried.isEmpty()) continue
      if (untried.size == alive.size) tier.shared.trySend(task) else untried.first().own.trySend(task)
      return RouteResult.ROUTED
    }
    if (hasAliveServer) return RouteResult.EXHAUSTED
    stalled += task
    return RouteResult.STALLED
  }

  /** Takes [lane] out of service and re-routes its queued work. Returns tasks no server can serve anymore. */
  @Synchronized
  fun kill(lane: ServerLane): List<SegmentTask> {
    if (!lane.alive) return emptyList()
    lane.alive = false
    val pending = ArrayList<SegmentTask>()
    drain(lane.own, pending)
    if (lane.tier.lanes.none { it.alive }) drain(lane.tier.shared, pending)
    return pending.filter { route(it) == RouteResult.EXHAUSTED }
  }

  val stalledCount: Int @Synchronized get() = stalled.size

  private fun drain(channel: Channel<SegmentTask>, into: MutableList<SegmentTask>) {
    while (true) into += channel.tryReceive().getOrNull() ?: break
  }

  fun close() {
    for (l in lanes) l.own.close()
    for (t in tiers) t.shared.close()
  }
}
