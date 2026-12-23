package nl.milzor.nzbplus.ui.text

import java.util.IllegalFormatException
import nl.milzor.nzbplus.R
import nl.milzor.nzbplus.core.api.HistoryItem
import nl.milzor.nzbplus.core.api.JobStatus
import nl.milzor.nzbplus.core.api.MessageKey
import nl.milzor.nzbplus.core.api.StageLog
import nl.milzor.nzbplus.core.api.Step
import nl.milzor.nzbplus.core.api.UserMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class MessagesTest {
  private val all = XmlStrings.Languages.associateWith { XmlStrings.of(it) }

  /** Placeholders like %1$s in a resource, to call it with the right number of arguments. */
  private fun argCount(text: String): Int = Regex("""%(\d+)\$""").findAll(text).maxOfOrNull { it.groupValues[1].toInt() } ?: 0

  @Test
  fun everyKeyHasATextInAllFourLanguages() {
    for (key in MessageKey.entries) {
      when (val res = key.resource()) {
        is MessageRes.Text -> {
          val name = XmlStrings.nameOf(R.string::class.java, res.id)
          for ((lang, strings) in all) {
            assertTrue("$name missing in values-$lang", strings.hasString(name))
          }
        }
        is MessageRes.Plural -> {
          val name = XmlStrings.nameOf(R.plurals::class.java, res.id)
          for ((lang, strings) in all) {
            assertTrue("$name: no one/other in values-$lang", strings.pluralQuantities(name).containsAll(listOf("one", "other")))
          }
        }
      }
    }
  }

  @Test
  fun everyKeyFormatsWithoutErrorsAndUsesItsArguments() {
    for (key in MessageKey.entries) {
      val english = when (val res = key.resource()) {
        is MessageRes.Text -> all.getValue("en").get(res.id)
        is MessageRes.Plural -> all.getValue("en").plural(res.id, 2, "2", "x", "y")
      }
      val count = argCount(english)
      val args = (1..count).map { if (it == 1) "7" else "ARG$it" }
      val message = UserMessage.of(key, *args.toTypedArray())
      for ((lang, strings) in all) {
        val text = try {
          strings.message(message)
        } catch (e: IllegalFormatException) {
          fail("$key in $lang: ${e.message}")
          return
        }
        assertFalse("$key in $lang is blank", text.isBlank())
        assertFalse("$key in $lang fell back to the key: $text", text == message.toString() && count > 0)
        for (i in 2..count) assertTrue("$key in $lang drops argument $i: $text", "ARG$i" in text)
        if (count >= 1) assertTrue("$key in $lang drops argument 1: $text", "7" in text)
      }
    }
  }

  @Test
  fun nestedMessagesAndPluralsAreRendered() {
    val nested = UserMessage.of(MessageKey.REPAIR_FAILED, UserMessage.of(MessageKey.TOO_FEW_PAR2_BLOCKS))
    assertEquals("Repair failed: not enough par2 blocks", all.getValue("en").message(nested))
    assertEquals("1 file unpacked", all.getValue("en").message(UserMessage.of(MessageKey.FILES_EXTRACTED, 1)))
    assertEquals("3 files unpacked", all.getValue("en").message(UserMessage.of(MessageKey.FILES_EXTRACTED, 3)))
  }

  @Test
  fun historyFromOlderVersionsShowsTheStoredText() {
    val strings = all.getValue("en")
    val old = HistoryItem(
      id = "1", name = "x", status = JobStatus.FAILED, totalBytes = 0, completedAt = 0,
      failMessage = "Reparatie mislukt",
      stages = listOf(StageLog("Controleren", false, "6 bestanden beschadigd", 3)),
    )
    assertEquals("Reparatie mislukt", strings.failureText(old))
    assertEquals("Controleren", strings.stepLabel(old.stages.single()))
    assertEquals("6 bestanden beschadigd", strings.stageText(old.stages.single()))

    val new = old.copy(failure = UserMessage.of(MessageKey.REPAIR_NOT_POSSIBLE), stages = listOf(StageLog(Step.VERIFY, true, UserMessage.of(MessageKey.ALL_FILES_OK))))
    assertEquals("Repair not possible", strings.failureText(new))
    assertEquals("Verify", strings.stepLabel(new.stages.single()))
    assertEquals("All files are OK", strings.stageText(new.stages.single()))
  }

  @Test
  fun everyStringAndPluralIsTranslated() {
    val base = all.getValue("en")
    val names = R.string::class.java.fields.map { it.name }.filter { base.hasString(it) }
    val baseValues = XmlStrings.resDir.resolve("values")
    val nonTranslatable = baseValues.listFiles().orEmpty().flatMap { f ->
      Regex("""name="(\w+)"\s+translatable="false"""").findAll(f.readText()).map { it.groupValues[1] }.toList()
    }.toSet()
    for (lang in listOf("nl", "de", "fr")) {
      val own = XmlStrings.resDir.resolve("values-$lang").listFiles().orEmpty().joinToString("\n") { it.readText() }
      for (name in names) {
        if (name in nonTranslatable) {
          assertFalse("$name is not translatable but in values-$lang", "name=\"$name\"" in own)
        } else {
          assertTrue("$name missing in values-$lang", "name=\"$name\"" in own)
        }
      }
    }
  }
}
