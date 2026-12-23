package nl.milzor.nzbplus.core.engine

import java.io.File
import java.io.RandomAccessFile
import nl.milzor.nzbplus.core.api.YencPart

/**
 * Writes decoded yEnc parts at their offset, keeping one [RandomAccessFile] open per file
 * until its last segment is settled (like SABnzbd's assembler, but without a separate thread).
 */
internal class Assembler {
  private val open = HashMap<Int, RandomAccessFile>()

  fun write(file: FileState, target: File, part: YencPart) {
    val raf = synchronized(open) {
      open.getOrPut(file.index) {
        target.parentFile?.mkdirs()
        RandomAccessFile(target, "rw")
      }
    }
    synchronized(raf) {
      raf.seek(part.begin.coerceAtLeast(0))
      raf.write(part.data)
    }
  }

  /** Closes the file; pads it to its yEnc size so par2 sees the right length when the tail is missing. */
  fun finish(file: FileState, target: File?, size: Long?) {
    val raf = synchronized(open) { open.remove(file.index) }
    if (raf != null) {
      synchronized(raf) {
        if (size != null && raf.length() < size) raf.setLength(size)
        raf.close()
      }
    } else if (target != null && size != null && target.isFile && target.length() < size) {
      RandomAccessFile(target, "rw").use { it.setLength(size) }
    }
  }

  fun closeAll() {
    val all = synchronized(open) { open.values.toList().also { open.clear() } }
    for (raf in all) synchronized(raf) { runCatching { raf.close() } }
  }
}
