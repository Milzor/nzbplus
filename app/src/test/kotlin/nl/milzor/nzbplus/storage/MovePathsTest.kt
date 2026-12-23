package nl.milzor.nzbplus.storage

import java.io.File
import java.nio.file.Files
import nl.milzor.nzbplus.core.api.Category
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class MovePathsTest {

  @Test
  fun sanitizeReplacesIllegalCharacters() {
    assertEquals("a_b_c_d", MovePaths.sanitize("a/b:c?d"))
    assertEquals("name", MovePaths.sanitize("  name.. "))
    assertEquals("download", MovePaths.sanitize("..."))
    assertEquals(120, MovePaths.sanitize("x".repeat(300)).length)
  }

  @Test
  fun categoryFolderPrefersFolderThenName() {
    assertNull(MovePaths.categoryFolder(null))
    assertNull(MovePaths.categoryFolder(Category("")))
    assertEquals("Films", MovePaths.categoryFolder(Category("Films")))
    assertEquals("Video/Series", MovePaths.categoryFolder(Category("tv", "Video/Series")))
    assertEquals("a_b", MovePaths.categoryFolder(Category("a:b")))
  }

  @Test
  fun downloadsParentLayout() {
    assertEquals("Download/NZB+/", MovePaths.downloadsParent(null))
    assertEquals("Download/NZB+/Films/", MovePaths.downloadsParent(Category("Films")))
  }

  @Test
  fun uniqueNameAddsCounter() {
    assertEquals("Job", MovePaths.uniqueName("Job") { false })
    val taken = setOf("Job", "Job (2)")
    assertEquals("Job (3)", MovePaths.uniqueName("Job") { it in taken })
  }

  @Test
  fun listFilesAndCleanup() {
    val root = Files.createTempDirectory("job").toFile()
    try {
      File(root, "sub/deeper").mkdirs()
      File(root, "a.mkv").writeText("a")
      File(root, "sub/deeper/b.nfo").writeText("b")
      File(root, "empty").mkdirs()
      val listed = MovePaths.listFiles(root).map { it.second }
      assertEquals(listOf("a.mkv", "sub/deeper/b.nfo"), listed)

      MovePaths.listFiles(root).forEach { it.first.delete() }
      MovePaths.deleteEmptyDirs(root)
      assertFalse(root.exists())
    } finally {
      root.deleteRecursively()
    }
  }

  @Test
  fun listFilesOfSingleFile() {
    val f = Files.createTempFile("single", ".mkv").toFile()
    try {
      assertEquals(listOf(f.name), MovePaths.listFiles(f).map { it.second })
    } finally {
      f.delete()
    }
  }
}
