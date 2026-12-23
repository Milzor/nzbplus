package nl.milzor.nzbplus.core.yenc

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.util.zip.CRC32
import nl.milzor.nzbplus.core.api.YencDecoder
import nl.milzor.nzbplus.core.api.YencException
import nl.milzor.nzbplus.core.api.YencPart

/**
 * Single-pass yEnc decoder.
 *
 * Reads the `=ybegin`/`=ypart` header, decodes the data straight into a ByteArray sized from
 * the header, then checks the `=yend` trailer: decoded size and CRC32 (`pcrc32`, or `crc32` for
 * a single-part post). [YencPart.crcValid] is false when the CRC or size does not match, or when
 * the trailer is missing (truncated article).
 */
class FastYencDecoder : YencDecoder {

  override fun decode(raw: ByteArray): YencPart {
    val n = raw.size
    val beginLine = findLineStartingWith(raw, 0, YBEGIN) ?: throw YencException("Geen =ybegin gevonden")
    var lineEnd = endOfLine(raw, beginLine)
    val header = parseBeginLine(latin1(raw, beginLine, lineEnd))
    var pos = nextLine(raw, lineEnd)

    var partHeader: Map<String, String>? = null
    if (startsWith(raw, pos, YPART)) {
      lineEnd = endOfLine(raw, pos)
      partHeader = parseKeyValues(latin1(raw, pos, lineEnd))
      pos = nextLine(raw, lineEnd)
    }

    val fileSize = header.values["size"]?.toLongOrNull() ?: throw YencException("=ybegin zonder size")
    val partNumber = header.values["part"]?.toIntOrNull()
    val begin: Long
    val end: Long
    if (partHeader != null) {
      val b = partHeader["begin"]?.toLongOrNull() ?: throw YencException("=ypart zonder begin")
      val e = partHeader["end"]?.toLongOrNull() ?: throw YencException("=ypart zonder end")
      if (b < 1 || e < b - 1) throw YencException("Ongeldig =ypart-bereik $b-$e")
      begin = b - 1
      end = e
    } else {
      begin = 0
      end = fileSize
    }
    val total = header.values["total"]?.toIntOrNull()
    val multipart = if (total != null) total > 1 else partHeader != null

    // Decode. The data can never be larger than its encoded form, which bounds the buffer.
    val expected = (end - begin).coerceIn(0, (n - pos).toLong()).toInt()
    var out = ByteArray(expected)
    var o = 0
    var i = pos
    var trailerStart = -1
    while (i < n) {
      val c = raw[i]
      if (c == LF || c == CR) {
        i++
        continue
      }
      if (c == EQ) {
        if (i + 1 >= n) break
        val next = raw[i + 1]
        if (next == LOWER_Y && (i == 0 || raw[i - 1] == LF)) {
          trailerStart = i
          break
        }
        i += 2
        if (next == LF || next == CR) {
          i--
          continue
        }
        if (o == out.size) out = out.copyOf(maxOf(16, out.size * 2))
        out[o++] = (next - 106).toByte()
        continue
      }
      if (o == out.size) out = out.copyOf(maxOf(16, out.size * 2))
      out[o++] = (c - 42).toByte()
      i++
    }
    if (o != out.size) out = out.copyOf(o)

    val crc = CRC32()
    crc.update(out, 0, o)
    val actualCrc = crc.value

    var valid = false
    if (trailerStart >= 0 && startsWith(raw, trailerStart, YEND)) {
      val trailer = parseKeyValues(latin1(raw, trailerStart, endOfLine(raw, trailerStart)))
      val sizeOk = trailer["size"]?.toLongOrNull()?.let { it == o.toLong() } ?: true
      val expectedCrc = trailer["pcrc32"] ?: if (!multipart) trailer["crc32"] else null
      val crcOk = expectedCrc?.let { parseCrc(it) == actualCrc } ?: true
      valid = sizeOk && crcOk && o.toLong() == end - begin
    }

    return YencPart(
      filename = header.name,
      part = partNumber ?: 1,
      totalParts = total ?: if (multipart) 0 else 1,
      fileSize = fileSize,
      begin = begin,
      end = end,
      data = out,
      crcValid = valid,
    )
  }

  private class BeginLine(val values: Map<String, String>, val name: String)

  /** `name=` is always last on the =ybegin line and may contain spaces, so it takes the rest. */
  private fun parseBeginLine(line: String): BeginLine {
    val nameAt = line.indexOf(" name=")
    val keys = if (nameAt >= 0) line.substring(0, nameAt) else line
    val name = if (nameAt >= 0) line.substring(nameAt + 6).trim() else ""
    return BeginLine(parseKeyValues(keys), decodeName(name))
  }

  private fun parseKeyValues(line: String): Map<String, String> {
    val result = HashMap<String, String>()
    for (token in line.split(' ', '\t')) {
      val eq = token.indexOf('=')
      if (eq > 0) result[token.substring(0, eq).lowercase()] = token.substring(eq + 1).trim()
    }
    return result
  }

  /** Header lines are read as Latin-1; re-decode the name as UTF-8 when it is valid UTF-8. */
  private fun decodeName(latin1: String): String {
    val bytes = latin1.toByteArray(Charsets.ISO_8859_1)
    return try {
      Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes))
        .toString()
    } catch (_: CharacterCodingException) {
      latin1
    }
  }

  private fun parseCrc(value: String): Long? {
    val hex = value.trim().removePrefix("0x").removePrefix("0X")
    if (hex.isEmpty() || hex.length > 8) return null
    return hex.toLongOrNull(16)
  }

  private fun findLineStartingWith(raw: ByteArray, from: Int, prefix: ByteArray): Int? {
    var i = from
    while (i < raw.size) {
      if (startsWith(raw, i, prefix)) return i
      val nl = indexOf(raw, LF, i)
      if (nl < 0) return null
      i = nl + 1
    }
    return null
  }

  private fun startsWith(raw: ByteArray, at: Int, prefix: ByteArray): Boolean {
    if (at + prefix.size > raw.size) return false
    for (k in prefix.indices) if (raw[at + k] != prefix[k]) return false
    return true
  }

  private fun indexOf(raw: ByteArray, b: Byte, from: Int): Int {
    for (k in from until raw.size) if (raw[k] == b) return k
    return -1
  }

  /** Index of the line terminator (CR or LF) or the end of the array. */
  private fun endOfLine(raw: ByteArray, from: Int): Int {
    var k = from
    while (k < raw.size && raw[k] != LF && raw[k] != CR) k++
    return k
  }

  private fun nextLine(raw: ByteArray, lineEnd: Int): Int {
    var k = lineEnd
    if (k < raw.size && raw[k] == CR) k++
    if (k < raw.size && raw[k] == LF) k++
    return k
  }

  private fun latin1(raw: ByteArray, from: Int, to: Int) = String(raw, from, to - from, Charsets.ISO_8859_1)

  private companion object {
    const val LF = '\n'.code.toByte()
    const val CR = '\r'.code.toByte()
    const val EQ = '='.code.toByte()
    const val LOWER_Y = 'y'.code.toByte()
    val YBEGIN = "=ybegin ".toByteArray(Charsets.ISO_8859_1)
    val YPART = "=ypart ".toByteArray(Charsets.ISO_8859_1)
    val YEND = "=yend".toByteArray(Charsets.ISO_8859_1)
  }
}
