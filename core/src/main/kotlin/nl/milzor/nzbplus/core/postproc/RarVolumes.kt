package nl.milzor.nzbplus.core.postproc

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * RAR volume naming and header sniffing.
 *
 * Supported naming schemes:
 * - new style `name.part01.rar`, `name.part02.rar`, ... (first volume is part 1, any zero padding)
 * - old style `name.rar`, `name.r00`, `name.r01`, ... `name.r99`, `name.s00`, ...
 * - a single `name.rar`
 * - obfuscated names without a RAR extension, recognised by the RAR signature and the
 *   "first volume" information in the main archive header.
 */
object RarVolumes {
  private val PART = Regex("""^(.*)\.part(\d+)\.rar$""", RegexOption.IGNORE_CASE)
  private val OLD_STYLE = Regex("""^(.*)\.([r-z])(\d{2,3})$""", RegexOption.IGNORE_CASE)
  private val RAR = Regex("""^(.*)\.rar$""", RegexOption.IGNORE_CASE)

  /** True when [file] is the first (or only) volume of a RAR archive. */
  fun isFirstVolume(file: File): Boolean {
    val name = file.name
    PART.matchEntire(name)?.let { return it.groupValues[2].toInt() == 1 }
    if (RAR.matches(name)) return sniff(file) != Sniff.LATER_VOLUME
    if (OLD_STYLE.matches(name)) return false
    return sniff(file).let { it == Sniff.FIRST_VOLUME || it == Sniff.UNKNOWN_RAR }
  }

  /** All volumes of the set that starts with [firstVolume], in order, as found in [dir]. */
  fun volumesOf(firstVolume: File, dir: File): List<File> {
    val files = dir.listFiles()?.filter { it.isFile }.orEmpty()
    PART.matchEntire(firstVolume.name)?.let { first ->
      val base = first.groupValues[1]
      return files
        .mapNotNull { f -> PART.matchEntire(f.name)?.takeIf { it.groupValues[1].equals(base, true) }?.let { f to it.groupValues[2].toInt() } }
        .sortedBy { it.second }
        .map { it.first }
    }
    RAR.matchEntire(firstVolume.name)?.let { first ->
      val base = first.groupValues[1]
      val rest = files
        .mapNotNull { f ->
          OLD_STYLE.matchEntire(f.name)?.takeIf { it.groupValues[1].equals(base, true) }?.let {
            f to (it.groupValues[2].lowercase()[0] - 'r') * 1000 + it.groupValues[3].toInt()
          }
        }
        .sortedBy { it.second }
        .map { it.first }
      val first = files.firstOrNull { it.name == firstVolume.name } ?: firstVolume
      return listOf(first) + rest
    }
    return listOf(firstVolume)
  }

  internal enum class Sniff { NOT_RAR, FIRST_VOLUME, LATER_VOLUME, UNKNOWN_RAR }

  private val SIG4 = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00)
  private val SIG5 = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00)

  internal fun sniff(file: File): Sniff {
    val head = ByteArray(64)
    val n = try {
      RandomAccessFile(file, "r").use { it.read(head) }
    } catch (_: IOException) {
      return Sniff.NOT_RAR
    }
    if (n >= SIG5.size + 8 && head.startsWith(SIG5)) return sniffRar5(head, SIG5.size, n)
    if (n >= SIG4.size + 7 && head.startsWith(SIG4)) return sniffRar4(head, SIG4.size)
    return Sniff.NOT_RAR
  }

  private fun ByteArray.startsWith(prefix: ByteArray) = prefix.indices.all { this[it] == prefix[it] }

  private fun sniffRar4(b: ByteArray, at: Int): Sniff {
    // HEAD_CRC(2) HEAD_TYPE(1) HEAD_FLAGS(2)
    if ((b[at + 2].toInt() and 0xFF) != 0x73) return Sniff.UNKNOWN_RAR
    val flags = (b[at + 3].toInt() and 0xFF) or ((b[at + 4].toInt() and 0xFF) shl 8)
    val volume = flags and 0x0001 != 0
    val firstVolume = flags and 0x0100 != 0
    return if (volume && !firstVolume) Sniff.LATER_VOLUME else Sniff.FIRST_VOLUME
  }

  private fun sniffRar5(b: ByteArray, start: Int, limit: Int): Sniff {
    var pos = start + 4 // header CRC32
    fun vint(): Long? {
      var result = 0L
      var shift = 0
      while (pos < limit && shift < 64) {
        val v = b[pos++].toInt() and 0xFF
        result = result or ((v and 0x7F).toLong() shl shift)
        if (v and 0x80 == 0) return result
        shift += 7
      }
      return null
    }
    vint() ?: return Sniff.UNKNOWN_RAR // header size
    val type = vint() ?: return Sniff.UNKNOWN_RAR
    // Type 4 is the archive encryption header (rar -hp): the main header is encrypted.
    if (type != 1L) return Sniff.UNKNOWN_RAR
    val headerFlags = vint() ?: return Sniff.UNKNOWN_RAR
    if (headerFlags and 0x01L != 0L) vint() ?: return Sniff.UNKNOWN_RAR
    if (headerFlags and 0x02L != 0L) vint() ?: return Sniff.UNKNOWN_RAR
    val archiveFlags = vint() ?: return Sniff.UNKNOWN_RAR
    if (archiveFlags and 0x01L == 0L || archiveFlags and 0x02L == 0L) return Sniff.FIRST_VOLUME
    val volumeNumber = vint() ?: return Sniff.UNKNOWN_RAR
    return if (volumeNumber == 0L) Sniff.FIRST_VOLUME else Sniff.LATER_VOLUME
  }
}
