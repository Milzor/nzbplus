package nl.milzor.nzbplus.core.nntp

import nl.milzor.nzbplus.core.api.UserMessage
import nl.milzor.nzbplus.core.api.MessageKey
import java.io.EOFException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import kotlinx.coroutines.CancellationException
import nl.milzor.nzbplus.core.api.NntpAuthException
import nl.milzor.nzbplus.core.api.NntpConnectionFactory
import nl.milzor.nzbplus.core.api.NntpException
import nl.milzor.nzbplus.core.api.ServerConfig
import nl.milzor.nzbplus.core.api.ServerTestResult
import nl.milzor.nzbplus.core.api.ServerTester

/** Connects and logs in once, and reports the outcome as a [UserMessage] for the settings screen. */
class NntpServerTester(
  private val factory: NntpConnectionFactory = DefaultNntpConnectionFactory(),
) : ServerTester {

  override suspend fun test(server: ServerConfig): ServerTestResult {
    if (server.host.isBlank()) return ServerTestResult(false, UserMessage.of(MessageKey.NO_SERVER_SET))
    val connection = factory.create(server)
    return try {
      connection.connect()
      val message = UserMessage.of(if (server.username.isEmpty()) MessageKey.CONNECTED else MessageKey.CONNECTED_LOGGED_IN)
      ServerTestResult(true, message)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      ServerTestResult(false, describe(e, server))
    } finally {
      try {
        connection.close()
      } catch (_: Exception) {
      }
    }
  }

  private fun describe(e: Exception, server: ServerConfig): UserMessage {
    if (e is NntpAuthException) return e.userMessage ?: UserMessage.of(MessageKey.LOGIN_FAILED, e.message.orEmpty())
    val address = "${server.host}:${server.port}"
    return when (val cause = rootIoCause(e)) {
      is UnknownHostException -> UserMessage.of(MessageKey.SERVER_NOT_FOUND, server.host)
      is ConnectException ->
        UserMessage.of(MessageKey.CANNOT_CONNECT, address, cause.message ?: UserMessage.of(MessageKey.CONNECTION_REFUSED))
      is SocketTimeoutException -> UserMessage.of(MessageKey.CONNECT_TIMEOUT, address)
      is SSLException ->
        UserMessage.of(if (server.trustAllCertificates) MessageKey.TLS_ERROR else MessageKey.TLS_ERROR_HINT, cause.message.orEmpty())
      is EOFException -> UserMessage.of(if (server.ssl) MessageKey.SERVER_CLOSED else MessageKey.SERVER_CLOSED_SSL_HINT)
      else -> when {
        e is NntpException -> e.userMessage ?: e.message?.let(UserMessage::text) ?: UserMessage.of(MessageKey.UNKNOWN_ERROR)
        else -> UserMessage.of(MessageKey.ERROR, e.message ?: e.javaClass.simpleName)
      }
    }
  }

  private fun rootIoCause(e: Throwable): Throwable? {
    var current: Throwable? = e
    var depth = 0
    while (current != null && depth++ < 10) {
      if (current is java.io.IOException) return current
      current = current.cause
    }
    return null
  }
}
