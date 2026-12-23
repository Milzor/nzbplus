package nl.milzor.nzbplus.core.engine

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import nl.milzor.nzbplus.core.api.YencDecoder
import nl.milzor.nzbplus.core.api.YencException
import nl.milzor.nzbplus.core.api.YencPart

/** Test-only yEnc encoder producing multi-part article bodies. */
object TestYencEncoder {
  /** Encodes bytes [begin, end) of [data] as part [part] of [total]. */
  fun encodePart(name: String, data: ByteArray, part: Int, total: Int, begin: Int, end: Int, lineLength: Int = 128): ByteArray {
    val out = ByteArrayOutputStream()
    fun line(s: String) = out.write((s + "\r\n").toByteArray(Charsets.ISO_8859_1))
    line("=ybegin part=$part total=$total line=$lineLength size=${data.size} name=$name")
    line("=ypart begin=${begin + 1} end=$end")
    var col = 0
    for (i in begin until end) {
      val e = (data[i].toInt() + 42) and 0xFF
      if (e == 0x00 || e == 0x0A || e == 0x0D || e == 0x3D) {
        out.write('='.code)
        out.write((e + 64) and 0xFF)
        col += 2
      } else {
        out.write(e)
        col++
      }
      if (col >= lineLength) {
        out.write("\r\n".toByteArray())
        col = 0
      }
    }
    if (col > 0) out.write("\r\n".toByteArray())
    val crc = CRC32().apply { update(data, begin, end - begin) }.value
    line("=yend size=${end - begin} part=$part pcrc32=%08x".format(crc))
    return out.toByteArray()
  }
}

/** Minimal test-only decoder; the real one lives in core/yenc on another branch. */
class TestYencDecoder : YencDecoder {
  override fun decode(raw: ByteArray): YencPart {
    val text = String(raw, Charsets.ISO_8859_1)
    val lines = text.split("\n").map { it.removeSuffix("\r") }
    val header = lines.firstOrNull { it.startsWith("=ybegin ") } ?: throw YencException("no =ybegin")
    val partLine = lines.firstOrNull { it.startsWith("=ypart ") }
    val trailer = lines.firstOrNull { it.startsWith("=yend") } ?: throw YencException("no =yend")
    fun field(line: String, key: String): String? =
      Regex("(?:^|\\s)$key=(\\S+)").find(line)?.groupValues?.get(1)
    val name = header.substringAfter(" name=").trim()
    val size = field(header, "size")!!.toLong()
    val out = ByteArrayOutputStream()
    var inData = false
    for (l in lines) {
      when {
        l.startsWith("=ybegin ") -> inData = partLine == null
        l.startsWith("=ypart ") -> inData = true
        l.startsWith("=yend") -> inData = false
        inData -> {
          var i = 0
          while (i < l.length) {
            var c = l[i].code
            if (c == '='.code && i + 1 < l.length) {
              i++
              c = (l[i].code - 64) and 0xFF
            }
            out.write((c - 42) and 0xFF)
            i++
          }
        }
      }
    }
    val data = out.toByteArray()
    val begin = partLine?.let { field(it, "begin")!!.toLong() - 1 } ?: 0L
    val end = partLine?.let { field(it, "end")!!.toLong() } ?: data.size.toLong()
    val expected = field(trailer, "pcrc32") ?: field(trailer, "crc32")
    val crc = CRC32().apply { update(data) }.value
    return YencPart(
      filename = name,
      part = field(header, "part")?.toInt() ?: 1,
      totalParts = field(header, "total")?.toInt() ?: 1,
      fileSize = size,
      begin = begin,
      end = end,
      data = data,
      crcValid = expected == null || expected.toLong(16) == crc,
    )
  }
}
