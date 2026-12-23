package nl.milzor.nzbplus.core.nntp

import java.io.EOFException
import java.io.InputStream

/**
 * Byte-oriented buffered reader for NNTP responses. Status lines become Strings; multi-line
 * bodies are copied line by line into a reusable byte buffer with dot-stuffing undone.
 */
internal class NntpReader(private val input: InputStream, bufferSize: Int = 64 * 1024) {
  private var buf = ByteArray(bufferSize)
  private var pos = 0
  private var limit = 0
  private var body = ByteArray(256 * 1024)

  /** Reads one line without its CRLF, decoded as Latin-1 (status lines are ASCII). */
  fun readLine(): String {
    val nl = findLineEnd()
    var end = nl
    if (end > pos && buf[end - 1] == CR) end--
    val line = String(buf, pos, end - pos, Charsets.ISO_8859_1)
    pos = nl + 1
    return line
  }

  /**
   * Reads a multi-line block up to the terminating "." line. Line endings are kept; a leading
   * dot on a line is removed (RFC 3977 dot-stuffing).
   */
  fun readMultiline(): ByteArray {
    var size = 0
    while (true) {
      val nl = findLineEnd()
      var start = pos
      if (buf[start] == DOT) {
        val afterDot = start + 1
        if (afterDot == nl || (afterDot + 1 == nl && buf[afterDot] == CR)) {
          pos = nl + 1
          return body.copyOf(size)
        }
        start = afterDot
      }
      val len = nl + 1 - start
      if (size + len > body.size) body = body.copyOf(maxOf(body.size * 2, size + len))
      System.arraycopy(buf, start, body, size, len)
      size += len
      pos = nl + 1
    }
  }

  /** Returns the index of the next LF, reading (and if needed growing the buffer) until found. */
  private fun findLineEnd(): Int {
    var scanFrom = pos
    while (true) {
      for (k in scanFrom until limit) if (buf[k] == LF) return k
      if (pos > 0) {
        val remaining = limit - pos
        System.arraycopy(buf, pos, buf, 0, remaining)
        pos = 0
        limit = remaining
      } else if (limit == buf.size) {
        buf = buf.copyOf(buf.size * 2)
      }
      scanFrom = limit
      val n = input.read(buf, limit, buf.size - limit)
      if (n < 0) throw EOFException("Verbinding gesloten door server")
      limit += n
    }
  }

  private companion object {
    const val LF = '\n'.code.toByte()
    const val CR = '\r'.code.toByte()
    const val DOT = '.'.code.toByte()
  }
}
