package nl.milzor.nzbplus.core.nntp

import nl.milzor.nzbplus.core.api.UserMessage
import nl.milzor.nzbplus.core.api.MessageKey
import java.net.ServerSocket
import kotlin.random.Random
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import nl.milzor.nzbplus.core.api.ArticleNotFoundException
import nl.milzor.nzbplus.core.api.NntpAuthException
import nl.milzor.nzbplus.core.api.NntpException
import nl.milzor.nzbplus.core.api.ServerConfig
import nl.milzor.nzbplus.core.yenc.FastYencDecoder
import nl.milzor.nzbplus.core.yenc.YencTestEncoder
import org.junit.Test

class SocketNntpConnectionTest {
  private val factory = DefaultNntpConnectionFactory(connectTimeoutMs = 5_000, readTimeoutMs = 5_000)

  private fun config(
    port: Int,
    user: String = "",
    pass: String = "",
    ssl: Boolean = false,
    trustAll: Boolean = false,
    host: String = "127.0.0.1",
  ) = ServerConfig(
    id = "test", name = "Test", host = host, port = port, ssl = ssl,
    username = user, password = pass, trustAllCertificates = trustAll,
  )

  @Test
  fun `downloads and decodes a multi-part yEnc file`(): Unit = runBlocking {
    val file = Random(10).nextBytes(1_500_000)
    val parts = YencTestEncoder.encodeParts(file, "test file.rar", 600_000)
    val articles = parts.mapIndexed { i, raw -> "part${i + 1}@test" to raw }.toMap()
    FakeNntpServer(articles, username = "user", password = "secret").use { server ->
      factory.create(config(server.port, "user", "secret")).use { conn ->
        conn.connect()
        assertTrue(conn.isConnected)
        val decoder = FastYencDecoder()
        val assembled = ByteArray(file.size)
        for (i in parts.indices) {
          val raw = conn.body("part${i + 1}@test")
          assertContentEquals(parts[i], raw, "raw body ${i + 1} must equal what was posted")
          val p = decoder.decode(raw)
          assertTrue(p.crcValid)
          System.arraycopy(p.data, 0, assembled, p.begin.toInt(), p.data.size)
        }
        assertContentEquals(file, assembled)
      }
      // Leading dots occur in random yEnc data; make sure that case was really covered.
      assertTrue(parts.any { raw -> String(raw, Charsets.ISO_8859_1).contains("\n.") })
      assertEquals(listOf("AUTHINFO USER user", "AUTHINFO PASS secret", "BODY <part1@test>"), server.commands.take(3))
      Thread.sleep(100)
      assertEquals("QUIT", server.commands.last())
    }
  }

  @Test
  fun `dot-stuffed lines are restored`(): Unit = runBlocking {
    val body = "first line\r\n.starts with a dot\r\n..two dots\r\n.\tdot tab\r\nlast\r\n".toByteArray()
    FakeNntpServer(mapOf("dots@test" to body)).use { server ->
      factory.create(config(server.port)).use { conn ->
        conn.connect()
        assertContentEquals(body, conn.body("<dots@test>"))
        // The connection stays usable after a body.
        assertContentEquals(body, conn.body("dots@test"))
      }
      assertEquals(listOf("BODY <dots@test>", "BODY <dots@test>"), server.commands.take(2))
    }
  }

  @Test
  fun `missing article throws ArticleNotFoundException and keeps the connection`(): Unit = runBlocking {
    FakeNntpServer(mapOf("there@test" to "x\r\n".toByteArray())).use { server ->
      factory.create(config(server.port)).use { conn ->
        conn.connect()
        val e = assertFailsWith<ArticleNotFoundException> { conn.body("gone@test") }
        assertEquals("gone@test", e.messageId)
        assertTrue(conn.isConnected)
        assertContentEquals("x\r\n".toByteArray(), conn.body("there@test"))
      }
    }
  }

  @Test
  fun `wrong password throws NntpAuthException`(): Unit = runBlocking {
    FakeNntpServer(username = "user", password = "secret").use { server ->
      val conn = factory.create(config(server.port, "user", "wrong"))
      assertFailsWith<NntpAuthException> { conn.connect() }
      assertFalse(conn.isConnected)
      conn.close()
    }
  }

  @Test
  fun `480 triggers one re-authentication`(): Unit = runBlocking {
    FakeNntpServer(mapOf("a@test" to "data\r\n".toByteArray()), "user", "secret", expireAuthOnce = true).use { server ->
      factory.create(config(server.port, "user", "secret")).use { conn ->
        conn.connect()
        assertContentEquals("data\r\n".toByteArray(), conn.body("a@test"))
      }
      assertEquals(
        listOf(
          "AUTHINFO USER user", "AUTHINFO PASS secret", "BODY <a@test>",
          "AUTHINFO USER user", "AUTHINFO PASS secret", "BODY <a@test>",
        ),
        server.commands.take(6),
      )
    }
  }

  @Test
  fun `480 without credentials is an auth error`(): Unit = runBlocking {
    FakeNntpServer(mapOf("a@test" to "x\r\n".toByteArray()), username = "user", password = "secret").use { server ->
      factory.create(config(server.port)).use { conn ->
        conn.connect()
        assertFailsWith<NntpAuthException> { conn.body("a@test") }
      }
    }
  }

  @Test
  fun `bad greeting is rejected`(): Unit = runBlocking {
    FakeNntpServer(greeting = "502 Too many connections").use { server ->
      val e = assertFailsWith<NntpException> { factory.create(config(server.port)).connect() }
      assertTrue(e.message!!.contains("502"))
    }
  }

  @Test
  fun `connection refused becomes NntpException`(): Unit = runBlocking {
    val port = ServerSocket(0).use { it.localPort }
    assertFailsWith<NntpException> { factory.create(config(port)).connect() }
    Unit
  }

  @Test
  fun `body reconnects after the server dropped the connection`(): Unit = runBlocking {
    FakeNntpServer(mapOf("a@test" to "x\r\n".toByteArray())).use { server ->
      val conn = factory.create(config(server.port))
      assertContentEquals("x\r\n".toByteArray(), conn.body("a@test"))
      conn.close()
      assertFalse(conn.isConnected)
      assertContentEquals("x\r\n".toByteArray(), conn.body("a@test"))
      conn.close()
      assertEquals(2, server.connections.get())
    }
  }

  @Test
  fun `tls with trust all certificates against a self-signed server`(): Unit = runBlocking {
    val body = YencTestEncoder.encodeSingle(Random(11).nextBytes(50_000), "tls.bin")
    FakeNntpServer(mapOf("tls@test" to body), "user", "secret", FakeNntpServer.selfSignedContext).use { server ->
      factory.create(config(server.port, "user", "secret", ssl = true, trustAll = true)).use { conn ->
        conn.connect()
        assertContentEquals(body, conn.body("tls@test"))
      }
    }
  }

  @Test
  fun `tls rejects an untrusted certificate unless trust all is on`(): Unit = runBlocking {
    FakeNntpServer(sslContext = FakeNntpServer.selfSignedContext).use { server ->
      val e = assertFailsWith<NntpException> {
        factory.create(config(server.port, ssl = true, host = "localhost")).connect()
      }
      // Coroutine stack-trace recovery may wrap the original exception once more; walk the chain.
      val chain = generateSequence<Throwable>(e) { it.cause }.toList()
      assertTrue(chain.any { it is javax.net.ssl.SSLException }, "chain was $chain")
    }
  }

  @Test
  fun `server tester reports success and failures`(): Unit = runBlocking {
    val tester = NntpServerTester(factory)
    FakeNntpServer(username = "user", password = "secret").use { server ->
      val ok = tester.test(config(server.port, "user", "secret"))
      assertTrue(ok.ok)
      assertEquals(UserMessage.of(MessageKey.CONNECTED_LOGGED_IN), ok.message)

      val bad = tester.test(config(server.port, "user", "nope"))
      assertFalse(bad.ok)
      assertEquals(UserMessage.of(MessageKey.LOGIN_FAILED, "481 Authentication failed"), bad.message)
    }
    val port = ServerSocket(0).use { it.localPort }
    val refused = tester.test(config(port))
    assertFalse(refused.ok)
    assertEquals(MessageKey.CANNOT_CONNECT, refused.message.key, refused.message.toString())
    assertEquals("127.0.0.1:$port", refused.message.args[0].text)

    val unknown = tester.test(config(119, host = "does-not-exist.invalid"))
    assertFalse(unknown.ok)
    assertEquals(UserMessage.of(MessageKey.SERVER_NOT_FOUND, "does-not-exist.invalid"), unknown.message)
  }
}
