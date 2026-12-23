package nl.milzor.nzbplus.core.postproc

import java.io.File
import java.io.IOException
import nl.milzor.nzbplus.core.api.ArchiveExtractor
import nl.milzor.nzbplus.core.api.ExtractResult
import nl.milzor.nzbplus.core.api.ProgressListener

/**
 * [ArchiveExtractor] for RAR archives using RARLAB's unrar executable.
 *
 * Runs `unrar x -o+ -y -ai -c- -idc -p<password>|-p- <first volume> <destination>/` and reads
 * the overall percentage unrar prints. Stdin is closed and `-p-` is passed without a password, so
 * unrar never waits for input. Exit code 11 or an "incorrect password" message gives
 * `wrongPassword = true`; checksum errors and missing volumes give `ok = false`.
 */
class UnrarExtractor(
  private val unrarBinary: String,
  private val runner: ProcessRunner = ProcessRunner(),
) : ArchiveExtractor {

  override fun canExtract(file: File): Boolean = file.isFile && RarVolumes.isFirstVolume(file)

  override fun volumesOf(firstVolume: File, dir: File): List<File> = RarVolumes.volumesOf(firstVolume, dir)

  override suspend fun extract(
    firstVolume: File,
    destination: File,
    password: String?,
    progress: ProgressListener,
  ): ExtractResult {
    destination.mkdirs()
    val before = listFiles(destination)
    val dest = destination.absoluteFile
    val command = listOf(
      unrarBinary,
      "x",
      "-o+",
      "-y",
      "-ai",
      "-c-",
      "-idc",
      if (password.isNullOrEmpty()) "-p-" else "-p$password",
      firstVolume.absolutePath,
      dest.path + File.separator,
    )

    val parser = UnrarOutputParser(dest, progress)
    val exitCode = try {
      runner.run(command, firstVolume.absoluteFile.parentFile ?: dest, parser::onLine)
    } catch (e: IOException) {
      return ExtractResult(ok = false, message = "unrar kon niet starten: ${e.message}")
    }

    val extracted = (parser.extracted + (listFiles(destination) - before))
      .map { it.absoluteFile }
      .distinct()
      .filter { it.isFile }
    val result = parser.result(exitCode, extracted)
    if (result.ok) progress.onProgress(1f, "Klaar")
    return result
  }

  private fun listFiles(dir: File): Set<File> =
    dir.walkTopDown().filter { it.isFile }.map { it.absoluteFile }.toSet()
}

internal class UnrarOutputParser(private val destination: File, private val progress: ProgressListener) {
  val extracted = mutableListOf<File>()
  private var currentFile = ""
  private var lastFraction = 0f
  private var wrongPassword = false
  private var checksumError = false
  private val missingVolumes = linkedSetOf<String>()
  private val errors = mutableListOf<String>()

  fun onLine(raw: String) {
    val line = raw.trim()
    if (line.isEmpty()) return
    PERCENT.matchEntire(line)?.let { m ->
      val f = m.groupValues[1].toInt().coerceIn(0, 100) / 100f
      if (f >= lastFraction) {
        lastFraction = f
        progress.onProgress(f, "Uitpakken: $currentFile")
      }
      return
    }
    when {
      line == "OK" || line.startsWith("Extracting from ") || line == "All OK" -> Unit
      line.startsWith("Extracting ") -> {
        val path = line.removePrefix("Extracting ").trim()
        val file = File(path).let { if (it.isAbsolute) it else File(destination, path) }
        extracted += file
        currentFile = file.name
      }
      line.startsWith("...") -> Unit
      line.startsWith("Creating ") || line.startsWith("Total errors") -> Unit
      PASSWORD.containsMatchIn(line) -> {
        wrongPassword = true
        errors += line
      }
      CHECKSUM.containsMatchIn(line) -> {
        checksumError = true
        errors += line
      }
      MISSING_VOLUME.find(line) != null -> {
        missingVolumes += MISSING_VOLUME.find(line)!!.groupValues[1].trim()
        errors += line
      }
      else -> errors += line
    }
  }

  fun result(exitCode: Int, files: List<File>): ExtractResult = when {
    wrongPassword || exitCode == 11 ->
      ExtractResult(ok = false, message = "Wachtwoord ontbreekt of is onjuist", wrongPassword = true)
    missingVolumes.isNotEmpty() -> ExtractResult(
      ok = false,
      message = "Volume ontbreekt: ${missingVolumes.joinToString { File(it).name }}",
      extractedFiles = files,
    )
    checksumError || exitCode == 3 ->
      ExtractResult(ok = false, message = "CRC-fout in archief: ${errors.firstOrNull() ?: "checksum error"}", extractedFiles = files)
    exitCode == 0 -> ExtractResult(ok = true, message = "${files.size} bestand(en) uitgepakt", extractedFiles = files)
    // 1 = non fatal warning (e.g. attributes that could not be set); the data is fine.
    exitCode == 1 -> ExtractResult(
      ok = true,
      message = "${files.size} bestand(en) uitgepakt met waarschuwing: ${errors.lastOrNull() ?: ""}".trim(),
      extractedFiles = files,
    )
    else -> ExtractResult(
      ok = false,
      message = "unrar mislukt (code $exitCode${EXIT_CODES[exitCode]?.let { ", $it" } ?: ""})" +
        (errors.lastOrNull()?.let { ": $it" } ?: ""),
      extractedFiles = files,
    )
  }

  companion object {
    private val PERCENT = Regex("""^(\d{1,3})%$""")
    private val PASSWORD = Regex("""incorrect password|password is incorrect|wrong password|enter password""", RegexOption.IGNORE_CASE)
    private val CHECKSUM = Regex("""checksum error|CRC failed""", RegexOption.IGNORE_CASE)
    private val MISSING_VOLUME = Regex("""Cannot find volume (.+)$""", RegexOption.IGNORE_CASE)
    private val EXIT_CODES = mapOf(
      2 to "fatale fout",
      4 to "archief vergrendeld",
      5 to "schrijffout",
      6 to "bestand openen mislukt",
      7 to "ongeldige opdracht",
      8 to "onvoldoende geheugen",
      9 to "bestand aanmaken mislukt",
      10 to "geen bestanden om uit te pakken",
      12 to "leesfout",
    )
  }
}
