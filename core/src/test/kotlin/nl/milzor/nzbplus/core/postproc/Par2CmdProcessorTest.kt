package nl.milzor.nzbplus.core.postproc

import java.io.File
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class Par2CmdProcessorTest {
  @get:Rule val tmp = TemporaryFolder()

  private lateinit var par2: String
  private lateinit var rar: String
  private lateinit var unrar: String
  private lateinit var job: File
  private lateinit var data: ByteArray
  private val volumes = mutableMapOf<String, ByteArray>()

  @Before
  fun setUp() {
    val (par2, rar, unrar) = NativeTools.require("par2", "rar", "unrar")
    this.par2 = par2
    this.rar = rar
    this.unrar = unrar
    val src = tmp.newFolder("src")
    job = tmp.newFolder("job")
    data = NativeTools.randomFile(File(src, "movie.mkv"), 3_500_000, seed = 1)
    NativeTools.exec(src, rar, "a", "-ma5", "-m0", "-v1m", "-idq", File(job, "test.rar").path, "movie.mkv")
    val rars = job.list()!!.filter { it.endsWith(".rar") }.sorted()
    NativeTools.exec(job, par2, "c", "-q", "-q", "-r20", "test.par2", *rars.toTypedArray())
    rars.forEach { volumes[it] = File(job, it).readBytes() }
  }

  private fun recorder() = mutableListOf<Float>().let { list ->
    list to nl.milzor.nzbplus.core.api.ProgressListener { f, _ -> list += f }
  }

  @Test
  fun intactSetIsOk() = runBlocking {
    val (fractions, listener) = recorder()
    val result = Par2CmdProcessor(par2).verifyAndRepair(job, File(job, "test.par2"), listener)
    assertTrue(result.ok, result.message.toString())
    assertFalse(result.repaired)
    assertTrue(result.damagedFiles.isEmpty() && result.missingFiles.isEmpty())
    assertEquals(1f, fractions.last())
    assertEquals(fractions.sorted(), fractions, "progress must not go backwards")
  }

  @Test
  fun repairsDamagedAndFindsRenamedFiles() = runBlocking {
    NativeTools.corrupt(File(job, "test.part2.rar"), 5_000)
    File(job, "test.part3.rar").renameTo(File(job, "a9f3c0d1e2b4.bin"))
    val (fractions, listener) = recorder()

    val result = Par2CmdProcessor(par2).verifyAndRepair(job, File(job, "test.par2"), listener)

    assertTrue(result.ok, result.message.toString())
    assertTrue(result.repaired)
    assertEquals(listOf("test.part2.rar"), result.damagedFiles)
    assertEquals(emptyList(), result.missingFiles)
    volumes.forEach { (name, bytes) -> assertContentEquals(bytes, File(job, name).readBytes(), name) }
    assertFalse(File(job, "test.part2.rar.1").exists(), "par2 backup should be removed")
    assertTrue(fractions.any { it in 0.5f..0.95f }, "repair progress expected: $fractions")
    assertEquals(1f, fractions.last())

    // And the repaired set extracts.
    val out = tmp.newFolder("out")
    val extract = UnrarExtractor(unrar).extract(File(job, "test.part1.rar"), out, null) { _, _ -> }
    assertTrue(extract.ok, extract.message.toString())
    assertContentEquals(data, File(out, "movie.mkv").readBytes())
  }

  @Test
  fun restoresMissingVolumeFromRecoveryBlocks() = runBlocking {
    File(job, "test.part4.rar").delete()
    val result = Par2CmdProcessor(par2).verifyAndRepair(job, File(job, "test.par2")) { _, _ -> }
    assertTrue(result.ok, result.message.toString())
    assertTrue(result.repaired)
    assertEquals(listOf("test.part4.rar"), result.missingFiles)
    assertContentEquals(volumes["test.part4.rar"], File(job, "test.part4.rar").readBytes())
  }

  @Test
  fun reportsHowManyBlocksAreMissing() = runBlocking {
    job.listFiles()!!.filter { it.name.contains(".vol") && !it.name.startsWith("test.vol000+") }.forEach { it.delete() }
    File(job, "test.part3.rar").delete()

    val result = Par2CmdProcessor(par2).verifyAndRepair(job, File(job, "test.par2")) { _, _ -> }

    assertFalse(result.ok)
    assertFalse(result.repaired)
    assertEquals(listOf("test.part3.rar"), result.missingFiles)
    val needed = Par2CmdProcessor.neededBlocks(result)
    assertTrue(needed != null && needed > 0, result.message.toString())
  }

  @Test
  fun loadsObfuscatedRecoveryVolumes() = runBlocking {
    job.listFiles()!!.filter { it.name.startsWith("test.vol") }.forEachIndexed { i, f ->
      f.renameTo(File(job, "x${i}q7z.par2"))
    }
    File(job, "test.part4.rar").delete()
    val result = Par2CmdProcessor(par2).verifyAndRepair(job, File(job, "test.par2")) { _, _ -> }
    assertTrue(result.ok, result.message.toString())
    assertContentEquals(volumes["test.part4.rar"], File(job, "test.part4.rar").readBytes())
  }

  @Test
  fun missingBinaryGivesFailedResult() = runBlocking {
    val result = Par2CmdProcessor("/nonexistent/par2").verifyAndRepair(job, File(job, "test.par2")) { _, _ -> }
    assertFalse(result.ok)
  }
}
