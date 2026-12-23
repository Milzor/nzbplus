package nl.milzor.nzbplus.core.nntp

import java.io.BufferedOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.X509ExtendedTrustManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nl.milzor.nzbplus.core.api.ArticleNotFoundException
import nl.milzor.nzbplus.core.api.NntpAuthException
import nl.milzor.nzbplus.core.api.NntpConnection
import nl.milzor.nzbplus.core.api.NntpConnectionFactory
import nl.milzor.nzbplus.core.api.NntpException
import nl.milzor.nzbplus.core.api.ServerConfig

/**
 * NNTP client connection over a plain or TLS socket.
 *
 * Not thread-safe: use one connection from one coroutine at a time. [close] may be called from
 * another thread to abort a blocking read. After an IO error the connection closes itself;
 * call [connect] (or just [body], which reconnects) to continue.
 */
class SocketNntpConnection(
  override val server: ServerConfig,
  private val connectTimeoutMs: Int = DEFAULT_TIMEOUT_MS,
  private val readTimeoutMs: Int = DEFAULT_TIMEOUT_MS,
) : NntpConnection {

  @Volatile private var socket: Socket? = null
  private var reader: NntpReader? = null
  private var output: OutputStream? = null
  @Volatile private var ready = false
  @Volatile private var busy = false

  override val isConnected: Boolean
    get() = ready && socket?.isClosed == false

  override suspend fun connect() = withContext(Dispatchers.IO) {
    io { openBlocking() }
  }

  override suspend fun body(messageId: String): ByteArray = withContext(Dispatchers.IO) {
    io {
      if (!isConnected) openBlocking()
      val id = messageId.trim().removePrefix("<").removeSuffix(">")
      var response = command("BODY <$id>")
      if (response.code == 480) {
        authenticate(required = true)
        response = command("BODY <$id>")
      }
      when (response.code) {
        222 -> (reader ?: throw NntpException("Verbinding gesloten")).readMultiline()
        430, 423 -> throw ArticleNotFoundException(id)
        480 -> throw NntpAuthException("Server vraagt opnieuw om inloggen: ${response.line}")
        else -> throw NntpException("Onverwacht antwoord op BODY: ${response.line}")
      }
    }
  }

  override fun close() {
    val s = socket ?: return
    if (ready && !busy) {
      try {
        s.soTimeout = 2_000
        send("QUIT")
        reader?.readLine()
      } catch (_: IOException) {
      }
    }
    closeSocket()
  }

  private fun openBlocking() {
    closeSocket()
    val raw = Socket()
    try {
      raw.tcpNoDelay = true
      raw.receiveBufferSize = 256 * 1024
      raw.connect(InetSocketAddress(server.host, server.port), connectTimeoutMs)
      raw.soTimeout = readTimeoutMs
      val s = if (server.ssl) wrapTls(raw) else raw
      socket = s
      reader = NntpReader(s.getInputStream())
      output = BufferedOutputStream(s.getOutputStream(), 1024)
      val greeting = readResponse()
      if (greeting.code != 200 && greeting.code != 201) {
        throw NntpException("Server weigert verbinding: ${greeting.line}")
      }
      ready = true
      authenticate(required = false)
    } catch (e: Throwable) {
      ready = false
      try {
        raw.close()
      } catch (_: IOException) {
      }
      closeSocket()
      throw e
    }
  }

  private fun wrapTls(raw: Socket): SSLSocket {
    val factory = if (server.trustAllCertificates) trustAllFactory else SSLSocketFactory.getDefault() as SSLSocketFactory
    val tls = factory.createSocket(raw, server.host, server.port, true) as SSLSocket
    if (!server.trustAllCertificates) {
      val params = tls.sslParameters
      params.endpointIdentificationAlgorithm = "HTTPS"
      tls.sslParameters = params
    }
    tls.soTimeout = readTimeoutMs
    tls.startHandshake()
    return tls
  }

  private fun authenticate(required: Boolean) {
    if (server.username.isEmpty()) {
      if (required) throw NntpAuthException("Server vereist inloggen, maar er is geen gebruikersnaam ingesteld")
      return
    }
    val user = command("AUTHINFO USER ${server.username}")
    when (user.code) {
      281 -> return
      381 -> Unit
      481, 482, 502 -> throw NntpAuthException(user.line)
      else -> throw NntpException("Onverwacht antwoord op AUTHINFO USER: ${user.line}")
    }
    val pass = command("AUTHINFO PASS ${server.password}")
    when (pass.code) {
      281 -> return
      481, 482, 502 -> throw NntpAuthException(pass.line)
      else -> throw NntpAuthException("Inloggen mislukt: ${pass.line}")
    }
  }

  private class Response(val code: Int, val line: String)

  private fun command(line: String): Response {
    send(line)
    return readResponse()
  }

  private fun send(line: String) {
    val out = output ?: throw NntpException("Niet verbonden")
    out.write(line.toByteArray(Charsets.UTF_8))
    out.write(CRLF)
    out.flush()
  }

  private fun readResponse(): Response {
    val line = (reader ?: throw NntpException("Niet verbonden")).readLine()
    val code = if (line.length >= 3) line.substring(0, 3).toIntOrNull() else null
    return Response(code ?: throw NntpException("Ongeldig antwoord van server: $line"), line)
  }

  /** Runs blocking IO; on IO failure the socket is closed and the error becomes an [NntpException]. */
  private inline fun <T> io(block: () -> T): T {
    busy = true
    try {
      return block()
    } catch (e: ArticleNotFoundException) {
      throw e
    } catch (e: NntpAuthException) {
      closeSocket()
      throw e
    } catch (e: NntpException) {
      closeSocket()
      throw e
    } catch (e: SocketTimeoutException) {
      closeSocket()
      throw NntpException("Time-out bij ${server.host}:${server.port}", e)
    } catch (e: IOException) {
      closeSocket()
      throw NntpException("Verbindingsfout met ${server.host}:${server.port}: ${e.message ?: e.javaClass.simpleName}", e)
    } finally {
      busy = false
    }
  }

  private fun closeSocket() {
    ready = false
    val s = socket
    socket = null
    reader = null
    output = null
    try {
      s?.close()
    } catch (_: IOException) {
    }
  }

  companion object {
    const val DEFAULT_TIMEOUT_MS = 30_000
    private val CRLF = byteArrayOf('\r'.code.toByte(), '\n'.code.toByte())

    private val trustAllFactory: SSLSocketFactory by lazy {
      val context = SSLContext.getInstance("TLS")
      context.init(null, arrayOf(TrustAllManager), SecureRandom())
      context.socketFactory
    }
  }
}

/** Accepts every certificate; only used when the user enabled "trust all certificates". */
private object TrustAllManager : X509ExtendedTrustManager() {
  override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
  override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
  override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) = Unit
  override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) = Unit
  override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) = Unit
  override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) = Unit
  override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}

class DefaultNntpConnectionFactory(
  private val connectTimeoutMs: Int = SocketNntpConnection.DEFAULT_TIMEOUT_MS,
  private val readTimeoutMs: Int = SocketNntpConnection.DEFAULT_TIMEOUT_MS,
) : NntpConnectionFactory {
  override fun create(server: ServerConfig): NntpConnection =
    SocketNntpConnection(server, connectTimeoutMs, readTimeoutMs)
}
