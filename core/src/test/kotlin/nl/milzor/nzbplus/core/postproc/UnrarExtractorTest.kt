package nl.milzor.nzbplus.core.postproc

import java.io.File
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import nl.milzor.nzbplus.core.api.ProgressListener
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UnrarExtractorTest {
  @get:Rule val tmp = TemporaryFolder()

  private lateinit var rar: String
  private lateinit var extractor: UnrarExtractor
  private lateinit var src: File
  private lateinit var movie: ByteArray
  private lateinit var nfo: ByteArray

  @Before
  fun setUp() {
    val (rar, unrar) = NativeTools.require("rar", "unrar")
    this.rar = rar
    extractor = UnrarExtractor(unrar)
    src = tmp.newFolder("src")
    movie = NativeTools.randomFile(File(src, "movie.mkv"), 3_200_000, seed = 2)
    nfo = NativeTools.randomFile(File(src, "sub/info.nfo"), 2_000, seed = 3)
  }

  /** Creates an archive set in a fresh dir from movie.mkv and sub/info.nfo. */
  private fun archive(name: String, vararg options: String, rar: String = this.rar): File {
    val dir = tmp.newFolder()
    NativeTools.exec(src, rar, "a", "-idq", "-m0", *options, File(dir, name).path, "movie.mkv", "sub/info.nfo")
    return dir
  }

  private suspend fun extract(first: File, password: String? = null, progress: ProgressListener = ProgressListener { _, _ -> }) =
    extractor.extract(first, tmp.newFolder(), password, progress)

  private fun assertContents(files: List<File>) {
    val movieOut = files.single { it.name == "movie.mkv" }
    val nfoOut = files.single { it.name == "info.nfo" }
    assertContentEquals(movie, movieOut.readBytes())
    assertContentEquals(nfo, nfoOut.readBytes())
    assertEquals("sub", nfoOut.parentFile.name)
  }

  @Test
  fun extractsNewStyleVolumes() = runBlocking {
    val dir = archive("set.rar", "-ma5", "-v1m")
    val first = File(dir, "set.part1.rar")
    assertTrue(extractor.canExtract(first))
    assertFalse(extractor.canExtract(File(dir, "set.part2.rar")))
    assertEquals(listOf("set.part1.rar", "set.part2.rar", "set.part3.rar", "set.part4.rar"), extractor.volumesOf(first, dir).map { it.name })

    val fractions = mutableListOf<Float>()
    val result = extract(first) { f, _ -> fractions += f }
    assertTrue(result.ok, result.message.toString())
    assertFalse(result.wrongPassword)
    assertContents(result.extractedFiles)
    assertEquals(2, result.extractedFiles.size)
    assertTrue(fractions.size > 2, "progress expected: $fractions")
    assertEquals(1f, fractions.last())
  }

  @Test
  fun extractsOldStyleRar4Volumes() = runBlocking {
    // RAR 7 cannot create RAR4 archives any more; build.sh host provides rar 6.24 as rar6.
    val (rar6) = NativeTools.require("rar6")
    val dir = archive("old.rar", "-ma4", "-vn", "-v1m", rar = rar6)
    val names = dir.list()!!.sorted()
    assertTrue("old.r00" in names && "old.rar" in names, names.toString())
    val first = File(dir, "old.rar")
    assertTrue(extractor.canExtract(first))
    assertFalse(extractor.canExtract(File(dir, "old.r00")))
    assertEquals(names.filter { it != "old.rar" }.sorted(), extractor.volumesOf(first, dir).drop(1).map { it.name })

    val result = extract(first)
    assertTrue(result.ok, result.message.toString())
    assertContents(result.extractedFiles)
  }

  @Test
  fun extractsRenamedOldStyleRar5Volumes() = runBlocking {
    val dir = archive("set.rar", "-ma5", "-v1m")
    listOf("set.rar", "set.r00", "set.r01", "set.r02").forEachIndexed { i, name ->
      File(dir, "set.part${i + 1}.rar").renameTo(File(dir, name))
    }
    assertEquals(4, extractor.volumesOf(File(dir, "set.rar"), dir).size)
    val result = extract(File(dir, "set.rar"))
    assertTrue(result.ok, result.message.toString())
    assertContents(result.extractedFiles)
  }

  @Test
  fun recognisesObfuscatedVolumesByHeader() {
    val rar6 = NativeTools.find("rar6")
    for (format in listOfNotNull("-ma5", rar6?.let { "-ma4" })) {
      val dir = archive("set.rar", format, "-v1m", rar = if (format == "-ma4") rar6!! else rar)
      File(dir, "set.part1.rar").renameTo(File(dir, "f00d"))
      File(dir, "set.part2.rar").renameTo(File(dir, "beef"))
      File(dir, "set.part3.rar").renameTo(File(dir, "cafe.rar"))
      assertTrue(extractor.canExtract(File(dir, "f00d")), format)
      assertFalse(extractor.canExtract(File(dir, "beef")), format)
      assertFalse(extractor.canExtract(File(dir, "cafe.rar")), format)
    }
    val single = archive("single.rar", "-ma5")
    File(single, "single.rar").renameTo(File(single, "abc123"))
    assertTrue(extractor.canExtract(File(single, "abc123")))
  }

  @Test
  fun passwordProtectedArchive() = runBlocking {
    val dir = archive("pw.rar", "-ma5", "-v1m", "-psecret")
    val first = File(dir, "pw.part1.rar")

    val none = extract(first, null)
    assertFalse(none.ok)
    assertTrue(none.wrongPassword, none.message.toString())

    val wrong = extract(first, "nope")
    assertFalse(wrong.ok)
    assertTrue(wrong.wrongPassword, wrong.message.toString())

    val right = extract(first, "secret")
    assertTrue(right.ok, right.message.toString())
    assertContents(right.extractedFiles)
  }

  @Test
  fun encryptedHeaders() = runBlocking {
    val dir = archive("hp.rar", "-ma5", "-hpsecret")
    val first = File(dir, "hp.rar")
    assertTrue(extractor.canExtract(first))

    val wrong = extract(first, "nope")
    assertTrue(wrong.wrongPassword, wrong.message.toString())

    val right = extract(first, "secret")
    assertTrue(right.ok, right.message.toString())
    assertContents(right.extractedFiles)
  }

  @Test
  fun crcErrorFails() = runBlocking {
    val dir = archive("set.rar", "-ma5", "-v1m")
    NativeTools.corrupt(File(dir, "set.part2.rar"), 10_000)
    val result = extract(File(dir, "set.part1.rar"))
    assertFalse(result.ok)
    assertFalse(result.wrongPassword)
    assertTrue(result.message.toString().contains("CRC"), result.message.toString())
  }

  @Test
  fun missingVolumeFails() = runBlocking {
    val dir = archive("set.rar", "-ma5", "-v1m")
    File(dir, "set.part3.rar").delete()
    val result = extract(File(dir, "set.part1.rar"))
    assertFalse(result.ok)
    assertFalse(result.wrongPassword)
    assertTrue(result.message.toString().contains("set.part3.rar"), result.message.toString())
  }
}
