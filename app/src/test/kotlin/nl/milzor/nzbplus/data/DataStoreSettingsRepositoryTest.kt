package nl.milzor.nzbplus.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import nl.milzor.nzbplus.core.api.AppSettings
import nl.milzor.nzbplus.core.api.Category
import nl.milzor.nzbplus.core.api.ServerConfig
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DataStoreSettingsRepositoryTest {
  private lateinit var dir: File
  private lateinit var scope: CoroutineScope

  @Before
  fun setUp() {
    dir = Files.createTempDirectory("settings").toFile()
    scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  }

  @After
  fun tearDown() {
    scope.cancel()
    dir.deleteRecursively()
  }

  private fun store() = PreferenceDataStoreFactory.create(scope = scope) { File(dir, "test.preferences_pb") }

  @Test
  fun emptyStoreGivesDefaults() = runBlocking {
    val repo = DataStoreSettingsRepository(store())
    assertEquals(AppSettings(), repo.current())
  }

  @Test
  fun updateIsPersistedAndObserved() = runBlocking {
    val repo = DataStoreSettingsRepository(store())
    val server = ServerConfig(id = "1", name = "News", host = "news.example.com", username = "u", password = "p")
    repo.update { it.copy(servers = listOf(server), categories = listOf(Category("Films", "Video/Films")), downloadOnlyOnWifi = true) }
    repo.update { it.copy(speedLimit = 1000) }

    val current = repo.current()
    assertEquals(listOf(server), current.servers)
    assertEquals("Video/Films", current.categories.single().folder)
    assertTrue(current.downloadOnlyOnWifi)
    assertEquals(1000L, current.speedLimit)
    assertEquals(current, repo.settings.first())
  }

  @Test
  fun corruptJsonFallsBackToDefaults() = runBlocking {
    val ds = store()
    ds.edit { it[DataStoreSettingsRepository.KEY] = "{not json" }
    assertEquals(AppSettings(), DataStoreSettingsRepository(ds).current())
  }

  @Test
  fun unknownAndMissingFieldsAreTolerated() {
    val decoded = DataStoreSettingsRepository.decode("""{"speedLimit":5,"someFutureField":true}""")
    assertEquals(AppSettings(speedLimit = 5), decoded)
  }
}
