package nl.milzor.nzbplus.core.nzb

import nl.milzor.nzbplus.core.api.UserMessage
import nl.milzor.nzbplus.core.api.MessageKey
import java.io.IOException
import java.io.InputStream
import java.io.StringReader
import javax.xml.XMLConstants
import javax.xml.parsers.SAXParserFactory
import nl.milzor.nzbplus.core.api.NzbParseException
import nl.milzor.nzbplus.core.api.NzbParser
import nl.milzor.nzbplus.core.model.NzbDocument
import nl.milzor.nzbplus.core.model.NzbFile
import nl.milzor.nzbplus.core.model.NzbSegment
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler

/**
 * Streaming nzb parser on top of SAX, so a 50 MB nzb never becomes a DOM.
 *
 * External entities and DTDs are never loaded (XXE), unknown entities are kept as text,
 * segments are sorted by number and de-duplicated, and files without segments are dropped.
 */
class SaxNzbParser : NzbParser {

  override fun parse(input: InputStream): NzbDocument {
    val handler = Handler()
    try {
      val parser = newFactory().newSAXParser()
      val reader = parser.xmlReader
      reader.entityResolver = org.xml.sax.EntityResolver { _, _ -> InputSource(StringReader("")) }
      reader.contentHandler = handler
      reader.errorHandler = handler
      reader.parse(InputSource(EntityFixingInputStream(input)))
    } catch (e: NzbParseException) {
      throw e
    } catch (e: SAXException) {
      throw NzbParseException(UserMessage.of(MessageKey.NZB_INVALID, e.message.orEmpty()), e)
    } catch (e: IOException) {
      throw NzbParseException(UserMessage.of(MessageKey.NZB_READ_FAILED, e.message.orEmpty()), e)
    } catch (e: RuntimeException) {
      throw NzbParseException(UserMessage.of(MessageKey.NZB_INVALID, e.message.orEmpty()), e)
    }
    if (!handler.sawRoot) throw NzbParseException(UserMessage.of(MessageKey.NZB_INVALID_NO_ROOT))
    if (handler.files.isEmpty()) throw NzbParseException(UserMessage.of(MessageKey.NZB_NO_FILES))
    return NzbDocument(meta = handler.meta, files = handler.files)
  }

  private fun newFactory(): SAXParserFactory {
    val factory = SAXParserFactory.newInstance()
    factory.isNamespaceAware = true
    factory.isValidating = false
    // Not every feature exists on every platform (Android uses Expat); ignore the unknown ones.
    trySet { factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
    trySet { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) }
    trySet { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
    trySet { factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
    trySet { factory.isXIncludeAware = false }
    return factory
  }

  private inline fun trySet(block: () -> Unit) {
    try {
      block()
    } catch (_: Exception) {
    }
  }

  private class Handler : DefaultHandler() {
    val meta = LinkedHashMap<String, String>()
    val files = ArrayList<NzbFile>()
    var sawRoot = false

    private var depth = 0
    private val text = StringBuilder()
    private var collecting = false

    private var metaType: String? = null

    private var inFile = false
    private var subject = ""
    private var poster = ""
    private var date = 0L
    private val groups = ArrayList<String>()
    private val segments = ArrayList<NzbSegment>()
    private var segmentNumber = -1
    private var segmentBytes = 0L

    override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
      val name = elementName(localName, qName)
      depth++
      if (depth == 1) {
        if (name != "nzb") throw NzbParseException(UserMessage.of(MessageKey.NZB_INVALID_ROOT, name))
        sawRoot = true
        return
      }
      when (name) {
        "meta" -> {
          metaType = attr(attributes, "type")?.trim()?.lowercase()
          startText()
        }
        "file" -> {
          inFile = true
          subject = htmlUnescape(attr(attributes, "subject")?.trim().orEmpty())
          poster = htmlUnescape(attr(attributes, "poster")?.trim().orEmpty())
          date = attr(attributes, "date")?.trim()?.toLongOrNull() ?: 0L
          groups.clear()
          segments.clear()
        }
        "group" -> if (inFile) startText()
        "segment" -> if (inFile) {
          segmentNumber = attr(attributes, "number")?.trim()?.toIntOrNull() ?: -1
          segmentBytes = attr(attributes, "bytes")?.trim()?.toLongOrNull() ?: 0L
          startText()
        }
      }
    }

    override fun endElement(uri: String?, localName: String?, qName: String?) {
      val name = elementName(localName, qName)
      depth--
      when (name) {
        "meta" -> {
          val type = metaType
          val value = takeText()
          if (!type.isNullOrEmpty() && value.isNotEmpty() && type !in meta) meta[type] = value
          metaType = null
        }
        "group" -> if (inFile) takeText().takeIf { it.isNotEmpty() }?.let(groups::add)
        "segment" -> if (inFile) {
          val id = takeText().removePrefix("<").removeSuffix(">").trim()
          if (segmentNumber >= 0 && id.isNotEmpty()) {
            segments.add(NzbSegment(number = segmentNumber, bytes = segmentBytes, messageId = id))
          }
        }
        "file" -> {
          if (inFile) finishFile()
          inFile = false
        }
      }
    }

    override fun characters(ch: CharArray, start: Int, length: Int) {
      if (collecting) text.append(ch, start, length)
    }

    override fun fatalError(e: org.xml.sax.SAXParseException): Unit = throw e

    private fun finishFile() {
      if (segments.isEmpty()) return
      val sorted = segments.sortedBy { it.number }
      val unique = ArrayList<NzbSegment>(sorted.size)
      var last = Int.MIN_VALUE
      for (s in sorted) {
        if (s.number != last) unique.add(s)
        last = s.number
      }
      files.add(
        NzbFile(subject = subject, poster = poster, date = date, groups = groups.toList(), segments = unique),
      )
    }

    private fun startText() {
      text.setLength(0)
      collecting = true
    }

    private fun takeText(): String {
      collecting = false
      val value = text.toString().trim()
      text.setLength(0)
      return value
    }

    private fun elementName(localName: String?, qName: String?): String {
      if (!localName.isNullOrEmpty()) return localName
      val q = qName.orEmpty()
      return q.substring(q.indexOf(':') + 1)
    }

    private fun attr(attributes: Attributes, name: String): String? {
      attributes.getValue("", name)?.let { return it }
      for (i in 0 until attributes.length) {
        val local = attributes.getLocalName(i).takeUnless { it.isNullOrEmpty() } ?: attributes.getQName(i)
        if (local == name) return attributes.getValue(i)
      }
      return null
    }
  }
}
