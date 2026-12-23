package nl.milzor.nzbplus.core.nzb

import java.io.InputStream

/**
 * Makes sloppy nzb files well-formed XML before they reach the SAX parser.
 *
 * Indexers regularly emit bare `&` characters and HTML entities such as `&eacute;` that XML
 * does not know. Both would abort the parse. Every `&` that does not start one of the five XML
 * entities or a character reference is rewritten to `&amp;`, so the text survives as-is and
 * [htmlUnescape] can resolve known HTML entities afterwards. This also neutralises custom
 * entities declared in a DOCTYPE. Works in chunks, so it streams large files.
 */
internal class EntityFixingInputStream(private val source: InputStream) : InputStream() {
  private val input = ByteArray(CHUNK)
  private var inputLength = 0
  private var sourceDone = false

  private var output = ByteArray(CHUNK * 5)
  private var outputPos = 0
  private var outputLength = 0

  override fun read(): Int {
    if (!fill()) return -1
    return output[outputPos++].toInt() and 0xff
  }

  override fun read(b: ByteArray, off: Int, len: Int): Int {
    if (len == 0) return 0
    if (!fill()) return -1
    val n = minOf(len, outputLength - outputPos)
    System.arraycopy(output, outputPos, b, off, n)
    outputPos += n
    return n
  }

  override fun close() = source.close()

  private fun fill(): Boolean {
    while (outputPos >= outputLength) {
      if (sourceDone && inputLength == 0) return false
      if (!sourceDone) {
        val n = source.read(input, inputLength, input.size - inputLength)
        if (n < 0) sourceDone = true else inputLength += n
      }
      process()
    }
    return true
  }

  private fun process() {
    outputPos = 0
    outputLength = 0
    var i = 0
    val end = inputLength
    while (i < end) {
      val c = input[i]
      if (c != AMP) {
        output[outputLength++] = c
        i++
        continue
      }
      // Find the extent of a possible entity reference after '&'.
      var j = i + 1
      val limit = minOf(end, i + MAX_ENTITY)
      val numeric = j < end && input[j] == HASH
      if (numeric) j++
      while (j < limit && isNameByte(input[j], numeric)) j++
      if (j >= end && !sourceDone && end - i < MAX_ENTITY) break // need more bytes to decide
      val complete = j < end && input[j] == SEMI && j > i + 1 + (if (numeric) 1 else 0)
      if (complete && (numeric || isXmlEntity(i + 1, j))) {
        System.arraycopy(input, i, output, outputLength, j + 1 - i)
        outputLength += j + 1 - i
        i = j + 1
      } else {
        for (b in AMP_ESCAPED) output[outputLength++] = b
        i++
      }
    }
    val rest = end - i
    if (rest > 0) System.arraycopy(input, i, input, 0, rest)
    inputLength = rest
  }

  private fun isNameByte(b: Byte, numeric: Boolean): Boolean {
    val c = b.toInt().toChar()
    return if (numeric) c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F' || c == 'x' || c == 'X'
    else c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9'
  }

  private fun isXmlEntity(from: Int, to: Int): Boolean {
    val len = to - from
    if (len !in 2..4) return false
    val name = String(input, from, len, Charsets.ISO_8859_1)
    return name == "amp" || name == "lt" || name == "gt" || name == "quot" || name == "apos"
  }

  private companion object {
    const val CHUNK = 64 * 1024
    const val MAX_ENTITY = 34
    const val AMP = '&'.code.toByte()
    const val HASH = '#'.code.toByte()
    const val SEMI = ';'.code.toByte()
    val AMP_ESCAPED = "&amp;".toByteArray(Charsets.ISO_8859_1)
  }
}

private val htmlEntity = Regex("&(#[0-9]{1,7}|#[xX][0-9a-fA-F]{1,6}|[a-zA-Z][a-zA-Z0-9]{1,31});")

private val namedEntities = mapOf(
  "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ",
  "eacute" to "é", "egrave" to "è", "ecirc" to "ê", "euml" to "ë", "aacute" to "á", "agrave" to "à",
  "acirc" to "â", "auml" to "ä", "aring" to "å", "iacute" to "í", "iuml" to "ï", "oacute" to "ó",
  "ograve" to "ò", "ocirc" to "ô", "ouml" to "ö", "uacute" to "ú", "ugrave" to "ù", "uuml" to "ü",
  "ntilde" to "ñ", "ccedil" to "ç", "szlig" to "ß", "oslash" to "ø", "aelig" to "æ",
  "Eacute" to "É", "Auml" to "Ä", "Ouml" to "Ö", "Uuml" to "Ü", "Aring" to "Å", "Oslash" to "Ø",
  "copy" to "©", "reg" to "®", "trade" to "™", "ndash" to "–", "mdash" to "—", "hellip" to "…",
  "lsquo" to "‘", "rsquo" to "’", "ldquo" to "“", "rdquo" to "”", "euro" to "€", "pound" to "£",
)

/** Resolves HTML entities that are left in a subject (also double-encoded ones like `&amp;quot;`). */
internal fun htmlUnescape(text: String): String {
  if (text.indexOf('&') < 0) return text
  var current = text
  // Two rounds cover double-encoded subjects such as "&amp;quot;".
  repeat(2) {
    val next = htmlEntity.replace(current) { m ->
      val body = m.groupValues[1]
      when {
        body.startsWith("#x") || body.startsWith("#X") ->
          body.substring(2).toIntOrNull(16)?.let(::codePointString) ?: m.value
        body.startsWith("#") -> body.substring(1).toIntOrNull()?.let(::codePointString) ?: m.value
        else -> namedEntities[body] ?: m.value
      }
    }
    if (next == current) return next
    current = next
  }
  return current
}

private fun codePointString(cp: Int): String? =
  if (Character.isValidCodePoint(cp) && cp != 0) String(Character.toChars(cp)) else null
