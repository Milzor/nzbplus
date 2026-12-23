package nl.milzor.nzbplus.watch

import nl.milzor.nzbplus.core.api.MessageKey
import nl.milzor.nzbplus.core.api.UserMessage
import nl.milzor.nzbplus.ui.text.XmlStrings
import java.time.LocalDateTime
import java.time.ZoneOffset
import nl.milzor.nzbplus.app.NzbFiles
import nl.milzor.nzbplus.core.api.AppSettings
import nl.milzor.nzbplus.core.api.Category
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchFolderRulesTest {

  private val now = 1_800_000_000_000L

  private fun file(name: String, size: Long = 1000, modified: Long = now - 60_000, id: String = "primary:w/$name", folder: String = "") =
    WatchEntry(documentId = id, name = name, size = size, lastModified = modified, folder = folder)

  private fun dir(name: String) = WatchEntry(documentId = "primary:w/$name", name = name, size = 0, lastModified = now, isDirectory = true)

  @Test
  fun recognisesNzbNamesCaseInsensitive() {
    assertTrue(WatchFolderRules.isNzbName("a.nzb"))
    assertTrue(WatchFolderRules.isNzbName("B.NZB"))
    assertTrue(WatchFolderRules.isNzbName("c.Nzb.Gz"))
    assertFalse(WatchFolderRules.isNzbName("d.nzb.imported"))
    assertFalse(WatchFolderRules.isNzbName("e.nzb.mislukt"))
    assertFalse(WatchFolderRules.isNzbName("f.txt"))
    assertFalse(WatchFolderRules.isNzbName("nzb"))
  }

  @Test
  fun candidatesSkipDirectoriesHiddenAndTemporaryFiles() {
    assertTrue(WatchFolderRules.isCandidate(file("ok.nzb")))
    assertFalse(WatchFolderRules.isCandidate(dir("folder.nzb")))
    assertFalse(WatchFolderRules.isCandidate(file(".partial.nzb")))
    assertFalse(WatchFolderRules.isCandidate(file("~lock.nzb")))
  }

  @Test
  fun oldFileIsSettledWithoutPreviousScan() {
    assertTrue(WatchFolderRules.isSettled(file("a.nzb", modified = now - 5_000), null, now))
    assertFalse(WatchFolderRules.isSettled(file("a.nzb", modified = now - 4_999), null, now))
  }

  @Test
  fun recentFileNeedsUnchangedSizeSinceLastScan() {
    val growing = file("a.nzb", size = 2000, modified = now - 1_000)
    assertFalse(WatchFolderRules.isSettled(growing, null, now))
    assertFalse(WatchFolderRules.isSettled(growing, FileStamp(1000, now - 2_000), now))
    assertTrue(WatchFolderRules.isSettled(growing, FileStamp(2000, now - 1_000), now))
  }

  @Test
  fun unknownModificationTimeReliesOnStableSize() {
    val entry = file("a.nzb", size = 500, modified = 0)
    assertFalse(WatchFolderRules.isSettled(entry, null, now))
    assertTrue(WatchFolderRules.isSettled(entry, FileStamp(500, 0), now))
  }

  @Test
  fun emptyFileIsNeverSettled() {
    val empty = file("a.nzb", size = 0)
    assertFalse(WatchFolderRules.isSettled(empty, FileStamp(0, empty.lastModified), now))
  }

  @Test
  fun selectReadyFiltersAndSortsByName() {
    val entries = listOf(
      file("b.nzb"),
      file("A.nzb"),
      file("notes.txt"),
      file("busy.nzb", modified = now - 100),
      dir("verwerkt"),
      file("seen.nzb"),
    )
    val remembered = setOf(WatchFolderRules.rememberKey(entries[5]))
    val ready = WatchFolderRules.selectReady(entries, emptyMap(), remembered, now)
    assertEquals(listOf("A.nzb", "b.nzb"), ready.map { it.name })
  }

  @Test
  fun rememberedFileComesBackWhenItChanges() {
    val old = file("x.nzb", size = 100)
    val remembered = setOf(WatchFolderRules.rememberKey(old))
    val replaced = old.copy(size = 200)
    assertEquals(listOf(replaced), WatchFolderRules.selectReady(listOf(replaced), emptyMap(), remembered, now))
  }

  @Test
  fun stampsAreKeptOnlyForCandidates() {
    val stamps = WatchFolderRules.stampsOf(listOf(file("a.nzb", size = 7), file("b.txt"), dir("verwerkt")))
    assertEquals(mapOf("primary:w/a.nzb" to FileStamp(7, now - 60_000)), stamps)
  }

  @Test
  fun pruneDropsKeysOfVanishedFiles() {
    val a = file("a.nzb")
    val b = file("b.nzb")
    val kept = WatchFolderRules.pruneRemembered(setOf(WatchFolderRules.rememberKey(a), WatchFolderRules.rememberKey(b)), listOf(a))
    assertEquals(setOf(WatchFolderRules.rememberKey(a)), kept)
  }

  @Test
  fun subfolderMapsToExistingCategoryLikeSabnzbd() {
    val categories = listOf(Category("Films"), Category("Series", "tv"))
    assertEquals("Films", WatchFolderRules.categoryFor("films", categories))
    assertEquals("Series", WatchFolderRules.categoryFor("Series", categories))
    assertEquals("", WatchFolderRules.categoryFor("tv", categories))
    assertEquals("", WatchFolderRules.categoryFor("", categories))
    assertEquals("", WatchFolderRules.categoryFor("Films", emptyList()))
  }

  @Test
  fun onlyCategorySubfoldersAreScanned() {
    val categories = listOf(Category("films"), Category("verwerkt"))
    val folders = WatchFolderRules.categoryFolders(listOf(dir("Films"), dir("verwerkt"), dir("mislukt"), dir("other"), file("films")), categories)
    assertEquals(listOf("Films"), folders.map { it.name })
  }

  @Test
  fun jobNameStripsNzbAndGzExtensions() {
    assertEquals("My.Show.S01E01", NzbFiles.jobName("My.Show.S01E01.nzb"))
    assertEquals("My.Show", NzbFiles.jobName("My.Show.NZB.GZ"))
  }

  @Test
  fun uniqueNameAvoidsClashesInTargetFolder() {
    assertEquals("a.nzb", WatchFolderRules.uniqueName("a.nzb", setOf("b.nzb")))
    assertEquals("a (2).nzb", WatchFolderRules.uniqueName("a.nzb", setOf("A.NZB")))
    assertEquals("a (3).nzb", WatchFolderRules.uniqueName("a.nzb", setOf("a.nzb", "a (2).nzb")))
    assertEquals("a (2).nzb.gz", WatchFolderRules.uniqueName("a.nzb.gz", setOf("a.nzb.gz")))
  }

  @Test
  fun statusLineInDutch() {
    val nl = XmlStrings.of("nl")
    val zone = ZoneOffset.UTC
    val at = LocalDateTime.of(2026, 12, 23, 20, 31).toInstant(zone).toEpochMilli()
    assertNull(WatchFolderRules.statusLine(WatchStatus(), nl, zone))
    assertEquals("Laatste scan 20:31 – 2 toegevoegd", WatchFolderRules.statusLine(WatchStatus(at, added = 2), nl, zone))
    assertEquals("Laatste scan 20:31 – geen nieuwe bestanden", WatchFolderRules.statusLine(WatchStatus(at), nl, zone))
    val invalid = UserMessage.of(MessageKey.IMPORT_NOT_NZB, "x")
    assertEquals(
      "Laatste scan 20:31 – 1 toegevoegd, 1 mislukt, x is geen geldig NZB-bestand",
      WatchFolderRules.statusLine(WatchStatus(at, added = 1, failed = 1, errorMessage = invalid), nl, zone),
    )
    assertEquals("Bezig met scannen…", WatchFolderRules.statusLine(WatchStatus(at, running = true), nl, zone))
  }

  @Test
  fun statusLineInEnglishAndOldStoredError() {
    val en = XmlStrings.of("en")
    val zone = ZoneOffset.UTC
    val at = LocalDateTime.of(2026, 12, 23, 20, 31).toInstant(zone).toEpochMilli()
    val line = WatchFolderRules.statusLine(WatchStatus(at, added = 1, failed = 1, errorMessage = UserMessage.of(MessageKey.IMPORT_NOT_NZB, "x")), en, zone)
    assertTrue(line!!, line.startsWith("Last scan ") && line.endsWith(" – 1 added, 1 failed, x is not a valid NZB file"))
    // Status persisted by an older version keeps its stored text.
    assertEquals("map niet gevonden", WatchFolderRules.statusLine(WatchStatus(error = "map niet gevonden"), en, zone))
  }

  @Test
  fun intervalLabels() {
    val strings = XmlStrings.of("de")
    assertEquals(listOf("1 min", "5 min", "15 min"), WatchFolderRules.INTERVAL_CHOICES.map { WatchFolderRules.intervalLabel(it, strings) })
  }

  @Test
  fun duplicatesAreSkippedOnlyWhenBothSettingsAreOn() {
    assertTrue(WatchFolderRules.skipDuplicates(AppSettings()))
    assertFalse(WatchFolderRules.skipDuplicates(AppSettings(watchSkipDuplicates = false)))
    assertFalse(WatchFolderRules.skipDuplicates(AppSettings(warnDuplicates = false)))
  }

  @Test
  fun duplicatesMoveToTheirOwnFolderWhichIsNeverScanned() {
    assertEquals("verwerkt", WatchFolderRules.targetFolder(ImportOutcome.ADDED))
    assertEquals("mislukt", WatchFolderRules.targetFolder(ImportOutcome.INVALID))
    assertEquals("duplicate", WatchFolderRules.targetFolder(ImportOutcome.DUPLICATE))
    val categories = listOf(Category("duplicate"), Category("films"))
    assertEquals(listOf("films"), WatchFolderRules.categoryFolders(listOf(dir("duplicate"), dir("films")), categories).map { it.name })
    assertFalse(WatchFolderRules.isCandidate(file("show.nzb" + WatchFolderRules.DUPLICATE_SUFFIX)))
  }

  @Test
  fun statusLineCountsSkippedDuplicates() {
    val zone = ZoneOffset.UTC
    val at = LocalDateTime.of(2026, 12, 23, 20, 31).toInstant(zone).toEpochMilli()
    assertEquals(
      "Last scan 8:31 PM – 1 added, 1 duplicate skipped",
      WatchFolderRules.statusLine(WatchStatus(at, added = 1, duplicates = 1), XmlStrings.of("en"), zone)?.replace('\u202F', ' '),
    )
    assertEquals(
      "Laatste scan 20:31 – 2 dubbele overgeslagen",
      WatchFolderRules.statusLine(WatchStatus(at, duplicates = 2), XmlStrings.of("nl"), zone),
    )
  }
}
