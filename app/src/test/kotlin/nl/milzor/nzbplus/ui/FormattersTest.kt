package nl.milzor.nzbplus.ui

import java.time.LocalDateTime
import java.time.ZoneId
import nl.milzor.nzbplus.ui.format.Formats
import nl.milzor.nzbplus.ui.format.MB
import nl.milzor.nzbplus.ui.format.displayFolder
import nl.milzor.nzbplus.ui.text.XmlStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FormattersTest {
  private val zone = ZoneId.of("Europe/Amsterdam")
  private val nl = Formats(XmlStrings.of("nl"))
  private val en = Formats(XmlStrings.of("en"))
  private val de = Formats(XmlStrings.of("de"))
  private val fr = Formats(XmlStrings.of("fr"))

  private fun millis(y: Int, mo: Int, d: Int, h: Int, mi: Int) =
    LocalDateTime.of(y, mo, d, h, mi).atZone(zone).toInstant().toEpochMilli()

  /** French and German put a (narrow) no-break space before %; compare with plain spaces. */
  private fun plain(s: String) = s.replace(' ', ' ').replace(' ', ' ')

  @Test
  fun bytesUse1024AndTheLocaleDecimalSeparator() {
    assertEquals("0 B", nl.bytes(0))
    assertEquals("1023 B", nl.bytes(1023))
    assertEquals("1,00 KB", nl.bytes(1024))
    assertEquals("1,50 KB", nl.bytes(1536))
    assertEquals("12,4 MB", nl.bytes((12.4 * MB).toLong()))
    assertEquals("700 MB", nl.bytes(700 * MB))
    assertEquals("1,46 GB", nl.bytes(1_572_864_000))
    assertEquals("2,00 TB", nl.bytes(2L * 1024 * 1024 * 1024 * 1024))
    assertEquals("1.46 GB", en.bytes(1_572_864_000))
    assertEquals("1,46 GB", de.bytes(1_572_864_000))
    assertEquals("1,46 Go", fr.bytes(1_572_864_000))
    assertEquals("512 o", fr.bytes(512))
  }

  @Test
  fun speedAndLimit() {
    assertEquals("0 B/s", nl.speed(0))
    assertEquals("0 B/s", nl.speed(-5))
    assertEquals("23,4 MB/s", nl.speed(23 * MB + 400 * 1024))
    assertEquals("23.4 MB/s", en.speed(23 * MB + 400 * 1024))
    assertEquals("23,4 Mo/s", fr.speed(23 * MB + 400 * 1024))
    assertNull(nl.speedLimit(0))
    assertEquals("5 MB/s", nl.speedLimit(5 * MB))
    assertEquals("5 Mo/s", fr.speedLimit(5 * MB))
    assertEquals("1,50 MB/s", nl.speedLimit(MB + MB / 2))
    assertEquals("MB/s", en.megabytesPerSecond)
  }

  @Test
  fun etaAndDuration() {
    assertEquals("—", nl.eta(null))
    assertEquals("—", nl.eta(0))
    assertEquals("42s", nl.eta(42))
    assertEquals("4m 12s", nl.eta(252))
    assertEquals("1m 05s", nl.duration(65))
    assertEquals("2u 05m", nl.duration(2 * 3600 + 5 * 60 + 30))
    assertEquals("3d 04u", nl.duration(3 * 86_400 + 4 * 3600 + 59))
    assertEquals("0s", nl.duration(0))
    assertEquals("2h 05m", en.duration(2 * 3600 + 5 * 60))
    assertEquals("3d 04h", en.duration(3 * 86_400 + 4 * 3600))
    assertEquals("3T 04h", de.duration(3 * 86_400 + 4 * 3600))
    assertEquals("2h 05min", fr.duration(2 * 3600 + 5 * 60))
    assertEquals("3j 04h", fr.duration(3 * 86_400 + 4 * 3600))
  }

  @Test
  fun percentRoundsDown() {
    assertEquals("0%", nl.percent(0f))
    assertEquals("45%", nl.percent(0.4599f))
    assertEquals("99%", nl.percent(0.999f))
    assertEquals("100%", nl.percent(1f))
    assertEquals("100%", nl.percent(1.4f))
    assertEquals("45%", en.percent(0.45f))
    assertEquals("45 %", plain(de.percent(0.45f)))
    assertEquals("45 %", plain(fr.percent(0.45f)))
  }

  @Test
  fun relativeDatesInDutch() {
    val now = millis(2026, 12, 23, 20, 0)
    assertEquals("vandaag 14:05", nl.relativeDateTime(millis(2026, 12, 23, 14, 5), now, zone))
    assertEquals("gisteren 09:12", nl.relativeDateTime(millis(2026, 12, 22, 9, 12), now, zone))
    val thisYear = nl.relativeDateTime(millis(2026, 3, 3, 18, 40), now, zone)
    assertTrue(thisYear, thisYear.startsWith("3 mrt") && thisYear.endsWith("18:40") && !thisYear.contains("2026"))
    val lastYear = nl.relativeDateTime(millis(2025, 12, 1, 8, 0), now, zone)
    assertTrue(lastYear, lastYear.startsWith("1 dec") && lastYear.contains("2025"))
  }

  @Test
  fun relativeDatesInOtherLanguages() {
    val now = millis(2026, 12, 23, 20, 0)
    assertEquals("heute 14:05", de.relativeDateTime(millis(2026, 12, 23, 14, 5), now, zone))
    assertEquals("hier 09:12", fr.relativeDateTime(millis(2026, 12, 22, 9, 12), now, zone))
    val today = plain(en.relativeDateTime(millis(2026, 12, 23, 14, 5), now, zone))
    assertEquals("today 2:05 PM", today)
    val thisYear = plain(en.relativeDateTime(millis(2026, 3, 3, 18, 40), now, zone))
    assertTrue(thisYear, thisYear.startsWith("Mar 3") && !thisYear.contains("2026"))
  }

  @Test
  fun safTreeUriIsShownAsFolder() {
    assertEquals("Download/Films", displayFolder("content://com.android.externalstorage.documents/tree/primary%3ADownload%2FFilms"))
    assertEquals("1234-ABCD/Media", displayFolder("content://com.android.externalstorage.documents/tree/1234-ABCD%3AMedia"))
    assertEquals("", displayFolder(""))
  }
}
