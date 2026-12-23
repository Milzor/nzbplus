package nl.milzor.nzbplus.core.postproc

import nl.milzor.nzbplus.core.api.UserMessage
import nl.milzor.nzbplus.core.api.MessageKey
import java.io.File
import nl.milzor.nzbplus.core.api.Par2Processor
import nl.milzor.nzbplus.core.api.Par2Result
import nl.milzor.nzbplus.core.api.ProgressListener

/**
 * [Par2Processor] that runs the par2 executable (par2cmdline-turbo on Android), like SABnzbd does.
 *
 * Runs `par2 r -- <main.par2> <every other file in the dir>`. Repair implies verify, so a single
 * run covers both. Passing all files as extra arguments lets par2 find renamed or obfuscated data
 * files and recovery volumes whose names don't match the set; par2 renames them back on repair.
 *
 * When there are not enough recovery blocks the result is `ok = false` with the number of missing
 * blocks in [Par2Result.neededBlocks]; use it to decide how many more volumes to fetch.
 */
class Par2CmdProcessor(
  private val par2Binary: String,
  private val extraArgs: List<String> = emptyList(),
  private val runner: ProcessRunner = ProcessRunner(),
) : Par2Processor {

  override suspend fun verifyAndRepair(dir: File, mainPar2: File, progress: ProgressListener): Par2Result {
    val before = dir.list()?.toSet().orEmpty()
    val main = if (mainPar2.absoluteFile.parentFile == dir.absoluteFile) mainPar2.name else mainPar2.absolutePath
    val extraFiles = before
      .filter { it != mainPar2.name && !it.startsWith(".") && File(dir, it).isFile }
      .sorted()
    val command = buildList {
      add(par2Binary)
      add("r")
      addAll(extraArgs)
      add("--")
      add(main)
      addAll(extraFiles)
    }

    val parser = Par2OutputParser(progress)
    val exitCode = try {
      runner.run(command, dir, parser::onLine)
    } catch (e: java.io.IOException) {
      return Par2Result(ok = false, repaired = false, message = UserMessage.of(MessageKey.PAR2_START_FAILED, e.message.orEmpty()))
    }
    val result = parser.result(exitCode)
    if (result.ok) {
      progress.onProgress(1f, UserMessage.of(MessageKey.DONE))
      if (result.repaired) deleteBackups(dir, before)
    }
    return result
  }

  /** par2 keeps the damaged originals as `name.1`, `name.2`, ...; they are useless once repaired. */
  private fun deleteBackups(dir: File, before: Set<String>) {
    val backup = Regex("""^(.+)\.\d+$""")
    dir.listFiles()?.forEach { f ->
      val m = backup.matchEntire(f.name) ?: return@forEach
      if (f.name !in before && f.isFile && File(dir, m.groupValues[1]).exists()) f.delete()
    }
  }

  companion object {
    /** The number of extra recovery blocks a failed [Par2Result] asks for, or null. */
    fun neededBlocks(result: Par2Result): Int? = result.neededBlocks
  }
}

/** Turns par2cmdline(-turbo) output into progress callbacks and a [Par2Result]. */
internal class Par2OutputParser(private val progress: ProgressListener) {
  private enum class Phase(val start: Float, val end: Float, val label: MessageKey) {
    LOADING(0f, 0.05f, MessageKey.PAR2_LOADING),
    VERIFYING(0.05f, 0.5f, MessageKey.PAR2_VERIFYING),
    REPAIRING(0.5f, 0.95f, MessageKey.PAR2_REPAIRING),
    VERIFYING_REPAIRED(0.95f, 1f, MessageKey.PAR2_VERIFYING_REPAIR),
  }

  private var phase = Phase.LOADING
  private var lastFraction = 0f
  private var currentFile = ""
  private val damaged = linkedSetOf<String>()
  private val missing = linkedSetOf<String>()
  private val renamed = linkedSetOf<String>()
  private var repairComplete = false
  private var repairNotPossible = false
  private var neededBlocks: Int? = null
  private val lastLines = ArrayDeque<String>()

  fun onLine(raw: String) {
    val line = raw.trim()
    if (line.isEmpty()) return
    PERCENT.matchEntire(line)?.let { m ->
      val value = m.groupValues[2].toFloat() / 100f
      when (m.groupValues[1]) {
        // Solving the matrix comes before writing the repaired data; give it the first tenth.
        "Solving" -> if (phase == Phase.REPAIRING) report(value * 0.1f)
        "Repairing" -> if (phase == Phase.REPAIRING) report(0.1f + value * 0.9f)
        "Constructing" -> Unit
        else -> report(value)
      }
      return
    }
    if (lastLines.size == 20) lastLines.removeFirst()
    lastLines.addLast(line)

    when {
      line.startsWith("Verifying source files") -> enter(Phase.VERIFYING)
      line.startsWith("Verifying repaired files") -> enter(Phase.VERIFYING_REPAIRED)
      line.startsWith("Computing Reed Solomon matrix") -> enter(Phase.REPAIRING)
      line.startsWith("Repair complete") -> repairComplete = true
      line.startsWith("Repair is not possible") -> repairNotPossible = true
    }
    QUOTED_FILE.find(line)?.let { currentFile = it.groupValues[1] }
    if (phase == Phase.VERIFYING) {
      TARGET.matchEntire(line)?.let { m ->
        when {
          m.groupValues[2].startsWith("damaged") -> damaged += m.groupValues[1]
          m.groupValues[2].startsWith("missing") -> missing += m.groupValues[1]
        }
      }
      MATCH.find(line)?.let { renamed += it.groupValues[1] }
    }
    NEED.find(line)?.let { neededBlocks = it.groupValues[1].toInt() }
  }

  private fun enter(next: Phase) {
    phase = next
    report(0f)
  }

  private fun report(phaseFraction: Float) {
    val f = phase.start + (phase.end - phase.start) * phaseFraction.coerceIn(0f, 1f)
    if (f < lastFraction) return
    lastFraction = f
    val label = UserMessage.of(phase.label)
    progress.onProgress(f, if (currentFile.isEmpty()) label else UserMessage.of(MessageKey.DETAIL, label, currentFile))
  }

  fun result(exitCode: Int): Par2Result {
    val missingFiles = (missing - renamed).toList()
    val damagedFiles = damaged.toList()
    return when {
      exitCode == 0 && !repairComplete ->
        Par2Result(ok = true, repaired = false, message = UserMessage.of(MessageKey.ALL_FILES_OK))
      exitCode == 0 -> Par2Result(
        ok = true,
        repaired = true,
        message = if (damagedFiles.isEmpty() && missingFiles.isEmpty() && renamed.isEmpty()) {
          UserMessage.of(MessageKey.REPAIRED)
        } else {
          UserMessage.of(MessageKey.REPAIRED_DETAILS, damagedFiles.size, missingFiles.size, renamed.size)
        },
        damagedFiles = damagedFiles,
        missingFiles = missingFiles,
      )
      repairNotPossible || neededBlocks != null -> Par2Result(
        ok = false,
        repaired = false,
        message = neededBlocks?.let { UserMessage.of(MessageKey.REPAIR_NOT_POSSIBLE_BLOCKS, it) }
          ?: UserMessage.of(MessageKey.REPAIR_NOT_POSSIBLE),
        damagedFiles = damagedFiles,
        missingFiles = missingFiles,
        neededBlocks = neededBlocks,
      )
      else -> Par2Result(
        ok = false,
        repaired = false,
        message = UserMessage.of(
          MessageKey.PAR2_FAILED,
          EXIT_CODES[exitCode]?.let { UserMessage.of(MessageKey.EXIT_CODE_DETAIL, exitCode, UserMessage.of(it)) }
            ?: UserMessage.of(MessageKey.EXIT_CODE, exitCode),
          lastLines.lastOrNull()?.let(UserMessage::text) ?: UserMessage.of(MessageKey.NO_OUTPUT),
        ),
        damagedFiles = damagedFiles,
        missingFiles = missingFiles,
      )
    }
  }

  companion object {
    private val PERCENT = Regex("""^(Loading|Scanning|Repairing|Verifying|Constructing|Solving|Processing): (\d+(?:\.\d+)?)%$""")
    private val QUOTED_FILE = Regex("""^(?:Opening:|Loading) "(.+?)"""")
    private val TARGET = Regex("""^Target: "(.+)" - (.+)$""")
    private val MATCH = Regex("""^File: ".+" - is a match for "(.+)"""")
    private val NEED = Regex("""You need (\d+) more recovery blocks""")
    private val EXIT_CODES = mapOf(
      1 to MessageKey.PAR2_EXIT_REPAIR_POSSIBLE,
      2 to MessageKey.PAR2_EXIT_REPAIR_NOT_POSSIBLE,
      3 to MessageKey.EXIT_INVALID_COMMAND,
      4 to MessageKey.PAR2_EXIT_INSUFFICIENT_DATA,
      5 to MessageKey.PAR2_EXIT_REPAIR_FAILED,
      6 to MessageKey.PAR2_EXIT_IO_ERROR,
      7 to MessageKey.PAR2_EXIT_INTERNAL_ERROR,
      8 to MessageKey.EXIT_OUT_OF_MEMORY,
    )
  }
}
