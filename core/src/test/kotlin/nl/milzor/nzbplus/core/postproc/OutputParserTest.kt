package nl.milzor.nzbplus.core.postproc

import nl.milzor.nzbplus.core.api.UserMessage
import nl.milzor.nzbplus.core.api.MessageKey
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import nl.milzor.nzbplus.core.api.ProgressListener
import org.junit.Test

/** Parses recorded par2cmdline-turbo / unrar output; runs without the binaries (CI). */
class OutputParserTest {
  private val progress = mutableListOf<Pair<Float, UserMessage?>>()
  private val listener = ProgressListener { f, d -> progress += f to d }

  private fun feed(onLine: (String) -> Unit, text: String) =
    text.split('\n', '\r', '\b').forEach(onLine)

  @Test
  fun par2RepairOutput() {
    val parser = Par2OutputParser(listener)
    feed(
      parser::onLine,
      """
      Loading "test.par2".
      Loading: 0.3%${"\r"}Loading: 100.0%
      Loaded 10 new packets
      There are 4 recoverable files and 0 other files.
      Verifying source files:
      Opening: "test.part2.rar"
      Scanning: 0.1%${"\r"}Opening: "test.part1.rar"
      Target: "test.part2.rar" - damaged. Found 597 of 598 data blocks.
      Target: "test.part3.rar" - missing.
      Target: "test.part4.rar" - missing.
      Scanning: 100.0%${"\r"}Target: "test.part1.rar" - found.
      Scanning extra files:
      Opening: "a8f7d6e5c4.bin"
      Scanning: 0.2%${"\r"}Scanning: 100.0%${"\r"}File: "a8f7d6e5c4.bin" - is a match for "test.part3.rar".
      Repair is required.
      You have 1793 out of 2000 data blocks available.
      You have 400 recovery blocks available.
      Repair is possible.
      Computing Reed Solomon matrix.
      Constructing: 0.0%${"\r"}Constructing: done.
      Solving: 2.9%${"\r"}Solving: done.
      Repairing: 0.1%${"\r"}Repairing: 50.0%${"\r"}Repairing: 100.0%${"\r"}Writing recovered data
      Verifying repaired files:
      Target: "test.part4.rar" - found.
      Repair complete.
      """.trimIndent(),
    )
    val result = parser.result(0)
    assertTrue(result.ok)
    assertTrue(result.repaired)
    assertEquals(listOf("test.part2.rar"), result.damagedFiles)
    assertEquals(listOf("test.part4.rar"), result.missingFiles)
    val fractions = progress.map { it.first }
    assertEquals(fractions.sorted(), fractions)
    assertTrue(progress.any { it.second.toString().contains("PAR2_REPAIRING") })
    assertEquals(0.95f, fractions.filter { it <= 0.95f }.max(), 0.001f)
  }

  @Test
  fun par2NeedsMoreBlocks() {
    val parser = Par2OutputParser(listener)
    feed(
      parser::onLine,
      """
      Verifying source files:
      Target: "test.part3.rar" - missing.
      Repair is required.
      1 file(s) are missing.
      You have 1 recovery blocks available.
      Repair is not possible.
      You need 597 more recovery blocks to be able to repair.
      """.trimIndent(),
    )
    val result = parser.result(2)
    assertFalse(result.ok)
    assertEquals(listOf("test.part3.rar"), result.missingFiles)
    assertEquals(597, Par2CmdProcessor.neededBlocks(result))
  }

  @Test
  fun par2AllCorrect() {
    val parser = Par2OutputParser(listener)
    feed(parser::onLine, "Verifying source files:\nTarget: \"a.rar\" - found.\nAll files are correct, repair is not required.")
    val result = parser.result(0)
    assertTrue(result.ok)
    assertFalse(result.repaired)
  }

  @Test
  fun par2UnknownFailure() {
    val parser = Par2OutputParser(listener)
    feed(parser::onLine, "Main packet not found.")
    val result = parser.result(4)
    assertFalse(result.ok)
    assertTrue(result.message.toString().contains("Main packet not found"), result.message.toString())
  }

  private val dest = File("/data/job/_unpack")

  @Test
  fun unrarSuccess() {
    val parser = UnrarOutputParser(dest, listener)
    feed(
      parser::onLine,
      "\nExtracting from /j/test.part1.rar\n\nExtracting  /data/job/_unpack/movie.mkv            \b\b\b\b 29%\n" +
        "\nExtracting from /j/test.part2.rar\n\n...         movie.mkv      \b\b\b\b 99%\b\b\b\b\b  OK \nAll OK\n",
    )
    assertEquals(listOf(File(dest, "movie.mkv")), parser.extracted)
    assertEquals(listOf(0.29f, 0.99f), progress.map { it.first })
    assertTrue(parser.result(0, parser.extracted).ok)
  }

  @Test
  fun unrarWrongPassword() {
    val parser = UnrarOutputParser(dest, listener)
    feed(parser::onLine, "Extracting from p.part1.rar\nIncorrect password for movie.mkv\n")
    val result = parser.result(11, emptyList())
    assertFalse(result.ok)
    assertTrue(result.wrongPassword)
  }

  @Test
  fun unrarChecksumAndMissingVolume() {
    val crc = UnrarOutputParser(dest, listener)
    feed(crc::onLine, "movie.mkv : packed data checksum error in volume c/test.part2.rar\nmovie.mkv - checksum error\n")
    crc.result(3, emptyList()).let {
      assertFalse(it.ok)
      assertFalse(it.wrongPassword)
      assertEquals(MessageKey.CRC_ERROR, it.message?.key, it.message.toString())
    }
    val missing = UnrarOutputParser(dest, listener)
    feed(missing::onLine, "Cannot find volume /j/test.part3.rar     \nmovie.mkv - checksum error\nTotal errors: 2\n")
    missing.result(6, emptyList()).let {
      assertFalse(it.ok)
      assertEquals(UserMessage.of(MessageKey.VOLUME_MISSING, "test.part3.rar"), it.message)
    }
  }
}
