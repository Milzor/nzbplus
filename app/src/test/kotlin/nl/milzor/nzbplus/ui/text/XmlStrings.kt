package nl.milzor.nzbplus.ui.text

import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import nl.milzor.nzbplus.R
import org.w3c.dom.Element

/**
 * [Strings] backed by the real string resources in src/main/res, for plain JVM unit tests.
 * Resolves ids through the generated R class, falls back to values/ like Android does, and
 * applies Android's escaping rules for the bits our strings use (\', \", \n, \@, \?).
 */
class XmlStrings(override val locale: Locale) : Strings {
  private val strings = HashMap<String, String>()
  private val plurals = HashMap<String, Map<String, String>>()

  init {
    load("values")
    if (locale.language != "en") load("values-${locale.language}")
  }

  private fun load(dir: String) {
    val folder = resDir.resolve(dir)
    folder.listFiles { f -> f.name.endsWith(".xml") }.orEmpty().sorted().forEach { file ->
      val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
      val nodes = doc.documentElement.childNodes
      for (i in 0 until nodes.length) {
        val el = nodes.item(i) as? Element ?: continue
        val name = el.getAttribute("name")
        when (el.tagName) {
          "string" -> strings[name] = unescape(el.textContent)
          "plurals" -> {
            val items = el.getElementsByTagName("item")
            plurals[name] = (0 until items.length).associate {
              val item = items.item(it) as Element
              item.getAttribute("quantity") to unescape(item.textContent)
            }
          }
        }
      }
    }
  }

  fun hasString(name: String) = name in strings

  fun pluralQuantities(name: String): Set<String> = plurals[name]?.keys.orEmpty()

  override fun get(id: Int, vararg args: Any): String {
    val name = nameOf(R.string::class.java, id)
    val raw = strings[name] ?: error("No string $name")
    return if (args.isEmpty()) raw else String.format(locale, raw, *args)
  }

  override fun plural(id: Int, count: Int, vararg args: Any): String {
    val name = nameOf(R.plurals::class.java, id)
    val items = plurals[name] ?: error("No plurals $name")
    val one = if (locale.language == "fr") count == 0 || count == 1 else count == 1
    val raw = (if (one) items["one"] else null) ?: items["other"] ?: error("No 'other' in $name")
    return String.format(locale, raw, *args)
  }

  companion object {
    val Languages = listOf("en", "nl", "de", "fr")

    /** src/main/res, whether tests run from the module or the project directory. */
    val resDir: File = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }

    private val names = HashMap<Pair<Class<*>, Int>, String>()

    fun nameOf(type: Class<*>, id: Int): String = synchronized(names) {
      names.getOrPut(type to id) {
        type.fields.firstOrNull { it.type == Int::class.javaPrimitiveType && it.getInt(null) == id }?.name
          ?: error("Unknown resource id $id in ${type.simpleName}")
      }
    }

    fun unescape(text: String): String {
      val trimmed = text.trim().let { if (it.length >= 2 && it.startsWith('"') && it.endsWith('"')) it.substring(1, it.length - 1) else it }
      val sb = StringBuilder()
      var i = 0
      while (i < trimmed.length) {
        val c = trimmed[i]
        if (c == '\\' && i + 1 < trimmed.length) {
          val n = trimmed[i + 1]
          sb.append(if (n == 'n') '\n' else if (n == 't') '\t' else n)
          i += 2
        } else {
          sb.append(c)
          i++
        }
      }
      return sb.toString()
    }

    fun of(language: String): XmlStrings = XmlStrings(Locale.forLanguageTag(if (language == "en") "en-US" else language))
  }
}
