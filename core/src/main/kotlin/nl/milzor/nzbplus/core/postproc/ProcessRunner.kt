package nl.milzor.nzbplus.core.postproc

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

/**
 * Runs an external program (par2, unrar) and streams its combined stdout/stderr line by line.
 *
 * Output is split on `\n`, `\r` and backspace, because both programs redraw their progress
 * percentages in place. Stdin is closed right away so a program can never block on a prompt.
 * When the calling coroutine is cancelled the process is destroyed.
 */
class ProcessRunner(private val environment: Map<String, String> = emptyMap()) {

  suspend fun run(command: List<String>, workDir: File, onLine: (String) -> Unit): Int =
    withContext(Dispatchers.IO) {
      val process = ProcessBuilder(command)
        .directory(workDir)
        .redirectErrorStream(true)
        .also { it.environment().putAll(environment) }
        .start()
      try {
        process.outputStream.close()
        // The reader is a child job so cancellation reaches us while it is blocked in read();
        // destroying the process in finally ends that read.
        val reader = launch { readLines(process, onLine) }
        reader.join()
        runInterruptible { process.waitFor() }
      } finally {
        if (process.isAlive) {
          process.destroy()
          if (!process.waitFor(2, TimeUnit.SECONDS)) process.destroyForcibly()
        }
      }
    }

  private fun readLines(process: Process, onLine: (String) -> Unit) {
    val line = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    fun flush() {
      if (line.size() > 0) {
        onLine(line.toString(Charsets.UTF_8))
        line.reset()
      }
    }
    try {
      process.inputStream.use { input ->
        while (true) {
          val n = input.read(buffer)
          if (n < 0) break
          for (i in 0 until n) {
            when (val b = buffer[i]) {
              '\n'.code.toByte(), '\r'.code.toByte(), '\b'.code.toByte() -> flush()
              else -> line.write(b.toInt())
            }
          }
        }
      }
    } catch (_: IOException) {
      // Stream closed because the process was destroyed.
    }
    flush()
  }
}
