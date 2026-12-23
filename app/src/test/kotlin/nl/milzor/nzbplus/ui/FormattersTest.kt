package nl.milzor.nzbplus.ui

import java.time.LocalDateTime
import java.time.ZoneId
import nl.milzor.nzbplus.ui.format.MB
import nl.milzor.nzbplus.ui.format.displayFolder
import nl.milzor.nzbplus.ui.format.formatBytes
import nl.milzor.nzbplus.ui.format.formatDuration
import nl.milzor.nzbplus.ui.format.formatEta
import nl.milzor.nzbplus.ui.format.formatPercent
import nl.milzor.nzbplus.ui.format.formatRelativeDateTime
import nl.milzor.nzbplus.ui.format.formatSpeed
import nl.milzor.nzbplus.ui.format.formatSpeedLimit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FormattersTest {
  private val zone = ZoneId.of("Europe/Amsterdam")

  private fun millis(y: Int, mo: Int, d: Int, h: Int, mi: Int) =
    LocalDateTime.of(y, mo, d, h, mi).atZone(zone).toInstant().toEpochMilli()

  @Test
  fun bytesUse1024AndDutchDecimalComma() {
    assertEquals("0 B", formatBytes(0))
    assertEquals("1023 B", formatBytes(1023))
    assertEquals("1,00 KB", formatBytes(1024))
    assertEquals("1,50 KB", formatBytes(1536))
    assertEquals("12,4 MB", formatBytes((12.4 * MB).toLong()))
    assertEquals("700 MB", formatBytes(700 * MB))
    assertEquals("1,46 GB", formatBytes(1_572_864_000))
    assertEquals("2,00 TB", formatBytes(2L * 1024 * 1024 * 1024 * 1024))
  }

  @Test
  fun speedAndLimit() {
    assertEquals("0 B/s", formatSpeed(0))
    assertEquals("0 B/s", formatSpeed(-5))
    assertEquals("23,4 MB/s", formatSpeed(23 * MB + 400 * 1024))
    assertNull(formatSpeedLimit(0))
    assertEquals("5 MB/s", formatSpeedLimit(5 * MB))
    assertEquals("1,50 MB/s", formatSpeedLimit(MB + MB / 2))
  }

  @Test
  fun etaAndDuration() {
    assertEquals("—", formatEta(null))
    assertEquals("—", formatEta(0))
    assertEquals("42s", formatEta(42))
    assertEquals("4m 12s", formatEta(252))
    assertEquals("1m 05s", formatDuration(65))
    assertEquals("2u 05m", formatDuration(2 * 3600 + 5 * 60 + 30))
    assertEquals("3d 04u", formatDuration(3 * 86_400 + 4 * 3600 + 59))
    assertEquals("0s", formatDuration(0))
  }

  @Test
  fun percentRoundsDown() {
    assertEquals("0%", formatPercent(0f))
    assertEquals("45%", formatPercent(0.4599f))
    assertEquals("99%", formatPercent(0.999f))
    assertEquals("100%", formatPercent(1f))
    assertEquals("100%", formatPercent(1.4f))
  }

  @Test
  fun relativeDatesInDutch() {
    val now = millis(2026, 12, 23, 20, 0)
    assertEquals("vandaag 14:05", formatRelativeDateTime(millis(2026, 12, 23, 14, 5), now, zone))
    assertEquals("gisteren 09:12", formatRelativeDateTime(millis(2026, 12, 22, 9, 12), now, zone))
    val thisYear = formatRelativeDateTime(millis(2026, 3, 3, 18, 40), now, zone)
    assertTrue(thisYear, thisYear.startsWith("3 mrt") && thisYear.endsWith("18:40") && !thisYear.contains("2026"))
    val lastYear = formatRelativeDateTime(millis(2025, 12, 1, 8, 0), now, zone)
    assertTrue(lastYear, lastYear.startsWith("1 dec") && lastYear.contains("2025"))
  }

  @Test
  fun safTreeUriIsShownAsFolder() {
    assertEquals("Download/Films", displayFolder("content://com.android.externalstorage.documents/tree/primary%3ADownload%2FFilms"))
    assertEquals("1234-ABCD/Media", displayFolder("content://com.android.externalstorage.documents/tree/1234-ABCD%3AMedia"))
    assertEquals("", displayFolder(""))
  }
}
