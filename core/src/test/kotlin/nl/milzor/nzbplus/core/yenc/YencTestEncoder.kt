package nl.milzor.nzbplus.core.yenc

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32

/** Test-side yEnc encoder (yEnc 1.3) for building decoder and NNTP fixtures. */
object YencTestEncoder {

  fun crc32(data: ByteArray, from: Int = 0, len: Int = data.size): Long =
    CRC32().apply { update(data, from, len) }.value

  /** Encodes a whole file as a single-part post. */
  fun encodeSingle(data: ByteArray, name: String, lineLength: Int = 128, newline: String = "\r\n"): ByteArray {
    val out = ByteArrayOutputStream(data.size + data.size / 20 + 256)
    out.writeAscii("=ybegin line=$lineLength size=${data.size} name=$name$newline")
    encodeData(data, 0, data.size, lineLength, newline, out)
    out.writeAscii("=yend size=${data.size} crc32=${hex(crc32(data))}$newline")
    return out.toByteArray()
  }

  /**
   * Encodes [file] bytes [begin] until [end] (0-based, exclusive) as part [part] of [total].
   * [pcrcOverride] puts a wrong part CRC in the trailer for mismatch tests.
   */
  fun encodePart(
    file: ByteArray,
    name: String,
    part: Int,
    total: Int,
    begin: Int,
    end: Int,
    lineLength: Int = 128,
    pcrcOverride: Long? = null,
  ): ByteArray {
    val out = ByteArrayOutputStream(end - begin + (end - begin) / 20 + 256)
    out.writeAscii("=ybegin part=$part total=$total line=$lineLength size=${file.size} name=$name\r\n")
    out.writeAscii("=ypart begin=${begin + 1} end=$end\r\n")
    encodeData(file, begin, end, lineLength, "\r\n", out)
    val pcrc = pcrcOverride ?: crc32(file, begin, end - begin)
    out.writeAscii("=yend size=${end - begin} part=$part pcrc32=${hex(pcrc)} crc32=${hex(crc32(file))}\r\n")
    return out.toByteArray()
  }

  /** Splits [file] into [partSize] chunks and encodes each one. */
  fun encodeParts(file: ByteArray, name: String, partSize: Int): List<ByteArray> {
    val total = (file.size + partSize - 1) / partSize
    return (0 until total).map { i ->
      val begin = i * partSize
      encodePart(file, name, i + 1, total, begin, minOf(file.size, begin + partSize))
    }
  }

  /**
   * Leading dots are deliberately not escaped, so that NNTP dot-stuffing gets exercised.
   */
  private fun encodeData(data: ByteArray, from: Int, to: Int, lineLength: Int, newline: String, out: ByteArrayOutputStream) {
    var column = 0
    for (i in from until to) {
      val e = (data[i] + 42) and 0xff
      val atStart = column == 0
      val atEnd = column >= lineLength - 1 || i == to - 1
      val escape = e == 0 || e == 10 || e == 13 || e == 61 || ((e == 9 || e == 32) && (atStart || atEnd))
      if (escape) {
        out.write('='.code)
        out.write((e + 64) and 0xff)
        column += 2
      } else {
        out.write(e)
        column++
      }
      if (column >= lineLength) {
        out.writeAscii(newline)
        column = 0
      }
    }
    if (column > 0) out.writeAscii(newline)
  }

  private fun hex(v: Long) = "%08x".format(v)

  private fun ByteArrayOutputStream.writeAscii(s: String) = write(s.toByteArray(Charsets.UTF_8))
}
