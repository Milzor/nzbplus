package nl.milzor.nzbplus.core.yenc

import kotlin.random.Random
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import nl.milzor.nzbplus.core.api.YencException
import org.junit.Test

class FastYencDecoderTest {
  private val decoder = FastYencDecoder()

  @Test
  fun `single part round trip with every byte value`() {
    val data = ByteArray(256 * 40) { (it % 256).toByte() }
    val part = decoder.decode(YencTestEncoder.encodeSingle(data, "all bytes.bin"))
    assertContentEquals(data, part.data)
    assertTrue(part.crcValid)
    assertEquals("all bytes.bin", part.filename)
    assertEquals(1, part.part)
    assertEquals(1, part.totalParts)
    assertEquals(data.size.toLong(), part.fileSize)
    assertEquals(0L, part.begin)
    assertEquals(data.size.toLong(), part.end)
  }

  @Test
  fun `name keeps spaces and utf8`() {
    val data = Random(1).nextBytes(1000)
    val part = decoder.decode(YencTestEncoder.encodeSingle(data, "Mijn film (2024) – deel 1.mkv"))
    assertEquals("Mijn film (2024) – deel 1.mkv", part.filename)
  }

  @Test
  fun `lf only line endings`() {
    val data = Random(2).nextBytes(5000)
    val part = decoder.decode(YencTestEncoder.encodeSingle(data, "lf.bin", newline = "\n"))
    assertContentEquals(data, part.data)
    assertTrue(part.crcValid)
  }

  @Test
  fun `multi part assembly`() {
    val file = Random(3).nextBytes(250_000)
    val encoded = YencTestEncoder.encodeParts(file, "big file.rar", 100_000)
    assertEquals(3, encoded.size)
    val assembled = ByteArray(file.size)
    encoded.forEachIndexed { i, raw ->
      val p = decoder.decode(raw)
      assertTrue(p.crcValid, "part ${i + 1}")
      assertEquals(i + 1, p.part)
      assertEquals(3, p.totalParts)
      assertEquals(file.size.toLong(), p.fileSize)
      assertEquals(i * 100_000L, p.begin)
      assertEquals(minOf(file.size.toLong(), (i + 1) * 100_000L), p.end)
      assertEquals((p.end - p.begin).toInt(), p.data.size)
      System.arraycopy(p.data, 0, assembled, p.begin.toInt(), p.data.size)
    }
    assertContentEquals(file, assembled)
  }

  @Test
  fun `wrong pcrc32 is reported`() {
    val file = Random(4).nextBytes(10_000)
    val raw = YencTestEncoder.encodePart(file, "x.bin", 1, 2, 0, 5000, pcrcOverride = 0x12345678)
    val part = decoder.decode(raw)
    assertFalse(part.crcValid)
    assertEquals(5000, part.data.size)
  }

  @Test
  fun `corrupted data is reported`() {
    val data = Random(5).nextBytes(10_000)
    val raw = YencTestEncoder.encodeSingle(data, "c.bin")
    // Flip a data byte in the middle of the body (skip the header line).
    val idx = raw.indexOfFirst { it == '\n'.code.toByte() } + 500
    raw[idx] = if (raw[idx] == 'A'.code.toByte()) 'B'.code.toByte() else 'A'.code.toByte()
    assertFalse(decoder.decode(raw).crcValid)
  }

  @Test
  fun `missing yend means not valid`() {
    val data = Random(6).nextBytes(3000)
    val raw = YencTestEncoder.encodeSingle(data, "t.bin")
    val text = String(raw, Charsets.ISO_8859_1)
    val truncated = text.substring(0, text.indexOf("=yend")).toByteArray(Charsets.ISO_8859_1)
    val part = decoder.decode(truncated)
    assertFalse(part.crcValid)
    assertContentEquals(data, part.data)
  }

  @Test
  fun `no ybegin throws`() {
    assertFailsWith<YencException> { decoder.decode("hello world\r\n".toByteArray()) }
  }

  @Test
  fun `leading lines before ybegin are ignored`() {
    val data = Random(7).nextBytes(2000)
    val raw = "some preamble\r\n".toByteArray() + YencTestEncoder.encodeSingle(data, "p.bin")
    val part = decoder.decode(raw)
    assertContentEquals(data, part.data)
    assertTrue(part.crcValid)
  }

  @Test
  fun `decodes 750 KB in well under 10 ms`() {
    val file = Random(8).nextBytes(768_000)
    val raw = YencTestEncoder.encodePart(file, "speed.bin", 1, 1, 0, file.size)
    repeat(300) { decoder.decode(raw) }
    val rounds = 300
    val start = System.nanoTime()
    var check = 0L
    repeat(rounds) { check += decoder.decode(raw).data.size }
    val elapsed = System.nanoTime() - start
    assertEquals(rounds.toLong() * file.size, check)
    val avgMs = elapsed / 1e6 / rounds
    val mbPerSec = file.size.toDouble() * rounds / (elapsed / 1e9) / (1024 * 1024)
    println("yEnc decode: %.3f ms per %d KB article, %.0f MB/s".format(avgMs, file.size / 1024, mbPerSec))
    assertTrue(avgMs < 10.0, "average $avgMs ms")
  }
}
