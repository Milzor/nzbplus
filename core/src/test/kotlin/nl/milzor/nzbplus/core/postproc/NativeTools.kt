package nl.milzor.nzbplus.core.postproc

import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import org.junit.Assume.assumeTrue

/**
 * Locates host builds of par2, unrar and rar for the integration tests. `tools/native/build.sh host`
 * puts them in ~/.cache/nzbplus-native/host/bin; NZBPLUS_NATIVE_BIN overrides that, and PATH is
 * the fallback. Tests that need a missing tool are skipped (CI has none of them).
 */
object NativeTools {
  private val binDir = File(
    System.getenv("NZBPLUS_NATIVE_BIN") ?: "${System.getProperty("user.home")}/.cache/nzbplus-native/host/bin",
  )

  fun find(name: String): String? {
    File(binDir, name).takeIf { it.canExecute() }?.let { return it.absolutePath }
    return System.getenv("PATH").orEmpty().split(File.pathSeparator)
      .map { File(it, name) }
      .firstOrNull { it.isFile && it.canExecute() }
      ?.absolutePath
  }

  fun require(vararg names: String): List<String> = names.map { name ->
    val path = find(name)
    assumeTrue("$name not found; run tools/native/build.sh host", path != null)
    path!!
  }

  /** Runs a fixture command and fails the test when it does not succeed. */
  fun exec(dir: File, vararg command: String) {
    val p = ProcessBuilder(*command).directory(dir).redirectErrorStream(true).start()
    p.outputStream.close()
    val out = p.inputStream.bufferedReader().readText()
    check(p.waitFor(120, TimeUnit.SECONDS)) { "timeout: ${command.joinToString(" ")}" }
    check(p.exitValue() == 0) { "${command.joinToString(" ")} failed (${p.exitValue()}):\n$out" }
  }

  fun randomFile(file: File, size: Int, seed: Int): ByteArray {
    val data = Random(seed).nextBytes(size)
    file.parentFile.mkdirs()
    file.writeBytes(data)
    return data
  }

  fun corrupt(file: File, offset: Long, length: Int = 64) {
    java.io.RandomAccessFile(file, "rw").use { raf ->
      raf.seek(offset)
      raf.write(ByteArray(length) { 0x55 })
    }
  }
}
