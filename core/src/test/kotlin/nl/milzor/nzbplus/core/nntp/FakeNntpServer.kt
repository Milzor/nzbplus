package nl.milzor.nzbplus.core.nntp

import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.KeyStore
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import kotlin.concurrent.thread

/**
 * Minimal in-process NNTP server for tests. Serves [articles] (message-id without brackets to
 * raw body) with dot-stuffing, and supports AUTHINFO, plain or TLS.
 */
class FakeNntpServer(
  private val articles: Map<String, ByteArray> = emptyMap(),
  private val username: String? = null,
  private val password: String? = null,
  sslContext: SSLContext? = null,
  private val greeting: String = "200 NZB+ fake server ready",
  /** Answer the first BODY on each connection with 480, as if the session expired. */
  private val expireAuthOnce: Boolean = false,
) : Closeable {
  private val serverSocket: ServerSocket =
    (sslContext?.serverSocketFactory?.createServerSocket(0, 50, InetAddress.getLoopbackAddress())
      ?: ServerSocket(0, 50, InetAddress.getLoopbackAddress()))
  val port: Int get() = serverSocket.localPort
  val commands: MutableList<String> = Collections.synchronizedList(ArrayList())
  val connections = AtomicInteger()

  init {
    thread(isDaemon = true, name = "fake-nntp-accept") {
      while (!serverSocket.isClosed) {
        val client = try {
          serverSocket.accept()
        } catch (_: IOException) {
          break
        }
        connections.incrementAndGet()
        thread(isDaemon = true, name = "fake-nntp-client") { serve(client) }
      }
    }
  }

  private fun serve(socket: Socket) = socket.use {
    val input = socket.getInputStream()
    val out = BufferedOutputStream(socket.getOutputStream())
    fun reply(line: String) {
      out.write("$line\r\n".toByteArray(Charsets.ISO_8859_1))
      out.flush()
    }
    try {
      reply(greeting)
      if (!greeting.startsWith("20")) return
      var authenticated = username == null
      var pendingUser: String? = null
      var expired = !expireAuthOnce
      while (true) {
        val line = readLine(input) ?: return
        commands.add(line)
        val upper = line.uppercase()
        when {
          upper.startsWith("AUTHINFO USER ") -> {
            pendingUser = line.substring(14)
            reply("381 Password required")
          }
          upper.startsWith("AUTHINFO PASS ") -> {
            if (pendingUser == username && line.substring(14) == password) {
              authenticated = true
              reply("281 Authentication accepted")
            } else {
              reply("481 Authentication failed")
            }
          }
          upper.startsWith("BODY ") -> {
            if (!authenticated) {
              reply("480 Authentication required")
            } else if (!expired) {
              expired = true
              authenticated = false
              reply("480 Authentication required")
            } else {
              val id = line.substring(5).trim().removePrefix("<").removeSuffix(">")
              val body = articles[id]
              if (body == null) {
                reply("430 No such article")
              } else {
                reply("222 0 <$id> body follows")
                writeDotStuffed(body, out)
                out.write(".\r\n".toByteArray())
                out.flush()
              }
            }
          }
          upper == "QUIT" -> {
            reply("205 Bye")
            return
          }
          else -> reply("500 Unknown command")
        }
      }
    } catch (_: IOException) {
    }
  }

  private fun writeDotStuffed(body: ByteArray, out: BufferedOutputStream) {
    var lineStart = true
    for (b in body) {
      if (lineStart && b == '.'.code.toByte()) out.write('.'.code)
      out.write(b.toInt())
      lineStart = b == '\n'.code.toByte()
    }
    if (!lineStart) out.write("\r\n".toByteArray())
  }

  private fun readLine(input: InputStream): String? {
    val sb = StringBuilder()
    while (true) {
      val c = input.read()
      if (c < 0) return null
      if (c == '\n'.code) return sb.toString().removeSuffix("\r")
      sb.append(c.toChar())
    }
  }

  override fun close() = serverSocket.close()

  companion object {
    /** Self-signed certificate for CN=localhost, generated with the JDK's keytool. */
    val selfSignedContext: SSLContext by lazy {
      val dir = File(System.getProperty("java.io.tmpdir"), "nzbplus-tls-${System.nanoTime()}").apply { mkdirs() }
      val keystore = File(dir, "server.p12")
      val keytool = File(System.getProperty("java.home"), "bin/keytool").path
      val process = ProcessBuilder(
        keytool, "-genkeypair", "-alias", "nntp", "-keyalg", "RSA", "-keysize", "2048",
        "-validity", "3650", "-dname", "CN=localhost", "-ext", "SAN=dns:localhost,ip:127.0.0.1",
        "-keystore", keystore.path, "-storetype", "PKCS12", "-storepass", "changeit", "-keypass", "changeit",
      ).redirectErrorStream(true).start()
      val output = process.inputStream.readBytes().toString(Charsets.UTF_8)
      check(process.waitFor() == 0) { "keytool failed: $output" }
      val ks = KeyStore.getInstance("PKCS12").apply { keystore.inputStream().use { load(it, "changeit".toCharArray()) } }
      dir.deleteRecursively()
      val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(ks, "changeit".toCharArray()) }
      SSLContext.getInstance("TLS").apply { init(kmf.keyManagers, null, null) }
    }
  }
}
