package nl.milzor.nzbplus.core.nzb

import java.io.File
import java.net.ServerSocket
import java.net.SocketTimeoutException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import nl.milzor.nzbplus.core.api.NzbParseException
import nl.milzor.nzbplus.core.model.NzbDocument
import org.junit.Test

class SaxNzbParserTest {
  private val parser = SaxNzbParser()

  private fun parse(xml: String): NzbDocument = parser.parse(xml.byteInputStream(Charsets.UTF_8))

  @Test
  fun `parses a standard nzb with doctype, namespace and head`() {
    val doc = parse(
      """
      <?xml version="1.0" encoding="UTF-8"?>
      <!DOCTYPE nzb PUBLIC "-//newzBin//DTD NZB 1.1//EN" "http://www.newzbin.com/DTD/nzb/nzb-1.1.dtd">
      <nzb xmlns="http://www.newzbin.com/DTD/2003/nzb">
        <head>
          <meta type="title">Mijn Download</meta>
          <meta type="password">geheim</meta>
          <meta type="category">TV</meta>
        </head>
        <file poster="Poster &lt;poster@example.com&gt;" date="1700000000" subject="[1/2] - &quot;show.part01.rar&quot; yEnc (1/2)">
          <groups>
            <group>alt.binaries.test</group>
            <group>alt.binaries.misc</group>
          </groups>
          <segments>
            <segment bytes="739811" number="1">part1of2.abc@news.example</segment>
            <segment bytes="400000" number="2">&lt;part2of2.abc@news.example&gt;</segment>
          </segments>
        </file>
        <file poster="p" date="1700000001" subject="[2/2] - &quot;show.par2&quot; yEnc (1/1)">
          <groups><group>alt.binaries.test</group></groups>
          <segments><segment bytes="1000" number="1">par.abc@news.example</segment></segments>
        </file>
      </nzb>
      """.trimIndent(),
    )
    assertEquals("geheim", doc.password)
    assertEquals("Mijn Download", doc.meta["title"])
    assertEquals("TV", doc.meta["category"])
    assertEquals(2, doc.files.size)
    val f = doc.files[0]
    assertEquals("show.part01.rar", f.filename)
    assertEquals("Poster <poster@example.com>", f.poster)
    assertEquals(1700000000L, f.date)
    assertEquals(listOf("alt.binaries.test", "alt.binaries.misc"), f.groups)
    assertEquals(listOf("part1of2.abc@news.example", "part2of2.abc@news.example"), f.segments.map { it.messageId })
    assertEquals(1139811L, f.totalBytes)
    assertTrue(doc.files[1].isPar2)
    assertEquals(1140811L, doc.totalBytes)
  }

  @Test
  fun `prefixed namespace works`() {
    val doc = parse(
      """<n:nzb xmlns:n="http://www.newzbin.com/DTD/2003/nzb"><n:file subject="a" poster="b" date="1">
        <n:segments><n:segment bytes="5" number="1">id@x</n:segment></n:segments></n:file></n:nzb>""",
    )
    assertEquals("id@x", doc.files.single().segments.single().messageId)
  }

  @Test
  fun `html entities in subjects are resolved`() {
    val doc = parse(
      """<nzb>
        <file subject="Caf&eacute; &amp; bar - &amp;quot;caf&#233;.mkv&amp;quot; yEnc" poster="x" date="1">
          <segments><segment bytes="1" number="1">a@b</segment></segments></file>
        <file subject="Tom & Jerry &#x22;tj.avi&#x22;" poster="x" date="1">
          <segments><segment bytes="1" number="1">c@d</segment></segments></file>
      </nzb>""",
    )
    assertEquals("Café & bar - \"café.mkv\" yEnc", doc.files[0].subject)
    assertEquals("café.mkv", doc.files[0].filename)
    assertEquals("Tom & Jerry \"tj.avi\"", doc.files[1].subject)
    assertEquals("tj.avi", doc.files[1].filename)
  }

  @Test
  fun `segments are sorted and de-duplicated, empty files skipped`() {
    val doc = parse(
      """<nzb xmlns="http://www.newzbin.com/DTD/2003/nzb">
        <file subject="empty" poster="x" date="1"><groups/><segments/></file>
        <file subject="no segments element" poster="x" date="1"></file>
        <file subject="&quot;f.bin&quot;" poster="x" date="1"><segments>
          <segment bytes="30" number="3">s3@x</segment>
          <segment bytes="10" number="1">s1@x</segment>
          <segment bytes="20" number="2">s2@x</segment>
          <segment bytes="10" number="1">s1-dup@x</segment>
          <segment bytes="40" number="4">   </segment>
        </segments></file>
      </nzb>""",
    )
    val file = doc.files.single()
    assertEquals(listOf(1, 2, 3), file.segments.map { it.number })
    assertEquals("s1@x", file.segments[0].messageId)
  }

  @Test
  fun `garbage throws NzbParseException`() {
    assertFailsWith<NzbParseException> { parse("this is not xml at all") }
    assertFailsWith<NzbParseException> { parse("<nzb><file subject=\"x\"><segments>") }
    assertFailsWith<NzbParseException> { parse("<html><body>404</body></html>") }
    assertFailsWith<NzbParseException> { parse("<nzb></nzb>") }
    assertFailsWith<NzbParseException> { parser.parse(ByteArray(0).inputStream()) }
  }

  @Test
  fun `external entities and dtds are never fetched`() {
    ServerSocket(0).use { server ->
      server.soTimeout = 300
      val url = "http://127.0.0.1:${server.localPort}/evil"
      val secret = File.createTempFile("secret", ".txt").apply { writeText("TOPSECRET"); deleteOnExit() }
      val doc = parse(
        """<?xml version="1.0"?>
        <!DOCTYPE nzb SYSTEM "$url.dtd" [
          <!ENTITY xxe SYSTEM "${secret.toURI()}">
          <!ENTITY % remote SYSTEM "$url.ent">
          %remote;
        ]>
        <nzb><file subject="a &xxe; b" poster="x" date="1">
          <segments><segment bytes="1" number="1">a@b</segment></segments></file></nzb>""",
      )
      assertFalse(doc.files.single().subject.contains("TOPSECRET"))
      assertFailsWith<SocketTimeoutException> { server.accept().close() }
    }
  }

  @Test
  fun `parses a 50 MB nzb in streaming fashion`() {
    val file = File.createTempFile("big", ".nzb")
    file.deleteOnExit()
    val files = 500
    val segmentsPerFile = 1100
    file.bufferedWriter().use { w ->
      w.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<nzb xmlns=\"http://www.newzbin.com/DTD/2003/nzb\">\n")
      w.write("<head><meta type=\"password\">pw</meta></head>\n")
      for (f in 1..files) {
        w.write("<file poster=\"poster@example.com\" date=\"1700000000\" subject=\"Big [$f/$files] - &quot;big.part$f.rar&quot; yEnc (1/$segmentsPerFile)\">\n")
        w.write("<groups><group>alt.binaries.test</group></groups>\n<segments>\n")
        for (s in segmentsPerFile downTo 1) {
          w.write("<segment bytes=\"792345\" number=\"$s\">part${s}of$segmentsPerFile.f$f.AbCdEfGhIjKlMnOpQrSt@news.example.com</segment>\n")
        }
        w.write("</segments>\n</file>\n")
      }
      w.write("</nzb>\n")
    }
    val start = System.nanoTime()
    val doc = file.inputStream().buffered(1 shl 16).use { parser.parse(it) }
    val ms = (System.nanoTime() - start) / 1e6
    println("nzb parse: %.1f MB, %d segments in %.0f ms".format(file.length() / 1e6, files * segmentsPerFile, ms))
    assertTrue(file.length() > 50_000_000, "fixture is ${file.length()} bytes")
    assertEquals(files, doc.files.size)
    assertEquals(segmentsPerFile, doc.files.last().segments.size)
    assertEquals(1, doc.files.last().segments.first().number)
    assertEquals("big.part500.rar", doc.files.last().filename)
    file.delete()
  }
}
