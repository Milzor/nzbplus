package nl.milzor.nzbplus.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NzbFilesTest {

  @Test
  fun jobNameStripsExtensionAndFolders() {
    assertEquals("My.Show.S01E01", NzbFiles.jobName("My.Show.S01E01.nzb"))
    assertEquals("Upper", NzbFiles.jobName("Upper.NZB"))
    assertEquals("file", NzbFiles.jobName("/sdcard/Download/file.nzb"))
    assertEquals("noext", NzbFiles.jobName("noext"))
    assertEquals("download", NzbFiles.jobName(".nzb"))
    assertEquals("download", NzbFiles.jobName(""))
  }

  @Test
  fun detectsNzbContent() {
    val nzb = """<?xml version="1.0" encoding="iso-8859-1" ?>
      <!DOCTYPE nzb PUBLIC "-//newzBin//DTD NZB 1.1//EN" "http://www.newzbin.com/DTD/nzb/nzb-1.1.dtd">
      <nzb xmlns="http://www.newzbin.com/DTD/2003/nzb"></nzb>""".toByteArray()
    assertTrue(NzbFiles.looksLikeNzb(nzb))
    assertFalse(NzbFiles.looksLikeNzb("PK\u0003\u0004 zip".toByteArray()))
    assertFalse(NzbFiles.looksLikeNzb(ByteArray(0)))
  }
}
