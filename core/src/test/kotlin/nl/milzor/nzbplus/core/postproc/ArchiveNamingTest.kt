package nl.milzor.nzbplus.core.postproc

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.measureTime
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Tests that need no external binaries. */
class ArchiveNamingTest {
  @get:Rule val tmp = TemporaryFolder()

  private fun touch(dir: File, vararg names: String) = names.forEach { File(dir, it).writeText("x") }

  @Test
  fun firstVolumeByName() {
    val dir = tmp.newFolder()
    touch(
      dir, "a.part01.rar", "a.part02.rar", "a.part10.rar", "b.part1.rar", "b.part2.rar", "c.PART001.RAR",
      "d.rar", "d.r00", "d.r01", "d.s00", "e.par2", "e.vol00+01.par2", "f.nfo", "g.zip", "g.z01",
    )
    val extractor = UnrarExtractor("unrar")
    val first = dir.listFiles()!!.filter(extractor::canExtract).map { it.name }.sorted()
    assertEquals(listOf("a.part01.rar", "b.part1.rar", "c.PART001.RAR", "d.rar"), first)
  }

  @Test
  fun volumesInOrder() {
    val dir = tmp.newFolder()
    touch(dir, "a.part10.rar", "a.part2.rar", "a.part1.rar", "ab.part3.rar", "a.par2", "d.r01", "d.rar", "d.s00", "d.r00", "dd.r00")
    assertEquals(
      listOf("a.part1.rar", "a.part2.rar", "a.part10.rar"),
      RarVolumes.volumesOf(File(dir, "a.part1.rar"), dir).map { it.name },
    )
    assertEquals(listOf("d.rar", "d.r00", "d.r01", "d.s00"), RarVolumes.volumesOf(File(dir, "d.rar"), dir).map { it.name })
  }

  @Test
  fun zipExtracts() = runBlocking {
    val zip = File(tmp.root, "files.zip")
    val a = Random(1).nextBytes(300_000)
    ZipOutputStream(zip.outputStream()).use { out ->
      out.putNextEntry(ZipEntry("dir/"))
      out.putNextEntry(ZipEntry("dir/a.bin")); out.write(a)
      out.putNextEntry(ZipEntry("b.txt")); out.write("hallo".toByteArray())
    }
    val extractor = ZipExtractor()
    assertTrue(extractor.canExtract(zip))
    val fractions = mutableListOf<Float>()
    val dest = tmp.newFolder("out")
    val result = extractor.extract(zip, dest, null) { f, _ -> fractions += f }
    assertTrue(result.ok, result.message.toString())
    assertEquals(setOf("a.bin", "b.txt"), result.extractedFiles.map { it.name }.toSet())
    assertContentEquals(a, File(dest, "dir/a.bin").readBytes())
    assertEquals(1f, fractions.last())
  }

  @Test
  fun zipSlipIsRejected() = runBlocking {
    val zip = File(tmp.root, "evil.zip")
    ZipOutputStream(zip.outputStream()).use { out ->
      out.putNextEntry(ZipEntry("ok.txt")); out.write(1)
      out.putNextEntry(ZipEntry("../../evil.txt")); out.write(1)
    }
    val dest = File(tmp.root, "a/b/out")
    val result = ZipExtractor().extract(zip, dest, null) { _, _ -> }
    assertFalse(result.ok)
    assertFalse(File(tmp.root, "a/evil.txt").exists())
    assertFalse(File(dest, "ok.txt").exists(), "nothing is written when one entry is unsafe")
  }

  @Test
  fun processRunnerSplitsProgressOutput() = runBlocking {
    val lines = mutableListOf<String>()
    val code = ProcessRunner().run(listOf("/bin/sh", "-c", "printf 'a\\rb\\bc\\nd'; exit 3"), tmp.root) { lines += it }
    assertEquals(3, code)
    assertEquals(listOf("a", "b", "c", "d"), lines)
  }

  @Test
  fun processRunnerKillsProcessOnCancel() = runBlocking {
    val elapsed = measureTime {
      try {
        withTimeout(300.milliseconds) {
          ProcessRunner().run(listOf("/bin/sh", "-c", "exec sleep 10"), tmp.root) {}
        }
      } catch (_: TimeoutCancellationException) {
      }
    }
    assertTrue(elapsed.inWholeMilliseconds < 4000, "process should be destroyed on cancel, took $elapsed")
  }
}
