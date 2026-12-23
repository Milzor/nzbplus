package nl.milzor.nzbplus.ui

import nl.milzor.nzbplus.core.api.ServerConfig
import nl.milzor.nzbplus.ui.settings.ServerForm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerFormTest {
  @Test
  fun emptyFormNeedsHost() {
    assertEquals(setOf(ServerForm.Field.HOST), ServerForm().errors)
  }

  @Test
  fun rejectsBadNumbers() {
    val form = ServerForm(host = "news.example.com", port = "70000", connections = "0", priority = "", retentionDays = "x")
    assertEquals(
      setOf(ServerForm.Field.PORT, ServerForm.Field.CONNECTIONS, ServerForm.Field.PRIORITY, ServerForm.Field.RETENTION),
      form.errors,
    )
    assertFalse(form.isValid)
  }

  @Test
  fun sslToggleSwitchesDefaultPortOnly() {
    val form = ServerForm(host = "h", port = "563", ssl = true)
    assertEquals("119", form.withSsl(false).port)
    assertEquals("563", form.withSsl(false).withSsl(true).port)
    assertEquals("443", form.copy(port = "443").withSsl(false).port)
  }

  @Test
  fun roundTripsServerConfig() {
    val server =
      ServerConfig(
        id = "s1", name = "Hoofd", host = "news.example.com", port = 443, ssl = true, username = "u", password = "p",
        connections = 30, priority = 2, enabled = false, retentionDays = 4000, trustAllCertificates = true,
      )
    val form = ServerForm.from(server)
    assertTrue(form.isValid)
    assertEquals(server, form.toConfig())
  }

  @Test
  fun nameDefaultsToHostAndInputIsTrimmed() {
    val config = ServerForm(host = "  news.example.com ", username = " me ").toConfig()
    assertEquals("news.example.com", config.name)
    assertEquals("news.example.com", config.host)
    assertEquals("me", config.username)
  }
}
